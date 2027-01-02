import com.vidgrab.app.Http;
import com.vidgrab.app.Naming;

public class FileTest {
    static int pass = 0, fail = 0;

    static void ok(String n, boolean c, String d) {
        if (c) { pass++; System.out.println("PASS  " + n); }
        else { fail++; System.out.println("FAIL  " + n + " :: " + d); }
    }

    static void eq(String n, String got, String want) {
        boolean same = want == null ? got == null : want.equals(got);
        ok(n, same, "got [" + got + "] want [" + want + "]");
    }

    static byte[] bytes(String s) {
        return s.getBytes(java.nio.charset.StandardCharsets.UTF_8);
    }

    public static void main(String[] a) {
        // Content-Disposition names
        eq("cd quoted", Naming.fileNameFromDisposition("attachment; filename=\"report.pdf\""), "report.pdf");
        eq("cd unquoted", Naming.fileNameFromDisposition("attachment; filename=notes.txt"), "notes.txt");
        eq("cd rfc5987", Naming.fileNameFromDisposition(
                "attachment; filename*=UTF-8''%D8%AA%D9%82%D8%B1%D9%8A%D8%B1.pdf"), "تقرير.pdf");
        eq("cd none", Naming.fileNameFromDisposition("inline"), "");
        eq("cd null", Naming.fileNameFromDisposition(null), "");
        ok("cd traversal cleaned",
                !Naming.fileNameFromDisposition("attachment; filename=\"../../etc/passwd\"")
                        .contains("/"), "path separators must go");
        eq("cd keeps arabic", Naming.fileNameFromDisposition("attachment; filename=\"صورة.jpg\""), "صورة.jpg");

        // extension from URL
        eq("url ext", Naming.extFromUrl("https://x.com/a/b/file.pdf"), "pdf");
        eq("url ext with query", Naming.extFromUrl("https://x.com/get.php?id=5&f=a.zip"), "php");
        eq("url ext none", Naming.extFromUrl("https://x.com/download/1234"), "");
        eq("url ext too long", Naming.extFromUrl("https://x.com/a.verylongext"), "");
        eq("url ext uppercase", Naming.extFromUrl("https://x.com/A.PDF"), "pdf");
        eq("url ext digits", Naming.extFromUrl("https://x.com/a.7z"), "7z");

        // content type -> extension
        eq("ct pdf", Naming.extForContentType("application/pdf"), "pdf");
        eq("ct zip", Naming.extForContentType("application/zip"), "zip");
        eq("ct apk", Naming.extForContentType("application/vnd.android.package-archive"), "apk");
        eq("ct docx", Naming.extForContentType(
                "application/vnd.openxmlformats-officedocument.wordprocessingml.document"), "docx");
        eq("ct png", Naming.extForContentType("image/png"), "png");
        eq("ct with charset", Naming.extForContentType("text/plain; charset=utf-8"), "txt");
        eq("ct unknown", Naming.extForContentType("application/x-weird"), null);

        // media detection
        ok("media video", Naming.isMediaMime("video/mp4"), "video/mp4 is media");
        ok("media audio", Naming.isMediaMime("audio/mpeg"), "audio/mpeg is media");
        ok("media hls", Naming.isMediaMime("application/vnd.apple.mpegurl"), "hls is media");
        ok("not media pdf", !Naming.isMediaMime("application/pdf"), "pdf is not media");
        ok("not media html", !Naming.isMediaMime("text/html"), "html is not media");
        ok("not media null", !Naming.isMediaMime(null), "null is not media");

        // name + extension
        eq("ensure keeps ext", Naming.ensureExt("report.pdf", "bin"), "report.pdf");
        eq("ensure adds ext", Naming.ensureExt("report", "pdf"), "report.pdf");
        eq("ensure bin fallback", Naming.ensureExt("download", ""), "download.bin");
        eq("ensure null ext", Naming.ensureExt("download", null), "download.bin");

        // labels
        eq("label pdf", Naming.typeLabel("application/pdf", "x.pdf"), "PDF");
        eq("label zip", Naming.typeLabel("application/zip", "x.zip"), "ملف مضغوط");
        eq("label apk", Naming.typeLabel("", "app.apk"), "تطبيق أندرويد");
        eq("label image by mime", Naming.typeLabel("image/webp", "x"), "صورة");

        // html sniffing
        ok("html doctype", Http.looksLikeHtml(bytes("<!DOCTYPE html><html><body>hi")), "doctype is html");
        ok("html plain tag", Http.looksLikeHtml(bytes("<html lang=\"ar\">")), "<html is html");
        ok("html leading space", Http.looksLikeHtml(bytes("   \n\t<html>")), "leading whitespace ok");
        ok("html head", Http.looksLikeHtml(bytes("<head><title>x</title></head>")), "head is html");
        ok("html later in buffer", Http.looksLikeHtml(bytes("<!-- cached -->\n<html>")), "html within 200 bytes");
        ok("json is not html", !Http.looksLikeHtml(bytes("{\"a\":1}")), "json is not html");
        ok("text is not html", !Http.looksLikeHtml(bytes("hello world")), "text is not html");
        ok("ts is not html", !Http.looksLikeHtml(new byte[]{(byte) 0x47, 0x40, 0x11, 0x10}), "ts sync bytes");
        ok("png is not html", !Http.looksLikeHtml(new byte[]{(byte) 0x89, 'P', 'N', 'G', 0x0D}), "png header");
        ok("empty is not html", !Http.looksLikeHtml(new byte[0]), "empty is not html");
        ok("null is not html", !Http.looksLikeHtml(null), "null is not html");

        System.out.println("FILE pass=" + pass + " fail=" + fail);
        if (fail > 0) System.exit(1);
    }
}
