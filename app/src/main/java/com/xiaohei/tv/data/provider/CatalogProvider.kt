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

    private val series = linkedMapOf(
        13 to "国产剧", 14 to "香港剧", 15 to "台湾剧", 16 to "日本剧",
        22 to "韩国剧", 23 to "泰国剧", 24 to "欧美剧", 25 to "海外剧",
    )
    private val movies = linkedMapOf(
        6 to "动作", 7 to "喜剧", 8 to "爱情", 9 to "科幻", 10 to "恐怖",
        11 to "剧情", 12 to "战争", 21 to "纪录", 26 to "动画",
    )

    override suspend fun loadCategory(type: VideoType, href: String?): CategoryPage {
        val key = types[type] ?: throw UnsupportedFeatureException()
        if (youKnow) return youKnowCategory(type, key, href)
        val groups = when (type) {
            VideoType.SERIES -> series
            VideoType.MOVIE -> movies
            else -> emptyMap()
        }
        val categories = mapOf(key to "全部") + groups
        val pattern = Regex("""/vodtype/(\d+)(?:-(\d+))?\.html""")
        fun parts(link: String?) = pattern.matchEntire(link.orEmpty().substringBefore('#'))?.groupValues
        val match = parts(href)
        val selected = match?.get(1)?.toIntOrNull()?.takeIf { it in categories } ?: key
        val page = match?.get(2)?.toIntOrNull()?.coerceAtLeast(1) ?: 1
        val languages = listOf("全部", "粤语", "国语")
        val language = href?.substringAfter('#', "")?.takeIf { it in languages } ?: "全部"
        fun path(id: Int, n: Int) = "/vodtype/$id" + (if (n == 1) "" else "-$n") + ".html"
        fun link(id: Int, n: Int, lang: String) = path(id, n) + if (lang == "全部") "" else "#$lang"
        val doc = document(path(selected, page))
        val all = cards(doc, groups[selected] ?: type.label)
        if (all.isEmpty()) throw IOException("碟调电影分类加载失败")
        val items = all.filter { language == "全部" || it.title.contains(language) }
        val pages = doc.select("a.page_link, a[href^=/vodtype/]").mapNotNull {
            parts(it.attr("href"))?.takeIf { p -> p[1] == selected.toString() }?.get(2)?.toIntOrNull()
        }.maxOrNull()?.coerceAtLeast(page) ?: page
        val filters = buildList {
            if (groups.isNotEmpty()) add(FilterGroup("分类", categories.map { (id, label) ->
                FilterOption(label, link(id, 1, "全部"), id == selected)
            }))
            if (groups.isNotEmpty()) add(FilterGroup("片名语言", languages.map { lang ->
                val target = if (type == VideoType.SERIES && selected == key && lang == "粤语") 14 else selected
                FilterOption(lang, link(target, if (target == selected) page else 1, lang), lang == language)
            }))
            if (pages > 1) {
                val jumps = listOf(1, page - 50, page - 10, page - 1, page, page + 1, page + 10, page + 50, pages)
                add(FilterGroup("跳页", jumps.distinct().filter { it in 1..pages }.map {
                    FilterOption("第${it}页", link(selected, it, language), it == page)
                }))
            }
        }
        return CategoryPage(selected, type.label, items, filters, link(selected, page, language), page, pages,
            if (page > 1) link(selected, page - 1, language) else null,
            if (page < pages) link(selected, page + 1, language) else null)
    }

    private suspend fun youKnowCategory(type: VideoType, key: Int, href: String?): CategoryPage {
        val path = "/t/$key/"
        val doc = document(path)
        val sections = linkedMapOf("全部" to cards(doc, type.label))
        if (sections.getValue("全部").isEmpty()) throw IOException("YouKnow 分类加载失败")
        doc.select(".module").forEach { group ->
            val title = group.selectFirst(".module-title span")?.ownText()?.trim().orEmpty()
            val tabs = group.select(".module-tab-item").map { it.attr("data-dropdown-value") }
            group.select(".module-main").forEachIndexed { index, row ->
                val label = tabs.getOrNull(index) ?: title
                val items = cards(row, type.label)
                if (label.isNotBlank() && items.isNotEmpty()) sections[label] = items
            }
        }
        val selected = href?.substringAfter('#', "")?.takeIf { it in sections } ?: "全部"
        fun link(label: String) = if (label == "全部") path else "$path#$label"
        val filters = if (sections.size == 1) emptyList() else listOf(FilterGroup("栏目", sections.keys.map {
            FilterOption(it, link(it), it == selected)
        }))
        return CategoryPage(key, type.label, sections.getValue(selected), filters, link(selected), 1, 1, null, null)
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
        if (doc.text().isBlank() || doc.title().contains("验证") || doc.title().contains("Just a moment")) throw IOException("${name}需要验证")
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
