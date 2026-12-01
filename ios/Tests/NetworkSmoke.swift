import Foundation

// Optional live check, kept separate from deterministic fixture tests.
@main
enum NetworkSmoke {
    static func main() async {
        do {
            let client = try SiteClient(address: CommandLine.arguments.dropFirst().first ?? SiteClient.defaultURL)
            let home = try await client.home()
            print("PASS live home: \(home.count) sections")
            guard let card = home.first?.items.first else { throw SiteError.message("No cards") }
            let results = try await client.search(card.title)
            print("PASS live search: \(results.count) results")
            let category = try await client.category(.movie, sort: "time", href: nil)
            print("PASS live category: \(category.items.count) cards")
            let detail = try await client.detail(card.id)
            guard let episode = detail.sources.first?.episodes.first else { throw SiteError.message("No episodes") }
            print("PASS live detail: \(detail.sources.count) sources")
            let stream = try await client.stream(episode)
            var request = URLRequest(url: stream, timeoutInterval: 25)
            request.setValue("bytes=0-4095", forHTTPHeaderField: "Range")
            let (bytes, response) = try await URLSession.shared.bytes(for: request)
            guard let http = response as? HTTPURLResponse, (200..<300).contains(http.statusCode) else {
                throw SiteError.message("Media HTTP \((response as? HTTPURLResponse)?.statusCode ?? 0)")
            }
            var prefix = Data()
            for try await byte in bytes {
                prefix.append(byte)
                if prefix.count >= 512 { break }
            }
            guard String(data: prefix, encoding: .utf8)?.contains("#EXTM3U") == true else {
                throw SiteError.message("Media did not return an HLS playlist")
            }
            print("PASS live stream: HLS playlist reachable (AVPlayer/device playback still requires a device)")
        } catch {
            print("FAIL live smoke: \(error.localizedDescription)")
            exit(1)
        }
    }
}
