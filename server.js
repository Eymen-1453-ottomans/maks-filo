// MAKS Filo – Araç ve Filo Takip Sistemi
// Bağımlılıksız Node.js sunucusu (Node 18+). Çalıştırma: node server.js
'use strict';
const http = require('http');
const fs = require('fs');
const path = require('path');
const crypto = require('crypto');

const PORT = Number(process.env.PORT || 3000);              // Personel (uygulama + API)
const ADMIN_PORT = Number(process.env.ADMIN_PORT || 3001);  // Yönetici (panel + yönetici API) – ayrı kapı
const DEMO_GPS = process.env.DEMO_GPS !== '0';               // Demo: kullanımdaki araçlar sürekli hareket eder
const ROOT = __dirname;
const PUBLIC = path.join(ROOT, 'public');
const DATA_DIR = path.join(ROOT, 'data');
const UPLOADS = path.join(DATA_DIR, 'uploads');
const DB_FILE = path.join(DATA_DIR, 'db.json');
const SESSION_TTL = 1000 * 60 * 60 * 12; // 12 saat
const MAX_UPLOAD = 150 * 1024 * 1024; // 150 MB
const TRACK_POINTS = 300;

fs.mkdirSync(UPLOADS, { recursive: true });

// ---------- Yardımcılar ----------
const uid = (p) => p + '_' + crypto.randomBytes(6).toString('hex');
const now = () => new Date().toISOString();
const normPlate = (p) => String(p || '').toUpperCase().replace(/[^A-Z0-9]/g, '');
const fmtPlate = (p) => {
  const n = normPlate(p);
  const m = n.match(/^(\d{2})([A-Z]{1,3})(\d{2,4})$/);
  return m ? `${m[1]} ${m[2]} ${m[3]}` : n;
};
function validTC(tc) {
  if (!/^[1-9]\d{10}$/.test(tc)) return false;
  const d = tc.split('').map(Number);
  const d10 = (((d[0] + d[2] + d[4] + d[6] + d[8]) * 7) - (d[1] + d[3] + d[5] + d[7])) % 10;
  const d11 = d.slice(0, 10).reduce((a, b) => a + b, 0) % 10;
  return ((d10 + 10) % 10) === d[9] && d11 === d[10];
}
function hashPassword(pw, salt = crypto.randomBytes(16).toString('hex')) {
  const hash = crypto.scryptSync(String(pw), salt, 64).toString('hex');
  return { salt, hash };
}
function checkPassword(pw, salt, hash) {
  const h = crypto.scryptSync(String(pw), salt, 64);
  const ref = Buffer.from(hash, 'hex');
  return h.length === ref.length && crypto.timingSafeEqual(h, ref);
}

// E-posta / telefon biçim kontrolü
const validEmail = (e) => /^[^\s@]{1,64}@[^\s@]+\.[a-z]{2,}$/i.test(String(e || '').trim());
function normPhone(p) {
  let d = String(p || '').replace(/\D/g, '');
  if (d.startsWith('90')) d = d.slice(2);
  if (d.startsWith('0')) d = d.slice(1);
  if (!/^5\d{9}$/.test(d)) return null; // Türkiye cep telefonu
  return `+90 ${d.slice(0, 3)} ${d.slice(3, 6)} ${d.slice(6, 8)} ${d.slice(8)}`;
}
// Doğrulama kodu gönderimi – TEST MODU: kod gerçekten gönderilmez, sunucu ekranına ve yönetici paneline yazılır.
// Gerçek sağlayıcı (Netgsm, SMTP vb.) bağlamak için sendCode içine ilgili API çağrısı eklenir.
const VERIFY = { cooldownSec: 60, perDay: 5, ttlMin: 10, maxAttempts: 5 };
function sendCode(channel, to, code, u) {
  db.outbox ||= [];
  db.outbox.unshift({ id: uid('o'), ts: now(), channel, to, userName: u.name, code, mode: 'test' });
  if (db.outbox.length > 100) db.outbox.length = 100;
  console.log(`[TEST ${channel === 'phone' ? 'SMS' : 'E-POSTA'}] ${to} (${u.name}) doğrulama kodu: ${code}`);
}
// Araç QR / NFC etiket kodu (karışabilen karakterler yok)
function genTag() { const A = 'ABCDEFGHJKLMNPRSTUVWXYZ23456789'; return Array.from(crypto.randomBytes(8), (b) => A[b % A.length]).join(''); }
function haversine(lat1, lng1, lat2, lng2) {
  const R = 6371000, r = Math.PI / 180;
  const dLat = (lat2 - lat1) * r, dLng = (lng2 - lng1) * r;
  const a = Math.sin(dLat / 2) ** 2 + Math.cos(lat1 * r) * Math.cos(lat2 * r) * Math.sin(dLng / 2) ** 2;
  return 2 * R * Math.asin(Math.sqrt(a));
}
// GPS simülasyonu için İstanbul turu (Kadıköy → Üsküdar → Köprü → Levent → Maslak → Şişli → Taksim → Köprü → Kadıköy)
const SIM_ROUTE = [[40.9909, 29.0270], [41.0005, 29.0386], [41.0118, 29.0280], [41.0255, 29.0150], [41.0352, 29.0262], [41.0430, 29.0350], [41.0458, 29.0230], [41.0480, 29.0090],
  [41.0560, 29.0075], [41.0670, 29.0080], [41.0820, 29.0100], [41.0950, 29.0150], [41.1080, 29.0200], [41.0920, 29.0040], [41.0760, 28.9990], [41.0670, 28.9950], [41.0600, 28.9870],
  [41.0480, 28.9860], [41.0370, 28.9850], [41.0410, 28.9990], [41.0430, 29.0050], [41.0480, 29.0090], [41.0430, 29.0350], [41.0300, 29.0420], [41.0220, 29.0450], [41.0080, 29.0400], [40.9909, 29.0270]];

// ---------- Veritabanı (JSON dosyası) ----------
let db;
function seed() {
  const mk = (o, pw) => { const { salt, hash } = hashPassword(pw); return { id: uid('u'), salt, hash, onboarded: false, active: true, createdAt: now(), ...o }; };
  const in30 = (d) => new Date(Date.now() + d * 864e5).toISOString().slice(0, 10);
  const users = [
    mk({ role: 'admin', username: 'admin', name: 'Filo Yöneticisi', phone: '+90 555 000 00 00', email: 'yonetici@maks.com.tr', department: 'Filo Yönetimi' }, 'Admin123!'),
    mk({ role: 'staff', tc: '12345678950', name: 'Hamza Kaya', phone: '+90 532 111 22 33', email: 'hamza.kaya@maks.com.tr', department: 'Saha Operasyon' }, 'Maks2026!'),
    mk({ role: 'staff', tc: '98765432150', name: 'Ayşe Demir', phone: '+90 533 444 55 66', email: 'ayse.demir@maks.com.tr', department: 'Satış' }, 'Maks2026!'),
    mk({ role: 'staff', tc: '11111111110', name: 'Mehmet Kaya', phone: '+90 534 777 88 99', email: 'mehmet.kaya@maks.com.tr', department: 'Lojistik' }, 'Maks2026!'),
    mk({ role: 'staff', tc: '22222222220', name: 'Zeynep Arslan', phone: '+90 535 222 33 44', email: 'zeynep.arslan@maks.com.tr', department: 'Teknik Servis' }, 'Maks2026!'),
    mk({ role: 'staff', tc: '33333333330', name: 'Can Öztürk', phone: '+90 536 555 66 77', email: 'can.ozturk@maks.com.tr', department: 'Satış' }, 'Maks2026!'),
    mk({ role: 'staff', tc: '44444444440', name: 'Elif Şahin', phone: '+90 537 888 99 00', email: 'elif.sahin@maks.com.tr', department: 'İdari İşler' }, 'Maks2026!'),
  ];
  const Y = new Date().getFullYear();
  const v = (plate, brand, model, year, fuel, km, insp, ins, lat, lng, transmission, mtvAmount, mtvPaid2) => ({
    id: uid('v'), plate: fmtPlate(plate), plateKey: normPlate(plate), brand, model, year, fuelType: fuel, km, fuelLevel: 75, transmission, tagCode: genTag(),
    mtv: { amount: mtvAmount, paid: { [`${Y}-1`]: now(), ...(mtvPaid2 ? { [`${Y}-2`]: now() } : {}) } }, issues: [],
    status: 'musait', inspectionDate: insp, insuranceDate: ins, currentAssignmentId: null,
    lastLocation: lat ? { lat, lng, ts: now(), speed: 0 } : null, track: [], createdAt: now(),
  });
  const vehicles = [
    v('34 HMZ 029', 'Toyota', 'Corolla', 2022, 'Benzin', 48250, in30(12), in30(140), 41.0082, 28.9784, 'Otomatik', 9840, true),
    v('34 MKS 002', 'Renault', 'Clio', 2021, 'Dizel', 72100, in30(95), in30(20), 41.0422, 29.0083, 'Manuel', 6120, false),
    v('06 MKS 003', 'Fiat', 'Doblo', 2020, 'Dizel', 118400, in30(-3), in30(200), 39.9334, 32.8597, 'Manuel', 7350, false),
    v('35 MKS 004', 'Ford', 'Transit Custom', 2023, 'Dizel', 23600, in30(310), in30(250), 38.4237, 27.1428, 'Manuel', 14980, true),
    v('34 MKS 005', 'Volkswagen', 'Passat', 2022, 'Hibrit', 39900, in30(27), in30(90), 40.9909, 29.0277, 'Otomatik', 16400, true),
  ];
  // Demo: iade sırasında motor arıza lambası bildirilen ve bakıma alınan araç
  const doblo = vehicles[2], mehmet = users[3];
  doblo.status = 'bakimda';
  const issueTs = new Date(Date.now() - 3 * 3600e3).toISOString();
  doblo.issues.push({ id: uid('i'), kind: 'return', items: ['warning'], notes: 'Motor arıza lambası yanıyor, çekişte düşüş var.', userId: mehmet.id, userName: mehmet.name, ts: issueTs, handoverId: null, resolved: false });
  const events = [{ id: uid('e'), type: 'return_completed', label: 'Araç iade edildi', ts: issueTs, message: `${mehmet.name} ${doblo.plate} aracını iade etti`, userId: mehmet.id, userName: mehmet.name, vehicleId: doblo.id, plate: doblo.plate,
    data: { kind: 'return', issues: ['warning'], notes: 'Motor arıza lambası yanıyor, çekişte düşüş var.', km: doblo.km } }];
  // Demo: yarın sabah için yoğun saat randevu talepleri
  const tmr = new Date(Date.now() + 864e5).toISOString().slice(0, 10);
  const ap = (u, start, end, jobType, purpose, destination, transmission = 'any') => ({ id: uid('r'), userId: u.id, date: tmr, start, end, jobType, purpose, destination, transmission, status: 'pending', vehicleId: null, createdAt: now() });
  const appointments = [
    ap(users[4], '09:00', '12:00', 'acil', 'Müşteri sahasında jeneratör arızası', 'Gebze OSB'),
    ap(users[2], '09:30', '13:00', 'musteri', 'Yeni bayi ziyareti ve sunum', 'Ataşehir', 'Otomatik'),
    ap(users[3], '08:30', '11:30', 'teslimat', 'Yedek parça teslimatı', 'Tuzla depo'),
    ap(users[1], '10:00', '12:00', 'saha', 'Saha kontrolü', 'Başakşehir'),
    ap(users[5], '09:00', '11:00', 'musteri', 'Kurumsal müşteri toplantısı', 'Levent'),
    ap(users[6], '09:00', '10:30', 'idari', 'Noter ve banka işlemleri', 'Kadıköy'),
  ];
  // Demo: Ayşe 34 MKS 005'i iade etti; aracı sıradaki alan kişi Ayşe'yi puanlayacak
  const passat = vehicles[4], ayse = users[2];
  const retTs = new Date(Date.now() - 5 * 3600e3).toISOString();
  const handovers = [{ id: uid('h'), kind: 'return', vehicleId: passat.id, userId: ayse.id, status: 'completed', startedAt: retTs, completedAt: retTs, km: passat.km, fuel: 60,
    checklist: { lights: true, tires: true, body: true, glass: true, interior: true, docs: true, spare: true, kit: true, extinguisher: true, warning: true }, notes: '', signature: null }];
  const assignments = [{ id: uid('a'), vehicleId: passat.id, userId: ayse.id, startedAt: new Date(Date.now() - 9 * 3600e3).toISOString(), startKm: passat.km - 84, endedAt: retTs, endKm: passat.km, returnId: handovers[0].id }];
  // Demo: Mehmet'e 3 puan verildi → yönetici kararı bekliyor
  const zeynep = users[4];
  const ratings = [{ id: uid('t'), toUserId: mehmet.id, fromUserId: zeynep.id, vehicleId: doblo.id, returnHandoverId: null, score: 3, comment: 'Araç kirliydi, yakıt azdı.', ts: issueTs }];
  mehmet.decision = { status: 'pending', ratingId: ratings[0].id, ts: issueTs };
  // Demo: Can'ın 2 uyarısı var ve bugünkü onaylı randevusuna gelmedi (sunucu açılınca 3. uyarı → 3 gün yasak)
  const can = users[5];
  can.warnings = 2;
  can.warningLog = [{ ts: new Date(Date.now() - 6 * 864e5).toISOString(), note: 'demo' }, { ts: new Date(Date.now() - 2 * 864e5).toISOString(), note: 'demo' }];
  const st = new Date(Date.now() - 45 * 60e3);
  const hm = (d) => String(d.getHours()).padStart(2, '0') + ':' + String(d.getMinutes()).padStart(2, '0');
  const endM = Math.min(st.getHours() * 60 + st.getMinutes() + 120, 23 * 60 + 59);
  const loc = (d) => new Date(d.getTime() - d.getTimezoneOffset() * 6e4).toISOString().slice(0, 10);
  appointments.push({ id: uid('r'), userId: can.id, date: loc(st), start: hm(st), end: String(Math.floor(endM / 60)).padStart(2, '0') + ':' + String(endM % 60).padStart(2, '0'), jobType: 'musteri', purpose: 'Müşteri sunumu', destination: 'Maslak', transmission: 'any', status: 'approved', vehicleId: vehicles[1].id, createdAt: now(), decidedAt: now(), decidedBy: 'Filo Yöneticisi' });
  // Demo: Ayşe filoya yeni araç eklenmesini talep etti
  const vehicleRequests = [{ id: uid('q'), type: 'edit', vehicleId: vehicles[3].id, plate: vehicles[3].plate, data: { km: vehicles[3].km + 420, notes: 'Km göstergesine göre güncellendi' }, before: { km: vehicles[3].km, notes: null }, userId: ayse.id, status: 'pending', createdAt: now() }];
  // Demo: Zeynep şu an 34 MKS 002 ile İstanbul'da sürüşte (GPS haritası ve km hesabı için)
  const clio = vehicles[1];
  const pickTs = new Date(Date.now() - 2 * 3600e3).toISOString();
  const zpick = { id: uid('h'), kind: 'pickup', vehicleId: clio.id, userId: zeynep.id, status: 'completed', startedAt: pickTs, completedAt: pickTs, km: clio.km, fuel: 80,
    checklist: { lights: true, tires: true, body: true, glass: true, interior: true, docs: true, spare: true, kit: true, extinguisher: true, warning: true }, notes: '', verify: { method: 'qr', at: pickTs } };
  handovers.push(zpick);
  const za = { id: uid('a'), vehicleId: clio.id, userId: zeynep.id, pickupId: zpick.id, startedAt: pickTs, startKm: clio.km, endedAt: null, gpsKm: 0 };
  assignments.push(za);
  clio.status = 'kullanimda'; clio.currentAssignmentId = za.id;
  clio.track = SIM_ROUTE.slice(0, 6).map((p, i) => [p[0], p[1], Date.now() - (6 - i) * 600e3]);
  for (let i = 1; i < clio.track.length; i++) za.gpsKm += haversine(clio.track[i - 1][0], clio.track[i - 1][1], clio.track[i][0], clio.track[i][1]) / 1000;
  za.gpsKm = Math.round(za.gpsKm * 10) / 10;
  const lastP = clio.track[clio.track.length - 1];
  clio.lastLocation = { lat: lastP[0], lng: lastP[1], ts: now(), speed: 42 };
  // Demo: arşive düşecek eski kullanım kayıtları (30 günden eski)
  const ok10 = { lights: true, tires: true, body: true, glass: true, interior: true, docs: true, spare: true, kit: true, extinguisher: true, warning: true };
  [[0, 1, 62], [3, 2, 48], [4, 3, 41], [1, 5, 35]].forEach(([vi, ui, days]) => {
    const t1 = new Date(Date.now() - days * 864e5).toISOString(), t2 = new Date(Date.now() - days * 864e5 + 5 * 3600e3).toISOString();
    handovers.unshift({ id: uid('h'), kind: 'pickup', vehicleId: vehicles[vi].id, userId: users[ui].id, status: 'completed', startedAt: t1, completedAt: t1, km: vehicles[vi].km - 900, fuel: 70, checklist: ok10, notes: '', verify: { method: 'qr', at: t1 } },
      { id: uid('h'), kind: 'return', vehicleId: vehicles[vi].id, userId: users[ui].id, status: 'completed', startedAt: t2, completedAt: t2, km: vehicles[vi].km - 780, fuel: 45, checklist: ok10, notes: '', verify: { method: 'nfc', at: t2 }, gpsKm: 118.6 });
  });
  // Demo: sicil kayıtları – Mehmet'in kaza kaydı var, araç alması yönetici onayına bağlı
  mehmet.incidents = [{ id: uid('k'), type: 'kaza', date: in30(-150), description: 'Otoparkta maddi hasarlı kaza (kusurlu).', addedBy: 'Filo Yöneticisi', ts: now() }];
  mehmet.requiresApproval = true;
  can.incidents = [{ id: uid('k'), type: 'ceza', date: in30(-40), description: 'Hız sınırı ihlali – trafik cezası.', addedBy: 'Filo Yöneticisi', ts: now() }];
  // Demo: Elif şifresini unuttu
  const pwRequests = [{ id: uid('w'), userId: users[6].id, note: 'Telefonumu değiştirdim, şifremi hatırlamıyorum.', phone: users[6].phone, status: 'pending', createdAt: now() }];
  return { users, vehicles, handovers, assignments, media: [], events, appointments, ratings, vehicleRequests, sos: [], pickupRequests: [], pwRequests, sessions: {} };
}
function loadDB() {
  try { db = JSON.parse(fs.readFileSync(DB_FILE, 'utf8')); }
  catch { db = seed(); saveNow(); console.log('İlk kurulum: demo verisi oluşturuldu.'); }
  // eski veritabanlarını yeni alanlara taşı
  db.appointments ||= []; db.ratings ||= []; db.vehicleRequests ||= []; db.sos ||= []; db.pickupRequests ||= []; db.pwRequests ||= [];
  db.outbox ||= [];
  for (const u of db.users) {
    u.warnings ||= 0; u.warningLog ||= []; u.notices ||= []; u.incidents ||= []; u.requiresApproval ??= false;
    u.cardCode ||= genTag(); u.verify ||= {};
    if (u.phoneVerified === undefined) u.phoneVerified = u.tc !== '44444444440'; // demo: Elif doğrulanmamış
    if (u.emailVerified === undefined) u.emailVerified = u.tc !== '44444444440';
  }
  for (const v of db.vehicles) v.tagCode ||= genTag();
  for (const a of db.assignments) a.gpsKm ||= 0;
  for (const v of db.vehicles) { v.transmission ||= 'Manuel'; v.mtv ||= { amount: 0, paid: {} }; v.issues ||= []; }
}
let saveTimer = null;
function save() { clearTimeout(saveTimer); saveTimer = setTimeout(saveNow, 150); }
function saveNow() {
  const tmp = DB_FILE + '.tmp';
  fs.writeFileSync(tmp, JSON.stringify(db));
  fs.renameSync(tmp, DB_FILE);
}
loadDB();

