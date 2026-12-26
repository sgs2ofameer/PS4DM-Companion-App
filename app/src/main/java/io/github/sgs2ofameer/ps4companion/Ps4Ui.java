package io.github.sgs2ofameer.ps4companion;

import android.Manifest;
import android.app.Activity;
import android.content.Context;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.text.InputType;
import android.text.format.Formatter;
import android.view.View;
import android.widget.ArrayAdapter;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import androidx.appcompat.app.AlertDialog;

import com.google.android.material.button.MaterialButton;
import com.google.android.material.chip.Chip;
import com.google.android.material.chip.ChipGroup;
import com.google.android.material.dialog.MaterialAlertDialogBuilder;
import com.google.android.material.materialswitch.MaterialSwitch;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** Connecting to PS4DM and sending downloads to it, from any screen. */
final class Ps4Ui {

    interface Listener {
        /** The job at this position reached the console. */
        void sent(int index);

        void message(String text);
    }

    /** One thread, so links reach the console in the order they were sent. */
    private static final ExecutorService NET = Executors.newSingleThreadExecutor();
    private static final Handler UI = new Handler(Looper.getMainLooper());
    private static final int ASK_NOTIFICATIONS = 4071;

    /** What was sent since the app started, to send it again elsewhere with the page's cookies. */
    private static final Map<String, Ps4Client.Job> SENT = new HashMap<>();

    private Ps4Ui() {
    }

    /** A file of its own: the TV code and archive password stay out of backups. */
    private static SharedPreferences prefs(Context c) {
        return c.getSharedPreferences("ps4", Context.MODE_PRIVATE);
    }

    static boolean isConfigured(Context c) {
        return prefs(c).getString("address", null) != null;
    }

    /** Linking is finished only with both the address and the TV's four digits. */
    static boolean isLinked(Context c) {
        return isConfigured(c) && prefs(c).getString("code", "").matches("[0-9]{4}");
    }

    /** "http://192.168.1.80:8130", or null before the console is set up. */
    static String address(Context c) {
        return prefs(c).getString("address", null);
    }

    static boolean isPs4Page(Context c, String url) {
        String a = address(c);
        return a != null && url != null && (url.equals(a) || url.startsWith(a + "/"));
    }

    /** Hands PS4DM's page the saved TV code, so it does not ask for it again. */
    static String loginScript(Context c) {
        String code = prefs(c).getString("code", "");
        if (!code.matches("[0-9]{4}")) return null;
        // at most one reload for a code, so a wrong one cannot loop
        return "(function(){var c='" + code + "';try{if(localStorage.getItem('ps4dm.pw')!==c"
                + "&&sessionStorage.getItem('ps4app')!==c){sessionStorage.setItem('ps4app',c);"
                + "localStorage.setItem('ps4dm.pw',c);location.reload();}}catch(e){}})()";
    }

    /** The user closed the setup window since the app was opened. */
    static boolean setupClosed;

    static String summary(Context c) {
        String a = prefs(c).getString("address", null);
        return a == null ? c.getString(R.string.ps4_not_connected) : a.replace("http://", "");
    }

    static boolean remembers(Context c) {
        return prefs(c).getBoolean("remember", false);
    }

    static String optionsSummary(Context c) {
        return remembers(c) ? c.getString(R.string.opt_summary_auto, prefs(c).getString("dir", "/data"))
                : c.getString(R.string.opt_summary_ask);
    }

    interface Command {
        void run(Ps4Client client) throws Ps4Client.Ps4Exception;
    }

    interface Done {
        void done(Ps4Client.Ps4Exception failure);
    }

    /** One command to the console off the main thread; the answer comes back on it. */
    static void run(Context c, Command command, Done then) {
        Ps4Client client = client(c);
        NET.execute(() -> {
            Ps4Client.Ps4Exception failure = null;
            try {
                command.run(client);
            } catch (Ps4Client.Ps4Exception e) {
                failure = e;
            }
            Ps4Client.Ps4Exception error = failure;
            UI.post(() -> then.done(error));
        });
    }

