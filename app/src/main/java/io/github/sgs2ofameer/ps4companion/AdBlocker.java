package io.github.sgs2ofameer.ps4companion;

import android.content.Context;
import android.content.SharedPreferences;
import android.os.Handler;
import android.os.Looper;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** Manages filter lists (download, auto-update, enable/disable) and the active FilterEngine. */
final class AdBlocker {

    static final long UPDATE_INTERVAL = 4L * 24 * 60 * 60 * 1000; // 4 days

    static final class FilterList {
        String id, name, url, error;
        boolean enabled, builtin;
        long updated;
        int rules;
    }

    interface Listener {
        void onAdBlockChanged();
    }

    private static AdBlocker instance;

    static synchronized AdBlocker get(Context c) {
        if (instance == null) instance = new AdBlocker(c.getApplicationContext());
        return instance;
    }

    private final Context ctx;
    private final SharedPreferences prefs;
    private final File dir;
    private final ExecutorService exec = Executors.newSingleThreadExecutor();
    private final Handler main = new Handler(Looper.getMainLooper());
    private final List<Listener> listeners = new CopyOnWriteArrayList<>();

    final List<FilterList> lists = new ArrayList<>();
    private volatile FilterEngine engine = FilterEngine.empty();
    private volatile boolean enabled, cosmetic, autoUpdate;
    private volatile Set<String> allowedSites = new HashSet<>();
    private volatile boolean updating, loading;
    private boolean initialized;

    private AdBlocker(Context c) {
        ctx = c;
        prefs = c.getSharedPreferences("adblock", Context.MODE_PRIVATE);
        dir = new File(c.getFilesDir(), "filters");
        if (!dir.exists()) dir.mkdirs();
        enabled = prefs.getBoolean("enabled", true);
        cosmetic = prefs.getBoolean("cosmetic", true);
        autoUpdate = prefs.getBoolean("auto_update", true);
        allowedSites = new HashSet<>(prefs.getStringSet("allowed_sites", new HashSet<>()));
        loadLists();
    }

    // ------------------------------------------------------------------ default lists

    private static void addDefault(List<FilterList> out, String id, String name, String url, boolean enabled) {
        FilterList f = new FilterList();
        f.id = id;
        f.name = name;
        f.url = url;
        f.enabled = enabled;
        f.builtin = true;
        out.add(f);
    }

    private static List<FilterList> defaults() {
        List<FilterList> d = new ArrayList<>();
        addDefault(d, "easylist", "EasyList", "https://easylist.to/easylist/easylist.txt", true);
        addDefault(d, "easyprivacy", "EasyPrivacy", "https://easylist.to/easylist/easyprivacy.txt", true);
        addDefault(d, "peterlowe", "Peter Lowe's Ad and tracking server list",
                "https://pgl.yoyo.org/adservers/serverlist.php?hostformat=adblockplus&showintro=0&mimetype=plaintext", true);
        addDefault(d, "ublock_badware", "uBlock filters – Badware risks",
                "https://ublockorigin.github.io/uAssets/filters/badware.txt", true);
        addDefault(d, "adguard_mobile", "AdGuard Mobile Ads",
                "https://filters.adtidy.org/extension/ublock/filters/11.txt", false);
        addDefault(d, "adguard_base", "AdGuard Base",
                "https://filters.adtidy.org/extension/ublock/filters/2.txt", false);
        addDefault(d, "ublock", "uBlock filters",
                "https://ublockorigin.github.io/uAssets/filters/filters.txt", false);
        addDefault(d, "liste_ar", "Liste AR (Arabic)",
                "https://easylist-downloads.adblockplus.org/Liste_AR.txt", false);
        return d;
    }

    private void loadLists() {
        lists.clear();
        String json = prefs.getString("lists", null);
        if (json != null) {
            try {
                JSONArray arr = new JSONArray(json);
                for (int i = 0; i < arr.length(); i++) {
                    JSONObject o = arr.getJSONObject(i);
                    FilterList f = new FilterList();
                    f.id = o.getString("id");
                    f.name = o.optString("name");
                    f.url = o.optString("url");
                    f.enabled = o.optBoolean("enabled");
                    f.builtin = o.optBoolean("builtin");
                    f.updated = o.optLong("updated");
                    f.rules = o.optInt("rules");
                    f.error = o.has("error") ? o.optString("error") : null;
                    lists.add(f);
                }
            } catch (Exception ignored) {
            }
        }
        // Add any built-in lists introduced in newer versions
        for (FilterList d : defaults()) {
            boolean found = false;
            for (FilterList f : lists) if (f.id.equals(d.id)) { found = true; f.builtin = true; f.url = d.url; }
            if (!found) lists.add(d);
        }
        saveLists();
    }

