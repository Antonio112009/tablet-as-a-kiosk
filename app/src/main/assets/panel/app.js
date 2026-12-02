'use strict';
// Web panel of the kiosk (spec 13.2, 17.5). No external resources; everything is built with DOM calls
// and textContent, never innerHTML with data from the tablet.

const I18N = {
  ru: {
    password: 'Пароль', signIn: 'Войти', signOut: 'Выйти', overview: 'Обзор', status: 'Статус', log: 'Журнал', techlog: 'Логи',
    settings: 'Настройки', tiles: 'Плитки', media: 'Медиа', commands: 'Команды', updates: 'Обновления', config: 'Конфигурация',
    access: 'Доступ', stats: 'Статистика', allGood: 'Всё в порядке', problems: 'Проблем', warnings: 'Замечаний',
    reload: 'Перезагрузить страницу', resetSession: 'Сбросить сеанс', home: 'Домой', screenOn: 'Включить экран', screenOff: 'Погасить экран',
    saverOn: 'Запустить заставку', saverOff: 'Остановить заставку', maintOn: 'Режим обслуживания', maintOff: 'Снять обслуживание',
    restartApp: 'Перезапустить киоск', reboot: 'Перезагрузить планшет', lock: 'Включить киоск', openUrl: 'Открыть адрес', open: 'Открыть',
    message: 'Сообщение на экран', show: 'Показать', hide: 'Скрыть', dismissible: 'с кнопкой «Закрыть»', seconds: 'секунд (0 — пока не скрыть)',
    save: 'Сохранить', cancel: 'Отмена', delete: 'Удалить', add: 'Добавить', basic: 'Основные', all: 'Все настройки', search: 'Поиск',
    saved: 'Сохранено', changedMark: 'изменено', fullOnly: 'только в полном режиме', export: 'Экспорт', import: 'Импорт', preview: 'Проверить',
    apply: 'Применить', upload: 'Загрузить', install: 'Установить', checkUpdate: 'Проверить обновление', dropHere: 'Перетащите файлы сюда или нажмите',
    tokens: 'Токены API', newToken: 'Новый токен', name: 'Название', level: 'Уровень', created: 'Создан', lastUsed: 'Использован',
    tokenOnce: 'Скопируйте токен сейчас: он показывается один раз.', changePin: 'Сменить PIN', newPin: 'Новый PIN (6–12 цифр)',
    changePassword: 'Сменить пароль панели', oldPassword: 'Текущий пароль', newPassword: 'Новый пароль (не короче 10 символов)',
    mqttPassword: 'Пароль брокера MQTT', webhookSecret: 'Ключ подписи вебхука', regenerate: 'Создать новый', diagnostics: 'Архив диагностики',
    download: 'Скачать', site: 'Сайт', app: 'Приложение', address: 'Адрес', package: 'Пакет', up: '↑', down: '↓', pause: 'Пауза', resume: 'Продолжить',
    filterLevel: 'Уровень', anyLevel: 'все', warnPlus: 'внимание и выше', problemsOnly: 'проблемы', category: 'Раздел', anyCategory: 'все разделы',
    screenshotNA: 'Снимок недоступен: экран погашен или открыто другое приложение', refresh: 'Обновить', diffEmpty: 'Изменений нет',
    importNote: 'Импорт не включает удалённый доступ и не меняет PIN.', days: 'дней', sessions: 'Сеансы', touches: 'Касания', pageLoads: 'Загрузки страниц',
    pageErrors: 'Ошибки', motion: 'Движение', reloads: 'Перезагрузки', confirmReboot: 'Перезагрузить планшет?', confirmDelete: 'Удалить?',
    events: 'событий', noPassword: 'Пароль панели не задан. Задайте его на планшете: Настройки → Удалённый доступ.',
    current: 'Текущая версия', available: 'Доступна', lastCheck: 'Последняя проверка', installNow: 'установить сразу',
    screen: 'Экран планшета', tilesHint: 'Если плитка одна, она открывается сразу.', apps: 'Установленные приложения', cert: 'Свой сертификат (PKCS#12)',
  },
  en: {
    password: 'Password', signIn: 'Sign in', signOut: 'Sign out', overview: 'Overview', status: 'Status', log: 'Log', techlog: 'Logs',
    settings: 'Settings', tiles: 'Tiles', media: 'Media', commands: 'Commands', updates: 'Updates', config: 'Configuration',
    access: 'Access', stats: 'Statistics', allGood: 'All good', problems: 'Problems', warnings: 'Notes',
    reload: 'Reload page', resetSession: 'Reset session', home: 'Home', screenOn: 'Screen on', screenOff: 'Screen off',
    saverOn: 'Start screensaver', saverOff: 'Stop screensaver', maintOn: 'Maintenance mode', maintOff: 'End maintenance',
    restartApp: 'Restart kiosk', reboot: 'Reboot tablet', lock: 'Lock the kiosk', openUrl: 'Open address', open: 'Open',
    message: 'Message on screen', show: 'Show', hide: 'Hide', dismissible: 'with a Close button', seconds: 'seconds (0 — until hidden)',
    save: 'Save', cancel: 'Cancel', delete: 'Delete', add: 'Add', basic: 'Basic', all: 'All settings', search: 'Search',
    saved: 'Saved', changedMark: 'changed', fullOnly: 'full mode only', export: 'Export', import: 'Import', preview: 'Preview',
    apply: 'Apply', upload: 'Upload', install: 'Install', checkUpdate: 'Check for update', dropHere: 'Drop files here or click',
    tokens: 'API tokens', newToken: 'New token', name: 'Name', level: 'Level', created: 'Created', lastUsed: 'Last used',
    tokenOnce: 'Copy the token now: it is shown only once.', changePin: 'Change PIN', newPin: 'New PIN (6–12 digits)',
    changePassword: 'Change panel password', oldPassword: 'Current password', newPassword: 'New password (at least 10 characters)',
    mqttPassword: 'MQTT broker password', webhookSecret: 'Webhook signing key', regenerate: 'Generate new', diagnostics: 'Diagnostics archive',
    download: 'Download', site: 'Site', app: 'App', address: 'Address', package: 'Package', up: '↑', down: '↓', pause: 'Pause', resume: 'Resume',
    filterLevel: 'Level', anyLevel: 'all', warnPlus: 'warnings and above', problemsOnly: 'problems', category: 'Category', anyCategory: 'all categories',
    screenshotNA: 'Screenshot not available: the screen is off or another app is in front', refresh: 'Refresh', diffEmpty: 'No changes',
    importNote: 'An import never enables remote access and never changes the PIN.', days: 'days', sessions: 'Sessions', touches: 'Touches', pageLoads: 'Page loads',
    pageErrors: 'Errors', motion: 'Motion', reloads: 'Reloads', confirmReboot: 'Reboot the tablet?', confirmDelete: 'Delete?',
    events: 'events', noPassword: 'The panel password is not set. Set it on the tablet: Settings → Remote access.',
    current: 'Current version', available: 'Available', lastCheck: 'Last check', installNow: 'install right away',
    screen: 'Tablet screen', tilesHint: 'A single tile opens directly.', apps: 'Installed apps', cert: 'Own certificate (PKCS#12)',
  },
};

