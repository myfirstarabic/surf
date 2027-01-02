import http.server, socketserver, os, sys, time
from urllib.parse import urlparse, unquote

ROOT = os.path.join(os.path.dirname(os.path.abspath(__file__)), "www")
PORT = int(sys.argv[1]) if len(sys.argv) > 1 else 8799

class H(http.server.BaseHTTPRequestHandler):
    protocol_version = "HTTP/1.1"

    def log_message(self, *a):
        pass

    def do_GET(self):
        path = unquote(urlparse(self.path).path)
        fpath = os.path.join(ROOT, path.lstrip("/"))
        if not os.path.isfile(fpath):
            self.send_response(404); self.send_header("Content-Length", "0"); self.end_headers(); return
        size = os.path.getsize(fpath)
        no_range = path.startswith("/norange")
        rng = self.headers.get("Range")
        start, end = 0, size - 1
        partial = False
        if rng and not no_range:
            try:
                spec = rng.split("=", 1)[1]
                a, b = spec.split("-", 1)
                start = int(a) if a else 0
                end = int(b) if b else size - 1
                if end >= size: end = size - 1
                partial = True
            except Exception:
                partial = False
        length = end - start + 1
        self.send_response(206 if partial else 200)
        ctype = "application/octet-stream"
        if fpath.endswith(".m3u8"): ctype = "application/vnd.apple.mpegurl"
        elif fpath.endswith(".mp4"): ctype = "video/mp4"
        elif fpath.endswith(".ts"): ctype = "video/mp2t"
        self.send_header("Content-Type", ctype)
        self.send_header("Accept-Ranges", "none" if no_range else "bytes")
        self.send_header("Content-Length", str(length))
        if partial:
            self.send_header("Content-Range", "bytes %d-%d/%d" % (start, end, size))
        self.end_headers()
        slow = path.startswith("/slow")
        with open(fpath, "rb") as f:
            f.seek(start)
            left = length
            while left > 0:
                n = min(32768, left)
                chunk = f.read(n)
                if not chunk: break
                try:
                    self.wfile.write(chunk)
                except (BrokenPipeError, ConnectionResetError):
                    return
                left -= len(chunk)
                if slow:
                    time.sleep(0.06)

class Srv(socketserver.ThreadingMixIn, http.server.HTTPServer):
    daemon_threads = True
    allow_reuse_address = True

Srv(("127.0.0.1", PORT), H).serve_forever()