    private synchronized void saveLists() {
        JSONArray arr = new JSONArray();
        try {
            for (FilterList f : lists) {
                JSONObject o = new JSONObject();
                o.put("id", f.id);
                o.put("name", f.name);
                o.put("url", f.url);
                o.put("enabled", f.enabled);
                o.put("builtin", f.builtin);
                o.put("updated", f.updated);
                o.put("rules", f.rules);
                if (f.error != null) o.put("error", f.error);
                arr.put(o);
            }
        } catch (Exception ignored) {
        }
        prefs.edit().putString("lists", arr.toString()).apply();
    }

    // ------------------------------------------------------------------ lifecycle

    /** Loads the lists from disk once, then updates stale lists in the background. */
    synchronized void init() {
        if (initialized) return;
        initialized = true;
        rebuild();
        exec.execute(() -> {
            if (!enabled) return;
            boolean missing = false;
            for (FilterList f : lists) if (f.enabled && !file(f).exists()) missing = true;
            if (missing || autoUpdate) updateLists(false);
        });
    }

    /** Re-reads all enabled lists and swaps in a new engine. */
    void rebuild() {
        loading = true;
        notifyChanged();
        exec.execute(() -> {
            FilterEngine e = new FilterEngine();
            if (enabled) {
                for (FilterList f : lists) {
                    if (!f.enabled) continue;
                    File file = file(f);
                    if (!file.exists()) continue;
                    try {
                        f.rules = e.addList(readFile(file));
                    } catch (Throwable t) {
                        f.error = "read";
                    }
                }
                e.addList(myRules());
            }
            engine = e.build();
            loading = false;
            saveLists();
            notifyChanged();
        });
    }

    /** Downloads enabled lists (all if force, otherwise only stale/missing ones). */
    void updateNow() {
        exec.execute(() -> updateLists(true));
    }

    private void updateLists(boolean force) {
        updating = true;
        notifyChanged();
        boolean changed = false;
        long now = System.currentTimeMillis();
        for (FilterList f : new ArrayList<>(lists)) {
            if (!f.enabled) continue;
            boolean stale = !file(f).exists() || now - f.updated > UPDATE_INTERVAL;
            if (!force && !stale) continue;
            try {
                String text = download(f.url);
                if (text.length() < 20) throw new Exception("empty");
                try (FileOutputStream os = new FileOutputStream(file(f))) {
                    os.write(text.getBytes(StandardCharsets.UTF_8));
                }
                f.updated = System.currentTimeMillis();
                f.error = null;
                changed = true;
            } catch (Throwable t) {
                f.error = t.getMessage() == null ? "error" : t.getMessage();
            }
            saveLists();
            notifyChanged();
        }
        updating = false;
        prefs.edit().putLong("last_update", System.currentTimeMillis()).apply();
        if (changed) rebuild();
        else notifyChanged();
    }

    // ------------------------------------------------------------------ queries (thread-safe)

    boolean isEnabled() {
        return enabled;
    }

    boolean isCosmetic() {
        return cosmetic;
    }

    boolean isAutoUpdate() {
        return autoUpdate;
    }

    boolean isUpdating() {
        return updating;
    }

    boolean isLoading() {
        return loading;
    }

    int ruleCount() {
        return engine.ruleCount();
    }

    long lastUpdate() {
        long m = 0;
        for (FilterList f : lists) if (f.enabled) m = Math.max(m, f.updated);
        return m;
    }

    boolean isSiteAllowed(String pageUrl) {
        if (pageUrl == null) return false;
        String h = FilterEngine.hostOf(pageUrl);
        for (String x = h; x != null && !x.isEmpty(); x = FilterEngine.parentDomain(x))
            if (allowedSites.contains(x)) return true;
        return false;
    }

    /** Should a sub-resource / popup / navigation be blocked? */
    boolean shouldBlock(String url, String pageUrl, int type) {
        if (!enabled || url == null) return false;
        if (pageUrl != null && isSiteAllowed(pageUrl)) return false;
        if (!url.startsWith("http")) return false;
        try {
            return engine.shouldBlock(url, pageUrl, type);
        } catch (Throwable t) {
            return false;
        }
    }

    String cssFor(String pageUrl) {
        if (!enabled || pageUrl == null || isSiteAllowed(pageUrl)) return "";
        try {
            return engine.cssFor(pageUrl, cosmetic);
        } catch (Throwable t) {
            return "";
        }
    }

    // ------------------------------------------------------------------ settings changes (main thread)

