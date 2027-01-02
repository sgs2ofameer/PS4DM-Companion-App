package io.github.sgs2ofameer.ps4companion;

import static org.junit.Assert.assertEquals;

import org.junit.Test;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class UrlUtilsTest {

    private static String f(String s) {
        return UrlUtils.toUrlOrSearch(s, "google");
    }

    @Test public void links() {
        assertEquals("https://gofile.io", f("gofile.io"));
        assertEquals("https://gofile.io/d/abc123", f("gofile.io/d/abc123"));
        assertEquals("https://datanodes.to/x", f("https://datanodes.to/x"));
        assertEquals("http://192.168.1.1:8080", f("192.168.1.1:8080"));
        assertEquals("https://gofile.io/d/xyz", f("check https://gofile.io/d/xyz"));
    }

    @Test public void homeNetwork() {
        assertEquals("http://192.168.0.175:8130", f("192.168.0.175:8130"));
        assertEquals("http://192.168.0.175:8130/", f("192.168.0.175:8130/"));
        assertEquals("https://8.8.8.8", f("8.8.8.8"));
        assertEquals("http://192.168.0.175:8130/", UrlUtils.fixPs4Address("https://192.168.0.175:8130/"));
        assertEquals("https://192.168.0.1/", UrlUtils.fixPs4Address("https://192.168.0.1/"));
        assertEquals("https://gofile.io/x", UrlUtils.fixPs4Address("https://gofile.io/x"));
    }

    @Test public void searches() {
        assertEquals("https://www.google.com/search?q=how%20to%20download", f("how to download"));
        assertEquals("https://www.google.com/search?q=datanodes", f("datanodes"));
        assertEquals("https://www.google.com/search?q=1.2.3", f("1.2.3"));
        assertEquals("https://duckduckgo.com/?q=a%20b", UrlUtils.toUrlOrSearch("a b", "duckduckgo"));
    }

    @Test
    public void favoriteMatchesThePageNotTheSite() {
        assertTrue(UrlUtils.samePage("https://user.github.io/tool/", "https://user.github.io/tool"));
        assertTrue(UrlUtils.samePage("http://www.Example.com/a?x=1", "https://example.com/a?x=1#top"));
        assertFalse(UrlUtils.samePage("https://user.github.io/", "https://user.github.io/tool/"));
        assertFalse(UrlUtils.samePage("https://example.com/Tool", "https://example.com/tool"));
        assertFalse(UrlUtils.samePage("https://example.com/a?x=1", "https://example.com/a?x=2"));
        assertFalse(UrlUtils.samePage("https://example.com/#/one", "https://example.com/#/two"));
        assertTrue(UrlUtils.samePage("http://192.168.0.175:8130", "192.168.0.175:8130/"));
        assertFalse(UrlUtils.samePage("", ""));
    }
}
