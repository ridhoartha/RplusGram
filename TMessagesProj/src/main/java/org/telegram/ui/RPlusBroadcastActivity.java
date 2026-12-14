package org.telegram.ui;

import android.app.AlarmManager;
import android.content.Intent;
import android.content.res.ColorStateList;
import android.graphics.Color;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.text.InputFilter;
import android.text.InputType;
import android.text.SpannableStringBuilder;
import android.text.TextUtils;
import android.text.TextWatcher;
import android.provider.Settings;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.view.WindowManager;
import android.view.inputmethod.InputMethodManager;
import android.view.accessibility.AccessibilityNodeInfo;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import androidx.activity.OnBackPressedCallback;
import androidx.core.graphics.Insets;
import androidx.core.view.ViewCompat;

import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.ApplicationLoader;
import org.telegram.messenger.BuildVars;
import org.telegram.messenger.FileLog;
import org.telegram.messenger.LocaleController;
import org.telegram.messenger.MediaDataController;
import org.telegram.messenger.MessagesController;
import org.telegram.messenger.R;
import org.telegram.messenger.UserConfig;
import org.telegram.messenger.UserObject;
import org.telegram.messenger.rplus.RPlusBroadcastManager;
import org.telegram.messenger.rplus.RPlusBroadcastService;
import org.telegram.messenger.rplus.RPlusMedia;
import org.telegram.messenger.rplus.RPlusMessageAlerts;
import org.telegram.messenger.rplus.RPlusScheduleManager;
import org.telegram.messenger.rplus.RPlusStore;
import org.telegram.tgnet.ConnectionsManager;
import org.telegram.tgnet.TLObject;
import org.telegram.tgnet.TLRPC;
import org.telegram.ui.ActionBar.ActionBar;
import org.telegram.ui.ActionBar.AlertDialog;
import org.telegram.ui.ActionBar.Theme;
import org.telegram.ui.Components.AlertsCreator;
import org.telegram.ui.Components.AvatarDrawable;
import org.telegram.ui.Components.Bulletin;
import org.telegram.ui.Components.BulletinFactory;
import org.telegram.ui.Components.BackupImageView;
import org.telegram.ui.Components.ChatActivityEnterView;
import org.telegram.ui.Components.LineProgressView;

import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.Locale;
import java.util.Map;

/**
 * R+ Gram broadcast control screen.
 *
 * <p>The screen follows the regular Telegram layout: a native {@link ActionBar}, theme driven
 * colors and full width list cards. Every screen is rebuilt from scratch, so there is no shared
 * mutable view state between sections.</p>
 */
public class RPlusBroadcastActivity extends BasePermissionsActivity implements RPlusBroadcastManager.Listener {

    public static final String EXTRA_ACCOUNT = "rplus_account";
    public static volatile boolean isVisible;

    private static final int SCREEN_HOME = 0;
    private static final int SCREEN_GCAST = 1;
    private static final int SCREEN_UCAST = 2;
    private static final int SCREEN_BLACKLIST = 3;
    private static final int SCREEN_HISTORY = 4;
    private static final int SCREEN_ALERTS = 5;
    private static final int SCREEN_TARGETS = 6;

    private static final int REQUEST_PICK_MEDIA = 7101;

    private static final int MAX_MESSAGE_LENGTH = 4096;

    /** Attachment of the open composer; survives screen rebuilds. */
    private RPlusMedia attachedMedia;
    private int attachedMediaMode;
    private int pendingPickType;
    private boolean importingMedia;

    /** Sheet radius = inner card radius (12dp) + body inset (16dp), kept concentric. */
    private static final int SHEET_CORNER_RADIUS = 28;

    /** AA body-text floor; the theme-inherited path lifts accents to reach it. */
    private static final double MIN_TEXT_CONTRAST = 4.5;

    /** WCAG 1.4.11 floor for icon-only graphics. */
    private static final double MIN_GRAPHICS_CONTRAST = 3.0;

    /**
     * 45 % black. At 40 % the white sheet cleared only 2.85:1 against the white
     * chat list behind it; 45 % leaves #8C8C8C there, which is 3.36:1 and reads
     * as a lifted card instead of a colour change.
     */
    private static final int SCRIM_COLOR = 0x73000000;

    private RPlusBroadcastManager broadcastManager;
    private FrameLayout rootView;
    private FrameLayout card;
    private LinearLayout cardHeader;
    private TextView cardTitleView;
    private TextView cardSubtitleView;
    private ImageView backButton;
    private ImageView closeButton;
    private FrameLayout contentContainer;
    private ScrollView contentScroll;
    private int currentScreen = SCREEN_HOME;
    private int composerMode = RPlusStore.MODE_GCAST;

    private EditText composer;
    private TextView previewView;
    private TextView counterView;
    private TextView targetSummaryView;

