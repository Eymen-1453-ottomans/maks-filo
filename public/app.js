// MAKS Filo – Personel uygulaması (teslim + filo + randevu + profil tek uygulamada)
'use strict';
const api = makeApi('maks_staff_token', () => { S.user = null; render(); toast(t('session_expired'), 'warn'); });
const root = document.getElementById('root');
const S = { user: null, status: null, active: null, tab: 'home', view: null, vehicle: null, wiz: null, gps: { on: false, last: null, err: null },
  fleet: [], fleetFilter: '', fleetView: 'list', appts: [], reqs: [], formOpen: false, noticeOpen: false };
const APP_VERSION = '4.0';
// Yazı boyutu
function applyFontSize() { let v = 'normal'; try { v = localStorage.getItem('maks_fs') || 'normal'; } catch {} document.documentElement.classList.toggle('fs-large', v === 'large'); return v; }
applyFontSize();
// Telefona yükleme (PWA)
let installEvt = null;
window.addEventListener('beforeinstallprompt', (e) => { e.preventDefault(); installEvt = e; const b = $('#installBanner'); if (b) b.classList.remove('hidden'); });
const isStandalone = () => matchMedia('(display-mode: standalone)').matches || navigator.standalone === true;
if ('serviceWorker' in navigator) window.addEventListener('load', () => navigator.serviceWorker.register('/sw.js').catch(() => {}));
async function doInstall() { if (installEvt) { installEvt.prompt(); await installEvt.userChoice.catch(() => {}); installEvt = null; $('#installBanner')?.classList.add('hidden'); } else toast(t('install_ios')); }
// Leaflet (harita) gerektiğinde yüklenir
let leafletP = null;
function loadLeaflet() {
  if (window.L) return Promise.resolve();
  return leafletP ||= new Promise((res, rej) => {
    const c = document.createElement('link'); c.rel = 'stylesheet'; c.href = 'https://cdnjs.cloudflare.com/ajax/libs/leaflet/1.9.4/leaflet.min.css'; document.head.appendChild(c);
    const s = document.createElement('script'); s.src = 'https://cdnjs.cloudflare.com/ajax/libs/leaflet/1.9.4/leaflet.min.js'; s.onload = res; s.onerror = () => { leafletP = null; rej(new Error('map')); }; document.head.appendChild(s);
  });
}
const CHECKLIST = ['lights', 'tires', 'body', 'glass', 'interior', 'docs', 'spare', 'kit', 'extinguisher', 'warning'];
const TABS = [['home', 'tab_home', 'car'], ['fleet', 'tab_fleet', 'grid'], ['appt', 'tab_appt', 'clock'], ['profile', 'tab_profile', 'user']];
const initials = (n) => String(n || '?').split(' ').map((x) => x[0]).slice(0, 2).join('').toUpperCase();
const isoDay = (d) => new Date(d.getTime() - d.getTimezoneOffset() * 6e4).toISOString().slice(0, 10);

// ---------- Konum ----------
let lastPos = null;
function getPosition(timeout = 6000) {
  return new Promise((resolve) => {
    if (!navigator.geolocation) return resolve(lastPos);
    navigator.geolocation.getCurrentPosition(
      (p) => { lastPos = { lat: p.coords.latitude, lng: p.coords.longitude, accuracy: Math.round(p.coords.accuracy) }; resolve(lastPos); },
      () => resolve(lastPos), { enableHighAccuracy: true, timeout, maximumAge: 15000 });
  });
}
let watchId = null, lastSent = 0;
function startTracking() {
  if (watchId !== null) return;
  if (!navigator.geolocation) { S.gps.err = 'gps_unsupported'; return; }
  watchId = navigator.geolocation.watchPosition(async (p) => {
    lastPos = { lat: p.coords.latitude, lng: p.coords.longitude, accuracy: Math.round(p.coords.accuracy) };
    S.gps.on = true; S.gps.err = null; updateGpsPill();
    if (Date.now() - lastSent < 10000) return;
    lastSent = Date.now();
    try {
      const r = await api.post('/api/location', { ...lastPos, speed: p.coords.speed != null ? Math.round(p.coords.speed * 3.6) : null, heading: p.coords.heading });
      S.gps.last = new Date(); updateGpsPill();
      if (S.active && r.gpsKm != null) { S.active.gpsKm = r.gpsKm; const el = $('#gpsKm'); if (el) el.textContent = r.gpsKm.toLocaleString(LOC()) + ' km'; }
    } catch {}
  }, (e) => { S.gps.on = false; S.gps.err = e.code === 1 ? 'gps_denied' : 'gps_err'; updateGpsPill(); }, { enableHighAccuracy: true, maximumAge: 5000, timeout: 20000 });
}
function stopTracking() { if (watchId !== null) navigator.geolocation.clearWatch(watchId); watchId = null; S.gps.on = false; }
function gpsPillHTML() {
  if (S.gps.on) return `<span class="gps-pill" id="gpsPill"><span class="dot"></span>${t('gps_on')}${S.gps.last ? ' · ' + S.gps.last.toLocaleTimeString(LOC(), { hour: '2-digit', minute: '2-digit' }) : ''}</span>`;
  return `<span class="gps-pill off" id="gpsPill">${icon('alert')} ${t(S.gps.err || 'gps_wait')}</span>`;
}
function updateGpsPill() { const el = document.getElementById('gpsPill'); if (el) el.outerHTML = gpsPillHTML(); }

// ---------- Oturum ----------
async function boot() {
  if (location.hash === '#randevu') S.tab = 'appt';
  if (!api.getToken()) return render();
  try { await refreshMe(); if (S.user.role !== 'staff') { api.setToken(null); S.user = null; } } catch { api.setToken(null); S.user = null; }
  render(); showNotices();
}
async function refreshMe() {
  const me = await api.get('/api/me');
  S.user = me.user; S.active = me.activeAssignment; S.status = me.status;
}
// Araçtayken GPS km'yi sık güncelle (sahte GPS veya başka cihazdan gelen konumlar için)
setInterval(async () => {
  if (!S.user || !S.active || S.view) return;
  try { const me = await api.get('/api/me'); if (me.activeAssignment) { S.active = me.activeAssignment; const el = $('#gpsKm'); if (el) el.textContent = (me.activeAssignment.gpsKm || 0).toLocaleString(LOC(), { maximumFractionDigits: 1 }) + ' km'; } } catch {}
}, 10000);
setInterval(async () => {
  if (!S.user || S.view === 'wizard') return;
  try { const was = JSON.stringify([S.status?.eligibility, S.status?.warnings]); await refreshMe(); if (JSON.stringify([S.status?.eligibility, S.status?.warnings]) !== was && !S.view) render(); showNotices(); } catch {}
}, 30000);

function render() {
  applyDir();
  if (!S.user) return renderLogin();
  if (S.active) startTracking(); else stopTracking();
  const inFlow = S.view === 'wizard' || S.view === 'scan';
  const pend = S.appts.filter((r) => r.status === 'approved').length;
  root.innerHTML = `<div class="app">
    <header class="topbar"><img src="/logo.jpg" class="lg" alt="">
      <div style="min-width:0"><b>MAKS Filo</b><small>${esc(S.user.name)}</small></div><span class="spacer"></span>
      <button class="sos-btn" id="sosBtn" aria-label="SOS 112">${t('sos')}</button>
      <button class="icon-btn" id="menuBtn" aria-label="Menu">${icon('menu')}</button></header>
    <main id="main"></main></div>
    ${inFlow ? '' : `<nav class="bnav"><div class="in">${TABS.map(([k, l, ic]) => `<button id="nav-${k}" data-tab="${k}" class="${S.tab === k && !S.view ? 'on' : ''}">${icon(ic)}<span>${t(l)}</span>${k === 'appt' && pend ? `<span class="dot">${pend}</span>` : ''}</button>`).join('')}</div></nav>
    <button class="assistant-fab" id="fab" title="${t('ai_title')}" aria-label="${t('ai_title')}"><svg viewBox="0 0 24 24">${ICONS.chat}</svg></button>`}`;
  bindTopbar();
  $$('.bnav [data-tab]').forEach((b) => (b.onclick = () => { S.tab = b.dataset.tab; S.view = null; render(); }));
  if ($('#fab')) $('#fab').onclick = () => openAIChat((q) => api.post('/api/ai/ask', { question: q, lang: window.APP_LANG }), false);
  if (S.view) ({ scan: renderScan, vehicle: renderVehicle, wizard: renderWizard, success: renderSuccess, settings: renderSettings, verify: renderVerify })[S.view]();
  else ({ home: renderHome, fleet: renderFleet, appt: renderAppt, profile: renderProfile })[S.tab]();
  window.scrollTo(0, 0);
}

let roleChosen = false;
async function goAdmin() {
  let url = null;
  try { url = (await fetch('/api/config').then((r) => r.json())).adminUrl; } catch {}
  location.href = url || `${location.protocol}//${location.hostname}:3001/`;
}
function renderRole() {
  root.innerHTML = `
  <div class="login-wrap staff-login"><div class="login-top">${langSelect('loginLang')}${themeSelect('loginTheme')}</div>
    <div class="role-card">
      <div class="logo-badge"><img src="/logo.jpg" alt="MAKS"></div>
      <h1 class="display">${t('role_title')}</h1>
      <button class="role-btn" id="roleStaff"><span class="role-ic">${icon('car')}</span><span><b>${t('role_staff_btn')}</b><small>${t('role_staff_sub')}</small></span>${icon('next', 'chev')}</button>
      <button class="role-btn alt" id="roleAdmin"><span class="role-ic">${icon('shield')}</span><span><b>${t('role_admin_btn')}</b><small>${t('role_admin_sub')}</small></span>${icon('next', 'chev')}</button>
    </div></div>`;
  $('#loginLang').onchange = (e) => { setLang(e.target.value); renderRole(); };
  $('#loginTheme').onchange = (e) => setTheme(e.target.value);
  $('#roleStaff').onclick = () => { roleChosen = true; renderLogin(); };
  $('#roleAdmin').onclick = goAdmin;
}
function renderLogin() {
  stopTracking();
  if (!roleChosen) return renderRole();
  root.innerHTML = `
  <div class="login-wrap staff-login"><div class="login-top">${langSelect('loginLang')}${themeSelect('loginTheme')}</div><form class="login-card" id="lf" autocomplete="on">
    <button type="button" class="link-btn back-role" id="backRole">${t('change_role')}</button>
    <div class="logo-badge"><img src="/logo.jpg" alt="MAKS"></div>
    <h1 class="display">${t('s_login_title')}</h1><p class="sub">${t('s_login_sub')}</p><div id="lerr"></div>
    <label class="f"><span>${t('tc_no')}</span><input class="input" name="tc" inputmode="numeric" maxlength="11" placeholder="${t('tc_ph')}" required autocomplete="username"></label>
    <label class="f"><span>${t('company_password')}</span><input class="input" name="password" type="password" placeholder="${t('pw_ph')}" required autocomplete="current-password"></label>
    <button class="btn block xl" type="submit">${icon('key')} ${t('login')}</button>
    <button type="button" class="link-btn" id="forgotBtn">${icon('key')} ${t('forgot_link')}</button>
  </form></div>`;
  $('#forgotBtn').onclick = forgotPassword;
  $('#backRole').onclick = () => { roleChosen = false; renderRole(); };
  $('#loginLang').onchange = (e) => { setLang(e.target.value); renderLogin(); };
  $('#loginTheme').onchange = (e) => setTheme(e.target.value);
  $('#lf').onsubmit = async (e) => {
    e.preventDefault();
    const f = new FormData(e.target); const btn = e.target.querySelector('button[type=submit]'); btn.disabled = true;
    try {
      const r = await api.post('/api/login/staff', { tc: f.get('tc').trim(), password: f.get('password') });
      api.setToken(r.token); await refreshMe();
      S.view = (!S.user.phoneVerified || !S.user.emailVerified) ? 'verify' : null; render();
      if (!S.view) { if (!S.user.onboarded) setTimeout(runTour, 400); else showNotices(); }
    } catch (er) { $('#lerr').innerHTML = `<div class="error-box">${esc(er.message)}</div>`; btn.disabled = false; }
  };
}

