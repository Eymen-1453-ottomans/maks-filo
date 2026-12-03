// MAKS Filo – ortak çekirdek: dil, ayarlar, API istemcisi, modeller
import Foundation
import SwiftUI

// MARK: - Dil (TR / EN / AR) – metinler strings.json dosyasından
enum L {
    static var lang: String {
        get { UserDefaults.standard.string(forKey: "maks_lang") ?? defaultLang }
        set { UserDefaults.standard.set(newValue, forKey: "maks_lang") }
    }
    static var defaultLang: String {
        let code = Locale.current.language.languageCode?.identifier ?? "tr"
        return ["tr", "en", "ar"].contains(code) ? code : "tr"
    }
    private static let table: [String: [String: String]] = {
        guard let url = Bundle.main.url(forResource: "strings", withExtension: "json"),
              let data = try? Data(contentsOf: url),
              let obj = try? JSONDecoder().decode([String: [String: String]].self, from: data) else { return [:] }
        return obj
    }()
    static func t(_ key: String, _ vars: [String: String] = [:]) -> String {
        var s = table[lang]?[key] ?? table["tr"]?[key] ?? key
        for (k, v) in vars { s = s.replacingOccurrences(of: "{\(k)}", with: v) }
        return s
    }
    static var isRTL: Bool { lang == "ar" }
    static var locale: Locale { Locale(identifier: lang == "en" ? "en_GB" : (lang == "ar" ? "ar" : "tr_TR")) }
}
func t(_ key: String, _ vars: [String: String] = [:]) -> String { L.t(key, vars) }

// MARK: - Görünüm ayarları
final class AppSettings: ObservableObject {
    @Published var lang: String = L.lang { didSet { L.lang = lang } }
    @Published var theme: String = UserDefaults.standard.string(forKey: "maks_theme") ?? "auto" {
        didSet { UserDefaults.standard.set(theme, forKey: "maks_theme") }
    }
    var colorScheme: ColorScheme? { theme == "dark" ? .dark : (theme == "light" ? .light : nil) }
    var direction: LayoutDirection { L.isRTL ? .rightToLeft : .leftToRight }
}

// MARK: - Esnek JSON değeri (sunucudan gelen serbest alanlar için)
enum JSONValue: Codable, Hashable {
    case string(String), number(Double), bool(Bool), array([JSONValue]), object([String: JSONValue]), null

    init(from decoder: Decoder) throws {
        let c = try decoder.singleValueContainer()
        if c.decodeNil() { self = .null }
        else if let b = try? c.decode(Bool.self) { self = .bool(b) }
        else if let n = try? c.decode(Double.self) { self = .number(n) }
        else if let s = try? c.decode(String.self) { self = .string(s) }
        else if let a = try? c.decode([JSONValue].self) { self = .array(a) }
        else if let o = try? c.decode([String: JSONValue].self) { self = .object(o) }
        else { self = .null }
    }
    func encode(to encoder: Encoder) throws {
        var c = encoder.singleValueContainer()
        switch self {
        case .string(let s): try c.encode(s)
        case .number(let n): try c.encode(n)
        case .bool(let b): try c.encode(b)
        case .array(let a): try c.encode(a)
        case .object(let o): try c.encode(o)
        case .null: try c.encodeNil()
        }
    }
    var text: String {
        switch self {
        case .string(let s): return s
        case .number(let n): return n == n.rounded() ? String(Int(n)) : String(format: "%.1f", n)
        case .bool(let b): return b ? "✓" : "✗"
        case .array(let a): return a.map { $0.text }.joined(separator: ", ")
        case .object: return "…"
        case .null: return "—"
        }
    }
    subscript(key: String) -> JSONValue? { if case .object(let o) = self { return o[key] }; return nil }
    var strings: [String] { if case .array(let a) = self { return a.map { $0.text } }; return [] }
    var double: Double? { if case .number(let n) = self { return n }; return nil }
}

