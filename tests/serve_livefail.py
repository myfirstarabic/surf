import http.server, socketserver

PORT = 8804
SEG = b"\x47\x40\x11\x10" + bytes(184) + b"\x47" + bytes(1876 * 4 - 185)
VOD = ("#EXTM3U\n#EXT-X-VERSION:3\n#EXT-X-TARGETDURATION:2\n"
       "#EXT-X-MEDIA-SEQUENCE:0\n#EXTINF:2.0,\nseg0.ts\n#EXTINF:2.0,\nseg1.ts\n#EXT-X-ENDLIST\n")
EMPTY = "#EXTM3U\n#EXT-X-VERSION:3\n#EXT-X-TARGETDURATION:2\n#EXT-X-MEDIA-SEQUENCE:0\n"
MASTER_EMPTY = "#EXTM3U\n#EXT-X-STREAM-INF:BANDWIDTH=800000\n"
HTML = "<!DOCTYPE html><html><body>blocked</body></html>"
MPD = '<?xml version="1.0"?><MPD xmlns="urn:mpeg:dash:schema:mpd:2011"></MPD>'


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
        if p == "/vod.m3u8":
            self.body(200, VOD)
        elif p == "/empty.m3u8":
            self.body(200, EMPTY)
        elif p == "/masterempty.m3u8":
            self.body(200, MASTER_EMPTY)
        elif p == "/html.m3u8":
            self.body(200, HTML, "text/html")
        elif p == "/man.mpd":
            self.body(200, MPD, "application/dash+xml")
        elif p == "/403.m3u8":
            self.body(403, "denied")
        elif p == "/seg0.ts" or p == "/seg1.ts":
            self.body(200, SEG, "video/mp2t")
        else:
            self.body(404, "nope")


socketserver.TCPServer.allow_reuse_address = True
with socketserver.ThreadingTCPServer(("127.0.0.1", PORT), H) as srv:
    srv.serve_forever()