    void setEnabled(boolean v) {
        enabled = v;
        prefs.edit().putBoolean("enabled", v).apply();
        rebuild();
        if (v) exec.execute(() -> updateLists(false));
    }

    void setCosmetic(boolean v) {
        cosmetic = v;
        prefs.edit().putBoolean("cosmetic", v).apply();
        notifyChanged();
    }

    void setAutoUpdate(boolean v) {
        autoUpdate = v;
        prefs.edit().putBoolean("auto_update", v).apply();
        notifyChanged();
    }

    void setListEnabled(FilterList f, boolean v) {
        f.enabled = v;
        saveLists();
        if (v && !file(f).exists()) exec.execute(() -> updateLists(false));
        else rebuild();
    }

    FilterList addCustomList(String name, String url) {
        FilterList f = new FilterList();
        f.id = "custom_" + System.currentTimeMillis();
        f.name = name;
        f.url = url;
        f.enabled = true;
        lists.add(f);
        saveLists();
        exec.execute(() -> updateLists(false));
        notifyChanged();
        return f;
    }

    void editCustomList(FilterList f, String name, String url) {
        boolean urlChanged = !url.equals(f.url);
        f.name = name;
        f.url = url;
        if (urlChanged) {
            f.updated = 0;
            file(f).delete();
        }
        saveLists();
        if (urlChanged) exec.execute(() -> updateLists(false));
        notifyChanged();
    }

    void removeList(FilterList f) {
        lists.remove(f);
        file(f).delete();
        saveLists();
        rebuild();
    }

    String myRules() {
        return prefs.getString("my_rules", "");
    }

    void setMyRules(String text) {
        prefs.edit().putString("my_rules", text == null ? "" : text).apply();
        rebuild();
    }

    Set<String> allowedSites() {
        return new HashSet<>(allowedSites);
    }

    void setSiteAllowed(String pageUrl, boolean allowed) {
        String h = FilterEngine.hostOf(pageUrl);
        if (h.isEmpty()) return;
        Set<String> s = new HashSet<>(allowedSites);
        if (allowed) s.add(h);
        else for (String x = h; x != null && !x.isEmpty(); x = FilterEngine.parentDomain(x)) s.remove(x);
        allowedSites = s;
        prefs.edit().putStringSet("allowed_sites", s).apply();
        notifyChanged();
    }

    void removeAllowedHost(String host) {
        Set<String> s = new HashSet<>(allowedSites);
        s.remove(host);
        allowedSites = s;
        prefs.edit().putStringSet("allowed_sites", s).apply();
        notifyChanged();
    }

    void addListener(Listener l) {
        listeners.add(l);
    }

    void removeListener(Listener l) {
        listeners.remove(l);
    }

    // ------------------------------------------------------------------ helpers

    private void notifyChanged() {
        main.post(() -> {
            for (Listener l : listeners) l.onAdBlockChanged();
        });
    }

    private File file(FilterList f) {
        return new File(dir, f.id.replaceAll("[^a-zA-Z0-9_]", "_") + ".txt");
    }

    private static String download(String url) throws Exception {
        String current = url;
        for (int redirects = 0; redirects < 5; redirects++) {
            HttpURLConnection c = (HttpURLConnection) new URL(current).openConnection();
            c.setInstanceFollowRedirects(false);
            c.setConnectTimeout(20000);
            c.setReadTimeout(60000);
            c.setRequestProperty("User-Agent", "PS4DMCompanion-Android");
            int code = c.getResponseCode();
            if (code >= 300 && code < 400) {
                String loc = c.getHeaderField("Location");
                c.disconnect();
                if (loc == null) throw new Exception("HTTP " + code);
                current = new URL(new URL(current), loc).toString();
                continue;
            }
            if (code != 200) {
                c.disconnect();
                throw new Exception("HTTP " + code);
            }
            try (InputStream in = c.getInputStream()) {
                return readStream(in);
            } finally {
                c.disconnect();
            }
        }
        throw new Exception("too many redirects");
    }

    private static String readFile(File f) throws Exception {
        try (InputStream in = new FileInputStream(f)) {
            return readStream(in);
        }
    }

    private static String readStream(InputStream in) throws Exception {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        byte[] buf = new byte[32768];
        int n;
        while ((n = in.read(buf)) > 0) {
            out.write(buf, 0, n);
            if (out.size() > 30 * 1024 * 1024) throw new Exception("too large");
        }
        return new String(out.toByteArray(), StandardCharsets.UTF_8);
    }

    @SuppressWarnings("unused")
    static String describe(FilterList f) {
        return String.format(Locale.ROOT, "%s (%d)", f.name, f.rules);
    }
}
