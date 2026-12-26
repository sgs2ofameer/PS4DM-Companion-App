package io.github.sgs2ofameer.ps4companion;

import android.app.Activity;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.text.InputType;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.Toast;

import androidx.core.app.NotificationCompat;
import androidx.core.app.NotificationManagerCompat;
import androidx.core.content.ContextCompat;

import com.google.android.material.dialog.MaterialAlertDialogBuilder;

import java.util.ArrayList;
import java.util.List;

/**
 * Tells the user that something went wrong on the console: a window when the app is on screen,
 * a notification when it is not. Each comes with what can be done about it.
 */
final class Ps4Alerts {

    static final String CHANNEL_WATCH = "watch";
    private static final String CHANNEL_ERRORS = "errors";
    /** Windows on top of each other past this number only get in the way. */
    private static final int MAX_WINDOWS = 3;

    private Ps4Alerts() {
    }

    static void createChannels(Context c) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return;
        Context local = ContextCompat.getContextForLanguage(c);
        NotificationManager m = c.getSystemService(NotificationManager.class);
        NotificationChannel watch = new NotificationChannel(CHANNEL_WATCH,
                local.getString(R.string.channel_watch), NotificationManager.IMPORTANCE_LOW);
        watch.setShowBadge(false);
        m.createNotificationChannel(watch);
        m.createNotificationChannel(new NotificationChannel(CHANNEL_ERRORS,
                local.getString(R.string.channel_errors), NotificationManager.IMPORTANCE_HIGH));
    }

    /** Trouble that could be neither shown nor notified yet. Main thread only. */
    private static final List<Ps4Watcher.Event> waiting = new ArrayList<>();

    /** A screen of the app came to the front. */
    static void showWaiting(Activity a) {
        if (waiting.isEmpty()) return;
        List<Ps4Watcher.Event> events = new ArrayList<>(waiting);
        waiting.clear();
        new Handler(Looper.getMainLooper()).post(() -> show(a, events));
    }

    /** Call on the main thread. */
    static void show(Context c, List<Ps4Watcher.Event> events) {
        Activity front = App.front();
        int windows = 0;
        for (Ps4Watcher.Event e : events) {
            if (front != null && windows < MAX_WINDOWS) {
                window(front, e);
                windows++;
            } else if (front == null && NotificationManagerCompat.from(c).areNotificationsEnabled()) {
                notify(c, e.key, title(c, e), text(c, e));
            } else if (front == null) {
                // no permission (perhaps the question is on screen right now): tell on return
                waiting.add(e);
            }
        }
    }

    static String title(Context c, Ps4Watcher.Event e) {
        Context local = ContextCompat.getContextForLanguage(c);
        switch (e.kind) {
            case TORBOX_FAILED: return local.getString(R.string.dl_tb_failed);
            case TORBOX_CHOOSE: return local.getString(R.string.dl_tb_choose);
            case EXTRACT_FAILED: return local.getString(R.string.alert_extract);
            case NEED_PASSWORD: return local.getString(R.string.alert_password);
            case INSTALL_FAILED: return local.getString(R.string.alert_install);
            default: return local.getString(R.string.alert_download);
        }
    }

    /** What happened, without the file's name. */
    static String reason(Context c, Ps4Watcher.Event e) {
        Context local = ContextCompat.getContextForLanguage(c);
        switch (e.kind) {
            case TORBOX_CHOOSE:
                return local.getString(R.string.dl_tb_choose_hint);
            case NEED_PASSWORD:
                return local.getString(R.string.alert_password_text);
            case INSTALL_FAILED:
                return installReason(local, e.code);
            case DOWNLOAD_FAILED:
                if (e.passError != 0) {
                    return local.getString(e.passError == 2 ? R.string.dl_wrong_password : R.string.dl_need_password);
                }
                if (e.pageError) return local.getString(R.string.dl_page_error);
                break;
            default:
                break;
        }
        return ErrorText.of(c, e.error);
    }

    /** The PS4's own error numbers, read the way PS4DM's page reads them. */
    private static String installReason(Context local, long code) {
        if (code == 0x80990015L || code == 0x80990088L) return local.getString(R.string.install_already);
        if (code == 0x80f00612L) return local.getString(R.string.install_mismatch);
        if (code == 0xd1c0000eL) return local.getString(R.string.install_dlc_missing);
        return local.getString(R.string.install_failed, "0x" + Long.toHexString(code));
    }

    private static String text(Context c, Ps4Watcher.Event e) {
        String why = reason(c, e);
        return e.name.isEmpty() ? why : e.name + (why.isEmpty() ? "" : "\n" + why);
    }

    static void notify(Context c, String key, String title, String text) {
        createChannels(c);
        Intent open = new Intent(c, DownloadsActivity.class)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP);
        PendingIntent tap = PendingIntent.getActivity(c, 0, open,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
        Notification n = new NotificationCompat.Builder(c, CHANNEL_ERRORS)
                .setSmallIcon(R.drawable.ic_stat_ps4)
                .setContentTitle(title)
                .setContentText(text.replace('\n', ' '))
                .setStyle(new NotificationCompat.BigTextStyle().bigText(text))
                .setPriority(NotificationCompat.PRIORITY_HIGH)
                .setContentIntent(tap)
                .setAutoCancel(true)
                .build();
        try {
            NotificationManagerCompat.from(c).notify(key, 1, n);
        } catch (SecurityException ignored) {
            // the user did not allow notifications
        }
    }

    private static void window(Activity a, Ps4Watcher.Event e) {
        MaterialAlertDialogBuilder b = new MaterialAlertDialogBuilder(a)
                .setTitle(title(a, e))
                .setMessage(text(a, e))
                .setNegativeButton(R.string.close, null);
        boolean downloads = a instanceof DownloadsActivity;
        switch (e.kind) {
            case DOWNLOAD_FAILED:
                if (e.passError != 0) {
                    b.setPositiveButton(R.string.dl_password, (d, w) -> askPassword(a, password ->
                            act(a, e.key, client -> client.control(e.id, "retry", password))));
                } else if (Ps4Errors.isFolderProblem(e.error)) {
                    b.setPositiveButton(R.string.fix_folder, (d, w) -> Ps4Ui.resend(a, e.url, e.id))
                            .setNeutralButton(R.string.dl_retry, (d, w) ->
                                    act(a, e.key, client -> client.control(e.id, "retry", null)));
                } else {
                    b.setPositiveButton(R.string.dl_retry, (d, w) ->
                            act(a, e.key, client -> client.control(e.id, "retry", null)));
                    if (!downloads) b.setNeutralButton(R.string.dl_title, (d, w) -> openDownloads(a));
                }
                break;
            case NEED_PASSWORD:
                b.setPositiveButton(R.string.dl_password, (d, w) -> askPassword(a, password ->
                        act(a, e.key, client -> client.extract(e.path, password))));
                break;
            default:
                if (!downloads) b.setPositiveButton(R.string.dl_title, (d, w) -> openDownloads(a));
                break;
        }
        b.show();
    }

    private static void openDownloads(Activity a) {
        a.startActivity(new Intent(a, DownloadsActivity.class));
    }

    interface Password {
        void entered(String password);
    }

    static void askPassword(Activity a, Password then) {
        EditText input = new EditText(a);
        input.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD);
        input.setHint(R.string.dl_password);
        FrameLayout box = new FrameLayout(a);
        int pad = (int) (24 * a.getResources().getDisplayMetrics().density);
        box.setPadding(pad, pad / 3, pad, 0);
        box.addView(input);
        new MaterialAlertDialogBuilder(a)
                .setTitle(R.string.dl_password)
                .setView(box)
                .setNegativeButton(R.string.cancel, null)
                .setPositiveButton(R.string.dl_retry, (d, w) -> {
                    String password = input.getText().toString();
                    if (!password.isEmpty()) then.entered(password);
                })
                .show();
    }

    /** A fix chosen in a window: do it, then keep following the console. */
    private static void act(Activity a, String key, Ps4Ui.Command command) {
        Context app = a.getApplicationContext();
        Ps4Ui.run(a, command, error -> {
            if (error != null) {
                Toast.makeText(app, Ps4Ui.describe(app, error), Toast.LENGTH_LONG).show();
                return;
            }
            Ps4WatchService.WATCHER.forget(key);
            Ps4WatchService.start(app);
        });
    }
}
