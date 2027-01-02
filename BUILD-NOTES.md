# VidGrab — queued requirements (do not build until main says go)

## Order
1. General file downloads build (NOT YET RECEIVED) — comes first.
2. Live HLS recording build — queued after (1).

## Live HLS recording (queued 2026-12-16 23:22)
- Poll a live m3u8 playlist; download each new segment as it appears.
- Dedupe by media sequence number (M3u8.Segment.seq already parsed from EXT-X-MEDIA-SEQUENCE).
- Append in order to a growing .ts file (append-as-you-go; NOT the parts+concat path used for VOD).
- Tolerate playlist reload errors and EXT-X-DISCONTINUITY.
- Stop cleanly on user action (Control.cancel/pause semantics already exist).
- UI: elapsed time + segment count.
- Must NOT run in the main download queue/service worker — separate service or separate worker so a
  live recording never blocks normal downloads.

## Live recording follow-up (queued 2026-12-16 23:22)
User asked "why not MP4". After stop:
- Remux recorded TS -> MP4 on device with MediaExtractor + MediaMuxer (no external libs).
- Copy H.264/AAC tracks, preserve timestamps.
- Fall back to keeping the .ts file intact if remux fails or the codec is unsupported.
- Optionally write MP4 progressively when the stream is fMP4 (EXT-X-MAP present).
- Report which path was chosen and how it was tested.

## Out of scope for live
DRM, WebRTC, RTMP.

## Build toolchain reminders (already working)
- build.sh: aapt2 compile/link (-A assets!), javac --release 11, d8, zipalign, apksigner (debug key).
- $HOME/sdk/android-14 (build-tools), $HOME/sdk/android-35 (platform), $HOME/jdk (Temurin 17).
- Engine tests: tests/TestMain.java (54) + tests/BlockTest.java (17) + tests/UrlTest.java (12).
- Local test server: tests/serve.py (range, slow, plain/encrypted/byterange/map HLS).
- Real-CDN tests: tests/RealWorld.java, tests/Real2.java.

## Manual TS -> MP4 conversion (queued 2026-12-16 23:23)
- A "Convert to MP4" action on any .ts file in the downloads list, including files already saved.
- Runs the same MediaExtractor + MediaMuxer path in the background, with progress.
- Writes the .mp4 next to the .ts and keeps the .ts unless the user deletes it.
- Plus the automatic attempt on live-recording stop (above).
- Both paths must fail gracefully with a clear message (keep the .ts, explain why).
- Note: files already saved on Q+ live in MediaStore Downloads, so conversion needs to read the
  content:// uri (ContentResolver.openFileDescriptor) and publish the .mp4 back through MediaStore,
  not assume a plain file path.

## Bot-protection loop (DONE in 0.2.4/0.3.0)
- Site behind Fastly bot protection loops on "verifying your browser".
- Set a current Chrome-on-Android UA with the "; wv" and app tokens stripped.
- Send Accept-Language from the device locale.
- Third-party cookies + DOM storage + database on, JS on.
- Blocker must never block challenge scripts: allowlist fastly/akamai/cloudflare/hcaptcha/recaptcha.
- Desktop mode toggle (desktop Chrome UA).
- Confirm the applied UA in a log/test.

## Real tabs (DONE in 0.3.0)
- New tab must not replace the current page.
- Multiple WebViews + tab switcher; window.open and target=_blank open a new tab.
- Per-tab back/history; close tab; state survives rotation.
- Media detections merged into one list tagged with the tab.

## DONE in 0.3.1 (2026-12-16 23:50)
- Popup ad tabs: onCreateWindow requires a user gesture, drops blocked hosts, 1 popup / 4s.
  Residual gap: a popup from the same real tap on a non-blocked host can still open once.
- Per-URL Referer + UA captured in Sniffer.Found and replayed on download (HLS variants inherit).
- block_extra.txt: dtscout, dtscdn, lijit, pxdrop.lijit, sharethis, crwdcntrl, bcp.crwdcntrl,
  intentiq, api.intentiq, histats, s10.histats, mrktmtrcs, ser-46-host.store.
- 403 message explains signed links must be captured on the same device while playing.
- TikTok share: text/plain + text/html filters, EXTRA_HTML_TEXT, zero-width/RTL/nbsp stripping,
  bare hosts -> https, shorteners (vm./vt.tiktok.com, bit.ly...) resolved before load,
  raw EXTRA_TEXT logged, raw text shown when extraction fails.

## Diagnosis result for egydead (2026-12-16 23:48)
- Chain: episode POST View=1 -> serversList li[data-link] -> 1tyr6sld1.sbs/iframe/<token>
  -> nuvorel.top/embed-<token>.html -> JW Player 8 + hls.js (MSE blob)
  -> HLS from 6omvw5ndaafho2.streamruby.net/hls2/.../master.m3u8 with signed query
  (t=token&s=ts&e=32400). NOT mp4, NOT DASH, no DRM.
- Signed URL is session/IP bound: 403 from another IP even with matching Referer/UA.

## STILL QUEUED
- General file downloads (not yet received).
- Live HLS recording (+ MP4 remux on stop).
- Manual "Convert to MP4" for .ts files in the downloads list.

## Screen-recording fallback (queued 2026-12-17 05:43) — AFTER the live HLS record button
- MediaProjection screen capture as a fallback for MJPEG / WebRTC camera streams that cannot be sniffed.
- Before recording: user drags a rectangle over the video area; record only that crop.
- The selection overlay must NOT appear in the output (hide overlay before capture starts).
- Crop applied on the encoder input (VirtualDisplay + MediaCodec input surface / canvas draw), region
  fixed for the whole session.
- Output: MP4 (H.264 + AAC where audio capture is permitted) into the downloads folder.
- Notification shows elapsed time and file size; stop cleanly on user action.
- Rotation: keep the crop tied to the same coordinates and warn the user once.
- Order: live HLS record button first, then this.

## DONE in 0.3.2 (2026-12-17 05:44)
- Settings > "مسح السجل والبيانات…": checkboxes for browsing history/cache, cookies+site data,
  detected-media list, and a separate opt-in "delete downloaded files too" (off by default,
  with a warning). Double confirmation, then a result dialog listing what was cleared.
  HistoryCleaner.java does the work and returns counts.

## DONE in 0.4.0 (2026-12-17 07:52)
- Toolbar downloads button with a live red badge counting active downloads.
- DownloadsActivity: sections "جاهز للتنزيل" (detections with thumb/duration/size/resolution/tab),
  "شغال دلوقتي", "خلص" (open + share), "فشل" (retry/delete).
- Sniffer is a process-wide singleton so browser and downloads screen share one list.
- Settings stay in one dialog (threads, desktop UA, blocker, per-site blocker, clear history).
- Browser chrome unchanged apart from the added toolbar button.

## 0.5.0 — live HLS recording (done)
- LiveRecorder: polls the live playlist, appends segments in sequence order, skips repeats,
  notes gaps/discontinuities, tolerates flaky playlists (10 consecutive failures), stops on ENDLIST.
- RecordService: foreground dataSync service + wake lock, ongoing notification with elapsed /
  segments / size and a stop action, elapsed + count exposed for the in-app banner.
- On stop: .ts -> MP4 remux with MediaExtractor/MediaMuxer (H.264 + AAC copy, no re-encode,
  PTS rebased to 0), published to Movies/VidGrab; if the remux fails the .ts is kept.
- UI: red record button on live rows in Downloads, "بيسجّل حي" banner with stop, and a
  convert-to-MP4 button on any finished .ts.
- Engine tests 11/11 (live). End-to-end on desktop: recorded a real ffmpeg live HLS for 12 s ->
  3.53 MB valid MPEG-TS, H.264 + AAC, decodes clean with ffmpeg.
- Unverified without a device: notification behaviour, foreground service on Android 14,
  MediaMuxer remux on a real .ts, MediaStore publish of the MP4.

## 0.6.0 — general file downloads (done)
- Any browser download whose response is not an HTML page and not a media stream becomes a row
  in the same engine (queued, progress, pause/resume/cancel/open/share).
- Name from Content-Disposition (quoted, unquoted, RFC 5987 UTF-8), fallback to page title then URL.
- Extension from Content-Type first, then the server name, then the URL path, then bin.
- Cookies, Referer and UA travel with the request (headers were already there, now always set).
- HTML guard in two layers: the listener skips text/html without a disposition name, and the
  engine sniffs the first 512 bytes and fails the row instead of saving a page as a file.
- Non-media files ask first (name, type, size) before starting; media still starts on tap.
- data: URLs are decoded and saved (base64 or URL-encoded, cap 40 MB).
- blob: URLs cannot be fetched outside the page context; the app says so instead of failing silently.
- Tests: FileTest 45/45 (names, extensions, media types, HTML sniffing) and FileE2E 15/15 against a
  local server (pdf + disposition, extensionless zip by Content-Type, HTML rejected, 2.6 MB parallel
  download, Arabic disposition name, redirect, mp4 by Content-Type).
- Unverified without a device: MediaStore publish of non-media types, the confirm dialog layout,
  and how the system chooser opens a saved PDF/ZIP.

## 0.7.0 — long-press menu (done)
- Long press on a link: تنزيل الرابط، فتح في تاب جديد، نسخ اللينك، مشاركة اللينك، فتح في المتصفح.
- Long press on an image: تنزيل الصورة، فتح الصورة في تاب جديد، نسخ لينك الصورة، بحث بالصورة (Lens).
- Long press on an image that is also a link (SRC_IMAGE_ANCHOR_TYPE) resolves both through
  requestFocusNodeHref and offers the full menu.
- Plain text long press still gets the normal selection handles (returns false).
- Unverified without a device: menu layout on screen, and how each action behaves in a real page.

## 0.8.0 — button on the video itself (done)
- assets/page.js is injected on page finished, on tab select and re-scanned every 1.2 s. It walks
  the document plus same-origin iframes (depth 3) and attaches one floating pill to every <video>:
  "تحميل" for a normal file, "تسجيل" when the element reports no finite duration (live).
- The pill sits inside the player's top-right corner, 10 px in, never over the bottom control bar,
  hidden when the element is off screen or smaller than 90x60, and has its own × that dismisses it
  for that src (remembered across rescans).
- Tapping posts {src, page, title, duration, state} to the app through the existing JS interface.
  The app resolves the exact element: an http(s) src is used as-is; a blob: src falls back to the
  newest sniffed stream for that tab. Live → RecordService; file → the download engine.
- While recording, the same pill turns into "إيقاف ●" in red; tapping again stops and saves one file.
  The label resets on app resume if no recording is running.
