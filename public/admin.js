// MAKS Filo – Yönetici paneli (v2)
'use strict';
const api = makeApi('maks_admin_token', () => { S.user = null; closeStream(); render(); toast(t('session_expired'), 'warn'); });
const root = document.getElementById('root');
const S = { user: null, page: 'dash', vehicles: [], events: [], media: [], staff: [], admins: [], handovers: [], appointments: [], live: false, unseenMedia: 0,
  vehicleRequests: [], sos: [], ratings: [], pickupRequests: [], pwRequests: [], simOn: false, archivedCount: 0, archiveDays: 30, hTab: 'active', archive: null, mediaFilter: { q: '', type: '' }, fleetFilter: { q: '', s: '' }, apptTab: 'pending' };
const PAGES = [['dash', 'nav_dash', 'grid'], ['fleet', 'nav_fleet', 'car'], ['approvals', 'nav_approvals', 'shield'], ['appts', 'nav_appts', 'clock'], ['map', 'nav_map', 'map'],
  ['usage', 'nav_usage', 'users'], ['media', 'nav_media', 'image'], ['handovers', 'nav_handovers', 'pen'], ['staff', 'nav_staff', 'user']];
const FEED_TYPES = ['handover_completed', 'return_completed'];
const NOTIF_TYPES = [...FEED_TYPES, 'appointment_created', 'sos', 'vehicle_request', 'rating', 'no_show', 'ban', 'rating_decision', 'pickup_request', 'pw_request'];
const ck = (k) => t('ck_' + k);
const initials = (n) => String(n || '?').split(' ').map((x) => x[0]).slice(0, 2).join('').toUpperCase();
const authUrl = (u) => u + '?token=' + encodeURIComponent(api.getToken());
const lsGet = (k) => { try { return localStorage.getItem(k); } catch { return null; } };
const lsSet = (k, v) => { try { localStorage.setItem(k, v); } catch {} };

// ---------- Oturum ----------
async function boot() {
  document.documentElement.lang = window.APP_LANG;
  if (api.getToken()) {
    try { const me = await api.get('/api/me'); if (me.user.role === 'admin') { S.user = me.user; await loadAll(); openStream(); } else api.setToken(null); }
    catch { api.setToken(null); }
  }
  render();
  if (S.user && !S.user.onboarded) setTimeout(adminTour, 500);
  if (S.user) S.sos.filter((x) => x.status === 'open').forEach(sosAlarm);
}
async function loadAll() { Object.assign(S, await api.get('/api/admin/overview')); }
function renderLogin() {
  root.innerHTML = `<div class="login-wrap"><form class="login-card" id="lf">
    <div style="display:flex;justify-content:flex-end;gap:6px;margin:-8px -6px 0">${langSelect('loginLang')}${themeSelect('loginTheme')}</div>
    <img src="/logo.jpg" class="logo" alt="MAKS">
    <h1>${t('admin_title')}</h1><p class="sub">${t('admin_sub')}</p><div id="lerr"></div>
    <label class="f"><span>${t('username')}</span><input class="input" name="username" required autocomplete="username" autocapitalize="off"></label>
    <label class="f"><span>${t('password')}</span><input class="input" name="password" type="password" required autocomplete="current-password"></label>
    <button class="btn block xl">${icon('shield')} ${t('secure_login')}</button>
    </form></div>`;
  $('#loginLang').onchange = (e) => { setLang(e.target.value); renderLogin(); };
  $('#loginTheme').onchange = (e) => setTheme(e.target.value);
  $('#lf').onsubmit = async (e) => {
    e.preventDefault(); const f = new FormData(e.target); const b = e.target.querySelector('button.btn'); b.disabled = true;
    try {
      const r = await api.post('/api/login/admin', { username: f.get('username'), password: f.get('password') });
      api.setToken(r.token); S.user = r.user; await loadAll(); openStream(); render();
      if (!S.user.onboarded) setTimeout(adminTour, 500);
    } catch (er) { $('#lerr').innerHTML = `<div class="error-box">${esc(er.message)}</div>`; b.disabled = false; }
  };
}

// ---------- Gerçek zamanlı akış ----------
let es = null;
function openStream() {
  closeStream();
  es = new EventSource('/api/admin/stream?token=' + encodeURIComponent(api.getToken()));
  es.onopen = () => { S.live = true; updateLive(); };
  es.onerror = () => { S.live = false; updateLive(); };
  es.addEventListener('event', (e) => onEvent(JSON.parse(e.data)));
  es.addEventListener('vehicle', (e) => { upsertVehicle(JSON.parse(e.data)); refreshPage(['dash', 'fleet', 'usage', 'map']); refreshDrawer(); });
  es.addEventListener('vehicle_removed', (e) => { const { id } = JSON.parse(e.data); S.vehicles = S.vehicles.filter((v) => v.id !== id); refreshPage(['dash', 'fleet', 'map']); });
  es.addEventListener('location', (e) => onLocation(JSON.parse(e.data)));
  es.addEventListener('media', (e) => { S.media.unshift(JSON.parse(e.data)); if (S.page !== 'media') { S.unseenMedia++; updateNavCounts(); } else drawMediaCards(); });
  es.addEventListener('sos', (e) => { const x = JSON.parse(e.data); const i = S.sos.findIndex((y) => y.id === x.id); i >= 0 ? (S.sos[i] = x) : S.sos.unshift(x); if (x.status === 'open') sosAlarm(x); else $('#sosModal-' + x.id)?.closest('.modal-bg')?.remove(); refreshPage(['dash']); });
  es.addEventListener('vrequest', () => reloadSoon(['approvals', 'fleet', 'dash']));
  es.addEventListener('preq', () => reloadSoon(['approvals', 'dash']));
  es.addEventListener('pwreq', () => reloadSoon(['approvals', 'dash']));
  es.addEventListener('sim', (e) => { S.simOn = JSON.parse(e.data).on; const b = $('#simBtn'); if (b) b.outerHTML = simBtnHTML(); bindSim(); });
  es.addEventListener('staff', () => reloadSoon(['staff', 'approvals', 'dash']));
  es.addEventListener('appointment', (e) => {
    const r = JSON.parse(e.data); const i = S.appointments.findIndex((x) => x.id === r.id);
    i >= 0 ? (S.appointments[i] = r) : S.appointments.unshift(r);
    // yoğunluk sıralaması değiştiği için listeyi tazele
    api.get('/api/admin/overview').then((d) => { S.appointments = d.appointments; refreshPage(['appts', 'dash']); updateNavCounts(); }).catch(() => {});
  });
}
function closeStream() { if (es) es.close(); es = null; }
let reloadT = null;
function reloadSoon(pages) { clearTimeout(reloadT); reloadT = setTimeout(() => api.get('/api/admin/overview').then((d) => { Object.assign(S, d); refreshPage(pages); updateNavCounts(); }).catch(() => {}), 300); }
// SOS alarmı: kırmızı pencere + ses + masaüstü bildirimi
let audioCtx = null;
function beep() {
  try {
    audioCtx ||= new (window.AudioContext || window.webkitAudioContext)();
    for (let i = 0; i < 3; i++) { const o = audioCtx.createOscillator(), g = audioCtx.createGain(); o.type = 'square'; o.frequency.value = 880; g.gain.value = 0.08; o.connect(g); g.connect(audioCtx.destination); o.start(audioCtx.currentTime + i * 0.35); o.stop(audioCtx.currentTime + i * 0.35 + 0.2); }
  } catch {}
}
function sosAlarm(x) {
  if ($('#sosModal-' + x.id)) return;
  beep();
  const md = modal(`<div id="sosModal-${x.id}" class="sos-alarm"><div class="sos-head">🚨 ${t('sos_title')}</div>
    <h2 style="margin:12px 0 4px">${t('sos_from', { name: esc(x.userName) })}</h2><p class="muted">${fmtDateTime(x.ts)}${x.plate ? ' · ' + plateHTML(x.plate, 'sm') : ''}</p>
    <div class="kv2" style="margin:12px 0">
      <div><small>${t('phone')}</small><b><a href="tel:${esc(x.phone)}">${esc(x.phone || '—')}</a></b></div><div><small>${t('department')}</small><b>${esc(x.department || '—')}</b></div>
      <div><small>${t('tc')}</small><b>${esc(x.tc || '—')}</b></div><div><small>${t('location')}</small><b>${x.lat != null ? `${x.lat.toFixed(5)}, ${x.lng.toFixed(5)}` : t('no_loc')}</b></div></div>
    <div class="row wrap">${x.lat != null ? `<a class="btn ghost" target="_blank" rel="noopener" href="https://www.google.com/maps/search/?api=1&query=${x.lat},${x.lng}">${icon('pin')} ${t('open_map')}</a>` : ''}<a class="btn ghost" href="tel:${esc(x.phone)}">${icon('phone')} ${t('call')}</a><span class="spacer"></span><button class="btn danger" data-handle>${icon('check')} ${t('sos_handle')}</button></div></div>`);
  md.el.querySelector('[data-handle]').onclick = async () => { try { await api.post(`/api/admin/sos/${x.id}/handle`); md.close(); } catch (er) { toast(er.message, 'err'); } };
}
function updateLive() { $$('.live').forEach((el) => { el.classList.toggle('off', !S.live); el.lastChild.textContent = ' ' + (S.live ? t('live') : t('offline')); }); }
function onEvent(ev) {
  S.events.unshift(ev); if (S.events.length > 300) S.events.length = 300;
  if (FEED_TYPES.includes(ev.type)) { const feed = $('#feed'); if (feed) { $('#feedEmpty')?.remove(); feed.insertAdjacentHTML('afterbegin', feedHTML(ev)); } }
  if (NOTIF_TYPES.includes(ev.type)) { const n = evText(ev); toast(n.title, n.bad ? 'warn' : ''); desktopNotify(n.title, n.sub); updateBell(); }
  if (['handover_completed', 'return_completed'].includes(ev.type)) api.get('/api/admin/overview').then((d) => { Object.assign(S, d); refreshPage(['handovers', 'usage', 'dash', 'fleet']); }).catch(() => {});
}
function upsertVehicle(v) { const i = S.vehicles.findIndex((x) => x.id === v.id); i >= 0 ? (S.vehicles[i] = v) : S.vehicles.push(v); }
function refreshPage(pages) { if (pages.includes(S.page)) { if (S.page === 'map') { drawMapList(); syncMarkers(); } else renderPage(); } }

// ---------- Olay metinleri (sade akış + bildirim) ----------
function evText(ev) {
  const d = ev.data || {};
  if (ev.type === 'handover_completed' || ev.type === 'return_completed') {
    const pick = ev.type === 'handover_completed';
    const issues = d.issues || [];
    const bad = issues.length > 0;
    const key = (pick ? 'f_pick_' : 'f_ret_') + (bad ? 'bad' : 'ok');
    return { pick, bad, title: t(key, { name: ev.userName || '-', plate: ev.plate || '' }),
      sub: bad ? issues.map(ck).join(' · ') + (d.notes ? ` — “${d.notes}”` : '') : (d.km ? fmtKm(d.km) : ''), maint: d.maintenance };
  }
  if (ev.type === 'pickup_request') return { req: true, bad: true, title: t('n_preq', { name: ev.userName, plate: ev.plate }), sub: '' };
  if (ev.type === 'pw_request') return { req: true, title: t('n_pw', { name: ev.userName }), sub: '' };
  if (ev.type === 'sos') return { sos: true, bad: true, title: t('n_sos', { name: ev.userName }), sub: ev.plate || '' };
  if (ev.type === 'vehicle_request') return { req: true, title: t('n_vreq', { name: ev.userName, kind: t('kind_' + d.type), plate: d.plate }), sub: '' };
  if (ev.type === 'rating') return { rate: true, bad: d.score <= 3, title: t('n_rating', { name: ev.userName, score: d.score, from: d.from }), sub: d.comment ? '“' + d.comment + '”' : '' };
  if (ev.type === 'no_show') return { bad: true, title: t('n_noshow', { name: ev.userName, n: d.warnings }), sub: `${fmtDate(d.date)} ${d.start}` };
  if (ev.type === 'ban') return { bad: true, title: t('n_ban', { name: ev.userName }), sub: t('ban_' + d.reason) };
  if (ev.type === 'rating_decision') return { bad: true, title: t('n_decision', { name: ev.userName }), sub: '' };
  if (ev.type === 'appointment_created') return { appt: true, title: t('n_appt', { name: ev.userName, date: fmtDate(d.date), start: d.start, end: d.end }), sub: t('job_' + d.jobType) + (d.busy ? ' · ' + t('n_busy') : ''), bad: d.busy };
  return { title: ev.message, sub: '' };
}
function feedHTML(ev) {
  const x = evText(ev);
  return `<div class="ev2 ${x.bad ? 'bad' : 'good'}">
    <div class="ev-ic ${x.bad ? 'bad' : x.pick ? 'pick' : 'ret'}">${icon(x.bad ? 'alert' : x.pick ? 'check' : 'return')}</div>
    <div class="ev-body"><div class="ev-title">${esc(x.title)}</div>
      <div class="ev-tags"><span class="badge plain ${x.pick ? 'kullanimda' : 'musait'}">${x.pick ? t('picked') : t('returned')}</span><span class="badge ${x.bad ? 'danger' : 'musait'}">${x.bad ? t('tag_bad') : t('tag_ok')}</span>${x.maint ? `<span class="badge bakimda">${t('to_maint')}</span>` : ''}</div>
      ${x.sub ? `<div class="ev-sub ${x.bad ? 'bad' : ''}">${esc(x.sub)}</div>` : ''}</div>
    <time title="${esc(fmtDateTime(ev.ts))}">${timeAgo(ev.ts)}</time></div>`;
}

