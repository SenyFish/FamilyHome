package cn.home.family;

import org.junit.Test;

import static cn.home.family.InstallLock.State;
import static org.junit.Assert.*;

/** Pure JVM tests of the generated command and transaction. No device or su is used. */
public final class InstallLockTest {
    private static final class Policy implements InstallLock.Policy {
        boolean locked, ours, unreadable, cannotMark;
        int checks, rootSessions, writes;
        Runnable atPrompt = () -> {};
        Runnable afterWrite = () -> {};
        int rejectCheck;
        boolean ignoreCommand;

        @Override public boolean restricted() {
            if (unreadable) throw new SecurityException();
            return locked;
        }

        @Override public boolean marked() { return ours; }
        @Override public void mark(boolean value) {
            if (cannotMark) throw new IllegalStateException("记录失败");
            ours = value;
        }
        @Override public void checkApps() {
            if (++checks == rejectCheck) throw new IllegalStateException("应用不可用");
        }
        @Override public void run(boolean lock, Runnable beforeWrite) {
            rootSessions++;
            atPrompt.run();
            beforeWrite.run();
            assertTrue("An interrupted operation must remain recoverable", ours);
            writes++;
            if (!ignoreCommand) locked = lock;
            afterWrite.run();
        }
    }

    @Test public void shellWritesExactlyOneSettingForTheCurrentUser() {
        String on = InstallLock.script(10, true);
        String off = InstallLock.script(0, false);
        assertTrue(on.endsWith("exec /system/bin/pm set-user-restriction --user 10 no_install_apps 1"));
        assertTrue(off.endsWith("exec /system/bin/pm set-user-restriction --user 0 no_install_apps 0"));
        assertEquals(on.indexOf("set-user-restriction"), on.lastIndexOf("set-user-restriction"));
        assertFalse(on.contains("--user 0"));
        assertTrue(on.indexOf("/system/bin/pm help") < on.indexOf("read -r answer"));
        assertTrue(on.indexOf("read -r answer") < on.lastIndexOf("am get-current-user"));
        assertTrue(on.indexOf("am get-current-user") < on.indexOf("read -r answer"));
        assertTrue(on.lastIndexOf("am get-current-user") < on.indexOf("set-user-restriction"));
        assertThrows(IllegalArgumentException.class, () -> InstallLock.script(-1, true));
    }

    @Test public void onlyAcceptsHelpWithUserAndBothRestrictionArguments() {
        assertTrue(InstallLock.supportsCommand("  set-user-restriction [--user USER_ID] RESTRICTION VALUE"));
        assertTrue(InstallLock.supportsCommand("pm set-user-restriction --user ID KEY 0|1"));
        assertFalse(InstallLock.supportsCommand("  get-user-restriction [--user USER_ID] KEY"));
        assertFalse(InstallLock.supportsCommand("set-user-restriction KEY VALUE"));
        assertFalse(InstallLock.supportsCommand("set-user-restriction [--user USER_ID] KEY"));
        assertFalse(InstallLock.supportsCommand("Unknown command: set-user-restriction --user ID KEY VAL"));
    }

    @Test public void readOnlyStatesAndUnownedRestrictionsNeverRequestRoot() {
        Policy p = new Policy();
        assertEquals(State.OPEN, InstallLock.inspect(p));
        p.locked = true;
        assertEquals(State.OTHER_LOCK, InstallLock.inspect(p));
        assertThrows(IllegalStateException.class, () -> InstallLock.update(p, false));
        assertThrows(IllegalStateException.class, () -> InstallLock.update(p, true));
        assertFalse(p.ours);
        p.ours = true;
        assertEquals(State.OUR_LOCK, InstallLock.inspect(p));
        p.unreadable = true;
        assertEquals(State.UNKNOWN, InstallLock.inspect(p));
        assertThrows(IllegalStateException.class, () -> InstallLock.update(p, false));
        assertTrue(p.ours);
        assertEquals(0, p.rootSessions);
    }

