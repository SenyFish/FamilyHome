package cn.home.family;

import android.content.ComponentName;
import android.content.Intent;

import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

import java.util.ArrayList;
import java.util.List;
import java.util.regex.Pattern;

import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 33)
public final class ForegroundGuardTest {
    private static final String SELF = "cn.home.family.qa";
    private static final String HOME = SELF + "/cn.home.family.HomeActivity";
    private static final String SETTINGS = "com.android.settings/.Settings$AccessibilitySettingsActivity";
    private static final String OUTSIDE = "example.browser/.Browser";
    private static final String PERMISSION = "com.android.permissioncontroller/.permission.ui.GrantPermissionsActivity";
    private static final String WECHAT = "com.tencent.mm/.plugin.voip.ui.VideoActivity";

    private final List<String> errors = new ArrayList<>();
    private final Device device = new Device();
    private ForegroundGuard guard;

    private static final class Device implements ForegroundGuard.Endpoint {
        int user = 10, reads, result, startedUser;
        boolean interactive = true, locked, unreadable, denied;
        ForegroundGuard.Focus focus;
        final List<Intent> starts = new ArrayList<>();

        @Override public boolean unlocked(int expected) {
            reads++;
            return interactive && !locked && expected == user;
        }

        @Override public ForegroundGuard.Focus focus() throws ReflectiveOperationException {
            if (unreadable) throw new ReflectiveOperationException("private component");
            return focus;
        }

        @Override public int start(Intent intent, int user) {
            if (denied) throw new SecurityException("private argument");
            startedUser = user;
            starts.add(intent);
            return result;
        }
    }

    @Before public void create() {
        guard = new ForegroundGuard(10, SELF, Allowlist.packages(SELF, "com.android.phone",
                "com.android.incallui", "com.android.server.telecom", "com.android.permissioncontroller",
                "com.android.cellbroadcastreceiver.module", "com.oplus.sos"), errors::add, device);
    }

    private static String line(String component) {
        return "[10," + component + ",topResumedActivityChanged]";
    }

    private void focus(String component, int user, int display, int type, boolean system) {
        device.focus = new ForegroundGuard.Focus(user, display, 4, type,
                ComponentName.unflattenFromString(component), system);
    }

    private void resume(String component) {
        focus(component, 10, 0, 1, false);
        guard.onEvent(line(component));
    }

    @Test public void onlyRawResumedComponentsForThisUserMatchTheSharedStream() {
        Pattern filter = Pattern.compile(ForegroundGuard.filter(10));
        assertTrue(filter.matcher(line(SETTINGS)).matches());
        assertTrue(filter.matcher(line(HOME)).matches());
        assertTrue(filter.matcher(line("example.app/com.example.ui.Main$Alias")).matches());
        for (String other : List.of("[0,example.browser/.Browser,foo]", "[100,example.browser/.Browser,foo]",
                "timestamp " + line(OUTSIDE), "[10,NULL,foo]", "[10,example.browser/.A]",
                "[10,5001,com.tencent.mm,41,NULL,0,Notification(channel=incoming)]",
                "[10|com.tencent.mm|41|null|10295,8,1292,1292,0,-1,-1,NULL]", "[10,,reason]")) {
            assertFalse(filter.matcher(other).matches());
            guard.onEvent(other);
        }
        guard.onEvent(null);
        assertEquals(0, device.reads);
        assertThrows(IllegalArgumentException.class, () -> ForegroundGuard.filter(-1));
    }

    @Test public void launcherAppsCallsAndSafetyDialogsNeedNoForegroundQueries() {
        for (String component : List.of(HOME, WECHAT, PERMISSION, "com.ss.android.ugc.aweme/.Home",
                "com.phoenix.read/.Video", "com.android.phone/.EmergencyDialer",
                "com.android.incallui/.PrivilegedInCallActivity", "com.oplus.sos/.Main",
                "com.android.server.telecom/.EmergencyCallActivity",
                "com.android.cellbroadcastreceiver.module/.CellBroadcastAlertDialog")) resume(component);
        assertEquals(0, device.reads);
        assertTrue(device.starts.isEmpty());
        assertTrue(errors.isEmpty());
    }

    @Test public void outsideActivityBringsExplicitHomeForwardWithoutClearingTasks() {
        resume("com.tencent.mm.lookalike/.Chat");
        assertEquals(1, device.starts.size());
        Intent home = device.starts.get(0);
        assertEquals(Intent.ACTION_MAIN, home.getAction());
        assertTrue(home.hasCategory(Intent.CATEGORY_HOME));
        assertEquals(new ComponentName(SELF, "cn.home.family.HomeActivity"), home.getComponent());
        assertEquals(Intent.FLAG_ACTIVITY_NEW_TASK, home.getFlags());
        assertEquals(10, device.startedUser);
        assertNull(home.getExtras());
        assertNull(home.getData());
        assertTrue(errors.isEmpty());
    }

    @Test public void staleEventsCannotDisplaceCallsOrAnotherForegroundActivity() {
        for (String component : List.of(WECHAT, "com.android.incallui/.PrivilegedInCallActivity",
                "example.browser/.Other", HOME)) {
            focus(component, 10, 0, 1, false);
            guard.onEvent(line(OUTSIDE));
        }
        device.focus = null;
        guard.onEvent(line(OUTSIDE));
        assertTrue(device.starts.isEmpty());
    }

