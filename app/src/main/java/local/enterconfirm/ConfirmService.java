package local.enterconfirm;

import android.accessibilityservice.AccessibilityService;
import android.accessibilityservice.AccessibilityServiceInfo;
import android.app.KeyguardManager;
import android.content.BroadcastReceiver;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.SharedPreferences;
import android.database.ContentObserver;
import android.graphics.PixelFormat;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.provider.Settings;
import android.text.TextUtils;
import android.util.Log;
import android.view.Gravity;
import android.view.WindowInsets;
import android.view.WindowManager;
import android.view.accessibility.AccessibilityEvent;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;

public final class ConfirmService extends AccessibilityService {
    private static final int WINDOW_EVENTS = AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED;
    private static final List<Runnable> CONNECTION_LISTENERS = new ArrayList<>();
    private static boolean connected;

    private final ForegroundSession session = new ForegroundSession();
    private final SharedPreferences.OnSharedPreferenceChangeListener preferenceListener =
            (preferences, key) -> onRulesChanged(key);
    private final ContentObserver inputMethodChanged = new ContentObserver(
            new Handler(Looper.getMainLooper())) {
        @Override public void onChange(boolean selfChange) { refreshInputMethod(); }
    };
    private final BroadcastReceiver screenOff = new BroadcastReceiver() {
        @Override public void onReceive(Context context, Intent intent) {
            reset();
        }
    };

    private Rules rules;
    private AppCatalog catalog;
    private WindowManager windows;
    private KeyguardManager keyguard;
    private Set<String> enabledPackages;
    private boolean watching;
    private String inputMethodPackage;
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
            getContentResolver().registerContentObserver(
                    Settings.Secure.getUriFor(Settings.Secure.DEFAULT_INPUT_METHOD),
                    false, inputMethodChanged);
            IntentFilter filter = new IntentFilter(Intent.ACTION_SCREEN_OFF);
            if (Build.VERSION.SDK_INT >= 33) {
                registerReceiver(screenOff, filter, Context.RECEIVER_NOT_EXPORTED);
            } else {
                registerReceiver(screenOff, filter);
            }
        }
        reset();
        enabledPackages = rules.enabledPackages();
        refreshInputMethod();
        updateEventSubscription(true);
        setConnected(true);
    }

    @Override
    public void onAccessibilityEvent(AccessibilityEvent event) {
        if (!watching || event.getEventType() != WINDOW_EVENTS || event.getPackageName() == null) {
            return;
        }
        if (panel != null && keyguard.isKeyguardLocked()) {
            reset();
            return;
        }

        String packageName = event.getPackageName().toString();
        if (packageName.endsWith(".permissioncontroller")) {
            closePanel();
            return;
        }
        if (isTransientWindow(packageName, event.getClassName())) {
            return;
        }
        if (session.enter(packageName)) {
            closePanel();
        }
        if (!enabledPackages.contains(packageName) || catalog.excluded(packageName)
                || !session.offerOnce()) {
            return;
        }
        if (keyguard.isKeyguardLocked()) {
            reset();
            return;
        }
        showPanel(packageName, rules.get(packageName));
    }

    private boolean isTransientWindow(String packageName, CharSequence className) {
        if (packageName.equals(getPackageName())) {
            return !TextUtils.equals(className, MainActivity.class.getName());
        }
        if (packageName.equals(AppCatalog.SYSTEM_UI)) {
            // 通知栏暂时遮住前台。系统最近任务界面则结束这次停留。
            String windowType = className == null ? "" : className.toString();
            return !windowType.contains("Recents") && !windowType.contains("Overview");
        }
        return packageName.equals("android") || packageName.equals(inputMethodPackage);
    }

    private void refreshInputMethod() {
        String inputMethod = Settings.Secure.getString(getContentResolver(),
                Settings.Secure.DEFAULT_INPUT_METHOD);
        ComponentName keyboard = inputMethod == null ? null
                : ComponentName.unflattenFromString(inputMethod);
        inputMethodPackage = keyboard == null ? null : keyboard.getPackageName();
    }

    private void updateEventSubscription(boolean reconnecting) {
        boolean active = rules.active() && !enabledPackages.isEmpty();
        if (!reconnecting && active == watching) {
            return;
        }
        watching = active;
        if (!active) {
            reset();
        }
        // 暂停时取消窗口事件投递，保留已授权的服务连接。
        AccessibilityServiceInfo info = getServiceInfo();
        int events = active ? WINDOW_EVENTS : 0;
        if (info != null && info.eventTypes != events) {
            info.eventTypes = events;
            setServiceInfo(info);
        }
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
        if (key == null) {
            reset();
            enabledPackages = rules.enabledPackages();
            updateEventSubscription(false);
            return;
        }
        if (Rules.MASTER_KEY.equals(key)) {
            reset();
            updateEventSubscription(false);
            return;
        }
        String packageName = Rules.enabledPackageFromKey(key);
        if (packageName == null) {
            return;
        }
        if (rules.isEnabled(packageName)) {
            enabledPackages.add(packageName);
        } else {
            enabledPackages.remove(packageName);
            if (packageName.equals(panelPackage)) {
                closePanel();
            }
        }
        updateEventSubscription(false);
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
        watching = false;
        reset();
        if (rules != null) {
            rules.preferences.unregisterOnSharedPreferenceChangeListener(preferenceListener);
            getContentResolver().unregisterContentObserver(inputMethodChanged);
            unregisterReceiver(screenOff);
            rules = null;
            enabledPackages = null;
        }
        setConnected(false);
    }
}