- The list stays as the secondary path: it now filters to the current tab (with a "فيه N من تابات
  تانية" toggle), drops segment URLs (.ts/.m4s/init/chunk/segment/frag) and dedupes signed variants
  by host+path so a live session shows one row instead of dozens.
- Tests: PAGE 18/18 (node, fake DOM: label choice, live -1, per-element action, per-src label update,
  dismiss + no re-add, positioning) and SNIFF 19/19 (segment filtering, signed-token dedupe, tab
  filter, 40 segments + playlist collapsing to one row).
- Not verifiable without a device: how the pill looks over real players (YouTube, JW Player,
  hls.js), cross-origin iframe fallback in practice, and injection timing on slow pages.

## 0.9.0 — files actually findable (done)
- Root cause of "can't find the recordings": everything was inserted into MediaStore.Downloads with
  RELATIVE_PATH=Download, IS_PENDING was cleared without checking, and nothing verified the write.
- SavePlan: video -> Movies/VidGrab, audio -> Music/VidGrab, other -> Download/VidGrab, each inserted
  into its own MediaStore collection so galleries index it.
- Publish now returns Saved{ok,uri,path,size,error}: writes, clears IS_PENDING, re-queries SIZE and
  compares with the source; on mismatch or refusal it deletes the entry and falls back to a real
  folder under the app's external files dir, returning the absolute path.
- Recordings: .mp4 when the remux worked, the raw .ts (true container) when it did not; the temp file
  is never deleted unless a save succeeded, and a failed save adds a red row with the reason.
- Downloads screen: every finished row shows its full path and size with "فتح" and "نسخ المسار", the
  whole row opens the file with the right MIME plus a read grant, and "فتح مجلد الحفظ" jumps to the
  folder. The "محفوظة" section is the in-app saved-file list.
- FileShareProvider serves any real path inside app storage (with a containment check) instead of a
  bare name in one folder.
- Tests: SAVE 24/24 (target folders per extension, collections, unique names, mp4/ts recording names,
  long titles, saved line).
- Not verifiable without a device: the MediaStore insert/verify round trip itself.

## 0.10.0 — live capture actually works, and explains itself (done)
- Root cause of "مفيش بيانات": that string was the zero-byte branch with no reason. Behind it, three
  real defects on camera pages: no preflight (a master playlist, an empty playlist or an mpd went
  straight into the recorder, which then spun with no timeout and wrote nothing), no EXT-X-MAP init
  segment for fMP4 streams (unplayable/unremuxable capture), and no way to recover an expired
  signed manifest.
- LiveCheck: inspects the stream before recording. DASH/mpd, 403, 404, HTML, empty playlist,
  variantless master and an unreadable best variant each return a concrete Arabic reason; a VOD
  playlist is reported as VOD and the app downloads it as a file instead of recording.
- LiveRecorder: 25 s no-segment timeout with a reason, fMP4 init segment written once before the
  first fragment (isFmp4 -> saved as .mp4, no remux needed), mid-recording URL refresh through the
  sniffer (up to 3 times), and every exit carries a reason.
- page.js: also scans the page HTML for .m3u8/.mpd URLs (12 max, deduped across scans) and reports
  EME/DRM playback so the app can say "محمي DRM" instead of failing later.
- UI: banner shows elapsed + segments + bytes; notification shows the concrete reason with BigText;
  failures land as red rows with the reason.
- Evidence: real live streams generated with ffmpeg (TS and fMP4, sliding window, no ENDLIST):
  6 s capture -> 1.65 MB / 1.51 MB, ffprobe h264+aac, both decode clean. Failure modes 14/14,
  expiry refresh 6/6, page JS 23/23. Total 272 tests.
- Screen recording: NOT built (waiting for the user's go-ahead).

## 0.11.0 — continuity across expiring signed URLs (done)
- PageResolver: reads the page HTML (JSON-escaped `\/` paths, relative manifest paths, streaming
  domain keys), builds candidates and validates each with LiveCheck. Used for the initial resolve
  when nothing was sniffed and for every renewal.
- RecordService: at start it validates the URL it was handed; if that is stale it re-resolves from
  the page before recording. Renewal provider = page fetch first, sniffer second.
- LiveRecorder: renewal is no longer capped at 3; it keeps retrying while recording, backs off, and
  gives up only after the failure window (20 s by default) has passed. Per-segment 403/410 triggers a
  playlist re-resolve and a retry of the same sequence number. Fixed a real bug where the loop kept
  reading the stale parameter URL instead of the renewed field (it looped 257 renewals in 40 s).
- Partial capture is saved: any bytes on disk are finalised even when the stream dies, the row says
  "اتوقف قبل النهاية: <reason>" and the notification says how long was saved.
- Banner shows "بيجدد اللينك…" while renewing; a successful renewal shows no error.
- Verified: continuity test (page-issued 6 s tokens) 40 s recording -> 6 renewals, 43 segments,
  43 s captured, one file, no user-visible error. Real EarthCam pages resolved from the page itself
  and recorded: 1080p/1080p/720p, all decode; without Referer they return 403 with a clear message.

## 0.12.0 — resolution choice + size cap (done)
- Settings: recording resolution 1080 / 720 (default) / 480 / 360, labelled "١٠٨٠ (أعلى)",
  "٧٢٠ (افتراضي)", "٤٨٠", "٣٦٠"; and a size cap بلا حد (default) / 500 MB / 1 GB / 2 GB. Both stored
  in SharedPreferences ("vidgrab"), so they survive restarts.
- LiveCheck.pickVariant: exact resolution, else the nearest below, else the smallest available; when
  a master has no RESOLUTION attributes it falls back to bandwidth rank. The resolution actually
  used is reported (PageResolver.Result.quality -> RecordService.liveQuality) and shown in the
  banner and the ongoing notification.
- Cap: checked on every progress tick; reaching it cancels the recorder cleanly, finalises the file
  and the row/notification say "وصل سقف الحجم (N ميجا) — اتحفظ اللي اتسجل".
- Banner and notification show duration, segments, size, live bitrate (Mbps), the resolution in use
  and the cap when one is set.
- Measured: EarthCam's three test cameras publish a single rendition each (1080p 3.5 / 1080p 2.8 /
  720p 0.5 Mbps), so resolution choice cannot shrink them. On a stream with a full ladder the choice
  works: 1080->1080p 6.2 Mbps, 720->720p 2.1, 480->480p 0.8, 360->288p 0.5 (nearest below, reported).

## 0.13.0 — session-bound manifests (403 class) (done)
- Every manifest/segment request now carries: CookieManager cookies for both the manifest host and the
  page host, the page URL as Referer, Origin + Sec-Fetch-* headers, and the User-Agent the player
  itself used (taken from the sniffed request, not just the WebView default).
- New PageFetch bridge: if the native request is still refused, the app asks the page itself to fetch
  the URL (window.fetch with credentials) and parses that body. Used for the manifest (text) and for
  segments (base64 over the bridge, decoded with a platform-independent decoder).
- Cookies are re-read from the live jar on every renewal (LiveRecorder.setHeaders).
- 403 wording is diagnostic, never "try again": "السيرفر رفض المانيفست (403) — الطلب خرج من غير
  كوكيز الجلسة · 403 · host · كوكيز: مفيش · Referer: موجود · Origin: موجود".
- Tests: SESSION 12/12 against a server that 403s the manifest and the segments without a session
  cookie: native request fails with a specific message, page-context fetch rescues the playlist,
  segments are rescued through the page, base64 decoding and JS escaping verified.

## 0.14.0 — screen recording + copyable diagnostics (done)
- ScreenRecordService: MediaProjection + MediaCodec H.264 + MediaMuxer MP4, foreground service of
  type mediaProjection, one consent per recording, ongoing notification (elapsed / size / Mbps /
  audio state / cap) with a stop action, plus an in-app banner with "إيقاف وحفظ".
- Audio is explicit: app playback via AudioPlaybackCapture (API 29+, USAGE_MEDIA/USAGE_GAME), mic as
  a chosen alternative (runtime permission only then), or silent. The state is always shown
  ("صوت التطبيق" / "مايك" / "ساكت — الموقع مانع التسجيل" / "ساكت — الصوت مشتغلش").
- Output reuses SavePlan/Publish: MP4 into Movies/VidGrab, verified write, path on the row, open /
  share / saved list as everything else.
- Reuses the persisted resolution (1080/720/480/360, default 720 -> capture height, never upscales)
  and the size cap; bitrate ladder 6 / 3.5 / 1.5 / 0.9 Mbps.
- Rotation: the virtual display keeps the starting resolution; rotation keeps recording into the same
  frame (content scales inside it). Not verified on a device.
- Diagnostics: every failed row has "نسخ التشغيل" (copy) + long-press, producing a plain-text block:
  app version, Android version, page URL, manifest URL + host, HTTP status, header presence
  (cookies/referer/origin/UA), URL source, and the error note. Copy-only, URLs only, no device IDs.
- Permissions are now 8: added FOREGROUND_SERVICE_MEDIA_PROJECTION and RECORD_AUDIO (runtime, only
  requested when mic is chosen).
- Tests: DIAG 22/22 (diagnostic block contents, no device identifiers, screen size/bitrate math,
  audio labels). Total 313.

## 0.15.0 — LL-HLS (low-latency HLS) support (done)
- Before this build the recorder ignored LL-HLS entirely: `#EXT-X-PART` and `#EXT-X-PRELOAD-HINT`
  were skipped as unknown tags, so a playlist carrying only parts parsed as zero segments,
  LiveCheck said "قائمة البث فيها جودات بس مفيش مقاطع", and a live record would have sat until the
  25 s no-segment timeout and then failed.
- M3u8: parses `#EXT-X-PART` (URI, DURATION, INDEPENDENT, sequence = media sequence + index) and
  keeps `#EXT-X-PRELOAD-HINT` only as a hint — it is never fetched, never treated as a segment.
  A parts-only playlist can be grouped into full segments (used by the VOD path).
- LiveRecorder: writes parts in order and only once (dedupe key seq:index), then skips a completed
  segment that was already assembled from its parts, so nothing is duplicated or skipped. A part
  that 403s triggers a token re-resolve; the manifest is also re-resolved every 30 reloads.
- Timeout is byte-based, not segment-based: "no complete segment yet" is normal for LL-HLS, so a
  stream only fails after the sustained window with zero bytes received
  ("البث مش بيبعت بيانات … ومفيش بايت نزل").
- LiveCheck: a playlist with only a preload hint reports "البث لسه بيبدأ" and is treated as live
  rather than refused.
- Reload cadence is ~1 s while the playlist has no complete segment (800 ms sleep) and 1.2 s
  otherwise. Blocking reload (`_HLS_msn`/`_HLS_part`) is NOT implemented; polling covers it and a
  blocking request would hang on servers that do not answer it.
- Tests: LLHLS 20/20 (synthetic parts-only playlist, ordering, dedupe, preload never fetched,
  byte-based timeout) and REALLL 6/6 (real ffmpeg fMP4 segments published as parts; the captured
  MP4 decodes cleanly: h264 320x180 + aac, 12.05 s, 777,475 bytes). Total 303 + 23 page tests.

## 0.16.0 — playlist-as-media guard + visible screen-recording button (done)
- Byte-level guard (MediaGuard/FileGate): any body starting with #EXTM3U / #EXTINF is a playlist and
  is never written as media; a segment body that is not media (no TS 0x47 cadence, no known fMP4 box)
  is refused; a finished HLS file with no media is deleted; a "file" link that turns out to be a
  playlist is converted into an HLS job; names never come from a manifest (.m3u8 + query stripped,
  title or timestamp instead). Same cleaning for recording names.
- Screen recording is now a full-width button above the downloads list (outside the ScrollView),
  plus a named row in settings. In 0.15.0 it was a 13sp text label inside the scrolling list.

## 0.17.0 — tee recording from the player's own requests (done)
- TeeRecorder: learns order from the playlist the player loaded, writes each media body once in
  sequence order with a reorder buffer, rejects playlist bodies, drops the file when nothing playable
  arrived. Tests: TEE 10/10.
- TeeSession + MainActivity.shouldInterceptRequest: fetch once with the player's own headers, return
  the server's status/content-type/headers/bytes to the WebView, write the same bytes; return null on
  our own failure so the WebView does its own request. Http.Resp now keeps response headers.
- Diagnostics distinguish "the player's own request was refused" (site refusing device/region) from
  our rebuilt request, and record WWW-Authenticate / X-Cache / X-Token-* / CF-Ray / Via / Server.
- A 403 in direct mode marks tee as the suggested route in the UI.

## TODO (not built yet) — requested, in order
1. Video-area crop: rect from the WebView via JS bridge (getBoundingClientRect x devicePixelRatio),
   GL crop (external texture -> shader crop -> MediaCodec input surface). No full-screen fallback:
   if no rect resolves, either single-app capture (Android 14 partial sharing) with the crop not
   applied stated on screen, or stop and let the user choose. Never record other apps.
2. Manual region: draggable/resizable selection frame (SYSTEM_ALERT_WINDOW, secure so it is not
   captured), persisted rect offered as "المساحة المحفوظة", validated (min size, in bounds, even
   dimensions) and stated before recording (e.g. 720x1280).
3. Floating bubble over the browser (SYSTEM_ALERT_WINDOW): tap to start/stop, elapsed + audio state,
   expand for pause/stop, can draw the region directly, persisted position, excluded from capture.
4. Preference order in the UI: detected video area -> saved manual area -> ask to draw. Never full
   screen. All of 1-3 need a device to verify; only the rect math/validation is unit-testable.

## 0.18.0 / 0.19.0 — tee hardening (done)
- 0.18.0: Http.getVerbatim — the player's own headers, nothing added or rewritten, redirects not
  followed; TeeSession uses it. TEE 13/13 (incl. 3 verbatim assertions).
- 0.19.0: a failed tee attempt leaves a real failed row with نسخ التشخيص; the row carries the
  player's URL, page, response status and the reason-naming response headers
  (WWW-Authenticate / X-Cache / X-Token-* / X-Error-* / CF-Ray / Via / Server).

## Crop path — foundation started (RectSpec, RECT 16/16), rest NOT built
- RectSpec: normalize/clamp to screen, minimum size, even sides, describe ("720×1280"), save/parse,
  and fromCss() for a WebView video rect × devicePixelRatio.
- Still to build: ScreenRecordService GL crop (external texture -> shader crop -> MediaCodec input
  surface), floating bubble overlay (SYSTEM_ALERT_WINDOW, draggable, elapsed + audio state, pause/stop,
  excluded from capture), manual selection frame overlay (secure window, persisted rect offered as
  "المساحة المحفوظة"), preference order detected -> saved -> ask, no full-screen fallback, Android 14
  single-app capture when the rect is missing. All of it is device-verifiable only.

## 0.20.0 / 0.21.0 — floating bubble + interceptor regression fix (done)
- 0.20.0: BubbleService — draggable SYSTEM_ALERT_WINDOW bubble over other apps, tap to start
  (opens the audio + MediaProjection consent flow) or stop, shows elapsed time; position persisted;
  in-app button "🎈 البابل العائم فوق أي تطبيق" requests the overlay permission once.
- 0.21.0 REGRESSION FIX: the tee interceptor had matched any "interesting" URL on the stream host,
  which swallowed the site's XHR/JSON API calls (no camera list on Stripchat, while 0.16 worked).
  Now only media extensions are ever touched (FileGate.isMediaUrl); everything else returns null
  untouched, and the whole hook is wrapped so it can never throw. TEE 22/22 (9 new URL cases).
- Recording in 0.21.0 is still FULL SCREEN; the GL crop to a rect is stage 2.

## 0.22.0 / 0.23.0 / 0.24.0 — output validation + bubble fixes (done)
- OutputCheck: any finished recording or HLS download is opened with MediaMetadataRetriever /
  MediaExtractor and must have a video track, duration > 0 and non-zero dimensions, else the file is
  deleted and the row fails with the concrete reason; the diagnostic carries container sniff
  (first 12 bytes hex + size) and track counts. An empty segment body is now refused, which is what
  allowed an init-only file to be saved as "تم".
- BubbleService: foreground service (dataSync) so it survives leaving the app, solid background with
  a blue border, addView failures reported instead of swallowed, permission re-checked in onResume,
  explicit toasts for each failure step.
- Still full-screen recording; GL crop + manual rect + saved rect remain stage 2.

## Next build (not sent yet — 0.26.0/0.27.0 are folded in)
- 0.26.0 (held): RectScript JS bridge reports the largest video element's rect + devicePixelRatio to
  Android.videoRect(); VideoRect stores it with freshness; Settings.savedRect; RectSpec math.
- 0.27.0 (held): explicit AVC Baseline profile + level from avcLevel(w,h); OutputCheck.report()
  (duration, size, w×h, track mimes) shown in the success row; the published MediaStore copy is
  re-checked (size + MediaExtractor) before the row says "تم".
- STILL MISSING and the actual cause of 3 KB recordings: MediaProjection.registerCallback() before
  createVirtualDisplay (required on Android 14+), real display metrics (currentWindowMetrics /
  getRealMetrics), and a strict success gate on the number of encoded frames (zero frames or
  <100 KB for >1 s = failure, delete, state the reason). No frame counter exists today.
- GL crop to the video rect / manual rect / saved rect: not built.

## 0.28.0 — first-party allow rule + MediaProjection fixes (sent)
- BlockList.setPageHost(registrable(page)) — the page's own registrable domain and every subdomain
  are never blocked, checked before the allow list and the block list; blockedFirstParty() counts
  violations and the diagnostic prints `blocked_own_site` / `page_site`. BLOCK 34/34.
- ScreenRecordService: projection.registerCallback() before createVirtualDisplay (Android 14+),
  real display size (currentWindowMetrics / getRealMetrics), framesWritten counter, strict gate
  (0 frames, or <100 KB for >1.5 s => delete + concrete reason), AVC Baseline + avcLevel(),
  MediaExtractor report in the row, published MediaStore copy re-verified.
- Still missing: GL crop to the video rect / manual rect.

## 0.29.0 - 0.32.0 (sent)
- 0.29.0: audio track can no longer stall the muxer (start without it after 1.5 s), step trace
  (consent/projection/encoder/display/frames) in the failure diagnostic.
- 0.30.0: long-press on ANY row (success or failure) opens a diagnostic sheet: size, duration,
  resolution, video/audio track counts, frames read, first bytes hex, step reached, with
  "نسخ التشخيص" and "نسخ التقرير".
- 0.31.0/0.32.0: MediaPolicy gate requires frames > 0 (an init-only fMP4 with a track and a duration
  used to pass) and is applied in OutputCheck.problem() so downloads, tee, recordings and the
  published MediaStore copy all go through it. POLICY 9/9.
- 0.32.0: screen recording rebuilt on MediaRecorder (SURFACE source, MPEG_4, H264, audio MIC or
  REMOTE_SUBMIX with a silent fallback), ordered consent -> FGS -> projection -> callback ->
  prepare -> surface -> createVirtualDisplay -> start; stop releases the display, then recorder.stop()
  in try/catch (its exception text is shown), then validate and publish. The manual MediaCodec path
  remains in the file unused.
- STILL UNVERIFIED WITHOUT A DEVICE: whether MediaRecorder receives frames on Android 15, and whether
  internal audio is capturable at all. GL crop (stage 2) still not built.

## 0.33.0 (sent) — visible failure reason on the row, no copy step
- onStop detector: "الكابشر وقف فورًا بعد ما بدأ (onStop) — أندرويد رفض الجلسة" when the projection
  stops within the first 3 s.
- createVirtualDisplay null becomes an explicit failure naming size and flags.
- recorder.stop() exception text shown verbatim on the row.
- 3 s watchdog: if the output file is still under 2 KB, recording stops immediately with
  "المسجل مش بيكتب أي بيانات … الكابشر مش بيوصل فريمات" instead of recording 30 s of nothing.
- Otherwise the row names the step reached (consent/projection/recorder-prepare/display/
  recorder-start/started/frames) and the size used.

## 0.34.0 - 0.37.0 (sent)
- 0.34.0: static-screen message, display released after recorder.stop(), onError/onInfo surfaced,
  elapsed in the reason, encoder size validated with MediaCodecList/VideoCapabilities.
- 0.35.0: the live-recording path (RecordService) now runs MediaPolicy on the capture and on the
  published copy before publishing — it was the path publishing an init-only stream as "تم".
- 0.36.0/0.37.0: PendingRecording — the start is persisted; every stop produces exactly one row from
  the service (finish() wrapped in try/catch), onDestroy and app start reconcile a pending recording
  into a row, and the outcome is also posted as a notification.

## 0.38.0 (sent) — recorder-only path + GL crop
- Every stop and every start failure creates exactly one row from the service; PendingRecording
  reconciles a killed process into a row on destroy and on app start.
- The in-app stream (tee) button is hidden: these sites block embedded browsers and rotate tokens.
- CropRenderer: virtual display -> external texture -> crop shader -> recorder surface, so the file
  contains only the chosen region at its own size. Source of the rect: the page's video rect
  (RectScript/VideoRect) or the saved rect; otherwise full screen with the reason on the row.
- NOT BUILT: the manual selection frame (SYSTEM_ALERT_WINDOW), which is what an external browser
  needs to get a rect at all. Until then the crop only applies when a rect is already known.

## 0.39.0 - 0.41.0 (sent)
- RecorderSelfTest: MediaRecorder + GL moving pattern for 3 s, validated with MediaPolicy, run from a
  "اختبار المسجل" action and reported as its own row. Separates "encoder/muxer broken" from
  "projection delivers nothing".
- 0.40.0: Arabic consent guidance ("اختار الشاشة بالكامل"), display id/name + size in the failure row,
  app-scoped-capture hint in the message.
- 0.41.0: StartRecorderActivity (transparent hop) so the mediaProjection FGS starts from a visible
  activity on ColorOS/Realme UI; "إعدادات الاستمرار" dialog with battery-optimization and app-settings
  deep links.

## 0.42.0 (sent) — two labelled self-tests
- "اختبار المسجل 1 (GL)": MediaRecorder surface + GL moving pattern, eglPresentationTimeANDROID before
  every swap, one swap per frame, validated with MediaPolicy.
- "اختبار المسجل 2 (بدون GL)": MediaCodec video/avc COLOR_FormatYUV420Flexible, 240 synthetic YUV
  frames with explicit PTS into MediaMuxer, validated. Isolates muxer/PTS from GL and projection.
- Row titles now distinguish the paths: "تسجيل شاشة" (screen), "تسجيل" (stream), "اختبار المسجل 1/2".
- Finding from his screenshot: the 1229/1238-byte rows titled "تسجيل" are the STREAM recorder
  (init-only fMP4), not the screen recorder and not the self-tests.

## 0.44.0 (versionCode 50) — self-test 1 ordering fix + bubble consent hop

**1) self-test 1 / projection path: the EGL surface now dies before the recorder stops.**
- The self-test kept the EGL window surface alive while calling `recorder.stop()`. The encoder input
  queue still held a buffer that was never released, so stop() threw `stop failed` and the file had
  zero frames. Order is now: glFinish -> eglMakeCurrent(NO_SURFACE) -> eglDestroySurface -> 250 ms
  drain -> stop().
