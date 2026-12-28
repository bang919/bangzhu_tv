package com.xiaohei.tv.data.provider

import com.xiaohei.tv.data.model.*
import com.xiaohei.tv.data.remote.SiteHttpClient
import java.io.IOException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.*
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import org.jsoup.Jsoup

class ModuProvider internal constructor(private val fetch: suspend (String) -> String) : MediaProvider {
    constructor(http: SiteHttpClient) : this({ url -> http.get(url) })

    override val id = "modu"
    override val name = "魔都资源"
    override val baseUrl = "https://www.mdzyapi.com"
    override val referer = ""
    override val supportsRanking = false
    override val supportsHeroDetail = false
    override val categorySorts = listOf(CategorySort.LATEST)
    override val supportedTypes = categories.keys

    // The API accepts only one leaf category, even when given comma-separated IDs.
    private fun groups(type: VideoType) = categories[type] ?: throw UnsupportedFeatureException()

    private suspend fun request(vararg params: Pair<String, String>): JsonObject {
        val builder = "$baseUrl/api.php/provide/vod/".toHttpUrl().newBuilder()
            .addQueryParameter("ac", "detail")
        params.forEach { (key, value) -> builder.addQueryParameter(key, value) }
        val body = fetch(builder.build().toString())
        val root = try {
            Json.parseToJsonElement(body) as? JsonObject
        } catch (e: SerializationException) {
            throw IOException("魔都资源返回格式异常", e)
        }
        if (root == null || root.text("code") != "1" || root["list"] !is JsonArray) {
            throw IOException("魔都资源暂时无法访问，请稍后重试")
        }
        return root
    }

    private fun JsonObject.text(key: String) =
        (get(key) as? JsonPrimitive)?.contentOrNull?.trim().orEmpty()

    private fun JsonObject.rows() = getValue("list").jsonArray.filterIsInstance<JsonObject>()

    private fun JsonObject.card(): VideoCard? {
        val type = text("type_id").toIntOrNull() ?: return null
        if (type !in allowedTypes || !text("vod_play_url").contains(".m3u8")) return null
        val id = text("vod_id").toLongOrNull()?.takeIf { it > 0 } ?: return null
        val title = text("vod_name").ifBlank { return null }
        return VideoCard(
            id = id.toString(), title = title,
            poster = text("vod_pic").takeIf { it.startsWith("https://") }.orEmpty(),
            year = text("vod_year"), note = text("vod_remarks"),
            typeName = if (type == 24) "纪录片" else text("type_name"),
            area = text("vod_area"), actors = text("vod_actor"),
        )
    }

    private fun JsonObject.cards() = rows().mapNotNull { it.card() }.distinctBy { it.id }

    override suspend fun loadHome(): HomeData = coroutineScope {
        val sections = listOf(
            "最新剧集" to 26, "最新电影" to 15, "国产动漫" to 1, "最新综艺" to 34,
        ).map { (title, type) ->
            async {
                try {
                    val items = request("t" to type.toString()).cards()
                    if (items.isEmpty()) null else HomeSection(title, items)
                } catch (e: CancellationException) {
                    throw e
                } catch (_: IOException) {
                    null
                }
            }
        }.awaitAll().filterNotNull()
        val hero = sections.firstOrNull()?.items?.firstOrNull()
            ?: throw IOException("魔都资源首页暂无可播放内容，请重试")
        HomeData(hero = hero, sections = sections)
    }

    override fun categoryHref(type: VideoType, sort: CategorySort) = "${groups(type).keys.first()}:1"

    override suspend fun loadCategory(type: VideoType, href: String?): CategoryPage {
        val options = groups(type)
        val selected = href?.substringBefore(':')?.toIntOrNull()?.takeIf { it in options }
            ?: options.keys.first()
        val page = href?.substringAfter(':', "")?.toIntOrNull()?.coerceAtLeast(1) ?: 1
        val data = request("t" to selected.toString(), "pg" to page.toString())
        val pages = data.text("pagecount").toIntOrNull()?.coerceAtLeast(1) ?: 1
        return CategoryPage(
            typeId = selected, title = type.label, items = data.cards(),
            filters = if (options.size == 1) emptyList() else listOf(
                FilterGroup("分类", options.map { (key, label) -> FilterOption(label, "$key:1", key == selected) })
            ),
            currentHref = "$selected:$page", currentPage = page, totalPages = pages,
            prevHref = if (page > 1) "$selected:${page - 1}" else null,
            nextHref = if (page < pages) "$selected:${page + 1}" else null,
        )
    }

