package io.github.sgs2ofameer.ps4companion;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Compares one reading of PS4DM with the one before and tells what has newly gone wrong.
 * The first reading only notes what had already failed. Plain Java, tested on a computer.
 */
final class Ps4Watcher {

    enum Kind { DOWNLOAD_FAILED, TORBOX_FAILED, TORBOX_CHOOSE, EXTRACT_FAILED, NEED_PASSWORD, INSTALL_FAILED }

    static final class Event {
        final Kind kind;
        /** The same for the same trouble; names the notification. */
        final String key;
        int id;
        String name = "", error = "", url = "", path = "";
        int passError;
        boolean pageError;
        long code;

        Event(Kind kind, String key) {
            this.kind = kind;
            this.key = key;
        }
    }

    /** Trouble already told: key to what it said. */
    private Map<String, String> known = new HashMap<>();
    private boolean primed;

    synchronized void reset() {
        known = new HashMap<>();
        primed = false;
    }

    synchronized boolean isPrimed() {
        return primed;
    }

    /** After a retry, so that the same failure is told again. */
    synchronized void forget(String key) {
        known.remove(key);
    }

    /** extractions may be null when it could not be read: what was known about them is kept. */
    synchronized List<Event> read(JSONObject state, JSONArray extractions) {
        List<Event> found = troubles(state, extractions);
        Map<String, String> now = new HashMap<>();
        List<Event> news = new ArrayList<>();
        for (Event e : found) {
            String said = e.error + '|' + e.passError + '|' + e.code;
            now.put(e.key, said);
            if (primed && !said.equals(known.get(e.key))) news.add(e);
        }
        if (extractions == null) {
            for (Map.Entry<String, String> old : known.entrySet()) {
                if (old.getKey().startsWith("x")) now.put(old.getKey(), old.getValue());
            }
        }
        known = now;
        primed = true;
        return news;
    }

    /** Everything that is wrong right now. */
    static List<Event> troubles(JSONObject state, JSONArray extractions) {
        List<Event> out = new ArrayList<>();
        JSONArray downloads = state.optJSONArray("downloads");
        for (int i = 0; downloads != null && i < downloads.length(); i++) {
            JSONObject d = downloads.optJSONObject(i);
            if (d == null || !"failed".equals(d.optString("state"))) continue;
            Event e = new Event(Kind.DOWNLOAD_FAILED, "d" + d.optInt("id"));
            e.id = d.optInt("id");
            e.url = d.optString("url");
            e.name = d.optString("name");
            if (e.name.isEmpty()) e.name = fileName(e.url);
            if (e.name.isEmpty()) e.name = d.optString("host");
            e.error = d.optString("error");
            e.passError = d.optInt("pass_error");
            e.pageError = d.optBoolean("page_error");
            out.add(e);
        }
        JSONArray torbox = state.optJSONArray("torbox");
        for (int i = 0; torbox != null && i < torbox.length(); i++) {
            JSONObject j = torbox.optJSONObject(i);
            if (j == null) continue;
            String s = j.optString("state");
            if (!s.equals("failed") && !s.equals("choose")) continue;
            boolean failed = s.equals("failed");
            Event e = new Event(failed ? Kind.TORBOX_FAILED : Kind.TORBOX_CHOOSE, "t" + j.optInt("id"));
            e.id = j.optInt("id");
            e.name = j.optString("name");
            e.error = failed ? j.optString("error") : "";
            out.add(e);
        }
        for (int i = 0; extractions != null && i < extractions.length(); i++) {
            JSONObject x = extractions.optJSONObject(i);
            if (x == null) continue;
            String s = x.optString("state");
            if (!s.equals("failed") && !s.equals("missing")) continue;
            Event e = new Event(Kind.EXTRACT_FAILED, "x" + x.optInt("id"));
            e.id = x.optInt("id");
            e.name = x.optString("name");
            e.error = x.optString("error");
            out.add(e);
        }
        JSONArray needPassword = state.optJSONArray("needpw");
        for (int i = 0; needPassword != null && i < needPassword.length(); i++) {
            String path = needPassword.optString(i);
            Event e = new Event(Kind.NEED_PASSWORD, "p" + path);
            e.path = path;
            e.name = path.substring(path.lastIndexOf('/') + 1);
            out.add(e);
        }
        JSONObject install = state.optJSONObject("install");
        if (install != null && "error".equals(install.optString("state"))) {
            Event e = new Event(Kind.INSTALL_FAILED, "i" + install.optString("name"));
            e.name = install.optString("name");
            e.code = install.optLong("error") & 0xffffffffL;
            out.add(e);
        }
        return out;
    }

    /** The last part of a link's path, or "". */
    static String fileName(String url) {
        int end = url.indexOf('?');
        String path = end < 0 ? url : url.substring(0, end);
        int scheme = path.indexOf("://");
        int slash = path.lastIndexOf('/');
        if (scheme >= 0 && slash <= scheme + 2) return "";
        String last = path.substring(slash + 1);
        try {
            return java.net.URLDecoder.decode(last.replace("+", "%2B"), "UTF-8");
        } catch (java.io.UnsupportedEncodingException | IllegalArgumentException e) {
            return last;
        }
    }

    /** Whether the console is still working on something that may yet fail. */
    static boolean isBusy(JSONObject state) {
        JSONArray downloads = state.optJSONArray("downloads");
        for (int i = 0; downloads != null && i < downloads.length(); i++) {
            String s = downloads.optJSONObject(i) == null ? "" : downloads.optJSONObject(i).optString("state");
            if (s.equals("running") || s.equals("queued")) return true;
        }
        JSONArray torbox = state.optJSONArray("torbox");
        for (int i = 0; torbox != null && i < torbox.length(); i++) {
            String s = torbox.optJSONObject(i) == null ? "" : torbox.optJSONObject(i).optString("state");
            if (s.equals("adding") || s.equals("waiting")) return true;
        }
        JSONObject job = state.optJSONObject("job");
        if (job != null && "running".equals(job.optString("state"))) return true;
        JSONObject install = state.optJSONObject("install");
        return install != null && "installing".equals(install.optString("state"));
    }
}
