package local.enterconfirm;

import android.content.Context;
import android.content.SharedPreferences;

import java.util.HashSet;
import java.util.Map;
import java.util.Set;

final class Rules {
    static final String MASTER_KEY = "reminders";
    private static final String ENABLED_SUFFIX = "/enabled";
    private static final String RETURN_ENABLED_SUFFIX = "/return_enabled";
    private static final String RETURN_MINUTES_SUFFIX = "/return_minutes";
    static final int MIN_WAIT = 1;
    static final int MAX_WAIT = 120;
    static final int MAX_PHRASE = 80;
    static final int DEFAULT_RETURN_MINUTES = 5;
    static final int MIN_RETURN_MINUTES = 1;
    static final int MAX_RETURN_MINUTES = 60;

    enum Mode {
        TAP("tap", R.string.mode_tap),
        WAIT("wait", R.string.mode_wait),
        TEXT("text", R.string.mode_text),
        NONE("none", R.string.mode_none);

        final String key;
        final int label;

        Mode(String key, int label) {
            this.key = key;
            this.label = label;
        }

        boolean availableFor(boolean shortReturn) {
            return shortReturn || this != NONE;
        }

        static Mode fromKey(String key, boolean shortReturn) {
            for (Mode mode : values()) {
                if (mode.key.equals(key) && mode.availableFor(shortReturn)) {
                    return mode;
                }
            }
            return TAP;
        }
    }

    record Confirmation(Mode mode, int seconds, String phrase) {
        String description(Context context) {
            if (mode == Mode.WAIT) {
                return context.getString(R.string.wait_summary, seconds);
            }
            return context.getString(mode.label);
        }
    }

    private final Context context;
    final SharedPreferences preferences;

    Rules(Context context) {
        this.context = context;
        preferences = context.getSharedPreferences("app_rules", Context.MODE_PRIVATE);
    }

    boolean active() {
        return preferences.getBoolean(MASTER_KEY, true);
    }

    void setActive(boolean active) {
        preferences.edit().putBoolean(MASTER_KEY, active).apply();
    }

    boolean isEnabled(String packageName) {
        return preferences.getBoolean(packageName + ENABLED_SUFFIX, false);
    }

    // 从既有配置读取启用项，保留原有存储格式。
    Set<String> enabledPackages() {
        Set<String> enabled = new HashSet<>();
        for (Map.Entry<String, ?> entry : preferences.getAll().entrySet()) {
            String packageName = enabledPackageFromKey(entry.getKey());
            if (packageName != null && Boolean.TRUE.equals(entry.getValue())) {
                enabled.add(packageName);
            }
        }
        return enabled;
    }

    static String enabledPackageFromKey(String key) {
        return key != null && key.endsWith(ENABLED_SUFFIX)
                ? key.substring(0, key.length() - ENABLED_SUFFIX.length()) : null;
    }

    static String packageFromRuleKey(String key) {
        int separator = key.indexOf('/');
        return separator > 0 ? key.substring(0, separator) : null;
    }

    boolean shortReturnEnabled(String packageName) {
        return preferences.getBoolean(packageName + RETURN_ENABLED_SUFFIX, false);
    }

    int configuredReturnMinutes(String packageName) {
        return preferences.getInt(packageName + RETURN_MINUTES_SUFFIX, DEFAULT_RETURN_MINUTES);
    }

    Confirmation confirmation(String packageName, boolean shortReturn) {
        String prefix = confirmationPrefix(packageName, shortReturn);
        String phrase = preferences.getString(prefix + "phrase", null);
        return new Confirmation(
                Mode.fromKey(preferences.getString(prefix + "mode", ""), shortReturn),
                preferences.getInt(prefix + "seconds", 5),
                phrase == null ? context.getString(R.string.default_phrase) : phrase);
    }

    void setEnabled(String packageName, boolean enabled) {
        preferences.edit().putBoolean(packageName + ENABLED_SUFFIX, enabled).apply();
    }

    void saveConfirmations(String packageName, Confirmation initial, int returnMinutes,
            Confirmation shortReturn) {
        SharedPreferences.Editor editor = preferences.edit();
        putConfirmation(editor, confirmationPrefix(packageName, false), initial);
        if (shortReturn == null) {
            editor.remove(packageName + RETURN_ENABLED_SUFFIX);
        } else {
            editor.putBoolean(packageName + RETURN_ENABLED_SUFFIX, true)
                    .putInt(packageName + RETURN_MINUTES_SUFFIX, returnMinutes);
            putConfirmation(editor, confirmationPrefix(packageName, true), shortReturn);
        }
        editor.apply();
    }

    private static String confirmationPrefix(String packageName, boolean shortReturn) {
        return packageName + (shortReturn ? "/return/" : "/");
    }

    private static void putConfirmation(SharedPreferences.Editor editor, String prefix,
            Confirmation confirmation) {
        editor.putString(prefix + "mode", confirmation.mode().key)
                .putInt(prefix + "seconds", confirmation.seconds())
                .putString(prefix + "phrase", confirmation.phrase());
    }
}
