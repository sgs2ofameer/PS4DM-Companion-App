package io.github.sgs2ofameer.ps4companion;

import android.content.Context;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** Permanent history of captured download links (newest first). */
final class LinkStore {

    static final int MAX = 1000;

    static final class Entry {
        String url, name, page;
        long size = -1, time;
    }

    private static LinkStore instance;

    static synchronized LinkStore get(Context c) {
        if (instance == null) instance = new LinkStore(c.getApplicationContext());
        return instance;
    }

    private final File file;
    private final ExecutorService io = Executors.newSingleThreadExecutor();
    private final List<Entry> items = new ArrayList<>();

    private LinkStore(Context c) {
        file = new File(c.getFilesDir(), "links-history.json");
        load();
    }

    synchronized List<Entry> all() {
        return new ArrayList<>(items);
    }

    synchronized int size() {
        return items.size();
    }

    /** Adds or moves a link to the top of the history. */
    synchronized void add(String url, String name, String page, long size) {
        if (url == null) return;
        for (int i = 0; i < items.size(); i++) {
            if (items.get(i).url.equals(url)) {
                items.remove(i);
                break;
            }
        }
        Entry e = new Entry();
        e.url = url;
        e.name = name;
        e.page = page;
        e.size = size;
        e.time = System.currentTimeMillis();
        items.add(0, e);
        while (items.size() > MAX) items.remove(items.size() - 1);
        save();
    }

    synchronized void remove(Entry e) {
        items.remove(e);
        save();
    }

    synchronized void restore(int index, Entry e) {
        items.add(Math.max(0, Math.min(index, items.size())), e);
        save();
    }

    synchronized int indexOf(Entry e) {
        return items.indexOf(e);
    }

    synchronized void clear() {
        items.clear();
        save();
    }

    synchronized boolean contains(String url) {
        for (Entry e : items) if (e.url.equals(url)) return true;
        return false;
    }

    private void load() {
        if (!file.exists()) return;
        try (FileInputStream in = new FileInputStream(file)) {
            byte[] b = new byte[(int) file.length()];
            int off = 0, n;
            while (off < b.length && (n = in.read(b, off, b.length - off)) > 0) off += n;
            JSONArray arr = new JSONArray(new String(b, 0, off, StandardCharsets.UTF_8));
            for (int i = 0; i < arr.length(); i++) {
                JSONObject o = arr.getJSONObject(i);
                Entry e = new Entry();
                e.url = o.getString("url");
                e.name = o.optString("name", e.url);
                e.page = o.has("page") ? o.optString("page") : null;
                e.size = o.optLong("size", -1);
                e.time = o.optLong("time");
                items.add(e);
            }
        } catch (Exception ignored) {
        }
    }

    private void save() {
        final String json;
        try {
            JSONArray arr = new JSONArray();
            for (Entry e : items) {
                JSONObject o = new JSONObject();
                o.put("url", e.url);
                o.put("name", e.name);
                if (e.page != null) o.put("page", e.page);
                if (e.size > 0) o.put("size", e.size);
                o.put("time", e.time);
                arr.put(o);
            }
            json = arr.toString();
        } catch (Exception ex) {
            return;
        }
        io.execute(() -> {
            File tmp = new File(file.getPath() + ".tmp");
            try (FileOutputStream os = new FileOutputStream(tmp)) {
                os.write(json.getBytes(StandardCharsets.UTF_8));
            } catch (Exception ignored) {
                return;
            }
            //noinspection ResultOfMethodCallIgnored
            tmp.renameTo(file);
        });
    }

    /** All links as plain text, one per line (for export). */
    synchronized String exportText() {
        StringBuilder sb = new StringBuilder();
        for (Entry e : items) sb.append(e.url).append('\n');
        return sb.toString();
    }
}