    @Test public void lockAndMaintenanceAreIdempotentAndUnlockNeverRequiresApps() throws Exception {
        Policy p = new Policy();
        InstallLock.update(p, true);
        assertEquals(State.OUR_LOCK, InstallLock.inspect(p));
        InstallLock.update(p, true);
        assertEquals(1, p.writes);
        assertEquals(2, p.checks);
        p.rejectCheck = 3;
        InstallLock.update(p, false);
        assertEquals(State.OPEN, InstallLock.inspect(p));
        assertFalse(p.ours);
        InstallLock.update(p, false);
        assertEquals(2, p.writes);
        assertEquals(2, p.rootSessions);
        assertEquals(2, p.checks);
    }

    @Test public void appsMustBeAvailableBothBeforeAndAfterAuthorization() {
        for (int check : new int[]{1, 2}) {
            Policy p = new Policy();
            p.rejectCheck = check;
            assertThrows(IllegalStateException.class, () -> InstallLock.update(p, true));
            assertEquals(check - 1, p.rootSessions);
            assertFalse(p.ours);
            assertEquals(0, p.writes);
        }
    }

    @Test public void concurrentExternalPolicyDoesNotBecomeOurs() {
        Policy p = new Policy();
        p.ours = true; // stale record from a previous external reset
        p.atPrompt = () -> p.locked = true;
        assertThrows(IllegalStateException.class, () -> InstallLock.update(p, true));
        assertEquals(State.OTHER_LOCK, InstallLock.inspect(p));
        assertEquals(0, p.writes);
    }

    @Test public void failedAuthorizationAndFailedJournalNeverSubmit() {
        Policy denied = new Policy();
        denied.atPrompt = () -> { throw new IllegalStateException("Root 被拒绝"); };
        assertThrows(IllegalStateException.class, () -> InstallLock.update(denied, true));
        assertFalse(denied.ours);
        assertEquals(0, denied.writes);
        Policy unwritable = new Policy();
        unwritable.cannotMark = true;
        assertThrows(IllegalStateException.class, () -> InstallLock.update(unwritable, true));
        assertEquals(0, unwritable.writes);
    }

    @Test public void zeroExitWithoutEffectiveChangeIsAnErrorBothWays() {
        Policy p = new Policy();
        p.ignoreCommand = true;
        assertThrows(IllegalStateException.class, () -> InstallLock.update(p, true));
        assertFalse(p.ours);
        p.ours = p.locked = true;
        assertThrows(IllegalStateException.class, () -> InstallLock.update(p, false));
        assertEquals(State.OUR_LOCK, InstallLock.inspect(p));
    }

    @Test public void failedReadbackIsVisibleAndAllowsLaterMaintenance() throws Exception {
        Policy p = new Policy();
        p.afterWrite = () -> p.unreadable = true;
        assertThrows(IllegalStateException.class, () -> InstallLock.update(p, true));
        assertEquals(State.UNKNOWN, InstallLock.inspect(p));
        p.afterWrite = () -> {};
        p.unreadable = false;
        assertEquals(State.OUR_LOCK, InstallLock.inspect(p));
        InstallLock.update(p, false);
        assertEquals(State.OPEN, InstallLock.inspect(p));
    }

    @Test public void shellDeathAfterMutationDoesNotStrandAnActiveLock() throws Exception {
        Policy p = new Policy();
        p.afterWrite = () -> { throw new IllegalStateException("su 中断"); };
        assertThrows(IllegalStateException.class, () -> InstallLock.update(p, true));
        assertEquals(State.OUR_LOCK, InstallLock.inspect(p));
        assertThrows(IllegalStateException.class, () -> InstallLock.update(p, false));
        assertFalse(p.ours);
        assertEquals(State.OPEN, InstallLock.inspect(p));
    }
}