    override suspend fun loadRanking(type: VideoType, sort: RankingSort, href: String?): CategoryPage =
        throw UnsupportedFeatureException()

    override suspend fun search(keyword: String) = searchPage(keyword, 1).items

    override suspend fun searchPage(keyword: String, page: Int): SearchPage {
        val query = keyword.trim()
        if (query.isEmpty()) return SearchPage(emptyList(), false)
        val current = page.coerceAtLeast(1)
        val data = request("wd" to query, "pg" to current.toString())
        val items = data.cards().sortedByDescending { it.title.equals(query, ignoreCase = true) }
        return SearchPage(items, current < (data.text("pagecount").toIntOrNull() ?: 1))
    }

    override suspend fun loadDetail(videoId: String): VideoDetail {
        require(videoId.toLongOrNull()?.let { it > 0 } == true)
        val row = request("ids" to videoId).rows().firstOrNull { it.text("vod_id") == videoId }
        val card = row?.card() ?: throw IOException("魔都资源未找到这部影片")
        val sources = row.text("vod_play_url").split("$$$").mapNotNull { line ->
            val episodes = line.split('#').mapNotNull { entry ->
                val url = entry.substringAfter('$', "").trim()
                if (isStream(url)) Episode(entry.substringBefore('$').trim().ifEmpty { "正片" }, url) else null
            }.distinctBy { it.href }
            if (episodes.isEmpty()) null else PlaySource(name, episodes)
        }
        if (sources.isEmpty()) throw IOException("魔都资源暂无可用播放线路")
        return VideoDetail(
            id = videoId, title = card.title, poster = card.poster, year = card.year,
            area = card.area, typeName = card.typeName, language = row.text("vod_lang"),
            remarks = card.note, actors = card.actors, director = row.text("vod_director"),
            score = row.text("vod_douban_score").takeIf { (it.toDoubleOrNull() ?: 0.0) > 0 }.orEmpty(),
            description = Jsoup.parse(row.text("vod_content").ifBlank { row.text("vod_blurb") }).text(),
            sources = sources,
        )
    }

    private fun isStream(url: String): Boolean {
        val parsed = url.toHttpUrlOrNull() ?: return false
        return parsed.isHttps && parsed.port == 443 && cdn.matches(parsed.host) &&
            parsed.encodedPath.endsWith(".m3u8", ignoreCase = true)
    }

    override suspend fun resolveStream(episodeHref: String): StreamInfo {
        if (!isStream(episodeHref)) throw IOException("魔都资源播放地址无效")
        return StreamInfo(episodeHref, name, "HLS", "application/x-mpegURL")
    }

    private companion object {
        val cdn = Regex("""play\.modujx\d+\.com""")
        val categories = mapOf(
            VideoType.MOVIE to mapOf(
                15 to "剧情", 10 to "动作", 11 to "喜剧", 12 to "爱情", 13 to "科幻",
                14 to "恐怖", 16 to "战争", 17 to "惊悚", 18 to "家庭", 19 to "古装",
                20 to "历史", 21 to "悬疑", 22 to "犯罪", 23 to "灾难", 25 to "短片",
            ),
            VideoType.SERIES to mapOf(
                26 to "国产剧", 27 to "香港剧", 28 to "韩国剧", 29 to "欧美剧", 30 to "台湾剧",
                31 to "日本剧", 32 to "海外剧", 33 to "泰国剧", 38 to "短剧",
            ),
            VideoType.ANIME to mapOf(1 to "国漫", 2 to "日韩", 3 to "欧美", 4 to "港台", 5 to "动漫电影", 42 to "AI漫剧"),
            VideoType.VARIETY to mapOf(34 to "大陆", 35 to "港台", 36 to "日韩", 37 to "欧美"),
            VideoType.DOCUMENTARY to mapOf(24 to "纪录片"),
        )
        val allowedTypes = categories.values.flatMap { it.keys }.toSet()
    }
}
