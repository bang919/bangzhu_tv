package com.xiaohei.tv.data.provider

import com.xiaohei.tv.data.MediaRepository
import com.xiaohei.tv.data.model.*
import java.io.IOException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.*
import org.junit.Test

class MultiSourceTest {
    @Test fun cantonesePreservesHongKongPagination() = runBlocking {
        val site = CatalogProvider("diediao", "碟调电影", "https://crjyksw.com") { url, _ ->
            assertFalse(url.contains("#"))
            """<a class="macplus-vodlist__thumb" href="/voddetail/1.html" title="剧粤语"></a>
               <a class="macplus-vodlist__thumb" href="/voddetail/2.html" title="剧国语"></a>
               <a href="/vodtype/14-56.html">尾页</a>"""
        }
        val page = site.loadCategory(VideoType.SERIES, "/vodtype/14.html#粤语")
        assertEquals(56, page.totalPages)
        assertEquals("香港剧", page.filters.first().selectedLabel)
        assertEquals("剧粤语", page.items.single().title)
        assertEquals("/vodtype/14-2.html#粤语", page.nextHref)
    }

    @Test fun youKnowRankTabs() = runBlocking {
        val site = CatalogProvider("youknow", "YouKnow", "https://m.youknow.tv") { _, _ ->
            """<div class="module"><span class="module-tab-item" data-dropdown-value="周榜"></span>
               <div class="module-main"><a href="/d/1/" title="剧"></a></div></div>"""
        }
        val page = site.loadCategory(VideoType.SERIES, "/t/1/#周榜")
        assertEquals("周榜", page.filters.single().selectedLabel)
        assertEquals("剧", page.items.single().title)
    }


    @Test fun sameIdAcrossSitesKeepsItsSourceAndPartialFailuresDoNotEraseResults() = runBlocking {
        val barrier = CompletableDeferred<Unit>()
        val calls = mutableListOf<String>()
        fun provider(key: String) = object : MediaProvider by CatalogProvider(key, key, "https://example.org", { _, _ -> error("unexpected") }) {
            override val id = key
            override val name = key
            override suspend fun searchPage(keyword: String, page: Int): SearchPage {
                synchronized(calls) { calls.add(id) }
                when (id) {
                    "slow" -> barrier.await()
                    "fast" -> barrier.complete(Unit)
                    else -> throw IOException()
                }
                return SearchPage(listOf(VideoCard("1", keyword)), id == "slow")
            }
            override suspend fun loadDetail(videoId: String) = VideoDetail(videoId, name,
                sources = listOf(PlaySource(name, listOf(Episode("第1集", "1")))))
            override suspend fun resolveStream(episodeHref: String) = StreamInfo("https://$key.example/video.m3u8")
        }
        val repo = MediaRepository(ProviderRegistry(listOf("slow", "fast", "failed", "gaze").map(::provider)))
        val results = withTimeout(5000) { repo.searchAll("同名", 1, repo.providerInfos.map { it.id }.toSet()).toList() }
        assertEquals(setOf("fast", "slow", "failed"), calls.toSet())
        assertEquals("failed", results.single { it.page == null }.provider.id)
        val items = results.mapNotNull { it.page?.items?.single() }
        assertEquals(setOf("fast", "slow"), items.map { it.providerId }.toSet())
        for (item in items) {
            val detail = repo.loadDetail(item.id, item.providerId)
            val stream = repo.resolveStream(detail.firstEpisode!!.href, detail.providerId)
            assertEquals("https://${item.providerId}.example/video.m3u8", stream.url)
        }
        calls.clear()
        repo.searchAll("同名", 2, results.filter { it.page?.hasMore == true }.map { it.provider.id }.toSet()).toList()
        assertEquals(listOf("slow"), calls)
    }

    @Test fun preferredLineIsChosenByNameAndEpisodeMustBelongToTheTitle() = runBlocking {
        val site = CatalogProvider("youknow", "YouKnow", "https://m.youknow.tv") { url, _ ->
            when {
                url.endsWith("/d/42/") -> """
                    <h1>测试剧</h1>
                    <div data-source-sid="3" data-dropdown-value="暴风资源站 国语"></div>
                    <a class="module-play-list-link" href="/p/42-1-1/">第1集</a>
                    <a class="module-play-list-link" href="/p/42-3-1/">第1集</a>
                    <a class="module-play-list-link" href="/p/43-3-2/">别的剧</a>
                """
                url.endsWith("/p/42-3-1/") -> {
                    val data = java.util.Base64.getEncoder().encodeToString("https%3A%2F%2Fvideo.example%2Fa.m3u8".toByteArray())
                    """<script>var player_aaaa={"encrypt":2,"url":"$data"}</script>"""
                }
                else -> error(url)
            }
        }
        val detail = site.loadDetail("42")
        assertEquals(listOf(1,1), detail.sources.map { it.episodes.size })
        assertEquals("https://video.example/a.m3u8", site.resolveStream(detail.firstEpisode!!.href).url)
    }

    @Test fun searchExcludesSidebarAndEncodesQuery() = runBlocking {
        val site = CatalogProvider("diediao", "碟调电影", "https://crjyksw.com") { url, _ ->
            assertTrue(url.endsWith("?wd=A%26B"))
            """<ul class="macplus-vodlist__media sea"><li>
                <a class="macplus-vodlist__thumb" href="/voddetail/8.html" title="A&amp;B"></a>
            </li></ul><a class="macplus-vodlist__thumb" href="/voddetail/9.html" title="热榜"></a>
            <a href="/vodsearch/A%26B----------2---.html">下一页</a>"""
        }
        val result = site.searchPage("A&B", 1)
        assertEquals("8", result.items.single().id)
        assertTrue(result.hasMore)
    }
}