const state = { lang: 'ru', csrf: '', page: 'overview', streams: [], timers: [] };
const t = (k) => (I18N[state.lang] && I18N[state.lang][k]) || I18N.en[k] || k;
const $ = (id) => document.getElementById(id);

function h(tag, attrs, ...children) {
  const el = document.createElement(tag);
  for (const [k, v] of Object.entries(attrs || {})) {
    if (v === undefined || v === null || v === false) continue;
    if (k === 'class') el.className = v;
    else if (k.startsWith('on')) el.addEventListener(k.slice(2), v);
    else if (k === 'value') el.value = v;
    else if (k === 'checked') el.checked = !!v;
    else el.setAttribute(k, v === true ? '' : v);
  }
  for (const c of children.flat()) {
    if (c === null || c === undefined || c === false) continue;
    el.append(c instanceof Node ? c : document.createTextNode(String(c)));
  }
  return el;
}

function toast(text) {
  const el = $('toast');
  el.textContent = text;
  el.classList.remove('hidden');
  clearTimeout(toast.timer);
  toast.timer = setTimeout(() => el.classList.add('hidden'), 3500);
}

async function api(path, opts = {}) {
  const headers = Object.assign({}, opts.headers || {});
  if (opts.method && opts.method !== 'GET') headers['X-CSRF-Token'] = state.csrf;
  let body = opts.body;
  if (body && !(body instanceof FormData) && typeof body !== 'string') {
    body = JSON.stringify(body);
    headers['Content-Type'] = 'application/json';
  }
  const res = await fetch(path, { method: opts.method || 'GET', headers, body, credentials: 'same-origin' });
  if (res.status === 401) { showLogin(); throw new Error('unauthenticated'); }
  if (opts.raw) return res;
  const ct = res.headers.get('content-type') || '';
  const data = ct.includes('json') ? await res.json() : await res.text();
  if (!res.ok) {
    // Per-setting reasons are more useful than the generic message.
    const msg = (data && data.errors && Object.values(data.errors).join('; ')) || (data && data.error && data.error.message) || res.statusText;
    throw new Error(msg);
  }
  return data;
}

async function command(name, params) {
  try {
    await api('/api/v1/commands/' + name, { method: 'POST', body: params || {} });
    toast('✓ ' + name);
  } catch (e) { toast(e.message); }
}

function stopLive() {
  state.streams.forEach((s) => s.close());
  state.streams = [];
  state.timers.forEach((x) => clearInterval(x));
  state.timers = [];
}

