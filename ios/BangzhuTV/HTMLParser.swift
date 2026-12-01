import Foundation

// libxml2 owns the tree. Nodes are only used while HTMLDocument is alive.
private final class HTMLDocument {
    let document: htmlDocPtr
    init(_ html: String) throws {
        let bytes = Array(html.utf8)
        guard !bytes.isEmpty, bytes.count <= Int(Int32.max) else {
            throw SiteError.message("网页内容为空或过大")
        }
        let parsed = bytes.withUnsafeBufferPointer {
            htmlReadMemory(UnsafeRawPointer($0.baseAddress!).assumingMemoryBound(to: CChar.self),
                           Int32($0.count), nil, "UTF-8",
                           Int32(HTML_PARSE_RECOVER.rawValue | HTML_PARSE_NOERROR.rawValue |
                                 HTML_PARSE_NOWARNING.rawValue | HTML_PARSE_NONET.rawValue))
        }
        guard let parsed else { throw SiteError.message("网页内容无法解析") }
        document = parsed
    }
    deinit { xmlFreeDoc(document) }

    func nodes(_ xpath: String, in node: xmlNodePtr? = nil) -> [xmlNodePtr] {
        guard let context = xmlXPathNewContext(document) else { return [] }
        defer { xmlXPathFreeContext(context) }
        context.pointee.node = node ?? xmlDocGetRootElement(document)
        guard let result = xpath.withCString({ xmlXPathEvalExpression(
            UnsafeRawPointer($0).assumingMemoryBound(to: xmlChar.self), context) }) else { return [] }
        defer { xmlXPathFreeObject(result) }
        guard let set = result.pointee.nodesetval, let table = set.pointee.nodeTab,
              set.pointee.nodeNr > 0 else { return [] }
        return (0..<Int(set.pointee.nodeNr)).compactMap { table[$0] }
    }

    func text(_ xpath: String, in node: xmlNodePtr? = nil) -> String {
        nodes(xpath, in: node).map { content($0) }.joined(separator: " ")
            .replacingOccurrences(of: #"\s+"#, with: " ", options: .regularExpression)
            .trimmingCharacters(in: .whitespacesAndNewlines)
    }
    func content(_ node: xmlNodePtr) -> String {
        guard let value = xmlNodeGetContent(node) else { return "" }
        defer { xmlFree(value) }
        return String(cString: value)
    }
    func attr(_ name: String, _ node: xmlNodePtr) -> String {
        guard let value = name.withCString({ xmlGetProp(node,
            UnsafeRawPointer($0).assumingMemoryBound(to: xmlChar.self)) }) else { return "" }
        defer { xmlFree(value) }
        return String(cString: value)
    }
}

private func cls(_ name: String) -> String {
    "contains(concat(' ', normalize-space(@class), ' '), ' \(name) ')"
}

struct MacCMSParser {
    let baseURL: URL

    func absolute(_ value: String) -> String {
        let value = value.trimmingCharacters(in: .whitespacesAndNewlines)
        guard !value.isEmpty else { return "" }
        if value.hasPrefix("//") { return "https:" + value }
        return URL(string: value, relativeTo: baseURL)?.absoluteURL.absoluteString ?? ""
    }