- EGL config is a full RGBA_8888 window config now: ALPHA 8, DEPTH 0, STENCIL 0, SURFACE_TYPE
  WINDOW, plus EGL_RECORDABLE_ANDROID (0x3142).
- Added a MediaRecorder OnErrorListener; the failure text carries `onError what=/extra=` when the
  driver reports one, plus the swap counts.
- Same ordering fix in the real screen recorder: the virtual display is released before
  `recorder.stop()`, and `recorder.start()` now runs before `createVirtualDisplay` and before the
  crop renderer starts drawing, so the surface always has a live consumer. CropRenderer got the
  same RGBA_8888 + RECORDABLE config.

**2) bubble -> record without leaving the app.**
- New ConsentActivity: translucent, no window animation, no dialog of ours. Shows only the system
  capture confirmation, starts the mediaProjection FGS from a visible activity (ColorOS/Realme UI),
  then finishes immediately so the system returns to Chrome with recording running. Cancel just
  finishes, no error row.
- Bubble: fixed 56dp touch target, 8dp drag threshold so a drag never counts as a tap, snap to the
  nearest side on release (160 ms ease), position clamped on screen and remembered.
- The in-app button in the files screen stays as the secondary entry.

**Unverified without a device:** whether the recorder surface now actually receives frames on
Realme UI / Android 15, whether the return-to-Chrome hop is instant on ColorOS, and the snap feel.

