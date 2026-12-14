package org.telegram.ui;

import android.content.Context;
import android.graphics.Color;
import android.graphics.drawable.GradientDrawable;
import android.text.TextUtils;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import org.telegram.PhoneFormat.PhoneFormat;
import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.MessagesController;
import org.telegram.messenger.R;
import org.telegram.messenger.UserConfig;
import org.telegram.messenger.UserObject;
import org.telegram.tgnet.TLRPC;
import org.telegram.ui.Components.AvatarDrawable;
import org.telegram.ui.Components.BackupImageView;

/** Purple R+ Gram header shown at the top of the main menu: avatar, name, phone and brand. */
public final class RPlusMenuHeader {

    /** Brand gradient, fixed in light and dark so the header always reads as R+. */
    private static final int BRAND_START = 0xff6b0fc9;
    private static final int BRAND_END = 0xff2b0364;

    private RPlusMenuHeader() {
    }

    public static View create(Context context, int account) {
        FrameLayout root = new FrameLayout(context);
        root.setPadding(AndroidUtilities.dp(8), AndroidUtilities.dp(4), AndroidUtilities.dp(8), AndroidUtilities.dp(4));

        LinearLayout card = new LinearLayout(context);
        card.setOrientation(LinearLayout.HORIZONTAL);
        card.setGravity(Gravity.CENTER_VERTICAL);
        GradientDrawable background = new GradientDrawable(
            GradientDrawable.Orientation.TL_BR,
            new int[]{BRAND_START, BRAND_END}
        );
        background.setCornerRadius(AndroidUtilities.dp(16));
        card.setBackground(background);
        card.setPadding(AndroidUtilities.dp(14), AndroidUtilities.dp(14), AndroidUtilities.dp(14), AndroidUtilities.dp(14));
        root.addView(card, new FrameLayout.LayoutParams(
            FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.WRAP_CONTENT));

        TLRPC.User self = UserConfig.isValidAccount(account)
            ? MessagesController.getInstance(account).getUser(UserConfig.getInstance(account).getClientUserId())
            : null;
        if (self == null && UserConfig.isValidAccount(account)) {
            self = UserConfig.getInstance(account).getCurrentUser();
        }

        BackupImageView avatar = new BackupImageView(context);
        avatar.setRoundRadius(AndroidUtilities.dp(22));
        avatar.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        if (self != null) {
            avatar.setForUserOrChat(self, new AvatarDrawable(self));
        } else {
            avatar.setImageDrawable(new AvatarDrawable());
        }
        card.addView(avatar, new LinearLayout.LayoutParams(AndroidUtilities.dp(44), AndroidUtilities.dp(44)));

        LinearLayout texts = new LinearLayout(context);
        texts.setOrientation(LinearLayout.VERTICAL);
        texts.setPadding(AndroidUtilities.dp(12), 0, AndroidUtilities.dp(8), 0);

        String name = self != null ? UserObject.getUserName(self) : null;
        TextView nameView = new TextView(context);
        nameView.setText(TextUtils.isEmpty(name) ? "Akun R+ Gram" : name);
        nameView.setTextColor(Color.WHITE);
        nameView.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 16);
        nameView.setTypeface(AndroidUtilities.bold());
        nameView.setMaxLines(1);
        nameView.setEllipsize(TextUtils.TruncateAt.END);
        texts.addView(nameView);

        String phone = self != null && !TextUtils.isEmpty(self.phone)
            ? PhoneFormat.getInstance().format("+" + self.phone)
            : (self != null && !TextUtils.isEmpty(self.username) ? "@" + self.username : "");
        if (!TextUtils.isEmpty(phone)) {
            TextView phoneView = new TextView(context);
            phoneView.setText(phone);
            phoneView.setTextColor(0xe6ffffff);
            phoneView.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 13);
            phoneView.setMaxLines(1);
            phoneView.setPadding(0, AndroidUtilities.dp(2), 0, 0);
            texts.addView(phoneView);
        }
        card.addView(texts, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1));

        LinearLayout brand = new LinearLayout(context);
        brand.setOrientation(LinearLayout.VERTICAL);
        brand.setGravity(Gravity.CENTER_HORIZONTAL);
        ImageView mark = new ImageView(context);
        mark.setImageResource(R.drawable.rplus_logo_round);
        mark.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        brand.addView(mark, new LinearLayout.LayoutParams(AndroidUtilities.dp(30), AndroidUtilities.dp(30)));
        TextView brandLabel = new TextView(context);
        brandLabel.setText("R+ Gram");
        brandLabel.setTextColor(0xe6ffffff);
        brandLabel.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 11);
        brandLabel.setTypeface(AndroidUtilities.bold());
        brandLabel.setPadding(0, AndroidUtilities.dp(2), 0, 0);
        brand.addView(brandLabel);
        card.addView(brand);

        root.setContentDescription((TextUtils.isEmpty(name) ? "Akun R+ Gram" : name) + ", " + phone + ", R+ Gram");
        return root;
    }
}
