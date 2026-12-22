/* Proskurnin TV site: language, time-of-day background, clock, screenshots from the
   build manifest, detail dialog and arrow-key (TV remote style) navigation. */
(() => {
  'use strict';
  const $ = (s, el = document) => el.querySelector(s);
  const $$ = (s, el = document) => [...el.querySelectorAll(s)];
  let data = {};
  try { data = JSON.parse($('#site-data').textContent || '{}'); } catch (e) { data = {}; }
  const screens = data.screens || {};
  const store = {
    get(k) { try { return localStorage.getItem(k); } catch (e) { return null; } },
    set(k, v) { try { localStorage.setItem(k, v); } catch (e) { /* private mode */ } },
  };

  // ── Language: saved choice > #en/#ru > browser (EN only without Russian) > RU ──
  const EN = {
    benefit0: "Start right away",
    why0: "Weather and rates load in the background",
    benefit1: "Your favourite apps",
    why1: "Keep your top six in the first row",
    benefit2: "Films for your mood",
    why2: "Ask for a recommendation by voice",
    benefit3: "Quiet evenings",
    why3: "Set a volume limit for the night",
    byAuthor: "Roman Proskurnin · creator",
    whyTitle: "Why I built Proskurnin TV",
    whyIntro: "The original home screen felt sluggish. I would press a button on the remote and wait for the TV to respond. That frustration is what started Proskurnin TV.",
    whyMore: "At first I just wanted to get to my favourite apps faster. Then I gave Sber and Xiaomi the same settings menu so I could find everything in the same place in the kitchen and the living room.",

    moreSleep: "Set up network sleep",
    moreSound: "Set up sound",
    moreMenu: "How Home works",
    newsLink: "What’s new in 1.74.8 ↓",
    newsTitle: "What’s new on Sber and Xiaomi",
    newsMenu0: "Switching TVs",
    newsMenu1: "Find your way around",
    newsMenu2: "Know where to adjust the sound on Sber? Follow the same steps on Xiaomi. All 16 settings are in the same order.",
    newsMenu3: "Change several settings in one visit. Each switch stays selected after you change it, and Back takes you up one level.",
    newsSound0: "When everyone else is asleep",
    newsSound1: "Keep movie night quiet",
    newsSound2: "Set a night volume limit once. During the hours you choose, the TV caps the volume even if you turned it all the way up earlier.",
    newsSound3: "YouTube and supported streaming apps can each remember a comfortable volume. Turn on app volume memory in Settings → Sound.",
    newsSleep0: "Going away",
    newsSleep1: "Let the TV shut down while you’re away",
    newsSleep2: "Keep Wi-Fi on overnight with the screen off. If you go away and the TV stays in network sleep for several days, the timer shuts it down completely.",
    newsSleep3: "In Sleep and power, set “Shut down after” to three days, for example. Only uninterrupted network sleep counts. If you wake the TV sooner, the next sleep starts a fresh countdown. Xiaomi needs a configured helper.",

    "t-tasks": "Task switcher",
    "t-tasks-s": "Jump back to a recent app",
    "t-tasks-d": "See up to 12 recent apps. Without usage access the list shows apps opened from the launcher. OK opens an app, \u2193 selects the stop button and \u2191 returns to the selected tile. Confirm a force stop in Android. The app disappears until you open it again.",
    "t-watch": "Watch history",
    "t-watch-s": "What did I watch last week?",
    "t-watch-d": "Open Movies \u2192 History. Asking about last week selects the previous calendar week. Filter local entries by service or date. Position and progress appear when the player reports them. Media sessions require optional notification access in Android. Manual marks are kept separately.",
    "t-stats": "TV status",
    "t-stats-s": "Check space for a new app",
    "t-stats-d": "The home screen shows total CPU use, RAM use and free storage. Xiaomi needs a separate CPU helper. The launcher releases memory in the background, pauses home screen updates during sleep and shrinks its poster cache when storage runs low. When monitoring is configured, the TV reports screen wake and sleep and sends a status update every five minutes while awake. These reports exclude viewing history.",
    "profileTag": "Sber and Xiaomi",
    "profileTitle": "Which buttons to use on your TV",
    "profileLead": "Settings are in the same places. To find a film with your remote, use the assistant button on Sber or the Mi button on Xiaomi.",
    "keys": "Remote",
    "stdHome": "Press Home to return to your apps. Press twice to see recent apps.",
    "stdKeys": "The assistant key opens film picks or voice chat. A custom Sber power menu is available.",
    "stdCPU": "If the TV feels slow, check processor usage on the home screen.",
    "uniHome": "Press Home to open Proskurnin. Hold it to return to Google recommendations.",
    "uniKeys": "Mi opens movie picks or voice chat. On Xiaomi 5925 with panel helper 1.2 or later, press Power for network standby when enabled, including 2- or 5-minute tests. The TV requests a pause if audio is playing. Hold Power for the Android menu.",
    "uniCPU": "You can check processor usage on the home screen here too. Xiaomi needs a separate helper to display it.",

    m1: 'Features', m2: 'Remote', m3: 'Releases', "m4": "Profiles", menu: 'Sections',
    "kicker": "Android TV · Sber and Xiaomi",
    "h1": "Your TV should play, <em>not keep you waiting.</em>",
    "lead": "A lightweight home screen for Android TV. Double-press Home to see your recent apps and pick the one you want.",
    cta1: 'Explore features', cta2: 'Source on GitHub ↗', 'cap-home': 'Proskurnin TV home screen',
    facts: 'Project in numbers', f1: 'launcher releases in the changelog', f2: 'days from the first experiments to the current version',
    f3: 'current version · remote <span id="f-remote">—</span>', f4: 'API keys inside the app — they live on the server',
    s1k: 'Home screen', "s1h": "What would you like to do?", "s1p": "Choose a tile to see how to use a feature and which TVs support it.",
    't-apps': 'Top six', 't-apps-s': 'Favourite apps in one row', "t-apps-d": "Pin up to six apps. Press ↓ to see all apps. Hold OK to move a tile, replace it or put it in “Other”. The launcher remembers the order.",
    't-other': '“Other”', 't-other-s': "Hide apps you rarely use", 't-other-d': 'System and rarely used apps go to “Other”: they stay installed and working but no longer clutter the lists. An app can be brought back from the same folder.',
    't-weather': 'Weather', 't-weather-s': "Check how recent the forecast is", 't-weather-d': 'Weather comes from Open-Meteo, falling back to wttr.in, each over its own route. It shows the provider’s data time, not the request time, so you can see how fresh it is.',
    't-rates': 'Rates', "t-rates-s": "See how rates changed this week", "t-rates-d": "Choose and reorder currency pairs in widget settings. The home screen shows rates, daily changes and a seven-day chart.",
    't-yt': 'YouTube', 't-yt-s': 'Subscribers and confetti', "t-yt-d": "A new public subscription triggers a nine-second celebration with a name, confetti and a channel QR code. The sound is optional. Live alerts require the channel owner to configure server access. The demo works offline.",
    "t-movies": "Movie search", "t-movies-s": "Film series in release order", "t-movies-d": "Try “Back to the Future” to see the films in release order. Narrow the search by part or year. The complete list requires server support for TMDB collections. Each film has a poster, synopsis, rating and search results across eight streaming services. The service determines playback access.",
    't-ai': 'AI chat', "t-ai-s": "Find a 90-minute comedy", "t-ai-d": "Ask for a comedy under 90 minutes, or specify a genre and mood. In conversation mode the microphone waits until the spoken reply ends. Replay the last answer without downloading it again. Back cancels the request. Voice features depend on the server and microphone support.",
    't-bg': 'Backgrounds', 't-bg-s': "Let the view change with the day", 't-bg-d': 'Browse thumbnails, check free space and set a storage limit from 20 to 200 MiB. Landscapes follow the time of day with a smooth transition: “Mountains and lakes” and “Sea” sets, a custom schedule or a fixed period. Use the remote to download, select or remove five free series from 24 Hour Wallpaper. Downloaded series work offline and change frames every two hours.',
    't-dream': 'Screensaver', 't-dream-s': 'Video without internet', 't-dream-d': 'The screensaver keeps up to five clips in a local cache (up to 300 MB) and refreshes them in the background, so it starts instantly and does not depend on the network.',
    "t-effects": "Sounds and effects", "t-effects-s": "Keep the volume down at night", "t-effects-d": "Keep the TV quiet when it wakes up by setting a wake-up volume limit in Settings → Sound. You can also choose quiet hours and a maximum volume. Save levels for YouTube and supported streaming apps. On compatible Sber TVs, try 30 seconds of dynamic range compression for quiet and loud scenes. Requires the Home service and TV speakers with a 0–100 scale. Open Appearance → Effects and sounds to mute home screen navigation clicks. You can also configure YouTube subscriber celebrations here.",
    't-power': 'Power', "t-power-s": "Shut down after days of sleep", "t-power-d": "To keep your TV connected to Wi-Fi with the screen off, open Settings → Sleep and power. On a configured Sber, hold Power to sleep with Wi-Fi and set an optional shutdown timer. Xiaomi nino 5925 requires a dedicated panel helper. Start the mode in Settings and press OK or Back to restore the picture. With helper 1.1, schedule a full shutdown after uninterrupted sleep, for example three days. Waking cancels the countdown. The Xiaomi Power button keeps its normal function. Android stays active and uses more energy in this mode.",
    't-home': 'Home button', "t-home-s": "Get back to your TV’s original home", "t-home-d": "Sber and Xiaomi list all 16 settings in the same order. Toggles keep focus. Back goes up one level. Home closes all settings and returns to Proskurnin. Press twice for the task switcher or hold for the stock home screen. Set the double-press interval from 250 to 500 ms in remote settings. The default is 350 ms. These shortcuts require the Home service.",
    't-speed': 'Connection and speed', 't-speed-s': "Check the connection when video stalls", 't-speed-d': 'After wake or startup, Wi-Fi or LAN progress fills from left to right below the top buttons. The time estimate uses the last five connections. Select another button to see its hint. Select the network icon to see download speed to the server. Successful results are saved for 30 minutes. Switching networks allows a new test right away. Press OK briefly to open network settings.',
    't-history': 'Release history', 't-history-s': 'What’s new in the launcher', 't-history-d': 'In Settings, press ↑ from the first item and select the version with OK. Use ↑ and ↓ to browse releases, newest first. The notes are in Russian and available offline.',
    't-boot': 'Boot', "t-boot-s": "Sber startup screen", "t-boot-d": "The customised Sber boots with a white PROSKURNIN TV SYSTEM screen and seven coloured squares. This is a separate firmware modification. Installing the launcher leaves Xiaomi’s boot screen intact.",
    s2k: 'Phone remote', s2h: "Type a film title on your phone", s2p: "Skip the on-screen keyboard. Scan the QR code on your TV to open the remote in your phone’s browser. There’s no app to install.",
    r1: "Control the TV over your home network without a cloud service.", r2: "You decide who gets access. Enter the code on the screen and approve the phone on your TV.",
    r3: "Launch apps, adjust the volume and send text to the active field on your TV.", r4: 'Voice is recorded only while you press, up to 30 seconds. You can fix the recognised phrase before sending.',
    r5: 'Three voice modes: “Let’s talk”, “Find a movie” and “Into the TV field”.',
    'cap-remote1': 'Buttons and quick launch', 'cap-remote2': 'Voice: the phrase can be edited',
    s3k: "Project history", s3h: "What changed in your version", s3p: "Select a release to see what’s new, what was tested on the TVs and which limitations remain.",
    p1: '<b>Keys stay on the server.</b> The app has no API keys at all: requests go through its own gateway.',
    p2: '<b>The UI never waits for the network.</b> Background, weather and rates load in the background and stop when the screen is hidden.',
    p3: '<b>Read first, change later.</b> Any change to the TV starts with read-only diagnostics and a copy of the original state.',
    p4: '<b>Tested means tested on the TV.</b> Emulation is never passed off as a check with the physical remote.',
    releases: 'Releases',
    s4k: 'Limits', "s4h": "What depends on the TV",
    "l1": "Both profiles are tested on Android 9. Button handling, voice input and access to system statistics depend on the TV firmware.",
    l2: 'The UI runs in Full HD and the 4K panel gets an upscaled picture. Real 4K is still being researched.',
    l3: 'An independent restart has been confirmed on the tested Sber. Repeated cycles and the menu action after the helper update still need checking.',
    "l4": "Streaming services determine playback access. Local records may cover only part of the account history.",
    s5k: 'Next', s5h: 'What is planned',
    "n1": "Test sleep and wake with both physical remotes.", "n2": "Track how fast streaming apps rebuild their caches.",
    n3: 'Test offline previews and wallpaper rotation on both TVs.', "n4": "Test Home gestures, returning from the switcher and CPU readings after a Xiaomi restart.",
    "n5": "Check playback progress across players and spoken responses on both TVs.",
    foot1: 'Proskurnin TV is a personal project for a home TV. <a class="nav" href="https://github.com/proskurnin/tv.proskurnin.com" target="_blank" rel="noopener">GitHub ↗</a> · <a class="nav" href="https://proskurnin.ru/" target="_blank" rel="noopener">proskurnin.ru ↗</a>',
    hint1: 'select', hint2: 'open', hint3: 'back', close: 'Back',
  };
  const META = {
    ru: { title: document.title, desc: $('meta[name="description"]').content },
    en: { title: 'Proskurnin TV — a home screen of my own for Android TV', desc: 'Proskurnin TV for Sber and Xiaomi. Double-press Home to switch apps, search viewing history, explore film series or use AI voice chat.' },
  };
  const ruText = new Map();
  $$('[data-t]').forEach((el) => ruText.set(el, el.innerHTML));
  const ruAria = new Map();
  $$('[data-t-aria]').forEach((el) => ruAria.set(el, el.getAttribute('aria-label')));

  function detectLang() {
    const saved = store.get('tv.lang');
    if (saved === 'ru' || saved === 'en') return saved;
    if (location.hash === '#en' || location.hash === '#ru') return location.hash.slice(1);
    const langs = (navigator.languages && navigator.languages.length ? navigator.languages : [navigator.language || '']).map((l) => String(l).toLowerCase());
    return langs.some((l) => l.startsWith('en')) && !langs.some((l) => l.startsWith('ru')) ? 'en' : 'ru';
  }
  let lang = detectLang();

  function applyLang() {
    document.documentElement.lang = lang;
    ruText.forEach((ru, el) => { const en = EN[el.dataset.t]; el.innerHTML = lang === 'en' && en ? en : ru; });
    ruAria.forEach((ru, el) => { el.setAttribute('aria-label', lang === 'en' ? (EN[el.dataset.tAria] || ru) : ru); });
    document.title = META[lang].title;
    $('meta[name="description"]').content = META[lang].desc;
    const btn = $('#lang');
    btn.textContent = lang === 'en' ? 'RU' : 'EN';
    btn.setAttribute('aria-label', lang === 'en' ? 'Русский' : 'English');
    renderFacts(); renderShots(); renderReleases(); renderCredit(); tick();
  }
  $('#lang').addEventListener('click', () => { lang = lang === 'en' ? 'ru' : 'en'; store.set('tv.lang', lang); applyLang(); });

  const T = (ru, en) => (lang === 'en' ? en : ru);

  // ── Facts from the changelog ──
  function renderFacts() {
    const s = data.stats || {};
    const set = (id, v) => { const el = $('#' + id); if (el && v !== undefined && v !== null && v !== '') el.textContent = v; };
    set('f-releases', s.releases); set('f-days', s.days); set('f-version', s.version); set('f-remote', s.remote);
  }

  // ── Background by time of day (same default hours as the launcher) ──
  const hours = Array.isArray(data.hours) && data.hours.length === 4 ? data.hours : [6, 11, 17, 22];
  const periodOf = (h) => (h >= hours[0] && h < hours[1] ? 'morning' : h >= hours[1] && h < hours[2] ? 'day' : h >= hours[2] && h < hours[3] ? 'evening' : 'night');
  let period = '';
  function renderBg() {
    const p = periodOf(new Date().getHours());
    if (p === period) return;
    period = p;
    const bg = (data.bg || {})[p];
    if (bg) $('.bg').style.backgroundImage = `url("${bg.src}")`;
    renderCredit();
  }
  function renderCredit() {
    const bg = (data.bg || {})[period];
    const el = $('#bg-credit');
    if (!bg || !el) return;
    const names = { morning: T('утро', 'morning'), day: T('день', 'day'), evening: T('вечер', 'evening'), night: T('ночь', 'night') };
    el.textContent = '';
    el.append(T('Фон сейчас', 'Background now'), ` (${names[period]}): `);
    const a = document.createElement('a');
    a.href = bg.source; a.target = '_blank'; a.rel = 'noopener'; a.className = 'nav'; a.textContent = bg.title;
    const l = document.createElement('a');
    l.href = bg.licenseUrl; l.target = '_blank'; l.rel = 'noopener license'; l.className = 'nav'; l.textContent = bg.license;
    el.append(a, ` — ${bg.author}, `, l, T(', затемнено', ', darkened'));
  }

  // ── Clock ──
  function tick() {
    const now = new Date();
    const loc = lang === 'en' ? 'en-GB' : 'ru-RU';
    const c = $('#clock');
    c.dateTime = now.toISOString();
    c.innerHTML = `${now.toLocaleTimeString(loc, { hour: '2-digit', minute: '2-digit' })}<small>${now.toLocaleDateString(loc, { weekday: 'short', day: 'numeric', month: 'short' })}</small>`;
    renderBg();
  }
  setInterval(tick, 15000);

  // ── Screenshots: real image when the manifest has it, otherwise an honest empty frame ──
  function shotNode(id) {
    const s = screens[id];
    if (s) {
      const img = document.createElement('img');
      img.src = s.src; img.width = s.w; img.height = s.h; img.loading = 'lazy'; img.decoding = 'async';
      if (s.srcSmall) { img.srcset = `${s.srcSmall} ${s.wSmall}w, ${s.src} ${s.w}w`; img.sizes = s.h > s.w ? '260px' : '(max-width: 900px) 100vw, 60vw'; }
      img.alt = s.title || '';
      return img;
    }
    const d = document.createElement('div');
    d.className = 'empty';
    d.innerHTML = '<span class="squares" aria-hidden="true"><i></i><i></i><i></i><i></i><i></i><i></i><i></i></span>';
    d.append(T('Снимок экрана появится скоро', 'Screenshot coming soon'));
    return d;
  }
  function renderShots() {
    $$('[data-shot]').forEach((el) => { el.replaceChildren(shotNode(el.dataset.shot)); });
  }

  // ── Releases strip (changelog text stays in Russian) ──
  const fmtDate = (iso) => (iso ? new Date(iso + 'T12:00:00').toLocaleDateString(lang === 'en' ? 'en-GB' : 'ru-RU', { day: 'numeric', month: 'long', year: 'numeric' }) : '');
  function renderReleases() {
    const box = $('#releases');
    if (!box) return;
    box.replaceChildren();
    const releases = data.releases || [];
    releases.slice().reverse().forEach((r, index) => {
      const i = releases.length - 1 - index;
      const b = document.createElement('button');
      b.type = 'button'; b.className = 'rel nav'; b.setAttribute('role', 'listitem'); b.dataset.rel = i;
      const v = document.createElement('span');
      v.className = 'v' + (r.version ? '' : ' word-v');
      v.textContent = r.version || r.title;
      const d = document.createElement('span'); d.className = 'd'; d.textContent = r.dateText || fmtDate(r.date);
      const p = document.createElement('p'); p.lang = 'ru'; p.textContent = r.items[0] || '';
      b.append(v, d, p);
      box.append(b);
    });
  }

  // ── Detail dialog ──
  const dlg = $('#dlg');
  let lastFocus = null;
  function openDialog(title, bodyNodes, shotId) {
    lastFocus = document.activeElement;
    $('#dlg-title').textContent = title;
    $('.dlg-text', dlg).replaceChildren(...bodyNodes);
    const box = $('.dlg-shot', dlg);
    box.replaceChildren(); box.className = 'dlg-shot';
    if (shotId) {
      const s = screens[shotId];
      const tall = shotId.startsWith('remote-') || (s && s.h > s.w);
      const scr = document.createElement('div');
      scr.className = 'screen' + (tall ? ' tall' : '');
      scr.append(shotNode(shotId));
      if (tall) {
        box.classList.add('phone-shot');
        const ph = document.createElement('div'); ph.className = 'phone';
        const fr = document.createElement('div'); fr.className = 'phone-frame';
        fr.append(scr); ph.append(fr); box.append(ph);
      } else box.append(scr);
    }
    dlg.showModal();
    $('#dlg-close').focus();
    $('.hint').classList.add('off');
  }
  dlg.addEventListener('close', () => { if (!dlg.open && lastFocus) lastFocus.focus({ preventScroll: true }); });
  dlg.addEventListener('click', (e) => { if (e.target === dlg) dlg.close(); });
  $('#dlg-close').addEventListener('click', () => dlg.close());

  function switcherDemo() {
    const box = document.createElement('div');
    box.className = 'switch-demo';
    const hint = document.createElement('p');
    hint.className = 'demo-hint';
    hint.textContent = T('Демо · Выберите карточку и нажмите ↓', 'Demo · Choose a tile and press ↓');
    const row = document.createElement('div');
    const stop = document.createElement('button');
    stop.className = 'nav demo-stop';
    const reset = document.createElement('button');
    reset.className = 'nav demo-reset';
    reset.textContent = T('Показать все карточки', 'Reset demo');
    reset.hidden = true;
    reset.onclick = () => {
      const fresh = switcherDemo();
      box.replaceWith(fresh);
      $('[aria-pressed="true"]', fresh).focus();
    };
    const note = document.createElement('p');
    note.setAttribute('role', 'status');
    note.textContent = T('Пример работает только на этой странице.', 'This example runs only on this page.');
    let selected;
    function pick(button) {
      if (selected) selected.setAttribute('aria-pressed', 'false');
      selected = button;
      button.setAttribute('aria-pressed', 'true');
      stop.textContent = T('Остановить «' + button.textContent + '»…', 'Stop ' + button.textContent + '…');
    }
    for (const label of [T('Кино', 'Movies'), T('Музыка', 'Music'), T('Спорт', 'Sports')]) {
      const button = document.createElement('button');
      button.className = 'nav';
      button.textContent = label;
      button.setAttribute('aria-pressed', 'false');
      button.onfocus = () => pick(button);
      button.onclick = () => { pick(button); stop.focus(); };
      row.append(button);
    }
    pick(row.children[1]);
    stop.onclick = () => {
      const name = selected.textContent;
      const next = selected.nextElementSibling || selected.previousElementSibling;
      selected.remove();
      reset.hidden = false;
      note.textContent = T('«' + name + '» скрыто в демо. На ТВ остановку подтверждают в Android.',
        name + ' hidden in this demo. On TV you confirm the stop in Android.');
      stop.hidden = !next;
      if (!next) hint.textContent = T('Демо · Список пуст', 'Demo · No recent apps');
      (next || reset).focus();
    };
    box.addEventListener('keydown', (e) => {
      if (e.target === selected && e.key === 'ArrowRight') (selected.nextElementSibling || selected).focus();
      else if (e.target === selected && e.key === 'ArrowLeft') (selected.previousElementSibling || selected).focus();
      else if (e.target === selected && e.key === 'ArrowDown') stop.focus();
      else if (e.target === stop && e.key === 'ArrowUp') selected.focus();
      else return;
      e.preventDefault();
      e.stopPropagation();
    });
    box.append(hint, row, stop, note, reset);
    return box;
  }

  $$('[data-feature]').forEach((button) => {
    button.addEventListener('click', () => {
      $('.tile[data-f="' + button.dataset.feature + '"]').click();
    });
  });
  $$('.tile').forEach((t) => t.addEventListener('click', () => {
    const p = document.createElement('p');
    p.innerHTML = $('.more', t).innerHTML;
    const demo = t.dataset.f === 'tasks' ? switcherDemo() : null;
    openDialog($('b', t).textContent, demo ? [demo, p] : [p], t.dataset.shotId);
    if (demo) $$('button', demo)[1].focus();
  }));
  $('#releases').addEventListener('click', (e) => {
    const b = e.target.closest('.rel');
    if (!b) return;
    const r = (data.releases || [])[+b.dataset.rel];
    if (!r) return;
    const ul = document.createElement('ul'); ul.lang = 'ru';
    r.items.forEach((t) => { const li = document.createElement('li'); li.textContent = t; ul.append(li); });
    const nodes = [ul];
    const meta = document.createElement('p'); meta.className = 'note';
    meta.textContent = [r.dateText || fmtDate(r.date), lang === 'en' ? 'Release notes are kept in Russian.' : ''].filter(Boolean).join(' · ');
    nodes.push(meta);
    openDialog(r.version ? `Proskurnin TV ${r.version}` : r.title, nodes, null);
  });

  // ── Arrow keys: spatial navigation between focusable things, like a TV launcher ──
  const SEL = '.nav, .tile, .rel';
  const visible = (el) => { const r = el.getBoundingClientRect(); return r.width > 0 && r.height > 0 && getComputedStyle(el).visibility !== 'hidden'; };
  function candidates() {
    const scope = dlg.open ? dlg : document;
    return $$(SEL, scope).filter((el) => visible(el) && (dlg.open || !dlg.contains(el)));
  }
  function move(dir) {
    const items = candidates();
    if (!items.length) return;
    const cur = items.includes(document.activeElement) ? document.activeElement : null;
    if (!cur) {
      const inView = items.find((el) => { const r = el.getBoundingClientRect(); return r.top >= 60 && r.bottom <= innerHeight; });
      (inView || items[0]).focus();
      return;
    }
    const a = cur.getBoundingClientRect();
    const ax = a.left + a.width / 2, ay = a.top + a.height / 2;
    let best = null, bestScore = Infinity;
    for (const el of items) {
      if (el === cur) continue;
      const b = el.getBoundingClientRect();
      const bx = b.left + b.width / 2, by = b.top + b.height / 2;
      const dx = bx - ax, dy = by - ay;
      let along, cross;
      if (dir === 'ArrowRight') { if (b.left < a.right - 4 || dx <= 0) continue; along = b.left - a.right; cross = Math.abs(dy); }
      else if (dir === 'ArrowLeft') { if (b.right > a.left + 4 || dx >= 0) continue; along = a.left - b.right; cross = Math.abs(dy); }
      else if (dir === 'ArrowDown') { if (b.top < a.bottom - 4 || dy <= 0) continue; along = b.top - a.bottom; cross = Math.abs(dx); }
      else { if (b.bottom > a.top + 4 || dy >= 0) continue; along = a.top - b.bottom; cross = Math.abs(dx); }
      const score = Math.max(0, along) + cross * 2;
      if (score < bestScore) { bestScore = score; best = el; }
    }
    if (best) {
      best.focus({ preventScroll: true });
      best.scrollIntoView({ block: 'nearest', inline: 'nearest', behavior: matchMedia('(prefers-reduced-motion: reduce)').matches ? 'auto' : 'smooth' });
      const r = best.getBoundingClientRect();
      if (r.top < 80 || r.bottom > innerHeight - 60) best.scrollIntoView({ block: 'center', behavior: 'auto' });
    }
  }
  document.addEventListener('keydown', (e) => {
    if (e.altKey || e.ctrlKey || e.metaKey) return;
    const tag = (document.activeElement && document.activeElement.tagName) || '';
    if (tag === 'INPUT' || tag === 'TEXTAREA') return;
    if (['ArrowUp', 'ArrowDown', 'ArrowLeft', 'ArrowRight'].includes(e.key)) {
      e.preventDefault();
      move(e.key);
      $('.hint').classList.add('off');
    } else if (e.key === 'Backspace' && dlg.open) {
      e.preventDefault(); dlg.close();
    }
  });

  applyLang();
  const hintBar = $('.hint');
  new IntersectionObserver(([entry]) => {
    hintBar.style.visibility = entry.isIntersecting ? 'hidden' : 'visible';
  }).observe($('.benefits'));
  setTimeout(() => $('.hint').classList.add('off'), 12000);
})();
