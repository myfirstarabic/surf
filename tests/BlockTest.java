package com.vidgrab.app;

import java.io.File;
import java.nio.file.Files;

public class BlockTest {
    static int pass = 0, fail = 0;
    static void ok(String n, boolean c, String d) {
        if (c) { pass++; System.out.println("PASS  " + n); }
        else { fail++; System.out.println("FAIL  " + n + " :: " + d); }
    }
    public static void main(String[] a) throws Exception {
        String base = System.getProperty("user.home") + "/vidgrab/assets/";
        BlockList l = new BlockList();
        l.setHashes(Files.readAllBytes(new File(base + "block_hosts.bin").toPath()));
        for (String line : new String(Files.readAllBytes(new File(base + "allow_hosts.txt").toPath()), "UTF-8").split("\n")) {
            l.addAllow(line);
        }
        for (String line : new String(Files.readAllBytes(new File(base + "block_extra.txt").toPath()), "UTF-8").split("\n")) {
            l.addBlocked(line);
        }
        System.out.println("blocklist size=" + l.size() + " allow=" + l.allowSize() + " extra=" + l.extraCount());
        ok("blocklist loaded", l.size() > 50000, "size=" + l.size());
        ok("blocks doubleclick", l.shouldBlock("https://doubleclick.net/pixel.gif"), "no");
        ok("blocks subdomain", l.shouldBlock("https://ad.doubleclick.net/ddm/adi/x"), "no");
        ok("blocks googleads", l.shouldBlock("https://www.googleadservices.com/pagead/conversion.js"), "no");
        ok("blocks scorecard", l.shouldBlock("https://sb.scorecardresearch.com/beacon.js"), "no");
        ok("blocks gpt", l.shouldBlock("https://securepubads.g.doubleclick.net/tag/js/gpt.js"), "no");
        ok("allows facebook", !l.shouldBlock("https://www.facebook.com/api/graphql/"), "blocked");
        ok("allows fbcdn video", !l.shouldBlock("https://video.xx.fbcdn.net/v/t42/x.mp4"), "blocked");
        ok("allows googlevideo", !l.shouldBlock("https://r1---sn-abc.googlevideo.com/videoplayback?itag=18"), "blocked");
        ok("allows mux hls", !l.shouldBlock("https://test-streams.mux.dev/x36xhzz/x36xhzz.m3u8"), "blocked");
        ok("allows instagram", !l.shouldBlock("https://scontent.cdninstagram.com/v/x.mp4"), "blocked");
        ok("media never blocked", !l.shouldBlock("https://doubleclick.net/video.mp4"), "blocked media");
        ok("m3u8 never blocked", !l.shouldBlock("https://ads.tracker.com/live/index.m3u8"), "blocked m3u8");
        ok("ts never blocked", !l.shouldBlock("https://ads.tracker.com/live/seg1.ts"), "blocked ts");
        ok("mpd never blocked", !l.shouldBlock("https://ads.tracker.com/live/manifest.mpd"), "blocked mpd");
        ok("ignores non-http", !l.shouldBlock("data:image/png;base64,AAA"), "blocked data uri");
        ok("ignores null", !l.shouldBlock(null), "null");
        ok("blocks dtscout", l.shouldBlock("https://e.dtscout.com/e/?v=1a&pid=5200"), "no");
        ok("blocks lijit", l.shouldBlock("https://pxdrop.lijit.com/a/t_.htm?ver=1"), "no");
        ok("blocks sharethis", l.shouldBlock("https://t.sharethis.com/a/t_.htm"), "no");
        ok("blocks crwdcntrl", l.shouldBlock("https://tags.crwdcntrl.net/lt/c/3825/lt.min.js"), "no");
        ok("blocks intentiq", l.shouldBlock("https://api.intentiq.com/profiles_engine/ProfilesEngineServlet?at=15"), "no");
        ok("blocks histats", l.shouldBlock("https://s10.histats.com/js15_as.js"), "no");
        ok("blocks mrktmtrcs", l.shouldBlock("https://p.mrktmtrcs.net/mm.js"), "no");
        ok("blocks ser-46", l.shouldBlock("https://ser-46-host.store/tag/UELxS.js"), "no");
        ok("still allows media host", !l.shouldBlock("https://6omvw5ndaafho2.streamruby.net/hls2/02/00516/wp6vqkj5tj2b_o/master.m3u8?t=x"), "blocked media");
        l.setPageHost("stripchat.com");
        ok("own site allowed", !l.shouldBlock("https://stripchat.com/api/models?limit=20"), "api");
        ok("own subdomain allowed", !l.shouldBlock("https://www.stripchat.com/api/x"), "www");
        ok("own deep subdomain allowed", !l.shouldBlock("https://cdn.stripchat.com/x.js"), "cdn");
        ok("registrable multi-part", com.vidgrab.app.BlockList.registrable("a.b.example.co.uk")
                .equals("example.co.uk"), com.vidgrab.app.BlockList.registrable("a.b.example.co.uk"));
        ok("registrable simple", com.vidgrab.app.BlockList.registrable("x.stripchat.com").equals("stripchat.com"),
                com.vidgrab.app.BlockList.registrable("x.stripchat.com"));
        ok("isFirstParty true", l.isFirstParty("api.stripchat.com"), "api.stripchat.com");
        ok("isFirstParty false", !l.isFirstParty("mmcdn.com"), "mmcdn.com");
        ok("third party still blocked", l.shouldBlock("https://doubleclick.net/x.js"), "doubleclick");
        l.setPageHost("");

        System.out.println("\nBLOCK pass=" + pass + " fail=" + fail);
        if (fail > 0) System.exit(1);
    }
}