    /**
     * Sends a failed download again, asking for the folder first. The failed one is taken off the
     * console only after the new one has arrived.
     */
    static void resend(Activity a, String url, int failed) {
        Ps4Client.Job before = SENT.get(url);
        Ps4Client.Job job = before == null ? new Ps4Client.Job() : before.copy();
        job.url = url;
        Context app = a.getApplicationContext();
        Batch batch = new Batch(Collections.singletonList(job), new Listener() {
            @Override
            public void sent(int index) {
                Ps4Ui.run(app, client -> client.remove(failed), error -> {
                });
            }

            @Override
            public void message(String text) {
                Toast.makeText(app, text, Toast.LENGTH_SHORT).show();
            }
        });
        // the console already has the file's direct link, so it does not go through TorBox again
        batch.direct = true;
        if (open == null || !open.dialog.isShowing()) new Options(a, batch).show();
    }

    /** Links waiting for one send, with whoever wants to hear about them. */
    private static final class Batch {
        final List<Ps4Client.Job> jobs;
        final Listener listener;
        boolean direct;

        Batch(List<Ps4Client.Job> jobs, Listener listener) {
            this.jobs = jobs;
            this.listener = listener;
        }
    }

    /**
     * Sends links to the console. Unless the choices are remembered, the download options are
     * shown first; links captured while that window is open join it.
     */
    static void send(Activity a, List<Ps4Client.Job> jobs, Listener l) {
        if (jobs.isEmpty()) return;
        if (!isConfigured(a)) {
            showSetup(a, () -> send(a, jobs, l));
            return;
        }
        Batch batch = new Batch(jobs, l);
        if (remembers(a)) {
            applySaved(prefs(a), jobs);
            deliver(a, batch, null);
        } else if (open != null && open.activity == a && open.dialog.isShowing()) {
            open.add(batch);
        } else {
            new Options(a, batch).show();
        }
    }

    /** The download options, to change them without sending anything. */
    static void showOptions(Activity a) {
        if (!isConfigured(a)) {
            showSetup(a, () -> showOptions(a));
            return;
        }
        if (open != null && open.activity == a && open.dialog.isShowing()) return;
        new Options(a, null).show();
    }

    private static void applySaved(SharedPreferences p, List<Ps4Client.Job> jobs) {
        for (Ps4Client.Job job : jobs) {
            job.dir = p.getString("dir", "/data");
            job.connections = p.getInt("connections", 0);
            job.torbox = p.getBoolean("torbox", false);
            job.extractAndInstall = p.getBoolean("extract", false);
            job.deleteArchive = p.getBoolean("delete_after", false);
            job.archivePassword = p.getString("archive_password", "");
        }
    }

    static Ps4Client client(Context c) {
        return new Ps4Client(prefs(c).getString("address", ""), prefs(c).getString("code", ""));
    }

    /** A change of PS4DM's own settings, made before the links go. */
    private interface Before {
        void run(Ps4Client client) throws Ps4Client.Ps4Exception;
    }

    private static void deliver(Activity a, Batch batch, Before before) {
        Ps4Client client = client(a);
        List<Ps4Client.Job> jobs = batch.jobs;
        Listener l = batch.listener;
        l.message(a.getString(R.string.ps4_sending));
        Context app = a.getApplicationContext();
        askToNotify(a);
        Ps4WatchService.start(app);
        NET.execute(() -> {
            int done = 0;
            Ps4Client.Ps4Exception failure = null;
            ErrorText.refresh(app, client);
            // note what had failed before, so only what fails from now on is reported
            if (!Ps4WatchService.WATCHER.isPrimed()) {
                try {
                    JSONObject state = new JSONObject(client.state());
                    JSONArray extractions = new JSONObject(client.extractions()).optJSONArray("extractions");
                    Ps4WatchService.WATCHER.read(state, extractions);
                } catch (JSONException ignored) {
                    // the watcher's first reading will serve
                } catch (Ps4Client.Ps4Exception e) {
                    if (e.problem == Ps4Client.Problem.WRONG_CODE) failure = e;
                }
            }
            if (failure == null) try {
                if (before != null) before.run(client);
                for (Ps4Client.Job job : jobs) {
                    // stop at the first failure: repeating a wrong code makes the console change it
                    client.send(job);
                    int index = done++;
                    UI.post(() -> {
                        SENT.put(job.url, job.copy());
                        l.sent(index);
                    });
                }
            } catch (Ps4Client.Ps4Exception e) {
                failure = e;
            }
            int count = done;
            Ps4Client.Ps4Exception error = failure;
            UI.post(() -> {
                if (a.isFinishing() || a.isDestroyed()) return;
                if (error == null) {
                    String said = count == 1 ? a.getString(R.string.ps4_sent) : a.getString(R.string.ps4_sent_n, count);
                    l.message(said + "\n" + a.getString(R.string.saving_to, "\u2066" + jobs.get(0).dir + "\u2069"));
                    return;
                }
                String why = describe(a, error);
                if (jobs.size() > 1) why = a.getString(R.string.ps4_sent_partial, count, jobs.size()) + "\n" + why;
                new MaterialAlertDialogBuilder(a)
                        .setTitle(R.string.ps4_failed)
                        .setMessage(why)
                        .setNegativeButton(R.string.close, null)
                        .setNeutralButton(R.string.opt_title, (d, w) -> showOptions(a))
                        .setPositiveButton(R.string.ps4_settings, (d, w) -> showSetup(a, null))
                        .show();
            });
        });
    }

