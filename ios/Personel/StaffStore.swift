// MAKS Personel – veri ve iş mantığı
import Foundation
import CoreLocation
import SwiftUI

// MARK: - Konum (araç sizdeyken sunucuya gönderilir, arka planda da)
@MainActor
final class LocationManager: NSObject, ObservableObject, CLLocationManagerDelegate {
    @Published var last: CLLocation?
    @Published var status: CLAuthorizationStatus = .notDetermined
    var onUpdate: ((CLLocation) -> Void)?
    private let manager = CLLocationManager()

    override init() {
        super.init()
        manager.delegate = self
        manager.desiredAccuracy = kCLLocationAccuracyBest
        manager.distanceFilter = 10
        status = manager.authorizationStatus
    }
    func requestWhenInUse() { manager.requestWhenInUseAuthorization() }
    func requestAlways() { manager.requestAlwaysAuthorization() }
    func start() {
        if let modes = Bundle.main.object(forInfoDictionaryKey: "UIBackgroundModes") as? [String], modes.contains("location") {
            manager.allowsBackgroundLocationUpdates = true
            manager.pausesLocationUpdatesAutomatically = false
            manager.showsBackgroundLocationIndicator = true
        }
        manager.startUpdatingLocation()
    }
    func stop() { manager.stopUpdatingLocation() }
    func requestOnce() { manager.requestLocation() }

    nonisolated func locationManager(_ manager: CLLocationManager, didUpdateLocations locations: [CLLocation]) {
        guard let l = locations.last else { return }
        Task { @MainActor in self.last = l; self.onUpdate?(l) }
    }
    nonisolated func locationManagerDidChangeAuthorization(_ manager: CLLocationManager) {
        let s = manager.authorizationStatus
        Task { @MainActor in self.status = s }
    }
    nonisolated func locationManager(_ manager: CLLocationManager, didFailWithError error: Error) {}
}

// MARK: - Uygulama durumu
@MainActor
final class StaffStore: ObservableObject {
    let api = API(kind: "staff", port: 3000)
    let location = LocationManager()

    @Published var user: User?
    @Published var status: StaffStatus?
    @Published var active: Assignment?
    @Published var notices: [Notice] = []
    @Published var fleet: [Vehicle] = []
    @Published var appointments: [Appointment] = []
    @Published var history: [HistoryItem] = []
    @Published var message: String?
    @Published var verifySkipped = false
    @Published var myTrack: MyTrack?

    private var lastSent = Date.distantPast

    init() {
        api.onUnauthorized = { [weak self] in self?.user = nil }
        location.onUpdate = { [weak self] l in self?.locationChanged(l) }
    }

    var eligible: Bool { status?.eligibility.ok ?? true }

    // Oturum
    func boot() async { await api.ensureReachable(); if api.token != nil { try? await refresh() } }
    private var checked: LoginResponse?
    /// Bilgileri doğrular ama oturumu henüz açmaz (Face ID sorusu araya girebilsin)
    func checkLogin(tc: String, password: String) async throws {
        checked = try await api.post("/api/login/staff", ["tc": tc, "password": password])
    }
    func login(tc: String, password: String) async throws {
        let r: LoginResponse
        if let c = checked { r = c; checked = nil } else { r = try await api.post("/api/login/staff", ["tc": tc, "password": password]) }
        api.token = r.token; verifySkipped = false
        try await refresh()
    }
    func logout() async {
        try? await api.send("/api/logout")
        api.token = nil; user = nil; active = nil; location.stop()
    }
    func refresh() async throws {
        let me: MeResponse = try await api.get("/api/me")
        user = me.user; active = me.activeAssignment; status = me.status
        notices = me.status?.notices ?? []
        updateTracking()
    }
    func forgotPassword(tc: String, phone: String, note: String) async throws {
        try await api.send("/api/password-reset", ["tc": tc, "phone": phone, "note": note])
    }
    func changePassword(current: String, next: String) async throws {
        try await api.send("/api/me/password", ["current": current, "next": next])
    }
    func markNoticesRead() async {
        let ids = notices.map { $0.id }
        notices = []
        try? await api.send("/api/me/notices/read", ["ids": ids])
    }
    func setOnboarded() async { try? await api.send("/api/me/onboarded") }

    // Telefon / e-posta doğrulama (test modunda kod yönetici panelinde görünür)
    func sendCode(_ channel: String) async throws -> VerifySend { try await api.post("/api/me/verify/send", ["channel": channel]) }
    func confirmCode(_ channel: String, code: String) async throws {
        try await api.send("/api/me/verify/confirm", ["channel": channel, "code": code])
        try await refresh()
    }
    func updateContact(email: String, phone: String) async throws {
        try await api.send("/api/me/contact", ["email": email, "phone": phone])
        try await refresh()
    }

    // Yapay zekâ
    func askAI(_ q: String) async throws -> AIAnswer { try await api.post("/api/ai/ask", ["question": q, "lang": L.lang]) }

    // Güzergâh ve izlenen yol
    func loadMyTrack() async { myTrack = try? await api.get("/api/my/track") }
    func saveRoute(destName: String, dest: CLLocationCoordinate2D, coords: [CLLocationCoordinate2D], distanceKm: Double, durationMin: Double) async throws {
        guard let last = coords.last, coords.count > 1 else { throw APIError(message: t("route_fail")) }
        // Sunucu en fazla 2000 nokta saklar: uzun güzergâhları seyrelt
        let step = max(1, coords.count / 1500)
        let pts = stride(from: 0, to: coords.count, by: step).map { [coords[$0].latitude, coords[$0].longitude] } + [[last.latitude, last.longitude]]
        try await api.send("/api/my/route", ["destName": destName, "destLat": dest.latitude, "destLng": dest.longitude, "coords": pts,
                                              "distanceKm": (distanceKm * 10).rounded() / 10, "durationMin": durationMin.rounded()])
        await loadMyTrack()
    }
    func clearRoute() async { try? await api.send("/api/my/route", method: "DELETE"); await loadMyTrack() }

