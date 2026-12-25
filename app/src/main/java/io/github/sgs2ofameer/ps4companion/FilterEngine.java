package io.github.sgs2ofameer.ps4companion;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * A compact ad-block filter engine (pure Java, no Android APIs).
 * Supports the common parts of Adblock Plus / uBlock Origin syntax and hosts files:
 *  - network rules: ||host^, |anchors|, * and ^ wildcards, /regex/, @@ exceptions
 *  - options: third-party, first-party, domain=, popup, document, important, match-case,
 *             resource types (script, image, stylesheet, font, media…), elemhide, generichide
 *  - element hiding: ##selector, domain##selector, domain#@#selector
 *  - hosts files: "0.0.0.0 host" and plain domain lists
 * Unsupported advanced syntax (scriptlets, procedural cosmetics, redirects…) is skipped.
 * An engine is immutable after build() and safe to use from many threads.
 */
final class FilterEngine {

    // Request types we can guess from a URL
    static final int T_OTHER = 0, T_SCRIPT = 1, T_IMAGE = 2, T_STYLE = 3, T_FONT = 4, T_MEDIA = 5,
            T_DOCUMENT = 6, T_POPUP = 7;

    static final class Rule {
        final String pattern;
        final boolean matchCase;
        Boolean thirdParty;            // null = any
        Set<String> includeDomains, excludeDomains;
        int types;                     // bitmask of allowed types, 0 = any (except popup/document only rules)
        int notTypes;                  // bitmask of excluded types
        boolean important, elemhide, generichide;
        private volatile Pattern regex;
        private volatile boolean bad;

        Rule(String pattern, boolean matchCase) {
            this.pattern = pattern;
            this.matchCase = matchCase;
        }

        boolean matchesUrl(String url, String urlLower) {
            if (bad) return false;
            Pattern p = regex;
            if (p == null) {
                try {
                    p = Pattern.compile(toRegex(pattern), matchCase ? 0 : Pattern.CASE_INSENSITIVE);
                } catch (Exception e) {
                    bad = true;
                    return false;
                }
                regex = p;
            }
            return p.matcher(matchCase ? url : urlLower).find();
        }

        boolean matchesContext(String pageHost, boolean isThirdParty, int type) {
            if (thirdParty != null && thirdParty != isThirdParty) return false;
            if (type == T_POPUP || type == T_DOCUMENT) {
                if ((types & bit(type)) == 0) return false;
            } else {
                if ((types & (bit(T_POPUP) | bit(T_DOCUMENT))) != 0 && (types & ~(bit(T_POPUP) | bit(T_DOCUMENT))) == 0)
                    return false; // popup/document-only rule, not for sub-resources
                if (type != T_OTHER) {
                    int t = types & ~(bit(T_POPUP) | bit(T_DOCUMENT));
                    if (t != 0 && (t & bit(type)) == 0) return false;
                    if ((notTypes & bit(type)) != 0) return false;
                }
            }
            if (includeDomains != null || excludeDomains != null) {
                if (pageHost == null) return includeDomains == null;
                if (excludeDomains != null && matchesDomainSet(pageHost, excludeDomains)) return false;
                if (includeDomains != null && !matchesDomainSet(pageHost, includeDomains)) return false;
            }
            return true;
        }
    }

    static int bit(int type) {
        return 1 << type;
    }

    // ------------------------------------------------------------------ storage

    private final Set<String> blockHosts = new HashSet<>();
    private final Set<String> allowHosts = new HashSet<>();
    private final Map<String, List<Rule>> blockIndex = new HashMap<>();
    private final List<Rule> blockUnindexed = new ArrayList<>();
    private final Map<String, List<Rule>> allowIndex = new HashMap<>();
    private final List<Rule> allowUnindexed = new ArrayList<>();
    private final List<Rule> importantRules = new ArrayList<>();
    private final List<Rule> docAllow = new ArrayList<>();     // @@...$document  (site fully allowed)
    private final List<Rule> hideAllow = new ArrayList<>();    // @@...$elemhide / $generichide

    private final LinkedHashSet<String> genericSelectors = new LinkedHashSet<>();
    private final Set<String> genericExceptions = new HashSet<>();
    private final Map<String, List<String>> domainSelectors = new HashMap<>();
    private final Map<String, Set<String>> domainExceptions = new HashMap<>();

