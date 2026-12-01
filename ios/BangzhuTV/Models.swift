import Foundation

struct VideoCard: Identifiable, Hashable {
    let id: String
    let title: String
    var poster = ""
    var note = ""
}

struct HomeSection: Identifiable {
    var id: String { title }
    let title: String
    let items: [VideoCard]
}

struct Episode: Identifiable, Hashable {
    var id: String { href }
    let name: String
    let href: String
}

struct PlaySource: Identifiable {
    var id: String { name }
    let name: String
    let episodes: [Episode]
}

struct VideoDetail {
    let title: String
    let metadata: String
    let description: String
    let sources: [PlaySource]
}

struct FilterOption: Identifiable {
    var id: String { href }
    let label: String
    let href: String
    let selected: Bool
}

struct FilterGroup: Identifiable {
    var id: String { label }
    let label: String
    let options: [FilterOption]
}

struct CategoryPage {
    let items: [VideoCard]
    let filters: [FilterGroup]
    let pageLabel: String
    let previous: String?
    let next: String?
}

enum VideoCategory: Int, CaseIterable, Identifiable {
    case movie = 1, series = 2, variety = 3, anime = 4, documentary = 21
    var id: Int { rawValue }
    var title: String {
        switch self {
        case .movie: return "电影"
        case .series: return "剧集"
        case .variety: return "综艺"
        case .anime: return "动漫"
        case .documentary: return "纪录片"
        }
    }
}

enum SiteError: LocalizedError {
    case message(String)
    var errorDescription: String? {
        switch self { case .message(let message): return message }
    }
}