**Still not built (next):** our own long-press menu inside the browser (3), plain MP4 that appears
only after JS runs (4), TikTok links not opening in the in-app browser (5).

## 0.45.0 (versionCode 51) — long-press menu + sniffer catches JS-only MP4

**3) long press on a video now opens OUR menu.**
- `LongPressScript`: a capture-phase `contextmenu` handler in the page (preventDefault, so the
  WebView default "تنزيل صورة" never shows) plus a 550 ms touch fallback for players that block
  contextmenu on their <video>. It reports tag, currentSrc, poster, closest <a href>, the element
  rect and dpr through the JS bridge.
- Menu for a video: تنزيل الفيديو · اختيار الجودة · تسجيل الشاشة (الفيديو بس) · نسخ لينك الفيديو ·
  تنزيل صورة الغلاف · فتح في تاب جديد · إلغاء. HLS goes through the existing quality picker.
- The reported rect also feeds VideoRect, so "تسجيل الشاشة" crops to the video.
- Images and links keep the existing menu.

**4) sniffer catches MP4 that only appears after JavaScript runs.**
- `NetHookScript`, injected at page start before the page's own scripts: taps `fetch` and
  `XMLHttpRequest.open`, plus a MutationObserver on video/source `src`, and reports any media URL.
- `scanPage` also walks same-origin iframes, `og:video` / `og:video:secure_url` /
  `twitter:player:stream` meta tags, and JSON-LD `contentUrl` (with the `\/` escapes unescaped).
- New `tests/lp_test.js` (22 checks) extracts the three injected scripts from the Java sources and
  runs them against a fake DOM: contextmenu on video/img/div, fetch and XHR capture, dedupe,
  non-media rejection, iframe scan, og:video, JSON-LD unescaping.

**Unverified without a device:** whether a specific page's player fires contextmenu where we can see
it (the touch fallback covers most), and whether koselarab.com's MP4 arrives through fetch/XHR or
something we still do not tap.

**Still open:** (5) TikTok links not opening in the in-app browser.

## 0.46.0 (versionCode 52) — TikTok links open in the in-app browser

- SiteRules: TikTok hosts (tiktok.com and any subdomain, so vm.tiktok.com short links too) get the
  desktop UA on every navigation, because the mobile page pushes the native app and the desktop page
  plays inside a plain WebView. Other sites keep the configured UA.
- App links no longer bounce the user out of the app: snssdk1128://, snssdk1233://, tiktok://,
  aweme:// and TikTok intent:// URLs are intercepted in handleNav. We recover the https page they
  stand for (S.browser_fallback_url first, then scheme=https with the intent's own URL, then the
  numeric id from aweme/detail/<id>) and load it in the tab. With no recoverable https page the link
  is swallowed instead of opening a blank page or another app.
- Other apps' intent:// links keep the old behaviour (try the app, then browser_fallback_url).
- tests/SiteTest.java (21 checks): host matching including a lookalike domain, all four app-link
  schemes, intent parsing with and without a fallback, id extraction, host parsing with port and
  userinfo.

**Unverified without a device:** whether TikTok's desktop page renders and plays in the WebView on
Realme UI (heavy SPA, may still show a login wall), and whether a shared vm.tiktok.com short link
resolves to a playable page.

## 0.47.0 - 0.49.0 (sent as 0.49.0, versionCode 55)

**Long press is now an Android-side gesture (primary path).**
- `longPressWatcher(WebView)`: an OnTouchListener that never steals touches. DOWN arms a 480 ms
  timer, MOVE beyond 10 dp cancels it, UP/CANCEL clears it. When it fires: haptic feedback, then
  `document.elementFromPoint(x/density, y/density)` reports tag/currentSrc/poster/href/rect through
  the existing `Android.longPress` bridge method.
- The WebView's own long click is always consumed (`onLongClick` returns true), so the default menu
  can no longer appear. If the page does not answer within 260 ms we fall back to the hit test for
  images and links.
- `LongPressScript` re-binds on DOMContentLoaded and pings `Android.pageScript('longpress')`.
  `PageScripts` records the ping and MainActivity shows a small dot bottom-right when it arrives,
  so "no menu" can be told apart from "script never ran".

