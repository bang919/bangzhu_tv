import Foundation

@main
enum ParserTests {
    static func main() throws {
        let root = CommandLine.arguments[1]
        let parser = MacCMSParser(baseURL: URL(string: SiteClient.defaultURL)!)
        var assertions = 0
        func check(_ value: Bool, _ message: String) {
            assertions += 1
            guard value else { fatalError(message) }
        }
        func fixture(_ name: String) throws -> String {
            try String(contentsOfFile: root + "/app/src/test/resources/fixtures/" + name, encoding: .utf8)
        }
        let home = try parser.home(fixture("home.html"))
        check(home.count >= 5, "home sections")
        check(home.first?.title == "大片推荐", "home ordering")
        check(home.first?.items.first?.id == "30246", "home hero")
        check(home.first?.items.first?.title == "猫和老鼠：西部大冒险", "UTF-8 title")
        check(home.allSatisfy { (4...18).contains($0.items.count) && !$0.title.contains("榜单") }, "section limits")
        for name in ["category_movie.html", "category_page2.html", "ranking_hits.html", "ranking_score.html"] {
            let page = try parser.category(fixture(name))
            check(!page.items.isEmpty, name + " cards")
            check(Set(page.items.map(\.id)).count == page.items.count, name + " duplicate cards")
        }
        let page = try parser.category(fixture("category_movie.html"))
        check(page.items.first?.id == "80076", "category first card")
        check(page.filters.first?.label == "类型", "category filters")
        check(page.filters.first?.options.first?.selected == true, "selected filter")
        check(page.next?.contains("/page/2.html") == true, "next page")
        let page2 = try parser.category(fixture("category_page2.html"))
        check(page2.previous?.contains("/page/1.html") == true, "previous page")
        check(page2.next?.contains("/page/3.html") == true, "next page 3")
        let results = try parser.search(fixture("search.html"))
        check(results.contains { $0.title == "一路繁花" }, "search title")
        let movie = try parser.detail(fixture("detail_movie.html"))
        check(movie.title == "南洋秘术2", "movie title")
        check(!movie.description.isEmpty, "movie description")
        check(movie.metadata.contains("泰国") && movie.metadata.contains("2026"), "movie metadata")
        check(movie.sources.count == 1 && movie.sources.first?.episodes.count == 1, "movie sources")
        check(movie.sources.first?.episodes.first?.href == "https://xiaoheimi.cc/index.php/vod/play/id/80076/sid/1/nid/1.html", "absolute episode")
        let series = try parser.detail(fixture("detail_series.html"))
        check(series.sources.first?.name == "小宝影院", "series source")
        check(series.sources.first?.episodes.count == 10, "series episodes")
        check(series.sources.first?.episodes.first?.name == "第01集", "episode title")
        let stream = try parser.stream(fixture("play.html"))
        check(stream.absoluteString == "https://svip.ryiplay18.com/20261023/14119_98f0cf57/index.m3u8", "player JSON")
        check(try parser.stream("<video src='https://cdn.example.com/live/index.m3u8'></video>").host == "cdn.example.com", "HLS fallback")
        do {
            _ = try parser.stream(#"<script>var player_aaaa={"encrypt":2,"url":"not-a-media-url"}</script>"#)
            fatalError("encrypted player should fail")
        } catch { check(true, "encrypted player rejected") }
        check(parser.absolute("//cdn.example.com/a.jpg") == "https://cdn.example.com/a.jpg", "protocol-relative poster")
        check(parser.absolute(" ").isEmpty, "empty URL")
        do { _ = try parser.home(""); fatalError("empty HTML should fail") }
        catch { check(true, "empty HTML rejected") }
        let languageURL = SiteClient.categoryRequestURL("https://xiaoheimi.cc/index.php/vod/show/area/%E9%A6%99%E6%B8%AF/by/time/id/1/lang/%E7%B2%A4%E8%AF%AD/page/2.html")
        let components = URLComponents(string: languageURL)!
        check(components.path == "/index.php/vod/show.html", "language query path")
        check(components.queryItems?.contains(URLQueryItem(name: "lang", value: "粤语")) == true, "language preserved")
        check(components.queryItems?.contains(URLQueryItem(name: "area", value: "香港")) == true, "area preserved")
        check(components.queryItems?.contains(URLQueryItem(name: "page", value: "2")) == true, "page preserved")
        let unchanged = "https://xiaoheimi.cc/index.php/vod/show/id/1/lang/粤语/unknown/x.html"
        check(SiteClient.categoryRequestURL(unchanged) == unchanged, "unknown filter unchanged")
        for invalid in ["", "file:///tmp/a", "javascript:alert(1)", "https://example.com/path"] {
            do { _ = try SiteClient(address: invalid); fatalError("invalid address accepted") }
            catch { check(true, "invalid address rejected") }
        }
        print("PASS: \(assertions) parser/config assertions using Android fixtures")
    }
}
