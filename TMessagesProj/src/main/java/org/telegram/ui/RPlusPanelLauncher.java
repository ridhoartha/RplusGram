package org.telegram.ui;

import android.app.Activity;
import android.content.Intent;
import android.content.res.ColorStateList;
import android.graphics.Color;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.os.Handler;
import android.os.Looper;
import android.view.Gravity;
import android.view.HapticFeedbackConstants;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.ImageView;

import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.FileLog;
import org.telegram.messenger.R;
import org.telegram.messenger.SharedConfig;
import org.telegram.messenger.UserConfig;
import org.telegram.messenger.rplus.RPlusBroadcastManager;
import org.telegram.messenger.rplus.RPlusScheduleManager;
import org.telegram.messenger.rplus.RPlusStore;
import org.telegram.ui.Components.LayoutHelper;

/**
 * Small game-style floating action button that opens the R+ floating window.
 */
public final class RPlusPanelLauncher {

    private static final String TAG = "rplus_handle";
    private static final int BRAND_TOP = 0xff9a6bff;
    private static final int BRAND_BOTTOM = 0xff6a3ed6;
    private static final int BADGE_ALERT = 0xffd92d43;
    private static final int BADGE_RUNNING = 0xff2f8fd8;

    private RPlusPanelLauncher() {
    }

    public static void attach(Activity activity, ViewGroup parent) {
        if (activity == null || parent == null || parent.findViewWithTag(TAG) != null) {
            return;
        }
        try {
            RPlusScheduleManager.rescheduleAll(activity);
        } catch (Throwable e) {
            FileLog.e(e);
        }

        final View fab = new View(activity);
        GradientDrawable fabBackground = new GradientDrawable(
            GradientDrawable.Orientation.TOP_BOTTOM,
            new int[]{BRAND_TOP, BRAND_BOTTOM}
        );
        fabBackground.setShape(GradientDrawable.OVAL);
        GradientDrawable fabMask = new GradientDrawable();
        fabMask.setShape(GradientDrawable.OVAL);
        fabMask.setColor(Color.WHITE);
        fab.setBackground(new RippleDrawable(ColorStateList.valueOf(0x33ffffff), fabBackground, fabMask));
        fab.setElevation(dp(8));

        ImageView icon = new ImageView(activity);
        icon.setImageResource(R.drawable.msg_send);
        icon.setColorFilter(Color.WHITE);
        icon.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);

        final View dot = new View(activity);
        GradientDrawable dotBackground = new GradientDrawable();
        dotBackground.setShape(GradientDrawable.OVAL);
        dotBackground.setColor(BADGE_ALERT);
        dotBackground.setStroke(dp(1), 0xccffffff);
        dot.setBackground(dotBackground);
        dot.setVisibility(View.GONE);

        FrameLayout container = new FrameLayout(activity) {
            private final Handler handler = new Handler(Looper.getMainLooper());
            private final Runnable updater = new Runnable() {
                @Override
                public void run() {
                    int account = UserConfig.selectedAccount;
                    if (!UserConfig.isValidAccount(account)) {
                        setVisibility(View.GONE);
                        handler.postDelayed(this, 5000);
                        return;
                    }
                    boolean visible = UserConfig.getInstance(account).isClientActivated()
                        && !SharedConfig.appLocked;
                    setVisibility(visible ? View.VISIBLE : View.GONE);
                    long delay = 5000L;
                    if (visible) {
                        RPlusBroadcastManager manager = RPlusBroadcastManager.getInstance(account);
                        if (manager.isRunning()) {
                            delay = 1000L;
                            ((GradientDrawable) dot.getBackground()).setColor(BADGE_RUNNING);
                            dot.setVisibility(View.VISIBLE);
                            setContentDescription("R+ Broadcast berjalan");
                        } else {
                            int alerts = RPlusStore.getAlerts(account).size();
                            if (alerts > 0) {
                                ((GradientDrawable) dot.getBackground()).setColor(BADGE_ALERT);
                                dot.setVisibility(View.VISIBLE);
                                setContentDescription("R+ Broadcast, " + alerts + " pesan baru");
                            } else {
                                dot.setVisibility(View.GONE);
                                setContentDescription("Buka R+ Broadcast");
                            }
                        }
                    }
                    handler.postDelayed(this, delay);
                }
            };

            @Override
            protected void onAttachedToWindow() {
                super.onAttachedToWindow();
                handler.removeCallbacks(updater);
                handler.post(updater);
            }

            @Override
            protected void onWindowVisibilityChanged(int visibility) {
                super.onWindowVisibilityChanged(visibility);
                handler.removeCallbacks(updater);
                if (visibility == View.VISIBLE) {
                    handler.post(updater);
                }
            }

            @Override
            protected void onDetachedFromWindow() {
                handler.removeCallbacks(updater);
                super.onDetachedFromWindow();
            }
        };
        container.setTag(TAG);
        container.setVisibility(View.GONE);
        container.setClipChildren(false);
        container.setClipToPadding(false);
        container.setContentDescription("Buka R+ Broadcast");
        container.setClickable(true);

