#!/usr/bin/env node
// MAKS Filo – Sahte GPS gönderici (test aracı)
// Bir personel hesabıyla giriş yapar ve üzerindeki araç için İstanbul turunda konum gönderir.
// Personel uygulamasının kullandığı /api/location yolunu kullanır; harita ve km hesabı gerçekteki gibi çalışır.
//
// Kullanım:
//   node tools/sahte-gps.js --tc 22222222220 --sifre Maks2026! [--hiz 60] [--sure 120] [--adres http://localhost:3000]
//
// Not: Personelin üzerinde teslim alınmış bir araç olmalıdır (demo verisinde Zeynep Arslan 34 MKS 002 ile sürüşte).
'use strict';
const args = Object.fromEntries(process.argv.slice(2).reduce((a, x, i, arr) => (x.startsWith('--') ? [...a, [x.slice(2), arr[i + 1]]] : a), []));
const BASE = args.adres || 'http://localhost:3000';
const TC = args.tc || '22222222220';
const PW = args.sifre || 'Maks2026!';
const KMH = Number(args.hiz || 60);
const SURE = Number(args.sure || 120);
const ARALIK = 2; // saniye

const ROUTE = [[40.9909, 29.0270], [41.0005, 29.0386], [41.0118, 29.0280], [41.0255, 29.0150], [41.0352, 29.0262], [41.0430, 29.0350], [41.0458, 29.0230], [41.0480, 29.0090],
  [41.0560, 29.0075], [41.0670, 29.0080], [41.0820, 29.0100], [41.0950, 29.0150], [41.1080, 29.0200], [41.0920, 29.0040], [41.0760, 28.9990], [41.0670, 28.9950], [41.0600, 28.9870],
  [41.0480, 28.9860], [41.0370, 28.9850], [41.0410, 28.9990], [41.0430, 29.0050], [41.0480, 29.0090], [41.0430, 29.0350], [41.0300, 29.0420], [41.0220, 29.0450], [41.0080, 29.0400], [40.9909, 29.0270]];
function hav(a, b) {
  const R = 6371000, r = Math.PI / 180, dLat = (b[0] - a[0]) * r, dLng = (b[1] - a[1]) * r;
  const x = Math.sin(dLat / 2) ** 2 + Math.cos(a[0] * r) * Math.cos(b[0] * r) * Math.sin(dLng / 2) ** 2;
  return 2 * R * Math.asin(Math.sqrt(x));
}
async function call(method, path, body, token) {
  const res = await fetch(BASE + path, { method, headers: { 'Content-Type': 'application/json', ...(token ? { Authorization: 'Bearer ' + token } : {}) }, body: body ? JSON.stringify(body) : undefined });
  const data = await res.json().catch(() => ({}));
  if (!res.ok) throw new Error(data.error || res.status);
  return data;
}
(async () => {
  const { token, user } = await call('POST', '/api/login/staff', { tc: TC, password: PW });
  const me = await call('GET', '/api/me', null, token);
  if (!me.activeAssignment) { console.error(`✖ ${user.name} üzerinde teslim alınmış araç yok. Önce uygulamadan bir araç teslim alın.`); process.exit(1); }
  console.log(`✔ ${user.name} – ${me.activeAssignment.vehicle.plate} için ${KMH} km/s hızla ${SURE} sn sahte konum gönderiliyor (Ctrl+C ile durdurun)…`);
  let i = 0, f = 0;
  // Aracın son konumuna en yakın güzergâh noktasından başla (km hesabında sıçrama olmasın)
  const mine = (await call('GET', '/api/vehicles', null, token)).find((v) => v.inUseByMe);
  if (mine && mine.lastLocation) {
    let bd = Infinity;
    ROUTE.forEach((p, k) => { const d = hav([mine.lastLocation.lat, mine.lastLocation.lng], p); if (d < bd) { bd = d; i = k; } });
  }
  const t0 = Date.now();
  const tick = async () => {
    let step = (KMH / 3.6) * ARALIK;
    while (step > 0) {
      const A = ROUTE[i], B = ROUTE[(i + 1) % ROUTE.length], seg = hav(A, B) || 1, left = seg * (1 - f);
      if (step < left) { f += step / seg; step = 0; } else { step -= left; i = (i + 1) % ROUTE.length; f = 0; }
    }
    const A = ROUTE[i], B = ROUTE[(i + 1) % ROUTE.length];
    const lat = A[0] + (B[0] - A[0]) * f, lng = A[1] + (B[1] - A[1]) * f;
    try {
      const r = await call('POST', '/api/location', { lat, lng, speed: KMH, accuracy: 5 }, token);
      console.log(`  ${new Date().toLocaleTimeString('tr-TR')}  ${lat.toFixed(5)}, ${lng.toFixed(5)}  · GPS ile toplam: ${r.gpsKm} km`);
    } catch (e) { console.error('  gönderilemedi:', e.message); }
    if ((Date.now() - t0) / 1000 >= SURE) { console.log('✔ Bitti.'); process.exit(0); }
  };
  await tick();
  setInterval(tick, ARALIK * 1000);
})().catch((e) => { console.error('✖', e.message); process.exit(1); });
