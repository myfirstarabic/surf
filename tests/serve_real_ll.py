import http.server, socketserver, time, threading, json, collections, os

PORT = 8811
DIR = "/tmp/realhls"
T0 = time.time()
STEP = 1.0            # one new part published per second
lock = threading.Lock()
hits = collections.Counter()
segs = sorted([f for f in os.listdir(DIR) if f.endswith(".m4s")],
              key=lambda f: int(f[3:-4]))


def published():
    return min(len(segs), int((time.time() - T0) / STEP) + 1)


def playlist():
    n = published()
    lines = ["#EXTM3U", "#EXT-X-VERSION:9", "#EXT-X-TARGETDURATION:2",
             "#EXT-X-PART-INF:PART-TARGET=1.0", "#EXT-X-MEDIA-SEQUENCE:0",
             '#EXT-X-MAP:URI="init.mp4"']
    for i in range(n):
        lines.append('#EXT-X-PART:DURATION=2.0,URI="%s"%s'
                     % (segs[i], ",INDEPENDENT=YES" if i == 0 else ""))
    nxt = segs[n] if n < len(segs) else segs[-1]
    lines.append('#EXT-X-PRELOAD-HINT:TYPE=PART,URI="%s"' % nxt)
    return "\n".join(lines) + "\n"


class H(http.server.BaseHTTPRequestHandler):
    protocol_version = "HTTP/1.1"

    def log_message(self, *a):
        pass

    def send(self, code, data, ctype):
        self.send_response(code)
        self.send_header("Content-Type", ctype)
        self.send_header("Content-Length", str(len(data)))
        self.end_headers()
        self.wfile.write(data)

    def do_GET(self):
        p = self.path.split("?")[0]
        with lock:
            hits[p] += 1
        if p == "/real/index.m3u8":
            self.send(200, playlist().encode(), "application/vnd.apple.mpegurl")
            return
        if p == "/stats":
            with lock:
                self.send(200, json.dumps({"hits": dict(hits)}).encode(), "application/json")
            return
        name = os.path.basename(p)
        f = os.path.join(DIR, name)
        if name in segs or name == "init.mp4":
            if os.path.exists(f):
                self.send(200, open(f, "rb").read(), "video/mp4")
                return
        self.send(404, b"nope", "text/plain")


socketserver.TCPServer.allow_reuse_address = True
with socketserver.ThreadingTCPServer(("127.0.0.1", PORT), H) as srv:
    srv.serve_forever()
