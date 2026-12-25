package io.github.sgs2ofameer.ps4companion;

import android.content.ClipData;
import android.content.ClipDescription;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.Intent;
import android.content.res.ColorStateList;
import android.os.Build;
import android.os.Bundle;
import android.os.PersistableBundle;
import android.provider.Settings;
import android.text.Editable;
import android.text.TextWatcher;
import android.view.View;
import android.view.WindowManager;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.appcompat.app.AppCompatActivity;
import androidx.biometric.BiometricManager;
import androidx.biometric.BiometricPrompt;
import androidx.core.content.ContextCompat;

import com.google.android.material.appbar.MaterialToolbar;
import com.google.android.material.dialog.MaterialAlertDialogBuilder;
import com.google.android.material.divider.MaterialDivider;
import com.google.android.material.materialswitch.MaterialSwitch;
import com.google.android.material.snackbar.Snackbar;
import com.google.android.material.textfield.TextInputLayout;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;

/** Saved passwords. Viewing or editing a password requires the phone's screen lock. */
public class PasswordsActivity extends AppCompatActivity {

    private static final int AUTH = BiometricManager.Authenticators.BIOMETRIC_WEAK
            | BiometricManager.Authenticators.DEVICE_CREDENTIAL;
    private static final long AUTH_VALID_MS = 60_000;
    private static final int[] COLORS = {0xFF5B6CF0, 0xFF00897B, 0xFFE8710A, 0xFFD81B60, 0xFF8E24AA, 0xFF1E88E5, 0xFF43A047, 0xFF6D4C41};

    private PasswordStore store;
    private LinearLayout list, neverList;
    private TextView empty, neverEmpty;
    private EditText search;
    private long authUntil;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        // Keep passwords out of screenshots and the recent-apps preview
        getWindow().setFlags(WindowManager.LayoutParams.FLAG_SECURE, WindowManager.LayoutParams.FLAG_SECURE);
        setContentView(R.layout.activity_passwords);
        store = PasswordStore.get(this);

        MaterialToolbar tb = findViewById(R.id.toolbar);
        tb.setNavigationOnClickListener(v -> finish());
        tb.setNavigationContentDescription(R.string.back);

        list = findViewById(R.id.pwList);
        neverList = findViewById(R.id.neverList);
        empty = findViewById(R.id.pwEmpty);
        neverEmpty = findViewById(R.id.neverEmpty);
        search = findViewById(R.id.pwSearch);

        MaterialSwitch swSave = findViewById(R.id.swOfferSave);
        MaterialSwitch swFill = findViewById(R.id.swOfferFill);
        swSave.setChecked(store.saveEnabled());
        swFill.setChecked(store.fillEnabled());
        swSave.setOnCheckedChangeListener((b, v) -> store.setSaveEnabled(v));
        swFill.setOnCheckedChangeListener((b, v) -> store.setFillEnabled(v));
        findViewById(R.id.rowOfferSave).setOnClickListener(v -> swSave.toggle());
        findViewById(R.id.rowOfferFill).setOnClickListener(v -> swFill.toggle());
        MaterialSwitch swAuto = findViewById(R.id.swAutoFill);
        swAuto.setChecked(store.autoFillEnabled());
        swAuto.setEnabled(store.fillEnabled());
        swAuto.setOnCheckedChangeListener((b, v) -> store.setAutoFillEnabled(v));
        findViewById(R.id.rowAutoFill).setOnClickListener(v -> { if (swAuto.isEnabled()) swAuto.toggle(); });
        swFill.setOnCheckedChangeListener((b, v) -> {
            store.setFillEnabled(v);
            swAuto.setEnabled(v);
        });

        if (store.isBroken()) findViewById(R.id.pwWarning).setVisibility(View.VISIBLE);