function bindTopbar() {
  $('#sosBtn').onclick = startSOS;
  $('#menuBtn').onclick = (e) => {
    e.stopPropagation();
    const old = $('.menu'); if (old) return old.remove();
    const m = document.createElement('div'); m.className = 'menu';
    m.innerHTML = `<div class="menu-row">${langSelect('mLang')}</div><div class="menu-row">${themeSelect('mTheme')}</div>
      <button data-a="settings">${icon('menu')} ${t('m_settings')}</button><button data-a="tour">${icon('bot')} ${t('m_tour')}</button><button data-a="pw">${icon('key')} ${t('m_pw')}</button><button data-a="out">${icon('logout')} ${t('m_logout')}</button>`;
    document.querySelector('.app').appendChild(m);
    $('#mLang', m).onchange = (ev) => { setLang(ev.target.value); m.remove(); render(); };
    $('#mTheme', m).onchange = (ev) => setTheme(ev.target.value);
    m.onclick = async (ev) => {
      ev.stopPropagation();
      const a = ev.target.closest('button')?.dataset.a; if (!a) return; m.remove();
      if (a === 'tour') runTour();
      if (a === 'settings') { S.view = 'settings'; render(); }
      if (a === 'pw') changePassword();
      if (a === 'out') logout();
    };
    setTimeout(() => document.addEventListener('click', function h(ev) { if (!m.contains(ev.target)) { m.remove(); document.removeEventListener('click', h); } }));
  };
}
function forgotPassword() {
  const tcVal = $('#lf [name=tc]')?.value || '';
  const md = modal(`<h2>${icon('key')} ${t('fp_title')}</h2><p class="muted">${t('fp_text')}</p><form id="fpf"><div id="fperr"></div>
    <label class="f"><span>${t('tc_no')}</span><input class="input" name="tc" inputmode="numeric" maxlength="11" value="${esc(tcVal)}" required></label>
    <label class="f"><span>${t('fp_phone')}</span><input class="input" name="phone" type="tel" placeholder="+90 5xx xxx xx xx"></label>
    <label class="f"><span>${t('fp_note')}</span><textarea class="input" name="note" maxlength="300"></textarea></label>
    <div class="row"><span class="spacer"></span><button type="button" class="btn ghost" data-close>${t('cancel')}</button><button class="btn">${t('fp_send')}</button></div></form>`);
  $('#fpf', md.el).onsubmit = async (e) => {
    e.preventDefault(); const b = Object.fromEntries(new FormData(e.target));
    try { await api.post('/api/password-reset', b); md.el.innerHTML = `<div class="success"><div class="big">${icon('check')}</div><p>${t('fp_sent')}</p><button class="btn block" data-close>${t('ok')}</button></div>`; }
    catch (er) { $('#fperr', md.el).innerHTML = `<div class="error-box">${esc(er.message)}</div>`; }
  };
}
async function logout() { try { await api.post('/api/logout'); } catch {} api.setToken(null); S.user = null; S.view = null; S.tab = 'home'; roleChosen = false; render(); }

// ---------- Telefon / e-posta doğrulama ----------
const cool = { phone: 0, email: 0 };
function renderVerify() {
  const u = S.user;
  const row = (ch, label, value, ok) => `<div class="verify-row ${ok ? 'ok' : ''}">
    <div class="row"><span class="v-ic">${icon(ch === 'phone' ? 'phone' : 'mail')}</span><div style="flex:1;min-width:0"><b>${label}</b><div class="small muted ltr">${esc(value || '—')}</div></div>
      <span class="badge ${ok ? 'musait' : 'warn'}">${ok ? t('verified') : t('not_verified')}</span></div>
    ${ok ? '' : `<div class="row" style="margin-top:10px"><button class="btn sm ghost" data-send="${ch}" id="send-${ch}">${t('send_code')}</button><span class="small muted" id="info-${ch}"></span></div>
      <form class="manual code-form" data-ch="${ch}"><input class="input code-in" inputmode="numeric" maxlength="6" placeholder="${t('code_ph6')}"><button class="btn">${t('confirm_code')}</button></form>`}</div>`;
  $('#main').innerHTML = `<div class="card verify-card">
    <h2 class="display" style="margin:0 0 6px">${icon('shield')} ${t('verify_title')}</h2><p class="muted">${t('verify_text')}</p>
    <div id="verr"></div>
    ${row('phone', t('v_phone'), u.phone, u.phoneVerified)}${row('email', t('v_email'), u.email, u.emailVerified)}
    <p class="small note">ⓘ ${t('test_mode_note')}</p>
    <div class="row wrap"><button class="btn ghost" id="editC">${icon('edit')} ${t('edit_contact')}</button><span class="spacer"></span><button class="btn ghost" id="vLater">${t('later')}</button></div></div>`;
  const err = (m) => ($('#verr').innerHTML = m ? `<div class="error-box">${esc(m)}</div>` : '');
  const tick = () => {
    for (const ch of ['phone', 'email']) {
      const b = $('#send-' + ch); if (!b) continue;
      const left = Math.ceil((cool[ch] - Date.now()) / 1000);
      b.disabled = left > 0; b.textContent = left > 0 ? t('resend_in', { sec: left }) : t('send_code');
    }
  };
  tick(); const iv = setInterval(() => { if (S.view !== 'verify') return clearInterval(iv); tick(); }, 1000);
  $$('[data-send]').forEach((b) => (b.onclick = async () => {
    const ch = b.dataset.send; err('');
    try {
      const r = await api.post('/api/me/verify/send', { channel: ch });
      cool[ch] = Date.now() + r.cooldown * 1000; tick();
      $('#info-' + ch).textContent = t('code_sent', { to: r.to, n: r.remainingToday });
    } catch (er) { err(er.message); }
  }));
  $$('.code-form').forEach((f) => (f.onsubmit = async (e) => {
    e.preventDefault(); err('');
    try {
      await api.post('/api/me/verify/confirm', { channel: f.dataset.ch, code: f.querySelector('input').value.trim() });
      await refreshMe(); toast(t('verified'));
      if (S.user.phoneVerified && S.user.emailVerified) { S.view = null; render(); if (!S.user.onboarded) setTimeout(runTour, 400); }
      else renderVerify();
    } catch (er) { err(er.message); }
  }));
  $('#editC').onclick = () => contactForm(() => renderVerify());
  $('#vLater').onclick = () => { S.view = null; render(); };
}
function contactForm(done) {
  const md = modal(`<h2>${icon('edit')} ${t('contact_info')}</h2><form id="cf"><div id="cerr"></div>
    <label class="f"><span>${t('v_phone')}</span><input class="input ltr" name="phone" type="tel" value="${esc(S.user.phone || '')}" placeholder="+90 5xx xxx xx xx" required></label>
    <label class="f"><span>${t('v_email')}</span><input class="input ltr" name="email" type="email" value="${esc(S.user.email || '')}" required></label>
    <div class="row"><span class="spacer"></span><button type="button" class="btn ghost" data-close>${t('cancel')}</button><button class="btn">${t('save')}</button></div></form>`);
  $('#cf', md.el).onsubmit = async (e) => {
    e.preventDefault();
    try { await api.post('/api/me/contact', Object.fromEntries(new FormData(e.target))); await refreshMe(); md.close(); done && done(); }
    catch (er) { $('#cerr', md.el).innerHTML = `<div class="error-box">${esc(er.message)}</div>`; }
  };
}
document.addEventListener('click', (e) => { if (e.target.closest('[data-goverify]')) { S.view = 'verify'; render(); } });
function changePassword() {
  const md = modal(`<h2>${t('change_pw')}</h2><form id="pwf"><div id="pwerr"></div>
    <label class="f"><span>${t('current_pw')}</span><input class="input" type="password" name="current" required></label>
    <label class="f"><span>${t('new_pw8')}</span><input class="input" type="password" name="next" minlength="8" required></label>
    <div class="row"><span class="spacer"></span><button type="button" class="btn ghost" data-close>${t('cancel')}</button><button class="btn">${t('save')}</button></div></form>`);
  $('#pwf', md.el).onsubmit = async (e) => {
    e.preventDefault(); const f = new FormData(e.target);
    try { await api.post('/api/me/password', { current: f.get('current'), next: f.get('next') }); md.close(); toast(t('pw_updated')); }
    catch (er) { $('#pwerr', md.el).innerHTML = `<div class="error-box">${esc(er.message)}</div>`; }
  };
}

// ---------- Bildirimler (uyarı, yasak, puan, onay) ----------
function noticeText(n) {
  const d = n.date ? fmtDate(n.date) : '';
  const map = { no_show: ['nt_no_show', { date: d, start: n.start, n: n.warnings }], expired: ['nt_expired', { date: d, start: n.start }], ban: ['nt_ban', { date: fmtDate(n.until) }],
    rated: ['nt_rated', { score: n.score }], decision_pending: ['nt_decision_pending'], decision_allowed: ['nt_decision_allowed'], unbanned: ['nt_unbanned'],
    appt_approved: ['nt_appt_approved', { date: d, start: n.start, plate: n.plate || '-' }], appt_rejected: ['nt_appt_rejected', { date: d, start: n.start }],
    vreq_approved: ['nt_vreq_approved', { plate: n.plate }], vreq_rejected: ['nt_vreq_rejected', { plate: n.plate }], released: ['nt_released', { plate: n.plate }] }[n.type];
  return map ? t(map[0], map[1]) : n.type;
}
const noticeBad = (n) => ['no_show', 'ban', 'decision_pending', 'appt_rejected', 'vreq_rejected', 'expired'].includes(n.type) || (n.type === 'rated' && n.score <= 3);
function showNotices() {
  const list = S.status?.notices || [];
  if (!list.length || S.noticeOpen || S.view === 'wizard') return;
  S.noticeOpen = true;
  const md = modal(`<h2>${icon('bell')} ${t('nt_title')}</h2>
    ${list.map((n) => `<div class="alert-strip ${noticeBad(n) ? 'danger' : ''}" style="${noticeBad(n) ? '' : 'background:var(--green-50);border-color:var(--green-600)'}">${icon(noticeBad(n) ? 'alert' : 'check')}<div>${esc(noticeText(n))}${n.type === 'rated' ? '<br>' + stars(n.score) : ''}<div class="muted small">${fmtDateTime(n.ts)}</div></div></div>`).join('')}
    <button class="btn block" data-close>${t('got_it')}</button>`, { onClose: () => { S.noticeOpen = false; api.post('/api/me/notices/read', { ids: list.map((n) => n.id) }).catch(() => {}); S.status.notices = []; } });
  return md;
}
function statusBanner() {
  const st = S.status; if (!st) return '';
  const e = st.eligibility;
  if (!e.ok && e.reason === 'ban') return `<div class="alert-strip danger" id="banBox">${icon('alert')}<div><b>${t('ban_title')}</b><br>${t('ban_until', { date: fmtDateTime(e.until) })}<div class="small">${t('ban_r_' + (e.banReason || 'warnings'))}</div></div></div>`;
  if (!e.ok && e.reason === 'verify') return `<div class="alert-strip" id="banBox">${icon('shield')}<div style="flex:1">${t('verify_needed_banner')}</div><button class="btn sm" data-goverify>${t('verify_now')}</button></div>`;
  if (!e.ok && e.reason === 'decision') return `<div class="alert-strip" id="banBox">${icon('clock')}<div><b>${t('decision_title')}</b><br>${t('decision_text')}</div></div>`;
  if (st.warnings > 0) return `<div class="alert-strip">${icon('alert')}<div>${t('warn_banner', { n: st.warnings })}</div></div>`;
  return '';
}

