package com.vidgrab.app;

import android.webkit.WebView;

/**
 * Tells the app when the user really pressed something on the page.
 *
 * hasGesture() is not reliable enough to answer that on its own, so the page reports its own
 * clicks: a click, or a lift on something clickable, is a real press. The navigation that follows
 * one of those is the user's, and the redirect guard must never swallow it.
 */
public final class TapScript {

    public static final String JS =
            "(function(){"
            + "if(window.__vgTap)return;window.__vgTap=1;"
            + "function clickable(el){var n=0;"
            + "while(el&&el!==document&&n++<12){"
            + "try{var t=(el.tagName||'').toLowerCase();"
            + "if(t==='a'&&el.getAttribute&&el.getAttribute('href'))return el;"
            + "if(t==='button'||t==='label'||t==='summary')return el;"
            + "if(t==='input'){var ty=(el.type||'').toLowerCase();"
            + "if(ty==='submit'||ty==='button'||ty==='image')return el;}"
            + "if(el.getAttribute&&(el.hasAttribute('onclick')"
            + "||el.getAttribute('role')==='button'||el.getAttribute('role')==='link'))return el;"
            + "}catch(x){}"
            + "el=el.parentElement;}"
            + "return null;}"
            + "function report(href){try{if(window.Android&&Android.tapLink)Android.tapLink(href||'');}catch(e){}}"
            + "document.addEventListener('click',function(e){"
            + "var el=null;try{el=clickable(e.target);}catch(x){}"
            + "report(el&&el.getAttribute?(el.getAttribute('href')||''):'');},true);"
            + "var lastY=-1,lastT=0;"
            + "function scrollPos(){try{var y=window.scrollY||window.pageYOffset||0;"
            + "var n=Date.now();if(y===lastY&&n-lastT<700)return;lastY=y;lastT=n;"
            + "if(window.Android&&Android.scrollPos)Android.scrollPos(Math.round(y));}catch(e){}}"
            + "window.addEventListener('scroll',scrollPos,true);"
            + "window.addEventListener('load',scrollPos);"
            + "setTimeout(scrollPos,900);"
            + "document.addEventListener('touchend',function(e){"
            + "var el=null;try{el=clickable(e.target);}catch(x){}"
            + "if(el)report(el.getAttribute?(el.getAttribute('href')||''):'');},true);"
            + "})();";

    public static void inject(WebView w) {
        if (w == null) return;
        try {
            w.evaluateJavascript(JS, null);
        } catch (Throwable ignored) { }
    }

    private TapScript() { }
}
