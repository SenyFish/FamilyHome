package cn.home.family;

import android.Manifest;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.pm.ActivityInfo;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.content.pm.ServiceInfo;
import android.net.Uri;
import android.os.Process;
import android.provider.Settings;
import android.provider.Telephony;
import android.telecom.InCallService;
import android.telecom.TelecomManager;

import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import org.robolectric.shadows.ShadowPackageManager;

import java.util.Arrays;
import java.util.List;
import java.util.function.Consumer;

import static org.junit.Assert.*;
import static org.robolectric.Shadows.shadowOf;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 33, qualifiers = "zh-rCN")
public final class AllowlistTest {
    private static final String PERMISSIONS = "android.content.pm.action.REQUEST_PERMISSIONS";
    private static final String PICK_IMAGES = "android.provider.action.PICK_IMAGES";
    private static final String PICK_FALLBACK = "androidx.activity.result.contract.action.PICK_IMAGES";
    private static final String READ_ALERTS = "android.permission.READ_CELL_BROADCASTS";
    private Context app;
    private ShadowPackageManager pm;

    @Before public void setup() {
        app = RuntimeEnvironment.getApplication();
        pm = shadowOf(app.getPackageManager());
        pm.setSystemFeature(PackageManager.FEATURE_TELEPHONY, false);
    }

    @Test public void packagesTrackTheLauncherAndKeepExactOrderAndNoState() {
        assertArrayEquals(new String[]{"cn.home.family", "com.tencent.mm", "com.ss.android.ugc.aweme",
                        "com.phoenix.read", "com.android.phone", "com.android.settings"},
                Allowlist.packages(app.getPackageName(), "com.android.phone", "com.tencent.mm",
                        "com.android.settings", "com.android.phone"));
        assertArrayEquals(new String[]{"cn.home.family", "com.tencent.mm", "com.ss.android.ugc.aweme",
                "com.phoenix.read"}, Allowlist.packages(app.getPackageName()));
    }

    @Test public void packageListDoesNotAcceptWildcardsEmptyOrIpcSeparators() {
        for (String pkg : Arrays.asList(null, "", "android", "com.android.*", "com.android.",
                "com.android..settings", "com.a,com.b", "com.foo\nstop", "com.app ", "com.x/.Activity")) {
            assertThrows(IllegalArgumentException.class, () -> Allowlist.packages("cn.home.family", pkg));
            assertThrows(IllegalArgumentException.class, () -> Allowlist.packages(pkg));
        }
    }

    private ApplicationInfo install(String pkg, Consumer<ApplicationInfo> change) {
        ApplicationInfo info = new ApplicationInfo();
        info.packageName = pkg;
        info.uid = Process.myUid();
        info.enabled = true;
        info.flags = ApplicationInfo.FLAG_INSTALLED | ApplicationInfo.FLAG_SYSTEM;
        change.accept(info);
        PackageInfo entry = new PackageInfo();
        entry.packageName = pkg;
        entry.applicationInfo = info;
        if ("example.alerts".equals(pkg)) {
            entry.requestedPermissions = new String[]{READ_ALERTS};
            entry.requestedPermissionsFlags = new int[]{PackageInfo.REQUESTED_PERMISSION_GRANTED};
        }
        pm.installPackage(entry);
        return info;
    }

    private ComponentName activity(String pkg, String action, String type, Consumer<ActivityInfo> change) {
        ActivityInfo info = new ActivityInfo();
        info.packageName = pkg;
        info.applicationInfo = install(pkg, a -> {});
        info.name = pkg + ".Target";
        info.enabled = info.exported = true;
        change.accept(info);
        pm.addOrUpdateActivity(info);
        ComponentName id = new ComponentName(pkg, info.name);
        IntentFilter filter = new IntentFilter(action);
        filter.addCategory(Intent.CATEGORY_DEFAULT);
        if (type != null) {
            try { filter.addDataType(type); }
            catch (IntentFilter.MalformedMimeTypeException ex) { throw new AssertionError(ex); }
        }
        if ("android.intent.action.CALL_EMERGENCY".equals(action)) filter.addDataScheme("tel");
        pm.addIntentFilterForActivity(id, filter);
        return id;
    }

    private void service(String pkg, Consumer<ServiceInfo> change) {
        ServiceInfo info = new ServiceInfo();
        info.packageName = pkg;
        info.name = pkg + ".Screen";
        info.applicationInfo = install(pkg, a -> {});
        info.enabled = info.exported = true;
        info.permission = Manifest.permission.BIND_INCALL_SERVICE;
        change.accept(info);
        pm.addOrUpdateService(info);
        pm.addIntentFilterForService(new ComponentName(pkg, info.name),
                new IntentFilter(InCallService.SERVICE_INTERFACE));
    }

    @Test public void colorOsKeepsPhoneScreensButDoesNotOpenContactsOrSystemSettings() {
        pm.setSystemFeature(PackageManager.FEATURE_TELEPHONY, true);
        shadowOf(app.getSystemService(TelecomManager.class)).setSystemDialerPackage("com.android.contacts");
        activity("com.android.permissioncontroller", PERMISSIONS, null, a -> {});
        activity("com.android.phone", "android.intent.action.DIAL_EMERGENCY", null, a -> {});
        activity("com.android.server.telecom", "android.intent.action.CALL_EMERGENCY", null, a -> {});
        activity("example.alerts", Telephony.Sms.Intents.SMS_CB_RECEIVED_ACTION, null, a -> {});
        activity("com.android.settings", Settings.ACTION_ACCESSIBILITY_SETTINGS, null, a -> {});
        activity("com.android.providers.media.module", PICK_IMAGES, "image/*", a -> {});
        service("com.android.contacts", s -> {});
        service("com.android.incallui", s -> {});
        service("vendor.optional", s -> {});
        install("com.oplus.sos", a -> a.flags |= ApplicationInfo.FLAG_UPDATED_SYSTEM_APP);
        assertArrayEquals(new String[]{"com.android.permissioncontroller", "com.android.phone",
                        "com.android.server.telecom", "com.android.incallui", "example.alerts", "com.oplus.sos"},
                Allowlist.systemPackages(app));
    }

