package io.github.sgs2ofameer.ps4companion;

import android.app.Activity;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageInfo;
import android.widget.Toast;

import com.google.android.material.dialog.MaterialAlertDialogBuilder;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;

/** "What's new" and crash report dialogs. */
final class Dialogs {

    private Dialogs() {
    }

    /** "ar", "pt" or "en": the list of news to show. */
    private static String newsLanguage(Context c) {
        String language = c.getResources().getConfiguration().getLocales().get(0).getLanguage();
        return "ar".equals(language) || "pt".equals(language) ? language : "en";
    }

    private static JSONObject whatsNewJson(Context c) {
        try (InputStream is = c.getAssets().open("whats_new.json")) {
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            byte[] buf = new byte[4096];
            int n;
            while ((n = is.read(buf)) > 0) out.write(buf, 0, n);
            return new JSONObject(new String(out.toByteArray(), StandardCharsets.UTF_8));
        } catch (Exception e) {
            return null;
        }
    }

    static void showWhatsNew(Activity a) {
        JSONObject o = whatsNewJson(a);
        if (o == null) return;
        JSONArray items = o.optJSONArray(newsLanguage(a));
        if (items == null) return;
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < items.length(); i++) {
            if (sb.length() > 0) sb.append("\n\n");
            sb.append("• ").append(items.optString(i));
        }
        new MaterialAlertDialogBuilder(a)
                .setIcon(R.drawable.ic_star)
                .setTitle(a.getString(R.string.whats_new_title, o.optString("version")))
                .setMessage(sb.toString())
                .setPositiveButton(R.string.ok, null)
                .show();
    }

    /** Shows "What's new" once after updating to a version listed in whats_new.json. */
    static void maybeShowWhatsNew(Activity a, AppSettings s) {
        JSONObject o = whatsNewJson(a);
        if (o == null) return;
        String v = o.optString("version");
        if (v.isEmpty() || v.equals(s.lastWhatsNew())) return;
        String current = CrashLog.version(a);
        if (current == null || !(current.equals(v) || current.startsWith(v + "."))) return;
        s.setLastWhatsNew(v);
        try {
            PackageInfo pi = a.getPackageManager().getPackageInfo(a.getPackageName(), 0);
            if (pi.firstInstallTime == pi.lastUpdateTime) return; // fresh install: nothing "new"
        } catch (Exception ignored) {
        }
        showWhatsNew(a);
    }

    static void showCrashReport(Activity a, boolean prompt) {
        String report = CrashLog.read(a);
        if (report.isEmpty()) {
            Toast.makeText(a, R.string.crash_none, Toast.LENGTH_SHORT).show();
            return;
        }
        String shown = report.length() > 4000 ? report.substring(0, 4000) + "…" : report;
        new MaterialAlertDialogBuilder(a)
                .setTitle(R.string.crash_title)
                .setMessage(prompt ? a.getString(R.string.crash_prompt) + "\n\n" + shown : shown)
                .setNegativeButton(R.string.close, null)
                .setNeutralButton(R.string.share, (d, w) -> {
                    Intent i = new Intent(Intent.ACTION_SEND).setType("text/plain")
                            .putExtra(Intent.EXTRA_SUBJECT, "PS4DM Companion crash report")
                            .putExtra(Intent.EXTRA_TEXT, report);
                    a.startActivity(Intent.createChooser(i, a.getString(R.string.share)));
                })
                .setPositiveButton(R.string.copy_report, (d, w) -> {
                    ClipboardManager cm = (ClipboardManager) a.getSystemService(Context.CLIPBOARD_SERVICE);
                    if (cm != null) cm.setPrimaryClip(ClipData.newPlainText("crash", report));
                    Toast.makeText(a, R.string.report_copied, Toast.LENGTH_SHORT).show();
                })
                .show();
    }

    /** After a crash, offer the report once on the next start. */
    static void maybeShowCrash(Activity a, AppSettings s) {
        long t = CrashLog.lastModified(a);
        if (t == 0 || t <= s.crashSeen()) return;
        s.setCrashSeen(t);
        showCrashReport(a, true);
    }
}
