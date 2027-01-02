package io.github.sgs2ofameer.ps4companion;

import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageInfo;
import android.net.Uri;
import android.os.Build;
import android.provider.Settings;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.TextView;

import androidx.appcompat.app.AlertDialog;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.content.FileProvider;

import com.google.android.material.dialog.MaterialAlertDialogBuilder;
import com.google.android.material.progressindicator.LinearProgressIndicator;
import com.google.android.material.snackbar.Snackbar;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Checks GitHub Releases for a newer version, downloads the APK and opens the installer.
 * Reads the public releases repository, so no login is needed even though the code repo is private.
 */
class UpdateManager {

    // Public repository that only holds releases (the source code stays private)
    private static final String REPO = "sgs2ofameer/PS4DM-Companion-App";
    private static final String API = "https://api.github.com/repos/" + REPO + "/releases/latest";
    private static final long AUTO_CHECK_INTERVAL = 6L * 60 * 60 * 1000; // 6 hours

    private final AppCompatActivity act;
    private final View snackRoot;
    private final SharedPreferences prefs;
    private final ExecutorService io = Executors.newSingleThreadExecutor();

    private boolean busy = false;
    private File pendingApk;          // waiting for "install unknown apps" permission
    private AlertDialog progressDialog;

    static class Release {
        String version, notes, apkUrl, shaUrl;
        long apkSize = -1;
    }

    UpdateManager(AppCompatActivity act, View snackRoot) {
        this.act = act;
        this.snackRoot = snackRoot;
        this.prefs = act.getSharedPreferences("updates", AppCompatActivity.MODE_PRIVATE);
    }

    String currentVersion() {
        try {
            PackageInfo pi = act.getPackageManager().getPackageInfo(act.getPackageName(), 0);
            return pi.versionName == null ? "0" : pi.versionName;
        } catch (Exception e) {
            return "0";
        }
    }

    /** Silent check on app start, at most once every few hours. */
    void autoCheck() {
        long last = prefs.getLong("last_check", 0);
        if (System.currentTimeMillis() - last < AUTO_CHECK_INTERVAL) return;
        check(false);
    }

    /** manual = user tapped "Check for updates": show results and errors. */
    void check(boolean manual) {
        if (act.getPackageName().endsWith(".beta")) {   // a test build, installed beside the app
            if (manual) snack(act.getString(R.string.beta_no_updates));
            return;
        }
        if (busy) return;
        busy = true;
        if (manual) snack(act.getString(R.string.checking_updates));
        io.execute(() -> {
            Release r = null;
            try {
                r = fetchLatest();
            } catch (Exception ignored) {
            }
            final Release rel = r;
            act.runOnUiThread(() -> {
                busy = false;
                if (act.isFinishing() || act.isDestroyed()) return;
                if (rel == null) {
                    if (manual) snack(act.getString(R.string.update_check_failed));
                    return;
                }
                if (rel.version.isEmpty()) {
                    if (manual) snack(act.getString(R.string.update_not_found));
                    return;
                }
                prefs.edit().putLong("last_check", System.currentTimeMillis()).apply();
                if (rel.apkUrl != null && compareVersions(rel.version, currentVersion()) > 0) {
                    showUpdateDialog(rel);
                } else if (manual) {
                    snack(act.getString(R.string.up_to_date, currentVersion()));
                }
            });
        });
    }

    private Release fetchLatest() throws Exception {
        HttpURLConnection c = (HttpURLConnection) new URL(API).openConnection();
        c.setConnectTimeout(15000);
        c.setReadTimeout(15000);
        c.setRequestProperty("Accept", "application/vnd.github+json");
        c.setRequestProperty("User-Agent", "PS4DMCompanion-Android");
        try {
            int code = c.getResponseCode();
            if (code == 404) {                       // private repository or no releases yet
                Release none = new Release();
                none.version = "";
                return none;
            }
            if (code != 200) return null;
            JSONObject o = new JSONObject(readAll(c.getInputStream()));
            Release r = new Release();
            r.version = o.optString("tag_name", "").replaceFirst("^[vV]", "");
            r.notes = cleanNotes(o.optString("body", ""));
            JSONArray assets = o.optJSONArray("assets");
            if (assets != null) {
                for (int i = 0; i < assets.length(); i++) {
                    JSONObject a = assets.getJSONObject(i);
                    String name = a.optString("name").toLowerCase(Locale.ROOT);
                    if (name.endsWith(".apk") && r.apkUrl == null) {
                        r.apkUrl = a.optString("browser_download_url", null);
                        r.apkSize = a.optLong("size", -1);
                    } else if (name.endsWith(".apk.sha256")) {
                        r.shaUrl = a.optString("browser_download_url", null);
                    }
                }
            }
            return r.version.isEmpty() ? null : r;
        } finally {
            c.disconnect();
        }
    }

