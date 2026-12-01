import SwiftUI
import AVKit

struct RootView: View {
    @AppStorage("siteAddress") private var address = SiteClient.defaultURL
    var body: some View {
        TabView {
            NavigationStack { HomeView(address: address) }
                .tabItem { Label("首页", systemImage: "play.rectangle.fill") }
            NavigationStack { SearchView(address: address) }
                .tabItem { Label("搜索", systemImage: "magnifyingglass") }
            NavigationStack { CategoryView(address: address) }
                .tabItem { Label("分类", systemImage: "square.grid.2x2") }
            NavigationStack { SettingsView() }
                .tabItem { Label("设置", systemImage: "gearshape") }
        }
        .id(address)
    }
}

private struct FailureView: View {
    let message: String
    let retry: () -> Void
    var body: some View {
        VStack(spacing: 16) {
            Image(systemName: "wifi.exclamationmark").font(.largeTitle).foregroundStyle(.secondary)
            Text(message).multilineTextAlignment(.center).foregroundStyle(.secondary)
            Button("重试", action: retry).buttonStyle(.borderedProminent)
        }.padding(32).frame(maxWidth: .infinity, maxHeight: .infinity)
    }
}

private struct PosterView: View {
    let card: VideoCard
    var body: some View {
        VStack(alignment: .leading, spacing: 7) {
            AsyncImage(url: URL(string: card.poster)) { image in
                image.resizable().scaledToFill()
            } placeholder: {
                Rectangle().fill(.white.opacity(0.07))
                    .overlay { Image(systemName: "film").foregroundStyle(.secondary).font(.largeTitle) }
            }
            .frame(height: 175).clipped().clipShape(RoundedRectangle(cornerRadius: 12))
            Text(card.title).font(.subheadline.weight(.semibold)).lineLimit(2).frame(height: 40, alignment: .topLeading)
            Text(card.note).font(.caption).foregroundStyle(.secondary).lineLimit(1)
        }.foregroundStyle(.primary)
    }
}

private struct CardGrid: View {
    let cards: [VideoCard]
    let address: String
    var body: some View {
        LazyVGrid(columns: [GridItem(.adaptive(minimum: 105), spacing: 14)], spacing: 20) {
            ForEach(cards) { card in
                NavigationLink { DetailView(card: card, address: address) } label: { PosterView(card: card) }
                    .buttonStyle(.plain)
            }
        }.padding(.horizontal)
    }
}

struct HomeView: View {
    let address: String
    @State private var sections: [HomeSection] = []
    @State private var error: String?
    @State private var loading = true
    var body: some View {
        Group {
            if loading { ProgressView("正在发现好片…") }
            else if let error { FailureView(message: error) { Task { await load() } } }
            else {
                ScrollView {
                    VStack(alignment: .leading, spacing: 28) {
                        VStack(alignment: .leading, spacing: 8) {
                            Text("今晚，看点好的。").font(.largeTitle.bold())
                            Text("电影 · 剧集 · 动漫 · 综艺").foregroundStyle(.secondary)
                        }.padding(.horizontal).padding(.top)
                        ForEach(sections) { section in
                            VStack(alignment: .leading, spacing: 14) {
                                Text(section.title).font(.title2.bold()).padding(.horizontal)
                                CardGrid(cards: section.items, address: address)
                            }
                        }
                    }.padding(.bottom, 24)
                }.refreshable { await load() }
            }
        }
        .navigationTitle("帮主影视")
        .navigationBarTitleDisplayMode(.inline)
        .task { await load() }
    }
    @MainActor private func load() async {
        loading = true; error = nil
        defer { loading = false }
        do { sections = try await SiteClient(address: address).home() }
        catch { if !Task.isCancelled { self.error = error.localizedDescription } }
    }
}

