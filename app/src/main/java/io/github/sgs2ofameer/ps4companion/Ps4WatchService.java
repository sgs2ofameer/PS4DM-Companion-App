package io.github.sgs2ofameer.ps4companion;

import android.app.Notification;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ServiceInfo;
import android.net.wifi.WifiManager;
import android.os.Build;
import android.os.Handler;
import android.os.HandlerThread;
import android.os.IBinder;
import android.os.Looper;
import android.os.PowerManager;
import android.os.SystemClock;

import androidx.core.app.NotificationCompat;
import androidx.core.app.NotificationManagerCompat;
import androidx.core.app.ServiceCompat;
import androidx.core.content.ContextCompat;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.util.List;

/**
 * Follows the console's work after a link is sent, also with the app out of sight, and reports what
 * fails. Ends by itself once the console has nothing left to do.
 */
public class Ps4WatchService extends Service {

    static final Ps4Watcher WATCHER = new Ps4Watcher();

    private static final String STOP = "stop";
    private static final int ID = 2;
    private static final long FIRST = 3000, EVERY = 4000;
    /** Time without work before leaving: extraction starts a moment after a download ends. */
    private static final long IDLE = 60_000;
    private static final long UNREACHABLE = 15 * 60_000;
    private static final long LONGEST = 12 * 60 * 60_000;

    private final Handler ui = new Handler(Looper.getMainLooper());
    private final Runnable poll = this::poll;
    private HandlerThread thread;
    private Handler work;
    private PowerManager.WakeLock wake;
    private WifiManager.WifiLock wifi;
    private long started, lastBusy, lastAnswer;
    private String shown = "";

    /** Call while the app is on screen: newer Android refuses a start from the background. */
    static void start(Context c) {
        try {
            ContextCompat.startForegroundService(c, new Intent(c, Ps4WatchService.class));
        } catch (RuntimeException ignored) {
            // not allowed now; the downloads screen starts it again
        }
    }

    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        if (intent != null && STOP.equals(intent.getAction())) {
            stopSelf();
            return START_NOT_STICKY;
        }
        lastBusy = lastAnswer = SystemClock.elapsedRealtime();
        if (thread != null) return START_NOT_STICKY;
        started = lastBusy;
        Ps4Alerts.createChannels(this);
        try {
            ServiceCompat.startForeground(this, ID, ongoing(""), Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q
                    ? ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE : 0);
        } catch (RuntimeException e) {
            stopSelf();
            return START_NOT_STICKY;
        }
        // the phone must not sleep or drop Wi-Fi between two readings
        wake = getSystemService(PowerManager.class).newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "ps4companion:watch");
        wake.acquire(LONGEST);
        WifiManager manager = (WifiManager) getApplicationContext().getSystemService(WIFI_SERVICE);
        if (manager != null) {
            wifi = manager.createWifiLock(WifiManager.WIFI_MODE_FULL_HIGH_PERF, "ps4companion:watch");
            wifi.acquire();
        }
        thread = new HandlerThread("ps4-watch");
        thread.start();
        work = new Handler(thread.getLooper());
        work.postDelayed(poll, FIRST);
        return START_NOT_STICKY;
    }

    @Override
    public void onDestroy() {
        if (thread != null) {
            work.removeCallbacks(poll);
            thread.quit();
            thread = null;
        }
        if (wake != null && wake.isHeld()) wake.release();
        if (wifi != null && wifi.isHeld()) wifi.release();
        WATCHER.reset();
        super.onDestroy();
    }

    private void poll() {
        if (!Ps4Ui.isConfigured(this)) {
            stopSelf();
            return;
        }
        Ps4Client client = Ps4Ui.client(this);
        long now = SystemClock.elapsedRealtime();
        try {
            ErrorText.refresh(this, client);
            JSONObject state = new JSONObject(client.state());
            JSONArray extractions = null;
            try {
                extractions = new JSONObject(client.extractions()).optJSONArray("extractions");
            } catch (Ps4Client.Ps4Exception | JSONException ignored) {
                // an older PS4DM, or a passing fault: downloads are still followed
            }
            lastAnswer = now;
            List<Ps4Watcher.Event> news = WATCHER.read(state, extractions);
            if (!news.isEmpty()) ui.post(() -> Ps4Alerts.show(this, news));
            if (Ps4Watcher.isBusy(state)) lastBusy = now;
            progress(state);
        } catch (Ps4Client.Ps4Exception e) {
            if (e.problem == Ps4Client.Problem.WRONG_CODE) {
                // never ask again with a wrong code: PS4DM changes its code after a few tries
                giveUp(getString(R.string.ps4_err_code));
                return;
            }
        } catch (JSONException ignored) {
            // half an answer: the next one will do
        }
        if (now - lastAnswer > UNREACHABLE) {
            giveUp(getString(R.string.watch_lost));
        } else if (now - lastBusy > IDLE || now - started > LONGEST) {
            stopSelf();
        } else {
            work.postDelayed(poll, EVERY);
        }
    }

    private void giveUp(String why) {
        Context local = ContextCompat.getContextForLanguage(this);
        Ps4Alerts.notify(this, "watch", local.getString(R.string.watch_stopped), why);
        stopSelf();
    }

    /** "2 downloads · 45%" in the notification. */
    private void progress(JSONObject state) {
        JSONArray downloads = state.optJSONArray("downloads");
        int count = 0;
        long done = 0, size = 0;
        for (int i = 0; downloads != null && i < downloads.length(); i++) {
            JSONObject d = downloads.optJSONObject(i);
            if (d == null || !d.optString("state").equals("running") && !d.optString("state").equals("queued")) continue;
            count++;
            done += d.optLong("done");
            size += d.optLong("size");
        }
        Context local = ContextCompat.getContextForLanguage(this);
        String text = count == 0 ? "" : local.getString(R.string.watch_count, count)
                + (size > 0 ? "  •  " + Math.min(100, done * 100 / size) + "%" : "");
        if (text.equals(shown)) return;
        shown = text;
        try {
            NotificationManagerCompat.from(this).notify(ID, ongoing(text));
        } catch (SecurityException ignored) {
            // notifications are not allowed; following goes on
        }
    }

    private Notification ongoing(String text) {
        Context local = ContextCompat.getContextForLanguage(this);
        PendingIntent tap = PendingIntent.getActivity(this, 0,
                new Intent(this, DownloadsActivity.class).addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP),
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
        PendingIntent stop = PendingIntent.getService(this, 1,
                new Intent(this, Ps4WatchService.class).setAction(STOP), PendingIntent.FLAG_IMMUTABLE);
        return new NotificationCompat.Builder(this, Ps4Alerts.CHANNEL_WATCH)
                .setSmallIcon(R.drawable.ic_stat_ps4)
                .setContentTitle(local.getString(R.string.watch_title))
                .setContentText(text)
                .setOngoing(true)
                .setOnlyAlertOnce(true)
                .setContentIntent(tap)
                .addAction(0, local.getString(R.string.watch_stop), stop)
                .build();
    }
}
