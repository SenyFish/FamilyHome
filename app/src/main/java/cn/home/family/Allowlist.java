package cn.home.family;

import android.Manifest;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ActivityInfo;
import android.content.pm.ApplicationInfo;
import android.content.pm.ComponentInfo;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.content.pm.ServiceInfo;
import android.net.Uri;
import android.os.Build;
import android.os.Process;
import android.os.UserHandle;
import android.provider.Settings;
import android.provider.Telephony;
import android.telecom.InCallService;
import android.telecom.TelecomManager;

import java.util.LinkedHashSet;
import java.util.Set;
import java.util.regex.Pattern;

/** Verified per-user package names for the foreground guard. */
final class Allowlist {
    private Allowlist() {}

    private static final Pattern PACKAGE =
            Pattern.compile("[A-Za-z][A-Za-z0-9_]*(?:\\.[A-Za-z][A-Za-z0-9_]*)+");
    private static final String PERMISSIONS = "android.content.pm.action.REQUEST_PERMISSIONS";
    private static final String DIAL_EMERGENCY = "android.intent.action.DIAL_EMERGENCY";
    private static final String CALL_EMERGENCY = "android.intent.action.CALL_EMERGENCY";
    private static final String PICK_IMAGES = "android.provider.action.PICK_IMAGES";
    private static final String PICK_FALLBACK = "androidx.activity.result.contract.action.PICK_IMAGES";

    /** Inputs are private, verified results from systemPackages and adminPackage, never intent extras. */
    static String[] packages(String self, String... systemPackages) {
        Set<String> names = new LinkedHashSet<>();
        names.add(self);
        for (Apps app : Apps.values()) names.add(app.pkg);
        for (String pkg : systemPackages) names.add(pkg);
        for (String pkg : names) {
            if (pkg == null || !PACKAGE.matcher(pkg).matches()) {
                throw new IllegalArgumentException("白名单包名无效");
            }
        }
        return names.toArray(new String[0]);
    }

    private static boolean system(ApplicationInfo app, String pkg) {
        int required = ApplicationInfo.FLAG_SYSTEM | ApplicationInfo.FLAG_INSTALLED;
        return app != null && app.enabled && pkg != null && pkg.equals(app.packageName)
                && (app.flags & required) == required
                && (app.flags & ApplicationInfo.FLAG_SUSPENDED) == 0
                && app.uid >= 0 && Process.myUserHandle().equals(UserHandle.getUserHandleForUid(app.uid));
    }

    private static boolean system(ComponentInfo info) {
        return info != null && info.enabled && info.name != null && !info.name.isEmpty()
                && system(info.applicationInfo, info.packageName);
    }

    private static boolean placeholder(String name) {
        return name != null && (name.endsWith("ResolverActivity") || name.endsWith("ChooserActivity")
                || name.contains("IntentForwarder"));
    }

    private static ActivityInfo resolve(PackageManager pm, Intent intent, int flags) {
        ResolveInfo found = pm.resolveActivity(intent, flags | PackageManager.MATCH_SYSTEM_ONLY);
        ActivityInfo info = found == null ? null : found.activityInfo;
        if (!system(info) || "android".equals(info.packageName)
                || "com.android.intentresolver".equals(info.packageName)
                || placeholder(info.name) || placeholder(info.targetActivity)) return null;
        return info;
    }

    private static void addInstalled(PackageManager pm, Set<String> names, String pkg) {
        try {
            if (system(pm.getApplicationInfo(pkg, PackageManager.MATCH_SYSTEM_ONLY), pkg)) names.add(pkg);
        } catch (PackageManager.NameNotFoundException absent) {
            // Vendor-specific SOS and telephony packages are not present on every device.
        }
    }

