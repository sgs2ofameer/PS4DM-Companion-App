package io.github.sgs2ofameer.ps4companion;

import android.Manifest;
import android.content.ActivityNotFoundException;
import android.content.ClipData;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.ActivityInfo;
import android.content.pm.PackageManager;
import android.graphics.Color;
import android.net.Uri;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowManager;
import android.webkit.GeolocationPermissions;
import android.webkit.PermissionRequest;
import android.webkit.ValueCallback;
import android.webkit.WebChromeClient;
import android.widget.FrameLayout;

import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.appcompat.app.AlertDialog;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.content.ContextCompat;
import androidx.core.view.WindowCompat;
import androidx.core.view.WindowInsetsCompat;
import androidx.core.view.WindowInsetsControllerCompat;

import com.google.android.material.dialog.MaterialAlertDialogBuilder;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;

/** Full-screen video, file upload and site permissions (camera, microphone, location) for WebViews. */
final class WebExtras {

    private final AppCompatActivity act;
    private final SharedPreferences prefs;

    // ---- full screen
    private FrameLayout fullHost;
    private View customView;
    private WebChromeClient.CustomViewCallback customCallback;
    private int savedOrientation;

    // ---- file upload
    private ValueCallback<Uri[]> fileCallback;
    private final ActivityResultLauncher<Intent> fileLauncher;

    // ---- runtime permissions
    private Runnable afterPermissions;
    private final ActivityResultLauncher<String[]> permLauncher;
    private AlertDialog permDialog;

    WebExtras(AppCompatActivity act) {
        this.act = act;
        prefs = act.getSharedPreferences("site_permissions", AppCompatActivity.MODE_PRIVATE);
        fileLauncher = act.registerForActivityResult(new ActivityResultContracts.StartActivityForResult(), r -> {
            ValueCallback<Uri[]> cb = fileCallback;
            fileCallback = null;
            if (cb == null) return;
            Uri[] result = null;
            Intent data = r.getData();
            if (r.getResultCode() == AppCompatActivity.RESULT_OK && data != null) {
                ClipData clip = data.getClipData();
                if (clip != null && clip.getItemCount() > 0) {
                    result = new Uri[clip.getItemCount()];
                    for (int i = 0; i < clip.getItemCount(); i++) result[i] = clip.getItemAt(i).getUri();
                } else if (data.getData() != null) {
                    result = new Uri[]{data.getData()};
                }
            }
            cb.onReceiveValue(result);
        });
        permLauncher = act.registerForActivityResult(new ActivityResultContracts.RequestMultiplePermissions(), r -> {
            Runnable next = afterPermissions;
            afterPermissions = null;
            if (next != null) next.run();
        });
    }

    // ------------------------------------------------------------------ full-screen video

    boolean isFullscreen() {
        return customView != null;
    }