// ---------- Asistan turu ----------
function runTour() {
  if (S.view || S.tab !== 'home') { S.view = null; S.tab = 'home'; render(); }
  startTour([
    { title: t('st1', { name: S.user.name.split(' ')[0] }), text: t('st1x') },
    { el: '#scanBtn', title: t('st2'), text: t('st2x') },
    { title: t('st3'), text: t('st3x') },
    { el: '#sosBtn', title: t('st4'), text: t('st4x') },
    { el: '#nav-fleet', title: t('st5'), text: t('st5x') },
    { el: '#nav-appt', title: t('st6'), text: t('st6x') },
    { el: '#nav-profile', title: t('st7'), text: t('st7x') },
    { el: '#menuBtn', title: t('st8'), text: t('st8x') },
  ], { name: 'MAKS Asistan', onDone: () => { if (!S.user.onboarded) api.post('/api/me/onboarded').catch(() => {}); S.user.onboarded = true; showNotices(); } });
}

// ---------- SOS ----------
function startSOS() {
  let n = 5, timer = null, done = false;
  getPosition(4000);
  const ov = document.createElement('div'); ov.className = 'sos-ov'; ov.setAttribute('role', 'alertdialog');
  const draw = () => {
    ov.innerHTML = `<h2>🚨 ${t('sos_title_s')}</h2><div class="sos-num">${n}</div><p>${t('sos_count', { n })}</p>
      <button class="btn light xl" data-now>📞 ${t('sos_now')}</button><button class="btn ghost xl" data-cancel>${t('sos_cancel')}</button>`;
    ov.querySelector('[data-cancel]').onclick = () => { clearInterval(timer); ov.remove(); };
    ov.querySelector('[data-now]').onclick = fire;
  };
  async function fire() {
    if (done) return; done = true; clearInterval(timer);
    let ok = true;
    try { await api.post('/api/sos', { ...(lastPos || {}) }); } catch { ok = false; }
    ov.innerHTML = `<h2>🚨 ${t('sos_title_s')}</h2><p style="font-size:19px;font-weight:700">${ok ? t('sos_sent') : t('sos_fail')}</p>
      <a class="btn light xl" href="tel:112">📞 ${t('sos_call')}</a><button class="btn ghost xl" data-close2>${t('close')}</button>`;
    ov.querySelector('[data-close2]').onclick = () => ov.remove();
    location.href = 'tel:112';
  }
  draw(); document.body.appendChild(ov);
  timer = setInterval(() => { n--; if (n <= 0) fire(); else { ov.querySelector('.sos-num').textContent = n; ov.querySelector('p').textContent = t('sos_count', { n }); } }, 1000);
}

// ---------- Ana sayfa ----------
function renderHome() {
  const a = S.active; const ok = S.status?.eligibility?.ok !== false;
  $('#main').innerHTML = `
    <div class="hello"><span class="muted small">${new Date().toLocaleDateString(LOC(), { weekday: 'long', day: 'numeric', month: 'long' })}</span><h2>${t('hello', { name: esc(S.user.name.split(' ')[0]) })}</h2></div>
    ${statusBanner()}
    ${isStandalone() ? '' : `<div class="install-banner ${installEvt ? '' : 'hidden'}" id="installBanner">${icon('plus')}<span>${t('install_banner')}</span><button class="btn sm gold" id="instBtn">${t('install')}</button></div>`}
    ${a ? `<div class="card active-car" id="activeCar">
      <div class="row wrap"><span class="step-title">${t('my_car')}</span><span class="spacer"></span>${gpsPillHTML()}</div>
      <div class="row" style="margin-top:12px">${plateHTML(a.vehicle.plate)}<div><b>${esc(a.vehicle.brand)} ${esc(a.vehicle.model)}</b><div class="muted small">${t('since_t', { t: fmtDateTime(a.startedAt) })}</div></div></div>
      <div class="kv"><div><small>${t('pickup_km')}</small><b>${fmtKm(a.startKm)}</b></div><div><small>${t('gps_km')}</small><b id="gpsKm">${(a.gpsKm || 0).toLocaleString(LOC(), { maximumFractionDigits: 1 })} km</b></div></div>
      <button class="btn gold block" id="returnBtn">${icon('return')} ${t('return_car')}</button></div><div style="height:14px"></div>` : ''}
    <section class="hero" id="scanHero">
      <h3>${a ? t('view_other') : t('take_car')}</h3><p>${t('scan_sub')}</p>
      <button class="btn gold xl block" id="scanBtn" style="position:relative;z-index:1">${icon('scan')} ${t('scan')}</button>
      <form class="manual" id="manualPlate"><input class="input" name="plate" placeholder="${t('manual_ph')}" autocomplete="off"><button class="btn" style="background:var(--green-900);color:#fff">${t('find')}</button></form>
    </section>
    <div class="card" id="histCard" style="margin-top:14px"><h3>${icon('history')} ${t('recent')}</h3><div id="hist" class="muted small">${t('loading')}</div></div>`;
  $('#scanBtn').onclick = () => $('#plateFile').click();
  if ($('#instBtn')) $('#instBtn').onclick = doInstall;
  $('#manualPlate').onsubmit = (e) => { e.preventDefault(); const v = new FormData(e.target).get('plate'); if (v.trim()) lookupPlate(v, 'manual'); };
  if (a) $('#returnBtn').onclick = () => { S.vehicle = { ...a.vehicle, inUseByMe: true }; startWizard('return'); };
  api.get('/api/my/history').then((list) => {
    const el = $('#hist'); if (!el) return;
    el.innerHTML = list.length ? list.map((h) => `<div class="hist-item">${plateHTML(h.plate, 'sm')}<div style="flex:1"><b style="color:var(--ink)">${esc(h.brand)} ${esc(h.model)}</b><div>${fmtDateTime(h.startedAt)} → ${h.endedAt ? fmtDateTime(h.endedAt) : `<b>${t('ongoing')}</b>`}</div></div>${h.endKm ? `<span>${fmtKm(h.endKm - h.startKm)}</span>` : ''}</div>`).join('') : t('no_history_s');
  }).catch(() => {});
  if (!ok) $('#scanHero').style.opacity = '.95';
}

// ---------- Plaka okuma (OCR) ----------
$('#plateFile').addEventListener('change', (e) => { const f = e.target.files[0]; e.target.value = ''; if (f) { S.view = 'scan'; render(); runOCR(f); } });
function renderScan() {
  $('#main').innerHTML = `<div class="card"><h3>${icon('scan')} ${t('reading')}</h3>
    <img id="ocrImg" class="ocr-preview" alt=""><div class="progress"><i id="ocrBar"></i></div><p class="muted small" id="ocrMsg">${t('engine')}</p><div id="ocrRes"></div>
    <div class="row" style="margin-top:14px"><button class="btn ghost" id="back">${t('back')}</button><span class="spacer"></span><button class="btn" id="retry">${icon('camera')} ${t('retake')}</button></div></div>`;
  $('#back').onclick = () => { S.view = null; render(); };
  $('#retry').onclick = () => $('#plateFile').click();
}
let tessPromise = null;
function loadTesseract() {
  if (window.Tesseract) return Promise.resolve();
  return tessPromise ||= new Promise((res, rej) => {
    const s = document.createElement('script'); s.src = 'https://cdn.jsdelivr.net/npm/tesseract.js@5.1.1/dist/tesseract.min.js';
    s.onload = res; s.onerror = () => { tessPromise = null; rej(new Error(t('engine_fail'))); }; document.head.appendChild(s);
  });
}
function levenshtein(a, b) {
  const d = Array.from({ length: a.length + 1 }, (_, i) => [i, ...Array(b.length).fill(0)]);
  for (let j = 1; j <= b.length; j++) d[0][j] = j;
  for (let i = 1; i <= a.length; i++) for (let j = 1; j <= b.length; j++) d[i][j] = Math.min(d[i - 1][j] + 1, d[i][j - 1] + 1, d[i - 1][j - 1] + (a[i - 1] === b[j - 1] ? 0 : 1));
  return d[a.length][b.length];
}
async function prepImage(file) {
  const img = await createImageBitmap(file);
  const scale = Math.min(1, 1600 / Math.max(img.width, img.height));
  const c = document.createElement('canvas'); c.width = img.width * scale; c.height = img.height * scale;
  const ctx = c.getContext('2d'); ctx.filter = 'grayscale(1) contrast(1.6)'; ctx.drawImage(img, 0, 0, c.width, c.height);
  return c;
}
function manualForm(prefill = '') {
  $('#ocrRes').insertAdjacentHTML('beforeend', `<form class="manual" id="ocrManual" style="margin-top:12px"><input class="input" name="plate" value="${esc(prefill)}" placeholder="${t('type_plate')}"><button class="btn">${t('find')}</button></form>`);
  $('#ocrManual').onsubmit = (e) => { e.preventDefault(); lookupPlate(new FormData(e.target).get('plate'), 'manual'); };
}
async function runOCR(file) {
  $('#ocrImg').src = URL.createObjectURL(file);
  const bar = $('#ocrBar'), msg = $('#ocrMsg');
  try {
    const [plates] = await Promise.all([api.get('/api/vehicles/plates'), loadTesseract()]);
    const canvas = await prepImage(file);
    msg.textContent = t('reading2');
    const worker = await Tesseract.createWorker('eng', 1, { logger: (m) => { if (m.status === 'recognizing text' && bar) bar.style.width = Math.round(m.progress * 100) + '%'; } });
    await worker.setParameters({ tessedit_char_whitelist: 'ABCDEFGHIJKLMNOPRSTUVYZ0123456789 ' });
    const { data } = await worker.recognize(canvas); worker.terminate();
    bar.style.width = '100%';
    const raw = (data.text || '').toUpperCase().replace(/[^A-Z0-9\n ]/g, ' ');
    const flat = raw.replace(/\s+/g, '');
    const found = new Set(); const re = /(\d{2})\s*([A-Z]{1,3})\s*(\d{2,4})/g; let m;
    for (const src of [raw, flat]) { re.lastIndex = 0; while ((m = re.exec(src))) found.add(m[1] + m[2] + m[3]); }
    const scored = plates.map((p) => {
      let best = 99;
      for (const f of found) best = Math.min(best, levenshtein(f, p.key));
      for (let i = 0; i + p.key.length <= flat.length; i++) best = Math.min(best, levenshtein(flat.substr(i, p.key.length), p.key));
      return { ...p, score: best };
    }).filter((p) => p.score <= 2).sort((a, b) => a.score - b.score);
    if (scored.length && scored[0].score === 0) { msg.textContent = t('recognized'); return lookupPlate(scored[0].plate, 'ocr'); }
    msg.textContent = scored.length ? t('which') : t('unreadable');
    $('#ocrRes').innerHTML = scored.slice(0, 3).map((p) => `<button class="cand" data-p="${esc(p.plate)}">${plateHTML(p.plate)}<span class="spacer"></span>${icon('check')}</button>`).join('');
    $$('.cand').forEach((b) => (b.onclick = () => lookupPlate(b.dataset.p, 'ocr')));
    manualForm([...found][0] || '');
  } catch (er) { msg.textContent = er.message + ' – ' + t('manual_hint'); $('#ocrRes').innerHTML = ''; manualForm(); }
}
async function lookupPlate(plate, source) {
  try {
    const v = await api.get('/api/vehicles/lookup?plate=' + encodeURIComponent(plate));
    if (source !== 'list') api.post('/api/events', { type: 'plate_scanned', vehicleId: v.id, plate, source }).catch(() => {});
    S.vehicle = v; S.view = 'vehicle'; render();
    api.post('/api/events', { type: 'card_opened', vehicleId: v.id }).catch(() => {});
    if (v.pendingRating && !S.active && S.status?.eligibility?.ok !== false) setTimeout(() => ratingModal(v), 250);
  } catch (er) { toast(er.message, 'err'); }
}