    private void showUpdateDialog(Release r) {
        String msg = act.getString(R.string.update_message, r.version, currentVersion());
        if (!r.notes.isEmpty()) msg += "\n\n" + r.notes;
        new MaterialAlertDialogBuilder(act)
                .setIcon(R.drawable.ic_download)
                .setTitle(R.string.update_available)
                .setMessage(msg)
                .setNegativeButton(R.string.later, null)
                .setPositiveButton(R.string.update_now, (d, w) -> download(r))
                .show();
    }

    // ------------------------------------------------------------------ Download

    private void download(Release r) {
        LinearLayout box = new LinearLayout(act);
        box.setOrientation(LinearLayout.VERTICAL);
        int pad = (int) (24 * act.getResources().getDisplayMetrics().density);
        box.setPadding(pad, pad / 2, pad, 0);
        LinearProgressIndicator bar = new LinearProgressIndicator(act);
        bar.setMax(100);
        bar.setIndeterminate(r.apkSize <= 0);
        TextView pct = new TextView(act);
        pct.setPadding(0, pad / 3, 0, 0);
        box.addView(bar);
        box.addView(pct);

        progressDialog = new MaterialAlertDialogBuilder(act)
                .setTitle(R.string.downloading_update)
                .setView(box)
                .setCancelable(false)
                .show();

        io.execute(() -> {
            File out = null;
            try {
                File dir = new File(act.getCacheDir(), "updates");
                if (!dir.exists()) dir.mkdirs();
                File[] old = dir.listFiles();
                if (old != null) for (File f : old) f.delete();
                out = new File(dir, "PS4DMCompanion-v" + r.version + ".apk");

                HttpURLConnection c = (HttpURLConnection) new URL(r.apkUrl).openConnection();
                c.setInstanceFollowRedirects(true);
                c.setConnectTimeout(20000);
                c.setReadTimeout(30000);
                c.setRequestProperty("User-Agent", "PS4DMCompanion-Android");
                if (c.getResponseCode() != 200) throw new Exception("HTTP " + c.getResponseCode());
                long total = c.getContentLengthLong() > 0 ? c.getContentLengthLong() : r.apkSize;
                long done = 0;
                int lastPct = -1;
                try (InputStream in = c.getInputStream(); OutputStream os = new FileOutputStream(out)) {
                    byte[] buf = new byte[16384];
                    int n;
                    while ((n = in.read(buf)) > 0) {
                        os.write(buf, 0, n);
                        done += n;
                        if (total > 0) {
                            int p = (int) (done * 100 / total);
                            if (p != lastPct) {
                                lastPct = p;
                                final int fp = p;
                                act.runOnUiThread(() -> {
                                    bar.setIndeterminate(false);
                                    bar.setProgressCompat(fp, true);
                                    pct.setText(String.format(Locale.getDefault(), "%d%%", fp));
                                });
                            }
                        }
                    }
                } finally {
                    c.disconnect();
                }
                if (done == 0 || (total > 0 && done != total)) throw new Exception("incomplete");
                // Verify the file against the checksum published with the release
                // no checksum, no install
                if (r.shaUrl == null) throw new Exception("no checksum");
                String expected = fetchText(r.shaUrl).trim().split("\\s+")[0].toLowerCase(Locale.ROOT);
                if (!expected.equals(sha256(out))) throw new Exception("checksum mismatch");
                final File apk = out;
                act.runOnUiThread(() -> {
                    dismissProgress();
                    install(apk);
                });
            } catch (Exception e) {
                if (out != null) out.delete();
                act.runOnUiThread(() -> {
                    dismissProgress();
                    snack(act.getString(R.string.update_download_failed));
                });
            }
        });
    }

    private void dismissProgress() {
        if (progressDialog != null && progressDialog.isShowing()) progressDialog.dismiss();
        progressDialog = null;
    }

    // ------------------------------------------------------------------ Install