// ------------------------------------------------------------------ auth and shell

async function boot() {
  const saved = localStorage.getItem('theme');
  if (saved) document.documentElement.dataset.theme = saved;
  const me = await fetch('/auth/me', { credentials: 'same-origin' }).then((r) => r.json()).catch(() => null);
  state.lang = localStorage.getItem('lang') || (me && me.language) || 'ru';
  document.documentElement.lang = state.lang;
  if (me && me.authenticated) { state.csrf = me.csrf; showApp(me); } else showLogin(me);
}

function showLogin(me) {
  stopLive();
  $('app').classList.add('hidden');
  $('login').classList.remove('hidden');
  document.querySelectorAll('[data-t]').forEach((el) => { el.textContent = t(el.dataset.t); });
  if (me) {
    $('login-device').textContent = me.device || '';
    if (!me.passwordSet) $('login-error').textContent = t('noPassword');
  }
  $('login-password').focus();
}

function bindStatic() {
  $('login-form').addEventListener('submit', async (e) => {
    e.preventDefault();
    $('login-error').textContent = '';
    try {
      const r = await fetch('/auth/login', { method: 'POST', credentials: 'same-origin', headers: { 'Content-Type': 'application/json' }, body: JSON.stringify({ password: $('login-password').value }) });
      const data = await r.json();
      if (!r.ok) throw new Error((data.error && data.error.message) || r.statusText);
      state.csrf = data.csrf;
      $('login-password').value = '';
      const me = await fetch('/auth/me', { credentials: 'same-origin' }).then((x) => x.json());
      showApp(me);
    } catch (err) { $('login-error').textContent = err.message; }
  });
  $('logout').addEventListener('click', async () => {
    await fetch('/auth/logout', { credentials: 'same-origin' });
    showLogin();
  });
  $('lang-toggle').addEventListener('click', () => {
    state.lang = state.lang === 'ru' ? 'en' : 'ru';
    localStorage.setItem('lang', state.lang);
    renderNav(); go(state.page);
  });
  $('theme-toggle').addEventListener('click', () => {
    const cur = document.documentElement.dataset.theme;
    const next = cur === 'dark' ? 'light' : 'dark';
    document.documentElement.dataset.theme = next;
    localStorage.setItem('theme', next);
  });
  window.addEventListener('hashchange', () => go(location.hash.slice(1) || 'overview'));
}

const PAGES = ['overview', 'status', 'log', 'techlog', 'settings', 'tiles', 'media', 'commands', 'updates', 'config', 'access', 'stats'];

function showApp(me) {
  $('login').classList.add('hidden');
  $('app').classList.remove('hidden');
  $('device-name').textContent = me.device || 'Kiosk';
  $('device-mode').textContent = 'v' + (me.version || '');
  renderNav();
  go(location.hash.slice(1) || 'overview');
}

function renderNav() {
  $('lang-toggle').textContent = state.lang === 'ru' ? 'EN' : 'RU';
  $('logout').textContent = t('signOut');
  const nav = $('nav');
  nav.replaceChildren(...PAGES.map((p) => h('li', {}, h('a', { href: '#' + p, class: p === state.page ? 'active' : '' }, t(p)))));
}

function go(page) {
  if (!PAGES.includes(page)) page = 'overview';
  stopLive();
  state.page = page;
  renderNav();
  const main = $('main');
  main.replaceChildren(h('h1', {}, t(page)));
  const fn = { overview, status, log, techlog, settings, tiles, media, commands, updates, config, access, stats }[page];
  fn(main).catch((e) => main.append(h('p', { class: 'error' }, e.message)));
}

// ------------------------------------------------------------------ overview

async function overview(main) {
  const banner = h('div', { class: 'status-banner ok' });
  const stats = h('div', { class: 'tiles-stat' });
  const img = h('img', { class: 'screenshot', alt: 'screenshot' });
  const imgNote = h('p', { class: 'muted small' });
  main.append(banner, stats, quickActions(), h('h2', {}, t('screen')), img, imgNote);

  async function refresh() {
    const s = await api('/api/v1/status');
    $('device-name').textContent = s.device;
    $('device-mode').textContent = s.state.mode + ' · v' + s.state.appVersion;
    const cls = s.problems ? 'bad' : s.warnings ? 'warn' : 'ok';
    banner.className = 'status-banner ' + cls;
    banner.replaceChildren(h('span', { class: 'dot ' + cls }), s.problems ? `${t('problems')}: ${s.problems}` : s.warnings ? `${t('allGood')} · ${t('warnings')}: ${s.warnings}` : t('allGood'));
    const st = s.state;
    const items = [
      ['🔋', st.battery + '%' + (st.charging ? ' ⚡' : '')], ['📶', st.online ? (st.ssid || 'online') : 'offline'],
      ['🖥', st.screenOn ? (st.screensaver ? 'screensaver' : 'on') : 'off'], ['🔒', st.locked ? 'locked' : 'unlocked'],
      ['🌐', st.url || '—'], ['📦', st.freeStorageMb + ' MB'],
    ];
    stats.replaceChildren(...items.map(([k, v]) => h('div', { class: 'stat' }, h('div', { class: 'k' }, k), h('div', { class: 'v small' }, v))));
  }
  async function shot() {
    try {
      const r = await api('/api/v1/screenshot', { raw: true });
      if (!r.ok) throw new Error();
      const blob = await r.blob();
      if (img.src) URL.revokeObjectURL(img.src);
      img.src = URL.createObjectURL(blob);
      imgNote.textContent = new Date().toLocaleTimeString();
    } catch (_) { img.removeAttribute('src'); imgNote.textContent = t('screenshotNA'); }
  }
  await refresh(); shot();
  state.timers.push(setInterval(refresh, 5000), setInterval(shot, 10000));
}

