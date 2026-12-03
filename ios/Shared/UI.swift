// MAKS Filo – ortak arayüz parçaları
import SwiftUI
import UIKit
import VisionKit
import CoreNFC
import CoreImage.CIFilterBuiltins

extension Color {
    static let brand = Color(red: 0.06, green: 0.37, blue: 0.18)      // #0f5e2e
    static let brandDark = Color(red: 0.04, green: 0.27, blue: 0.14)  // #0a4523
    static let gold = Color(red: 0.83, green: 0.65, blue: 0.16)       // #d4a52a
}

// MARK: - Türk plakası görünümü
struct PlateView: View {
    let plate: String
    var large = false
    var body: some View {
        let w: CGFloat = large ? 22 : 15
        Text(plate)
            .font(.system(size: large ? 26 : 15, weight: .heavy))
            .foregroundStyle(.black)
            .lineLimit(1).fixedSize()
            .padding(.vertical, large ? 5 : 2)
            .padding(.leading, w + (large ? 10 : 6))
            .padding(.trailing, large ? 12 : 7)
            .background(alignment: .leading) {
                ZStack(alignment: .bottom) {
                    Color(red: 0.12, green: 0.31, blue: 0.66)
                    Text("TR").font(.system(size: large ? 10 : 7, weight: .bold)).foregroundStyle(.white).padding(.bottom, 3)
                }.frame(width: w)
            }
            .background(Color.white)
            .clipShape(RoundedRectangle(cornerRadius: 5))
            .overlay(RoundedRectangle(cornerRadius: 5).stroke(Color.black, lineWidth: 2))
            .environment(\.layoutDirection, .leftToRight)
    }
}

// MARK: - Rozetler
struct Badge: View {
    let text: String
    var color: Color = .gray
    var body: some View {
        // Gri rozetler koyu modda da okunur olsun: yazı ana renkte, zemin belirgin
        let neutral = color == .gray
        Text(text).font(.caption.weight(.semibold)).lineLimit(1)
            .padding(.horizontal, 8).padding(.vertical, 3)
            .foregroundStyle(neutral ? Color.primary : color)
            .background(neutral ? Color(.tertiarySystemFill) : color.opacity(0.18)).clipShape(Capsule())
            .overlay(Capsule().stroke(neutral ? Color.primary.opacity(0.18) : .clear))
    }
}
func statusText(_ s: String) -> String { ["musait": t("available"), "kullanimda": t("in_use"), "bakimda": t("maintenance")][s] ?? s }
func statusColor(_ s: String) -> Color { s == "musait" ? .green : (s == "kullanimda" ? .blue : .orange) }
func statusBadge(_ s: String) -> Badge { Badge(text: statusText(s), color: statusColor(s)) }
/// Vites rozeti (koyu modda da görünür)
func gearBadge(_ g: String?) -> Badge { Badge(text: g.map { "⚙︎ " + t($0) } ?? "—", color: g == "Otomatik" ? .indigo : .gray) }
func daysBadge(_ d: Int?) -> Badge {
    guard let d else { return Badge(text: "—") }
    if d < 0 { return Badge(text: t("d_late", ["n": "\(-d)"]), color: .red) }
    if d <= 30 { return Badge(text: t("d_left", ["n": "\(d)"]), color: .orange) }
    return Badge(text: t("d_days", ["n": "\(d)"]), color: .green)
}
struct Stars: View {
    let value: Double
    var size: CGFloat = 14
    var body: some View {
        HStack(spacing: 1) {
            ForEach(1...5, id: \.self) { i in
                Image(systemName: Double(i) <= value.rounded() ? "star.fill" : "star")
                    .font(.system(size: size)).foregroundStyle(Double(i) <= value.rounded() ? Color.gold : Color.gray.opacity(0.5))
            }
        }.environment(\.layoutDirection, .leftToRight)
    }
}

