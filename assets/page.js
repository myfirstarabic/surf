(function () {
  if (window.__vgInstalled) { try { window.__vgScan(); } catch (e) {} return; }
  window.__vgInstalled = true;

  var Z = 2147483000;
  var dismissed = window.__vgDismissed || (window.__vgDismissed = {});
  var items = [];

  function pageUrl() {
    try { return window.top.location.href; } catch (e) { return location.href; }
  }
  function pageTitle() {
    try { return window.top.document.title || document.title; } catch (e) { return document.title; }
  }
  function post(obj) {
    try { window.Android && window.Android.videoEvent(JSON.stringify(obj)); } catch (e) {}
  }
  function dur(v) {
    try { return isFinite(v.duration) ? v.duration : -1; } catch (e) { return -1; }
  }
  function drmOf(v) {
    try {
      if (v.mediaKeys) return true;
      if (v.webkitKeys) return true;
    } catch (e) {}
    return false;
  }
  function srcOf(v) {
    try { return v.currentSrc || v.src || ""; } catch (e) { return ""; }
  }

  function mainVideo() {
    var best = null, bestArea = 0;
    var h = window.innerHeight || 800;
    for (var i = 0; i < items.length; i++) {
      var v = items[i].v;
      if (!v.isConnected) continue;
      var r = v.getBoundingClientRect();
      if (r.width < 90 || r.height < 60) continue;
      if (r.bottom < 0 || r.top > h) continue;
      var area = r.width * r.height;
      if (area > bestArea) { bestArea = area; best = v; }
    }
    return best;
  }

  function place(it) {
    var v = it.v, wrap = it.wrap;
    if (!v.isConnected) { wrap.style.display = "none"; return; }
    if (wrap.__vgDragged) { wrap.style.display = "flex"; return; }
    var main = window.__vgMain || null;
    if (main && v !== main) { wrap.style.display = "none"; return; }
    var r = v.getBoundingClientRect();
    if (r.width < 90 || r.height < 60 || r.bottom < 0 || r.top > (window.innerHeight || 800)) {
      wrap.style.display = "none";
      return;
    }
    wrap.style.display = "flex";
    var w = wrap.offsetWidth || 120;
    var top = r.top + 10;
    var left = r.right - w - 10;
    if (left < 4) left = 4;
    if (top < 4) top = 4;
    wrap.style.top = top + "px";
    wrap.style.left = left + "px";
  }

  function make(v, doc) {
    var wrap = doc.createElement("div");
    wrap.setAttribute("data-vidgrab", "1");
    wrap.style.cssText = "position:fixed;z-index:" + Z + ";display:flex;align-items:center;gap:0;"
      + "direction:rtl;font-family:system-ui,-apple-system,'Segoe UI',sans-serif;pointer-events:auto;";

    var btn = doc.createElement("div");
    btn.textContent = "تحميل";
    btn.style.cssText = "background:rgba(11,15,20,.93);color:#e7eef6;border:1px solid #38bdf8;"
      + "border-radius:999px;padding:7px 14px;font-size:13px;font-weight:700;cursor:pointer;"
      + "box-shadow:0 4px 14px rgba(0,0,0,.5);user-select:none;white-space:nowrap;";

    var close = doc.createElement("div");
    close.textContent = "\u00d7";
    close.style.cssText = "margin-right:6px;background:rgba(11,15,20,.93);color:#8894a4;"
      + "border:1px solid #243040;border-radius:999px;width:26px;height:26px;line-height:24px;"
      + "text-align:center;font-size:15px;cursor:pointer;user-select:none;";

    close.addEventListener("click", function (ev) {
      ev.preventDefault();
      ev.stopPropagation();
      var s = srcOf(v);
      if (s) dismissed[s] = 1;
      try { wrap.remove(); } catch (e) {}
      v.__vgWrap = null;
      for (var i = 0; i < items.length; i++) {
        if (items[i].v === v) { items.splice(i, 1); break; }
      }
    }, true);

    btn.addEventListener("click", function (ev) {
      ev.preventDefault();
      ev.stopPropagation();
      post({
        type: "action",
        src: srcOf(v),
        page: pageUrl(),
        title: pageTitle(),
        duration: dur(v),
        state: btn.__vgState || "idle"
      });
    }, true);

    var drag = null;
    wrap.addEventListener("pointerdown", function (ev) {
      if (ev.target === btn || ev.target === close) return;
      var r = wrap.getBoundingClientRect();
      drag = { dx: ev.clientX - r.left, dy: ev.clientY - r.top, id: ev.pointerId };
      try { wrap.setPointerCapture(ev.pointerId); } catch (e) {}
      ev.preventDefault();
    }, true);
    wrap.addEventListener("pointermove", function (ev) {
      if (!drag) return;
      var x = ev.clientX - drag.dx, y = ev.clientY - drag.dy;
      x = Math.max(4, Math.min((window.innerWidth || 400) - wrap.offsetWidth - 4, x));
      y = Math.max(4, Math.min((window.innerHeight || 800) - wrap.offsetHeight - 4, y));
      wrap.style.left = x + "px";
      wrap.style.top = y + "px";
      wrap.__vgDragged = true;
      ev.preventDefault();
    }, true);
    wrap.addEventListener("pointerup", function () { drag = null; }, true);
    wrap.addEventListener("pointercancel", function () { drag = null; }, true);

    wrap.appendChild(btn);
    wrap.appendChild(close);
    try { (doc.body || doc.documentElement).appendChild(wrap); } catch (e) { return; }

    v.__vgWrap = wrap;
    v.__vgBtn = btn;
    v.__vgSrc = srcOf(v);
    items.push({ v: v, wrap: wrap });
    place({ v: v, wrap: wrap });
    post({
      type: "found",
      src: v.__vgSrc,
      page: pageUrl(),
      title: pageTitle(),
      duration: dur(v),
      drm: drmOf(v)
    });
  }

  function ensure(v, doc) {
    var s = srcOf(v);
    if (v.__vgWrap) {
      if (s && s !== v.__vgSrc) {
        v.__vgSrc = s;
        post({ type: "found", src: s, page: pageUrl(), title: pageTitle(), duration: dur(v) });
      }
      return;
    }
    if (s && dismissed[s]) return;
    if (!s && !v.querySelector("source")) return;
    make(v, doc);
  }

  function scanDoc(doc, depth) {
    if (!doc || depth > 3) return;
    var vids;
    try { vids = doc.querySelectorAll("video"); } catch (e) { return; }
    for (var i = 0; i < vids.length; i++) {
      try { ensure(vids[i], doc); } catch (e) {}
    }
    var frames;
    try { frames = doc.querySelectorAll("iframe, frame"); } catch (e) { return; }
    for (var j = 0; j < frames.length; j++) {
      try {
        var cd = frames[j].contentDocument;
        if (cd) scanDoc(cd, depth + 1);
      } catch (e) { /* cross-origin: nothing we can do from here */ }
    }
  }

  function placeAll() {
    try { window.__vgMain = mainVideo(); } catch (e) { window.__vgMain = null; }
    for (var i = 0; i < items.length; i++) {
      try { place(items[i]); } catch (e) {}
    }
  }

  function scanManifests() {
    try {
      var html = "";
      try { html = (document.documentElement && document.documentElement.innerHTML) || ""; } catch (e) {}
      if (!html) return;
      if (html.length > 200000) html = html.substring(0, 200000);
      var re = /(https?:\/\/[^"'\\\s<>]+\.(?:m3u8|mpd)[^"'\\\s<>]*)/gi;
      var seen = window.__vgSeen || (window.__vgSeen = {});
      var m;
      var n = 0;
      while ((m = re.exec(html)) !== null && n < 12) {
        var u = m[1];
        if (seen[u]) continue;
        seen[u] = 1;
        n++;
        post({ type: "manifest", src: u, page: pageUrl(), title: pageTitle() });
      }
    } catch (e) {}
  }

  window.__vgScan = function () { scanDoc(document, 0); scanManifests(); placeAll(); };

  window.__vgSetLabel = function (src, label, state) {
    for (var i = 0; i < items.length; i++) {
      var it = items[i];
      var s = srcOf(it.v);
      if (src && s !== src && it.v.__vgSrc !== src) continue;
      if (!it.v.__vgBtn) continue;
      it.v.__vgBtn.textContent = label;
      it.v.__vgBtn.__vgState = state || "idle";
      if (state === "recording") {
        it.v.__vgBtn.style.borderColor = "#f87171";
        it.v.__vgBtn.style.color = "#f87171";
      } else {
        it.v.__vgBtn.style.borderColor = "#38bdf8";
        it.v.__vgBtn.style.color = "#e7eef6";
      }
    }
  };

  window.addEventListener("scroll", placeAll, true);
  window.addEventListener("resize", placeAll, true);
  var manifestTick = 0;
  setInterval(function () {
    // Reading innerHTML of a big page is expensive: the video scan runs often, the manifest
    // scrape only every fifth tick.
    try { scanDoc(document, 0); } catch (e) {}
    if (++manifestTick % 5 === 0) { try { scanManifests(); } catch (e) {} }
    placeAll();
  }, 2000);
  scanDoc(document, 0);
  scanManifests();
})();
