package local.enterconfirm;

import android.content.Context;
import android.content.Intent;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.graphics.drawable.Drawable;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

final class AppCatalog {
    static final String SYSTEM_UI = "com.android.systemui";
    private final Context context;
    private final PackageManager packages;
    private final String homePackage;

    record App(String packageName, String label, Drawable icon, char section) {}

    AppCatalog(Context context) {
        this.context = context;
        packages = context.getPackageManager();
        Intent home = new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME);
        ResolveInfo launcher = packages.resolveActivity(home, PackageManager.MATCH_DEFAULT_ONLY);
        homePackage = launcher == null ? null : launcher.activityInfo.packageName;
    }

    List<App> launchableApps() {
        Intent launcher = new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER);
        Map<String, App> apps = new LinkedHashMap<>();
        for (ResolveInfo item : packages.queryIntentActivities(launcher, 0)) {
            ApplicationInfo info = item.activityInfo.applicationInfo;
            String name = info.packageName;
            if (!apps.containsKey(name) && !excluded(name)) {
                String label = info.loadLabel(packages).toString();
                apps.put(name, new App(name, label, info.loadIcon(packages), AppOrder.section(label)));
            }
        }
        List<App> sorted = new ArrayList<>(apps.values());
        sorted.sort(AppOrder.comparator());
        return sorted;
    }

    boolean excluded(String name) {
        return name.equals(context.getPackageName()) || name.equals(SYSTEM_UI)
                || name.equals(homePackage) || name.equals("com.android.settings")
                || name.equals("android");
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