    private void install(File apk) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O
                && !act.getPackageManager().canRequestPackageInstalls()) {
            pendingApk = apk;
            new MaterialAlertDialogBuilder(act)
                    .setTitle(R.string.allow_install_title)
                    .setMessage(R.string.allow_install_message)
                    .setNegativeButton(R.string.cancel, (d, w) -> pendingApk = null)
                    .setPositiveButton(R.string.allow, (d, w) -> {
                        try {
                            act.startActivity(new Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                                    Uri.parse("package:" + act.getPackageName())));
                        } catch (Exception e) {
                            pendingApk = null;
                        }
                    })
                    .show();
            return;
        }
        try {
            Uri uri = FileProvider.getUriForFile(act, act.getPackageName() + ".fileprovider", apk);
            Intent i = new Intent(Intent.ACTION_VIEW);
            i.setDataAndType(uri, "application/vnd.android.package-archive");
            i.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_ACTIVITY_NEW_TASK);
            act.startActivity(i);
        } catch (Exception e) {
            snack(act.getString(R.string.update_download_failed));
        }
    }

    /** Call from Activity.onResume: continue the install after the user granted permission. */
    void onResume() {
        if (pendingApk == null) return;
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O
                && act.getPackageManager().canRequestPackageInstalls()) {
            File apk = pendingApk;
            pendingApk = null;
            if (apk.exists()) install(apk);
        }
    }

    void shutdown() {
        dismissProgress();
        io.shutdownNow();
    }

    // ------------------------------------------------------------------ Helpers

    /** Compares dotted versions numerically: 1.2.10 > 1.2.9 */
    static int compareVersions(String a, String b) {
        String[] x = a.split("[^0-9]+"), y = b.split("[^0-9]+");
        int n = Math.max(x.length, y.length);
        for (int i = 0; i < n; i++) {
            long p = i < x.length ? parse(x[i]) : 0;
            long q = i < y.length ? parse(y[i]) : 0;
            if (p != q) return p > q ? 1 : -1;
        }
        return 0;
    }

    private static long parse(String s) {
        try {
            return s.isEmpty() ? 0 : Long.parseLong(s);
        } catch (Exception e) {
            return 0;
        }
    }

    /** Turns GitHub's markdown release notes into short plain text. */
    private static String cleanNotes(String md) {
        StringBuilder sb = new StringBuilder();
        for (String line : md.split("\r?\n")) {
            String t = line.trim();
            if (t.isEmpty() || t.contains("Full Changelog") || t.startsWith("<!--")
                    || t.startsWith("Co-Authored-By") || t.startsWith("Claude-Session")) continue;
            t = t.replaceAll("^#+\\s*", "")
                    .replaceAll("\\*\\*|__|`", "")
                    .replaceAll("\\[([^]]*)]\\([^)]*\\)", "$1")
                    .replaceAll("https?://\\S+", "")
                    .replaceAll("^[*-]\\s+", "• ")
                    .trim();
            if (t.isEmpty()) continue;
            if (sb.length() > 0) sb.append('\n');
            sb.append(t);
        }
        String s = sb.toString();
        return s.length() > 600 ? s.substring(0, 600) + "…" : s;
    }

    private static String fetchText(String url) throws Exception {
        HttpURLConnection c = (HttpURLConnection) new URL(url).openConnection();
        c.setInstanceFollowRedirects(true);
        c.setConnectTimeout(15000);
        c.setReadTimeout(15000);
        c.setRequestProperty("User-Agent", "PS4DMCompanion-Android");
        try {
            if (c.getResponseCode() != 200) throw new Exception("HTTP " + c.getResponseCode());
            return readAll(c.getInputStream());
        } finally {
            c.disconnect();
        }
    }

    private static String sha256(File f) throws Exception {
        java.security.MessageDigest md = java.security.MessageDigest.getInstance("SHA-256");
        try (InputStream in = new java.io.FileInputStream(f)) {
            byte[] buf = new byte[65536];
            int n;
            while ((n = in.read(buf)) > 0) md.update(buf, 0, n);
        }
        StringBuilder sb = new StringBuilder();
        for (byte b : md.digest()) sb.append(String.format(Locale.ROOT, "%02x", b));
        return sb.toString();
    }

    private static String readAll(InputStream in) throws Exception {
        try (InputStream is = in) {
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            byte[] buf = new byte[8192];
            int n;
            while ((n = is.read(buf)) > 0) out.write(buf, 0, n);
            return new String(out.toByteArray(), StandardCharsets.UTF_8);
        }
    }

    private void snack(String msg) {
        if (snackRoot != null) Snackbar.make(snackRoot, msg, Snackbar.LENGTH_LONG).show();
    }
}
