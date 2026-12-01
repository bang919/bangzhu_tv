import Foundation

struct SiteClient {
    static let defaultURL = "https://xiaoheimi.cc"
    let baseURL: URL
    var parser: MacCMSParser { MacCMSParser(baseURL: baseURL) }

    init(address: String) throws {
        let text = address.trimmingCharacters(in: .whitespacesAndNewlines)
        guard let url = URL(string: text), ["https", "http"].contains(url.scheme?.lowercased() ?? ""),
              url.host != nil, url.user == nil, url.password == nil,
              url.query == nil, url.fragment == nil, url.path.isEmpty || url.path == "/" else {
            throw SiteError.message("请输入站点根地址，例如 https://xiaoheimi.cc")
        }
        baseURL = url
    }

    func get(_ address: String) async throws -> String {
        guard let url = URL(string: address), ["https", "http"].contains(url.scheme ?? "") else {
            throw SiteError.message("无效的网页地址")
        }
        var request = URLRequest(url: url, timeoutInterval: 25)
        request.setValue(baseURL.absoluteString, forHTTPHeaderField: "Referer")
        request.setValue("Mozilla/5.0 (iPhone; CPU iPhone OS 17_0 like Mac OS X) AppleWebKit/605.1.15 Version/17.0 Mobile/15E148 Safari/604.1", forHTTPHeaderField: "User-Agent")
        request.setValue("zh-CN,zh;q=0.9,en;q=0.6", forHTTPHeaderField: "Accept-Language")
        let (data, response) = try await URLSession.shared.data(for: request)
        guard let http = response as? HTTPURLResponse, (200..<300).contains(http.statusCode) else {
            throw SiteError.message("请求失败：HTTP \((response as? HTTPURLResponse)?.statusCode ?? 0)")
        }
        guard let html = String(data: data, encoding: .utf8), !html.isEmpty else {
            throw SiteError.message("站点未返回 UTF-8 网页")
        }
        return html
    }

    func home() async throws -> [HomeSection] {
        let sections = try parser.home(await get(baseURL.absoluteString))
        guard !sections.isEmpty else { throw SiteError.message("未找到首页内容，请检查站点地址或稍后重试") }
        return sections
    }

    func search(_ keyword: String) async throws -> [VideoCard] {
        var url = URLComponents(url: baseURL.appendingPathComponent("index.php/vod/search.html"), resolvingAgainstBaseURL: false)!
        url.queryItems = [URLQueryItem(name: "wd", value: keyword)]
        return try parser.search(await get(url.url!.absoluteString))
    }

    func category(_ category: VideoCategory, sort: String, href: String?) async throws -> CategoryPage {
        let address = href ?? parser.absolute("/index.php/vod/show/by/\(sort)/id/\(category.rawValue).html")
        return try parser.category(await get(Self.categoryRequestURL(address)))
    }

    func detail(_ id: String) async throws -> VideoDetail {
        guard id.allSatisfy(\.isNumber), !id.isEmpty else { throw SiteError.message("无效的视频 ID") }
        return try parser.detail(await get(parser.absolute("/index.php/vod/detail/id/\(id).html")))
    }

    func stream(_ episode: Episode) async throws -> URL {
        try parser.stream(await get(episode.href))
    }

    // Match Android's language-filter fix from commit 5bbe037.
    static func categoryRequestURL(_ address: String) -> String {
        guard var url = URLComponents(string: address), url.query == nil else { return address }
        let parts = url.path.split(separator: "/").map(String.init)
        guard parts.count >= 5, Array(parts.prefix(3)) == ["index.php", "vod", "show"],
              parts.contains("lang"), parts.last!.hasSuffix(".html") else { return address }
        var parameters = Array(parts.dropFirst(3))
        parameters[parameters.count - 1] = String(parameters.last!.dropLast(5))
        let allowed = Set(["id", "by", "class", "area", "lang", "year", "letter", "page"])
        guard parameters.count % 2 == 0,
              stride(from: 0, to: parameters.count, by: 2).allSatisfy({ allowed.contains(parameters[$0]) }) else { return address }
        url.path = "/index.php/vod/show.html"
        url.queryItems = stride(from: 0, to: parameters.count, by: 2).map {
            URLQueryItem(name: parameters[$0], value: parameters[$0 + 1])
        }
        return url.url?.absoluteString ?? address
    }
}
