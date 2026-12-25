package io.github.sgs2ofameer.ps4companion;

import java.util.Collections;
import android.webkit.CookieManager;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.Intent;
import android.content.res.ColorStateList;
import android.net.Uri;
import android.os.Bundle;
import android.text.Editable;
import android.text.TextWatcher;
import android.text.format.DateUtils;
import android.text.format.Formatter;
import android.view.View;
import android.webkit.WebSettings;
import android.widget.EditText;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import androidx.appcompat.app.AppCompatActivity;
import androidx.appcompat.widget.PopupMenu;
import androidx.appcompat.widget.TooltipCompat;
import androidx.core.content.ContextCompat;

import com.google.android.material.appbar.MaterialToolbar;
import com.google.android.material.button.MaterialButton;
import com.google.android.material.dialog.MaterialAlertDialogBuilder;
import com.google.android.material.snackbar.Snackbar;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/** Saved download links with search, copy, send, download, share and export. */
public class HistoryActivity extends AppCompatActivity {

    private static final int PAGE = 50;

    private LinkStore store;
    private AppSettings settings;
    private LinearLayout list;
    private TextView empty;
    private MaterialButton more;
    private EditText search;
    private int shown = PAGE;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_history);
        store = LinkStore.get(this);
        settings = new AppSettings(this);

        MaterialToolbar tb = findViewById(R.id.toolbar);
        tb.setNavigationOnClickListener(v -> finish());
        tb.setNavigationContentDescription(R.string.back);
        tb.inflateMenu(R.menu.menu_history);
        tb.setOnMenuItemClickListener(item -> {
            if (item.getItemId() == R.id.action_export) export();
            else if (item.getItemId() == R.id.action_clear_history) confirmClear();
            return true;
        });

        list = findViewById(R.id.historyList);
        empty = findViewById(R.id.historyEmpty);
        more = findViewById(R.id.historyMore);
        search = findViewById(R.id.historySearch);
        more.setOnClickListener(v -> {
            shown += PAGE;
            render();
        });
        search.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int a, int b, int c) { }
            @Override public void onTextChanged(CharSequence s, int a, int b, int c) { }
            @Override public void afterTextChanged(Editable s) {
                shown = PAGE;
                render();
            }
        });
        render();
    }

    private void render() {
        list.removeAllViews();
        String q = search.getText().toString().trim().toLowerCase(Locale.ROOT);
        List<LinkStore.Entry> matches = new ArrayList<>();
        for (LinkStore.Entry e : store.all()) {
            if (q.isEmpty() || e.url.toLowerCase(Locale.ROOT).contains(q)
                    || (e.name != null && e.name.toLowerCase(Locale.ROOT).contains(q))
                    || (e.page != null && e.page.toLowerCase(Locale.ROOT).contains(q))) matches.add(e);
        }
        for (int i = 0; i < matches.size() && i < shown; i++) list.addView(row(matches.get(i)));
        empty.setVisibility(matches.isEmpty() ? View.VISIBLE : View.GONE);
        more.setVisibility(matches.size() > shown ? View.VISIBLE : View.GONE);
    }

    private void sendToPs4(LinkStore.Entry e) {
        Ps4Client.Job job = new Ps4Client.Job();
        job.url = e.url;
        job.referer = e.page;
        job.cookie = CookieManager.getInstance().getCookie(e.url);
        job.agent = WebSettings.getDefaultUserAgent(this).replace("; wv", "");
        Ps4Ui.send(this, Collections.singletonList(job), new Ps4Ui.Listener() {
            @Override
            public void sent(int index) {
            }

            @Override
            public void message(String text) {
                snack(text);
            }
        });
    }

    private View row(LinkStore.Entry e) {
        View v = getLayoutInflater().inflate(R.layout.item_link, list, false);
        View iconBg = v.findViewById(R.id.linkIconBg);
        ImageView icon = v.findViewById(R.id.linkIcon);
        iconBg.setBackgroundTintList(ColorStateList.valueOf(ContextCompat.getColor(this, R.color.success_container)));
        icon.setImageResource(R.drawable.ic_check_circle);
        icon.setImageTintList(ColorStateList.valueOf(ContextCompat.getColor(this, R.color.success)));

        ((TextView) v.findViewById(R.id.linkName)).setText(e.name);
        String site = e.page != null ? MainActivity.cleanHost(e.page) : MainActivity.cleanHost(e.url);
        String meta = site + "  ·  " + DateUtils.getRelativeTimeSpanString(e.time, System.currentTimeMillis(), DateUtils.MINUTE_IN_MILLIS);
        if (e.size > 0) meta += "  ·  " + Formatter.formatShortFileSize(this, e.size);
        ((TextView) v.findViewById(R.id.linkMeta)).setText(meta);
        ((TextView) v.findViewById(R.id.linkUrl)).setText(e.url);

        v.findViewById(R.id.btnCopy).setOnClickListener(x -> {
            copy(e.url);
            snack(getString(R.string.copied));
        });
        MaterialButton send = v.findViewById(R.id.btnSend);
        send.setOnClickListener(x -> sendToPs4(e));
        View share = v.findViewById(R.id.btnShare);
        View moreBtn = v.findViewById(R.id.btnMore);
        TooltipCompat.setTooltipText(share, getString(R.string.share));
        share.setOnClickListener(x -> {
            Intent i = new Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, e.url);
            startActivity(Intent.createChooser(i, getString(R.string.share_via)));
        });
        moreBtn.setOnClickListener(x -> {
            PopupMenu pm = new PopupMenu(this, x);
            if (e.page != null) pm.getMenu().add(0, 1, 0, R.string.open_page);
            pm.getMenu().add(0, 3, 2, R.string.remove);
            pm.setOnMenuItemClickListener(item -> {
                int id = item.getItemId();
                if (id == 1) {
                    startActivity(new Intent(this, MainActivity.class)
                            .setAction(Intent.ACTION_VIEW).setData(Uri.parse(e.page))
                            .addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP));
                    finish();
                } else if (id == 3) {
                    int index = store.indexOf(e);
                    store.remove(e);
                    render();
                    Snackbar.make(findViewById(R.id.historyRoot), R.string.removed, Snackbar.LENGTH_LONG)
                            .setAction(R.string.undo, u -> {
                                store.restore(index, e);
                                render();
                            }).show();
                }
                return true;
            });
            pm.show();
        });
        return v;
    }

    private void export() {
        String text = store.exportText();
        if (text.isEmpty()) return;
        Intent i = new Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, text);
        startActivity(Intent.createChooser(i, getString(R.string.history_export)));
    }

    private void confirmClear() {
        new MaterialAlertDialogBuilder(this)
                .setMessage(R.string.history_clear_q)
                .setNegativeButton(R.string.cancel, null)
                .setPositiveButton(R.string.clear, (d, w) -> {
                    store.clear();
                    render();
                    snack(getString(R.string.history_cleared));
                })
                .show();
    }

    private void copy(String text) {
        ClipboardManager cm = (ClipboardManager) getSystemService(Context.CLIPBOARD_SERVICE);
        if (cm != null) cm.setPrimaryClip(ClipData.newPlainText("link", text));
    }

    private void snack(String msg) {
        Snackbar.make(findViewById(R.id.historyRoot), msg, Snackbar.LENGTH_SHORT).show();
    }
}
