package com.vidgrab.app;

import android.webkit.WebView;

/**
 * A DOM scanner that lives in the page: it reports media URLs as soon as they exist, whatever put
 * them there. Installed at page start and again at page finish, it covers
 * - <video>/<audio>/<source> currentSrc and src (attribute and property),
 * - performance resource entries with a media extension,
 * - a MutationObserver on the subtree for late-added players,
 * - and a 1.5 s interval, because some players assign src with no mutation we can see.
 */
public final class PageScanScript {

    public static final String JS =
            "(function(){"
            + "if(window.__vgScan){return;}window.__vgScan=1;"
            + "var seen={};var count=0;"
            + "function media(u){try{"
            + "if(!u)return;u=String(u);"
            + "if(!/^https?:/i.test(u))return;"
            + "if(!/\\.(m3u8|mp4|webm|mkv|mov|m4v|mpd)(\\?|#|$)/i.test(u))return;"
            + "if(seen[u])return;seen[u]=1;count++;"
            + "if(window.Android&&Android.media)Android.media(JSON.stringify([u]));"
            + "}catch(e){}}"
            + "var BS=String.fromCharCode(92);"
            + "function unesc(v){try{return v.split(BS+'/').join('/');}catch(e){return v;}}"
            + "function tiktokJson(){try{"
            + "var host=location.hostname||'';"
            + "if(host.indexOf('tiktok.com')<0)return;"
            + "var blobs=[];"
            + "var ids=['SIGI_STATE','__UNIVERSAL_DATA_FOR_REHYDRATION__','__NEXT_DATA__'];"
            + "for(var i=0;i<ids.length;i++){var el=document.getElementById(ids[i]);"
            + "if(el&&el.textContent)blobs.push(el.textContent);}"
            + "var js=document.querySelectorAll('script');"
            + "for(var j=0;j<js.length;j++){var t=js[j].type||'';"
            + "if(t.indexOf('json')>=0&&js[j].textContent)blobs.push(js[j].textContent);}"
            + "for(var b=0;b<blobs.length;b++){var txt=blobs[b];if(!txt||txt.length<20)continue;"
            + "var parts=txt.split('\"');"
            + "for(var k=0;k<parts.length;k++){var cand=parts[k];"
            + "if(cand.length<12)continue;"
            + "if(cand.indexOf('http')!==0)continue;"
            + "var u=unesc(cand);"
            + "if(u.indexOf('.mp4')>=0||u.indexOf('/video/tos/')>=0)media(u);}"
            + "}}catch(e){}}"
            + "function scan(){try{"
            + "var els=document.querySelectorAll('video,audio,source');"
            + "for(var i=0;i<els.length;i++){var e=els[i];"
            + "media(e.currentSrc);media(e.src);"
            + "var a=e.getAttribute&&e.getAttribute('src');if(a)media(a);}"
            + "var all=document.querySelectorAll('[data-src],[data-file],[data-video],[data-url]');"
            + "for(var j=0;j<all.length;j++){var x=all[j];"
            + "var attrs=['data-src','data-file','data-video','data-url'];"
            + "for(var k=0;k<attrs.length;k++){var v=x.getAttribute&&x.getAttribute(attrs[k]);"
            + "if(v)media(v);}}"
            + "tiktokJson();"
            + "try{var es=performance.getEntriesByType('resource');"
            + "for(var p=0;p<es.length;p++)media(es[p].name);}catch(e){}"
            + "}catch(e){}}"
            + "try{if(window.Android&&Android.pageScript)"
            + "Android.pageScript('scan:'+count);}catch(e){}"
            + "scan();"
            + "setInterval(scan,3000);"            + "var touched=[];"
            + "function interactive(el){try{"
            + "var sel='input,textarea,select,button,a[href],[contenteditable],[role=dialog],"
            + "[role=menu],[role=listbox],[role=search],[role=button],nav,form,header';"
            + "if(el.matches&&el.matches(sel))return true;"
            + "if(el.querySelector&&el.querySelector(sel))return true;"
            + "var t=(el.innerText||'').trim();"
            + "if(t.length>0)return true;"
            + "return false;}catch(e){return true;}}"
            + "function blocked(){try{"
            + "if(window.__vgCompat)return true;"
            + "var v=document.querySelector('video');if(!v)return true;"
            + "if(!v.paused&&v.currentTime>0)return true;"
            + "if(v.readyState>2&&v.currentTime>0)return true;"
            + "return false;}catch(e){return true;}}"
            + "function unhide(){try{"
            + "if(blocked())return;"
            + "var v=document.querySelector('video');if(!v)return;"
            + "var r=v.getBoundingClientRect();if(!r||r.width<40||r.height<40)return;"
            + "var cx=r.left+r.width/2,cy=r.top+r.height/2;"
            + "var stack=document.elementsFromPoint?document.elementsFromPoint(cx,cy):[];"
            + "var anc=[];var n=v;while(n){anc.push(n);n=n.parentElement;}"
            + "for(var i=0;i<stack.length;i++){var el=stack[i];"
            + "if(!el||el===v)break;"
            + "if(anc.indexOf(el)>=0)continue;"
            + "if(el===document.body||el===document.documentElement)continue;"
            + "if(touched.indexOf(el)>=0)continue;"
            + "if(interactive(el))continue;"
            + "var cs=getComputedStyle(el);"
            + "if(cs.position!=='fixed'&&cs.position!=='absolute'&&cs.position!=='sticky')continue;"
            + "touched.push(el);"
            + "try{if(window.Android&&Android.pageScript)"
            + "Android.pageScript('overlay:'+(el.tagName||'?')+'#'+(el.id||''));}catch(e){}"
            + "el.style.setProperty('pointer-events','none','important');"
            + "}}catch(e){}}"
            + "setInterval(unhide,2200);"

            + "try{var mo=new MutationObserver(function(){scan();});"
            + "mo.observe(document.documentElement||document,"
            + "{childList:true,subtree:true,attributes:true,attributeFilter:['src']});}catch(e){}"
            + "document.addEventListener('DOMContentLoaded',scan);"
            + "window.addEventListener('load',scan);"
            + "})();";

    public static void inject(WebView w) {
        if (w == null) return;
        try { w.evaluateJavascript(JS, null); } catch (Throwable ignored) { }
    }

    private PageScanScript() { }
}