// ---------- Bildirimler ----------
const notifSeen = () => lsGet('maks_notif_seen') || '1970';
const notifList = () => S.events.filter((e) => NOTIF_TYPES.includes(e.type)).slice(0, 40);
function updateBell() {
  const n = notifList().filter((e) => e.ts > notifSeen()).length;
  $$('.bell-cnt').forEach((el) => { el.textContent = n > 9 ? '9+' : n; el.classList.toggle('hidden', !n); });
}
function desktopNotify(title, body) {
  try { if ('Notification' in window && Notification.permission === 'granted') new Notification('MAKS Filo', { body: title + (body ? '\n' + body : ''), icon: '/icon-192.png' }); } catch {}
}
function openNotifs(anchor) {
  const old = $('.notif-pop'); if (old) return old.remove();
  const pop = document.createElement('div'); pop.className = 'notif-pop';
  const seen = notifSeen();
  const perm = 'Notification' in window ? Notification.permission : 'denied';
  pop.innerHTML = `<div class="row" style="padding:12px 14px;border-bottom:1px solid var(--line)"><b>${t('notif_title')}</b><span class="spacer"></span><button class="btn ghost sm" data-mark>${t('notif_mark')}</button></div>
    <div class="notif-list">${notifList().map((e) => { const x = evText(e); return `<div class="notif-item ${e.ts > seen ? 'unread' : ''}"><div class="ev-ic sm ${x.appt || x.req || x.rate ? 'appt' : x.bad ? 'bad' : x.pick ? 'pick' : 'ret'}">${icon(x.appt ? 'clock' : x.req ? 'edit' : x.rate ? 'user' : x.bad ? 'alert' : x.pick ? 'check' : 'return')}</div><div style="min-width:0;flex:1"><div class="small"><b>${esc(x.title)}</b></div>${x.sub ? `<div class="muted small">${esc(x.sub)}</div>` : ''}<div class="muted small">${timeAgo(e.ts)}</div></div></div>`; }).join('') || `<p class="muted" style="padding:14px">${t('notif_empty')}</p>`}</div>
    ${perm !== 'denied' ? `<div style="padding:10px 14px;border-top:1px solid var(--line)"><button class="btn sm ${perm === 'granted' ? 'ghost' : ''} block" data-perm ${perm === 'granted' ? 'disabled' : ''}>${icon('bell')} ${perm === 'granted' ? t('notif_on') : t('notif_enable')}</button></div>` : ''}`;
  document.body.appendChild(pop);
  const r = anchor.getBoundingClientRect();
  pop.style.top = r.bottom + 8 + 'px';
  pop.style.left = Math.max(8, Math.min(r.left, innerWidth - pop.offsetWidth - 8)) + 'px';
  pop.querySelector('[data-mark]').onclick = () => { lsSet('maks_notif_seen', new Date().toISOString()); updateBell(); pop.remove(); };
  const pb = pop.querySelector('[data-perm]'); if (pb) pb.onclick = () => Notification.requestPermission().then(() => { pop.remove(); openNotifs(anchor); });
  setTimeout(() => document.addEventListener('click', function h(e) { if (!pop.contains(e.target)) { pop.remove(); document.removeEventListener('click', h); } }));
}

// ---------- İskelet ----------
let docClickBound = false;
function render() {
  applyDir();
  if (!S.user) return renderLogin();
  const bell = (id) => `<button class="icon-btn bell" id="${id}" aria-label="${t('notif_title')}">${icon('bell')}<span class="bell-cnt hidden"></span></button>`;
  root.innerHTML = `<div class="mob-top"><button class="icon-btn" id="burger">${icon('menu')}</button><img src="/logo.jpg" alt=""><b>MAKS Filo</b><span class="spacer"></span>${bell('bellM')}</div>
  <div class="shell"><aside id="side">
    <div class="brand"><img src="/logo.jpg" alt=""><div style="flex:1"><b>MAKS Filo</b><small>${t('admin_panel')}</small></div>${bell('bellD')}</div>
    <nav id="nav">${PAGES.map(([k, l, ic]) => `<button data-p="${k}" id="nav-${k}" class="${S.page === k ? 'on' : ''}">${icon(ic)} ${t(l)}<span class="cnt hidden"></span></button>`).join('')}</nav>
    <div class="me"><div id="langBox" style="margin-bottom:12px;display:flex;gap:6px">${langSelect('sideLang')}${themeSelect('sideTheme')}</div>
      <div class="row">${icon('shield')}<div><b style="color:#fff">${esc(S.user.name)}</b><div style="opacity:.7">@${esc(S.user.username)}</div></div></div>
      <div class="row" style="margin-top:10px"><button class="btn sm ghost side-btn" id="tourBtn">${icon('bot')} ${t('tour')}</button><button class="btn sm ghost side-btn" id="logout">${icon('logout')} ${t('logout')}</button></div></div>
  </aside><div class="content" id="content"></div></div>
  <button class="assistant-fab" id="aiFab" title="${t('ai_title')}" aria-label="${t('ai_title')}" style="bottom:22px"><svg viewBox="0 0 24 24">${ICONS.spark}</svg></button>`;
  $('#nav').onclick = (e) => { const b = e.target.closest('button'); if (!b) return; go(b.dataset.p); $('#side').classList.remove('open'); };
  $('#burger').onclick = (e) => { e.stopPropagation(); $('#side').classList.toggle('open'); };
  if (!docClickBound) { docClickBound = true; document.addEventListener('click', (e) => { const s = $('#side'); if (s && s.classList.contains('open') && !s.contains(e.target)) s.classList.remove('open'); }); }
  $('#logout').onclick = async () => { try { await api.post('/api/logout'); } catch {} api.setToken(null); closeStream(); S.user = null; render(); };
  $('#tourBtn').onclick = adminTour;
  $('#aiFab').onclick = () => openAIChat((q) => api.post('/api/admin/ai/ask', { question: q, lang: window.APP_LANG }), true);
  $('#sideLang').onchange = (e) => { setLang(e.target.value); render(); };
  $('#sideTheme').onchange = (e) => setTheme(e.target.value);
  ['bellM', 'bellD'].forEach((id) => { $('#' + id).onclick = (e) => { e.stopPropagation(); openNotifs(e.currentTarget); }; });
  renderPage(); updateLive(); updateNavCounts(); updateBell();
}
function go(p) { S.page = p; if (p === 'media') S.unseenMedia = 0; $$('#nav button').forEach((b) => b.classList.toggle('on', b.dataset.p === p)); renderPage(); updateNavCounts(); window.scrollTo(0, 0); }
function alertsList() {
  const out = S.sos.filter((x) => x.status === 'open').map((x) => ({ v: { id: null, plate: x.plate || 'SOS' }, kind: 'a_sos', sev: 9, text: `${x.userName} · ${fmtDateTime(x.ts)}`, sos: x }));
  for (const v of S.vehicles) {
    if (v.inspectionDays !== null && v.inspectionDays <= 30) out.push({ v, kind: 'a_insp', days: v.inspectionDays, sev: v.inspectionDays < 0 ? 2 : 1, text: fmtDate(v.inspectionDate) });
    if (v.insuranceDays !== null && v.insuranceDays <= 30) out.push({ v, kind: 'a_ins', days: v.insuranceDays, sev: v.insuranceDays < 0 ? 2 : 1, text: fmtDate(v.insuranceDate) });
    if (v.mtv && v.mtv.status !== 'ok') out.push({ v, kind: 'a_mtv', days: v.mtv.days, sev: v.mtv.status === 'overdue' ? 2 : 1, text: fmtMoney(v.mtv.amount / 2) });
    for (const i of v.issues || []) out.push({ v, kind: 'a_issue', sev: 3, text: i.items.map(ck).join(', '), issue: i });
  }
  return out.sort((a, b) => b.sev - a.sev || (a.days ?? 0) - (b.days ?? 0));
}
function updateNavCounts() {
  const set = (k, n) => { const el = $(`#nav-${k} .cnt`); if (el) { el.textContent = n; el.classList.toggle('hidden', !n); } };
  set('dash', alertsList().length); set('media', S.unseenMedia); set('usage', S.vehicles.filter((v) => v.status === 'kullanimda').length);
  set('fleet', S.vehicles.reduce((n, v) => n + (v.issues?.length || 0), 0)); set('appts', S.appointments.filter((r) => r.status === 'pending').length);
  set('approvals', S.vehicleRequests.filter((q) => q.status === 'pending').length + S.staff.filter((u) => u.status?.decision?.status === 'pending').length
    + S.pickupRequests.filter((q) => q.status === 'pending').length + S.pwRequests.filter((q) => q.status === 'pending').length);
}
function head(title, extra = '') { return `<div class="page-head"><h1>${title}</h1><span class="live"><i></i> ${t('live')}</span><span class="spacer"></span>${extra}</div>`; }
function renderPage() {
  const fn = { dash: pageDash, map: pageMap, fleet: pageFleet, approvals: pageApprovals, appts: pageAppts, usage: pageUsage, media: pageMedia, handovers: pageHandovers, staff: pageStaff }[S.page];
  if (S.page !== 'map' && map) { map.remove(); map = null; markers = {}; }
  fn(); updateLive(); updateNavCounts();
}

// ---------- Genel bakış ----------
function pageDash() {
  const V = S.vehicles;
  const c = (s) => V.filter((v) => v.status === s).length;
  const issues = V.reduce((n, v) => n + (v.issues?.length || 0), 0);
  const pend = S.appointments.filter((r) => r.status === 'pending').length;
  const alerts = alertsList();
  const feed = S.events.filter((e) => FEED_TYPES.includes(e.type)).slice(0, 60);
  const stat = (color, label, val, warn, page) => `<button class="stat" ${page ? `data-go="${page}"` : ''}><span class="bar" style="background:${color}"></span><small>${label}</small><b style="${warn && val ? 'color:var(--red)' : ''}">${val}</b></button>`;
  $('#content').innerHTML = head(t('nav_dash'), `<span class="muted small">${new Date().toLocaleDateString(LOC(), { dateStyle: 'full' })}</span>`) + `
    <div class="stats" id="stats">
      ${stat('var(--green-900)', t('total'), V.length, false, 'fleet')}${stat('var(--blue)', t('in_use'), c('kullanimda'), false, 'usage')}${stat('var(--green-600)', t('available'), c('musait'), false, 'fleet')}
      ${stat('var(--amber)', t('maintenance'), c('bakimda'), false, 'fleet')}${stat('var(--red)', t('open_issues'), issues, true, 'fleet')}${stat('var(--gold)', t('pending_appts'), pend, false, 'appts')}
    </div>
    <div class="two">
      <div class="card" id="feedCard"><h3>${t('feed_title')}</h3>
        <div class="feed" id="feed">${feed.length ? feed.map(feedHTML).join('') : `<p class="muted" id="feedEmpty">${t('feed_empty')}</p>`}</div></div>
      <div>
        <div class="card" id="alertCard"><h3>${icon('alert')} ${t('alerts')}</h3>
          ${alerts.length ? alerts.slice(0, 12).map((a) => `<div class="alert-row clickable" data-v="${a.v.id}">${plateHTML(a.v.plate, 'sm')}<div style="flex:1;min-width:0"><b class="small">${t(a.kind)}</b><div class="muted small" style="overflow:hidden;text-overflow:ellipsis">${esc(a.text)}</div></div>
            ${a.kind === 'a_sos' ? `<span class="badge danger">SOS</span>` : a.kind === 'a_issue' ? `<span class="badge danger">${t('tag_bad')}</span>` : a.kind === 'a_mtv' ? `<span class="badge ${a.sev === 2 ? 'danger' : 'warn'}">${a.sev === 2 ? t('mtv_overdue', { n: -a.days }) : t('mtv_due', { n: a.days })}</span>` : inspectionBadge(a.days)}</div>`).join('') : `<p class="muted">${t('no_alerts')}</p>`}</div>
        <div class="card"><h3>${icon('users')} ${t('now_driving')}</h3>
          ${V.filter((v) => v.driver).map((v) => `<div class="alert-row">${plateHTML(v.plate, 'sm')}<div style="flex:1"><b>${esc(v.driver.name)}</b><div class="muted small">${esc(v.driver.phone)}</div></div><a class="btn sm ghost" href="tel:${esc(v.driver.phone)}">${icon('phone')}</a></div>`).join('') || `<p class="muted">${t('none_driving')}</p>`}</div>
      </div>
    </div>`;
  $$('[data-go]').forEach((b) => (b.onclick = () => go(b.dataset.go)));
  $$('#alertCard [data-v]').forEach((r) => (r.onclick = () => { if (r.dataset.v && r.dataset.v !== 'null') openVehicle(r.dataset.v); else { const x = S.sos.find((y) => y.status === 'open'); if (x) sosAlarm(x); } }));
}

