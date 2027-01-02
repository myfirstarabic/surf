package com.vidgrab.app;

import android.webkit.WebView;

/**
 * Removes the full-screen click-catchers that download sites stack over the page: a fixed or
 * absolute layer with a high z-index, no text, no form controls and no video under it. Tapping the
 * page then reaches the page itself instead of an invisible ad layer.
 *
 * Deliberately conservative: a layer with real text, a button, an input or a player is left alone,
 * and nothing is removed while the site is in compat mode.
 */
public final class OverlayScript {

    public static final String JS =
            "(function(){"
            + "if(window.__vgOverlayKiller)return;window.__vgOverlayKiller=1;"
            + "var seen=[];"
            + "function interesting(el){try{"
            + "if(!el||el===document.body||el===document.documentElement)return false;"
            + "var cs=getComputedStyle(el);"
            + "if(cs.position!=='fixed'&&cs.position!=='absolute')return false;"
            + "var z=parseInt(cs.zIndex,10);if(!(z>=500))return false;"
            + "if(cs.display==='none'||cs.visibility==='hidden')return false;"
            + "if(parseFloat(cs.opacity)<0.05)return false;"
            + "var w=window.innerWidth||360,h=window.innerHeight||640;"
            + "var r=el.getBoundingClientRect();"
            + "if(r.width*r.height<w*h*0.6)return false;"
            + "if(el.querySelector('input,textarea,select,button,video'))return false;"
            + "var t=(el.innerText||'').replace(/\\s+/g,' ').trim();"
            + "if(t.length>40)return false;"
            + "var pe=el.style.pointerEvents;el.style.pointerEvents='none';"
            + "var cx=Math.min(w-2,Math.max(2,r.left+r.width/2));"
            + "var cy=Math.min(h-2,Math.max(2,r.top+r.height/2));"
            + "var under=document.elementFromPoint(cx,cy);"
            + "el.style.pointerEvents=pe;"
            + "var u=under;while(u){if(u.tagName&&u.tagName.toLowerCase()==='video')return false;u=u.parentElement;}"
            + "return true;}catch(e){return false;}}"
            + "function kill(){try{"
            + "if(window.__vgCompat)return;"
            + "var w=window.innerWidth||360,h=window.innerHeight||640;"
            + "var pts=[[w*0.5,h*0.5],[w*0.2,h*0.2],[w*0.8,h*0.2],[w*0.2,h*0.8],[w*0.8,h*0.8]];"
            + "for(var p=0;p<pts.length;p++){"
            + "var stack=[];try{stack=document.elementsFromPoint(pts[p][0],pts[p][1])||[];}catch(e){continue;}"
            + "for(var i=0;i<stack.length&&i<8;i++){var el=stack[i];"
            + "if(seen.indexOf(el)>=0)continue;"
            + "if(!interesting(el))continue;"
            + "seen.push(el);"
            + "el.style.setProperty('pointer-events','none','important');"
            + "el.style.setProperty('display','none','important');"
            + "try{if(window.Android&&Android.pageScript)"
            + "Android.pageScript('adoverlay:'+(el.tagName||'?')+'#'+(el.id||''));}catch(e){}"
            + "}}}catch(e){}}"
            + "setTimeout(kill,1200);setInterval(kill,2500);"
            + "})();";

    public static void inject(WebView w) {
        if (w == null) return;
        try {
            w.evaluateJavascript(JS, null);
        } catch (Throwable ignored) { }
    }

    private OverlayScript() { }
}