    /** Android 13 and later show nothing before the user allows it. */
    private static void askToNotify(Activity a) {
        if (Build.VERSION.SDK_INT >= 33
                && a.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
            a.requestPermissions(new String[]{Manifest.permission.POST_NOTIFICATIONS}, ASK_NOTIFICATIONS);
        }
    }

    /** The folder downloads go to. */
    static String folder(Context c) {
        return prefs(c).getString("dir", "/data");
    }

    // ------------------------------------------------------------------ Download options

    private static final int[] CONNECTIONS = {1, 2, 4, 8, 16, 32};
    private static final long[] LIMITS = {0, 1, 2, 5, 10, 20, 30, 50};   // MB/s, as on PS4DM's own page
    private static final long MB = 1000000L;

    private static Options open;

    private static final class Options {
        final Activity activity;
        final SharedPreferences p;
        final List<Batch> batches = new ArrayList<>();
        final boolean sending;
        final View view;
        AlertDialog dialog;

        private String dir;
        private final List<String> drives = new ArrayList<>();
        private final Map<String, Long> free = new HashMap<>();
        private boolean loaded;
        private long loadedLimit;
        private boolean loadedFallback;

        Options(Activity a, Batch first) {
            activity = a;
            p = prefs(a);
            sending = first != null;
            if (first != null) batches.add(first);
            view = a.getLayoutInflater().inflate(R.layout.dialog_download_options, null);
            dir = p.getString("dir", "/data");
        }

        private <T extends View> T find(int id) {
            return view.findViewById(id);
        }

        private String text(int id) {
            return String.valueOf(((TextView) find(id)).getText());
        }

        private MaterialSwitch sw(int id) {
            return find(id);
        }

        void add(Batch batch) {
            // the same link captured twice while the window is open goes once
            for (Ps4Client.Job job : batch.jobs) {
                for (Batch b : batches) for (Ps4Client.Job waiting : b.jobs) if (waiting.url.equals(job.url)) return;
            }
            batches.add(batch);
            showLinks();
        }

        private int count() {
            int n = 0;
            for (Batch b : batches) n += b.jobs.size();
            return n;
        }

        private void showLinks() {
            TextView link = find(R.id.optLink);
            int n = count();
            link.setVisibility(n == 0 ? View.GONE : View.VISIBLE);
            if (n == 1) link.setText(batches.get(0).jobs.get(0).url);
            else link.setText(activity.getString(R.string.opt_links, n));
            find(R.id.optShaCard).setVisibility(n == 1 ? View.VISIBLE : View.GONE);
        }

