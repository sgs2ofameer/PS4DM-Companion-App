package io.github.sgs2ofameer.ps4companion;

import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Pure-Java helpers for the address bar (unit-tested). */
final class UrlUtils {

    private UrlUtils() {
    }

    static final Pattern URL_IN_TEXT = Pattern.compile("https?://\\S+");

    private static final Pattern LOOKS_LIKE_HOST = Pattern.compile(
            "^(localhost|[\\p{L}0-9-]+(\\.[\\p{L}0-9-]+)*\\.[\\p{L}]{2,}|\\d{1,3}(\\.\\d{1,3}){3})(:\\d+)?([/?#].*)?$",
            Pattern.CASE_INSENSITIVE);

    /** Search engines: id -> query URL prefix. */
    static String searchPrefix(String engine) {
        if (engine == null) engine = "google";
        switch (engine) {
            case "duckduckgo": return "https://duckduckgo.com/?q=";
            case "bing": return "https://www.bing.com/search?q=";
            case "brave": return "https://search.brave.com/search?q=";
            default: return "https://www.google.com/search?q=";
        }
    }

    /** A link opens as is; anything else is searched with the chosen engine. */
    static String toUrlOrSearch(String text, String engine) {
        String t = text.trim();
        if (t.matches("(?i)^https?://\\S+$")) return t;
        if (!t.contains(" ") && LOOKS_LIKE_HOST.matcher(t).matches()) return withScheme(t);
        String u = extractUrl(t);
        if (u != null && u.length() > t.length() / 2) return u;   // text that is mostly a link
        return searchPrefix(engine) + encode(t);
    }

    /**
     * Adds the scheme to a typed address. Devices on the home network (the PS4, a router) are
     * reached over http, everything else over https.
     */
    static String withScheme(String address) {
        String hostPort = address.split("[/?#]", 2)[0];
        return (Ps4Client.normalizeAddress(hostPort) != null ? "http://" : "https://") + address;
    }

    /** PS4DM has no https: repairs a link such as a favorite saved as https://192.168.0.175:8130. */
    static String fixPs4Address(String url) {
        if (url == null || !url.regionMatches(true, 0, "https://", 0, 8)) return url;
        String rest = url.substring(8);
        String hostPort = rest.split("[/?#]", 2)[0];
        // only when the port is written out: a router on https must stay as it is
        boolean ps4 = hostPort.endsWith(":" + Ps4Client.DEFAULT_PORT) && Ps4Client.normalizeAddress(hostPort) != null;
        return ps4 ? "http://" + rest : url;
    }

    /**
     * Whether two addresses are the same page: http or https, "www.", a trailing slash and a
     * "#section" make no difference; the path and the query do.
     */
    static boolean samePage(String a, String b) {
        String k = pageKey(a);
        return !k.isEmpty() && k.equals(pageKey(b));
    }

    static String pageKey(String url) {
        if (url == null) return "";
        String s = url.trim();
        int scheme = s.indexOf("://");
        if (scheme >= 0) s = s.substring(scheme + 3);
        String fragment = "";
        int hash = s.indexOf('#');
        if (hash >= 0) {
            fragment = s.substring(hash);
            s = s.substring(0, hash);
            // "#/..." and "#!..." are pages of their own in single-page sites
            if (!(fragment.startsWith("#/") || fragment.startsWith("#!"))) fragment = "";
        }
        String query = "";
        int q = s.indexOf('?');
        if (q >= 0) {
            query = s.substring(q);
            s = s.substring(0, q);
        }
        int slash = s.indexOf('/');
        String host = lower(slash >= 0 ? s.substring(0, slash) : s);
        String path = slash >= 0 ? s.substring(slash) : "";
        if (host.startsWith("www.")) host = host.substring(4);
        while (path.endsWith("/")) path = path.substring(0, path.length() - 1);
        return host.isEmpty() ? "" : host + path + query + fragment;
    }

    static String extractUrl(String text) {
        if (text == null) return null;
        Matcher m = URL_IN_TEXT.matcher(text);
        return m.find() ? m.group() : null;
    }

    static String encode(String s) {
        try {
            return URLEncoder.encode(s, StandardCharsets.UTF_8.name()).replace("+", "%20");
        } catch (Exception e) {
            return s;
        }
    }

    /** host without "www." */
    static String host(String url) {
        return FilterEngine.hostOf(url);
    }

    static String lower(String s) {
        return s == null ? "" : s.toLowerCase(Locale.ROOT);
    }
}