// ---------- Puanlama: aracı önceki kullanan kişiyi puanla ----------
function ratingModal(v, then) {
  const pr = v.pendingRating; if (!pr) return then && then();
  let score = 0;
  const md = modal(`<h2>${icon('user')} ${t('rate_title')}</h2>
    <p>${t('rate_text', { name: `<b>${esc(pr.userName)}</b>`, time: fmtDateTime(pr.returnedAt) })}</p>
    <p class="muted small">${t('rate_hint')}</p>
    <div class="rate-stars" id="rs">${[1, 2, 3, 4, 5].map((i) => `<button type="button" data-s="${i}" aria-label="${i}">★</button>`).join('')}</div>
    <div class="rate-label" id="rl"></div>
    <label class="f" style="margin-top:12px"><span>${t('rate_comment')}</span><textarea class="input" id="rc" maxlength="300"></textarea></label><div id="rerr"></div>
    <div class="row"><button type="button" class="btn ghost" data-close>${t('back')}</button><span class="spacer"></span><button class="btn gold" id="rsend">${t('rate_send')}</button></div>`);
  $$('#rs button', md.el).forEach((b) => (b.onclick = () => {
    score = +b.dataset.s;
    $$('#rs button', md.el).forEach((x) => x.classList.toggle('on', +x.dataset.s <= score));
    $('#rl', md.el).textContent = t('s' + score);
  }));
  $('#rsend', md.el).onclick = async () => {
    if (!score) return ($('#rerr', md.el).innerHTML = `<div class="error-box">${t('rate_req')}</div>`);
    try {
      await api.post('/api/ratings', { returnHandoverId: pr.returnHandoverId, score, comment: $('#rc', md.el).value });
      v.pendingRating = null; md.close(); toast(t('rate_thanks')); then && then();
    } catch (er) { $('#rerr', md.el).innerHTML = `<div class="error-box">${esc(er.message)}</div>`; }
  };
}

// ---------- Araç kartı ----------
function renderVehicle() {
  const v = S.vehicle; const d = v.inspectionDays; const e = S.status?.eligibility;
  let action = '';
  if (v.inUseByMe) action = `<button class="btn gold block xl" id="act">${icon('return')} ${t('return_car')}</button>`;
  else if (v.status === 'musait') {
    if (S.active) action = `<div class="alert-strip">${icon('alert')}<div>${t('has_car_t', { plate: esc(S.active.vehicle.plate) })}</div></div>`;
    else if (e && !e.ok) action = statusBanner();
    else action = `<button class="btn block xl" id="act">${icon('check')} ${t('start_pickup')}</button>`;
  } else action = `<div class="alert-strip ${v.status === 'bakimda' ? '' : 'danger'}">${icon('alert')}<div>${v.status === 'bakimda' ? t('maint_t') : t('busy_t')}</div></div>`;
  $('#main').innerHTML = `<div class="card" id="vcard">
    <div class="vc-head">${plateHTML(v.plate, true)}<h2>${esc(v.brand)} ${esc(v.model)}</h2><div class="muted small">${esc(v.year || '')} · ${esc(t(v.fuelType || ''))} · ${esc(t(v.transmission || ''))}</div><div style="margin-top:8px">${statusBadge(v.status)}</div></div>
    ${d !== null && d <= 30 ? `<div class="alert-strip ${d < 0 ? 'danger' : ''}">${icon('alert')}<div><b>${d < 0 ? t('insp_late') : t('insp_soon')}</b><br>${d < 0 ? t('insp_late_t', { n: -d, date: fmtDate(v.inspectionDate) }) : t('insp_soon_t', { n: d, date: fmtDate(v.inspectionDate) })}</div></div>` : ''}
    <div class="kv"><div><small>${t('last_km')}</small><b>${fmtKm(v.km)}</b></div><div><small>${t('fuel')}</small><b>%${esc(v.fuelLevel ?? '—')}</b></div>
      <div><small>${t('inspection')}</small><b>${fmtDate(v.inspectionDate)}</b></div><div><small>${t('insurance')}</small><b>${fmtDate(v.insuranceDate)}</b> ${v.insuranceDays !== null && v.insuranceDays <= 30 ? inspectionBadge(v.insuranceDays) : ''}</div></div>
    ${action}
    <div class="row" style="margin-top:10px"><button class="btn ghost" style="flex:1" id="back">${t('back')}</button><button class="btn ghost" style="flex:1" id="sugg">${icon('edit')} ${t('suggest_edit')}</button></div></div>`;
  $('#back').onclick = () => { S.view = null; render(); };
  $('#sugg').onclick = () => requestForm(v);
  const act = $('#act');
  if (act) act.onclick = () => v.inUseByMe ? startWizard('return') : ratingModal(v, () => startWizard('pickup'));
}

