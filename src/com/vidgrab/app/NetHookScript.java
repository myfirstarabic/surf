package com.vidgrab.app;

import android.webkit.WebView;

/**
 * Installed at page start (before the page's own scripts) so media URLs that only exist after
 * JavaScript runs still reach the sniffer: fetch() and XMLHttpRequest are tapped, and any URL with a
 * media extension is reported. This is what a direct CDN .mp4 with no tokens (koselarab-style)
 * needs when the page builds the request itself.
 */
public final class NetHookScript {

    public static final String JS =
            "(function(){"
            + "if(window.__vgNet)return;window.__vgNet=1;"
            + "var seen={};"
            + "function push(u){try{"
            + "if(!u)return;u=String(u);"
            + "if(!/^https?:/i.test(u))return;"
            + "if(!/\\.(m3u8|mp4|webm|mkv|mov|m4v|mpd)(\\?|#|$)/i.test(u))return;"
            + "if(seen[u])return;seen[u]=1;"
            + "if(window.Android&&Android.media)Android.media(JSON.stringify([u]));"
            + "}catch(e){}}"
            + "try{var of=window.fetch;"
            + "if(of){window.fetch=function(a,b){"
            + "try{var u=(typeof a==='string')?a:(a&&a.url);push(u);}catch(e){}"
            + "return of.apply(this,arguments);};}}catch(e){}"
            + "try{var oo=XMLHttpRequest.prototype.open;"
            + "XMLHttpRequest.prototype.open=function(m,u){try{push(u);}catch(e){}"
            + "return oo.apply(this,arguments);};}catch(e){}"
            + "try{var proto=HTMLMediaElement.prototype;"
            + "var d=Object.getOwnPropertyDescriptor(proto,'src');"
            + "if(d&&d.set){Object.defineProperty(proto,'src',{configurable:true,get:d.get,"
            + "set:function(v){try{push(v);}catch(e){}d.set.call(this,v);}});}}catch(e){}"
            + "try{var sa=Element.prototype.setAttribute;"
            + "Element.prototype.setAttribute=function(n,v){"
            + "try{if(n&&(n==='src'||n==='data-src'||n==='data-file'||n==='href'))push(v);}catch(e){}"
            + "return sa.apply(this,arguments);};}catch(e){}"
            + "try{var lv=Object.getOwnPropertyDescriptor(HTMLMediaElement.prototype,'srcObject');"
            + "}catch(e){}"
            + "try{var os=window.setAttribute;"
            + "var mo=new MutationObserver(function(recs){"
            + "for(var i=0;i<recs.length;i++){var r=recs[i];"
            + "if(r.type==='attributes'&&r.attributeName==='src'){push(r.target.currentSrc||r.target.src);}"
            + "if(r.addedNodes){for(var j=0;j<r.addedNodes.length;j++){var n=r.addedNodes[j];"
            + "if(n.tagName&&/^(VIDEO|AUDIO|SOURCE)$/i.test(n.tagName)){push(n.currentSrc||n.src);}}}}"
            + "});"
            + "mo.observe(document.documentElement||document,{childList:true,subtree:true,"
            + "attributes:true,attributeFilter:['src']});}catch(e){}"
            + "try{if(window.Android&&Android.pageScript)"
            + "Android.pageScript('net');}catch(e){}"
            + "})();";

    public static void inject(WebView w) {
        if (w == null) return;
        try {
            w.evaluateJavascript(JS, null);
        } catch (Throwable ignored) { }
    }

    private NetHookScript() { }
}



