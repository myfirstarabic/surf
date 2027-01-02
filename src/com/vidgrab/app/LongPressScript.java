package com.vidgrab.app;

import android.webkit.WebView;

/**
 * Makes a long press on a video (or image) inside the page open our own menu instead of the
 * WebView default ("تنزيل صورة" / text selection).
 *
 * Two paths, because players differ: the DOM `contextmenu` event (captured before the page can
 * swallow it) and a touch fallback for players that block contextmenu on their <video>.
 */
public final class LongPressScript {

    public static final String JS =
            "(function(){"
            + "if(window.__vgLongPress)return;window.__vgLongPress=1;"
            + "function info(el){"
            + "var o={tag:'',src:'',poster:'',href:'',w:0,h:0,x:0,y:0,dpr:window.devicePixelRatio||1};"
            + "try{"
            + "o.tag=(el.tagName||'').toLowerCase();"
            + "if(o.tag==='video'||o.tag==='audio'){o.src=el.currentSrc||el.src||'';o.poster=el.poster||'';}"
            + "else if(o.tag==='source'){o.src=el.src||'';o.tag='video';}"
            + "else if(o.tag==='img'){o.src=el.currentSrc||el.src||'';}"
            + "var a=el.closest?el.closest('a'):null;if(a&&a.href)o.href=a.href;"
            + "var v=(o.tag==='video')?el:(el.querySelector?el.querySelector('video'):null);"
            + "if(v&&!o.src)o.src=v.currentSrc||v.src||'';"
            + "var r=el.getBoundingClientRect?el.getBoundingClientRect():null;"
            + "if(r){o.w=r.width;o.h=r.height;o.x=r.left;o.y=r.top;}"
            + "}catch(e){}"
            + "return o;}"
            + "var lastSent=0,touching=false;"
            + "function send(o){var n=Date.now();"
            + "if(n-lastSent<2500)return;"          // contextmenu and the touch timer must not both report
            + "if(!touching)return;"  // only a finger that is really down can long-press
            + "lastSent=n;try{Android.longPress(JSON.stringify(o));}catch(e){}}"
            + "function pick(t){"
            + "if(!t)return null;var tag=(t.tagName||'').toLowerCase();"
            + "if(tag==='video'||tag==='audio'||tag==='img')return t;"
            + "return t.closest?t.closest('video,audio,img'):null;}"
            + "function bind(){"
            + "document.addEventListener('contextmenu',function(e){"
            + "var el=pick(e.target);if(!el)return;"
            + "if(!touching){e.preventDefault();return;}"
            + "e.preventDefault();e.stopPropagation();send(info(el));},true);"
            + "var timer=null,sx=0,sy=0;"
            + "document.addEventListener('touchstart',function(e){"
            + "touching=true;"
            + "var el=pick(e.target);if(!el)return;"
            + "try{sx=e.touches[0].clientX;sy=e.touches[0].clientY;}catch(x){sx=0;sy=0;}"
            + "timer=setTimeout(function(){timer=null;send(info(el));},550);},true);"
            + "document.addEventListener('touchmove',function(e){"
            + "if(!timer)return;try{var t=e.touches[0];"
            + "if(Math.abs(t.clientX-sx)>12||Math.abs(t.clientY-sy)>12){clearTimeout(timer);timer=null;}"
            + "}catch(x){}},true);"
            + "function cancel(){if(timer){clearTimeout(timer);timer=null;}}"
            + "function lift(){cancel();touching=false;}"
            + "document.addEventListener('touchend',lift,true);"
            + "document.addEventListener('touchcancel',lift,true);"
            + "}"
            + "if(document.readyState==='loading'){"
            + "document.addEventListener('DOMContentLoaded',bind);}else{bind();}"
            + "try{if(window.Android&&Android.pageScript)Android.pageScript('longpress');}catch(e){}"
            + "})();";

    public static void inject(WebView w) {
        if (w == null) return;
        try {
            w.evaluateJavascript(JS, null);
        } catch (Throwable ignored) { }
    }

    private LongPressScript() { }
}