        search.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int a, int b, int c) { }
            @Override public void onTextChanged(CharSequence s, int a, int b, int c) { }
            @Override public void afterTextChanged(Editable s) { render(); }
        });
        render();
    }

    private void render() {
        String q = search.getText().toString().trim().toLowerCase(Locale.ROOT);
        list.removeAllViews();
        int shown = 0;
        for (PasswordStore.Cred c : store.all()) {
            if (!q.isEmpty() && !c.host.contains(q) && !c.user.toLowerCase(Locale.ROOT).contains(q)) continue;
            if (shown++ > 0) list.addView(divider());
            list.addView(row(c));
        }
        empty.setVisibility(shown == 0 ? View.VISIBLE : View.GONE);

        neverList.removeAllViews();
        List<String> never = new ArrayList<>(store.neverSites());
        Collections.sort(never);
        neverEmpty.setVisibility(never.isEmpty() ? View.VISIBLE : View.GONE);
        for (String h : never) {
            View r = getLayoutInflater().inflate(R.layout.item_allowed, neverList, false);
            ((TextView) r.findViewById(R.id.allowedHost)).setText(h);
            r.findViewById(R.id.allowedRemove).setOnClickListener(v -> {
                store.removeNever(h);
                render();
            });
            neverList.addView(r);
        }
    }

    private View row(PasswordStore.Cred c) {
        View v = getLayoutInflater().inflate(R.layout.item_password, list, false);
        TextView av = v.findViewById(R.id.pwAvatar);
        av.setText(c.host.isEmpty() ? "?" : c.host.substring(0, 1).toUpperCase(Locale.ROOT));
        av.setBackgroundTintList(ColorStateList.valueOf(COLORS[Math.abs(c.host.hashCode()) % COLORS.length]));
        ((TextView) v.findViewById(R.id.pwHost)).setText(c.host);
        ((TextView) v.findViewById(R.id.pwUser)).setText(c.user.isEmpty() ? getString(R.string.pw_no_username) : c.user);
        v.setOnClickListener(x -> withAuth(() -> showDetails(c)));
        v.setOnLongClickListener(x -> {
            confirmDelete(c);
            return true;
        });
        return v;
    }

    private View divider() {
        MaterialDivider d = new MaterialDivider(this);
        int inset = (int) (16 * getResources().getDisplayMetrics().density);
        d.setDividerInsetStart(inset);
        d.setDividerInsetEnd(inset);
        return d;
    }

    // ------------------------------------------------------------------ details

    private void showDetails(PasswordStore.Cred c) {
        View form = getLayoutInflater().inflate(R.layout.dialog_password, null);
        EditText user = form.findViewById(R.id.dpUser);
        EditText pass = form.findViewById(R.id.dpPass);
        user.setText(c.user);
        pass.setText(c.pass);
        TextInputLayout userLayout = form.findViewById(R.id.dpUserLayout);
        userLayout.setEndIconOnClickListener(v -> {
            copy(user.getText().toString(), false);
            snack(getString(R.string.pw_copied_user));
        });
        form.findViewById(R.id.dpCopyPass).setOnClickListener(v -> {
            copy(pass.getText().toString(), true);
            snack(getString(R.string.pw_copied_pass));
        });
        new MaterialAlertDialogBuilder(this)
                .setTitle(c.host)
                .setView(form)
                .setNeutralButton(R.string.delete, (d, w) -> confirmDelete(c))
                .setNegativeButton(R.string.close, null)
                .setPositiveButton(R.string.save, (d, w) -> {
                    String p = pass.getText().toString();
                    if (p.isEmpty()) return;
                    store.update(c, user.getText().toString().trim(), p);
                    render();
                    snack(getString(R.string.pw_updated));
                })
                .show();
    }

    private void confirmDelete(PasswordStore.Cred c) {
        new MaterialAlertDialogBuilder(this)
                .setMessage(getString(R.string.pw_delete_q, c.host))
                .setNegativeButton(R.string.cancel, null)
                .setPositiveButton(R.string.delete, (d, w) -> {
                    store.remove(c);
                    render();
                    Snackbar.make(findViewById(R.id.pwRoot), R.string.pw_deleted, Snackbar.LENGTH_LONG)
                            .setAction(R.string.undo, u -> {
                                store.restore(c);
                                render();
                            }).show();
                })
                .show();
    }

    // ------------------------------------------------------------------ screen lock

    private void withAuth(Runnable action) {
        if (System.currentTimeMillis() < authUntil) {
            action.run();
            return;
        }
        int can = BiometricManager.from(this).canAuthenticate(AUTH);
        if (can != BiometricManager.BIOMETRIC_SUCCESS) {
            new MaterialAlertDialogBuilder(this)
                    .setMessage(R.string.pw_no_lock)
                    .setNegativeButton(R.string.close, null)
                    .setPositiveButton(R.string.pw_open_security, (d, w) -> {
                        try {
                            startActivity(new Intent(Settings.ACTION_SECURITY_SETTINGS));
                        } catch (Exception ignored) {
                        }
                    })
                    .show();
            return;
        }
        BiometricPrompt prompt = new BiometricPrompt(this, ContextCompat.getMainExecutor(this),
                new BiometricPrompt.AuthenticationCallback() {
                    @Override
                    public void onAuthenticationSucceeded(@NonNull BiometricPrompt.AuthenticationResult result) {
                        authUntil = System.currentTimeMillis() + AUTH_VALID_MS;
                        action.run();
                    }
                });
        prompt.authenticate(new BiometricPrompt.PromptInfo.Builder()
                .setTitle(getString(R.string.pw_auth_title))
                .setSubtitle(getString(R.string.pw_auth_sub))
                .setAllowedAuthenticators(AUTH)
                .build());
    }

    @Override
    protected void onStop() {
        super.onStop();
        authUntil = 0;   // ask again after leaving the screen
    }

    private void copy(String text, boolean sensitive) {
        ClipboardManager cm = (ClipboardManager) getSystemService(Context.CLIPBOARD_SERVICE);
        if (cm == null) return;
        ClipData clip = ClipData.newPlainText(sensitive ? "password" : "username", text);
        if (sensitive) {
            // Hides the password in the clipboard preview on Android 13+
            PersistableBundle extras = new PersistableBundle();
            if (Build.VERSION.SDK_INT >= 33) extras.putBoolean(ClipDescription.EXTRA_IS_SENSITIVE, true);
            else extras.putBoolean("android.content.extra.IS_SENSITIVE", true);
            clip.getDescription().setExtras(extras);
        }
        cm.setPrimaryClip(clip);
    }

    private void snack(String msg) {
        Snackbar.make(findViewById(R.id.pwRoot), msg, Snackbar.LENGTH_SHORT).show();
    }
}
