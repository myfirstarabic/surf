import com.vidgrab.app.Control;
import com.vidgrab.app.FileGate;
import com.vidgrab.app.Http;
import com.vidgrab.app.ParallelDownloader;
import com.vidgrab.app.Progress;

import java.io.File;
import java.io.FileInputStream;
import java.util.Map;

public class FileE2E {
    static int pass = 0, fail = 0;
    static final String BASE = "http://127.0.0.1:8803";

    static void ok(String n, boolean c, String d) {
        if (c) { pass++; System.out.println("PASS  " + n); }
        else { fail++; System.out.println("FAIL  " + n + " :: " + d); }
    }

    static byte[] head(File f) throws Exception {
        byte[] b = new byte[512];
        FileInputStream in = new FileInputStream(f);
        int n = in.read(b);
        in.close();
        byte[] out = new byte[n < 0 ? 0 : n];
        System.arraycopy(b, 0, out, 0, out.length);
        return out;
    }

    static class Run {
        String name, ext, contentType;
        long size;
        boolean html;
    }

    static Run fetch(String path, String dispName, String title, File out) throws Exception {
        Map<String, String> h = Http.headers("", BASE + "/");
        Progress p = new Progress() {
            public void onProgress(long done, long total, String note) { }
        };
        Http.FileResult r = ParallelDownloader.download(BASE + path, h, out, 4, p, new Control());
        Run run = new Run();
        run.contentType = r.contentType;
        run.size = out.length();
        run.ext = FileGate.extFor(r.contentType, dispName, BASE + path, r.finalUrl);
        run.name = FileGate.nameFor(dispName, title, BASE + path, run.ext);
        run.html = FileGate.isHtmlPage(dispName, r.contentType, head(out), run.name);
        return run;
    }

    public static void main(String[] a) throws Exception {
        File dir = new File("/tmp/filee2e");
        dir.mkdirs();

        Run pdf = fetch("/report.pdf", "report.pdf", "", new File(dir, "1.part"));
        ok("pdf downloaded", pdf.size > 2000, "size " + pdf.size);
        ok("pdf type", "application/pdf".equals(pdf.contentType), "ct " + pdf.contentType);
        ok("pdf name from disposition", "report.pdf".equals(pdf.name), "name " + pdf.name);
        ok("pdf not html", !pdf.html, "pdf flagged as html");

        Run zip = fetch("/get?id=7", "", "", new File(dir, "2.part"));
        ok("extensionless zip ext", "zip".equals(zip.ext), "ext " + zip.ext);
        ok("extensionless name", zip.name.startsWith("get") && zip.name.endsWith(".zip"), "name " + zip.name);
        ok("zip not html", !zip.html, "zip flagged as html");

        Run page = fetch("/page", "", "", new File(dir, "3.part"));
        ok("html page rejected", page.html, "page not flagged as html");

        File bigFile = new File(dir, "4.part");
        Run big = fetch("/file.bin", "", "", bigFile);
        ok("big file size", big.size == 2_600_000, "size " + big.size);
        ok("big file not html", !big.html, "bin flagged as html");

        Run named = fetch("/named", "تقرير.pdf", "", new File(dir, "5.part"));
        ok("arabic disposition name kept", "تقرير.pdf".equals(named.name), "name " + named.name);

        Run redir = fetch("/redirect", "", "", new File(dir, "6.part"));
        ok("redirect followed to pdf", "pdf".equals(redir.ext), "ext " + redir.ext);
        ok("redirect content", redir.size > 2000, "size " + redir.size);

        Run clip = fetch("/clip.mp4", "", "", new File(dir, "7.part"));
        ok("media ext from content type", "mp4".equals(clip.ext), "ext " + clip.ext);
        ok("media not flagged html", !clip.html, "mp4 flagged as html");

        System.out.println("FILE-E2E pass=" + pass + " fail=" + fail);
        if (fail > 0) System.exit(1);
    }
}