**Self-test 1 (GL) moved to MediaCodec + MediaMuxer (parent's option 5).**
- MediaRecorder accepted 90/90 swaps and still threw `stop failed`, so the GL test now uses the
  path self-test 2 already proved on this device: MediaCodec COLOR_FormatSurface input surface,
  EGL (RGBA_8888 + RECORDABLE) rendering into it, real-time 30 fps pacing, signalEndOfInputStream,
  drain to MediaMuxer, then OutputCheck. Failure text carries swaps, frames written and codec name.
- ScreenRecordService itself is still on MediaRecorder: switch it once self-test 1 passes on device.

**Sniffer no longer lists stream parts.**
- `looksLikeSegment` also matches numbered parts (`_part3.mp4`, `part12.ts`, `seg7.m4s`,
  `segment_3.mp4`, `chunk-9.mp4`), so they never become rows and the count stays sane.
- `Sniffer.playlistFor(segmentUrl)` finds the HLS playlist on the same host and directory, and
  `MainActivity.startDownload` redirects a part to that playlist with an Arabic note.
- NOT DONE: re-resolving the playlist from the page after a 404/403 mid-download.

Tests: 500 (TestMain 54, Block 34, URL 23, UA 12, Sniff 19, Save 24, Rect 16, Policy 9, Site 21,
Segment 18, File 45, FileE2E 15, Live 11, LiveFail 14, Session 12, Diag 26, LlHls 20, Guard 28,
Tee 22, RealLL 6, page 23, lp/net/scan 22).

## 0.50.0 (versionCode 56) — the bubble survives sign-in / fullscreen

- Window flags now include FLAG_LAYOUT_IN_SCREEN and FLAG_WATCH_OUTSIDE_TOUCH on top of
  FLAG_LAYOUT_NO_LIMITS, so an immersive/fullscreen page cannot push the overlay off screen.
- A 2 s watchdog re-adds the view when getParent() == null (system removed it: fullscreen page, app
  switch, task removal) and records why. onConfigurationChanged re-clamps and re-adds, onTaskRemoved
  re-adds, and onStartCommand re-adds and restarts both timers. START_STICKY stays.
- The overlay permission is re-checked before every add; if it was revoked the status says so instead
  of failing silently (Settings.canDrawOverlays).
- Diagnostics now include BubbleService.status() (running/stopped, why it was added or removed, time
  since each) and PageScripts.summary().

Unverified without a device: whether the sign-in page hid the bubble via fullscreen (the watchdog
puts it back within 2 s) or whether the process was killed (START_STICKY restarts it; the status line
will show which).

## 0.53.0 (versionCode 59)

**Screen recording moved off MediaRecorder entirely (MediaCodec + input Surface + MediaMuxer).**
- `ScreenRecordService.startRecorder()` and the `recorder`/`recorderSurface` fields are deleted; no
  MediaRecorder reference is left in src except the comment in RecorderSelfTest.
- `startCodecPath()`: MediaCodec video/avc with COLOR_FormatSurface, `createInputSurface()`, the crop
  renderer (when a rect exists) writing into that surface, audio via the existing AAC pump,
  `registerCallback` before `createVirtualDisplay`, then the display mirroring into the surface.
- Teardown: release the display, stop the crop renderer, `signalEndOfInputStream()`, join the video
  drain (5 s), stop audio, join it, `muxer.stop()` under the mux lock, then release everything.
- `drainVideo` now runs until BUFFER_FLAG_END_OF_STREAM instead of stopping on the stop flag, so the
  tail of the recording is written.

**Playlist refresh on expired segments (403/401/404/410).**
- `HlsDownloader.refreshFrom(playlistUrl)`: when a segment fails as expired, the playlist is re-read
  (max 3 times, synchronized), the segment list is swapped, and the same index is retried.
  `DownloadService` passes the record's playlist URL.
- `tests/RefreshTest.java` (12 checks) runs a local server that serves a playlist whose segments 403
  until the playlist is re-read, then verifies the download completes and the playlist was re-read.

**Menu fixes.**
- One owner for the page menu: `presentMenu()` dismisses any previous menu first, and
  `dismissMenu()` runs on selection, on tab switch, on navigation start and on back.
- A second report of the same gesture (JS path + Android touch path) no longer stacks a second menu
  (700 ms guard).
- "فتح في تاب جديد" stays in our WebView; the external item is now labelled "فتح في المتصفح الخارجي".
- "التقط من الصفحة الحالية" added to the video menu, calling `MainActivity.rescanCurrent()`.

**Sniffer: JS-assigned MP4 (koselarab).**
- `NetHookScript` now patches `HTMLMediaElement.prototype.src` (property setter, not just the
  attribute) and `Element.prototype.setAttribute` for src/data-src/data-file/href, still installed at
  page start, and pings `pageScript('net')` so the dot proves it ran.
- `scanPage` also reads `[src],[data-src],[data-file],[data-video],[data-url]` attributes.

Tests: 512 (adds SegmentTest 18 and RefreshTest 12 to the previous 482).

## 0.54.0 (versionCode 60) — video-only recording proof build

- Settings.videoOnlyRecording defaults to true: startCodecPath creates NO audio track at all
  (expectedTracks = 1), so the muxer can never wait on an audio format that never arrives.
- The muxer no longer blocks on audio: with two expected tracks it keeps the 1.5 s fallback, and every
  sample that arrives before muxer.start() is queued (keepOrWrite) and flushed right after start
  (flushPending), so the head of the file is not lost.
- API 34+: the consent intent uses MediaProjectionConfig.createConfigForDefaultDisplay() (whole
  display, no app picker), falling back to the normal picker if it throws.
- Counters on the row note and in the diagnostic: video buffers / frames written, audio buffers,
  whether the video track exists and how long after start its INFO_OUTPUT_FORMAT_CHANGED arrived,
  whether the muxer started, the audio note, AudioRecord.getState(), and the event log:
  projection.onStop, onCapturedContentResize, onCapturedContentVisibilityChanged,
  display.onPaused/onResumed/onStopped.

Unverified without a device: whether frames now reach the encoder. The counters will say exactly
where it stops (no buffers = projection delivers nothing; buffers but no muxer = format never
arrived; muxer but tiny file = encoder output empty).

## 0.55.0 (versionCode 61) — live capture from the player itself

- CaptureScript: patches SourceBuffer.prototype.appendBuffer (and wraps
  MediaSource.prototype.addSourceBuffer) so every chunk the player already fetched is forwarded as
  base64 in 48 KB slices through Android.captureChunk. Nothing leaves the page unless
  window.__vgCapOn is set, and appendBuffer's own return value is unchanged.
- CaptureStore: appends decoded chunks to a cache file on a single writer thread, counts chunks and
  bytes, caps at 400 MB, reports status. finish() stops accepting and returns the raw fragment file.
- Video menu: "سجّل البث من المشغل" / "إيقاف التقاط البث وحفظه". Stopping remuxes with the existing
  Remuxer (MediaExtractor + MediaMuxer), validates with OutputCheck, and publishes a normal row. No
  second request to the CDN, so a rotating token cannot 403 it.
- tests/lp_test.js grew to 28 checks: silent while disarmed, appendBuffer return preserved, base64
  round-trip, and a 200 KB chunk sliced without loss.

Unverified without a device: whether this player uses MSE at all (some use plain <video src>, where the
net-hook path is the one that fires), and whether the captured fragments remux cleanly for that codec
profile.

## 0.56.0 (versionCode 62) — sniffer scanner, overlay unblock, popup/nav guards, TikTok errors

- `PageScanScript` (injected at tab creation, onPageStarted, onPageFinished and on tab switch):
  reports video/audio/source currentSrc and src (property and attribute), [data-src]/[data-file]/
  [data-video]/[data-url], and performance resource entries with a media extension; a
  MutationObserver on the subtree and a 1.5 s interval re-run it; pings `pageScript('scan:N')`.
- Overlay unblock inside the same script: every 1 s it takes the playing video's centre,
  `document.elementsFromPoint`, and any positioned element above the video that is not the video or
  its ancestor gets `pointer-events:none` and `opacity:0`, and is reported as
  `pageScript('overlay:TAG#id')` so the diagnostic names it.
- `setMediaPlaybackRequiresUserGesture(false)` so a player that waits for a tap still loads its src.
- Popups: `setSupportMultipleWindows(false)`. Off-site main-frame navigations with no user gesture,
  after the page has loaded, are blocked and counted as `blocked-offsite`.
- `onReceivedError` logs `err:<code>:<host>` (‑10 is ERR_UNKNOWN_URL_SCHEME) and shows a short toast,
  so a TikTok scheme failure is visible instead of a blank page.
- tests/lp_test.js is 36 checks now: page-scan media capture, interval presence, overlay naming,
  click-through and fade, plus the earlier long-press/net/capture cases.

Unverified without a device: whether hiding overlays breaks a specific site's layout (they are only
made click-through and transparent, never removed), and whether the off-site gesture guard is too
strict for a site that legitimately redirects after load.

## 0.57.0 (versionCode 63) — recorder merged with the outside reference implementation

Adopted from the reference (recording logic only; package, settings, crop path, OutputCheck gate and
row/diagnostic plumbing unchanged):

- PtsNormalizer (new, pure): the first video sample defines the base timestamp, every sample becomes
  relative to it, timestamps are monotonic per track, audio before the first video is dropped, the
  key-frame flag is kept and other flags cleared, and samples before the muxer starts are queued up to
  a byte cap with a drop counter.
- ScreenRecordService.submit() uses the normaliser, keeps a byte copy only while queued, and writes
  straight through once the muxer runs. writeLocked() builds the BufferInfo from the normalised pts.
- WAIT_AUDIO_MS = 2500: the muxer starts as soon as the video track exists and either the audio track
  exists or the bounded wait since the video format expired; then audio is dropped and the recording is
  video-only. Audio can never block the muxer forever.
- KEY_REPEAT_PREVIOUS_FRAME_AFTER = 100000 on the video format: a static screen still produces frames,
  so a still screen cannot yield a zero-frame file.
- Audio is playback capture only; the microphone path is no longer used. ConsentActivity asks for
  RECORD_AUDIO whenever audio is on (playback capture needs it) and exits immediately when a recording
  is already running.
- Counters: video encoded/written, audio encoded/written, queued samples dropped, virtual-display state
  (paused/resumed/stopped), captured-content visibility.

Tests: 577 total, including PtsTest (20 checks) proving normalisation, monotonicity, pre-video audio
dropping, the queue cap and drop counting without a device.

Unverified without a device: whether frames now actually arrive from the projection on Realme UI.

## 0.58.0 (versionCode 64) — the bubble comes back, and says why when it cannot

Root cause candidates handled:
- `BubbleService` built its foreground notification with `new Notification.Builder(context)` and no
  channel. On API 26+ that notification is invalid, so `startForeground` throws and the service never
  becomes foreground (the process is then killed, so no bubble). It now creates a "bubble" channel and
  builds with `Notification.Builder(this, CH)` on O+, and the whole start path is wrapped so the
  exception is recorded instead of swallowed.
- `Settings.bubbleEnabled` persists the user's choice. `BubbleService.show/hide` set it; MainActivity
  `onResume` and DownloadsActivity `onResume` restart the bubble when it is wanted, the overlay
  permission is granted and the service is not running.
- A reinstall revokes "appear over other apps": the app now says so. The bubble button reads
  "البابل متوقف — دوس لتفعيل إذن الظهور فوق التطبيقات", pressing it opens the permission screen, and
  returning from it starts the bubble automatically.
- `BubbleService.show` checks the permission first and, on any failure, posts a fallback notification
  ("البابل مش شغال" + the reason) that opens the app when tapped. `startBubble` in DownloadsActivity
  toasts the exception plus `BubbleService.status()`.
- Manifest: `android:stopWithTask="false"` on the service, foreground type stays `dataSync`, and the
  view is only ever added on the main thread (onCreate, onStartCommand, the 2 s watchdog on the main
  handler, onConfigurationChanged, onTaskRemoved).

Unverified without a device: whether the missing channel was the whole story; if it is not, the toast
and the notification now carry the exact exception class and message.

## 0.59.0 (versionCode 65) — the recording that "failed" had actually succeeded

- The publish step validated the copy with `new File(saved.path)`. For a MediaStore entry that path is
  the synthetic visible path from `SavePlan.visiblePath`, which `File.exists()` cannot see under
  scoped storage, so a perfectly good recording was reported as "الملف مش موجود".
- `Publish.verify(ctx, saved, expectedLen)`: a MediaStore copy is checked through its content URI
  (SIZE query, size equals the source, stream opens and yields bytes); a plain file is checked
  directly. The row now carries the length at stop and the published size.

## 0.60.0 (versionCode 66) — manual area selection

- `RectPickerService`: a full-screen overlay (TYPE_APPLICATION_OVERLAY, FLAG_SECURE so the frame never
  appears in the recording) drawing a dim mask, the chosen rect, four corner handles, the live size
  label and a confirm bar (إلغاء / تم). Drag the body to move, drag a corner to resize; the rect is
  clamped to the screen, kept even and above the minimum through `RectSpec.normalize`.
- Confirming persists the rect with `Settings.setSavedRect`, which `ScreenRecordService.chooseCrop()`
  already uses when the page has no video rect, so nothing outside the frame is recorded.
- "✂️ حدد المساحة" button above the screen-record button, with the saved size in its label; the
  record button itself shows "· مساحة 720×1280" before starting. Missing overlay permission opens the
  permission screen instead of failing quietly.

## 0.61.0 (versionCode 67) — sites stay usable

- Overlay hiding is now conservative: it only runs while a video is present and NOT playing
  (paused or at t=0), it skips anything interactive or meaningful (input, textarea, select, button,
  a[href], [contenteditable], [role=dialog|menu|listbox|search|button], nav, form, header, any
  element containing them, any element with text), it touches each element at most once, and it only
  sets pointer-events:none — never opacity — so nothing disappears visually.