    private View activeCard;
    private TextView activeStatusView;
    private TextView activeProgressView;
    private TextView activeStatsView;
    private TextView activeLogView;
    private TextView pauseResumeButton;
    private TextView limitCountdownView;
    private String lastPauseNotice;
    private float dragOffsetX;
    private float dragOffsetY;
    private int imeShift;
    private int cardHeightPx;
    private LineProgressView activeProgressBar;
    private final Runnable activeCardRefresh = this::updateActiveCardUi;
    private final Runnable broadcastTicker = new Runnable() {
        @Override
        public void run() {
            if (broadcastManager == null || contentContainer == null) {
                return;
            }
            if (currentScreen == SCREEN_HOME && activeCard != null) {
                updateActiveCardUi();
            } else if (currentScreen == SCREEN_GCAST || currentScreen == SCREEN_UCAST) {
                updateComposerCountdown();
            }
            if (broadcastManager.isRunning() || RPlusStore.isLimitLocked(currentAccount)) {
                contentContainer.postDelayed(this, 1000);
            }
        }
    };

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        requestWindowFeature(Window.FEATURE_NO_TITLE);
        setTheme(R.style.Theme_TMessages_TransparentWithAlerts);
        super.onCreate(savedInstanceState);
        currentAccount = getIntent().getIntExtra(EXTRA_ACCOUNT, UserConfig.selectedAccount);
        if (!UserConfig.isValidAccount(currentAccount)) {
            finish();
            return;
        }
        broadcastManager = RPlusBroadcastManager.getInstance(currentAccount);
        RPlusMessageAlerts.install();
        RPlusScheduleManager.rescheduleAll(this);
        getOnBackPressedDispatcher().addCallback(this, new OnBackPressedCallback(true) {
            @Override
            public void handleOnBackPressed() {
                handleBackPressed();
            }
        });
        setupWindow();
        buildLayout();
        showScreen(SCREEN_HOME, false);
    }

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        setIntent(intent);
        int account = intent.getIntExtra(EXTRA_ACCOUNT, currentAccount);
        if (!UserConfig.isValidAccount(account) || account == currentAccount) {
            return;
        }
        if (broadcastManager != null) {
            broadcastManager.removeListener(this);
        }
        currentAccount = account;
        broadcastManager = RPlusBroadcastManager.getInstance(account);
        broadcastManager.addListener(this);
        showScreen(SCREEN_HOME);
    }

    private void setupWindow() {
        Window window = getWindow();
        window.setBackgroundDrawableResource(android.R.color.transparent);
        window.addFlags(WindowManager.LayoutParams.FLAG_DRAWS_SYSTEM_BAR_BACKGROUNDS);
        window.clearFlags(WindowManager.LayoutParams.FLAG_TRANSLUCENT_STATUS
            | WindowManager.LayoutParams.FLAG_TRANSLUCENT_NAVIGATION);
        // @style/Theme.TMessages.Transparent.Fullscreen is what keeps the decor
        // full-bleed; the plain Transparent style is windowIsFloating=true,
        // which measures wrap-content and turns the scrim into a small box.
        AndroidUtilities.enableEdgeToEdge(window);
        window.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE);
    }

    private void buildLayout() {
        rootView = new FrameLayout(this);
        setContentView(rootView);

        View scrim = new View(this);
        scrim.setBackgroundColor(SCRIM_COLOR);
        scrim.setOnClickListener(v -> closePanel());
        rootView.addView(scrim, new FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.MATCH_PARENT
        ));

        card = new FrameLayout(this);
        card.setElevation(dp(24));
        card.setClipToOutline(true);

        int cardWidth = Math.min(AndroidUtilities.displaySize.x - dp(40), dp(400));
        cardHeightPx = Math.max(dp(320), (int) (AndroidUtilities.displaySize.y * 0.74f));
        FrameLayout.LayoutParams cardParams = new FrameLayout.LayoutParams(
            cardWidth,
            cardHeightPx,
            Gravity.CENTER
        );
        rootView.addView(card, cardParams);
        applyPanelTheme();

        LinearLayout column = new LinearLayout(this);
        column.setOrientation(LinearLayout.VERTICAL);
        card.addView(column, new FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.MATCH_PARENT
        ));

        FrameLayout dragArea = new FrameLayout(this);
        column.addView(dragArea, new LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, dp(48)));

        View dragHandle = new View(this);
        GradientDrawable handleBackground = new GradientDrawable();
        handleBackground.setColor(color(Theme.key_windowBackgroundWhiteGrayText3));
        handleBackground.setCornerRadius(dp(2));
        dragHandle.setBackground(handleBackground);
        dragHandle.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        FrameLayout.LayoutParams handleParams = new FrameLayout.LayoutParams(dp(36), dp(4));
        handleParams.gravity = Gravity.CENTER;
        dragArea.addView(dragHandle, handleParams);
        dragArea.setOnTouchListener(this::onDragHandleTouch);

        cardHeader = new LinearLayout(this);
        cardHeader.setOrientation(LinearLayout.HORIZONTAL);
        cardHeader.setGravity(Gravity.CENTER_VERTICAL);
        cardHeader.setPadding(dp(6), dp(4), dp(6), dp(4));

        backButton = new ImageView(this);
        backButton.setImageResource(R.drawable.ic_ab_back);
        backButton.setColorFilter(color(Theme.key_windowBackgroundWhiteBlackText));
        backButton.setScaleType(ImageView.ScaleType.CENTER);
        backButton.setBackground(ripple(null));
        backButton.setContentDescription(LocaleController.getString(R.string.Back));
        backButton.setPadding(dp(12), dp(12), dp(12), dp(12));
        backButton.setOnClickListener(v -> handleBackPressed());
        cardHeader.addView(backButton, new LinearLayout.LayoutParams(dp(48), dp(48)));

        LinearLayout titles = new LinearLayout(this);
        titles.setOrientation(LinearLayout.VERTICAL);
        titles.setPadding(dp(8), 0, dp(8), 0);

        cardTitleView = text("", 16, color(Theme.key_windowBackgroundWhiteBlackText));
        cardTitleView.setTypeface(AndroidUtilities.bold());
        cardTitleView.setMaxLines(1);
        cardTitleView.setEllipsize(TextUtils.TruncateAt.END);
        titles.addView(cardTitleView);

        cardSubtitleView = text("", 12, color(Theme.key_windowBackgroundWhiteGrayText2));
        cardSubtitleView.setMaxLines(1);
        cardSubtitleView.setEllipsize(TextUtils.TruncateAt.END);
        cardSubtitleView.setPadding(0, dp(2), 0, 0);
        titles.addView(cardSubtitleView);

        cardHeader.addView(titles, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));

        closeButton = new ImageView(this);
        closeButton.setImageResource(R.drawable.ic_ab_close);
        closeButton.setColorFilter(color(Theme.key_windowBackgroundWhiteBlackText));
        closeButton.setScaleType(ImageView.ScaleType.CENTER);
        closeButton.setBackground(ripple(null));
        closeButton.setContentDescription(LocaleController.getString(R.string.Close));
        closeButton.setPadding(dp(12), dp(12), dp(12), dp(12));
        closeButton.setOnClickListener(v -> closePanel());
        cardHeader.addView(closeButton, new LinearLayout.LayoutParams(dp(48), dp(48)));

        column.addView(cardHeader);

        View headerDivider = new View(this);
        headerDivider.setBackgroundColor(color(Theme.key_divider));
        column.addView(headerDivider, new LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            Math.max(1, dp(0.5f))
        ));

        contentContainer = new FrameLayout(this);
        column.addView(contentContainer, new LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            0,
            1f
        ));

        ViewCompat.setOnApplyWindowInsetsListener(rootView, (view, windowInsets) -> {
            Insets system = AndroidUtilities.getDefaultWindowInsets(windowInsets, false);
            Insets withIme = AndroidUtilities.getDefaultWindowInsets(windowInsets, true);
            int imeBottom = Math.max(0, withIme.bottom - system.bottom);
            imeShift = Math.min(imeBottom, Math.max(0, cardHeightPx / 2));
            applyCardTranslation();
            return windowInsets;
        });
    }

    private boolean onDragHandleTouch(View v, MotionEvent event) {
        switch (event.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                v.getParent().requestDisallowInterceptTouchEvent(true);
                return true;
            case MotionEvent.ACTION_MOVE:
                float halfW = card.getWidth() / 2f;
                float halfH = card.getHeight() / 2f;
                dragOffsetX = Math.max(-halfW, Math.min(halfW, event.getRawX() - card.getWidth() / 2f));
                dragOffsetY = Math.max(-halfH, Math.min(halfH, event.getRawY() - card.getHeight() / 2f));
                applyCardTranslation();
                return true;
            case MotionEvent.ACTION_UP:
            case MotionEvent.ACTION_CANCEL:
                return true;
        }
        return false;
    }

    private void applyCardTranslation() {
        if (card != null) {
            card.setTranslationX(dragOffsetX);
            card.setTranslationY(dragOffsetY - imeShift);
        }
    }

    private void closePanel() {
        if (card == null || isFinishing()) {
            finish();
            return;
        }
        card.animate().alpha(0f).scaleX(.96f).scaleY(.96f).setDuration(140)
            .withEndAction(this::finish).start();
    }

    @Override
    protected void onResume() {
        super.onResume();
        isVisible = true;
        if (UserConfig.isValidAccount(currentAccount)) {
            // LaunchActivity pauses MTProto when it is covered by this Activity.
            // Without this the broadcast requests sit in the queue and look like
            // an extremely slow server.
            ConnectionsManager.getInstance(currentAccount).setAppPaused(false, false);
        }
        if (broadcastManager != null) {
            broadcastManager.addListener(this);
        }
        if (currentScreen == SCREEN_HOME
            && broadcastManager != null
            && broadcastManager.isRunning() != (activeCard != null)) {
            showScreen(SCREEN_HOME, false);
        } else if (currentScreen == SCREEN_HOME && activeCard != null) {
            updateActiveCardUi();
        }
        startBroadcastTicker();
    }

    @Override
    protected void onPause() {
        isVisible = false;
        if (contentContainer != null) {
            contentContainer.removeCallbacks(broadcastTicker);
        }
        saveDraftSilently();
        if (UserConfig.isValidAccount(currentAccount)
            && (broadcastManager == null || !broadcastManager.isRunning())) {
            ConnectionsManager.getInstance(currentAccount).setAppPaused(
                ApplicationLoader.mainInterfacePaused,
                false
            );
        }
        if (broadcastManager != null) {
            broadcastManager.removeListener(this);
        }
        super.onPause();
    }

    @Override
    protected void onDestroy() {
        isVisible = false;
        if (broadcastManager != null) {
            broadcastManager.removeListener(this);
        }
        super.onDestroy();
    }

    private void handleBackPressed() {
        if (currentScreen == SCREEN_TARGETS) {
            showScreen(composerMode == RPlusStore.MODE_GCAST ? SCREEN_GCAST : SCREEN_UCAST);
            return;
        }
        if (currentScreen == SCREEN_GCAST || currentScreen == SCREEN_UCAST) {
            saveDraftSilently();
        }
        if (currentScreen != SCREEN_HOME) {
            showScreen(SCREEN_HOME);
            return;
        }
        closePanel();
    }

    @Override
    public void onBroadcastStateChanged(int account) {
        if (account != currentAccount || broadcastManager == null) {
            return;
        }
        if (currentScreen == SCREEN_HOME) {
            if (broadcastManager.isRunning() != (activeCard != null)) {
                showScreen(SCREEN_HOME, false);
            } else {
                updateActiveCardUi();
            }
        } else {
            updateActiveCardUi();
        }
        maybeNotifyPause();
        startBroadcastTicker();
    }

    private void startBroadcastTicker() {
        if (contentContainer != null) {
            contentContainer.removeCallbacks(broadcastTicker);
            contentContainer.post(broadcastTicker);
        }
    }

    private void showScreen(int screen) {
        showScreen(screen, true);
    }

    private void showScreen(int screen, boolean animate) {
        hideKeyboard();
        currentScreen = screen;
        if (activeCard != null) {
            activeCard.removeCallbacks(activeCardRefresh);
        }
        contentContainer.removeAllViews();
        contentScroll = null;
        composer = null;
        previewView = null;
        counterView = null;
        targetSummaryView = null;
        activeCard = null;
        activeStatusView = null;
        activeProgressView = null;
        activeStatsView = null;
        activeLogView = null;
        pauseResumeButton = null;
        limitCountdownView = null;
        activeProgressBar = null;

        switch (screen) {
            case SCREEN_GCAST:
            case SCREEN_UCAST:
                buildComposer();
                break;
            case SCREEN_BLACKLIST:
                buildBlacklist();
                break;
            case SCREEN_HISTORY:
                buildHistory();
                break;
            case SCREEN_ALERTS:
                buildAlerts();
                break;
            case SCREEN_TARGETS:
                buildTargetPicker();
                break;
            case SCREEN_HOME:
            default:
                buildHome();
                break;
        }
        contentContainer.animate().cancel();
        if (animate) {
            contentContainer.setAlpha(0f);
            contentContainer.setTranslationY(dp(6));
            contentContainer.animate()
                .alpha(1f)
                .translationY(0f)
                .setDuration(180)
                .start();
        } else {
            contentContainer.setAlpha(1f);
            contentContainer.setTranslationY(0f);
        }
        if (backButton != null) {
            backButton.setVisibility(screen == SCREEN_HOME ? View.GONE : View.VISIBLE);
        }
        startBroadcastTicker();
    }

    private void openComposer(int mode) {
        if (attachedMedia != null && attachedMediaMode != mode) {
            attachedMedia = null;
        }
        composerMode = mode;
        showScreen(mode == RPlusStore.MODE_GCAST ? SCREEN_GCAST : SCREEN_UCAST);
    }

    // ---------------------------------------------------------------------------------------
    // Home
    // ---------------------------------------------------------------------------------------

    private void buildHome() {
        setActionBar("R+ Gram", "Pusat broadcast");

        LinearLayout body = createBody();

        if (broadcastManager.isRunning()) {
            body.addView(buildActiveCard(), fullWidth(top(8)));
        }
        body.addView(buildAccountCard(), fullWidth(top(broadcastManager.isRunning() ? 10 : 8)));

        addHeader(body, "Pilih jenis broadcast");
        LinearLayout broadcastCard = newCard();
        broadcastCard.addView(buildRow(
            R.drawable.msg_groups,
            "GCAST",
            "Kirim ke semua grup & channel yang bisa diposting",
            null,
            true,
            () -> openComposer(RPlusStore.MODE_GCAST)
        ));
        broadcastCard.addView(divider(56));
        broadcastCard.addView(buildRow(
            R.drawable.msg_usersearch,
            "UCAST",
            "Kirim ke chat pribadi (hingga 500 terbaru, tanpa bot)",
            null,
            true,
            () -> openComposer(RPlusStore.MODE_UCAST)
        ));
        body.addView(broadcastCard);

        if (!broadcastManager.isRunning()) {
            ArrayList<RPlusStore.RPlusHistory> history = RPlusStore.getHistory(currentAccount);
            if (!history.isEmpty()) {
                addHeader(body, "Hasil terakhir");
                body.addView(buildHistoryCard(
                    history.get(0),
                    new SimpleDateFormat("d MMM yyyy, HH:mm", new Locale("id"))
                ), fullWidth(top(0)));
            }
        }

        addHeader(body, "Lainnya");
        int blacklisted = RPlusStore.getGroupBlacklist(currentAccount).size()
            + RPlusStore.getUserBlacklist(currentAccount).size();
        int alerts = RPlusStore.getAlerts(currentAccount).size();

        LinearLayout otherCard = newCard();
        otherCard.addView(buildRow(
            R.drawable.msg_block,
            "Blacklist",
            "Chat yang tidak ikut broadcast",
            blacklisted > 0 ? String.valueOf(blacklisted) : null,
            true,
            () -> showScreen(SCREEN_BLACKLIST)
        ));
        otherCard.addView(divider(56));
        otherCard.addView(buildRow(
            R.drawable.msg_stats,
            "Riwayat",
            "Broadcast dan jadwal tersimpan",
            null,
            true,
            () -> showScreen(SCREEN_HISTORY)
        ));
        otherCard.addView(divider(56));
        otherCard.addView(buildRow(
            R.drawable.msg_notifications,
            "Pesan",
            "Mention dan balasan terbaru",
            alerts > 0 ? (alerts > 99 ? "99+" : String.valueOf(alerts)) : null,
            true,
            () -> showScreen(SCREEN_ALERTS)
        ));
        body.addView(otherCard);

        addHeader(body, "Pengaturan");
        LinearLayout themeCard = newCard();
        themeCard.addView(buildRow(
            R.drawable.msg_colors,
            "Tema panel",
            "Warna ungu R+ untuk terang dan gelap",
            panelThemeLabel(),
            true,
            this::cyclePanelTheme
        ));
        themeCard.addView(divider(56));
        themeCard.addView(buildRow(
            R.drawable.msg_customize,
            "Tampilkan sidebar tepi kanan",
            "Tab ungu di daftar chat untuk membuka panel R+. Menu tetap tersedia.",
            RPlusStore.isSidebarEnabled() ? "Aktif" : "Mati",
            false,
            () -> {
                boolean enabled = !RPlusStore.isSidebarEnabled();
                RPlusStore.setSidebarEnabled(enabled);
                notifyMessage(enabled ? "Sidebar tepi kanan diaktifkan" : "Sidebar disembunyikan. Buka panel dari menu ⋮", false);
                showScreen(SCREEN_HOME, false);
            }
        ));
        themeCard.addView(divider(56));
        themeCard.addView(buildRow(
            R.drawable.msg_speed_medium,
            "Kecepatan kirim",
            "Jeda antar-chat untuk GCAST & UCAST",
            delayModeLabel(),
            false,
            () -> {
                RPlusStore.setDelayMode(currentAccount, (RPlusStore.getDelayMode(currentAccount) + 1) % 3);
                showScreen(SCREEN_HOME, false);
            }
        ));
        body.addView(themeCard);

        addFooter(body, "R+ Gram bukan aplikasi resmi Telegram. Broadcast dapat menyebabkan "
            + "pembatasan akun; gunakan hanya pada chat yang Anda kelola atau penerima yang "
            + "menyetujui.");
    }

    private View buildAccountCard() {
        LinearLayout card = newCard();
        card.setOrientation(LinearLayout.HORIZONTAL);
        card.setGravity(Gravity.CENTER_VERTICAL);
        card.setPadding(dp(16), dp(16), dp(16), dp(16));

        TLRPC.User self = MessagesController.getInstance(currentAccount)
            .getUser(UserConfig.getInstance(currentAccount).getClientUserId());
        // This placeholder is painted on screen when the profile has not loaded
        // yet, so it must carry the app's own name. It used to read
        // "Akun Telegram", which is the one place the old brand still surfaced.
        String name = self != null ? UserObject.getUserName(self) : "Akun R+ Gram";
        if (TextUtils.isEmpty(name)) {
            name = "Akun R+ Gram";
        }

        BackupImageView avatar = new BackupImageView(this);
        avatar.setRoundRadius(dp(26));
        avatar.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        if (self != null) {
            avatar.setForUserOrChat(self, new AvatarDrawable());
        } else {
            avatar.setImageDrawable(new AvatarDrawable());
        }
        card.addView(avatar, new LinearLayout.LayoutParams(dp(52), dp(52)));

        LinearLayout info = new LinearLayout(this);
        info.setOrientation(LinearLayout.VERTICAL);
        info.setPadding(dp(16), 0, 0, 0);

        TextView nameView = text(name, 17, color(Theme.key_windowBackgroundWhiteBlackText));
        nameView.setTypeface(AndroidUtilities.bold());
        info.addView(nameView);

        TextView statusView = text(
            self != null && !TextUtils.isEmpty(self.username) ? "@" + self.username : "Akun terhubung",
            14,
            color(Theme.key_windowBackgroundWhiteGrayText2)
        );
        statusView.setPadding(0, dp(2), 0, 0);
        info.addView(statusView);

        card.addView(info, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));
        return card;
    }

    private View buildActiveCard() {
        LinearLayout card = newCard();
        card.setPadding(dp(16), dp(16), dp(16), dp(8));

        LinearLayout topRow = new LinearLayout(this);
        topRow.setOrientation(LinearLayout.HORIZONTAL);
        topRow.setGravity(Gravity.CENTER_VERTICAL);

        TextView title = text(
            broadcastManager.getMode() == RPlusStore.MODE_GCAST
                ? "Broadcast grup aktif"
                : "Broadcast pengguna aktif",
            16,
            accent()
        );
        title.setTypeface(AndroidUtilities.bold());
        topRow.addView(title, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));

        activeProgressView = text("", 12, color(Theme.key_windowBackgroundWhiteGrayText2));
        topRow.addView(activeProgressView);
        card.addView(topRow);

        activeProgressBar = new LineProgressView(this);
        activeProgressBar.setContentDescription("Progres broadcast");
        activeProgressBar.setProgressColor(accentButton());
        activeProgressBar.setBackColor(color(Theme.key_divider));
        LinearLayout.LayoutParams barParams = new LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            dp(4)
        );
        barParams.topMargin = dp(12);
        card.addView(activeProgressBar, barParams);

        activeStatusView = text("", 14, color(Theme.key_windowBackgroundWhiteBlackText));
        activeStatusView.setPadding(0, dp(8), 0, 0);
        activeStatusView.setMaxLines(3);
        card.addView(activeStatusView);

        activeStatsView = text("", 12, color(Theme.key_windowBackgroundWhiteGrayText2));
        activeStatsView.setPadding(0, dp(6), 0, 0);
        card.addView(activeStatsView);

        activeLogView = text("", 12, color(Theme.key_windowBackgroundWhiteGrayText2));
        activeLogView.setPadding(0, dp(8), 0, 0);
        activeLogView.setLineSpacing(dp(2), 1f);
        activeLogView.setMaxLines(6);
        activeLogView.setEllipsize(TextUtils.TruncateAt.END);
        activeLogView.setVisibility(View.GONE);
        card.addView(activeLogView);

        LinearLayout controls = new LinearLayout(this);
        controls.setOrientation(LinearLayout.HORIZONTAL);
        controls.setGravity(Gravity.CENTER_VERTICAL);
        controls.setPadding(0, dp(2), 0, 0);

        pauseResumeButton = textButton(
            broadcastManager.isPaused() ? "Lanjutkan" : "Jeda",
            accent(),
            () -> {
                if (broadcastManager.isPaused()) {
                    if (RPlusStore.isLimitLocked(currentAccount)) {
                        notifyMessage("Broadcast masih dikunci sementara", true);
                        return;
                    }
                    RPlusBroadcastService.resume(this, currentAccount);
                } else {
                    RPlusBroadcastService.pause(this, currentAccount);
                }
            }
        );
        controls.addView(pauseResumeButton, new LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.WRAP_CONTENT,
            ViewGroup.LayoutParams.WRAP_CONTENT
        ));

        View spacer = new View(this);
        controls.addView(spacer, new LinearLayout.LayoutParams(0, 1, 1));

        controls.addView(textButton("Batalkan", danger(), this::confirmCancelBroadcast),
            new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT));

        card.addView(controls);
        activeCard = card;
        updateActiveCardUi();
        return card;
    }

    private void updateActiveCardUi() {
        if (activeCard == null) {
            return;
        }
        int total = Math.max(broadcastManager.getTotal(), 0);
        int completed = Math.min(broadcastManager.getCompleted(), total);
        if (activeProgressView != null) {
            activeProgressView.setText(completed + " / " + total + " selesai");
        }
        if (activeProgressBar != null) {
            activeProgressBar.setProgress(total <= 0 ? 0f : completed / (float) total, true);
            activeProgressBar.setContentDescription("Progres broadcast " + completed + " dari " + total);
        }
        if (activeStatusView != null) {
            String state;
            String last = broadcastManager.getLastTarget();
            String next = broadcastManager.getNextTarget();
            if (broadcastManager.isPreparingMedia()) {
                state = "Mengunggah lampiran sekali untuk semua target…";
            } else if (broadcastManager.isPaused()) {
                String reason = broadcastManager.getPauseReason();
                long remaining = RPlusStore.getLimitLockUntil(currentAccount) - System.currentTimeMillis();
                state = TextUtils.isEmpty(reason) ? "Dijeda" : "Dijeda · " + reason;
                if (remaining > 0) {
                    state += " · coba lagi dalam " + formatRemaining(remaining);
                }
            } else if (broadcastManager.getCurrentTarget() != null) {
                long started = broadcastManager.getRequestStartedAt();
                long elapsed = started > 0 ? System.currentTimeMillis() - started : 0;
                state = "Mengirim ke " + broadcastManager.getCurrentTarget()
                    + (elapsed >= 1500
                        ? " · menunggu respons server (" + (elapsed / 1000) + " dtk)"
                        : "…");
                if (elapsed >= 3000) {
                    int cs = ConnectionsManager.getInstance(currentAccount).getConnectionState();
                    String conn = cs == ConnectionsManager.ConnectionStateConnected ? "terhubung"
                        : cs == ConnectionsManager.ConnectionStateConnecting ? "menghubungkan"
                        : cs == ConnectionsManager.ConnectionStateWaitingForNetwork ? "menunggu jaringan"
                        : cs == ConnectionsManager.ConnectionStateUpdating ? "memperbarui"
                        : cs == ConnectionsManager.ConnectionStateConnectingToProxy ? "menghubungkan proxy"
                        : "status " + cs;
                    state += " · koneksi: " + conn;
                }
            } else if (last != null) {
                boolean success = broadcastManager.wasLastTargetSuccess();
                long duration = broadcastManager.getLastSendDurationMs();
                state = (success ? "✓ " : "✗ ") + last
                    + (success ? " terkirim" : " gagal")
                    + (duration > 0 ? " (" + formatDuration(duration) + ")" : "");
                String failure = broadcastManager.getLastFailureReason();
                if (!success && !TextUtils.isEmpty(failure)) {
                    state += " — " + failure;
                }
                state += next != null ? " · lanjut ke " + next : " · selesai";
            } else {
                state = "Menyiapkan target…";
            }
            activeStatusView.setText(state);
        }
        if (activeStatsView != null) {
            activeStatsView.setText("Terkirim " + broadcastManager.getSent()
                + " · Gagal " + broadcastManager.getFailed()
                + " · Dilewati " + broadcastManager.getSkipped());
        }
        if (activeLogView != null) {
            ArrayList<RPlusBroadcastManager.RPlusTargetResult> results =
                broadcastManager.getRecentResults();
            if (results.isEmpty()) {
                activeLogView.setVisibility(View.GONE);
            } else {
                StringBuilder log = new StringBuilder();
                for (RPlusBroadcastManager.RPlusTargetResult result : results) {
                    if (log.length() > 0) {
                        log.append('\n');
                    }
                    log.append(result.success ? "✓ " : "✗ ").append(result.name);
                    if (result.durationMs > 0) {
                        log.append(" (").append(formatDuration(result.durationMs)).append(")");
                    }
                    if (!result.success && !TextUtils.isEmpty(result.reason)) {
                        log.append(" — ").append(result.reason);
                    }
                }
                activeLogView.setText(log);
                activeLogView.setVisibility(View.VISIBLE);
            }
        }
        if (pauseResumeButton != null) {
            boolean locked = RPlusStore.isLimitLocked(currentAccount);
            long remaining = RPlusStore.getLimitLockUntil(currentAccount) - System.currentTimeMillis();
            pauseResumeButton.setEnabled(!locked);
            pauseResumeButton.setAlpha(locked ? .5f : 1f);
            pauseResumeButton.setText(locked
                ? "Tunggu " + formatRemaining(remaining)
                : (broadcastManager.isPaused() ? "Lanjutkan" : "Jeda"));
            if (activeCard != null) {
                activeCard.removeCallbacks(activeCardRefresh);
                if (locked) {
                    long refreshDelay = Math.max(
                        1000,
                        RPlusStore.getLimitLockUntil(currentAccount) - System.currentTimeMillis() + 500
                    );
                    activeCard.postDelayed(activeCardRefresh, refreshDelay);
                }
            }
        }
    }

    // ---------------------------------------------------------------------------------------
    // Composer
    // ---------------------------------------------------------------------------------------

    private void buildComposer() {
        final boolean isGroup = composerMode == RPlusStore.MODE_GCAST;
        RPlusBroadcastManager.TargetSnapshot snapshot =
            RPlusBroadcastManager.buildTargets(currentAccount, composerMode);

        setActionBar(
            isGroup ? "Broadcast grup & channel" : "Broadcast pengguna",
            snapshot.targets.size() + " target"
        );

        LinearLayout body = createBody();

        if (broadcastManager.isRunning()) {
            body.addView(buildNotice(
                R.drawable.msg_info,
                "Broadcast lain sedang berjalan",
                "Selesaikan atau batalkan broadcast aktif sebelum memulai yang baru.",
                accent()
            ), fullWidth(top(12)));
        }
        if (RPlusStore.isLimitLocked(currentAccount)) {
            String limitReason = RPlusStore.getLimitReason(currentAccount);
            body.addView(buildNotice(
                R.drawable.msg_info,
                "Broadcast dikunci sementara",
                TextUtils.isEmpty(limitReason)
                    ? "Akun dibatasi sementara oleh Telegram."
                    : limitReason,
                danger()
            ), fullWidth(top(12)));
            limitCountdownView = text("", 12, danger());
            limitCountdownView.setPadding(dp(4), dp(8), dp(4), 0);
            body.addView(limitCountdownView, fullWidth(top(0)));
            updateComposerCountdown();
        }

        body.addView(buildTargetCard(snapshot, isGroup), fullWidth(top(12)));

        addHeader(body, "Kecepatan");
        LinearLayout speedCard = newCard();
        speedCard.addView(buildRow(
            R.drawable.msg_speed_medium,
            "Jeda antar-chat",
            delayModeLabel(),
            null,
            true,
            () -> {
                int next = (RPlusStore.getDelayMode(currentAccount) + 1) % 3;
                RPlusStore.setDelayMode(currentAccount, next);
                saveDraftSilently();
                showScreen(currentScreen, false);
            }
        ));
        body.addView(speedCard, fullWidth(top(0)));
        TextView speedHint = text(
            RPlusStore.getDelayMode(currentAccount) == RPlusStore.DELAY_FAST
                ? "Mode cepat lebih berisiko terkena FLOOD_WAIT."
                : "Jeda lebih lama mengurangi risiko pembatasan akun.",
            12,
            color(Theme.key_windowBackgroundWhiteGrayText2)
        );
        speedHint.setPadding(dp(4), dp(8), dp(4), 0);
        body.addView(speedHint, fullWidth(top(0)));

        addHeader(body, "Pesan");
        body.addView(buildEditorCard(isGroup), fullWidth(top(0)));

        addHeader(body, "Lampiran");
        body.addView(buildAttachmentCard(), fullWidth(top(0)));
        TextView attachHint = text(
            attachedMedia != null
                ? "Teks di atas menjadi keterangan (maks. " + RPlusMedia.MAX_CAPTION_LENGTH + " karakter). Media diunggah sekali lalu dikirim ke semua target."
                : "Opsional: satu foto, video, atau file per broadcast.",
            12,
            color(Theme.key_windowBackgroundWhiteGrayText2)
        );
        attachHint.setPadding(dp(4), dp(8), dp(4), 0);
        body.addView(attachHint, fullWidth(top(0)));

        addHeader(body, "Pratinjau");
        body.addView(buildPreviewCard(), fullWidth(top(0)));

        TextView startButton = primaryButton(
            isGroup ? "Mulai broadcast grup" : "Mulai broadcast pengguna",
            this::confirmStart
        );
        if (broadcastManager.isRunning() || snapshot.targets.isEmpty()) {
            startButton.setAlpha(.5f);
            startButton.setEnabled(false);
        }

        LinearLayout bar = new LinearLayout(this);
        bar.setOrientation(LinearLayout.HORIZONTAL);
        bar.setGravity(Gravity.CENTER_VERTICAL);
        bar.setPadding(dp(16), dp(12), dp(16), dp(12));
        bar.setBackgroundColor(color(Theme.key_windowBackgroundWhite));
        bar.addView(startButton, new LinearLayout.LayoutParams(
            0,
            ViewGroup.LayoutParams.WRAP_CONTENT,
            1
        ));

        View scheduleButton = tonalIconButton(
            R.drawable.msg_calendar,
            "Jadwalkan broadcast",
            this::scheduleCurrent
        );
        LinearLayout.LayoutParams scheduleParams = new LinearLayout.LayoutParams(dp(48), dp(48));
        scheduleParams.setMarginStart(dp(8));
        bar.addView(scheduleButton, scheduleParams);

        LinearLayout barWrapper = new LinearLayout(this);
        barWrapper.setOrientation(LinearLayout.VERTICAL);
        barWrapper.setBackgroundColor(color(Theme.key_windowBackgroundWhite));
        View barDivider = new View(this);
        barDivider.setBackgroundColor(color(Theme.key_divider));
        barWrapper.addView(barDivider, new LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            Math.max(1, dp(0.5f))
        ));
        barWrapper.addView(bar, new LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.WRAP_CONTENT
        ));

        contentContainer.addView(barWrapper, new FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.WRAP_CONTENT,
            Gravity.BOTTOM
        ));
        final ScrollView scrollForBar = contentScroll;
        if (scrollForBar != null && scrollForBar.getLayoutParams() instanceof FrameLayout.LayoutParams) {
            ((FrameLayout.LayoutParams) scrollForBar.getLayoutParams()).bottomMargin = dp(80);
            scrollForBar.setLayoutParams(scrollForBar.getLayoutParams());
        }
        barWrapper.addOnLayoutChangeListener((v, left, top, right, bottom, oldLeft, oldTop, oldRight, oldBottom) -> {
            int height = bottom - top;
            if (scrollForBar == null || height <= 0) {
                return;
            }
            ViewGroup.LayoutParams params = scrollForBar.getLayoutParams();
            if (params instanceof FrameLayout.LayoutParams
                && ((FrameLayout.LayoutParams) params).bottomMargin != height) {
                ((FrameLayout.LayoutParams) params).bottomMargin = height;
                scrollForBar.setLayoutParams(params);
            }
        });

        updatePreview();
    }

    private View buildTargetCard(RPlusBroadcastManager.TargetSnapshot snapshot, boolean isGroup) {
        LinearLayout card = newCard();
        card.setOrientation(LinearLayout.HORIZONTAL);
        card.setGravity(Gravity.CENTER_VERTICAL);
        card.setPadding(dp(16), dp(12), dp(16), dp(12));

        ImageView icon = new ImageView(this);
        icon.setImageResource(isGroup ? R.drawable.msg_groups : R.drawable.msg_usersearch);
        icon.setColorFilter(accent());
        icon.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        LinearLayout.LayoutParams iconParams = new LinearLayout.LayoutParams(dp(24), dp(24));
        iconParams.setMarginEnd(dp(16));
        card.addView(icon, iconParams);

        LinearLayout info = new LinearLayout(this);
        info.setOrientation(LinearLayout.VERTICAL);

        targetSummaryView = text(
            snapshot.targets.size() + (isGroup ? " grup & channel" : " pengguna"),
            16,
            color(Theme.key_windowBackgroundWhiteBlackText)
        );
        targetSummaryView.setTypeface(AndroidUtilities.bold());
        info.addView(targetSummaryView);

        StringBuilder detail = new StringBuilder();
        if (snapshot.blacklisted > 0) {
            detail.append(snapshot.blacklisted).append(" dikecualikan");
        }
        if (snapshot.unavailable > 0) {
            if (detail.length() > 0) {
                detail.append(" · ");
            }
            detail.append(snapshot.unavailable).append(" tidak tersedia");
        }
        if (detail.length() == 0) {
            detail.append(snapshot.targets.isEmpty()
                ? (isGroup
                    ? "Belum ada grup/channel yang bisa dijangkau. Ikuti grup atau pastikan Anda punya hak posting di channel."
                    : "Belum ada chat pengguna yang bisa dijangkau.")
                : "Siap dikirim");
        }
        TextView detailView = text(detail, 14, color(Theme.key_windowBackgroundWhiteGrayText2));
        detailView.setPadding(0, dp(2), 0, 0);
        info.addView(detailView);

        if (snapshot.targets.isEmpty()) {
            TextView reload = textButton("Muat ulang target", accent(), () -> {
                saveDraftSilently();
                showScreen(currentScreen);
            });
            reload.setGravity(Gravity.START);
            reload.setPadding(0, 0, 0, 0);
            LinearLayout.LayoutParams reloadParams = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            );
            reloadParams.topMargin = dp(4);
            info.addView(reload, reloadParams);
        }
        if (!snapshot.targets.isEmpty() || !snapshot.excluded.isEmpty()) {
            TextView pick = textButton("Lihat & pilih target", accent(), () -> {
                saveDraftSilently();
                showScreen(SCREEN_TARGETS);
            });
            pick.setGravity(Gravity.START);
            pick.setPadding(0, 0, 0, 0);
            LinearLayout.LayoutParams pickParams = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            );
            pickParams.topMargin = dp(4);
            info.addView(pick, pickParams);
        }

        card.addView(info, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));
        return card;
    }

    private View buildEditorCard(boolean isGroup) {
        LinearLayout card = newCard();
        FrameLayout editorBox = new FrameLayout(this);

        composer = new EditText(this);
        composer.setBackground(null);
        composer.setTextSize(16);
        composer.setTextColor(color(Theme.key_windowBackgroundWhiteBlackText));
        composer.setHintTextColor(color(Theme.key_windowBackgroundWhiteHintText));
        composer.setHint(isGroup ? "Tulis pesan untuk grup…" : "Tulis pesan untuk pengguna…");
        composer.setGravity(Gravity.TOP | Gravity.START);
        composer.setInputType(InputType.TYPE_CLASS_TEXT
            | InputType.TYPE_TEXT_FLAG_MULTI_LINE
            | InputType.TYPE_TEXT_FLAG_CAP_SENTENCES);
        composer.setMinLines(4);
        composer.setMaxLines(10);
        composer.setFilters(new InputFilter[]{new InputFilter.LengthFilter(MAX_MESSAGE_LENGTH)});
        composer.setPadding(dp(16), dp(12), dp(16), dp(32));
        composer.addTextChangedListener(new TextWatcher() {
            @Override
            public void beforeTextChanged(CharSequence s, int start, int count, int after) {
            }

            @Override
            public void onTextChanged(CharSequence s, int start, int before, int count) {
                updatePreview();
            }

            @Override
            public void afterTextChanged(android.text.Editable s) {
            }
        });
        editorBox.addView(composer, new FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.WRAP_CONTENT
        ));

        counterView = text("0 / " + MAX_MESSAGE_LENGTH, 12, color(Theme.key_windowBackgroundWhiteGrayText2));
        FrameLayout.LayoutParams counterParams = new FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.WRAP_CONTENT,
            ViewGroup.LayoutParams.WRAP_CONTENT,
            Gravity.END | Gravity.BOTTOM
        );
        counterParams.setMarginEnd(dp(16));
        counterParams.bottomMargin = dp(12);
        editorBox.addView(counterView, counterParams);

        card.addView(editorBox, new LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.WRAP_CONTENT
        ));

        ArrayList<RPlusStore.RPlusTemplate> templates = RPlusStore.getTemplates(currentAccount, composerMode);
        if (!templates.isEmpty() && !TextUtils.isEmpty(templates.get(0).text)) {
            RPlusStore.RPlusTemplate template = templates.get(0);
            CharSequence restored = ChatActivityEnterView.applyMessageEntities(
                RPlusStore.decodeEntities(template.entities),
                template.text,
                composer.getPaint().getFontMetricsInt()
            );
            composer.setText(TextUtils.isEmpty(restored) ? template.text : restored);
            composer.setSelection(composer.length());
        }
        return card;
    }

    private View buildPreviewCard() {
        LinearLayout card = newCard();
        card.setPadding(dp(16), dp(12), dp(16), dp(12));
        previewView = text("", 16, color(Theme.key_windowBackgroundWhiteBlackText));
        previewView.setLineSpacing(dp(2), 1.05f);
        previewView.setMinHeight(dp(48));
        card.addView(previewView, new LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.WRAP_CONTENT
        ));
        return card;
    }

    private void updatePreview() {
        if (composer == null || previewView == null) {
            return;
        }
        String raw = composer.getText().toString();
        if (counterView != null) {
            counterView.setText(raw.length() + " / " + MAX_MESSAGE_LENGTH);
        }
        if (TextUtils.isEmpty(raw.trim())) {
            previewView.setText("Pratinjau pesan akan muncul di sini.");
            previewView.setTextColor(color(Theme.key_windowBackgroundWhiteGrayText2));
            return;
        }
        previewView.setTextColor(color(Theme.key_windowBackgroundWhiteBlackText));
        ArrayList<TLRPC.MessageEntity> entities = collectEntities();
        CharSequence formatted = ChatActivityEnterView.applyMessageEntities(
            entities,
            raw,
            previewView.getPaint().getFontMetricsInt()
        );
        previewView.setText(TextUtils.isEmpty(formatted) ? raw : formatted);
    }

    private ArrayList<TLRPC.MessageEntity> collectEntities() {
        if (composer == null) {
            return new ArrayList<>();
        }
        CharSequence[] value = {new SpannableStringBuilder(composer.getText())};
        ArrayList<TLRPC.MessageEntity> result = MediaDataController.getInstance(currentAccount)
            .getEntities(value, true, false);
        return result == null ? new ArrayList<>() : result;
    }

    private boolean ensureComposerText() {
        if (importingMedia) {
            notifyMessage("Tunggu, lampiran sedang disiapkan", true);
            return false;
        }
        boolean empty = composer == null || TextUtils.isEmpty(composer.getText().toString().trim());
        if (empty && attachedMedia == null) {
            notifyMessage("Tulis pesan atau lampirkan media terlebih dahulu", true);
            return false;
        }
        if (attachedMedia != null && composer != null
            && composer.getText().length() > RPlusMedia.MAX_CAPTION_LENGTH) {
            notifyMessage("Keterangan media maksimal " + RPlusMedia.MAX_CAPTION_LENGTH + " karakter", true);
            return false;
        }
        if (attachedMedia != null && !attachedMedia.exists()) {
            attachedMedia = null;
            notifyMessage("File lampiran hilang, pilih ulang", true);
            showScreen(currentScreen, false);
            return false;
        }
        return true;
    }

    private String draftName() {
        return composerMode == RPlusStore.MODE_GCAST ? "Draft Gcast" : "Draft Ucast";
    }

    private void saveDraftSilently() {
        if (composer == null) {
            return;
        }
        String message = composer.getText().toString();
        if (TextUtils.isEmpty(message.trim())) {
            return;
        }
        ArrayList<RPlusStore.RPlusTemplate> templates =
            RPlusStore.getTemplates(currentAccount, composerMode);
        if (!templates.isEmpty() && message.equals(templates.get(0).text)) {
            return;
        }
        RPlusStore.saveTemplate(
            currentAccount,
            composerMode,
            draftName(),
            message,
            collectEntities()
        );
    }

    private void scheduleCurrent() {
        if (!ensureComposerText()) {
            return;
        }
        if (RPlusStore.isLimitLocked(currentAccount)) {
            showLimitDialog();
            return;
        }
        if (!ensureExactAlarmPermission()) {
            return;
        }
        openSchedulePicker();
    }

    private boolean ensureExactAlarmPermission() {
        if (Build.VERSION.SDK_INT < 31) {
            return true;
        }
        AlarmManager alarmManager = (AlarmManager) getSystemService(ALARM_SERVICE);
        if (alarmManager == null || alarmManager.canScheduleExactAlarms()) {
            return true;
        }
        AlertDialog.Builder builder = new AlertDialog.Builder(this);
        builder.setTitle("Izinkan jadwal tepat waktu");
        builder.setMessage("Android membatasi alarm latar belakang. Tanpa izin ini, broadcast "
            + "terjadwal bisa terlambat atau gagal dimulai saat aplikasi ditutup.");
        builder.setNegativeButton("Tetap jadwalkan", (dialog, which) -> openSchedulePicker());
        builder.setPositiveButton("Buka pengaturan", (dialog, which) -> {
            try {
                startActivity(new Intent(
                    Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM,
                    Uri.parse("package:" + getPackageName())
                ));
            } catch (Throwable e) {
                notifyMessage("Pengaturan alarm tidak tersedia di perangkat ini", true);
            }
        });
        builder.show();
        return false;
    }

    private String delayModeLabel() {
        switch (RPlusStore.getDelayMode(currentAccount)) {
            case RPlusStore.DELAY_FAST:
                return "Cepat · 0,8–1,5 detik";
            case RPlusStore.DELAY_SAFE:
                return "Aman · 3,5–5,5 detik";
            case RPlusStore.DELAY_NORMAL:
            default:
                return "Normal · 2–3,5 detik";
        }
    }

    private void openSchedulePicker() {
        if (composer == null) {
            return;
        }
        hideKeyboard();
        AlertsCreator.createScheduleDatePickerDialog(
            this,
            0,
            (notify, scheduleDate, scheduleRepeatPeriod) -> {
                if (composer == null) {
                    return;
                }
                if (scheduleDate == 0 || scheduleDate == 0x7ffffffe) {
                    notifyMessage("Pilih tanggal dan waktu terlebih dahulu", true);
                    return;
                }
                long when = scheduleDate * 1000L;
                if (when <= System.currentTimeMillis()) {
                    notifyMessage("Waktu jadwal harus di masa depan", true);
                    return;
                }
                ArrayList<TLRPC.MessageEntity> entities = collectEntities();
                RPlusStore.saveTemplate(
                    currentAccount,
                    composerMode,
                    draftName(),
                    composer.getText().toString(),
                    entities
                );
                RPlusScheduleManager.schedule(
                    this,
                    currentAccount,
                    composerMode,
                    composer.getText().toString(),
                    entities,
                    when,
                    attachedMedia
                );
                notifyMessage(attachedMedia != null ? "Broadcast dengan media dijadwalkan" : "Broadcast dijadwalkan", false);
            }
        );
    }

    private void confirmStart() {
        if (!ensureComposerText()) {
            return;
        }
        if (RPlusStore.isLimitLocked(currentAccount)) {
            showLimitDialog();
            return;
        }
        if (broadcastManager.isRunning()) {
            notifyMessage("Masih ada broadcast aktif", true);
            return;
        }
        RPlusBroadcastManager.TargetSnapshot snapshot =
            RPlusBroadcastManager.buildTargets(currentAccount, composerMode);
        if (snapshot.targets.isEmpty()) {
            notifyMessage("Tidak ada target yang bisa dijangkau", true);
            return;
        }
        String unit = composerMode == RPlusStore.MODE_GCAST ? "grup/channel" : "pengguna";
        hideKeyboard();
        AlertDialog.Builder builder = new AlertDialog.Builder(this);
        builder.setTitle("Mulai broadcast?");
        builder.setMessage("Pesan" + (attachedMedia != null ? " dengan " + attachedMedia.typeLabel().toLowerCase(Locale.ROOT) : "")
            + " akan dikirim ke " + snapshot.targets.size() + " " + unit + ".\n\n"
            + "Fitur ini dapat menyebabkan akun dibatasi, dibekukan, atau dihapus oleh Telegram. "
            + "Gunakan hanya pada chat yang Anda kelola atau penerima yang telah menyetujui. "
            + "Jeda antar-chat: " + delayModeLabel() + ". "
            + "Risiko penggunaan ditanggung pengguna.");
        builder.setNegativeButton(LocaleController.getString(R.string.Cancel), null);
        builder.setPositiveButton("Mulai", (dialog, which) -> {
            if (composer == null) {
                return;
            }
            String message = composer.getText().toString();
            ArrayList<TLRPC.MessageEntity> entities = collectEntities();
            RPlusStore.saveTemplate(currentAccount, composerMode, draftName(), message, entities);
            boolean started = RPlusBroadcastService.start(
                this,
                currentAccount,
                composerMode,
                message,
                RPlusStore.encodeEntities(entities),
                attachedMedia != null ? attachedMedia.encode() : null
            );
            if (started) {
                attachedMedia = null;
                final long requestedAt = System.currentTimeMillis();
                showScreen(SCREEN_HOME);
                if (rootView != null) {
                    rootView.postDelayed(() -> {
                        if (!isFinishing()
                            && !broadcastManager.isRunning()
                            && broadcastManager.getStartedAt() < requestedAt) {
                            notifyMessage(
                                "Broadcast tidak dimulai. Periksa notifikasi atau target.",
                                true
                            );
                        }
                    }, 3000);
                }
            } else {
                notifyMessage("Layanan broadcast tidak dapat dimulai", true);
            }
        });
        builder.show();
    }

    // ---------------------------------------------------------------------------------------
    // Attachment
    // ---------------------------------------------------------------------------------------

    private View buildAttachmentCard() {
        LinearLayout card = newCard();
        if (importingMedia) {
            card.addView(buildRow(R.drawable.input_attach, "Menyiapkan lampiran…",
                "Menyalin file ke R+ Gram", null, false, null));
            return card;
        }
        if (attachedMedia == null) {
            card.addView(buildRow(R.drawable.msg_photos, "Lampirkan foto",
                "Dari galeri", null, true, () -> openMediaPicker(RPlusMedia.TYPE_PHOTO)));
            card.addView(divider(56));
            card.addView(buildRow(R.drawable.msg_media, "Lampirkan video",
                "Diputar langsung di chat", null, true, () -> openMediaPicker(RPlusMedia.TYPE_VIDEO)));
            card.addView(divider(56));
            card.addView(buildRow(R.drawable.input_attach, "Lampirkan file",
                "Dokumen, PDF, APK, dan lainnya", null, true, () -> openMediaPicker(RPlusMedia.TYPE_FILE)));
            return card;
        }

        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(dp(12), dp(12), dp(12), dp(12));

        ImageView thumb = new ImageView(this);
        thumb.setScaleType(ImageView.ScaleType.CENTER_CROP);
        thumb.setBackground(rounded(composite(accent(), color(Theme.key_windowBackgroundWhite), .12f), 12));
        thumb.setClipToOutline(true);
        thumb.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        android.graphics.Bitmap preview = loadPreviewBitmap(attachedMedia);
        if (preview != null) {
            thumb.setImageBitmap(preview);
        } else {
            thumb.setScaleType(ImageView.ScaleType.CENTER);
            thumb.setImageResource(attachedMedia.type == RPlusMedia.TYPE_VIDEO ? R.drawable.msg_media : R.drawable.input_attach);
            thumb.setColorFilter(accent());
        }
        row.addView(thumb, new LinearLayout.LayoutParams(dp(64), dp(64)));

        LinearLayout info = new LinearLayout(this);
        info.setOrientation(LinearLayout.VERTICAL);
        info.setPadding(dp(12), 0, dp(8), 0);
        TextView nameView = text(TextUtils.isEmpty(attachedMedia.name) ? attachedMedia.typeLabel() : attachedMedia.name,
            15, color(Theme.key_windowBackgroundWhiteBlackText));
        nameView.setMaxLines(2);
        nameView.setEllipsize(TextUtils.TruncateAt.MIDDLE);
        info.addView(nameView);
        String meta = attachedMedia.typeLabel() + " · " + attachedMedia.sizeLabel();
        if (attachedMedia.type == RPlusMedia.TYPE_VIDEO && attachedMedia.duration > 0) {
            meta += " · " + formatDuration((long) (attachedMedia.duration * 1000));
        }
        TextView metaView = text(meta, 13, color(Theme.key_windowBackgroundWhiteGrayText2));
        metaView.setPadding(0, dp(2), 0, 0);
        info.addView(metaView);
        row.addView(info, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));
        card.addView(row);

        LinearLayout actions = new LinearLayout(this);
        actions.setOrientation(LinearLayout.HORIZONTAL);
        actions.setPadding(dp(4), 0, dp(4), dp(4));
        final int replaceType = attachedMedia.type;
        actions.addView(textButton("Ganti", accent(), () -> openMediaPicker(replaceType)));
        View spacer = new View(this);
        actions.addView(spacer, new LinearLayout.LayoutParams(0, 1, 1));
        actions.addView(textButton("Hapus lampiran", danger(), () -> {
            attachedMedia = null;
            saveDraftSilently();
            showScreen(currentScreen, false);
        }));
        card.addView(actions);
        return card;
    }

    private android.graphics.Bitmap loadPreviewBitmap(RPlusMedia media) {
        try {
            if (media.type == RPlusMedia.TYPE_PHOTO) {
                android.graphics.BitmapFactory.Options options = new android.graphics.BitmapFactory.Options();
                int largest = Math.max(media.width, media.height);
                options.inSampleSize = 1;
                while (largest / (options.inSampleSize * 2) >= dp(64)) {
                    options.inSampleSize *= 2;
                }
                return android.graphics.BitmapFactory.decodeFile(media.path, options);
            }
            if (media.type == RPlusMedia.TYPE_VIDEO) {
                android.media.MediaMetadataRetriever retriever = new android.media.MediaMetadataRetriever();
                try {
                    retriever.setDataSource(media.path);
                    android.graphics.Bitmap frame = retriever.getFrameAtTime(0);
                    if (frame != null && frame.getWidth() > dp(128)) {
                        float scale = dp(128) / (float) frame.getWidth();
                        frame = android.graphics.Bitmap.createScaledBitmap(frame, dp(128),
                            Math.max(1, (int) (frame.getHeight() * scale)), true);
                    }
                    return frame;
                } finally {
                    retriever.release();
                }
            }
        } catch (Throwable e) {
            FileLog.e(e);
        }
        return null;
    }

    /**
     * Opens the system picker. It returns a one-time grant for the chosen item only,
     * so no storage/gallery permission prompt is needed.
     */
    private void openMediaPicker(int type) {
        saveDraftSilently();
        hideKeyboard();
        pendingPickType = type;
        Intent intent = new Intent(Intent.ACTION_GET_CONTENT);
        intent.addCategory(Intent.CATEGORY_OPENABLE);
        intent.setType(type == RPlusMedia.TYPE_PHOTO ? "image/*" : type == RPlusMedia.TYPE_VIDEO ? "video/*" : "*/*");
        try {
            startActivityForResult(Intent.createChooser(intent,
                type == RPlusMedia.TYPE_PHOTO ? "Pilih foto" : type == RPlusMedia.TYPE_VIDEO ? "Pilih video" : "Pilih file"),
                REQUEST_PICK_MEDIA);
        } catch (Throwable e) {
            FileLog.e(e);
            notifyMessage("Tidak ada aplikasi galeri/berkas di perangkat ini", true);
        }
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode != REQUEST_PICK_MEDIA || resultCode != RESULT_OK || data == null || data.getData() == null) {
            return;
        }
        final Uri uri = data.getData();
        final int type = pendingPickType;
        final int mode = composerMode;
        importingMedia = true;
        if (currentScreen == SCREEN_GCAST || currentScreen == SCREEN_UCAST) {
            showScreen(currentScreen, false);
        }
        org.telegram.messenger.Utilities.globalQueue.postRunnable(() -> {
            RPlusMedia media = RPlusMedia.importFromUri(getApplicationContext(), uri, type);
            AndroidUtilities.runOnUIThread(() -> {
                importingMedia = false;
                if (isFinishing()) {
                    return;
                }
                if (media == null) {
                    notifyMessage("Lampiran tidak bisa dibaca atau lebih dari 2 GB", true);
                } else {
                    attachedMedia = media;
                    attachedMediaMode = mode;
                    notifyMessage(media.typeLabel() + " siap dikirim", false);
                }
                if (currentScreen == SCREEN_GCAST || currentScreen == SCREEN_UCAST) {
                    showScreen(currentScreen, false);
                }
            });
        });
    }

    // ---------------------------------------------------------------------------------------
    // Target picker
    // ---------------------------------------------------------------------------------------

    private static final int MAX_TARGET_ROWS = 400;

    private void buildTargetPicker() {
        final boolean isGroup = composerMode == RPlusStore.MODE_GCAST;
        RPlusBroadcastManager.TargetSnapshot snapshot =
            RPlusBroadcastManager.buildTargets(currentAccount, composerMode);
        final int[] included = {snapshot.targets.size()};
        setActionBar(isGroup ? "Target GCAST" : "Target UCAST", included[0] + " dipilih");

        LinearLayout body = createBody();
        TextView hint = text("Hapus centang untuk mengecualikan chat dari broadcast. "
            + "Pilihan disimpan ke blacklist dan berlaku juga untuk jadwal.",
            13, color(Theme.key_windowBackgroundWhiteGrayText2));
        hint.setPadding(dp(4), dp(12), dp(4), 0);
        body.addView(hint, fullWidth(top(0)));

        ArrayList<RPlusBroadcastManager.RPlusTarget> all = new ArrayList<>(snapshot.targets);
        all.addAll(snapshot.excluded);
        if (all.isEmpty()) {
            body.addView(emptyState(isGroup ? R.drawable.msg_groups : R.drawable.msg_usersearch,
                "Belum ada target", "Muat ulang daftar chat lalu coba lagi."));
            return;
        }
        LinearLayout card = newCard();
        int shown = Math.min(all.size(), MAX_TARGET_ROWS);
        for (int i = 0; i < shown; i++) {
            if (i > 0) {
                card.addView(divider(70));
            }
            RPlusBroadcastManager.RPlusTarget target = all.get(i);
            boolean checked = i < snapshot.targets.size();
            card.addView(buildTargetRow(target, isGroup, checked, delta -> {
                included[0] += delta;
                if (cardSubtitleView != null) {
                    cardSubtitleView.setText(included[0] + " dipilih");
                }
            }));
        }
        body.addView(card, fullWidth(top(12)));
        if (all.size() > shown) {
            addFooter(body, "Menampilkan " + shown + " dari " + all.size()
                + " chat terbaru. Chat lain tetap ikut kecuali dimasukkan ke blacklist.");
        }
    }

    private interface CountListener {
        void onChanged(int delta);
    }

    private View buildTargetRow(RPlusBroadcastManager.RPlusTarget target, boolean isGroup,
                                boolean initiallyChecked, CountListener listener) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setMinimumHeight(dp(60));
        row.setPadding(dp(16), dp(8), dp(12), dp(8));
        row.setBackground(ripple(null));

        String name = TextUtils.isEmpty(target.name) ? "Tanpa nama" : target.name;
        TLObject peer = isGroup
            ? MessagesController.getInstance(currentAccount).getChat(-target.dialogId)
            : MessagesController.getInstance(currentAccount).getUser(target.dialogId);
        View avatar;
        if (peer != null) {
            BackupImageView imageView = new BackupImageView(this);
            imageView.setRoundRadius(dp(20));
            imageView.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
            imageView.setForUserOrChat(peer, new AvatarDrawable());
            avatar = imageView;
        } else {
            avatar = buildLetterAvatar(name);
        }
        row.addView(avatar, new LinearLayout.LayoutParams(dp(40), dp(40)));

        TextView nameView = text(name, 16, color(Theme.key_windowBackgroundWhiteBlackText));
        nameView.setMaxLines(1);
        nameView.setEllipsize(TextUtils.TruncateAt.END);
        LinearLayout.LayoutParams nameParams = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1);
        nameParams.setMarginStart(dp(16));
        row.addView(nameView, nameParams);

        android.widget.CheckBox box = new android.widget.CheckBox(this);
        box.setChecked(initiallyChecked);
        box.setClickable(false);
        box.setFocusable(false);
        box.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        box.setButtonTintList(ColorStateList.valueOf(accentButton()));
        row.addView(box, new LinearLayout.LayoutParams(dp(48), dp(48)));

        row.setOnClickListener(v -> {
            boolean include = !box.isChecked();
            box.setChecked(include);
            if (isGroup) {
                RPlusStore.setGroupBlacklisted(currentAccount, target.dialogId, name, !include);
            } else {
                RPlusStore.setUserBlacklisted(currentAccount, target.dialogId, name, !include);
            }
            listener.onChanged(include ? 1 : -1);
            row.setContentDescription(name + (include ? ", ikut broadcast" : ", dikecualikan"));
        });
        row.setContentDescription(name + (initiallyChecked ? ", ikut broadcast" : ", dikecualikan"));
        return row;
    }

    private void confirmCancelBroadcast() {
        showConfirm(
            "Batalkan broadcast?",
            "Pesan yang sudah terkirim tidak dapat ditarik kembali.",
            "Batalkan",
            () -> RPlusBroadcastService.cancel(this, currentAccount)
        );
    }

    // ---------------------------------------------------------------------------------------
    // Blacklist
    // ---------------------------------------------------------------------------------------

    private void buildBlacklist() {
        setActionBar("Blacklist", "Chat yang tidak ikut broadcast");
        LinearLayout body = createBody();

        ArrayList<RPlusStore.RPlusPeer> groups = RPlusStore.getGroupBlacklist(currentAccount);
        ArrayList<RPlusStore.RPlusPeer> users = RPlusStore.getUserBlacklist(currentAccount);

        addHeader(body, "Grup");
        if (groups.isEmpty()) {
            body.addView(emptyState(
                R.drawable.msg_groups,
                "Belum ada grup dikecualikan",
                "Buka profil grup, lalu ketuk ikon R+ di samping nama untuk mengecualikannya."
            ));
        } else {
            LinearLayout card = newCard();
            for (int i = 0; i < groups.size(); i++) {
                if (i > 0) {
                    card.addView(divider(70));
                }
                card.addView(buildPeerRow(groups.get(i), true));
            }
            body.addView(card);
        }

        addHeader(body, "Pengguna");
        if (users.isEmpty()) {
            body.addView(emptyState(
                R.drawable.msg_usersearch,
                "Belum ada pengguna dikecualikan",
                "Buka profil pengguna, lalu ketuk ikon R+ di samping nama untuk mengecualikannya."
            ));
        } else {
            LinearLayout card = newCard();
            for (int i = 0; i < users.size(); i++) {
                if (i > 0) {
                    card.addView(divider(70));
                }
                card.addView(buildPeerRow(users.get(i), false));
            }
            body.addView(card);
        }

        addFooter(body, "Chat dalam blacklist tetap menerima pesan biasa, tetapi tidak akan "
            + "menerima broadcast.");
    }

    private View buildPeerRow(RPlusStore.RPlusPeer peer, boolean isGroup) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setMinimumHeight(dp(64));
        row.setPadding(dp(16), dp(12), dp(16), dp(12));
        row.setBackground(ripple(null));

        String peerName = TextUtils.isEmpty(peer.name) ? "Tanpa nama" : peer.name;
        TLObject peerObject;
        if (isGroup) {
            peerObject = MessagesController.getInstance(currentAccount).getChat(-peer.id);
        } else {
            peerObject = MessagesController.getInstance(currentAccount).getUser(peer.id);
        }
        View peerAvatar;
        if (peerObject != null) {
            BackupImageView imageView = new BackupImageView(this);
            imageView.setRoundRadius(dp(20));
            imageView.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
            imageView.setForUserOrChat(peerObject, new AvatarDrawable());
            peerAvatar = imageView;
        } else {
            peerAvatar = buildLetterAvatar(peerName);
        }
        row.addView(peerAvatar, new LinearLayout.LayoutParams(dp(40), dp(40)));

        TextView nameView = text(peerName, 16, color(Theme.key_windowBackgroundWhiteBlackText));
        nameView.setMaxLines(1);
        nameView.setEllipsize(TextUtils.TruncateAt.END);
        LinearLayout.LayoutParams nameParams = new LinearLayout.LayoutParams(
            0,
            ViewGroup.LayoutParams.WRAP_CONTENT,
            1
        );
        nameParams.setMarginStart(dp(16));
        row.addView(nameView, nameParams);

        TextView remove = textButton("Hapus", danger(), () -> confirmRemovePeer(peer, isGroup));
        row.addView(remove, new LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.WRAP_CONTENT,
            ViewGroup.LayoutParams.WRAP_CONTENT
        ));
        row.setOnClickListener(v -> confirmRemovePeer(peer, isGroup));
        markAsButton(row, peerName + ", Hapus");
        return row;
    }

    private void confirmRemovePeer(RPlusStore.RPlusPeer peer, boolean isGroup) {
        showConfirm(
            "Hapus dari blacklist?",
            (TextUtils.isEmpty(peer.name) ? "Chat ini" : peer.name)
                + " akan kembali menerima broadcast.",
            "Hapus",
            () -> {
                if (isGroup) {
                    RPlusStore.setGroupBlacklisted(currentAccount, peer.id, peer.name, false);
                } else {
                    RPlusStore.setUserBlacklisted(currentAccount, peer.id, peer.name, false);
                }
                showScreen(SCREEN_BLACKLIST);
            }
        );
    }

    private View buildLetterAvatar(String name) {
        String initial = "?";
        if (!TextUtils.isEmpty(name)) {
            initial = new String(Character.toChars(name.codePointAt(0))).toUpperCase(Locale.ROOT);
        }
        TextView avatar = text(initial, 17, accent());
        avatar.setTypeface(AndroidUtilities.bold());
        avatar.setGravity(Gravity.CENTER);
        avatar.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        avatar.setBackground(rounded(Theme.multAlpha(accentButton(), .16f), 20));
        return avatar;
    }

    // ---------------------------------------------------------------------------------------
    // History
    // ---------------------------------------------------------------------------------------

    private void buildHistory() {
        setActionBar("Riwayat", "Broadcast tersimpan di perangkat");
        LinearLayout body = createBody();

        ArrayList<RPlusStore.RPlusSchedule> schedules = RPlusStore.getSchedules(currentAccount);
        if (!schedules.isEmpty()) {
            addHeader(body, "Jadwal");
            for (RPlusStore.RPlusSchedule schedule : schedules) {
                body.addView(buildScheduleCard(schedule), fullWidth(top(6)));
            }
        }

        ArrayList<RPlusStore.RPlusHistory> history = RPlusStore.getHistory(currentAccount);
        addHeader(body, "Riwayat broadcast");
        if (history.isEmpty()) {
            body.addView(emptyState(
                R.drawable.msg_stats,
                "Belum ada riwayat",
                "Broadcast yang selesai atau dibatalkan akan muncul di sini."
            ));
            return;
        }
        SimpleDateFormat format = new SimpleDateFormat("dd MMM yyyy · HH:mm", new Locale("id", "ID"));
        for (RPlusStore.RPlusHistory item : history) {
            body.addView(buildHistoryCard(item, format), fullWidth(top(6)));
        }
        addFooter(body, "Riwayat hanya tersimpan di perangkat ini dan tidak diunggah ke server.");
    }

    private View buildScheduleCard(RPlusStore.RPlusSchedule schedule) {
        LinearLayout card = newCard();
        card.setOrientation(LinearLayout.HORIZONTAL);
        card.setGravity(Gravity.CENTER_VERTICAL);
        card.setPadding(dp(16), dp(12), dp(12), dp(12));

        LinearLayout info = new LinearLayout(this);
        info.setOrientation(LinearLayout.VERTICAL);

        TextView title = text(
            schedule.mode == RPlusStore.MODE_GCAST ? "Broadcast grup & channel" : "Broadcast pengguna",
            16,
            color(Theme.key_windowBackgroundWhiteBlackText)
        );
        title.setTypeface(AndroidUtilities.bold());
        info.addView(title);

        SimpleDateFormat format = new SimpleDateFormat("dd MMM yyyy · HH:mm", new Locale("id", "ID"));
        TextView date = text(
            "Dijadwalkan " + format.format(new Date(schedule.scheduledAt)),
            12,
            color(Theme.key_windowBackgroundWhiteGrayText2)
        );
        date.setPadding(0, dp(2), 0, 0);
        info.addView(date);

        card.addView(info, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));

        card.addView(
            textButton("Batalkan", danger(), () -> showConfirm(
                "Batalkan jadwal?",
                "Broadcast terjadwal ini tidak akan dikirim.",
                "Batalkan",
                () -> {
                    RPlusScheduleManager.cancel(this, currentAccount, schedule.id);
                    showScreen(SCREEN_HISTORY);
                }
            )),
            new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT)
        );
        return card;
    }

    private View buildHistoryCard(RPlusStore.RPlusHistory item, SimpleDateFormat format) {
        LinearLayout card = newCard();
        card.setPadding(dp(16), dp(12), dp(16), dp(12));

        LinearLayout topRow = new LinearLayout(this);
        topRow.setOrientation(LinearLayout.HORIZONTAL);
        topRow.setGravity(Gravity.CENTER_VERTICAL);

        TextView title = text(
            item.mode == RPlusStore.MODE_GCAST ? "Broadcast grup & channel" : "Broadcast pengguna",
            16,
            color(Theme.key_windowBackgroundWhiteBlackText)
        );
        title.setTypeface(AndroidUtilities.bold());
        topRow.addView(title, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));

        topRow.addView(chip(
            item.cancelled ? "Dibatalkan" : "Selesai",
            item.cancelled ? danger() : accent()
        ));
        card.addView(topRow);

        TextView date = text(
            format.format(new Date(item.startedAt)),
            12,
            color(Theme.key_windowBackgroundWhiteGrayText2)
        );
        date.setPadding(0, dp(2), 0, 0);
        card.addView(date);

        LinearLayout stats = new LinearLayout(this);
        stats.setOrientation(LinearLayout.HORIZONTAL);
        stats.setPadding(0, dp(12), 0, 0);
        addStat(stats, "Terkirim", item.sent, accent());
        addStat(stats, "Gagal", item.failed, item.failed > 0 ? danger() : color(Theme.key_windowBackgroundWhiteGrayText2));
        addStat(stats, "Dilewati", item.skipped, color(Theme.key_windowBackgroundWhiteGrayText2));
        card.addView(stats);

        if (item.failureReasons != null && !item.failureReasons.isEmpty()) {
            Map.Entry<String, Integer> reason = item.failureReasons.entrySet().iterator().next();
            TextView failure = text(
                "Penyebab gagal: " + reason.getKey() + " (" + reason.getValue() + ")",
                12,
                color(Theme.key_windowBackgroundWhiteGrayText2)
            );
            failure.setPadding(0, dp(8), 0, 0);
            card.addView(failure);
        }
        return card;
    }

    private void addStat(LinearLayout parent, String label, int value, int statColor) {
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        TextView valueView = text(String.valueOf(value), 17, statColor);
        valueView.setTypeface(AndroidUtilities.bold());
        box.addView(valueView);
        box.addView(text(label, 12, color(Theme.key_windowBackgroundWhiteGrayText2)));
        parent.addView(box, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));
    }

    // ---------------------------------------------------------------------------------------
    // Alerts
    // ---------------------------------------------------------------------------------------

    private void buildAlerts() {
        setActionBar("Pesan", "Mention dan balasan");
        LinearLayout body = createBody();

        ArrayList<RPlusStore.RPlusAlert> alerts = RPlusStore.getAlerts(currentAccount);
        if (alerts.isEmpty()) {
            body.addView(emptyState(
                R.drawable.msg_mention,
                "Belum ada mention",
                "Saat seseorang menyebut atau membalas Anda, pesannya akan muncul di sini."
            ));
            return;
        }

        LinearLayout clearCard = newCard();
        clearCard.addView(buildRow(
            R.drawable.msg_delete,
            "Bersihkan semua",
            null,
            null,
            false,
            this::confirmClearAlerts
        ));
        body.addView(clearCard, fullWidth(top(12)));

        SimpleDateFormat format = new SimpleDateFormat("dd MMM · HH:mm", new Locale("id", "ID"));
        for (RPlusStore.RPlusAlert alert : alerts) {
            LinearLayout card = newCard();
            card.setPadding(dp(16), dp(12), dp(16), dp(12));

            TextView title = text(
                TextUtils.isEmpty(alert.chatName) ? "Pesan baru" : alert.chatName,
                16,
                color(Theme.key_windowBackgroundWhiteBlackText)
            );
            title.setTypeface(AndroidUtilities.bold());
            card.addView(title);

            String meta = (alert.mention ? "Mention" : "Balasan")
                + (TextUtils.isEmpty(alert.senderName) ? "" : " · " + alert.senderName)
                + " · " + format.format(new Date(alert.date));
            TextView metaView = text(meta, 12, color(Theme.key_windowBackgroundWhiteGrayText2));
            metaView.setPadding(0, dp(2), 0, 0);
            card.addView(metaView);

            TextView content = text(
                TextUtils.isEmpty(alert.text) ? "Pesan tanpa teks" : alert.text,
                14,
                color(Theme.key_windowBackgroundWhiteBlackText)
            );
            content.setPadding(0, dp(8), 0, 0);
            content.setMaxLines(5);
            content.setEllipsize(TextUtils.TruncateAt.END);
            card.addView(content);

            body.addView(card, fullWidth(top(8)));
        }
    }

    private void confirmClearAlerts() {
        showConfirm(
            "Bersihkan semua pesan?",
            "Daftar mention dan balasan akan dihapus dari perangkat ini.",
            "Bersihkan",
            () -> {
                RPlusStore.clearAlerts(currentAccount);
                showScreen(SCREEN_ALERTS);
            }
        );
    }

    // ---------------------------------------------------------------------------------------
    // Shared UI building blocks
    // ---------------------------------------------------------------------------------------

    private void setActionBar(CharSequence title, CharSequence subtitle) {
        if (cardTitleView != null) {
            cardTitleView.setText(title);
        }
        if (cardSubtitleView != null) {
            if (TextUtils.isEmpty(subtitle)) {
                cardSubtitleView.setVisibility(View.GONE);
            } else {
                cardSubtitleView.setText(subtitle);
                cardSubtitleView.setVisibility(View.VISIBLE);
            }
        }
    }

    private LinearLayout createBody() {
        ScrollView scroll = new ScrollView(this);
        scroll.setFillViewport(true);
        scroll.setClipToPadding(false);
        scroll.setVerticalScrollBarEnabled(false);
        scroll.setOverScrollMode(View.OVER_SCROLL_IF_CONTENT_SCROLLS);
        contentScroll = scroll;
        contentContainer.addView(scroll, new FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.MATCH_PARENT
        ));

        LinearLayout body = new LinearLayout(this);
        body.setOrientation(LinearLayout.VERTICAL);
        body.setPadding(dp(16), 0, dp(16), dp(24));
        scroll.addView(body, new ScrollView.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.WRAP_CONTENT
        ));
        return body;
    }

    private void addHeader(LinearLayout body, String title) {
        TextView header = text(title, 14, color(Theme.key_windowBackgroundWhiteBlueHeader));
        header.setTypeface(AndroidUtilities.bold());
        header.setPadding(dp(4), dp(24), dp(4), dp(8));
        body.addView(header, new LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.WRAP_CONTENT
        ));
    }

    private void addFooter(LinearLayout body, CharSequence value) {
        TextView footer = text(value, 12, color(Theme.key_windowBackgroundWhiteGrayText2));
        footer.setLineSpacing(dp(2), 1f);
        footer.setPadding(dp(8), dp(16), dp(8), dp(8));
        body.addView(footer, new LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.WRAP_CONTENT
        ));
    }

    private LinearLayout newCard() {
        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setBackground(rounded(color(Theme.key_windowBackgroundWhite), 12));
        card.setClipToOutline(true);
        return card;
    }

    private View buildRow(int iconRes, CharSequence title, CharSequence subtitle,
                          CharSequence value, boolean chevron, Runnable action) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setMinimumHeight(dp(64));
        row.setPadding(dp(16), dp(12), dp(16), dp(12));
        row.setBackground(ripple(null));

        if (iconRes != 0) {
            ImageView icon = new ImageView(this);
            icon.setScaleType(ImageView.ScaleType.CENTER_INSIDE);
            icon.setImageResource(iconRes);
            icon.setColorFilter(color(Theme.key_windowBackgroundWhiteGrayIcon));
            icon.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
            LinearLayout.LayoutParams iconParams = new LinearLayout.LayoutParams(dp(24), dp(24));
            iconParams.setMarginEnd(dp(16));
            row.addView(icon, iconParams);
        }

        LinearLayout texts = new LinearLayout(this);
        texts.setOrientation(LinearLayout.VERTICAL);

        TextView titleView = text(title, 16, color(Theme.key_windowBackgroundWhiteBlackText));
        titleView.setMaxLines(1);
        titleView.setEllipsize(TextUtils.TruncateAt.END);
        texts.addView(titleView);

        if (!TextUtils.isEmpty(subtitle)) {
            TextView subtitleView = text(subtitle, 14, color(Theme.key_windowBackgroundWhiteGrayText2));
            subtitleView.setPadding(0, dp(2), 0, 0);
            subtitleView.setMaxLines(2);
            subtitleView.setEllipsize(TextUtils.TruncateAt.END);
            texts.addView(subtitleView);
        }
        row.addView(texts, new LinearLayout.LayoutParams(
            0,
            ViewGroup.LayoutParams.WRAP_CONTENT,
            1
        ));

        if (!TextUtils.isEmpty(value)) {
            TextView valueView = text(value, 14, color(Theme.key_windowBackgroundWhiteGrayText2));
            valueView.setPadding(dp(8), 0, chevron ? dp(4) : dp(2), 0);
            row.addView(valueView);
        }

        if (chevron) {
            ImageView arrow = new ImageView(this);
            arrow.setImageResource(R.drawable.ic_ab_back);
            if (!LocaleController.isRTL) {
                arrow.setRotation(180);
            }
            arrow.setColorFilter(color(Theme.key_windowBackgroundWhiteGrayText2));
            arrow.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
            row.addView(arrow, new LinearLayout.LayoutParams(dp(16), dp(16)));
        }

        if (action != null) {
            row.setOnClickListener(v -> action.run());
            markAsButton(row, joinLabels(title, subtitle, value));
        }
        return row;
    }

    private View buildNotice(int iconRes, CharSequence title, CharSequence message, int titleColor) {
        LinearLayout card = newCard();
        card.setPadding(dp(16), dp(12), dp(16), dp(12));

        LinearLayout topRow = new LinearLayout(this);
        topRow.setOrientation(LinearLayout.HORIZONTAL);
        topRow.setGravity(Gravity.CENTER_VERTICAL);

        ImageView icon = new ImageView(this);
        icon.setImageResource(iconRes);
        icon.setColorFilter(titleColor);
        icon.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        LinearLayout.LayoutParams iconParams = new LinearLayout.LayoutParams(dp(20), dp(20));
        iconParams.setMarginEnd(dp(8));
        topRow.addView(icon, iconParams);

        TextView titleView = text(title, 14, titleColor);
        titleView.setTypeface(AndroidUtilities.bold());
        topRow.addView(titleView, new LinearLayout.LayoutParams(
            0,
            ViewGroup.LayoutParams.WRAP_CONTENT,
            1
        ));
        card.addView(topRow);

        TextView messageView = text(message, 14, color(Theme.key_windowBackgroundWhiteGrayText2));
        messageView.setPadding(0, dp(8), 0, 0);
        messageView.setLineSpacing(dp(2), 1f);
        card.addView(messageView);
        return card;
    }

    private View emptyState(int iconRes, CharSequence title, CharSequence subtitle) {
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setGravity(Gravity.CENTER_HORIZONTAL);
        box.setPadding(dp(24), dp(48), dp(24), dp(24));
        box.setLayoutParams(new LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.WRAP_CONTENT
        ));

        ImageView icon = new ImageView(this);
        icon.setImageResource(iconRes);
        icon.setColorFilter(color(Theme.key_windowBackgroundWhiteGrayText2));
        icon.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        box.addView(icon, new LinearLayout.LayoutParams(dp(52), dp(52)));

        TextView titleView = text(title, 16, color(Theme.key_windowBackgroundWhiteBlackText));
        titleView.setTypeface(AndroidUtilities.bold());
        titleView.setGravity(Gravity.CENTER);
        titleView.setPadding(0, dp(16), 0, 0);
        box.addView(titleView, new LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.WRAP_CONTENT
        ));

        TextView subtitleView = text(subtitle, 14, color(Theme.key_windowBackgroundWhiteGrayText2));
        subtitleView.setGravity(Gravity.CENTER);
        subtitleView.setLineSpacing(dp(2), 1f);
        subtitleView.setPadding(0, dp(6), 0, 0);
        box.addView(subtitleView, new LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.WRAP_CONTENT
        ));

        return box;
    }

    private TextView chip(CharSequence value, int chipColor) {
        TextView chip = text(value, 12, chipColor);
        chip.setTypeface(AndroidUtilities.bold());
        chip.setGravity(Gravity.CENTER);
        chip.setPadding(dp(8), dp(4), dp(8), dp(4));
        chip.setBackground(rounded(Theme.multAlpha(chipColor, .14f), 8));
        return chip;
    }

    private TextView primaryButton(CharSequence label, Runnable action) {
        int buttonColor = accentButton();
        // Pick the label by measured contrast, not perceived brightness:
        // brightness says "dark text" long before dark text actually clears
        // 4.5:1 on a mid-tone purple (0xff111827 on 0xff8a5cf5 was 4.16:1).
        int onDark = Color.WHITE;
        int onLight = 0xff111827;
        boolean darkText = contrastRatio(onLight, buttonColor) > contrastRatio(onDark, buttonColor);
        TextView button = text(label, 14, darkText ? onLight : onDark);
        button.setTypeface(AndroidUtilities.bold());
        button.setGravity(Gravity.CENTER);
        GradientDrawable background = rounded(buttonColor, 12);
        button.setBackground(new RippleDrawable(
            ColorStateList.valueOf(darkText ? 0x22000000 : 0x33ffffff),
            background,
            rounded(0xffffffff, 12)
        ));
        button.setOnClickListener(v -> action.run());
        markAsButton(button, null);
        button.setMinHeight(dp(48));
        return button;
    }

    private View tonalIconButton(int iconRes, CharSequence contentDescription, Runnable action) {
        FrameLayout box = new FrameLayout(this);
        box.setContentDescription(contentDescription);
        box.setBackground(new RippleDrawable(
            ColorStateList.valueOf(color(Theme.key_listSelector)),
            rounded(Theme.multAlpha(accentButton(), .12f), 12),
            rounded(0xffffffff, 12)
        ));
        ImageView icon = new ImageView(this);
        icon.setImageResource(iconRes);
        icon.setColorFilter(accent());
        icon.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        box.addView(icon, new FrameLayout.LayoutParams(dp(24), dp(24), Gravity.CENTER));
        box.setOnClickListener(v -> action.run());
        markAsButton(box, contentDescription);
        return box;
    }

    private TextView textButton(CharSequence label, int textColor, Runnable action) {
        TextView button = text(label, 14, textColor);
        button.setTypeface(AndroidUtilities.bold());
        button.setGravity(Gravity.CENTER);
        button.setPadding(dp(12), 0, dp(12), 0);
        // Text buttons are laid out WRAP_CONTENT by some callers; the floor
        // keeps every one of them a legal 48dp touch target.
        button.setMinHeight(dp(48));
        button.setMinimumHeight(dp(48));
        button.setBackground(ripple(null));
        button.setOnClickListener(v -> action.run());
        markAsButton(button, null);
        return button;
    }

    /**
     * Rows and cards here are plain {@link LinearLayout}/{@link FrameLayout} instances, so
     * TalkBack announces them as static text even though a tap runs an action. Promoting the
     * node to {@code android.widget.Button} makes the role discoverable. When the container has
     * no text of its own, {@code label} becomes its single merged announcement and the child
     * views stop being separate focus stops, so nothing is read twice.
     */
    private void markAsButton(View view, CharSequence label) {
        if (!TextUtils.isEmpty(label)) {
            view.setContentDescription(label);
        }
        view.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_YES);
        if (view instanceof ViewGroup) {
            hideDescendantsFromAccessibility((ViewGroup) view);
        }
        view.setAccessibilityDelegate(new View.AccessibilityDelegate() {
            @Override
            public void onInitializeAccessibilityNodeInfo(View host, AccessibilityNodeInfo info) {
                super.onInitializeAccessibilityNodeInfo(host, info);
                info.setClassName("android.widget.Button");
                info.setClickable(true);
            }
        });
    }

    private void hideDescendantsFromAccessibility(ViewGroup group) {
        for (int i = 0, n = group.getChildCount(); i < n; i++) {
            View child = group.getChildAt(i);
            child.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
            if (child instanceof ViewGroup) {
                hideDescendantsFromAccessibility((ViewGroup) child);
            }
        }
    }

    private CharSequence joinLabels(CharSequence... parts) {
        StringBuilder out = new StringBuilder();
        for (CharSequence part : parts) {
            if (TextUtils.isEmpty(part)) {
                continue;
            }
            if (out.length() > 0) {
                out.append(", ");
            }
            out.append(part);
        }
        return out;
    }

    private void showConfirm(CharSequence title, CharSequence message,
                             CharSequence positive, Runnable action) {
        AlertDialog.Builder builder = new AlertDialog.Builder(this);
        builder.setTitle(title);
        builder.setMessage(message);
        builder.setNegativeButton(LocaleController.getString(R.string.Cancel), null);
        builder.setPositiveButton(positive, (dialog, which) -> action.run());
        builder.show();
    }

    private void showLimitDialog() {
        AlertDialog.Builder builder = new AlertDialog.Builder(this);
        builder.setTitle("Broadcast dikunci sementara");
        String limitReason = RPlusStore.getLimitReason(currentAccount);
        builder.setMessage("Akun ini terindikasi terkena pembatasan Telegram. "
            + (TextUtils.isEmpty(limitReason)
                ? "Akun dibatasi sementara oleh Telegram."
                : limitReason)
            + "\n\nJangan mencoba mengirim paksa.");
        builder.setPositiveButton("Buka @SpamBot", (dialog, which) -> {
            Intent intent = new Intent(Intent.ACTION_VIEW, Uri.parse("https://t.me/spambot"));
            startActivity(intent);
        });
        if (BuildVars.DEBUG_VERSION) {
            builder.setNeutralButton("Reset uji", (dialog, which) -> {
                RPlusStore.clearLimitLock(currentAccount);
                notifyMessage("Status limit lokal direset", false);
                showScreen(SCREEN_HOME);
            });
        }
        builder.setNegativeButton(LocaleController.getString(R.string.Close), null);
        builder.show();
    }

    private void updateComposerCountdown() {
        if (limitCountdownView == null) {
            return;
        }
        long remaining = RPlusStore.getLimitLockUntil(currentAccount) - System.currentTimeMillis();
        if (remaining > 0) {
            limitCountdownView.setText("Coba lagi dalam " + formatRemaining(remaining));
            limitCountdownView.setVisibility(View.VISIBLE);
        } else if (RPlusStore.isLimitLocked(currentAccount)) {
            limitCountdownView.setText("Menyegarkan status…");
        } else {
            limitCountdownView.setText("Batas waktu habis. Tekan Mulai broadcast untuk mencoba lagi.");
            limitCountdownView.setVisibility(View.VISIBLE);
        }
    }

    private void maybeNotifyPause() {
        String reason = broadcastManager.getPauseReason();
        boolean paused = broadcastManager.isPaused();
        boolean limit = RPlusStore.isLimitLocked(currentAccount) || broadcastManager.isLimitPaused();
        boolean network = reason != null && reason.startsWith("Koneksi terputus");
        if (paused && (limit || network)) {
            String key = (limit ? "limit:" : "net:") + reason;
            if (!key.equals(lastPauseNotice)) {
                lastPauseNotice = key;
                if (limit) {
                    long remaining = RPlusStore.getLimitLockUntil(currentAccount) - System.currentTimeMillis();
                    notifyMessage(
                        "R+ Gram membatasi pengiriman · coba lagi dalam " + formatRemaining(remaining),
                        true
                    );
                } else {
                    notifyMessage("Koneksi terputus · broadcast dijeda", true);
                }
            }
        } else if (!paused) {
            lastPauseNotice = null;
        }
    }

    private String formatDuration(long millis) {
        return String.format(new Locale("id", "ID"), "%.1f dtk", millis / 1000f);
    }

    private String formatRemaining(long millis) {
        long total = Math.max(0, millis / 1000);
        long hours = total / 3600;
        long minutes = (total % 3600) / 60;
        long seconds = total % 60;
        if (hours > 0) {
            return String.format(Locale.US, "%d:%02d:%02d", hours, minutes, seconds);
        }
        return String.format(Locale.US, "%d:%02d", minutes, seconds);
    }

    private void hideKeyboard() {
        View focus = getCurrentFocus();
        if (focus != null) {
            InputMethodManager imm = (InputMethodManager) getSystemService(INPUT_METHOD_SERVICE);
            if (imm != null) {
                imm.hideSoftInputFromWindow(focus.getWindowToken(), 0);
            }
            focus.clearFocus();
        }
    }

    private TextView text(CharSequence value, float size, int textColor) {
        TextView view = new TextView(this);
        view.setText(value);
        view.setTextSize(size);
        view.setTextColor(textColor);
        view.setIncludeFontPadding(false);
        return view;
    }

    private View divider(int startInsetDp) {
        View divider = new View(this);
        divider.setBackgroundColor(color(Theme.key_divider));
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            Math.max(1, dp(0.5f))
        );
        params.setMarginStart(dp(startInsetDp));
        divider.setLayoutParams(params);
        return divider;
    }

    private LinearLayout.LayoutParams fullWidth(LinearLayout.LayoutParams params) {
        params.width = ViewGroup.LayoutParams.MATCH_PARENT;
        return params;
    }

    private LinearLayout.LayoutParams top(int valueDp) {
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.WRAP_CONTENT
        );
        params.topMargin = dp(valueDp);
        return params;
    }

    private GradientDrawable rounded(int backgroundColor, int radiusDp) {
        GradientDrawable drawable = new GradientDrawable();
        drawable.setColor(backgroundColor);
        drawable.setCornerRadius(dp(radiusDp));
        return drawable;
    }

    private Drawable ripple(Drawable content) {
        return new RippleDrawable(
            ColorStateList.valueOf(color(Theme.key_listSelector)),
            content,
            null
        );
    }

    private int accent() {
        return color(Theme.key_windowBackgroundWhiteBlueText);
    }

    private int accentButton() {
        return color(Theme.key_featuredStickers_addButton);
    }

    private int danger() {
        return color(Theme.key_text_RedRegular);
    }

    private int color(int key) {
        int mode = RPlusStore.getPanelTheme(currentAccount);
        if (mode == RPlusStore.THEME_SYSTEM) {
            // "Sistem" follows the app theme. A .attheme only stores the keys it
            // overrides, so a missing key silently reverts to ThemeColors'
            // default — and several of those defaults were measured failing on
            // the shipped palettes:
            //   day/arctic, no GrayText3  -> #999999 = 2.85:1 on white
            //   day/arctic, no HintText   -> #a8a8a8 = 2.38:1 on white
            //   night,      BlueText      -> #8b64ef = 4.37:1 on #181819
            //   darkblue,   BlueText      -> #8b64ef = 3.99:1 on #231d33
            // Rather than hardcode replacements, lift whatever came back just
            // far enough to clear the bar, so palettes that already pass keep
            // their exact brand hue.
            int cardColor = Theme.getColor(Theme.key_windowBackgroundWhite);
            int buttonColor = Theme.getColor(Theme.key_featuredStickers_addButton);
            if (key == Theme.key_windowBackgroundWhiteBlueText) {
                // Accent text: on the card, on its own 14% chip fill, and as
                // icons on the 16% / 12% accent trays.
                return ensureContrast(Theme.getColor(key), cardColor, buttonColor,
                    MIN_TEXT_CONTRAST, true);
            }
            if (key == Theme.key_windowBackgroundWhiteBlueHeader
                || key == Theme.key_windowBackgroundWhiteGrayText3
                || key == Theme.key_windowBackgroundWhiteHintText) {
                return ensureContrast(Theme.getColor(key), cardColor, buttonColor,
                    MIN_TEXT_CONTRAST, false);
            }
            if (key == Theme.key_windowBackgroundWhiteGrayIcon) {
                // Row icons are graphics, so the 3:1 bar applies.
                return ensureContrast(Theme.getColor(key), cardColor, buttonColor,
                    MIN_GRAPHICS_CONTRAST, false);
            }
            if (key == Theme.key_featuredStickers_addButton && !Theme.hasThemeKey(key)) {
                // Palettes that never override this fall back to Telegram blue
                // #229af0, which would make the R+ primary button blue.
                return Theme.isCurrentThemeDark() ? 0xff8256e6 : 0xff6f2fd0;
            }
            return Theme.getColor(key);
        }
        boolean dark = mode == RPlusStore.THEME_DARK;
        if (key == Theme.key_windowBackgroundWhite) {
            return dark ? 0xff201832 : 0xffffffff;
        }
        if (key == Theme.key_windowBackgroundGray) {
            return dark ? 0xff150f22 : 0xfff4f0fa;
        }
        if (key == Theme.key_windowBackgroundWhiteBlackText) {
            return dark ? 0xfff2ecff : 0xff1d1230;
        }
        if (key == Theme.key_windowBackgroundWhiteGrayText2) {
            return dark ? 0xffb9a8d6 : 0xff6b5a86;
        }
        if (key == Theme.key_windowBackgroundWhiteGrayText3
            || key == Theme.key_windowBackgroundWhiteHintText) {
            // Light: 0xff9a8cb5 on white measured 3.09:1 — below AA even for
            // large text, and this key paints the composer placeholder, the
            // preview placeholder and the drag handle. 0xff756491 is 5.27:1.
            return dark ? 0xff8d7da6 : 0xff756491;
        }
        if (key == Theme.key_windowBackgroundWhiteBlueHeader) {
            return dark ? 0xffc9a7ff : 0xff6f2fd0;
        }
        if (key == Theme.key_windowBackgroundWhiteBlueText) {
            // Brand accent. Light 0xff7a4fe0 measured 4.30:1 as chip text on
            // its own 14% tint; the brand purple is 5.18:1 on the same tint
            // and 6.42:1 on white.
            return dark ? 0xffb195ff : 0xff6a3ed6;
        }
        if (key == Theme.key_featuredStickers_addButton) {
            // Dark 0xff8a5cf5 measured 4.26:1 for the white primary-button
            // label; 0xff8256e6 is 4.75:1 for that label and still 3.57:1
            // against the card for the progress bar (graphics need 3:1).
            return dark ? 0xff8256e6 : 0xff6f2fd0;
        }
        if (key == Theme.key_text_RedRegular) {
            // Light 0xffd92d43 measured 3.87:1 as chip text on its 14% tint;
            // 0xffb81f33 is 5.07:1 there and 6.40:1 on white.
            return dark ? 0xffff7b8a : 0xffb81f33;
        }
        if (key == Theme.key_divider) {
            return dark ? 0x33243d52 : 0x22000000;
        }
        if (key == Theme.key_listSelector) {
            return dark ? 0x33ffffff : 0x22000000;
        }
        if (key == Theme.key_windowBackgroundWhiteGrayIcon) {
            return dark ? 0xffb9a8d6 : 0xff6b5a86;
        }
        return Theme.getColor(key);
    }

    /**
     * Returns {@code foreground} unchanged when it already clears
     * {@code minRatio} against every surface this screen paints it on,
     * otherwise the smallest blend toward white/black that does. Used only for
     * the theme-inherited path so the user's .attheme accents cannot silently
     * ship unreadable text.
     *
     * <p>Surfaces checked: the card itself, the accent's own 14 % chip fill,
     * and the 16 % / 12 % accent trays behind letter avatars and tonal icons.
     * Chips tint with the accent itself, so their colour depends on the
     * candidate; that is why the check runs inside the bisection.</p>
     */
    private static int ensureContrast(int foreground, int cardColor, int buttonColor,
                                      double minRatio, boolean tintedSurfaces) {
        if (contrastOk(foreground, cardColor, buttonColor, minRatio, tintedSurfaces)) {
            return foreground;
        }
        int target = luminance(cardColor) < 0.5 ? 0xffffffff : 0xff000000;
        double low = 0, high = 1;
        for (int i = 0; i < 24; i++) {
            double mid = (low + high) / 2;
            if (contrastOk(blend(foreground, target, mid), cardColor, buttonColor,
                    minRatio, tintedSurfaces)) {
                high = mid;
            } else {
                low = mid;
            }
        }
        return blend(foreground, target, high);
    }

    private static boolean contrastOk(int color, int cardColor, int buttonColor,
                                      double minRatio, boolean tintedSurfaces) {
        if (contrastRatio(color, cardColor) < minRatio) {
            return false;
        }
        if (!tintedSurfaces) {
            return true;
        }
        return contrastRatio(color, composite(color, cardColor, .14f)) >= minRatio
            && contrastRatio(color, composite(buttonColor, cardColor, .16f)) >= minRatio
            && contrastRatio(color, composite(buttonColor, cardColor, .12f)) >= minRatio;
    }

    /** Flattens a translucent overlay onto an opaque background. */
    private static int composite(int overlay, int background, float alpha) {
        int r = Math.round(Color.red(overlay) * alpha + Color.red(background) * (1 - alpha));
        int g = Math.round(Color.green(overlay) * alpha + Color.green(background) * (1 - alpha));
        int b = Math.round(Color.blue(overlay) * alpha + Color.blue(background) * (1 - alpha));
        return Color.argb(255, r, g, b);
    }

    private static int blend(int from, int to, double amount) {
        int r = (int) Math.round(Color.red(from) + (Color.red(to) - Color.red(from)) * amount);
        int g = (int) Math.round(Color.green(from) + (Color.green(to) - Color.green(from)) * amount);
        int b = (int) Math.round(Color.blue(from) + (Color.blue(to) - Color.blue(from)) * amount);
        return Color.argb(255, r, g, b);
    }

    private static double contrastRatio(int first, int second) {
        double a = luminance(first);
        double b = luminance(second);
        return (Math.max(a, b) + 0.05) / (Math.min(a, b) + 0.05);
    }

    private static double luminance(int color) {
        return 0.2126 * channelLuminance(Color.red(color))
            + 0.7152 * channelLuminance(Color.green(color))
            + 0.0722 * channelLuminance(Color.blue(color));
    }

    private static double channelLuminance(int value) {
        double c = value / 255.0;
        return c <= 0.03928 ? c / 12.92 : Math.pow((c + 0.055) / 1.055, 2.4);
    }

    private String panelThemeLabel() {
        switch (RPlusStore.getPanelTheme(currentAccount)) {
            case RPlusStore.THEME_LIGHT:
                return "Terang";
            case RPlusStore.THEME_DARK:
                return "Gelap";
            case RPlusStore.THEME_SYSTEM:
            default:
                return "Sistem";
        }
    }

    private void cyclePanelTheme() {
        int next = (RPlusStore.getPanelTheme(currentAccount) + 1) % 3;
        RPlusStore.setPanelTheme(currentAccount, next);
        applyPanelTheme();
        showScreen(currentScreen, false);
    }

    private void applyPanelTheme() {
        if (card != null) {
            GradientDrawable bg = new GradientDrawable();
            bg.setColor(color(Theme.key_windowBackgroundWhite));
            // Concentric with the inner cards: the body is inset by 16dp and
            // newCard() draws 12dp corners, so the sheet needs 12 + 16 = 28dp.
            // At 18dp the step read as 2dp — visibly not the same system.
            bg.setCornerRadius(dp(SHEET_CORNER_RADIUS));
            int border = sheetBorderColor();
            if (border != 0) {
                bg.setStroke(dp(1), border);
            }
            card.setBackground(bg);
        }
    }

    /**
     * The dark sheet (#201832) sits only 1.15:1 from the scrimmed chat list, so
     * its edge vanished and the panel read as a black fullscreen overlay. One
     * dp of #8256E6 measures 3.57:1 against the sheet and 4.42:1 against the
     * dimmed backdrop, which is enough to draw the silhouette. Light mode
     * needs nothing: the 45 % scrim already leaves white at 3.36:1.
     */
    private int sheetBorderColor() {
        return luminance(color(Theme.key_windowBackgroundWhite)) < 0.5 ? 0xff8256e6 : 0;
    }

    private int dp(float value) {
        return AndroidUtilities.dp(value);
    }

    private void notifyMessage(CharSequence text, boolean error) {
        if (rootView != null && rootView.isAttachedToWindow()) {
            try {
                BulletinFactory factory = BulletinFactory.of(rootView, null);
                Bulletin bulletin = error
                    ? factory.createErrorBulletin(text)
                    : factory.createSuccessBulletin(text);
                bulletin.show();
                return;
            } catch (Throwable e) {
                FileLog.e(e);
            }
        }
        Toast.makeText(this, text, Toast.LENGTH_SHORT).show();
    }
}