    private int ruleCount;
    private String genericCss = "";

    int ruleCount() {
        return ruleCount;
    }

    // ------------------------------------------------------------------ parsing

    private static final Pattern HOSTS_LINE = Pattern.compile("^(?:0\\.0\\.0\\.0|127\\.0\\.0\\.1|::1?|0)\\s+([^\\s#]+)");
    private static final Pattern PLAIN_DOMAIN = Pattern.compile("^[a-z0-9]([a-z0-9-]*[a-z0-9])?(\\.[a-z0-9]([a-z0-9-]*[a-z0-9])?)+$");
    private static final Pattern HOST_RULE = Pattern.compile("^\\|\\|([a-z0-9.\\-]+)\\^\\|?$");
    private static final Pattern OPTIONS = Pattern.compile("^[a-z~0-9][a-z0-9_\\-~=,|.*:/]*$", Pattern.CASE_INSENSITIVE);

    /** Adds a filter list. Returns how many rules were accepted. */
    int addList(String text) {
        if (text == null) return 0;
        int added = 0;
        int start = 0, n = text.length();
        while (start < n) {
            int end = text.indexOf('\n', start);
            if (end < 0) end = n;
            String line = text.substring(start, end).trim();
            start = end + 1;
            if (line.isEmpty()) continue;
            try {
                if (addLine(line)) added++;
            } catch (Exception ignored) {
            }
        }
        ruleCount += added;
        return added;
    }

    private boolean addLine(String line) {
        char c0 = line.charAt(0);
        if (c0 == '!' || c0 == '[' || (c0 == '#' && !line.startsWith("##") && !line.startsWith("#@#"))) return false;

        // hosts file entries
        if (Character.isDigit(c0) || c0 == ':') {
            java.util.regex.Matcher m = HOSTS_LINE.matcher(line);
            if (m.find()) {
                String h = m.group(1).toLowerCase(Locale.ROOT);
                if (h.equals("localhost") || h.equals("0.0.0.0") || h.endsWith(".localdomain") || h.equals("broadcasthost") || h.equals("local"))
                    return false;
                blockHosts.add(stripWww(h));
                return true;
            }
        }

        // cosmetic rules
        int hashIdx = line.indexOf('#');
        if (hashIdx >= 0) {
            int ex = line.indexOf("#@#");
            int hi = line.indexOf("##");
            if (ex >= 0 && (hi < 0 || ex < hi)) return addCosmetic(line.substring(0, ex), line.substring(ex + 3), true);
            if (hi >= 0) return addCosmetic(line.substring(0, hi), line.substring(hi + 2), false);
            if (line.contains("#?#") || line.contains("#$#") || line.contains("#%#") || line.contains("#@$#")
                    || line.contains("#@%#") || line.contains("#@?#")) return false;
        }
        if (line.contains("$$") || line.contains("$@$")) return false; // HTML filtering

        // plain domain list entry
        if (PLAIN_DOMAIN.matcher(line).matches() && line.indexOf('.') > 0 && !line.contains("..")) {
            blockHosts.add(stripWww(line.toLowerCase(Locale.ROOT)));
            return true;
        }

        return addNetwork(line);
    }

    private boolean addCosmetic(String domains, String selector, boolean exception) {
        selector = selector.trim();
        if (selector.isEmpty() || selector.startsWith("+js(") || selector.startsWith("^") || selector.startsWith("%"))
            return false;
        if (isProcedural(selector)) return false;
        List<String> include = new ArrayList<>(), exclude = new ArrayList<>();
        for (String d : domains.split(",")) {
            d = d.trim().toLowerCase(Locale.ROOT);
            if (d.isEmpty()) continue;
            if (d.contains("*") || d.contains("/")) return false; // entity/regex domains not supported
            if (d.startsWith("~")) exclude.add(stripWww(d.substring(1)));
            else include.add(stripWww(d));
        }
        if (exception) {
            if (include.isEmpty()) {
                genericExceptions.add(selector);
            } else {
                for (String d : include) domainExceptions.computeIfAbsent(d, k -> new HashSet<>()).add(selector);
            }
            return true;
        }
        if (include.isEmpty()) {
            genericSelectors.add(selector);
            for (String d : exclude) domainExceptions.computeIfAbsent(d, k -> new HashSet<>()).add(selector);
        } else {
            for (String d : include) domainSelectors.computeIfAbsent(d, k -> new ArrayList<>()).add(selector);
        }
        return true;
    }

