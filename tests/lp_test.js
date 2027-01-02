// Tests the injected page scripts by extracting them from the Java sources and running them
// against a minimal fake DOM. No browser needed.
const fs = require('fs');
const path = require('path');

function extract(file, marker) {
  const s = fs.readFileSync(path.join(__dirname, '..', 'src', 'com', 'vidgrab', 'app', file), 'utf8');
  let i = s.indexOf(marker);
  if (i < 0) throw new Error('marker not found: ' + marker + ' in ' + file);
  i += marker.length;
  let buf = '';
  for (;;) {
    const m = /^\s*\+?\s*"/.exec(s.slice(i));
    if (!m) break;
    i += m[0].length;
    let lit = '';
    while (s[i] !== '"') {
      if (s[i] === '\\') { lit += s[i] + s[i + 1]; i += 2; } else { lit += s[i]; i += 1; }
    }
    i += 1;
    buf += lit;
    if (/^\s*;/.test(s.slice(i))) break;
  }
  return JSON.parse('"' + buf + '"');
}

function extractFromText(rest) {
  let i = 0, buf = '';
  for (;;) {
    const m = /^\s*\+?\s*"/.exec(rest.slice(i));
    if (!m) break;
    i += m[0].length;
    let lit = '';
    while (rest[i] !== '"') {
      if (rest[i] === '\\') { lit += rest[i] + rest[i + 1]; i += 2; } else { lit += rest[i]; i += 1; }
    }
    i += 1;
    buf += lit;
    if (/^\s*;/.test(rest.slice(i))) break;
  }
  return JSON.parse('"' + buf + '"');
}

function scanPageJs() {
  const s = fs.readFileSync(path.join(__dirname, '..', 'src', 'com', 'vidgrab', 'app', 'MainActivity.java'), 'utf8');
  const at = s.indexOf('private void scanPage');
  if (at < 0) throw new Error('scanPage not found');
  const marker = 'String js = ';
  const region = s.slice(at);
  const rel = region.indexOf(marker);
  if (rel < 0) throw new Error('scanPage js marker not found');
  return extractFromText(region.slice(rel + marker.length));
}

let pass = 0, fail = 0;
function check(name, cond, detail) {
  if (cond) { pass++; } else { fail++; console.log('FAIL ' + name + (detail ? ' — ' + detail : '')); }
}

// ---------------------------------------------------------------- long press
function runLongPress() {
  const handlers = {};
  const captured = [];
  const video = {
    tagName: 'VIDEO',
    currentSrc: 'https://cdn.example.com/v/clip.mp4',
    poster: 'https://cdn.example.com/v/cover.jpg',
    src: '',
    closest: () => null,
    querySelector: () => null,
    getBoundingClientRect: () => ({ left: 10, top: 20, width: 300, height: 200 }),
  };
  const img = {
    tagName: 'IMG',
    currentSrc: 'https://cdn.example.com/i/a.jpg',
    src: '',
    closest: () => null,
    querySelector: () => null,
    getBoundingClientRect: () => ({ left: 1, top: 2, width: 50, height: 40 }),
  };
  const div = { tagName: 'DIV', closest: () => null, querySelector: () => null };
  const document = {
    addEventListener: (t, fn) => { (handlers[t] = handlers[t] || []).push(fn); },
    querySelectorAll: () => [],
  };
  const sandbox = {
    document,
    window: { devicePixelRatio: 2.625 },
    Android: { longPress: (j) => captured.push(JSON.parse(j)) },
    setTimeout: () => 1,
    clearTimeout: () => {},
  };
  const code = extract('LongPressScript.java', 'public static final String JS =');
  new Function('document', 'window', 'Android', 'setTimeout', 'clearTimeout', code)
    .call(sandbox, document, sandbox.window, sandbox.Android, sandbox.setTimeout, sandbox.clearTimeout);

  const fire = (type, target) => {
    let prevented = false;
    const ev = { target, preventDefault: () => { prevented = true; }, stopPropagation: () => {} };
    (handlers[type] || []).forEach((fn) => fn(ev));
    return prevented;
  };

  check('LP hook installed', (handlers['contextmenu'] || []).length === 1);
  check('LP contextmenu on video prevented', fire('contextmenu', video) === true);
  check('LP reported one item', captured.length === 1, JSON.stringify(captured));
  const c = captured[0] || {};
  check('LP tag video', c.tag === 'video', c.tag);
  check('LP src', c.src === 'https://cdn.example.com/v/clip.mp4', c.src);
  check('LP poster', c.poster === 'https://cdn.example.com/v/cover.jpg', c.poster);
  check('LP rect w/h', c.w === 300 && c.h === 200, JSON.stringify([c.w, c.h]));
  check('LP dpr', c.dpr === 2.625, String(c.dpr));

  fire('contextmenu', img);
  check('LP image reported', captured.length === 2 && captured[1].tag === 'img', JSON.stringify(captured[1]));

  const prevented = fire('contextmenu', div);
  check('LP non-media not intercepted', prevented === false && captured.length === 2);
}