// ---------- Teslim alma / iade sihirbazı ----------
async function startWizard(kind) {
  const pos = await getPosition(3000);
  try {
    const r = await api.post('/api/handovers', { vehicleId: S.vehicle.id, kind, ...(pos || {}) });
    if (r.pendingApproval) return waitApproval(r.requestId, kind);
    S.wiz = { id: r.id, kind, step: 0, km: '', fuel: S.vehicle.fuelLevel ?? 50, checklist: {}, notes: '', media: [], needsMaintenance: false, verify: null };
    S.view = 'wizard'; render();
  } catch (er) { toast(er.message, 'err'); }
}
function waitApproval(id, kind) {
  let stop = false;
  const md = modal(`<div class="success"><div class="big wait">${icon('clock')}</div><h2>${t('pending_title')}</h2><p class="muted">${t('pending_text')}</p>
    <div class="progress" style="margin:16px 0"><i class="indet"></i></div><button class="btn ghost block" data-close>${t('cancel')}</button></div>`, { onClose: () => (stop = true) });
  const poll = async () => {
    if (stop) return;
    try {
      const q = await api.get('/api/pickup-requests/' + id);
      if (q.status === 'approved') { stop = true; md.close(); toast(t('pending_ok')); return startWizard(kind); }
      if (q.status === 'rejected') { stop = true; md.el.innerHTML = `<div class="success"><div class="big" style="background:var(--red-100)">${icon('x')}</div><p>${t('pending_rejected')}</p>${q.note ? `<p class="muted">“${esc(q.note)}”</p>` : ''}<button class="btn block" data-close>${t('ok')}</button></div>`; return; }
    } catch {}
    setTimeout(poll, 4000);
  };
  setTimeout(poll, 3000);
}
const STEPS = ['w1', 'w2', 'w3', 'w4'];
function renderWizard() {
  const w = S.wiz, v = S.vehicle;
  const bad = Object.values(w.checklist).filter((x) => x === false).length;
  const head = `<div class="row" style="margin-bottom:10px">${plateHTML(v.plate)}<div><b>${w.kind === 'pickup' ? t('pickup') : t('return_t')}</b><div class="muted small">${esc(v.brand)} ${esc(v.model)}</div></div><span class="spacer"></span><button class="icon-btn" id="cancelW">${icon('x')}</button></div>
    <div class="steps">${STEPS.map((_, i) => `<i class="${i < w.step ? 'done' : i === w.step ? 'on' : ''}"></i>`).join('')}</div>
    <div class="step-title">${t('step_of', { n: w.step + 1, total: STEPS.length, name: t(STEPS[w.step]) })}</div>`;
  let body = '';
  const autoKm = w.kind === 'return' && S.active ? Math.max(Number(v.km), Math.round((Number(S.active.startKm || v.km) + Number(S.active.gpsKm || 0)) * 10) / 10) : null;
  if (autoKm != null && !w.kmEdited) w.km = String(autoKm);
  const km1 = (n) => Number(n || 0).toLocaleString(LOC(), { minimumFractionDigits: 1, maximumFractionDigits: 1 });
  if (w.step === 0 && autoKm != null && !w.kmEdited) body = `
    <div class="trip-card"><small>${icon('map')} ${t('trip_km')}</small><b>${km1(S.active.gpsKm)} km</b>
      <div class="muted small">${t('trip_auto', { km: km1(autoKm) + ' km' })}</div>
      <button type="button" class="btn ghost sm" id="editKm">${icon('edit')} ${t('edit_km')}</button></div>
    <label class="f"><span>${icon('fuel')} ${t('fuel_level')}</span></label>
    <div class="fuel-wrap" dir="ltr"><span>E</span><input type="range" id="fuel" min="0" max="100" step="5" value="${w.fuel}"><span>F</span><span class="fuel-val" id="fuelVal">%${w.fuel}</span></div>`;
  else if (w.step === 0) body = `
    <label class="f" style="margin-top:14px"><span>${icon('gauge')} ${t('cur_km')}</span><input class="input" id="km" type="number" inputmode="decimal" step="0.1" min="${v.km}" placeholder="${t('last_rec', { km: v.km })}" value="${esc(w.km)}" style="font-size:20px;font-weight:700"></label>
    <div class="muted small" style="margin:-6px 0 14px">${t('last_saved', { km: fmtKm(v.km) })}</div>
    ${w.kind === 'return' && S.active && S.active.gpsKm > 0 ? `<div class="alert-strip" style="background:var(--blue-100);border-color:var(--blue)">${icon('map')}<div style="flex:1">${t('gps_suggest', { km: S.active.gpsKm.toLocaleString(LOC(), { maximumFractionDigits: 1 }), total: fmtKm(Math.round(S.active.startKm + S.active.gpsKm)) })}</div><button type="button" class="btn sm" id="useGps">${t('use_it')}</button></div>` : ''}
    <label class="f"><span>${icon('fuel')} ${t('fuel_level')}</span></label>
    <div class="fuel-wrap" dir="ltr"><span>E</span><input type="range" id="fuel" min="0" max="100" step="5" value="${w.fuel}"><span>F</span><span class="fuel-val" id="fuelVal">%${w.fuel}</span></div>`;
  if (w.step === 1) body = `<div style="margin-top:8px">${CHECKLIST.map((k) => `<div class="check-item"><span class="lbl">${esc(t('ck_' + k))}</span><div class="seg" data-k="${k}"><button class="ok ${w.checklist[k] === true ? 'on' : ''}" data-v="1">${t('ok')}</button><button class="bad ${w.checklist[k] === false ? 'on' : ''}" data-v="0">${t('problem')}</button></div></div>`).join('')}</div>
    <button class="btn ghost sm" id="allOk" style="margin:8px 0">${icon('check')} ${t('all_ok')}</button>
    <label class="f"><span>${t('notes_l')}</span><textarea class="input" id="notes" placeholder="${t('notes_ph')}">${esc(w.notes)}</textarea></label>
    ${w.kind === 'return' ? `<label class="row" style="margin-top:4px"><input type="checkbox" id="maint" ${w.needsMaintenance ? 'checked' : ''}> ${t('needs_maint')}</label>` : ''}`;
  if (w.step === 2) body = `<p class="muted small" style="margin-top:10px">${t('media_hint')}</p>
    <div class="cap-btns"><button class="btn" id="capPhoto">${icon('camera')} ${t('take_photo')}</button><button class="btn ghost" id="capVideo">${icon('video')} ${t('take_video')}</button></div><div class="media-grid" id="mgrid"></div>`;
  if (w.step === 3) body = `<p class="muted small" style="margin-top:10px">${t('verify_hint')}</p>
    <div class="kv"><div><small>${t('km')}</small><b>${fmtKm(w.km)}</b></div><div><small>${t('fuel')}</small><b>%${w.fuel}</b></div><div><small>${t('check')}</small><b>${bad ? `<span style="color:var(--red)">${t('n_problem', { n: bad })}</span>` : t('all_fine')}</b></div><div><small>${t('media')}</small><b>${t('n_records', { n: w.media.length })}</b></div></div>
    ${w.verify ? `<div class="verified">${icon('check')}<div><b>${t('verified_ok')}</b><div class="small">${t('verified_with', { m: t('m_' + w.verify.method) })}</div></div></div>`
      : `<div class="verify-btns"><button type="button" class="btn xl" id="vQr">${icon('scan')} ${t('scan_qr')}</button>
        <button type="button" class="btn ghost xl" id="vNfc">${icon('key')} ${t('tap_nfc')}</button></div>
        <details class="code-entry"><summary>${t('enter_code')}</summary><div class="manual" style="margin-top:8px"><input class="input" id="vCode" maxlength="16" placeholder="${t('code_ph')}" style="text-transform:uppercase;letter-spacing:2px;font-weight:700"><button type="button" class="btn" id="vCodeBtn">${t('ok')}</button></div></details>
        <div id="vArea"></div>`}`;
  const last = w.step === STEPS.length - 1;
  $('#main').innerHTML = `<div class="card">${head}${body}<div id="werr"></div>
    <div class="wizard-nav">${w.step > 0 ? `<button class="btn ghost" id="prev">${t('back')}</button>` : ''}<button class="btn ${last ? 'gold' : ''}" id="next" ${last && !w.verify ? 'disabled' : ''}>${last ? `${icon('check')} ${t('complete')}` : t('continue')}</button></div></div>`;
  $('#cancelW').onclick = async () => { if (!confirm(t('cancel_q'))) return; api.post(`/api/handovers/${w.id}/cancel`).catch(() => {}); S.wiz = null; S.view = 'vehicle'; render(); };
  if ($('#prev')) $('#prev').onclick = () => { w.step--; render(); };
  const errBox = (m) => ($('#werr').innerHTML = `<div class="error-box" style="margin-top:12px">${esc(m)}</div>`);
  if (w.step === 0) {
    $('#fuel').oninput = (e) => { w.fuel = +e.target.value; $('#fuelVal').textContent = '%' + w.fuel; };
    if ($('#km')) $('#km').oninput = (e) => (w.km = e.target.value);
    if ($('#editKm')) $('#editKm').onclick = () => { w.kmEdited = true; render(); };
    if ($('#useGps')) $('#useGps').onclick = () => { w.km = String(Math.max(v.km, Math.round(S.active.startKm + S.active.gpsKm))); $('#km').value = w.km; };
    $('#next').onclick = () => {
      const km = Number(w.km);
      if (!w.km || !Number.isFinite(km)) return errBox(t('e_km_enter'));
      if (km < v.km) return errBox(t('e_km_low', { km: Number(v.km).toLocaleString(LOC()) }));
      w.step++; render();
    };
  }
  if (w.step === 1) {
    $$('.seg').forEach((s) => (s.onclick = (e) => { const b = e.target.closest('button'); if (!b) return; w.checklist[s.dataset.k] = b.dataset.v === '1'; $$('button', s).forEach((x) => x.classList.toggle('on', x === b)); }));
    $('#allOk').onclick = () => { CHECKLIST.forEach((k) => (w.checklist[k] = true)); render(); };
    $('#notes').oninput = (e) => (w.notes = e.target.value);
    if ($('#maint')) $('#maint').onchange = (e) => (w.needsMaintenance = e.target.checked);
    $('#next').onclick = () => {
      const missing = CHECKLIST.filter((k) => w.checklist[k] === undefined);
      if (missing.length) return errBox(t('e_unmarked', { n: missing.length, list: missing.map((k) => t('ck_' + k)).join(', ') }));
      if (Object.values(w.checklist).includes(false) && !w.notes.trim()) return errBox(t('e_note'));
      w.step++; render();
    };
  }
  if (w.step === 2) {
    $('#capPhoto').onclick = () => $('#photoFile').click();
    $('#capVideo').onclick = () => $('#videoFile').click();
    drawMedia();
    $('#next').onclick = () => {
      if (w.media.some((m) => m.uploading)) return errBox(t('e_wait_upload'));
      if (!w.media.some((m) => m.id)) return errBox(t('e_photo_req'));
      w.step++; render();
    };
  }
  if (w.step === 3) {
    const setV = (method, code) => { w.verify = { method, code: String(code).trim() }; stopQr(); render(); };
    if (!w.verify) {
      $('#vQr').onclick = () => scanQR($('#vArea'), (code) => setV('qr', code));
      $('#vNfc').onclick = () => readNFC($('#vArea'), (code) => setV('nfc', code));
      $('#vCodeBtn').onclick = () => { const c = $('#vCode').value.trim(); if (c.length >= 6) setV('code', c); };
    }
    $('#next').onclick = async (e) => {
      if (!w.verify) return errBox(t('e_verify'));
      e.target.disabled = true; e.target.textContent = t('sending');
      const pos = await getPosition(4000);
      try {
        const done = await api.post(`/api/handovers/${w.id}/complete`, { km: w.kind === 'return' && !w.kmEdited ? 'auto' : Number(w.km), fuel: w.fuel, checklist: w.checklist, notes: w.notes, verify: w.verify, needsMaintenance: w.needsMaintenance, ...(pos || {}) });
        w.tripKm = done?.tripKm; w.finalKm = done?.km;
        await refreshMe(); S.view = 'success'; render();
      } catch (er) { w.verify = null; render(); errBox(er.message); }
    };
  }
}
function drawMedia() {
  const g = $('#mgrid'); if (!g) return;
  g.innerHTML = S.wiz.media.map((m) => `<div class="m">${m.type === 'video' ? `<video src="${m.preview}" muted playsinline></video>` : `<img src="${m.preview}" alt="">`}
    <div class="ov">${m.type === 'video' ? '🎥 ' : ''}${new Date(m.ts).toLocaleTimeString(LOC())}<br>${m.lat ? `📍 ${m.lat.toFixed(4)}, ${m.lng.toFixed(4)}` : '📍 ' + t('no_loc_s')}</div>
    ${m.uploading ? `<div class="prog">%${m.progress || 0}</div>` : ''}</div>`).join('');
}
async function stampPhoto(file, meta) {
  const img = await createImageBitmap(file);
  const scale = Math.min(1, 1920 / Math.max(img.width, img.height));
  const c = document.createElement('canvas'); c.width = Math.round(img.width * scale); c.height = Math.round(img.height * scale);
  const ctx = c.getContext('2d'); ctx.drawImage(img, 0, 0, c.width, c.height);
  const fs = Math.max(16, Math.round(c.width / 45));
  const lines = [`MAKS Filo · ${S.vehicle.plate} · ${S.wiz.kind === 'pickup' ? t('pickup') : t('return_t')}`, new Date(meta.ts).toLocaleString(LOC()),
    meta.lat ? `${t('stamp_loc')}: ${meta.lat.toFixed(5)}, ${meta.lng.toFixed(5)} (±${meta.accuracy} m)` : t('stamp_noloc'), S.user.name];
  const h = fs * 1.35 * lines.length + fs;
  ctx.fillStyle = 'rgba(6,51,26,.72)'; ctx.fillRect(0, c.height - h, c.width, h);
  ctx.fillStyle = '#d4a52a'; ctx.fillRect(0, c.height - h, 6, h);
  ctx.font = `600 ${fs}px Inter, "Noto Sans Arabic", Arial, sans-serif`; ctx.fillStyle = '#fff';
  lines.forEach((l, i) => ctx.fillText(l, fs * .8, c.height - h + fs * 1.3 * (i + 1)));
  return new Promise((r) => c.toBlob(r, 'image/jpeg', 0.85));
}
function uploadMedia(blob, meta, item) {
  return new Promise((resolve, reject) => {
    const xhr = new XMLHttpRequest();
    xhr.open('POST', `/api/handovers/${S.wiz.id}/media`);
    xhr.setRequestHeader('Authorization', 'Bearer ' + api.getToken());
    xhr.setRequestHeader('Content-Type', blob.type || 'application/octet-stream');
    xhr.setRequestHeader('X-Meta', encodeURIComponent(JSON.stringify(meta)));
    xhr.upload.onprogress = (e) => { if (e.lengthComputable) { item.progress = Math.round(e.loaded / e.total * 100); drawMedia(); } };
    xhr.onload = () => { let d = {}; try { d = JSON.parse(xhr.responseText); } catch {} xhr.status < 300 ? resolve(d) : reject(new Error(tErr(d) || t('upload_err'))); };
    xhr.onerror = () => reject(new Error(t('conn_err')));
    xhr.send(blob);
  });
}
async function handleCapture(file, type) {
  if (!file || !S.wiz) return;
  const ts = new Date().toISOString();
  const pos = await getPosition(5000);
  const meta = { ts, ...(pos || {}) };
  let blob = file;
  if (type === 'photo') { try { blob = await stampPhoto(file, meta); } catch {} }
  const item = { type, ts, lat: pos?.lat, lng: pos?.lng, preview: URL.createObjectURL(blob), uploading: true, progress: 0 };
  S.wiz.media.push(item); drawMedia();
  try { const r = await uploadMedia(blob, meta, item); item.id = r.id; item.uploading = false; toast(type === 'video' ? t('video_saved') : t('photo_saved')); }
  catch (er) { toast(er.message, 'err'); S.wiz.media = S.wiz.media.filter((m) => m !== item); }
  drawMedia();
}
$('#photoFile').addEventListener('change', (e) => { handleCapture(e.target.files[0], 'photo'); e.target.value = ''; });
$('#videoFile').addEventListener('change', (e) => { handleCapture(e.target.files[0], 'video'); e.target.value = ''; });
// ---------- QR kod okuma (kamera) ve NFC ----------
let qrStream = null, qrTimer = null, jsqrP = null;
function stopQr() { clearInterval(qrTimer); qrTimer = null; if (qrStream) qrStream.getTracks().forEach((t2) => t2.stop()); qrStream = null; }
function loadJsQR() {
  if (window.jsQR) return Promise.resolve();
  return jsqrP ||= new Promise((res, rej) => { const s2 = document.createElement('script'); s2.src = 'https://cdn.jsdelivr.net/npm/jsqr@1.4.0/dist/jsQR.min.js'; s2.onload = res; s2.onerror = () => { jsqrP = null; rej(new Error('qr')); }; document.head.appendChild(s2); });
}
async function decodeQR(source) {
  if ('BarcodeDetector' in window) {
    try { const det = new BarcodeDetector({ formats: ['qr_code'] }); const r = await det.detect(source); if (r[0]) return r[0].rawValue; } catch {}
  }
  await loadJsQR();
  const w0 = source.videoWidth || source.width, h0 = source.videoHeight || source.height; if (!w0) return null;
  const sc = Math.min(1, 900 / Math.max(w0, h0));
  const c = document.createElement('canvas'); c.width = w0 * sc; c.height = h0 * sc;
  const ctx = c.getContext('2d'); ctx.drawImage(source, 0, 0, c.width, c.height);
  const d = ctx.getImageData(0, 0, c.width, c.height);
  return window.jsQR(d.data, c.width, c.height)?.data || null;
}
async function scanQR(area, onCode) {
  stopQr();
  area.innerHTML = `<div class="qr-box"><video id="qrVid" playsinline muted></video><div class="qr-frame"></div></div><p class="muted small center">${t('qr_wait')}</p>
    <button type="button" class="btn ghost sm" id="qrPhoto">${icon('camera')} ${t('qr_photo')}</button><input type="file" id="qrFile" accept="image/*" capture="environment" class="hidden">`;
  const photo = async (file) => { try { const img = await createImageBitmap(file); const code = await decodeQR(img); code ? onCode(code) : toast(t('qr_none'), 'warn'); } catch { toast(t('qr_none'), 'warn'); } };
  $('#qrPhoto').onclick = () => $('#qrFile').click();
  $('#qrFile').onchange = (e) => { const f = e.target.files[0]; if (f) photo(f); };
  try {
    qrStream = await navigator.mediaDevices.getUserMedia({ video: { facingMode: 'environment' }, audio: false });
    const vid = $('#qrVid'); vid.srcObject = qrStream; await vid.play();
    qrTimer = setInterval(async () => { const code = await decodeQR(vid).catch(() => null); if (code) { stopQr(); onCode(code); } }, 400);
  } catch { $('.qr-box', area)?.remove(); toast(t('cam_fail'), 'warn'); $('#qrFile').click(); }
}
async function readNFC(area, onCode) {
  if (!('NDEFReader' in window)) { area.innerHTML = `<div class="alert-strip">${icon('alert')}<div>${t('nfc_unsupported')}</div></div>`; return; }
  area.innerHTML = `<div class="nfc-wait"><div class="nfc-ring">${icon('key')}</div><p>${t('nfc_wait')}</p></div>`;
  try {
    const r = new NDEFReader(); await r.scan();
    r.onreading = (ev) => {
      for (const rec of ev.message.records) {
        if (rec.recordType === 'text' || rec.recordType === 'url') { const txt = new TextDecoder(rec.encoding || 'utf-8').decode(rec.data); if (txt) return onCode(txt); }
      }
      if (ev.serialNumber) toast(t('qr_none'), 'warn');
    };
  } catch (er) { area.innerHTML = `<div class="alert-strip">${icon('alert')}<div>${esc(er.message || t('nfc_unsupported'))}</div></div>`; }
}
function signaturePad(canvas) {
  const ratio = window.devicePixelRatio || 1; const r = canvas.getBoundingClientRect();
  canvas.width = r.width * ratio; canvas.height = r.height * ratio;
  const ctx = canvas.getContext('2d'); ctx.scale(ratio, ratio);
  ctx.lineWidth = 2.4; ctx.lineCap = 'round'; ctx.lineJoin = 'round'; ctx.strokeStyle = '#0a2a6b';
  let drawing = false, empty = true, last = null;
  const pt = (e) => { const b = canvas.getBoundingClientRect(); return { x: e.clientX - b.left, y: e.clientY - b.top }; };
  canvas.onpointerdown = (e) => { drawing = true; last = pt(e); canvas.setPointerCapture(e.pointerId); };
  canvas.onpointermove = (e) => { if (!drawing) return; const p = pt(e); ctx.beginPath(); ctx.moveTo(last.x, last.y); ctx.lineTo(p.x, p.y); ctx.stroke(); last = p; empty = false; };
  canvas.onpointerup = canvas.onpointercancel = () => (drawing = false);
  return { clear: () => { ctx.clearRect(0, 0, canvas.width, canvas.height); empty = true; }, isEmpty: () => empty, toDataURL: () => canvas.toDataURL('image/png') };
}
function renderSuccess() {
  const pickup = S.wiz?.kind === 'pickup'; const v = S.vehicle;
  $('#main').innerHTML = `<div class="card success"><div class="big">${icon('check')}</div>
    <h2 style="margin:0 0 6px">${pickup ? t('done_pickup') : t('done_return')}</h2><p>${plateHTML(v.plate)}</p>
    <p>${pickup ? t('done_pickup_t') : t('done_return_t')}</p>${pickup ? `<div style="margin:12px 0">${gpsPillHTML()}</div>` : ''}
    ${!pickup && S.wiz?.tripKm != null ? `<div class="trip-card" style="text-align:center"><small>${t('trip_km')}</small><b>${Number(S.wiz.tripKm).toLocaleString(LOC(), { minimumFractionDigits: 1, maximumFractionDigits: 1 })} km</b><div class="muted small">${t('km')}: ${Number(S.wiz.finalKm).toLocaleString(LOC(), { maximumFractionDigits: 1 })} km</div></div>` : ''}
    <button class="btn block" id="home">${t('back_home')}</button></div>`;
  S.wiz = null;
  $('#home').onclick = () => { S.view = null; S.tab = 'home'; render(); };
}

