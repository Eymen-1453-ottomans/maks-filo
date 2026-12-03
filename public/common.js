// Ortak yardımcılar: API, ikonlar, toast, modal, asistan turu
'use strict';
const ICONS = {
  scan: '<path d="M3 7V5a2 2 0 0 1 2-2h2M17 3h2a2 2 0 0 1 2 2v2M21 17v2a2 2 0 0 1-2 2h-2M7 21H5a2 2 0 0 1-2-2v-2"/><path d="M7 12h10"/>',
  car: '<path d="M5 17h14M6 17v2M18 17v2"/><path d="M3 13l2-6a2 2 0 0 1 2-1.5h10A2 2 0 0 1 19 7l2 6v4H3z"/><circle cx="7.5" cy="13.5" r="1"/><circle cx="16.5" cy="13.5" r="1"/>',
  camera: '<path d="M4 8h3l2-3h6l2 3h3a1 1 0 0 1 1 1v10a1 1 0 0 1-1 1H4a1 1 0 0 1-1-1V9a1 1 0 0 1 1-1z"/><circle cx="12" cy="13.5" r="3.5"/>',
  video: '<rect x="3" y="6" width="13" height="12" rx="2"/><path d="M16 10l5-3v10l-5-3"/>',
  pen: '<path d="M12 20h9"/><path d="M16.5 3.5a2.1 2.1 0 0 1 3 3L7 19l-4 1 1-4z"/>',
  check: '<path d="M20 6L9 17l-5-5"/>',
  x: '<path d="M18 6L6 18M6 6l12 12"/>',
  map: '<path d="M9 4L3 6v14l6-2 6 2 6-2V4l-6 2z"/><path d="M9 4v14M15 6v14"/>',
  pin: '<path d="M12 21s-7-6.2-7-11a7 7 0 0 1 14 0c0 4.8-7 11-7 11z"/><circle cx="12" cy="10" r="2.5"/>',
  user: '<circle cx="12" cy="8" r="4"/><path d="M4 21a8 8 0 0 1 16 0"/>',
  users: '<circle cx="9" cy="8" r="3.5"/><path d="M2 20a7 7 0 0 1 14 0"/><path d="M16 4.5a3.5 3.5 0 0 1 0 7M22 20a7 7 0 0 0-4-6.3"/>',
  phone: '<path d="M22 16.9v3a2 2 0 0 1-2.2 2A19.8 19.8 0 0 1 2.1 4.2 2 2 0 0 1 4.1 2h3a2 2 0 0 1 2 1.7c.1 1 .4 1.9.7 2.8a2 2 0 0 1-.5 2.1L8 9.9a16 16 0 0 0 6 6l1.3-1.3a2 2 0 0 1 2.1-.4c.9.3 1.8.6 2.8.7a2 2 0 0 1 1.7 2z"/>',
  mail: '<rect x="3" y="5" width="18" height="14" rx="2"/><path d="M3 7l9 6 9-6"/>',
  alert: '<path d="M10.3 3.9L1.8 18a2 2 0 0 0 1.7 3h17a2 2 0 0 0 1.7-3L13.7 3.9a2 2 0 0 0-3.4 0z"/><path d="M12 9v4M12 17h.01"/>',
  grid: '<rect x="3" y="3" width="7" height="7" rx="1"/><rect x="14" y="3" width="7" height="7" rx="1"/><rect x="3" y="14" width="7" height="7" rx="1"/><rect x="14" y="14" width="7" height="7" rx="1"/>',
  image: '<rect x="3" y="3" width="18" height="18" rx="2"/><circle cx="8.5" cy="8.5" r="1.5"/><path d="M21 15l-5-5L5 21"/>',
  plus: '<path d="M12 5v14M5 12h14"/>',
  logout: '<path d="M9 21H5a2 2 0 0 1-2-2V5a2 2 0 0 1 2-2h4M16 17l5-5-5-5M21 12H9"/>',
  clock: '<circle cx="12" cy="12" r="9"/><path d="M12 7v5l3 2"/>',
  fuel: '<path d="M3 22V5a2 2 0 0 1 2-2h8a2 2 0 0 1 2 2v17M3 22h12M6 8h6"/><path d="M15 10h2a2 2 0 0 1 2 2v5a1.5 1.5 0 0 0 3 0V8l-3-3"/>',
  gauge: '<path d="M12 14l4-4"/><path d="M3.3 17a9 9 0 1 1 17.4 0"/>',
  bot: '<rect x="4" y="8" width="16" height="12" rx="3"/><path d="M12 8V4M9 14h.01M15 14h.01M9 17.5h6"/><circle cx="12" cy="3.5" r="1"/>',
  history: '<path d="M3 3v5h5"/><path d="M3.05 13A9 9 0 1 0 6 5.3L3 8"/><path d="M12 7v5l4 2"/>',
  bell: '<path d="M18 8a6 6 0 0 0-12 0c0 7-3 9-3 9h18s-3-2-3-9M13.7 21a2 2 0 0 1-3.4 0"/>',
  edit: '<path d="M11 4H4a2 2 0 0 0-2 2v14a2 2 0 0 0 2 2h14a2 2 0 0 0 2-2v-7"/><path d="M18.5 2.5a2.1 2.1 0 0 1 3 3L12 15l-4 1 1-4z"/>',
  trash: '<path d="M3 6h18M8 6V4h8v2M19 6l-1 14H6L5 6"/>',
  menu: '<path d="M3 6h18M3 12h18M3 18h18"/>',
  key: '<circle cx="7.5" cy="15.5" r="4.5"/><path d="M10.7 12.3L21 2M16 7l3 3M18 5l2 2"/>',
  shield: '<path d="M12 22s8-4 8-10V5l-8-3-8 3v7c0 6 8 10 8 10z"/>',
  next: '<path d="M9 6l6 6-6 6"/>',
  return: '<path d="M9 14L4 9l5-5"/><path d="M4 9h11a5 5 0 0 1 0 10h-3"/>',
  chat: '<path d="M21 12a8 8 0 0 1-11.6 7.1L4 20l1-4.6A8 8 0 1 1 21 12z"/><path d="M9 11h.01M12 11h.01M15 11h.01"/>',
  spark: '<path d="M12 3l1.8 4.7L18.5 9.5l-4.7 1.8L12 16l-1.8-4.7L5.5 9.5l4.7-1.8z"/><path d="M19 15l.8 2.2L22 18l-2.2.8L19 21l-.8-2.2L16 18l2.2-.8z"/>',
};
const icon = (n, cls = '') => `<svg class="i ${cls}" viewBox="0 0 24 24">${ICONS[n] || ''}</svg>`;