// ---------- Gerçek zamanlı yayın (SSE) ----------
const streams = new Set();
function broadcast(type, payload) {
  const msg = `event: ${type}\ndata: ${JSON.stringify(payload)}\n\n`;
  for (const res of streams) res.write(msg);
}
setInterval(() => { for (const res of streams) res.write(': ping\n\n'); }, 25000);

const STEP_LABELS = {
  plate_scanned: '1 · Plaka okutuldu',
  card_opened: '2 · Araç kartı açıldı',
  handover_started: '3 · Teslim alma başladı',
  media_uploaded: '4 · Foto/Video yüklendi',
  signed: '5 · İmza atıldı',
  handover_completed: '6 · Teslim tamamlandı – araç kullanımda',
  return_started: 'İade başladı',
  return_completed: 'Araç iade edildi',
  vehicle_released: 'Yönetici araç kullanımını iptal etti',
  vehicle_added: 'Filoya araç eklendi',
  inspection_warning: 'Muayene uyarısı',
};
function logEvent(type, { user, vehicle, message, data } = {}) {
  const ev = {
    id: uid('e'), type, label: STEP_LABELS[type] || type, ts: now(), message: message || '',
    userId: user?.id || null, userName: user?.name || null, vehicleId: vehicle?.id || null, plate: vehicle?.plate || null, data: data || null,
  };
  db.events.unshift(ev);
  if (db.events.length > 1000) db.events.length = 1000;
  save();
  broadcast('event', ev);
  return ev;
}

// ---------- Görünüm (public alanlar) ----------
function daysUntil(dateStr) {
  if (!dateStr) return null;
  const d = new Date(dateStr + 'T00:00:00');
  const t = new Date(); t.setHours(0, 0, 0, 0);
  return Math.round((d - t) / 864e5);
}
function userPublic(u, full = false) {
  if (!u) return null;
  const out = { id: u.id, role: u.role, tc: u.tc ? (full ? u.tc : u.tc.slice(0, 3) + '*****' + u.tc.slice(-3)) : null, username: u.username || null, name: u.name, phone: u.phone, email: u.email, department: u.department, onboarded: u.onboarded, active: u.active !== false,
    phoneVerified: !!u.phoneVerified, emailVerified: !!u.emailVerified };
  if (full) {
    out.createdAt = u.createdAt;
    out.stats = { pickups: db.handovers.filter((h) => h.userId === u.id && h.status === 'completed' && h.kind === 'pickup').length,
      returns: db.handovers.filter((h) => h.userId === u.id && h.status === 'completed' && h.kind === 'return').length,
      issuesReported: db.vehicles.reduce((n, v) => n + (v.issues || []).filter((i) => i.userId === u.id).length, 0),
      totalKm: db.assignments.filter((a) => a.userId === u.id && a.endKm).reduce((n, a) => n + (a.endKm - a.startKm), 0) };
    const a = activeAssignmentOf(u.id);
    out.currentVehicle = a ? db.vehicles.find((v) => v.id === a.vehicleId)?.plate || null : null;
    const lastSession = Object.values(db.sessions).filter((s) => s.userId === u.id).sort((x, y) => y.exp - x.exp)[0];
    out.lastLogin = lastSession ? new Date(lastSession.exp - SESSION_TTL).toISOString() : null;
    if (u.role === 'staff') { out.status = staffStatus(u); out.warningLog = u.warningLog || []; out.incidents = u.incidents || []; out.requiresApproval = !!u.requiresApproval; out.cardCode = u.cardCode; }
  }
  return out;
}
// MTV iki taksit: Ocak (son gün 31 Ocak) ve Temmuz (son gün 31 Temmuz)
function mtvStatus(v) {
  const t = new Date(); t.setHours(0, 0, 0, 0);
  const y = t.getFullYear();
  const mk = (yr, n) => ({ period: `${yr}-${n}`, year: yr, no: n, start: new Date(yr, n === 1 ? 0 : 6, 1), due: new Date(yr, n === 1 ? 0 : 6, 31) });
  const inst = [mk(y, 1), mk(y, 2), mk(y + 1, 1)].map((i) => ({ period: i.period, year: i.year, no: i.no, due: `${i.year}-${i.no === 1 ? '01' : '07'}-31`,
    started: t >= i.start, paid: !!v.mtv?.paid?.[i.period], paidAt: v.mtv?.paid?.[i.period] || null, days: Math.round((i.due - t) / 864e5) }));
  const open = inst.filter((i) => i.started && !i.paid);
  let status = 'ok', days = null;
  if (open.some((i) => i.days < 0)) { status = 'overdue'; days = Math.min(...open.map((i) => i.days)); }
  else if (open.length) { status = 'due'; days = Math.min(...open.map((i) => i.days)); }
  else { const next = inst.find((i) => !i.started); days = next ? next.days : null; }
  return { amount: v.mtv?.amount || 0, installments: inst, status, days };
}
const CHECK_LABELS = { lights: 'Farlar ve sinyaller', tires: 'Lastikler ve basınç', body: 'Kaporta durumu', glass: 'Camlar ve aynalar', interior: 'İç temizlik', docs: 'Ruhsat / sigorta belgesi', spare: 'Stepne ve kriko', kit: 'İlk yardım çantası / reflektör', extinguisher: 'Yangın söndürücü', warning: 'Gösterge uyarı ışığı (motor arıza vb.)' };
function vehicleView(v, { admin = false } = {}) {
  const a = v.currentAssignmentId ? db.assignments.find((x) => x.id === v.currentAssignmentId) : null;
  const driver = a ? db.users.find((u) => u.id === a.userId) : null;
  const out = {
    id: v.id, plate: v.plate, brand: v.brand, model: v.model, year: v.year, fuelType: v.fuelType, km: v.km, fuelLevel: v.fuelLevel,
    status: v.status, inspectionDate: v.inspectionDate, insuranceDate: v.insuranceDate, transmission: v.transmission,
    inspectionDays: daysUntil(v.inspectionDate), insuranceDays: daysUntil(v.insuranceDate),
  };
  if (admin) {
    out.lastLocation = v.lastLocation;
    out.track = v.track || [];
    out.notes = v.notes || '';
    out.assignment = a ? { id: a.id, startedAt: a.startedAt, startKm: a.startKm } : null;
    out.driver = driver ? { id: driver.id, name: driver.name, phone: driver.phone, email: driver.email, department: driver.department, tc: driver.tc } : null;
    out.mtv = mtvStatus(v);
    out.route = a?.route || null;
    out.gpsKm = a ? Math.round((a.gpsKm || 0) * 10) / 10 : null;
    out.issues = (v.issues || []).filter((i) => !i.resolved);
    out.createdAt = v.createdAt;
  } else {
    out.inUseByMe = false;
  }
  return out;
}
function mediaView(m) {
  const u = db.users.find((x) => x.id === m.userId);
  const v = db.vehicles.find((x) => x.id === m.vehicleId);
  return { id: m.id, type: m.type, mime: m.mime, phase: m.phase, ts: m.ts, lat: m.lat, lng: m.lng, accuracy: m.accuracy, size: m.size,
    plate: v?.plate || '-', vehicleId: m.vehicleId, userName: u?.name || '-', userPhone: u?.phone || '', handoverId: m.handoverId, url: `/api/media/${m.id}/file` };
}
function handoverView(h) {
  const u = db.users.find((x) => x.id === h.userId);
  const v = db.vehicles.find((x) => x.id === h.vehicleId);
  return { ...h, signature: undefined, hasSignature: !!h.signature, userName: u?.name, userPhone: u?.phone, plate: v?.plate, vehicleName: v ? `${v.brand} ${v.model}` : '',
    issues: Object.entries(h.checklist || {}).filter(([, ok]) => ok === false).map(([k]) => k),
    mediaCount: db.media.filter((m) => m.handoverId === h.id).length };
}

// ---------- Randevu / araç talebi ----------
const JOB_TYPES = { acil: 100, musteri: 80, teslimat: 70, saha: 60, egitim: 40, idari: 20 };
const toMin = (hm) => { const [h, m] = String(hm).split(':').map(Number); return h * 60 + m; };
const overlaps = (a, b) => a.date === b.date && toMin(a.start) < toMin(b.end) && toMin(b.start) < toMin(a.end);
function apptScore(r) {
  // İş türü ağırlığı + aynı gün/yarın ise küçük aciliyet bonusu
  const d = daysUntil(r.date);
  return (JOB_TYPES[r.jobType] || 10) + (d !== null && d <= 1 ? 5 : 0);
}
function apptAnalysis(r) {
  const capacity = db.vehicles.filter((v) => v.status !== 'bakimda').length;
  const live = db.appointments.filter((x) => (x.status === 'pending' || x.status === 'approved') && overlaps(x, r));
  const approved = live.filter((x) => x.status === 'approved').length;
  const pending = live.filter((x) => x.status === 'pending').sort((a, b) => apptScore(b) - apptScore(a) || a.createdAt.localeCompare(b.createdAt));
  const rank = pending.findIndex((x) => x.id === r.id) + 1;
  const free = Math.max(0, capacity - approved);
  return { capacity, demand: live.length, busy: live.length > capacity, rank: rank || null, free, score: apptScore(r),
    recommendation: r.status !== 'pending' ? null : rank && rank <= free ? 'approve' : 'wait' };
}
function availableVehiclesFor(r) {
  const taken = new Set(db.appointments.filter((x) => x.id !== r.id && x.status === 'approved' && x.vehicleId && overlaps(x, r)).map((x) => x.vehicleId));
  return db.vehicles.filter((v) => v.status !== 'bakimda' && !taken.has(v.id))
    .sort((a, b) => (r.transmission !== 'any' && b.transmission === r.transmission) - (r.transmission !== 'any' && a.transmission === r.transmission))
    .map((v) => ({ id: v.id, plate: v.plate, brand: v.brand, model: v.model, transmission: v.transmission, status: v.status }));
}
function apptView(r, admin = false) {
  const u = db.users.find((x) => x.id === r.userId);
  const v = r.vehicleId ? db.vehicles.find((x) => x.id === r.vehicleId) : null;
  const out = { ...r, userName: u?.name, department: u?.department, vehicle: v ? { plate: v.plate, brand: v.brand, model: v.model, transmission: v.transmission } : null, analysis: apptAnalysis(r) };
  if (admin) out.user = userPublic(u, true);
  return out;
}

