import com.vidgrab.app.HlsDownloader;
import com.vidgrab.app.M3u8;

import java.io.File;
import java.io.IOException;
import java.io.OutputStream;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.HashMap;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Proves the playlist refresh without a device: the test server serves a playlist whose segment
 * URLs are expired (403) until the playlist is re-read, after which the refreshed URLs work.
 */
public class RefreshTest {

    static int pass = 0, fail = 0;

    static void ok(String name, boolean cond, String detail) {
        if (cond) { pass++; } else { fail++; System.out.println("FAIL " + name + (detail == null ? "" : " — " + detail)); }
    }

    public static void main(String[] a) throws Exception {
        // --- pure bits
        ok("403 is expired", HlsDownloader.expired(new IOException("HTTP 403")), null);
        ok("404 is expired", HlsDownloader.expired(new IOException("HTTP 404")), null);
        ok("410 is expired", HlsDownloader.expired(new IOException("HTTP 410")), null);
        ok("500 is not", !HlsDownloader.expired(new IOException("HTTP 500")), null);
        ok("null is not", !HlsDownloader.expired(null), null);
        ok("short read is not", !HlsDownloader.expired(new IOException("مقطع ناقص: 3")), null);
        ok("refreshFrom chains", new HlsDownloader(new HashMap<String, String>())
                .refreshFrom("http://x/y.m3u8") != null, null);

        // --- end to end against a local server
        final ServerSocket server = new ServerSocket(0);
        final int port = server.getLocalPort();
        final AtomicInteger playlistReads = new AtomicInteger(0);
        final AtomicInteger segmentHits = new AtomicInteger(0);
        Thread t = new Thread(new Runnable() {
            public void run() {
                while (!server.isClosed()) {
                    try {
                        Socket s = server.accept();
                        String req = readRequest(s);
                        String path = req == null ? "" : req;
                        if (path.contains("index.m3u8")) {
                            int n = playlistReads.incrementAndGet();
                            // token "v1" first, "v2" after the first re-read: old segments 403.
                            String token = n == 1 ? "v1" : "v2";
                            StringBuilder sb = new StringBuilder();
                            sb.append("#EXTM3U\n#EXT-X-VERSION:3\n#EXT-X-TARGETDURATION:1\n");
                            for (int i = 0; i < 2; i++) {
                                sb.append("#EXTINF:1.0,\nseg").append(i).append(".ts?").append(token).append("\n");
                            }
                            sb.append("#EXT-X-ENDLIST\n");
                            respond(s, 200, "application/vnd.apple.mpegurl", sb.toString().getBytes(StandardCharsets.UTF_8));
                        } else if (path.contains("seg")) {
                            segmentHits.incrementAndGet();
                            if (path.contains("v1")) {
                                respond(s, 403, "text/plain", "expired".getBytes(StandardCharsets.UTF_8));
                            } else {
                                byte[] body = new byte[188 * 4];
                                for (int i = 0; i < body.length; i++) body[i] = (byte) (i % 251);
                                for (int i = 0; i < body.length; i += 188) body[i] = 0x47;
                                respond(s, 200, "video/mp2t", body);
                            }
                        } else {
                            respond(s, 404, "text/plain", new byte[0]);
                        }
                        s.close();
                    } catch (Exception ignored) { }
                }
            }
        }, "refresh-server");
        t.setDaemon(true);
        t.start();

        String playlist = "http://127.0.0.1:" + port + "/index.m3u8";
        File dir = Files.createTempDirectory("vg-refresh").toFile();
        File out = new File(dir, "out.ts");
        HlsDownloader hd = new HlsDownloader(new HashMap<String, String>()).refreshFrom(playlist);
        M3u8 pl = HlsDownloader.load(playlist, new HashMap<String, String>());
        ok("playlist parsed", pl.segments.size() == 2, "size=" + pl.segments.size());
        long bytes = hd.download(out, pl, new File(dir, "parts"), 1, null, new com.vidgrab.app.Control());
        ok("downloaded after refresh", out.exists() && out.length() > 0, "len=" + (out.exists() ? out.length() : -1));
        ok("bytes reported", bytes > 0, "bytes=" + bytes);
        ok("playlist was re-read", playlistReads.get() >= 2, "reads=" + playlistReads.get());
        ok("segments were retried", segmentHits.get() >= 4, "hits=" + segmentHits.get());
        server.close();

        System.out.println("REFRESH pass=" + pass + " fail=" + fail);
        if (fail > 0) System.exit(1);
    }

    static String readRequest(Socket s) {
        try {
            StringBuilder sb = new StringBuilder();
            int c;
            while ((c = s.getInputStream().read()) >= 0) {
                sb.append((char) c);
                if (sb.length() >= 4 && sb.substring(sb.length() - 4).equals("\r\n\r\n")) break;
            }
            String req = sb.toString();
            int sp = req.indexOf(' ');
            int sp2 = req.indexOf(' ', sp + 1);
            return sp >= 0 && sp2 > sp ? req.substring(sp + 1, sp2) : req;
        } catch (Exception e) {
            return null;
        }
    }

    static void respond(Socket s, int code, String type, byte[] body) {
        try {
            OutputStream os = s.getOutputStream();
            String head = "HTTP/1.1 " + code + (code == 200 ? " OK" : " ERR") + "\r\n"
                    + "Content-Type: " + type + "\r\n"
                    + "Content-Length: " + body.length + "\r\n"
                    + "Connection: close\r\n\r\n";
            os.write(head.getBytes(StandardCharsets.UTF_8));
            os.write(body);
            os.flush();
        } catch (Exception ignored) { }
    }
}
