import http.server, socketserver, random

PORT = 8803
PDF = b"%PDF-1.4\n1 0 obj<</Type/Catalog>>endobj\ntrailer<</Root 1 0 R>>\n%%EOF\n" + b"x" * 2000
ZIP = b"PK\x03\x04" + bytes(range(256)) * 40
HTML = ("<!DOCTYPE html><html><head><title>page</title></head><body>hello</body></html>").encode()
random.seed(7)
BIG = bytes(random.getrandbits(8) for _ in range(2_600_000))
MP4 = b"\x00\x00\x00\x18ftypmp42" + b"\x00" * 50000


class H(http.server.BaseHTTPRequestHandler):
    protocol_version = "HTTP/1.1"

    def log_message(self, *a):
        pass

    def send_body(self, body, ctype, disp=None, code=200):
        self.send_response(code)
        self.send_header("Content-Type", ctype)
        self.send_header("Content-Length", str(len(body)))
        self.send_header("Accept-Ranges", "bytes")
        if disp:
            self.send_header("Content-Disposition", disp)
        self.end_headers()
        self.wfile.write(body)

    def do_GET(self):
        p = self.path.split("?")[0]
        rng = self.headers.get("Range")
        if p == "/report.pdf":
            self.send_body(PDF, "application/pdf", 'attachment; filename="report.pdf"')
        elif p == "/get":
            self.send_body(ZIP, "application/zip")
        elif p == "/page":
            self.send_body(HTML, "text/html; charset=utf-8")
        elif p == "/file.bin":
            if rng:
                start, end = rng.replace("bytes=", "").split("-")
                start = int(start)
                end = int(end) if end else len(BIG) - 1
                chunk = BIG[start:end + 1]
                self.send_response(206)
                self.send_header("Content-Type", "application/octet-stream")
                self.send_header("Content-Range", "bytes %d-%d/%d" % (start, end, len(BIG)))
                self.send_header("Content-Length", str(len(chunk)))
                self.send_header("Accept-Ranges", "bytes")
                self.end_headers()
                self.wfile.write(chunk)
            else:
                self.send_body(BIG, "application/octet-stream")
        elif p == "/named":
            self.send_body(PDF, "application/octet-stream",
                           "attachment; filename*=UTF-8''%D8%AA%D9%82%D8%B1%D9%8A%D8%B1.pdf")
        elif p == "/redirect":
            self.send_response(302)
            self.send_header("Location", "/report.pdf")
            self.send_header("Content-Length", "0")
            self.end_headers()
        elif p == "/clip.mp4":
            self.send_body(MP4, "video/mp4")
        else:
            self.send_body(b"not found", "text/plain", code=404)


socketserver.TCPServer.allow_reuse_address = True
with socketserver.ThreadingTCPServer(("127.0.0.1", PORT), H) as srv:
    srv.serve_forever()
