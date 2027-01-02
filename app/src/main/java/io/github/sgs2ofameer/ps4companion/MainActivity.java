package io.github.sgs2ofameer.ps4companion;

import android.animation.Animator;
import android.animation.AnimatorListenerAdapter;
import android.animation.Keyframe;
import android.animation.ObjectAnimator;
import android.animation.PropertyValuesHolder;
import android.annotation.SuppressLint;
import android.content.ClipData;
import android.content.ClipDescription;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.res.ColorStateList;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.Message;
import android.os.Parcel;
import android.text.format.Formatter;
import android.view.Menu;
import android.util.Property;
import android.view.View;
import android.view.ViewGroup;
import android.view.inputmethod.EditorInfo;
import android.view.inputmethod.InputMethodManager;
import android.webkit.CookieManager;
import android.webkit.GeolocationPermissions;
import android.webkit.PermissionRequest;
import android.webkit.ValueCallback;
import android.webkit.WebResourceError;
import android.webkit.JavascriptInterface;
import android.webkit.URLUtil;
import android.webkit.WebChromeClient;
import android.webkit.WebResourceRequest;
import android.webkit.WebResourceResponse;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.GridLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import androidx.swiperefreshlayout.widget.SwipeRefreshLayout;
import androidx.activity.OnBackPressedCallback;
import androidx.appcompat.app.AppCompatActivity;
import androidx.appcompat.view.menu.MenuBuilder;
import androidx.appcompat.widget.PopupMenu;
import androidx.appcompat.widget.TooltipCompat;
import androidx.core.content.ContextCompat;
import androidx.core.widget.NestedScrollView;
import androidx.webkit.ProfileStore;
import androidx.webkit.WebMessageCompat;
import androidx.webkit.WebViewCompat;
import androidx.webkit.WebViewFeature;

import com.google.android.material.bottomsheet.BottomSheetBehavior;
import com.google.android.material.bottomsheet.BottomSheetDialog;
import com.google.android.material.button.MaterialButton;
import com.google.android.material.card.MaterialCardView;
import com.google.android.material.chip.Chip;
import com.google.android.material.color.MaterialColors;
import com.google.android.material.dialog.MaterialAlertDialogBuilder;
import com.google.android.material.progressindicator.LinearProgressIndicator;
import com.google.android.material.snackbar.Snackbar;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.regex.Pattern;

public class MainActivity extends AppCompatActivity implements AdBlocker.Listener {

    /** File extensions treated as download links */
    private static final Pattern FILE_EXT = Pattern.compile(
            "\\.(zip|rar|7z|tar|gz|tgz|bz2|xz|zst|iso|img|bin|exe|msi|apk|apks|xapk|obb|dmg|pkg|deb|rpm|appimage|jar"
                    + "|mp4|mkv|avi|mov|wmv|flv|webm|m4v|mpg|mpeg|3gp|mp3|flac|wav|aac|m4a|ogg|opus"
                    + "|pdf|epub|mobi|azw3|cbz|cbr|doc|docx|xls|xlsx|ppt|pptx|torrent"
                    + "|part\\d+|r\\d{2}|z\\d{2}|\\d{3})$",
            Pattern.CASE_INSENSITIVE);


    private static final String DESKTOP_UA =
            "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/129.0.0.0 Safari/537.36";

    private static final int[] AVATAR_COLORS = {
            0xFF5B6CF0, 0xFF00897B, 0xFFE8710A, 0xFFD81B60,
            0xFF8E24AA, 0xFF1E88E5, 0xFF43A047, 0xFF6D4C41
    };

    static class LinkItem {
        String url, name, source, cookies, referer, mime;
        boolean incognito;
        long size = -1;
        boolean confirmed;
        boolean sent;          // already sent to the PS4
        long time;
    }

    /** One browser tab. A tab shows either the home screen or its WebView. */
    static class Tab {
        String id = java.util.UUID.randomUUID().toString();
        boolean incognito;
        boolean paused;
        String openerId;               // the tab whose page or link opened this one
        boolean popup;                 // opened by a site as a popup window
        int popupBase = -1;            // popup: history position it had before the user navigated inside it
        boolean loginForm, loginDismissed;   // saved-login bar state for the current page
        String autoFilledUser;                // login filled automatically on this page, if any
        String lastUser, lastUserHost, prevPageHost;
        volatile boolean innerScrolled;   // the last touch began in a scrolled part of the page
        String errorTitle, errorMessage, errorDetail;
        long lastDownloadAt;
        Runnable pauseTask;
        WebView web;
        String url;                    // last known page URL (also used for lazy restore)
        volatile String pageUrl;       // readable from background threads
        String title;
        boolean home = true;
        boolean loaded;
        Bitmap thumb;
        int progress = 100;
        final AtomicInteger blocked = new AtomicInteger();
    }

    // Kept static so captured links survive a language switch (activity recreation)
    static final LinkedHashMap<String, LinkItem> LINKS = new LinkedHashMap<>();
    static final Set<String> PAGE_URLS = new HashSet<>();

    private View root;
    private FrameLayout webContainer;
    private SwipeRefreshLayout pullRefresh;
    private EditText urlBox;
    private ImageView urlIcon;
    private LinearProgressIndicator progress;
    private NestedScrollView homeView;
    private GridLayout favGrid;
    private TextView favEmpty, tabCount, switcherTitle;
    private MaterialButton btnHome, btnStar, btnPaste, btnFavs;
    private View btnTabs, tabSwitcher;
    private GridLayout tabGrid;
    private View btnLinks, captureBar;
    private ImageView linksPlane;
    private TextView linksBadge, captureName;
    private LinkItem captured;
    private ObjectAnimator planeAnim;
    private final Runnable hideCapture = this::hideCaptureBar;

    private BottomSheetDialog sheet;
    private BottomSheetDialog favSheet;
    private GridLayout favSheetGrid;
    private TextView favSheetEmpty;
    private LinearLayout sheetList;
    private View sheetEmpty;
    private TextView sheetTitle;

    private final List<Tab> tabs = new ArrayList<>();
    private Tab cur;