// MARK: - Uyarı şeridi
struct InfoStrip: View {
    let icon: String
    let text: String
    var color: Color = .orange
    var body: some View {
        HStack(alignment: .top, spacing: 10) {
            Image(systemName: icon).foregroundStyle(color)
            Text(text).font(.subheadline).frame(maxWidth: .infinity, alignment: .leading)
        }
        .padding(12)
        .background(color.opacity(0.12))
        .clipShape(RoundedRectangle(cornerRadius: 12))
    }
}

// MARK: - Logo rozeti (giriş ekranları)
struct LogoBadge: View {
    var size: CGFloat = 110
    var body: some View {
        Image("Logo").resizable().scaledToFit()
            .padding(size * 0.08)
            .frame(width: size, height: size)
            .background(Color.white)
            .clipShape(RoundedRectangle(cornerRadius: size * 0.26))
            .shadow(color: .black.opacity(0.18), radius: 12, y: 6)
    }
}
/// Temaya göre değişen giriş arka planı
struct LoginBackground: View {
    @Environment(\.colorScheme) private var scheme
    var body: some View {
        LinearGradient(colors: scheme == .dark ? [Color(red: 0.05, green: 0.09, blue: 0.07), Color(red: 0.02, green: 0.06, blue: 0.04)]
                                               : [Color(red: 0.97, green: 0.98, blue: 0.97), Color(red: 0.88, green: 0.94, blue: 0.90)],
                       startPoint: .topLeading, endPoint: .bottomTrailing)
            .overlay(alignment: .topLeading) { RadialGradient(colors: [Color.gold.opacity(0.20), .clear], center: .topLeading, startRadius: 0, endRadius: 320) }
            .overlay(alignment: .bottomTrailing) { RadialGradient(colors: [Color.brand.opacity(0.24), .clear], center: .bottomTrailing, startRadius: 0, endRadius: 360) }
            .ignoresSafeArea()
    }
}

// MARK: - QR kod üretici (araç etiketi)
private var qrCache: [String: UIImage] = [:]
private let ciContext = CIContext()
func qrImage(_ text: String) -> UIImage? {
    if let c = qrCache[text] { return c }
    let f = CIFilter.qrCodeGenerator()
    f.message = Data(text.utf8)
    f.correctionLevel = "M"
    guard let out = f.outputImage?.transformed(by: CGAffineTransform(scaleX: 12, y: 12)),
          let cg = ciContext.createCGImage(out, from: out.extent) else { return nil }
    let img = UIImage(cgImage: cg)
    qrCache[text] = img
    return img
}

// MARK: - Canlı tarayıcı (QR kod / plaka metni) – VisionKit
struct LiveScanner: UIViewControllerRepresentable {
    enum Mode { case qr, text }
    let mode: Mode
    /// Bulunan değeri ver; true dönerse tarama durur
    let onFound: (String) -> Bool

    static var available: Bool { DataScannerViewController.isSupported && DataScannerViewController.isAvailable }

    func makeUIViewController(context: Context) -> DataScannerViewController {
        let types: Set<DataScannerViewController.RecognizedDataType> = mode == .qr ? [.barcode(symbologies: [.qr])] : [.text()]
        let vc = DataScannerViewController(recognizedDataTypes: types, qualityLevel: .balanced, recognizesMultipleItems: true,
                                           isHighFrameRateTrackingEnabled: false, isHighlightingEnabled: true)
        vc.delegate = context.coordinator
        DispatchQueue.main.async { try? vc.startScanning() }
        return vc
    }
    func updateUIViewController(_ uiViewController: DataScannerViewController, context: Context) {}
    static func dismantleUIViewController(_ uiViewController: DataScannerViewController, coordinator: Coordinator) { uiViewController.stopScanning() }
    func makeCoordinator() -> Coordinator { Coordinator(onFound: onFound) }

