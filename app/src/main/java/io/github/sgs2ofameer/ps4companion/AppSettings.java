package io.github.sgs2ofameer.ps4companion;

import android.content.Context;
import android.content.SharedPreferences;

import androidx.appcompat.app.AppCompatDelegate;

/** Typed access to user settings. */
final class AppSettings {

    private final SharedPreferences p;

    AppSettings(Context c) {
        p = c.getApplicationContext().getSharedPreferences("settings", Context.MODE_PRIVATE);
    }

    String searchEngine() { return p.getString("search_engine", "google"); }
    void setSearchEngine(String v) { p.edit().putString("search_engine", v).apply(); }

    /** "system", "light" or "dark" */
    String theme() { return p.getString("theme", "system"); }
    void setTheme(String v) {
        p.edit().putString("theme", v).apply();
        applyTheme();
    }

    void applyTheme() {
        String t = theme();
        AppCompatDelegate.setDefaultNightMode("light".equals(t) ? AppCompatDelegate.MODE_NIGHT_NO
                : "dark".equals(t) ? AppCompatDelegate.MODE_NIGHT_YES
                : AppCompatDelegate.MODE_NIGHT_FOLLOW_SYSTEM);
    }

    boolean autoSend() { return p.getBoolean("auto_send", false); }
    void setAutoSend(boolean v) { p.edit().putBoolean("auto_send", v).apply(); }

    boolean confirmedOnly() { return p.getBoolean("confirmed_only", false); }
    void setConfirmedOnly(boolean v) { p.edit().putBoolean("confirmed_only", v).apply(); }

    boolean clipboardDetect() { return p.getBoolean("clipboard_detect", true); }
    void setClipboardDetect(boolean v) { p.edit().putBoolean("clipboard_detect", v).apply(); }

    boolean saveHistory() { return p.getBoolean("save_history", true); }
    void setSaveHistory(boolean v) { p.edit().putBoolean("save_history", v).apply(); }

    String lastClipOffered() { return p.getString("last_clip", ""); }
    void setLastClipOffered(String v) { p.edit().putString("last_clip", v).apply(); }

    String lastWhatsNew() { return p.getString("whats_new_seen", null); }
    void setLastWhatsNew(String v) { p.edit().putString("whats_new_seen", v).apply(); }

    long crashSeen() { return p.getLong("crash_seen", 0); }
    void setCrashSeen(long v) { p.edit().putLong("crash_seen", v).apply(); }
}