    private static boolean isProcedural(String s) {
        return s.contains(":-abp-") || s.contains(":has-text(") || s.contains(":contains(") || s.contains(":xpath(")
                || s.contains(":upward(") || s.contains(":remove(") || s.contains(":style(") || s.contains(":matches-")
                || s.contains(":min-text-length(") || s.contains(":watch-attr(") || s.contains(":others(")
                || s.contains(":remove-attr(") || s.contains(":remove-class(") || s.contains(":nth-ancestor(")
                || s.contains(":if(") || s.contains(":if-not(") || s.contains(":properties(") || s.contains("{");
    }

    private boolean addNetwork(String line) {
        boolean exception = false;
        if (line.startsWith("@@")) {
            exception = true;
            line = line.substring(2);
        }

        String pattern = line, opts = null;
        int dollar = line.lastIndexOf('$');
        if (dollar >= 0) {
            String o = line.substring(dollar + 1);
            boolean regexRule = line.startsWith("/") && line.lastIndexOf('/') > dollar;
            if (!regexRule && OPTIONS.matcher(o).matches()) {
                opts = o;
                pattern = line.substring(0, dollar);
            }
        }
        if (pattern.isEmpty()) pattern = "*";

        boolean matchCase = false;
        Rule r;
        if (opts == null) {
            java.util.regex.Matcher hm = HOST_RULE.matcher(pattern.toLowerCase(Locale.ROOT));
            if (hm.matches()) {
                (exception ? allowHosts : blockHosts).add(stripWww(hm.group(1)));
                return true;
            }
            r = new Rule(pattern.toLowerCase(Locale.ROOT), false);
        } else {
            for (String o : opts.split(",")) if (o.trim().equalsIgnoreCase("match-case")) matchCase = true;
            r = new Rule(matchCase ? pattern : pattern.toLowerCase(Locale.ROOT), matchCase);
            if (!applyOptions(r, opts)) return false;
        }
        // Avoid rules that would block everything
        if ((r.pattern.equals("*") || r.pattern.isEmpty()) && r.includeDomains == null && !exception
                && (r.types & (bit(T_POPUP) | bit(T_DOCUMENT))) == 0) return false;

        if (exception) {
            if (r.elemhide || r.generichide) {
                hideAllow.add(r);
                return true;
            }
            if ((r.types & bit(T_DOCUMENT)) != 0) {
                docAllow.add(r);
                return true;
            }
            index(r, allowIndex, allowUnindexed);
        } else {
            if (r.important) importantRules.add(r);
            else index(r, blockIndex, blockUnindexed);
        }
        return true;
    }

    /** Returns false if the rule uses options we can't honor safely. */
    private static boolean applyOptions(Rule r, String opts) {
        for (String raw : opts.split(",")) {
            String o = raw.trim().toLowerCase(Locale.ROOT);
            if (o.isEmpty()) continue;
            boolean neg = o.startsWith("~");
            String name = neg ? o.substring(1) : o;
            int eq = name.indexOf('=');
            String value = eq >= 0 ? name.substring(eq + 1) : null;
            if (eq >= 0) name = name.substring(0, eq);
            switch (name) {
                case "third-party": case "3p": case "strict3p":
                    r.thirdParty = !neg; break;
                case "first-party": case "1p": case "strict1p":
                    r.thirdParty = neg; break;
                case "domain": case "from":
                    if (value == null) return false;
                    for (String d : value.split("\\|")) {
                        d = d.trim();
                        if (d.isEmpty()) continue;
                        if (d.contains("*") || d.startsWith("/")) return false;
                        if (d.startsWith("~")) {
                            if (r.excludeDomains == null) r.excludeDomains = new HashSet<>();
                            r.excludeDomains.add(stripWww(d.substring(1)));
                        } else {
                            if (r.includeDomains == null) r.includeDomains = new HashSet<>();
                            r.includeDomains.add(stripWww(d));
                        }
                    }
                    break;
                case "script": setType(r, T_SCRIPT, neg); break;
                case "image": setType(r, T_IMAGE, neg); break;
                case "stylesheet": case "css": setType(r, T_STYLE, neg); break;
                case "font": setType(r, T_FONT, neg); break;
                case "media": setType(r, T_MEDIA, neg); break;
                case "popup": if (!neg) r.types |= bit(T_POPUP); break;
                case "document": case "doc":
                    if (!neg) r.types |= bit(T_DOCUMENT); break;
                case "xmlhttprequest": case "xhr": case "subdocument": case "frame": case "object":
                case "object-subrequest": case "ping": case "beacon": case "websocket": case "other":
                case "webrtc": case "all":
                    break; // can't detect these reliably: treat as "any type"
                case "important": r.important = true; break;
                case "match-case": break;
                case "elemhide": case "ehide": r.elemhide = true; break;
                case "generichide": case "ghide": r.generichide = true; break;
                case "redirect": case "empty": case "mp4":
                    break; // block the request (we can't redirect, but blocking is close enough)
                default:
                    return false; // csp, redirect-rule, removeparam, badfilter, denyallow, header, …
            }
        }
        return true;
    }