// MARK: - Modeller
struct LoginResponse: Decodable { let token: String; let user: User }
struct UserStats: Codable, Hashable { let pickups: Int?; let returns: Int?; let issuesReported: Int?; let totalKm: Double? }
struct Eligibility: Codable, Hashable { let ok: Bool; let reason: String?; let banReason: String?; let until: String? }
struct RatingStats: Codable, Hashable { let avg: Double?; let count: Int?; let last: Int? }
struct Decision: Codable, Hashable { let status: String? }
struct Notice: Codable, Hashable, Identifiable {
    let id: String; let type: String; let ts: String?
    let date: String?; let start: String?; let warnings: Int?; let until: String?; let score: Int?; let plate: String?; let note: String?
}
struct StaffStatus: Codable, Hashable {
    let eligibility: Eligibility; let warnings: Int?; let rating: RatingStats?
    let banUntil: String?; let banReason: String?; let decision: Decision?; let notices: [Notice]?
}
struct Incident: Codable, Hashable, Identifiable { let id: String; let type: String; let date: String?; let description: String?; let addedBy: String? }
struct WarningEntry: Codable, Hashable { let ts: String?; let date: String?; let start: String? }
struct User: Codable, Hashable, Identifiable {
    let id: String; let role: String?; let tc: String?; let username: String?; let name: String
    let phone: String?; let email: String?; let department: String?; let onboarded: Bool?; let active: Bool?
    let createdAt: String?; let lastLogin: String?; let currentVehicle: String?; let stats: UserStats?
    let status: StaffStatus?; let incidents: [Incident]?; let requiresApproval: Bool?; let warningLog: [WarningEntry]?
    var phoneVerified: Bool?; var emailVerified: Bool?; let cardCode: String?; let deleted: Bool?
    var isVerified: Bool { (phoneVerified ?? false) && (emailVerified ?? false) }
}
struct Loc: Codable, Hashable { let lat: Double; let lng: Double; let ts: String?; let speed: Double? }
struct PendingRating: Codable, Hashable { let returnHandoverId: String; let userName: String?; let returnedAt: String?; let km: Double?; let fuel: Double? }
struct Driver: Codable, Hashable { let id: String; let name: String; let phone: String?; let email: String?; let department: String?; let tc: String? }
struct AssignmentMini: Codable, Hashable { let id: String; let startedAt: String?; let startKm: Double? }
struct Installment: Codable, Hashable, Identifiable { var id: String { period }; let period: String; let year: Int; let no: Int; let due: String; let started: Bool; let paid: Bool; let paidAt: String?; let days: Int? }
struct MTV: Codable, Hashable { let amount: Double?; let installments: [Installment]?; let status: String?; let days: Int? }
struct VehicleIssue: Codable, Hashable, Identifiable { let id: String; let kind: String?; let items: [String]?; let notes: String?; let userName: String?; let ts: String?; let resolved: Bool?; let resolvedBy: String?; let resolvedAt: String? }
struct Vehicle: Codable, Hashable, Identifiable {
    let id: String; let plate: String; let brand: String; let model: String
    let year: Int?; let fuelType: String?; let km: Double?; let fuelLevel: Double?; let status: String
    let inspectionDate: String?; let insuranceDate: String?; let inspectionDays: Int?; let insuranceDays: Int?; let transmission: String?
    // personel
    let inUseByMe: Bool?; let pendingRating: PendingRating?; let pendingRequest: Bool?
    // ortak / yönetici
    var lastLocation: Loc?; var track: [[Double]]?; let notes: String?
    let driver: Driver?; let assignment: AssignmentMini?; let mtv: MTV?; let issues: [VehicleIssue]?; var gpsKm: Double?
    var route: PlannedRoute?
}
struct PlannedRoute: Codable, Hashable { let destName: String?; let destLat: Double?; let destLng: Double?; let coords: [[Double]]?; let distanceKm: Double?; let durationMin: Double?; let ts: String? }
struct OutboxItem: Codable, Hashable, Identifiable { let id: String; let channel: String; let to: String?; let code: String?; let userName: String?; let ts: String? }
struct AIAnswer: Decodable { let answer: String; let source: String? }
struct VerifySend: Decodable { let cooldown: Int?; let remainingToday: Int?; let testMode: Bool?; let to: String? }
struct MyTrack: Decodable { let track: [[Double]]?; let route: PlannedRoute?; let gpsKm: Double? }
struct Assignment: Codable, Hashable, Identifiable {
    let id: String; let vehicleId: String?; let startedAt: String?; let startKm: Double?
    var gpsKm: Double?; let vehicle: Vehicle?
}
struct MeResponse: Decodable { let user: User; let activeAssignment: Assignment?; let status: StaffStatus? }
struct HistoryItem: Codable, Hashable, Identifiable { let id: String; let startedAt: String?; let endedAt: String?; let startKm: Double?; let endKm: Double?; let plate: String?; let brand: String?; let model: String? }
struct VMini: Codable, Hashable { let plate: String; let brand: String?; let model: String?; let transmission: String? }
struct Appointment: Codable, Hashable, Identifiable {
    let id: String; let userId: String?; let date: String; let start: String; let end: String
    let purpose: String?; let destination: String?; let status: String
    let vehicle: VMini?; let adminNote: String?; let userName: String?; let department: String?; let user: User?
    let decidedBy: String?; let decidedAt: String?; let createdAt: String?
}
struct RatingItem: Codable, Hashable, Identifiable { let id: String; let score: Int; let comment: String?; let ts: String?; let plate: String?; let fromName: String?; let toName: String?; let toUserId: String? }
struct MyRatings: Decodable { let stats: RatingStats; let list: [RatingItem] }
struct Verify: Codable, Hashable { let method: String; let at: String? }
struct Media: Codable, Hashable, Identifiable { let id: String; let type: String?; let url: String; let ts: String?; let lat: Double?; let lng: Double?; let userName: String?; let plate: String?; let phase: String? }
struct Handover: Codable, Hashable, Identifiable {
    let id: String; let kind: String; let plate: String?; let vehicleName: String?; let userName: String?; let userPhone: String?
    let startedAt: String?; let completedAt: String?; let km: Double?; let fuel: Double?; let issues: [String]?; let mediaCount: Int?
    let gpsKm: Double?; let verify: Verify?; let checklist: [String: Bool]?; let notes: String?
    let media: [Media]?; let user: User?; let rating: RatingItem?
}
struct VehicleRequest: Codable, Hashable, Identifiable {
    let id: String; let type: String; let plate: String; let data: [String: JSONValue]?; let before: [String: JSONValue]?
    let status: String; let createdAt: String?; let userName: String?; let department: String?; let decidedBy: String?; let note: String?
}
struct SOSItem: Codable, Hashable, Identifiable { let id: String; let ts: String?; let lat: Double?; let lng: Double?; let status: String; let userName: String?; let phone: String?; let department: String?; let tc: String?; let plate: String?; let handledBy: String? }
struct PickupRequest: Codable, Hashable, Identifiable { let id: String; let userId: String; let status: String; let createdAt: String?; let plate: String?; let vehicleName: String?; let user: User?; let note: String? }
struct PwRequest: Codable, Hashable, Identifiable { let id: String; let status: String; let createdAt: String?; let note: String?; let phone: String?; let userName: String?; let tc: String?; let userPhone: String?; let department: String? }
struct FeedEvent: Codable, Hashable, Identifiable { let id: String; let type: String; let ts: String?; let message: String?; let userName: String?; let plate: String?; let data: JSONValue? }
struct Overview: Decodable {
    let vehicles: [Vehicle]; let events: [FeedEvent]; let staff: [User]; let appointments: [Appointment]; let handovers: [Handover]
    let vehicleRequests: [VehicleRequest]?; let sos: [SOSItem]?; let ratings: [RatingItem]?; let pickupRequests: [PickupRequest]?; let pwRequests: [PwRequest]?
    let archivedCount: Int?; let archiveDays: Int?; let simOn: Bool?
    let outbox: [OutboxItem]?; let aiEnabled: Bool?
}
struct HandoverStart: Decodable { let id: String?; let pendingApproval: Bool?; let requestId: String? }
struct ReqStatus: Decodable { let status: String; let note: String? }
struct LocResp: Decodable { let gpsKm: Double? }
struct SimResp: Decodable { let on: Bool; let inUse: Int? }
struct PwResolve: Decodable { let password: String?; let userName: String?; let phone: String?; let userPhone: String? }
struct VehicleExtras: Decodable { let history: [Handover]?; let archivedCount: Int?; let allIssues: [VehicleIssue]? }

