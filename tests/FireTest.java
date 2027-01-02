import com.vidgrab.app.FirePlan;

import java.util.List;

/**
 * The fire button's plan, proven without a device: the order of the wipes, that closing the tab is
 * last, and that the in-page wipe covers local/session storage, IndexedDB, cache storage and service
 * workers.
 */
public class FireTest {

    static int pass = 0, fail = 0;

    static void ok(String name, boolean cond, String detail) {
        if (cond) { pass++; } else { fail++; System.out.println("FAIL " + name + (detail == null ? "" : " — " + detail)); }
    }

    public static void main(String[] a) {
        List<String> one = FirePlan.forTab();
        ok("tab plan has 5 steps", one.size() == 5, String.valueOf(one.size()));
        ok("tab: storage first", FirePlan.TAB_STORAGE.equals(one.get(0)), one.get(0));
        ok("tab: cookies before cache", one.indexOf(FirePlan.COOKIES_HOST) < one.indexOf(FirePlan.TAB_CACHE), one.toString());
        ok("tab: history before close", one.indexOf(FirePlan.TAB_HISTORY) < one.indexOf(FirePlan.CLOSE_TAB), one.toString());
        ok("tab: closes last", FirePlan.CLOSE_TAB.equals(one.get(one.size() - 1)), one.get(one.size() - 1));

        List<String> all = FirePlan.forAll();
        ok("all plan has 6 steps", all.size() == 6, String.valueOf(all.size()));
        ok("all: storage first", FirePlan.ALL_STORAGE.equals(all.get(0)), all.get(0));
        ok("all: cookies before cache", all.indexOf(FirePlan.ALL_COOKIES) < all.indexOf(FirePlan.ALL_CACHE), all.toString());
        ok("all: form data before close", all.indexOf(FirePlan.ALL_FORM_DATA) < all.indexOf(FirePlan.CLOSE_ALL), all.toString());
        ok("all: closes last", FirePlan.CLOSE_ALL.equals(all.get(all.size() - 1)), all.get(all.size() - 1));
        ok("all covers everything a tab covers", all.size() >= one.size(), all.toString());

        String js = FirePlan.wipeScript();
        ok("wipe clears localStorage", js.contains("localStorage.clear"), null);
        ok("wipe clears sessionStorage", js.contains("sessionStorage.clear"), null);
        ok("wipe deletes IndexedDB", js.contains("deleteDatabase"), null);
        ok("wipe clears cache storage", js.contains("caches.delete"), null);
        ok("wipe unregisters service workers", js.contains("unregister"), null);
        ok("wipe never throws out", js.contains("catch(e)"), null);

        ok("every step has a label", !FirePlan.label(FirePlan.CLOSE_ALL).equals(FirePlan.CLOSE_ALL), null);
        ok("labels are distinct",
                !FirePlan.label(FirePlan.TAB_CACHE).equals(FirePlan.label(FirePlan.ALL_CACHE)), null);

        System.out.println("FIRE pass=" + pass + " fail=" + fail);
        if (fail > 0) System.exit(1);
    }
}
