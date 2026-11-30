package local.enterconfirm;

import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.view.Gravity;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.TextView;

final class Ui {
    private Ui() {}

    static int dp(Context context, int value) {
        return Math.round(value * context.getResources().getDisplayMetrics().density);
    }

    static LinearLayout column(Context context) {
        LinearLayout layout = new LinearLayout(context);
        layout.setOrientation(LinearLayout.VERTICAL);
        return layout;
    }

    static TextView text(Context context, String value, int size, int color, boolean bold) {
        TextView view = new TextView(context);
        view.setText(value);
        view.setTextSize(size);
        view.setTextColor(context.getColor(color));
        if (bold) {
            view.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
        }
        return view;
    }

    static GradientDrawable rounded(Context context, int color, int radius) {
        GradientDrawable background = new GradientDrawable();
        background.setColor(context.getColor(color));
        background.setCornerRadius(dp(context, radius));
        return background;
    }

    static Button button(Context context, int label) {
        Button button = new Button(context);
        button.setText(label);
        button.setAllCaps(false);
        button.setGravity(Gravity.CENTER);
        button.setTextSize(16);
        button.setStateListAnimator(null);
        return button;
    }

    static Button button(Context context, int label, boolean primary) {
        Button button = button(context, label);
        if (primary) {
            int foreground = context.getColor(R.color.accent_text);
            int secondary = context.getColor(R.color.text_secondary);
            button.setTextColor(new ColorStateList(
                    new int[][] {new int[] {-android.R.attr.state_enabled}, new int[] {}},
                    new int[] {secondary, foreground}));
            GradientDrawable background = rounded(context, R.color.accent, 12);
            background.setColor(new ColorStateList(
                    new int[][] {new int[] {-android.R.attr.state_enabled}, new int[] {}},
                    new int[] {context.getColor(R.color.background),
                            context.getColor(R.color.accent)}));
            button.setBackground(new RippleDrawable(ColorStateList.valueOf(0x33FFFFFF),
                    background, null));
        } else {
            button.setTextColor(context.getColor(R.color.accent));
            int ripple = (context.getColor(R.color.accent) & 0x00FFFFFF) | 0x22000000;
            button.setBackground(new RippleDrawable(ColorStateList.valueOf(ripple), null,
                    rounded(context, R.color.surface, 12)));
        }
        return button;
    }
}
