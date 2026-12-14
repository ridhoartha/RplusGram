package org.telegram.ui;

import android.app.Activity;
import android.content.Intent;
import android.graphics.Color;
import android.graphics.drawable.GradientDrawable;
import android.os.Handler;
import android.os.Looper;
import android.view.Gravity;
import android.view.HapticFeedbackConstants;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewConfiguration;
import android.view.ViewGroup;
import android.view.accessibility.AccessibilityNodeInfo;
import android.widget.FrameLayout;
import android.widget.ImageView;

import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.FileLog;
import org.telegram.messenger.R;
import org.telegram.messenger.SharedConfig;
import org.telegram.messenger.UserConfig;
import org.telegram.messenger.rplus.RPlusBroadcastManager;
import org.telegram.messenger.rplus.RPlusStore;

/**
 * Right-edge sidebar tab on the main chat list that opens the R+ panel.
 *
 * <p>Tap or swipe left to open, drag up/down to move it (position is remembered).
 * It can be switched off from the R+ panel settings; the menu entry stays available.</p>
 */
public final class RPlusSidebar {

    private static final String TAG = "rplus_sidebar";
    /** Brand gradient; identical in light and dark so the tab always reads as R+. */
    private static final int BRAND_TOP = 0xff8a4dff;
    private static final int BRAND_BOTTOM = 0xff4a0fa8;
    private static final int DOT_RUNNING = 0xff3ddc84;
    private static final int DOT_ALERT = 0xffff5a6e;

    private static final int TAB_WIDTH_DP = 30;
    private static final int TAB_HEIGHT_DP = 112;

    private RPlusSidebar() {
    }

    public static void attach(Activity activity, ViewGroup parent) {
        if (activity == null || parent == null || parent.findViewWithTag(TAG) != null) {
            return;
        }
        final SidebarView view = new SidebarView(activity);
        view.setTag(TAG);
        FrameLayout.LayoutParams params = new FrameLayout.LayoutParams(dp(TAB_WIDTH_DP + 14), dp(TAB_HEIGHT_DP));
        params.gravity = Gravity.RIGHT | Gravity.TOP;
        parent.addView(view, params);
        view.bringToFront();
    }

    private static int dp(float value) {
        return AndroidUtilities.dp(value);
    }

    private static final class SidebarView extends FrameLayout {

        private final Activity activity;
        private final View tab;
        private final View dot;
        private final Handler handler = new Handler(Looper.getMainLooper());
        private final int touchSlop;
        private float downRawX;
        private float downRawY;
        private float startTranslationY;
        private boolean draggingVertical;
        private boolean swipedOpen;

        private final Runnable updater = new Runnable() {
            @Override
            public void run() {
                refresh();
            }
        };

        SidebarView(Activity activity) {
            super(activity);
            this.activity = activity;
            touchSlop = ViewConfiguration.get(activity).getScaledTouchSlop();
            setClipChildren(false);
            setClipToPadding(false);
            setVisibility(GONE);

            tab = new View(activity);
            GradientDrawable background = new GradientDrawable(
                GradientDrawable.Orientation.TOP_BOTTOM,
                new int[]{BRAND_TOP, BRAND_BOTTOM}
            );
            float r = dp(16);
            background.setCornerRadii(new float[]{r, r, 0, 0, 0, 0, r, r});
            background.setStroke(Math.max(1, dp(1)), 0x40ffffff);
            tab.setBackground(background);
            tab.setElevation(dp(6));
            addView(tab, new LayoutParams(dp(TAB_WIDTH_DP), ViewGroup.LayoutParams.MATCH_PARENT, Gravity.RIGHT));

            ImageView mark = new ImageView(activity);
            mark.setImageResource(R.drawable.rplus_mark);
            mark.setScaleType(ImageView.ScaleType.FIT_CENTER);
            mark.setElevation(dp(7));
            mark.setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
            LayoutParams markParams = new LayoutParams(dp(20), dp(20), Gravity.RIGHT | Gravity.TOP);
            markParams.topMargin = dp(16);
            markParams.rightMargin = dp(5);
            addView(mark, markParams);

            ImageView chevron = new ImageView(activity);
            chevron.setImageResource(R.drawable.ic_ab_back);
            chevron.setColorFilter(Color.WHITE);
            chevron.setScaleType(ImageView.ScaleType.FIT_CENTER);
            chevron.setElevation(dp(7));
            chevron.setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
            LayoutParams chevronParams = new LayoutParams(dp(16), dp(16), Gravity.RIGHT | Gravity.CENTER_VERTICAL);
            chevronParams.rightMargin = dp(7);
            addView(chevron, chevronParams);

            View grip = new View(activity);
            GradientDrawable gripBackground = new GradientDrawable();
            gripBackground.setColor(0x99ffffff);
            gripBackground.setCornerRadius(dp(2));
            grip.setBackground(gripBackground);
            grip.setElevation(dp(7));
            LayoutParams gripParams = new LayoutParams(dp(4), dp(22), Gravity.RIGHT | Gravity.BOTTOM);
            gripParams.bottomMargin = dp(14);
            gripParams.rightMargin = dp(13);
            addView(grip, gripParams);

            dot = new View(activity);
            GradientDrawable dotBackground = new GradientDrawable();
            dotBackground.setShape(GradientDrawable.OVAL);
            dotBackground.setColor(DOT_RUNNING);
            dotBackground.setStroke(dp(2), Color.WHITE);
            dot.setBackground(dotBackground);
            dot.setElevation(dp(8));
            dot.setVisibility(GONE);
            LayoutParams dotParams = new LayoutParams(dp(12), dp(12), Gravity.RIGHT | Gravity.TOP);
            dotParams.topMargin = dp(6);
            dotParams.rightMargin = dp(TAB_WIDTH_DP - 8);
            addView(dot, dotParams);

            setContentDescription("Buka panel R+ Broadcast");
            setFocusable(true);
            setOnClickListener(v -> open());
        }