// ---------- Araçlar: yalnızca müsait araçlar, arama / filtre, harita, güzergâh ----------
const FF = { q: '', gear: '', fuel: '', sort: 'near' };
const RT = { dest: null, coords: null, info: null };
function distKm(a, b) {
  const R = 6371, r = Math.PI / 180, dLat = (b.lat - a.lat) * r, dLng = (b.lng - a.lng) * r;
  const x = Math.sin(dLat / 2) ** 2 + Math.cos(a.lat * r) * Math.cos(b.lat * r) * Math.sin(dLng / 2) ** 2;
  return 2 * R * Math.asin(Math.sqrt(x));
}
function fleetList() {
  const q = FF.q.toLowerCase().replace(/\s/g, '');
  return S.fleet
    .filter((v) => (!q || `${v.plate}${v.brand}${v.model}`.toLowerCase().replace(/\s/g, '').includes(q)) && (!FF.gear || v.transmission === FF.gear) && (!FF.fuel || v.fuelType === FF.fuel))
    .map((v) => ({ ...v, dist: lastPos && v.lastLocation ? distKm(lastPos, v.lastLocation) : null }))
    .sort((a, b) => (FF.sort === 'near' ? (a.dist ?? 1e9) - (b.dist ?? 1e9) : a.plate.localeCompare(b.plate)));
}
async function renderFleet() {
  const opt = (v, cur, label) => `<option value="${v}" ${cur === v ? 'selected' : ''}>${label}</option>`;
  $('#main').innerHTML = `<div class="row" style="margin:2px 2px 6px"><h2 class="display page-title">${t('fleet_t')}</h2><span class="spacer"></span>
      <div class="seg2"><button class="${S.fleetView === 'list' ? 'on' : ''}" data-v="list">${icon('menu')} ${t('view_list')}</button><button class="${S.fleetView === 'map' ? 'on' : ''}" data-v="map">${icon('map')} ${t('view_map')}</button></div></div>
    <p class="muted small" style="margin:0 2px 10px">${t('only_available')}</p>
    <div class="searchbar">${icon('scan')}<input id="fq" placeholder="${t('search_vehicle')}" value="${esc(FF.q)}" autocomplete="off"></div>
    <div class="filter-row">
      <select class="input" id="fg">${opt('', FF.gear, t('any_gear'))}${opt('Manuel', FF.gear, t('Manuel'))}${opt('Otomatik', FF.gear, t('Otomatik'))}</select>
      <select class="input" id="ff">${opt('', FF.fuel, t('any_fuel'))}${['Benzin', 'Dizel', 'Hibrit', 'Elektrik', 'LPG'].map((f) => opt(f, FF.fuel, t(f))).join('')}</select>
      <select class="input" id="fs">${opt('near', FF.sort, t('sort_near'))}${opt('plate', FF.sort, t('sort_plate'))}</select></div>
    <div id="mapWrap" class="${S.fleetView === 'map' ? '' : 'hidden'}">
      <div id="fmap" class="staff-map"></div>
      <div class="card route-card"><h3>${icon('map')} ${t('route_title')}</h3>
        <form class="manual" id="routeSearch"><input class="input" id="rq" placeholder="${t('route_dest')}" autocomplete="off"><button class="btn">${t('find')}</button></form>
        <div id="rres"></div><p class="muted small" style="margin:8px 0">${t('route_tap')}</p><div id="rinfo" class="route-info"></div>
        <div class="row wrap"><button class="btn" id="rDraw" disabled>${icon('map')} ${t('route_calc')}</button><button class="btn gold" id="rSave" disabled>${t('route_save')}</button><button class="btn ghost" id="rClear">${t('route_clear')}</button></div></div></div>
    <div id="flist" class="${S.fleetView === 'map' ? 'hidden' : ''}"></div>
    <div class="card" style="margin-top:14px"><h3>${icon('edit')} ${t('my_reqs')}</h3><div id="rlist" class="muted small">${t('loading')}</div></div>`;
  $('#fq').oninput = (e) => { FF.q = e.target.value; drawFleet(); drawStaffMap(); };
  $('#fg').onchange = (e) => { FF.gear = e.target.value; drawFleet(); drawStaffMap(); };
  $('#ff').onchange = (e) => { FF.fuel = e.target.value; drawFleet(); drawStaffMap(); };
  $('#fs').onchange = (e) => { FF.sort = e.target.value; drawFleet(); };
  $$('.seg2 [data-v]').forEach((b) => (b.onclick = () => { S.fleetView = b.dataset.v; renderFleet(); }));
  bindRoute();
  try { [S.fleet, S.reqs] = await Promise.all([api.get('/api/vehicles'), api.get('/api/vehicle-requests/mine')]); } catch (er) { toast(er.message, 'err'); }
  drawFleet(); drawReqs();
  getPosition(5000).then(() => { drawFleet(); drawStaffMap(); });
  if (S.fleetView === 'map') drawStaffMap(true);
}
function drawFleet() {
  const el = $('#flist'); if (!el) return;
  const list = fleetList();
  el.innerHTML = list.map((v) => `<button class="fl-card st-${v.status}" data-p="${esc(v.plate)}">${plateHTML(v.plate, 'sm')}
    <div class="info"><b>${esc(v.brand)} ${esc(v.model)}</b><div class="fl-tags">${statusBadge(v.status)}<span class="badge gear">${t(v.transmission)}</span><span class="badge gear">${esc(t(v.fuelType || ''))}</span>${v.inUseByMe ? `<span class="badge kullanimda">${t('mine_badge')}</span>` : ''}</div>
    <div class="muted small" style="margin-top:4px">${fmtKm(v.km)} · ${t('inspection')}: ${fmtDate(v.inspectionDate)}</div></div>
    ${v.dist != null ? `<span class="dist">${icon('pin')} ${t('km_away', { d: v.dist < 10 ? v.dist.toFixed(1) : Math.round(v.dist) })}</span>` : ''}</button>`).join('') || `<p class="muted empty">🚗 ${t('no_records')}</p>`;
  $$('.fl-card', el).forEach((c) => (c.onclick = () => lookupPlate(c.dataset.p, 'list')));
}
function drawReqs() {
  const el = $('#rlist'); if (!el) return;
  el.innerHTML = S.reqs.map((q) => `<div class="hist-item">${plateHTML(q.plate, 'sm')}<div style="flex:1;color:var(--ink)"><b>${q.type === 'add' ? t('req_add') : t('req_edit')}</b><div class="muted small">${fmtDateTime(q.createdAt)}${q.note ? ' · “' + esc(q.note) + '”' : ''}</div></div>
    <span class="badge ${q.status === 'pending' ? 'warn' : q.status === 'approved' ? 'musait' : 'danger'}">${t('req_' + q.status)}</span></div>`).join('') || t('no_reqs');
}
let sMap = null, sMarkers = {}, sMapTimer = null, sLayers = {};
async function drawStaffMap(fit) {
  const el = $('#fmap'); if (!el || S.fleetView !== 'map') return;
  try { await loadLeaflet(); } catch { el.innerHTML = `<p class="muted" style="padding:16px">${t('map_fail')}</p>`; return; }
  if (!sMap || !document.body.contains(sMap.getContainer())) {
    sMap = L.map(el, { zoomControl: true }).setView([41.03, 29.0], 11); sMarkers = {}; sLayers = {};
    L.tileLayer('https://{s}.tile.openstreetmap.org/{z}/{x}/{y}.png', { maxZoom: 19, attribution: '&copy; OpenStreetMap' }).addTo(sMap);
    sMap.on('click', (e) => setDest({ lat: e.latlng.lat, lng: e.latlng.lng, name: `${e.latlng.lat.toFixed(4)}, ${e.latlng.lng.toFixed(4)}` }));
  }
  const list = fleetList().filter((v) => v.lastLocation);
  const pts = [];
  for (const v of list) {
    const ll = [v.lastLocation.lat, v.lastLocation.lng]; pts.push(ll);
    const ic = L.divIcon({ className: '', html: `<div class="car-marker ${v.status}">${icon('car')}</div><div class="car-label">${esc(v.plate)}</div>`, iconSize: [38, 38], iconAnchor: [19, 19] });
    const pop = `<b>${esc(v.plate)}</b><br>${esc(v.brand)} ${esc(v.model)} · ${t(v.transmission)}<br>${v.dist != null ? t('km_away', { d: v.dist.toFixed(1) }) + ' · ' : ''}<small>${timeAgo(v.lastLocation.ts)}</small>`;
    if (sMarkers[v.id]) sMarkers[v.id].setLatLng(ll).setIcon(ic).setPopupContent(pop); else sMarkers[v.id] = L.marker(ll, { icon: ic }).addTo(sMap).bindPopup(pop);
  }
  for (const id of Object.keys(sMarkers)) if (!list.some((v) => v.id === id)) { sMarkers[id].remove(); delete sMarkers[id]; }
  // Konumum
  if (lastPos) {
    const ll = [lastPos.lat, lastPos.lng]; pts.push(ll);
    if (sLayers.me) sLayers.me.setLatLng(ll); else sLayers.me = L.circleMarker(ll, { radius: 9, color: '#fff', weight: 3, fillColor: '#2f80ed', fillOpacity: 1 }).addTo(sMap).bindTooltip(t('my_location'));
  }
  // İzlediğim yol (araç sizdeyken)
  if (S.active) {
    try {
      const tr = await api.get('/api/my/track');
      const line = (tr.track || []).map((p) => [p[0], p[1]]);
      if (sLayers.track) sLayers.track.setLatLngs(line); else if (line.length > 1) sLayers.track = L.polyline(line, { color: '#c99a2e', weight: 5, opacity: .9 }).addTo(sMap).bindTooltip(t('my_track'));
      if (!RT.coords && tr.route) { RT.dest = { lat: tr.route.destLat, lng: tr.route.destLng, name: tr.route.destName }; RT.coords = tr.route.coords; RT.info = { km: tr.route.distanceKm, min: tr.route.durationMin }; drawRoute(); }
    } catch {}
  }
  if (fit && pts.length) sMap.fitBounds(pts, { padding: [40, 40], maxZoom: 14 });
  setTimeout(() => sMap && sMap.invalidateSize(), 100);
  clearTimeout(sMapTimer);
  sMapTimer = setTimeout(async () => { if (S.tab === 'fleet' && !S.view && S.fleetView === 'map') { try { S.fleet = await api.get('/api/vehicles'); } catch {} getPosition(4000); drawStaffMap(); } }, 6000);
}
function setDest(d) {
  RT.dest = d; RT.coords = null; RT.info = null;
  if (sMap) {
    if (sLayers.dest) sLayers.dest.setLatLng([d.lat, d.lng]); else sLayers.dest = L.marker([d.lat, d.lng]).addTo(sMap);
    sLayers.dest.bindTooltip(d.name).openTooltip();
    if (sLayers.route) { sLayers.route.remove(); sLayers.route = null; }
  }
  $('#rinfo').innerHTML = `${icon('pin')} <b>${esc(d.name)}</b>`;
  $('#rDraw').disabled = false; $('#rSave').disabled = true;
}
function drawRoute() {
  if (!sMap || !RT.coords) return;
  if (sLayers.route) sLayers.route.setLatLngs(RT.coords); else sLayers.route = L.polyline(RT.coords, { color: '#1f5b3a', weight: 6, opacity: .85, dashArray: '10 8' }).addTo(sMap);
  if (RT.dest && !sLayers.dest) sLayers.dest = L.marker([RT.dest.lat, RT.dest.lng]).addTo(sMap).bindTooltip(RT.dest.name);
  const info = $('#rinfo');
  if (info && RT.info) info.innerHTML = `${icon('pin')} <b>${esc(RT.dest?.name || '')}</b><br>${t('route_info', { km: (RT.info.km || 0).toFixed(1), min: Math.round(RT.info.min || 0) })}`;
}
function bindRoute() {
  $('#routeSearch').onsubmit = async (e) => {
    e.preventDefault();
    const q = $('#rq').value.trim(); if (!q) return;
    $('#rres').innerHTML = `<p class="muted small">${t('loading')}</p>`;
    try {
      const r = await fetch(`https://nominatim.openstreetmap.org/search?format=json&limit=5&countrycodes=tr&accept-language=${window.APP_LANG}&q=${encodeURIComponent(q)}`).then((x) => x.json());
      $('#rres').innerHTML = r.length ? r.map((p, i) => `<button type="button" class="cand" data-i="${i}">${icon('pin')}<span style="flex:1">${esc(p.display_name)}</span></button>`).join('') : `<p class="muted small">${t('no_results')}</p>`;
      $$('#rres [data-i]').forEach((b) => (b.onclick = () => { const p = r[+b.dataset.i]; setDest({ lat: +p.lat, lng: +p.lon, name: p.display_name.split(',').slice(0, 2).join(',') }); $('#rres').innerHTML = ''; sMap && sMap.setView([+p.lat, +p.lon], 13); }));
    } catch { $('#rres').innerHTML = `<p class="muted small">${t('no_results')}</p>`; }
  };
  $('#rDraw').onclick = async () => {
    const pos = await getPosition(6000);
    if (!pos) return toast(t('need_location'), 'warn');
    if (!RT.dest) return;
    try {
      const r = await fetch(`https://router.project-osrm.org/route/v1/driving/${pos.lng},${pos.lat};${RT.dest.lng},${RT.dest.lat}?overview=full&geometries=geojson`).then((x) => x.json());
      const rt = r.routes && r.routes[0]; if (!rt) throw new Error('route');
      RT.coords = rt.geometry.coordinates.map((c) => [c[1], c[0]]);
      RT.info = { km: rt.distance / 1000, min: rt.duration / 60 };
    } catch {
      RT.coords = [[pos.lat, pos.lng], [RT.dest.lat, RT.dest.lng]]; // yedek: düz çizgi
      RT.info = { km: distKm(pos, RT.dest), min: (distKm(pos, RT.dest) / 40) * 60 };
      toast(t('route_fail'), 'warn');
    }
    drawRoute(); sMap && sMap.fitBounds(RT.coords, { padding: [40, 40] });
    $('#rSave').disabled = false;
  };
  $('#rSave').onclick = async () => {
    if (!RT.coords || !RT.dest) return;
    try { await api.post('/api/my/route', { destName: RT.dest.name, destLat: RT.dest.lat, destLng: RT.dest.lng, coords: RT.coords, distanceKm: RT.info?.km, durationMin: RT.info?.min }); toast(t('route_saved')); }
    catch (er) { toast(er.message, 'err'); }
  };
  $('#rClear').onclick = async () => {
    RT.dest = RT.coords = RT.info = null;
    if (sLayers.route) { sLayers.route.remove(); sLayers.route = null; }
    if (sLayers.dest) { sLayers.dest.remove(); sLayers.dest = null; }
    $('#rinfo').innerHTML = ''; $('#rDraw').disabled = true; $('#rSave').disabled = true;
    api.del('/api/my/route').catch(() => {});
  };
}
function requestForm(v) {
  const e = v || {};
  const md = modal(`<h2>${v ? t('req_form_edit', { plate: esc(v.plate) }) : t('req_form_add')}</h2>
    <div class="alert-strip" style="background:var(--gold-100);border-color:var(--gold)">${icon('shield')}<div>${v ? t('req_note_edit') : t('req_note_add')}</div></div>
    <form id="qf"><div id="qerr"></div>
    ${v ? '' : `<label class="f"><span>${t('plate')}</span><input class="input" name="plate" placeholder="34 ABC 123" required style="text-transform:uppercase;font-weight:700"></label>`}
    <div class="grid2"><label class="f"><span>${t('brand')}</span><input class="input" name="brand" value="${esc(e.brand || '')}" required></label><label class="f"><span>${t('model')}</span><input class="input" name="model" value="${esc(e.model || '')}" required></label></div>
    <div class="grid2"><label class="f"><span>${t('year')}</span><input class="input" name="year" type="number" min="1990" max="2035" value="${esc(e.year || '')}"></label>
      <label class="f"><span>${t('fuel_type')}</span><select class="input" name="fuelType">${['Benzin', 'Dizel', 'LPG', 'Hibrit', 'Elektrik'].map((f) => `<option value="${f}" ${e.fuelType === f ? 'selected' : ''}>${t(f)}</option>`).join('')}</select></label></div>
    <div class="grid2"><label class="f"><span>${t('transmission')}</span><select class="input" name="transmission">${['Manuel', 'Otomatik'].map((x) => `<option value="${x}" ${e.transmission === x ? 'selected' : ''}>${t(x)}</option>`).join('')}</select></label>
      <label class="f"><span>${t('current_km')}</span><input class="input" name="km" type="number" min="0" value="${esc(e.km ?? '')}"></label></div>
    <div class="grid2"><label class="f"><span>${t('insp_date')}</span><input class="input" name="inspectionDate" type="date" value="${esc(e.inspectionDate || '')}"></label><label class="f"><span>${t('ins_date')}</span><input class="input" name="insuranceDate" type="date" value="${esc(e.insuranceDate || '')}"></label></div>
    <label class="f"><span>${t('notes')}</span><textarea class="input" name="notes"></textarea></label>
    <div class="row"><span class="spacer"></span><button type="button" class="btn ghost" data-close>${t('cancel')}</button><button class="btn gold">${icon('check')} ${t('send_approval')}</button></div></form>`);
  $('#qf', md.el).onsubmit = async (ev) => {
    ev.preventDefault();
    const data = Object.fromEntries(new FormData(ev.target));
    if (!data.notes) delete data.notes;
    try {
      await api.post('/api/vehicle-requests', v ? { type: 'edit', vehicleId: v.id, data } : { type: 'add', data });
      md.close(); toast(t('req_sent'));
      if (S.tab === 'fleet' && !S.view) renderFleet();
    } catch (er) { $('#qerr', md.el).innerHTML = `<div class="error-box">${esc(er.message)}</div>`; }
  };
}