const esc = (s) => String(s ?? '').replace(/[&<>"']/g, (c) => ({ '&': '&amp;', '<': '&lt;', '>': '&gt;', '"': '&quot;', "'": '&#39;' }[c]));
const $ = (sel, root = document) => root.querySelector(sel);
const $$ = (sel, root = document) => [...root.querySelectorAll(sel)];

function makeApi(storageKey, onUnauthorized) {
  const getToken = () => { try { return localStorage.getItem(storageKey); } catch { return null; } };
  const setToken = (t) => { try { t ? localStorage.setItem(storageKey, t) : localStorage.removeItem(storageKey); } catch {} };
  async function call(method, url, body, opts = {}) {
    const headers = { ...(opts.headers || {}) };
    const t = getToken();
    if (t) headers.Authorization = 'Bearer ' + t;
    let payload = body;
    if (body !== undefined && !(body instanceof Blob)) { headers['Content-Type'] = 'application/json'; payload = JSON.stringify(body); }
    const res = await fetch(url, { method, headers, body: payload });
    let data = null;
    try { data = await res.json(); } catch {}
    if (res.status === 401 && t && !url.includes('/login')) { setToken(null); onUnauthorized && onUnauthorized(); }
    if (!res.ok) throw new Error((data && (window.tErr ? tErr(data) : data.error)) || 'Bağlantı hatası');
    return data;
  }
  return { call, getToken, setToken, get: (u) => call('GET', u), post: (u, b) => call('POST', u, b ?? {}), put: (u, b) => call('PUT', u, b), del: (u) => call('DELETE', u) };
}

function toast(msg, type = '') {
  let box = document.getElementById('toasts');
  if (!box) { box = document.createElement('div'); box.id = 'toasts'; document.body.appendChild(box); }
  const el = document.createElement('div');
  el.className = 'toast ' + type;
  el.textContent = msg;
  box.appendChild(el);
  setTimeout(() => { el.style.opacity = '0'; el.style.transition = 'opacity .3s'; setTimeout(() => el.remove(), 300); }, 3500);
}

function modal(html, { wide = false, onClose } = {}) {
  const bg = document.createElement('div');
  bg.className = 'modal-bg';
  bg.innerHTML = `<div class="modal ${wide ? 'wide' : ''}" role="dialog" aria-modal="true">${html}</div>`;
  const close = () => { bg.remove(); document.removeEventListener('keydown', onKey); onClose && onClose(); };
  const onKey = (e) => { if (e.key === 'Escape') close(); };
  bg.addEventListener('click', (e) => { if (e.target === bg || e.target.closest('[data-close]')) close(); });
  document.addEventListener('keydown', onKey);
  document.body.appendChild(bg);
  return { el: bg.firstElementChild, close };
}

// Dil: window.APP_LANG ('tr' varsayılan, 'en'). Personel uygulaması her zaman Türkçe.
const isEN = () => window.APP_LANG === 'en';
const isAR = () => window.APP_LANG === 'ar';
const LOC = () => (isEN() ? 'en-GB' : isAR() ? 'ar-u-nu-latn' : 'tr-TR');
const L3 = (tr, en, ar) => (isEN() ? en : isAR() ? ar : tr);
// Tema: 'auto' | 'light' | 'dark'
function getTheme() { try { return localStorage.getItem('maks_theme') || 'auto'; } catch { return 'auto'; } }
function applyTheme(mode = getTheme()) {
  const dark = mode === 'dark' || (mode === 'auto' && window.matchMedia && matchMedia('(prefers-color-scheme: dark)').matches);
  document.documentElement.dataset.theme = dark ? 'dark' : 'light';
  const m = document.querySelector('meta[name=theme-color]'); if (m) m.content = dark ? '#06331a' : '#0a4523';
}
function setTheme(mode) { try { localStorage.setItem('maks_theme', mode); } catch {} applyTheme(mode); }
applyTheme();
if (window.matchMedia) matchMedia('(prefers-color-scheme: dark)').addEventListener?.('change', () => applyTheme());
const fmtDate = (d) => d ? new Date(d.length === 10 ? d + 'T00:00:00' : d).toLocaleDateString(LOC(), { day: '2-digit', month: 'short', year: 'numeric' }) : '—';
const fmtDateTime = (d) => d ? new Date(d).toLocaleString(LOC(), { day: '2-digit', month: 'short', hour: '2-digit', minute: '2-digit', second: '2-digit' }) : '—';
const fmtKm = (n) => (Number(n) || 0).toLocaleString(LOC()) + ' km';
const fmtMoney = (n) => (Number(n) || 0).toLocaleString(LOC(), { maximumFractionDigits: 0 }) + ' ₺';
const timeAgo = (d) => {
  const s = Math.round((Date.now() - new Date(d)) / 1000);
  if (isAR()) {
    if (s < 10) return 'الآن'; if (s < 60) return `منذ ${s} ث`;
    if (s < 3600) return `منذ ${Math.round(s / 60)} د`; if (s < 86400) return `منذ ${Math.round(s / 3600)} س`;
    return `منذ ${Math.round(s / 86400)} يوم`;
  }
  if (isEN()) {
    if (s < 10) return 'just now'; if (s < 60) return s + 's ago';
    if (s < 3600) return Math.round(s / 60) + ' min ago'; if (s < 86400) return Math.round(s / 3600) + 'h ago';
    return Math.round(s / 86400) + ' days ago';
  }
  if (s < 10) return 'az önce'; if (s < 60) return s + ' sn önce';
  if (s < 3600) return Math.round(s / 60) + ' dk önce'; if (s < 86400) return Math.round(s / 3600) + ' sa önce';
  return Math.round(s / 86400) + ' gün önce';
};
const plateHTML = (p, size = '') => `<span class="plate ${size === true ? 'lg' : size || ''}"><span class="tr">TR</span><span class="num">${esc(p)}</span></span>`;
const statusLabelTR = { musait: 'Müsait', kullanimda: 'Kullanımda', bakimda: 'Bakımda' };
const statusLabelEN = { musait: 'Available', kullanimda: 'In use', bakimda: 'Maintenance' };
const statusLabelAR = { musait: 'متاح', kullanimda: 'قيد الاستخدام', bakimda: 'في الصيانة' };
const statusLabel = new Proxy({}, { get: (_, k) => (isEN() ? statusLabelEN : isAR() ? statusLabelAR : statusLabelTR)[k] });
const statusBadge = (s) => `<span class="badge ${s}">${statusLabel[s] || s}</span>`;
function inspectionBadge(days) {
  if (days === null || days === undefined) return `<span class="badge plain muted">${L3('Tarih yok', 'No date', 'لا يوجد تاريخ')}</span>`;
  if (days < 0) return `<span class="badge danger">${L3(`${-days} gün gecikti`, `${-days} days overdue`, `متأخر ${-days} يوم`)}</span>`;
  if (days <= 30) return `<span class="badge warn">${L3(`${days} gün kaldı`, `${days} days left`, `متبقي ${days} يوم`)}</span>`;
  return `<span class="badge musait">${days} ${L3('gün', 'days', 'يوم')}</span>`;
}

// ===== MAKS Asistan: ilk kullanım turu =====
function startTour(steps, { onDone, name = 'MAKS Asistan' } = {}) {
  let i = 0;
  const bg = document.createElement('div'); bg.className = 'tour-bg';
  const hole = document.createElement('div'); hole.className = 'tour-hole';
  const pop = document.createElement('div'); pop.className = 'tour-pop';
  document.body.append(bg, hole, pop);
  let typer;
  function finish() { clearInterval(typer); bg.remove(); hole.remove(); pop.remove(); window.removeEventListener('resize', render); onDone && onDone(); }
  function render() {
    const s = steps[i];
    const target = s.el ? (typeof s.el === 'string' ? document.querySelector(s.el) : s.el) : null;
    if (target && target.offsetParent !== null) {
      target.scrollIntoView({ block: 'center', behavior: 'instant' in window ? 'instant' : 'auto' });
      const r = target.getBoundingClientRect();
      const pad = 6;
      hole.classList.remove('none');
      Object.assign(hole.style, { left: r.left - pad + 'px', top: r.top - pad + 'px', width: r.width + pad * 2 + 'px', height: r.height + pad * 2 + 'px' });
      const popH = 230;
      const below = r.bottom + 16 + popH < innerHeight;
      pop.style.top = (below ? r.bottom + 16 : Math.max(12, r.top - popH - 16)) + 'px';
      pop.style.left = Math.min(Math.max(12, r.left + r.width / 2 - 180), innerWidth - Math.min(innerWidth * .92, 360) - 12) + 'px';
    } else {
      hole.classList.add('none');
      pop.style.top = Math.max(16, innerHeight / 2 - 140) + 'px';
      pop.style.left = (innerWidth - Math.min(innerWidth * .92, 360)) / 2 + 'px';
    }
    pop.innerHTML = `
      <div class="who"><div class="avatar">${'<svg viewBox="0 0 24 24">' + ICONS.bot + '</svg>'}</div><div><b>${esc(name)}</b><small>${L3('Adım', 'Step', 'الخطوة')} ${i + 1} / ${steps.length}</small></div>
        <span class="spacer"></span><button class="icon-btn" data-skip title="${L3('Turu kapat', 'Close tour', 'إغلاق الجولة')}">${icon('x')}</button></div>
      <h4>${esc(s.title)}</h4><p class="typing"></p>
      <div class="row"><div class="dots">${steps.map((_, k) => `<i class="${k === i ? 'on' : ''}"></i>`).join('')}</div><span class="spacer"></span>
        ${i > 0 ? `<button class="btn ghost sm" data-prev>${L3('Geri', 'Back', 'رجوع')}</button>` : ''}
        <button class="btn sm ${i === steps.length - 1 ? 'gold' : ''}" data-next>${i === steps.length - 1 ? L3('Başlayalım!', "Let's go!", 'لنبدأ!') : L3('İleri', 'Next', 'التالي')}</button></div>`;
    const p = pop.querySelector('p');
    clearInterval(typer);
    let k = 0; const text = s.text;
    typer = setInterval(() => { k += 2; p.textContent = text.slice(0, k); if (k >= text.length) { clearInterval(typer); p.classList.remove('typing'); } }, 12);
    pop.querySelector('[data-next]').onclick = () => { if (i < steps.length - 1) { i++; render(); } else finish(); };
    const prev = pop.querySelector('[data-prev]'); if (prev) prev.onclick = () => { i--; render(); };
    pop.querySelector('[data-skip]').onclick = finish;
  }
  window.addEventListener('resize', render);
  render();
}

// ===== Yapay zekâ asistanı (iki panelde ortak sohbet penceresi) =====
function openAIChat(ask, admin) {
  const chips = admin ? ['ai_q_summary', 'ai_q_insp', 'ai_q_who', 'ai_q_issues', 'ai_q_pending'] : ['ai_q_avail', 'ai_q_auto', 'ai_q_appt', 'ai_q_mine', 'ai_q_rules'];
  const md = modal(`<div class="ai-head"><span class="ai-ic">${icon('spark')}</span><div style="flex:1"><h2 style="margin:0">${t('ai_title')}</h2><div class="muted small">${t('ai_hint')}</div></div><button class="icon-btn" data-close>${icon('x')}</button></div>
    <div class="ai-log" id="aiLog"></div>
    <div class="ai-chips">${chips.map((k) => `<button class="chip" data-q="${k}">${t(k)}</button>`).join('')}</div>
    <form class="ai-form" id="aiForm"><input class="input" id="aiIn" placeholder="${t('ai_ph')}" autocomplete="off" maxlength="600"><button class="btn">${icon('spark')} ${t('ai_send')}</button></form>`);
  const log = $('#aiLog', md.el);
  const add = (who, text, src) => {
    const el = document.createElement('div'); el.className = 'ai-msg ' + who;
    el.innerHTML = `<div class="bubble">${esc(text).replace(/\n/g, '<br>')}</div>${src ? `<div class="ai-src">${src === 'claude' ? t('ai_source_claude') : t('ai_source_local')}</div>` : ''}`;
    log.appendChild(el); log.scrollTop = log.scrollHeight; return el;
  };
  const send = async (q) => {
    if (!q.trim()) return;
    add('me', q);
    const pending = add('bot', t('ai_thinking'));
    try { const r = await ask(q); log.removeChild(pending); add('bot', r.answer || '—', r.source); }
    catch (er) { log.removeChild(pending); add('bot', er.message); }
  };
  $$('[data-q]', md.el).forEach((b) => (b.onclick = () => send(t(b.dataset.q))));
  $('#aiForm', md.el).onsubmit = (e) => { e.preventDefault(); const i = $('#aiIn', md.el); const q = i.value; i.value = ''; send(q); };
  setTimeout(() => { const i = $('#aiIn', md.el); if (i) i.focus(); }, 50);
}
