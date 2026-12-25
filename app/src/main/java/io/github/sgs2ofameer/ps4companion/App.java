package io.github.sgs2ofameer.ps4companion;

import android.app.Application;
import android.content.Intent;

import androidx.core.content.pm.ShortcutInfoCompat;
import androidx.core.content.pm.ShortcutManagerCompat;
import androidx.core.graphics.drawable.IconCompat;

import java.util.Collections;

public class App extends Application {

    static final String SHARE_CATEGORY = "io.github.sgs2ofameer.ps4companion.category.SHARE_LINK";

    @Override
    public void onCreate() {
        super.onCreate();
        CrashLog.install(this);
        new AppSettings(this).applyTheme();
        publishShareShortcut();
    }

    /** "Grab links" in the top (direct share) row of the share sheet. */
    private void publishShareShortcut() {
        try {
            ShortcutInfoCompat info = new ShortcutInfoCompat.Builder(this, "grab_links")
                    .setShortLabel(getString(R.string.share_grab))
                    .setIcon(IconCompat.createWithResource(this, R.drawable.ic_shortcut_grab))
                    .setIntent(new Intent(Intent.ACTION_VIEW).setClass(this, MainActivity.class))
                    .setCategories(Collections.singleton(SHARE_CATEGORY))
                    .setLongLived(true)
                    .setRank(0)
                    .build();
            ShortcutManagerCompat.pushDynamicShortcut(this, info);
        } catch (Throwable ignored) {
        }
    }
}
