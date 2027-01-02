import http.server, socketserver, sys, time, threading

PORT = int(sys.argv[1]) if len(sys.argv) > 1 else 8801
T0 = time.time()
WINDOW = 5
counters = {}
lock = threading.Lock()

def published():
    return int((time.time() - T0) / 1.0) + 1

def seg_bytes(n):
    # A real TS body: sync byte at 0 and at the next packet boundary, markers after the header.
    marker = ("SEG%03d-" % n).encode()
    body = bytearray((b"\x47\x40\x11\x10" + marker * 2000)[:8192])
    body[188] = 0x47
    return bytes(body)

class H(http.server.BaseHTTPRequestHandler):
    protocol_version = "HTTP/1.1"
    def log_message(self, *a):
        pass

    def send_text(self, code, body, ctype="application/vnd.apple.mpegurl"):
        data = body.encode()
        self.send_response(code)
        self.send_header("Content-Type", ctype)
        self.send_header("Content-Length", str(len(data)))
        self.end_headers()
        self.wfile.write(data)

    def do_GET(self):
        path = self.path.split("?")[0]
        with lock:
            counters[path] = counters.get(path, 0) + 1
            hits = counters[path]

        if path in ("/live/index.m3u8", "/live/flaky.m3u8"):
            if path.endswith("flaky.m3u8") and hits % 3 == 0:
                self.send_text(500, "boom", "text/plain")
                return
            pub = published()
            first = max(0, pub - WINDOW)
            lines = ["#EXTM3U", "#EXT-X-VERSION:3", "#EXT-X-TARGETDURATION:2",
                     "#EXT-X-MEDIA-SEQUENCE:%d" % first]
            for n in range(first, pub):
                lines.append("#EXTINF:2.0,")
                if n == first + 2:
                    lines.append("#EXT-X-DISCONTINUITY")
                lines.append("seg%d.ts" % n)
            self.send_text(200, "\n".join(lines) + "\n")
            return

        if path == "/live/end.m3u8":
            lines = ["#EXTM3U", "#EXT-X-TARGETDURATION:2", "#EXT-X-MEDIA-SEQUENCE:0"]
            for n in range(6):
                lines += ["#EXTINF:2.0,", "seg%d.ts" % n]
            lines.append("#EXT-X-ENDLIST")
            self.send_text(200, "\n".join(lines) + "\n")
            return

        if path.startswith("/live/seg") and path.endswith(".ts"):
            try:
                n = int(path[len("/live/seg"):-len(".ts")])
            except ValueError:
                self.send_text(404, "no", "text/plain")
                return
            if n >= published():
                self.send_text(404, "not yet", "text/plain")
                return
            data = seg_bytes(n)
            self.send_response(200)
            self.send_header("Content-Type", "video/mp2t")
            self.send_header("Content-Length", str(len(data)))
            self.end_headers()
            self.wfile.write(data)
            return

        self.send_text(404, "no", "text/plain")

class Srv(socketserver.ThreadingMixIn, http.server.HTTPServer):
    daemon_threads = True
    allow_reuse_address = True

Srv(("127.0.0.1", PORT), H).serve_forever()
