package io.github.sgs2ofameer.ps4companion;

import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.net.Uri;
import android.os.Build;
import android.util.Base64;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.security.SecureRandom;
import java.util.Arrays;
import java.util.HashSet;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.Set;

import javax.crypto.Cipher;
import javax.crypto.SecretKeyFactory;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.PBEKeySpec;
import javax.crypto.spec.SecretKeySpec;

/**
 * Backup to / restore from a single JSON file: settings, favorites, ad blocker setup,
 * site permissions and links history. Saved passwords are optional and encrypted with a
 * backup password (PBKDF2 + AES-256-GCM).
 */
final class BackupManager {

    static final String APP_ID = "PS4DMCompanion";
    static final int FORMAT = 1;
    private static final int ITERATIONS = 120_000;

    /** Preference files included in a backup. */
    private static final String[] PREFS = {"settings", "favorites", "adblock", "passwords", "site_permissions"};
    /** Device/session state that should not move between devices. */
    private static final Set<String> SKIP_KEYS = new HashSet<>(Arrays.asList(
            "tabs", "clip_ts", "last_clip", "crash_seen", "whats_new_seen", "locale_init", "last_update", "last_check"));

    static final class WrongPassword extends Exception {
    }

    private BackupManager() {
    }

    // ------------------------------------------------------------------ export

    static JSONObject build(Context c, char[] backupPassword) throws Exception {
        JSONObject root = new JSONObject();
        root.put("app", APP_ID);
        root.put("format", FORMAT);
        root.put("created", System.currentTimeMillis());
        root.put("version", CrashLog.version(c));

        JSONObject prefs = new JSONObject();
        for (String name : PREFS) prefs.put(name, exportPrefs(c.getSharedPreferences(name, Context.MODE_PRIVATE)));
        root.put("prefs", prefs);

        File history = new File(c.getFilesDir(), "links-history.json");
        if (history.exists()) root.put("history", new JSONArray(readFile(history)));

        if (backupPassword != null) {
            JSONArray creds = new JSONArray();
            for (PasswordStore.Cred cr : PasswordStore.get(c).all()) {
                JSONObject o = new JSONObject();
                o.put("host", cr.host);
                o.put("user", cr.user);
                o.put("pass", cr.pass);
                creds.put(o);
            }
            root.put("passwords", encrypt(creds.toString().getBytes(StandardCharsets.UTF_8), backupPassword));
        }
        return root;
    }

    static void write(Context c, Uri uri, JSONObject backup) throws Exception {
        try (OutputStream os = c.getContentResolver().openOutputStream(uri, "wt")) {
            if (os == null) throw new IllegalStateException("no stream");
            os.write(backup.toString(2).getBytes(StandardCharsets.UTF_8));
        }
    }

    // ------------------------------------------------------------------ import

    /** Reads and validates a backup file; returns null if it isn't a PS4DM Companion backup. */
    static JSONObject read(Context c, Uri uri) {
        try (InputStream in = c.getContentResolver().openInputStream(uri)) {
            if (in == null) return null;
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            byte[] buf = new byte[16384];
            int n;
            while ((n = in.read(buf)) > 0) {
                out.write(buf, 0, n);
                if (out.size() > 20 * 1024 * 1024) return null;
            }
            JSONObject o = new JSONObject(new String(out.toByteArray(), StandardCharsets.UTF_8));
            if (!APP_ID.equals(o.optString("app")) || o.optInt("format") < 1) return null;
            return o;
        } catch (Exception e) {
            return null;
        }
    }

    static boolean hasPasswords(JSONObject backup) {
        return backup.has("passwords");
    }

    /** Checks the backup password without changing anything. */
    static void checkPassword(JSONObject backup, char[] password) throws Exception {
        decrypt(backup.getJSONObject("passwords"), password);
    }

    /**
     * Replaces settings, favorites, ad blocker setup, permissions and history with the backup,
     * and adds the backup's passwords (when a password is given). Returns how many logins were added.
     */
    static int restore(Context c, JSONObject backup, char[] password) throws Exception {
        int added = 0;
        if (password != null && hasPasswords(backup)) {
            JSONArray creds = new JSONArray(new String(decrypt(backup.getJSONObject("passwords"), password), StandardCharsets.UTF_8));
            PasswordStore store = PasswordStore.get(c);
            for (int i = 0; i < creds.length(); i++) {
                JSONObject o = creds.getJSONObject(i);
                String host = o.optString("host"), pass = o.optString("pass");
                if (host.isEmpty() || pass.isEmpty()) continue;
                store.save(host, o.optString("user"), pass);
                added++;
            }
        }
        JSONObject prefs = backup.optJSONObject("prefs");
        if (prefs != null) {
            for (String name : PREFS) {
                JSONObject values = prefs.optJSONObject(name);
                if (values != null) importPrefs(c.getSharedPreferences(name, Context.MODE_PRIVATE), values);
            }
        }
        JSONArray history = backup.optJSONArray("history");
        if (history != null) {
            try (FileOutputStream os = new FileOutputStream(new File(c.getFilesDir(), "links-history.json"))) {
                os.write(history.toString().getBytes(StandardCharsets.UTF_8));
            }
        }
        // Filter lists are downloaded again after the restart
        File filters = new File(c.getFilesDir(), "filters");
        File[] old = filters.listFiles();
        if (old != null) for (File f : old) //noinspection ResultOfMethodCallIgnored
            f.delete();
        return added;
    }