    @MainActor final class Coordinator: NSObject, DataScannerViewControllerDelegate {
        let onFound: (String) -> Bool
        var done = false
        init(onFound: @escaping (String) -> Bool) { self.onFound = onFound }
        func dataScanner(_ dataScanner: DataScannerViewController, didAdd addedItems: [RecognizedItem], allItems: [RecognizedItem]) { handle(allItems, dataScanner) }
        func dataScanner(_ dataScanner: DataScannerViewController, didUpdate updatedItems: [RecognizedItem], allItems: [RecognizedItem]) { handle(allItems, dataScanner) }
        private func handle(_ items: [RecognizedItem], _ scanner: DataScannerViewController) {
            guard !done else { return }
            for item in items {
                var value: String?
                switch item {
                case .barcode(let b): value = b.payloadStringValue
                case .text(let tx): value = tx.transcript
                @unknown default: value = nil
                }
                if let value, onFound(value) { done = true; scanner.stopScanning(); return }
            }
        }
    }
}

// MARK: - NFC okuma (araç etiketi) – CoreNFC
final class NFCReader: NSObject, NFCNDEFReaderSessionDelegate {
    private var session: NFCNDEFReaderSession?
    private var completion: ((String?) -> Void)?
    static var available: Bool { NFCNDEFReaderSession.readingAvailable }

    func read(prompt: String, completion: @escaping (String?) -> Void) {
        self.completion = completion
        session = NFCNDEFReaderSession(delegate: self, queue: nil, invalidateAfterFirstRead: true)
        session?.alertMessage = prompt
        session?.begin()
    }
    func readerSession(_ session: NFCNDEFReaderSession, didDetectNDEFs messages: [NFCNDEFMessage]) {
        var found: String?
        for m in messages {
            for r in m.records {
                let (txt, _) = r.wellKnownTypeTextPayload()
                if let txt { found = txt }
                else if let s = String(data: r.payload, encoding: .utf8), let range = s.range(of: "MAKS-P:") { found = String(s[range.lowerBound...]) }
            }
        }
        finish(found)
    }
    func readerSession(_ session: NFCNDEFReaderSession, didInvalidateWithError error: Error) { finish(nil) }
    private func finish(_ value: String?) {
        DispatchQueue.main.async { [weak self] in self?.completion?(value); self?.completion = nil }
    }
}

// MARK: - NFC yazma (yönetici: araç etiketine kod yazar)
final class NFCWriter: NSObject, NFCNDEFReaderSessionDelegate {
    private var session: NFCNDEFReaderSession?
    private var text = ""
    private var completion: ((Bool, String?) -> Void)?

    func write(_ text: String, prompt: String, completion: @escaping (Bool, String?) -> Void) {
        self.text = text; self.completion = completion
        session = NFCNDEFReaderSession(delegate: self, queue: nil, invalidateAfterFirstRead: false)
        session?.alertMessage = prompt
        session?.begin()
    }
    func readerSession(_ session: NFCNDEFReaderSession, didDetectNDEFs messages: [NFCNDEFMessage]) {}
    func readerSession(_ session: NFCNDEFReaderSession, didDetect tags: [NFCNDEFTag]) {
        guard let tag = tags.first else { return }
        session.connect(to: tag) { error in
            if let error { session.invalidate(errorMessage: error.localizedDescription); return }
            tag.queryNDEFStatus { status, _, error in
                guard error == nil, status == .readWrite,
                      let payload = NFCNDEFPayload.wellKnownTypeTextPayload(string: self.text, locale: Locale(identifier: "en")) else {
                    session.invalidate(errorMessage: "NFC"); return
                }
                tag.writeNDEF(NFCNDEFMessage(records: [payload])) { error in
                    if let error { session.invalidate(errorMessage: error.localizedDescription); self.finish(false, error.localizedDescription) }
                    else { session.alertMessage = t("write_ok"); session.invalidate(); self.finish(true, nil) }
                }
            }
        }
    }
    func readerSession(_ session: NFCNDEFReaderSession, didInvalidateWithError error: Error) { finish(false, error.localizedDescription) }
    private func finish(_ ok: Bool, _ msg: String?) {
        DispatchQueue.main.async { [weak self] in self?.completion?(ok, msg); self?.completion = nil }
    }
}