    // ColorOS splits contacts and the in-call UI into two packages. Do not allow the whole
    // address book when a dedicated call screen is present. A user-selected dialer cannot
    // gain access just by advertising an InCallService.
    private static String callScreen(Context c) {
        if (Build.VERSION.SDK_INT < 29) throw new IllegalStateException("核对系统来电界面需要 Android 10 或更高版本");
        TelecomManager telecom = c.getSystemService(TelecomManager.class);
        String dialer = telecom == null ? null : telecom.getSystemDialerPackage();
        String match = null;
        for (ResolveInfo found : c.getPackageManager().queryIntentServices(
                new Intent(InCallService.SERVICE_INTERFACE), PackageManager.MATCH_SYSTEM_ONLY)) {
            ServiceInfo info = found.serviceInfo;
            if (!system(info) || !info.exported
                    || !Manifest.permission.BIND_INCALL_SERVICE.equals(info.permission)) continue;
            if ("com.android.incallui".equals(info.packageName)) return info.packageName;
            if (info.packageName.equals(dialer)) match = info.packageName;
        }
        return match;
    }

    /** Keep verified call routes, emergency alerts and permission dialogs available. */
    static String[] systemPackages(Context c) {
        PackageManager pm = c.getPackageManager();
        Set<String> names = new LinkedHashSet<>();
        ActivityInfo permissions = resolve(pm, new Intent(PERMISSIONS), PackageManager.MATCH_DEFAULT_ONLY);
        if (permissions == null) throw new IllegalStateException("未找到系统权限控制器");
        names.add(permissions.packageName);
        if (pm.hasSystemFeature(PackageManager.FEATURE_TELEPHONY)) {
            ActivityInfo emergency = resolve(pm, new Intent(DIAL_EMERGENCY), 0);
            ActivityInfo call = resolve(pm, new Intent(CALL_EMERGENCY, Uri.parse("tel:")), 0);
            if (emergency != null) names.add(emergency.packageName);
            if (call != null) names.add(call.packageName);
            addInstalled(pm, names, "com.android.phone");
            addInstalled(pm, names, "com.android.server.telecom");
            String screen = callScreen(c);
            if (screen == null) throw new IllegalStateException("未找到系统来电界面");
            names.add(screen);
        }
        ActivityInfo alerts = resolve(pm, new Intent(Telephony.Sms.Intents.SMS_CB_RECEIVED_ACTION), 0);
        if (alerts != null && pm.checkPermission("android.permission.READ_CELL_BROADCASTS",
                alerts.packageName) == PackageManager.PERMISSION_GRANTED) names.add(alerts.packageName);
        addInstalled(pm, names, "com.oplus.sos");
        return names.toArray(new String[0]);
    }

    /**
     * Resolve only a family-authorized settings or image-picker request. Pin the component on the
     * same intent which the caller will launch. The caller removes the temporary grant on return.
     */
    static String adminPackage(Context c, Intent intent) {
        String action = intent.getAction();
        boolean settings = Settings.ACTION_HOME_SETTINGS.equals(action)
                || Settings.ACTION_ACCESSIBILITY_SETTINGS.equals(action);
        boolean photo = PICK_IMAGES.equals(action) || PICK_FALLBACK.equals(action)
                || Intent.ACTION_OPEN_DOCUMENT.equals(action);
        if ((!settings && !photo) || (settings && intent.getType() != null)
                || (photo && !"image/*".equals(intent.getType())) || intent.getData() != null
                || intent.getSelector() != null || intent.getClipData() != null) {
            throw new IllegalArgumentException("该操作不属于家属管理");
        }
        // Re-resolve the original action independently. An explicit component alone can bypass
        // intent-filter checks. AndroidX finds a fallback picker before setting the image type.
        Intent probe = new Intent(action);
        if (photo && !PICK_FALLBACK.equals(action)) probe.setType("image/*");
        ActivityInfo info = resolve(c.getPackageManager(), probe, PackageManager.MATCH_DEFAULT_ONLY);
        if (info == null || !info.exported || (info.permission != null && !info.permission.isEmpty()
                && c.checkSelfPermission(info.permission) != PackageManager.PERMISSION_GRANTED)) {
            throw new IllegalStateException("没有可用的系统管理入口");
        }
        ComponentName target = new ComponentName(info.packageName, info.name);
        if ((intent.getComponent() != null && !target.equals(intent.getComponent()))
                || (intent.getPackage() != null && !info.packageName.equals(intent.getPackage()))) {
            throw new IllegalArgumentException("系统管理入口已改变");
        }
        intent.setComponent(target);
        return info.packageName;
    }
}