    @Test public void phoneWithoutSeparateCallUiKeepsTheBuiltInDialerOnly() {
        pm.setSystemFeature(PackageManager.FEATURE_TELEPHONY, true);
        shadowOf(app.getSystemService(TelecomManager.class)).setSystemDialerPackage("vendor.dialer");
        activity("system.permissions", PERMISSIONS, null, a -> {});
        service("vendor.dialer", s -> {});
        service("com.android.incallui", s -> s.applicationInfo.flags &= ~ApplicationInfo.FLAG_SYSTEM);
        service("user.selected", s -> {});
        install("com.oplus.sos", a -> a.flags &= ~ApplicationInfo.FLAG_SYSTEM);
        activity("fake.alerts", Telephony.Sms.Intents.SMS_CB_RECEIVED_ACTION, null, a -> {});
        assertArrayEquals(new String[]{"system.permissions", "vendor.dialer"}, Allowlist.systemPackages(app));
    }

    @Test public void missingPermissionUiOrUnverifiedInCallUiRejectsProtection() {
        assertThrows(IllegalStateException.class, () -> Allowlist.systemPackages(app));
        pm.setSystemFeature(PackageManager.FEATURE_TELEPHONY, true);
        activity("system.permissions", PERMISSIONS, null, a -> {});
        service("com.android.incallui", s -> s.permission = null);
        assertThrows(IllegalStateException.class, () -> Allowlist.systemPackages(app));
    }

    @Test public void aTabletDoesNotNeedPhoneAppsAndCannotInheritAnAdminGrant() {
        activity("system.permissions", PERMISSIONS, null, a -> {});
        activity("vendor.settings", Settings.ACTION_ACCESSIBILITY_SETTINGS, null, a -> {});
        String temporary = Allowlist.adminPackage(app, new Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS));
        assertEquals("vendor.settings", temporary);
        assertArrayEquals(new String[]{"system.permissions"}, Allowlist.systemPackages(app));
    }

    @Test public void settingsOnlyResolveToTheSelectedExplicitActivity() {
        ComponentName target = activity("vendor.settings", Settings.ACTION_HOME_SETTINGS, null, a -> {});
        Intent chosen = new Intent(Settings.ACTION_HOME_SETTINGS);
        assertEquals(target.getPackageName(), Allowlist.adminPackage(app, chosen));
        assertEquals(target, chosen.getComponent());
        assertEquals(target.getPackageName(), Allowlist.adminPackage(app, chosen));
        Intent wrong = new Intent(Settings.ACTION_HOME_SETTINGS).setClassName("vendor.settings", "Other");
        assertThrows(IllegalArgumentException.class, () -> Allowlist.adminPackage(app, wrong));
        pm.clearIntentFilterForActivity(target);
        assertThrows(IllegalStateException.class, () -> Allowlist.adminPackage(app, chosen));
    }

    @Test public void imagePickersUseTheirOwnExactSystemComponents() {
        for (String action : List.of(PICK_IMAGES, Intent.ACTION_OPEN_DOCUMENT, PICK_FALLBACK)) {
            ComponentName target = activity("system.picker", action,
                    PICK_FALLBACK.equals(action) ? null : "image/*", a -> {});
            Intent request = new Intent(action).setType("image/*");
            assertEquals("system.picker", Allowlist.adminPackage(app, request));
            assertEquals(target, request.getComponent());
            assertEquals("image/*", request.getType());
        }
    }

    @Test public void anAdminOperationCannotBeReplacedWithAnotherExternalAction() {
        for (Intent intent : List.of(new Intent(Settings.ACTION_SETTINGS), new Intent(Intent.ACTION_VIEW),
                new Intent(Intent.ACTION_OPEN_DOCUMENT).setType("*/*"), new Intent(PICK_IMAGES).setType("video/*"),
                new Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS, Uri.parse("package:com.android.settings")))) {
            assertThrows(IllegalArgumentException.class, () -> Allowlist.adminPackage(app, intent));
            assertNull(intent.getComponent());
        }
    }

    @Test public void forwardsPrivateSuspendedAndCrossProfilePagesAreNotAdminTargets() {
        for (Consumer<ActivityInfo> change : List.<Consumer<ActivityInfo>>of(
                a -> a.applicationInfo.flags &= ~ApplicationInfo.FLAG_SYSTEM,
                a -> a.applicationInfo.flags |= ApplicationInfo.FLAG_SUSPENDED,
                a -> a.applicationInfo.uid = 1_010_044, a -> a.exported = false,
                a -> a.permission = "example.private.PERMISSION",
                a -> a.targetActivity = "vendor.IntentForwarderActivity",
                a -> a.targetActivity = "vendor.ResolverActivity")) {
            ComponentName target = activity("vendor.settings", Settings.ACTION_HOME_SETTINGS, null, change);
            Intent intent = new Intent(Settings.ACTION_HOME_SETTINGS).setComponent(target);
            assertThrows(IllegalStateException.class, () -> Allowlist.adminPackage(app, intent));
            pm.clearIntentFilterForActivity(target);
        }
    }
}