    private static void setType(Rule r, int type, boolean neg) {
        if (neg) r.notTypes |= bit(type);
        else r.types |= bit(type);
    }

    // ------------------------------------------------------------------ token index

    private static final Set<String> BAD_TOKENS = new HashSet<>(java.util.Arrays.asList(
            "http", "https", "www", "com", "net", "org", "js", "html", "php"));

    private static void index(Rule r, Map<String, List<Rule>> idx, List<Rule> unindexed) {
        String t = pickToken(r.matchCase ? r.pattern.toLowerCase(Locale.ROOT) : r.pattern);
        if (t == null) unindexed.add(r);
        else idx.computeIfAbsent(t, k -> new ArrayList<>(2)).add(r);
    }

    /** Longest alphanumeric run in the pattern that must appear as a whole URL token. */
    static String pickToken(String p) {
        if (p.length() > 1 && p.startsWith("/") && p.endsWith("/")) return null; // regex rule
        String best = null;
        int n = p.length(), i = 0;
        while (i < n) {
            if (!isTokenChar(p.charAt(i))) {
                i++;
                continue;
            }
            int s = i;
            while (i < n && isTokenChar(p.charAt(i))) i++;
            int e = i;
            // The token must be bounded on both sides by a separator or anchor in the pattern,
            // otherwise it could match only part of a word in the URL.
            boolean startOk = s > 0 && p.charAt(s - 1) != '*';
            boolean endOk = e < n && p.charAt(e) != '*';
            if (!startOk || !endOk) continue;
            String t = p.substring(s, e);
            if (t.length() < 2 || BAD_TOKENS.contains(t)) continue;
            if (best == null || t.length() > best.length()) best = t;
        }
        return best;
    }

    private static boolean isTokenChar(char c) {
        return (c >= 'a' && c <= 'z') || (c >= '0' && c <= '9') || c == '%';
    }

    // ------------------------------------------------------------------ build

    /** Call once after adding all lists. */
    FilterEngine build() {
        // Generic element hiding CSS, in chunks so one unsupported selector only drops its chunk
        StringBuilder sb = new StringBuilder();
        int count = 0;
        StringBuilder chunk = new StringBuilder();
        for (String s : genericSelectors) {
            if (genericExceptions.contains(s)) continue;
            if (chunk.length() > 0) chunk.append(',');
            chunk.append(s);
            if (++count % 100 == 0) {
                sb.append(chunk).append("{display:none!important}\n");
                chunk.setLength(0);
            }
        }
        if (chunk.length() > 0) sb.append(chunk).append("{display:none!important}\n");
        genericCss = sb.toString();
        return this;
    }

    // ------------------------------------------------------------------ matching

    /**
     * @param url      request URL
     * @param pageUrl  URL of the page making the request (may be null)
     * @param type     one of the T_ constants
     */
    boolean shouldBlock(String url, String pageUrl, int type) {
        String host = hostOf(url);
        if (host.isEmpty()) return false;
        String pageHost = pageUrl == null ? null : hostOf(pageUrl);
        boolean third = pageHost != null && !pageHost.isEmpty() && !registrable(host).equals(registrable(pageHost));
        String lower = url.toLowerCase(Locale.ROOT);

        if (pageUrl != null && isDocAllowed(pageUrl)) return false;

        for (Rule r : importantRules)
            if (r.matchesContext(pageHost, third, type) && r.matchesUrl(url, lower)) return true;

        boolean block = false;
        // Host rules apply to sub-resources and navigations, but not popup-only semantics
        if (hostInSet(host, blockHosts)) block = true;
        if (!block) block = matchRules(blockIndex, blockUnindexed, url, lower, pageHost, third, type);
        if (!block) return false;

        if (hostInSet(host, allowHosts)) return false;
        return !matchRules(allowIndex, allowUnindexed, url, lower, pageHost, third, type);
    }