    private func cards(_ doc: HTMLDocument, nodes: [xmlNodePtr]) -> [VideoCard] {
        var seen = Set<String>()
        return nodes.compactMap { node in
            guard let link = doc.nodes(".//a[\(cls("myui-vodlist__thumb")) and @href]", in: node).first
                ?? doc.nodes(".//a[contains(@href, '/vod/detail/')]", in: node).first,
                  let id = capture(#"/vod/(?:detail|play)/id/(\d+)"#, doc.attr("href", link)),
                  seen.insert(id).inserted else { return nil }
            let attrTitle = doc.attr("title", link).trimmingCharacters(in: .whitespacesAndNewlines)
            let title = attrTitle.isEmpty ? doc.text(".//h4", in: node) : attrTitle
            guard !title.isEmpty else { return nil }
            let poster = [doc.attr("data-original", link), doc.text(".//img/@data-original", in: link),
                          doc.attr("data-src", link), doc.text(".//img/@src", in: link)]
                .first { !$0.isEmpty } ?? ""
            return VideoCard(id: id, title: title, poster: absolute(poster),
                             note: doc.text(".//*[\(cls("pic-text"))]", in: node))
        }
    }

    func home(_ html: String) throws -> [HomeSection] {
        let doc = try HTMLDocument(html)
        var seen = Set<String>()
        let priority = ["大片推荐", "最新电影片", "最热电影片", "最新连续剧", "最热连续剧",
                        "最新动漫片", "最热动漫片", "最新综艺片", "最热综艺片"]
        return doc.nodes("//div[\(cls("myui-panel"))]").compactMap { panel -> HomeSection? in
            let title = doc.text(".//h3[\(cls("title"))]", in: panel)
            guard !title.isEmpty, !title.contains("榜单"), seen.insert(title).inserted else { return nil }
            let items = cards(doc, nodes: doc.nodes(".//ul[\(cls("myui-vodlist"))]/li", in: panel))
            guard items.count >= 4 else { return nil }
            return HomeSection(title: title, items: Array(items.prefix(18)))
        }.sorted { (priority.firstIndex(of: $0.title) ?? 99) < (priority.firstIndex(of: $1.title) ?? 99) }
            .prefix(10).map { $0 }
    }

    func search(_ html: String) throws -> [VideoCard] {
        let doc = try HTMLDocument(html)
        let results = cards(doc, nodes: doc.nodes("//*[@id='searchList']/li"))
        return results.isEmpty ? cards(doc, nodes: doc.nodes("//ul[\(cls("myui-vodlist"))]/li")) : results
    }

    func category(_ html: String) throws -> CategoryPage {
        let doc = try HTMLDocument(html)
        let filters = doc.nodes("//ul[\(cls("myui-screen__list"))]").compactMap { group -> FilterGroup? in
            let label = doc.text("./li[1]/a", in: group)
            var seen = Set<String>()
            let options = doc.nodes(".//a[\(cls("btn"))]", in: group).compactMap { link -> FilterOption? in
                let href = doc.attr("href", link)
                guard !href.isEmpty, href != "#", !href.lowercased().hasPrefix("javascript:"),
                      seen.insert(href).inserted else { return nil }
                return FilterOption(label: doc.content(link), href: absolute(href),
                                    selected: doc.attr("class", link).components(separatedBy: " ").contains("btn-warm"))
            }
            return label.isEmpty || options.isEmpty ? nil : FilterGroup(label: label, options: options)
        }
        let pager = "//ul[\(cls("myui-page"))]"
        func pageLink(_ label: String) -> String? {
            guard let link = doc.nodes(pager + "//a[contains(., '\(label)') and @href]").first else { return nil }
            let href = doc.attr("href", link)
            guard !href.isEmpty, href != "#", !href.hasPrefix("javascript:") else { return nil }
            return absolute(href)
        }
        return CategoryPage(items: cards(doc, nodes: doc.nodes("//ul[\(cls("myui-vodlist"))]/li")),
                            filters: filters, pageLabel: capture(#"(\d+\s*/\s*\d+)"#, doc.text(pager)) ?? "",
                            previous: pageLink("上一页"), next: pageLink("下一页"))
    }

    func detail(_ html: String) throws -> VideoDetail {
        let doc = try HTMLDocument(html)
        guard let panel = doc.nodes("//div[\(cls("myui-panel"))][.//h3[contains(., '播放地址')]]").first else {
            throw SiteError.message("未找到播放线路，站点可能要求验证或已更改页面")
        }
        func episodes(_ node: xmlNodePtr) -> [Episode] {
            var seen = Set<String>()
            return doc.nodes(".//li/a[contains(@href, '/vod/play/')]", in: node).compactMap { link in
                let href = absolute(doc.attr("href", link))
                guard !href.isEmpty, seen.insert(href).inserted else { return nil }
                let name = doc.content(link).trimmingCharacters(in: .whitespacesAndNewlines)
                return Episode(name: name.isEmpty ? "正片" : name, href: href)
            }
        }
        var sources = doc.nodes(".//ul[\(cls("nav-tabs"))]//a[@data-toggle='tab']", in: panel)
            .compactMap { tab -> PlaySource? in
                let paneID = String(doc.attr("href", tab).dropFirst())
                guard let pane = doc.nodes(".//div[@id]", in: panel).first(where: { doc.attr("id", $0) == paneID }) else { return nil }
                let items = episodes(pane)
                return items.isEmpty ? nil : PlaySource(name: doc.content(tab), episodes: items)
            }
        if sources.isEmpty {
            let items = episodes(panel)
            if !items.isEmpty { sources = [PlaySource(name: "默认线路", episodes: items)] }
        }
        var description = doc.text("//*[@id='desc']//*[\(cls("text-collapse"))]//span[\(cls("data"))]")
        if description.isEmpty { description = doc.text("//*[@id='desc']//*[\(cls("sketch"))]") }
        return VideoDetail(title: doc.text("//h1[\(cls("title"))]"),
                           metadata: doc.text("//*[\(cls("myui-content__detail"))]/p[\(cls("data"))]"),
                           description: description, sources: sources)
    }

    func stream(_ html: String) throws -> URL {
        if let raw = capture(#"player_aaaa\s*=\s*(\{.*?\})\s*;?\s*</script>"#, html),
           let data = raw.data(using: .utf8),
           let object = try? JSONSerialization.jsonObject(with: data) as? [String: Any],
           ((object["encrypt"] as? Int) ?? Int(object["encrypt"] as? String ?? "0") ?? 0) == 0,
           let value = object["url"] as? String, let url = playableURL(value) { return url }
        if let value = capture(#"(https?://[^\s"'<>\\]+?\.m3u8[^\s"'<>\\]*)"#, html),
           let url = playableURL(value) { return url }
        throw SiteError.message("解析播放地址失败，请切换线路。暂不支持加密播放器和网页验证。")
    }

    private func playableURL(_ value: String) -> URL? {
        let value = value.trimmingCharacters(in: .whitespacesAndNewlines).replacingOccurrences(of: "\\/", with: "/")
        guard let url = URL(string: value.hasPrefix("//") ? "https:" + value : value),
              ["http", "https"].contains(url.scheme?.lowercased() ?? ""), url.host != nil else { return nil }
        return url
    }
}

func capture(_ pattern: String, _ value: String) -> String? {
    guard let regex = try? NSRegularExpression(pattern: pattern, options: [.dotMatchesLineSeparators, .caseInsensitive]),
          let match = regex.firstMatch(in: value, range: NSRange(value.startIndex..., in: value)),
          let range = Range(match.range(at: 1), in: value) else { return nil }
    return String(value[range])
}