// ---------------------------------------------------------------- net hook
function runNetHook() {
  const captured = [];
  const listeners = {};
  function FakeXHR() {}
  FakeXHR.prototype.open = function () { return 'orig-open'; };
  const document = {
    addEventListener: (t, fn) => { (listeners[t] = listeners[t] || []).push(fn); },
    documentElement: {},
  };
  const window = {
    fetch: function () { return 'orig-fetch'; },
    XMLHttpRequest: FakeXHR,
    setAttribute: function () {},
  };
  class FakeMutationObserver { observe() { this.observed = true; } }
  const Android = { media: (j) => captured.push(...JSON.parse(j)) };
  const code = extract('NetHookScript.java', 'public static final String JS =');
  new Function('window', 'document', 'Android', 'XMLHttpRequest', 'MutationObserver', 'performance', code)
    .call(window, window, document, Android, FakeXHR, FakeMutationObserver, { getEntriesByType: () => [] });
  window.Android = Android;

  check('NET fetch still returns original', window.fetch() === 'orig-fetch');
  window.fetch('https://cdn.example.com/movie.mp4?t=1');
  check('NET fetch media captured', captured.includes('https://cdn.example.com/movie.mp4?t=1'), JSON.stringify(captured));
  const xhr = new FakeXHR();
  const r = xhr.open('GET', 'https://cdn.example.com/live/index.m3u8');
  check('NET xhr open returns original', r === 'orig-open');
  check('NET xhr media captured', captured.includes('https://cdn.example.com/live/index.m3u8'), JSON.stringify(captured));
  window.fetch('https://cdn.example.com/movie.mp4?t=1');
  check('NET dedupes', captured.filter((u) => u.includes('movie.mp4')).length === 1, JSON.stringify(captured));
  window.fetch('https://cdn.example.com/app.js');
  check('NET ignores non-media', !captured.some((u) => u.endsWith('.js')), JSON.stringify(captured));
}

// ---------------------------------------------------------------- page scan
function runScan() {
  const captured = [];
  const video = { tagName: 'VIDEO', currentSrc: 'https://cdn.example.com/page/video.mp4', src: '', getAttribute: () => null };
  const framed = { tagName: 'VIDEO', currentSrc: 'https://cdn.example.com/frame/inner.m3u8', src: '', getAttribute: () => null };
  const iframe = { contentDocument: { querySelectorAll: (sel) => (sel === 'video,audio,source' ? [framed] : []) } };
  const meta = { content: 'https://cdn.example.com/og/hero.mp4' };
  const ld = { textContent: '{"@type":"VideoObject","contentUrl":"https:\\/\\/cdn.example.com\\/ld\\/movie.mp4","name":"x"}' };
  const document = {
    querySelectorAll: (sel) => {
      if (sel === 'video,audio,source') return [video];
      if (sel === 'iframe') return [iframe];
      if (sel.indexOf('og:video') >= 0) return [meta];
      if (sel.indexOf('ld+json') >= 0) return [ld];
      return [];
    },
  };
  const window = { Android: { media: (j) => captured.push(...JSON.parse(j)) } };
  const performance = {
    getEntriesByType: () => [
      { name: 'https://cdn.example.com/perf/late.mp4' },
      { name: 'https://cdn.example.com/app.js' },
    ],
  };
  const code = scanPageJs();
  new Function('document', 'window', 'performance', 'Android', code)
    .call(window, document, window, performance, window.Android);

  const has = (u) => captured.includes(u);
  check('SCAN top document video', has('https://cdn.example.com/page/video.mp4'), JSON.stringify(captured));
  check('SCAN same-origin iframe video', has('https://cdn.example.com/frame/inner.m3u8'), JSON.stringify(captured));
  check('SCAN performance entry', has('https://cdn.example.com/perf/late.mp4'), JSON.stringify(captured));
  check('SCAN og:video', has('https://cdn.example.com/og/hero.mp4'), JSON.stringify(captured));
  check('SCAN json-ld contentUrl unescaped', has('https://cdn.example.com/ld/movie.mp4'), JSON.stringify(captured));
  check('SCAN ignores js', !captured.some((u) => u.endsWith('.js')), JSON.stringify(captured));
}