    private Favorites favorites;
    private PasswordStore passwords;
    private WebExtras extras;
    private View errorView;
    private String passJs = "";
    private View loginBar;
    private TextView loginText;
    private BottomSheetDialog savePwSheet;
    private AppSettings settings;
    private LinkStore linkStore;
    private Chip chipConfirmed;
    private UpdateManager updater;
    private AdBlocker adblock;
    private String injectJs = "";
    private String mobileUa;
    private boolean desktopMode = false;
    private final Handler ui = new Handler(Looper.getMainLooper());

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_main);

        root = findViewById(R.id.root);
        webContainer = findViewById(R.id.webContainer);
        pullRefresh = findViewById(R.id.pullRefresh);
        // a long pull, so that ordinary scrolling never reloads by accident
        pullRefresh.setDistanceToTriggerSync(Math.round(140 * getResources().getDisplayMetrics().density));
        pullRefresh.setOnChildScrollUpCallback((parent, child) -> cur == null || cur.home || cur.web == null
                || cur.web.getScrollY() > 0 || cur.innerScrolled);
        pullRefresh.setOnRefreshListener(() -> {
            if (!cur.home && cur.web != null) cur.web.reload();
            else pullRefresh.setRefreshing(false);
        });
        urlBox = findViewById(R.id.urlBox);
        urlIcon = findViewById(R.id.urlIcon);
        progress = findViewById(R.id.progress);
        homeView = findViewById(R.id.home);
        favGrid = findViewById(R.id.favGrid);
        favEmpty = findViewById(R.id.favEmpty);
        btnHome = findViewById(R.id.btnHome);
        btnStar = findViewById(R.id.btnStar);
        btnFavs = findViewById(R.id.btnFavs);
        btnPaste = findViewById(R.id.btnPaste);
        btnTabs = findViewById(R.id.btnTabs);
        tabCount = findViewById(R.id.tabCount);
        tabSwitcher = findViewById(R.id.tabSwitcher);
        tabGrid = findViewById(R.id.tabGrid);
        switcherTitle = findViewById(R.id.switcherTitle);
        btnLinks = findViewById(R.id.btnLinks);
        linksPlane = findViewById(R.id.linksPlane);
        linksBadge = findViewById(R.id.linksBadge);
        captureBar = findViewById(R.id.captureBar);
        captureName = findViewById(R.id.captureName);
        // from Android 13 the system shows its "copied" preview at the bottom: stay above it
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            ((ViewGroup.MarginLayoutParams) captureBar.getLayoutParams()).bottomMargin = dp(112);
        }
        DragSort.attach(tabGrid, new DragSort.Listener() {
            @Override
            public void reordered(List<Object> order) {
                if (order.size() != tabs.size() || !tabs.containsAll((List<?>) order)) return;
                tabs.clear();
                for (Object t : order) tabs.add((Tab) t);
                saveTabs();
                renderSwitcher();
            }

            @Override
            public void held(View card) {
            }
        });

        favorites = new Favorites(this);
        settings = new AppSettings(this);
        linkStore = LinkStore.get(this);
        passwords = PasswordStore.get(this);
        extras = new WebExtras(this);
        errorView = findViewById(R.id.errorView);
        findViewById(R.id.errorRetry).setOnClickListener(v -> {
            if (cur.web == null) return;
            cur.errorTitle = null;
            updateErrorView();
            if (cur.url != null) cur.web.loadUrl(cur.url);
            else cur.web.reload();
        });
        passJs = readAsset("passwords.js");
        loginBar = findViewById(R.id.loginBar);
        loginText = findViewById(R.id.loginText);
        findViewById(R.id.loginFill).setOnClickListener(v -> fillLogin());
        findViewById(R.id.loginClose).setOnClickListener(v -> {
            cur.loginDismissed = true;
            updateLoginBar();
        });
        updater = new UpdateManager(this, root);
        adblock = AdBlocker.get(this);
        adblock.init();
        injectJs = readAsset("inject.js");
        mobileUa = WebSettings.getDefaultUserAgent(this).replace("; wv", "").replaceAll("Version/\\d+(\\.\\d+)* ", "");
        desktopMode = getSharedPreferences("settings", MODE_PRIVATE).getBoolean("desktop", false);
        CookieManager.getInstance().setAcceptCookie(true);
        buildSteps();

        MaterialButton btnMenu = findViewById(R.id.btnMenu);
        TooltipCompat.setTooltipText(btnPaste, getString(R.string.paste_open));
        TooltipCompat.setTooltipText(btnMenu, getString(R.string.more));
        TooltipCompat.setTooltipText(btnHome, getString(R.string.home));
        TooltipCompat.setTooltipText(btnFavs, getString(R.string.favorites));
        TooltipCompat.setTooltipText(btnLinks, getString(R.string.captured_links));
        TooltipCompat.setTooltipText(btnTabs, getString(R.string.switch_tabs));

        btnPaste.setOnClickListener(v -> pasteAndOpen());
        findViewById(R.id.btnPasteOpen).setOnClickListener(v -> pasteAndOpen());
        btnMenu.setOnClickListener(this::showMenu);
        btnHome.setOnClickListener(v -> goHome());
        btnStar.setOnClickListener(v -> toggleFavorite());
        View btnPs4 = findViewById(R.id.btnPs4);
        TooltipCompat.setTooltipText(btnPs4, getString(R.string.ps4_open));
        btnPs4.setOnClickListener(v -> openPs4());
        btnFavs.setOnClickListener(v -> openFavSheet());
        btnTabs.setOnClickListener(v -> openSwitcher());
        btnTabs.setOnLongClickListener(v -> {
            showTabsMenu(v);
            return true;
        });
        findViewById(R.id.btnAddFav).setOnClickListener(v -> editFavorite(null));
        findViewById(R.id.btnSwitcherClose).setOnClickListener(v -> closeSwitcher());
        findViewById(R.id.btnSwitcherNew).setOnClickListener(v -> {
            switchTo(newTab(false));
            closeSwitcher();
        });
        findViewById(R.id.btnSwitcherMenu).setOnClickListener(v -> {
            PopupMenu pm = new PopupMenu(this, v);
            pm.getMenu().add(R.string.close_all_tabs);
            pm.setOnMenuItemClickListener(i -> {
                closeAllTabs();
                return true;
            });
            pm.show();
        });
        btnLinks.setOnClickListener(v -> openSheet());
        captureName.setOnClickListener(v -> openSheet());
        findViewById(R.id.captureCopy).setOnClickListener(v -> {
            if (captured == null) return;
            copy(captured.url);
            snack(getString(R.string.copied));
        });
        findViewById(R.id.captureSend).setOnClickListener(v -> {
            LinkItem it = captured;
            hideCaptureBar();
            if (it == null) return;
            recordHistory(it);
            sendToPs4(Collections.singletonList(it));
        });
        findViewById(R.id.captureClose).setOnClickListener(v -> hideCaptureBar());
        urlBox.setOnEditorActionListener((v, actionId, ev) -> {
            if (actionId == EditorInfo.IME_ACTION_GO) {
                openFromBox();
                return true;
            }
            return false;
        });

        getOnBackPressedDispatcher().addCallback(this, new OnBackPressedCallback(true) {
            @Override
            public void handleOnBackPressed() {
                onBack();
            }
        });

        renderFavorites();
        restoreTabs();
        if (!handleIntent(getIntent())) switchTo(cur != null ? cur : tabs.get(0));
        if (savedInstanceState == null) {
            updater.autoCheck();
            Dialogs.maybeShowCrash(this, settings);
            Dialogs.maybeShowWhatsNew(this, settings);
            deleteIncognitoProfile();
        }
        // Asked on every opening until the console is linked. Outside the block above: a restart of
        // this screen (dark mode, language) must not lose the window, nor bring back a closed one.
        if (savedInstanceState == null) Ps4Ui.setupClosed = false;
        if (!Ps4Ui.isLinked(this) && !Ps4Ui.setupClosed) {
            Ps4Ui.showSetup(this, () -> Ps4Ui.showOptions(this));
        }
    }

    /** Goes to PS4DM's own page: the tab already showing it, or a new one. */
    private void openPs4() {
        if (!Ps4Ui.isConfigured(this)) {
            Ps4Ui.showSetup(this, this::openPs4);
            return;
        }
        if (!cur.home && Ps4Ui.isPs4Page(this, cur.url)) return;
        for (Tab t : tabs) {
            if (!t.home && Ps4Ui.isPs4Page(this, t.url)) {
                switchTo(t);
                return;
            }
        }
        String address = Ps4Ui.address(this) + "/";
        if (cur.home && cur.web == null) load(address);
        else openChildTab(cur, address, true, false);
    }

    @Override
    public void onWindowFocusChanged(boolean hasFocus) {
        super.onWindowFocusChanged(hasFocus);
        if (hasFocus) ui.postDelayed(this::checkClipboard, 400);
    }

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        setIntent(intent);
        handleIntent(intent);
    }

    @Override
    protected void onStart() {
        super.onStart();
        adblock.addListener(this);
    }

    @Override
    protected void onStop() {
        adblock.removeListener(this);
        super.onStop();
    }

    @Override
    protected void onResume() {
        super.onResume();
        updater.onResume();
    }

    @Override
    protected void onPause() {
        saveTabs();
        super.onPause();
    }

    @Override
    protected void onDestroy() {
        if (extras.isFullscreen()) extras.hideFullscreen();
        updater.shutdown();
        if (sheet != null) sheet.dismiss();
        if (favSheet != null) favSheet.dismiss();
        if (savePwSheet != null) savePwSheet.dismiss();
        for (Tab t : tabs) destroyWeb(t);
        super.onDestroy();
    }

    @Override
    public void onAdBlockChanged() {
        // nothing to refresh on this screen; menu reads the state when opened
    }

    // ------------------------------------------------------------------ Language

    /** English by default on first launch, regardless of the phone's language. */


    // ------------------------------------------------------------------ Tabs

    private Tab newTab(boolean afterCurrent) {
        Tab t = new Tab();
        int idx = afterCurrent && cur != null ? tabs.indexOf(cur) + 1 : tabs.size();
        tabs.add(Math.max(0, Math.min(idx, tabs.size())), t);
        updateTabCount();
        return t;
    }

    private void switchTo(Tab t) {
        if (t == null) return;
        if (cur != null && cur != t) {
            captureThumb(cur);
            schedulePause(cur);
        }
        cur = t;
        resumeTab(t);
        if (!t.home) {
            ensureWeb(t);
            if (!t.loaded && t.url != null) {
                t.loaded = true;
                if (!restoreHistory(t)) t.web.loadUrl(t.url);
            }
        }
        showCurrent();
    }

    // ---- Idle background tabs are paused to save battery

    private static final long PAUSE_AFTER = 10 * 60 * 1000L;

    private void schedulePause(Tab t) {
        if (t.web == null) return;
        if (t.pauseTask != null) ui.removeCallbacks(t.pauseTask);
        t.pauseTask = () -> {
            if (t == cur || t.web == null) return;
            if (t.progress < 100) {               // still loading: check again later
                ui.postDelayed(t.pauseTask, PAUSE_AFTER);
                return;
            }
            t.web.onPause();
            t.paused = true;
        };
        ui.postDelayed(t.pauseTask, PAUSE_AFTER);
    }

    private void resumeTab(Tab t) {
        if (t.pauseTask != null) {
            ui.removeCallbacks(t.pauseTask);
            t.pauseTask = null;
        }
        if (t.paused && t.web != null) t.web.onResume();
        t.paused = false;
    }

    // ---- Incognito tabs use a separate WebView profile (cookies/storage not shared or kept)

    static final String INCOGNITO_PROFILE = "incognito";

    static boolean incognitoSupported() {
        try {
            return WebViewFeature.isFeatureSupported(WebViewFeature.MULTI_PROFILE);
        } catch (Throwable t) {
            return false;
        }
    }

    private void newIncognitoTab() {
        if (!incognitoSupported()) {
            snack(getString(R.string.incognito_unsupported));
            return;
        }
        Tab t = newTab(true);
        t.incognito = true;
        switchTo(t);
        snack(getString(R.string.incognito_note));
    }

    private boolean hasIncognitoTabs() {
        for (Tab t : tabs) if (t.incognito && t.web != null) return true;
        return false;
    }

    /** Wipes incognito cookies and storage once no incognito tab is open. */
    private void deleteIncognitoProfile() {
        if (!incognitoSupported() || hasIncognitoTabs()) return;
        ui.post(() -> {
            try {
                ProfileStore.getInstance().deleteProfile(INCOGNITO_PROFILE);
            } catch (Throwable ignored) {
                // not created yet, or still in use
            }
        });
    }

    private CookieManager cookiesFor(Tab t) {
        if (t != null && t.incognito && incognitoSupported()) {
            try {
                return ProfileStore.getInstance().getOrCreateProfile(INCOGNITO_PROFILE).getCookieManager();
            } catch (Throwable ignored) {
            }
        }
        return CookieManager.getInstance();
    }

    /** Opens a URL in a new tab next to the current one. */
    private void openInNewTab(String url, boolean switchToIt) {
        openInNewTab(url, switchToIt, false);
    }

    private Tab openInNewTab(String url, boolean switchToIt, boolean incognito) {
        Tab t = newTab(true);
        t.incognito = incognito && incognitoSupported();
        t.home = false;
        t.url = url;
        t.title = cleanHost(url);
        if (switchToIt) {
            switchTo(t);
        } else {
            ensureWeb(t);
            t.loaded = true;
            t.web.loadUrl(url);
            Snackbar sb = makeSnack(getString(R.string.tab_opened), Snackbar.LENGTH_LONG);
            sb.setAction(R.string.switch_to, v -> switchTo(t));
            sb.show();
        }
        return t;
    }

    /** A tab opened from another one: closing it goes back there. */
    private void openChildTab(Tab opener, String url, boolean switchToIt, boolean popup) {
        String openerId = tabs.contains(opener) ? opener.id : null;
        Tab t = openInNewTab(url, switchToIt, opener.incognito);
        t.openerId = openerId;
        t.popup = popup;
    }

    private Tab findTab(String id) {
        if (id != null) for (Tab t : tabs) if (t.id.equals(id)) return t;
        return null;
    }

    private void closeTab(Tab t) {
        int idx = tabs.indexOf(t);
        if (idx < 0) return;
        tabs.remove(idx);
        for (Tab other : tabs) if (t.id.equals(other.openerId)) other.openerId = t.openerId;
        if (t.pauseTask != null) ui.removeCallbacks(t.pauseTask);
        destroyWeb(t);
        deleteStateFile(t);
        if (t.incognito) deleteIncognitoProfile();
        if (tabs.isEmpty()) {
            cur = null;
            switchTo(newTab(false));
        } else if (t == cur) {
            cur = null;
            Tab opener = findTab(t.openerId);
            switchTo(opener != null ? opener : tabs.get(Math.min(idx, tabs.size() - 1)));
        }
        updateTabCount();
        if (tabSwitcher.getVisibility() == View.VISIBLE) renderSwitcher();
    }

    /** Closes a tab from the tab switcher, with an Undo that reopens its page. */
    private void closeTabWithUndo(Tab t) {
        int index = tabs.indexOf(t);
        if (index < 0) return;
        final String url = t.url, title = t.title;
        final boolean home = t.home || url == null, incognito = t.incognito;
        closeTab(t);
        if (home) return;
        Snackbar sb = Snackbar.make(root, getString(R.string.tab_closed), Snackbar.LENGTH_LONG);
        sb.setAction(R.string.undo, v -> {
            Tab n = new Tab();
            n.url = url;
            n.title = title;
            n.home = false;
            n.incognito = incognito && incognitoSupported();
            tabs.add(Math.min(index, tabs.size()), n);
            // Replace the empty tab created when the last tab was closed
            if (tabs.size() == 2) {
                Tab other = tabs.get(tabs.indexOf(n) == 0 ? 1 : 0);
                if (other.home && other.web == null && other.url == null) {
                    tabs.remove(other);
                    if (cur == other) cur = null;
                }
            }
            if (cur == null) switchTo(n);
            updateTabCount();
            if (tabSwitcher.getVisibility() == View.VISIBLE) renderSwitcher();
        });
        sb.show();
    }

    private void closeAllTabs() {
        for (Tab t : tabs) {
            if (t.pauseTask != null) ui.removeCallbacks(t.pauseTask);
            destroyWeb(t);
            deleteStateFile(t);
        }
        tabs.clear();
        deleteIncognitoProfile();
        cur = null;
        switchTo(newTab(false));
        closeSwitcher();
    }

    private void ensureWeb(Tab t) {
        if (t.web != null) return;
        t.web = createWebView(t);
        t.web.setVisibility(View.GONE);
        webContainer.addView(t.web, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
    }

    private void destroyWeb(Tab t) {
        if (t.web == null) return;
        try {
            t.web.stopLoading();
            webContainer.removeView(t.web);
            t.web.destroy();
        } catch (Exception ignored) {
        }
        t.web = null;
        t.loaded = false;
    }

    /** Updates every part of the screen for the current tab. */
    private void showCurrent() {
        boolean home = cur.home;
        if (home) pullRefresh.setRefreshing(false);
        for (Tab t : tabs) {
            if (t.web != null) t.web.setVisibility(t == cur && !home ? View.VISIBLE : View.GONE);
        }
        homeView.setVisibility(home ? View.VISIBLE : View.GONE);
        btnStar.setVisibility(home ? View.GONE : View.VISIBLE);
        btnPaste.setVisibility(home ? View.VISIBLE : View.GONE);
        if (!urlBox.hasFocus() || home) urlBox.setText(home ? "" : cur.url);
        updateUrlIcon();
        progress.setVisibility(!home && cur.progress < 100 ? View.VISIBLE : View.INVISIBLE);
        if (home) renderFavorites();
        updateLoginBar();
        updateErrorView();
        updateStar();
        updateTabCount();
        updateBadge();
    }

    private void updateUrlIcon() {
        if (cur.incognito) urlIcon.setImageResource(R.drawable.ic_incognito);
        else if (!cur.home && cur.url != null && cur.url.startsWith("https")) urlIcon.setImageResource(R.drawable.ic_lock);
        else urlIcon.setImageResource(R.drawable.ic_search);
    }

    private void goHome() {
        if (cur.home) {
            homeView.smoothScrollTo(0, 0);
            return;
        }
        captureThumb(cur);
        cur.home = true;
        hideKeyboard();
        urlBox.clearFocus();
        showCurrent();
    }

    private void onBack() {
        if (extras.isFullscreen()) {
            extras.hideFullscreen();
            return;
        }
        if (tabSwitcher.getVisibility() == View.VISIBLE) {
            closeSwitcher();
            return;
        }
        if (cur.home) {
            if (cur.web != null && cur.url != null) {          // return to the page this tab was showing
                cur.home = false;
                showCurrent();
            } else if (tabs.size() > 1) {
                closeTab(cur);
            } else {
                finish();
            }
            return;
        }
        if (cur.popup) {
            // one press closes a popup, unless the user went further inside it
            if (cur.web != null && cur.popupBase >= 0 && cur.web.canGoBack()
                    && cur.web.copyBackForwardList().getCurrentIndex() > cur.popupBase) cur.web.goBack();
            else closeTab(cur);
            return;
        }
        if (cur.web != null && cur.web.canGoBack()) {
            cur.web.goBack();
        } else if (findTab(cur.openerId) != null) {              // back to the page that opened this tab
            closeTab(cur);
        } else {                                                 // no more history: back to the home screen
            destroyWeb(cur);
            cur.url = null;
            cur.title = null;
            cur.thumb = null;
            cur.home = true;
            showCurrent();
        }
    }

    private void updateTabCount() {
        int n = tabs.size();
        tabCount.setText(n > 99 ? ":D" : String.valueOf(n));
        btnTabs.setContentDescription(getString(R.string.switch_tabs) + " (" + n + ")");
    }

    private void showTabsMenu(View anchor) {
        PopupMenu pm = new PopupMenu(this, anchor);
        pm.getMenu().add(0, 1, 0, R.string.new_tab);
        pm.getMenu().add(0, 2, 1, R.string.close_tab);
        pm.setOnMenuItemClickListener(i -> {
            if (i.getItemId() == 1) switchTo(newTab(true));
            else closeTab(cur);
            return true;
        });
        pm.show();
    }

    private void captureThumb(Tab t) {
        if (t == null || t.home || t.web == null || t.web.getVisibility() != View.VISIBLE) return;
        int w = t.web.getWidth(), h = t.web.getHeight();
        if (w <= 0 || h <= 0) return;
        try {
            float scale = 0.4f;
            int ch = Math.min(h, (int) (w * 1.15f));
            Bitmap bmp = Bitmap.createBitmap((int) (w * scale), (int) (ch * scale), Bitmap.Config.RGB_565);
            Canvas c = new Canvas(bmp);
            c.scale(scale, scale);
            c.translate(-t.web.getScrollX(), -t.web.getScrollY());
            t.web.draw(c);
            t.thumb = bmp;
        } catch (Throwable ignored) {
        }
    }

    private void openSwitcher() {
        hideKeyboard();
        captureThumb(cur);
        renderSwitcher();
        tabSwitcher.setVisibility(View.VISIBLE);
        hideCaptureBar();
    }

    private void closeSwitcher() {
        tabSwitcher.setVisibility(View.GONE);
        updateBadge();
    }

    private void renderSwitcher() {
        switcherTitle.setText(getString(R.string.tabs) + " · " + tabs.size());
        tabGrid.removeAllViews();
        for (Tab t : tabs) tabGrid.addView(makeTabCard(t));
    }

    private View makeTabCard(Tab t) {
        MaterialCardView card = (MaterialCardView) getLayoutInflater().inflate(R.layout.item_tab, tabGrid, false);
        boolean home = t.home || t.url == null;
        String title = home ? getString(R.string.home_tab_title)
                : (t.title != null && !t.title.trim().isEmpty() ? t.title.trim() : cleanHost(t.url));
        String host = home ? "" : cleanHost(t.url);

        if (t.incognito) title = getString(R.string.incognito) + " · " + title;
        TextView av = card.findViewById(R.id.tabAvatar);
        av.setText(title.isEmpty() ? "?" : title.substring(0, 1).toUpperCase(Locale.ROOT));
        av.setBackgroundTintList(ColorStateList.valueOf(t.incognito ? 0xFF3C3C46 : home
                ? MaterialColors.getColor(card, androidx.appcompat.R.attr.colorPrimary)
                : AVATAR_COLORS[Math.abs(host.hashCode()) % AVATAR_COLORS.length]));
        ((TextView) card.findViewById(R.id.tabTitle)).setText(title);

        ImageView thumb = card.findViewById(R.id.tabThumb);
        View placeholder = card.findViewById(R.id.tabPlaceholder);
        if (!home && t.thumb != null) {
            thumb.setImageBitmap(t.thumb);
            placeholder.setVisibility(View.GONE);
        } else {
            thumb.setImageDrawable(null);
            placeholder.setVisibility(View.VISIBLE);
        }

        if (t == cur) {
            card.setStrokeColor(MaterialColors.getColor(card, androidx.appcompat.R.attr.colorPrimary));
            card.setStrokeWidth(dp(3));
        }

        GridLayout.LayoutParams lp = new GridLayout.LayoutParams(
                GridLayout.spec(GridLayout.UNDEFINED), GridLayout.spec(GridLayout.UNDEFINED, 1f));
        lp.width = 0;
        lp.height = ViewGroup.LayoutParams.WRAP_CONTENT;
        int m = dp(6);
        lp.setMargins(m, m, m, m);
        card.setLayoutParams(lp);

        card.setOnClickListener(v -> {
            switchTo(t);
            closeSwitcher();
        });
        View close = card.findViewById(R.id.tabClose);
        TooltipCompat.setTooltipText(close, getString(R.string.close_tab));
        close.setOnClickListener(v -> closeTabWithUndo(t));
        card.setOnTouchListener(new SwipeDismiss(card, () -> closeTabWithUndo(t)));
        card.setTag(t);
        card.setOnLongClickListener(v -> {
            DragSort.start(v);
            return true;
        });
        return card;
    }

    private void saveTabs() {
        JSONArray arr = new JSONArray();
        int curIdx = 0;
        try {
            for (int i = 0; i < tabs.size(); i++) {
                Tab t = tabs.get(i);
                if (t.incognito) continue;           // incognito tabs are never saved
                if (t == cur) curIdx = arr.length();
                saveHistory(t);
                JSONObject o = new JSONObject();
                o.put("id", t.id);
                if (t.url != null) o.put("url", t.url);
                if (t.title != null) o.put("title", t.title);
                o.put("home", t.home || t.url == null);
                if (t.openerId != null) o.put("opener", t.openerId);
                if (t.popup) o.put("popup", true);
                arr.put(o);
            }
            JSONObject state = new JSONObject();
            state.put("tabs", arr);
            state.put("current", curIdx);
            getSharedPreferences("settings", MODE_PRIVATE).edit().putString("tabs", state.toString()).apply();
        } catch (Exception ignored) {
        }
    }

    /** Restores the tab list; pages load only when their tab is opened. */
    private void restoreTabs() {
        tabs.clear();
        cur = null;
        try {
            String json = getSharedPreferences("settings", MODE_PRIVATE).getString("tabs", null);
            if (json != null) {
                JSONObject state = new JSONObject(json);
                JSONArray arr = state.getJSONArray("tabs");
                for (int i = 0; i < arr.length(); i++) {
                    JSONObject o = arr.getJSONObject(i);
                    Tab t = new Tab();
                    if (o.has("id")) t.id = o.getString("id");
                    t.url = o.has("url") ? o.getString("url") : null;
                    t.title = o.has("title") ? o.getString("title") : null;
                    t.home = o.optBoolean("home", true) || t.url == null;
                    t.openerId = o.has("opener") ? o.getString("opener") : null;
                    t.popup = o.optBoolean("popup");
                    tabs.add(t);
                }
                int c = state.optInt("current", 0);
                if (c >= 0 && c < tabs.size()) cur = tabs.get(c);
            }
        } catch (Exception ignored) {
        }
        if (tabs.isEmpty()) tabs.add(new Tab());
        if (cur == null) cur = tabs.get(0);   // switchTo(cur) is called by onCreate / handleIntent
        cleanStateFiles();
        updateTabCount();
    }

    // ---- Per-tab back/forward history, kept across app restarts

    private File stateDir() {
        File d = new File(getFilesDir(), "tab-state");
        if (!d.exists()) //noinspection ResultOfMethodCallIgnored
            d.mkdirs();
        return d;
    }

    private File stateFile(Tab t) {
        return new File(stateDir(), t.id.replaceAll("[^a-zA-Z0-9-]", "") + ".bin");
    }

    private void saveHistory(Tab t) {
        if (t.incognito || t.web == null || t.home || !t.loaded) return;
        Parcel p = Parcel.obtain();
        try {
            Bundle b = new Bundle();
            if (t.web.saveState(b) == null) return;
            p.writeBundle(b);
            byte[] bytes = p.marshall();
            if (bytes.length > 2 * 1024 * 1024) return;
            try (FileOutputStream os = new FileOutputStream(stateFile(t))) {
                os.write(bytes);
            }
        } catch (Throwable ignored) {
        } finally {
            p.recycle();
        }
    }

    /** Restores a tab's saved history into its new WebView. Returns false if there was none. */
    private boolean restoreHistory(Tab t) {
        File f = stateFile(t);
        if (t.incognito || !f.exists()) return false;
        Parcel p = Parcel.obtain();
        try (FileInputStream in = new FileInputStream(f)) {
            byte[] bytes = new byte[(int) f.length()];
            int off = 0, n;
            while (off < bytes.length && (n = in.read(bytes, off, bytes.length - off)) > 0) off += n;
            p.unmarshall(bytes, 0, off);
            p.setDataPosition(0);
            Bundle b = p.readBundle(getClassLoader());
            return b != null && t.web.restoreState(b) != null;
        } catch (Throwable e) {
            return false;
        } finally {
            p.recycle();
        }
    }

    private void deleteStateFile(Tab t) {
        //noinspection ResultOfMethodCallIgnored
        stateFile(t).delete();
    }

    /** Removes saved history of tabs that no longer exist. */
    private void cleanStateFiles() {
        Set<String> keep = new HashSet<>();
        for (Tab t : tabs) keep.add(stateFile(t).getName());
        File[] files = stateDir().listFiles();
        if (files == null) return;
        for (File f : files) if (!keep.contains(f.getName())) //noinspection ResultOfMethodCallIgnored
            f.delete();
    }

    // ------------------------------------------------------------------ Home screen

    private void buildSteps() {
        LinearLayout steps = findViewById(R.id.steps);
        int[] texts = {R.string.step1, R.string.step2, R.string.step3};
        for (int i = 0; i < texts.length; i++) {
            View row = getLayoutInflater().inflate(R.layout.item_step, steps, false);
            ((TextView) row.findViewById(R.id.stepNum)).setText(String.format(Locale.getDefault(), "%d", i + 1));
            ((TextView) row.findViewById(R.id.stepText)).setText(texts[i]);
            steps.addView(row);
        }
    }

    private void showMenu(View anchor) {
        PopupMenu pm = new PopupMenu(this, anchor);
        pm.getMenuInflater().inflate(R.menu.menu_main, pm.getMenu());
        Menu m = pm.getMenu();
        if (m instanceof MenuBuilder) ((MenuBuilder) m).setOptionalIconsVisible(true);
        boolean browsing = !cur.home && cur.url != null;
        m.findItem(R.id.action_reload).setVisible(browsing);
        m.findItem(R.id.action_desktop).setChecked(desktopMode);
        m.findItem(R.id.action_block_site).setVisible(browsing && adblock.isEnabled());
        m.findItem(R.id.action_block_site).setChecked(browsing && !adblock.isSiteAllowed(cur.url));
        int blocked = browsing ? cur.blocked.get() : 0;
        if (adblock.isEnabled() && blocked > 0)
            m.findItem(R.id.action_adblock).setTitle(getString(R.string.adblock_menu, blocked));
        m.findItem(R.id.action_new_incognito).setVisible(incognitoSupported());
        pm.setOnMenuItemClickListener(item -> {
            int id = item.getItemId();
            if (id == R.id.action_new_tab) switchTo(newTab(true));
            else if (id == R.id.action_new_incognito) newIncognitoTab();
            else if (id == R.id.action_downloads) startActivity(new Intent(this, DownloadsActivity.class));
            else if (id == R.id.action_history) startActivity(new Intent(this, HistoryActivity.class));
            else if (id == R.id.action_settings) startActivity(new Intent(this, SettingsActivity.class));
            else if (id == R.id.action_reload && cur.web != null) cur.web.reload();
            else if (id == R.id.action_desktop) toggleDesktop();
            else if (id == R.id.action_block_site) toggleSiteBlocking();
            else if (id == R.id.action_adblock) startActivity(new Intent(this, AdblockActivity.class));
            return true;
        });
        pm.show();
    }

    private void toggleSiteBlocking() {
        if (cur.url == null) return;
        boolean nowAllowed = !adblock.isSiteAllowed(cur.url);
        adblock.setSiteAllowed(cur.url, nowAllowed);
        String host = cleanHost(cur.url);
        snack(getString(nowAllowed ? R.string.adblock_site_allowed : R.string.adblock_site_blocked, host));
        if (cur.web != null) cur.web.reload();
    }

    // ------------------------------------------------------------------ WebView

    private String currentUa() {
        return desktopMode ? DESKTOP_UA : mobileUa;
    }

    private static WebResourceResponse emptyResponse() {
        return new WebResourceResponse("text/plain", "utf-8", new ByteArrayInputStream(new byte[0]));
    }

    @SuppressLint({"SetJavaScriptEnabled", "JavascriptInterface"})
    private WebView createWebView(Tab t) {
        WebView web = new WebView(this);
        if (t.incognito) {
            try {
                WebViewCompat.setProfile(web, INCOGNITO_PROFILE);   // must come before anything else
            } catch (Throwable e) {
                t.incognito = false;
            }
        }
        WebSettings s = web.getSettings();
        s.setJavaScriptEnabled(true);
        s.setDomStorageEnabled(true);
        s.setDatabaseEnabled(true);
        s.setLoadWithOverviewMode(true);
        s.setUseWideViewPort(true);
        s.setBuiltInZoomControls(true);
        s.setDisplayZoomControls(false);
        s.setSupportMultipleWindows(true);
        s.setJavaScriptCanOpenWindowsAutomatically(true);
        s.setMixedContentMode(WebSettings.MIXED_CONTENT_COMPATIBILITY_MODE);
        s.setMediaPlaybackRequiresUserGesture(true);
        s.setGeolocationEnabled(!t.incognito);
        s.setUserAgentString(currentUa());
        cookiesFor(t).setAcceptThirdPartyCookies(web, true);
        if (t.incognito) s.setCacheMode(WebSettings.LOAD_NO_CACHE);

        web.addJavascriptInterface(new Bridge(t), "PS4DM");

        if (!injectJs.isEmpty() && WebViewFeature.isFeatureSupported(WebViewFeature.DOCUMENT_START_SCRIPT)) {
            try {
                WebViewCompat.addDocumentStartJavaScript(web, injectJs, Collections.singleton("*"));
            } catch (Exception ignored) {
            }
        }

        // Saved logins: a message channel that reports which frame sent each message
        if (!passJs.isEmpty() && WebViewFeature.isFeatureSupported(WebViewFeature.WEB_MESSAGE_LISTENER)) {
            try {
                WebViewCompat.addWebMessageListener(web, "LGPass", Collections.singleton("*"),
                        (view, message, sourceOrigin, isMainFrame, reply) ->
                                onPasswordMessage(t, message.getData(), sourceOrigin, isMainFrame));
                if (WebViewFeature.isFeatureSupported(WebViewFeature.DOCUMENT_START_SCRIPT))
                    WebViewCompat.addDocumentStartJavaScript(web, passJs, Collections.singleton("*"));
            } catch (Exception ignored) {
            }
        }

        web.setWebViewClient(new WebViewClient() {
            @Override
            public boolean shouldOverrideUrlLoading(WebView view, WebResourceRequest req) {
                String scheme = req.getUrl().getScheme();
                if (scheme == null) return true;
                // Block ad redirects to app stores and intent:// links
                if (!scheme.equals("http") && !scheme.equals("https")) return true;
                String url = req.getUrl().toString();
                if (req.isForMainFrame() && t.pageUrl != null
                        && !baseDomain(url).equals(baseDomain(t.pageUrl))
                        && adblock.shouldBlock(url, t.pageUrl, FilterEngine.T_DOCUMENT)) {
                    t.blocked.incrementAndGet();
                    if (t == cur) snack(getString(R.string.adblock_page_blocked));
                    return true;
                }
                if (looksLikeFile(url)) addLink(url, "nav", false, t);
                if (t.popup && t.popupBase < 0 && req.isForMainFrame() && req.hasGesture()) {
                    t.popupBase = view.copyBackForwardList().getCurrentIndex();
                }
                return false;
            }

            @Override
            public WebResourceResponse shouldInterceptRequest(WebView view, WebResourceRequest req) {
                String url = req.getUrl().toString();
                if (!req.isForMainFrame()) {
                    Map<String, String> h = req.getRequestHeaders();
                    int type = FilterEngine.guessType(url, h == null ? null : h.get("Accept"));
                    if (adblock.shouldBlock(url, t.pageUrl, type)) {
                        t.blocked.incrementAndGet();
                        return emptyResponse();
                    }
                }
                if (looksLikeFile(url)) addLink(url, "request", false, t);
                return null;
            }

            @Override
            public void onReceivedError(WebView view, WebResourceRequest req, WebResourceError err) {
                if (!req.isForMainFrame()) return;
                String desc = String.valueOf(err.getDescription());
                // A download that starts replaces the page load: that's not an error
                if (desc.contains("ERR_ABORTED") || System.currentTimeMillis() - t.lastDownloadAt < 3000) return;
                showError(t, err.getErrorCode(), desc, req.getUrl().toString());
            }

            @Override
            public void onPageStarted(WebView view, String url, Bitmap favicon) {
                t.prevPageHost = t.pageUrl == null ? null : FilterEngine.hostOf(t.pageUrl);
                t.url = url;
                t.pageUrl = url;
                t.blocked.set(0);
                t.loginForm = false;
                t.loginDismissed = false;
                t.autoFilledUser = null;
                t.errorTitle = null;
                if (t == cur) {
                    updateErrorView();
                }
                if (t == cur) updateLoginBar();
                rememberPage(url);
                if (t == cur && !t.home) {
                    if (!urlBox.hasFocus()) urlBox.setText(url);
                    updateUrlIcon();
                    updateStar();
                }
            }

            @Override
            public void onPageFinished(WebView view, String url) {
                if (!injectJs.isEmpty()) view.evaluateJavascript(injectJs, null);
                if (!passJs.isEmpty()) view.evaluateJavascript(passJs, null);   // fallback for older WebViews
                String title = view.getTitle();
                if (title != null && !title.isEmpty()) t.title = title;
                if (Ps4Ui.isPs4Page(MainActivity.this, url)) {
                    String login = Ps4Ui.loginScript(MainActivity.this);
                    if (login != null) view.evaluateJavascript(login, null);
                }
                if (t == cur) {
                    updateStar();
                    pullRefresh.setRefreshing(false);
                }
            }
        });

        web.setWebChromeClient(new WebChromeClient() {
            @Override
            public void onProgressChanged(WebView view, int p) {
                t.progress = p;
                if (t == cur && !t.home) {
                    progress.setProgressCompat(p, true);
                    progress.setVisibility(p < 100 ? View.VISIBLE : View.INVISIBLE);
                }
            }

            @Override
            public void onReceivedTitle(WebView view, String title) {
                if (title != null && !title.isEmpty()) t.title = title;
            }

            @Override
            public void onShowCustomView(View view, CustomViewCallback callback) {
                boolean portrait = false;
                extras.showFullscreen(view, callback, portrait);
            }

            @Override
            public void onHideCustomView() {
                extras.hideFullscreen();
            }

            @Override
            public boolean onShowFileChooser(WebView view, ValueCallback<Uri[]> callback, FileChooserParams params) {
                return extras.openFileChooser(callback, params);
            }

            @Override
            public void onPermissionRequest(PermissionRequest request) {
                runOnUiThread(() -> extras.onPermissionRequest(request, !t.incognito));
            }

            @Override
            public void onPermissionRequestCanceled(PermissionRequest request) {
                extras.onPermissionRequestCanceled();
            }

            @Override
            public void onGeolocationPermissionsShowPrompt(String origin, GeolocationPermissions.Callback callback) {
                extras.onGeolocationPrompt(origin, callback, !t.incognito);
            }

            @Override
            public boolean onCreateWindow(WebView view, boolean isDialog, boolean isUserGesture, Message resultMsg) {
                WebView popup = new WebView(MainActivity.this);
                popup.setWebViewClient(new WebViewClient() {
                    boolean done = false;

                    void handle(WebView v, String u) {
                        if (done || u == null || u.startsWith("about:")) return;
                        done = true;
                        v.stopLoading();
                        onPopup(t, u, isUserGesture);
                        v.post(v::destroy);
                    }

                    @Override
                    public boolean shouldOverrideUrlLoading(WebView v, WebResourceRequest r) {
                        handle(v, r.getUrl().toString());
                        return true;
                    }

                    @Override
                    public void onPageStarted(WebView v, String u, Bitmap f) {
                        handle(v, u);
                    }
                });
                popup.setDownloadListener((url, ua, cd, mime, len) -> onDownload(t, url, cd, mime, len));
                WebView.WebViewTransport tr = (WebView.WebViewTransport) resultMsg.obj;
                tr.setWebView(popup);
                resultMsg.sendToTarget();
                return true;
            }
        });

        // Key point: when the site starts the real download, capture the final URL instead of downloading
        web.setDownloadListener((url, ua, cd, mime, len) -> onDownload(t, url, cd, mime, len));

        // Long-press on a link: open in new tab, copy, add to links
        web.setOnLongClickListener(v -> {
            WebView.HitTestResult r = web.getHitTestResult();
            int type = r.getType();
            if (type == WebView.HitTestResult.SRC_ANCHOR_TYPE) {
                showLinkMenu(r.getExtra(), t);
                return true;
            }
            if (type == WebView.HitTestResult.SRC_IMAGE_ANCHOR_TYPE) {
                Message msg = new Handler(Looper.getMainLooper(), m -> {
                    String href = m.getData().getString("url");
                    if (href != null && !href.isEmpty()) showLinkMenu(href, t);
                    return true;
                }).obtainMessage();
                web.requestFocusNodeHref(msg);
                return true;
            }
            return false;
        });
        return web;
    }

    class Bridge {
        private final Tab tab;

        Bridge(Tab tab) {
            this.tab = tab;
        }

        @JavascriptInterface
        public void found(String url, String source) {
            if (url == null) return;
            addLink(url, source == null ? "page" : source, false, tab);
        }

        @JavascriptInterface
        public void touch(boolean scrolled) {
            tab.innerScrolled = scrolled;
        }

        @JavascriptInterface
        public String css(String pageUrl) {
            return adblock.cssFor(pageUrl);
        }

    }

    // ------------------------------------------------------------------ Error page

    private void showError(Tab t, int code, String description, String url) {
        boolean online = isOnline();
        if (!online) {
            t.errorTitle = getString(R.string.err_offline_title);
            t.errorMessage = getString(R.string.err_offline_message);
        } else if (code == WebViewClient.ERROR_HOST_LOOKUP) {
            t.errorTitle = getString(R.string.err_not_found_title);
            t.errorMessage = getString(R.string.err_not_found_message, cleanHost(url));
        } else if (code == WebViewClient.ERROR_TIMEOUT) {
            t.errorTitle = getString(R.string.err_timeout_title);
            t.errorMessage = getString(R.string.err_timeout_message);
        } else if (code == WebViewClient.ERROR_FAILED_SSL_HANDSHAKE) {
            t.errorTitle = getString(R.string.err_ssl_title);
            t.errorMessage = getString(R.string.err_ssl_message);
        } else {
            t.errorTitle = getString(R.string.err_generic_title);
            t.errorMessage = getString(R.string.err_generic_message);
        }
        t.errorDetail = description;
        if (t == cur) {
            updateErrorView();
        }
    }

    private boolean isOnline() {
        try {
            android.net.ConnectivityManager cm = (android.net.ConnectivityManager) getSystemService(Context.CONNECTIVITY_SERVICE);
            android.net.NetworkCapabilities nc = cm.getNetworkCapabilities(cm.getActiveNetwork());
            return nc != null && nc.hasCapability(android.net.NetworkCapabilities.NET_CAPABILITY_INTERNET);
        } catch (Exception e) {
            return true;
        }
    }

    private void updateErrorView() {
        if (errorView == null || cur == null) return;
        boolean show = !cur.home && cur.errorTitle != null;
        errorView.setVisibility(show ? View.VISIBLE : View.GONE);
        if (!show) return;
        ((TextView) findViewById(R.id.errorTitle)).setText(cur.errorTitle);
        ((TextView) findViewById(R.id.errorMessage)).setText(cur.errorMessage);
        ((TextView) findViewById(R.id.errorDetail)).setText(cur.errorDetail);
        ((ImageView) findViewById(R.id.errorIcon)).setImageResource(isOnline() ? R.drawable.ic_error : R.drawable.ic_cloud_off);
    }

    // ------------------------------------------------------------------ Saved logins

    /**
     * Messages from passwords.js. Only the top-level page is trusted, and only for its own site:
     * ads or other sites embedded in frames can't save or receive logins.
     */
    private void onPasswordMessage(Tab t, String data, Uri origin, boolean isMainFrame) {
        if (!isMainFrame || data == null || origin == null || isFinishing()) return;
        String host = FilterEngine.hostOf(origin.toString());
        String pageHost = FilterEngine.hostOf(t.pageUrl);
        if (host.isEmpty() || !(host.equals(pageHost) || host.equals(t.prevPageHost))) return;
        try {
            JSONObject o = new JSONObject(data);
            switch (o.optString("type")) {
                case "form":
                    if (!host.equals(pageHost)) return;
                    t.loginForm = true;
                    autoFill(t, host);
                    if (t == cur) updateLoginBar();
                    break;
                case "user":
                    t.lastUser = o.optString("user").trim();
                    t.lastUserHost = host;
                    break;
                case "save": {
                    String pass = o.optString("pass");
                    String user = o.optString("user").trim();
                    if (user.isEmpty() && host.equals(t.lastUserHost) && t.lastUser != null) user = t.lastUser;
                    if (!pass.isEmpty() && pass.length() < 512 && user.length() < 512) offerToSave(t, host, user, pass);
                    break;
                }
            }
        } catch (Exception ignored) {
        }
    }

    private void offerToSave(Tab t, String host, String user, String pass) {
        if (t.incognito || !passwords.saveEnabled() || passwords.isNever(host)) return;
        PasswordStore.Cred existing = passwords.find(host, user);
        if (existing != null && existing.pass.equals(pass)) {
            passwords.touch(existing);
            return;
        }
        if (savePwSheet != null && savePwSheet.isShowing()) savePwSheet.dismiss();
        boolean update = existing != null;
        View v = getLayoutInflater().inflate(R.layout.sheet_save_password, null);
        ((TextView) v.findViewById(R.id.spTitle)).setText(update ? R.string.pw_update_title : R.string.pw_save_title);
        ((TextView) v.findViewById(R.id.spHost)).setText(host);
        EditText userBox = v.findViewById(R.id.spUser);
        EditText passBox = v.findViewById(R.id.spPass);
        userBox.setText(user);
        passBox.setText(pass);
        View never = v.findViewById(R.id.spNever);
        if (update) never.setVisibility(View.GONE);
        savePwSheet = new BottomSheetDialog(this);
        savePwSheet.setContentView(v);
        savePwSheet.getBehavior().setState(BottomSheetBehavior.STATE_EXPANDED);
        savePwSheet.getBehavior().setSkipCollapsed(true);
        never.setOnClickListener(x -> {
            passwords.addNever(host);
            savePwSheet.dismiss();
            snack(getString(R.string.pw_never_set, host));
        });
        v.findViewById(R.id.spLater).setOnClickListener(x -> savePwSheet.dismiss());
        v.findViewById(R.id.spSave).setOnClickListener(x -> {
            String u = userBox.getText().toString().trim();
            String p = passBox.getText().toString();
            if (p.isEmpty()) return;
            if (existing != null && !u.equals(existing.user)) passwords.update(existing, u, p);
            else passwords.save(host, u, p);
            savePwSheet.dismiss();
            snack(getString(update ? R.string.pw_updated : R.string.pw_saved));
            updateLoginBar();
        });
        savePwSheet.show();
    }

    /**
     * Fills the most recently used login as soon as a sign-in form appears. Only on secure (https)
     * pages of the same site, and never over text the user already typed.
     */
    private void autoFill(Tab t, String host) {
        if (t.autoFilledUser != null || t.web == null || !passwords.fillEnabled() || !passwords.autoFillEnabled()) return;
        if (t.pageUrl == null || !t.pageUrl.startsWith("https://")) return;
        List<PasswordStore.Cred> creds = passwords.forHost(host);
        if (creds.isEmpty()) return;
        PasswordStore.Cred c = creds.get(0);
        WebView web = t.web;
        String js = "window.__lgFill && window.__lgFill(" + JSONObject.quote(c.user) + "," + JSONObject.quote(c.pass) + ",true)";
        web.evaluateJavascript(js, result -> {
            if (!"true".equals(result) || !host.equals(FilterEngine.hostOf(t.pageUrl))) return;
            passwords.touch(c);
            t.autoFilledUser = c.user;
            t.loginDismissed = creds.size() == 1;    // keep the bar only to switch between accounts
            if (t == cur) {
                updateLoginBar();
                if (creds.size() == 1) snack(getString(R.string.pw_auto_filled));
            }
        });
    }

    private void updateLoginBar() {
        if (loginBar == null || cur == null) return;
        List<PasswordStore.Cred> creds = cur.home || !cur.loginForm || cur.loginDismissed || !passwords.fillEnabled()
                ? Collections.emptyList() : passwords.forHost(FilterEngine.hostOf(cur.pageUrl));
        if (creds.isEmpty()) {
            loginBar.setVisibility(View.GONE);
            return;
        }
        if (cur.autoFilledUser != null) {
            loginText.setText(getString(R.string.pw_filled_many,
                    cur.autoFilledUser.isEmpty() ? getString(R.string.pw_no_username) : cur.autoFilledUser, creds.size()));
            ((MaterialButton) findViewById(R.id.loginFill)).setText(R.string.pw_change);
        } else {
            loginText.setText(creds.size() == 1
                    ? getString(R.string.pw_fill_one, creds.get(0).user.isEmpty() ? getString(R.string.pw_no_username) : creds.get(0).user)
                    : getString(R.string.pw_fill_many, creds.size()));
            ((MaterialButton) findViewById(R.id.loginFill)).setText(R.string.pw_fill);
        }
        loginBar.setVisibility(View.VISIBLE);
    }

    private void fillLogin() {
        Tab t = cur;
        List<PasswordStore.Cred> creds = passwords.forHost(FilterEngine.hostOf(t.pageUrl));
        if (creds.isEmpty()) return;
        if (creds.size() == 1 && t.autoFilledUser == null) {
            fill(t, creds.get(0));
            return;
        }
        String[] names = new String[creds.size()];
        for (int i = 0; i < names.length; i++)
            names[i] = creds.get(i).user.isEmpty() ? getString(R.string.pw_no_username) : creds.get(i).user;
        new MaterialAlertDialogBuilder(this)
                .setTitle(R.string.pw_choose)
                .setItems(names, (d, which) -> fill(t, creds.get(which)))
                .show();
    }

    /** Fills a saved login into the page — only on the site it was saved for. */
    private void fill(Tab t, PasswordStore.Cred c) {
        if (t.web == null || !c.host.equals(FilterEngine.hostOf(t.pageUrl))) return;
        String js = "window.__lgFill && window.__lgFill(" + JSONObject.quote(c.user) + "," + JSONObject.quote(c.pass) + ")";
        t.web.evaluateJavascript(js, null);
        passwords.touch(c);
        t.loginDismissed = true;
        updateLoginBar();
    }

    private void showLinkMenu(String href, Tab t) {
        if (href == null || !(href.startsWith("http://") || href.startsWith("https://"))) return;
        String[] items = {getString(R.string.open_in_new_tab), getString(R.string.copy_link_address), getString(R.string.add_to_links)};
        new MaterialAlertDialogBuilder(this)
                .setTitle(href.length() > 120 ? href.substring(0, 120) + "…" : href)
                .setItems(items, (d, which) -> {
                    if (which == 0) openChildTab(t, href, false, false);
                    else if (which == 1) {
                        copy(href);
                        snack(getString(R.string.copied));
                    } else {
                        LinkItem it = addLinkUi(href, "click", true, -1, null, null, t);
                        recordHistory(it);
                        snack(getString(R.string.link_added));
                    }
                })
                .show();
    }

    private void toggleDesktop() {
        desktopMode = !desktopMode;
        getSharedPreferences("settings", MODE_PRIVATE).edit().putBoolean("desktop", desktopMode).apply();
        for (Tab t : tabs) if (t.web != null) t.web.getSettings().setUserAgentString(currentUa());
        if (!cur.home && cur.web != null) cur.web.reload();
    }

    private void onPopup(Tab t, String u, boolean userGesture) {
        if (looksLikeFile(u)) {
            addLinkUi(u, "popup", false, -1, null, null, t);
            if (t.web != null) t.web.loadUrl(u);
            return;
        }
        if (adblock.shouldBlock(u, t.pageUrl, FilterEngine.T_POPUP)) {
            t.blocked.incrementAndGet();
            if (t == cur) snack(getString(R.string.adblock_popup_blocked));
            return;
        }
        String page = t.pageUrl;
        if (userGesture && page != null && baseDomain(page).equals(baseDomain(u))) {
            openChildTab(t, u, true, true);
            return;
        }
        Snackbar sb = makeSnack(getString(R.string.popup_blocked, String.valueOf(Uri.parse(u).getHost())), Snackbar.LENGTH_LONG);
        sb.setAction(R.string.open, v -> openChildTab(t, u, true, true));
        sb.show();
    }

    private void onDownload(Tab t, String url, String cd, String mime, long len) {
        t.lastDownloadAt = System.currentTimeMillis();
        runOnUiThread(() -> {
            if (url == null) return;
            if (url.startsWith("blob:") || url.startsWith("data:")) {
                snack(getString(R.string.blob_warning));
                return;
            }
            LinkItem it = addLinkUi(url, "final", true, len, cd, mime, t);
            if (it != null) {
                copy(it.url);
                recordHistory(it);
                if (settings.autoSend() && Ps4Ui.isConfigured(this) && !it.sent) {
                    sendToPs4(Collections.singletonList(it));
                    return;
                }
                showCaptureBar(it);
            }
        });
    }

    // ------------------------------------------------------------------ Links

    private void addLink(String url, String source, boolean confirmed, Tab t) {
        runOnUiThread(() -> addLinkUi(url, source, confirmed, -1, null, null, t));
    }

    private LinkItem addLinkUi(String url, String source, boolean confirmed, long size, String cd, String mime, Tab t) {
        String referer = t == null ? null : t.pageUrl;
        if (url == null || isFinishing()) return null;
        // PS4DM's page lists what it downloaded: capturing those would send them again
        if (t != null && Ps4Ui.isPs4Page(this, t.pageUrl)) return null;
        url = url.trim();
        if (!url.startsWith("http://") && !url.startsWith("https://")) return null;
        if (!confirmed) {
            if (!looksLikeFile(url)) return null;
            if (PAGE_URLS.contains(stripFragment(url))) return null; // the site's own page, not the file
        }
        LinkItem it = LINKS.get(url);
        boolean isNew = it == null;
        if (isNew) {
            it = new LinkItem();
            it.url = url;
            LINKS.put(url, it);
        } else if (it.confirmed || !confirmed) {
            return it;
        }
        it.confirmed = it.confirmed || confirmed;
        it.source = source;
        if (size > 0) it.size = size;
        if (mime != null) it.mime = mime;
        it.name = URLUtil.guessFileName(url, cd, mime);
        it.cookies = cookiesFor(t).getCookie(url);
        it.incognito = t != null && t.incognito;
        it.referer = referer;
        it.time = System.currentTimeMillis();
        renderLinks();
        updateBadge();
        flyPlane();
        return it;
    }

    /** Saves a confirmed link in the permanent history (never for incognito tabs). */
    private void recordHistory(LinkItem it) {
        if (it == null || it.incognito || !settings.saveHistory()) return;
        linkStore.add(it.url, it.name, it.referer, it.size);
    }

    private void rememberPage(String url) {
        if (url == null) return;
        String key = stripFragment(url);
        PAGE_URLS.add(key);
        boolean changed = false;
        Iterator<Map.Entry<String, LinkItem>> iter = LINKS.entrySet().iterator();
        while (iter.hasNext()) {
            Map.Entry<String, LinkItem> e = iter.next();
            if (!e.getValue().confirmed && stripFragment(e.getKey()).equals(key)) {
                iter.remove();
                changed = true;
            }
        }
        if (changed) {
            renderLinks();
            updateBadge();
        }
    }

    private void clearLinks() {
        LINKS.clear();
        renderLinks();
        updateBadge();
        snack(getString(R.string.links_cleared));
    }

    /** The number on the paper plane in the top bar. */
    private void updateBadge() {
        int n = LINKS.size();
        linksBadge.setText(n > 99 ? "99+" : String.valueOf(n));
        linksBadge.setVisibility(n > 0 ? View.VISIBLE : View.GONE);
        btnLinks.setContentDescription(n == 0 ? getString(R.string.captured_links)
                : getString(R.string.links_count, n));
        if (captured != null && !LINKS.containsKey(captured.url)) hideCaptureBar();
    }

    /** A new link: the plane takes off three times, then rests. */
    private void flyPlane() {
        if (planeAnim != null) planeAnim.cancel();
        float d = getResources().getDisplayMetrics().density;
        planeAnim = ObjectAnimator.ofPropertyValuesHolder(linksPlane,
                flight(View.TRANSLATION_X, 0, 13 * d, -13 * d, 0),
                flight(View.TRANSLATION_Y, 0, -13 * d, 13 * d, 0),
                flight(View.ALPHA, 1, 0, 0, 1));
        planeAnim.setDuration(800);
        planeAnim.setRepeatCount(2);
        planeAnim.addListener(new AnimatorListenerAdapter() {
            @Override
            public void onAnimationEnd(Animator a) {
                linksPlane.setTranslationX(0);
                linksPlane.setTranslationY(0);
                linksPlane.setAlpha(1f);
            }
        });
        planeAnim.start();
    }

    /** Leaves to the top right, comes back unseen from the bottom left, and lands. */
    private static PropertyValuesHolder flight(Property<View, Float> p, float rest, float out, float back, float end) {
        return PropertyValuesHolder.ofKeyframe(p,
                Keyframe.ofFloat(0f, rest),
                Keyframe.ofFloat(0.45f, out),
                Keyframe.ofFloat(0.55f, back),
                Keyframe.ofFloat(1f, end));
    }

    /** Offers copy and send for the link just captured, for a few seconds. */
    private void showCaptureBar(LinkItem it) {
        if (tabSwitcher.getVisibility() == View.VISIBLE || (sheet != null && sheet.isShowing())) return;
        captured = it;
        captureName.setText(it.name);
        captureBar.setVisibility(View.VISIBLE);
        ui.removeCallbacks(hideCapture);
        ui.postDelayed(hideCapture, 7000);
    }

    private void hideCaptureBar() {
        ui.removeCallbacks(hideCapture);
        captured = null;
        captureBar.setVisibility(View.GONE);
    }

    private void openSheet() {
        if (sheet == null) {
            sheet = new BottomSheetDialog(this);
            View v = getLayoutInflater().inflate(R.layout.sheet_links, null);
            sheet.setContentView(v);
            sheetList = v.findViewById(R.id.sheetList);
            sheetEmpty = v.findViewById(R.id.sheetEmpty);
            sheetTitle = v.findViewById(R.id.sheetTitle);
            MaterialButton clear = v.findViewById(R.id.sheetClear);
            TooltipCompat.setTooltipText(clear, getString(R.string.clear_links));
            clear.setOnClickListener(x -> {
                LINKS.clear();
                renderLinks();
                updateBadge();
            });
            MaterialButton history = v.findViewById(R.id.sheetHistory);
            TooltipCompat.setTooltipText(history, getString(R.string.history));
            history.setOnClickListener(x -> startActivity(new Intent(this, HistoryActivity.class)));
            MaterialButton downloads = v.findViewById(R.id.sheetDownloads);
            TooltipCompat.setTooltipText(downloads, getString(R.string.dl_title));
            downloads.setOnClickListener(x -> startActivity(new Intent(this, DownloadsActivity.class)));
            MaterialButton options = v.findViewById(R.id.sheetOptions);
            TooltipCompat.setTooltipText(options, getString(R.string.opt_title));
            options.setOnClickListener(x -> Ps4Ui.showOptions(this));
            chipConfirmed = v.findViewById(R.id.chipConfirmed);
            chipConfirmed.setOnCheckedChangeListener((c, checked) -> {
                settings.setConfirmedOnly(checked);
                renderLinks();
            });
            sheet.getBehavior().setSkipCollapsed(true);
            sheet.getBehavior().setState(BottomSheetBehavior.STATE_EXPANDED);
        }
        hideCaptureBar();
        chipConfirmed.setChecked(settings.confirmedOnly());
        renderLinks();
        sheet.show();
    }

    private void renderLinks() {
        if (sheetList == null) return;
        sheetList.removeAllViews();
        List<LinkItem> items = new ArrayList<>();
        boolean confirmedOnly = settings.confirmedOnly();
        for (LinkItem it : LINKS.values()) if (it.confirmed || !confirmedOnly) items.add(it);
        Collections.sort(items, (a, b) -> a.confirmed != b.confirmed
                ? (a.confirmed ? -1 : 1)
                : Long.compare(b.time, a.time));
        for (LinkItem it : items) sheetList.addView(makeLinkView(it));
        sheetEmpty.setVisibility(items.isEmpty() ? View.VISIBLE : View.GONE);
        List<LinkItem> unsent = unsentLinks();
        MaterialButton sendAll = ((View) sheetList.getParent().getParent()).findViewById(R.id.sheetSendAll);
        sendAll.setVisibility(unsent.size() > 1 ? View.VISIBLE : View.GONE);
        sendAll.setText(getString(R.string.ps4_send_all, unsent.size()));
        sendAll.setOnClickListener(x -> {
            List<LinkItem> now = unsentLinks();
            for (LinkItem it : now) recordHistory(it);
            sendToPs4(now);
        });
        sheetTitle.setText(items.isEmpty() ? getString(R.string.captured_links)
                : getString(R.string.captured_links) + " (" + items.size() + ")");
    }

    private View makeLinkView(LinkItem it) {
        View v = getLayoutInflater().inflate(R.layout.item_link, sheetList, false);
        View iconBg = v.findViewById(R.id.linkIconBg);
        ImageView icon = v.findViewById(R.id.linkIcon);
        if (it.confirmed) {
            iconBg.setBackgroundTintList(ColorStateList.valueOf(ContextCompat.getColor(this, R.color.success_container)));
            icon.setImageResource(R.drawable.ic_check_circle);
            icon.setImageTintList(ColorStateList.valueOf(ContextCompat.getColor(this, R.color.success)));
        } else {
            iconBg.setBackgroundTintList(ColorStateList.valueOf(
                    MaterialColors.getColor(v, com.google.android.material.R.attr.colorSurfaceContainerHighest)));
            icon.setImageResource(R.drawable.ic_file);
            icon.setImageTintList(ColorStateList.valueOf(
                    MaterialColors.getColor(v, com.google.android.material.R.attr.colorOnSurfaceVariant)));
        }

        ((TextView) v.findViewById(R.id.linkName)).setText(it.name);
        String meta = getString(it.confirmed ? R.string.confirmed : R.string.possible) + "  ·  " + sourceLabel(it.source);
        if (it.size > 0) meta += "  ·  " + Formatter.formatShortFileSize(this, it.size);
        TextView metaView = v.findViewById(R.id.linkMeta);
        metaView.setText(meta);
        if (it.confirmed) metaView.setTextColor(ContextCompat.getColor(this, R.color.success));
        ((TextView) v.findViewById(R.id.linkUrl)).setText(it.url);

        v.findViewById(R.id.btnCopy).setOnClickListener(x -> {
            copy(it.url);
            snack(getString(R.string.copied));
        });
        MaterialButton send = v.findViewById(R.id.btnSend);
        if (it.sent) send.setText(R.string.ps4_sent_button);
        send.setOnClickListener(x -> {
            recordHistory(it);
            sendToPs4(Collections.singletonList(it));
        });
        View share = v.findViewById(R.id.btnShare);
        View more = v.findViewById(R.id.btnMore);
        TooltipCompat.setTooltipText(share, getString(R.string.share));
        TooltipCompat.setTooltipText(more, getString(R.string.more));
        share.setOnClickListener(x -> share(it.url));
        more.setOnClickListener(x -> {
            PopupMenu pm = new PopupMenu(this, x);
            pm.getMenu().add(0, 3, 0, R.string.remove);
            pm.setOnMenuItemClickListener(item -> {
                LINKS.remove(it.url);
                renderLinks();
                updateBadge();
                return true;
            });
            pm.show();
        });
        return v;
    }

    /** Sends links to PS4 Download Manager, in the order given. */
    private void sendToPs4(List<LinkItem> items) {
        List<Ps4Client.Job> jobs = new ArrayList<>();
        for (LinkItem it : items) {
            Ps4Client.Job job = new Ps4Client.Job();
            job.url = it.url;
            job.referer = it.referer;
            job.cookie = it.cookies;
            job.agent = currentUa();
            jobs.add(job);
        }
        Ps4Ui.send(this, jobs, new Ps4Ui.Listener() {
            @Override
            public void sent(int index) {
                items.get(index).sent = true;
                renderLinks();
            }

            @Override
            public void message(String text) {
                snack(text);
            }
        });
    }

    /** Confirmed links not yet sent, sorted by name so that multi-part archives go in order. */
    private List<LinkItem> unsentLinks() {
        List<LinkItem> out = new ArrayList<>();
        for (LinkItem it : LINKS.values()) if (it.confirmed && !it.sent) out.add(it);
        Collections.sort(out, (a, b) -> String.valueOf(a.name).compareToIgnoreCase(String.valueOf(b.name)));
        return out;
    }

    private String sourceLabel(String code) {
        if (code == null) return getString(R.string.src_page);
        int id;
        switch (code) {
            case "final": id = R.string.src_final; break;
            case "nav": id = R.string.src_nav; break;
            case "request": id = R.string.src_request; break;
            case "api": id = R.string.src_api; break;
            case "script": id = R.string.src_script; break;
            case "click": id = R.string.src_click; break;
            case "popup": id = R.string.src_popup; break;
            case "window": id = R.string.src_window; break;
            default: id = R.string.src_page; break;
        }
        return getString(id);
    }


    // ------------------------------------------------------------------ Favorites

    static class Favorite {
        String title, url;

        Favorite(String title, String url) {
            this.title = title;
            this.url = url;
        }
    }

    static class Favorites {
        private final SharedPreferences prefs;
        final List<Favorite> list = new ArrayList<>();

        Favorites(Context c) {
            prefs = c.getSharedPreferences("favorites", MODE_PRIVATE);
            try {
                JSONArray arr = new JSONArray(prefs.getString("items", "[]"));
                for (int i = 0; i < arr.length(); i++) {
                    JSONObject o = arr.getJSONObject(i);
                    list.add(new Favorite(o.optString("title"), o.optString("url")));
                }
            } catch (Exception ignored) {
            }
        }

        void save() {
            JSONArray arr = new JSONArray();
            try {
                for (Favorite f : list) {
                    JSONObject o = new JSONObject();
                    o.put("title", f.title);
                    o.put("url", f.url);
                    arr.put(o);
                }
            } catch (Exception ignored) {
            }
            prefs.edit().putString("items", arr.toString()).apply();
        }

        Favorite findByPage(String url) {
            for (Favorite f : list) if (UrlUtils.samePage(f.url, url)) return f;
            return null;
        }
    }

    private void renderFavorites() {
        fillFavGrid(favGrid, favEmpty);
        if (favSheetGrid != null) fillFavGrid(favSheetGrid, favSheetEmpty);
    }

    private void fillFavGrid(GridLayout grid, View empty) {
        DragSort.attach(grid, new DragSort.Listener() {
            @Override
            public void reordered(List<Object> order) {
                favorites.list.clear();
                for (Object f : order) favorites.list.add((Favorite) f);
                favorites.save();
                renderFavorites();
            }

            @Override
            public void held(View card) {
                showFavMenu(card, (Favorite) card.getTag());
            }
        });
        grid.removeAllViews();
        for (Favorite f : favorites.list) grid.addView(makeFavView(f, grid));
        empty.setVisibility(favorites.list.isEmpty() ? View.VISIBLE : View.GONE);
    }

    /** Quick access to favorites from any page. */
    private void openFavSheet() {
        if (favSheet == null) {
            favSheet = new BottomSheetDialog(this);
            View v = getLayoutInflater().inflate(R.layout.sheet_favorites, null);
            favSheet.setContentView(v);
            favSheetGrid = v.findViewById(R.id.favSheetGrid);
            favSheetEmpty = v.findViewById(R.id.favSheetEmpty);
            v.findViewById(R.id.favSheetAdd).setOnClickListener(x -> editFavorite(null));
            favSheet.getBehavior().setSkipCollapsed(true);
            favSheet.getBehavior().setState(BottomSheetBehavior.STATE_EXPANDED);
        }
        fillFavGrid(favSheetGrid, favSheetEmpty);
        favSheet.show();
    }

    private View makeFavView(Favorite f, GridLayout parent) {
        View v = getLayoutInflater().inflate(R.layout.item_favorite, parent, false);
        String host = cleanHost(f.url);
        String title = f.title == null || f.title.trim().isEmpty() ? host : f.title.trim();

        TextView av = v.findViewById(R.id.favAvatar);
        av.setText(title.isEmpty() ? "?" : title.substring(0, 1).toUpperCase(Locale.ROOT));
        av.setBackgroundTintList(ColorStateList.valueOf(AVATAR_COLORS[Math.abs(host.hashCode()) % AVATAR_COLORS.length]));
        ((TextView) v.findViewById(R.id.favTitle)).setText(title);
        ((TextView) v.findViewById(R.id.favHost)).setText(host);

        GridLayout.LayoutParams lp = new GridLayout.LayoutParams(
                GridLayout.spec(GridLayout.UNDEFINED), GridLayout.spec(GridLayout.UNDEFINED, 1f));
        lp.width = 0;
        lp.height = ViewGroup.LayoutParams.WRAP_CONTENT;
        int m = dp(5);
        lp.setMargins(m, m, m, m);
        v.setLayoutParams(lp);

        v.setOnClickListener(x -> load(f.url));
        v.setTag(f);
        v.setOnLongClickListener(x -> {
            DragSort.start(x);          // held still, it shows the menu instead
            return true;
        });
        return v;
    }

    private void showFavMenu(View anchor, Favorite f) {
        PopupMenu pm = new PopupMenu(this, anchor);
        pm.getMenu().add(0, 1, 0, R.string.open);
        pm.getMenu().add(0, 4, 1, R.string.open_in_new_tab);
        pm.getMenu().add(0, 2, 2, R.string.edit);
        pm.getMenu().add(0, 3, 3, R.string.delete);
        pm.setOnMenuItemClickListener(item -> {
            int id = item.getItemId();
            if (id == 1) load(f.url);
            else if (id == 4) {
                if (favSheet != null && favSheet.isShowing()) favSheet.dismiss();
                openInNewTab(f.url, true);
            } else if (id == 2) editFavorite(f);
            else if (id == 3) removeFavorite(f);
            return true;
        });
        pm.show();
    }

    /** Add (f == null) or edit a favorite. */
    private void editFavorite(Favorite f) {
        View form = getLayoutInflater().inflate(R.layout.dialog_favorite, null);
        EditText name = form.findViewById(R.id.favName);
        EditText url = form.findViewById(R.id.favUrl);
        if (f != null) {
            name.setText(f.title);
            url.setText(f.url);
        } else if (!cur.home && cur.url != null) {
            name.setText(siteName(cur.url));
            url.setText(cur.url);   // the page itself, not only the site
        }
        new MaterialAlertDialogBuilder(this)
                .setTitle(f == null ? R.string.add_favorite_title : R.string.edit_favorite_title)
                .setView(form)
                .setNegativeButton(R.string.cancel, null)
                .setPositiveButton(R.string.save, (d, w) -> {
                    String u = url.getText().toString().trim();
                    if (u.isEmpty()) return;
                    if (!u.contains("://")) u = UrlUtils.withScheme(u);
                    String t = name.getText().toString().trim();
                    if (t.isEmpty()) t = siteName(u);
                    if (f == null) favorites.list.add(new Favorite(t, u));
                    else {
                        f.title = t;
                        f.url = u;
                    }
                    favorites.save();
                    renderFavorites();
                    updateStar();
                    if (f == null) snack(getString(R.string.fav_added));
                })
                .show();
    }

    private void removeFavorite(Favorite f) {
        int index = favorites.list.indexOf(f);
        if (index < 0) return;
        favorites.list.remove(index);
        favorites.save();
        renderFavorites();
        updateStar();
        Snackbar sb = makeSnack(getString(R.string.fav_removed), Snackbar.LENGTH_LONG);
        sb.setAction(R.string.undo, v -> {
            favorites.list.add(Math.min(index, favorites.list.size()), f);
            favorites.save();
            renderFavorites();
            updateStar();
        });
        sb.show();
    }

    private void toggleFavorite() {
        String u = cur.url;
        if (u == null) return;
        Favorite existing = favorites.findByPage(u);
        if (existing != null) {
            removeFavorite(existing);
        } else {
            editFavorite(null);   // the name can be changed before saving
        }
    }

    private void updateStar() {
        String u = cur != null && !cur.home ? cur.url : null;
        boolean fav = u != null && favorites.findByPage(u) != null;
        btnStar.setIconResource(fav ? R.drawable.ic_star : R.drawable.ic_star_outline);
        btnStar.setIconTint(ColorStateList.valueOf(MaterialColors.getColor(btnStar,
                fav ? androidx.appcompat.R.attr.colorPrimary : com.google.android.material.R.attr.colorOnSurfaceVariant)));
        String label = getString(fav ? R.string.remove_fav : R.string.add_fav);
        btnStar.setContentDescription(label);
        TooltipCompat.setTooltipText(btnStar, label);
    }

    // ------------------------------------------------------------------ Actions

    private void openFromBox() {
        String text = urlBox.getText().toString().trim();
        if (text.isEmpty()) return;
        load(UrlUtils.toUrlOrSearch(text, settings.searchEngine()));
    }

    /** Loads a URL in the current tab. */
    private void load(String url) {
        url = UrlUtils.fixPs4Address(url);
        if (favSheet != null && favSheet.isShowing()) favSheet.dismiss();
        if (tabSwitcher.getVisibility() == View.VISIBLE) closeSwitcher();
        hideKeyboard();
        urlBox.clearFocus();
        cur.home = false;
        cur.url = url;
        cur.title = cleanHost(url);
        ensureWeb(cur);
        cur.loaded = true;
        rememberPage(url);
        cur.web.loadUrl(url);
        showCurrent();
    }

    private void pasteAndOpen() {
        ClipboardManager cm = (ClipboardManager) getSystemService(Context.CLIPBOARD_SERVICE);
        if (cm == null || !cm.hasPrimaryClip() || cm.getPrimaryClip() == null
                || cm.getPrimaryClip().getItemCount() == 0) {
            snack(getString(R.string.clipboard_empty));
            return;
        }
        CharSequence t = cm.getPrimaryClip().getItemAt(0).coerceToText(this);
        if (t == null || t.toString().trim().isEmpty()) {
            snack(getString(R.string.clipboard_empty));
            return;
        }
        urlBox.setText(t.toString().trim());
        openFromBox();
    }

    static final String ACTION_PASTE_OPEN = "io.github.sgs2ofameer.ps4companion.PASTE_OPEN";

    /**
     * Content shared to the app (share sheet, selected text, Play links, shortcuts).
     * One link opens directly; several links offer to open or save them all.
     */
    private boolean handleIntent(Intent in) {
        if (in == null || in.getAction() == null) return false;
        String action = in.getAction();
        if (ACTION_PASTE_OPEN.equals(action)) {
            in.setAction(null);
            ui.postDelayed(this::pasteAndOpen, 300);   // clipboard is readable once the window has focus
            return false;
        }
        if (Intent.ACTION_VIEW.equals(action) && in.getData() != null) {
            String url = in.getData().toString();
            in.setAction(null);
            openShared(url);
            return true;
        }
        if (!Intent.ACTION_SEND.equals(action) && !Intent.ACTION_SEND_MULTIPLE.equals(action)
                && !Intent.ACTION_PROCESS_TEXT.equals(action)) return false;
        in.setAction(null);   // don't handle it again after a language switch

        StringBuilder text = new StringBuilder();
        CharSequence t1 = in.getCharSequenceExtra(Intent.EXTRA_TEXT);
        CharSequence t2 = in.getCharSequenceExtra(Intent.EXTRA_PROCESS_TEXT);
        if (t1 != null) text.append(t1).append('\n');
        if (t2 != null) text.append(t2).append('\n');
        java.util.ArrayList<CharSequence> texts = null;
        try {
            texts = in.getCharSequenceArrayListExtra(Intent.EXTRA_TEXT);
        } catch (Exception ignored) {
        }
        if (texts != null) for (CharSequence c : texts) text.append(c).append('\n');

        // Shared text files (for example a .txt list of links)
        List<Uri> files = new ArrayList<>();
        try {
            if (Intent.ACTION_SEND_MULTIPLE.equals(action)) {
                java.util.ArrayList<Uri> list = in.getParcelableArrayListExtra(Intent.EXTRA_STREAM);
                if (list != null) files.addAll(list);
            } else {
                Uri u = in.getParcelableExtra(Intent.EXTRA_STREAM);
                if (u != null) files.add(u);
            }
        } catch (Exception ignored) {
        }
        if (files.isEmpty()) {
            handleSharedText(text.toString());
        } else {
            String base = text.toString();
            snack(getString(R.string.share_reading));
            java.util.concurrent.Executors.newSingleThreadExecutor().execute(() -> {
                StringBuilder all = new StringBuilder(base);
                for (Uri u : files) all.append('\n').append(readSharedFile(u));
                runOnUiThread(() -> handleSharedText(all.toString()));
            });
        }
        return true;
    }

    private String readSharedFile(Uri u) {
        try (InputStream is = getContentResolver().openInputStream(u)) {
            if (is == null) return "";
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            byte[] buf = new byte[8192];
            int n;
            while ((n = is.read(buf)) > 0 && out.size() < 2 * 1024 * 1024) out.write(buf, 0, n);
            return new String(out.toByteArray(), StandardCharsets.UTF_8);
        } catch (Exception e) {
            return "";
        }
    }

    /** All http(s) links in a text, in order, without duplicates. */
    static List<String> allUrls(String text) {
        java.util.LinkedHashSet<String> out = new java.util.LinkedHashSet<>();
        if (text == null) return new ArrayList<>(out);
        java.util.regex.Matcher m = UrlUtils.URL_IN_TEXT.matcher(text);
        while (m.find() && out.size() < 200) {
            String u = m.group().replaceAll("[).,;:!?\"'»”’>\\]]+$", "");
            if (u.length() > 10) out.add(u);
        }
        return new ArrayList<>(out);
    }

    private void handleSharedText(String text) {
        if (isFinishing()) return;
        List<String> urls = allUrls(text);
        if (urls.size() == 1) {
            openShared(urls.get(0));
            return;
        }
        if (urls.isEmpty()) {
            String q = text == null ? "" : text.trim();
            if (q.isEmpty() || q.length() > 500) {
                snack(getString(R.string.share_no_links));
                return;
            }
            openShared(UrlUtils.toUrlOrSearch(q, settings.searchEngine()));   // plain text: search it
            return;
        }
        String[] labels = new String[urls.size()];
        for (int i = 0; i < labels.length; i++) labels[i] = urls.get(i);
        new MaterialAlertDialogBuilder(this)
                .setTitle(getString(R.string.share_links_title, urls.size()))
                .setItems(labels, (d, which) -> openShared(urls.get(which)))
                .setNeutralButton(R.string.share_add_all, (d, w) -> {
                    int added = 0;
                    for (String u : urls) {
                        LinkItem it = addLinkUi(u, "page", true, -1, null, null, cur);
                        if (it != null) {
                            recordHistory(it);
                            added++;
                        }
                    }
                    snack(getString(R.string.share_added_n, added));
                })
                .setPositiveButton(R.string.share_open_all, (d, w) -> {
                    for (int i = 0; i < urls.size() && i < 20; i++) openInNewTab(urls.get(i), i == 0);
                })
                .show();
    }

    /** Opens one shared link in a tab. */
    private void openShared(String url) {
        if (cur.home && cur.web == null) {   // an empty tab: reuse it
            switchTo(cur);
            load(url);
        } else {
            openInNewTab(url, true);
        }
    }

    private void copy(String text) {
        ClipboardManager cm = (ClipboardManager) getSystemService(Context.CLIPBOARD_SERVICE);
        if (cm == null) return;
        cm.setPrimaryClip(ClipData.newPlainText("link", text));
        rememberOwnClip(cm);
    }

    private void rememberOwnClip(ClipboardManager cm) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            ClipDescription d = cm.getPrimaryClipDescription();
            if (d != null) getSharedPreferences("settings", MODE_PRIVATE).edit().putLong("clip_ts", d.getTimestamp()).apply();
        }
    }

    /** If the user copied a link in another app, offer to open it. */
    private void checkClipboard() {
        if (isFinishing() || !settings.clipboardDetect()) return;
        ClipboardManager cm = (ClipboardManager) getSystemService(Context.CLIPBOARD_SERVICE);
        if (cm == null) return;
        try {
            ClipDescription d = cm.getPrimaryClipDescription();
            if (d == null || !(d.hasMimeType(ClipDescription.MIMETYPE_TEXT_PLAIN) || d.hasMimeType(ClipDescription.MIMETYPE_TEXT_URILIST)
                    || d.hasMimeType(ClipDescription.MIMETYPE_TEXT_HTML))) return;
            // Only read new clips (reading shows a system notice on newer Android)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                SharedPreferences p = getSharedPreferences("settings", MODE_PRIVATE);
                long ts = d.getTimestamp();
                if (ts == p.getLong("clip_ts", -1)) return;
                p.edit().putLong("clip_ts", ts).apply();
            }
            ClipData clip = cm.getPrimaryClip();
            if (clip == null || clip.getItemCount() == 0) return;
            CharSequence text = clip.getItemAt(0).coerceToText(this);
            String url = UrlUtils.extractUrl(text == null ? null : text.toString());
            if (url == null || url.equals(settings.lastClipOffered())) return;
            if (LINKS.containsKey(url) || linkStore.contains(url) || looksLikeFile(url)) return; // a link we captured
            if (cur != null && url.equals(cur.url)) return;
            settings.setLastClipOffered(url);
            Snackbar sb = makeSnack(getString(R.string.clip_found, cleanHost(url)), 6000);
            sb.setAction(R.string.open, v -> {
                if (cur.home && cur.web == null) load(url);
                else openInNewTab(url, true);
            });
            sb.show();
        } catch (Exception ignored) {
        }
    }

    private void share(String url) {
        Intent i = new Intent(Intent.ACTION_SEND);
        i.setType("text/plain");
        i.putExtra(Intent.EXTRA_TEXT, url);
        startActivity(Intent.createChooser(i, getString(R.string.share_via)));
    }

    // ------------------------------------------------------------------ Helpers

    /** Shows the snackbar above an open sheet, otherwise above the captured-link bar. */
    private Snackbar makeSnack(CharSequence msg, int duration) {
        boolean inSheet = sheet != null && sheet.isShowing() && sheetList != null;
        boolean inFavSheet = favSheet != null && favSheet.isShowing() && favSheetGrid != null;
        Snackbar sb = Snackbar.make(inFavSheet ? favSheetGrid : inSheet ? sheetList : root, msg, duration);
        if (!inSheet && !inFavSheet && captureBar.getVisibility() == View.VISIBLE) sb.setAnchorView(captureBar);
        return sb;
    }

    private void snack(String msg) {
        makeSnack(msg, Snackbar.LENGTH_SHORT).show();
    }

    static boolean looksLikeFile(String url) {
        try {
            Uri u = Uri.parse(url);
            String s = u.getScheme();
            if (s == null || !(s.equals("http") || s.equals("https"))) return false;
            String path = u.getPath();
            if (path != null && FILE_EXT.matcher(path).find()) return true;
            String q = u.getQuery();
            if (q != null) {
                for (String part : q.split("&")) {
                    int i = part.indexOf('=');
                    String v = i >= 0 ? part.substring(i + 1) : part;
                    if (FILE_EXT.matcher(v).find()) return true;
                }
            }
            return url.toLowerCase(Locale.ROOT).contains("/download/web/");
        } catch (Exception e) {
            return false;
        }
    }

    static String stripFragment(String url) {
        int i = url.indexOf('#');
        return i >= 0 ? url.substring(0, i) : url;
    }

    static String cleanHost(String url) {
        try {
            String h = Uri.parse(url).getHost();
            if (h == null) return "";
            h = h.toLowerCase(Locale.ROOT);
            return h.startsWith("www.") ? h.substring(4) : h;
        } catch (Exception e) {
            return "";
        }
    }

    static String siteName(String url) {
        String h = cleanHost(url);
        if (h.matches("[0-9.]+")) return h;   // an IP address has no site name
        String[] p = h.split("\\.");
        String n = p.length >= 2 ? p[p.length - 2] : h;
        return n.isEmpty() ? h : n.substring(0, 1).toUpperCase(Locale.ROOT) + n.substring(1);
    }

    static String baseDomain(String url) {
        String h = Uri.parse(url).getHost();
        if (h == null) return "";
        String[] p = h.split("\\.");
        return p.length >= 2 ? p[p.length - 2] + "." + p[p.length - 1] : h;
    }

    static String extractUrl(String text) {
        return UrlUtils.extractUrl(text);
    }

    private String readAsset(String name) {
        try (InputStream is = getAssets().open(name)) {
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            byte[] buf = new byte[8192];
            int n;
            while ((n = is.read(buf)) > 0) out.write(buf, 0, n);
            return new String(out.toByteArray(), StandardCharsets.UTF_8);
        } catch (Exception e) {
            return "";
        }
    }

    private void hideKeyboard() {
        InputMethodManager imm = (InputMethodManager) getSystemService(Context.INPUT_METHOD_SERVICE);
        if (imm != null) imm.hideSoftInputFromWindow(urlBox.getWindowToken(), 0);
    }

    private int dp(int v) {
        return (int) (v * getResources().getDisplayMetrics().density + 0.5f);
    }
}
