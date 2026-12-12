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
import android.os.SystemClock;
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
    private static final long SHORT_RETURN_OPENING_MS = 500;
    private static final long LAUNCHER_REENTRY_MS = 180;
    private static final List<Runnable> CONNECTION_LISTENERS = new ArrayList<>();
    private static boolean connected;

    private final ForegroundSession session = new ForegroundSession(SystemClock::elapsedRealtime);
    private final SharedPreferences.OnSharedPreferenceChangeListener preferenceListener =
            (preferences, key) -> onRulesChanged(key);
    private final ContentObserver inputMethodChanged = new ContentObserver(
            new Handler(Looper.getMainLooper())) {
        @Override public void onChange(boolean selfChange) { refreshInputMethod(); }
    };
    private final BroadcastReceiver screenOff = new BroadcastReceiver() {
        @Override public void onReceive(Context context, Intent intent) {
            leaveForeground();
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
    private long shortReturnShownAt = -1;
    private String interruptedReturnPackage;
    private long launcherReentryUntil;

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
            leaveForeground();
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
        boolean restoredReturn = enterForeground(packageName);
        if (!enabledPackages.contains(packageName) || catalog.excluded(packageName)
                || !session.offerOnce()) {
            return;
        }
        if (keyguard.isKeyguardLocked()) {
            leaveForeground();
            return;
        }
        boolean shortReturn = restoredReturn || session.takeShortReturn();
        Rules.Confirmation confirmation = rules.confirmation(packageName, shortReturn);
        if (confirmation.mode() == Rules.Mode.NONE) {
            // 免确认进入也从这次离开时计算下一次返回时限。
            session.confirm(rules.configuredReturnMinutes(packageName));
            return;
        }
        showPanel(packageName, confirmation, shortReturn && !restoredReturn);
    }

    // 少数桌面在最近任务切回时会短暂抢回窗口。紧接着恢复目标窗口时沿用刚显示的方式。
    private boolean enterForeground(String packageName) {
        if (!session.enter(packageName)) {
            return false;
        }
        boolean restoredReturn = packageName.equals(interruptedReturnPackage)
                && SystemClock.uptimeMillis() < launcherReentryUntil;
        interruptedReturnPackage = null;
        if (shortReturnShownAt >= 0 && catalog.isLauncher(packageName)) {
            long now = SystemClock.uptimeMillis();
            if (now - shortReturnShownAt <= SHORT_RETURN_OPENING_MS) {
                interruptedReturnPackage = panelPackage;
                launcherReentryUntil = now + LAUNCHER_REENTRY_MS;
            }
        }
        closePanel();
        return restoredReturn;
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

    private void showPanel(String packageName, Rules.Confirmation confirmation, boolean shortReturn) {
        ConfirmPanel view = new ConfirmPanel(this, catalog.labelFor(packageName), confirmation,
                this::confirm, this::returnHome);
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
            if (shortReturn) {
                shortReturnShownAt = SystemClock.uptimeMillis();
            }
        } catch (WindowManager.BadTokenException | SecurityException failure) {
            Log.w("EnterConfirm", "确认页暂时不可用", failure);
        }
    }

    private void confirm(ConfirmPanel view) {
        if (view != panel) {
            return;
        }
        if (rules.shortReturnEnabled(panelPackage)) {
            session.confirm(rules.configuredReturnMinutes(panelPackage));
        }
        closePanel();
    }

    private void returnHome(ConfirmPanel view) {
        if (view != panel) {
            return;
        }
        if (performGlobalAction(GLOBAL_ACTION_HOME)) {
            closePanel();
        } else {
            view.showReturnError();
        }
    }

    private void closePanel() {
        if (panel == null) {
            return;
        }
        ConfirmPanel view = panel;
        panel = null;
        panelPackage = null;
        shortReturnShownAt = -1;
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
        String enabledPackage = Rules.enabledPackageFromKey(key);
        String changedPackage = enabledPackage == null ? Rules.packageFromRuleKey(key) : enabledPackage;
        if (changedPackage != null) {
            session.invalidate(changedPackage);
            if (changedPackage.equals(interruptedReturnPackage)) {
                interruptedReturnPackage = null;
            }
            if (changedPackage.equals(panelPackage)) {
                closePanel();
            }
        }
        if (enabledPackage != null) {
            if (rules.isEnabled(enabledPackage)) {
                enabledPackages.add(enabledPackage);
            } else {
                enabledPackages.remove(enabledPackage);
            }
            updateEventSubscription(false);
        }
    }

    private void leaveForeground() {
        interruptedReturnPackage = null;
        closePanel();
        session.leave();
    }

    private void reset() {
        interruptedReturnPackage = null;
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