// MARK: - API istemcisi
struct APIError: LocalizedError { let message: String; var errorDescription: String? { message } }
private struct ServerError: Decodable { let error: String?; let key: String?; let vars: [String: JSONValue]? }

@MainActor
final class API {
    private let kind: String
    var baseURL: String { didSet { UserDefaults.standard.set(baseURL, forKey: kind + "_url") } }
    var token: String? { didSet { UserDefaults.standard.set(token, forKey: kind + "_token") } }
    var onUnauthorized: (() -> Void)?

    /// Varsayılan sunucu: simülatörde bu Mac (localhost); telefonda derlemeyi yapan Mac'in IP adresi
    static func defaultURL(port: Int) -> String {
        #if targetEnvironment(simulator)
        return "http://localhost:\(port)"
        #else
        return BUILD_HOST.isEmpty ? "http://localhost:\(port)" : "http://\(BUILD_HOST):\(port)"
        #endif
    }
    let port: Int
    private var discovering = false
    init(kind: String, port: Int) {
        self.kind = kind
        self.port = port
        let def = API.defaultURL(port: port)
        let saved = UserDefaults.standard.string(forKey: kind + "_url")
        // Telefonda kayıtlı "localhost" adresi işe yaramaz → otomatik adrese geç
        #if targetEnvironment(simulator)
        baseURL = saved ?? def
        #else
        if let saved, !saved.contains("localhost"), !saved.isEmpty { baseURL = saved } else { baseURL = def }
        #endif
        token = UserDefaults.standard.string(forKey: kind + "_token")
    }
    func url(_ path: String) -> URL? {
        let base = baseURL.trimmingCharacters(in: .whitespacesAndNewlines).trimmingCharacters(in: CharacterSet(charactersIn: "/"))
        return URL(string: base + path)
    }
    func raw(_ method: String, _ path: String, json: [String: Any]? = nil, body: Data? = nil, contentType: String? = nil, headers: [String: String] = [:]) async throws -> Data {
        guard let u = url(path) else { throw APIError(message: t("conn_err")) }
        var req = URLRequest(url: u)
        req.httpMethod = method
        req.timeoutInterval = 12
        if let token { req.setValue("Bearer \(token)", forHTTPHeaderField: "Authorization") }
        if let json {
            req.httpBody = try JSONSerialization.data(withJSONObject: json)
            req.setValue("application/json", forHTTPHeaderField: "Content-Type")
        } else if let body {
            req.httpBody = body
            if let contentType { req.setValue(contentType, forHTTPHeaderField: "Content-Type") }
        }
        for (k, v) in headers { req.setValue(v, forHTTPHeaderField: k) }
        let result: (Data, URLResponse)
        do { result = try await URLSession.shared.data(for: req) }
        catch {
            // Sunucuya ulaşılamadı → aynı Wi-Fi'de otomatik ara (Bonjour) ve bir kez daha dene
            if !discovering, let ue = error as? URLError,
               [.cannotConnectToHost, .timedOut, .cannotFindHost, .networkConnectionLost, .dnsLookupFailed, .appTransportSecurityRequiresSecureConnection].contains(ue.code),
               await rediscover() {
                return try await raw(method, path, json: json, body: body, contentType: contentType, headers: headers)
            }
            throw APIError(message: t("conn_err") + " – " + error.localizedDescription)
        }
        let (data, resp) = result
        let code = (resp as? HTTPURLResponse)?.statusCode ?? 0
        if code == 401 && !path.hasPrefix("/api/login") { token = nil; onUnauthorized?() }
        guard (200..<300).contains(code) else {
            let se = try? JSONDecoder().decode(ServerError.self, from: data)
            throw APIError(message: translate(se) ?? "HTTP \(code)")
        }
        return data
    }
    private func translate(_ se: ServerError?) -> String? {
        guard let se else { return nil }
        if let key = se.key {
            let k = "e_" + key
            if t(k) != k {
                var vars: [String: String] = [:]
                for (kk, vv) in se.vars ?? [:] { vars[kk] = kk == "date" ? Fmt.date(vv.text) : vv.text }
                return t(k, vars)
            }
        }
        return se.error
    }
    func decode<T: Decodable>(_ d: Data) throws -> T {
        do { return try JSONDecoder().decode(T.self, from: d) }
        catch { throw APIError(message: "Veri okunamadı: \(error)") }
    }
    func get<T: Decodable>(_ path: String) async throws -> T { try decode(try await raw("GET", path)) }
    func post<T: Decodable>(_ path: String, _ json: [String: Any] = [:]) async throws -> T { try decode(try await raw("POST", path, json: json)) }
    func put<T: Decodable>(_ path: String, _ json: [String: Any] = [:]) async throws -> T { try decode(try await raw("PUT", path, json: json)) }
    /// Yanıtı önemsenmeyen istekler
    func send(_ path: String, _ json: [String: Any] = [:], method: String = "POST") async throws { _ = try await raw(method, path, json: json) }
    func upload(_ path: String, data: Data, contentType: String, meta: [String: Any]) async throws -> Media {
        let metaJSON = String(data: try JSONSerialization.data(withJSONObject: meta), encoding: .utf8) ?? "{}"
        let enc = metaJSON.addingPercentEncoding(withAllowedCharacters: .alphanumerics) ?? "%7B%7D"
        return try decode(try await raw("POST", path, body: data, contentType: contentType, headers: ["X-Meta": enc]))
    }
    /// Ağdaki sunucuyu bulup adresi günceller; bulursa true
    @discardableResult
    func rediscover() async -> Bool {
        // Elle yazılmış internet adresi (https / tünel) varsa yerel ağda arama yapma
        if baseURL.lowercased().hasPrefix("https://") { return false }
        discovering = true
        defer { discovering = false }
        guard let host = await ServerFinder.findHost() else { return false }
        let newURL = "http://\(host):\(port)"
        if newURL == baseURL { return false }
        baseURL = newURL
        return true
    }
    /// Uygulama açılırken: kayıtlı adres çalışmıyorsa sessizce yeniden bul
    func ensureReachable() async {
        if baseURL.lowercased().hasPrefix("https://") { return }
        guard let u = url("/api/config") else { return }
        var req = URLRequest(url: u); req.timeoutInterval = 3
        if (try? await URLSession.shared.data(for: req)) == nil { await rediscover() }
    }
    /// Kullanıcının yazdığı adresi düzeltir: boşluk, sondaki /, eksik http(s)://
    static func normalize(_ raw: String) -> String {
        var s = raw.trimmingCharacters(in: .whitespacesAndNewlines)
        while s.hasSuffix("/") { s.removeLast() }
        if !s.isEmpty && !s.lowercased().hasPrefix("http://") && !s.lowercased().hasPrefix("https://") {
            s = (s.contains("trycloudflare") || !s.contains(":") ? "https://" : "http://") + s
        }
        return s
    }
    /// Kimlik doğrulamalı medya adresi (resim göstermek için)
    func mediaURL(_ path: String) -> URL? { url(path + "?token=" + (token ?? "")) }
}