// ---------- HTTP yardımcıları ----------
const SEC_HEADERS = { 'X-Content-Type-Options': 'nosniff', 'Referrer-Policy': 'same-origin', 'X-Frame-Options': 'DENY' };
function send(res, code, obj) {
  const body = JSON.stringify(obj);
  res.writeHead(code, { 'Content-Type': 'application/json; charset=utf-8', 'Cache-Control': 'no-store', ...SEC_HEADERS });
  res.end(body);
}
const err = (res, code, message, key, vars) => send(res, code, { error: message, key, vars });
function readJSON(req, limit = 2 * 1024 * 1024) {
  return new Promise((resolve, reject) => {
    let size = 0; const chunks = [];
    req.on('data', (c) => { size += c.length; if (size > limit) { reject(Object.assign(new Error('İstek çok büyük'), { code: 413 })); req.destroy(); } else chunks.push(c); });
    req.on('end', () => { try { resolve(chunks.length ? JSON.parse(Buffer.concat(chunks).toString('utf8')) : {}); } catch { reject(Object.assign(new Error('Geçersiz JSON'), { code: 400 })); } });
    req.on('error', reject);
  });
}
function getToken(req, url) {
  const h = req.headers.authorization || '';
  if (h.startsWith('Bearer ')) return h.slice(7);
  return url.searchParams.get('token');
}
function auth(req, url) {
  const t = getToken(req, url);
  const s = t && db.sessions[t];
  if (!s || s.exp < Date.now()) { if (s) { delete db.sessions[t]; save(); } return null; }
  const u = db.users.find((x) => x.id === s.userId);
  if (!u || u.active === false) return null;
  return u;
}

// Basit giriş denemesi sınırlayıcı
const attempts = new Map();
function rateLimited(key) {
  const a = attempts.get(key);
  return a && a.count >= 5 && Date.now() - a.first < 5 * 60 * 1000;
}
function noteFail(key) {
  const a = attempts.get(key);
  if (!a || Date.now() - a.first > 5 * 60 * 1000) attempts.set(key, { count: 1, first: Date.now() });
  else a.count++;
}

function createSession(u) {
  const token = crypto.randomBytes(32).toString('hex');
  db.sessions[token] = { userId: u.id, exp: Date.now() + SESSION_TTL };
  // süresi dolanları temizle
  for (const [k, s] of Object.entries(db.sessions)) if (s.exp < Date.now()) delete db.sessions[k];
  save();
  return token;
}

function activeAssignmentOf(userId) {
  return db.assignments.find((a) => a.userId === userId && !a.endedAt) || null;
}

