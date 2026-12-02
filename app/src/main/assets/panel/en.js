'use strict';
// English texts of the web panel. app.js is written in Russian; when the tablet's language is
// English, every Russian UI string is looked up here (see T() in app.js). A string missing here
// stays in Russian, so add new ones together with the Russian text.

const EN = {
  // navigation and common words
  'Пароль веб-панели': 'Web panel password', 'Войти': 'Sign in', 'Выйти': 'Sign out', 'Тема': 'Theme',
  'Обзор': 'Overview', 'Настройки': 'Settings', 'Статус': 'Status', 'Журнал': 'Log', 'Тех. лог': 'Tech log', 'Статистика': 'Statistics', 'Доступ': 'Access',
  'Всё в порядке': 'All good', 'Есть проблемы': 'Problems', 'Работает, есть замечания': 'Working, with notes', 'Требует внимания': 'Needs attention',
  'Действия': 'Actions', 'Частые настройки': 'Frequent settings', 'Подробно': 'Details', 'Основное': 'Essentials', 'Дополнительные разделы': 'More sections',
  'Браузер, блокировка, оповещения, обновления и другое': 'Browser, lockdown, alerts, updates and more', 'Найти настройку': 'Find a setting', 'Ничего не найдено': 'Nothing found',
  'Ещё параметров: ': 'More settings: ', 'Назад': 'Back', 'Сохранить': 'Save', 'Отмена': 'Cancel', 'Закрыть': 'Close', 'Удалить': 'Delete', 'Добавить': 'Add',
  'Сохранено': 'Saved', 'Только в полном режиме': 'Full mode only', 'Только в облегчённом режиме': 'Light mode only', 'да': 'yes', 'нет': 'no',
  'Подтвердить': 'Confirm', 'Готово': 'Done', 'Поиск': 'Search', 'Все разделы': 'All sections', 'Все': 'All', 'Важные': 'Important', 'Проблемы': 'Problems',
  'Экспорт': 'Export', 'Сегодня': 'Today', 'Вчера': 'Yesterday', 'Записей нет': 'No entries', 'Код': 'Code', 'Источник': 'Source', 'Параметры': 'Settings',
  'с': 's', 'Скачать': 'Download', 'Загрузить': 'Upload', 'Создать': 'Create', 'Название': 'Name', 'Уровень': 'Level', 'Применить': 'Apply', 'Отменить': 'Discard',

  // sign-in
  'Пароль панели не задан. Задайте его на планшете: Настройки → Удалённый доступ.': 'No panel password yet. Set it on the tablet: Settings → Remote access.',
  'Неверный пароль': 'Wrong password', 'Полный режим': 'Full mode', 'Облегчённый режим': 'Light mode',

  // overview
  'Включить киоск снова': 'Lock the kiosk again', 'Администратор разблокировал планшет на планшете. Вернуть блокировку сейчас.': 'An administrator unlocked the tablet on the device. Lock it again now.',
  'Киоск заблокирован': 'Kiosk locked',
  'Обновить страницу': 'Reload page', 'Загрузить сайт заново, если он завис или показывает старое.': 'Load the site again if it froze or shows old content.', 'Страница обновляется': 'Reloading',
  'Начать заново для следующего посетителя': 'Start over for the next visitor', 'Стереть всё, что ввёл посетитель, и вернуться к началу: к плиткам или к первой странице сайта.': 'Erase what the visitor entered and go back to the beginning: the tiles or the site’s first page.', 'Сеанс сброшен': 'Session reset',
  'Погасить экран': 'Turn screen off', 'В полном режиме экран гаснет сразу; в облегчённом — затемняется.': 'In full mode the screen goes off at once; in light mode it dims.', 'Экран погашен': 'Screen off',
  'Включить экран': 'Turn screen on', 'Разбудить планшет. Если он спит от батареи, команда до него не дойдёт.': 'Wake the tablet. If it sleeps on battery, the command will not reach it.', 'Экран включён': 'Screen on',
  'Остановить заставку': 'Stop screensaver', 'Вернуть на экран сайт или приложение.': 'Bring the site or app back.', 'Заставка остановлена': 'Screensaver stopped',
  'Запустить заставку': 'Start screensaver', 'Показать заставку прямо сейчас.': 'Show the screensaver right now.', 'Заставка запущена': 'Screensaver started',
  'Снять режим обслуживания': 'End maintenance', 'Посетители снова могут пользоваться планшетом.': 'Visitors can use the tablet again.', 'Обслуживание снято': 'Maintenance ended',
  'Режим обслуживания': 'Maintenance mode', 'Закрыть экран надписью «Идёт обслуживание» и запретить касания.': 'Cover the screen with “Under maintenance” and block touches.', 'Режим обслуживания включён': 'Maintenance mode on',
  'Перезапустить киоск': 'Restart kiosk', 'Приложение закроется и откроется снова через пару секунд.': 'The app closes and opens again in a couple of seconds.',
  'Перезапустить киоск?': 'Restart the kiosk?', 'Панель на несколько секунд потеряет связь с планшетом.': 'The panel will lose the tablet for a few seconds.', 'Перезапустить': 'Restart', 'Перезапуск…': 'Restarting…',
  'Перезагрузить планшет': 'Reboot tablet', 'Планшет выключится и включится, киоск откроется сам.': 'The tablet turns off and on; the kiosk opens by itself.',
  'Перезагрузить планшет?': 'Reboot the tablet?', 'Около минуты планшет будет недоступен.': 'The tablet will be unreachable for about a minute.', 'Перезагрузить': 'Reboot', 'Перезагрузка…': 'Rebooting…',
  'Сообщение и адрес': 'Message and address', 'Например: «Перерыв 10 минут»': 'For example: “Back in 10 minutes”', 'Сообщение на экран': 'Message on screen',
  'Текст поверх всего экрана планшета.': 'Text over the whole tablet screen.', 'с кнопкой «Закрыть»': 'with a “Close” button', 'скрыть через': 'hide after', 'с (0 — не скрывать)': 's (0 — keep)',
  'Сообщение показано': 'Message shown', 'Показать': 'Show', 'Сообщение скрыто': 'Message hidden', 'Скрыть': 'Hide',
  'Открыть адрес': 'Open address', 'Только адреса из списка разрешённых.': 'Only addresses from the allow list.', 'Открывается': 'Opening', 'Открыть': 'Open',
  'Что показывает киоск': 'What the kiosk shows', 'Выход и PIN': 'Exit and PIN', 'Экран планшета': 'Tablet screen', 'Снимок экрана планшета': 'Tablet screenshot', 'Обновить снимок': 'Refresh screenshot',
  'Снимок недоступен: экран погашен или открыто другое приложение': 'No screenshot: the screen is off or another app is open',

  // settings
  'по одному в строке': 'one per line',
  'Одна плитка открывается сразу на весь экран. Если плиток несколько, посетитель видит домашний экран и выбирает сам.': 'A single tile opens full screen at once. With several tiles the visitor sees a home screen and picks one.',
  'Добавить сайт': 'Add website', 'Адрес в интернете': 'An address on the internet', 'Добавить приложение': 'Add app', 'Установленное на планшете': 'Installed on the tablet',
  'Плитки': 'Tiles', 'Пока ничего не выбрано': 'Nothing chosen yet', 'Есть несохранённые изменения': 'Unsaved changes', 'Выше': 'Up', 'Ниже': 'Down',
  'Сайт': 'Website', 'Новый сайт': 'New website', 'Адрес сайта': 'Website address', 'Название на плитке (можно оставить пустым)': 'Title on the tile (may be empty)',
  'Иконка сайта': 'Site icon', 'Открываю сайт с планшета…': 'Opening the site from the tablet…', 'Сайт открывается': 'The site opens',
  'Название и иконка взяты с сайта': 'Name and icon taken from the site', 'Иконки у сайта нет — будет значок глобуса': 'The site has no icon — a globe will be shown',
  'Не удалось открыть сайт с планшета': 'Could not open the site from the tablet', 'Название на плитке': 'Name on the tile',
  'Подставляется с сайта; можно изменить': 'Taken from the site; you can change it',
  'Сайт без https — киоск открывает такие только в локальной сети': 'The site has no https — the kiosk opens such sites only on the local network',
  'Сайт работает по http (без шифрования)': 'The site uses plain http (no encryption)',
  'Сайт работает только по http — при сохранении киоск разрешит HTTP в локальной сети': 'The site only works on http — saving will allow HTTP on the local network',
  'Проверьте адрес: например https://example.com': 'Check the address, for example https://example.com', 'Выберите приложение': 'Choose an app',
  'Чтобы открыть панель администратора на планшете, сделайте любой из включённых жестов и введите PIN. Посетители о жестах не знают.': 'To open the admin panel on the tablet, make any of the enabled gestures and enter the PIN. Visitors do not know the gestures.',
  'Изменили жест — проверьте его на планшете.': 'Changed a gesture? Try it on the tablet.',
  'На планшете изменения жеста сохраняются только после проверки. Здесь они сохраняются сразу, поэтому сначала убедитесь, что новый жест у вас получается; если что-то не так, исправьте его здесь же.': 'On the tablet a gesture change is saved only after a test. Here it is saved at once, so make sure the new gesture works for you; if it does not, fix it here.',
  'Быстрые касания в углу': 'Quick taps in a corner', 'Несколько быстрых касаний в одном углу экрана': 'Several quick taps in one corner of the screen', 'Угол': 'Corner',
  'Сколько касаний': 'Number of taps', 'Успеть за': 'Within', 'Удержание пальца в углу': 'Hold a finger in a corner', 'Прижать палец в углу и не двигать': 'Press a finger in the corner and keep it still',
  'Сколько держать': 'Hold for', 'Серия смахиваний': 'Series of swipes', 'Провести по экрану несколько раз подряд. Работает на экранах киоска, но не внутри приложений с плиток': 'Swipe across the screen several times in a row. Works on the kiosk screens, not inside apps from tiles',
  'Куда вести палец': 'Direction', 'влево': 'left', 'вправо': 'right', 'вверх': 'up', 'вниз': 'down', 'Сколькими пальцами одновременно': 'Fingers at once',
  'Одним пальцем посетители листают страницу, поэтому жест лучше делать двумя пальцами: так он не сработает случайно.': 'Visitors scroll with one finger, so a two-finger gesture is safer: it will not fire by accident.',
  '1 палец': '1 finger', '2 пальца': '2 fingers', '3 пальца': '3 fingers', 'Сколько раз провести': 'Number of swipes',
  'Сменить PIN': 'Change PIN', '4–12 цифр, не 1111 и не 1234': '4–12 digits, not 1111 or 1234', 'Закрывать ввод PIN через': 'Close the PIN prompt after',
  'Новый PIN': 'New PIN', '4–12 цифр': '4–12 digits', 'Повторите PIN': 'Repeat the PIN', 'PIN не совпадает': 'PINs do not match', 'PIN изменён': 'PIN changed',
  'Перетащите картинки или видео сюда или нажмите, чтобы выбрать': 'Drop pictures or videos here, or click to choose', 'JPEG, PNG, WebP, MP4 или ZIP с ними': 'JPEG, PNG, WebP, MP4 or a ZIP of them',
  'Картинки и видео заставки': 'Screensaver pictures and videos', 'видео': 'video', 'картинка': 'picture', 'в слайдах': 'in slides', 'Удалить файл?': 'Delete the file?', 'Файлов пока нет': 'No files yet',
  'Состояние': 'State', 'Пароль брокера': 'Broker password', 'Задать или сменить пароль для подключения к MQTT': 'Set or change the password for MQTT', 'Пароль брокера MQTT': 'MQTT broker password',
  'Пароль этой панели': 'This panel’s password', 'Сменить пароль входа': 'Change the sign-in password', 'Токены API': 'API tokens', 'Ключи для скриптов и Home Assistant': 'Keys for scripts and Home Assistant',
  'Проверить обновление сейчас': 'Check for an update now', 'Запросить файл описания по адресу из настроек': 'Fetch the manifest from the address in the settings', 'Обновлений нет': 'No updates',
  'Загрузить APK': 'Upload APK', 'Новая версия этого приложения, подписанная тем же ключом': 'A new version of this app, signed with the same key',
  'Установить загруженное обновление': 'Install the downloaded update', 'Полный режим ставит без вопросов, облегчённый спросит на экране': 'Full mode installs silently; light mode asks on the screen',
  'Установка…': 'Installing…', 'устанавливать сразу после загрузки': 'install right after upload',
  'Скачать настройки': 'Download settings', 'Файл JSON для переноса на другой планшет. PIN и пароли в него не входят': 'A JSON file to move to another tablet. PIN and passwords are not included',
  'Загрузить настройки': 'Upload settings', 'Показать, что изменится, и применить': 'See what changes, then apply', 'Архив диагностики': 'Diagnostics archive',
  'Состояние, настройки, журнал за 7 дней — для техподдержки': 'State, settings and 7 days of log, for support', 'Изменений нет': 'No changes',
  'Удалённый доступ и PIN при загрузке не меняются.': 'Remote access and the PIN are never changed by an upload.',

  // status
  'Защита': 'Protection', 'разблокирован': 'unlocked', 'полный режим': 'full mode', 'облегчённый': 'light mode', 'Сеть': 'Network', 'подключено': 'connected', 'нет сети': 'offline',
  'Батарея': 'Battery', 'Экран': 'Screen', 'заставка': 'screensaver', 'включён': 'on', 'погашен': 'off', 'Связь': 'Remote', 'ошибка MQTT': 'MQTT error', 'Версия': 'Version',

  // log
  'Экспорт журнала': 'Export log', '24 часа': '24 hours', '7 дней': '7 days', 'Весь журнал': 'Whole log', 'Таблица (CSV, Excel)': 'Table (CSV, Excel)', 'Для техподдержки (JSON)': 'For support (JSON)',
  'За какой период': 'Period', 'Формат': 'Format',

  // tech log, statistics
  'Продолжить': 'Resume', 'Пауза': 'Pause', 'Технический лог': 'Technical log',
  'Сообщения самого приложения и консоль страницы. Последние 5000 строк, хранятся только в памяти.': 'Messages of the app itself and the page console. Last 5000 lines, kept in memory only.',
  'Подробно (на 1 час)': 'Verbose (for 1 hour)', 'CSV за 90 дней': 'CSV for 90 days', 'Последние 30 дней. Наведите на столбик, чтобы увидеть число за день.': 'Last 30 days. Hover over a bar to see the day’s number.',
  'Посетители (сеансы)': 'Visitors (sessions)', 'Касания': 'Touches', 'Загрузки страниц': 'Page loads', 'Ошибки страниц': 'Page errors', 'Перезагрузки страниц': 'Page reloads',
  'Срабатывания движения': 'Motion triggers', 'По дням': 'By day',

  // access
  'Сменить пароль': 'Change password', 'Не короче 10 символов. После смены нужно войти заново': 'At least 10 characters. You sign in again after the change',
  'Для скриптов и интеграций: read — только чтение, control — команды, admin — всё, включая настройки.': 'For scripts and integrations: read — read only, control — commands, admin — everything including settings.',
  'Вебхук оповещений': 'Alert webhook', 'Создать новый ключ подписи': 'Create a new signing key', 'Старый ключ перестанет работать': 'The old key stops working',
  'Ключ подписи вебхука': 'Webhook signing key', 'Скопируйте сейчас: он показывается один раз.': 'Copy it now: it is shown only once.',
  'Сертификат панели': 'Panel certificate', 'Загрузить свой сертификат': 'Upload your own certificate', 'Файл PKCS#12 (.p12) вместо самоподписанного': 'A PKCS#12 (.p12) file instead of the self-signed one',
  'Удалить токен?': 'Delete the token?', 'Новый токен': 'New token', 'Например: home-assistant': 'For example: home-assistant', 'Токен создан': 'Token created',
  'Скопируйте токен сейчас: он показывается один раз.': 'Copy the token now: it is shown only once.', 'Пароль панели': 'Panel password', 'Текущий пароль': 'Current password',
  'Новый пароль, не короче 10 символов': 'New password, at least 10 characters', 'Пароль изменён': 'Password changed', 'Свой сертификат': 'Own certificate', 'Пароль файла': 'File password',
  'Сертификат установлен, панель перезапускается': 'Certificate installed, the panel restarts',
  'Язык панели': 'Panel language',
};