- Off-site navigation guard restricted: main-frame only, no user gesture, within 6 s of load, and only
  when the registrable domain differs (`baseDomain`, with co.uk-style second levels handled). What it
  blocks is logged as `blocked-offsite:<host>`.
- Per-site "وضع متوافق" and "إيقاف حجب الإعلانات لهذا الموقع" rows in the page menu, remembered per
  host. Compatible mode sets `window.__vgCompat` on the page (the overlay routine exits immediately)
  and also bypasses the navigation guard.

## 0.62.0 (versionCode 68) — start/stop from the shade

- `RecordTileService`: a Quick Settings tile "تسجيل الشاشة". Inactive → starts the same consent hop as
  the bubble; Active (while recording) → stops. The label flips between "تسجيل الشاشة" and
  "إيقاف التسجيل". Missing overlay permission opens the app instead of failing.
- `ScreenRecordService` calls `RecordTileService.refresh()` on start and stop so the tile state is
  current; `TileService.requestListeningState` drives the update.
- Bubble window: cutout mode SHORT_EDGES (API 28+) on top of FLAG_LAYOUT_IN_SCREEN and
  FLAG_LAYOUT_NO_LIMITS, so it stays reachable over immersive/fullscreen video.

## 0.63.0 (versionCode 69) — TikTok media from the page's own JSON

- TikTok pages have no <video>/<source>: the media URLs live in embedded JSON. `PageScanScript` now
  reads the page's JSON blobs (SIGI_STATE, __UNIVERSAL_DATA_FOR_REHYDRATION__, __NEXT_DATA__ and any
  script whose type contains "json") and pulls every http(s) token that contains ".mp4" or
  "/video/tos/", covering playAddr, downloadAddr, play_addr, url_list and playApi. Escaped "\/" is
  unescaped before reporting. It runs inside the per-tab scan (1.5 s interval + MutationObserver), so
  it also works when the player is built later.
- Only on tiktok.com hosts; the app-scheme links (snssdk1233://aweme/detail/...) are still swallowed by
  SiteRules and the https page is what loads.
- Also merged from the outside patch: the independent muxer re-check after WAIT_AUDIO_MS (so a missing
  audio format cannot stall the muxer with no further codec callback), the audio-pump exception note,
  and TikTok short links now load straight in the WebView instead of a native HEAD resolve.
- tests/lp_test.js is 42 checks: playAddr, escaped downloadAddr, url_list inside a JSON script, and
  nothing extracted on a non-TikTok host.

## 0.63.0 (versionCode 69) — TikTok media from the page's own JSON

- TikTok pages have no video/source element: the media URLs live in embedded JSON. PageScanScript now
  reads the page's JSON blobs (SIGI_STATE, __UNIVERSAL_DATA_FOR_REHYDRATION__, __NEXT_DATA__ and any
  script whose type contains "json") and pulls every http(s) token containing ".mp4" or "/video/tos/",
  covering playAddr, downloadAddr, play_addr, url_list and playApi. Escaped backslash-slash is
  unescaped before reporting. It runs inside the per-tab scan (1.5 s interval + MutationObserver), so it
  also catches a player built later.
