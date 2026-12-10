package local.enterconfirm;

import android.content.Context;
import android.content.Intent;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

final class AppCatalog {
    static final String SYSTEM_UI = "com.android.systemui";
    private final Context context;
    private final PackageManager packages;
    private final String homePackage;

    record App(String packageName, String label, ApplicationInfo info, char section,
               String searchLabel, String searchPackage) {
        boolean matches(String query) {
            return searchLabel.contains(query) || searchPackage.contains(query);
        }
    }

    AppCatalog(Context context) {
        this.context = context;
        packages = context.getPackageManager();
        Intent home = new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME);
        ResolveInfo launcher = packages.resolveActivity(home, PackageManager.MATCH_DEFAULT_ONLY);
        homePackage = launcher == null ? null : launcher.activityInfo.packageName;
    }

    List<App> launchableApps() {
        Intent launcher = new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER);
        Set<String> seen = new HashSet<>();
        List<App> apps = new ArrayList<>();
        for (ResolveInfo item : packages.queryIntentActivities(launcher, 0)) {
            ApplicationInfo info = item.activityInfo.applicationInfo;
            String name = info.packageName;
            if (!excluded(name) && seen.add(name)) {
                String label = info.loadLabel(packages).toString();
                apps.add(new App(name, label, info, AppOrder.section(label),
                        label.toLowerCase(Locale.ROOT), name.toLowerCase(Locale.ROOT)));
            }
        }
        apps.sort(AppOrder.comparator());
        return apps;
    }

    boolean excluded(String name) {
        return name.equals(context.getPackageName()) || name.equals(SYSTEM_UI)
                || isLauncher(name) || name.equals("com.android.settings")
                || name.equals("android");
    }

    boolean isLauncher(String name) {
        return name.equals(homePackage);
    }

    String labelFor(String packageName) {
        try {
            ApplicationInfo info = packages.getApplicationInfo(packageName, 0);
            return info.loadLabel(packages).toString();
        } catch (PackageManager.NameNotFoundException ignored) {
            return packageName;
        }
    }
}
