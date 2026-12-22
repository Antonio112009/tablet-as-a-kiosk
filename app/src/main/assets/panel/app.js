'use strict';
// Web panel of the kiosk (spec 13.2, 17.5), built like the tablet's admin screens: sections with
// icons and drill-down, explained actions, glance tiles, a readable log. Icons, section summaries
// and event titles come from the tablet (/api/v1/ui/meta), so both look the same.
// Everything is built with DOM calls and textContent; nothing from the tablet goes through innerHTML.

const S = {
  password: 'Пароль веб-панели', signIn: 'Войти', signOut: 'Выйти', theme: 'Тема',
  overview: 'Обзор', settings: 'Настройки', status: 'Статус', log: 'Журнал', techlog: 'Тех. лог', stats: 'Статистика', access: 'Доступ',
  allGood: 'Всё в порядке', problems: 'Есть проблемы', notes: 'Работает, есть замечания', attention: 'Требует внимания',
  actions: 'Действия', common: 'Частые настройки', details: 'Подробно',
  find: 'Найти настройку', nothing: 'Ничего не найдено',
  back: 'Назад', save: 'Сохранить', cancel: 'Отмена', close: 'Закрыть', del: 'Удалить', add: 'Добавить',
  saved: 'Сохранено', fullOnly: 'Только в полном режиме', lightOnly: 'Только в облегчённом режиме', yes: 'да', no: 'нет',
  confirm: 'Подтвердить', done: 'Готово', search: 'Поиск', allCats: 'Все разделы', all: 'Все', important: 'Важные', onlyProblems: 'Проблемы',
  export: 'Экспорт', today: 'Сегодня', yesterday: 'Вчера', noEntries: 'Записей нет', code: 'Код', source: 'Источник',
};

const state = { csrf: '', meta: null, me: null, streams: [], timers: [], settings: null, en: false, lang: '' };
const $ = (id) => document.getElementById(id);

// ------------------------------------------------------------------ language
// The panel speaks the tablet's language (ui.language), so its texts match the section titles,
// summaries and event names that come from the tablet. UI strings are written in Russian here;
// in English every text node, placeholder and title is looked up in EN (en.js). Strings built
// from numbers or names use L(ru, en).

const T = (s) => (state.en && typeof s === 'string' && Object.prototype.hasOwnProperty.call(EN, s) ? EN[s] : s);
const L = (ru, en) => (state.en ? en : ru);
const locale = () => (state.en ? 'en-GB' : 'ru-RU');

// ------------------------------------------------------------------ DOM helpers

function h(tag, attrs, ...children) {
  const el = document.createElement(tag);
  for (const [k, v] of Object.entries(attrs || {})) {
    if (v === undefined || v === null || v === false) continue;
    if (k === 'class') el.className = v;
    else if (k.startsWith('on')) el.addEventListener(k.slice(2), v);
    else if (k === 'value') el.value = v;
    else if (k === 'checked') el.checked = !!v;
    else el.setAttribute(k, v === true ? '' : (k === 'placeholder' || k === 'title' || k === 'alt' ? T(v) : v));
  }
  append(el, children);
  return el;
}
function append(el, children) {
  for (const c of children.flat(Infinity)) {
    if (c === null || c === undefined || c === false) continue;
    el.append(c instanceof Node ? c : document.createTextNode(T(String(c))));
  }
  return el;
}
/** replaceChildren that skips null/false and flattens arrays, like h(). */
function fill(el, ...children) {
  el.replaceChildren();
  return append(el, children);
}

/** Material icon from the tablet, as inline SVG. */
function icon(name, cls) {
  const svg = document.createElementNS('http://www.w3.org/2000/svg', 'svg');
  svg.setAttribute('viewBox', '0 0 24 24');
  svg.setAttribute('class', 'icon' + (cls ? ' ' + cls : ''));
  svg.setAttribute('aria-hidden', 'true');
  const d = state.meta && state.meta.icons[name];
  if (d) {
    const p = document.createElementNS('http://www.w3.org/2000/svg', 'path');
    p.setAttribute('d', d);
    svg.append(p);
  }
  return svg;
}
const badge = (name, kind, small) => h('div', { class: 'badge' + (kind ? ' ' + kind : '') + (small ? ' small' : '') }, icon(name));

function navRow(iconName, title, desc, onClick, kind) {
  return h('div', { class: 'nav-row' + (onClick ? '' : ' static'), onclick: onClick || null, role: onClick ? 'button' : null, tabindex: onClick ? '0' : null },
    badge(iconName, kind),
    h('div', { class: 'grow' }, h('div', { class: 'title' }, title), desc ? h('div', { class: 'desc' }, desc) : null),
    onClick ? icon('chevron', 'chev') : null);
}
const card = (...children) => h('div', { class: 'card' }, ...children);
const padCard = (...children) => h('div', { class: 'card pad' }, ...children);
const groupLabel = (t) => h('div', { class: 'group-label' }, t);

function switchEl(checked, onChange, disabled) {
  const input = h('input', { type: 'checkbox', checked, disabled });
  input.addEventListener('change', () => onChange(input.checked));
  return h('label', { class: 'switch' }, input, h('span'));
}
function stepper(value, min, max, unit, onChange, step = 1) {
  const val = h('span', { class: 'val' }, value + (unit ? ' ' + T(unit) : ''));
  const minus = h('button', { type: 'button', title: '−', onclick: () => onChange(Math.max(min, value - step)), disabled: value <= min }, icon('remove'));
  const plus = h('button', { type: 'button', title: '+', onclick: () => onChange(Math.min(max, value + step)), disabled: value >= max }, icon('add'));
  return h('div', { class: 'stepper' }, minus, val, plus);
}
function segmented(options, current, onPick) {
  return h('div', { class: 'segmented' }, options.map(([v, label]) => h('button', { type: 'button', class: v === current ? 'on' : '', onclick: () => onPick(v) }, label)));
}

function toast(text) {
  const el = $('toast');
  el.textContent = T(text);
  el.classList.remove('hidden');
  clearTimeout(toast.timer);
  toast.timer = setTimeout(() => el.classList.add('hidden'), 3500);
}

/** Modal dialog; build(content, close) fills it; resolves when closed. */
function dialog(title, build) {
  const d = $('dialog');
  fill(d);
  return new Promise((resolve) => {
    const close = (v) => { d.close(); resolve(v); };
    d.append(h('h2', {}, title));
    build(d, close);
    d.addEventListener('close', () => resolve(undefined), { once: true });
    d.showModal();
  });
}
function confirmDialog(title, text, okLabel, danger) {
  return dialog(title, (d, close) => {
    d.append(h('p', {}, text), h('div', { class: 'actions' },
      h('button', { onclick: () => close(false) }, S.cancel),
      h('button', { class: danger ? 'primary' : 'tonal', onclick: () => close(true) }, okLabel || S.confirm)));
  });
}

// ------------------------------------------------------------------ API

async function api(path, opts = {}) {
  const headers = Object.assign({}, opts.headers || {});
  if (opts.method && opts.method !== 'GET') headers['X-CSRF-Token'] = state.csrf;
  // Texts from the tablet (section titles, event names, setting titles) in the panel's language.
  if (state.lang) headers['X-Panel-Language'] = state.lang;
  let body = opts.body;
  if (body !== undefined && !(body instanceof FormData) && typeof body !== 'string') {
    body = JSON.stringify(body);
    headers['Content-Type'] = 'application/json';
  }
  const res = await fetch(path, { method: opts.method || 'GET', headers, body, credentials: 'same-origin' });
  if (res.status === 401) { showLogin(); throw new Error('unauthenticated'); }
  if (opts.raw) return res;
  const ct = res.headers.get('content-type') || '';
  const data = ct.includes('json') ? await res.json() : await res.text();
  if (!res.ok) {
    const msg = (data && data.errors && Object.values(data.errors).join('; ')) || (data && data.error && data.error.message) || res.statusText;
    throw new Error(msg);
  }
  return data;
}
async function command(name, params, okText) {
  try {
    await api('/api/v1/commands/' + name, { method: 'POST', body: params || {} });
    toast(okText || 'Готово');
    return true;
  } catch (e) { toast(e.message); return false; }
}
async function patch(values) {
  await api('/api/v1/settings', { method: 'PATCH', body: values });
}
async function loadMeta() { state.meta = await api('/api/v1/ui/meta'); }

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
  state.me = me;
  // The panel's own language choice wins; otherwise it speaks the tablet's language.
  const chosen = localStorage.getItem('lang');
  state.lang = chosen === 'ru' || chosen === 'en' ? chosen : (me && me.language) || 'ru';
  setLanguage(state.lang);
  if (me && me.authenticated) { state.csrf = me.csrf; await startApp(); } else showLogin(me);
}

function setLanguage(lang) {
  state.en = lang === 'en';
  document.documentElement.lang = state.en ? 'en' : 'ru';
  $('login-label').textContent = T(S.password);
  $('login-button').textContent = T(S.signIn);
  fill($('login-lang'), languageButton());
}