    @Test public void switchingUserDisplayOrProfileCannotTriggerHome() {
        focus(OUTSIDE, 0, 0, 1, false);
        guard.onEvent(line(OUTSIDE));
        focus(OUTSIDE, 10, 2, 1, false);
        guard.onEvent(line(OUTSIDE));
        device.user = 0;
        resume(OUTSIDE);
        guard.recheck();
        assertTrue(device.starts.isEmpty());
    }

    @Test public void waitForUnlockAndRecheckTheActualTaskWithoutWaitingForMoreEvents() {
        device.interactive = false;
        resume(OUTSIDE);
        device.interactive = true;
        device.locked = true;
        resume(OUTSIDE);
        guard.recheck();
        assertTrue(device.starts.isEmpty());
        device.locked = false;
        guard.recheck();
        assertEquals(1, device.starts.size());
    }

    @Test public void overviewIsNotAGrantForTheWholeStockLauncher() {
        String stock = "com.android.launcher/.Launcher";
        focus(stock, 10, 0, 3, true);
        guard.onEvent(line(stock));
        focus("vendor.clock/.Dream", 10, 0, 5, true);
        guard.recheck();
        assertTrue(device.starts.isEmpty());
        focus(stock, 10, 0, 2, true);
        guard.onEvent(line(stock));
        assertEquals(1, device.starts.size());
        resume(HOME);
        focus("com.android.launcher/.Settings", 10, 0, 1, true);
        guard.recheck();
        assertEquals(2, device.starts.size());
    }

    @Test public void systemWindowsAreNotAnExemptionForOtherPreinstalledApplications() {
        for (String system : List.of("android/com.android.internal.app.ResolverActivity",
                "com.android.systemui/.MediaProjectionPermissionActivity")) {
            focus(system, 10, 0, 1, true);
            guard.onEvent(line(system));
        }
        assertTrue(device.starts.isEmpty());
        focus(SETTINGS, 10, 0, 1, true);
        guard.recheck();
        assertEquals(1, device.starts.size());
    }

    @Test public void temporaryPackageSurvivesPermissionUiButNotReturnToFamilyApp() {
        guard.admin("com.android.settings");
        resume(HOME); // Last pending event from the screen launching settings.
        resume(SETTINGS);
        resume(PERMISSION);
        resume(SETTINGS);
        assertTrue(device.starts.isEmpty());
        resume(WECHAT);
        resume(SETTINGS);
        assertEquals(1, device.starts.size());
        resume(HOME);
        guard.admin("com.android.settings");
        resume(SETTINGS);
        resume(HOME);
        resume(SETTINGS);
        assertEquals(2, device.starts.size());
    }

    @Test public void anAdminGrantDoesNotAllowExternalLinksAndCanBeRevokedExplicitly() {
        guard.admin("com.android.settings");
        resume(SETTINGS);
        resume(OUTSIDE);
        assertEquals(1, device.starts.size());
        resume(HOME);
        guard.admin("com.android.settings");
        guard.admin(null);
        resume(SETTINGS);
        assertEquals(2, device.starts.size());
    }

    @Test public void duplicateReportsOnlyReturnOnceButASecondVisitStillWorks() {
        for (int status : new int[]{0, 2, 3}) {
            device.result = status;
            resume(OUTSIDE);
            resume(OUTSIDE);
            resume(HOME);
        }
        assertEquals(3, device.starts.size());
        assertTrue(errors.isEmpty());
    }

    @Test public void aRapidReopenIsNotMistakenForADuplicateFromTheFirstVisit() {
        resume(OUTSIDE);
        // Home did resume, but the second launch is already focused by the time we drain the log.
        guard.onEvent(line(HOME));
        guard.onEvent(line(OUTSIDE));
        assertEquals(2, device.starts.size());
    }

    @Test public void aReturnToTheLauncherExpiresPermissionEvenWithQueuedEvents() {
        guard.admin("com.android.settings");
        resume(SETTINGS);
        guard.onEvent(line(HOME));
        guard.onEvent(line(SETTINGS));
        assertEquals(1, device.starts.size());
    }

    @Test public void failuresAreReportedWithoutActivityNamesOrUnderlyingSensitiveText() {
        device.unreadable = true;
        resume(OUTSIDE);
        device.unreadable = false;
        device.denied = true;
        resume(OUTSIDE);
        device.denied = false;
        device.result = 102;
        resume(OUTSIDE);
        assertEquals(3, errors.size());
        for (String error : errors) {
            assertTrue(error.startsWith("GUARD_ERROR "));
            assertFalse(error.contains("private"));
            assertFalse(error.contains("browser"));
        }
        assertTrue(errors.get(2).contains("102"));
        device.result = 0;
        resume(OUTSIDE);
        assertEquals(2, device.starts.size());
    }

    @Test public void closingForStockHomeDropsAllLaterActivityEventsAndRechecks() {
        guard.close();
        guard.close();
        guard.admin("com.android.settings");
        resume(OUTSIDE);
        resume("com.android.launcher/.Launcher");
        guard.recheck();
        assertTrue(device.starts.isEmpty());
        assertEquals(0, device.reads);
        assertTrue(errors.isEmpty());
    }
}