// ---------- Randevu ----------
async function renderAppt() {
  const ok = S.status?.eligibility?.ok !== false;
  $('#main').innerHTML = `${statusBanner()}
    <section class="hero" style="margin-bottom:14px"><h3>${t('new_appt')}</h3><p>${t('r_sub')}</p>
      <button class="btn gold xl" id="newBtn" ${ok ? '' : 'disabled'} style="position:relative;z-index:1">${icon('plus')} ${t('new_appt')}</button></section>
    <p class="muted small" style="margin:0 2px 12px">ⓘ ${t('max7')} ${t('late_rule')}</p>
    <div id="formBox"></div>
    <div class="row" style="margin:18px 2px 10px"><h3 style="margin:0">${t('my_appts')}</h3><span class="spacer"></span><button class="btn ghost sm" id="refresh">${t('refresh')}</button></div>
    <div id="alist" class="muted">${t('loading')}</div>`;
  $('#newBtn').onclick = () => { S.formOpen = !S.formOpen; drawApptForm(); };
  $('#refresh').onclick = loadAppts;
  drawApptForm(); loadAppts();
}
async function loadAppts() { try { S.appts = await api.get('/api/appointments/mine'); } catch (er) { toast(er.message, 'err'); } drawAppts(); }
function drawApptForm() {
  const box = $('#formBox'); if (!box) return;
  if (!S.formOpen) { box.innerHTML = ''; return; }
  const today = new Date(); const max = new Date(Date.now() + 7 * 864e5); const tmr = new Date(Date.now() + 864e5);
  box.innerHTML = `<form class="card" id="af"><h3>${icon('clock')} ${t('new_appt')}</h3><div id="ferr"></div>
    <div class="grid3"><label class="f"><span>${t('date')}</span><input class="input" type="date" name="date" value="${isoDay(tmr)}" min="${isoDay(today)}" max="${isoDay(max)}" required></label>
      <label class="f"><span>${t('start')}</span><input class="input" type="time" name="start" value="09:00" required></label>
      <label class="f"><span>${t('end')}</span><input class="input" type="time" name="end" value="12:00" required></label></div>
    <label class="f"><span>${t('purpose')}</span><input class="input" name="purpose" placeholder="${t('purpose_ph')}" required maxlength="300"></label>
    <label class="f"><span>${t('destination')}</span><input class="input" name="destination" placeholder="${t('dest_ph')}" maxlength="120"></label>
    <div class="row"><span class="spacer"></span><button type="button" class="btn ghost" id="fcancel">${t('cancel')}</button><button class="btn">${icon('check')} ${t('send_request')}</button></div></form>`;
  $('#fcancel').onclick = () => { S.formOpen = false; drawApptForm(); };
  $('#af').onsubmit = async (e) => {
    e.preventDefault();
    const b = Object.fromEntries(new FormData(e.target)); const btn = e.target.querySelector('button:not([type=button])'); btn.disabled = true;
    try { await api.post('/api/appointments', b); S.formOpen = false; toast(t('r_sent')); drawApptForm(); loadAppts(); }
    catch (er) { $('#ferr').innerHTML = `<div class="error-box">${esc(er.message)}</div>`; btn.disabled = false; }
  };
}
function drawAppts() {
  const el = $('#alist'); if (!el) return; el.classList.remove('muted');
  el.innerHTML = S.appts.map((r) => {
    return `<div class="appt ${r.status}">
      <div class="row"><div class="when">${icon('clock')} ${fmtDate(r.date)} · ${esc(r.start)}–${esc(r.end)}</div><span class="spacer"></span>${apptStatusBadge(r.status)}</div>
      <div class="small" style="margin-top:8px"><b>${t('purpose')}:</b> ${esc(r.purpose)}${r.destination ? ` · <b>${t('destination')}:</b> ${esc(r.destination)}` : ''}</div>
      ${r.vehicle ? `<div class="veh"><b class="small">${t('assigned')}:</b> ${plateHTML(r.vehicle.plate, 'sm')} <span class="small">${esc(r.vehicle.brand)} ${esc(r.vehicle.model)} · ${t(r.vehicle.transmission)}</span></div>` : ''}
      ${r.adminNote ? `<div class="small muted" style="margin-top:8px"><b>${t('admin_note')}:</b> ${esc(r.adminNote)}</div>` : ''}
      ${['pending', 'approved'].includes(r.status) ? `<div class="row" style="margin-top:10px"><span class="spacer"></span><button class="btn ghost sm" data-cancel="${r.id}">${icon('x')} ${t('cancel_appt')}</button></div>` : ''}</div>`;
  }).join('') || `<div class="card"><p class="muted" style="margin:0">${t('no_appts')}</p></div>`;
  $$('[data-cancel]', el).forEach((b) => (b.onclick = async () => {
    if (!confirm(t('cancel_confirm'))) return;
    try { await api.post(`/api/appointments/${b.dataset.cancel}/cancel`); toast(t('cancelled_ok')); loadAppts(); } catch (er) { toast(er.message, 'err'); }
  }));
}

