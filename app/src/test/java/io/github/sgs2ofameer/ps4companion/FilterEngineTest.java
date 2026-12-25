package io.github.sgs2ofameer.ps4companion;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.BeforeClass;
import org.junit.Test;

public class FilterEngineTest {

    private static FilterEngine e;
    private static final String P = "https://filehost.to/file/abc";

    @BeforeClass
    public static void setUp() {
        e = new FilterEngine();
        e.addList(String.join("\n",
                "! comment", "[Adblock Plus 2.0]",
                "||doubleclick.net^",
                "0.0.0.0 badhost.example",
                "trackerdomain.io",
                "/banner/ads/*",
                "||cdn.example.com/ads^$script,third-party",
                "@@||cdn.example.com/ads/ok.js",
                "-ad-unit-",
                "||popads.net^$popup",
                "||onlyimages.com^$image",
                "||adsite.com^$domain=filehost.to|~safe.filehost.to",
                "/^https?:\\/\\/[a-z]+\\.evil\\.com\\/x/",
                "||scam-download.com^$doc",
                "##.ad-banner", "##div[id^=\"google_ads\"]",
                "filehost.to##.sponsor-box",
                "filehost.to#@#.ad-banner",
                "example.org##.foo:has-text(Ad)",
                "example.com##+js(nobab)",
                "||x.com^$csp=script-src 'none'",
                "||important.com^$important",
                "@@||important.com^",
                "@@||allowedsite.com^$document",
                "@@||nocos.com^$elemhide",
                "||cs.com/Tracker.gif$match-case"));
        e.build();
    }

    private static boolean b(String url, String page, int type) {
        return e.shouldBlock(url, page, type);
    }

    @Test public void hostRules() {
        assertTrue(b("https://ad.doubleclick.net/x.js", P, FilterEngine.T_SCRIPT));
        assertTrue(b("https://badhost.example/a", P, 0));
        assertTrue(b("https://sub.trackerdomain.io/a", P, 0));
        assertFalse(b("https://notdoubleclick.net/x", P, 0));
    }

    @Test public void patternsAndOptions() {
        assertTrue(b("https://site.com/banner/ads/1.png", P, FilterEngine.T_IMAGE));
        assertTrue(b("https://cdn.example.com/ads/x.js", P, FilterEngine.T_SCRIPT));
        assertFalse(b("https://cdn.example.com/ads/x.js", "https://example.com/", FilterEngine.T_SCRIPT));
        assertFalse(b("https://cdn.example.com/ads/ok.js", P, FilterEngine.T_SCRIPT));
        assertTrue(b("https://onlyimages.com/a.png", P, FilterEngine.T_IMAGE));
        assertFalse(b("https://onlyimages.com/a.js", P, FilterEngine.T_SCRIPT));
        assertTrue(b("https://x.com/a-ad-unit-1", P, 0));
        assertTrue(b("https://abc.evil.com/x1", P, 0));
        assertFalse(b("https://x.com/", P, 0));
        assertTrue(b("https://cs.com/Tracker.gif", P, 0));
        assertFalse(b("https://cs.com/tracker.gif", P, 0));
    }

    @Test public void domainOption() {
        assertTrue(b("https://adsite.com/x", P, 0));
        assertFalse(b("https://adsite.com/x", "https://other.com/", 0));
        assertFalse(b("https://adsite.com/x", "https://safe.filehost.to/", 0));
    }

    @Test public void popupsAndDocuments() {
        assertFalse(b("https://popads.net/x", P, FilterEngine.T_SCRIPT));
        assertTrue(b("https://popads.net/x", P, FilterEngine.T_POPUP));
        assertTrue(b("https://scam-download.com/", P, FilterEngine.T_DOCUMENT));
        assertFalse(b("https://scam-download.com/a.js", P, FilterEngine.T_SCRIPT));
        assertFalse(b("https://filehost.to/file/abc", P, FilterEngine.T_DOCUMENT));
    }

    @Test public void exceptions() {
        assertTrue(b("https://important.com/a", P, 0));
        assertFalse(b("https://ad.doubleclick.net/x.js", "https://allowedsite.com/page", 0));
    }

    @Test public void cosmetic() {
        String css = e.cssFor(P, true);
        assertTrue(css.contains("google_ads"));
        assertTrue(css.contains(".sponsor-box"));
        assertFalse(css.contains(".ad-banner"));
        assertTrue(e.cssFor("https://other.com/", true).contains(".ad-banner"));
        assertFalse(e.cssFor("https://example.org/", true).contains("has-text"));
        assertTrue(e.cssFor("https://nocos.com/", true).isEmpty());
    }

    @Test public void helpers() {
        assertEquals("example.com", FilterEngine.hostOf("https://www.Example.com:8080/a?b"));
        assertEquals("bbc.co.uk", FilterEngine.registrable("news.bbc.co.uk"));
        assertEquals(FilterEngine.T_SCRIPT, FilterEngine.guessType("https://a.com/x.js?v=1", null));
        assertEquals(FilterEngine.T_IMAGE, FilterEngine.guessType("https://a.com/x", "image/webp,*/*"));
    }
}