function quickActions() {
  return h('div', { class: 'row' },
    h('button', { onclick: () => command('reload') }, t('reload')),
    h('button', { onclick: () => command('resetSession') }, t('resetSession')),
    h('button', { onclick: () => command('home') }, t('home')),
    h('button', { onclick: () => command('screenOn') }, t('screenOn')),
    h('button', { onclick: () => command('screenOff') }, t('screenOff')),
    h('button', { onclick: () => command('lockKiosk') }, t('lock')),
  );
}

// ------------------------------------------------------------------ status

async function status(main) {
  const holder = h('div');
  main.append(holder);
  async function refresh() {
    const s = await api('/api/v1/status');
    holder.replaceChildren(...s.blocks.map((b) => [
      h('h2', {}, b.title),
      h('table', {}, ...b.rows.map((r) => h('tr', {}, h('td', { class: 'k' }, h('span', { class: 'dot ' + r.state }), ' ', r.title), h('td', {}, r.value)))),
    ]).flat());
  }
  await refresh();
  state.timers.push(setInterval(refresh, 4000));
}

// ------------------------------------------------------------------ log (events)

async function log(main) {
  const level = h('select', {}, h('option', { value: '' }, t('anyLevel')), h('option', { value: 'warning' }, t('warnPlus')), h('option', { value: 'problem' }, t('problemsOnly')));
  const cats = ['', 'lifecycle', 'kiosk', 'security', 'browser', 'apps', 'session', 'power', 'network', 'remote', 'settings', 'maintenance', 'motion'];
  const category = h('select', {}, ...cats.map((c) => h('option', { value: c }, c || t('anyCategory'))));
  const q = h('input', { placeholder: t('search') });
  const box = h('div', { class: 'log' });
  const exp = (fmt) => () => { location.href = `/api/v1/events/export?format=${fmt}&level=${level.value}&category=${category.value}&q=${encodeURIComponent(q.value)}`; };
  main.append(h('div', { class: 'row' }, level, category, h('div', { class: 'grow' }, q),
    h('button', { onclick: exp('jsonl') }, t('export') + ' JSONL'), h('button', { onclick: exp('csv') }, 'CSV')), h('p'), box);

  const line = (e) => h('div', { class: e.level }, `${new Date(e.ts).toLocaleString()}  ${e.level.padEnd(7)} ${e.category}/${e.code}  ${e.message}  [${e.source}]`);
  async function load() {
    const list = await api(`/api/v1/events?limit=500&level=${level.value}&category=${category.value}&q=${encodeURIComponent(q.value)}`);
    box.replaceChildren(...list.map(line));
  }
  [level, category].forEach((x) => x.addEventListener('change', load));
  q.addEventListener('input', () => { clearTimeout(q.timer); q.timer = setTimeout(load, 300); });
  await load();
  const es = new EventSource('/api/v1/events/stream');
  es.addEventListener('event', (ev) => {
    const e = JSON.parse(ev.data);
    if (category.value && e.category !== category.value) return;
    if (level.value === 'problem' && e.level !== 'problem') return;
    if (level.value === 'warning' && e.level === 'info') return;
    if (q.value && !(e.message + e.code).toLowerCase().includes(q.value.toLowerCase())) return;
    box.prepend(line(e));
  });
  state.streams.push(es);
}

// ------------------------------------------------------------------ technical log (spec 15.3)