// ---------------------------------------------------------------- capture (SourceBuffer tap)
function runCapture() {
  const captured = [];
  function FakeSourceBuffer() {}
  FakeSourceBuffer.prototype.appendBuffer = function (buf) { this.last = buf; return 'ok'; };
  const MediaSource = function () {};
  MediaSource.prototype.addSourceBuffer = function () { return new FakeSourceBuffer(); };
  const window = { MediaSource, Android: { captureChunk: (b) => captured.push(b), pageScript: () => {} } };
  const btoa = (str) => Buffer.from(str, 'binary').toString('base64');
  const code = extract('CaptureScript.java', 'public static final String JS =');
  new Function('window', 'SourceBuffer', 'MediaSource', 'btoa', 'Uint8Array', 'Android', code)
    .call(window, window, FakeSourceBuffer, MediaSource, btoa, Uint8Array, window.Android);

  const sb = new FakeSourceBuffer();
  const bytes = new Uint8Array([0, 1, 2, 250, 255]);
  sb.appendBuffer(bytes);
  check('CAP silent when disarmed', captured.length === 0, JSON.stringify(captured));

  window.__vgCapOn = true;
  const r = sb.appendBuffer(bytes);
  check('CAP appendBuffer still returns original', r === 'ok', String(r));
  check('CAP chunk forwarded', captured.length === 1, JSON.stringify(captured));
  const decoded = Buffer.from(captured[0], 'base64');
  check('CAP bytes round-trip', decoded.length === 5 && decoded[3] === 250 && decoded[4] === 255,
        decoded.toString('hex'));

  const big = new Uint8Array(200000);
  for (let i = 0; i < big.length; i++) big[i] = i % 256;
  sb.appendBuffer(big);
  const bigDecoded = Buffer.from(captured[1], 'base64');
  check('CAP large chunk kept whole', bigDecoded.length === big.length, String(bigDecoded.length));
  check('CAP large chunk content', bigDecoded[199999] === (199999 % 256), String(bigDecoded[199999]));
}

// ---------------------------------------------------------------- page scan + overlay unblock
function runPageScan() {
  const media = [], notes = [], hidden = [];
  const video = {
    tagName: 'VIDEO',
    currentSrc: 'https://cdn.example.com/scan/clip.mp4',
    src: '',
    getAttribute: () => null,
    getBoundingClientRect: () => ({ left: 0, top: 0, width: 640, height: 360 }),
    parentElement: null,
  };
  const overlay = {
    paused: undefined,
    tagName: 'DIV',
    matches: () => false,
    querySelector: () => null,
    innerText: '',
    id: 'ad-cover',
    style: { setProperty: (k, v) => hidden.push(k + '=' + v) },
    parentElement: null,
  };
  const document = {
    documentElement: {},
    body: { tagName: 'BODY' },
    querySelectorAll: (sel) => (sel === 'video,audio,source' ? [video] : []),
    querySelector: (sel) => (sel === 'video' ? video : null),
    elementsFromPoint: () => [overlay, video],
    addEventListener: () => {},
  };
  const window = {
    Android: { media: (j) => media.push(...JSON.parse(j)), pageScript: (n) => notes.push(n) },
    addEventListener: () => {},
  };
  const performance = {
    getEntriesByType: () => [{ name: 'https://cdn.example.com/scan/late.mp4' }, { name: 'https://x/app.js' }],
  };
  const intervals = [];
  const ticks = [];
  const setInterval = (fn, ms) => { intervals.push(ms); ticks.push([ms, fn]); return 1; };
  const MutationObserver = function () { this.observe = () => {}; };
  const getComputedStyle = () => ({ position: 'fixed' });

  const code = extract('PageScanScript.java', 'public static final String JS =');
  new Function('window', 'document', 'performance', 'setInterval', 'MutationObserver',
               'getComputedStyle', 'Android', code)
    .call(window, window, document, performance, setInterval, MutationObserver, getComputedStyle,
          window.Android);

  check('SCAN2 reports video currentSrc', media.includes('https://cdn.example.com/scan/clip.mp4'), JSON.stringify(media));
  check('SCAN2 reports performance entry', media.includes('https://cdn.example.com/scan/late.mp4'), JSON.stringify(media));
  check('SCAN2 ignores non-media', !media.some((u) => u.endsWith('.js')), JSON.stringify(media));
  check('SCAN2 pings the bridge', notes.some((n) => n.startsWith('scan:')), JSON.stringify(notes));
  check('SCAN2 runs on an interval', intervals.includes(1500), JSON.stringify(intervals));
  ticks.filter(([ms]) => ms === 1000).forEach(([, fn]) => fn());
  check('SCAN2 names the overlay it hid', notes.some((n) => n.startsWith('overlay:DIV')), JSON.stringify(notes));
  check('SCAN2 makes the overlay click-through', hidden.some((h) => h.startsWith('pointer-events=none')), JSON.stringify(hidden));
  check('SCAN2 never blanks the element', !hidden.some((h) => h.startsWith('opacity')), JSON.stringify(hidden));

  // a playing video must be left completely alone
  video.paused = false;
  video.currentTime = 12;
  hidden.length = 0;
  ticks.filter(([ms]) => ms === 1000).forEach(([, fn]) => fn());
  check('SCAN2 leaves a playing video alone', hidden.length === 0, JSON.stringify(hidden));

  // per-site compatible mode disables it entirely
  video.paused = true;
  video.currentTime = 0;
  window.__vgCompat = true;
  hidden.length = 0;
  ticks.filter(([ms]) => ms === 1000).forEach(([, fn]) => fn());
  check('SCAN2 respects compatible mode', hidden.length === 0, JSON.stringify(hidden));
}