// ---------- Harita ----------
let map = null, markers = {}, trackLine = null, routeLayers = {};
const carIcon = (v) => L.divIcon({ className: '', html: `<div class="car-marker ${v.status}">${icon('car')}</div><div class="car-label">${esc(v.plate)}</div>`, iconSize: [38, 38], iconAnchor: [19, 19] });
function pageMap() {
  $('#content').innerHTML = head(t('nav_map'), `<span class="muted small">${t('map_note')}</span>${simBtnHTML()}`) + `<div class="map-wrap"><div id="map"></div><div class="card map-list" id="mapList"></div></div>`;
  if (!window.L) { $('#map').innerHTML = `<p style="padding:20px">${t('map_fail')}</p>`; return; }
  map = L.map('map').setView([39.2, 32.8], 6); routeLayers = {};
  L.tileLayer('https://{s}.tile.openstreetmap.org/{z}/{x}/{y}.png', { maxZoom: 19, attribution: '&copy; OpenStreetMap' }).addTo(map);
  markers = {}; syncMarkers(true); drawMapList(); bindSim();
}
const simBtnHTML = () => `<button class="btn ${S.simOn ? 'danger' : 'gold'} sm" id="simBtn" title="${t('sim_info')}">${S.simOn ? '⏹ ' + t('sim_stop') : '🛰 ' + t('sim_start')}</button>`;
function bindSim() {
  const b = $('#simBtn'); if (!b) return;
  b.onclick = async () => {
    try {
      const r = await api.post('/api/admin/sim', { on: !S.simOn }); S.simOn = r.on;
      if (r.on && !r.inUse) toast(t('sim_none'), 'warn'); else if (r.on) toast(t('sim_on'));
      b.outerHTML = simBtnHTML(); bindSim();
      if (r.on) { const v = S.vehicles.find((x) => x.status === 'kullanimda'); if (v) setTimeout(() => focusVehicle(v.id), 2500); }
    } catch (er) { toast(er.message, 'err'); }
  };
}
function popupHTML(v) {
  const loc = v.lastLocation;
  return `<div style="min-width:210px">${plateHTML(v.plate, 'sm')} ${statusBadge(v.status)}<div style="margin-top:6px"><b>${esc(v.brand)} ${esc(v.model)}</b> · ${t(v.transmission)}</div>
    ${v.driver ? `<div style="margin-top:6px">${icon('user')} <b>${esc(v.driver.name)}</b><br><a href="tel:${esc(v.driver.phone)}">${esc(v.driver.phone)}</a><br><a href="mailto:${esc(v.driver.email)}">${esc(v.driver.email)}</a></div>` : ''}
    ${loc ? `<div class="muted small" style="margin-top:6px">${t('last_seen', { t: timeAgo(loc.ts) })}${loc.speed != null ? ` · ${loc.speed} ${t('speed')}` : ''}${v.gpsKm != null ? ` · ${t('gps_km_l')}: ${v.gpsKm} km` : ''}</div>` : ''}</div>`;
}
function syncMarkers(fit) {
  if (!map) return;
  const pts = [];
  for (const v of S.vehicles) {
    if (!v.lastLocation) { if (markers[v.id]) { markers[v.id].remove(); delete markers[v.id]; } continue; }
    const ll = [v.lastLocation.lat, v.lastLocation.lng]; pts.push(ll);
    if (markers[v.id]) markers[v.id].setLatLng(ll).setIcon(carIcon(v)).setPopupContent(popupHTML(v));
    else markers[v.id] = L.marker(ll, { icon: carIcon(v) }).addTo(map).bindPopup(popupHTML(v));
  }
  for (const id of Object.keys(markers)) if (!S.vehicles.some((v) => v.id === id)) { markers[id].remove(); delete markers[id]; }
  // Personelin planladığı güzergâhlar (kesikli yeşil çizgi)
  for (const v of S.vehicles) {
    const c = v.route?.coords;
    if (c && c.length > 1) {
      if (routeLayers[v.id]) routeLayers[v.id].setLatLngs(c);
      else routeLayers[v.id] = L.polyline(c, { color: '#1f5b3a', weight: 5, opacity: .75, dashArray: '10 8' }).addTo(map).bindTooltip(`${v.plate} · ${t('planned_route')}: ${v.route.destName || ''}`);
    } else if (routeLayers[v.id]) { routeLayers[v.id].remove(); delete routeLayers[v.id]; }
  }
  if (fit && pts.length) map.fitBounds(pts, { padding: [50, 50], maxZoom: 13 });
}
function drawMapList() {
  const el = $('#mapList'); if (!el) return;
  const sorted = [...S.vehicles].sort((a, b) => (a.status === 'kullanimda' ? -1 : 1) - (b.status === 'kullanimda' ? -1 : 1));
  el.innerHTML = `<h3>${t('vehicles')}</h3>` + sorted.map((v) => `<div class="map-item" data-id="${v.id}">${plateHTML(v.plate, 'sm')}<div style="flex:1;min-width:0"><div class="small"><b>${v.driver ? esc(v.driver.name) : statusLabel[v.status]}</b></div><div class="muted small">${v.lastLocation ? timeAgo(v.lastLocation.ts) : t('no_location')}</div></div></div>`).join('');
  $$('.map-item', el).forEach((it) => (it.onclick = () => focusVehicle(it.dataset.id)));
}
function focusVehicle(id) {
  const v = S.vehicles.find((x) => x.id === id);
  if (!v || !map) return;
  if (trackLine) { trackLine.remove(); trackLine = null; }
  if (v.track && v.track.length > 1) { trackLine = L.polyline(v.track.map((p) => [p[0], p[1]]), { color: '#d4a52a', weight: 5, opacity: .9 }).addTo(map); trackLine._vid = v.id; }
  if (v.lastLocation) { map.setView([v.lastLocation.lat, v.lastLocation.lng], 13); markers[id]?.openPopup(); } else toast(t('no_loc_v'), 'warn');
}
function onLocation(loc) {
  const v = S.vehicles.find((x) => x.id === loc.vehicleId); if (!v) return;
  v.lastLocation = { lat: loc.lat, lng: loc.lng, speed: loc.speed, ts: loc.ts };
  if (loc.gpsKm != null) v.gpsKm = loc.gpsKm;
  v.track = v.track || []; v.track.push([loc.lat, loc.lng, Date.now()]);
  if (map) { syncMarkers(); drawMapList(); if (trackLine && trackLine._vid === v.id) trackLine.addLatLng([loc.lat, loc.lng]); }
}
function showOnMap(id) { closeDrawer(); go('map'); setTimeout(() => focusVehicle(id), 300); }

// ---------- Filo: kartlar ----------
function pageFleet() {
  $('#content').innerHTML = head(t('fleet_title'), `<button class="btn gold" id="addV">${icon('plus')} ${t('add_vehicle')}</button>`) + `
    <div class="filters"><input class="input" id="fq" placeholder="${t('search_fleet')}" value="${esc(S.fleetFilter.q)}">
      <select class="input" id="fs"><option value="">${t('all_status')}</option>${['musait', 'kullanimda', 'bakimda'].map((s) => `<option value="${s}" ${S.fleetFilter.s === s ? 'selected' : ''}>${statusLabel[s]}</option>`).join('')}</select></div>
    <div class="vcards" id="vcards"></div>`;
  const draw = () => {
    const q = S.fleetFilter.q.toLowerCase().replace(/\s/g, ''), s = S.fleetFilter.s;
    const list = S.vehicles.filter((v) => (!s || v.status === s) && `${v.plate}${v.brand}${v.model}`.toLowerCase().replace(/\s/g, '').includes(q));
    $('#vcards').innerHTML = list.map((v) => `<button class="vcard st-${v.status}" data-id="${v.id}">
      ${v.issues?.length ? `<span class="vc-issue" title="${esc(v.issues.map((i) => i.items.map(ck).join(', ')).join(' · '))}">${icon('alert')} ${t('issue_count', { n: v.issues.length })}</span>` : ''}
      <div class="vc-top">${plateHTML(v.plate)}</div>
      <div class="vc-model">${esc(v.brand)} ${esc(v.model)}</div>
      <div class="vc-tags">${statusBadge(v.status)}<span class="badge plain gear">${icon('gauge')} ${t(v.transmission)}</span></div></button>`).join('') || `<p class="muted">${t('no_records')}</p>`;
  };
  draw();
  $('#fq').oninput = (e) => { S.fleetFilter.q = e.target.value; draw(); };
  $('#fs').onchange = (e) => { S.fleetFilter.s = e.target.value; draw(); };
  $('#addV').onclick = () => vehicleForm();
  $('#vcards').onclick = (e) => { const c = e.target.closest('.vcard'); if (c) openVehicle(c.dataset.id); };
}