async function techlog(main) {
  const box = h('div', { class: 'log' });
  let paused = false;
  const pauseBtn = h('button', { onclick: () => { paused = !paused; pauseBtn.textContent = paused ? t('resume') : t('pause'); } }, t('pause'));
  const verbose = h('input', { type: 'checkbox' });
  verbose.addEventListener('change', async () => {
    try { await api('/api/v1/settings', { method: 'PATCH', body: { 'log.verbose': verbose.checked } }); toast(t('saved')); } catch (e) { toast(e.message); }
  });
  const settingsData = await api('/api/v1/settings').catch(() => null);
  if (settingsData) verbose.checked = !!(settingsData.defs.find((d) => d.key === 'log.verbose') || {}).value;
  main.append(h('div', { class: 'row' }, pauseBtn, h('label', { class: 'row' }, verbose, 'verbose (1h)')), h('p'), box);
  const add = (l) => {
    if (paused) return;
    box.append(h('div', { class: l.level }, `${new Date(l.ts).toLocaleTimeString()} ${l.level} ${l.tag}: ${l.message}`));
    while (box.childNodes.length > 3000) box.firstChild.remove();
    box.scrollTop = box.scrollHeight;
  };
  (await api('/api/v1/techlog')).forEach(add);
  const es = new EventSource('/api/v1/techlog/stream');
  es.addEventListener('line', (ev) => add(JSON.parse(ev.data)));
  state.streams.push(es);
}

// ------------------------------------------------------------------ settings (built from the registry)

async function settings(main) {
  const data = await api('/api/v1/settings');
  let all = false;
  let section = 'content';
  let query = '';
  const sectionsEl = h('div', { class: 'sections' });
  const listEl = h('div', { class: 'card' });
  const toggle = h('input', { type: 'checkbox' });
  const search = h('input', { placeholder: t('search') });
  toggle.addEventListener('change', () => { all = toggle.checked; render(); });
  search.addEventListener('input', () => { query = search.value.toLowerCase(); render(); });
  main.append(h('div', { class: 'row' }, h('label', { class: 'row' }, toggle, t('all')), h('div', { class: 'grow' }, search)), h('p'),
    h('div', { class: 'settings' }, sectionsEl, listEl));

  function render() {
    const defs = data.defs.filter((d) => all || d.basic);
    const sections = [...new Map(defs.map((d) => [d.section, d.sectionTitle])).entries()];
    if (!sections.find(([s]) => s === section) && sections.length) section = sections[0][0];
    sectionsEl.replaceChildren(...sections.map(([s, title]) => h('a', { href: '#settings', class: s === section && !query ? 'active' : '', onclick: (e) => { e.preventDefault(); section = s; query = ''; search.value = ''; render(); } }, title)));
    const shown = query ? defs.filter((d) => (d.title + ' ' + d.key + ' ' + (d.description || '')).toLowerCase().includes(query)) : defs.filter((d) => d.section === section);
    listEl.replaceChildren(...shown.map(settingRow));
  }

  function settingRow(d) {
    const changed = JSON.stringify(d.value) !== JSON.stringify(d.default);
    const err = h('div', { class: 'err' });
    const row = h('div', { class: 'setting' + (d.available ? '' : ' unavailable') },
      h('div', {},
        h('div', { class: 'title' + (changed ? ' changed' : '') }, d.title, d.ha === 'yes' ? h('span', { class: 'badge' }, 'HA') : null, d.fullOnly ? h('span', { class: 'badge' }, t('fullOnly')) : null),
        d.description ? h('div', { class: 'desc' }, d.description) : null,
        h('div', { class: 'desc mono' }, d.key)),
      editor(d, async (value) => {
        err.textContent = '';
        try {
          await api('/api/v1/settings', { method: 'PATCH', body: { [d.key]: value } });
          d.value = value; toast(t('saved')); render();
        } catch (e) { err.textContent = e.message; }
      }),
      err);
    return row;
  }

  function editor(d, save) {
    const disabled = !d.available || d.type === 'structured';
    if (d.type === 'bool') {
      const c = h('input', { type: 'checkbox', checked: d.value, disabled });
      c.addEventListener('change', () => save(c.checked));
      return c;
    }
    if (d.type === 'choice') {
      const s = h('select', { disabled }, ...d.choices.map((c) => h('option', { value: c.value }, c.title)));
      s.value = d.value;
      s.addEventListener('change', () => save(s.value));
      return s;
    }
    if (d.type === 'list') {
      const ta = h('textarea', { disabled, rows: 3 });
      ta.value = (d.value || []).join('\n');
      ta.addEventListener('change', () => save(ta.value.split('\n').map((x) => x.trim()).filter(Boolean)));
      return ta;
    }
    if (d.type === 'structured') return h('span', { class: 'muted small' }, Array.isArray(d.value) ? d.value.length + ' ×' : '');
    const input = h('input', { disabled, type: d.type === 'int' ? 'number' : d.type === 'color' ? 'color' : 'text', min: d.zero ? 0 : d.min, max: d.max, value: d.value });
    input.addEventListener('change', () => save(d.type === 'int' ? parseInt(input.value, 10) : input.value));
    const wrap = h('div', { class: 'row' }, input, d.unit ? h('span', { class: 'muted small' }, d.unit) : null);
    if (d.zero) wrap.append(h('span', { class: 'muted small' }, '0 = ' + d.zero));
    return wrap;
  }
  render();
}

