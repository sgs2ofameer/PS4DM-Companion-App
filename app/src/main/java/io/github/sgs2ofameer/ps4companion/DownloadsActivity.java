package io.github.sgs2ofameer.ps4companion;

import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.text.format.DateUtils;
import android.text.format.Formatter;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import androidx.appcompat.app.AppCompatActivity;

import com.google.android.material.appbar.MaterialToolbar;
import com.google.android.material.button.MaterialButton;
import com.google.android.material.color.MaterialColors;
import com.google.android.material.dialog.MaterialAlertDialogBuilder;
import com.google.android.material.progressindicator.LinearProgressIndicator;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** The console's downloads, read again every moment while the screen is open. */
public class DownloadsActivity extends AppCompatActivity {

    private static final long EVERY = 1500;
    private static final long AFTER_FAILURE = 4000;

    private final Handler ui = new Handler(Looper.getMainLooper());
    private final ExecutorService net = Executors.newSingleThreadExecutor();
    private final Map<String, Card> cards = new HashMap<>();
    private final Runnable poll = this::refresh;

    private LinearLayout list;
    private TextView status;
    private View setup;
    private TextView folder;
    private boolean visible;
    /** Raised whenever an answer still on its way has become worthless. */
    private int generation;

    /** One entry of the list, as shown. */
    private static final class Item {
        String key, name, state, stats, error;
        int id, progress, passError;
        boolean torbox;
        /** The download's link and the console's own words, for the fixes. */
        String url = "", path = "", raw = "", trouble = "";
        long done;
    }