    boolean isDocAllowed(String pageUrl) {
        if (docAllow.isEmpty()) return false;
        String lower = pageUrl.toLowerCase(Locale.ROOT);
        String host = hostOf(pageUrl);
        for (Rule r : docAllow)
            if (r.matchesContext(host, false, T_DOCUMENT) && r.matchesUrl(pageUrl, lower)) return true;
        return false;
    }

    private static boolean matchRules(Map<String, List<Rule>> idx, List<Rule> unindexed, String url, String lower,
                                      String pageHost, boolean third, int type) {
        if (!idx.isEmpty()) {
            int n = lower.length(), i = 0;
            Set<String> seen = null;
            while (i < n) {
                if (!isTokenChar(lower.charAt(i))) {
                    i++;
                    continue;
                }
                int s = i;
                while (i < n && isTokenChar(lower.charAt(i))) i++;
                if (i - s < 2) continue;
                String t = lower.substring(s, i);
                List<Rule> rules = idx.get(t);
                if (rules == null) continue;
                if (seen == null) seen = new HashSet<>();
                if (!seen.add(t)) continue;
                for (Rule r : rules)
                    if (r.matchesContext(pageHost, third, type) && r.matchesUrl(url, lower)) return true;
            }
        }
        for (Rule r : unindexed)
            if (r.matchesContext(pageHost, third, type) && r.matchesUrl(url, lower)) return true;
        return false;
    }

    /** CSS that hides ad elements on the given page ("" if none). */
    String cssFor(String pageUrl, boolean includeGeneric) {
        String host = hostOf(pageUrl);
        if (host.isEmpty()) return "";
        boolean elemhide = false, generichide = false;
        if (!hideAllow.isEmpty()) {
            String lower = pageUrl.toLowerCase(Locale.ROOT);
            for (Rule r : hideAllow) {
                if (!r.matchesContext(host, false, T_OTHER) || !r.matchesUrl(pageUrl, lower)) continue;
                if (r.elemhide) elemhide = true;
                if (r.generichide) generichide = true;
            }
        }
        if (elemhide) return "";

        Set<String> exceptions = new HashSet<>();
        List<String> specific = new ArrayList<>();
        for (String h = host; h != null; h = parentDomain(h)) {
            Set<String> ex = domainExceptions.get(h);
            if (ex != null) exceptions.addAll(ex);
            List<String> sel = domainSelectors.get(h);
            if (sel != null) specific.addAll(sel);
        }

        StringBuilder sb = new StringBuilder();
        if (includeGeneric && !generichide) {
            if (exceptions.isEmpty()) sb.append(genericCss);
            else {
                int count = 0;
                StringBuilder chunk = new StringBuilder();
                for (String s : genericSelectors) {
                    if (genericExceptions.contains(s) || exceptions.contains(s)) continue;
                    if (chunk.length() > 0) chunk.append(',');
                    chunk.append(s);
                    if (++count % 100 == 0) {
                        sb.append(chunk).append("{display:none!important}\n");
                        chunk.setLength(0);
                    }
                }
                if (chunk.length() > 0) sb.append(chunk).append("{display:none!important}\n");
            }
        }
        // Site-specific selectors one per rule (they're few and often unusual)
        for (String s : specific) {
            if (exceptions.contains(s)) continue;
            sb.append(s).append("{display:none!important}\n");
        }
        return sb.toString();
    }

    // ------------------------------------------------------------------ helpers

    private static boolean hostInSet(String host, Set<String> set) {
        if (set.isEmpty()) return false;
        for (String h = host; h != null; h = parentDomain(h)) if (set.contains(h)) return true;
        return false;
    }

    private static boolean matchesDomainSet(String host, Set<String> set) {
        return hostInSet(host, set);
    }

