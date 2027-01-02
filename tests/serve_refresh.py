import http.server, socketserver, time, threading

PORT = 8807
T0 = time.time()
SEG = b"\x47\x40\x11\x10" + bytes(184) + b"\x47" + bytes(1876 * 2 - 185)
lock = threading.Lock()
counter = {"n": 0}


def media_playlist():
    with lock:
        counter["n"] += 1
        base = counter["n"]
    lines = ["#EXTM3U", "#EXT-X-VERSION:3", "#EXT-X-TARGETDURATION:1",
             "#EXT-X-MEDIA-SEQUENCE:%d" % base]
    for i in range(base, base + 3):
        lines.append("#EXTINF:1.0,")
        lines.append("s%d.ts" % i)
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
        expired = time.time() - T0 > 2.5
        if p == "/a.m3u8":
            if expired:
                self.body(403, "expired token")
            else:
                self.body(200, media_playlist())
        elif p == "/b.m3u8":
            self.body(200, media_playlist())
        elif p.startswith("/s") and p.endswith(".ts"):
            self.body(200, SEG, "video/mp2t")
        else:
            self.body(404, "nope")


socketserver.TCPServer.allow_reuse_address = True
with socketserver.ThreadingTCPServer(("127.0.0.1", PORT), H) as srv:
    srv.serve_forever()