    private static final class Card {
        View view;
        Item item;
        /** The state the buttons were made for. */
        String buttons;
        TextView name, state, stats, error;
        LinearProgressIndicator bar;
        MaterialButton action, remove, folder;
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_downloads);
        MaterialToolbar tb = findViewById(R.id.toolbar);
        tb.setNavigationOnClickListener(v -> finish());
        tb.setNavigationContentDescription(R.string.back);
        list = findViewById(R.id.dlList);
        status = findViewById(R.id.dlStatus);
        setup = findViewById(R.id.dlSetup);
        setup.setOnClickListener(v -> Ps4Ui.showSetup(this, this::restart));
        folder = findViewById(R.id.dlFolderLine);
        folder.setOnClickListener(v -> Ps4Ui.showOptions(this));
    }

    @Override
    protected void onStart() {
        super.onStart();
        visible = true;
        restart();
    }

    @Override
    protected void onStop() {
        super.onStop();
        visible = false;
        generation++;
        ui.removeCallbacks(poll);
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        net.shutdown();
    }

    private void restart() {
        if (!visible) return;
        generation++;
        ui.removeCallbacks(poll);
        refresh();
    }

    private void refresh() {
        if (!visible) return;
        folder.setVisibility(Ps4Ui.isConfigured(this) ? View.VISIBLE : View.GONE);
        folder.setText(getString(R.string.saving_to_change, "\u2066" + Ps4Ui.folder(this) + "\u2069"));
        if (!Ps4Ui.isConfigured(this)) {
            list.removeAllViews();
            cards.clear();
            say(getString(R.string.dl_not_set_up), true);
            return;
        }
        int asked = generation;
        Ps4Client client = Ps4Ui.client(this);
        net.execute(() -> {
            List<Item> items = null;
            Ps4Client.Ps4Exception failure = null;
            try {
                ErrorText.refresh(this, client);
                JSONObject state = new JSONObject(client.state());
                JSONArray extractions = null;
                try {
                    extractions = new JSONObject(client.extractions()).optJSONArray("extractions");
                } catch (Ps4Client.Ps4Exception e) {
                    // an older PS4DM has no such list
                }
                items = parse(state);
                items.addAll(0, others(state, extractions));
                if (Ps4Watcher.isBusy(state) && !Ps4WatchService.WATCHER.isPrimed()) {
                    // work sent from PS4DM's page, or following was stopped: follow it from here on
                    Ps4WatchService.WATCHER.read(state, extractions);
                    ui.post(() -> {
                        if (visible) Ps4WatchService.start(getApplicationContext());
                    });
                }
            } catch (Ps4Client.Ps4Exception e) {
                failure = e;
            } catch (JSONException e) {
                failure = new Ps4Client.Ps4Exception(Ps4Client.Problem.NOT_PS4DM, null);
            }
            List<Item> found = items;
            Ps4Client.Ps4Exception error = failure;
            ui.post(() -> {
                if (asked != generation || !visible) return;
                if (error == null) {
                    show(found);
                    say(found.isEmpty() ? getString(R.string.dl_empty) : null, false);
                    ui.postDelayed(poll, EVERY);
                } else if (error.problem == Ps4Client.Problem.WRONG_CODE) {
                    // never ask again with a wrong code: PS4DM changes its code after a few tries
                    say(Ps4Ui.describe(this, error), true);
                } else {
                    say(cards.isEmpty() ? Ps4Ui.describe(this, error) : getString(R.string.dl_stale), true);
                    ui.postDelayed(poll, AFTER_FAILURE);
                }
            });
        });
    }

    private void say(String text, boolean offerSetup) {
        status.setVisibility(text == null ? View.GONE : View.VISIBLE);
        if (text != null) status.setText(text);
        setup.setVisibility(offerSetup ? View.VISIBLE : View.GONE);
    }

    /** TorBox's jobs first, then downloads, newest first, finished ones last, as on PS4DM's page. */
    private List<Item> parse(JSONObject json) throws JSONException {
        List<Item> out = new ArrayList<>();
        JSONArray jobs = json.optJSONArray("torbox");
        List<Item> failedJobs = new ArrayList<>();
        for (int i = 0; jobs != null && i < jobs.length(); i++) {
            Item item = torBoxItem(jobs.getJSONObject(i));
            (item.state.equals("tb_failed") ? failedJobs : out).add(item);
        }
        JSONArray all = json.getJSONArray("downloads");
        List<Item> active = new ArrayList<>();
        List<Item> done = new ArrayList<>();
        for (int i = 0; i < all.length(); i++) {
            Item item = downloadItem(all.getJSONObject(i));
            (item.state.equals("done") ? done : active).add(item);
        }
        active.sort((a, b) -> b.id - a.id);
        done.sort((a, b) -> b.id - a.id);
        out.addAll(active);
        out.addAll(failedJobs);
        out.addAll(done);
        return out;
    }

    /** Extraction and installation trouble, which PS4DM keeps apart from the downloads. */
    private List<Item> others(JSONObject state, JSONArray extractions) {
        List<Item> out = new ArrayList<>();
        for (Ps4Watcher.Event e : Ps4Watcher.troubles(state, extractions)) {
            String kind;
            switch (e.kind) {
                case EXTRACT_FAILED: kind = "ex_failed"; break;
                case NEED_PASSWORD: kind = "needpw"; break;
                case INSTALL_FAILED: kind = "install"; break;
                default: continue;
            }
            Item item = new Item();
            item.key = e.key;
            item.state = kind;
            item.id = e.id;
            item.path = e.path;
            item.name = e.name;
            item.trouble = Ps4Alerts.title(this, e);
            item.stats = "";
            item.error = Ps4Alerts.reason(this, e);
            out.add(item);
        }
        return out;
    }

    private Item downloadItem(JSONObject d) throws JSONException {
        Item item = new Item();
        item.id = d.getInt("id");
        item.key = "d" + item.id;
        item.state = d.getString("state");
        item.name = d.optString("name");
        // until PS4DM learns the file's name, the link says more than the site's address
        if (item.name.isEmpty()) item.name = Uri.parse(d.optString("url")).getLastPathSegment();
        if (item.name == null || item.name.isEmpty()) item.name = d.optString("host");
        item.passError = d.optInt("pass_error");
        item.url = d.optString("url");
        item.raw = d.optString("error");
        item.done = d.optLong("done");
        long size = d.optLong("size");
        boolean done = item.state.equals("done");
        item.progress = done ? 1000 : size > 0 ? (int) Math.min(1000, item.done * 1000 / size) : 0;

        StringBuilder stats = new StringBuilder();
        if (size > 0) {
            stats.append(percent(item.progress)).append("  •  ")
                    .append(getString(R.string.dl_of, bytes(done ? size : item.done), bytes(size)));
        } else {
            stats.append(bytes(item.done));
        }
        if (item.state.equals("running")) {
            stats.append('\n').append(getString(R.string.dl_speed, bytes(d.optLong("speed"))));
            long eta = d.optLong("eta", -1);
            if (eta >= 0) stats.append("  •  ").append(getString(R.string.dl_left, DateUtils.formatElapsedTime(eta)));
        }
        item.stats = stats.toString();

        if (item.state.equals("failed")) {
            if (item.passError != 0) {
                item.error = getString(item.passError == 2 ? R.string.dl_wrong_password : R.string.dl_need_password);
            } else if (d.optBoolean("page_error")) {
                item.error = getString(R.string.dl_page_error);
            } else {
                item.error = ErrorText.of(this, item.raw);
            }
        }
        return item;
    }

    private Item torBoxItem(JSONObject j) throws JSONException {
        Item item = new Item();
        item.torbox = true;
        item.id = j.getInt("id");
        item.key = "t" + item.id;
        item.state = "tb_" + j.getString("state");
        item.name = j.optString("name");
        if (item.name.isEmpty()) item.name = "TorBox";
        item.progress = (int) Math.max(0, Math.min(1000, j.optDouble("progress", 0) * 1000));
        item.stats = "";
        if (item.state.equals("tb_waiting")) {
            long size = j.optLong("size");
            long speed = j.optLong("speed");
            item.stats = percent(item.progress) + (size > 0 ? "  •  " + bytes(size) : "")
                    + (speed > 0 ? "\n" + getString(R.string.dl_speed, bytes(speed)) : "");
        }
        item.error = item.state.equals("tb_choose") ? getString(R.string.dl_tb_choose_hint)
                : ErrorText.of(this, j.optString("error"));
        return item;
    }

    private static String percent(int permille) {
        return String.format(Locale.getDefault(), "%.1f%%", permille / 10.0);
    }

    private String bytes(long n) {
        return Formatter.formatShortFileSize(this, n);
    }

    /** Updates the cards in place, so a button is not replaced under the finger. */
    private void show(List<Item> items) {
        boolean sameOrder = list.getChildCount() == items.size();
        for (int i = 0; sameOrder && i < items.size(); i++) {
            sameOrder = items.get(i).key.equals(list.getChildAt(i).getTag());
        }
        Map<String, Card> kept = new HashMap<>();
        if (!sameOrder) list.removeAllViews();
        for (Item item : items) {
            Card card = cards.get(item.key);
            if (card == null) card = newCard(item.key);
            fill(card, item);
            kept.put(item.key, card);
            if (!sameOrder) list.addView(card.view);
        }
        cards.clear();
        cards.putAll(kept);
    }

    private Card newCard(String key) {
        Card card = new Card();
        card.view = getLayoutInflater().inflate(R.layout.item_download, list, false);
        card.view.setTag(key);
        card.name = card.view.findViewById(R.id.dlName);
        card.state = card.view.findViewById(R.id.dlState);
        card.stats = card.view.findViewById(R.id.dlStats);
        card.error = card.view.findViewById(R.id.dlError);
        card.bar = card.view.findViewById(R.id.dlBar);
        card.action = card.view.findViewById(R.id.dlAction);
        card.remove = card.view.findViewById(R.id.dlRemove);
        card.folder = card.view.findViewById(R.id.dlFolder);
        return card;
    }

    private void fill(Card card, Item item) {
        card.item = item;
        card.name.setText(item.name);
        card.state.setText(item.trouble.isEmpty() ? stateText(item.state) : item.trouble);
        boolean other = !item.trouble.isEmpty();
        boolean bad = other || item.state.equals("failed") || item.state.equals("tb_failed");
        card.state.setTextColor(MaterialColors.getColor(card.state, bad
                ? androidx.appcompat.R.attr.colorError : androidx.appcompat.R.attr.colorPrimary));
        card.bar.setVisibility(other || item.torbox && !item.state.equals("tb_waiting") ? View.GONE : View.VISIBLE);
        card.bar.setProgressCompat(item.progress, false);
        card.stats.setText(item.stats);
        card.stats.setVisibility(item.stats.isEmpty() ? View.GONE : View.VISIBLE);
        boolean error = item.error != null && !item.error.isEmpty();
        card.error.setText(item.error);
        card.error.setVisibility(error ? View.VISIBLE : View.GONE);

        boolean moveable = item.state.equals("failed") && item.passError == 0 && Ps4Errors.isFolderProblem(item.raw);
        String wanted = item.state + item.passError + moveable;
        if (wanted.equals(card.buttons)) return;
        card.buttons = wanted;
        card.action.setEnabled(true);
        card.remove.setEnabled(true);
        card.remove.setVisibility(item.state.equals("needpw") ? View.GONE : View.VISIBLE);
        card.remove.setText(item.torbox ? R.string.dl_tb_remove
                : other || item.state.equals("done") ? R.string.dl_dismiss : R.string.dl_cancel);
        card.folder.setVisibility(moveable ? View.VISIBLE : View.GONE);
        card.folder.setOnClickListener(v -> Ps4Ui.resend(this, card.item.url, card.item.id));
        card.remove.setOnClickListener(v -> confirmRemove(card));
        int label = 0;
        if (!item.torbox) {
            switch (item.state) {
                case "running":
                case "queued":
                    label = R.string.dl_pause;
                    card.action.setOnClickListener(v -> control(card, "pause", null));
                    break;
                case "paused":
                    label = R.string.dl_resume;
                    card.action.setOnClickListener(v -> control(card, "resume", null));
                    break;
                case "failed":
                    if (item.passError != 0) {
                        label = R.string.dl_password;
                        card.action.setOnClickListener(v -> Ps4Alerts.askPassword(this,
                                password -> control(card, "retry", password)));
                    } else {
                        label = R.string.dl_retry;
                        card.action.setOnClickListener(v -> control(card, "retry", null));
                    }
                    break;
                case "needpw":
                    label = R.string.dl_password;
                    card.action.setOnClickListener(v -> Ps4Alerts.askPassword(this, password -> {
                        String path = card.item.path;
                        run(card, client -> client.extract(path, password));
                    }));
                    break;
                default:
                    break;
            }
        }
        card.action.setVisibility(label == 0 ? View.GONE : View.VISIBLE);
        if (label != 0) card.action.setText(label);
    }

    private String stateText(String state) {
        switch (state) {
            case "queued": return getString(R.string.dl_queued);
            case "running": return getString(R.string.dl_running);
            case "paused": return getString(R.string.dl_paused);
            case "failed": return getString(R.string.dl_failed);
            case "done": return getString(R.string.dl_done);
            case "tb_adding": return getString(R.string.dl_tb_adding);
            case "tb_waiting": return getString(R.string.dl_tb_waiting);
            case "tb_choose": return getString(R.string.dl_tb_choose);
            case "tb_failed": return getString(R.string.dl_tb_failed);
            default: return state;
        }
    }

    private void control(Card card, String action, String password) {
        int id = card.item.id;
        if (action.equals("retry")) Ps4WatchService.WATCHER.forget(card.item.key);
        run(card, client -> client.control(id, action, password));
        if (!action.equals("pause")) Ps4WatchService.start(getApplicationContext());
    }

    private void confirmRemove(Card card) {
        Item item = card.item;
        int id = item.id;
        if (item.state.equals("ex_failed")) {
            run(card, client -> client.removeExtraction(id));
        } else if (item.state.equals("install")) {
            run(card, Ps4Client::clearInstall);
        } else if (item.torbox) {
            run(card, client -> client.removeTorBox(id));
        } else if (item.state.equals("done")) {
            run(card, client -> client.remove(id));
        } else {
            new MaterialAlertDialogBuilder(this)
                    .setTitle(R.string.dl_cancel_title)
                    .setMessage(getString(R.string.dl_cancel_text, item.name, bytes(item.done)))
                    .setNegativeButton(R.string.dl_keep, null)
                    .setPositiveButton(R.string.dl_cancel, (d, w) -> run(card, client -> client.remove(id)))
                    .show();
        }
    }

    /** Sends a command, then reads the list again at once to show what came of it. */
    private void run(Card card, Ps4Ui.Command command) {
        card.action.setEnabled(false);
        card.remove.setEnabled(false);
        Ps4Client client = Ps4Ui.client(this);
        net.execute(() -> {
            Ps4Client.Ps4Exception failure = null;
            try {
                command.run(client);
            } catch (Ps4Client.Ps4Exception e) {
                failure = e;
            }
            Ps4Client.Ps4Exception error = failure;
            ui.post(() -> {
                if (isFinishing() || isDestroyed()) return;
                // the next reading makes the buttons again
                card.buttons = null;
                if (error != null && error.problem == Ps4Client.Problem.WRONG_CODE) {
                    generation++;
                    ui.removeCallbacks(poll);
                    say(Ps4Ui.describe(this, error), true);
                    return;
                }
                if (error != null) {
                    Toast.makeText(this, error.problem == Ps4Client.Problem.REFUSED
                            ? getString(R.string.dl_not_possible) : Ps4Ui.describe(this, error), Toast.LENGTH_LONG).show();
                }
                restart();
            });
        });
    }
}
