// MAKS Personel – müsait araçlar: arama, filtre, GPS haritası, konumum ve güzergâh oluşturma
import SwiftUI
import MapKit
import CoreLocation

struct FleetView: View {
    @EnvironmentObject var store: StaffStore
    @Binding var showSOS: Bool
    @State private var mode = 0 // 0 liste, 1 harita
    @State private var query = ""
    @State private var gear = ""
    @State private var fuel = ""
    @State private var sortNear = true
    @State private var selected: Vehicle?
    @State private var showRoute = false

    private var me: CLLocation? { store.location.last }
    private func distance(_ v: Vehicle) -> Double? {
        guard let me, let l = v.lastLocation else { return nil }
        return me.distance(from: CLLocation(latitude: l.lat, longitude: l.lng)) / 1000
    }
    /// Sunucu personele yalnızca müsait araçları (ve kendi aracını) gönderir
    private var list: [Vehicle] {
        let q = query.lowercased().replacingOccurrences(of: " ", with: "")
        return store.fleet.filter { v in
            (q.isEmpty || (v.plate + v.brand + v.model).lowercased().replacingOccurrences(of: " ", with: "").contains(q))
                && (gear.isEmpty || v.transmission == gear) && (fuel.isEmpty || v.fuelType == fuel)
        }
        .sorted { a, b in
            if a.inUseByMe == true { return true }
            if b.inUseByMe == true { return false }
            if sortNear, let da = distance(a), let db = distance(b) { return da < db }
            return a.plate < b.plate
        }
    }
    private var fuels: [String] { Array(Set(store.fleet.compactMap { $0.fuelType })).sorted() }

    var body: some View {
        NavigationStack {
            VStack(spacing: 10) {
                Picker("", selection: $mode) { Text(t("view_list")).tag(0); Text(t("view_map")).tag(1) }.pickerStyle(.segmented)
                filters
                if mode == 0 { listView } else { FleetMap(vehicles: list, onSelect: { v in Task { selected = try? await store.lookup(plate: v.plate) } }) }
            }
            .padding(.horizontal)
            .navigationTitle(t("fleet_t"))
            .searchable(text: $query, prompt: t("search_vehicle"))
            .toolbar {
                SOSToolbar(showSOS: $showSOS)
                ToolbarItem(placement: .topBarLeading) { Button { showRoute = true } label: { Label(t("route_title"), systemImage: "point.topleft.down.to.point.bottomright.curvepath.fill") } }
            }
            .navigationDestination(item: $selected) { v in VehicleScreen(vehicle: v) }
            .sheet(isPresented: $showRoute) { RoutePlannerView() }
            .onAppear { store.location.requestWhenInUse(); store.location.requestOnce() }
            .task {
                // Konumlar canlı değişsin: 5 sn'de bir yenile
                while !Task.isCancelled { await store.loadFleet(); try? await Task.sleep(nanoseconds: 8_000_000_000) }
            }
        }
    }

    private var filters: some View {
        VStack(alignment: .leading, spacing: 6) {
            ScrollView(.horizontal, showsIndicators: false) {
                HStack(spacing: 8) {
                    Menu { Picker("", selection: $gear) { Text(t("any_gear")).tag(""); Text(t("Otomatik")).tag("Otomatik"); Text(t("Manuel")).tag("Manuel") } }
                        label: { chip(gear.isEmpty ? t("any_gear") : t(gear), on: !gear.isEmpty, icon: "gearshape") }
                    Menu { Picker("", selection: $fuel) { Text(t("any_fuel")).tag(""); ForEach(fuels, id: \.self) { Text(t($0)).tag($0) } } }
                        label: { chip(fuel.isEmpty ? t("any_fuel") : t(fuel), on: !fuel.isEmpty, icon: "fuelpump") }
                    Button { sortNear.toggle() } label: { chip(sortNear ? t("sort_near") : t("sort_plate"), on: sortNear, icon: "arrow.up.arrow.down") }
                }
            }
            Text(t("only_available")).font(.caption).foregroundStyle(.secondary)
        }
    }
    private func chip(_ text: String, on: Bool, icon: String) -> some View {
        Label(text, systemImage: icon).font(.subheadline.weight(.semibold))
            .padding(.horizontal, 12).padding(.vertical, 7)
            .foregroundStyle(on ? Color.white : Color.primary)
            .background(on ? Color.brand : Color(.secondarySystemGroupedBackground)).clipShape(Capsule())
            .overlay(Capsule().stroke(Color.secondary.opacity(on ? 0 : 0.3)))
    }
    @ViewBuilder private var listView: some View {
        if list.isEmpty {
            ContentUnavailableView(t("no_results"), systemImage: "car.side")
        } else {
            List(list) { v in
                Button { Task { selected = try? await store.lookup(plate: v.plate) } } label: { FleetRow(v: v, distanceKm: distance(v)) }
                    .buttonStyle(.plain)
            }
            .listStyle(.plain)
            .refreshable { await store.loadFleet() }
        }
    }
}

