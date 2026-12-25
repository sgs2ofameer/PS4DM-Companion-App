package io.github.sgs2ofameer.ps4companion;

import android.content.Intent;
import android.net.Uri;
import android.os.Bundle;
import android.text.format.DateUtils;
import android.view.View;
import android.webkit.CookieManager;
import android.webkit.WebStorage;
import android.webkit.WebView;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.annotation.NonNull;
import androidx.biometric.BiometricManager;
import androidx.biometric.BiometricPrompt;
import androidx.core.content.ContextCompat;

import androidx.appcompat.app.AppCompatActivity;
import androidx.appcompat.app.AppCompatDelegate;
import androidx.core.os.LocaleListCompat;

import com.google.android.material.appbar.MaterialToolbar;
import com.google.android.material.dialog.MaterialAlertDialogBuilder;
import com.google.android.material.materialswitch.MaterialSwitch;
import com.google.android.material.snackbar.Snackbar;

import org.json.JSONObject;

import java.text.NumberFormat;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.Executors;

/** General settings: search, theme, language, downloads, privacy and about. */
public class SettingsActivity extends AppCompatActivity {

    private static final String[] ENGINE_IDS = {"google", "duckduckgo", "bing", "brave"};
    private static final String[] ENGINE_NAMES = {"Google", "DuckDuckGo", "Bing", "Brave Search"};
    private static final String[] THEME_IDS = {"system", "light", "dark"};

