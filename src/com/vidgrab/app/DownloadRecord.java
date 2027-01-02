package com.vidgrab.app;

import org.json.JSONObject;

public class DownloadRecord {
    public static final int QUEUED = 0;
    public static final int RUNNING = 1;
    public static final int PAUSED = 2;
    public static final int DONE = 3;
    public static final int ERROR = 4;
    public static final int CANCELLED = 5;

    public long id;
    public String url = "";
    public String referer = "";
    public String cookie = "";
    public String title = "";
    public String fileName = "";
    public int kind = M3u8.KIND_FILE;
    public int state = QUEUED;
    public long done;
    public long total = -1;
    public int segDone;
    public int segTotal;
    public String note = "";
    public String path = "";
    public String localPath = "";
    public String diagPage = "";
    public String diagManifest = "";
    public String diagStatus = "";
    public String diagHeaders = "";
    public String diagSource = "";
    public String error = "";
    public String quality = "";
    public String ua = "";
    public long speed;
    /** When the speed was last measured: an old figure must not keep an old ETA on screen. */
    public long speedAt;
    public String dispName = "";
    public String mime = "";
    public long created = System.currentTimeMillis();

    public boolean isActive() {
        return state == QUEUED || state == RUNNING;
    }

    public int percent() {
        if (state == DONE) return 100;
        if (kind == M3u8.KIND_HLS && segTotal > 0) return (int) Math.min(100, segDone * 100L / segTotal);
        if (total > 0) return (int) Math.min(100, done * 100L / total);
        return 0;
    }

    /** The speed to show right now: zero when the last measurement is stale. */
    public long liveSpeed() {
        if (speed <= 0) return 0;
        return System.currentTimeMillis() - speedAt > 4000 ? 0 : speed;
    }

    /** "باقي 2:15", or «جاري الحساب» when the speed or the size is not known. */
    public String etaText() {
        return Eta.line(done, total, segDone, segTotal, liveSpeed());
    }

    public String statusLine() {
        switch (state) {
            case QUEUED:
                return "في الانتظار";
            case RUNNING:
                StringBuilder sb = new StringBuilder();
                if (kind == M3u8.KIND_HLS && segTotal > 0) {
                    sb.append("مقطع ").append(segDone).append(" من ").append(segTotal);
                    if (!note.isEmpty()) sb.append(" · ").append(note);
                } else if (total > 0) {
                    sb.append(Naming.prettySize(done)).append(" من ").append(Naming.prettySize(total));
                } else {
                    sb.append(Naming.prettySize(done));
                }
                long sp = liveSpeed();
                sb.append(" · ").append(Eta.line(done, total, segDone, segTotal, sp));
                if (sp > 0) sb.append(" · ").append(Naming.prettySpeed(sp));
                return sb.toString();
            case PAUSED:
                return "متوقف مؤقتًا" + (done > 0 ? " · " + Naming.prettySize(done) : "");
            case DONE:
                return "تم الحفظ في التنزيلات" + (total > 0 ? " · " + Naming.prettySize(total) : "");
            case ERROR:
                return "فشل: " + (error.isEmpty() ? "خطأ غير معروف" : error);
            case CANCELLED:
                return "اتلغى";
            default:
                return "";
        }
    }

    public JSONObject toJson() {
        JSONObject o = new JSONObject();
        try {
            o.put("id", id);
            o.put("url", url);
            o.put("referer", referer);
            o.put("title", title);
            o.put("fileName", fileName);
            o.put("kind", kind);
            o.put("state", state);
            o.put("done", done);
            o.put("total", total);
            o.put("segDone", segDone);
            o.put("segTotal", segTotal);
            o.put("path", path);
            o.put("error", error);
            o.put("quality", quality);
            o.put("created", created);
            o.put("dispName", dispName);
            o.put("mime", mime);
            o.put("localPath", localPath);
            o.put("diagPage", diagPage);
            o.put("diagManifest", diagManifest);
            o.put("diagStatus", diagStatus);
            o.put("diagHeaders", diagHeaders);
            o.put("diagSource", diagSource);
        } catch (Exception ignored) { }
        return o;
    }

    public static DownloadRecord fromJson(JSONObject o) {
        DownloadRecord r = new DownloadRecord();
        r.id = o.optLong("id");
        r.url = o.optString("url");
        r.referer = o.optString("referer");
        r.title = o.optString("title");
        r.fileName = o.optString("fileName");
        r.kind = o.optInt("kind", M3u8.KIND_FILE);
        r.state = o.optInt("state", DONE);
        r.done = o.optLong("done");
        r.total = o.optLong("total", -1);
        r.segDone = o.optInt("segDone");
        r.segTotal = o.optInt("segTotal");
        r.path = o.optString("path");
        r.error = o.optString("error");
        r.quality = o.optString("quality");
        r.created = o.optLong("created");
        r.dispName = o.optString("dispName");
        r.mime = o.optString("mime");
        r.localPath = o.optString("localPath");
        r.diagPage = o.optString("diagPage");
        r.diagManifest = o.optString("diagManifest");
        r.diagStatus = o.optString("diagStatus");
        r.diagHeaders = o.optString("diagHeaders");
        r.diagSource = o.optString("diagSource");
        if (r.state == RUNNING || r.state == QUEUED) r.state = PAUSED;
        return r;
    }
}