// MARK: - Harita: müsait araçlar + konumum + izlenen yol + planlanan güzergâh
struct FleetMap: View {
    @EnvironmentObject var store: StaffStore
    let vehicles: [Vehicle]
    let onSelect: (Vehicle) -> Void
    @State private var camera: MapCameraPosition = .userLocation(fallback: .automatic)
    @State private var selectedId: String?

    var body: some View {
        ZStack(alignment: .bottom) {
            Map(position: $camera, selection: $selectedId) {
                UserAnnotation()
                ForEach(vehicles.filter { $0.lastLocation != nil }) { v in
                    Annotation(v.plate, coordinate: CLLocationCoordinate2D(latitude: v.lastLocation!.lat, longitude: v.lastLocation!.lng)) {
                        CarPin(status: v.inUseByMe == true ? "kullanimda" : v.status).scaleEffect(selectedId == v.id ? 1.25 : 1)
                    }
                    .tag(v.id)
                }
                if let tr = store.myTrack?.track, tr.count > 1 {
                    MapPolyline(coordinates: tr.map { CLLocationCoordinate2D(latitude: $0[0], longitude: $0[1]) }).stroke(Color.gold, lineWidth: 5)
                }
                if let r = store.myTrack?.route, let c = r.coords, c.count > 1 {
                    MapPolyline(coordinates: c.map { CLLocationCoordinate2D(latitude: $0[0], longitude: $0[1]) })
                        .stroke(Color.brand, style: StrokeStyle(lineWidth: 5, lineCap: .round, dash: [10, 8]))
                    if let lat = r.destLat, let lng = r.destLng { Marker(r.destName ?? t("planned_route"), systemImage: "flag.checkered", coordinate: .init(latitude: lat, longitude: lng)).tint(Color.brand) }
                }
            }
            .mapControls { MapUserLocationButton(); MapCompass(); MapScaleView() }
            .clipShape(RoundedRectangle(cornerRadius: 18))
            if let v = vehicles.first(where: { $0.id == selectedId }) {
                CardBox {
                    HStack { PlateView(plate: v.plate); Text("\(v.brand) \(v.model)").bold().lineLimit(1); Spacer(); statusBadge(v.status) }
                    HStack(spacing: 6) { gearBadge(v.transmission); if let f = v.fuelType { Badge(text: t(f)) } }
                    Button { onSelect(v) } label: { Text(t("open_vehicle")).bold().frame(maxWidth: .infinity) }.buttonStyle(.borderedProminent)
                }
                .padding(10).shadow(radius: 6)
            }
        }
        .task { await store.loadMyTrack() }
    }
}

// MARK: - Güzergâh oluşturma (Apple Haritalar yol tarifi)
struct RoutePlannerView: View {
    @EnvironmentObject var store: StaffStore
    @Environment(\.dismiss) private var dismiss
    @State private var search = ""
    @State private var results: [MKMapItem] = []
    @State private var dest: MKMapItem?
    @State private var route: MKRoute?
    @State private var camera: MapCameraPosition = .userLocation(fallback: .automatic)
    @State private var error: String?
    @State private var info: String?
    @State private var busy = false

