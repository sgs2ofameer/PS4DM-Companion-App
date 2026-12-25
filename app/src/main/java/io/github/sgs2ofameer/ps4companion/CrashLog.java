package io.github.sgs2ofameer.ps4companion;

import android.content.Context;
import android.content.pm.PackageInfo;
import android.os.Build;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.PrintWriter;
import java.io.StringWriter;
import java.nio.charset.StandardCharsets;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;

/** Saves crash reports to a local file so they can be viewed and shared later. */
final class CrashLog {

    private static final int MAX_SIZE = 64 * 1024;

    private CrashLog() {
    }

    static File file(Context c) {
        return new File(c.getFilesDir(), "crash-log.txt");
    }

    static void install(Context app) {
        final Thread.UncaughtExceptionHandler previous = Thread.getDefaultUncaughtExceptionHandler();
        Thread.setDefaultUncaughtExceptionHandler((thread, e) -> {
            try {
                write(app, thread, e);
            } catch (Throwable ignored) {
            }
            if (previous != null) previous.uncaughtException(thread, e);
        });
    }

    private static void write(Context c, Thread thread, Throwable e) throws Exception {
        StringWriter sw = new StringWriter();
        PrintWriter pw = new PrintWriter(sw);
        pw.println("==== " + new SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.ROOT).format(new Date()));
        pw.println("App: " + version(c) + "   Android " + Build.VERSION.RELEASE + " (SDK " + Build.VERSION.SDK_INT + ")");
        pw.println("Device: " + Build.MANUFACTURER + " " + Build.MODEL + "   Thread: " + thread.getName());
        e.printStackTrace(pw);
        pw.println();
        pw.flush();

        String old = read(c);
        String all = sw + old;
        if (all.length() > MAX_SIZE) all = all.substring(0, MAX_SIZE);
        try (FileOutputStream os = new FileOutputStream(file(c))) {
            os.write(all.getBytes(StandardCharsets.UTF_8));
        }
    }

    static String read(Context c) {
        File f = file(c);
        if (!f.exists()) return "";
        try (FileInputStream in = new FileInputStream(f)) {
            byte[] b = new byte[(int) Math.min(f.length(), MAX_SIZE * 2L)];
            int n = in.read(b);
            return n <= 0 ? "" : new String(b, 0, n, StandardCharsets.UTF_8);
        } catch (Exception e) {
            return "";
        }
    }

    static long lastModified(Context c) {
        File f = file(c);
        return f.exists() ? f.lastModified() : 0;
    }

    static void clear(Context c) {
        //noinspection ResultOfMethodCallIgnored
        file(c).delete();
    }

    static String version(Context c) {
        try {
            PackageInfo pi = c.getPackageManager().getPackageInfo(c.getPackageName(), 0);
            return pi.versionName;
        } catch (Exception e) {
            return "?";
        }
    }
}