// Araç detay paneli (sağdan açılan küçük panel)
let drawerId = null;
function closeDrawer() { $('.drawer-bg')?.remove(); drawerId = null; }
function refreshDrawer() { if (drawerId) openVehicle(drawerId, true); }
/** Yönetici: kullanımdaki aracı her durumda iptal eder */
async function releaseVehicle(id, after) {
  const v = S.vehicles.find((x) => x.id === id) || {};
  if (!confirm(t('release_q', { plate: v.plate || '', name: v.driver?.name || '-' }))) return;
  const note = prompt(t('release_note'), '');
  if (note === null) return;
  try { await api.post(`/api/admin/vehicles/${id}/release`, { note }); toast(t('released_ok')); await loadAll(); renderPage(); if (after) after(); }
  catch (er) { toast(er.message, 'err'); }
}
async function openVehicle(id, keep = false) {
  let v;
  try { v = await api.get('/api/admin/vehicles/' + id); } catch (er) { return toast(er.message, 'err'); }
  let bg = $('.drawer-bg');
  const scroll = bg ? $('.drawer', bg).scrollTop : 0;
  if (!bg) {
    if (keep) return;
    bg = document.createElement('div'); bg.className = 'drawer-bg';
    bg.innerHTML = '<div class="drawer" role="dialog" aria-modal="true"></div>';
    bg.addEventListener('click', (e) => { if (e.target === bg) closeDrawer(); });
    document.body.appendChild(bg);
    document.addEventListener('keydown', function k(e) { if (e.key === 'Escape') { closeDrawer(); document.removeEventListener('keydown', k); } });
  }
  drawerId = id;
  const d = $('.drawer', bg);
  const kv = (label, val) => `<div><small>${label}</small><b>${val}</b></div>`;
  const mtv = v.mtv;
  const instRow = (i) => `<div class="inst-row"><div style="flex:1"><b class="small">${t('inst', { year: i.year, no: i.no, month: t(i.no === 1 ? 'jan' : 'jul') })}</b><div class="muted small">${t('due_date')}: ${fmtDate(i.due)}${i.paid ? ' · ' + t('paid') + ' ' + fmtDate(i.paidAt) : ''}</div></div>
    ${i.paid ? `<span class="badge musait">${t('paid')}</span>` : !i.started ? `<span class="badge plain muted">${t('not_started')}</span>` : i.days < 0 ? `<span class="badge danger">${t('mtv_overdue', { n: -i.days })}</span>` : `<span class="badge warn">${t('mtv_due', { n: i.days })}</span>`}
    <button class="btn sm ${i.paid ? 'ghost' : ''}" data-mtv="${i.period}" data-paid="${i.paid ? 0 : 1}">${i.paid ? t('mark_unpaid') : t('mark_paid')}</button></div>`;
  d.innerHTML = `
    <div class="dr-head"><div>${plateHTML(v.plate, true)}<h2>${esc(v.brand)} ${esc(v.model)}</h2><div class="row wrap" style="gap:6px">${statusBadge(v.status)}<span class="badge plain gear">${t(v.transmission)}</span>${v.issues.length ? `<span class="badge danger">${t('issue_count', { n: v.issues.length })}</span>` : ''}</div></div>
      <button class="icon-btn" data-x>${icon('x')}</button></div>
    ${v.issues.length ? `<section class="dr-sec issue-sec"><h4>${icon('alert')} ${t('reported_issues')}</h4>${v.issues.map((i) => `<div class="issue">
      <div class="row"><b>${esc(i.items.map(ck).join(', '))}</b><span class="spacer"></span><button class="btn sm" data-resolve="${i.id}">${icon('check')} ${t('resolve')}</button></div>
      ${i.notes ? `<div class="issue-note">“${esc(i.notes)}”</div>` : ''}<div class="muted small">${esc(i.userName)} ${t(i.kind === 'pickup' ? 'kind_pickup' : 'kind_return')} · ${fmtDateTime(i.ts)}</div></div>`).join('')}</section>` : ''}
    <section class="dr-sec"><h4>${t('current_driver')}</h4>${v.driver ? `<div class="row"><div class="avatar-lg sm">${esc(initials(v.driver.name))}</div><div style="flex:1"><b>${esc(v.driver.name)}</b> <span class="muted small">${esc(v.driver.department || '')}</span>
      <div class="small muted">${t('tc')}: ${esc(v.driver.tc || '-')} · ${t('since')}: ${fmtDateTime(v.assignment?.startedAt)} (${fmtKm(v.assignment?.startKm)}) · <b>${t('gps_km_l')}: ${v.gpsKm ?? 0} km</b></div></div></div>
      <div class="contact"><a href="tel:${esc(v.driver.phone)}">${icon('phone')} ${esc(v.driver.phone)}</a><a href="mailto:${esc(v.driver.email)}">${icon('mail')} ${esc(v.driver.email)}</a></div>
      <button class="btn danger sm" style="margin-top:10px" data-release="${v.id}">${icon('x')} ${t('release_vehicle')}</button>` : `<p class="muted small" style="margin:0">${t('no_driver')}</p>`}</section>
    <section class="dr-sec"><h4>${t('general')}</h4><div class="kv2">${kv(t('km'), fmtKm(v.km))}${kv(t('fuel_level'), '%' + (v.fuelLevel ?? '—'))}${kv(t('year'), esc(v.year || '—'))}${kv(t('fuel_type'), esc(t(v.fuelType || '—')))}${kv(t('transmission'), t(v.transmission))}${kv(t('status'), statusLabel[v.status])}</div>${v.notes ? `<p class="small"><b>${t('notes')}:</b> ${esc(v.notes)}</p>` : ''}</section>
    <section class="dr-sec"><h4>${t('documents')}</h4><div class="kv2">
      <div><small>${t('inspection')}</small><b>${fmtDate(v.inspectionDate)}</b><div>${inspectionBadge(v.inspectionDays)}</div></div>
      <div><small>${t('insurance')}</small><b>${fmtDate(v.insuranceDate)}</b><div>${inspectionBadge(v.insuranceDays)}</div></div></div></section>
    <section class="dr-sec"><h4>${t('mtv_title')}</h4>
      <div class="row" style="margin-bottom:8px"><span class="small">${t('mtv_annual')}</span><span class="spacer"></span><input class="input" id="mtvAmt" type="number" min="0" value="${mtv.amount}" style="width:130px;min-height:36px;padding:6px 10px"><button class="btn sm ghost" id="mtvSave">${t('save')}</button></div>
      <div class="muted small" style="margin-bottom:6px">${mtv.status === 'ok' ? `<span class="badge musait">${t('mtv_ok')}</span>` : ''}</div>
      ${mtv.installments.map(instRow).join('')}</section>
    <section class="dr-sec"><h4>${t('last_location')}</h4>${v.lastLocation ? `<div class="row"><span class="small">${v.lastLocation.lat.toFixed(5)}, ${v.lastLocation.lng.toFixed(5)} · ${timeAgo(v.lastLocation.ts)}</span><span class="spacer"></span><button class="btn sm ghost" data-map>${icon('pin')} ${t('show_map')}</button></div>` : `<p class="muted small" style="margin:0">${t('no_location')}</p>`}</section>
    ${v.appointments.length ? `<section class="dr-sec"><h4>${t('upcoming_appts')}</h4>${v.appointments.map((r) => `<div class="hist-row"><b class="small">${fmtDate(r.date)} ${r.start}-${r.end}</b><span class="small">${esc(r.userName)}</span><span class="muted small">${t('job_' + r.jobType)}</span></div>`).join('')}</section>` : ''}
    <section class="dr-sec"><h4>${t('history')}</h4>${v.history.length ? v.history.map((h) => `<div class="hist-row clickable" data-h="${h.id}"><span class="badge plain ${h.kind === 'pickup' ? 'kullanimda' : 'musait'}">${h.kind === 'pickup' ? t('picked') : t('returned')}</span><span class="small" style="flex:1"><b>${esc(h.userName)}</b> · ${fmtDateTime(h.completedAt)}</span>${h.issues.length ? `<span class="badge danger">${t('n_issues', { n: h.issues.length })}</span>` : `<span class="badge musait">${t('tag_ok')}</span>`}</div>`).join('') : `<p class="muted small" style="margin:0">${t('no_history')}</p>`}
      ${v.archivedCount ? `<div class="muted small" style="margin-top:8px">🗄 ${t('archived_n', { n: v.archivedCount })}</div>` : ''}
      ${v.allIssues.filter((i) => i.resolved).map((i) => `<div class="muted small" style="margin-top:6px">✔ ${esc(i.items.map(ck).join(', '))} — ${t('resolved_by', { name: esc(i.resolvedBy || '') })} · ${fmtDate(i.resolvedAt)}</div>`).join('')}</section>
    <div class="row" style="padding:4px 0 10px"><button class="btn ghost" data-del ${v.status === 'kullanimda' ? 'disabled' : ''}>${icon('trash')} ${t('del')}</button><span class="spacer"></span><button class="btn" data-edit>${icon('edit')} ${t('edit')}</button></div>`;
  d.scrollTop = scroll;

  d.querySelector('[data-x]').onclick = closeDrawer;
  d.querySelector('[data-edit]').onclick = () => vehicleForm(S.vehicles.find((x) => x.id === v.id) || v);
  d.querySelector('[data-del]').onclick = async () => {
    if (!confirm(t('delete_confirm', { plate: v.plate }))) return;
    try { await api.del('/api/admin/vehicles/' + v.id); S.vehicles = S.vehicles.filter((x) => x.id !== v.id); closeDrawer(); renderPage(); toast(t('deleted')); } catch (er) { toast(er.message, 'err'); }
  };
  const mapBtn = d.querySelector('[data-map]'); if (mapBtn) mapBtn.onclick = () => showOnMap(v.id);
  $$('[data-release]', d).forEach((b) => (b.onclick = () => releaseVehicle(b.dataset.release, () => openVehicle(b.dataset.release, true))));
  $$('[data-resolve]', d).forEach((b) => (b.onclick = async () => {
    try { upsertVehicle(await api.post(`/api/admin/vehicles/${v.id}/issues/${b.dataset.resolve}/resolve`)); toast(t('resolved_ok')); openVehicle(v.id); renderPage(); } catch (er) { toast(er.message, 'err'); }
  }));
  $$('[data-mtv]', d).forEach((b) => (b.onclick = async () => {
    try { upsertVehicle(await api.post(`/api/admin/vehicles/${v.id}/mtv`, { period: b.dataset.mtv, paid: b.dataset.paid === '1' })); openVehicle(v.id); renderPage(); } catch (er) { toast(er.message, 'err'); }
  }));
  $('#mtvSave', d).onclick = async () => {
    try { upsertVehicle(await api.post(`/api/admin/vehicles/${v.id}/mtv`, { amount: Number($('#mtvAmt', d).value) })); toast(t('mtv_saved')); openVehicle(v.id); } catch (er) { toast(er.message, 'err'); }
  };
  $$('[data-h]', d).forEach((r) => (r.onclick = () => openHandover(r.dataset.h)));
}
// QR etiketi (qrcode-generator) ve NFC yazma
let qrLibP = null;
function loadQrLib() {
  if (window.qrcode) return Promise.resolve();
  return qrLibP ||= new Promise((res, rej) => { const s2 = document.createElement('script'); s2.src = 'https://cdnjs.cloudflare.com/ajax/libs/qrcode-generator/1.4.4/qrcode.min.js'; s2.onload = res; s2.onerror = () => { qrLibP = null; rej(new Error('qr')); }; document.head.appendChild(s2); });
}
async function qrSvg(text, cell = 5) { await loadQrLib(); const q = qrcode(0, 'M'); q.addData(text); q.make(); return q.createSvgTag({ cellSize: cell, margin: 2, scalable: true }); }
async function drawQR(el, text) { if (!el) return; try { el.innerHTML = await qrSvg(text); } catch { el.textContent = 'QR'; } }
async function printCard(u) {
  const svg = await qrSvg('MAKS-P:' + u.cardCode, 8).catch(() => '');
  const w = window.open('', '_blank', 'width=460,height=360'); if (!w) return;
  w.document.write(`<!doctype html><html><head><meta charset="utf-8"><title>${esc(u.name)}</title><style>body{font-family:Arial,sans-serif;padding:20px}.c{width:340px;height:214px;border-radius:14px;background:linear-gradient(135deg,#0f3622,#1f5b3a);color:#fff;display:flex;gap:14px;align-items:center;padding:16px;box-sizing:border-box}.q{background:#fff;border-radius:10px;padding:6px;width:130px;height:130px}.q svg{width:100%;height:100%}h2{margin:0 0 4px;font-size:20px}.k{font-family:monospace;font-size:18px;letter-spacing:3px;color:#e0b44a;font-weight:bold;margin-top:8px}img{width:44px;background:#fff;border-radius:8px;padding:2px}</style></head>
    <body><div class="c"><div class="q">${svg}</div><div><img src="${location.origin}/logo.jpg"><h2>${esc(u.name)}</h2><div>${esc(u.department || '')}</div><div class="k">${esc(u.cardCode)}</div><div style="font-size:11px;opacity:.8;margin-top:6px">MAKS Filo · Personel kartı</div></div></div><script>setTimeout(()=>print(),400)<\/script></body></html>`);
  w.document.close();
}
async function writeCardNFC(u) {
  if (!('NDEFReader' in window)) return toast(t('nfc_unsupported'), 'warn');
  try { toast(t('nfc_wait')); await new NDEFReader().write({ records: [{ recordType: 'text', data: 'MAKS-P:' + u.cardCode }] }); toast(t('nfc_written')); }
  catch (er) { toast(er.message, 'err'); }
}
function vehicleForm(v) {
  const e = v || {};
  const md = modal(`<h2>${v ? t('edit_vehicle') : t('add_vehicle_t')}</h2><form id="vf"><div id="verr"></div>
    <label class="f"><span>${t('plate')}</span><input class="input" name="plate" value="${esc(e.plate || '')}" placeholder="34 ABC 123" ${v ? 'disabled' : 'required'} style="text-transform:uppercase;font-weight:700"></label>
    <div class="grid2"><label class="f"><span>${t('brand')}</span><input class="input" name="brand" value="${esc(e.brand || '')}" required></label><label class="f"><span>${t('model')}</span><input class="input" name="model" value="${esc(e.model || '')}" required></label></div>
    <div class="grid2"><label class="f"><span>${t('year')}</span><input class="input" name="year" type="number" min="1990" max="2035" value="${esc(e.year || '')}"></label>
      <label class="f"><span>${t('fuel_type')}</span><select class="input" name="fuelType">${['Benzin', 'Dizel', 'LPG', 'Hibrit', 'Elektrik'].map((f) => `<option value="${f}" ${e.fuelType === f ? 'selected' : ''}>${t(f)}</option>`).join('')}</select></label></div>
    <div class="grid2"><label class="f"><span>${t('transmission')}</span><select class="input" name="transmission">${['Manuel', 'Otomatik'].map((x) => `<option value="${x}" ${e.transmission === x ? 'selected' : ''}>${t(x)}</option>`).join('')}</select></label>
      <label class="f"><span>${t('current_km')}</span><input class="input" name="km" type="number" min="0" value="${esc(e.km ?? '')}"></label></div>
    <div class="grid2"><label class="f"><span>${t('status')}</span><select class="input" name="status" ${e.status === 'kullanimda' ? 'disabled' : ''}><option value="musait" ${e.status === 'musait' ? 'selected' : ''}>${statusLabel.musait}</option><option value="bakimda" ${e.status === 'bakimda' ? 'selected' : ''}>${statusLabel.bakimda}</option>${e.status === 'kullanimda' ? `<option selected>${statusLabel.kullanimda}</option>` : ''}</select></label>
      <label class="f"><span>${t('mtv_amount')}</span><input class="input" name="mtvAmount" type="number" min="0" value="${esc(e.mtv?.amount ?? '')}"></label></div>
    <div class="grid2"><label class="f"><span>${t('insp_date')}</span><input class="input" name="inspectionDate" type="date" value="${esc(e.inspectionDate || '')}"></label><label class="f"><span>${t('ins_date')}</span><input class="input" name="insuranceDate" type="date" value="${esc(e.insuranceDate || '')}"></label></div>
    <label class="f"><span>${t('notes')}</span><textarea class="input" name="notes">${esc(e.notes || '')}</textarea></label>
    <div class="row"><span class="spacer"></span><button type="button" class="btn ghost" data-close>${t('cancel')}</button><button class="btn">${v ? t('save') : t('add')}</button></div></form>`);
  $('#vf', md.el).onsubmit = async (ev) => {
    ev.preventDefault();
    const b = Object.fromEntries(new FormData(ev.target));
    try {
      const r = v ? await api.put('/api/admin/vehicles/' + v.id, b) : await api.post('/api/admin/vehicles', b);
      upsertVehicle(r); md.close(); toast(v ? t('updated') : t('added', { plate: r.plate })); renderPage(); refreshDrawer();
    } catch (er) { $('#verr', md.el).innerHTML = `<div class="error-box">${esc(er.message)}</div>`; }
  };
}