const TRANSLATE_ICON = 'M12.87 15.07l-2.54-2.51.03-.03c1.74-1.94 2.98-4.17 3.71-6.53H17V4h-7V2H8v2H1v1.99h11.17C11.5 7.92 10.44 9.75 9 11.35 8.07 10.32 7.3 9.19 6.69 8h-2c.73 1.63 1.73 3.17 2.98 4.56l-5.09 5.02L4 19l5-5 3.11 3.11.76-2.04zM18.5 10h-2L12 22h2l1.12-3h4.75L21 22h2l-4.5-12zm-2.62 7l1.62-4.33L19.12 17h-3.24z';
const LOCK_ICON = 'M18 8h-1V6c0-2.76-2.24-5-5-5S7 3.24 7 6v2H6c-1.1 0-2 .9-2 2v10c0 1.1.9 2 2 2h12c1.1 0 2-.9 2-2V10c0-1.1-.9-2-2-2zm-6 9c-1.1 0-2-.9-2-2s.9-2 2-2 2 .9 2 2-.9 2-2 2zm3.1-9H8.9V6c0-1.71 1.39-3.1 3.1-3.1 1.71 0 3.1 1.39 3.1 3.1v2z';

/** An icon that is needed before sign-in, when the tablet's icon set (/ui/meta) is not available yet. */
function builtinIcon(d) {
  const svg = icon('');
  const p = document.createElementNS('http://www.w3.org/2000/svg', 'path');
  p.setAttribute('d', d);
  svg.append(p);
  return svg;
}

/** Shows the other language's name in that language, so it can be found without reading the current one. */
function languageButton() {
  return h('button', { type: 'button', class: 'ghost lang-btn', title: 'Язык панели', onclick: switchLanguage },
    builtinIcon(TRANSLATE_ICON), state.en ? 'Русский' : 'English');
}

/** Changes only this panel's language (remembered in this browser); the tablet keeps its own. */
async function switchLanguage() {
  state.lang = state.en ? 'ru' : 'en';
  localStorage.setItem('lang', state.lang);
  setLanguage(state.lang);
  if (!$('app').classList.contains('hidden')) {
    try { await startApp(); } catch (e) { toast(e.message); }
  } else {
    $('login-error').textContent = '';
    showLogin(state.me);
  }
}

function showLogin(me) {
  stopLive();
  $('app').classList.add('hidden');
  $('login').classList.remove('hidden');
  if (me) {
    $('login-device').textContent = me.device || '';
    if (!me.passwordSet) $('login-error').textContent = T('Пароль панели не задан. Задайте его на планшете: Настройки → Сеть и управление.');
  }
  if (!$('login-icon').firstChild) $('login-icon').append(builtinIcon(LOCK_ICON));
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
      state.me = await fetch('/auth/me', { credentials: 'same-origin' }).then((x) => x.json());
      await startApp();
    } catch (err) { $('login-error').textContent = err.message === 'wrong password' ? T('Неверный пароль') : err.message; }
  });
  window.addEventListener('hashchange', route);
}

const PAGES = [
  ['overview', 'dashboard'], ['settings', 'settings'], ['status', 'info'], ['log', 'list'],
  ['techlog', 'terminal'], ['stats', 'chart'], ['access', 'key'],
];

async function startApp() {
  await loadMeta();
  setLanguage(state.meta.language);
  $('login').classList.add('hidden');
  $('app').classList.remove('hidden');
  $('device-name').textContent = state.me.device || 'Kiosk';
  $('device-mode').textContent = T(state.meta.mode === 'full' ? 'Полный режим' : 'Облегчённый режим') + ' · v' + (state.me.version || '');
  fill($('sidebar-foot'), 
    languageButton(),
    h('button', { class: 'ghost', title: S.theme, onclick: toggleTheme }, icon('theme'), S.theme),
    h('button', { class: 'ghost', onclick: logout }, icon('logout'), S.signOut));
  route();
}

function toggleTheme() {
  const dark = document.documentElement.dataset.theme === 'dark' ||
    (!document.documentElement.dataset.theme && matchMedia('(prefers-color-scheme: dark)').matches);
  const next = dark ? 'light' : 'dark';
  document.documentElement.dataset.theme = next;
  localStorage.setItem('theme', next);
}
async function logout() { await fetch('/auth/logout', { credentials: 'same-origin' }); showLogin(); }

function renderNav(page) {
  fill($('nav'), ...PAGES.map(([p, ic]) => h('li', {},
    h('a', { href: '#' + p, class: p === page ? 'active' : '' }, icon(ic), h('span', { class: 'lbl' }, S[p])))));
}

function route() {
  const parts = (location.hash.slice(1) || 'overview').split('/');
  const page = PAGES.some(([p]) => p === parts[0]) ? parts[0] : 'overview';
  stopLive();
  renderNav(page);
  const main = $('main');
  fill(main);
  const fn = { overview, settings, status, log, techlog, stats, access }[page];
  Promise.resolve(fn(main, parts.slice(1))).catch((e) => main.append(h('p', { class: 'error' }, e.message)));
  window.scrollTo(0, 0);
}
const go = (hash) => { if (location.hash === '#' + hash) route(); else location.hash = hash; };

function pageHead(title, iconName, backTo, extra) {
  return h('div', { class: 'page-head' },
    backTo ? h('button', { class: 'icon-btn ghost', title: S.back, onclick: () => go(backTo) }, icon('back')) : null,
    iconName ? badge(iconName) : null,
    h('h1', { class: 'grow' }, title), extra || null);
}

const sectionById = (id) => state.meta.sections.find((s) => s.id === id);

// ------------------------------------------------------------------ overview