// ---------- Kurallar: uyarı, yasak, puan ----------
const BAN_DAYS = 3, LATE_MIN = 30;
function addNotice(u, type, data = {}) {
  u.notices ||= [];
  u.notices.push({ id: uid('n'), type, ts: now(), read: false, ...data });
  if (u.notices.length > 50) u.notices.splice(0, u.notices.length - 50);
}
function banUser(u, reason) {
  u.banUntil = new Date(Date.now() + BAN_DAYS * 864e5).toISOString(); u.banReason = reason;
  addNotice(u, 'ban', { reason, until: u.banUntil });
}
function eligibility(u) {
  if (u.banUntil && new Date(u.banUntil) > new Date()) return { ok: false, reason: 'ban', banReason: u.banReason, until: u.banUntil };
  if (u.decision && u.decision.status === 'pending') return { ok: false, reason: 'decision' };
  if (u.role === 'staff' && (!u.phoneVerified || !u.emailVerified)) return { ok: false, reason: 'verify' };
  return { ok: true };
}
function eligibilityError(u) {
  const e = eligibility(u);
  if (e.ok) return null;
  if (e.reason === 'ban') { const d = new Date(e.until).toLocaleDateString('tr-TR'); return { msg: `${d} tarihine kadar araç alamazsınız.`, key: 'ban', vars: { date: e.until } }; }
  if (e.reason === 'verify') return { msg: 'Önce telefon ve e-posta adresinizi doğrulayın.', key: 'need_verify' };
  return { msg: 'Puanınız yönetici kararı bekliyor; şu an araç alamazsınız.', key: 'decision' };
}
function ratingStats(userId) {
  const rs = db.ratings.filter((r) => r.toUserId === userId);
  return { avg: rs.length ? Math.round((rs.reduce((a, r) => a + r.score, 0) / rs.length) * 10) / 10 : null, count: rs.length, last: rs.length ? rs[rs.length - 1].score : null };
}
function pendingRatingFor(v, user) {
  if (v.status !== 'musait') return null;
  const done = db.handovers.filter((h) => h.vehicleId === v.id && h.status === 'completed');
  const last = done[done.length - 1];
  if (!last || last.kind !== 'return' || last.userId === user.id) return null;
  if (db.ratings.some((r) => r.returnHandoverId === last.id)) return null;
  const u = db.users.find((x) => x.id === last.userId);
  return { returnHandoverId: last.id, userName: u?.name || '-', returnedAt: last.completedAt, km: last.km, fuel: last.fuel };
}
function apptStartMs(r) {
  const [y, mo, d] = r.date.split('-').map(Number); const [h, mi] = r.start.split(':').map(Number);
  return new Date(y, mo - 1, d, h, mi).getTime();
}
// Randevu saatinden 30 dk sonra araç alınmadıysa: iptal + uyarı; 3 uyarı = 3 gün yasak
function sweepAppointments() {
  const t = Date.now(); let changed = false;
  for (const r of db.appointments) {
    if (!['pending', 'approved'].includes(r.status) || t < apptStartMs(r) + LATE_MIN * 60e3) continue;
    const u = db.users.find((x) => x.id === r.userId);
    changed = true; r.decidedAt = r.decidedAt || now();
    if (r.status === 'pending') { r.status = 'expired'; if (u) addNotice(u, 'expired', { date: r.date, start: r.start }); continue; }
    const a = u && activeAssignmentOf(u.id);
    if (a && new Date(a.startedAt).getTime() >= apptStartMs(r) - 2 * 3600e3) { r.status = 'used'; continue; }
    r.status = 'no_show'; r.lateAt = now();
    if (u) {
      u.warnings = (u.warnings || 0) + 1;
      u.warningLog.push({ ts: now(), appointmentId: r.id, date: r.date, start: r.start });
      addNotice(u, 'no_show', { date: r.date, start: r.start, warnings: u.warnings });
      logEvent('no_show', { user: u, message: `${u.name} ${r.date} ${r.start} randevusuna gelmedi – randevu iptal, uyarı ${u.warnings}/3`, data: { warnings: u.warnings, date: r.date, start: r.start } });
      if (u.warnings >= 3) {
        banUser(u, 'warnings'); u.warnings = 0;
        logEvent('ban', { user: u, message: `${u.name} 3 uyarı aldı – ${BAN_DAYS} gün araç alamaz`, data: { reason: 'warnings', until: u.banUntil } });
      }
    }
    broadcast('appointment', apptView(r, true));
  }
  if (changed) save();
}
function hasApprovedApptNow(u) {
  const t = Date.now();
  return db.appointments.some((r) => r.userId === u.id && r.status === 'approved' && t >= apptStartMs(r) - 60 * 60e3 && t <= apptStartMs(r) + (toMin(r.end) - toMin(r.start)) * 60e3);
}
// Konum kaydı + GPS ile km hesabı (titreşimi ve imkânsız sıçramaları yok say)
function recordLocation(a, v, user, { lat, lng, speed = null, heading = null, accuracy = null }) {
  v.track = v.track || [];
  const prev = v.track[v.track.length - 1];
  let moved = true;
  if (prev) {
    const d = haversine(prev[0], prev[1], lat, lng), dt = Math.max(1, (Date.now() - prev[2]) / 1000);
    moved = d >= 8;
    if (moved && (accuracy == null || accuracy <= 60) && d / dt <= 70) a.gpsKm = Math.round(((a.gpsKm || 0) + d / 1000) * 1000) / 1000;
    if (speed == null) speed = moved ? Math.round((d / dt) * 3.6) : 0;
  }
  v.lastLocation = { lat, lng, speed, heading, accuracy, ts: now() };
  if (moved || !prev) { v.track.push([lat, lng, Date.now()]); if (v.track.length > TRACK_POINTS) v.track.splice(0, v.track.length - TRACK_POINTS); }
  save();
  broadcast('location', { vehicleId: v.id, plate: v.plate, ...v.lastLocation, driver: user?.name, gpsKm: Math.round((a.gpsKm || 0) * 10) / 10 });
}
// Yöneticinin başlattığı sahte GPS: kullanımdaki araçları İstanbul turunda gezdirir
const sim = { on: false, timer: null, until: 0, state: {} };
function simTick() {
  if (Date.now() > sim.until) return stopSim();
  for (const a of db.assignments.filter((x) => !x.endedAt)) {
    if (a.lastRealTs && Date.now() - a.lastRealTs < 60e3) continue; // telefondan gerçek konum geliyor
    const v = db.vehicles.find((x) => x.id === a.vehicleId); if (!v) continue;
    const st = sim.state[v.id] ||= (() => {
      const L = v.lastLocation; let best = 0, bd = Infinity;
      SIM_ROUTE.forEach((p, i) => { const d = L ? haversine(L.lat, L.lng, p[0], p[1]) : i; if (d < bd) { bd = d; best = i; } });
      const off = L && bd > 5000 ? [L.lat - SIM_ROUTE[0][0], L.lng - SIM_ROUTE[0][1]] : [0, 0];
      return { i: bd > 5000 ? 0 : best, f: 0, off, kmh: 55 + Math.round(Math.random() * 30) };
    })();
    let step = (st.kmh / 3.6) * 2; // 2 sn
    while (step > 0) {
      const A = SIM_ROUTE[st.i % SIM_ROUTE.length], B = SIM_ROUTE[(st.i + 1) % SIM_ROUTE.length];
      const seg = haversine(A[0], A[1], B[0], B[1]) || 1, left = seg * (1 - st.f);
      if (step < left) { st.f += step / seg; step = 0; } else { step -= left; st.i = (st.i + 1) % SIM_ROUTE.length; st.f = 0; }
    }
    const A = SIM_ROUTE[st.i % SIM_ROUTE.length], B = SIM_ROUTE[(st.i + 1) % SIM_ROUTE.length];
    const lat = A[0] + (B[0] - A[0]) * st.f + st.off[0], lng = A[1] + (B[1] - A[1]) * st.f + st.off[1];
    const u = db.users.find((x) => x.id === a.userId);
    recordLocation(a, v, u, { lat, lng, speed: st.kmh + Math.round(Math.random() * 6 - 3), accuracy: 5 });
  }
}
function startSim(forever = false) { sim.on = true; sim.until = forever ? Infinity : Date.now() + 15 * 60e3; clearInterval(sim.timer); sim.timer = setInterval(simTick, 2000); simTick(); broadcast('sim', { on: true }); }
function stopSim() { sim.on = false; clearInterval(sim.timer); sim.timer = null; sim.state = {}; broadcast('sim', { on: false }); }
// 30 günden eski kullanım kayıtları otomatik arşivlenir
const ARCHIVE_DAYS = 30;
function archiveSweep() {
  const lim = Date.now() - ARCHIVE_DAYS * 864e5; let c = false;
  for (const h of db.handovers) if (h.status === 'completed' && !h.archived && new Date(h.completedAt).getTime() < lim) { h.archived = true; h.archivedAt = now(); c = true; }
  if (c) save();
}
function preqView(q) {
  const v = db.vehicles.find((x) => x.id === q.vehicleId);
  return { ...q, plate: v?.plate || '-', vehicleName: v ? `${v.brand} ${v.model}` : '', user: userPublic(db.users.find((x) => x.id === q.userId), true) };
}
function pwView(q) {
  const u = db.users.find((x) => x.id === q.userId);
  return { ...q, userName: u?.name || '-', tc: u?.tc, department: u?.department, userPhone: u?.phone, email: u?.email };
}
const INCIDENT_TYPES = ['kaza', 'ceza', 'hasar', 'sicil', 'ehliyet', 'diger'];
// ---------- Yapay zekâ asistanı (Claude; anahtar yoksa yerleşik özetleyici) ----------
let anthropicClient = null;
function aiAvailable() {
  if (!process.env.ANTHROPIC_API_KEY && !process.env.ANTHROPIC_AUTH_TOKEN) return false;
  if (anthropicClient) return true;
  try { const mod = require('@anthropic-ai/sdk'); const Anthropic = mod.default || mod; anthropicClient = new Anthropic(); return true; }
  catch { return false; }
}
const aiLimits = new Map();
function fleetContext(user, admin) {
  const vs = db.vehicles.map((v) => {
    const a = v.currentAssignmentId && db.assignments.find((x) => x.id === v.currentAssignmentId);
    const d = a && db.users.find((u) => u.id === a.userId);
    const base = { plaka: v.plate, arac: `${v.brand} ${v.model}`, vites: v.transmission, yakit: v.fuelType, durum: v.status, km: v.km };
    if (!admin) return base;
    return { ...base, kullanan: d?.name || null, muayeneGun: daysUntil(v.inspectionDate), sigortaGun: daysUntil(v.insuranceDate), mtv: mtvStatus(v).status,
      acikSorun: (v.issues || []).filter((i) => !i.resolved).map((i) => i.items.join('+')), gpsKm: a ? Math.round((a.gpsKm || 0) * 10) / 10 : null,
      hiz: v.lastLocation?.speed ?? null, sonKonum: v.lastLocation?.ts || null };
  });
  if (admin) {
    const staff = db.users.filter((u) => u.role === 'staff' && !u.deleted).map((u) => ({ ad: u.name, departman: u.department, puan: ratingStats(u.id).avg, uyari: u.warnings || 0,
      yasakli: !!(u.banUntil && new Date(u.banUntil) > new Date()), kararBekliyor: u.decision?.status === 'pending', sicil: (u.incidents || []).map((k) => k.type), dogrulandi: !!(u.phoneVerified && u.emailVerified) }));
    const today = new Date().toISOString().slice(0, 10);
    return { tarih: now(), araclar: vs, personel: staff,
      bekleyen: { randevu: db.appointments.filter((r) => r.status === 'pending').length, aracAlmaOnayi: db.pickupRequests.filter((q) => q.status === 'pending').length,
        sifreTalebi: db.pwRequests.filter((q) => q.status === 'pending').length, aracDuzenleme: db.vehicleRequests.filter((q) => q.status === 'pending').length },
      acikSOS: db.sos.filter((x) => x.status === 'open').length,
      bugunTeslim: db.handovers.filter((h) => h.status === 'completed' && (h.completedAt || '').startsWith(today)).map((h) => ({ tur: h.kind, plaka: db.vehicles.find((v) => v.id === h.vehicleId)?.plate, sorun: Object.values(h.checklist || {}).filter((x) => x === false).length })) };
  }
  const a = activeAssignmentOf(user.id);
  return { tarih: now(), ben: { ad: user.name, durum: eligibility(user), puan: ratingStats(user.id), uyari: user.warnings || 0 },
    uzerimdekiArac: a ? { plaka: db.vehicles.find((v) => v.id === a.vehicleId)?.plate, gpsKm: Math.round((a.gpsKm || 0) * 10) / 10, baslangic: a.startedAt } : null,
    musaitAraclar: vs.filter((v) => v.durum === 'musait'),
    randevularim: db.appointments.filter((r) => r.userId === user.id).slice(-5).map((r) => ({ tarih: r.date, saat: `${r.start}-${r.end}`, durum: r.status })),
    kurallar: ['Randevuya 30 dk geç kalınırsa iptal + 1 uyarı', '3 uyarı = 3 gün araç yok', 'Sonraki kullanıcıdan 1-2 puan = 3 gün araç yok', '3 puan = yönetici karar verir', 'Randevu en fazla 7 gün sonrasına'] };
}
function localAnswer(q, ctx, admin, lang) {
  const t = q.toLocaleLowerCase('tr-TR');
  const en = lang === 'en', ar = lang === 'ar';
  const L = (tr, e, a) => (en ? e : ar ? a : tr);
  const list = (arr) => arr.length ? arr.join('\n') : L('Kayıt yok.', 'None.', 'لا يوجد.');
  if (admin) {
    const v = ctx.araclar;
    if (/muayene|inspect|فحص/.test(t)) return list(v.filter((x) => x.muayeneGun !== null && x.muayeneGun <= 30).map((x) => `• ${x.plaka}: ${x.muayeneGun < 0 ? L(`${-x.muayeneGun} gün gecikti`, `${-x.muayeneGun} days overdue`, `متأخر ${-x.muayeneGun} يوم`) : L(`${x.muayeneGun} gün kaldı`, `${x.muayeneGun} days left`, `متبقي ${x.muayeneGun} يوم`)}`));
    if (/sigorta|insur|تأمين/.test(t)) return list(v.filter((x) => x.sigortaGun !== null && x.sigortaGun <= 30).map((x) => `• ${x.plaka}: ${x.sigortaGun} ${L('gün', 'days', 'يوم')}`));
    if (/mtv|vergi|tax|ضريب/.test(t)) return list(v.filter((x) => x.mtv !== 'ok').map((x) => `• ${x.plaka}: ${x.mtv}`));
    if (/kim|hangi|who|driv|من/.test(t)) return list(v.filter((x) => x.kullanan).map((x) => `• ${x.kullanan} → ${x.plaka} (${x.gpsKm ?? 0} km GPS)`));
    if (/arıza|sorun|issue|fault|عطل/.test(t)) return list(v.filter((x) => x.acikSorun.length).map((x) => `• ${x.plaka}: ${x.acikSorun.join(', ')}`));
    if (/onay|bekle|pending|approv|موافق/.test(t)) { const b = ctx.bekleyen; return L(`Bekleyenler: ${b.randevu} randevu, ${b.aracAlmaOnayi} araç alma onayı, ${b.sifreTalebi} şifre talebi, ${b.aracDuzenleme} araç düzenleme.`, `Pending: ${b.randevu} bookings, ${b.aracAlmaOnayi} pick-up approvals, ${b.sifreTalebi} password requests, ${b.aracDuzenleme} vehicle edits.`, `المعلّق: ${b.randevu} حجز، ${b.aracAlmaOnayi} موافقة استلام، ${b.sifreTalebi} طلب كلمة مرور، ${b.aracDuzenleme} تعديل مركبة.`); }
    const c = (s) => v.filter((x) => x.durum === s).length;
    return L(`Bugünün özeti: ${v.length} araç – ${c('kullanimda')} kullanımda, ${c('musait')} müsait, ${c('bakimda')} bakımda. Açık SOS: ${ctx.acikSOS}. Bugün ${ctx.bugunTeslim.length} teslim işlemi (${ctx.bugunTeslim.filter((h) => h.sorun).length} sorunlu). Muayenesi 30 gün içinde dolan: ${v.filter((x) => x.muayeneGun !== null && x.muayeneGun <= 30).length}. Açık arıza: ${v.filter((x) => x.acikSorun.length).length}. Onay bekleyen: ${Object.values(ctx.bekleyen).reduce((a, b) => a + b, 0)}.`,
      `Today: ${v.length} vehicles – ${c('kullanimda')} in use, ${c('musait')} available, ${c('bakimda')} in maintenance. Open SOS: ${ctx.acikSOS}. ${ctx.bugunTeslim.length} handovers today (${ctx.bugunTeslim.filter((h) => h.sorun).length} with issues). Inspection due within 30 days: ${v.filter((x) => x.muayeneGun !== null && x.muayeneGun <= 30).length}. Open faults: ${v.filter((x) => x.acikSorun.length).length}. Pending approvals: ${Object.values(ctx.bekleyen).reduce((a, b) => a + b, 0)}.`,
      `ملخص اليوم: ${v.length} مركبة – ${c('kullanimda')} قيد الاستخدام، ${c('musait')} متاحة، ${c('bakimda')} في الصيانة. نداءات SOS مفتوحة: ${ctx.acikSOS}. عمليات تسليم اليوم: ${ctx.bugunTeslim.length}. موافقات معلّقة: ${Object.values(ctx.bekleyen).reduce((a, b) => a + b, 0)}.`);
  }
  if (/kural|rule|قاعد/.test(t)) return ctx.kurallar.map((k) => '• ' + k).join('\n');
  if (/puan|uyarı|rating|warn|تقييم/.test(t)) return L(`Puanınız: ${ctx.ben.puan.avg ?? '—'} (${ctx.ben.puan.count} değerlendirme). Uyarı: ${ctx.ben.uyari}/3.`, `Your rating: ${ctx.ben.puan.avg ?? '—'} (${ctx.ben.puan.count}). Warnings: ${ctx.ben.uyari}/3.`, `تقييمك: ${ctx.ben.puan.avg ?? '—'}. الإنذارات: ${ctx.ben.uyari}/3.`);
  if (/randevu|booking|حجز/.test(t)) return list(ctx.randevularim.map((r) => `• ${r.tarih} ${r.saat} – ${r.durum}`));
  const m = ctx.musaitAraclar;
  const head = ctx.uzerimdekiArac ? L(`Üzerinizde ${ctx.uzerimdekiArac.plaka} var, GPS ile ${ctx.uzerimdekiArac.gpsKm} km gittiniz.`, `You have ${ctx.uzerimdekiArac.plaka}; ${ctx.uzerimdekiArac.gpsKm} km driven (GPS).`, `معك ${ctx.uzerimdekiArac.plaka}، قطعت ${ctx.uzerimdekiArac.gpsKm} كم.`) + '\n' : '';
  const otomatik = /otomatik|automatic|أوتوماتيك/.test(t), manuel = /manuel|manual|يدوي/.test(t);
  const fl = m.filter((x) => (!otomatik || x.vites === 'Otomatik') && (!manuel || x.vites === 'Manuel'));
  return head + L(`Müsait araçlar (${fl.length}):`, `Available vehicles (${fl.length}):`, `المركبات المتاحة (${fl.length}):`) + '\n' + list(fl.map((x) => `• ${x.plaka} – ${x.arac} · ${x.vites} · ${x.yakit}`));
}
async function answerQuestion(user, question, lang, admin) {
  if (!question.trim()) return { answer: '', source: 'local' };
  const key = user.id, nowMs = Date.now();
  const hits = (aiLimits.get(key) || []).filter((x) => nowMs - x < 3600e3);
  if (hits.length >= 30) return { answer: lang === 'en' ? 'Hourly question limit reached.' : 'Saatlik soru sınırına ulaştınız.', source: 'limit' };
  hits.push(nowMs); aiLimits.set(key, hits);
  const ctx = fleetContext(user, admin);
  if (!aiAvailable()) return { answer: localAnswer(question, ctx, admin, lang), source: 'local' };
  const langName = lang === 'en' ? 'English' : lang === 'ar' ? 'Arabic' : 'Turkish';
  try {
    const response = await anthropicClient.beta.messages.create({
      model: 'claude-opus-5-5',
      max_tokens: 16000,
      betas: ['server-side-fallback-2026-07-01'],
      fallbacks: 'default',
      output_config: { effort: 'low' },
      system: `You are the assistant inside MAKS Filo, a company vehicle and fleet tracking system. You are talking to ${admin ? 'a fleet manager' : 'an employee (driver)'}. Answer only from the JSON data in the user's message; if the data does not contain the answer, say so. Keep answers short and practical: a few sentences or a short bulleted list. Always answer in ${langName}. Field names in the data are Turkish (durum: musait=available, kullanimda=in use, bakimda=maintenance).`,
      messages: [{ role: 'user', content: `Data (JSON):\n${JSON.stringify(ctx)}\n\nQuestion: ${question}` }],
    });
    if (response.stop_reason === 'refusal') return { answer: localAnswer(question, ctx, admin, lang), source: 'local' };
    const text = response.content.filter((b) => b.type === 'text').map((b) => b.text).join('\n').trim();
    return { answer: text || localAnswer(question, ctx, admin, lang), source: text ? 'claude' : 'local' };
  } catch (e) {
    console.error('Yapay zekâ hatası:', e.status || '', e.message);
    return { answer: localAnswer(question, ctx, admin, lang), source: 'local' };
  }
}
function validateNewVehicle(b) {
  const key = normPlate(b.plate);
  if (!/^\d{2}[A-Z]{1,3}\d{2,4}$/.test(key)) return { status: 400, msg: 'Geçerli bir Türk plakası girin (ör. 34 ABC 123).', key: 'plate_bad' };
  if (db.vehicles.some((x) => x.plateKey === key)) return { status: 409, msg: 'Bu plaka zaten filoda kayıtlı.', key: 'plate_dup' };
  if (!b.brand || !b.model) return { status: 400, msg: 'Marka ve model zorunludur.', key: 'brand_req' };
  return null;
}
function createVehicle(b, user) {
  const key = normPlate(b.plate);
  const v = { id: uid('v'), plate: fmtPlate(key), plateKey: key, brand: String(b.brand).slice(0, 40), model: String(b.model).slice(0, 40), year: Number(b.year) || null,
    fuelType: b.fuelType || 'Benzin', km: Math.max(0, Number(b.km) || 0), fuelLevel: 100, status: b.status === 'bakimda' ? 'bakimda' : 'musait',
    transmission: b.transmission === 'Otomatik' ? 'Otomatik' : 'Manuel', mtv: { amount: Math.max(0, Number(b.mtvAmount) || 0), paid: {} }, issues: [],
    inspectionDate: b.inspectionDate || null, insuranceDate: b.insuranceDate || null, notes: String(b.notes || '').slice(0, 500),
    currentAssignmentId: null, lastLocation: null, track: [], createdAt: now(), tagCode: genTag() };
  db.vehicles.push(v);
  logEvent('vehicle_added', { user, vehicle: v, message: `${v.plate} (${v.brand} ${v.model}) filoya eklendi` });
  broadcast('vehicle', vehicleView(v, { admin: true }));
  return v;
}
function applyVehicleEdit(v, b) {
  for (const k of ['brand', 'model', 'fuelType', 'inspectionDate', 'insuranceDate', 'notes']) if (k in b) v[k] = b[k] ? String(b[k]).slice(0, 500) : null;
  if (['Manuel', 'Otomatik'].includes(b.transmission)) v.transmission = b.transmission;
  if ('mtvAmount' in b) v.mtv.amount = Math.max(0, Number(b.mtvAmount) || 0);
  if ('year' in b) v.year = Number(b.year) || null;
  if ('km' in b && Number.isFinite(Number(b.km))) v.km = Math.max(0, Number(b.km));
  if ('status' in b && v.status !== 'kullanimda' && ['musait', 'bakimda'].includes(b.status)) v.status = b.status;
  save();
  broadcast('vehicle', vehicleView(v, { admin: true }));
}
const REQ_FIELDS = ['brand', 'model', 'year', 'fuelType', 'transmission', 'km', 'inspectionDate', 'insuranceDate', 'notes'];
function vreqView(q) {
  const u = db.users.find((x) => x.id === q.userId);
  const v = q.vehicleId ? db.vehicles.find((x) => x.id === q.vehicleId) : null;
  return { ...q, userName: u?.name || '-', userPhone: u?.phone || '', department: u?.department || '', vehicle: v ? { plate: v.plate, brand: v.brand, model: v.model } : null };
}
function sosView(x) {
  const u = db.users.find((y) => y.id === x.userId);
  const v = x.vehicleId ? db.vehicles.find((y) => y.id === x.vehicleId) : null;
  return { ...x, userName: u?.name, phone: u?.phone, email: u?.email, department: u?.department, tc: u?.tc, plate: v?.plate || null };
}
function ratingView(r, withFrom = false) {
  const v = db.vehicles.find((x) => x.id === r.vehicleId);
  const out = { id: r.id, score: r.score, comment: r.comment, ts: r.ts, plate: v?.plate || '-', returnHandoverId: r.returnHandoverId };
  if (withFrom) { out.fromName = db.users.find((x) => x.id === r.fromUserId)?.name || '-'; out.toName = db.users.find((x) => x.id === r.toUserId)?.name || '-'; out.toUserId = r.toUserId; }
  return out;
}
function staffStatus(u) {
  return { eligibility: eligibility(u), warnings: u.warnings || 0, rating: ratingStats(u.id), banUntil: u.banUntil && new Date(u.banUntil) > new Date() ? u.banUntil : null, banReason: u.banReason || null,
    decision: u.decision || null, notices: (u.notices || []).filter((n) => !n.read) };
}