        void show() {
            showLinks();
            showDir();
            MaterialSwitch extract = sw(R.id.optExtract);
            extract.setChecked(p.getBoolean("extract", false));
            find(R.id.optExtractMore).setVisibility(extract.isChecked() ? View.VISIBLE : View.GONE);
            extract.setOnCheckedChangeListener((b, on) ->
                    find(R.id.optExtractMore).setVisibility(on ? View.VISIBLE : View.GONE));
            sw(R.id.optDelete).setChecked(p.getBoolean("delete_after", false));
            ((TextView) find(R.id.optPassword)).setText(p.getString("archive_password", ""));
            sw(R.id.optTorbox).setChecked(p.getBoolean("torbox", false));
            sw(R.id.optRemember).setChecked(p.getBoolean("remember", false));
            sw(R.id.optAutoSend).setChecked(new AppSettings(activity).autoSend());
            chips(R.id.optConns, CONNECTIONS.length, p.getInt("connections", 0));
            find(R.id.optBrowse).setOnClickListener(v -> browse(dir));
            find(R.id.optKeySave).setOnClickListener(v -> saveKey());
            find(R.id.optFallback).setVisibility(View.GONE);
            find(R.id.optKeyBox).setVisibility(View.GONE);
            find(R.id.optKeySave).setVisibility(View.GONE);
            find(R.id.optLimit).setEnabled(false);

            dialog = new MaterialAlertDialogBuilder(activity)
                    .setTitle(R.string.opt_title)
                    .setView(view)
                    .setNegativeButton(R.string.cancel, null)
                    .setPositiveButton(sending ? R.string.opt_send : R.string.save, null)
                    .show();
            open = this;
            dialog.setCanceledOnTouchOutside(false);
            dialog.setOnDismissListener(d -> {
                if (open == this) open = null;
                if (activity instanceof SettingsActivity) ((SettingsActivity) activity).bind();
            });
            find(R.id.optConnection).setOnClickListener(v -> showSetup(activity, this::load));
            dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v -> confirm());
            load();
        }

        /** Asks PS4DM for its drives, folders and settings, to offer the same choices here. */
        private void load() {
            TextView status = find(R.id.optStatus);
            status.setVisibility(View.VISIBLE);
            status.setText(R.string.opt_loading);
            Ps4Client client = client(activity);
            new Thread(() -> {
                JSONObject settings = null;
                List<String> found = null;
                Map<String, Long> space = null;
                String problem = null;
                try {
                    String state = client.state();
                    ErrorText.refresh(activity, client);
                    found = client.drives();
                    space = client.freeSpace();
                    settings = new JSONObject(state).getJSONObject("settings");
                } catch (Ps4Client.Ps4Exception e) {
                    problem = describe(activity, e);
                } catch (JSONException e) {
                    problem = activity.getString(R.string.ps4_err_not_ps4dm);
                }
                JSONObject s = settings;
                List<String> d = found;
                Map<String, Long> f = space;
                String why = problem;
                UI.post(() -> {
                    if (dialog == null || !dialog.isShowing()) return;
                    if (s == null) {
                        status.setText(activity.getString(R.string.opt_offline, why));
                        return;
                    }
                    status.setVisibility(View.GONE);
                    free.clear();
                    free.putAll(f);
                    fill(s, d);
                });
            }).start();
        }

        private void fill(JSONObject s, List<String> found) {
            loaded = true;
            drives.clear();
            drives.addAll(found);
            // before any choice was made, a USB drive is a better place than the small internal one
            if (!p.contains("dir")) {
                for (String drive : found) {
                    if (drive.startsWith("/mnt/usb") || drive.startsWith("/mnt/ext")) {
                        dir = drive;
                        break;
                    }
                }
            }
            LinkedHashSet<String> places = new LinkedHashSet<>(found);
            JSONArray favorites = s.optJSONArray("favorites");
            for (int i = 0; favorites != null && i < favorites.length(); i++) places.add(favorites.optString(i));
            ChipGroup group = find(R.id.optPlaces);
            group.removeAllViews();
            for (String place : places) {
                Chip chip = new Chip(activity);
                Long room = free.get(place);
                chip.setText(room == null || room <= 0 ? place
                        : place + "  •  " + Formatter.formatShortFileSize(activity, room));
                chip.setTextDirection(View.TEXT_DIRECTION_LTR);
                chip.setOnClickListener(v -> {
                    dir = place;
                    showDir();
                });
                group.addView(chip);
            }
            showDir();

            int conns = selected(R.id.optConns);
            if (conns <= 0) conns = s.optInt("conns", 32);
            chips(R.id.optConns, CONNECTIONS.length, conns);

            loadedLimit = s.optLong("limit", 0);
            limitChips(loadedLimit);

            boolean key = s.optBoolean("torbox", false);
            loadedFallback = s.optBoolean("tb_fallback", true);
            sw(R.id.optFallback).setChecked(loadedFallback);
            MaterialSwitch torbox = sw(R.id.optTorbox);
            torbox.setEnabled(key);
            if (!key) torbox.setChecked(false);
            find(R.id.optFallback).setVisibility(key ? View.VISIBLE : View.GONE);
            find(R.id.optKeyBox).setVisibility(key ? View.GONE : View.VISIBLE);
            find(R.id.optKeySave).setVisibility(key ? View.GONE : View.VISIBLE);
        }