    static String parentDomain(String h) {
        int i = h.indexOf('.');
        return i < 0 || i == h.length() - 1 ? null : h.substring(i + 1);
    }

    static String stripWww(String h) {
        h = h.trim();
        if (h.endsWith(".")) h = h.substring(0, h.length() - 1);
        return h.startsWith("www.") ? h.substring(4) : h;
    }

    static String hostOf(String url) {
        if (url == null) return "";
        int s = url.indexOf("://");
        if (s < 0) return "";
        s += 3;
        int e = s;
        int n = url.length();
        while (e < n) {
            char c = url.charAt(e);
            if (c == '/' || c == '?' || c == '#') break;
            e++;
        }
        String h = url.substring(s, e);
        int at = h.lastIndexOf('@');
        if (at >= 0) h = h.substring(at + 1);
        if (h.startsWith("[")) return h.toLowerCase(Locale.ROOT);
        int colon = h.indexOf(':');
        if (colon >= 0) h = h.substring(0, colon);
        return stripWww(h.toLowerCase(Locale.ROOT));
    }

    private static final Set<String> SECOND_LEVEL = new HashSet<>(java.util.Arrays.asList(
            "co", "com", "net", "org", "gov", "edu", "ac", "or", "ne", "go", "gob", "mil"));

    /** Approximate registrable domain: last two labels, or three for co.uk-style suffixes. */
    static String registrable(String host) {
        String[] p = host.split("\\.");
        int n = p.length;
        if (n <= 2) return host;
        if (p[n - 1].length() == 2 && SECOND_LEVEL.contains(p[n - 2])) return p[n - 3] + "." + p[n - 2] + "." + p[n - 1];
        return p[n - 2] + "." + p[n - 1];
    }

    /** Guesses the resource type of a sub-request from its URL and Accept header. */
    static int guessType(String url, String accept) {
        String u = url.toLowerCase(Locale.ROOT);
        int q = u.indexOf('?');
        String path = q >= 0 ? u.substring(0, q) : u;
        int hash = path.indexOf('#');
        if (hash >= 0) path = path.substring(0, hash);
        if (path.endsWith(".js") || path.endsWith(".mjs")) return T_SCRIPT;
        if (path.endsWith(".css")) return T_STYLE;
        if (path.matches(".*\\.(png|jpe?g|gif|webp|svg|ico|bmp|avif)$")) return T_IMAGE;
        if (path.matches(".*\\.(woff2?|ttf|otf|eot)$")) return T_FONT;
        if (path.matches(".*\\.(mp4|webm|m3u8|mp3|ogg|m4a|ts|mpd)$")) return T_MEDIA;
        if (accept != null) {
            String a = accept.toLowerCase(Locale.ROOT);
            if (a.startsWith("text/css")) return T_STYLE;
            if (a.startsWith("image/")) return T_IMAGE;
        }
        return T_OTHER;
    }

    /** Converts an ABP pattern to a Java regex. */
    static String toRegex(String p) {
        if (p.length() > 2 && p.startsWith("/") && p.endsWith("/")) return p.substring(1, p.length() - 1);
        StringBuilder sb = new StringBuilder();
        int i = 0, n = p.length();
        if (p.startsWith("||")) {
            sb.append("^[a-z][a-z0-9+.\\-]*://(?:[^/?#]*\\.)?");
            i = 2;
        } else if (p.startsWith("|")) {
            sb.append('^');
            i = 1;
        }
        boolean endAnchor = n > i && p.endsWith("|");
        if (endAnchor) n--;
        for (; i < n; i++) {
            char c = p.charAt(i);
            switch (c) {
                case '*': sb.append(".*"); break;
                case '^': sb.append("(?:[^\\w.%\\-]|$)"); break;
                case '.': case '?': case '+': case '(': case ')': case '[': case ']': case '{': case '}':
                case '\\': case '$': case '|':
                    sb.append('\\').append(c); break;
                default: sb.append(c);
            }
        }
        if (endAnchor) sb.append('$');
        return sb.toString();
    }

    /** Empty engine used before lists are loaded. */
    static FilterEngine empty() {
        return new FilterEngine().build();
    }

    @SuppressWarnings("unused")
    List<String> debugGeneric() {
        return Collections.unmodifiableList(new ArrayList<>(genericSelectors));
    }
}