// ------------------------------------------------------------------ tiles

async function tiles(main) {
  let list = await api('/api/v1/tiles');
  const apps = await api('/api/v1/apps');
  const table = h('table');
  const appSel = h('select', {}, ...apps.map((a) => h('option', { value: a.package }, `${a.label} (${a.package})`)));
  const url = h('input', { placeholder: 'https://', type: 'url' });
  const id = () => Math.random().toString(36).slice(2, 10);
  main.append(h('p', { class: 'muted' }, t('tilesHint')), table, h('h2', {}, t('add')),
    h('div', { class: 'row' }, h('div', { class: 'grow' }, url), h('button', { onclick: () => { if (url.value) { list.push({ id: id(), type: 'site', title: url.value.replace(/^https?:\/\//, '').split('/')[0], url: url.value }); url.value = ''; render(); } } }, t('add') + ' — ' + t('site'))),
    h('p'),
    h('div', { class: 'row' }, h('div', { class: 'grow' }, appSel), h('button', { onclick: () => { const a = apps.find((x) => x.package === appSel.value); if (a) { list.push({ id: id(), type: 'app', title: a.label, packageName: a.package }); render(); } } }, t('add') + ' — ' + t('app'))),
    h('p'), h('button', { class: 'primary', onclick: save }, t('save')));

  function render() {
    table.replaceChildren(h('tr', {}, h('th', {}, t('name')), h('th', {}, t('address') + ' / ' + t('package')), h('th')),
      ...list.map((tile, i) => {
        const title = h('input', { value: tile.title || '' });
        title.addEventListener('change', () => { tile.title = title.value; });
        let target;
        if (tile.type === 'site') {
          target = h('input', { value: tile.url || '' });
          target.addEventListener('change', () => { tile.url = target.value.trim(); });
        } else target = h('span', { class: 'mono' }, tile.packageName);
        return h('tr', {}, h('td', {}, title), h('td', {}, target), h('td', {},
          h('button', { class: 'ghost', onclick: () => { if (i > 0) { [list[i - 1], list[i]] = [list[i], list[i - 1]]; render(); } } }, t('up')),
          h('button', { class: 'ghost', onclick: () => { if (i < list.length - 1) { [list[i + 1], list[i]] = [list[i], list[i + 1]]; render(); } } }, t('down')),
          h('button', { class: 'ghost danger', onclick: () => { list.splice(i, 1); render(); } }, t('delete'))));
      }));
  }
  async function save() {
    try { await api('/api/v1/tiles', { method: 'PUT', body: JSON.stringify(list), headers: { 'Content-Type': 'application/json' } }); toast(t('saved')); } catch (e) { toast(e.message); }
  }
  render();
}

// ------------------------------------------------------------------ media (spec 10.2)

async function media(main) {
  const table = h('table');
  const input = h('input', { type: 'file', multiple: true, class: 'hidden', accept: '.jpg,.jpeg,.png,.webp,.mp4,.m4v,.zip' });
  const drop = h('div', { class: 'dropzone', onclick: () => input.click() }, t('dropHere'));
  main.append(drop, input, table);
  const upload = async (files) => {
    for (const f of files) {
      const fd = new FormData();
      fd.append('file', f, f.name);
      try { await api('/api/v1/media', { method: 'POST', body: fd }); toast('✓ ' + f.name); } catch (e) { toast(e.message); }
    }
    load();
  };
  input.addEventListener('change', () => upload(input.files));
  drop.addEventListener('dragover', (e) => { e.preventDefault(); drop.classList.add('over'); });
  drop.addEventListener('dragleave', () => drop.classList.remove('over'));
  drop.addEventListener('drop', (e) => { e.preventDefault(); drop.classList.remove('over'); upload(e.dataTransfer.files); });
  async function load() {
    const list = await api('/api/v1/media');
    table.replaceChildren(...list.map((m) => h('tr', {}, h('td', {}, m.name), h('td', {}, (m.size / 1048576).toFixed(1) + ' MB'), h('td', {}, m.video ? 'video' : 'image'),
      h('td', {}, h('button', { class: 'ghost danger', onclick: async () => { if (confirm(t('confirmDelete'))) { await api('/api/v1/media/' + encodeURIComponent(m.name), { method: 'DELETE' }); load(); } } }, t('delete'))))));
  }
  load();
}

// ------------------------------------------------------------------ commands

async function commands(main) {
  const url = h('input', { type: 'url', placeholder: 'https://' });
  const msg = h('textarea', { rows: 3 });
  const dismiss = h('input', { type: 'checkbox', checked: true });
  const secs = h('input', { type: 'number', value: 0, min: 0 });
  main.append(
    quickActions(), h('p'),
    h('div', { class: 'row' },
      h('button', { onclick: () => command('startScreensaver') }, t('saverOn')),
      h('button', { onclick: () => command('stopScreensaver') }, t('saverOff')),
      h('button', { onclick: () => command('maintenanceOn') }, t('maintOn')),
      h('button', { onclick: () => command('maintenanceOff') }, t('maintOff')),
      h('button', { onclick: () => command('restartApp') }, t('restartApp')),
      h('button', { class: 'danger', onclick: () => confirm(t('confirmReboot')) && command('rebootDevice', { reason: 'web panel' }) }, t('reboot'))),
    h('h2', {}, t('openUrl')),
    h('div', { class: 'row' }, h('div', { class: 'grow' }, url), h('button', { onclick: () => command('loadUrl', { url: url.value }) }, t('open'))),
    h('h2', {}, t('message')), msg,
    h('div', { class: 'row' }, h('label', { class: 'row' }, dismiss, t('dismissible')), h('label', {}, h('span', {}, t('seconds')), secs)),
    h('div', { class: 'row' },
      h('button', { class: 'primary', onclick: () => command('showMessage', { text: msg.value, dismissible: dismiss.checked, seconds: parseInt(secs.value || '0', 10) }) }, t('show')),
      h('button', { onclick: () => command('hideMessage') }, t('hide'))),
  );
}

// ------------------------------------------------------------------ updates

async function updates(main) {
  const s = await api('/api/v1/status');
  const rows = s.blocks.flatMap((b) => b.rows).filter((r) => ['version', 'lastCheck', 'available'].includes(r.id));
  const file = h('input', { type: 'file', accept: '.apk' });
  const now = h('input', { type: 'checkbox' });
  main.append(h('table', {}, ...rows.map((r) => h('tr', {}, h('td', { class: 'k' }, r.title), h('td', {}, r.value)))), h('p'),
    h('div', { class: 'row' },
      h('button', { onclick: async () => { try { const r = await api('/api/v1/update/check', { method: 'POST' }); toast(JSON.stringify(r)); } catch (e) { toast(e.message); } } }, t('checkUpdate')),
      h('button', { onclick: async () => { try { await api('/api/v1/update/install', { method: 'POST' }); toast('…'); } catch (e) { toast(e.message); } } }, t('install'))),
    h('h2', {}, t('upload') + ' APK'),
    h('div', { class: 'row' }, file, h('label', { class: 'row' }, now, t('installNow')),
      h('button', { class: 'primary', onclick: async () => {
        if (!file.files[0]) return;
        const fd = new FormData(); fd.append('file', file.files[0], file.files[0].name);
        try { const r = await api('/api/v1/update/upload' + (now.checked ? '?install=now' : ''), { method: 'POST', body: fd }); toast('✓ ' + r.version); } catch (e) { toast(e.message); }
      } }, t('upload'))));
}

// ------------------------------------------------------------------ configuration (spec 18.4)

async function config(main) {
  const ta = h('textarea', { rows: 12, placeholder: '{ "schemaVersion": 1, "values": { … } }' });
  const file = h('input', { type: 'file', accept: '.json' });
  const diff = h('div');
  file.addEventListener('change', async () => { if (file.files[0]) ta.value = await file.files[0].text(); });
  main.append(
    h('div', { class: 'row' },
      h('button', { onclick: () => { location.href = '/api/v1/config/export'; } }, t('export')),
      h('button', { onclick: () => { location.href = '/api/v1/diagnostics'; } }, t('diagnostics'))),
    h('h2', {}, t('import')), h('p', { class: 'muted' }, t('importNote')), file, h('p'), ta, h('p'),
    h('div', { class: 'row' },
      h('button', { onclick: async () => {
        try {
          const r = await api('/api/v1/config/import', { method: 'POST', body: ta.value, headers: { 'Content-Type': 'application/json' } });
          diff.replaceChildren(r.diff.length ? h('table', {}, ...r.diff.map((d) => h('tr', {}, h('td', { class: 'mono' }, d.key), h('td', { class: 'mono' }, JSON.stringify(d.old)), h('td', { class: 'mono' }, JSON.stringify(d.new))))) : h('p', {}, t('diffEmpty')));
        } catch (e) { toast(e.message); }
      } }, t('preview')),
      h('button', { class: 'primary', onclick: async () => {
        try { const r = await api('/api/v1/config/import?apply=1', { method: 'POST', body: ta.value, headers: { 'Content-Type': 'application/json' } }); toast(t('saved') + ': ' + r.applied.length); } catch (e) { toast(e.message); }
      } }, t('apply'))),
    h('p'), diff);
}

// ------------------------------------------------------------------ access: tokens, PIN, passwords

async function access(main) {
  const table = h('table');
  const name = h('input', { placeholder: t('name') });
  const level = h('select', {}, h('option', { value: 'read' }, 'read'), h('option', { value: 'control' }, 'control'), h('option', { value: 'admin' }, 'admin'));
  const shown = h('div');
  const pin = h('input', { type: 'password', inputmode: 'numeric', placeholder: t('newPin') });
  const oldPw = h('input', { type: 'password', placeholder: t('oldPassword') });
  const newPw = h('input', { type: 'password', placeholder: t('newPassword') });
  const mqttPw = h('input', { type: 'password', placeholder: t('mqttPassword') });
  const certFile = h('input', { type: 'file', accept: '.p12,.pfx' });
  const certPw = h('input', { type: 'password', placeholder: t('password') });
  const secret = h('div');
  main.append(
    h('h2', {}, t('tokens')), table, h('p'),
    h('div', { class: 'row' }, h('div', { class: 'grow' }, name), level, h('button', { class: 'primary', onclick: async () => {
      try {
        const r = await api('/api/v1/tokens', { method: 'POST', body: { name: name.value || 'token', level: level.value } });
        shown.replaceChildren(h('p', {}, t('tokenOnce')), h('div', { class: 'secret' }, r.token));
        name.value = ''; load();
      } catch (e) { toast(e.message); }
    } }, t('newToken'))), shown,
    h('h2', {}, t('changePin')), h('div', { class: 'row' }, h('div', { class: 'grow' }, pin), h('button', { onclick: async () => { try { await api('/api/v1/pin', { method: 'POST', body: { pin: pin.value } }); pin.value = ''; toast(t('saved')); } catch (e) { toast(e.message); } } }, t('save'))),
    h('h2', {}, t('changePassword')), h('div', { class: 'grid2' }, oldPw, newPw), h('p'),
    h('button', { onclick: async () => { try { await api('/api/v1/password', { method: 'POST', body: { old: oldPw.value, new: newPw.value } }); toast(t('saved')); showLogin(); } catch (e) { toast(e.message); } } }, t('save')),
    h('h2', {}, t('mqttPassword')), h('div', { class: 'row' }, h('div', { class: 'grow' }, mqttPw), h('button', { onclick: async () => { try { await api('/api/v1/mqtt/password', { method: 'POST', body: { password: mqttPw.value } }); mqttPw.value = ''; toast(t('saved')); } catch (e) { toast(e.message); } } }, t('save'))),
    h('h2', {}, t('webhookSecret')), h('button', { onclick: async () => { const r = await api('/api/v1/webhook/secret', { method: 'POST' }); secret.replaceChildren(h('div', { class: 'secret' }, r.secret)); } }, t('regenerate')), secret,
    h('h2', {}, t('cert')), h('div', { class: 'row' }, certFile, certPw, h('button', { onclick: async () => {
      if (!certFile.files[0]) return;
      const fd = new FormData(); fd.append('file', certFile.files[0], certFile.files[0].name); fd.append('password', certPw.value);
      try { await api('/api/v1/tls', { method: 'POST', body: fd }); toast(t('saved')); } catch (e) { toast(e.message); }
    } }, t('upload'))),
  );
  async function load() {
    const list = await api('/api/v1/tokens');
    table.replaceChildren(h('tr', {}, h('th', {}, t('name')), h('th', {}, t('level')), h('th', {}, t('created')), h('th', {}, t('lastUsed')), h('th')),
      ...list.map((tk) => h('tr', {}, h('td', {}, tk.name), h('td', {}, tk.level), h('td', {}, new Date(tk.created).toLocaleString()),
        h('td', {}, tk.lastUsed ? new Date(tk.lastUsed).toLocaleString() : '—'),
        h('td', {}, h('button', { class: 'ghost danger', onclick: async () => { if (confirm(t('confirmDelete'))) { await api('/api/v1/tokens/' + tk.id, { method: 'DELETE' }); load(); } } }, t('delete'))))));
  }
  load();
}

// ------------------------------------------------------------------ statistics (spec 15.5)

async function stats(main) {
  const data = await api('/api/v1/stats?days=30');
  const days = Object.keys(data);
  main.append(h('div', { class: 'row' }, h('span', { class: 'muted' }, `30 ${t('days')}`), h('button', { onclick: () => { location.href = '/api/v1/stats/export?days=90'; } }, t('export') + ' CSV')));
  for (const key of ['sessions', 'touches', 'pageLoads', 'pageErrors', 'reloads', 'motion']) {
    const values = days.map((d) => data[d][key] || 0);
    const max = Math.max(1, ...values);
    const total = values.reduce((a, b) => a + b, 0);
    const bars = h('div', { class: 'bars' }, ...values.map((v, i) => {
      const b = h('div', { title: `${days[i]}: ${v}` });
      b.style.height = Math.round((v / max) * 100) + '%';
      return b;
    }));
    main.append(h('h2', {}, `${t(key)} · ${total}`), bars);
  }
}

bindStatic();
boot();
