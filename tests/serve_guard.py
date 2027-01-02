import http.server, socketserver, json, collections, re

PORT = 8814
hits = collections.Counter()
TS = (b"\x47\x40\x11\x10" + bytes(184) + b"\x47" + bytes(1876))
HTML = b"<!DOCTYPE html><html><body>blocked</body></html>"


def ts(n):
    b = bytearray(TS)
    m = ("SEG%d-" % n).encode()
    for i, c in enumerate(m):
        b[4 + i] = c
    return bytes(b)


def playlist(paths, endlist=True):
    lines = ["#EXTM3U", "#EXT-X-TARGETDURATION:6", "#EXT-X-MEDIA-SEQUENCE:0"]
    for p in paths:
        lines += ["#EXTINF:6.0,", p]
    if endlist:
        lines.append("#EXT-X-ENDLIST")
    return ("\n".join(lines) + "\n").encode()


class H(http.server.BaseHTTPRequestHandler):
    protocol_version = "HTTP/1.0"

    def log_message(self, *a):
        pass

    def send(self, code, data, ctype="application/vnd.apple.mpegurl"):
        self.send_response(code)
        self.send_header("Content-Type", ctype)
        self.send_header("Content-Length", str(len(data)))
        self.end_headers()
        self.wfile.write(data)

    def do_GET(self):
        try:
            self.route()
        except Exception:
            import traceback, sys
            traceback.print_exc(file=sys.stderr)

    def route(self):
        p = self.path.split("?")[0]
        hits[p] += 1
        if p == "/guard/good/index.m3u8":
            self.send(200, playlist(["good0.ts", "good1.ts", "good2.ts"]))
            return
        m = re.search(r"/good(\d+)\.ts$", p)
        if m:
            self.send(200, ts(int(m.group(1))), "video/mp2t")
            return
        if p == "/guard/bad/index.m3u8":
            self.send(200, playlist(["bad0.ts", "bad1.ts", "bad2.ts"]))
            return
        if p.startswith("/guard/bad"):
            self.send(200, playlist(["bad0.ts", "bad1.ts", "bad2.ts"]))
            return
        if p == "/guard/html/index.m3u8":
            self.send(200, playlist(["h0.ts", "h1.ts"]))
            return
        if p.startswith("/guard/h") and p.endswith(".ts"):
            self.send(200, HTML, "text/html")
            return
        if p == "/guard/mixed/index.m3u8":
            self.send(200, playlist(["m0.ts", "m1.ts", "m2.ts"]))
            return
        if p == "/guard/m0.ts" or p == "/guard/m2.ts":
            self.send(200, ts(0), "video/mp2t")
            return
        if p == "/guard/m1.ts":
            self.send(200, playlist(["m0.ts", "m1.ts"]))
            return
        if p == "/guard/live.m3u8":
            self.send(200, playlist(["bad0.ts", "bad1.ts"], endlist=False))
            return
        if p == "/echo":
            body = json.dumps({k: v for k, v in self.headers.items()}).encode()
            self.send(200, body, "application/json")
            return
        self.send(404, b"nope", "text/plain")


socketserver.TCPServer.allow_reuse_address = True
with socketserver.ThreadingTCPServer(("127.0.0.1", PORT), H) as srv:
    srv.serve_forever()