// ---------- API ----------
async function api(req, res, url, isAdminPort = false) {
  const p = url.pathname;
  // Yönetici ve personel tamamen ayrı: yönetici işlemleri yalnızca yönetici kapısından, personel girişi yalnızca personel kapısından
  const adminOnly = p.startsWith('/api/admin/') || p === '/api/login/admin';
  const staffOnly = p === '/api/login/staff' || p === '/api/password-reset' || p === '/api/ai/ask';
  if ((adminOnly && !isAdminPort) || (staffOnly && isAdminPort)) return err(res, 404, 'Bulunamadı');
  const m = req.method;
  const ip = req.socket.remoteAddress;

  // --- Giriş ---
  if (p === '/api/login/staff' && m === 'POST') {
    const { tc, password } = await readJSON(req);
    const key = 'staff:' + ip + ':' + tc;
    if (rateLimited(key)) return err(res, 429, 'Çok fazla hatalı deneme. 5 dakika sonra tekrar deneyin.', 'rate');
    if (!validTC(String(tc || ''))) return err(res, 400, 'Geçerli bir T.C. kimlik numarası girin.', 'bad_tc');
    const u = db.users.find((x) => x.role === 'staff' && x.tc === tc);
    if (!u || u.active === false || !checkPassword(password || '', u.salt, u.hash)) { noteFail(key); return err(res, 401, 'T.C. kimlik no veya şifre hatalı.', 'bad_login'); }
    attempts.delete(key);
    return send(res, 200, { token: createSession(u), user: userPublic(u) });
  }
  if (p === '/api/login/admin' && m === 'POST') {
    const { username, password } = await readJSON(req);
    const key = 'admin:' + ip + ':' + username;
    if (rateLimited(key)) return err(res, 429, 'Çok fazla hatalı deneme. 5 dakika sonra tekrar deneyin.', 'rate');
    const u = db.users.find((x) => x.role === 'admin' && x.username === String(username || '').trim().toLowerCase());
    if (!u || u.active === false || !checkPassword(password || '', u.salt, u.hash)) { noteFail(key); return err(res, 401, 'Kullanıcı adı veya şifre hatalı.', 'bad_admin_login'); }
    attempts.delete(key);
    return send(res, 200, { token: createSession(u), user: userPublic(u) });
  }

  if (p === '/api/config' && m === 'GET') {
    return send(res, 200, { app: 'maks-filo', adminUrl: process.env.ADMIN_URL || null, staffUrl: process.env.STAFF_URL || null, aiEnabled: aiAvailable(), smsTestMode: true });
  }
  if (p === '/api/password-reset' && m === 'POST') {
    const b = await readJSON(req);
    const key = 'pw:' + ip;
    if (rateLimited(key)) return err(res, 429, 'Çok fazla deneme. 5 dakika sonra tekrar deneyin.', 'rate');
    noteFail(key); // her talep sayılır (5 talep / 5 dk)
    const tc = String(b.tc || '').trim();
    if (!validTC(tc)) return err(res, 400, 'Geçerli bir T.C. kimlik numarası girin.', 'bad_tc');
    const u = db.users.find((x) => x.role === 'staff' && x.tc === tc);
    if (u && !db.pwRequests.some((q) => q.userId === u.id && q.status === 'pending')) {
      const q = { id: uid('w'), userId: u.id, note: String(b.note || '').slice(0, 300), phone: String(b.phone || '').slice(0, 30), status: 'pending', createdAt: now() };
      db.pwRequests.push(q);
      logEvent('pw_request', { user: u, message: `${u.name} yeni şifre talep etti`, data: { id: q.id } });
      broadcast('pwreq', pwView(q));
    }
    // Hesabın var olup olmadığını belli etme
    return send(res, 200, { ok: true });
  }

  const user = auth(req, url);
  if (!user) return err(res, 401, 'Oturum geçersiz. Lütfen tekrar giriş yapın.', 'session');
  const isAdmin = user.role === 'admin';

  if (p === '/api/logout' && m === 'POST') { delete db.sessions[getToken(req, url)]; save(); return send(res, 200, { ok: true }); }
  if (p === '/api/me' && m === 'GET') {
    const a = activeAssignmentOf(user.id);
    const v = a ? db.vehicles.find((x) => x.id === a.vehicleId) : null;
    return send(res, 200, { user: userPublic(user), activeAssignment: a ? { ...a, vehicle: vehicleView(v) } : null, status: user.role === 'staff' ? staffStatus(user) : null });
  }
  if (p === '/api/me/notices/read' && m === 'POST') {
    const { ids } = await readJSON(req);
    for (const n of user.notices || []) if (!ids || ids.includes(n.id)) n.read = true;
    save(); return send(res, 200, { ok: true });
  }
  if (p === '/api/my/ratings' && m === 'GET') {
    return send(res, 200, { stats: ratingStats(user.id), list: db.ratings.filter((r) => r.toUserId === user.id).slice(-20).reverse().map((r) => ratingView(r)) });
  }
  if (p === '/api/me/onboarded' && m === 'POST') { user.onboarded = true; save(); return send(res, 200, { ok: true }); }
  if (p === '/api/me/verify/send' && m === 'POST') {
    const { channel } = await readJSON(req);
    if (!['phone', 'email'].includes(channel)) return err(res, 400, 'Geçersiz kanal');
    const to = channel === 'phone' ? user.phone : user.email;
    if (channel === 'phone' ? !normPhone(to) : !validEmail(to)) return err(res, 400, 'Önce geçerli bir iletişim bilgisi girin.', 'contact_bad');
    const st = user.verify[channel] ||= { sent: [] };
    const nowMs = Date.now();
    st.sent = (st.sent || []).filter((x) => nowMs - x < 864e5);
    const last = st.sent[st.sent.length - 1];
    if (last && nowMs - last < VERIFY.cooldownSec * 1000) return err(res, 429, 'Yeni kod için biraz bekleyin.', 'code_wait', { sec: Math.ceil((VERIFY.cooldownSec * 1000 - (nowMs - last)) / 1000) });
    if (st.sent.length >= VERIFY.perDay) return err(res, 429, 'Günlük kod gönderme sınırına ulaştınız.', 'code_limit');
    const code = String(crypto.randomInt(100000, 1000000));
    Object.assign(st, { hash: crypto.createHash('sha256').update(code + user.id).digest('hex'), exp: nowMs + VERIFY.ttlMin * 60e3, attempts: 0 });
    st.sent.push(nowMs);
    sendCode(channel, to, code, user); save();
    return send(res, 200, { ok: true, cooldown: VERIFY.cooldownSec, remainingToday: VERIFY.perDay - st.sent.length, testMode: true, to });
  }
  if (p === '/api/me/verify/confirm' && m === 'POST') {
    const { channel, code } = await readJSON(req);
    const st = user.verify?.[channel];
    if (!st || !st.hash || Date.now() > st.exp) return err(res, 400, 'Kodun süresi doldu, yeni kod isteyin.', 'code_expired');
    if (st.attempts >= VERIFY.maxAttempts) return err(res, 429, 'Çok fazla hatalı deneme. Yeni kod isteyin.', 'code_attempts');
    if (crypto.createHash('sha256').update(String(code || '').trim() + user.id).digest('hex') !== st.hash) {
      st.attempts++; save();
      return err(res, 400, 'Kod hatalı.', 'code_bad', { left: VERIFY.maxAttempts - st.attempts });
    }
    st.hash = null;
    if (channel === 'phone') user.phoneVerified = true; else user.emailVerified = true;
    save(); broadcast('staff', { id: user.id });
    return send(res, 200, { ok: true, phoneVerified: user.phoneVerified, emailVerified: user.emailVerified });
  }
  if (p === '/api/me/contact' && m === 'POST') {
    const b = await readJSON(req);
    if (b.email !== undefined) {
      if (!validEmail(b.email)) return err(res, 400, 'Geçerli bir e-posta adresi girin.', 'email_bad');
      const e = String(b.email).trim().toLowerCase();
      if (e !== user.email) { user.email = e; user.emailVerified = false; }
    }
    if (b.phone !== undefined) {
      const ph = normPhone(b.phone);
      if (!ph) return err(res, 400, 'Geçerli bir cep telefonu girin (5xx xxx xx xx).', 'phone_bad');
      if (ph !== user.phone) { user.phone = ph; user.phoneVerified = false; }
    }
    save();
    return send(res, 200, userPublic(user));
  }
  if (p === '/api/my/track' && m === 'GET') {
    const a = activeAssignmentOf(user.id);
    const v = a && db.vehicles.find((x) => x.id === a.vehicleId);
    return send(res, 200, { track: v?.track || [], route: a?.route || user.plannedRoute || null, gpsKm: a ? Math.round((a.gpsKm || 0) * 10) / 10 : null });
  }
  if (p === '/api/my/route' && (m === 'POST' || m === 'DELETE')) {
    const a = activeAssignmentOf(user.id);
    if (m === 'DELETE') { if (a) a.route = null; user.plannedRoute = null; save(); return send(res, 200, { ok: true }); }
    const b = await readJSON(req);
    const coords = Array.isArray(b.coords) ? b.coords.filter((c) => Array.isArray(c) && c.length >= 2 && isFinite(c[0]) && isFinite(c[1])).slice(0, 2000).map((c) => [Number(c[0]), Number(c[1])]) : [];
    if (coords.length < 2) return err(res, 400, 'Geçersiz güzergâh');
    const route = { destName: String(b.destName || '').slice(0, 120), destLat: Number(b.destLat), destLng: Number(b.destLng), coords,
      distanceKm: Number(b.distanceKm) || null, durationMin: Number(b.durationMin) || null, createdAt: now() };
    if (a) { a.route = route; const v = db.vehicles.find((x) => x.id === a.vehicleId); if (v) broadcast('vehicle', vehicleView(v, { admin: true })); }
    else user.plannedRoute = route;
    save();
    return send(res, 200, { ok: true, route });
  }
  if (p === '/api/ai/ask' && m === 'POST') {
    const b = await readJSON(req);
    return send(res, 200, await answerQuestion(user, String(b.question || '').slice(0, 600), b.lang, false));
  }
  if (p === '/api/me/password' && m === 'POST') {
    const { current, next } = await readJSON(req);
    if (!checkPassword(current || '', user.salt, user.hash)) return err(res, 400, 'Mevcut şifre hatalı.', 'pw_current');
    if (!next || String(next).length < 8) return err(res, 400, 'Yeni şifre en az 8 karakter olmalı.', 'pw_short');
    Object.assign(user, hashPassword(next)); save();
    return send(res, 200, { ok: true });
  }

  // --- Personel: adım olayları ---
  if (p === '/api/events' && m === 'POST') {
    const { type, vehicleId, plate } = await readJSON(req);
    if (!['plate_scanned', 'card_opened'].includes(type)) return err(res, 400, 'Geçersiz olay');
    const v = db.vehicles.find((x) => x.id === vehicleId) || null;
    logEvent(type, { user, vehicle: v, message: type === 'plate_scanned' ? `${user.name} plaka okuttu: ${v?.plate || fmtPlate(plate)}` : `${user.name} araç kartını açtı` });
    if (type === 'card_opened' && v && v.inspectionDate) {
      const d = daysUntil(v.inspectionDate);
      if (d !== null && d <= 30) logEvent('inspection_warning', { vehicle: v, user, message: d < 0 ? `${v.plate} muayenesi ${-d} gün GECİKMİŞ!` : `${v.plate} muayenesine ${d} gün kaldı`, data: { days: d } });
    }
    return send(res, 200, { ok: true });
  }

  // --- Plaka sorgulama (personel) ---
  if (p === '/api/vehicles/lookup' && m === 'GET') {
    const key = normPlate(url.searchParams.get('plate'));
    const v = db.vehicles.find((x) => x.plateKey === key);
    if (!v) return err(res, 404, 'Bu plaka filoda kayıtlı değil.', 'plate_nf');
    const out = vehicleView(v);
    const a = v.currentAssignmentId && db.assignments.find((x) => x.id === v.currentAssignmentId);
    out.inUseByMe = !!(a && a.userId === user.id);
    out.pendingRating = pendingRatingFor(v, user);
    return send(res, 200, out);
  }
  if (p === '/api/vehicles' && m === 'GET') {
    return send(res, 200, db.vehicles.filter((v) => v.status === 'musait' || db.assignments.some((a) => a.id === v.currentAssignmentId && a.userId === user.id)).map((v) => {
      const a = v.currentAssignmentId && db.assignments.find((x) => x.id === v.currentAssignmentId);
      const L = v.lastLocation;
      return { ...vehicleView(v), inUseByMe: !!(a && a.userId === user.id), pendingRequest: db.vehicleRequests.some((q) => q.vehicleId === v.id && q.status === 'pending'),
        lastLocation: L ? { lat: L.lat, lng: L.lng, ts: L.ts, speed: L.speed } : null };
    }));
  }
  // --- Puanlama: aracı sıradaki alan kişi önceki kullanıcıyı puanlar ---
  if (p === '/api/ratings' && m === 'POST') {
    const b = await readJSON(req);
    const score = Number(b.score);
    if (!Number.isInteger(score) || score < 1 || score > 5) return err(res, 400, '1 ile 5 arasında puan verin.', 'rate_score');
    const h = db.handovers.find((x) => x.id === b.returnHandoverId);
    const v = h && db.vehicles.find((x) => x.id === h.vehicleId);
    if (!v || pendingRatingFor(v, user)?.returnHandoverId !== h.id) return err(res, 409, 'Bu teslim için puanlama yapılamaz.', 'rate_na');
    const target = db.users.find((x) => x.id === h.userId);
    const r = { id: uid('t'), toUserId: target.id, fromUserId: user.id, vehicleId: v.id, returnHandoverId: h.id, score, comment: String(b.comment || '').slice(0, 300), ts: now() };
    db.ratings.push(r);
    addNotice(target, 'rated', { score });
    logEvent('rating', { user: target, vehicle: v, message: `${user.name}, ${target.name} kişisine ${score} puan verdi`, data: { score, from: user.name, comment: r.comment } });
    if (score <= 2) {
      banUser(target, 'rating');
      logEvent('ban', { user: target, message: `${target.name} ${score} puan aldı – ${BAN_DAYS} gün araç alamaz`, data: { reason: 'rating', until: target.banUntil, score } });
    } else if (score === 3) {
      target.decision = { status: 'pending', ratingId: r.id, ts: now() };
      addNotice(target, 'decision_pending', {});
      logEvent('rating_decision', { user: target, message: `${target.name} 3 puan aldı – araç kullanımı için yönetici kararı bekleniyor`, data: { score } });
    }
    save(); broadcast('staff', { id: target.id });
    return send(res, 200, { ok: true });
  }
  // --- Araç ekleme / düzenleme talebi (yönetici onayına gider) ---
  if (p === '/api/vehicle-requests/mine' && m === 'GET') {
    return send(res, 200, db.vehicleRequests.filter((q) => q.userId === user.id).slice(-30).reverse().map(vreqView));
  }
  if (p === '/api/vehicle-requests' && m === 'POST') {
    const b = await readJSON(req);
    const d = b.data || {};
    const clean = {};
    for (const k of REQ_FIELDS) if (k in d && d[k] !== '' && d[k] !== null) clean[k] = ['year', 'km'].includes(k) ? Number(d[k]) : String(d[k]).slice(0, 300);
    let q;
    if (b.type === 'add') {
      return err(res, 403, 'Personel araç ekleyemez; yalnızca düzenleme önerebilir.', 'no_add');
    }
    if (b.type === 'add') {
      const e = validateNewVehicle({ ...clean, plate: d.plate });
      if (e) return err(res, e.status, e.msg, e.key);
      const key = normPlate(d.plate);
      if (db.vehicleRequests.some((x) => x.status === 'pending' && x.type === 'add' && normPlate(x.plate) === key)) return err(res, 409, 'Bu plaka için bekleyen bir talep var.', 'req_dup');
      q = { id: uid('q'), type: 'add', vehicleId: null, plate: fmtPlate(key), data: { ...clean, plate: fmtPlate(key) }, before: null };
    } else if (b.type === 'edit') {
      const v = db.vehicles.find((x) => x.id === b.vehicleId);
      if (!v) return err(res, 404, 'Araç bulunamadı');
      const changes = {}, before = {};
      for (const [k, val] of Object.entries(clean)) if (String(v[k] ?? '') !== String(val)) { changes[k] = val; before[k] = v[k] ?? null; }
      if (!Object.keys(changes).length) return err(res, 400, 'Değişiklik yapmadınız.', 'req_nochange');
      if ('km' in changes && changes.km < v.km) return err(res, 400, 'Kilometre mevcut değerden düşük olamaz.', 'req_km');
      q = { id: uid('q'), type: 'edit', vehicleId: v.id, plate: v.plate, data: changes, before };
    } else return err(res, 400, 'Geçersiz işlem');
    Object.assign(q, { userId: user.id, status: 'pending', createdAt: now() });
    db.vehicleRequests.push(q);
    logEvent('vehicle_request', { user, message: `${user.name} ${q.plate} için araç ${q.type === 'add' ? 'ekleme' : 'düzenleme'} talebi gönderdi`, data: { type: q.type, plate: q.plate } });
    broadcast('vrequest', vreqView(q));
    return send(res, 200, vreqView(q));
  }
  // --- SOS ---
  if (p === '/api/sos' && m === 'POST') {
    const b = await readJSON(req);
    const num = (x) => (typeof x === 'number' && isFinite(x) ? x : null);
    const a = activeAssignmentOf(user.id);
    const x = { id: uid('s'), userId: user.id, ts: now(), lat: num(b.lat), lng: num(b.lng), accuracy: num(b.accuracy), vehicleId: a ? a.vehicleId : null, status: 'open' };
    db.sos.push(x);
    logEvent('sos', { user, vehicle: a ? db.vehicles.find((v) => v.id === a.vehicleId) : null, message: `ACİL DURUM: ${user.name} SOS gönderdi`, data: { sosId: x.id, lat: x.lat, lng: x.lng } });
    broadcast('sos', sosView(x));
    return send(res, 200, { ok: true, id: x.id });
  }
  if (p === '/api/vehicles/plates' && m === 'GET') {
    // OCR eşleştirmesi için sadece plaka listesi
    return send(res, 200, db.vehicles.map((v) => ({ plate: v.plate, key: v.plateKey })));
  }

  // --- Teslim alma / iade akışı ---
  if (p === '/api/handovers' && m === 'POST') {
    const { vehicleId, kind, lat, lng } = await readJSON(req);
    const v = db.vehicles.find((x) => x.id === vehicleId);
    if (!v) return err(res, 404, 'Araç bulunamadı');
    if (kind === 'pickup') {
      if (v.status !== 'musait') return err(res, 409, v.status === 'kullanimda' ? 'Bu araç şu anda başka bir personelde.' : 'Bu araç bakımda, teslim alınamaz.', v.status === 'kullanimda' ? 'veh_busy' : 'veh_maint');
      if (activeAssignmentOf(user.id)) return err(res, 409, 'Üzerinizde zaten bir araç var. Önce onu iade edin.', 'has_car');
      { const e = eligibilityError(user); if (e) return err(res, 403, e.msg, e.key, e.vars); }
      if (pendingRatingFor(v, user)) return err(res, 428, 'Önce aracı son kullanan kişiyi puanlayın.', 'need_rating');
      if (user.requiresApproval && !hasApprovedApptNow(user)) {
        const okReq = db.pickupRequests.find((q) => q.userId === user.id && q.vehicleId === v.id && q.status === 'approved' && !q.used && Date.now() - new Date(q.decidedAt).getTime() < 30 * 60e3);
        if (!okReq) {
          let q = db.pickupRequests.find((x) => x.userId === user.id && x.vehicleId === v.id && x.status === 'pending');
          if (!q) {
            q = { id: uid('p'), userId: user.id, vehicleId: v.id, status: 'pending', createdAt: now() };
            db.pickupRequests.push(q);
            logEvent('pickup_request', { user, vehicle: v, message: `${user.name} ${v.plate} aracını almak için onay bekliyor`, data: { id: q.id } });
            broadcast('preq', preqView(q));
          }
          save();
          return send(res, 202, { pendingApproval: true, requestId: q.id });
        }
      }
    } else if (kind === 'return') {
      const a = activeAssignmentOf(user.id);
      if (!a || a.vehicleId !== v.id) return err(res, 409, 'Bu araç sizde görünmüyor.', 'not_yours');
    } else return err(res, 400, 'Geçersiz işlem');
    // aynı kullanıcının eski taslaklarını iptal et
    db.handovers.forEach((h) => { if (h.userId === user.id && h.status === 'draft') h.status = 'cancelled'; });
    const h = { id: uid('h'), kind, vehicleId: v.id, userId: user.id, status: 'draft', startedAt: now(), startLoc: lat ? { lat, lng } : null };
    db.handovers.push(h);
    logEvent(kind === 'pickup' ? 'handover_started' : 'return_started', { user, vehicle: v, message: `${user.name} – ${v.plate} ${kind === 'pickup' ? 'teslim almaya' : 'iade etmeye'} başladı` });
    return send(res, 200, { id: h.id });
  }
  let mm;
  if ((mm = p.match(/^\/api\/handovers\/([\w]+)\/media$/)) && m === 'POST') {
    const h = db.handovers.find((x) => x.id === mm[1]);
    if (!h || h.userId !== user.id || h.status !== 'draft') return err(res, 404, 'Teslim kaydı bulunamadı');
    const mime = String(req.headers['content-type'] || '').split(';')[0];
    const ext = { 'image/jpeg': 'jpg', 'image/png': 'png', 'image/webp': 'webp', 'video/mp4': 'mp4', 'video/webm': 'webm', 'video/quicktime': 'mov' }[mime];
    if (!ext) return err(res, 415, 'Desteklenmeyen dosya türü');
    let meta = {};
    try { meta = JSON.parse(decodeURIComponent(req.headers['x-meta'] || '%7B%7D')); } catch {}
    const id = uid('m');
    const file = `${id}.${ext}`;
    const out = fs.createWriteStream(path.join(UPLOADS, file));
    let size = 0, aborted = false;
    await new Promise((resolve, reject) => {
      req.on('data', (c) => { size += c.length; if (size > MAX_UPLOAD && !aborted) { aborted = true; out.destroy(); req.destroy(); reject(Object.assign(new Error('Dosya çok büyük (en fazla 150 MB)'), { code: 413 })); } });
      req.pipe(out);
      out.on('finish', resolve); out.on('error', reject); req.on('error', reject);
    }).catch((e) => { fs.rm(path.join(UPLOADS, file), () => {}); throw e; });
    const num = (x) => (typeof x === 'number' && isFinite(x) ? x : null);
    const rec = { id, handoverId: h.id, vehicleId: h.vehicleId, userId: user.id, phase: h.kind === 'pickup' ? 'Teslim alma' : 'İade', type: mime.startsWith('video') ? 'video' : 'photo', mime, file, size,
      ts: typeof meta.ts === 'string' ? meta.ts : now(), serverTs: now(), lat: num(meta.lat), lng: num(meta.lng), accuracy: num(meta.accuracy) };
    db.media.push(rec);
    const v = db.vehicles.find((x) => x.id === h.vehicleId);
    logEvent('media_uploaded', { user, vehicle: v, message: `${user.name} – ${v.plate} için ${rec.type === 'video' ? 'video' : 'fotoğraf'} yükledi`, data: { media: mediaView(rec) } });
    broadcast('media', mediaView(rec));
    return send(res, 200, mediaView(rec));
  }
  if ((mm = p.match(/^\/api\/handovers\/([\w]+)\/complete$/)) && m === 'POST') {
    const h = db.handovers.find((x) => x.id === mm[1]);
    if (!h || h.userId !== user.id || h.status !== 'draft') return err(res, 404, 'Teslim kaydı bulunamadı');
    const v = db.vehicles.find((x) => x.id === h.vehicleId);
    const body = await readJSON(req, 3 * 1024 * 1024);
    const fuel = Number(body.fuel);
    let km = Number(body.km);
    // İade: km girilmediyse GPS ile otomatik hesapla (alış km + gidilen km, 0,1 km hassasiyet)
    if (h.kind === 'return' && (body.km == null || body.km === '' || body.km === 'auto')) {
      const a0 = activeAssignmentOf(user.id);
      km = Math.max(v.km, Math.round(((a0?.startKm ?? v.km) + (a0?.gpsKm || 0)) * 10) / 10);
    }
    km = Math.round(km * 10) / 10;
    if (!Number.isFinite(km) || km < 0) return err(res, 400, 'Geçerli bir kilometre girin.', 'km_bad');
    if (km < v.km) return err(res, 400, `Kilometre son kayıttan (${v.km.toLocaleString('tr-TR')} km) düşük olamaz.`, 'km_low', { km: v.km });
    if (km > v.km + 5000 && h.kind === 'pickup') return err(res, 400, 'Kilometre son kayıttan çok yüksek görünüyor, kontrol edin.', 'km_high');
    if (!Number.isFinite(fuel) || fuel < 0 || fuel > 100) return err(res, 400, 'Yakıt seviyesi 0-100 arasında olmalı.', 'fuel_bad');
    const vcode = String(body.verify?.code || '').trim().toUpperCase().replace(/^[A-Z0-9-]*:/, '').replace(/[^A-Z0-9]/g, '');
    if (!vcode) return err(res, 400, 'Aracın QR kodunu okutun veya NFC etiketine dokunun.', 'verify_req');
    if (vcode !== user.cardCode) return err(res, 400, 'Bu kart size ait değil.', 'card_bad');
    const vmethod = ['qr', 'nfc', 'code'].includes(body.verify.method) ? body.verify.method : 'code';
    if (!db.media.some((x) => x.handoverId === h.id)) return err(res, 400, 'En az bir fotoğraf veya video eklemelisiniz.', 'photo_req');
    if (h.kind === 'pickup' && v.status !== 'musait') return err(res, 409, 'Araç bu sırada başka biri tarafından alındı.', 'taken');
    Object.assign(h, { km, fuel, checklist: body.checklist || {}, notes: String(body.notes || '').slice(0, 1000), verify: { method: vmethod, at: now() }, status: 'completed', completedAt: now(), endLoc: body.lat ? { lat: body.lat, lng: body.lng } : null });
    logEvent('verified', { user, vehicle: v, message: `${user.name} – ${v.plate} ${vmethod.toUpperCase()} ile doğrulandı` });
    v.km = km; v.fuelLevel = fuel;
    if (h.endLoc) v.lastLocation = { lat: h.endLoc.lat, lng: h.endLoc.lng, ts: now(), speed: 0 };
    const issues = Object.entries(body.checklist || {}).filter(([, ok]) => ok === false).map(([k]) => k);
    if (issues.length) v.issues.push({ id: uid('i'), kind: h.kind, items: issues, notes: h.notes, userId: user.id, userName: user.name, ts: now(), handoverId: h.id, resolved: false });
    if (h.kind === 'pickup') {
      const a = { id: uid('a'), vehicleId: v.id, userId: user.id, pickupId: h.id, startedAt: now(), startKm: km, endedAt: null, gpsKm: 0 };
      for (const q of db.pickupRequests) if (q.userId === user.id && q.vehicleId === v.id && q.status === 'approved' && !q.used) q.used = true;
      db.assignments.push(a);
      v.status = 'kullanimda'; v.currentAssignmentId = a.id;
      for (const r of db.appointments) if (r.userId === user.id && r.status === 'approved' && Math.abs(Date.now() - apptStartMs(r)) <= 2 * 3600e3) r.status = 'used'; v.track = h.endLoc ? [[h.endLoc.lat, h.endLoc.lng, Date.now()]] : [];
      logEvent('handover_completed', { user, vehicle: v, message: `${v.plate} artık ${user.name} kullanımında${issues.length ? ` · ${issues.length} sorunlu madde` : ''}`, data: { kind: 'pickup', issues, notes: h.notes, km, fuel, handoverId: h.id } });
    } else {
      const a = activeAssignmentOf(user.id);
      if (a) { a.endedAt = now(); a.endKm = km; a.returnId = h.id; h.gpsKm = Math.round((a.gpsKm || 0) * 10) / 10; }
      v.status = body.needsMaintenance ? 'bakimda' : 'musait'; v.currentAssignmentId = null;
      logEvent('return_completed', { user, vehicle: v, message: `${user.name} ${v.plate} aracını iade etti · GPS ile ${(h.gpsKm ?? 0).toLocaleString('tr-TR', { minimumFractionDigits: 1, maximumFractionDigits: 1 })} km gidildi`, data: { kind: 'return', issues, notes: h.notes, km, fuel, handoverId: h.id, maintenance: v.status === 'bakimda', gpsKm: h.gpsKm } });
    }
    save();
    broadcast('vehicle', vehicleView(v, { admin: true }));
    return send(res, 200, { ok: true, vehicle: vehicleView(v), tripKm: h.kind === 'return' ? (h.gpsKm ?? 0) : null, km });
  }
  if ((mm = p.match(/^\/api\/handovers\/([\w]+)\/cancel$/)) && m === 'POST') {
    const h = db.handovers.find((x) => x.id === mm[1]);
    if (h && h.userId === user.id && h.status === 'draft') { h.status = 'cancelled'; save(); }
    return send(res, 200, { ok: true });
  }

  // --- GPS ---
  if (p === '/api/location' && m === 'POST') {
    const { lat, lng, speed, heading, accuracy } = await readJSON(req);
    if (typeof lat !== 'number' || typeof lng !== 'number' || Math.abs(lat) > 90 || Math.abs(lng) > 180) return err(res, 400, 'Geçersiz konum');
    const a = activeAssignmentOf(user.id);
    if (!a) return send(res, 200, { ok: true, tracking: false });
    const v = db.vehicles.find((x) => x.id === a.vehicleId);
    const num = (x) => (typeof x === 'number' && isFinite(x) ? x : null);
    a.lastRealTs = Date.now();
    recordLocation(a, v, user, { lat, lng, speed: num(speed), heading: num(heading), accuracy: num(accuracy) });
    return send(res, 200, { ok: true, tracking: true, gpsKm: Math.round((a.gpsKm || 0) * 10) / 10 });
  }

  if ((mm = p.match(/^\/api\/pickup-requests\/([\w]+)$/)) && m === 'GET') {
    const q = db.pickupRequests.find((x) => x.id === mm[1] && x.userId === user.id);
    if (!q) return err(res, 404, 'Bulunamadı');
    return send(res, 200, { id: q.id, status: q.status, note: q.note || '' });
  }

  // --- Personelin kendi geçmişi ---
  if (p === '/api/my/history' && m === 'GET') {
    const list = db.assignments.filter((a) => a.userId === user.id).slice(-20).reverse().map((a) => {
      const v = db.vehicles.find((x) => x.id === a.vehicleId);
      return { ...a, plate: v?.plate, brand: v?.brand, model: v?.model };
    });
    return send(res, 200, list);
  }

  // --- Randevu paneli (personel) ---
  if (p === '/api/appointments/mine' && m === 'GET') {
    return send(res, 200, db.appointments.filter((r) => r.userId === user.id).sort((a, b) => b.createdAt.localeCompare(a.createdAt)).slice(0, 50).map((r) => apptView(r)));
  }
  if (p === '/api/appointments' && m === 'POST') {
    const b = await readJSON(req);
    const hm = /^([01]\d|2[0-3]):[0-5]\d$/;
    if (!/^\d{4}-\d{2}-\d{2}$/.test(b.date || '') || !hm.test(b.start || '') || !hm.test(b.end || '')) return err(res, 400, 'Tarih ve saatleri eksiksiz girin.', 'ap_fields');
    if (toMin(b.end) <= toMin(b.start)) return err(res, 400, 'Bitiş saati başlangıçtan sonra olmalı.', 'ap_end');
    const d = daysUntil(b.date);
    if (d < 0 || d > 7) return err(res, 400, 'Randevu bugünden itibaren en fazla 7 gün sonrası için alınabilir.', 'ap_range');
    { const e = eligibilityError(user); if (e) return err(res, 403, e.msg, e.key, e.vars); }
    if (d === 0) { const n = new Date(); if (toMin(b.start) < n.getHours() * 60 + n.getMinutes()) return err(res, 400, 'Geçmiş bir saate randevu alınamaz.', 'ap_past'); }
    if (!(b.jobType in JOB_TYPES)) b.jobType = 'saha';
    if (!String(b.purpose || '').trim()) return err(res, 400, 'Görev açıklaması zorunludur.', 'ap_purpose');
    const mine = db.appointments.filter((r) => r.userId === user.id && (r.status === 'pending' || r.status === 'approved'));
    if (mine.some((r) => overlaps(r, b))) return err(res, 409, 'Bu saat aralığında zaten bir randevunuz var.', 'ap_overlap');
    const r = { id: uid('r'), userId: user.id, date: b.date, start: b.start, end: b.end, jobType: b.jobType, purpose: String(b.purpose).slice(0, 300), destination: String(b.destination || '').slice(0, 120),
      transmission: ['Manuel', 'Otomatik'].includes(b.transmission) ? b.transmission : 'any', status: 'pending', vehicleId: null, createdAt: now() };
    db.appointments.push(r);
    const an = apptAnalysis(r);
    logEvent('appointment_created', { user, message: `${user.name} ${r.date} ${r.start}-${r.end} için araç talep etti`, data: { appointmentId: r.id, date: r.date, start: r.start, end: r.end, jobType: r.jobType, busy: an.busy } });
    broadcast('appointment', apptView(r, true));
    return send(res, 200, apptView(r));
  }
  if ((mm = p.match(/^\/api\/appointments\/([\w]+)\/cancel$/)) && m === 'POST') {
    const r = db.appointments.find((x) => x.id === mm[1] && x.userId === user.id);
    if (!r || !['pending', 'approved'].includes(r.status)) return err(res, 404, 'Randevu bulunamadı');
    r.status = 'cancelled'; r.decidedAt = now(); save();
    broadcast('appointment', apptView(r, true));
    return send(res, 200, apptView(r));
  }

  // Personelin kendi yüklediği medyayı görebilmesi
  if ((mm = p.match(/^\/api\/media\/([\w]+)\/file$/)) && m === 'GET') {
    const rec = db.media.find((x) => x.id === mm[1]);
    if (!rec || (!isAdmin && rec.userId !== user.id)) return err(res, 404, 'Bulunamadı');
    return serveFile(req, res, path.join(UPLOADS, rec.file), rec.mime, true);
  }

  // ===================== YÖNETİCİ =====================
  if (!isAdmin) return err(res, 403, 'Bu işlem için yönetici yetkisi gerekir.');

  if (p === '/api/admin/stream' && m === 'GET') {
    res.writeHead(200, { 'Content-Type': 'text/event-stream', 'Cache-Control': 'no-cache', Connection: 'keep-alive', 'X-Accel-Buffering': 'no' });
    res.write('retry: 3000\n\n');
    streams.add(res);
    req.on('close', () => streams.delete(res));
    return;
  }
  if (p === '/api/admin/overview' && m === 'GET') {
    const vehicles = db.vehicles.map((v) => vehicleView(v, { admin: true }));
    return send(res, 200, {
      vehicles,
      events: db.events.slice(0, 150),
      media: db.media.slice(-200).reverse().map(mediaView),
      staff: db.users.filter((u) => u.role === 'staff' && !u.deleted).map((u) => userPublic(u, true)),
      outbox: (db.outbox || []).slice(0, 30), aiEnabled: aiAvailable(),
      admins: db.users.filter((u) => u.role === 'admin').map((u) => userPublic(u, true)),
      appointments: db.appointments.filter((r) => r.status !== 'cancelled' || daysUntil(r.date) >= -1).slice(-300).reverse().map((r) => apptView(r, true)),
      handovers: db.handovers.filter((h) => h.status === 'completed' && !h.archived).slice(-100).reverse().map(handoverView),
      archivedCount: db.handovers.filter((h) => h.archived).length, archiveDays: ARCHIVE_DAYS, simOn: sim.on,
      pickupRequests: db.pickupRequests.filter((q) => q.status === 'pending' || Date.now() - new Date(q.createdAt).getTime() < 864e5).slice(-30).reverse().map(preqView),
      pwRequests: db.pwRequests.slice(-30).reverse().map(pwView),
      vehicleRequests: db.vehicleRequests.slice(-100).reverse().map(vreqView),
      sos: db.sos.slice(-30).reverse().map(sosView),
      ratings: db.ratings.slice(-100).reverse().map((r) => ratingView(r, true)),
    });
  }
  if (p === '/api/admin/vehicles' && m === 'POST') {
    const b = await readJSON(req);
    const e = validateNewVehicle(b);
    if (e) return err(res, e.status, e.msg, e.key);
    const v = createVehicle(b, user);
    return send(res, 200, vehicleView(v, { admin: true }));
  }
  // Yönetici kullanımdaki aracı her durumda iptal eder (kullanımı sonlandırır)
  if ((mm = p.match(/^\/api\/admin\/vehicles\/([\w]+)\/release$/)) && m === 'POST') {
    const v = db.vehicles.find((x) => x.id === mm[1]);
    if (!v) return err(res, 404, 'Araç bulunamadı');
    const b = await readJSON(req);
    const note = String(b.note || '').slice(0, 300);
    const a = db.assignments.find((x) => x.vehicleId === v.id && !x.endedAt);
    const driver = a ? db.users.find((u) => u.id === a.userId) : null;
    if (a) {
      const gps = Math.round((a.gpsKm || 0) * 10) / 10;
      Object.assign(a, { endedAt: now(), endKm: Math.max(v.km, Math.round(((a.startKm ?? v.km) + (a.gpsKm || 0)) * 10) / 10), releasedBy: user.name, releaseNote: note });
      v.km = a.endKm;
      if (driver) addNotice(driver, 'released', { plate: v.plate, note });
      logEvent('vehicle_released', { user: driver || user, vehicle: v, message: `${user.name} ${v.plate} aracının kullanımını iptal etti${driver ? ` (${driver.name})` : ''} · GPS ${gps.toLocaleString('tr-TR', { minimumFractionDigits: 1, maximumFractionDigits: 1 })} km${note ? ` · “${note}”` : ''}`, data: { by: user.name, note, gpsKm: gps } });
    }
    // Yarım kalmış teslim kayıtları ve bekleyen alma talepleri de iptal
    for (const h of db.handovers) if (h.vehicleId === v.id && h.status === 'draft') h.status = 'cancelled';
    for (const q of db.pickupRequests) if (q.vehicleId === v.id && q.status === 'pending') { q.status = 'rejected'; q.note = note || 'Yönetici iptal etti'; }
    v.status = v.status === 'bakimda' ? 'bakimda' : 'musait'; v.currentAssignmentId = null;
    save();
    broadcast('vehicle', vehicleView(v, { admin: true }));
    if (driver) broadcast('staff', userPublic(driver, true));
    return send(res, 200, { ok: true, released: !!a });
  }
  if ((mm = p.match(/^\/api\/admin\/vehicles\/([\w]+)\/mtv$/)) && m === 'POST') {
    const v = db.vehicles.find((x) => x.id === mm[1]);
    if (!v) return err(res, 404, 'Araç bulunamadı');
    const { period, paid, amount } = await readJSON(req);
    if (amount !== undefined) v.mtv.amount = Math.max(0, Number(amount) || 0);
    if (period) { if (!/^\d{4}-[12]$/.test(period)) return err(res, 400, 'Geçersiz dönem'); if (paid) v.mtv.paid[period] = now(); else delete v.mtv.paid[period]; }
    save(); broadcast('vehicle', vehicleView(v, { admin: true }));
    return send(res, 200, vehicleView(v, { admin: true }));
  }
  if ((mm = p.match(/^\/api\/admin\/vehicles\/([\w]+)\/issues\/([\w]+)\/resolve$/)) && m === 'POST') {
    const v = db.vehicles.find((x) => x.id === mm[1]);
    const i = v && v.issues.find((x) => x.id === mm[2]);
    if (!i) return err(res, 404, 'Kayıt bulunamadı');
    i.resolved = true; i.resolvedAt = now(); i.resolvedBy = user.name; save();
    broadcast('vehicle', vehicleView(v, { admin: true }));
    return send(res, 200, vehicleView(v, { admin: true }));
  }
  if ((mm = p.match(/^\/api\/admin\/vehicles\/([\w]+)$/))) {
    const v = db.vehicles.find((x) => x.id === mm[1]);
    if (!v) return err(res, 404, 'Araç bulunamadı');
    if (m === 'GET') {
      return send(res, 200, { ...vehicleView(v, { admin: true }), allIssues: v.issues.slice().reverse(),
        history: db.handovers.filter((h) => h.vehicleId === v.id && h.status === 'completed' && !h.archived).slice(-15).reverse().map(handoverView),
        archivedCount: db.handovers.filter((h) => h.vehicleId === v.id && h.archived).length,
        appointments: db.appointments.filter((r) => r.vehicleId === v.id && r.status === 'approved' && daysUntil(r.date) >= 0).map((r) => apptView(r)) });
    }
    if (m === 'PUT') {
      applyVehicleEdit(v, await readJSON(req));
      return send(res, 200, vehicleView(v, { admin: true }));
    }
    if (m === 'DELETE') {
      if (v.status === 'kullanimda') return err(res, 409, 'Kullanımdaki araç silinemez.');
      db.vehicles = db.vehicles.filter((x) => x !== v); save();
      broadcast('vehicle_removed', { id: v.id });
      return send(res, 200, { ok: true });
    }
  }
  if (p === '/api/admin/users' && m === 'POST') {
    const b = await readJSON(req);
    if (!b.name || !b.password || String(b.password).length < 8) return err(res, 400, 'Ad soyad ve en az 8 karakterlik şifre zorunludur.');
    const phone = normPhone(b.phone);
    if (!phone) return err(res, 400, 'Geçerli bir cep telefonu girin (5xx xxx xx xx).', 'phone_bad');
    if (!validEmail(b.email)) return err(res, 400, 'Geçerli bir e-posta adresi girin.', 'email_bad');
    const base = { name: String(b.name).slice(0, 80), phone, email: String(b.email).trim().toLowerCase().slice(0, 80), department: String(b.department || '').slice(0, 60) };
    let u;
    if (b.role === 'admin') {
      const username = String(b.username || '').trim().toLowerCase();
      if (!/^[a-z0-9._-]{3,30}$/.test(username)) return err(res, 400, 'Geçerli bir kullanıcı adı girin.');
      if (db.users.some((x) => x.username === username)) return err(res, 409, 'Bu kullanıcı adı kullanılıyor.');
      u = { role: 'admin', username, ...base };
    } else {
      const tc = String(b.tc || '').trim();
      if (!validTC(tc)) return err(res, 400, 'Geçersiz T.C. kimlik numarası.');
      if (db.users.some((x) => x.tc === tc)) return err(res, 409, 'Bu T.C. ile kayıtlı personel var.');
      u = { role: 'staff', tc, ...base };
    }
    const rec = { id: uid('u'), ...u, ...hashPassword(b.password), onboarded: false, active: true, createdAt: now(),
      phoneVerified: false, emailVerified: false, verify: {}, cardCode: genTag(), warnings: 0, warningLog: [], notices: [], incidents: [], requiresApproval: false };
    db.users.push(rec); save();
    return send(res, 200, userPublic(rec));
  }
  if ((mm = p.match(/^\/api\/admin\/users\/([\w]+)$/))) {
    const u = db.users.find((x) => x.id === mm[1]);
    if (!u) return err(res, 404, 'Kullanıcı bulunamadı');
    if (m === 'PUT') {
      const b = await readJSON(req);
      if ('phone' in b) { const ph = normPhone(b.phone); if (!ph) return err(res, 400, 'Geçerli bir cep telefonu girin (5xx xxx xx xx).', 'phone_bad'); if (ph !== u.phone) { u.phone = ph; u.phoneVerified = false; } }
      if ('email' in b) { if (!validEmail(b.email)) return err(res, 400, 'Geçerli bir e-posta adresi girin.', 'email_bad'); const e = String(b.email).trim().toLowerCase(); if (e !== u.email) { u.email = e; u.emailVerified = false; } }
      for (const k of ['name', 'department']) if (k in b) u[k] = String(b[k] || '').slice(0, 80);
      if ('requiresApproval' in b) u.requiresApproval = !!b.requiresApproval;
      if (b.password) { if (String(b.password).length < 8) return err(res, 400, 'Şifre en az 8 karakter olmalı.'); Object.assign(u, hashPassword(b.password)); }
      if ('active' in b && u.id !== user.id) {
        u.active = !!b.active;
        if (!u.active) for (const [k, s] of Object.entries(db.sessions)) if (s.userId === u.id) delete db.sessions[k];
      }
      save();
      return send(res, 200, userPublic(u));
    }
    if (m === 'DELETE') {
      if (u.role !== 'staff') return err(res, 400, 'Yalnızca personel silinebilir.');
      if (activeAssignmentOf(u.id)) return err(res, 409, 'Üzerinde araç olan personel silinemez; önce aracı iade etmeli.', 'del_has_car');
      Object.assign(u, { deleted: true, active: false, deletedAt: now(), deletedBy: user.name });
      for (const [k, x] of Object.entries(db.sessions)) if (x.userId === u.id) delete db.sessions[k];
      for (const r of db.appointments) if (r.userId === u.id && ['pending', 'approved'].includes(r.status)) r.status = 'cancelled';
      logEvent('staff_deleted', { user: u, message: `${user.name}, ${u.name} personelini sildi` });
      save(); broadcast('staff', { id: u.id });
      return send(res, 200, { ok: true });
    }
  }
  if ((mm = p.match(/^\/api\/admin\/users\/([\w]+)\/card$/)) && m === 'POST') {
    const u = db.users.find((x) => x.id === mm[1] && x.role === 'staff');
    if (!u) return err(res, 404, 'Kullanıcı bulunamadı');
    u.cardCode = genTag(); save();
    return send(res, 200, userPublic(u, true));
  }
  if (p === '/api/admin/ai/ask' && m === 'POST') {
    const b = await readJSON(req);
    return send(res, 200, await answerQuestion(user, String(b.question || '').slice(0, 600), b.lang, true));
  }
  if ((mm = p.match(/^\/api\/admin\/users\/([\w]+)\/profile$/)) && m === 'GET') {
    const u = db.users.find((x) => x.id === mm[1]);
    if (!u) return err(res, 404, 'Kullanıcı bulunamadı');
    return send(res, 200, { ...userPublic(u, true), ratings: db.ratings.filter((r) => r.toUserId === u.id).slice().reverse().map((r) => ratingView(r, true)),
      given: db.ratings.filter((r) => r.fromUserId === u.id).slice(-10).reverse().map((r) => ratingView(r, true)),
      appointments: db.appointments.filter((r) => r.userId === u.id).slice(-10).reverse().map((r) => apptView(r)) });
  }
  if ((mm = p.match(/^\/api\/admin\/users\/([\w]+)\/(decision|unban)$/)) && m === 'POST') {
    const u = db.users.find((x) => x.id === mm[1] && x.role === 'staff');
    if (!u) return err(res, 404, 'Kullanıcı bulunamadı');
    if (mm[2] === 'decision') {
      const { allow } = await readJSON(req);
      if (!u.decision || u.decision.status !== 'pending') return err(res, 409, 'Bekleyen karar yok.');
      u.decision = { ...u.decision, status: allow ? 'allowed' : 'denied', decidedBy: user.name, decidedAt: now() };
      if (allow) addNotice(u, 'decision_allowed', {}); else banUser(u, 'decision');
      logEvent('decision', { user: u, message: `${user.name}: ${u.name} ${allow ? 'araç alabilir' : `${BAN_DAYS} gün araç alamaz`}`, data: { allow } });
    } else {
      u.banUntil = null; u.banReason = null; u.warnings = 0;
      if (u.decision?.status === 'pending') u.decision.status = 'allowed';
      addNotice(u, 'unbanned', {});
    }
    save(); broadcast('staff', { id: u.id });
    return send(res, 200, userPublic(u, true));
  }
  if ((mm = p.match(/^\/api\/admin\/vehicle-requests\/([\w]+)\/(approve|reject)$/)) && m === 'POST') {
    const q = db.vehicleRequests.find((x) => x.id === mm[1]);
    if (!q || q.status !== 'pending') return err(res, 404, 'Bekleyen talep bulunamadı');
    const b = await readJSON(req);
    const requester = db.users.find((x) => x.id === q.userId);
    if (mm[2] === 'approve') {
      if (q.type === 'add') {
        const e = validateNewVehicle(q.data);
        if (e) return err(res, e.status, e.msg, e.key);
        const v = createVehicle(q.data, user); q.vehicleId = v.id;
      } else {
        const v = db.vehicles.find((x) => x.id === q.vehicleId);
        if (!v) return err(res, 404, 'Araç bulunamadı');
        applyVehicleEdit(v, q.data);
      }
      q.status = 'approved';
    } else q.status = 'rejected';
    q.note = String(b.note || '').slice(0, 300); q.decidedAt = now(); q.decidedBy = user.name;
    if (requester) addNotice(requester, q.status === 'approved' ? 'vreq_approved' : 'vreq_rejected', { plate: q.plate, kind: q.type, note: q.note });
    save(); broadcast('vrequest', vreqView(q));
    return send(res, 200, vreqView(q));
  }
  if (p === '/api/admin/sim' && m === 'POST') {
    const { on } = await readJSON(req);
    if (on) startSim(true); else stopSim();
    return send(res, 200, { on: sim.on, inUse: db.assignments.filter((a) => !a.endedAt).length });
  }
  if (p === '/api/admin/handovers/archive' && m === 'GET') {
    return send(res, 200, db.handovers.filter((h) => h.archived).slice(-500).reverse().map(handoverView));
  }
  if ((mm = p.match(/^\/api\/admin\/vehicles\/([\w]+)\/tag$/)) && m === 'POST') {
    const v = db.vehicles.find((x) => x.id === mm[1]);
    if (!v) return err(res, 404, 'Araç bulunamadı');
    v.tagCode = genTag(); save();
    return send(res, 200, vehicleView(v, { admin: true }));
  }
  if ((mm = p.match(/^\/api\/admin\/users\/([\w]+)\/incidents(?:\/([\w]+))?$/))) {
    const u = db.users.find((x) => x.id === mm[1] && x.role === 'staff');
    if (!u) return err(res, 404, 'Kullanıcı bulunamadı');
    if (m === 'POST' && !mm[2]) {
      const b = await readJSON(req);
      if (!INCIDENT_TYPES.includes(b.type)) return err(res, 400, 'Kayıt türünü seçin.');
      if (!String(b.description || '').trim()) return err(res, 400, 'Açıklama zorunludur.');
      u.incidents.push({ id: uid('k'), type: b.type, date: /^\d{4}-\d{2}-\d{2}$/.test(b.date || '') ? b.date : now().slice(0, 10), description: String(b.description).slice(0, 500), addedBy: user.name, ts: now() });
      if (['kaza', 'sicil', 'ehliyet'].includes(b.type)) u.requiresApproval = true;
    } else if (m === 'DELETE' && mm[2]) {
      u.incidents = u.incidents.filter((x) => x.id !== mm[2]);
    } else return err(res, 405, 'Desteklenmeyen işlem');
    save(); broadcast('staff', { id: u.id });
    return send(res, 200, userPublic(u, true));
  }
  if ((mm = p.match(/^\/api\/admin\/pickup-requests\/([\w]+)\/(approve|reject)$/)) && m === 'POST') {
    const q = db.pickupRequests.find((x) => x.id === mm[1]);
    if (!q || q.status !== 'pending') return err(res, 404, 'Bekleyen talep bulunamadı');
    const b = await readJSON(req);
    q.status = mm[2] === 'approve' ? 'approved' : 'rejected'; q.note = String(b.note || '').slice(0, 300); q.decidedAt = now(); q.decidedBy = user.name;
    save(); broadcast('preq', preqView(q));
    return send(res, 200, preqView(q));
  }
  if ((mm = p.match(/^\/api\/admin\/pw-requests\/([\w]+)\/(resolve|reject)$/)) && m === 'POST') {
    const q = db.pwRequests.find((x) => x.id === mm[1]);
    if (!q || q.status !== 'pending') return err(res, 404, 'Bekleyen talep bulunamadı');
    const u = db.users.find((x) => x.id === q.userId);
    const b = await readJSON(req);
    let password = null;
    if (mm[2] === 'resolve') {
      password = String(b.password || '').trim() || 'Mk-' + genTag();
      if (password.length < 8) return err(res, 400, 'Şifre en az 8 karakter olmalı.');
      Object.assign(u, hashPassword(password));
      for (const [k, x] of Object.entries(db.sessions)) if (x.userId === u.id) delete db.sessions[k];
      q.status = 'done';
    } else q.status = 'rejected';
    q.decidedAt = now(); q.decidedBy = user.name; save();
    broadcast('pwreq', pwView(q));
    return send(res, 200, { ...pwView(q), password });
  }
  if ((mm = p.match(/^\/api\/admin\/sos\/([\w]+)\/handle$/)) && m === 'POST') {
    const x = db.sos.find((y) => y.id === mm[1]);
    if (!x) return err(res, 404, 'Bulunamadı');
    x.status = 'handled'; x.handledBy = user.name; x.handledAt = now(); save();
    broadcast('sos', sosView(x));
    return send(res, 200, sosView(x));
  }
  if ((mm = p.match(/^\/api\/admin\/handovers\/([\w]+)$/)) && m === 'GET') {
    const h = db.handovers.find((x) => x.id === mm[1]);
    if (!h) return err(res, 404, 'Bulunamadı');
    const v = db.vehicles.find((x) => x.id === h.vehicleId);
    return send(res, 200, { ...handoverView(h), signature: h.signature, media: db.media.filter((x) => x.handoverId === h.id).map(mediaView),
      user: userPublic(db.users.find((u) => u.id === h.userId), true), vehicle: v ? vehicleView(v, { admin: true }) : null,
      rating: (() => { const r = db.ratings.find((x) => x.returnHandoverId === h.id); return r ? ratingView(r, true) : null; })() });
  }
  if ((mm = p.match(/^\/api\/admin\/appointments\/([\w]+)\/vehicles$/)) && m === 'GET') {
    const r = db.appointments.find((x) => x.id === mm[1]);
    if (!r) return err(res, 404, 'Randevu bulunamadı');
    return send(res, 200, availableVehiclesFor(r));
  }
  if ((mm = p.match(/^\/api\/admin\/appointments\/([\w]+)\/(approve|reject)$/)) && m === 'POST') {
    const r = db.appointments.find((x) => x.id === mm[1]);
    if (!r || r.status !== 'pending') return err(res, 404, 'Bekleyen randevu bulunamadı');
    const b = await readJSON(req);
    const u = db.users.find((x) => x.id === r.userId);
    if (mm[2] === 'approve') {
      const ok = availableVehiclesFor(r).some((v) => v.id === b.vehicleId);
      if (!ok) return err(res, 409, 'Seçilen araç bu saat aralığında uygun değil.');
      r.status = 'approved'; r.vehicleId = b.vehicleId;
    } else r.status = 'rejected';
    r.adminNote = String(b.note || '').slice(0, 300); r.decidedAt = now(); r.decidedBy = user.name;
    const v = r.vehicleId ? db.vehicles.find((x) => x.id === r.vehicleId) : null;
    if (u) addNotice(u, r.status === 'approved' ? 'appt_approved' : 'appt_rejected', { date: r.date, start: r.start, plate: v?.plate || null, note: r.adminNote });
    logEvent(r.status === 'approved' ? 'appointment_approved' : 'appointment_rejected', { user: u, vehicle: v, message: `${u?.name} – ${r.date} ${r.start} randevusu ${r.status === 'approved' ? 'onaylandı' : 'reddedildi'}`, data: { appointmentId: r.id, by: user.name } });
    broadcast('appointment', apptView(r, true));
    return send(res, 200, apptView(r, true));
  }

  return err(res, 404, 'Bulunamadı');
}