// MARK: - Kamera (foto / video)
struct CameraPicker: UIViewControllerRepresentable {
    var video = false
    let onPick: (Data, String) -> Void
    @Environment(\.dismiss) private var dismiss
    static var available: Bool { UIImagePickerController.isSourceTypeAvailable(.camera) }

    func makeUIViewController(context: Context) -> UIImagePickerController {
        let p = UIImagePickerController()
        p.sourceType = .camera
        p.delegate = context.coordinator
        if video { p.mediaTypes = ["public.movie"]; p.videoQuality = .typeMedium; p.videoMaximumDuration = 60 }
        return p
    }
    func updateUIViewController(_ uiViewController: UIImagePickerController, context: Context) {}
    func makeCoordinator() -> Coordinator { Coordinator(self) }

    final class Coordinator: NSObject, UIImagePickerControllerDelegate, UINavigationControllerDelegate {
        let parent: CameraPicker
        init(_ parent: CameraPicker) { self.parent = parent }
        func imagePickerController(_ picker: UIImagePickerController, didFinishPickingMediaWithInfo info: [UIImagePickerController.InfoKey: Any]) {
            if let img = info[.originalImage] as? UIImage, let d = img.jpegData(compressionQuality: 0.85) { parent.onPick(d, "image/jpeg") }
            else if let url = info[.mediaURL] as? URL, let d = try? Data(contentsOf: url) { parent.onPick(d, "video/quicktime") }
            parent.dismiss()
        }
        func imagePickerControllerDidCancel(_ picker: UIImagePickerController) { parent.dismiss() }
    }
}

// MARK: - Fotoğrafa zaman + konum damgası
func stampPhoto(_ data: Data, lines: [String]) -> Data {
    guard let img = UIImage(data: data) else { return data }
    let maxSide: CGFloat = 1920
    let scale = min(1, maxSide / max(img.size.width, img.size.height))
    let size = CGSize(width: img.size.width * scale, height: img.size.height * scale)
    let renderer = UIGraphicsImageRenderer(size: size)
    let out = renderer.image { _ in
        img.draw(in: CGRect(origin: .zero, size: size))
        let fs = max(16, size.width / 45)
        let h = fs * 1.35 * CGFloat(lines.count) + fs
        UIColor(red: 0.02, green: 0.2, blue: 0.1, alpha: 0.72).setFill()
        UIRectFill(CGRect(x: 0, y: size.height - h, width: size.width, height: h))
        UIColor(red: 0.83, green: 0.65, blue: 0.16, alpha: 1).setFill()
        UIRectFill(CGRect(x: 0, y: size.height - h, width: 6, height: h))
        let attrs: [NSAttributedString.Key: Any] = [.font: UIFont.systemFont(ofSize: fs, weight: .semibold), .foregroundColor: UIColor.white]
        for (i, l) in lines.enumerated() {
            (l as NSString).draw(at: CGPoint(x: fs * 0.8, y: size.height - h + fs * 0.5 + fs * 1.3 * CGFloat(i)), withAttributes: attrs)
        }
    }
    return out.jpegData(compressionQuality: 0.85) ?? data
}

// MARK: - Kart görünümü
struct CardBox<Content: View>: View {
    @ViewBuilder var content: Content
    var body: some View {
        VStack(alignment: .leading, spacing: 10) { content }
            .padding(16)
            .frame(maxWidth: .infinity, alignment: .leading)
            .background(Color(.secondarySystemGroupedBackground))
            .clipShape(RoundedRectangle(cornerRadius: 16))
    }
}

// MARK: - Küçük yardımcılar
func initials(_ name: String) -> String {
    name.split(separator: " ").prefix(2).compactMap { $0.first.map { String($0) } }.joined().uppercased()
}
func apptColor(_ s: String) -> Color {
    let map: [String: Color] = ["pending": .orange, "approved": .green, "rejected": .red, "no_show": .red, "used": .blue]
    return map[s] ?? .gray
}