// ---------- Ayarlar ----------
async function renderSettings() {
  const theme = getTheme(); const fs = applyFontSize();
  let perm = 'prompt';
  try { perm = (await navigator.permissions.query({ name: 'geolocation' })).state; } catch {}
  const seg = (name, cur, opts) => `<div class="seg3" data-name="${name}">${opts.map(([k, l]) => `<button type="button" class="${cur === k ? 'on' : ''}" data-k="${k}">${l}</button>`).join('')}</div>`;
  $('#main').innerHTML = `<div class="row" style="margin:2px 2px 14px"><button class="icon-btn" id="sBack" aria-label="${t('back')}">${icon('return')}</button><h2 style="margin:0;font-size:21px">${t('settings_t')}</h2></div>
    <div class="card set-group"><h3>${t('appearance')}</h3>
      <div class="set-row"><span>${t('theme')}</span>${seg('theme', theme, [['light', '☀️ ' + t('th_light')], ['dark', '🌙 ' + t('th_dark')], ['auto', '🌓 ' + t('th_auto')]])}</div>
      <div class="set-row"><span>${t('text_size')}</span>${seg('fs', fs, [['normal', 'A ' + t('ts_normal')], ['large', '<b>A</b> ' + t('ts_large')]])}</div>
      <div class="set-row"><span>${t('language')}</span>${seg('lang', window.APP_LANG, [['tr', 'Türkçe'], ['en', 'English'], ['ar', 'العربية']])}</div></div>
    <div class="card set-group"><h3>${t('contact_info')}</h3>
      <div class="set-row"><span>${icon('phone')} <span class="ltr">${esc(S.user.phone || '—')}</span></span><span class="badge ${S.user.phoneVerified ? 'musait' : 'warn'}">${S.user.phoneVerified ? t('verified') : t('not_verified')}</span></div>
      <div class="set-row"><span>${icon('mail')} <span class="ltr">${esc(S.user.email || '—')}</span></span><span class="badge ${S.user.emailVerified ? 'musait' : 'warn'}">${S.user.emailVerified ? t('verified') : t('not_verified')}</span></div>
      <div class="row wrap"><button class="btn sm ghost" id="sContact">${icon('edit')} ${t('edit_contact')}</button>${S.user.phoneVerified && S.user.emailVerified ? '' : `<button class="btn sm" data-goverify>${t('verify_now')}</button>`}</div></div>
    <div class="card set-group"><h3>${t('location_perm')}</h3>
      <div class="set-row"><span class="badge ${perm === 'granted' ? 'musait' : perm === 'denied' ? 'danger' : 'warn'}">${t('perm_' + (perm === 'granted' ? 'granted' : perm === 'denied' ? 'denied' : 'prompt'))}</span>${perm !== 'granted' ? `<button class="btn sm" id="askPerm">${icon('pin')} ${t('ask_perm')}</button>` : ''}</div></div>
    <div class="card set-group"><h3>${t('install_app')}</h3>
      <div class="set-row">${isStandalone() ? `<span class="badge musait">${t('installed')}</span>` : `<span class="muted small">${t('install_ios')}</span><button class="btn sm gold" id="sInstall">${t('install')}</button>`}</div></div>
    <div class="card set-group"><h3>${t('account')}</h3>
      <button class="set-btn" id="sPw">${icon('key')} ${t('m_pw')}</button><button class="set-btn" id="sTour">${icon('bot')} ${t('m_tour')}</button><button class="set-btn danger-t" id="sOut">${icon('logout')} ${t('m_logout')}</button></div>
    <p class="muted small center">MAKS Filo · ${t('version')} ${APP_VERSION}</p>`;
  $('#sBack').onclick = () => { S.view = null; render(); };
  $$('.seg3').forEach((g) => (g.onclick = (e) => {
    const b = e.target.closest('button'); if (!b) return; const k = b.dataset.k;
    if (g.dataset.name === 'theme') setTheme(k);
    if (g.dataset.name === 'fs') { try { localStorage.setItem('maks_fs', k); } catch {} applyFontSize(); }
    if (g.dataset.name === 'lang') { setLang(k); return render(); }
    renderSettings();
  }));
  if ($('#askPerm')) $('#askPerm').onclick = async () => { await getPosition(8000); renderSettings(); };
  if ($('#sInstall')) $('#sInstall').onclick = doInstall;
  $('#sPw').onclick = changePassword; $('#sTour').onclick = runTour; $('#sOut').onclick = logout;
  $('#sContact').onclick = () => contactForm(() => { if (!S.user.phoneVerified || !S.user.emailVerified) { S.view = 'verify'; render(); } else renderSettings(); });
}

// ---------- Profil ----------
async function renderProfile() {
  const u = S.user, st = S.status || {}, r = st.rating || {};
  $('#main').innerHTML = `${statusBanner()}
    <div class="card"><div class="prof-head"><div class="avatar-xl">${esc(initials(u.name))}</div><div><h2 style="margin:0;font-size:20px">${esc(u.name)}</h2><div class="muted small">${esc(u.department || '')}</div><div class="small">${esc(u.phone || '')} · ${esc(u.email || '')}</div><div class="muted small">${t('tc')}: ${esc(u.tc || '')}</div></div></div></div>
    <div class="card"><h3>${t('my_rating')}</h3><div class="big-rating"><span class="num">${r.avg ?? '—'}</span><div>${stars(r.avg || 0, 'lg')}<div class="muted small">${r.count ? t('n_ratings', { n: r.count }) : t('no_rating_yet')}</div></div></div></div>
    <div class="card"><h3>${t('my_warnings')}</h3><div class="row"><div class="warn-dots">${[1, 2, 3].map((i) => `<i class="${i <= (st.warnings || 0) ? 'on' : ''}"></i>`).join('')}</div><b>${st.warnings || 0}/3</b></div></div>
    <div class="card"><h3>${icon('shield')} ${t('rules_t')}</h3><ul class="rules small" style="padding-inline-start:18px;margin:0"><li>${t('rule1')}</li><li>${t('rule2')}</li><li>${t('rule3')}</li><li>${t('rule4')}</li></ul></div>
    <div class="card"><h3>${t('received')}</h3><div id="myRatings" class="muted small">${t('loading')}</div></div>
    <button class="card settings-link" id="openSettings">${icon('menu')}<b>${t('settings_t')}</b><span class="spacer"></span><span class="muted small">${t('appearance')} · ${t('language')} · ${t('account')}</span></button>`;
  $('#openSettings').onclick = () => { S.view = 'settings'; render(); };
  try {
    const d = await api.get('/api/my/ratings');
    const el = $('#myRatings'); if (!el) return;
    el.innerHTML = d.list.map((x) => `<div class="hist-item">${stars(x.score)}<div style="flex:1;color:var(--ink)">${x.comment ? '“' + esc(x.comment) + '”' : ''}<div class="muted small">${plateHTML(x.plate, 'sm')} · ${fmtDate(x.ts)}</div></div></div>`).join('') || t('no_rating_yet');
  } catch {}
}

boot();