struct SearchView: View {
    let address: String
    @State private var keyword = ""
    @State private var submitted = ""
    @State private var cards: [VideoCard] = []
    @State private var error: String?
    @State private var loading = false
    @State private var requested = false
    @State private var searchTask: Task<Void, Never>?
    var body: some View {
        Group {
            if loading { ProgressView("正在搜索…") }
            else if let error { FailureView(message: error) { submit() } }
            else if cards.isEmpty {
                VStack(spacing: 16) {
                    Image(systemName: "magnifyingglass").font(.largeTitle).foregroundStyle(.cyan)
                    Text(requested ? "没有找到“\(submitted)”" : "想看什么，搜一下")
                        .foregroundStyle(.secondary)
                }
            } else { ScrollView { CardGrid(cards: cards, address: address).padding(.top) } }
        }
        .navigationTitle("搜索")
        .searchable(text: $keyword, prompt: "搜索电影、剧集")
        .onSubmit(of: .search) { submit() }
        .onDisappear { searchTask?.cancel() }
    }
    private func submit() {
        let query = keyword.trimmingCharacters(in: .whitespacesAndNewlines)
        guard !query.isEmpty else { return }
        searchTask?.cancel()
        searchTask = Task { @MainActor in
            loading = true; error = nil; submitted = query; requested = true
            do {
                let result = try await SiteClient(address: address).search(query)
                guard !Task.isCancelled else { return }
                cards = result
            } catch { if !Task.isCancelled { self.error = error.localizedDescription } }
            if !Task.isCancelled { loading = false }
        }
    }
}

struct CategoryView: View {
    let address: String
    @State private var category: VideoCategory = .movie
    @State private var sort = "time"
    @State private var href: String?
    @State private var page: CategoryPage?
    @State private var error: String?
    @State private var loading = true
    @State private var reload = 0
    private var requestID: String { "\(category.rawValue)|\(sort)|\(href ?? "")|\(reload)" }
    var body: some View {
        VStack(spacing: 0) {
            Picker("分类", selection: $category) {
                ForEach(VideoCategory.allCases) { Text($0.title).tag($0) }
            }.pickerStyle(.segmented).padding()
            Picker("排序", selection: $sort) {
                Text("最新").tag("time"); Text("最热").tag("hits"); Text("评分").tag("score")
            }.pickerStyle(.segmented).padding(.horizontal).padding(.bottom)
            if loading { Spacer(); ProgressView(); Spacer() }
            else if let error { FailureView(message: error) { reload += 1 } }
            else if let page {
                ScrollView {
                    VStack(alignment: .leading, spacing: 18) {
                        ForEach(page.filters) { group in
                            ScrollView(.horizontal, showsIndicators: false) {
                                HStack {
                                    Text(group.label).font(.subheadline.bold())
                                    ForEach(group.options) { option in
                                        Button(option.label) { href = option.href }
                                            .buttonStyle(.bordered)
                                            .tint(option.selected ? .cyan : .gray)
                                    }
                                }.padding(.horizontal)
                            }
                        }
                        if page.items.isEmpty { Text("暂无内容，请调整筛选条件").padding() }
                        CardGrid(cards: page.items, address: address)
                        HStack {
                            Button("上一页") { href = page.previous }.disabled(page.previous == nil)
                            Spacer()
                            Text(page.pageLabel).font(.caption).foregroundStyle(.secondary)
                            Spacer()
                            Button("下一页") { href = page.next }.disabled(page.next == nil)
                        }.buttonStyle(.bordered).padding()
                    }.padding(.vertical)
                }.id(href)
            }
        }.navigationTitle("分类")
        .onChange(of: category) { _ in href = nil }
        .onChange(of: sort) { _ in href = nil }
        .task(id: requestID) { await load() }
    }
    @MainActor private func load() async {
        loading = true; error = nil
        do {
            let result = try await SiteClient(address: address).category(category, sort: sort, href: href)
            guard !Task.isCancelled else { return }
            page = result
        } catch { if !Task.isCancelled { self.error = error.localizedDescription } }
        if !Task.isCancelled { loading = false }
    }
}

struct DetailView: View {
    let card: VideoCard
    let address: String
    @State private var detail: VideoDetail?
    @State private var error: String?
    @State private var loading = true
    var body: some View {
        Group {
            if loading { ProgressView("加载详情…") }
            else if let error { FailureView(message: error) { Task { await load() } } }
            else if let detail {
                ScrollView {
                    VStack(alignment: .leading, spacing: 20) {
                        HStack(alignment: .top, spacing: 20) {
                            PosterView(card: card).frame(width: 120)
                            VStack(alignment: .leading, spacing: 12) {
                                Text(detail.title).font(.title2.bold())
                                Text(detail.metadata).font(.caption).foregroundStyle(.secondary)
                            }
                        }
                        Text(detail.description).font(.subheadline).foregroundStyle(.secondary).textSelection(.enabled)
                        ForEach(detail.sources) { source in
                            Text(source.name).font(.headline)
                            LazyVGrid(columns: [GridItem(.adaptive(minimum: 90))], spacing: 12) {
                                ForEach(source.episodes) { episode in
                                    NavigationLink {
                                        PlayerView(title: detail.title, episodes: source.episodes,
                                                   initialEpisode: episode, address: address)
                                    } label: {
                                        Text(episode.name).font(.subheadline).frame(maxWidth: .infinity)
                                    }.buttonStyle(.bordered)
                                }
                            }
                        }
                        if detail.sources.isEmpty { Text("暂无播放线路").foregroundStyle(.secondary) }
                    }.padding()
                }
            }
        }.navigationTitle(card.title).navigationBarTitleDisplayMode(.inline)
            .task { await load() }
    }
    @MainActor private func load() async {
        loading = true; error = nil
        defer { loading = false }
        do { detail = try await SiteClient(address: address).detail(card.id) }
        catch { if !Task.isCancelled { self.error = error.localizedDescription } }
    }
}

