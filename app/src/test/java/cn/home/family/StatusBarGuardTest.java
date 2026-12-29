package cn.home.family;

import org.junit.Test;
import java.util.ArrayList;
import java.util.List;
import static org.junit.Assert.*;

/** Isolate the per-token protocol from system-wide flags and Root. */
public final class StatusBarGuardTest {
    private static final class Bar implements StatusBarGuard.Endpoint {
        final List<String> writes = new ArrayList<>();
        int[] current = {0, 0};
        int reads;
        int failGroup = -1;
        boolean ignoreWrites;
        boolean failRead;

        @Override public void write(int group, int flags) {
            writes.add(group + "=" + Integer.toHexString(flags));
            if (!ignoreWrites) current[group] = flags;
            if (group == failGroup) {
                failGroup = -1;
                throw new IllegalStateException("reply " + group);
            }
        }

        @Override public int[] read() {
            reads++;
            if (failRead) throw new IllegalStateException("read");
            return current == null ? null : current.clone();
        }
    }

    @Test public void shadeAndRecentsCanChangeIndependentlyWithoutTouchingAlertsOrHome() {
        Bar bar = new Bar();
        try (StatusBarGuard guard = new StatusBarGuard(bar)) {
            guard.apply(true, true);
            assertArrayEquals(new int[]{0x01010000, 5}, bar.current);
            guard.apply(true, false);
            assertArrayEquals(new int[]{0x00010000, 5}, bar.current);
            guard.apply(false, true);
            assertArrayEquals(new int[]{0x01000000, 0}, bar.current);
            guard.apply(false, false);
            assertArrayEquals(new int[]{0, 0}, bar.current);
            guard.apply(true, true);
        }
        assertArrayEquals(new int[]{0, 0}, bar.current);
        assertEquals(List.of("0=1010000", "1=5", "0=10000", "0=1000000", "1=0",
                "0=0", "0=1010000", "1=5", "0=0", "1=0"), bar.writes);
    }

    @Test public void unchangedRequestsStillReadBackAndCloseIsFinal() {
        Bar bar = new Bar();
        StatusBarGuard guard = new StatusBarGuard(bar);
        guard.apply(false, true);
        int reads = bar.reads;
        guard.apply(false, true);
        assertEquals(reads + 1, bar.reads);
        guard.close();
        guard.close();
        assertThrows(IllegalStateException.class, () -> guard.apply(true, true));
        assertEquals(List.of("0=1000000", "0=0"), bar.writes);
    }

    @Test public void refusesInvalidUserOrUnknownInitialTokenWithoutModifyingIt() {
        assertThrows(IllegalArgumentException.class, () -> StatusBarGuard.open(-1));
        for (int[] bad : new int[][]{null, {}, {0}, {0, 0, 0}, {0, 5}, {0x01000000, 0}}) {
            Bar bar = new Bar();
            bar.current = bad;
            assertThrows(IllegalStateException.class, () -> new StatusBarGuard(bar));
            assertTrue(bar.writes.isEmpty());
        }
    }

    @Test public void lostReplyAfterPartialWriteReleasesAllPossiblyAppliedGroups() {
        for (int i = 0; i < 2; i++) {
            Bar bar = new Bar();
            StatusBarGuard guard = new StatusBarGuard(bar);
            bar.failGroup = i;
            Exception failed = assertThrows(IllegalStateException.class, () -> guard.apply(true, true));
            assertEquals("reply " + i, failed.getMessage());
            assertArrayEquals(new int[]{0, 0}, bar.current);
            assertThrows(IllegalStateException.class, () -> guard.apply(true, true));
        }
    }

    @Test public void ignoredWriteAndLostTokenNeverReportSuccess() {
        Bar bar = new Bar();
        StatusBarGuard first = new StatusBarGuard(bar);
        bar.ignoreWrites = true;
        assertThrows(IllegalStateException.class, () -> first.apply(true, true));
        bar.ignoreWrites = false;
        StatusBarGuard second = new StatusBarGuard(bar);
        second.apply(true, true);
        bar.current[0] = 0;
        assertThrows(IllegalStateException.class, () -> second.apply(true, true));
        assertArrayEquals(new int[]{0, 0}, bar.current);
    }

    @Test public void unreadableServiceStillReceivesBothReleaseRequests() {
        Bar bar = new Bar();
        StatusBarGuard guard = new StatusBarGuard(bar);
        bar.failRead = true;
        Exception failed = assertThrows(IllegalStateException.class, () -> guard.apply(true, true));
        assertEquals("read", failed.getMessage());
        assertEquals("read", failed.getSuppressed()[0].getMessage());
        assertArrayEquals(new int[]{0, 0}, bar.current);
    }

    @Test public void failedFirstReleaseDoesNotSkipTheSecondOrPermitReuse() {
        Bar bar = new Bar();
        StatusBarGuard guard = new StatusBarGuard(bar);
        guard.apply(true, true);
        bar.failGroup = 0;
        Exception failed = assertThrows(IllegalStateException.class, guard::close);
        assertEquals("reply 0", failed.getMessage());
        assertArrayEquals(new int[]{0, 0}, bar.current);
        assertThrows(IllegalStateException.class, () -> guard.apply(true, true));
    }

    @Test public void unconfirmedReleaseIsAnError() {
        Bar bar = new Bar();
        StatusBarGuard guard = new StatusBarGuard(bar);
        guard.apply(true, true);
        bar.ignoreWrites = true;
        assertThrows(IllegalStateException.class, guard::close);
    }
}