- Only on tiktok.com hosts; app-scheme links (snssdk1233://aweme/detail/...) are still swallowed by
  SiteRules and the https page is what loads.
- Also merged from the outside patch: the independent muxer re-check after WAIT_AUDIO_MS (so a missing
  audio format cannot stall the muxer with no further codec callback), the audio-pump exception note,
  and TikTok short links loading straight in the WebView instead of a native HEAD resolve.
- tests/lp_test.js is 42 checks: playAddr, escaped downloadAddr, url_list inside a JSON script, and
  nothing extracted on a non-TikTok host.

## Surf 0.65.0 (versionCode 71) — new name, DuckDuckGo-style chrome, security defaults

- Renamed to **Surf**: app label, notification titles, diagnostics header, and the save folders
  (Movies/Surf, Music/Surf, Download/Surf). The internal package stays `com.vidgrab.app` so updates
  install over the existing app; the name the user sees is Surf.
- Fire button (🔥) moved to the top bar next to the address field, the way DuckDuckGo has it: it opens
  a small sheet with "امسح التاب الحالي" and "امسح كل التابات والبيانات" (the second confirms first).
  The tab strip got a "＋" chip for a new tab.
- No site is blocked by default: `Settings.blockerOn` defaults to false. Per-site and global toggles
  remain in the page menu.
- Security: mixed content NEVER_ALLOW; geolocation disabled by default; Safe Browsing enabled on API
  26+; http URLs are upgraded to https before loading; camera/mic and location requests always show our
  own allow/deny dialog and are never remembered; APK downloads are never opened on a single tap (an
  explicit warning dialog stands in the way); REQUEST_IGNORE_BATTERY_OPTIMIZATIONS permission removed.

## Surf 0.66.0 (versionCode 72) — private tab

- `Tab.incognito`: opening one clears that host's cookies first, so the page starts logged out; closing
  it runs the same wipe as the fire button (page storage, host cookies, cache, history) and destroys
  the WebView. The tab chip is prefixed with a mask so it is obvious which tab is private.
- Reached from the fire sheet: "تاب خاص (تخفّي) — بيتقفل ويتمسح لوحده".
- Honest limitation: WebView has one shared cookie jar (per-instance profiles need androidx.webkit's
  ProfileStore on API 33+ and we ship zero dependencies), so a private tab cannot run a *parallel*
  session at the same time as a normal tab; it is cleaned at open and at close instead.

## Surf 0.67.0 (versionCode 73) — DuckDuckGo-shaped chrome

- Sea palette everywhere (BG #071A26, cards #0D2837/#14384C, accent turquoise #2DD4BF) in both the
  code palette and res/values/colors.xml; new launcher foreground (waves + flame).
- Top bar order is DuckDuckGo's: overflow (⋮) first so it lands at the far right in RTL, then the
  rounded address pill, then back/reload/download/settings.
- Overflow menu: تاب جديد · وضع التخفّي · الحرق · مانع الإعلانات (label shows the current state) ·
  الهيستوري · الإعدادات · عن التطبيق.
- `History` (new): local list of the last 200 visits in SharedPreferences, newest first, private tabs
  never recorded, wipeable from the menu.
- Fire sheet: current tab, private tab, everything (with a confirm), cancel.

Mockups for review were rendered from HTML with the same palette (home / menu open / fire sheet).

## Surf 0.68.0 (versionCode 74) — browser long-press menus

- Link long-press: تنزيل الرابط · فتح في تاب جديد · فتح في تاب في الخلفية · فتح في نافذة جديدة ·
  نسخ عنوان اللينك · نسخ النص (when the element has text) · مشاركة · فتح في المتصفح الخارجي.
- Image long-press: تحميل الصورة · فتح الصورة · نسخ الصورة (fetched to cache, put on the clipboard as
  a content URI through FileShareProvider) · نسخ لينك الصورة · بحث بالصورة.
- The injected scripts and the Android-side probe now report the element's own text, so "نسخ النص"
  copies what the user actually long-pressed.
- Honest note: "فتح في نافذة جديدة" opens a selected new tab; WebView has no separate windows.

## Surf 0.69.0 (versionCode 75) — light theme, top-right menus, language switch
- Whole app on the light palette (Ui.BAR/BG/CARD…), Theme.Material.Light.NoActionBar, light status/nav bars.
- Chrome rebuilt: top bar = privacy shield mark · wave+wordmark · Flush · ⋯ (rightmost); bottom bar = back, forward, wave (home), tab counter (opens the tab strip). Address row only while a page is open.
- All menus drop from the top-right, under the ⋯ (presentMenu sets window gravity TOP|END, y=58dp).
- Start page (native, in MainActivity.buildHome): wave + surf + tagline, private search pill, progress track, tracker line, 8 shortcuts. Shortcut 8 is History, not Bookmarks (no bookmarks feature yet).
- Flush sheet reduced to two choices: clear this tab / clear all tabs (+ cancel). Name stays "Flush" in both languages.
- Language: Settings only (Arabic/English), saved in prefs key "lang", applied with recreate(); T.t(ar) looks the English up in Strings.MAP, falls back to Arabic. 344 strings translated.
- Launcher icon generated from the user's PNG (mipmap-*/ic_launcher.png + adaptive foreground + monochrome); the shield is not used inside the UI.
- Downloads and the videos sheet moved into the ⋯ menu.
- NOT verified: no device/emulator here — startup, menu placement, RTL truncation, icon masking, real downloads/recording.

## Surf 0.70.0 (versionCode 76) — address bar on home, local suggestions, tab cards, download progress
- Address row is always visible (home included); suggestions panel sits under it and is local only: the typed text, the user's own History, and the built-in shortcut sites. No network suggestion service.
- Tab counter opens a card switcher (2-column grid, title + host + ×, tap to switch, "+ new tab" card). Menus close on New tab.
- Flush: "clear all tabs" now runs straight away (no second confirm) and also wipes the download list (records only, files stay).
- Downloads screen: no more "ready to download" video section; each active row has a progress bar, percentage and bytes-left line; done rows have a delete-file icon next to the delete-record icon.
- Refresh: address-row reload button (always visible) plus a "refresh page" row in the ⋯ menu.
- Still NOT verified on a device: suggestion list behaviour, card switcher, live progress, file deletion, download-list wipe.

## Surf 0.72.1 (versionCode 79) — home cleanup, page button, screen recording into Settings
- Home: progress track and the "0 trackers blocked" line removed; address bar on home shows the hint, not surf://home.
- In-page download button (assets/page.js): only the biggest visible video gets one, it can be dragged (and stays where dropped), close button unchanged.
- Settings: new switch for the in-page button (long-press only when off) and a switch for the floating screen-recording bubble.
- Screen recording now starts from Settings (audio pick → capture consent → StartRecorderActivity); removed from the downloads screen together with the area picker, tee button, bubble button, self-tests, OEM help and the recording banners.
- Downloads rows: row-x icon forgets the record only, trash deletes the file (with confirmation).
- Notification: cancel action per download already existed; the service stops foreground and clears it when the queue empties.

## Surf 0.73.0 (versionCode 80) — dialogs follow the app's light theme
- Root cause: dialogs were built with android.R.style.Theme_Material_Dialog_Alert, which follows the phone's dark mode.
- Added res/values/styles.xml SurfDialog (parent Theme.Material.Light.Dialog.Alert, white window background, dark text, teal accent, forceDarkAllowed=false) and replaced all 25 dialog call sites (MainActivity 18, DownloadsActivity 6, MediaSheet 1).
- AppTheme: forceDarkAllowed=false, isLightTheme=true; WebView algorithmic darkening / force-dark turned off so pages are not repainted.
- Ui.toast(): custom light toast; MainActivity.toast now uses it. Downloads screen toasts still use the system style.

## Surf 0.73.1 (versionCode 81) — menu no longer re-opens after a choice
- addMenuRow now: suppressMenuUntil = now+1500ms, dismiss the dialog, then run the action 120ms later.
- handleLongPress (touch path) and handleLongPressJson (page path) both bail out while suppressMenuUntil is in the future.

## Surf 0.74.0 (versionCode 83) — Claude's changes integrated
- Source replaced with the user's Claude-modified set (72 classes). Real changes: new TabsPage.java (full-screen tab page: GridView of cards with per-tab preview + title + ×), MainActivity (wires the page, captures thumbnails via View.draw into 360x414 RGB_565 bitmaps, settings turned into a grouped overlay page), LongPressScript (no double reporting: 2.5s window + finger-still-down check), Strings (+new keys), build.sh (83 / 0.74.0).
- Builds clean; no fixes were needed.
- Caveat: WebView.draw() thumbnails can come out blank for video/WebGL pages and only cover the visible viewport.

## Surf 0.74.1 (versionCode 84) — background tab no longer covers the current page
- newTab(): the new WebView is added GONE unless it is being selected, so "open in background tab" leaves the current page on screen. selectTab() still shows it later.

## Surf 0.75.0 (versionCode 85) — automatic DRM grant on known streaming sites
- Settings.drmAuto (prefs "drm_auto", default true) + Settings switch in the privacy group.
- MainActivity.Chrome.onPermissionRequest: when the only requested resource is PROTECTED_MEDIA_ID, drmAuto is on and the tab's host is in DRM_SITES (suffix match), grant silently; otherwise prompt as before.
- DRM_SITES: spotify, netflix, shahid (+mbc), youtube/music.youtube, primevideo/amazon, anghami, soundcloud, twitch, disney+, starzplay, osn/osnplus, watch.iq, viu, max, hulu, tv.apple, crunchyroll.

## Surf 0.75.1 (versionCode 86) — image vs video long-press classification
- handleLongPressJson: <img> always gets the image sheet; <video>/<audio> get the video sheet; anything else is decided by the URL path extension only (isVideoUrl / isImageUrl, query and fragment stripped). M3u8.kindOf no longer decides.
- Image links (jpg/png/webp/gif/...) open the image sheet; an image inside a link gets both image and link options.
- Known gap: CSS background-image elements are not reported by the long-press script at all.

## Surf 0.75.3 (versionCode 88) — no cancel row in long-press sheets, tap outside closes
- Removed the "إلغاء" row from showVideoMenu (the image/link sheets never had one). The Flush sheet keeps its cancel.
- presentMenu now sets setCancelable(true) + setCanceledOnTouchOutside(true) explicitly; onBackPressed already dismisses the menu, then the overlay, then page history.

## Surf 0.75.4 (versionCode 89) — image sheet rows
- Image sheet order: تنزيل الصورة · فتح الصورة (same tab) · فتح الصورة في تاب جديد · مشاركة الصورة · نسخ لينك الصورة · نسخ الصورة · بحث بالصورة.
- New labels use T.t(ar, en) so Strings.java needs no change.

## Surf 0.76.2 (versionCode 92) — private-tab indicator, link sheet, refresh, translations, new icon
- Private tab: top bar tinted #F3EEFF, 2dp purple line under it, "🕶 خاص" chip at the start of the bar, the shield mark turns purple, and the tab card in TabsPage gets a purple border/tint.
- Link sheet: "open in background tab" removed; "open in new tab" now loads behind the current page (newTab(link,false)).
- Refresh: icon always in the address row; menu row is T.t("تحديث","Refresh").
- Translations: 23 missing keys added to Strings.java (+ older About/clear/OEM texts), English wording for the download progress lines.
- Icon: adaptive = flat #F1F7F9 background + wave at 58% of the canvas inside the safe zone; monochrome silhouette; legacy mipmaps use the glossy circle artwork at 48/72/96/144/192.

## Surf 0.76.3 (versionCode 93) — «السجل» naming + Flush really clears the history + no intent:// entries
- Naming: no «هيستوري» anywhere; the list is «السجل» in the ⋯ sheet, the sheet itself is «سجل التصفح», and the clear row is «مسح البيانات» / Clear data. Settings row is «مسح البيانات…» and the clear dialog title «مسح البيانات».
- Flush (all tabs) now also wipes the app's own history list (SharedPreferences "history", commit, not apply). Flush on one tab drops that site's entries from the list.
- History.add only records http(s); intent:// links become the real web page (scheme=https / S.browser_fallback_url) or are dropped. Old intent entries no longer show.
- History sheet's «مسح البيانات» clears list + cookies + cache + site data (page localStorage/IndexedDB/SW in every tab, WebStorage, WebViewDatabase) and reopens the sheet showing «مفيش سجل محفوظ».
- Settings clear path (HistoryCleaner) clears the app history list too when the history option is checked.
- Flush sheet lost its «إلغاء» row (two choices only, matches the long-press sheet rule).

## Surf 0.76.4 (versionCode 94) — one tap opens a link again
- Cause: the ad-redirect guard in shouldOverrideUrlLoading blocked any cross-site main-frame navigation within 6 s of load when request.hasGesture() was false, and WebView reports false for ordinary link taps. The first tap on a search result was swallowed as "blocked-offsite".
- Fix: the decision moved to pure NavGuard.isAdJump(...), which never fires while a finger is down or within 1.5 s of a lift, so a tap always wins; real no-touch redirects are still blocked.
- Long-press: a sheet now needs a finger still on the page (or lifted <250 ms ago), so a plain tap cannot open a sheet after the fact. Long press itself unchanged (480 ms, same sheets).
- NavGuard covered by a 10-case JVM test (tap, finger-down, auto redirect, >6 s, not loaded, same site, has gesture, compat mode, subframe, old lift).

## Surf 0.76.5 (versionCode 95) — tabs screen closes itself when the last tab goes
- closeTab() now notices when the closed tab was the last one: it opens a fresh home tab, closes the tabs page and shows the home page instead of an empty grid.
- Flush (all tabs) also closes the tabs page, so Flush from the tabs screen lands on home too.
- Closing any tab while others remain still keeps the tabs screen open (unchanged).

## Surf 0.76.6 (versionCode 96) — private mode: full violet theme, a way out, inheritance
- Theme: Ui palette is now switchable. In a private tab the page background, address row, bottom bar, tab strip, home page (rebuilt), sheets, dialogs and toasts all turn violet (#F7F2FF bg / #EFE6FF bars / #DCCDFF lines / #6D4AFF accent). Switching back to a normal tab restores the light palette the same way.
- Exit: the overflow menu shows «خروج من الوضع الخاص» while the current tab is private; it keeps the page open, drops the incognito flag (so closing it no longer wipes data), restores the light theme and shows a toast.
- Inheritance: newTab(url, select) now inherits private mode from the current tab, so «فتح في تاب جديد» from a long press (and the + button, history entries, shortcuts) stays private. Fresh fallback tabs (last tab closed, Flush) are always normal; the explicit private entry still wipes the host's cookies, inherited tabs do not.

## Surf 0.76.7 (versionCode 97) — new-window requests become tabs
- setSupportMultipleWindows(true): the app already had an onCreateWindow handler but the setting was false, so target=_blank / window.open loaded in the same tab.
- New handler: a throwaway WebView catches the requested URL, then a real tab opens (private when the opener is private). A tap-driven request takes over the screen; one that opened by itself goes to a background tab, and a non-tap window on an ad host is dropped.
- File links in a new window (mp4/m3u8/mpd/pdf/zip/apk/images/blob/data) go to the normal download path instead of a tab - NewWindow.isFileLink with a 12-case JVM test.

## Surf 0.76.8 (versionCode 98) — ad popups and ad redirects on download sites
- Ad blocking is ON by default now (Settings.blockerOn defaulted to false).
- New windows without a real user gesture are dropped outright (marked newwindow-blocked); file links in a new window still go to the download path.
- NavGuard v2: a main-frame navigation with no gesture, no finger down, no tap in the last 2.5 s, cross-site, not a file link, not a host this tab already visited and not compat mode is treated as an ad redirect and blocked - at any time on the page, not only in the first 6 s.
- New OverlayScript (injected when the blocker is active, and on tab switch): hides fixed/absolute click-catchers covering >=60% of the viewport with z-index >=500, no text over 40 chars, no input/button/select/video, and not over a video.
- block_extra.txt gained sxlzbz.com (an ad script found on the reported download page).
- Verified the reported page in a real browser: my3cloud.com/d/... serves a DoodStream embed; the "Download Now" button is a #download_now hash link handled by external ad scripts (sxlzbz.com, td.antsyunboned.com, ww.ozotypealisp.com, c.adsco.re, blockadsnot.com). The base domains of all but sxlzbz.com were already in the compiled host list.

## Surf 0.76.9 (versionCode 99) — real presses pass, long press works under player layers, bubble toggle in the menu
- New TapScript: the page reports its own clicks (a click anywhere, or a lift on a link/button/role=button) to Java; the redirect guard treats a press within 10 s as the user's own, so "original video" and similar buttons always navigate. Grace raised 2.5 s -> 10 s.
- Long press: the hit test now finds the video the finger is really over (closest ancestor, then any <video> whose rect contains the point), so a transparent click layer over a player no longer hides the menu. A JSON answer with nothing actionable no longer marks the gesture spent, so the WebView hit-test fallback still runs.
- Overflow menu has a permanent row «زرار التحميل على الفيديو: مفعّل/متوقف» that turns the in-page download button back on or off (same setting as the settings switch).

## Surf 0.76.10 (versionCode 100) — readable row icons + pause/resume in the notification
- Every icon vector shipped with android:tint="#E7EEF6" (near white, made for a dark UI): 14 drawables retinted to #142F44, so the row icons, the top bar back/reload, the tabs card × and the media sheet are visible on the light surfaces. Media thumbnails stay black, so their play/placeholder icons keep a white filter.
- DownloadsActivity/DownloadsDialog iconBtn takes a colour and a 44dp touch target (was 36): pause/resume/convert teal #1D768D, cancel/delete red #B4483C, share/open/remove-row ink #142F44.
- Download notification now has Pause (running) or Resume (paused/failed) next to Cancel, so a download can be stopped and continued without opening the app.

## Surf 0.76.11 (versionCode 101) — blob downloads, ad windows, iframe players, sniffer diagnostics
- blob: URLs: the old path just said "the page built it" and stopped (the diagnostics showed "unknown protocol: blob"). Now the page reads the blob with fetch + FileReader and streams it to Java in 384 KB chunks (BlobDownload), which publishes it into the Surf folder like any other file. A MediaSource blob (live player) cannot be read: the user gets a clear message to use the record button instead of a broken file.
- New windows: the decision is now NewWindow.decide (6-case JVM test). No real page press -> dropped; press on the same site or on the link that was pressed -> foreground tab; press that opens another site -> background tab; file link -> download.
- Long press on an <iframe> (player hosted in another frame) opens the media sheet with what the network layer found.
- Page scripts re-armed on onPageCommitVisible for single-page sites.
- Diagnostics now mark netsniff:<n> so a report says whether the Java network layer saw any media.

## Surf 0.76.12 (versionCode 102) — memory-video dialog + pull to refresh
- When a blob cannot be read (MediaSource player) the toast is gone: a dialog stays until answered, with «سجّل من داخل المتصفح» (arms TeeSession right away) and «تمام».
- In-browser recording from the browser itself: toggleTeeRecording() arms TeeSession with a temp file and saves the result as MP4 into the Surf folder; while armed, the ⋯ menu shows «⏹ وقّف التسجيل واحفظ».
- Pull to refresh: TapScript reports window.scrollY (Android.scrollPos); the touch watcher reloads the visible tab when the page is at the top and the finger drags down past 90dp (and the drag is mostly vertical). Not armed on the home page, and never fires while a sheet is open.

## Surf 0.76.13 (versionCode 103) — long press downloads like the floating button
- Root cause: the bubble went through onVideoEvent -> resolveVideoUrl(src, tab) (falls back to the best stream the network layer found for the tab), while the long-press sheet called startDownload(src) directly. On an MSE player src is a blob:, so the sheet hit the "not a file" path even though the sniffer had the real stream.
- The sheet's «تنزيل الفيديو» now calls resolveVideoUrl first, keeps the resolved referer/UA, and only shows the memory dialog when nothing downloadable exists at all (src blob and no sniffed stream); otherwise it shows the specific reason.
- «اختيار الجودة» also resolves first, so the quality list is built from the real manifest.

## Surf 0.76.14 (versionCode 104) — pause / cancel buttons actually fire
- Cause: the downloads list was rebuilt from scratch on every progress tick (refresh runnable, 700 ms). A rebuild between ACTION_DOWN and ACTION_UP destroys the view that took the touch, so the click never completed and the download kept going.
- Fix: the list (and the in-browser downloads dialog) set a touching flag on ACTION_DOWN and skip any rebuild until ACTION_UP/CANCEL, then render once. The buttons keep their own onClick and run pause/resume/cancel immediately.
- Cancel now also takes the row away: CANCELLED records are skipped in the list and the record is removed ~0.9 s after the service cleans its temp files.
- Pause sets the record to PAUSED through StopException, which the card («متوقف مؤقتًا») and the notification (now showing «استكمال») both read.

## Surf 0.76.15 (versionCode 105) — download and playback speed
- Download engine: read buffers raised (chunk threads 32 KB -> 128 KB, single stream 64 KB -> 256 KB, HLS segment fetch 16 KB -> 64 KB with a pre-sized buffer from Content-Length, concat 64 KB -> 512 KB). The 8-connection cap contradicted the setting (max 16): it now honours up to 16. Engine already used Range requests + parallel chunks + resume sidecar; no extra layer between socket and file.
- Playback: nothing in the app buffers media. shouldInterceptRequest returns null for media, segment URLs are skipped by the sniffer, tee only runs when armed, no request headers are rewritten (Range untouched). setMediaPlaybackRequiresUserGesture(false) and hardwareAccelerated=true were already in place.
- First-second cost from our page scripts reduced: PageScanScript scan 1.5s -> 3s and unhide 1s -> 2.2s, RectScript 2s -> 4s, TapScript polling timer replaced by a scroll listener, page.js scan 1.2s -> 2s and manifest scrape every 10s (200 KB cap), scanPage poll 1.2/2.5s -> 2/4s, OverlayScript rewritten to sample 5 points with elementsFromPoint instead of styling every element.

## Surf 0.76.16 (versionCode 106) — pause/cancel: instant feedback and a touch-proof list
- The 0.76.14 guard was on the wrong view: a ViewGroup's OnTouchListener only sees touches no child consumed, so a tap on the icon never set the flag and the rebuild race stayed. The activity now overrides dispatchTouchEvent, which sees every touch before the view tree, and blocks all rebuilds until the finger lifts.
- Pause/resume flip the record state locally in the same tap (icon changes immediately) and then send the command; the next render reads the service's state, so a late answer wins.
- Cancel tells the service first, then removes the row in the same tap (was: 900 ms later).
- DownloadService.onCreate marks records left RUNNING/QUEUED by a killed process as PAUSED, so a stale row offers resume instead of a dead pause button.
- Same optimistic behaviour in the in-browser downloads dialog.

## Surf 0.76.17 (versionCode 107) — the sheet follows the element, data: URLs save
- Image rows only when the pressed element really is an image (tag img with its own src). Before, any link whose URL ended in .jpg/.svg got «تنزيل صورة»; that is why a plain Wikipedia link offered it.
- Link rows now follow the element too: «فتح» for a page, «تنزيل الملف» only when the link is a file (mp4/m3u8/pdf/zip/image/data:), then new tab, new window, copy link, copy text, share, external browser.
- data: URLs no longer reach the HTTP layer (that was the "unknown protocol: data" note): startDownload routes them to saveDataUrl, which decodes base64 and saves into the Surf folder with the right extension.

## Surf 0.76.18 (versionCode 108) — delete works on every row, retry on failed rows
- The delete button on failed/cancelled rows was the only handler that removed the record without repainting the list, so the row stayed until some other tick. It now removes, repaints on the spot and toasts «اتشال من القايمة», which also tells the next report whether the tap landed at all.
- Failed rows carry an explicit «إعادة المحاولة» chip (teal outline) instead of relying on a play glyph; it queues the record locally, repaints, then asks the service to resume. Paused rows keep the play icon.
- Both paths share retryDownload(), which sets state QUEUED, clears the error and re-renders before the service answers.

## Surf 0.76.19 (versionCode 109) — long-press sheet matches the element, short menu
- Link press (element inside <a>, including an <img> inside a link): link rows only, never image rows. The early img branch passed both href and src, which is why a Google goto link produced 12 rows.
- Link menu trimmed to 6: فتح / فتح في تاب جديد / نسخ عنوان اللينك / مشاركة اللينك / تنزيل الملف (only when the link is a file) / فتح في المتصفح الخارجي. «فتح في نافذة جديدة» and «نسخ النص» removed.
- Image-only menu trimmed (download / open / share / copy image / copy image link / image search); «فتح الصورة في تاب جديد» removed.

## Surf 0.76.20 (versionCode 110) — one classifier for the press, anchored popup instead of the sheet
- Classification now has a single choke point: `PageMenu.kind(tag, href, src)` returns LINK, IMAGE or NONE, and a link always wins. `showPageMenu` drops any image argument whenever a link is present, so a caller cannot build a mixed menu. The long-press handler and the hit-test fallback both go through it; the old early `img` branch that passed href+src together is gone. Verified with a 7-case JVM test, including the exact `google.com/goto?url=…` anchor with a thumbnail `<img>` inside it → LINK.
- The long-press menu is now `AnchorMenu`: a `PopupWindow` card (288dp wide, icon + label rows, 14dp radius, elevation) shown at the touch point captured on ACTION_DOWN, flipped above the finger when it would run off the bottom, clamped to the screen edges, dismissed by an outside tap or Back. It replaces the full-screen sheet for page, image and video menus. Raw screen coordinates are converted to window coordinates before `showAtLocation`, so the status bar offset does not push the card down.
- Link menu inside the popup, as the user listed it: فتح / فتح في تاب جديد / فتح في الخلفية / نسخ عنوان اللينك / نسخ نص اللينك / مشاركة اللينك / فتح في المتصفح الخارجي, plus تنزيل الملف only when the link is a file.

## Surf 0.76.21 (versionCode 111) — short menu labels, protected sites, 0.76.20 fixes
- Menu labels shortened to the user's list: فتح / تاب جديد / في الخلفية / نسخ العنوان / نسخ النص / مشاركة / [تنزيل الملف] / حماية من الفلش (or شيل الحماية) / متصفح خارجي. Image and video menus got the same treatment.
- The popup card now sizes to its longest row (168dp floor, 320dp ceiling, screen width minus 8dp each side) instead of a fixed 288dp, and its height is the measured height clamped to 62% of the screen, so a long menu scrolls instead of overflowing.
- Protected sites (`Guard`): a host list in prefs (`protected_hosts`), an entry also covering its subdomains. Managed from Settings → الخصوصية → المواقع المحمية (add/remove), from ⋯ (حماية من الفلش / شيل الحماية) and from the link long-press menu.
- Flush respects it (`Wipe`): all cookies are removed then the protected hosts get theirs back (one-year life, since the browser does not expose the original expiry); site storage is wiped origin by origin for every host we know (history + open tabs) instead of `deleteAllData`, so protected origins are never visited; cache, form data and history still go entirely; tabs close as before.
- Per-tab Flush on a protected site does not wipe: it offers to close the tab only.
- Settings → مسح البيانات takes the same path, so protected sites survive there too.
- Both pure parts are covered by JVM tests: `PageMenu.kind` (7 cases incl. an img inside a google.com/goto anchor → LINK) and `Guard.normalize/covered` (14 cases).

## Surf 0.76.22 (versionCode 112) — every menu row runs again, the card hugs its content, tab-new first
- No-op rows (all three long-press menus): `AnchorMenu` ran each row's action with `v.postDelayed(action, 40)` after dismissing the popup. A dismissed popup's row views are detached, and `View.post()` on a detached view only queues into ViewRootImpl's run queue, which runs when the view is attached again — never. Every item in the link, image and video menus was therefore dead. The action is now posted on a Handler bound to the main looper.
- Card width: the label TextView had `width=0, weight=1` inside a horizontal LinearLayout that is measured with an AT_MOST width, so the row took the whole available width (the 320dp ceiling) and the card with it. The label is now WRAP_CONTENT with no weight, so the card measures to icon + gap + longest label + padding; the ceiling only matters for a very long host.
- Card direction: the card now follows the app language (Arabic -> RTL) instead of the phone's locale, so the icon sits at the start like the mockup.
- «تاب جديد» is the first row of the link, image and video menus.
- Image menu also got «حماية من الفلش» (it was the only element menu without it).
- Video menu: «نسخ اللينك» copies the resolved stream URL instead of a blob: handle; the header falls back to the page host when the element's URL has no host (blob:/data:).
- Flush sheet: «امسح كل التابات» now goes through the confirmation dialog (confirmFireAll existed but was never called), and the per-tab row is hidden when no page is open (it was a silent no-op).
