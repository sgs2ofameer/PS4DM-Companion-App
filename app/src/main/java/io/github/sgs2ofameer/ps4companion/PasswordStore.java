package io.github.sgs2ofameer.ps4companion;

import android.content.Context;
import android.content.SharedPreferences;
import android.security.keystore.KeyGenParameterSpec;
import android.security.keystore.KeyProperties;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.security.KeyStore;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;

import javax.crypto.Cipher;
import javax.crypto.KeyGenerator;
import javax.crypto.SecretKey;
import javax.crypto.spec.GCMParameterSpec;

/**
 * Saved website logins. The list is stored in a file encrypted with AES-256-GCM; the key lives in
 * the Android Keystore (hardware-backed where available) and never leaves it. The file is excluded
 * from backups, and a key that can't be exported means a copied file is useless elsewhere.
 */
final class PasswordStore {

    private static final String KEY_ALIAS = "ps4dm_passwords_v1";
    private static final byte FORMAT = 1;

    static final class Cred {
        String id, host, user, pass;
        long created, used;
    }

    private static PasswordStore instance;

    static synchronized PasswordStore get(Context c) {
        if (instance == null) instance = new PasswordStore(c.getApplicationContext());
        return instance;
    }

    private final File file;
    private final SharedPreferences prefs;
    private final List<Cred> list = new ArrayList<>();
    private boolean loaded;
    private boolean broken;   // file exists but can't be decrypted: never overwrite it silently

    private PasswordStore(Context c) {
        file = new File(c.getFilesDir(), "passwords.enc");
        prefs = c.getSharedPreferences("passwords", Context.MODE_PRIVATE);
    }

    // ------------------------------------------------------------------ settings

    boolean saveEnabled() { return prefs.getBoolean("offer_save", true); }
    void setSaveEnabled(boolean v) { prefs.edit().putBoolean("offer_save", v).apply(); }

    boolean fillEnabled() { return prefs.getBoolean("offer_fill", true); }
    void setFillEnabled(boolean v) { prefs.edit().putBoolean("offer_fill", v).apply(); }

    /** Fill the saved login as soon as a sign-in page opens, without a tap. */
    boolean autoFillEnabled() { return prefs.getBoolean("auto_fill", true); }
    void setAutoFillEnabled(boolean v) { prefs.edit().putBoolean("auto_fill", v).apply(); }

    Set<String> neverSites() { return new HashSet<>(prefs.getStringSet("never", new HashSet<>())); }

    boolean isNever(String host) { return neverSites().contains(host); }

    void addNever(String host) {
        Set<String> s = neverSites();
        s.add(host);
        prefs.edit().putStringSet("never", s).apply();
    }

    void removeNever(String host) {
        Set<String> s = neverSites();
        s.remove(host);
        prefs.edit().putStringSet("never", s).apply();
    }

    // ------------------------------------------------------------------ queries

    synchronized List<Cred> all() {
        ensureLoaded();
        List<Cred> out = new ArrayList<>(list);
        Collections.sort(out, (a, b) -> {
            int c = a.host.compareTo(b.host);
            return c != 0 ? c : a.user.compareToIgnoreCase(b.user);
        });
        return out;
    }

    synchronized int count() {
        ensureLoaded();
        return list.size();
    }

    /** Logins saved for this site, most recently used first. */
    synchronized List<Cred> forHost(String host) {
        ensureLoaded();
        List<Cred> out = new ArrayList<>();
        if (host == null || host.isEmpty()) return out;
        for (Cred c : list) if (c.host.equals(host)) out.add(c);
        Collections.sort(out, (a, b) -> Long.compare(b.used, a.used));
        return out;
    }

    synchronized Cred find(String host, String user) {
        for (Cred c : forHost(host)) if (c.user.equals(user)) return c;
        return null;
    }

    synchronized boolean isBroken() {
        ensureLoaded();
        return broken;
    }

    // ------------------------------------------------------------------ changes

    synchronized Cred save(String host, String user, String pass) {
        ensureLoaded();
        Cred c = find(host, user);
        long now = System.currentTimeMillis();
        if (c == null) {
            c = new Cred();
            c.id = UUID.randomUUID().toString();
            c.host = host;
            c.user = user;
            c.created = now;
            list.add(c);
        }
        c.pass = pass;
        c.used = now;
        persist();
        return c;
    }