    private AppSettings s;
    private UpdateManager updater;
    private ActivityResultLauncher<String> createBackup;
    private ActivityResultLauncher<String[]> openBackup;
    private char[] pendingBackupPassword;
    private boolean pendingIncludePasswords;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_settings);
        s = new AppSettings(this);
        updater = new UpdateManager(this, findViewById(R.id.settingsRoot));

        MaterialToolbar tb = findViewById(R.id.toolbar);
        tb.setNavigationOnClickListener(v -> finish());
        tb.setNavigationContentDescription(R.string.back);

        findViewById(R.id.rowSearch).setOnClickListener(v -> chooseEngine());
        findViewById(R.id.rowTheme).setOnClickListener(v -> chooseTheme());
        findViewById(R.id.rowLanguage).setOnClickListener(v -> chooseLanguage());
        findViewById(R.id.rowPs4).setOnClickListener(v -> Ps4Ui.showSetup(this, null));
        findViewById(R.id.rowPs4Options).setOnClickListener(v -> Ps4Ui.showOptions(this));
        bindSwitch(R.id.rowAutoSend, R.id.swAutoSend, s.autoSend(), s::setAutoSend);
        bindSwitch(R.id.rowClipboard, R.id.swClipboard, s.clipboardDetect(), s::setClipboardDetect);
        bindSwitch(R.id.rowConfirmed, R.id.swConfirmed, s.confirmedOnly(), s::setConfirmedOnly);
        bindSwitch(R.id.rowHistory, R.id.swHistory, s.saveHistory(), s::setSaveHistory);
        findViewById(R.id.rowPasswords).setOnClickListener(v -> startActivity(new Intent(this, PasswordsActivity.class)));
        findViewById(R.id.rowAbout).setOnClickListener(v -> startActivity(new Intent(this, AboutActivity.class)));
        findViewById(R.id.rowSitePerms).setOnClickListener(v -> showSitePermissions());
        findViewById(R.id.rowBackup).setOnClickListener(v -> startBackup());
        findViewById(R.id.rowRestore).setOnClickListener(v -> openBackup.launch(new String[]{"application/json", "text/plain", "application/octet-stream", "*/*"}));
        createBackup = registerForActivityResult(new ActivityResultContracts.CreateDocument("application/json"), this::writeBackup);
        openBackup = registerForActivityResult(new ActivityResultContracts.OpenDocument(), this::readBackup);
        findViewById(R.id.rowAdblock).setOnClickListener(v -> startActivity(new Intent(this, AdblockActivity.class)));
        findViewById(R.id.rowClearData).setOnClickListener(v -> confirmClearData());
        findViewById(R.id.rowClearHistory).setOnClickListener(v -> confirmClearHistory());
        findViewById(R.id.rowVersion).setOnClickListener(v -> updater.check(true));
        findViewById(R.id.rowWhatsNew).setOnClickListener(v -> Dialogs.showWhatsNew(this));
        findViewById(R.id.rowCrash).setOnClickListener(v -> Dialogs.showCrashReport(this, false));
    }

    @Override
    protected void onResume() {
        super.onResume();
        updater.onResume();
        bind();
    }

    @Override
    protected void onDestroy() {
        updater.shutdown();
        super.onDestroy();
    }

    interface BoolSetter {
        void set(boolean v);
    }

    private void bindSwitch(int rowId, int switchId, boolean value, BoolSetter setter) {
        MaterialSwitch sw = findViewById(switchId);
        sw.setChecked(value);
        sw.setOnCheckedChangeListener((b, v) -> setter.set(v));
        findViewById(rowId).setOnClickListener(v -> sw.toggle());
    }

    void bind() {
        String engine = s.searchEngine();
        for (int i = 0; i < ENGINE_IDS.length; i++)
            if (ENGINE_IDS[i].equals(engine)) text(R.id.tvSearch, ENGINE_NAMES[i]);
        text(R.id.tvTheme, getString(themeLabel(s.theme())));
        text(R.id.tvLanguage, LANGUAGE_NAMES[languageIndex()]);
        text(R.id.tvPs4, Ps4Ui.summary(this));
        text(R.id.tvPs4Options, Ps4Ui.optionsSummary(this));

        AdBlocker ab = AdBlocker.get(this);
        text(R.id.tvAdblock, ab.isEnabled()
                ? getString(R.string.adblock_on, NumberFormat.getInstance(getResources().getConfiguration().getLocales().get(0)).format(ab.ruleCount()))
                : getString(R.string.adblock_off));
        text(R.id.tvPasswords, getString(R.string.pw_count, PasswordStore.get(this).count()));
        int sites = WebExtras.all(this).size();
        text(R.id.tvSitePerms, sites == 0 ? getString(R.string.site_permissions_none) : getString(R.string.site_permissions_count, sites));
        text(R.id.tvHistoryCount, getString(R.string.history_count, LinkStore.get(this).size()));
        text(R.id.tvVersion, getString(R.string.tap_to_check, updater.currentVersion()));
        long crash = CrashLog.lastModified(this);
        text(R.id.tvCrash, crash == 0 ? getString(R.string.crash_none)
                : getString(R.string.crash_last, DateUtils.getRelativeTimeSpanString(crash, System.currentTimeMillis(), DateUtils.MINUTE_IN_MILLIS)));
    }

    private void text(int id, CharSequence t) {
        ((TextView) findViewById(id)).setText(t);
    }

    private static final String[] LANGUAGE_NAMES = {"English", "العربية", "Português (Brasil)"};
    private static final String[] LANGUAGE_TAGS = {"en", "ar", "pt-BR"};

    /** The language the screen is shown in now, as a position in LANGUAGE_TAGS. */
    private int languageIndex() {
        String language = getResources().getConfiguration().getLocales().get(0).getLanguage();
        return "ar".equals(language) ? 1 : "pt".equals(language) ? 2 : 0;
    }

    private static int themeLabel(String id) {
        return "light".equals(id) ? R.string.theme_light : "dark".equals(id) ? R.string.theme_dark : R.string.theme_system;
    }

    // ------------------------------------------------------------------ choices

    private void chooseEngine() {
        int checked = 0;
        for (int i = 0; i < ENGINE_IDS.length; i++) if (ENGINE_IDS[i].equals(s.searchEngine())) checked = i;
        new MaterialAlertDialogBuilder(this)
                .setTitle(R.string.set_search_engine)
                .setSingleChoiceItems(ENGINE_NAMES, checked, (d, which) -> {
                    s.setSearchEngine(ENGINE_IDS[which]);
                    d.dismiss();
                    bind();
                })
                .show();
    }

    private void chooseTheme() {
        String[] labels = {getString(R.string.theme_system), getString(R.string.theme_light), getString(R.string.theme_dark)};
        int checked = 0;
        for (int i = 0; i < THEME_IDS.length; i++) if (THEME_IDS[i].equals(s.theme())) checked = i;
        new MaterialAlertDialogBuilder(this)
                .setTitle(R.string.set_theme)
                .setSingleChoiceItems(labels, checked, (d, which) -> {
                    d.dismiss();
                    s.setTheme(THEME_IDS[which]);   // recreates screens with the new theme
                })
                .show();
    }

    private void chooseLanguage() {
        new MaterialAlertDialogBuilder(this)
                .setTitle(R.string.set_language)
                .setSingleChoiceItems(LANGUAGE_NAMES, languageIndex(), (d, which) -> {
                    d.dismiss();
                    AppCompatDelegate.setApplicationLocales(LocaleListCompat.forLanguageTags(LANGUAGE_TAGS[which]));
                })
                .show();
    }

    private void confirmClearData() {
        new MaterialAlertDialogBuilder(this)
                .setTitle(R.string.set_clear_data)
                .setMessage(R.string.clear_data_q)
                .setNegativeButton(R.string.cancel, null)
                .setPositiveButton(R.string.clear, (d, w) -> {
                    CookieManager.getInstance().removeAllCookies(null);
                    CookieManager.getInstance().flush();
                    WebStorage.getInstance().deleteAllData();
                    try {
                        WebView tmp = new WebView(this);
                        tmp.clearCache(true);
                        tmp.clearFormData();
                        tmp.destroy();
                    } catch (Exception ignored) {
                    }
                    snack(getString(R.string.data_cleared));
                })
                .show();
    }

    private void confirmClearHistory() {
        new MaterialAlertDialogBuilder(this)
                .setMessage(R.string.history_clear_q)
                .setNegativeButton(R.string.cancel, null)
                .setPositiveButton(R.string.clear, (d, w) -> {
                    LinkStore.get(this).clear();
                    bind();
                    snack(getString(R.string.history_cleared));
                })
                .show();
    }

    // ------------------------------------------------------------------ site permissions

    private void showSitePermissions() {
        Map<String, List<String[]>> all = WebExtras.all(this);
        if (all.isEmpty()) {
            snack(getString(R.string.site_permissions_none));
            return;
        }
        List<String> hosts = new ArrayList<>(all.keySet());
        String[] lines = new String[hosts.size()];
        for (int i = 0; i < lines.length; i++) {
            StringBuilder sb = new StringBuilder(hosts.get(i));
            for (String[] r : all.get(hosts.get(i))) {
                sb.append("\n").append(WebExtras.resourceLabel(this, r[0])).append(": ")
                        .append(getString("allow".equals(r[1]) ? R.string.perm_allowed : R.string.perm_blocked));
            }
            lines[i] = sb.toString();
        }
        new MaterialAlertDialogBuilder(this)
                .setTitle(R.string.site_permissions)
                .setItems(lines, (d, which) -> {
                    WebExtras.forget(this, hosts.get(which));
                    snack(getString(R.string.perm_reset, hosts.get(which)));
                    bind();
                })
                .setPositiveButton(R.string.close, null)
                .show();
        snack(getString(R.string.perm_forget));
    }

    // ------------------------------------------------------------------ backup & restore

    private void startBackup() {
        new MaterialAlertDialogBuilder(this)
                .setIcon(R.drawable.ic_backup)
                .setTitle(R.string.backup_include_q)
                .setMessage(R.string.backup_include_msg)
                .setNeutralButton(R.string.cancel, null)
                .setNegativeButton(R.string.backup_without_pw, (d, w) -> {
                    pendingIncludePasswords = false;
                    pendingBackupPassword = null;
                    createBackup.launch(backupFileName());
                })
                .setPositiveButton(R.string.backup_with_pw, (d, w) -> withScreenLock(this::askNewBackupPassword))
                .show();
    }

    private void askNewBackupPassword() {
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        int pad = (int) (24 * getResources().getDisplayMetrics().density);
        box.setPadding(pad, pad / 3, pad, 0);
        EditText p1 = passwordField(getString(R.string.backup_pass_hint));
        EditText p2 = passwordField(getString(R.string.backup_pass_confirm));
        box.addView(p1);
        box.addView(p2);
        androidx.appcompat.app.AlertDialog dlg = new MaterialAlertDialogBuilder(this)
                .setTitle(R.string.backup_pass_title)
                .setMessage(R.string.backup_pass_msg)
                .setView(box)
                .setNegativeButton(R.string.cancel, null)
                .setPositiveButton(R.string.ok, null)
                .show();
        dlg.getButton(androidx.appcompat.app.AlertDialog.BUTTON_POSITIVE).setOnClickListener(v -> {
            String a = p1.getText().toString(), b = p2.getText().toString();
            if (a.length() < 6) {
                p1.setError(getString(R.string.backup_pass_short));
                return;
            }
            if (!a.equals(b)) {
                p2.setError(getString(R.string.backup_pass_mismatch));
                return;
            }
            pendingIncludePasswords = true;
            pendingBackupPassword = a.toCharArray();
            dlg.dismiss();
            createBackup.launch(backupFileName());
        });
    }

    private EditText passwordField(String hint) {
        EditText e = new EditText(this);
        e.setHint(hint);
        e.setInputType(android.text.InputType.TYPE_CLASS_TEXT | android.text.InputType.TYPE_TEXT_VARIATION_PASSWORD);
        e.setImportantForAutofill(View.IMPORTANT_FOR_AUTOFILL_NO);
        e.setSingleLine(true);
        return e;
    }

    private String backupFileName() {
        return "PS4DMCompanion-backup-" + new SimpleDateFormat("yyyy-MM-dd", Locale.ROOT).format(new Date()) + ".json";
    }

    private void writeBackup(Uri uri) {
        char[] pw = pendingBackupPassword;
        boolean withPw = pendingIncludePasswords;
        pendingBackupPassword = null;
        if (uri == null) return;
        Executors.newSingleThreadExecutor().execute(() -> {
            boolean ok;
            try {
                BackupManager.write(this, uri, BackupManager.build(this, withPw ? pw : null));
                ok = true;
            } catch (Exception e) {
                ok = false;
            } finally {
                if (pw != null) java.util.Arrays.fill(pw, '\0');
            }
            boolean done = ok;
            runOnUiThread(() -> snack(getString(done ? R.string.backup_saved : R.string.backup_failed)));
        });
    }

    private void readBackup(Uri uri) {
        if (uri == null) return;
        JSONObject backup = BackupManager.read(this, uri);
        if (backup == null) {
            snack(getString(R.string.restore_invalid));
            return;
        }
        if (BackupManager.hasPasswords(backup)) askRestorePassword(backup);
        else confirmRestore(backup, null);
    }

    private void askRestorePassword(JSONObject backup) {
        LinearLayout box = new LinearLayout(this);
        int pad = (int) (24 * getResources().getDisplayMetrics().density);
        box.setPadding(pad, pad / 3, pad, 0);
        EditText p = passwordField(getString(R.string.backup_pass_hint));
        box.addView(p, new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT));
        androidx.appcompat.app.AlertDialog dlg = new MaterialAlertDialogBuilder(this)
                .setTitle(R.string.backup_pass_title)
                .setMessage(R.string.restore_pass_msg)
                .setView(box)
                .setNeutralButton(R.string.restore_skip_pw, (d, w) -> confirmRestore(backup, null))
                .setNegativeButton(R.string.cancel, null)
                .setPositiveButton(R.string.ok, null)
                .show();
        dlg.getButton(androidx.appcompat.app.AlertDialog.BUTTON_POSITIVE).setOnClickListener(v -> {
            char[] pw = p.getText().toString().toCharArray();
            try {
                BackupManager.checkPassword(backup, pw);
            } catch (Exception e) {
                p.setError(getString(R.string.restore_wrong_pass));
                return;
            }
            dlg.dismiss();
            confirmRestore(backup, pw);
        });
    }

    private void confirmRestore(JSONObject backup, char[] password) {
        String when = java.text.DateFormat.getDateTimeInstance(java.text.DateFormat.MEDIUM, java.text.DateFormat.SHORT)
                .format(new Date(backup.optLong("created")));
        new MaterialAlertDialogBuilder(this)
                .setIcon(R.drawable.ic_restore)
                .setTitle(R.string.restore_confirm_title)
                .setMessage(getString(R.string.restore_confirm_msg, when))
                .setNegativeButton(R.string.cancel, null)
                .setPositiveButton(R.string.restore_button, (d, w) -> {
                    try {
                        int added = BackupManager.restore(this, backup, password);
                        Toast.makeText(this, added > 0 ? getString(R.string.restore_done_pw, added) : getString(R.string.restore_done), Toast.LENGTH_LONG).show();
                        findViewById(R.id.settingsRoot).postDelayed(() -> BackupManager.restartApp(this), 900);
                    } catch (Exception e) {
                        snack(getString(R.string.restore_failed));
                    } finally {
                        if (password != null) java.util.Arrays.fill(password, '\0');
                    }
                })
                .show();
    }

    /** Runs the action after the user unlocks with the screen lock. */
    private void withScreenLock(Runnable action) {
        int auth = BiometricManager.Authenticators.BIOMETRIC_WEAK | BiometricManager.Authenticators.DEVICE_CREDENTIAL;
        if (BiometricManager.from(this).canAuthenticate(auth) != BiometricManager.BIOMETRIC_SUCCESS) {
            new MaterialAlertDialogBuilder(this)
                    .setMessage(R.string.pw_no_lock)
                    .setPositiveButton(R.string.close, null)
                    .show();
            return;
        }
        new BiometricPrompt(this, ContextCompat.getMainExecutor(this), new BiometricPrompt.AuthenticationCallback() {
            @Override
            public void onAuthenticationSucceeded(@NonNull BiometricPrompt.AuthenticationResult result) {
                action.run();
            }
        }).authenticate(new BiometricPrompt.PromptInfo.Builder()
                .setTitle(getString(R.string.pw_auth_title))
                .setSubtitle(getString(R.string.backup_auth_sub))
                .setAllowedAuthenticators(auth)
                .build());
    }

    private void snack(String msg) {
        Snackbar.make(findViewById(R.id.settingsRoot), msg, Snackbar.LENGTH_SHORT).show();
    }
}