@MainActor private final class PlaybackController: ObservableObject {
    let player = AVPlayer()
    @Published var error: String?
    private var observation: NSKeyValueObservation?
    func play(_ url: URL) {
        error = nil
        let item = AVPlayerItem(url: url)
        observation = item.observe(\.status, options: [.new]) { [weak self] item, _ in
            guard item.status == .failed else { return }
            let message = item.error?.localizedDescription ?? "播放失败，请切换线路或剧集"
            Task { @MainActor [weak self] in self?.error = message }
        }
        player.replaceCurrentItem(with: item)
        player.play()
    }
    func stop() { observation = nil; player.pause(); player.replaceCurrentItem(with: nil) }
}

struct PlayerView: View {
    let title: String
    let episodes: [Episode]
    let initialEpisode: Episode
    let address: String
    @StateObject private var playback = PlaybackController()
    @State private var selected: Episode?
    @State private var loading = true
    @State private var error: String?
    @State private var reload = 0
    private var current: Episode { selected ?? initialEpisode }
    var body: some View {
        ScrollView {
            VStack(alignment: .leading, spacing: 20) {
                VideoPlayer(player: playback.player).frame(height: 240)
                Text(title).font(.title2.bold())
                Text(current.name).foregroundStyle(.secondary)
                if loading { ProgressView("解析播放地址…") }
                if let message = error ?? playback.error {
                    FailureView(message: message) { reload += 1 }
                }
                Text("选集").font(.headline)
                LazyVGrid(columns: [GridItem(.adaptive(minimum: 90))], spacing: 12) {
                    ForEach(episodes) { episode in
                        Button(episode.name) { selected = episode }
                            .buttonStyle(.bordered).tint(episode == current ? .cyan : .gray)
                    }
                }
            }.padding()
        }.navigationTitle("正在播放").navigationBarTitleDisplayMode(.inline)
            .task(id: "\(current.id)|\(reload)") { await play() }
            .onDisappear { playback.stop() }
    }
    @MainActor private func play() async {
        playback.stop(); playback.error = nil; loading = true; error = nil
        do {
            let url = try await SiteClient(address: address).stream(current)
            guard !Task.isCancelled else { return }
            try AVAudioSession.sharedInstance().setCategory(.playback, mode: .moviePlayback)
            try AVAudioSession.sharedInstance().setActive(true)
            playback.play(url)
        } catch { if !Task.isCancelled { self.error = error.localizedDescription } }
        if !Task.isCancelled { loading = false }
    }
}

struct SettingsView: View {
    @AppStorage("siteAddress") private var address = SiteClient.defaultURL
    @State private var draft = ""
    @State private var error: String?
    var body: some View {
        Form {
            Section {
                TextField("https://xiaoheimi.cc", text: $draft)
                    .textInputAutocapitalization(.never).autocorrectionDisabled().keyboardType(.URL)
                Button("保存并刷新") {
                    do {
                        let client = try SiteClient(address: draft)
                        address = client.baseURL.absoluteString
                        error = nil
                    } catch { self.error = error.localizedDescription }
                }
                Button("恢复默认地址") { draft = SiteClient.defaultURL; address = draft; error = nil }
                if let error { Text(error).foregroundStyle(.red) }
            } header: {
                Text("小黑咪站点")
            } footer: {
                Text("使用与小黑咪兼容的 MacCMS 网页站点。网络请求遵循系统证书校验。")
            }
            Section("关于") {
                LabeledContent("帮主影视 iOS", value: "1.0 MVP")
                Text("支持首页、搜索、分类筛选、详情选集和系统视频播放。")
                Text("暂不支持红果短剧、Gaze、内置代理及 Android 接口热更新。")
                    .foregroundStyle(.secondary)
            }
        }.navigationTitle("设置").onAppear { draft = address }
    }
}