// ---------------------------------------------------------------- TikTok embedded JSON
function runTikTokJson() {
  const media = [];
  const B = String.fromCharCode(92);
  const raw = '{"item":{"video":{"playAddr":"https://v16-webapp-prime.us.tiktok.com/video/tos/x/play.mp4?k=1",'
    + '"downloadAddr":"https:' + B + '/' + B + '/v16m-webapp.tiktokcdn-us.com' + B + '/video' + B
    + '/tos' + B + '/y' + B + '/dl.mp4?a=2"}}}';
  const blobs = { __UNIVERSAL_DATA_FOR_REHYDRATION__: raw };
  const scripts = [{ type: 'application/json', textContent: JSON.stringify({ url_list: ['https://cdn.example.com/video/tos/z/clip.mp4'] }) }];
  const document = {
    documentElement: {},
    getElementById: (id) => (blobs[id] ? { textContent: blobs[id] } : null),
    querySelectorAll: (sel) => (sel === 'script' ? scripts : (sel === 'video,audio,source' ? [] : [])),
    querySelector: () => null,
    elementsFromPoint: () => [],
    addEventListener: () => {},
  };
  const window = {
    Android: { media: (j) => media.push(...JSON.parse(j)), pageScript: () => {} },
    addEventListener: () => {},
  };
  const location = { hostname: 'www.tiktok.com' };
  const performance = { getEntriesByType: () => [] };
  const setInterval = () => 1;
  const MutationObserver = function () { this.observe = () => {}; };
  const getComputedStyle = () => ({ position: 'fixed' });

  const code = extract('PageScanScript.java', 'public static final String JS =');
  new Function('window', 'document', 'performance', 'setInterval', 'MutationObserver',
               'getComputedStyle', 'Android', 'location', code)
    .call(window, window, document, performance, setInterval, MutationObserver, getComputedStyle,
          window.Android, location);

  check('TT playAddr found', media.includes('https://v16-webapp-prime.us.tiktok.com/video/tos/x/play.mp4?k=1'),
        JSON.stringify(media));
  check('TT escaped downloadAddr unescaped',
        media.some((u) => u === 'https://v16m-webapp.tiktokcdn-us.com/video/tos/y/dl.mp4?a=2'),
        JSON.stringify(media));
  check('TT json script url_list found',
        media.includes('https://cdn.example.com/video/tos/z/clip.mp4'), JSON.stringify(media));
  check('TT nothing on other hosts', (function () {
    const other = [];
    const w2 = { Android: { media: (j) => other.push(...JSON.parse(j)), pageScript: () => {} }, addEventListener: () => {} };
    new Function('window', 'document', 'performance', 'setInterval', 'MutationObserver',
                 'getComputedStyle', 'Android', 'location', code)
      .call(w2, w2, document, performance, setInterval, MutationObserver, getComputedStyle,
            w2.Android, { hostname: 'example.com' });
    return other.length === 0;
  })(), null);
}

runLongPress();
runNetHook();
runScan();
runCapture();
runPageScan();
runTikTokJson();
console.log('LP/NET/CAP/SCAN pass=' + pass + ' fail=' + fail);
process.exit(fail === 0 ? 0 : 1);
