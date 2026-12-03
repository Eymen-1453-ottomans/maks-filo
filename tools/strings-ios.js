// i18n.js içindeki TR/EN/AR metinlerini iOS uygulamaları için strings.json'a dönüştürür.
const fs = require('fs'), vm = require('vm'), path = require('path');
const ctx = { window: {}, localStorage: { getItem: () => null, setItem() {} }, document: { documentElement: { dataset: {} } }, fmtDate: (x) => x, LOC: () => 'tr-TR', getTheme: () => 'auto' };
vm.createContext(ctx);
vm.runInContext(fs.readFileSync(path.join(__dirname, '../public/i18n.js'), 'utf8') + ';this.I18N = I18N;', ctx);
const extra = {
  tr: { open_vehicle: 'Aracı aç', server_url: 'Sunucu adresi', server_hint: 'Simülatörde: http://localhost:3000 · Telefonda: tünel (https) adresi', admin_server_hint: 'Simülatörde: http://localhost:3001 · Telefonda: tünel (https) adresi',
    d_late: '{n} gün gecikti', d_left: '{n} gün kaldı', d_days: '{n} gün', choose_photo: 'Galeriden seç', camera_unavailable: 'Kamera yok (simülatör) – galeriden seçin.', scanner_unavailable: 'Bu cihazda canlı tarayıcı yok; elle girin.',
    bg_location: 'Araç sizdeyken uygulama kapalı olsa da konum gönderilir. Bunun için konum iznini "Her Zaman" yapın.', always_perm: '"Her Zaman" iznini ver', retry: 'Tekrar dene', empty: 'Kayıt yok', more: 'Diğer', stats: 'Özet',
    sos_handled_ok: 'İlgilenildi olarak işaretlendi', onboarding_next: 'İleri', onboarding_done: 'Başlayalım', write_ok: 'Yazıldı', pick_vehicle: 'Araç seçin', open_settings: 'iPhone Ayarlarını aç', sim_state_on: 'Demo GPS açık', live_map: 'Canlı harita', approvals_t: 'Onaylar' },
  en: { open_vehicle: 'Open vehicle', server_url: 'Server address', server_hint: 'Simulator: http://localhost:3000 · Phone: tunnel (https) address', admin_server_hint: 'Simulator: http://localhost:3001 · Phone: tunnel (https) address',
    d_late: '{n} days overdue', d_left: '{n} days left', d_days: '{n} days', choose_photo: 'Choose from library', camera_unavailable: 'No camera (simulator) – choose from library.', scanner_unavailable: 'Live scanner not available on this device; enter manually.',
    bg_location: 'While you have a vehicle, location is sent even if the app is closed. Set location permission to "Always".', always_perm: 'Allow "Always"', retry: 'Retry', empty: 'No records', more: 'More', stats: 'Summary',
    sos_handled_ok: 'Marked as handled', onboarding_next: 'Next', onboarding_done: "Let's go", write_ok: 'Written', pick_vehicle: 'Choose a vehicle', open_settings: 'Open iPhone Settings', sim_state_on: 'Demo GPS on', live_map: 'Live map', approvals_t: 'Approvals' },
  ar: { open_vehicle: 'فتح المركبة', server_url: 'عنوان الخادم', server_hint: 'المحاكي: http://localhost:3000 · الهاتف: عنوان النفق (https)', admin_server_hint: 'المحاكي: http://localhost:3001 · الهاتف: عنوان النفق (https)',
    d_late: 'متأخر {n} يوم', d_left: 'متبقي {n} يوم', d_days: '{n} يوم', choose_photo: 'اختيار من المعرض', camera_unavailable: 'لا توجد كاميرا (محاكي) – اختر من المعرض.', scanner_unavailable: 'الماسح المباشر غير متاح على هذا الجهاز؛ أدخل يدويًا.',
    bg_location: 'أثناء وجود مركبة معك يُرسل موقعك حتى لو أُغلق التطبيق. اجعل إذن الموقع "دائمًا".', always_perm: 'السماح "دائمًا"', retry: 'إعادة المحاولة', empty: 'لا توجد سجلات', more: 'المزيد', stats: 'ملخص',
    sos_handled_ok: 'تم التعليم كمعالج', onboarding_next: 'التالي', onboarding_done: 'لنبدأ', write_ok: 'تمت الكتابة', pick_vehicle: 'اختر مركبة', open_settings: 'فتح إعدادات الآيفون', sim_state_on: 'GPS التجريبي يعمل', live_map: 'الخريطة المباشرة', approvals_t: 'الموافقات' },
};
const out = {};
for (const l of ['tr', 'en', 'ar']) out[l] = { ...ctx.I18N[l], ...extra[l] };
fs.writeFileSync(path.join(__dirname, '../ios/Shared/strings.json'), JSON.stringify(out));
console.log('strings.json:', Object.keys(out.tr).length, 'anahtar ×', Object.keys(out).length, 'dil');