        private void showDir() {
            ((TextView) find(R.id.optDir)).setText(dir);
            // the drive the folder is on: the longest drive path it starts with
            String drive = null;
            for (String d : drives) {
                if ((dir.equals(d) || dir.startsWith(d + "/")) && (drive == null || d.length() > drive.length())) drive = d;
            }
            Long room = drive == null ? null : free.get(drive);
            StringBuilder about = new StringBuilder();
            if (room != null && room > 0) {
                about.append(activity.getString(R.string.opt_free, Formatter.formatShortFileSize(activity, room)));
            }
            if ("/data".equals(drive) && drives.size() > 1) {
                if (about.length() > 0) about.append('\n');
                about.append(activity.getString(R.string.opt_internal));
            } else if (drive == null && loaded) {
                about.append(activity.getString(R.string.opt_drive_missing));
            }
            TextView note = find(R.id.optFree);
            note.setText(about);
            note.setVisibility(about.length() == 0 ? View.GONE : View.VISIBLE);
        }

        private Chip choice(ChipGroup group, String label, Object value, boolean checked) {
            Chip chip = new Chip(activity, null, com.google.android.material.R.attr.chipStyle);
            chip.setId(View.generateViewId());
            chip.setText(label);
            chip.setCheckable(true);
            chip.setTag(value);
            chip.setEnsureMinTouchTargetSize(false);       // keeps the six numbers on one line
            chip.setChipMinHeight(dp(activity, 36));
            group.addView(chip);
            if (checked) group.check(chip.getId());
            return chip;
        }

        private void chips(int id, int n, int current) {
            ChipGroup group = find(id);
            group.removeAllViews();
            boolean listed = false;
            for (int i = 0; i < n; i++) {
                choice(group, String.valueOf(CONNECTIONS[i]), CONNECTIONS[i], CONNECTIONS[i] == current);
                listed |= CONNECTIONS[i] == current;
            }
            // a number set on PS4DM's page that is not one of the usual ones
            if (!listed && current > 0) choice(group, String.valueOf(current), current, true);
        }

        private void limitChips(long current) {
            ChipGroup group = find(R.id.optLimit);
            group.setEnabled(true);
            group.removeAllViews();
            boolean listed = false;
            for (long mb : LIMITS) {
                choice(group, mb == 0 ? activity.getString(R.string.opt_no_limit)
                        : activity.getString(R.string.opt_mbs, String.valueOf(mb)), mb * MB, mb * MB == current);
                listed |= mb * MB == current;
            }
            if (!listed) {
                String own = String.format(Locale.ROOT, "%.1f", current / (double) MB);
                choice(group, activity.getString(R.string.opt_mbs, own), current, true);
            }
        }

        private int selected(int id) {
            ChipGroup group = find(id);
            View chip = group.findViewById(group.getCheckedChipId());
            return chip == null ? 0 : (Integer) chip.getTag();
        }

        private long selectedLimit() {
            ChipGroup group = find(R.id.optLimit);
            View chip = group.findViewById(group.getCheckedChipId());
            return chip == null ? loadedLimit : (Long) chip.getTag();
        }

        private void saveKey() {
            String key = text(R.id.optKey).trim();
            if (key.isEmpty()) return;
            Ps4Client client = client(activity);
            View button = find(R.id.optKeySave);
            button.setEnabled(false);
            TextView status = find(R.id.optStatus);
            status.setVisibility(View.VISIBLE);
            status.setText(R.string.ps4_testing);
            NET.execute(() -> {
                String problem = null;
                try {
                    client.setTorBoxKey(key);
                } catch (Ps4Client.Ps4Exception e) {
                    problem = describe(activity, e);
                }
                String why = problem;
                UI.post(() -> {
                    if (!dialog.isShowing()) return;
                    button.setEnabled(true);
                    status.setText(why == null ? activity.getString(R.string.opt_key_saved) : why);
                    if (why != null) return;
                    ((TextView) find(R.id.optKey)).setText("");
                    sw(R.id.optTorbox).setEnabled(true);
                    sw(R.id.optTorbox).setChecked(true);
                    sw(R.id.optFallback).setChecked(loadedFallback);
                    find(R.id.optFallback).setVisibility(View.VISIBLE);
                    find(R.id.optKeyBox).setVisibility(View.GONE);
                    button.setVisibility(View.GONE);
                });
            });
        }