async function overview(main) {
  const [st] = await Promise.all([api('/api/v1/status')]);
  const s = st.state;
  const content = sectionById('content');
  main.append(h('div', { class: 'page-head' }, h('div', { class: 'grow' },
    h('h1', {}, st.device), h('div', { class: 'sub' }, T(state.meta.mode === 'full' ? 'Полный режим' : 'Облегчённый режим') + ' · ' + content.summary))));

  const problems = st.blocks.flatMap((b) => b.rows).filter((r) => r.state === 'problem');
  const notes = st.blocks.flatMap((b) => b.rows).filter((r) => r.state === 'warn' && r.fixable);
  main.append(healthBanner(problems.length, notes.length));

  main.append(groupLabel(S.actions));
  const rows = [];
  if (!s.locked) {
    rows.push(navRow('lock', 'Включить киоск снова', 'Администратор разблокировал планшет на планшете. Вернуть блокировку сейчас.', () => command('lockKiosk', {}, 'Киоск заблокирован').then(() => route())));
  }
  rows.push(navRow('refresh', 'Обновить страницу', 'Загрузить сайт заново, если он завис или показывает старое.', () => command('reload', {}, 'Страница обновляется')));
  rows.push(navRow('restart', 'Начать заново для следующего посетителя', 'Стереть всё, что ввёл посетитель, и вернуться к началу: к плиткам или к первой странице сайта.', () => command('resetSession', {}, 'Сеанс сброшен')));
  rows.push(s.screenOn
    ? navRow('screen', 'Погасить экран', 'В полном режиме экран гаснет сразу; в облегчённом — затемняется.', () => command('screenOff', {}, 'Экран погашен').then(() => setTimeout(route, 1500)))
    : navRow('screen', 'Включить экран', 'Разбудить планшет. Если он спит от батареи, команда до него не дойдёт.', () => command('screenOn', {}, 'Экран включён').then(() => setTimeout(route, 1500))));
  rows.push(s.screensaver
    ? navRow('wallpaper', 'Остановить заставку', 'Вернуть на экран сайт или приложение.', () => command('stopScreensaver', {}, 'Заставка остановлена').then(() => setTimeout(route, 800)))
    : navRow('wallpaper', 'Запустить заставку', 'Показать заставку прямо сейчас.', () => command('startScreensaver', {}, 'Заставка запущена').then(() => setTimeout(route, 800))));
  rows.push(s.maintenance
    ? navRow('build', 'Снять режим обслуживания', 'Посетители снова могут пользоваться планшетом.', () => command('maintenanceOff', {}, 'Обслуживание снято').then(() => setTimeout(route, 800)))
    : navRow('build', 'Режим обслуживания', 'Закрыть экран надписью «Идёт обслуживание» и запретить касания.', () => command('maintenanceOn', {}, 'Режим обслуживания включён').then(() => setTimeout(route, 800))));
  rows.push(navRow('power', 'Перезапустить киоск', 'Приложение закроется и откроется снова через пару секунд.', async () => {
    if (await confirmDialog('Перезапустить киоск?', 'Панель на несколько секунд потеряет связь с планшетом.', 'Перезапустить')) command('restartApp', {}, 'Перезапуск…');
  }));
  if (state.meta.mode === 'full') {
    rows.push(navRow('power', 'Перезагрузить планшет', 'Планшет выключится и включится, киоск откроется сам.', async () => {
      if (await confirmDialog('Перезагрузить планшет?', 'Около минуты планшет будет недоступен.', 'Перезагрузить', true)) command('rebootDevice', { reason: 'web panel' }, 'Перезагрузка…');
    }));
  }
  main.append(card(rows));

  // Message on screen and opening an address
  main.append(groupLabel('Сообщение и адрес'));
  const msg = h('textarea', { rows: 2, placeholder: 'Например: «Перерыв 10 минут»' });
  const dismiss = h('input', { type: 'checkbox', checked: true });
  const secs = h('input', { type: 'number', value: 0, min: 0, class: 'secs' });
  const url = h('input', { type: 'url', placeholder: 'https://' });
  main.append(padCard(
    h('div', { class: 'row' }, badge('message', null, true), h('b', {}, 'Сообщение на экран')),
    h('p', { class: 'muted small' }, 'Текст поверх всего экрана планшета.'), msg,
    h('div', { class: 'row' }, h('label', { class: 'check' }, dismiss, 'с кнопкой «Закрыть»'),
      h('label', { class: 'check' }, 'скрыть через', h('span', { class: 'secs-wrap' }, secs), 'с (0 — не скрывать)')),
    h('div', { class: 'row' },
      h('button', { class: 'tonal', onclick: () => msg.value.trim() && command('showMessage', { text: msg.value.trim(), dismissible: dismiss.checked, seconds: parseInt(secs.value || '0', 10) }, 'Сообщение показано') }, icon('eye'), 'Показать'),
      h('button', { onclick: () => command('hideMessage', {}, 'Сообщение скрыто') }, 'Скрыть'))),
  padCard(
    h('div', { class: 'row' }, badge('link', null, true), h('b', {}, 'Открыть адрес')),
    h('p', { class: 'muted small' }, 'Только адреса из списка разрешённых.'),
    h('div', { class: 'row' }, h('div', { class: 'grow' }, url), h('button', { class: 'tonal', onclick: () => url.value && command('loadUrl', { url: url.value }, 'Открывается') }, 'Открыть'))));

  main.append(groupLabel(S.common));
  main.append(card(
    navRow(sectionById('content').icon, 'Что показывает киоск', content.summary, () => go('settings/content')),
    navRow(sectionById('exit').icon, 'Выход и PIN', sectionById('exit').summary, () => go('settings/exit')),
    navRow(sectionById('mqtt').icon, 'Home Assistant', sectionById('mqtt').summary, () => go('settings/mqtt'))));

  if (problems.length || notes.length) {
    main.append(groupLabel(S.attention));
    main.append(card((problems.concat(notes)).map((r) => navRow(r.state === 'problem' ? 'error' : 'warning', r.title, r.value, null, r.state === 'problem' ? 'bad' : 'warn'))));
  }

  main.append(groupLabel('Экран планшета'));
  const img = h('img', { class: 'screenshot', alt: 'Снимок экрана планшета' });
  const note = h('div', { class: 'muted small' });
  const refresh = h('button', { class: 'ghost', onclick: () => shot() }, icon('refresh'), 'Обновить снимок');
  main.append(padCard(h('div', { class: 'row' }, note, h('div', { class: 'grow' }), refresh), img));
  async function shot() {
    try {
      const r = await api('/api/v1/screenshot', { raw: true });
      if (!r.ok) throw new Error();
      const blob = await r.blob();
      if (img.src) URL.revokeObjectURL(img.src);
      img.src = URL.createObjectURL(blob);
      note.textContent = L('Снято в ', 'Taken at ') + new Date().toLocaleTimeString(locale());
    } catch (_) { img.removeAttribute('src'); note.textContent = T('Снимок недоступен: экран погашен или открыто другое приложение'); }
  }
  shot();
  state.timers.push(setInterval(shot, 15000));
}

function healthBanner(problems, notes) {
  if (problems) return h('div', { class: 'banner bad' }, icon('error'), `${S.problems}: ${problems}`);
  if (notes) return h('div', { class: 'banner warn' }, icon('warning'), `${S.notes}: ${notes}`);
  return h('div', { class: 'banner ok' }, icon('ok'), S.allGood);
}

// ------------------------------------------------------------------ settings

// Seven groups, the same as on the tablet (SettingGroup). The address is #settings/<group> or
// #settings/<section>, optionally followed by /<setting key> to scroll to and highlight.

const groupOf = (sectionId) => state.meta.groups.find((g) => g.sections.includes(sectionId));

async function settings(main, path) {
  const [data] = await Promise.all([api('/api/v1/settings'), loadMeta()]);
  state.settings = data;
  const [id, key] = path;
  if (!id) return settingsHome(main, data);
  const group = state.meta.groups.find((g) => g.id === id) || groupOf(id);
  if (!group) return go('settings');
  main.append(pageHead(group.title, group.icon, 'settings'));
  const editors = { content: tilesEditor, exit: exitEditor, screensaver: mediaEditor, mqtt: mqttEditor, remote: remoteEditor, updates: updatesEditor, device: deviceEditor, network: networkInfo };
  // The exit gestures have an editor of their own, so they are not repeated as plain rows.
  const defsOf = (sec) => (sec === 'exit' ? [] : data.defs.filter((d) => d.section === sec && d.type !== 'structured'));
  for (const sec of group.sections) {
    const basic = defsOf(sec).filter((d) => d.basic);
    if (!basic.length && !editors[sec]) continue;
    const part = h('section', { id: 'sec-' + sec }, group.sections.length > 1 ? groupLabel(sectionById(sec).title) : null);
    main.append(part);
    if (editors[sec]) await editors[sec](part, data);
    if (basic.length) part.append(card(basic.map((d) => settingRow(d))));
  }
  const rare = group.sections.map((sec) => [sec, defsOf(sec).filter((d) => !d.basic)]).filter(([, defs]) => defs.length);
  if (rare.length) {
    const count = rare.reduce((n, [, defs]) => n + defs.length, 0);
    main.append(h('details', { class: 'card rare', open: rare.some(([, defs]) => defs.some((d) => d.key === key)) },
      h('summary', {}, h('div', { class: 'grow' }, h('div', { class: 'title' }, 'Для специалистов'),
        h('div', { class: 'desc' }, L(`Редкие параметры: ${count}. Обычно их менять не нужно`, `Rare settings: ${count}. Usually best left alone`))), icon('expandMore')),
      rare.map(([sec, defs]) => [rare.length > 1 ? groupLabel(sectionById(sec).title) : null, defs.map((d) => settingRow(d))])));
  }
  const target = (key && [...main.querySelectorAll('[data-key]')].find((el) => el.dataset.key === key))
    || (id !== group.id && document.getElementById('sec-' + id));
  if (target) requestAnimationFrame(() => { target.scrollIntoView({ block: key ? 'center' : 'start' }); if (key) target.classList.add('found'); });
}

/** Things to do rather than settings to change, so the search finds them too. */
function searchActions() {
  const list = state.meta.groups.map((g) => [g.icon, g.title, g.sections.map((x) => sectionById(x).title).join(' '), L('Раздел', 'Section'), () => go('settings/' + g.id)]);
  const add = (ic, title, words, sec, run) => list.push([ic, T(title), words, groupOf(sec).title, run]);
  add('password', 'Сменить PIN', 'пароль код password code', 'exit', () => pinDialog());
  add('key', 'Пароль этой панели', 'password access доступ', 'remote', () => go('access'));
  add('key', 'Токены API', 'token access доступ', 'remote', () => go('access'));
  add('upload', 'Загрузить APK', 'обновление update', 'updates', () => go('settings/updates'));
  add('importExport', 'Загрузить настройки', 'импорт import', 'device', () => importDialog());
  add('download', 'Скачать настройки', 'экспорт export', 'device', () => { location.href = '/api/v1/config/export'; });
  return list;
}

function settingsHome(main, data) {
  main.append(h('div', { class: 'page-head' }, h('h1', { class: 'grow' }, S.settings)));
  const q = h('input', { type: 'search', placeholder: S.find });
  const results = h('div');
  const list = card(state.meta.groups.map((g) => navRow(g.icon, g.title, g.summary, () => go('settings/' + g.id))));
  main.append(h('div', { class: 'row search' }, icon('search'), h('div', { class: 'grow' }, q)), results, list);
  q.addEventListener('input', () => {
    const t = q.value.trim().toLowerCase();
    list.classList.toggle('hidden', !!t);
    if (!t) { fill(results); return; }
    const actions = searchActions().filter(([, title, words]) => (title + ' ' + words).toLowerCase().includes(t));
    const found = data.defs.filter((d) => (d.type !== 'structured' || d.key === 'tiles') && (d.title + ' ' + (d.description || '') + ' ' + d.key).toLowerCase().includes(t));
    const total = actions.length + found.length;
    fill(results, groupLabel(L('Найдено: ', 'Found: ') + total),
      actions.length ? card(actions.map(([ic, title, , place, run]) => navRow(ic, title, place, run))) : null,
      found.length ? card(found.map((d) => navRow(sectionById(d.section).icon, d.title, groupOf(d.section).title + ' · ' + displayValue(d, d.value), () => go('settings/' + d.section + '/' + d.key)))) : null,
      total ? null : h('p', { class: 'muted' }, S.nothing));
  });
}