        container.addView(fab, LayoutHelper.createFrame(52, 52, Gravity.LEFT | Gravity.TOP));
        FrameLayout.LayoutParams iconParams = new FrameLayout.LayoutParams(
            dp(22),
            dp(22),
            Gravity.CENTER
        );
        iconParams.leftMargin = dp(1);
        iconParams.topMargin = -dp(1);
        container.addView(icon, iconParams);

        FrameLayout.LayoutParams dotParams = new FrameLayout.LayoutParams(
            dp(10),
            dp(10),
            Gravity.RIGHT | Gravity.TOP
        );
        container.addView(dot, dotParams);

        final float[] downX = new float[1];
        final boolean[] moved = new boolean[1];
        container.setOnTouchListener((v, event) -> {
            switch (event.getActionMasked()) {
                case MotionEvent.ACTION_DOWN:
                    downX[0] = event.getRawX();
                    moved[0] = false;
                    fab.animate().cancel();
                    return true;
                case MotionEvent.ACTION_MOVE: {
                    float dx = event.getRawX() - downX[0];
                    if (dx < -dp(4)) {
                        moved[0] = true;
                    }
                    if (dx < 0) {
                        fab.setTranslationX(Math.max(dx, -dp(20)));
                    }
                    return true;
                }
                case MotionEvent.ACTION_UP:
                case MotionEvent.ACTION_CANCEL: {
                    float dx = event.getRawX() - downX[0];
                    boolean open = moved[0] && dx < -dp(12);
                    fab.animate().translationX(0).setDuration(140).start();
                    if (open || (!moved[0] && event.getActionMasked() == MotionEvent.ACTION_UP)) {
                        v.performClick();
                    }
                    return true;
                }
            }
            return false;
        });
        container.setOnClickListener(v -> open(activity, v));

        parent.addView(container, LayoutHelper.createFrame(
            52,
            52,
            Gravity.RIGHT | Gravity.CENTER_VERTICAL,
            0,
            0,
            8,
            0
        ));
        container.bringToFront();
    }

    private static void open(Activity activity, View source) {
        int account = UserConfig.selectedAccount;
        if (!UserConfig.isValidAccount(account)
            || !UserConfig.getInstance(account).isClientActivated()) {
            return;
        }
        source.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY);
        source.animate().scaleX(.96f).scaleY(.96f).setDuration(70).withEndAction(() -> {
            source.animate().scaleX(1f).scaleY(1f).setDuration(110).start();
            try {
                activity.startActivity(new Intent(activity, RPlusBroadcastActivity.class)
                    .putExtra(RPlusBroadcastActivity.EXTRA_ACCOUNT, account)
                    .addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP));
            } catch (Throwable e) {
                FileLog.e(e);
            }
        }).start();
    }

    private static int dp(float value) {
        return AndroidUtilities.dp(value);
    }
}
