// MAKS Personel – telefon ve e-posta doğrulama, iletişim bilgisi düzenleme
import SwiftUI

struct VerifyView: View {
    @EnvironmentObject var store: StaffStore
    var asSheet = false
    @Environment(\.dismiss) private var dismiss
    @State private var showEdit = false

    var body: some View {
        NavigationStack {
            ScrollView {
                VStack(alignment: .leading, spacing: 16) {
                    HStack(spacing: 12) {
                        Image(systemName: "checkmark.shield.fill").font(.largeTitle).foregroundStyle(Color.brand)
                        Text(t("verify_title")).font(.system(.title2, design: .serif).bold())
                    }
                    Text(t("verify_text")).foregroundStyle(.secondary)
                    VerifyRow(channel: "phone", label: t("v_phone"), value: store.user?.phone, ok: store.user?.phoneVerified ?? false)
                    VerifyRow(channel: "email", label: t("v_email"), value: store.user?.email, ok: store.user?.emailVerified ?? false)
                    InfoStrip(icon: "info.circle", text: t("test_mode_note"), color: .orange)
                    HStack {
                        Button { showEdit = true } label: { Label(t("edit_contact"), systemImage: "square.and.pencil") }.buttonStyle(.bordered)
                        Spacer()
                        Button(asSheet ? t("close") : t("later")) { if asSheet { dismiss() } else { store.verifySkipped = true } }.buttonStyle(.bordered)
                    }
                }
                .padding(20)
            }
            .background(Color(.systemGroupedBackground))
            .navigationTitle(t("contact_info")).navigationBarTitleDisplayMode(.inline)
            .toolbar {
                if !asSheet { ToolbarItem(placement: .topBarTrailing) { Button(t("m_logout")) { Task { await store.logout() } } } }
            }
            .sheet(isPresented: $showEdit) { ContactEditSheet() }
            .onChange(of: store.user?.isVerified) { _, v in if v == true && asSheet { dismiss() } }
        }
    }
}

struct VerifyRow: View {
    @EnvironmentObject var store: StaffStore
    let channel: String
    let label: String
    let value: String?
    let ok: Bool
    @State private var code = ""
    @State private var info: String?
    @State private var error: String?
    @State private var wait = 0
    @State private var busy = false

    var body: some View {
        VStack(alignment: .leading, spacing: 12) {
            HStack(spacing: 12) {
                Image(systemName: channel == "phone" ? "phone.fill" : "envelope.fill").foregroundStyle(Color.brand)
                    .frame(width: 40, height: 40).background(Color.brand.opacity(0.12)).clipShape(RoundedRectangle(cornerRadius: 11))
                VStack(alignment: .leading, spacing: 2) {
                    Text(label).font(.headline)
                    Text(value ?? "—").font(.subheadline).foregroundStyle(.secondary).lineLimit(1).truncationMode(.middle)
                        .environment(\.layoutDirection, .leftToRight)
                }
                Spacer(minLength: 6)
                Badge(text: ok ? t("verified") : t("not_verified"), color: ok ? .green : .orange)
            }
            if !ok {
                HStack {
                    Button { Task { await send() } } label: { Text(wait > 0 ? t("resend_in", ["sec": "\(wait)"]) : t("send_code")) }
                        .buttonStyle(.bordered).disabled(wait > 0 || busy)
                    if let info { Text(info).font(.caption).foregroundStyle(.secondary) }
                }
                HStack {
                    TextField(t("code_ph6"), text: $code).keyboardType(.numberPad).textContentType(.oneTimeCode)
                        .font(.title3.monospacedDigit()).textFieldStyle(.roundedBorder)
                        .onChange(of: code) { _, v in code = String(v.filter(\.isNumber).prefix(6)) }
                    Button(t("confirm_code")) { Task { await confirm() } }.buttonStyle(.borderedProminent).disabled(code.count != 6 || busy)
                }
                if let error { Text(error).font(.footnote).foregroundStyle(.red) }
            }
        }
        .padding(16)
        .background(ok ? Color.green.opacity(0.08) : Color(.secondarySystemGroupedBackground))
        .clipShape(RoundedRectangle(cornerRadius: 18))
        .overlay(RoundedRectangle(cornerRadius: 18).stroke(ok ? Color.green.opacity(0.5) : Color.secondary.opacity(0.25), style: StrokeStyle(lineWidth: 1.2, dash: ok ? [] : [5, 4])))
    }

    private func send() async {
        busy = true; error = nil
        do {
            let r = try await store.sendCode(channel)
            info = t("code_sent", ["to": r.to ?? (value ?? ""), "n": "\(r.remainingToday ?? 0)"])
            startCountdown(r.cooldown ?? 60)
        } catch { self.error = error.localizedDescription }
        busy = false
    }
    private func confirm() async {
        busy = true; error = nil
        do { try await store.confirmCode(channel, code: code); code = "" } catch { self.error = error.localizedDescription }
        busy = false
    }
    private func startCountdown(_ sec: Int) {
        wait = sec
        Task { while wait > 0 { try? await Task.sleep(nanoseconds: 1_000_000_000); wait -= 1 } }
    }
}

struct ContactEditSheet: View {
    @EnvironmentObject var store: StaffStore
    @Environment(\.dismiss) private var dismiss
    @State private var phone = ""
    @State private var email = ""
    @State private var error: String?
    var body: some View {
        NavigationStack {
            Form {
                Section {
                    TextField("+90 5xx xxx xx xx", text: $phone).keyboardType(.phonePad).textContentType(.telephoneNumber)
                    TextField("ad.soyad@maks.com.tr", text: $email).keyboardType(.emailAddress).textContentType(.emailAddress).textInputAutocapitalization(.never).autocorrectionDisabled()
                } footer: { Text(t("verify_needed_banner")) }
                if let error { Section { Text(error).foregroundStyle(.red) } }
            }
            .navigationTitle(t("edit_contact")).navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .cancellationAction) { Button(t("cancel")) { dismiss() } }
                ToolbarItem(placement: .confirmationAction) {
                    Button(t("save")) { Task { do { try await store.updateContact(email: email, phone: phone); dismiss() } catch { self.error = error.localizedDescription } } }
                }
            }
            .onAppear { phone = store.user?.phone ?? ""; email = store.user?.email ?? "" }
        }
    }
}