// MARK: - Biçimlendirme
enum Fmt {
    private static let iso: ISO8601DateFormatter = { let f = ISO8601DateFormatter(); f.formatOptions = [.withInternetDateTime, .withFractionalSeconds]; return f }()
    private static let isoPlain = ISO8601DateFormatter()
    private static let day: DateFormatter = { let f = DateFormatter(); f.dateFormat = "yyyy-MM-dd"; f.locale = Locale(identifier: "en_US_POSIX"); return f }()
    static func parse(_ s: String?) -> Date? {
        guard let s, !s.isEmpty else { return nil }
        if s.count == 10 { return day.date(from: s) }
        return iso.date(from: s) ?? isoPlain.date(from: s)
    }
    static func dayString(_ d: Date) -> String { day.string(from: d) }
    // Biçimlendiriciler pahalıdır: dil + kalıp başına bir kez oluşturulup saklanır
    private static var cache: [String: DateFormatter] = [:]
    private static var numCache: [String: NumberFormatter] = [:]
    private static func fmt(_ pattern: String, _ s: String?) -> String {
        guard let d = parse(s) else { return "—" }
        let key = L.lang + pattern
        let f: DateFormatter
        if let c = cache[key] { f = c } else { f = DateFormatter(); f.locale = L.locale; f.setLocalizedDateFormatFromTemplate(pattern); cache[key] = f }
        return f.string(from: d)
    }
    private static func number(_ digits: Int) -> NumberFormatter {
        let key = L.lang + String(digits)
        if let n = numCache[key] { return n }
        let n = NumberFormatter(); n.numberStyle = .decimal; n.locale = L.locale; n.maximumFractionDigits = digits
        numCache[key] = n; return n
    }
    static func date(_ s: String?) -> String { fmt("dMMMyyyy", s) }
    static func dateTime(_ s: String?) -> String { fmt("dMMMHHmm", s) }
    static func time(_ s: String?) -> String { fmt("HHmm", s) }
    static func ago(_ s: String?) -> String {
        guard let d = parse(s) else { return "—" }
        if rel == nil || relLang != L.lang { rel = RelativeDateTimeFormatter(); rel!.locale = L.locale; rel!.unitsStyle = .short; relLang = L.lang }
        return rel!.localizedString(for: d, relativeTo: Date())
    }
    private static var rel: RelativeDateTimeFormatter?
    private static var relLang = ""
    static func km(_ v: Double?) -> String {
        (number((v ?? 0) < 100 ? 1 : 0).string(from: NSNumber(value: v ?? 0)) ?? "0") + " km"
    }
    static func money(_ v: Double?) -> String {
        (number(0).string(from: NSNumber(value: v ?? 0)) ?? "0") + " ₺"
    }
}
