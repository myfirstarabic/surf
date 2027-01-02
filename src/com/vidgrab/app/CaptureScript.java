package com.vidgrab.app;

import android.webkit.WebView;

/**
 * Taps SourceBuffer.appendBuffer so the bytes the player already fetched are copied to us.
 * No second request, so a rotating session token cannot 403 us.
 *
 * Chunks are forwarded as base64 in 48 KB slices (the bridge is a string boundary), and only while
 * the user has armed capture.
 */
public final class CaptureScript {

    public static final String JS =
            "(function(){"
            + "if(window.__vgCap)return;window.__vgCap=1;"
            + "function toB64(buf){try{"
            + "var bytes=new Uint8Array(buf);var out='';var step=0x6000;"
            + "for(var i=0;i<bytes.length;i+=step){"
            + "out+=String.fromCharCode.apply(null,bytes.subarray(i,i+step));}"
            + "return btoa(out);}catch(e){return '';}}"
            + "function send(buf){try{"
            + "if(!window.__vgCapOn)return;"
            + "if(!window.Android||!Android.captureChunk)return;"
            + "var b=toB64(buf);if(b)Android.captureChunk(b);"
            + "}catch(e){}}"
            + "try{var proto=SourceBuffer.prototype;var orig=proto.appendBuffer;"
            + "proto.appendBuffer=function(buf){try{send(buf);}catch(e){}"
            + "return orig.apply(this,arguments);};}catch(e){}"
            + "try{var mse=window.MediaSource;if(mse&&mse.prototype){"
            + "var oa=mse.prototype.addSourceBuffer;"
            + "mse.prototype.addSourceBuffer=function(){var sb=oa.apply(this,arguments);return sb;};}}catch(e){}"
            + "try{if(window.Android&&Android.pageScript)Android.pageScript('capture');}catch(e){}"
            + "})();";

    public static void inject(WebView w) {
        if (w == null) return;
        try { w.evaluateJavascript(JS, null); } catch (Throwable ignored) { }
    }

    public static void arm(WebView w) {
        if (w == null) return;
        try { w.evaluateJavascript("window.__vgCapOn=true;", null); } catch (Throwable ignored) { }
    }

    public static void disarm(WebView w) {
        if (w == null) return;
        try { w.evaluateJavascript("window.__vgCapOn=false;", null); } catch (Throwable ignored) { }
    }

    private CaptureScript() { }
}