function displayValue(d, v) {
  if (d.type === 'bool') return v ? S.yes : S.no;
  if (d.type === 'int') return v === 0 && d.zero ? d.zero : `${v}${d.unit ? ' ' + d.unit : ''}`;
  if (d.type === 'choice') { const c = d.choices.find((x) => x.value === v); return c ? c.title : v; }
  if (d.type === 'list') return (v || []).length ? (v[0] === '*' ? L('все', 'all') : v.join(', ')) : '—';
  if (d.type === 'structured') return Array.isArray(v) ? v.length + L(' шт.', ' items') : '';
  return v || '—';
}

function settingRow(d) {
  const err = h('div', { class: 'err' });
  const changed = JSON.stringify(d.value) !== JSON.stringify(d.default);
  const save = async (value) => {
    err.textContent = '';
    try { await patch({ [d.key]: value }); d.value = value; toast(S.saved); title.classList.toggle('changed', JSON.stringify(value) !== JSON.stringify(d.default)); } catch (e) { err.textContent = e.message; }
  };
  const title = h('div', { class: 'title' + (changed ? ' changed' : '') }, d.title);
  const zeroHint = d.type === 'int' && d.zero ? `0 — ${d.zero}` : '';
  const why = !d.available ? (d.fullOnly ? S.fullOnly : S.lightOnly) : [d.description, zeroHint].filter(Boolean).join('. ');
  return h('div', { class: 'set-row' + (d.available ? '' : ' unavailable'), 'data-key': d.key },
    h('div', { class: 'grow' }, title, why ? h('div', { class: 'desc' }, why) : null, err),
    h('div', { class: 'ctl' }, control(d, save, !d.available)));
}

function control(d, save, disabled) {
  if (d.type === 'bool') return switchEl(d.value, save, disabled);
  if (d.type === 'choice') {
    const s = h('select', { disabled }, d.choices.map((c) => h('option', { value: c.value }, c.title)));
    s.value = d.value; s.addEventListener('change', () => save(s.value)); return s;
  }
  if (d.type === 'int') {
    const range = d.max - d.min;
    if (range <= 60 && !d.zero) {
      // Small ranges: − value + like on the tablet.
      const box = h('div');
      const draw = (v) => fill(box, stepper(v, d.min, d.max, d.unit || '', async (nv) => { await save(nv); draw(d.value); }, range > 30 ? 5 : 1));
      draw(d.value); return box;
    }
    if (d.unit === '%' && !d.zero) {
      // Percentages: a slider with the value next to it.
      const out = h('span', { class: 'range-val' }, d.value + '%');
      const r = h('input', { type: 'range', min: d.min, max: d.max, value: d.value, disabled });
      r.addEventListener('input', () => { out.textContent = r.value + '%'; });
      r.addEventListener('change', () => save(parseInt(r.value, 10)));
      return h('div', { class: 'range' }, r, out);
    }
    const input = h('input', { type: 'number', min: d.zero ? 0 : d.min, max: d.max, value: d.value, disabled });
    input.addEventListener('change', () => save(parseInt(input.value, 10)));
    return h('div', { class: 'num' }, input, d.unit ? h('span', { class: 'muted small' }, d.unit) : null);
  }
  if (d.type === 'list') {
    const ta = h('textarea', { rows: 3, disabled, placeholder: 'по одному в строке' });
    ta.value = (d.value || []).join('\n');
    ta.addEventListener('change', () => save(ta.value.split('\n').map((x) => x.trim()).filter(Boolean)));
    return ta;
  }
  const input = h('input', { type: d.type === 'color' ? 'color' : 'text', value: d.value, disabled });
  input.addEventListener('change', () => save(input.value.trim()));
  return input;
}

// ---- What the kiosk shows (tiles)

