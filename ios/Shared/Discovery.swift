// MAKS Filo – sunucuyu aynı Wi-Fi'de otomatik bulma (Bonjour: _maksfilo._tcp)
// Mac'teki sunucu kendini "_maksfilo._tcp" olarak duyurur; uygulama adres sormadan bulur.
import Foundation
import Network

enum ServerFinder {
    /// Ağdaki MAKS Filo sunucusunun IPv4 adresini bulur (bulamazsa nil)
    static func findHost(timeout: TimeInterval = 5) async -> String? {
        await withCheckedContinuation { (cont: CheckedContinuation<String?, Never>) in
            let q = DispatchQueue(label: "maks.discovery")
            let browser = NWBrowser(for: .bonjour(type: "_maksfilo._tcp", domain: nil), using: .tcp)
            var finished = false
            var conns: [NWConnection] = []
            func finish(_ host: String?) {
                guard !finished else { return }
                finished = true
                browser.cancel(); conns.forEach { $0.cancel() }
                cont.resume(returning: host)
            }
            browser.browseResultsChangedHandler = { results, _ in
                for r in results {
                    // Hizmete bağlanıp gerçek IP adresini öğren (IPv4 tercih)
                    let params = NWParameters.tcp
                    if let ip = params.defaultProtocolStack.internetProtocol as? NWProtocolIP.Options { ip.version = .v4 }
                    let c = NWConnection(to: r.endpoint, using: params)
                    conns.append(c)
                    c.stateUpdateHandler = { st in
                        if case .ready = st, let ep = c.currentPath?.remoteEndpoint, case let .hostPort(host, _) = ep {
                            var s = "\(host)"
                            if let i = s.firstIndex(of: "%") { s = String(s[..<i]) }   // fe80::1%en0 → fe80::1
                            if s.contains(":") { s = "[\(s)]" }                         // IPv6 adres biçimi
                            finish(s)
                        }
                    }
                    c.start(queue: q)
                }
            }
            browser.stateUpdateHandler = { st in
                if case .failed = st { finish(nil) }
            }
            browser.start(queue: q)
            q.asyncAfter(deadline: .now() + timeout) { finish(nil) }
        }
    }
}
