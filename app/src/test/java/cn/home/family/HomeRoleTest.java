package cn.home.family;

import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.pm.ActivityInfo;
import android.content.pm.ApplicationInfo;
import android.content.pm.LauncherApps;
import android.content.pm.PackageInfo;
import android.content.pm.ResolveInfo;
import android.os.Process;

import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import org.robolectric.shadows.ShadowPackageManager;

import java.util.List;
import static org.junit.Assert.*;
import static org.robolectric.Shadows.shadowOf;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 33, qualifiers = "zh-rCN", application = android.app.Application.class)
public final class HomeRoleTest {
    private Context app;
    private ShadowPackageManager pm;
    private ComponentName family, stock;
    private final HomeRole.Command forbidden = script -> fail("unexpected Root command");

    @Before public void setup() throws Exception {
        app = RuntimeEnvironment.getApplication();
        pm = shadowOf(app.getPackageManager());
        family = new ComponentName(app.getPackageName(), "cn.home.family.HomeActivity");
        stock = install("com.android.launcher", true, Process.myUid());
        select(family);
    }

    private ComponentName install(String pkg, boolean system, int uid) {
        ApplicationInfo application = new ApplicationInfo();
        application.packageName = pkg;
        application.uid = uid;
        application.flags = ApplicationInfo.FLAG_INSTALLED | (system ? ApplicationInfo.FLAG_SYSTEM : 0);
        application.enabled = true;
        PackageInfo entry = new PackageInfo();
        entry.packageName = pkg;
        entry.applicationInfo = application;
        pm.installPackage(entry);
        ActivityInfo launcher = new ActivityInfo();
        launcher.applicationInfo = application;
        launcher.name = pkg + ".Launcher";
        launcher.packageName = pkg;
        launcher.enabled = launcher.exported = true;
        pm.addOrUpdateActivity(launcher);
        ComponentName id = new ComponentName(pkg, launcher.name);
        IntentFilter filter = new IntentFilter(Intent.ACTION_MAIN);
        filter.addCategory(Intent.CATEGORY_HOME);
        filter.addCategory(Intent.CATEGORY_DEFAULT);
        pm.addIntentFilterForActivity(id, filter);
        return id;
    }

    private void select(ComponentName id) throws Exception {
        ResolveInfo result = new ResolveInfo();
        result.activityInfo = app.getPackageManager().getActivityInfo(id, 0);
        result.priority = 100;
        result.isDefault = true;
        pm.setResolveInfosForIntent(new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME),
                List.of(result));
    }

    @Test public void eitherDirectionNeedsTheExpectedCurrentRoleAndARealSystemHome() {
        assertEquals(family, HomeRole.current(app));
        assertThrows(IllegalStateException.class, () -> HomeRole.change(app, stock, family, forbidden));
        for (ComponentName invalid : new ComponentName[]{
                install("example.thirdparty", false, Process.myUid()),
                install("example.otheruser", true, 1_010_044),
                new ComponentName("com.android.launcher", "com.android.launcher.NotHome")}) {
            assertThrows(IllegalStateException.class, () -> HomeRole.change(app, family, invalid, forbidden));
        }
        assertThrows(IllegalArgumentException.class, () -> HomeRole.change(app, family, family, forbidden));
        assertThrows(IllegalArgumentException.class, () -> HomeRole.change(app, stock, stock, forbidden));
        assertThrows(IllegalArgumentException.class, () -> HomeRole.change(app, null, stock, forbidden));
    }

    @Test public void changesOnlyBetweenExactHomesAndChecksShortcutHostOnReturn() throws Exception {
        LauncherApps launcher = app.getSystemService(LauncherApps.class);
        shadowOf(launcher).setHasShortcutHostPermission(false);
        HomeRole.change(app, family, stock, script -> select(stock));
        assertEquals(stock, HomeRole.current(app));
        IllegalStateException late = assertThrows(IllegalStateException.class,
                () -> HomeRole.change(app, stock, family, script -> select(family)));
        assertTrue(late.getMessage().contains("快捷方式"));
        assertEquals(family, HomeRole.current(app));
        select(stock);
        shadowOf(launcher).setHasShortcutHostPermission(true);
        HomeRole.change(app, stock, family, script -> select(family));
        assertEquals(family, HomeRole.current(app));
    }

    @Test public void commandSuccessDoesNotProveActualRoutingAndErrorsNeverTriggerAnotherWrite() throws Exception {
        ComponentName other = install("org.vendor.launcher", true, Process.myUid());
        int[] writes = {0};
        assertThrows(IllegalStateException.class, () -> HomeRole.change(app, family, stock, script -> {
            writes[0]++;
            select(other);
        }));
        assertEquals(other, HomeRole.current(app));
        select(family);
        assertThrows(IllegalStateException.class, () -> HomeRole.change(app, family, stock, script -> {
            writes[0]++;
            select(stock);
            throw new IllegalStateException("lost reply");
        }));
        assertEquals(stock, HomeRole.current(app));
        assertEquals(2, writes[0]);
    }

    @Test public void activeUserAndSourceAreVerifiedBeforeTheOnlyRoleWrite() {
        ComponentName qa = new ComponentName("cn.home.family.qa", "cn.home.family.HomeActivity");
        String command = HomeRole.script(10, stock, qa);
        String write = "/system/bin/cmd package set-home-activity --user 10 'cn.home.family.qa/cn.home.family.HomeActivity'";
        assertTrue(command.contains(write));
        assertEquals(command.indexOf(write), command.lastIndexOf(write));
        assertTrue(command.contains("get-current-user </dev/null)\" = '10'"));
        assertTrue(command.contains("resolve-activity --brief --user 10"));
        assertTrue(command.indexOf("'com.android.launcher/.Launcher'") < command.indexOf(write));
        assertTrue(command.lastIndexOf("read_home") > command.indexOf(write));
        assertTrue(command.indexOf("echo FH_HOME_OK") > command.lastIndexOf("read_home"));
        assertEquals(List.of("su", "-c", command), HomeRole.shell(command).command());
        assertFalse(command.contains("disable-user"));
        assertFalse(command.contains("force-stop"));
    }

    @Test public void componentStringsAreNeverTreatedAsShellExpressions() {
        for (String bad : new String[]{"a.b\n", "a.b;id", "a.b '", "a/b", "a.$(id)", "a.b --user 9"}) {
            assertThrows(IllegalArgumentException.class,
                    () -> HomeRole.script(0, family, new ComponentName("a.b", bad)));
            assertThrows(IllegalArgumentException.class,
                    () -> HomeRole.script(0, new ComponentName(bad, "a.b.Launcher"), stock));
        }
        assertThrows(IllegalArgumentException.class, () -> HomeRole.script(-1, stock, family));
        ComponentName nested = new ComponentName("a.b", "a.b.Launcher$Home");
        assertTrue(HomeRole.script(0, family, nested).contains("'a.b/a.b.Launcher$Home'"));
    }
}