// ---------- Randevular ----------
function pageAppts() {
  const tabs = { pending: (r) => r.status === 'pending', approved: (r) => r.status === 'approved', closed: (r) => ['rejected', 'cancelled', 'used', 'no_show', 'expired'].includes(r.status) };
  const list = S.appointments.filter(tabs[S.apptTab]).sort((a, b) => S.apptTab === 'pending'
    ? (a.date + a.start).localeCompare(b.date + b.start)
    : (b.decidedAt || b.createdAt).localeCompare(a.decidedAt || a.createdAt));
  const cnt = (k) => S.appointments.filter(tabs[k]).length;
  $('#content').innerHTML = head(t('appts_title')) + `
    <div class="tabs">${Object.keys(tabs).map((k) => `<button class="${S.apptTab === k ? 'on' : ''}" data-tab="${k}">${t('tab_' + k)} <span class="tcnt">${cnt(k)}</span></button>`).join('')}</div>
    <div class="acards">${list.map(apptCard).join('') || `<p class="muted">${t('empty_appts')}</p>`}</div>`;
  $$('[data-tab]').forEach((b) => (b.onclick = () => { S.apptTab = b.dataset.tab; pageAppts(); }));
  $$('[data-approve]').forEach((b) => (b.onclick = () => approveDialog(S.appointments.find((r) => r.id === b.dataset.approve))));
  $$('[data-reject]').forEach((b) => (b.onclick = () => rejectDialog(S.appointments.find((r) => r.id === b.dataset.reject))));
}
function apptCard(r) {
  const a = r.analysis || {};
  const u = r.user || {};
  return `<div class="acard ${(u.incidents || []).length ? 'busy' : ''}">
    <div class="row"><div class="avatar-lg sm">${esc(initials(r.userName))}</div><div style="flex:1;min-width:0"><b>${esc(r.userName)}</b><div class="muted small">${esc(r.department || '')} · ${esc(u.phone || '')}</div></div>${apptStatusBadge(r.status)}</div>
    <div class="a-when">${icon('clock')} <b>${fmtDate(r.date)}</b> ${esc(r.start)} – ${esc(r.end)}</div>
    <div class="small" style="margin-top:4px"><b>${t('purpose')}:</b> ${esc(r.purpose)}${r.destination ? `<br><b>${t('destination')}:</b> ${esc(r.destination)}` : ''}</div>
    ${recordSummary(u)}
    ${r.status === 'pending' ? `<div class="row" style="margin-top:10px"><button class="btn ghost sm" data-reject="${r.id}">${icon('x')} ${t('reject')}</button><span class="spacer"></span><button class="btn sm" data-approve="${r.id}">${icon('check')} ${t('approve')}</button></div>` : ''}
    ${r.vehicle ? `<div class="a-veh">${plateHTML(r.vehicle.plate, 'sm')} <span class="small">${esc(r.vehicle.brand)} ${esc(r.vehicle.model)} · ${t(r.vehicle.transmission)}</span></div>` : ''}
    ${r.adminNote ? `<div class="small muted" style="margin-top:6px">“${esc(r.adminNote)}”</div>` : ''}
    ${r.decidedAt && r.decidedBy ? `<div class="muted small" style="margin-top:6px">${t('decided_by', { name: esc(r.decidedBy), time: fmtDateTime(r.decidedAt) })}</div>` : ''}
  </div>`;
}
async function approveDialog(r) {
  let vs = [];
  try { vs = await api.get(`/api/admin/appointments/${r.id}/vehicles`); } catch (er) { return toast(er.message, 'err'); }
  const md = modal(`<h2>${t('approve_t')}</h2><p class="muted">${esc(r.userName)} · ${fmtDate(r.date)} ${r.start}–${r.end}</p>${recordSummary(r.user || {}, true)}<div id="aerr"></div>
    ${vs.length ? `<label class="f"><span>${t('choose_vehicle')}</span></label><div class="pick-list">${vs.map((v, i) => `<label class="pick"><input type="radio" name="veh" value="${v.id}" ${i === 0 ? 'checked' : ''}>${plateHTML(v.plate, 'sm')}<span style="flex:1">${esc(v.brand)} ${esc(v.model)}</span><span class="badge plain gear">${t(v.transmission)}</span>${statusBadge(v.status)}</label>`).join('')}</div>` : `<div class="error-box">${t('no_vehicle_free')}</div>`}
    <label class="f" style="margin-top:12px"><span>${t('note_opt')}</span><input class="input" id="anote"></label>
    <div class="row"><span class="spacer"></span><button class="btn ghost" data-close>${t('cancel')}</button><button class="btn" id="aok" ${vs.length ? '' : 'disabled'}>${t('approve')}</button></div>`);
  $('#aok', md.el).onclick = async () => {
    const vehicleId = md.el.querySelector('input[name=veh]:checked')?.value;
    try { await api.post(`/api/admin/appointments/${r.id}/approve`, { vehicleId, note: $('#anote', md.el).value }); md.close(); toast(t('st_approved')); await loadAll(); renderPage(); }
    catch (er) { $('#aerr', md.el).innerHTML = `<div class="error-box">${esc(er.message)}</div>`; }
  };
}
// Personelin sicil özeti (kaza, ceza vb.) + puan + uyarı – onay verirken görülür
function recordSummary(u, full = false) {
  const inc = u.incidents || []; const st = u.status || {};
  const head2 = `<div class="rec-sum ${inc.length ? 'has' : ''}">${icon(inc.length ? 'alert' : 'shield')}<div style="flex:1"><b>${inc.length ? t('inc_count', { n: inc.length }) : t('clean_record')}</b>
    <span class="muted small"> · ${t('rating')}: ${st.rating?.avg ?? '—'} · ${t('warnings')}: ${st.warnings || 0}/3</span>`;
  const list = inc.slice().reverse().slice(0, full ? 10 : 2).map((k) => `<div class="small">• <b>${t('inc_' + k.type)}</b> (${fmtDate(k.date)}): ${esc(k.description)}</div>`).join('');
  return head2 + list + `</div></div>`;
}
function rejectDialog(r) {
  const md = modal(`<h2>${t('reject_t')}</h2><p class="muted">${esc(r.userName)} · ${fmtDate(r.date)} ${r.start}–${r.end}</p>
    <label class="f"><span>${t('reject_reason')}</span><textarea class="input" id="rnote"></textarea></label>
    <div class="row"><span class="spacer"></span><button class="btn ghost" data-close>${t('cancel')}</button><button class="btn danger" id="rok">${t('reject')}</button></div>`);
  $('#rok', md.el).onclick = async () => {
    try { await api.post(`/api/admin/appointments/${r.id}/reject`, { note: $('#rnote', md.el).value }); md.close(); toast(t('st_rejected')); await loadAll(); renderPage(); } catch (er) { toast(er.message, 'err'); }
  };
}

// ---------- Kim hangi araçta ----------
function pageUsage() {
  const inUse = S.vehicles.filter((v) => v.status === 'kullanimda' && v.driver);
  const free = S.vehicles.filter((v) => v.status !== 'kullanimda');
  $('#content').innerHTML = head(t('usage_title')) +
    (inUse.length ? inUse.map((v) => `<div class="card use-card"><div class="avatar-lg">${esc(initials(v.driver.name))}</div>
      <div><div class="row wrap"><b style="font-size:17px">${esc(v.driver.name)}</b><span class="muted small">${esc(v.driver.department || '')} · ${t('tc')}: ${esc(v.driver.tc || '')}</span></div>
        <div class="row wrap small" style="margin-top:4px">${plateHTML(v.plate, 'sm')} <span>${esc(v.brand)} ${esc(v.model)} · ${t(v.transmission)}</span> · <span class="muted">${v.assignment ? t('delivered') + ': ' + fmtDateTime(v.assignment.startedAt) + ' · ' + fmtKm(v.assignment.startKm) : ''}</span> · <b>${t('gps_km_l')}: ${v.gpsKm ?? 0} km</b></div>
        <div class="contact"><a href="tel:${esc(v.driver.phone)}">${icon('phone')} ${esc(v.driver.phone)}</a><a href="mailto:${esc(v.driver.email)}">${icon('mail')} ${esc(v.driver.email)}</a>
          <a href="#" data-loc="${v.id}">${icon('pin')} ${v.lastLocation ? t('show_map') + ' · ' + timeAgo(v.lastLocation.ts) : t('no_location')}</a></div></div>
      <div style="display:flex;flex-direction:column;gap:8px;align-items:flex-end">${inspectionBadge(v.inspectionDays)}<button class="btn danger sm" data-release="${v.id}">${icon('x')} ${t('release_vehicle')}</button></div></div>`).join('') : `<div class="card"><p class="muted">${t('none_in_use')}</p></div>`) +
    `<div class="card"><h3>${t('free_vehicles')}</h3><div class="row wrap">${free.map((v) => `<span class="row clickable" data-v="${v.id}" style="gap:6px;margin-right:12px">${plateHTML(v.plate, 'sm')} ${statusBadge(v.status)}</span>`).join('')}</div></div>`;
  $$('[data-loc]').forEach((a) => (a.onclick = (e) => { e.preventDefault(); showOnMap(a.dataset.loc); }));
  $$('[data-release]').forEach((b) => (b.onclick = () => releaseVehicle(b.dataset.release)));
  $$('[data-v]').forEach((a) => (a.onclick = () => openVehicle(a.dataset.v)));
}

