package io.github.sgs2ofameer.ps4companion;

import android.app.Activity;
import android.app.Application;
import android.content.Intent;
import android.os.Bundle;

import androidx.core.content.pm.ShortcutInfoCompat;
import androidx.core.content.pm.ShortcutManagerCompat;
import androidx.core.graphics.drawable.IconCompat;

import java.util.Collections;

public class App extends Application {

    static final String SHARE_CATEGORY = "io.github.sgs2ofameer.ps4companion.category.SHARE_LINK";

    private static Activity front;

    /** The screen the user is looking at, or null when the app is out of sight. */
    static Activity front() {
        return front == null || front.isFinishing() || front.isDestroyed() ? null : front;
    }

    @Override
    public void onCreate() {
        super.onCreate();
        registerActivityLifecycleCallbacks(new ActivityLifecycleCallbacks() {
            @Override
            public void onActivityResumed(Activity a) {
                front = a;
                Ps4Alerts.showWaiting(a);
            }

            @Override
            public void onActivityPaused(Activity a) {
                if (front == a) front = null;
            }

            @Override
            public void onActivityCreated(Activity a, Bundle saved) {
            }

            @Override
            public void onActivityStarted(Activity a) {
            }

            @Override
            public void onActivityStopped(Activity a) {
            }

            @Override
            public void onActivitySaveInstanceState(Activity a, Bundle out) {
            }

            @Override
            public void onActivityDestroyed(Activity a) {
            }
        });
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
