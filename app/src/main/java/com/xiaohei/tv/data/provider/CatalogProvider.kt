package com.xiaohei.tv.data.provider

import com.xiaohei.tv.data.model.*
import com.xiaohei.tv.data.remote.SiteHttpClient
import java.io.IOException
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okio.ByteString.Companion.decodeBase64
import org.jsoup.Jsoup
import org.jsoup.nodes.Element
import java.net.URLDecoder

class YouKnowProvider(http: SiteHttpClient = SiteHttpClient("youknow")) :
    CatalogProvider("youknow", "YouKnow", "https://m.youknow.tv", http::get)

class DiediaoProvider(http: SiteHttpClient = SiteHttpClient("diediao")) :
    CatalogProvider("diediao", "碟调电影", "https://crjyksw.com", http::get)

open class CatalogProvider internal constructor(
    final override val id: String,
    final override val name: String,
    final override val baseUrl: String,
    private val fetch: suspend (String, String?) -> String,
) : MediaProvider {
    private val youKnow = id == "youknow"
    override val supportsRanking = false
    override val supportsHeroDetail = false
    override val categorySorts = listOf(CategorySort.LATEST)
    private val types = buildMap {
        put(VideoType.MOVIE, if (youKnow) 2 else 1)
        put(VideoType.SERIES, if (youKnow) 1 else 2)
        put(VideoType.VARIETY, 3)
        put(VideoType.ANIME, 4)
        if (youKnow) put(VideoType.DOCUMENTARY, 5)
    }
    override val supportedTypes = types.keys
    private val detailPath = if (youKnow) Regex("/d/(\\d+)/") else Regex("/voddetail/(\\d+)\\.html")
    private val playPath = if (youKnow) Regex("/p/(\\d+)-(\\d+)-(\\d+)/")
        else Regex("/vodplay/(\\d+)-(\\d+)-(\\d+)\\.html")
    private val selector = if (youKnow) "a[href^=/d/]" else "a.macplus-vodlist__thumb[href^=/voddetail/]"

    private suspend fun document(path: String, ref: String = referer) =
        Jsoup.parse(fetch(baseUrl + path, ref), baseUrl + path)

    private fun cards(root: Element, type: String = ""): List<VideoCard> =
        root.select(selector).mapNotNull { a ->
            val videoId = detailPath.matchEntire(a.attr("href"))?.groupValues?.get(1) ?: return@mapNotNull null
            val img = a.selectFirst("img")
            val title = a.attr("title").ifBlank { img?.attr("alt").orEmpty() }
                .ifBlank { a.selectFirst(".module-poster-item-title")?.text().orEmpty() }.trim()
            if (title.isEmpty()) return@mapNotNull null
            val poster = a.absUrl("data-original").ifBlank { img?.absUrl("data-original").orEmpty() }
                .ifBlank { img?.absUrl("src").orEmpty() }
            VideoCard(videoId, title, poster, typeName = type,
                note = a.selectFirst(".module-item-note, .pic-text")?.text().orEmpty())
        }.distinctBy { it.id }

    internal suspend fun searchHome(keyword: String): List<VideoCard> =
        cards(document("/")).filter { it.title.contains(keyword, ignoreCase = true) }

    override suspend fun loadHome(): HomeData {
        val doc = document("/")
        val sections = doc.select(if (youKnow) ".module" else ".macplus-pannel-box").mapNotNull { group ->
            val title = if (youKnow) group.selectFirst(".module-title a[href^=/t/]")?.ownText()
                else group.selectFirst(".macplus-pannel__head h3")?.text()
            val type = when (title?.trim()) {
                "电影" -> VideoType.MOVIE
                "电视剧", "剧集" -> VideoType.SERIES
                "综艺" -> VideoType.VARIETY
                "动漫" -> VideoType.ANIME
                else -> return@mapNotNull null
            }
            val items = cards(group, type.label)
            if (items.isEmpty()) null else HomeSection(title.orEmpty().trim(), items)
        }.distinctBy { it.title }
        val hero = sections.firstOrNull()?.items?.firstOrNull() ?: throw IOException("${name}首页加载失败")
        return HomeData(hero, sections = sections.map { it.copy(items = it.items.take(24)) })
    }

    override fun categoryHref(type: VideoType, sort: CategorySort): String {
        val key = types[type] ?: throw UnsupportedFeatureException()
        return if (youKnow) "/t/$key/" else "/vodtype/$key.html"
    }

    override suspend fun loadCategory(type: VideoType, href: String?): CategoryPage {
        val first = categoryHref(type, CategorySort.LATEST)
        val key = types.getValue(type)
        val pattern = Regex("/vodtype/$key-(\\d+)\\.html")
        fun number(link: String?) = pattern.matchEntire(link.orEmpty())?.groupValues?.get(1)?.toIntOrNull()
        val page = if (youKnow) 1 else number(href) ?: 1
        fun path(n: Int) = if (n == 1) first else "/vodtype/$key-$n.html"
        val doc = document(path(page))
        val items = cards(doc, type.label)
        if (items.isEmpty()) throw IOException("${name}分类加载失败")
        val pages = if (youKnow) 1 else doc.select("a.page_link").mapNotNull { number(it.attr("href")) }.maxOrNull() ?: page
        return CategoryPage(key, type.label, items, emptyList(), path(page), page, maxOf(page, pages),
            if (page > 1) path(page - 1) else null, if (page < pages) path(page + 1) else null)
    }

    override suspend fun loadRanking(type: VideoType, sort: RankingSort, href: String?): CategoryPage =
        throw UnsupportedFeatureException()

    override suspend fun search(keyword: String) = searchPage(keyword, 1).items

    override suspend fun searchPage(keyword: String, page: Int): SearchPage {
        val prefix = if (youKnow) "/search/" else "/vodsearch/"
        val suffix = if (youKnow) "/" else ".html"
        val path = if (page == 1) {
            val url = "$baseUrl$prefix-------------$suffix".toHttpUrl().newBuilder()
                .addQueryParameter("wd", keyword).build()
            url.encodedPath + "?" + url.encodedQuery
        } else {
            val url = baseUrl.toHttpUrl().newBuilder().addPathSegment(prefix.trim('/'))
                .addPathSegment("$keyword----------$page---").build()
            url.encodedPath + suffix
        }
        val doc = document(path)
        if (doc.title().contains("验证") || doc.title().contains("Just a moment")) throw IOException("${name}需要验证")
        val items = if (youKnow) cards(doc.selectFirst(".module-search") ?: doc)
            else doc.select(".macplus-vodlist__media.sea").flatMap { cards(it) }
        return SearchPage(items, doc.select("a[href]").any {
            it.text().trim() == "下一页" && it.attr("href").startsWith(prefix)
        })
    }

    override suspend fun loadDetail(videoId: String): VideoDetail {
        require(videoId.matches(Regex("[0-9]+")))
        val doc = document(detailUrl(videoId))
        val title = doc.selectFirst("h1")?.text() ?: throw IOException("${name}详情不可用")
        val tabs = doc.select("[data-source-sid][data-dropdown-value]").associate {
            it.attr("data-source-sid") to it.attr("data-dropdown-value")
        }
        val anchors = if (youKnow) "a.module-play-list-link" else "ul[id^=con_playlist_] a"
        val lines = doc.select(anchors).mapNotNull { a ->
            val path = a.attr("href")
            val parts = playPath.matchEntire(path)?.groupValues ?: return@mapNotNull null
            if (parts[1] != videoId) return@mapNotNull null
            parts[2] to Episode(a.text().ifBlank { "第${parts[3]}集" }, path)
        }.distinctBy { it.second.href }.groupBy({ it.first }, { it.second })
        val sources = lines.map { (sid, episodes) ->
            PlaySource(tabs[sid] ?: if (youKnow) "线路 $sid" else "高清云播", episodes)
        }.sortedByDescending { youKnow && it.name.contains("暴风") }
        if (sources.isEmpty()) throw IOException("${name}未找到可播放分集")
        fun field(label: String): String {
            val row = doc.select(".play-ail p, .module-info-item").firstOrNull { it.text().startsWith(label) }
            return row?.text()?.removePrefix(label)?.trim(' ', '：', ':', '\u00a0').orEmpty()
        }
        val tags = doc.select(".module-info-tag-link")
        val poster = doc.selectFirst(".module-info-poster img, .macplus-content__thumb img")
        val summary = doc.selectFirst("meta[name=description]")?.attr("content").orEmpty()
        return VideoDetail(
            id = videoId, title = title, poster = poster?.absUrl("data-original").orEmpty(),
            year = tags.firstOrNull()?.text() ?: field("年代"), area = tags.getOrNull(1)?.text() ?: field("地区"),
            typeName = if (youKnow) summary.substringBefore("《", "").take(12) else field("类型"),
            description = summary.substringAfter("剧情:").substringBefore(" | YouKnowTV").trim(),
            actors = field("主演"), director = field("导演"), score = doc.selectFirst("#pingfen")?.text().orEmpty(),
            sources = sources,
        )
    }

    private fun detailUrl(videoId: String) = if (youKnow) "/d/$videoId/" else "/voddetail/$videoId.html"

    override suspend fun resolveStream(episodeHref: String): StreamInfo {
        val parts = playPath.matchEntire(episodeHref)?.groupValues ?: throw IOException("无效的剧集地址")
        val body = fetch(baseUrl + episodeHref, baseUrl + detailUrl(parts[1]))
        val config = Jsoup.parse(body).select("script").firstOrNull { "player_aaaa=" in it.data() }
            ?.data()?.substringAfter("player_aaaa=")?.trim()?.trimEnd(';')
            ?: throw IOException("${name}未提供播放地址，请换线")
        val data = Json.parseToJsonElement(config).jsonObject
        val raw = data["url"]?.jsonPrimitive?.content.orEmpty()
        val link = when (data["encrypt"]?.jsonPrimitive?.content) {
            "0", null -> raw
            "1" -> URLDecoder.decode(raw.replace("+", "%2B"), "UTF-8")
            "2" -> URLDecoder.decode(raw.decodeBase64()?.utf8().orEmpty().replace("+", "%2B"), "UTF-8")
            else -> ""
        }.toHttpUrlOrNull()
        if (link == null || !link.isHttps || !link.encodedPath.endsWith(".m3u8", true)) {
            throw IOException("此线路不支持直接播放，请换线")
        }
        return StreamInfo(link.toString(), name, "HLS", "application/x-mpegURL")
    }
}
