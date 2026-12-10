package local.enterconfirm;

import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.os.SystemClock;
import android.text.Editable;
import android.text.InputFilter;
import android.text.InputType;
import android.text.TextWatcher;
import android.view.ContextThemeWrapper;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.View;
import android.view.inputmethod.EditorInfo;
import android.view.inputmethod.InputMethodManager;
import android.widget.Button;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import java.util.function.Consumer;

final class ConfirmPanel extends FrameLayout {
    private final Rules.Confirmation rule;
    private final Consumer<ConfirmPanel> returnHome;
    private final Button proceed;
    private final TextView returnError;
    private final Runnable timer = this::showRemainingTime;
    private EditText input;
    private long deadline;

    ConfirmPanel(Context context, String app, Rules.Confirmation rule,
            Consumer<ConfirmPanel> onContinue, Consumer<ConfirmPanel> returnHome) {
        super(new ContextThemeWrapper(context, R.style.ConfirmTheme));
        this.rule = rule;
        this.returnHome = returnHome;
        Context theme = getContext();
        setFocusableInTouchMode(true);

        ScrollView scroll = new ScrollView(theme);
        scroll.setClipToPadding(false);
        scroll.setPadding(dp(20), dp(20), dp(20), dp(20));
        addView(scroll, new FrameLayout.LayoutParams(-1, -2));
        LinearLayout center = Ui.column(theme);
        center.setGravity(Gravity.CENTER);
        scroll.addView(center, new ScrollView.LayoutParams(-1, -2));

        LinearLayout card = Ui.column(theme);
        card.setPadding(dp(20), dp(20), dp(20), dp(20));
        card.setBackground(Ui.rounded(theme, R.color.confirm_surface, 19));
        int available = theme.getResources().getDisplayMetrics().widthPixels - dp(40);
        center.addView(card, new LinearLayout.LayoutParams(Math.min(dp(440), available), -2));
        card.addView(Ui.text(theme, theme.getString(R.string.confirmation_title, app), 21,
                R.color.confirm_text, true));

        proceed = actionButton(R.string.continue_button, true);
        proceed.setOnClickListener(view -> onContinue.accept(this));
        if (rule.mode() == Rules.Mode.TEXT) {
            TextView phrase = Ui.text(theme, theme.getString(R.string.confirmation_input,
                    rule.phrase()), 14, R.color.confirm_secondary_text, false);
            card.addView(phrase, spaced(14));
            input = new EditText(theme);
            input.setId(View.generateViewId());
            phrase.setLabelFor(input.getId());
            input.setTextSize(16);
            input.setTextColor(theme.getColor(R.color.confirm_text));
            input.setSingleLine(true);
            input.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
            input.setImeOptions(EditorInfo.IME_ACTION_DONE | EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING);
            input.setOnEditorActionListener((field, action, event) -> {
                if (action == EditorInfo.IME_ACTION_DONE) {
                    hideKeyboard();
                    return true;
                }
                return false;
            });
            input.setFilters(new InputFilter[] {new InputFilter.LengthFilter(Rules.MAX_PHRASE)});
            GradientDrawable field = Ui.rounded(theme, R.color.confirm_surface, 9);
            field.setStroke(dp(1), theme.getColor(R.color.confirm_border));
            input.setBackground(field);
            input.setPadding(dp(10), dp(7), dp(10), dp(7));
            input.setMinHeight(dp(44));
            input.setSaveEnabled(false);
            input.addTextChangedListener(new TextWatcher() {
                @Override public void beforeTextChanged(CharSequence value, int start, int count, int after) {}
                @Override public void onTextChanged(CharSequence value, int start, int before, int count) {
                    proceed.setEnabled(rule.phrase().contentEquals(value));
                }
                @Override public void afterTextChanged(Editable value) {}
            });
            card.addView(input, spaced(6));
            proceed.setEnabled(false);
        } else if (rule.mode() == Rules.Mode.WAIT) {
            proceed.setEnabled(false);
            proceed.setText(theme.getString(R.string.wait_button, rule.seconds()));
        }
        LinearLayout actions = new LinearLayout(theme);
        card.addView(actions, spaced(16));
        Button back = actionButton(R.string.return_home, false);
        back.setOnClickListener(view -> returnHome.accept(this));
        LinearLayout.LayoutParams backSize = new LinearLayout.LayoutParams(0, -1, 1);
        backSize.setMarginEnd(dp(8));
        actions.addView(back, backSize);
        actions.addView(proceed, new LinearLayout.LayoutParams(0, -1, 1));
        returnError = Ui.text(theme, theme.getString(R.string.return_failed), 14,
                R.color.confirm_secondary_text, false);
        returnError.setVisibility(View.GONE);
        card.addView(returnError, spaced(8));
        requestFocus();
    }