        @Override
        public void onInitializeAccessibilityNodeInfo(AccessibilityNodeInfo info) {
            super.onInitializeAccessibilityNodeInfo(info);
            info.setClassName("android.widget.Button");
        }

        private void refresh() {
            handler.removeCallbacks(updater);
            int account = UserConfig.selectedAccount;
            boolean visible = RPlusStore.isSidebarEnabled()
                && UserConfig.isValidAccount(account)
                && UserConfig.getInstance(account).isClientActivated()
                && !SharedConfig.appLocked;
            setVisibility(visible ? VISIBLE : GONE);
            long delay = 2000L;
            if (visible) {
                applyPosition();
                RPlusBroadcastManager manager = RPlusBroadcastManager.getInstance(account);
                int alerts = RPlusStore.getAlerts(account).size();
                GradientDrawable dotBackground = (GradientDrawable) dot.getBackground();
                if (manager.isRunning()) {
                    delay = 1000L;
                    dotBackground.setColor(DOT_RUNNING);
                    dot.setVisibility(VISIBLE);
                    setContentDescription("R+ Broadcast berjalan, " + manager.getCompleted() + " dari " + manager.getTotal());
                } else if (alerts > 0) {
                    dotBackground.setColor(DOT_ALERT);
                    dot.setVisibility(VISIBLE);
                    setContentDescription("Buka panel R+ Broadcast, " + alerts + " pesan baru");
                } else {
                    dot.setVisibility(GONE);
                    setContentDescription("Buka panel R+ Broadcast");
                }
            }
            if (getWindowVisibility() == VISIBLE && isAttachedToWindow()) {
                handler.postDelayed(updater, delay);
            }
        }

        private void applyPosition() {
            View parent = (View) getParent();
            if (parent == null || parent.getHeight() <= 0 || draggingVertical) {
                return;
            }
            float range = Math.max(0, parent.getHeight() - getHeight());
            setTranslationY(range * RPlusStore.getSidebarPosition());
        }

        @Override
        protected void onLayout(boolean changed, int left, int top, int right, int bottom) {
            super.onLayout(changed, left, top, right, bottom);
            if (changed) {
                post(this::applyPosition);
            }
        }

        @Override
        protected void onAttachedToWindow() {
            super.onAttachedToWindow();
            handler.post(updater);
        }

        @Override
        protected void onWindowVisibilityChanged(int visibility) {
            super.onWindowVisibilityChanged(visibility);
            handler.removeCallbacks(updater);
            if (visibility == VISIBLE) {
                handler.post(updater);
            }
        }

        @Override
        protected void onDetachedFromWindow() {
            handler.removeCallbacks(updater);
            super.onDetachedFromWindow();
        }

        @Override
        public boolean onTouchEvent(MotionEvent event) {
            switch (event.getActionMasked()) {
                case MotionEvent.ACTION_DOWN:
                    downRawX = event.getRawX();
                    downRawY = event.getRawY();
                    startTranslationY = getTranslationY();
                    draggingVertical = false;
                    swipedOpen = false;
                    getParent().requestDisallowInterceptTouchEvent(true);
                    tab.animate().cancel();
                    return true;
                case MotionEvent.ACTION_MOVE: {
                    float dx = event.getRawX() - downRawX;
                    float dy = event.getRawY() - downRawY;
                    if (!draggingVertical && !swipedOpen && Math.abs(dy) > touchSlop && Math.abs(dy) > Math.abs(dx)) {
                        draggingVertical = true;
                    }
                    if (draggingVertical) {
                        View parent = (View) getParent();
                        float max = parent != null ? Math.max(0, parent.getHeight() - getHeight()) : 0;
                        setTranslationY(Math.max(max * 0.1f, Math.min(max * 0.85f, startTranslationY + dy)));
                    } else if (dx < 0) {
                        tab.setTranslationX(Math.max(dx, -dp(14)));
                        if (dx < -dp(24)) {
                            swipedOpen = true;
                        }
                    }
                    return true;
                }
                case MotionEvent.ACTION_UP:
                case MotionEvent.ACTION_CANCEL: {
                    tab.animate().translationX(0).setDuration(140).start();
                    if (draggingVertical) {
                        View parent = (View) getParent();
                        float max = parent != null ? Math.max(1, parent.getHeight() - getHeight()) : 1;
                        RPlusStore.setSidebarPosition(getTranslationY() / max);
                        draggingVertical = false;
                        return true;
                    }
                    float dx = event.getRawX() - downRawX;
                    float dy = event.getRawY() - downRawY;
                    boolean tap = Math.abs(dx) < touchSlop && Math.abs(dy) < touchSlop;
                    if (event.getActionMasked() == MotionEvent.ACTION_UP && (swipedOpen || tap)) {
                        performClick();
                    }
                    return true;
                }
            }
            return super.onTouchEvent(event);
        }

        @Override
        public boolean performClick() {
            super.performClick();
            return true;
        }

        private void open() {
            int account = UserConfig.selectedAccount;
            if (!UserConfig.isValidAccount(account) || !UserConfig.getInstance(account).isClientActivated()) {
                return;
            }
            performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY);
            try {
                activity.startActivity(new Intent(activity, RPlusBroadcastActivity.class)
                    .putExtra(RPlusBroadcastActivity.EXTRA_ACCOUNT, account)
                    .addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP));
            } catch (Throwable e) {
                FileLog.e(e);
            }
        }
    }
}
