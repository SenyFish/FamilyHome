package cn.home.family;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.ComponentName;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.pm.ActivityInfo;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageInfo;
import android.os.Process;
import android.provider.Settings;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.annotation.Config;
import org.robolectric.shadows.ShadowPackageManager;
import org.robolectric.shadows.ShadowToast;

import java.util.function.Consumer;

import static org.junit.Assert.*;
import static org.robolectric.Shadows.shadowOf;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 33, qualifiers = "zh-rCN")
public final class StockHomeTest {
    private ActivityController<Activity> owner;
    private Activity activity;
    private ShadowPackageManager pm;
    private AlertDialog chooser;

    @Before public void setUp() {
        owner = Robolectric.buildActivity(Activity.class).setup();
        activity = owner.get();
        pm = shadowOf(activity.getPackageManager());
    }

    @After public void tearDown() {
        if (chooser != null) chooser.dismiss();
        owner.close();
    }

    private ComponentName install(String pkg, String name, boolean home, Consumer<ActivityInfo> modify) {
        ApplicationInfo app = new ApplicationInfo();
        app.packageName = pkg;
        app.uid = Process.myUid();
        app.flags = ApplicationInfo.FLAG_SYSTEM | ApplicationInfo.FLAG_INSTALLED;
        app.enabled = true;
        ActivityInfo info = new ActivityInfo();
        info.applicationInfo = app;
        info.name = pkg + "." + name;
        info.packageName = pkg;
        info.nonLocalizedLabel = "系统桌面";
        info.enabled = info.exported = true;
        modify.accept(info);
        PackageInfo entry = new PackageInfo();
        entry.packageName = pkg;
        entry.applicationInfo = app;
        pm.installPackage(entry);
        pm.addOrUpdateActivity(info);
        ComponentName component = new ComponentName(pkg, info.name);
        IntentFilter filter = new IntentFilter(home ? Intent.ACTION_MAIN : Settings.ACTION_HOME_SETTINGS);
        if (home) filter.addCategory(Intent.CATEGORY_HOME);
        filter.addCategory(Intent.CATEGORY_DEFAULT);
        pm.addIntentFilterForActivity(component, filter);
        return component;
    }

    private ComponentName home(String pkg) {
        return install(pkg, "Launcher", true, a -> {});
    }

    private void open() {
        StockHome.open(activity, dialog -> chooser = dialog, activity::startActivity);
    }

    private Intent next() { return shadowOf(activity).getNextStartedActivity(); }

    @Test public void soleSystemHomeGetsAnExplicitOneTimeLaunch() {
        ComponentName expected = home("com.android.launcher");
        open();
        assertNull(chooser);
        Intent launched = next();
        assertNotNull(launched);
        assertEquals(expected, launched.getComponent());
        assertEquals(Intent.ACTION_MAIN, launched.getAction());
        assertTrue(launched.hasCategory(Intent.CATEGORY_HOME));
        assertEquals(Intent.FLAG_ACTIVITY_NEW_TASK, launched.getFlags());
        assertNull(launched.getData());
        assertNull(launched.getExtras());
        assertNull(next());
    }

    @Test public void userInstalledDisabledSuspendedPrivateAndOtherProfileHomesAreRejected() {
        install("com.android.launcher", "Launcher", true, a -> a.applicationInfo.flags &= ~ApplicationInfo.FLAG_SYSTEM);
        install("example.privatehome", "Launcher", true, a -> a.exported = false);
        install("example.disabled", "Launcher", true, a -> a.enabled = false);
        install("example.suspended", "Launcher", true, a -> a.applicationInfo.flags |= ApplicationInfo.FLAG_SUSPENDED);
        install("example.profile", "Launcher", true, a -> a.applicationInfo.uid = 1_010_044);
        install("example.protected", "Launcher", true, a -> a.permission = "example.private.PERMISSION");
        open();
        assertNull(next());
        assertNull(chooser);
        assertTrue(ShadowToast.getTextOfLatestToast().contains("没有可打开"));
    }

    @Test public void bootPlaceholderResolverAndForwardingAliasesAreNotHomes() {
        home("com.android.settings");
        install("example.boot", "FallbackHome", true, a -> {});
        install("example.resolver", "ResolverActivity", true, a -> {});
        install("example.forward", "Alias", true, a -> a.targetActivity = "android.IntentForwarderActivity");
        ComponentName expected = home("org.vendor.launcher");
        open();
        assertNull(chooser);
        assertEquals(expected, next().getComponent());
    }

    @Test public void multipleSystemHomesRequireAnExplicitSelectionEvenOnOppo() {
        ComponentName second = home("aaa.launcher");
        home("com.android.launcher");
        open();
        assertNull(next());
        assertNotNull(chooser);
        assertTrue(chooser.isShowing());
        assertTrue(chooser.getListView().getItemAtPosition(0).toString().contains("com.android.launcher"));
        shadowOf(chooser).clickOnItem(1);
        assertEquals(second, next().getComponent());
        assertNull(next());
    }

    @Test public void staleHomeSelectionCannotFallThroughToAnotherLauncher() {
        ComponentName chosen = home("com.android.launcher");
        home("org.vendor.launcher");
        open();
        assertNotNull(chooser);
        pm.clearIntentFilterForActivity(chosen);
        shadowOf(chooser).clickOnItem(0);
        assertNull(next());
        assertTrue(ShadowToast.getTextOfLatestToast().contains("不可用"));
    }

    @Test public void cancellingTheDialogLaunchesNothing() {
        home("org.vendor.one");
        home("org.vendor.two");
        open();
        chooser.cancel();
        assertNull(next());
    }

    @Test public void chooseHomeOnlyOpensTheSystemSelectionPage() {
        ComponentName target = install("com.android.settings", "HomeSettings", false, a -> {});
        StockHome.chooseHome(activity, activity::startActivity);
        Intent launched = next();
        assertNotNull(launched);
        assertEquals(target, launched.getComponent());
        assertEquals(Settings.ACTION_HOME_SETTINGS, launched.getAction());
        assertNull(launched.getExtras());
        assertNull(next());
    }

    @Test public void noImplicitSettingsLaunchWhenNoTrustedSettingsPageExists() {
        install("example.fake", "Settings", false, a -> a.applicationInfo.flags &= ~ApplicationInfo.FLAG_SYSTEM);
        StockHome.chooseHome(activity, activity::startActivity);
        assertNull(next());
        assertTrue(ShadowToast.getTextOfLatestToast().contains("设置入口"));
    }
}
