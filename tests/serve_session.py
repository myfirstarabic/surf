import http.server, socketserver, time

PORT = 8809
SEG = b"\x47\x40\x11\x10" + bytes(184) + b"\x47" + bytes(1876 * 2 - 185)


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
        cookie = self.headers.get("Cookie") or ""
        if p == "/live.m3u8":
            if "session=ok" not in cookie:
                self.body(403, "no session")
                return
            base = int(time.time())
            lines = ["#EXTM3U", "#EXT-X-VERSION:3", "#EXT-X-TARGETDURATION:1",
                     "#EXT-X-MEDIA-SEQUENCE:%d" % base]
            for i in range(base, base + 3):
                lines.append("#EXTINF:1.0,")
                lines.append("s%d.ts" % i)
            self.body(200, "\n".join(lines) + "\n")
            return
        if p.startswith("/s") and p.endswith(".ts"):
            if "session=ok" not in cookie:
                self.body(403, "no session")
                return
            self.body(200, SEG, "video/mp2t")
            return
        self.body(404, "nope")


socketserver.TCPServer.allow_reuse_address = True
with socketserver.ThreadingTCPServer(("127.0.0.1", PORT), H) as srv:
    srv.serve_forever()