    // Konum takibi
    func updateTracking() {
        if active != nil { location.requestWhenInUse(); location.start() } else { location.stop() }
    }
    private func locationChanged(_ l: CLLocation) {
        guard active != nil, Date().timeIntervalSince(lastSent) >= 8 else { return }
        lastSent = Date()
        var body: [String: Any] = ["lat": l.coordinate.latitude, "lng": l.coordinate.longitude, "accuracy": l.horizontalAccuracy]
        if l.speed >= 0 { body["speed"] = (l.speed * 3.6).rounded() }
        if l.course >= 0 { body["heading"] = l.course }
        Task { [body] in
            if let r: LocResp = try? await api.post("/api/location", body), let km = r.gpsKm { active?.gpsKm = km }
        }
    }
    var currentPosition: [String: Any] {
        guard let l = location.last else { return [:] }
        return ["lat": l.coordinate.latitude, "lng": l.coordinate.longitude, "accuracy": l.horizontalAccuracy]
    }

    // Araçlar
    // Değişmediyse yeniden atama yapma (gereksiz yeniden çizimi önler)
    func loadFleet() async { if let v: [Vehicle] = try? await api.get("/api/vehicles"), v != fleet { fleet = v } }
    func lookup(plate: String) async throws -> Vehicle {
        let q = plate.addingPercentEncoding(withAllowedCharacters: .alphanumerics) ?? plate
        return try await api.get("/api/vehicles/lookup?plate=" + q)
    }
    func plates() async -> [String] {
        struct P: Decodable { let plate: String; let key: String }
        let list: [P] = (try? await api.get("/api/vehicles/plates")) ?? []
        return list.map { $0.key }
    }
    func loadHistory() async { if let h: [HistoryItem] = try? await api.get("/api/my/history") { history = h } }
    func suggestEdit(vehicleId: String, data: [String: Any]) async throws {
        try await api.send("/api/vehicle-requests", ["type": "edit", "vehicleId": vehicleId, "data": data])
    }

    // Puanlama
    func rate(returnHandoverId: String, score: Int, comment: String) async throws {
        try await api.send("/api/ratings", ["returnHandoverId": returnHandoverId, "score": score, "comment": comment])
    }
    func myRatings() async -> MyRatings? { try? await api.get("/api/my/ratings") }

    // Teslim alma / iade
    func startHandover(vehicleId: String, kind: String) async throws -> HandoverStart {
        var body: [String: Any] = ["vehicleId": vehicleId, "kind": kind]
        body.merge(currentPosition) { a, _ in a }
        return try await api.post("/api/handovers", body)
    }
    func pickupStatus(_ id: String) async -> ReqStatus? { try? await api.get("/api/pickup-requests/" + id) }
    func uploadMedia(handoverId: String, data: Data, mime: String, plate: String, kind: String) async throws -> Media {
        let now = ISO8601DateFormatter().string(from: Date())
        var meta: [String: Any] = ["ts": now]
        meta.merge(currentPosition) { a, _ in a }
        var payload = data
        if mime.hasPrefix("image") {
            let pos = location.last.map { String(format: "%@: %.5f, %.5f", t("stamp_loc"), $0.coordinate.latitude, $0.coordinate.longitude) } ?? t("stamp_noloc")
            payload = stampPhoto(data, lines: ["MAKS Filo · \(plate) · \(kind == "pickup" ? t("pickup") : t("return_t"))", Fmt.dateTime(now), pos, user?.name ?? ""])
        }
        return try await api.upload("/api/handovers/\(handoverId)/media", data: payload, contentType: mime, meta: meta)
    }
    struct CompleteResp: Decodable { let tripKm: Double?; let km: Double? }
    /// km: nil → iadede sunucu GPS ile otomatik hesaplar (alış km + gidilen km)
    @discardableResult
    func complete(handoverId: String, km: Double?, fuel: Int, checklist: [String: Bool], notes: String, verifyMethod: String, code: String, needsMaintenance: Bool) async throws -> CompleteResp {
        var body: [String: Any] = ["km": km.map { $0 as Any } ?? "auto", "fuel": fuel, "checklist": checklist, "notes": notes,
                                   "verify": ["method": verifyMethod, "code": code], "needsMaintenance": needsMaintenance]
        body.merge(currentPosition) { a, _ in a }
        let r: CompleteResp = try await api.post("/api/handovers/\(handoverId)/complete", body)
        try await refresh()
        return r
    }
    func cancelHandover(_ id: String) async { try? await api.send("/api/handovers/\(id)/cancel") }

    // Randevu
    func loadAppointments() async { if let a: [Appointment] = try? await api.get("/api/appointments/mine") { appointments = a } }
    func createAppointment(date: Date, start: Date, end: Date, purpose: String, destination: String) async throws {
        let hm = DateFormatter(); hm.dateFormat = "HH:mm"; hm.locale = Locale(identifier: "en_US_POSIX")
        try await api.send("/api/appointments", ["date": Fmt.dayString(date), "start": hm.string(from: start), "end": hm.string(from: end),
                                                 "purpose": purpose, "destination": destination])
        await loadAppointments()
    }
    func cancelAppointment(_ id: String) async throws { try await api.send("/api/appointments/\(id)/cancel"); await loadAppointments() }

    // SOS
    func sendSOS() async -> Bool {
        location.requestOnce()
        do { try await api.send("/api/sos", currentPosition); return true } catch { return false }
    }
}