async function tilesEditor(main) {
  const original = await api('/api/v1/tiles');
  let tiles = JSON.parse(JSON.stringify(original));
  const id = () => Math.random().toString(36).slice(2, 10);
  main.append(h('p', { class: 'muted' }, 'Одна плитка открывается сразу на весь экран. Если плиток несколько, посетитель видит домашний экран и выбирает сам.'));
  main.append(h('div', { class: 'add-buttons' },
    h('button', { class: 'add-btn', onclick: () => siteDialog(null) }, icon('add'), icon('globe'), h('div', {}, h('div', { class: 't' }, 'Добавить сайт'), h('div', { class: 'd' }, 'Адрес в интернете'))),
    h('button', { class: 'add-btn', onclick: () => appDialog() }, icon('add'), icon('apps'), h('div', {}, h('div', { class: 't' }, 'Добавить приложение'), h('div', { class: 'd' }, 'Установленное на планшете')))));
  const list = h('div', { class: 'card' });
  const bar = h('div');
  main.append(groupLabel('Плитки'), list, bar);

  function render() {
    fill(list, ...(tiles.length ? tiles.map((t, i) => tileRow(t, i)) : [h('p', { class: 'muted empty' }, 'Пока ничего не выбрано')]));
    const changed = JSON.stringify(tiles) !== JSON.stringify(original);
    fill(bar, changed ? h('div', { class: 'save-bar' }, h('div', { class: 'grow' }, 'Есть несохранённые изменения'),
      h('button', { onclick: () => { tiles = JSON.parse(JSON.stringify(original)); render(); } }, 'Отменить'),
      h('button', { class: 'primary', onclick: saveTiles, disabled: !tiles.length }, S.save)) : null);
  }
  function tileRow(t, i) {
    const pic = t.type === 'app' ? h('img', { src: `/api/v1/apps/${encodeURIComponent(t.packageName)}/icon`, alt: '' })
      : t.icon ? h('img', { src: `/api/v1/tiles/icons/${encodeURIComponent(t.icon)}`, alt: '' }) : badge('globe');
    const sub = (t.type === 'site' ? L('Сайт · ', 'Website · ') + t.url : L('Приложение · ', 'App · ') + t.packageName) + (tiles.length === 1 ? L(' · открывается сразу', ' · opens directly') : '');
    return h('div', { class: 'tile-card' }, pic,
      h('div', { class: 'grow', onclick: () => t.type === 'site' && siteDialog(t) }, h('div', { class: 'title' }, t.title || t.url || t.packageName), h('div', { class: 'desc muted small' }, sub)),
      h('button', { class: 'icon-btn ghost', title: 'Выше', disabled: i === 0, onclick: () => { [tiles[i - 1], tiles[i]] = [tiles[i], tiles[i - 1]]; render(); } }, icon('up')),
      h('button', { class: 'icon-btn ghost', title: 'Ниже', disabled: i === tiles.length - 1, onclick: () => { [tiles[i + 1], tiles[i]] = [tiles[i], tiles[i + 1]]; render(); } }, icon('down')),
      h('button', { class: 'icon-btn ghost danger', title: S.del, onclick: () => { tiles.splice(i, 1); render(); } }, icon('delete')));
  }
  function normalizeSite(value) {
    let u = value.trim();
    if (u && !/^https?:\/\//.test(u)) u = 'https://' + u;
    let host = '';
    try { host = new URL(u).hostname; } catch (_) { host = ''; }
    return host && (host.includes('.') || host === 'localhost') ? { url: u, host } : null;
  }
  /** What happens to a site that only works on plain http. */
  function httpNote(r) {
    if (!r.openedUrl.startsWith('http://')) return '';
    if (!r.httpLan) return T('Сайт без https — киоск открывает такие только в локальной сети');
    return r.httpLanAllowed ? T('Сайт работает по http (без шифрования)') : T('Сайт работает только по http — при сохранении киоск разрешит HTTP в локальной сети');
  }
  function siteDialog(existing) {
    dialog(existing ? 'Сайт' : 'Новый сайт', (d, close) => {
      const tileId = existing ? existing.id : id();
      const url = h('input', { type: 'url', placeholder: 'https://example.com', value: existing ? existing.url : '' });
      const title = h('input', { type: 'text', value: existing ? existing.title : '' });
      const err = h('div', { class: 'error' });
      const check = h('div', { class: 'site-check' });
      // A name typed by hand is never replaced by the detected one.
      let titleEdited = !!(existing && existing.title);
      let iconName = existing ? existing.icon || '' : '';
      let seq = 0;
      let found = null; // { forAddress, openedUrl } of the last successful check
      title.addEventListener('input', () => { titleEdited = title.value.trim() !== ''; });
      const showCheck = (kind, pic, line1, line2) => fill(check, kind ? h('div', { class: 'site-check-row ' + kind },
        h('div', { class: 'pic' }, pic), h('div', { class: 'grow' }, h('div', {}, line1), line2 ? h('div', { class: 'muted small' }, line2) : null)) : null);
      if (existing && existing.icon) showCheck('ok', h('img', { src: `/api/v1/tiles/icons/${encodeURIComponent(existing.icon)}`, alt: '' }), 'Иконка сайта');
      async function detect() {
        const n = normalizeSite(url.value);
        const mine = ++seq;
        found = null;
        if (!n) { showCheck(null); return; }
        // The tablet tries https first and plain http when https does not answer.
        showCheck('busy', h('span', { class: 'spinner' }), 'Открываю сайт с планшета…');
        try {
          const r = await api('/api/v1/site-info', { method: 'POST', body: { url: n.url, tileId } });
          if (mine !== seq) return; // the address changed meanwhile
          found = { forAddress: n.url, openedUrl: r.openedUrl };
          iconName = r.icon || '';
          if (!titleEdited) title.value = r.title || n.host;
          showCheck('ok', r.icon ? h('img', { src: `/api/v1/tiles/icons/${encodeURIComponent(r.icon)}`, alt: '' }) : icon('globe'),
            T('Сайт открывается') + (r.title ? ' · ' + r.title : ''),
            [r.icon ? (r.finalUrl.replace(/\/$/, '') !== r.openedUrl.replace(/\/$/, '') ? L('Перенаправляет на ', 'Redirects to ') + r.finalUrl : T('Название и иконка взяты с сайта'))
              : T('Иконки у сайта нет — будет значок глобуса'), httpNote(r)].filter(Boolean).join('. '));
        } catch (e) {
          if (mine !== seq) return;
          iconName = '';
          showCheck('bad', icon('warning'), 'Не удалось открыть сайт с планшета', e.message + L('. Плитку всё равно можно добавить.', '. You can still add the tile.'));
        }
      }
      url.addEventListener('input', () => { clearTimeout(url.timer); url.timer = setTimeout(detect, 900); });
      if (existing) detect(); // a site that stopped opening shows up right away
      d.append(h('label', { class: 'field' }, h('span', {}, 'Адрес сайта'), url), check,
        h('label', { class: 'field' }, h('span', {}, 'Название на плитке'), title, h('span', { class: 'muted small' }, 'Подставляется с сайта; можно изменить')), err,
        h('div', { class: 'actions' }, h('button', { onclick: () => close() }, S.cancel), h('button', { class: 'primary', onclick: () => {
          const n = normalizeSite(url.value);
          if (!n) { err.textContent = T('Проверьте адрес: например https://example.com'); return; }
          // The site answered only on http: keep the address that works.
          if (found && found.forAddress === n.url) n.url = found.openedUrl;
          const name = title.value.trim() || n.host;
          if (existing) Object.assign(existing, { url: n.url, title: name, icon: iconName });
          else tiles.push({ id: tileId, type: 'site', title: name, url: n.url, icon: iconName });
          close(); render();
        } }, existing ? S.done : S.add)));
      setTimeout(() => url.focus(), 50);
    });
  }
  async function appDialog() {
    const apps = await api('/api/v1/apps');
    dialog('Выберите приложение', (d, close) => {
      const q = h('input', { type: 'search', placeholder: S.search });
      const listEl = h('div', { class: 'app-list' });
      const draw = () => fill(listEl, ...apps.filter((a) => !q.value || (a.label + a.package).toLowerCase().includes(q.value.toLowerCase())).map((a) =>
        h('div', { class: 'app-item', onclick: () => { tiles.push({ id: id(), type: 'app', title: a.label, packageName: a.package }); close(); render(); } },
          h('img', { src: `/api/v1/apps/${encodeURIComponent(a.package)}/icon`, alt: '', loading: 'lazy' }),
          h('div', {}, h('div', {}, a.label), h('div', { class: 'muted small' }, a.package)))));
      q.addEventListener('input', draw);
      d.append(q, listEl, h('div', { class: 'actions' }, h('button', { onclick: () => close() }, S.cancel)));
      draw();
      setTimeout(() => q.focus(), 50);
    });
  }
  async function saveTiles() {
    try {
      await api('/api/v1/tiles', { method: 'PUT', body: JSON.stringify(tiles), headers: { 'Content-Type': 'application/json' } });
      toast(S.saved); await loadMeta(); go('settings/content');
    } catch (e) { toast(e.message); }
  }
  render();
}

// ---- Exit and PIN

function exitEditor(main, data) {
  const v = (k) => data.defs.find((d) => d.key === k).value;
  const holder = h('div', { class: 'stack' });
  main.append(h('p', { class: 'muted' }, 'Чтобы открыть панель администратора на планшете, сделайте любой из включённых жестов и введите PIN. Посетители о жестах не знают.'),
    h('div', { class: 'banner draft warn' }, h('div', { class: 'row' }, icon('warning'), h('b', {}, 'Изменили жест — проверьте его на планшете.')),
      h('div', { class: 'small muted' }, 'На планшете изменения жеста сохраняются только после проверки. Здесь они сохраняются сразу, поэтому сначала убедитесь, что новый жест у вас получается; если что-то не так, исправьте его здесь же.')),
    holder);
  const set = async (key, value) => {
    try { await patch({ [key]: value }); data.defs.find((d) => d.key === key).value = value; draw(); toast(S.saved); } catch (e) { toast(e.message); }
  };
  function cornerPicker(key) {
    const cur = v(key);
    const pos = { topLeft: 'tl', topRight: 'tr', bottomLeft: 'bl', bottomRight: 'br' };
    return h('div', { class: 'corner-picker' }, h('div', { class: 'label' }, state.meta.corners[cur] || cur),
      Object.entries(pos).map(([c, cls]) => h('button', { type: 'button', class: cls + (c === cur ? ' on' : ''), title: state.meta.corners[c], onclick: () => set(key, c) }, c === cur ? icon('touch') : null)));
  }
  function gestureCard(iconName, title, desc, key, body) {
    const on = v(key);
    return card(h('div', { class: 'nav-row static' }, badge(iconName), h('div', { class: 'grow' }, h('div', { class: 'title' }, title), h('div', { class: 'desc' }, desc)), switchEl(on, (x) => set(key, x))),
      on ? h('div', { class: 'gesture-body' }, body) : null);
  }
  // Ranges come from the setting definitions, like the generic rows.
  const def = (k) => data.defs.find((d) => d.key === k);
  const step = (k, unit, by = 1) => stepper(v(k), def(k).min, def(k).max, unit, (x) => set(k, x), by);
  const line = (label, ctl) => h('div', { class: 'line' }, h('span', {}, label), ctl);
  function draw() {
    fill(holder, 
      gestureCard('touch', 'Быстрые касания в углу', 'Несколько быстрых касаний в одном углу экрана', 'exit.taps.enabled', [
        line('Угол', cornerPicker('exit.taps.corner')),
        line('Сколько касаний', step('exit.taps.count', '')),
        line('Успеть за', step('exit.taps.windowSec', 'с'))]),
      gestureCard('hand', 'Удержание пальца в углу', 'Прижать палец в углу и не двигать', 'exit.hold.enabled', [
        line('Угол', cornerPicker('exit.hold.corner')),
        line('Сколько держать', step('exit.hold.seconds', 'с'))]),
      gestureCard('swipe', 'Серия смахиваний', 'Провести по экрану несколько раз подряд. Работает на экранах киоска, но не внутри приложений с плиток', 'exit.swipes.enabled', [
        line('Куда вести палец', h('div', { class: 'dir-picker' }, [['left', 'arrowLeft', 'влево'], ['right', 'arrowRight', 'вправо'], ['up', 'arrowUp', 'вверх'], ['down', 'arrowDown', 'вниз']].map(([dir, ic, label]) =>
          h('button', { type: 'button', class: v('exit.swipes.direction') === dir ? 'on' : '', onclick: () => set('exit.swipes.direction', dir) }, icon(ic), label)))),
        h('div', {}, h('div', {}, 'Сколькими пальцами одновременно'),
          h('div', { class: 'muted small' }, 'Одним пальцем посетители листают страницу, поэтому жест лучше делать двумя пальцами: так он не сработает случайно.')),
        segmented([[1, '1 палец'], [2, '2 пальца'], [3, '3 пальца']], v('exit.swipes.fingers'), (x) => set('exit.swipes.fingers', x)),
        line('Сколько раз провести', step('exit.swipes.count', '')),
        line('Успеть за', step('exit.swipes.windowSec', 'с'))]),
      card(navRow('password', 'Сменить PIN', '4–12 цифр, не 1111 и не 1234', () => pinDialog()),
        h('div', { class: 'set-row' }, h('div', { class: 'grow' }, 'Размер зоны в углу'), step('exit.zoneSizeDp', 'dp', 8)),
        h('div', { class: 'set-row' }, h('div', { class: 'grow' }, 'Закрывать ввод PIN через'), step('exit.pinPromptTimeoutSec', 'с', 5))));
  }
  draw();
}

function pinDialog() {
  dialog('Новый PIN', (d, close) => {
    const pin = h('input', { type: 'password', inputmode: 'numeric', autocomplete: 'new-password', placeholder: '4–12 цифр' });
    const again = h('input', { type: 'password', inputmode: 'numeric', autocomplete: 'new-password', placeholder: 'Повторите PIN' });
    const err = h('div', { class: 'error' });
    d.append(pin, h('div', { class: 'gap' }), again, err, h('div', { class: 'actions' }, h('button', { onclick: () => close() }, S.cancel),
      h('button', { class: 'primary', onclick: async () => {
        if (pin.value !== again.value) { err.textContent = T('PIN не совпадает'); return; }
        try { await api('/api/v1/pin', { method: 'POST', body: { pin: pin.value } }); toast('PIN изменён'); close(); } catch (e) { err.textContent = e.message; }
      } }, S.save)));
  });
}

// ---- Screensaver media

async function mediaEditor(main, data) {
  const v = (k) => data.defs.find((d) => d.key === k).value;
  const input = h('input', { type: 'file', multiple: true, class: 'hidden', accept: '.jpg,.jpeg,.png,.webp,.mp4,.m4v,.zip' });
  const drop = h('div', { class: 'dropzone', onclick: () => input.click() }, icon('upload'), 'Перетащите картинки или видео сюда или нажмите, чтобы выбрать', h('div', { class: 'small' }, 'JPEG, PNG, WebP, MP4 или ZIP с ними'));
  const list = h('div', { class: 'card' });
  main.append(groupLabel('Картинки и видео заставки'), drop, input, h('div', { class: 'gap' }), list);
  const upload = async (files) => {
    for (const f of files) {
      const fd = new FormData(); fd.append('file', f, f.name);
      try { await api('/api/v1/media', { method: 'POST', body: fd }); toast(L('Загружено: ', 'Uploaded: ') + f.name); } catch (e) { toast(e.message); }
    }
    load();
  };
  input.addEventListener('change', () => upload(input.files));
  drop.addEventListener('dragover', (e) => { e.preventDefault(); drop.classList.add('over'); });
  drop.addEventListener('dragleave', () => drop.classList.remove('over'));
  drop.addEventListener('drop', (e) => { e.preventDefault(); drop.classList.remove('over'); upload(e.dataTransfer.files); });
  async function load() {
    const files = await api('/api/v1/media');
    const playlist = v('screensaver.playlist.items') || [];
    fill(list, ...(files.length ? files.map((m) => h('div', { class: 'tile-card' }, badge(m.video ? 'wallpaper' : 'eye', null, true),
      h('div', { class: 'grow' }, h('div', {}, m.name), h('div', { class: 'muted small' }, (m.size / 1048576).toFixed(1) + L(' МБ · ', ' MB · ') + T(m.video ? 'видео' : 'картинка'))),
      !m.video ? h('label', { class: 'check' }, h('input', { type: 'radio', name: 'img', checked: v('screensaver.image') === m.name, onchange: async () => { await patch({ 'screensaver.image': m.name }); data.defs.find((d) => d.key === 'screensaver.image').value = m.name; toast(S.saved); } }), 'картинка') : null,
      h('label', { class: 'check' }, h('input', { type: 'checkbox', checked: playlist.includes(m.name), onchange: async (e) => {
        const next = e.target.checked ? playlist.concat(m.name) : playlist.filter((x) => x !== m.name);
        await patch({ 'screensaver.playlist.items': next }); data.defs.find((d) => d.key === 'screensaver.playlist.items').value = next; toast(S.saved); load();
      } }), 'в слайдах'),
      h('button', { class: 'icon-btn ghost danger', title: S.del, onclick: async () => { if (await confirmDialog('Удалить файл?', m.name, S.del, true)) { await api('/api/v1/media/' + encodeURIComponent(m.name), { method: 'DELETE' }); load(); } } }, icon('delete'))))
      : [h('p', { class: 'muted empty' }, 'Файлов пока нет')]));
  }
  load();
}

// ---- Home Assistant, remote access, updates, device, network

function mqttEditor(main) {
  const sec = sectionById('mqtt');
  main.append(card(
    navRow('cloud', 'Состояние', sec.summary, null),
    navRow('key', 'Пароль брокера', 'Задать или сменить пароль для подключения к MQTT', () => secretDialog('Пароль брокера MQTT', '/api/v1/mqtt/password', 'password'))));
}

function remoteEditor(main) {
  main.append(card(
    navRow('key', 'Пароль этой панели', 'Сменить пароль входа', () => go('access')),
    navRow('key', 'Токены API', 'Ключи для скриптов и Home Assistant', () => go('access'))));
}

function secretDialog(title, url, field) {
  dialog(title, (d, close) => {
    const input = h('input', { type: 'password', autocomplete: 'new-password' });
    const err = h('div', { class: 'error' });
    d.append(input, err, h('div', { class: 'actions' }, h('button', { onclick: () => close() }, S.cancel),
      h('button', { class: 'primary', onclick: async () => { try { await api(url, { method: 'POST', body: { [field]: input.value } }); toast(S.saved); close(); } catch (e) { err.textContent = e.message; } } }, S.save)));
  });
}

async function updatesEditor(main) {
  const st = await api('/api/v1/status');
  const rows = st.blocks.flatMap((b) => b.rows).filter((r) => ['version', 'lastCheck', 'available'].includes(r.id));
  const file = h('input', { type: 'file', accept: '.apk', class: 'hidden' });
  const now = h('input', { type: 'checkbox' });
  file.addEventListener('change', async () => {
    if (!file.files[0]) return;
    const fd = new FormData(); fd.append('file', file.files[0], file.files[0].name);
    try { const r = await api('/api/v1/update/upload' + (now.checked ? '?install=now' : ''), { method: 'POST', body: fd }); toast(L('Загружена версия ', 'Downloaded version ') + r.version); } catch (e) { toast(e.message); }
  });
  main.append(card(rows.map((r) => navRow('update', r.title, r.value, null)),
    navRow('sync', 'Проверить обновление сейчас', 'Запросить файл описания по адресу из настроек', async () => { try { const r = await api('/api/v1/update/check', { method: 'POST' }); toast(r.update ? L('Загружена версия ', 'Downloaded version ') + r.version : (r.error || 'Обновлений нет')); } catch (e) { toast(e.message); } }),
    navRow('upload', 'Загрузить APK', 'Новая версия этого приложения, подписанная тем же ключом', () => file.click()),
    navRow('download', 'Установить загруженное обновление', 'Полный режим ставит без вопросов, облегчённый спросит на экране', async () => { try { await api('/api/v1/update/install', { method: 'POST' }); toast('Установка…'); } catch (e) { toast(e.message); } })),
  h('label', { class: 'check' }, now, 'устанавливать сразу после загрузки'), file);
}

function deviceEditor(main) {
  main.append(card(
    navRow('download', 'Скачать настройки', 'Файл JSON для переноса на другой планшет. PIN и пароли в него не входят', () => { location.href = '/api/v1/config/export'; }),
    navRow('importExport', 'Загрузить настройки', 'Показать, что изменится, и применить', () => importDialog()),
    navRow('build', 'Архив диагностики', 'Состояние, настройки, журнал за 7 дней — для техподдержки', () => { location.href = '/api/v1/diagnostics'; })));
}

function importDialog() {
  dialog('Загрузить настройки', (d, close) => {
    const file = h('input', { type: 'file', accept: '.json' });
    const out = h('div');
    let text = '';
    file.addEventListener('change', async () => {
      text = await file.files[0].text();
      try {
        const r = await api('/api/v1/config/import', { method: 'POST', body: text, headers: { 'Content-Type': 'application/json' } });
        fill(out, h('p', {}, r.diff.length ? L('Изменится параметров: ', 'Settings that will change: ') + r.diff.length : 'Изменений нет'),
          h('div', { class: 'small mono' }, r.diff.slice(0, 30).map((x) => h('div', {}, `${state.meta.settingTitles[x.key] || x.key}: ${JSON.stringify(x.old)} → ${JSON.stringify(x.new)}`))));
      } catch (e) { fill(out, h('p', { class: 'error' }, e.message)); }
    });
    d.append(h('p', { class: 'muted small' }, 'Удалённый доступ и PIN при загрузке не меняются.'), file, out,
      h('div', { class: 'actions' }, h('button', { onclick: () => close() }, S.cancel), h('button', { class: 'primary', onclick: async () => {
        if (!text) return;
        try { const r = await api('/api/v1/config/import?apply=1', { method: 'POST', body: text, headers: { 'Content-Type': 'application/json' } }); toast(L('Применено: ', 'Applied: ') + r.applied.length); close(); route(); } catch (e) { toast(e.message); }
      } }, 'Применить')));
  });
}

function networkInfo(main) {
  main.append(card(navRow('wifi', 'Wi-Fi', sectionById('network').summary + L('. Подключиться к другой сети можно на самом планшете: Настройки → Сеть и управление → Wi-Fi.', '. To join another network, use the tablet itself: Settings → Network and control → Wi-Fi.'), null)));
}

// ------------------------------------------------------------------ status

async function status(main) {
  main.append(h('div', { class: 'page-head' }, h('h1', { class: 'grow' }, S.status)));
  const holder = h('div');
  main.append(holder);
  const open = new Set();
  async function refresh() {
    const st = await api('/api/v1/status');
    const s = st.state;
    const rows = st.blocks.flatMap((b) => b.rows);
    const attention = rows.filter((r) => r.state === 'problem' || r.state === 'warn');
    const mqtt = rows.find((r) => r.id === 'mqtt');
    const tiles = [
      ['security', 'Защита', !s.locked ? 'разблокирован' : (s.mode === 'full' ? 'полный режим' : 'облегчённый'), !s.locked || s.mode !== 'full' ? 'warn' : ''],
      [s.online ? 'wifi' : 'wifiOff', 'Сеть', s.online ? (s.ssid || 'подключено') : 'нет сети', s.online ? '' : 'bad'],
      [s.charging ? 'charging' : 'battery', 'Батарея', s.battery + '%' + (s.charging ? L(', заряжается', ', charging') : ''), s.battery <= 10 && !s.charging ? 'bad' : (s.battery <= 20 && !s.charging ? 'warn' : '')],
      ['screen', 'Экран', s.screensaver ? 'заставка' : (s.screenOn ? 'включён' : 'погашен'), ''],
      ['cloud', 'Связь', mqtt && mqtt.state === 'problem' ? 'ошибка MQTT' : L('веб-панель', 'web panel') + (mqtt && /подключено|connected/i.test(mqtt.value) ? L(' и Home Assistant', ' and Home Assistant') : ''), mqtt && mqtt.state === 'problem' ? 'bad' : ''],
      ['update', 'Версия', s.appVersion, ''],
    ];
    fill(holder, 
      h('div', { class: 'glance' }, tiles.map(([ic, k, v, kind]) => h('div', { class: 'tile ' + kind }, h('div', { class: 'k' }, icon(ic), k), h('div', { class: 'v' }, v)))),
      attention.length ? [groupLabel(S.attention), card(attention.map((r) => navRow(r.state === 'problem' ? 'error' : 'warning', r.title, r.value, null, r.state === 'problem' ? 'bad' : 'warn')))] : null,
      groupLabel(S.details),
      h('div', { class: 'stack' }, st.blocks.map((b) => {
        const worst = b.rows.some((r) => r.state === 'problem') ? 'problem' : b.rows.some((r) => r.state === 'warn') ? 'warn' : 'ok';
        const isOpen = open.has(b.title);
        return card(h('div', { class: 'collapse-head', onclick: () => { if (isOpen) open.delete(b.title); else open.add(b.title); refresh(); } },
          h('span', { class: 'dot ' + worst }), h('div', { class: 'grow' }, b.title), icon(isOpen ? 'expandLess' : 'expandMore')),
        isOpen ? h('div', { class: 'collapse-body' }, b.rows.map((r) => h('div', { class: 'kv' }, h('span', { class: 'dot ' + r.state }), h('div', {}, r.title), h('div', { class: 'v' }, r.value)))) : null);
      })));
  }
  await refresh();
  state.timers.push(setInterval(refresh, 5000));
}

// ------------------------------------------------------------------ log

function eventTitle(e) {
  const t = state.meta.events[e.code];
  if (e.code === 'page_error') return t + (e.message.includes(': ') ? ' (' + e.message.split(': ').pop() + ')' : '');
  return t || e.message;
}
function eventSubtitle(e) {
  const cat = state.meta.categories[e.category];
  const parts = [cat ? cat.title : e.category];
  const d = e.data || {};
  if (e.code === 'setting_changed' && d.key) parts.push((state.meta.settingTitles[d.key] || d.key) + (d.new ? ' → ' + String(d.new).replace(/^"|"$/g, '').slice(0, 60) : ''));
  else if (e.code === 'page_log') parts.push(e.message);
  else if (state.meta.events[e.code]) ['package', 'url', 'command', 'reason', 'ip'].forEach((k) => { if (d[k] && d[k] !== 'null') parts.push(d[k]); });
  return parts.join(' · ');
}
function dayLabel(ts) {
  const d = new Date(ts); const t = new Date(); const y = new Date(Date.now() - 86400000);
  const same = (a, b) => a.toDateString() === b.toDateString();
  if (same(d, t)) return S.today;
  if (same(d, y)) return S.yesterday;
  return d.toLocaleDateString(locale(), { day: 'numeric', month: 'long' });
}

async function log(main) {
  let level = '';
  let category = '';
  let text = '';
  const listEl = h('div');
  main.append(pageHead(S.log, null, null, h('button', { class: 'tonal', onclick: () => exportDialog(level, category) }, icon('download'), S.export)));
  const levelSeg = h('div');
  const q = h('input', { type: 'search', placeholder: S.search });
  const cat = h('select', {}, h('option', { value: '' }, S.allCats), Object.entries(state.meta.categories).map(([k, c]) => h('option', { value: k }, c.title)));
  main.append(h('div', { class: 'log-tools' }, levelSeg, h('div', { class: 'grow' }, q), h('div', {}, cat)), listEl);
  const drawSeg = () => fill(levelSeg, segmented([['', S.all], ['warning', S.important], ['problem', S.onlyProblems]], level, (v) => { level = v; drawSeg(); load(); }));
  drawSeg();
  let events = [];
  const open = new Set();
  function render() {
    let lastDay = '';
    const out = [];
    for (const e of events) {
      const day = dayLabel(e.ts);
      if (day !== lastDay) { out.push(h('div', { class: 'day' }, day)); lastDay = day; }
      const kind = e.level === 'problem' ? 'bad' : e.level === 'warning' ? 'warn' : '';
      const ic = e.level === 'problem' ? 'error' : e.level === 'warning' ? 'warning' : (state.meta.categories[e.category] ? state.meta.categories[e.category].icon : 'info');
      const isOpen = open.has(e.id);
      out.push(h('div', { class: 'ev' + (e.level === 'problem' ? ' problem' : ''), onclick: () => { if (isOpen) open.delete(e.id); else open.add(e.id); render(); } },
        badge(ic, kind, true),
        h('div', { class: 'grow' }, h('div', { class: 'title' }, eventTitle(e)), h('div', { class: 'desc' }, eventSubtitle(e)),
          isOpen ? h('div', { class: 'details' }, `${T(S.code)}: ${e.category}/${e.code}\n${T(S.source)}: ${e.source}\n${e.message}` + (e.data ? '\n' + JSON.stringify(e.data, null, 1).slice(0, 800) : '')) : null),
        h('div', { class: 'time' }, new Date(e.ts).toLocaleTimeString(locale()))));
    }
    fill(listEl, ...(out.length ? out : [h('p', { class: 'muted' }, S.noEntries)]));
  }
  async function load() {
    events = await api(`/api/v1/events?limit=500&level=${level}&category=${category}&q=${encodeURIComponent(text)}`);
    render();
  }
  cat.addEventListener('change', () => { category = cat.value; load(); });
  q.addEventListener('input', () => { clearTimeout(q.timer); q.timer = setTimeout(() => { text = q.value.trim(); load(); }, 300); });
  await load();
  const es = new EventSource('/api/v1/events/stream');
  es.addEventListener('event', (ev) => {
    const e = JSON.parse(ev.data);
    if (category && e.category !== category) return;
    if (level === 'problem' && e.level !== 'problem') return;
    if (level === 'warning' && e.level === 'info') return;
    if (text && !(eventTitle(e) + e.message).toLowerCase().includes(text.toLowerCase())) return;
    events.unshift(e); render();
  });
  state.streams.push(es);
}

function exportDialog(level, category) {
  dialog('Экспорт журнала', (d, close) => {
    let period = 7; let fmt = 'csv';
    const periodSeg = h('div'); const fmtSeg = h('div');
    const drawP = () => fill(periodSeg, segmented([[1, '24 часа'], [7, '7 дней'], [0, 'Весь журнал']], period, (v) => { period = v; drawP(); }));
    const drawF = () => fill(fmtSeg, segmented([['csv', 'Таблица (CSV, Excel)'], ['jsonl', 'Для техподдержки (JSON)']], fmt, (v) => { fmt = v; drawF(); }));
    drawP(); drawF();
    d.append(h('p', { class: 'muted' }, L('Файл скачается на этот компьютер.', 'The file downloads to this computer.') + (level || category ? L(' Учитываются фильтры журнала.', ' The log filters apply.') : '')),
      h('div', { class: 'stack' }, h('b', {}, 'За какой период'), periodSeg, h('b', {}, 'Формат'), fmtSeg),
      h('div', { class: 'actions' }, h('button', { onclick: () => close() }, S.close), h('button', { class: 'primary', onclick: () => {
        const since = period ? Date.now() - period * 86400000 : '';
        location.href = `/api/v1/events/export?format=${fmt}&since=${since}&level=${level}&category=${category}`;
        close();
      } }, icon('download'), 'Скачать')));
  });
}

// ------------------------------------------------------------------ technical log

async function techlog(main) {
  const box = h('div', { class: 'techlog' });
  let paused = false;
  const pauseBtn = h('button', { onclick: () => { paused = !paused; pauseBtn.lastChild.textContent = T(paused ? 'Продолжить' : 'Пауза'); } }, icon('eye'), h('span', {}, 'Пауза'));
  const verbose = (state.settings || await api('/api/v1/settings')).defs.find((x) => x.key === 'log.verbose');
  main.append(pageHead('Технический лог', 'terminal', null), h('p', { class: 'muted' }, 'Сообщения самого приложения и консоль страницы. Последние 5000 строк, хранятся только в памяти.'),
    h('div', { class: 'row' }, pauseBtn, h('div', { class: 'grow' }), h('span', {}, 'Подробно (на 1 час)'),
      switchEl(verbose.value, async (x) => { try { await patch({ 'log.verbose': x }); toast(S.saved); } catch (e) { toast(e.message); } })),
    h('div', { class: 'gap' }), box);
  const add = (l) => {
    if (paused) return;
    box.append(h('div', { class: l.level }, `${new Date(l.ts).toLocaleTimeString(locale())} ${l.level} ${l.tag}: ${l.message}`));
    while (box.childNodes.length > 3000) box.firstChild.remove();
    box.scrollTop = box.scrollHeight;
  };
  (await api('/api/v1/techlog')).forEach(add);
  const es = new EventSource('/api/v1/techlog/stream');
  es.addEventListener('line', (ev) => add(JSON.parse(ev.data)));
  state.streams.push(es);
}

// ------------------------------------------------------------------ statistics

async function stats(main) {
  const data = await api('/api/v1/stats?days=30');
  // Every one of the last 30 days, also those with nothing recorded (keys are yyyy-MM-dd, tablet time).
  const key = (d) => `${d.getFullYear()}-${String(d.getMonth() + 1).padStart(2, '0')}-${String(d.getDate()).padStart(2, '0')}`;
  const days = Array.from({ length: 30 }, (_, i) => new Date(Date.now() - (29 - i) * 86400000));
  const short = (d) => d.toLocaleDateString(locale(), { day: 'numeric', month: 'short' });
  main.append(pageHead(S.stats, 'chart', null, h('button', { class: 'tonal', onclick: () => { location.href = '/api/v1/stats/export?days=90'; } }, icon('download'), 'CSV за 90 дней')),
    h('p', { class: 'muted' }, 'Последние 30 дней. Наведите на столбик, чтобы увидеть число за день.'));
  const titles = { sessions: ['Посетители (сеансы)', 'touch'], touches: ['Касания', 'touch'], pageLoads: ['Загрузки страниц', 'globe'], pageErrors: ['Ошибки страниц', 'error'], reloads: ['Перезагрузки страниц', 'refresh'], motion: ['Срабатывания движения', 'eye'] };
  const summary = h('div', { class: 'glance' });
  const charts = h('div', { class: 'stack' });
  main.append(summary, groupLabel('По дням'), charts);
  for (const [k, [title, ic]] of Object.entries(titles)) {
    const values = days.map((d) => (data[key(d)] || {})[k] || 0);
    const max = Math.max(1, ...values);
    const total = values.reduce((a, b) => a + b, 0);
    summary.append(h('div', { class: 'tile' + (k === 'pageErrors' && total ? ' warn' : '') }, h('div', { class: 'k' }, icon(ic), title), h('div', { class: 'v' }, total)));
    const bars = h('div', { class: 'bars' }, values.map((v, i) => {
      const b = h('div', { title: `${short(days[i])}: ${v}`, class: v ? '' : 'zero' });
      b.style.height = (v ? Math.max(4, Math.round((v / max) * 100)) : 0) + '%';
      return b;
    }));
    charts.append(card(h('div', { class: 'chart-head' }, h('b', {}, title), h('span', { class: 'muted small' }, L(`всего ${total} · максимум ${Math.max(...values)} в день`, `total ${total} · at most ${Math.max(...values)} a day`))), bars,
      h('div', { class: 'chart-axis muted small' }, h('span', {}, short(days[0])), h('span', {}, S.today))));
  }
}

// ------------------------------------------------------------------ access: password, tokens, certificate

async function access(main) {
  main.append(pageHead(S.access, 'key', null));
  const tokensCard = h('div', { class: 'card' });
  const shown = h('div');
  main.append(groupLabel('Пароль этой панели'), card(navRow('password', 'Сменить пароль', 'Не короче 10 символов. После смены нужно войти заново', () => passwordDialog())),
    groupLabel('Токены API'), h('p', { class: 'muted small' }, 'Для скриптов и интеграций: read — только чтение, control — команды, admin — всё, включая настройки.'),
    tokensCard, shown,
    groupLabel('Вебхук оповещений'), card(navRow('key', 'Создать новый ключ подписи', 'Старый ключ перестанет работать', async () => {
      const r = await api('/api/v1/webhook/secret', { method: 'POST' });
      dialog('Ключ подписи вебхука', (d, close) => d.append(h('p', { class: 'muted' }, 'Скопируйте сейчас: он показывается один раз.'), h('div', { class: 'secret' }, r.secret), h('div', { class: 'actions' }, h('button', { class: 'primary', onclick: () => close() }, S.done))));
    })),
    groupLabel('Сертификат панели'), card(navRow('security', 'Загрузить свой сертификат', 'Файл PKCS#12 (.p12) вместо самоподписанного', () => certDialog())));
  async function load() {
    const list = await api('/api/v1/tokens');
    fill(tokensCard, ...list.map((t) => h('div', { class: 'tile-card' }, badge('key', null, true),
      h('div', { class: 'grow' }, h('div', {}, t.name), h('div', { class: 'muted small' }, `${t.level} · ${L('создан', 'created')} ${new Date(t.created).toLocaleDateString(locale())}` + (t.lastUsed ? ` · ${L('использован', 'last used')} ${new Date(t.lastUsed).toLocaleString(locale())}` : ''))),
      h('button', { class: 'icon-btn ghost danger', title: S.del, onclick: async () => { if (await confirmDialog('Удалить токен?', t.name, S.del, true)) { await api('/api/v1/tokens/' + t.id, { method: 'DELETE' }); load(); } } }, icon('delete')))),
    h('div', { class: 'nav-row', onclick: () => tokenDialog() }, badge('add'), h('div', { class: 'grow title' }, 'Новый токен')));
  }
  function tokenDialog() {
    dialog('Новый токен', (d, close) => {
      const name = h('input', { type: 'text', placeholder: 'Например: home-assistant' });
      let level = 'control';
      const seg = h('div');
      const draw = () => fill(seg, segmented([['read', 'read'], ['control', 'control'], ['admin', 'admin']], level, (v) => { level = v; draw(); }));
      draw();
      d.append(h('label', { class: 'field' }, h('span', {}, 'Название'), name), h('div', {}, h('div', { class: 'muted small' }, 'Уровень'), seg),
        h('div', { class: 'actions' }, h('button', { onclick: () => close() }, S.cancel), h('button', { class: 'primary', onclick: async () => {
          try {
            const r = await api('/api/v1/tokens', { method: 'POST', body: { name: name.value || 'token', level } });
            close(); load();
            dialog('Токен создан', (d2, c2) => d2.append(h('p', { class: 'muted' }, 'Скопируйте токен сейчас: он показывается один раз.'), h('div', { class: 'secret' }, r.token), h('div', { class: 'actions' }, h('button', { class: 'primary', onclick: () => c2() }, S.done))));
          } catch (e) { toast(e.message); }
        } }, 'Создать')));
    });
  }
  function passwordDialog() {
    dialog('Пароль панели', (d, close) => {
      const old = h('input', { type: 'password', autocomplete: 'current-password', placeholder: 'Текущий пароль' });
      const nw = h('input', { type: 'password', autocomplete: 'new-password', placeholder: 'Новый пароль, не короче 10 символов' });
      const err = h('div', { class: 'error' });
      d.append(old, h('div', { class: 'gap' }), nw, err, h('div', { class: 'actions' }, h('button', { onclick: () => close() }, S.cancel), h('button', { class: 'primary', onclick: async () => {
        try { await api('/api/v1/password', { method: 'POST', body: { old: old.value, new: nw.value } }); close(); toast('Пароль изменён'); showLogin(); } catch (e) { err.textContent = e.message; }
      } }, S.save)));
    });
  }
  function certDialog() {
    dialog('Свой сертификат', (d, close) => {
      const file = h('input', { type: 'file', accept: '.p12,.pfx' });
      const pw = h('input', { type: 'password', placeholder: 'Пароль файла' });
      d.append(file, h('div', { class: 'gap' }), pw, h('div', { class: 'actions' }, h('button', { onclick: () => close() }, S.cancel), h('button', { class: 'primary', onclick: async () => {
        if (!file.files[0]) return;
        const fd = new FormData(); fd.append('file', file.files[0], file.files[0].name); fd.append('password', pw.value);
        try { await api('/api/v1/tls', { method: 'POST', body: fd }); toast('Сертификат установлен, панель перезапускается'); close(); } catch (e) { toast(e.message); }
      } }, 'Загрузить')));
    });
  }
  load();
}

bindStatic();
boot();