    var body: some View {
        NavigationStack {
            VStack(spacing: 10) {
                HStack {
                    TextField(t("route_dest"), text: $search).textFieldStyle(.roundedBorder).submitLabel(.search).onSubmit { Task { await find() } }
                    Button { Task { await find() } } label: { Image(systemName: "magnifyingglass") }.buttonStyle(.bordered)
                }
                if !results.isEmpty && dest == nil {
                    List(results, id: \.self) { item in
                        Button { Task { await choose(item) } } label: {
                            VStack(alignment: .leading) { Text(item.name ?? "—").bold(); Text(item.placemark.title ?? "").font(.caption).foregroundStyle(.secondary) }
                        }
                    }
                    .listStyle(.plain).frame(maxHeight: 220)
                }
                MapReader { proxy in
                    Map(position: $camera) {
                        UserAnnotation()
                        if let d = dest { Marker(d.name ?? "", systemImage: "flag.checkered", coordinate: d.placemark.coordinate).tint(Color.brand) }
                        if let r = route { MapPolyline(r.polyline).stroke(Color.brand, lineWidth: 6) }
                        if route == nil, let saved = store.myTrack?.route?.coords, saved.count > 1 {
                            MapPolyline(coordinates: saved.map { CLLocationCoordinate2D(latitude: $0[0], longitude: $0[1]) }).stroke(Color.brand.opacity(0.6), style: StrokeStyle(lineWidth: 5, dash: [10, 8]))
                        }
                    }
                    .mapControls { MapUserLocationButton(); MapCompass() }
                    .onTapGesture { p in
                        // Haritada hedefe dokunarak da seçilebilir
                        if let c = proxy.convert(p, from: .local) { Task { await choose(MKMapItem(placemark: MKPlacemark(coordinate: c))) } }
                    }
                }
                .clipShape(RoundedRectangle(cornerRadius: 16))
                Text(t("route_tap")).font(.caption).foregroundStyle(.secondary)
                if let r = route {
                    Text(t("route_info", ["km": String(format: "%.1f", r.distance / 1000), "min": "\(Int(r.expectedTravelTime / 60))"])).font(.headline)
                }
                if let info { InfoStrip(icon: "checkmark.circle", text: info, color: .green) }
                if let error { InfoStrip(icon: "exclamationmark.triangle", text: error, color: .red) }
                HStack {
                    Button(role: .destructive) { Task { await store.clearRoute(); route = nil; dest = nil; info = nil } } label: { Text(t("route_clear")).frame(maxWidth: .infinity) }
                        .buttonStyle(.bordered)
                    Button { Task { await save() } } label: { HStack { if busy { ProgressView().tint(.white) }; Text(t("route_save")).bold() }.frame(maxWidth: .infinity) }
                        .buttonStyle(.borderedProminent).disabled(route == nil || busy)
                }
            }
            .padding()
            .navigationTitle(t("route_title")).navigationBarTitleDisplayMode(.inline)
            .toolbar { ToolbarItem(placement: .cancellationAction) { Button(t("close")) { dismiss() } } }
            .onAppear { store.location.requestWhenInUse(); store.location.requestOnce() }
            .task { await store.loadMyTrack() }
        }
    }

    private func find() async {
        let q = search.trimmingCharacters(in: .whitespaces); guard !q.isEmpty else { return }
        error = nil; dest = nil; route = nil
        let req = MKLocalSearch.Request(); req.naturalLanguageQuery = q
        if let l = store.location.last { req.region = MKCoordinateRegion(center: l.coordinate, latitudinalMeters: 60_000, longitudinalMeters: 60_000) }
        results = (try? await MKLocalSearch(request: req).start().mapItems) ?? []
        if results.isEmpty { error = t("no_results") }
    }
    private func choose(_ item: MKMapItem) async {
        dest = item; results = []; error = nil; info = nil
        guard store.location.last != nil else { error = t("need_location"); return }
        let req = MKDirections.Request()
        req.source = .forCurrentLocation(); req.destination = item; req.transportType = .automobile
        do {
            let r = try await MKDirections(request: req).calculate()
            route = r.routes.first
            if let rect = route?.polyline.boundingMapRect { camera = .rect(rect.insetBy(dx: -rect.width * 0.15, dy: -rect.height * 0.15)) }
        } catch { self.error = t("route_fail") }
    }
    private func save() async {
        guard let r = route, let d = dest else { return }
        busy = true; error = nil
        let n = r.polyline.pointCount
        var pts = [CLLocationCoordinate2D](repeating: kCLLocationCoordinate2DInvalid, count: n)
        r.polyline.getCoordinates(&pts, range: NSRange(location: 0, length: n))
        do {
            try await store.saveRoute(destName: d.name ?? search, dest: d.placemark.coordinate, coords: pts, distanceKm: r.distance / 1000, durationMin: r.expectedTravelTime / 60)
            info = t("route_saved")
        } catch { self.error = error.localizedDescription }
        busy = false
    }
}