        private void confirm() {
            String sha = count() == 1 ? text(R.id.optSha).trim() : "";
            if (!sha.isEmpty() && !sha.matches("(?i)[0-9a-f]{64}")) {
                ((TextView) find(R.id.optSha)).setError(activity.getString(R.string.opt_bad_sha));
                return;
            }
            int conns = selected(R.id.optConns);
            SharedPreferences.Editor edit = p.edit().putString("dir", dir)
                    .putBoolean("extract", sw(R.id.optExtract).isChecked())
                    .putBoolean("delete_after", sw(R.id.optDelete).isChecked())
                    .putString("archive_password", text(R.id.optPassword))
                    .putBoolean("torbox", sw(R.id.optTorbox).isChecked())
                    .putBoolean("remember", sw(R.id.optRemember).isChecked());
            if (conns > 0) edit.putInt("connections", conns);
            edit.apply();
            new AppSettings(activity).setAutoSend(sw(R.id.optAutoSend).isChecked());

            // the speed limit and the TorBox fallback live on the console: send only what changed
            long limit = loaded ? selectedLimit() : loadedLimit;
            boolean fallback = sw(R.id.optFallback).isChecked();
            boolean newLimit = loaded && limit != loadedLimit;
            boolean newFallback = loaded && find(R.id.optFallback).getVisibility() == View.VISIBLE
                    && fallback != loadedFallback;
            Before before = client -> {
                if (newLimit) client.setSpeedLimit(limit);
                if (newFallback) client.setTorBoxFallback(fallback);
            };
            dialog.dismiss();

            if (!sending) {
                if (newLimit || newFallback) {
                    Ps4Client client = client(activity);
                    NET.execute(() -> {
                        try {
                            before.run(client);
                        } catch (Ps4Client.Ps4Exception e) {
                            String why = describe(activity, e);
                            UI.post(() -> Toast.makeText(activity, why, Toast.LENGTH_LONG).show());
                        }
                    });
                }
                return;
            }
            boolean first = true;
            for (Batch batch : batches) {
                applySaved(p, batch.jobs);
                if (batch.direct) batch.jobs.get(0).torbox = false;
                if (!sha.isEmpty()) batch.jobs.get(0).sha256 = sha;
                deliver(activity, batch, first ? before : null);
                first = false;
            }
        }

        /** A folder picker over the console's drives, like PS4DM's "Choose". */
        private void browse(String start) {
            Ps4Client client = client(activity);
            TextView where = new TextView(activity);
            where.setTextDirection(View.TEXT_DIRECTION_LTR);
            where.setPadding(dp(activity, 24), dp(activity, 4), dp(activity, 24), dp(activity, 4));
            ListView list = new ListView(activity);
            ArrayAdapter<String> adapter = new ArrayAdapter<>(activity, android.R.layout.simple_list_item_1);
            list.setAdapter(adapter);
            LinearLayout box = new LinearLayout(activity);
            box.setOrientation(LinearLayout.VERTICAL);
            box.addView(where);
            box.addView(list, new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(activity, 320)));
            AlertDialog picker = new MaterialAlertDialogBuilder(activity)
                    .setTitle(R.string.opt_choose_folder)
                    .setView(box)
                    .setNegativeButton(R.string.cancel, null)
                    .setNeutralButton(R.string.opt_new_folder, null)
                    .setPositiveButton(R.string.opt_use_folder, null)
                    .show();

