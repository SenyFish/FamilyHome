package cn.home.family;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.ActivityNotFoundException;
import android.content.ComponentName;
import android.content.Intent;
import android.content.Context;
import android.content.pm.ActivityInfo;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.os.Process;
import android.os.UserHandle;
import android.provider.Settings;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.function.Consumer;

/** Resolve a trusted destination before the unlocked family page suspends protection. */
final class StockHome {
    private StockHome() {}

    private static final int FLAGS = PackageManager.MATCH_SYSTEM_ONLY | PackageManager.MATCH_DEFAULT_ONLY;
    private static final String OPPO = "com.android.launcher";

    private static Intent home() {
        return new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME);
    }

    private static boolean placeholder(String name) {
        if (name == null) return false;
        String s = name.toLowerCase(Locale.ROOT);
        return s.contains("fallbackhome") || s.endsWith("stubhome") || s.endsWith("dummyhome")
                || s.contains("setupwizard") || s.contains("intentforwarder")
                || s.endsWith("resolveractivity") || s.endsWith("chooseractivity");
    }

    /** Cross-profile forwarders, boot placeholders and resolvers are not actual desktops. */
    private static ComponentName eligible(Context activity, ResolveInfo result, boolean desktop) {
        ActivityInfo info = result == null ? null : result.activityInfo;
        if (info == null || !info.enabled || !info.exported || info.name == null
                || info.name.isEmpty() || info.packageName == null || info.packageName.isEmpty()) return null;
        ApplicationInfo app = info.applicationInfo;
        String pkg = info.packageName;
        if (app == null || !app.enabled || !pkg.equals(app.packageName)
                || (app.flags & ApplicationInfo.FLAG_SYSTEM) == 0
                || (app.flags & ApplicationInfo.FLAG_INSTALLED) == 0
                || (app.flags & ApplicationInfo.FLAG_SUSPENDED) != 0 || app.uid < 0
                || !Process.myUserHandle().equals(UserHandle.getUserHandleForUid(app.uid))) return null;
        if (activity.getPackageName().equals(pkg) || "android".equals(pkg)
                || "com.android.intentresolver".equals(pkg)
                || placeholder(info.name) || placeholder(info.targetActivity)) return null;
        if (desktop && (pkg.endsWith(".settings") || pkg.endsWith(".setupwizard")
                || "com.android.provision".equals(pkg) || "com.android.managedprovisioning".equals(pkg)
                || "com.android.systemui".equals(pkg))) return null;
        if (info.permission != null && !info.permission.isEmpty()
                && activity.checkSelfPermission(info.permission) != PackageManager.PERMISSION_GRANTED) return null;
        return new ComponentName(pkg, info.name);
    }

    private static Map<ComponentName, ActivityInfo> homes(Context activity) {
        Map<ComponentName, ActivityInfo> choices = new LinkedHashMap<>();
        for (ResolveInfo match : activity.getPackageManager().queryIntentActivities(home(), FLAGS)) {
            ComponentName id = eligible(activity, match, true);
            if (id != null) choices.put(id, match.activityInfo);
        }
        return choices;
    }

    static boolean isSystemHome(Context context, ComponentName choice) {
        return choice != null && homes(context).containsKey(choice) && choice.equals(eligible(context,
                context.getPackageManager().resolveActivity(home().setComponent(choice), FLAGS), true));
    }

    static void open(Activity activity, Consumer<AlertDialog> track, Consumer<Intent> target) {
        if (activity.isFinishing() || activity.isDestroyed()) return;
        try {
            Map<ComponentName, ActivityInfo> choices = homes(activity);
            if (choices.isEmpty()) {
                Ui.message(activity, "没有可打开的系统桌面，请检查原厂桌面是否已启用");
                return;
            }
            List<ComponentName> ids = new ArrayList<>(choices.keySet());
            if (ids.size() == 1) {
                launch(activity, ids.get(0), target);
                return;
            }
            // OPPO's stock launcher is first, never selected automatically among multiple homes.
            ids.sort(Comparator.comparing((ComponentName id) -> !OPPO.equals(id.getPackageName()))
                    .thenComparing(Comparator.naturalOrder()));
            String[] labels = new String[ids.size()];
            for (int i = 0; i < labels.length; i++) {
                ComponentName id = ids.get(i);
                CharSequence label = choices.get(id).loadLabel(activity.getPackageManager());
                labels[i] = label + "\n" + id.flattenToShortString();
            }
            AlertDialog dialog = new AlertDialog.Builder(activity)
                    .setTitle("临时打开哪个系统桌面？")
                    .setItems(labels, (d, index) -> {
                        if (((AlertDialog) d).isShowing()) launch(activity, ids.get(index), target);
                    })
                    .setNegativeButton("取消", null).show();
            track.accept(dialog);
        } catch (SecurityException e) {
            Ui.message(activity, "系统不允许查询原厂桌面");
        }
    }

    private static void launch(Activity activity, ComponentName choice, Consumer<Intent> target) {
        if (activity.isFinishing() || activity.isDestroyed()) return;
        try {
            // Explicit intents alone do not prove that the target still handles HOME.
            // Query again after the dialog and pin precisely the component the family chose.
            Intent intent = home().setComponent(choice).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            if (!isSystemHome(activity, choice)) {
                Ui.message(activity, "选中的系统桌面已不可用，请重新选择");
                return;
            }
            target.accept(intent);
        } catch (ActivityNotFoundException | SecurityException e) {
            Ui.message(activity, "系统未允许打开选中的桌面");
        }
    }

    /** Opens Android's selection screen only. The family chooses any permanent change there. */
    static void chooseHome(Activity activity, Consumer<Intent> target) {
        if (activity.isFinishing() || activity.isDestroyed()) return;
        try {
            Intent settings = new Intent(Settings.ACTION_HOME_SETTINGS);
            ResolveInfo selected = activity.getPackageManager().resolveActivity(settings, FLAGS);
            ComponentName id = eligible(activity, selected, false);
            if (id == null) {
                Ui.message(activity, "系统未提供可用的默认桌面设置入口");
                return;
            }
            target.accept(settings.setComponent(id));
        } catch (ActivityNotFoundException | SecurityException e) {
            Ui.message(activity, "系统未允许打开默认桌面设置");
        }
    }
}
