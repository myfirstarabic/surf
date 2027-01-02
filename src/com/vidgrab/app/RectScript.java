package com.vidgrab.app;

/** Injected into the page: reports the largest visible video element's rect to the app. */
public class RectScript {

    public static final String JS =
            "(function(){if(window.__vgRect)return;window.__vgRect=1;"
            + "function report(){try{var v=null,best=0;"
            + "var all=document.querySelectorAll('video');"
            + "for(var i=0;i<all.length;i++){var r=all[i].getBoundingClientRect();"
            + "var a=r.width*r.height;if(a>best&&r.width>40&&r.height>40){best=a;v=all[i];}}"
            + "if(!v){Android.noVideoRect();return;}"
            + "var r=v.getBoundingClientRect();"
            + "Android.videoRect(r.left,r.top,r.width,r.height,window.devicePixelRatio||1);"
            + "}catch(e){Android.noVideoRect();}}"
            + "var t=0;function soon(){clearTimeout(t);t=setTimeout(report,250);}"
            + "window.addEventListener('scroll',soon,true);"
            + "window.addEventListener('resize',soon);"
            + "document.addEventListener('fullscreenchange',soon);"
            + "document.addEventListener('webkitfullscreenchange',soon);"
            + "setInterval(report,4000);report();})();";
}



