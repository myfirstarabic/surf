const fs = require('fs');
const path = require('path');
const vm = require('vm');

let pass = 0, fail = 0;
function ok(name, cond, detail) {
  if (cond) { pass++; console.log('PASS  ' + name); }
  else { fail++; console.log('FAIL  ' + name + ' :: ' + (detail || '')); }
}

function makeEl(tag) {
  const el = {
    tagName: tag.toUpperCase(),
    children: [],
    style: {},
    listeners: {},
    isConnected: true,
    offsetWidth: 110,
    textContent: '',
    attributes: {},
    setAttribute(k, v) { this.attributes[k] = v; },
    appendChild(c) { this.children.push(c); c.parent = this; return c; },
    addEventListener(type, fn) { (this.listeners[type] = this.listeners[type] || []).push(fn); },
    remove() { this.removed = true; },
    querySelectorAll(sel) { return []; },
    querySelector() { return null; },
    getBoundingClientRect() { return this.rect || { top: 0, left: 0, right: 300, bottom: 200, width: 300, height: 200 }; },
    click(ev) { (this.listeners.click || []).forEach((fn) => fn(ev || { preventDefault() {}, stopPropagation() {} })); }
  };
  return el;
}

function makeVideo(src, duration, rect) {
  const v = makeEl('video');
  v.src = src;
  v.currentSrc = src;
  v.duration = duration;
  v.rect = rect || { top: 100, left: 20, right: 420, bottom: 340, width: 400, height: 240 };
  return v;
}

const posted = [];
const videos = [
  makeVideo('https://cdn.example.com/movie.mp4', 5400),
  makeVideo('blob:https://site.example/abc', Infinity),
  makeVideo('https://drm.example.com/stream.mp4', 600)
];
videos[2].mediaKeys = {};

const doc = makeEl('body');
doc.querySelectorAll = (sel) => (sel === 'video' ? videos : []);
doc.createElement = (tag) => makeEl(tag);
doc.body = doc;
doc.documentElement = doc;
doc.title = 'فيلم';
doc.innerHTML = '<div data-src="https://cam.example.com/live/index.m3u8?token=abc123"></div>'
  + '<script>var other="https://cam.example.com/live/index.m3u8?token=abc123";</script>'
  + '<div data-mpd="https://cam.example.com/dash/manifest.mpd"></div>';

const win = {
  innerHeight: 800,
  location: { href: 'https://site.example/watch' },
  addEventListener() {},
  setInterval() {},
  document: doc
};
win.top = { location: { href: 'https://site.example/watch' }, document: { title: 'فيلم' } };
win.Android = { videoEvent(json) { posted.push(JSON.parse(json)); } };

const sandbox = { window: win, document: doc, location: win.location, setInterval: () => {}, console };
const ctx = vm.createContext(sandbox);
const src = fs.readFileSync(path.join(__dirname, '..', 'assets', 'page.js'), 'utf8');
vm.runInContext(src, ctx);

const found = posted.filter((p) => p.type === 'found');
ok('found event for each video', found.length === 3, 'got ' + found.length);
ok('direct url reported', found[0] && found[0].src === 'https://cdn.example.com/movie.mp4', JSON.stringify(found[0]));
ok('finite duration reported', found[0] && found[0].duration === 5400, String(found[0] && found[0].duration));
ok('live video reported as -1', found[1] && found[1].duration === -1, String(found[1] && found[1].duration));
ok('page url carried', found[0] && found[0].page === 'https://site.example/watch', String(found[0] && found[0].page));

const btn1 = videos[0].__vgBtn;
const wrap1 = videos[0].__vgWrap;
ok('button attached to first video', !!btn1 && !!wrap1, 'missing button');
ok('button starts as تحميل', btn1 && btn1.textContent === 'تحميل', btn1 && btn1.textContent);
ok('button positioned inside the player, top-right',
  wrap1 && wrap1.style.top === '110px' && wrap1.style.left === '300px',
  wrap1 && (wrap1.style.top + ' / ' + wrap1.style.left));
ok('button floats above the page', wrap1 && String(wrap1.style.zIndex).length >= 6, wrap1 && wrap1.style.zIndex);

btn1.click();
const action = posted.filter((p) => p.type === 'action').pop();
ok('tap posts an action for its own url', action && action.src === 'https://cdn.example.com/movie.mp4', JSON.stringify(action));
ok('action carries state', action && action.state === 'idle', JSON.stringify(action));

win.__vgSetLabel('https://cdn.example.com/movie.mp4', 'إيقاف ●', 'recording');
ok('label switches to stop', btn1.textContent === 'إيقاف ●', btn1.textContent);
ok('recording colour applied', btn1.style.borderColor === '#f87171', btn1.style.borderColor);
btn1.click();
const stopAction = posted.filter((p) => p.type === 'action').pop();
ok('second tap reports recording state', stopAction && stopAction.state === 'recording', JSON.stringify(stopAction));

const close1 = wrap1.children[1];
close1.click();
ok('dismiss removes the button', wrap1.removed === true, 'not removed');
const before = posted.length;
win.__vgScan();
const after = posted.length;
ok('dismissed video is not re-added', after === before && !videos[0].__vgWrap, 'rescan re-added it');

const btn2 = videos[1].__vgBtn;
ok('blob video gets its own button', !!btn2, 'missing');
win.__vgSetLabel('blob:https://site.example/abc', 'تسجيل', 'idle');
ok('per-src label only touches that button', btn2.textContent === 'تسجيل' && btn1.textContent === 'إيقاف ●',
  btn1.textContent + ' / ' + btn2.textContent);

const manifests = posted.filter((p) => p.type === 'manifest');
ok('manifest url found in page html',
  manifests.some((m) => m.src.indexOf('index.m3u8') >= 0), JSON.stringify(manifests));
ok('mpd url found too', manifests.some((m) => m.src.indexOf('manifest.mpd') >= 0),
  JSON.stringify(manifests));
ok('duplicate manifest posted once',
  manifests.filter((m) => m.src.indexOf('index.m3u8') >= 0).length === 1, JSON.stringify(manifests));
ok('drm video flagged', found[2] && found[2].drm === true, JSON.stringify(found[2]));
ok('non-drm video not flagged', found[0] && found[0].drm !== true, JSON.stringify(found[0]));

console.log('PAGE pass=' + pass + ' fail=' + fail);
process.exit(fail > 0 ? 1 : 0);