    synchronized void update(Cred c, String user, String pass) {
        ensureLoaded();
        c.user = user;
        c.pass = pass;
        persist();
    }

    synchronized void touch(Cred c) {
        c.used = System.currentTimeMillis();
        persist();
    }

    synchronized void remove(Cred c) {
        ensureLoaded();
        list.remove(c);
        persist();
    }

    synchronized void restore(Cred c) {
        ensureLoaded();
        if (!list.contains(c)) list.add(c);
        persist();
    }

    // ------------------------------------------------------------------ storage

    private void ensureLoaded() {
        if (loaded) return;
        loaded = true;
        if (!file.exists()) return;
        try (FileInputStream in = new FileInputStream(file)) {
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            byte[] buf = new byte[8192];
            int n;
            while ((n = in.read(buf)) > 0) out.write(buf, 0, n);
            JSONArray arr = new JSONArray(new String(decrypt(out.toByteArray()), StandardCharsets.UTF_8));
            for (int i = 0; i < arr.length(); i++) {
                JSONObject o = arr.getJSONObject(i);
                Cred c = new Cred();
                c.id = o.getString("id");
                c.host = o.getString("host");
                c.user = o.optString("user");
                c.pass = o.getString("pass");
                c.created = o.optLong("created");
                c.used = o.optLong("used");
                list.add(c);
            }
        } catch (Throwable e) {
            // Key lost (e.g. data restored on another device) or file damaged
            broken = true;
            list.clear();
        }
    }

    private void persist() {
        try {
            if (broken) {
                // keep the unreadable file aside instead of destroying it
                //noinspection ResultOfMethodCallIgnored
                file.renameTo(new File(file.getPath() + ".unreadable"));
                broken = false;
            }
            JSONArray arr = new JSONArray();
            for (Cred c : list) {
                JSONObject o = new JSONObject();
                o.put("id", c.id);
                o.put("host", c.host);
                o.put("user", c.user);
                o.put("pass", c.pass);
                o.put("created", c.created);
                o.put("used", c.used);
                arr.put(o);
            }
            byte[] data = encrypt(arr.toString().getBytes(StandardCharsets.UTF_8));
            File tmp = new File(file.getPath() + ".tmp");
            try (FileOutputStream os = new FileOutputStream(tmp)) {
                os.write(data);
                os.getFD().sync();
            }
            if (!tmp.renameTo(file)) throw new IllegalStateException("rename failed");
        } catch (Throwable ignored) {
        }
    }

    private static SecretKey key() throws Exception {
        KeyStore ks = KeyStore.getInstance("AndroidKeyStore");
        ks.load(null);
        if (!ks.containsAlias(KEY_ALIAS)) {
            KeyGenerator kg = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore");
            kg.init(new KeyGenParameterSpec.Builder(KEY_ALIAS,
                    KeyProperties.PURPOSE_ENCRYPT | KeyProperties.PURPOSE_DECRYPT)
                    .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                    .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                    .setKeySize(256)
                    .build());
            kg.generateKey();
        }
        return (SecretKey) ks.getKey(KEY_ALIAS, null);
    }

    /** Format: [1 byte version][1 byte iv length][iv][ciphertext + GCM tag] */
    private static byte[] encrypt(byte[] plain) throws Exception {
        Cipher c = Cipher.getInstance("AES/GCM/NoPadding");
        c.init(Cipher.ENCRYPT_MODE, key());
        byte[] iv = c.getIV();
        byte[] ct = c.doFinal(plain);
        ByteBuffer b = ByteBuffer.allocate(2 + iv.length + ct.length);
        b.put(FORMAT).put((byte) iv.length).put(iv).put(ct);
        return b.array();
    }

    private static byte[] decrypt(byte[] data) throws Exception {
        ByteBuffer b = ByteBuffer.wrap(data);
        if (b.get() != FORMAT) throw new IllegalStateException("format");
        byte[] iv = new byte[b.get()];
        b.get(iv);
        byte[] ct = new byte[b.remaining()];
        b.get(ct);
        Cipher c = Cipher.getInstance("AES/GCM/NoPadding");
        c.init(Cipher.DECRYPT_MODE, key(), new GCMParameterSpec(128, iv));
        return c.doFinal(ct);
    }
}
