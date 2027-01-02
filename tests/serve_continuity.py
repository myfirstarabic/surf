import http.server, socketserver, time, threading

PORT = 8808
SEG = b"\x47\x40\x11\x10" + bytes(184) + b"\x47" + bytes(1876 * 2 - 185)
TOKEN_TTL = 6.0
lock = threading.Lock()
issued = {"n": 0}


def issue():
    with lock:
        issued["n"] += 1
        n = issued["n"]
    return n, time.time()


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
        p, _, q = self.path.partition("?")
        if p == "/page":
            n, t = issue()
            html = ('<html><body><video></video><script>var cfg={"streamingdomain":"http://127.0.0.1:%d",'
                    '"streampath":"\\/live\\/playlist.m3u8?tok=%d&td=%d"};</script></body></html>'
                    % (PORT, n, int(t * 1000)))
            self.body(200, html, "text/html")
            return
        if p == "/live/playlist.m3u8":
            args = dict(kv.split("=", 1) for kv in q.split("&") if "=" in kv)
            try:
                td = int(args.get("td", "0")) / 1000.0
            except ValueError:
                td = 0
            if time.time() - td > TOKEN_TTL:
                self.body(403, "expired")
                return
            base = int(time.time())
            lines = ["#EXTM3U", "#EXT-X-VERSION:3", "#EXT-X-TARGETDURATION:1",
                     "#EXT-X-MEDIA-SEQUENCE:%d" % base]
            for i in range(base, base + 3):
                lines.append("#EXTINF:1.0,")
                lines.append("s%d.ts?tok=%s" % (i, args.get("tok", "0")))
            self.body(200, "\n".join(lines) + "\n")
            return
        if p.startswith("/live/s") and p.endswith(".ts"):
            self.body(200, SEG, "video/mp2t")
            return
        self.body(404, "nope")


socketserver.TCPServer.allow_reuse_address = True
with socketserver.ThreadingTCPServer(("127.0.0.1", PORT), H) as srv:
    srv.serve_forever()