// ---------- Medya kartları ----------
const phaseLabel = (p) => (p === 'İade' ? t('phase_return') : t('phase_pickup'));
function pageMedia() {
  $('#content').innerHTML = head(t('media_title'), `<span class="muted small">${t('records', { n: S.media.length })}</span>`) + `
    <div class="filters"><input class="input" id="mq" placeholder="${t('search_media')}" value="${esc(S.mediaFilter.q)}">
      <select class="input" id="mt"><option value="">${t('all')}</option><option value="photo" ${S.mediaFilter.type === 'photo' ? 'selected' : ''}>${t('photos')}</option><option value="video" ${S.mediaFilter.type === 'video' ? 'selected' : ''}>${t('videos')}</option></select></div>
    <div class="media-cards" id="mcards"></div>`;
  $('#mq').oninput = (e) => { S.mediaFilter.q = e.target.value; drawMediaCards(); };
  $('#mt').onchange = (e) => { S.mediaFilter.type = e.target.value; drawMediaCards(); };
  drawMediaCards();
}
function drawMediaCards() {
  const el = $('#mcards'); if (!el) return;
  const q = S.mediaFilter.q.toLowerCase().replace(/\s/g, '');
  const list = S.media.filter((m) => (!S.mediaFilter.type || m.type === S.mediaFilter.type) && `${m.plate}${m.userName}`.toLowerCase().replace(/\s/g, '').includes(q));
  el.innerHTML = list.map((m) => `<div class="mcard" data-id="${m.id}"><div class="th">${m.type === 'video' ? `<video src="${authUrl(m.url)}#t=0.5" preload="metadata" muted playsinline></video>` : `<img src="${authUrl(m.url)}" loading="lazy" alt="">`}
    <span class="tag">${m.type === 'video' ? '🎥 ' + t('video') : '📷 ' + t('photo')} · ${esc(phaseLabel(m.phase))}</span></div>
    <div class="bd"><div class="row">${plateHTML(m.plate, 'sm')}<span class="spacer"></span><span class="muted small">${timeAgo(m.ts)}</span></div>
      <div style="margin-top:8px">${icon('user')} <b>${esc(m.userName)}</b></div>
      <div class="muted small" style="margin-top:4px">${icon('clock')} ${fmtDateTime(m.ts)}</div>
      <div class="muted small">${icon('pin')} ${m.lat != null ? `${m.lat.toFixed(5)}, ${m.lng.toFixed(5)}` : t('no_loc')}</div></div></div>`).join('') || `<p class="muted">${t('media_empty')}</p>`;
  $$('.mcard', el).forEach((c) => (c.onclick = () => openMedia(S.media.find((m) => m.id === c.dataset.id))));
}
function openMedia(m) {
  modal(`<div class="row" style="margin-bottom:12px">${plateHTML(m.plate, 'sm')}<b>${esc(phaseLabel(m.phase))} · ${m.type === 'video' ? t('video') : t('photo')}</b><span class="spacer"></span><button class="icon-btn" data-close>${icon('x')}</button></div>
    ${m.type === 'video' ? `<video src="${authUrl(m.url)}" controls autoplay playsinline style="width:100%;border-radius:12px;background:#000;max-height:65vh"></video>` : `<img src="${authUrl(m.url)}" style="width:100%;border-radius:12px" alt="">`}
    <div style="display:grid;grid-template-columns:repeat(auto-fit,minmax(180px,1fr));gap:10px;margin-top:12px;font-size:14px">
      <div>${icon('user')} <b>${esc(m.userName)}</b><br><a href="tel:${esc(m.userPhone)}">${esc(m.userPhone)}</a></div>
      <div>${icon('clock')} <b>${t('timestamp')}</b><br>${fmtDateTime(m.ts)}</div>
      <div>${icon('pin')} <b>${t('location')}</b><br>${m.lat != null ? `<a target="_blank" rel="noopener" href="https://www.google.com/maps/search/?api=1&query=${m.lat},${m.lng}">${m.lat.toFixed(5)}, ${m.lng.toFixed(5)}</a> (±${m.accuracy ?? '?'} m)` : t('no_loc')}</div>
    </div><div class="row" style="margin-top:14px"><span class="spacer"></span><a class="btn ghost sm" href="${authUrl(m.url)}" download>${t('download')}</a></div>`, { wide: true });
}

// ---------- Teslim kayıtları ----------
async function pageHandovers() {
  const arch = S.hTab === 'archive';
  if (arch && !S.archive) { try { S.archive = await api.get('/api/admin/handovers/archive'); } catch (er) { toast(er.message, 'err'); S.archive = []; } }
  const list = arch ? S.archive : S.handovers;
  $('#content').innerHTML = head(t('h_title')) + `<div class="tabs"><button class="${arch ? '' : 'on'}" data-ht="active">${t('tab_active', { n: S.archiveDays })}</button><button class="${arch ? 'on' : ''}" data-ht="archive">🗄 ${t('tab_archive', { n: S.archivedCount })}</button></div>
    <p class="muted small">${t('archive_info', { n: S.archiveDays })}</p>
    <div class="card tbl-wrap"><table class="t"><thead><tr><th>${t('h_date')}</th><th>${t('h_op')}</th><th>${t('plate')}</th><th>${t('h_staff')}</th><th>${t('km')}</th><th>${t('gps_km_l')}</th><th>${t('h_check')}</th><th>${t('verify_m')}</th><th></th></tr></thead><tbody>
    ${list.map((h) => `<tr class="clickable" data-h="${h.id}"><td>${fmtDateTime(h.completedAt)}</td><td><span class="badge ${h.kind === 'pickup' ? 'kullanimda' : 'musait'}">${h.kind === 'pickup' ? t('picked') : t('returned')}</span></td>
      <td>${plateHTML(h.plate, 'sm')}</td><td><b>${esc(h.userName)}</b><div class="muted small">${esc(h.userPhone || '')}</div></td><td>${fmtKm(h.km)}</td><td>${h.gpsKm != null ? h.gpsKm + ' km' : '—'}</td><td>${h.issues.length ? `<span class="badge danger">${t('n_issues', { n: h.issues.length })}</span>` : `<span class="badge musait">${t('tag_ok')}</span>`}</td><td>${h.verify ? `<span class="badge plain gear">${t('m_' + h.verify.method)}</span>` : h.hasSignature ? '✍️' : '—'}</td>
      <td><button class="btn sm ghost">${t('detail')}</button></td></tr>`).join('') || `<tr><td colspan="9" class="muted">${t('h_empty')}</td></tr>`}</tbody></table></div>`;
  $$('[data-h]').forEach((b) => (b.onclick = () => openHandover(b.dataset.h)));
  $$('[data-ht]').forEach((b) => (b.onclick = () => { S.hTab = b.dataset.ht; if (S.hTab === 'archive') S.archive = null; pageHandovers(); }));
}
async function openHandover(id) {
  let h;
  try { h = await api.get('/api/admin/handovers/' + id); } catch (er) { return toast(er.message, 'err'); }
  const u = h.user || {}; const v = h.vehicle || {};
  const kv = (l, val) => `<div><small>${l}</small><b>${val}</b></div>`;
  const md = modal(`<div class="row" style="margin-bottom:6px">${plateHTML(h.plate, 'sm')}<h2 style="margin:0">${h.kind === 'pickup' ? t('rec_pickup') : t('rec_return')}</h2>${h.issues.length ? `<span class="badge danger">${t('tag_bad')}</span>` : `<span class="badge musait">${t('tag_ok')}</span>`}<span class="spacer"></span><button class="icon-btn" data-close>${icon('x')}</button></div>
    <p class="muted small">${t('started')}: ${fmtDateTime(h.startedAt)} · ${t('completed')}: ${fmtDateTime(h.completedAt)}</p>
    <div class="rec-grid">
      <section class="rec-box"><h4>${icon('user')} ${t('staff_info')}</h4>
        <div class="row" style="margin-bottom:10px"><div class="avatar-lg sm">${esc(initials(u.name))}</div><div><b>${esc(u.name)}</b><div class="muted small">${esc(u.department || '')}</div></div></div>
        <div class="kv2">${kv(t('tc'), esc(u.tc || '—'))}${kv(t('phone'), `<a href="tel:${esc(u.phone)}">${esc(u.phone || '—')}</a>`)}${kv(t('email'), `<a href="mailto:${esc(u.email)}">${esc(u.email || '—')}</a>`)}${kv(t('department'), esc(u.department || '—'))}
          ${kv(t('account_created'), fmtDate(u.createdAt))}${kv(t('last_login'), u.lastLogin ? fmtDateTime(u.lastLogin) : '—')}${kv(t('account_status'), u.active ? t('active') : t('passive'))}${kv(t('current_vehicle'), esc(u.currentVehicle || '—'))}
          ${kv(t('total_pickups'), u.stats?.pickups ?? 0)}${kv(t('total_returns'), u.stats?.returns ?? 0)}${kv(t('total_km'), fmtKm(u.stats?.totalKm))}${kv(t('issues_reported'), u.stats?.issuesReported ?? 0)}</div></section>
      <section class="rec-box"><h4>${icon('car')} ${t('vehicle_info')}</h4>
        <div class="kv2">${kv(t('vehicle'), esc((v.brand || '') + ' ' + (v.model || '')))}${kv(t('transmission'), t(v.transmission || ''))}${kv(t('km'), fmtKm(h.km))}${kv(t('fuel'), '%' + h.fuel)}
          ${h.gpsKm != null ? kv(t('gps_km_l'), h.gpsKm + ' km') : ''}${kv(t('verify_m'), h.verify ? `✅ ${t('m_' + h.verify.method)}` : '—')}
          ${kv(t('inspection'), fmtDate(v.inspectionDate))}${kv(t('insurance'), fmtDate(v.insuranceDate))}${kv(t('location'), h.endLoc ? `${h.endLoc.lat.toFixed(4)}, ${h.endLoc.lng.toFixed(4)}` : '—')}${kv(t('status'), statusLabel[v.status] || '—')}</div></section>
    </div>
    ${h.rating ? `<div class="alert-strip" style="margin-top:14px;background:var(--gold-100);border-color:var(--gold)">${stars(h.rating.score)}<div><b>${t('rating_given')}</b>: ${h.rating.score}/5 · ${t('rated_by', { name: esc(h.rating.fromName) })}${h.rating.comment ? `<br>“${esc(h.rating.comment)}”` : ''}</div></div>` : ''}
    <h3 style="margin-top:16px">${t('checklist')}</h3><div class="chk-list">${Object.entries(h.checklist || {}).map(([k, ok]) => `<div class="${ok ? '' : 'bad-item'}">${ok ? '✅' : '❌'} ${esc(ck(k))}</div>`).join('')}</div>
    ${h.notes ? `<h3 style="margin-top:16px">${t('notes')}</h3><p class="issue-note">${esc(h.notes)}</p>` : ''}
    <h3 style="margin-top:16px">${t('h_media')} (${h.media.length})</h3><div class="media-cards" style="grid-template-columns:repeat(auto-fill,minmax(140px,1fr))">${h.media.map((m) => `<div class="mcard" data-mid="${m.id}"><div class="th">${m.type === 'video' ? `<video src="${authUrl(m.url)}#t=0.5" muted preload="metadata"></video>` : `<img src="${authUrl(m.url)}" alt="">`}</div><div class="bd small">${new Date(m.ts).toLocaleTimeString(LOC())}</div></div>`).join('')}</div>
    ${h.signature ? `<h3 style="margin-top:16px">${t('signature')}</h3><img class="sig-img" src="${h.signature}" alt="${t('signature')}">` : ''}`, { wide: true });
  $$('[data-mid]', md.el).forEach((c) => (c.onclick = () => openMedia(h.media.find((m) => m.id === c.dataset.mid))));
}

