package local.enterconfirm;

import android.accessibilityservice.AccessibilityService;
import android.app.KeyguardManager;
import android.content.BroadcastReceiver;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.SharedPreferences;
import android.graphics.PixelFormat;
import android.os.Build;
import android.provider.Settings;
import android.util.Log;
import android.view.Gravity;
import android.view.WindowInsets;
import android.view.WindowManager;
import android.view.accessibility.AccessibilityEvent;

import java.util.ArrayList;
import java.util.List;

public final class ConfirmService extends AccessibilityService {
    private static final List<Runnable> CONNECTION_LISTENERS = new ArrayList<>();
    private static boolean connected;

    private final ForegroundSession session = new ForegroundSession();
    private final SharedPreferences.OnSharedPreferenceChangeListener preferenceListener =
            (preferences, key) -> onRulesChanged(key);
    private final BroadcastReceiver screenOff = new BroadcastReceiver() {
        @Override public void onReceive(Context context, Intent intent) {
            reset();
        }
    };

    private Rules rules;
    private AppCatalog catalog;
    private WindowManager windows;
    private KeyguardManager keyguard;
    private ConfirmPanel panel;
    private String panelPackage;

    static boolean isConnected() {
        return connected;
    }

    static void addConnectionListener(Runnable listener) {
        CONNECTION_LISTENERS.add(listener);
    }

    static void removeConnectionListener(Runnable listener) {
        CONNECTION_LISTENERS.remove(listener);
    }

    @Override
    protected void onServiceConnected() {
        super.onServiceConnected();
        if (rules == null) {
            rules = new Rules(this);
            catalog = new AppCatalog(this);
            windows = getSystemService(WindowManager.class);
            keyguard = getSystemService(KeyguardManager.class);
            rules.preferences.registerOnSharedPreferenceChangeListener(preferenceListener);
            IntentFilter filter = new IntentFilter(Intent.ACTION_SCREEN_OFF);
            if (Build.VERSION.SDK_INT >= 33) {
                registerReceiver(screenOff, filter, Context.RECEIVER_NOT_EXPORTED);
            } else {
                registerReceiver(screenOff, filter);
            }
        }
        reset();
        setConnected(true);
    }

    @Override
    public void onAccessibilityEvent(AccessibilityEvent event) {
        if (rules == null || !rules.active()
                || event.getEventType() != AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED
                || event.getPackageName() == null) {
            return;
        }
        if (keyguard.isKeyguardLocked()) {
            reset();
            return;
        }

        String packageName = event.getPackageName().toString();
        String windowType = event.getClassName() == null ? "" : event.getClassName().toString();
        if (packageName.endsWith(".permissioncontroller")) {
            closePanel();
            return;
        }
        if (isTransientWindow(packageName, windowType)) {
            return;
        }
        if (session.enter(packageName)) {
            closePanel();
        }
        if (packageName.equals(getPackageName()) || catalog.excluded(packageName)) {
            return;
        }
        Rules.Rule rule = rules.get(packageName);
        if (rule.enabled() && session.offerOnce()) {
            showPanel(packageName, rule);
        }
    }

    private boolean isTransientWindow(String packageName, String windowType) {
        if (packageName.equals(getPackageName())) {
            return !windowType.equals(MainActivity.class.getName());
        }
        if (packageName.equals(AppCatalog.SYSTEM_UI)) {
            // 通知栏暂时遮住前台。系统最近任务界面则结束这次停留。
            return !windowType.contains("Recents") && !windowType.contains("Overview");
        }
        if (packageName.equals("android")) {
            return true;
        }
        String inputMethod = Settings.Secure.getString(getContentResolver(),
                Settings.Secure.DEFAULT_INPUT_METHOD);
        ComponentName keyboard = inputMethod == null ? null
                : ComponentName.unflattenFromString(inputMethod);
        return keyboard != null && packageName.equals(keyboard.getPackageName());
    }

    private void showPanel(String packageName, Rules.Rule rule) {
        ConfirmPanel view = new ConfirmPanel(this, catalog.labelFor(packageName), rule,
                this::closePanel, this::returnHome);
        WindowManager.LayoutParams params = new WindowManager.LayoutParams(
                WindowManager.LayoutParams.MATCH_PARENT, WindowManager.LayoutParams.WRAP_CONTENT,
                WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
                WindowManager.LayoutParams.FLAG_DIM_BEHIND, PixelFormat.TRANSLUCENT);
        // 窗口只包住确认卡片，背景由系统压暗。
        params.gravity = Gravity.CENTER;
        params.dimAmount = getResources().getInteger(R.integer.confirm_dim_percent) / 100f;
        params.setTitle(getString(R.string.app_name));
        params.softInputMode = WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE
                | WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_HIDDEN;
        if (Build.VERSION.SDK_INT >= 30) {
            params.setFitInsetsTypes(WindowInsets.Type.systemBars()
                    | WindowInsets.Type.displayCutout());
            params.setFitInsetsIgnoringVisibility(true);
        }
        try {
            windows.addView(view, params);
            panel = view;
            panelPackage = packageName;
        } catch (WindowManager.BadTokenException | SecurityException failure) {
            Log.w("EnterConfirm", "确认页暂时不可用", failure);
        }
    }

    private void returnHome() {
        if (performGlobalAction(GLOBAL_ACTION_HOME)) {
            closePanel();
        } else if (panel != null) {
            panel.showReturnError();
        }
    }

    private void closePanel() {
        if (panel == null) {
            return;
        }
        ConfirmPanel view = panel;
        panel = null;
        panelPackage = null;
        view.release();
        if (view.getParent() != null) {
            windows.removeViewImmediate(view);
        }
    }

    private void onRulesChanged(String key) {
        if (Rules.MASTER_KEY.equals(key)) {
            reset();
        } else if (panelPackage != null && !rules.get(panelPackage).enabled()) {
            closePanel();
        }
    }

    private void reset() {
        closePanel();
        session.clear();
    }

    private static void setConnected(boolean value) {
        if (connected != value) {
            connected = value;
            for (Runnable listener : CONNECTION_LISTENERS) {
                listener.run();
            }
        }
    }

    @Override
    public void onInterrupt() {
        reset();
    }

    @Override
    public boolean onUnbind(Intent intent) {
        disconnect();
        return super.onUnbind(intent);
    }

    @Override
    public void onDestroy() {
        disconnect();
        super.onDestroy();
    }

    private void disconnect() {
        reset();
        if (rules != null) {
            rules.preferences.unregisterOnSharedPreferenceChangeListener(preferenceListener);
            unregisterReceiver(screenOff);
            rules = null;
        }
        setConnected(false);
    }
}
