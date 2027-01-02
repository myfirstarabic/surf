import http.server, socketserver, time, threading, json, collections

PORT = 8810
T0 = time.time()
PART = 0.5
PARTS_PER_SEG = 2
WARMUP = 1.6
lock = threading.Lock()
hits = collections.Counter()


def state():
    t = time.time() - T0
    parts = int(t / PART) + 1
    complete = 0 if t < WARMUP else (parts // PARTS_PER_SEG)
    return parts, complete


def playlist():
    parts, complete = state()
    lines = ["#EXTM3U", "#EXT-X-VERSION:9", "#EXT-X-TARGETDURATION:1",
             "#EXT-X-PART-INF:PART-TARGET=0.5", "#EXT-X-MEDIA-SEQUENCE:0"]
    seg = 0
    idx = 0
    while idx < parts:
        if seg < complete:
            lines.append("#EXTINF:1.0,")
            lines.append("seg%d.ts" % seg)
            idx += PARTS_PER_SEG
            seg += 1
            continue
        for _ in range(PARTS_PER_SEG):
            if idx >= parts:
                break
            lines.append('#EXT-X-PART:DURATION=0.5,URI="part%d.mp4"%s'
                         % (idx, ",INDEPENDENT=YES" if idx % PARTS_PER_SEG == 0 else ""))
            idx += 1
    lines.append('#EXT-X-PRELOAD-HINT:TYPE=PART,URI="preload.mp4"')
    return "\n".join(lines) + "\n"


class H(http.server.BaseHTTPRequestHandler):
    protocol_version = "HTTP/1.1"

    def log_message(self, *a):
        pass

    def body(self, code, data, ctype="application/vnd.apple.mpegurl"):
        if isinstance(data, str):
            data = data.encode()
        self.send_response(code)
        self.send_header("Content-Type", ctype)
        self.send_header("Content-Length", str(len(data)))
        self.end_headers()
        self.wfile.write(data)

    def do_GET(self):
        p = self.path.split("?")[0]
        with lock:
            hits[p] += 1
        if p == "/ll/index.m3u8":
            self.body(200, playlist())
            return
        if p == "/ll/empty.m3u8":
            self.body(200, "#EXTM3U\n#EXT-X-VERSION:9\n#EXT-X-TARGETDURATION:1\n"
                          "#EXT-X-PART-INF:PART-TARGET=0.5\n"
                          "#EXT-X-PRELOAD-HINT:TYPE=PART,URI=\"preload.mp4\"\n")
            return
        if p.startswith("/ll/part") and p.endswith(".mp4"):
            n = p.split("part")[1].split(".")[0]
            b = bytearray(b"." * 1024)
            b[0] = 0x47
            b[1:6] = ("P%04d" % int(n)).encode()
            b[188] = 0x47
            self.body(200, bytes(b), "video/mp4")
            return
        if p.startswith("/ll/seg") and p.endswith(".ts"):
            n = p.split("seg")[1].split(".")[0]
            b = bytearray(b"." * 1024)
            b[0] = 0x47
            b[1:6] = ("S%04d" % int(n)).encode()
            b[188] = 0x47
            self.body(200, bytes(b), "video/mp2t")
            return
        if p == "/ll/preload.mp4":
            self.body(200, b"X" * 1000, "video/mp4")
            return
        if p == "/stats":
            with lock:
                self.body(200, json.dumps({"preload": hits.get("/ll/preload.mp4", 0),
                                           "hits": dict(hits)}), "application/json")
            return
        self.body(404, "nope")


socketserver.TCPServer.allow_reuse_address = True
with socketserver.ThreadingTCPServer(("127.0.0.1", PORT), H) as srv:
    srv.serve_forever()