// ---------- Statik dosyalar ----------
const MIME = { '.html': 'text/html; charset=utf-8', '.js': 'text/javascript; charset=utf-8', '.css': 'text/css; charset=utf-8', '.json': 'application/json', '.png': 'image/png', '.jpg': 'image/jpeg', '.svg': 'image/svg+xml', '.webmanifest': 'application/manifest+json', '.ico': 'image/x-icon' };
function serveFile(req, res, file, type, privateCache = false) {
  fs.stat(file, (e, st) => {
    if (e || !st.isFile()) { res.writeHead(404, SEC_HEADERS); return res.end('Bulunamadı'); }
    const headers = { 'Content-Type': type || MIME[path.extname(file)] || 'application/octet-stream', 'Accept-Ranges': 'bytes', 'Cache-Control': privateCache ? 'private, max-age=3600' : 'no-cache', ...SEC_HEADERS };
    const range = req.headers.range && /^bytes=(\d*)-(\d*)$/.exec(req.headers.range);
    if (range) {
      let start = range[1] ? parseInt(range[1], 10) : st.size - parseInt(range[2], 10);
      let end = range[1] && range[2] ? parseInt(range[2], 10) : st.size - 1;
      if (isNaN(start) || start < 0 || start >= st.size || end >= st.size || start > end) { res.writeHead(416, { 'Content-Range': `bytes */${st.size}` }); return res.end(); }
      res.writeHead(206, { ...headers, 'Content-Range': `bytes ${start}-${end}/${st.size}`, 'Content-Length': end - start + 1 });
      return fs.createReadStream(file, { start, end }).pipe(res);
    }
    res.writeHead(200, { ...headers, 'Content-Length': st.size });
    fs.createReadStream(file).pipe(res);
  });
}

