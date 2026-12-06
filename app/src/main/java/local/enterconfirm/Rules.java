package local.enterconfirm;

import android.content.Context;
import android.content.SharedPreferences;

import java.util.HashSet;
import java.util.Map;
import java.util.Set;

final class Rules {
    static final String MASTER_KEY = "reminders";
    private static final String ENABLED_SUFFIX = "/enabled";
    static final int MIN_WAIT = 1;
    static final int MAX_WAIT = 120;
    static final int MAX_PHRASE = 80;

    enum Mode {
        TAP("tap", R.string.mode_tap),
        WAIT("wait", R.string.mode_wait),
        TEXT("text", R.string.mode_text);

        final String key;
        final int label;

        Mode(String key, int label) {
            this.key = key;
            this.label = label;
        }

        static Mode fromKey(String key) {
            for (Mode mode : values()) {
                if (mode.key.equals(key)) {
                    return mode;
                }
            }
            return TAP;
        }
    }

    record Rule(boolean enabled, Mode mode, int seconds, String phrase) {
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

    Rule get(String packageName) {
        String key = packageName + "/";
        return new Rule(
                preferences.getBoolean(key + "enabled", false),
                Mode.fromKey(preferences.getString(key + "mode", "")),
                preferences.getInt(key + "seconds", 5),
                preferences.getString(key + "phrase", context.getString(R.string.default_phrase)));
    }

    void setEnabled(String packageName, boolean enabled) {
        preferences.edit().putBoolean(packageName + ENABLED_SUFFIX, enabled).apply();
    }

    void saveMode(String packageName, Mode mode, int seconds, String phrase) {
        preferences.edit()
                .putString(packageName + "/mode", mode.key)
                .putInt(packageName + "/seconds", seconds)
                .putString(packageName + "/phrase", phrase)
                .apply();
    }
}