// ---------- Personel ----------
function pageStaff() {
  $('#content').innerHTML = head(t('staff_title'), `<button class="btn gold" id="addU">${icon('plus')} ${t('create_account')}</button>`) + `
    <div class="info-box">${icon('shield')}<div>${t('rules_info')}</div></div>
    <div class="card tbl-wrap"><h3>${t('staff_login_note')}</h3><table class="t"><thead><tr><th>${t('name')}</th><th>${t('tc')}</th><th>${t('department')}</th><th>${t('contact')}</th><th>${t('vehicle')}</th><th>${t('rating')}</th><th>${t('warnings')}</th><th>${t('incidents')}</th><th>${t('status')}</th><th></th></tr></thead><tbody>
    ${S.staff.map((u) => `<tr><td><a href="#" data-prof="${u.id}"><b>${esc(u.name)}</b></a> <span class="vbadges" title="${t('verif')}">${u.phoneVerified ? '📱✓' : '📱✗'} ${u.emailVerified ? '✉️✓' : '✉️✗'}</span><div class="muted small">${t('account_created')}: ${fmtDate(u.createdAt)}</div></td><td>${esc(u.tc)}</td><td>${esc(u.department)}</td>
      <td class="small"><a href="tel:${esc(u.phone)}">${esc(u.phone)}</a><br><a href="mailto:${esc(u.email)}">${esc(u.email)}</a></td><td>${u.currentVehicle ? plateHTML(u.currentVehicle, 'sm') : '<span class="muted">—</span>'}</td>
      <td class="small">${u.status?.rating?.avg != null ? `${stars(u.status.rating.avg)} <b>${u.status.rating.avg}</b> (${u.status.rating.count})` : '<span class="muted">—</span>'}</td>
      <td><b style="${u.status?.warnings ? 'color:var(--red)' : ''}">${u.status?.warnings || 0}/3</b></td>
      <td>${(u.incidents || []).length ? `<span class="badge danger">${t('inc_count', { n: u.incidents.length })}</span>` : `<span class="badge musait">${t('clean_record')}</span>`}${u.requiresApproval ? ` <span class="badge warn">🔒</span>` : ''}</td>
      <td>${!u.active ? `<span class="badge danger">${t('passive')}</span>` : staffStateBadge(u)}</td><td style="white-space:nowrap"><button class="btn sm ghost" data-u="${u.id}">${t('edit')}</button> <button class="icon-btn" data-del="${u.id}" title="${t('delete_staff')}">${icon('trash')}</button></td></tr>`).join('')}</tbody></table></div>
    <div class="card tbl-wrap"><h3>${t('admins_note')}</h3><table class="t"><thead><tr><th>${t('name')}</th><th>${t('username')}</th><th>${t('contact')}</th><th>${t('last_login')}</th></tr></thead><tbody>
    ${S.admins.map((u) => `<tr><td><b>${esc(u.name)}</b></td><td>@${esc(u.username)}</td><td class="small">${esc(u.phone)} · ${esc(u.email)}</td><td class="small">${u.lastLogin ? fmtDateTime(u.lastLogin) : '—'}</td></tr>`).join('')}</tbody></table></div>`;
  $('#addU').onclick = () => userForm();
  $$('[data-prof]').forEach((a) => (a.onclick = (e) => { e.preventDefault(); openStaffProfile(a.dataset.prof); }));
  $$('[data-u]').forEach((b) => (b.onclick = () => userForm(S.staff.find((u) => u.id === b.dataset.u))));
  $$('[data-del]').forEach((b) => (b.onclick = () => deleteStaff(S.staff.find((u) => u.id === b.dataset.del))));
}
function userForm(u) {
  const md = modal(`<h2>${u ? t('edit_staff') : t('new_account')}</h2><form id="uf"><div id="uerr"></div>
    ${u ? '' : `<label class="f"><span>${t('account_type')}</span><select class="input" name="role" id="urole"><option value="staff">${t('role_staff')}</option><option value="admin">${t('role_admin')}</option></select></label>`}
    <label class="f"><span>${t('name')}</span><input class="input" name="name" value="${esc(u?.name || '')}" required></label>
    ${u ? '' : `<label class="f" id="tcF"><span>${t('tc')}</span><input class="input" name="tc" inputmode="numeric" maxlength="11"></label>
    <label class="f hidden" id="unF"><span>${t('username')}</span><input class="input" name="username" autocapitalize="off"></label>`}
    <div class="grid2"><label class="f"><span>${t('phone')}</span><input class="input ltr" name="phone" type="tel" value="${esc(u?.phone || '')}" placeholder="+90 5xx xxx xx xx" required></label><label class="f"><span>${t('email')}</span><input class="input ltr" name="email" type="email" value="${esc(u?.email || '')}" required></label></div>
    <label class="f"><span>${t('department')}</span><input class="input" name="department" value="${esc(u?.department || '')}"></label>
    <label class="f"><span>${u ? t('new_pw') : t('company_pw')}</span><div class="row"><input class="input" name="password" id="upw" ${u ? '' : 'required'} minlength="8"><button type="button" class="btn ghost sm" id="gen">${t('generate')}</button></div></label>
    ${u ? `<label class="row" style="margin-bottom:12px"><input type="checkbox" name="active" ${u.active ? 'checked' : ''}> ${t('account_active')}</label>` : ''}
    <div class="row"><span class="spacer"></span><button type="button" class="btn ghost" data-close>${t('cancel')}</button><button class="btn">${t('save')}</button></div></form>`);
  const role = $('#urole', md.el);
  if (role) role.onchange = () => { $('#tcF', md.el).classList.toggle('hidden', role.value === 'admin'); $('#unF', md.el).classList.toggle('hidden', role.value !== 'admin'); };
  $('#gen', md.el).onclick = () => { const a = 'ABCDEFGHJKLMNPRSTUVYZabcdefghijkmnprstuvyz23456789'; const r = crypto.getRandomValues(new Uint32Array(10)); $('#upw', md.el).value = 'Mk-' + [...r].map((x) => a[x % a.length]).join(''); };
  $('#uf', md.el).onsubmit = async (e) => {
    e.preventDefault();
    const b = Object.fromEntries(new FormData(e.target));
    if (u) b.active = !!e.target.active.checked;
    if (!b.password) delete b.password;
    try { u ? await api.put('/api/admin/users/' + u.id, b) : await api.post('/api/admin/users', b); await loadAll(); md.close(); toast(t('saved')); renderPage(); }
    catch (er) { $('#uerr', md.el).innerHTML = `<div class="error-box">${esc(er.message)}</div>`; }
  };
}