    void showFullscreen(View view, WebChromeClient.CustomViewCallback cb, boolean portrait) {
        if (customView != null) {
            cb.onCustomViewHidden();
            return;
        }
        ViewGroup decor = (ViewGroup) act.getWindow().getDecorView();
        fullHost = new FrameLayout(act);
        fullHost.setBackgroundColor(Color.BLACK);
        fullHost.addView(view, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        decor.addView(fullHost, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        customView = view;
        customCallback = cb;

        savedOrientation = act.getRequestedOrientation();
        act.setRequestedOrientation(portrait ? ActivityInfo.SCREEN_ORIENTATION_SENSOR_PORTRAIT
                : ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE);
        act.getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        WindowInsetsControllerCompat c = WindowCompat.getInsetsController(act.getWindow(), act.getWindow().getDecorView());
        c.setSystemBarsBehavior(WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE);
        c.hide(WindowInsetsCompat.Type.systemBars());
    }

    void hideFullscreen() {
        if (customView == null) return;
        ViewGroup decor = (ViewGroup) act.getWindow().getDecorView();
        decor.removeView(fullHost);
        fullHost.removeAllViews();
        fullHost = null;
        customView = null;
        WebChromeClient.CustomViewCallback cb = customCallback;
        customCallback = null;
        act.setRequestedOrientation(savedOrientation);
        act.getWindow().clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        WindowCompat.getInsetsController(act.getWindow(), act.getWindow().getDecorView())
                .show(WindowInsetsCompat.Type.systemBars());
        if (cb != null) cb.onCustomViewHidden();
    }

    // ------------------------------------------------------------------ file upload

    boolean openFileChooser(ValueCallback<Uri[]> cb, WebChromeClient.FileChooserParams params) {
        if (fileCallback != null) fileCallback.onReceiveValue(null);
        fileCallback = cb;
        try {
            Intent i = params.createIntent();
            i.addCategory(Intent.CATEGORY_OPENABLE);
            if (params.getMode() == WebChromeClient.FileChooserParams.MODE_OPEN_MULTIPLE)
                i.putExtra(Intent.EXTRA_ALLOW_MULTIPLE, true);
            fileLauncher.launch(Intent.createChooser(i, act.getString(R.string.choose_file)));
            return true;
        } catch (ActivityNotFoundException | IllegalStateException e) {
            fileCallback = null;
            cb.onReceiveValue(null);
            return true;
        }
    }

    // ------------------------------------------------------------------ site permissions

    static final String RES_CAMERA = "camera", RES_MIC = "microphone", RES_LOCATION = "location", RES_MEDIA = "protected_media";

    private String decision(String host, String res) {
        return prefs.getString(host + "|" + res, null);
    }

    private void remember(String host, Set<String> resources, boolean allow) {
        SharedPreferences.Editor e = prefs.edit();
        for (String r : resources) e.putString(host + "|" + r, allow ? "allow" : "block");
        e.apply();
    }

    private String label(String res) {
        switch (res) {
            case RES_CAMERA: return act.getString(R.string.perm_camera);
            case RES_MIC: return act.getString(R.string.perm_microphone);
            case RES_LOCATION: return act.getString(R.string.perm_location);
            default: return act.getString(R.string.perm_protected_media);
        }
    }

    /** Camera / microphone / protected media requests from a page. */
    void onPermissionRequest(PermissionRequest req, boolean remember) {
        String host = FilterEngine.hostOf(String.valueOf(req.getOrigin()));
        Map<String, String> wanted = new LinkedHashMap<>();   // our id -> WebView resource
        for (String r : req.getResources()) {
            if (PermissionRequest.RESOURCE_VIDEO_CAPTURE.equals(r)) wanted.put(RES_CAMERA, r);
            else if (PermissionRequest.RESOURCE_AUDIO_CAPTURE.equals(r)) wanted.put(RES_MIC, r);
            else if (PermissionRequest.RESOURCE_PROTECTED_MEDIA_ID.equals(r)) wanted.put(RES_MEDIA, r);
        }
        if (wanted.isEmpty() || host.isEmpty()) {
            req.deny();
            return;
        }
        boolean allAllowed = true;
        for (String id : wanted.keySet()) {
            String d = decision(host, id);
            if ("block".equals(d)) {
                req.deny();
                return;
            }
            if (!"allow".equals(d)) allAllowed = false;
        }
        Runnable grant = () -> withAndroidPermissions(androidPermsFor(wanted.keySet()), () -> {
            List<String> ok = new ArrayList<>();
            for (Map.Entry<String, String> e : wanted.entrySet())
                if (hasAndroidPermsFor(e.getKey())) ok.add(e.getValue());
            if (ok.isEmpty()) req.deny();
            else req.grant(ok.toArray(new String[0]));
        });
        if (allAllowed) {
            grant.run();
            return;
        }
        ask(host, wanted.keySet(), allow -> {
            if (remember) remember(host, wanted.keySet(), allow);
            if (allow) grant.run();
            else req.deny();
        });
    }

    void onPermissionRequestCanceled() {
        if (permDialog != null && permDialog.isShowing()) permDialog.dismiss();
    }

    void onGeolocationPrompt(String origin, GeolocationPermissions.Callback cb, boolean remember) {
        String host = FilterEngine.hostOf(origin);
        Set<String> res = new HashSet<>();
        res.add(RES_LOCATION);
        String d = decision(host, RES_LOCATION);
        Runnable grant = () -> withAndroidPermissions(new String[]{Manifest.permission.ACCESS_FINE_LOCATION,
                Manifest.permission.ACCESS_COARSE_LOCATION}, () -> cb.invoke(origin, hasAndroidPermsFor(RES_LOCATION), false));
        if ("block".equals(d)) {
            cb.invoke(origin, false, false);
            return;
        }
        if ("allow".equals(d)) {
            grant.run();
            return;
        }
        ask(host, res, allow -> {
            if (remember) remember(host, res, allow);
            if (allow) grant.run();
            else cb.invoke(origin, false, false);
        });
    }

    interface Answer {
        void done(boolean allow);
    }

    private void ask(String host, Set<String> resources, Answer answer) {
        StringBuilder what = new StringBuilder();
        for (String r : resources) {
            if (what.length() > 0) what.append(act.getString(R.string.perm_and));
            what.append(label(r));
        }
        final boolean[] answered = {false};
        permDialog = new MaterialAlertDialogBuilder(act)
                .setIcon(resources.contains(RES_LOCATION) ? R.drawable.ic_info : R.drawable.ic_camera)
                .setTitle(host)
                .setMessage(act.getString(R.string.perm_question, what.toString()))
                .setNegativeButton(R.string.perm_block, (d, w) -> { answered[0] = true; answer.done(false); })
                .setPositiveButton(R.string.perm_allow, (d, w) -> { answered[0] = true; answer.done(true); })
                .setOnDismissListener(d -> { if (!answered[0]) answer.done(false); })
                .show();
    }

    private static String[] androidPermsFor(Set<String> ids) {
        List<String> out = new ArrayList<>();
        if (ids.contains(RES_CAMERA)) out.add(Manifest.permission.CAMERA);
        if (ids.contains(RES_MIC)) out.add(Manifest.permission.RECORD_AUDIO);
        return out.toArray(new String[0]);
    }

    private boolean hasAndroidPermsFor(String id) {
        switch (id) {
            case RES_CAMERA: return granted(Manifest.permission.CAMERA);
            case RES_MIC: return granted(Manifest.permission.RECORD_AUDIO);
            case RES_LOCATION: return granted(Manifest.permission.ACCESS_FINE_LOCATION) || granted(Manifest.permission.ACCESS_COARSE_LOCATION);
            default: return true;
        }
    }

    private boolean granted(String p) {
        return ContextCompat.checkSelfPermission(act, p) == PackageManager.PERMISSION_GRANTED;
    }

    private void withAndroidPermissions(String[] perms, Runnable then) {
        List<String> missing = new ArrayList<>();
        for (String p : perms) if (!granted(p)) missing.add(p);
        if (missing.isEmpty()) {
            then.run();
            return;
        }
        afterPermissions = then;
        permLauncher.launch(missing.toArray(new String[0]));
    }

    // ------------------------------------------------------------------ management (Settings)

    /** host -> list of "Camera: allowed" style lines */
    static Map<String, List<String[]>> all(android.content.Context c) {
        SharedPreferences p = c.getSharedPreferences("site_permissions", AppCompatActivity.MODE_PRIVATE);
        Map<String, List<String[]>> out = new TreeMap<>();
        for (Map.Entry<String, ?> e : p.getAll().entrySet()) {
            String k = e.getKey();
            int bar = k.lastIndexOf('|');
            if (bar <= 0) continue;
            out.computeIfAbsent(k.substring(0, bar), x -> new ArrayList<>())
                    .add(new String[]{k.substring(bar + 1), String.valueOf(e.getValue())});
        }
        return out;
    }

    static void forget(android.content.Context c, String host) {
        SharedPreferences p = c.getSharedPreferences("site_permissions", AppCompatActivity.MODE_PRIVATE);
        SharedPreferences.Editor e = p.edit();
        for (String k : p.getAll().keySet()) if (k.startsWith(host + "|")) e.remove(k);
        e.apply();
    }

    static String resourceLabel(android.content.Context c, String res) {
        switch (res) {
            case RES_CAMERA: return c.getString(R.string.perm_camera);
            case RES_MIC: return c.getString(R.string.perm_microphone);
            case RES_LOCATION: return c.getString(R.string.perm_location);
            default: return c.getString(R.string.perm_protected_media);
        }
    }

    @SuppressWarnings("unused")
    static Uri settingsUri(String pkg) {
        return Uri.fromParts("package", pkg, null);
    }
}