const ADMIN_FILES = ['/admin.html', '/admin.js', '/admin.css'];
const STAFF_FILES = ['/index.html', '/app.js', '/sw.js', '/manifest.webmanifest'];
const makeServer = (isAdminPort) => http.createServer(async (req, res) => {
  const url = new URL(req.url, 'http://localhost');
  try {
    if (url.pathname.startsWith('/api/')) return await api(req, res, url, isAdminPort);
    let p = decodeURIComponent(url.pathname);
    if (isAdminPort) {
      if (p === '/' || p === '/admin' || p === '/admin/') p = '/admin.html';
      if (STAFF_FILES.includes(p)) { res.writeHead(404, SEC_HEADERS); return res.end('Bulunamadı'); }
    } else {
      if (p === '/') p = '/index.html';
      if (p === '/randevu' || p === '/randevu/') { res.writeHead(302, { Location: '/#randevu' }); return res.end(); }
      if (p === '/admin' || p === '/admin/' || ADMIN_FILES.includes(p)) { res.writeHead(404, SEC_HEADERS); return res.end('Bulunamadı'); }
    }
    const file = path.normalize(path.join(PUBLIC, p));
    if (!file.startsWith(PUBLIC + path.sep)) { res.writeHead(403); return res.end(); }
    serveFile(req, res, file);
  } catch (e) {
    const known = Number.isInteger(e.code);
    if (!res.headersSent) err(res, known ? e.code : 500, known ? e.message : 'Sunucu hatası');
    if (!known) console.error(e);
  }
});
sweepAppointments();
setInterval(sweepAppointments, 60e3);
archiveSweep();
setInterval(archiveSweep, 3600e3);
if (DEMO_GPS) startSim(true);
function lanIPs() {
  return Object.values(require('os').networkInterfaces()).flat().filter((x) => x && x.family === 'IPv4' && !x.internal).map((x) => x.address);
}
// Aynı Wi-Fi'deki telefonlar sunucuyu adres yazmadan bulsun (Bonjour / mDNS: _maksfilo._tcp)
function advertise() {
  const { spawn } = require('child_process');
  const tries = process.platform === 'darwin' ? [['dns-sd', ['-R', 'MAKS Filo', '_maksfilo._tcp', 'local', String(PORT)]]]
    : process.platform === 'linux' ? [['avahi-publish-service', ['MAKS Filo', '_maksfilo._tcp', String(PORT)]]] : [];
  for (const [cmd, args] of tries) {
    try {
      const ch = spawn(cmd, args, { stdio: 'ignore' });
      ch.on('error', () => {});
      const stop = () => { try { ch.kill(); } catch {} };
      process.on('exit', stop);
      return true;
    } catch {}
  }
  return false;
}
makeServer(false).listen(PORT, () => {
  console.log(`\n MAKS Filo çalışıyor`);
  console.log(`  Personel (uygulama + API) : http://localhost:${PORT}`);
  for (const ip of lanIPs()) console.log(`  Telefondan (aynı Wi-Fi)   : http://${ip}:${PORT}  ·  yönetici: http://${ip}:${ADMIN_PORT}`);
  if (process.env.NO_BONJOUR !== '1' && advertise()) console.log(`  Otomatik bulma (Bonjour)  : açık – telefonda adres yazmak gerekmez`);
});
makeServer(true).listen(ADMIN_PORT, () => {
  console.log(`  Yönetici (panel + API)    : http://localhost:${ADMIN_PORT}`);
  console.log(`  Demo GPS hareketi         : ${DEMO_GPS ? 'açık (kapatmak için DEMO_GPS=0)' : 'kapalı'}\n`);
});
process.on('SIGINT', () => { saveNow(); process.exit(0); });
process.on('SIGTERM', () => { saveNow(); process.exit(0); });