            // the folder shown ("" is the list of drives), its sub-folders, and whether it is a drive
            String[] path = {""};
            boolean[] isDrive = {false};
            List<String> targets = new ArrayList<>();
            Consumer go = new Consumer() {
                @Override
                public void open(String folder) {
                    if (folder.isEmpty()) {
                        path[0] = "";
                        where.setText("");
                        adapter.clear();
                        targets.clear();
                        for (String drive : drives) {
                            targets.add(drive);
                            adapter.add("\uD83D\uDCBD  " + drive);
                        }
                        picker.getButton(AlertDialog.BUTTON_POSITIVE).setEnabled(false);
                        picker.getButton(AlertDialog.BUTTON_NEUTRAL).setEnabled(false);
                        return;
                    }
                    where.setText(folder + "  …");
                    Consumer self = this;
                    new Thread(() -> {
                        List<String> names = new ArrayList<>();
                        String shown = folder;
                        boolean drive = false;
                        String problem = null;
                        try {
                            JSONObject data = new JSONObject(client.list(folder));
                            shown = data.optString("path", folder);
                            drive = data.optBoolean("root", false);
                            JSONArray entries = data.getJSONArray("entries");
                            for (int i = 0; i < entries.length(); i++) {
                                JSONObject e = entries.getJSONObject(i);
                                if (e.optBoolean("dir")) names.add(e.optString("name"));
                            }
                        } catch (Ps4Client.Ps4Exception e) {
                            problem = describe(activity, e);
                        } catch (JSONException e) {
                            problem = activity.getString(R.string.ps4_err_not_ps4dm);
                        }
                        Collections.sort(names, String.CASE_INSENSITIVE_ORDER);
                        String at = shown;
                        boolean atDrive = drive;
                        String why = problem;
                        UI.post(() -> {
                            if (!picker.isShowing()) return;
                            if (why != null) {
                                // the saved folder may be gone (a USB drive taken out): start at the drives
                                if (path[0].isEmpty() && !drives.isEmpty()) self.open("");
                                else where.setText(why);
                                return;
                            }
                            path[0] = at;
                            isDrive[0] = atDrive;
                            where.setText(at);
                            adapter.clear();
                            targets.clear();
                            targets.add(atDrive ? "" : parent(at));
                            adapter.add("\u2B06  ..");
                            for (String name : names) {
                                targets.add(at.endsWith("/") ? at + name : at + "/" + name);
                                adapter.add("\uD83D\uDCC1  " + name);
                            }
                            picker.getButton(AlertDialog.BUTTON_POSITIVE).setEnabled(true);
                            picker.getButton(AlertDialog.BUTTON_NEUTRAL).setEnabled(true);
                        });
                    }).start();
                }
            };
            list.setOnItemClickListener((parent, v, position, id) -> go.open(targets.get(position)));
            picker.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v -> {
                if (path[0].isEmpty()) return;
                dir = path[0];
                showDir();
                picker.dismiss();
            });
            picker.getButton(AlertDialog.BUTTON_NEUTRAL).setOnClickListener(v -> {
                if (path[0].isEmpty()) return;
                EditText name = new EditText(activity);
                name.setHint(R.string.opt_folder_name);
                name.setSingleLine(true);
                new MaterialAlertDialogBuilder(activity)
                        .setTitle(R.string.opt_new_folder)
                        .setView(name)
                        .setNegativeButton(R.string.cancel, null)
                        .setPositiveButton(R.string.save, (d, w) -> {
                            String n = name.getText().toString().trim();
                            if (n.isEmpty() || n.contains("/")) return;
                            String made = path[0] + "/" + n;
                            NET.execute(() -> {
                                String problem = null;
                                try {
                                    client.makeFolder(made);
                                } catch (Ps4Client.Ps4Exception e) {
                                    problem = describe(activity, e);
                                }
                                String why = problem;
                                UI.post(() -> {
                                    if (!picker.isShowing()) return;
                                    if (why == null) go.open(made);
                                    else where.setText(why);
                                });
                            });
                        })
                        .show();
            });
            picker.getButton(AlertDialog.BUTTON_POSITIVE).setEnabled(false);
            go.open(start);
        }

        private static String parent(String path) {
            int i = path.lastIndexOf('/');
            return i <= 0 ? "" : path.substring(0, i);
        }
    }

    private interface Consumer {
        void open(String folder);
    }

    static String describe(Context c, Ps4Client.Ps4Exception e) {
        switch (e.problem) {
            case OFFLINE:
                return c.getString(R.string.ps4_err_offline);
            case WRONG_CODE:
                return c.getString(R.string.ps4_err_code);
            case REFUSED:
                return c.getString(R.string.ps4_err_refused,
                        e.getMessage() == null ? "" : ErrorText.of(c, e.getMessage()));
            default:
                return c.getString(R.string.ps4_err_not_ps4dm);
        }
    }

    /** The connection dialog. afterSave (may be null) runs once valid settings are saved. */
    static void showSetup(Activity a, Runnable afterSave) {
        SharedPreferences p = prefs(a);
        int pad = dp(a, 24);
        LinearLayout box = new LinearLayout(a);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(pad, pad / 3, pad, 0);

        String saved = p.getString("address", null);
        MaterialButton search = new MaterialButton(a);
        search.setText(R.string.ps4_search);
        search.setIconResource(R.drawable.ic_search);
        box.addView(search, new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT));
        TextView searchStatus = new TextView(a);
        box.addView(searchStatus);
        EditText address = field(a, box, R.string.ps4_address,
                saved == null ? "" : saved.replace("http://", ""), InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_URI);
        address.setHint("192.168.1.80");
        EditText code = field(a, box, R.string.ps4_code, p.getString("code", ""), InputType.TYPE_CLASS_NUMBER);

        MaterialButton test = new MaterialButton(a, null, com.google.android.material.R.attr.materialButtonOutlinedStyle);
        test.setText(R.string.ps4_test);
        box.addView(test);
        TextView status = new TextView(a);
        status.setPadding(0, dp(a, 4), 0, dp(a, 8));
        box.addView(status);

        ScrollView scroll = new ScrollView(a);
        scroll.addView(box);
        AlertDialog dialog = new MaterialAlertDialogBuilder(a)
                .setTitle(R.string.ps4_title)
                .setView(scroll)
                .setNegativeButton(R.string.cancel, null)
                .setPositiveButton(R.string.save, null)
                .show();

        search.setOnClickListener(v -> {
            search.setEnabled(false);
            searchStatus.setText(R.string.ps4_searching);
            // its own thread: a search must not hold up downloads being sent
            new Thread(() -> {
                List<String> found = Ps4Client.find(Ps4Client.localNetworks(), Ps4Client.DEFAULT_PORT);
                UI.post(() -> {
                    if (!dialog.isShowing() || a.isDestroyed()) return;
                    search.setEnabled(true);
                    if (found.isEmpty()) {
                        searchStatus.setText(R.string.ps4_search_none);
                        return;
                    }
                    searchStatus.setText(a.getString(R.string.ps4_search_found, found.get(0)));
                    address.setText(found.get(0));
                    address.setError(null);
                    if (found.size() > 1) {
                        new MaterialAlertDialogBuilder(a)
                                .setTitle(R.string.ps4_search_choose)
                                .setItems(found.toArray(new String[0]), (d, which) -> address.setText(found.get(which)))
                                .show();
                    }
                });
            }).start();
        });
        if (saved == null) search.performClick();   // first time: look for the console right away

        test.setOnClickListener(v -> {
            String base = validAddress(a, address);
            if (base == null) return;
            test.setEnabled(false);
            status.setText(R.string.ps4_testing);
            Ps4Client client = new Ps4Client(base, code.getText().toString());
            NET.execute(() -> {
                String text;
                try {
                    String version = client.test();
                    text = a.getString(R.string.ps4_connected, version);
                } catch (Ps4Client.Ps4Exception e) {
                    text = describe(a, e);
                }
                String result = text;
                UI.post(() -> {
                    if (!dialog.isShowing()) return;
                    test.setEnabled(true);
                    status.setText(result);
                });
            });
        });

        dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v -> {
            String base = validAddress(a, address);
            if (base == null) return;
            p.edit().putString("address", base)
                    .putString("code", Ps4Client.latinDigits(code.getText().toString().trim()))
                    .apply();
            dialog.dismiss();
            if (afterSave != null) afterSave.run();
        });
        dialog.setOnDismissListener(d -> {
            setupClosed = true;
            if (a instanceof SettingsActivity) ((SettingsActivity) a).bind();
        });
    }

    private static String validAddress(Context c, EditText field) {
        String base = Ps4Client.normalizeAddress(field.getText().toString());
        if (base == null) field.setError(c.getString(R.string.ps4_bad_address));
        return base;
    }

    private static EditText field(Context c, LinearLayout box, int label, String value, int type) {
        TextView t = new TextView(c);
        t.setText(label);
        t.setPadding(0, dp(c, 8), 0, 0);
        box.addView(t);
        EditText e = new EditText(c);
        e.setInputType(type);
        e.setSingleLine(true);
        e.setText(value);
        e.setImportantForAutofill(View.IMPORTANT_FOR_AUTOFILL_NO);
        box.addView(e, new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT));
        return e;
    }

    private static int dp(Context c, int v) {
        return Math.round(v * c.getResources().getDisplayMetrics().density);
    }
}