    private Button actionButton(int label, boolean primary) {
        Context theme = getContext();
        Button button = Ui.button(theme, label);
        button.setTextSize(14);
        button.setMinHeight(dp(44));
        button.setMinimumHeight(dp(44));
        button.setMinWidth(0);
        button.setMinimumWidth(0);
        button.setPadding(dp(8), dp(7), dp(8), dp(7));
        GradientDrawable background = Ui.rounded(theme, R.color.confirm_control, 11);
        int ink = theme.getColor(R.color.confirm_text);
        if (primary) {
            int[][] states = {{-android.R.attr.state_enabled}, {}};
            background.setColor(new ColorStateList(states, new int[] {
                    theme.getColor(R.color.confirm_control), theme.getColor(R.color.confirm_action)
            }));
            button.setTextColor(new ColorStateList(states, new int[] {
                    theme.getColor(R.color.confirm_secondary_text),
                    theme.getColor(R.color.confirm_action_text)
            }));
        } else {
            button.setTextColor(ink);
        }
        button.setBackground(new RippleDrawable(ColorStateList.valueOf((ink & 0xFFFFFF)
                | 0x22000000), background, null));
        return button;
    }

    @Override
    protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        if (rule.mode() == Rules.Mode.WAIT) {
            // 使用单调时钟，系统时间变化不会影响倒计时。
            deadline = SystemClock.elapsedRealtime() + rule.seconds() * 1000L;
            showRemainingTime();
        }
    }

    @Override
    protected void onDetachedFromWindow() {
        // 系统移除窗口时也停止倒计时，避免后台继续刷新。
        removeCallbacks(timer);
        super.onDetachedFromWindow();
    }

    @Override
    public boolean dispatchKeyEvent(KeyEvent event) {
        if (event.getKeyCode() == KeyEvent.KEYCODE_BACK) {
            if (event.getAction() == KeyEvent.ACTION_UP && !event.isCanceled()) {
                returnHome.accept(this);
            }
            return true;
        }
        return super.dispatchKeyEvent(event);
    }

    private void showRemainingTime() {
        long remaining = deadline - SystemClock.elapsedRealtime();
        if (remaining <= 0) {
            proceed.setText(R.string.continue_button);
            proceed.setEnabled(true);
            return;
        }
        int seconds = (int) ((remaining + 999) / 1000);
        proceed.setText(getContext().getString(R.string.wait_button, seconds));
        postDelayed(timer, remaining - (seconds - 1) * 1000L);
    }

    void showReturnError() {
        returnError.setVisibility(View.VISIBLE);
    }

    void release() {
        removeCallbacks(timer);
        hideKeyboard();
    }

    private void hideKeyboard() {
        if (input != null && input.hasFocus() && input.getWindowToken() != null) {
            getContext().getSystemService(InputMethodManager.class)
                    .hideSoftInputFromWindow(input.getWindowToken(), 0);
        }
    }

    private int dp(int value) {
        return Ui.dp(getContext(), value);
    }

    private LinearLayout.LayoutParams spaced(int gap) {
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(-1, -2);
        params.topMargin = dp(gap);
        return params;
    }
}