function staffStateBadge(u) {
  const st = u.status || {};
  if (st.banUntil) return `<span class="badge danger" title="${t('ban_' + (st.banReason || 'warnings'))}">${t('st_ban', { date: fmtDate(st.banUntil) })}</span>`;
  if (st.decision?.status === 'pending') return `<span class="badge warn">${t('st_decision')}</span>`;
  return `<span class="badge musait">${t('st_ok')}</span>`;
}
async function deleteStaff(u, md) {
  if (!confirm(t('delete_staff_q', { name: u.name }))) return;
  try { await api.del('/api/admin/users/' + u.id); toast(t('staff_deleted')); md && md.close(); await loadAll(); renderPage(); } catch (er) { toast(er.message, 'err'); }
}
async function decide(id, allow, md) {
  try { await api.post(`/api/admin/users/${id}/decision`, { allow }); toast(t('allowed_ok')); md && md.close(); await loadAll(); renderPage(); } catch (er) { toast(er.message, 'err'); }
}
async function openStaffProfile(id) {
  let u; try { u = await api.get(`/api/admin/users/${id}/profile`); } catch (er) { return toast(er.message, 'err'); }
  const st = u.status || {}; const kv = (l, v) => `<div><small>${l}</small><b>${v}</b></div>`;
  const md = modal(`<div class="row" style="margin-bottom:10px"><div class="avatar-lg sm">${esc(initials(u.name))}</div><div style="flex:1"><h2 style="margin:0">${esc(u.name)}</h2><div class="muted small">${esc(u.department || '')}</div></div>${staffStateBadge(u)}<button class="icon-btn" data-close>${icon('x')}</button></div>
    <div class="kv2">${kv(t('tc'), esc(u.tc || '—'))}${kv(t('phone'), `<a href="tel:${esc(u.phone)}">${esc(u.phone || '—')}</a>`)}${kv(t('email'), esc(u.email || '—'))}${kv(t('account_created'), fmtDate(u.createdAt))}
      ${kv(t('rating'), st.rating?.avg != null ? `${st.rating.avg} ${stars(st.rating.avg)} (${st.rating.count})` : '—')}${kv(t('warnings'), `${st.warnings || 0}/3`)}${kv(t('total_pickups'), u.stats.pickups)}${kv(t('total_km'), fmtKm(u.stats.totalKm))}
      ${kv(t('v_phone'), u.phoneVerified ? '✅ ' + t('verified') : '⏳ ' + t('not_verified'))}${kv(t('v_email'), u.emailVerified ? '✅ ' + t('verified') : '⏳ ' + t('not_verified'))}</div>
    <h3 style="margin-top:16px">${icon('key')} ${t('staff_card')}</h3>
    <div class="id-card"><div class="qr-svg" id="cardQr"></div><div style="flex:1;min-width:0"><b>${esc(u.name)}</b><div class="small" style="opacity:.85">${esc(u.department || '')}</div><div class="code">${esc(u.cardCode || '')}</div><div class="small" style="opacity:.7">MAKS Filo</div></div></div>
    <p class="muted small">${t('card_info')}</p>
    <div class="row wrap"><button class="btn sm" data-pcard>${icon('image')} ${t('print_card')}</button><button class="btn sm ghost" data-ncard>${icon('key')} ${t('write_card_nfc')}</button><button class="btn sm ghost" data-rcard>${t('new_card')}</button><span class="spacer"></span><button class="btn sm danger" data-delstaff>${icon('trash')} ${t('delete_staff')}</button></div>
    ${st.decision?.status === 'pending' ? `<div class="alert-strip" style="margin-top:12px;background:var(--amber-100);border-color:var(--amber)">${icon('clock')}<div style="flex:1"><b>${t('st_decision')}</b></div><button class="btn sm" data-allow>${t('allow')}</button><button class="btn sm danger" data-deny>${t('deny')}</button></div>` : ''}
    ${st.banUntil || st.warnings ? `<div class="row" style="margin-top:10px"><span class="spacer"></span><button class="btn ghost sm" data-unban>${icon('check')} ${t('unban')}</button></div>` : ''}
    <h3 style="margin-top:16px">${icon('shield')} ${t('record_title')}</h3><p class="muted small">${t('kvkk')}</p>
    <label class="row" style="margin:6px 0 10px"><input type="checkbox" id="reqAppr" ${u.requiresApproval ? 'checked' : ''}> <b>${t('req_approval')}</b></label>
    ${(u.incidents || []).slice().reverse().map((k) => `<div class="hist-row"><span class="badge danger">${t('inc_' + k.type)}</span><span class="small" style="flex:1">${fmtDate(k.date)} · ${esc(k.description)}</span><button class="icon-btn" data-delinc="${k.id}" title="${t('del')}">${icon('trash')}</button></div>`).join('') || `<p class="muted small">${t('no_incidents')}</p>`}
    <form id="incF" class="inc-form"><select class="input" name="type">${INC_TYPES.map((x) => `<option value="${x}">${t('inc_' + x)}</option>`).join('')}</select><input class="input" type="date" name="date" value="${new Date().toISOString().slice(0, 10)}"><input class="input" name="description" placeholder="${t('inc_desc')}" required><button class="btn sm">${icon('plus')} ${t('add_incident')}</button></form>
    <h3 style="margin-top:16px">${t('ratings_received')}</h3>${u.ratings.map((r) => `<div class="hist-row">${stars(r.score)}<span class="small" style="flex:1">${r.comment ? '“' + esc(r.comment) + '” · ' : ''}${t('rated_by', { name: esc(r.fromName) })}</span><span class="muted small">${plateHTML(r.plate, 'sm')} ${fmtDate(r.ts)}</span></div>`).join('') || `<p class="muted small">${t('no_ratings')}</p>`}
    <h3 style="margin-top:16px">${t('warning_log')}</h3>${(u.warningLog || []).slice().reverse().map((w) => `<div class="hist-row"><span class="badge danger">!</span><span class="small">${fmtDateTime(w.ts)}${w.date ? ` · ${fmtDate(w.date)} ${w.start}` : ''}</span></div>`).join('') || `<p class="muted small">${t('no_warnings')}</p>`}`, { wide: true });
  drawQR($('#cardQr', md.el), 'MAKS-P:' + u.cardCode);
  md.el.querySelector('[data-pcard]').onclick = () => printCard(u);
  md.el.querySelector('[data-ncard]').onclick = () => writeCardNFC(u);
  md.el.querySelector('[data-rcard]').onclick = async () => { if (!confirm(t('new_card_q'))) return; try { await api.post(`/api/admin/users/${u.id}/card`); md.close(); openStaffProfile(u.id); } catch (er) { toast(er.message, 'err'); } };
  md.el.querySelector('[data-delstaff]').onclick = () => deleteStaff(u, md);
  $('#incF', md.el).onsubmit = async (e) => {
    e.preventDefault();
    try { await api.post(`/api/admin/users/${u.id}/incidents`, Object.fromEntries(new FormData(e.target))); md.close(); await loadAll(); openStaffProfile(u.id); renderPage(); } catch (er) { toast(er.message, 'err'); }
  };
  $$('[data-delinc]', md.el).forEach((b) => (b.onclick = async () => { if (!confirm(t('inc_del_q'))) return; try { await api.del(`/api/admin/users/${u.id}/incidents/${b.dataset.delinc}`); md.close(); await loadAll(); openStaffProfile(u.id); renderPage(); } catch (er) { toast(er.message, 'err'); } }));
  $('#reqAppr', md.el).onchange = async (e) => { try { await api.put('/api/admin/users/' + u.id, { requiresApproval: e.target.checked }); await loadAll(); renderPage(); toast(t('allowed_ok')); } catch (er) { toast(er.message, 'err'); } };
  md.el.querySelector('[data-allow]')?.addEventListener('click', () => decide(u.id, true, md));
  md.el.querySelector('[data-deny]')?.addEventListener('click', () => decide(u.id, false, md));
  md.el.querySelector('[data-unban]')?.addEventListener('click', async () => { try { await api.post(`/api/admin/users/${u.id}/unban`); toast(t('allowed_ok')); md.close(); await loadAll(); renderPage(); } catch (er) { toast(er.message, 'err'); } });
}
const INC_TYPES = ['kaza', 'ceza', 'hasar', 'sicil', 'ehliyet', 'diger'];
const FIELD_KEYS = { brand: 'brand', model: 'model', year: 'year', fuelType: 'fuel_type', transmission: 'transmission', km: 'km', inspectionDate: 'insp_date', insuranceDate: 'ins_date', notes: 'notes', plate: 'plate' };
const fieldVal = (k, v) => v == null || v === '' ? '—' : ['fuelType', 'transmission'].includes(k) ? t(v) : k === 'km' ? fmtKm(v) : /Date$/.test(k) ? fmtDate(v) : esc(v);
function pageApprovals() {
  const decisions = S.staff.filter((u) => u.status?.decision?.status === 'pending');
  const pend = S.vehicleRequests.filter((q) => q.status === 'pending');
  const done = S.vehicleRequests.filter((q) => q.status !== 'pending').slice(0, 10);
  const lastRating = (u) => S.ratings.find((r) => r.toUserId === u.id);
  const preqs = S.pickupRequests.filter((q) => q.status === 'pending');
  const pws = S.pwRequests.filter((q) => q.status === 'pending');
  $('#content').innerHTML = head(t('appr_title')) + `
    <h3>${icon('car')} ${t('preq_title')}</h3><div class="info-box">${icon('shield')}<div>${t('preq_info')}</div></div>
    <div class="acards">${preqs.map((q) => `<div class="acard busy"><div class="row"><div class="avatar-lg sm">${esc(initials(q.user?.name))}</div><div style="flex:1"><a href="#" data-prof="${q.userId}"><b>${esc(q.user?.name)}</b></a><div class="muted small">${esc(q.user?.department || '')} · ${esc(q.user?.phone || '')}</div></div>${plateHTML(q.plate, 'sm')}</div>
      <div class="muted small" style="margin:8px 0">${esc(q.vehicleName)} · ${fmtDateTime(q.createdAt)}</div>${recordSummary(q.user || {}, true)}
      <div class="row" style="margin-top:12px"><button class="btn ghost sm danger-t" data-pr="${q.id}">${icon('x')} ${t('reject')}</button><span class="spacer"></span><button class="btn sm" data-pa="${q.id}">${icon('check')} ${t('approve')}</button></div></div>`).join('') || `<p class="muted">${t('no_preq')}</p>`}</div>
    <h3 style="margin-top:22px">${icon('key')} ${t('pw_title')}</h3>
    <div class="acards">${pws.map((q) => `<div class="acard"><div class="row"><div class="avatar-lg sm">${esc(initials(q.userName))}</div><div style="flex:1"><b>${esc(q.userName)}</b><div class="muted small">${esc(q.department || '')} · ${t('tc')}: ${esc(q.tc || '')}</div></div></div>
      <div class="small" style="margin-top:8px">${icon('phone')} <a href="tel:${esc(q.phone || q.userPhone)}">${esc(q.phone || q.userPhone || '—')}</a> · ${fmtDateTime(q.createdAt)}</div>${q.note ? `<div class="small muted" style="margin-top:4px">“${esc(q.note)}”</div>` : ''}
      <div class="row" style="margin-top:12px"><button class="btn ghost sm" data-wr="${q.id}">${icon('x')} ${t('reject')}</button><span class="spacer"></span><button class="btn sm" data-wa="${q.id}">${icon('key')} ${t('pw_reset')}</button></div></div>`).join('') || `<p class="muted">${t('no_pw')}</p>`}</div>
    <h3 style="margin-top:22px">${icon('mail')} ${t('outbox_title')}</h3>
    <div class="card"><p class="muted small" style="margin-top:0">${t('outbox_info')}</p>${(S.outbox || []).slice(0, 12).map((o) => `<div class="outbox-row">${o.channel === 'phone' ? '📱' : '✉️'} <b>${esc(o.userName)}</b><span class="muted ltr">${esc(o.to)}</span><span class="spacer"></span><code>${esc(o.code)}</code><span class="muted small">${timeAgo(o.ts)}</span></div>`).join('') || `<p class="muted">${t('no_outbox')}</p>`}</div>
    <h3 style="margin-top:22px">${icon('user')} ${t('decisions_title')}</h3><div class="info-box">${icon('shield')}<div>${t('decisions_info')}</div></div>
    <div class="acards">${decisions.map((u) => { const r = lastRating(u); return `<div class="acard busy"><div class="row"><div class="avatar-lg sm">${esc(initials(u.name))}</div><div style="flex:1"><a href="#" data-prof="${u.id}"><b>${esc(u.name)}</b></a><div class="muted small">${esc(u.department || '')} · ${esc(u.phone || '')}</div></div>${stars(r?.score || 3)}</div>
      ${r ? `<div class="small" style="margin-top:10px">${r.comment ? '“' + esc(r.comment) + '” · ' : ''}${t('rated_by', { name: esc(r.fromName) })} · ${plateHTML(r.plate, 'sm')} · ${fmtDateTime(r.ts)}</div>` : ''}
      <div class="small muted" style="margin-top:6px">${t('rating')}: ${u.status.rating.avg ?? '—'} (${u.status.rating.count}) · ${t('warnings')}: ${u.status.warnings}/3</div>
      <div class="row" style="margin-top:12px"><button class="btn ghost sm danger-t" data-deny="${u.id}">${icon('x')} ${t('deny')}</button><span class="spacer"></span><button class="btn sm" data-allow="${u.id}">${icon('check')} ${t('allow')}</button></div></div>`; }).join('') || `<p class="muted">${t('no_decisions')}</p>`}</div>
    <h3 style="margin-top:22px">${icon('car')} ${t('vreq_title')}</h3>
    <div class="acards">${pend.map(vreqCard).join('') || `<p class="muted">${t('no_vreq')}</p>`}</div>
    ${done.length ? `<h3 style="margin-top:22px">${t('decided_reqs')}</h3><div class="acards">${done.map(vreqCard).join('')}</div>` : ''}`;
  $$('[data-allow]').forEach((b) => (b.onclick = () => decide(b.dataset.allow, true)));
  $$('[data-deny]').forEach((b) => (b.onclick = () => decide(b.dataset.deny, false)));
  $$('[data-prof]').forEach((a) => (a.onclick = (e) => { e.preventDefault(); openStaffProfile(a.dataset.prof); }));
  $$('[data-qa]').forEach((b) => (b.onclick = () => decideReq(b.dataset.qa, 'approve')));
  $$('[data-qr]').forEach((b) => (b.onclick = () => decideReq(b.dataset.qr, 'reject')));
  $$('[data-pa]').forEach((b) => (b.onclick = () => decidePickup(b.dataset.pa, 'approve')));
  $$('[data-pr]').forEach((b) => (b.onclick = () => decidePickup(b.dataset.pr, 'reject')));
  $$('[data-wa]').forEach((b) => (b.onclick = () => resolvePw(b.dataset.wa)));
  $$('[data-wr]').forEach((b) => (b.onclick = async () => { try { await api.post(`/api/admin/pw-requests/${b.dataset.wr}/reject`); await loadAll(); renderPage(); } catch (er) { toast(er.message, 'err'); } }));
}
async function decidePickup(id, action) {
  let note = '';
  if (action === 'reject') { note = prompt(t('reject_reason')) ?? null; if (note === null) return; }
  try { await api.post(`/api/admin/pickup-requests/${id}/${action}`, { note }); toast(action === 'approve' ? t('st_approved') : t('st_rejected')); await loadAll(); renderPage(); } catch (er) { toast(er.message, 'err'); }
}
async function resolvePw(id) {
  try {
    const r = await api.post(`/api/admin/pw-requests/${id}/resolve`, {});
    modal(`<h2>${icon('key')} ${t('pw_title')}</h2><p><b>${esc(r.userName)}</b> · ${esc(r.phone || r.userPhone || '')}</p>
      <div class="pw-show">${esc(r.password)}</div><p class="muted small">${t('pw_tell')}</p>
      <div class="row"><a class="btn ghost" href="tel:${esc(r.phone || r.userPhone)}">${icon('phone')} ${t('call')}</a><span class="spacer"></span><button class="btn" data-close>${t('ok')}</button></div>`);
    await loadAll(); renderPage();
  } catch (er) { toast(er.message, 'err'); }
}
function vreqCard(q) {
  const rows = Object.entries(q.data || {}).map(([k, v]) => `<tr><td class="muted">${t(FIELD_KEYS[k] || k)}</td>${q.type === 'edit' ? `<td><s class="muted">${fieldVal(k, q.before?.[k])}</s></td>` : ''}<td><b>${fieldVal(k, v)}</b></td></tr>`).join('');
  return `<div class="acard ${q.status === 'pending' ? '' : 'done'}"><div class="row"><span class="badge ${q.type === 'add' ? 'kullanimda' : 'warn'}">${q.type === 'add' ? t('req_add') : t('req_edit')}</span>${plateHTML(q.plate, 'sm')}<span class="spacer"></span>${q.status !== 'pending' ? `<span class="badge ${q.status === 'approved' ? 'musait' : 'danger'}">${t('st_' + q.status)}</span>` : ''}</div>
    <div class="small muted" style="margin:8px 0">${esc(q.userName)} · ${esc(q.department)} · ${fmtDateTime(q.createdAt)}</div>
    <table class="t small"><thead><tr><th>${t('field')}</th>${q.type === 'edit' ? `<th>${t('old_v')}</th>` : ''}<th>${t('new_v')}</th></tr></thead><tbody>${rows}</tbody></table>
    ${q.status === 'pending' ? `<div class="row" style="margin-top:12px"><button class="btn ghost sm" data-qr="${q.id}">${icon('x')} ${t('reject')}</button><span class="spacer"></span><button class="btn sm" data-qa="${q.id}">${icon('check')} ${t('approve')}</button></div>` : `<div class="muted small" style="margin-top:6px">${t('decided_by', { name: esc(q.decidedBy || ''), time: fmtDateTime(q.decidedAt) })}${q.note ? ' · “' + esc(q.note) + '”' : ''}</div>`}</div>`;
}
async function decideReq(id, action) {
  let note = '';
  if (action === 'reject') { note = prompt(t('reject_reason')) ?? null; if (note === null) return; }
  try { await api.post(`/api/admin/vehicle-requests/${id}/${action}`, { note }); toast(action === 'approve' ? t('st_approved') : t('st_rejected')); await loadAll(); renderPage(); } catch (er) { toast(er.message, 'err'); }
}

// ---------- Yönetici turu ----------
function adminTour() {
  if (S.page !== 'dash') go('dash');
  const mob = innerWidth <= 820;
  startTour([
    { title: t('t1', { name: S.user.name.split(' ')[0] }), text: t('t1x') },
    { el: '#stats', title: t('t2'), text: t('t2x') },
    { el: '#feedCard', title: t('t3'), text: t('t3x') },
    { el: '#alertCard', title: t('t4'), text: t('t4x') },
    { el: mob ? '#bellM' : '#bellD', title: t('t5'), text: t('t5x') },
    { el: mob ? null : '#nav-fleet', title: t('t6'), text: t('t6x') },
    { el: mob ? null : '#nav-approvals', title: t('t7'), text: t('t7x') },
    { el: mob ? null : '#nav-appts', title: t('t8'), text: t('t8x') },
    { el: mob ? null : '#langBox', title: t('t9'), text: t('t9x') },
  ], { onDone: () => { api.post('/api/me/onboarded').catch(() => {}); S.user.onboarded = true; } });
}

setInterval(() => { if (S.user && S.page === 'map') drawMapList(); }, 30000);
boot();
