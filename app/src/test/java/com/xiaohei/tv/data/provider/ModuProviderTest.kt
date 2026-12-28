package com.xiaohei.tv.data.provider

import com.xiaohei.tv.data.model.VideoType
import java.io.IOException
import kotlinx.coroutines.runBlocking
import okhttp3.HttpUrl.Companion.toHttpUrl
import org.junit.Assert.*
import org.junit.Test

class ModuProviderTest {
    private val first = "https://play.modujx11.com/example/index.m3u8"
    private val second = "https://play.modujx17.com/next/index.m3u8?quality=hd"
    private val row = """
        {"vod_id":42,"type_id":26,"vod_name":"测试剧","type_name":"国产剧",
        "vod_content":"<p>剧情简介</p>","vod_remarks":"全2集",
        "vod_play_url":"第01集${'$'}$first#无效${'$'}https://example.org/not.m3u8#第02集${'$'}$second"}
    """.trimIndent()

    private fun page(rows: String) = """{"code":1,"pagecount":"3","list":[$rows]}"""

    @Test fun exactTitleComesFirstAndQueryIsEncoded() = runBlocking {
        val provider = ModuProvider { url ->
            assertEquals("测试剧", url.toHttpUrl().queryParameter("wd"))
            assertEquals("2", url.toHttpUrl().queryParameter("pg"))
            page(row.replace("42", "43").replace("测试剧", "测试剧续集") + "," + row)
        }
        val result = provider.searchPage(" 测试剧 ", 2)
        assertEquals(listOf("42", "43"), result.items.map { it.id })
        assertTrue(result.hasMore)
    }

    @Test fun selectedEpisodeResolvesToNativeHls() = runBlocking {
        val provider = ModuProvider { url ->
            assertEquals("42", url.toHttpUrl().queryParameter("ids"))
            page(row)
        }
        val detail = provider.loadDetail("42")
        assertEquals("剧情简介", detail.description)
        val episodes = detail.sources.single().episodes
        assertEquals(listOf("第01集", "第02集"), episodes.map { it.name })
        val stream = provider.resolveStream(episodes.last().href)
        assertEquals(second, stream.url)
        assertEquals("application/x-mpegURL", stream.mimeType)
    }

    @Test fun filtersStayWithinTheSelectedTab() = runBlocking {
        val provider = ModuProvider { url ->
            assertEquals("26", url.toHttpUrl().queryParameter("t"))
            page(row)
        }
        val result = provider.loadCategory(VideoType.SERIES, "15:2")
        assertEquals("26:3", result.nextHref)
        assertEquals("26:1", result.prevHref)
        assertEquals("国产剧", result.filters.single().selectedLabel)
    }

    @Test fun unrelatedHostAndWrongDetailCannotPlay() = runBlocking {
        val provider = ModuProvider { page(row) }
        assertTrue(runCatching { provider.loadDetail("43") }.exceptionOrNull() is IOException)
        assertTrue(runCatching {
            provider.resolveStream("https://play.modujx11.com.example.org/fake.m3u8")
        }.exceptionOrNull() is IOException)
    }

    @Test fun errorPageDoesNotLookLikeEmptySearch() = runBlocking {
        val provider = ModuProvider { "<html>页面暂不可用</html>" }
        assertTrue(runCatching { provider.search("剧") }.exceptionOrNull() is IOException)
    }
}