    /** Restarts the app so every screen reloads the restored data. */
    static void restartApp(Context c) {
        Intent i = Intent.makeRestartActivityTask(new Intent(c, MainActivity.class).getComponent());
        c.startActivity(i);
        Runtime.getRuntime().exit(0);
    }

    // ------------------------------------------------------------------ preferences

    private static JSONObject exportPrefs(SharedPreferences p) throws Exception {
        JSONObject out = new JSONObject();
        for (Map.Entry<String, ?> e : p.getAll().entrySet()) {
            if (SKIP_KEYS.contains(e.getKey())) continue;
            Object v = e.getValue();
            JSONObject t = new JSONObject();
            if (v instanceof Boolean) t.put("t", "b").put("v", v);
            else if (v instanceof Integer) t.put("t", "i").put("v", v);
            else if (v instanceof Long) t.put("t", "l").put("v", v);
            else if (v instanceof Float) t.put("t", "f").put("v", ((Float) v).doubleValue());
            else if (v instanceof String) t.put("t", "s").put("v", v);
            else if (v instanceof Set) {
                JSONArray a = new JSONArray();
                for (Object x : (Set<?>) v) a.put(String.valueOf(x));
                t.put("t", "ss").put("v", a);
            } else continue;
            out.put(e.getKey(), t);
        }
        return out;
    }

    private static void importPrefs(SharedPreferences p, JSONObject values) throws Exception {
        SharedPreferences.Editor ed = p.edit();
        for (String k : p.getAll().keySet()) if (!SKIP_KEYS.contains(k)) ed.remove(k);
        Iterator<String> keys = values.keys();
        while (keys.hasNext()) {
            String k = keys.next();
            if (SKIP_KEYS.contains(k)) continue;
            JSONObject t = values.getJSONObject(k);
            switch (t.optString("t")) {
                case "b": ed.putBoolean(k, t.getBoolean("v")); break;
                case "i": ed.putInt(k, t.getInt("v")); break;
                case "l": ed.putLong(k, t.getLong("v")); break;
                case "f": ed.putFloat(k, (float) t.getDouble("v")); break;
                case "s": ed.putString(k, t.getString("v")); break;
                case "ss": {
                    JSONArray a = t.getJSONArray("v");
                    Set<String> set = new HashSet<>();
                    for (int i = 0; i < a.length(); i++) set.add(a.getString(i));
                    ed.putStringSet(k, set);
                    break;
                }
            }
        }
        ed.commit();   // synchronous: the app restarts right after
    }

    // ------------------------------------------------------------------ password encryption

    private static String kdfName() {
        return Build.VERSION.SDK_INT >= 26 ? "PBKDF2WithHmacSHA256" : "PBKDF2WithHmacSHA1";
    }

    private static byte[] deriveKey(char[] password, byte[] salt, int iterations, String kdf) throws Exception {
        PBEKeySpec spec = new PBEKeySpec(password, salt, iterations, 256);
        try {
            return SecretKeyFactory.getInstance(kdf).generateSecret(spec).getEncoded();
        } finally {
            spec.clearPassword();
        }
    }

    private static JSONObject encrypt(byte[] plain, char[] password) throws Exception {
        SecureRandom rnd = new SecureRandom();
        byte[] salt = new byte[16], iv = new byte[12];
        rnd.nextBytes(salt);
        rnd.nextBytes(iv);
        String kdf = kdfName();
        byte[] key = deriveKey(password, salt, ITERATIONS, kdf);
        Cipher c = Cipher.getInstance("AES/GCM/NoPadding");
        c.init(Cipher.ENCRYPT_MODE, new SecretKeySpec(key, "AES"), new GCMParameterSpec(128, iv));
        Arrays.fill(key, (byte) 0);
        JSONObject o = new JSONObject();
        o.put("kdf", kdf);
        o.put("iter", ITERATIONS);
        o.put("salt", Base64.encodeToString(salt, Base64.NO_WRAP));
        o.put("iv", Base64.encodeToString(iv, Base64.NO_WRAP));
        o.put("data", Base64.encodeToString(c.doFinal(plain), Base64.NO_WRAP));
        return o;
    }

    private static byte[] decrypt(JSONObject o, char[] password) throws Exception {
        byte[] salt = Base64.decode(o.getString("salt"), Base64.NO_WRAP);
        byte[] iv = Base64.decode(o.getString("iv"), Base64.NO_WRAP);
        byte[] data = Base64.decode(o.getString("data"), Base64.NO_WRAP);
        byte[] key = deriveKey(password, salt, o.optInt("iter", ITERATIONS), o.optString("kdf", "PBKDF2WithHmacSHA256"));
        try {
            Cipher c = Cipher.getInstance("AES/GCM/NoPadding");
            c.init(Cipher.DECRYPT_MODE, new SecretKeySpec(key, "AES"), new GCMParameterSpec(128, iv));
            return c.doFinal(data);
        } catch (javax.crypto.AEADBadTagException e) {
            throw new WrongPassword();
        } finally {
            Arrays.fill(key, (byte) 0);
        }
    }

    private static String readFile(File f) throws Exception {
        try (InputStream in = new FileInputStream(f)) {
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            byte[] buf = new byte[16384];
            int n;
            while ((n = in.read(buf)) > 0) out.write(buf, 0, n);
            return new String(out.toByteArray(), StandardCharsets.UTF_8);
        }
    }

    @SuppressWarnings("unused")
    static String summary(JSONObject b) {
        List<String> parts = new java.util.ArrayList<>();
        JSONArray h = b.optJSONArray("history");
        if (h != null) parts.add(h.length() + " links");
        return String.join(", ", parts);
    }
}
