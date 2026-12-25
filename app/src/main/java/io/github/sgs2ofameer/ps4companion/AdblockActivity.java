package io.github.sgs2ofameer.ps4companion;

import android.os.Bundle;
import android.text.format.DateUtils;
import android.view.View;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.TextView;

import androidx.appcompat.app.AppCompatActivity;

import com.google.android.material.appbar.MaterialToolbar;
import com.google.android.material.button.MaterialButton;
import com.google.android.material.dialog.MaterialAlertDialogBuilder;
import com.google.android.material.divider.MaterialDivider;
import com.google.android.material.materialswitch.MaterialSwitch;
import com.google.android.material.progressindicator.LinearProgressIndicator;
import com.google.android.material.snackbar.Snackbar;

import java.text.NumberFormat;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;

/** Ad blocker settings: switches, filter lists (built-in and custom), my filters and allowed sites. */
public class AdblockActivity extends AppCompatActivity implements AdBlocker.Listener {

    private AdBlocker ab;
    private MaterialSwitch swEnabled, swCosmetic, swAuto;
    private TextView tvStatus, tvMyRules, tvAllowedEmpty;
    private LinearProgressIndicator progress;
    private MaterialButton btnUpdate;
    private LinearLayout listsBox, allowedBox;
    private boolean binding;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_adblock);
        ab = AdBlocker.get(this);
        ab.init();

        MaterialToolbar tb = findViewById(R.id.toolbar);
        tb.setNavigationOnClickListener(v -> finish());
        tb.setNavigationContentDescription(R.string.back);

        swEnabled = findViewById(R.id.swEnabled);
        swCosmetic = findViewById(R.id.swCosmetic);
        swAuto = findViewById(R.id.swAuto);
        tvStatus = findViewById(R.id.tvStatus);
        tvMyRules = findViewById(R.id.tvMyRules);
        tvAllowedEmpty = findViewById(R.id.tvAllowedEmpty);
        progress = findViewById(R.id.updateProgress);
        btnUpdate = findViewById(R.id.btnUpdateNow);
        listsBox = findViewById(R.id.listsBox);
        allowedBox = findViewById(R.id.allowedBox);

        swEnabled.setOnCheckedChangeListener((b, v) -> { if (!binding) ab.setEnabled(v); });
        swCosmetic.setOnCheckedChangeListener((b, v) -> { if (!binding) ab.setCosmetic(v); });
        swAuto.setOnCheckedChangeListener((b, v) -> { if (!binding) ab.setAutoUpdate(v); });
        btnUpdate.setOnClickListener(v -> ab.updateNow());
        findViewById(R.id.btnAddList).setOnClickListener(v -> editList(null));
        findViewById(R.id.cardMyRules).setOnClickListener(v -> editMyRules());

        bind();
    }

    @Override
    protected void onStart() {
        super.onStart();
        ab.addListener(this);
        bind();
    }

    @Override
    protected void onStop() {
        ab.removeListener(this);
        super.onStop();
    }

    @Override
    public void onAdBlockChanged() {
        if (!isFinishing()) bind();
    }

    // ------------------------------------------------------------------ UI

    private void bind() {
        binding = true;
        swEnabled.setChecked(ab.isEnabled());
        swCosmetic.setChecked(ab.isCosmetic());
        swAuto.setChecked(ab.isAutoUpdate());
        swCosmetic.setEnabled(ab.isEnabled());
        binding = false;

        boolean busy = ab.isUpdating() || ab.isLoading();
        progress.setVisibility(busy ? View.VISIBLE : View.GONE);
        btnUpdate.setEnabled(ab.isEnabled() && !ab.isUpdating());

        if (!ab.isEnabled()) tvStatus.setText(R.string.adblock_status_off);
        else if (ab.isUpdating()) tvStatus.setText(R.string.adblock_updating);
        else if (ab.isLoading()) tvStatus.setText(R.string.adblock_loading);
        else {
            long last = ab.lastUpdate();
            String rules = number(ab.ruleCount());
            tvStatus.setText(last == 0 ? getString(R.string.adblock_status_never, rules)
                    : getString(R.string.adblock_status, rules, ago(last)));
        }

        // Filter lists
        listsBox.removeAllViews();
        boolean first = true;
        for (AdBlocker.FilterList f : new ArrayList<>(ab.lists)) {
            if (!first) listsBox.addView(divider());
            first = false;
            listsBox.addView(listRow(f));
        }

        // My filters
        int n = 0;
        for (String line : ab.myRules().split("\n")) {
            String t = line.trim();
            if (!t.isEmpty() && !t.startsWith("!")) n++;
        }
        tvMyRules.setText(n == 0 ? getString(R.string.adblock_my_filters_none) : getString(R.string.adblock_my_filters_count, n));

        // Allowed sites
        allowedBox.removeAllViews();
        List<String> hosts = new ArrayList<>(ab.allowedSites());
        Collections.sort(hosts);
        tvAllowedEmpty.setVisibility(hosts.isEmpty() ? View.VISIBLE : View.GONE);
        for (String h : hosts) {
            View row = getLayoutInflater().inflate(R.layout.item_allowed, allowedBox, false);
            ((TextView) row.findViewById(R.id.allowedHost)).setText(h);
            row.findViewById(R.id.allowedRemove).setOnClickListener(v -> ab.removeAllowedHost(h));
            allowedBox.addView(row);
        }
    }

    private View listRow(AdBlocker.FilterList f) {
        View row = getLayoutInflater().inflate(R.layout.item_filter, listsBox, false);
        TextView name = row.findViewById(R.id.filterName);
        TextView sub = row.findViewById(R.id.filterSub);
        MaterialSwitch sw = row.findViewById(R.id.filterSwitch);
        MaterialButton del = row.findViewById(R.id.filterDelete);

        name.setText(f.builtin ? f.name : f.name + "  ·  " + getString(R.string.adblock_custom));
        String s;
        if (!f.enabled) s = getString(R.string.adblock_list_off);
        else if (f.error != null && f.updated == 0) s = getString(R.string.adblock_list_error, f.error);
        else if (f.updated == 0) s = getString(R.string.adblock_list_not_downloaded);
        else {
            s = getString(R.string.adblock_list_rules, number(f.rules), ago(f.updated));
            if (f.error != null) s += "  ·  " + getString(R.string.adblock_list_error, f.error);
        }
        sub.setText(s);

        sw.setChecked(f.enabled);
        sw.setEnabled(ab.isEnabled());
        sw.setOnCheckedChangeListener((b, v) -> ab.setListEnabled(f, v));
        row.setOnClickListener(v -> sw.toggle());

        if (!f.builtin) {
            del.setVisibility(View.VISIBLE);
            del.setOnClickListener(v -> new MaterialAlertDialogBuilder(this)
                    .setMessage(getString(R.string.adblock_remove_list_q, f.name))
                    .setNegativeButton(R.string.cancel, null)
                    .setPositiveButton(R.string.delete, (d, w) -> {
                        ab.removeList(f);
                        snack(getString(R.string.adblock_list_removed));
                    })
                    .show());
            row.setOnLongClickListener(v -> {
                editList(f);
                return true;
            });
        }
        return row;
    }

    private View divider() {
        MaterialDivider d = new MaterialDivider(this);
        int inset = (int) (16 * getResources().getDisplayMetrics().density);
        d.setDividerInsetStart(inset);
        d.setDividerInsetEnd(inset);
        return d;
    }

    // ------------------------------------------------------------------ dialogs

    /** Add (f == null) or edit a custom filter list. */
    private void editList(AdBlocker.FilterList f) {
        View form = getLayoutInflater().inflate(R.layout.dialog_favorite, null);
        EditText name = form.findViewById(R.id.favName);
        EditText url = form.findViewById(R.id.favUrl);
        ((com.google.android.material.textfield.TextInputLayout) name.getParent().getParent()).setHint(getString(R.string.adblock_list_name));
        ((com.google.android.material.textfield.TextInputLayout) url.getParent().getParent()).setHint(getString(R.string.adblock_list_url));
        if (f != null) {
            name.setText(f.name);
            url.setText(f.url);
        }
        new MaterialAlertDialogBuilder(this)
                .setTitle(f == null ? R.string.adblock_add_list : R.string.adblock_edit_list)
                .setView(form)
                .setNegativeButton(R.string.cancel, null)
                .setPositiveButton(R.string.save, (d, w) -> {
                    String u = url.getText().toString().trim();
                    if (!u.startsWith("http://") && !u.startsWith("https://")) {
                        if (u.contains(".") && !u.contains(" ")) u = "https://" + u;
                        else {
                            snack(getString(R.string.adblock_invalid_url));
                            return;
                        }
                    }
                    String n = name.getText().toString().trim();
                    if (n.isEmpty()) n = MainActivity.cleanHost(u);
                    if (f == null) {
                        ab.addCustomList(n, u);
                        snack(getString(R.string.adblock_list_added));
                    } else {
                        ab.editCustomList(f, n, u);
                    }
                })
                .show();
    }

    private void editMyRules() {
        View form = getLayoutInflater().inflate(R.layout.dialog_my_rules, null);
        EditText box = form.findViewById(R.id.myRules);
        box.setText(ab.myRules());
        new MaterialAlertDialogBuilder(this)
                .setTitle(R.string.adblock_my_filters)
                .setView(form)
                .setNegativeButton(R.string.cancel, null)
                .setPositiveButton(R.string.save, (d, w) -> ab.setMyRules(box.getText().toString()))
                .show();
    }

    // ------------------------------------------------------------------ helpers

    private String ago(long time) {
        long diff = System.currentTimeMillis() - time;
        if (diff < DateUtils.MINUTE_IN_MILLIS) return getString(R.string.just_now);
        return DateUtils.getRelativeTimeSpanString(time, System.currentTimeMillis(), DateUtils.MINUTE_IN_MILLIS).toString();
    }

    private String number(int n) {
        Locale l = getResources().getConfiguration().getLocales().get(0);
        return NumberFormat.getInstance(l).format(n);
    }

    private void snack(String msg) {
        Snackbar.make(findViewById(android.R.id.content), msg, Snackbar.LENGTH_SHORT).show();
    }
}
