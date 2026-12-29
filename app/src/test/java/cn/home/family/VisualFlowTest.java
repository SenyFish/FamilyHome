package cn.home.family;

import static cn.home.family.CallFlow.ENTRY_STABLE_MS;
import static cn.home.family.CallFlow.OPEN_MS;
import static cn.home.family.CallFlow.STABLE_MS;
import static cn.home.family.CallFlow.STEP_MS;
import static cn.home.family.VisualFlow.Action.*;
import static org.junit.Assert.*;

import cn.home.family.VisualFlow.Action;
import cn.home.family.VisualFlow.Kind;
import cn.home.family.VisualFlow.Phase;
import cn.home.family.VisualFlow.Step;
import cn.home.family.VisualFlow.Spacing;
import cn.home.family.VisualFlow.View;
import java.util.ArrayList;
import java.util.List;
import org.junit.Test;

/** Synthetic observations and a manual monotonic clock. No screen capture or input dispatch. */
public class VisualFlowTest {
    private static final long START = 4_500_000_000L;
    private static final int CHAT = 11, DIALOG = 20;
    private static final View PLUS = View.target(Kind.PLUS, CHAT, 1015, 2160);
    private static final View TILE = View.target(Kind.TILE, CHAT, 662, 1640);
    private static final View GAP = View.missing("菜单未完整显示");
    private static final View WRONG = View.mismatch("联系人不一致");
    private static final boolean[] FLAGS = {false, true};

    private static View sheet(int window) {
        return new View(Kind.OPTIONS, window, 570, 1796, new Spacing(3, 179, 206), "");
    }

    private static final class Trial {
        final VisualFlow flow;
        final List<Action> commands = new ArrayList<>();
        long now = START;

        Trial(boolean rehearsal) {
            flow = new VisualFlow(rehearsal, now);
            assertEquals(Phase.CHAT, flow.phase());
        }

        Step expect(long elapsed, View view, Action action) {
            return expect(elapsed, view, action, 0);
        }

        Step expect(long elapsed, View view, Action action, long frameMs) {
            now += elapsed;
            Step s = flow.advance(now, view, frameMs);
            assertEquals(action, s.action());
            assertEquals(action == VIDEO, s.last());
            if (action == EXPAND || action == OPEN || s.last()) {
                commands.add(action);
                assertEquals(view.x(), s.x());
                assertEquals(view.y(), s.y());
            } else {
                assertEquals(0, s.x());
                assertEquals(0, s.y());
            }
            if (action == ERROR || action == REHEARSED || s.last()) {
                assertEquals(Phase.DONE, flow.phase());
                assertFalse(s.message().isBlank());
            }
            return s;
        }

        void stable(View view, Action action, Phase next) {
            Phase before = flow.phase();
            long delay = before == Phase.CHAT ? ENTRY_STABLE_MS : STABLE_MS;
            expect(0, view, WAIT);
            expect(delay - 1, view, WAIT);
            assertEquals(before, flow.phase());
            expect(1, view, action);
            assertEquals(next, flow.phase());
        }

        void expand() {
            stable(PLUS, EXPAND, Phase.PANEL);
        }

        void open() {
            expand();
            stable(TILE, OPEN, Phase.CHOICES);
        }

        void assertStopped(Action... expectedCommands) {
            assertEquals(Phase.DONE, flow.phase());
            expect(0, sheet(CHAT), WAIT);
            expect(STABLE_MS, sheet(CHAT), WAIT);
            expect(STABLE_MS, sheet(DIALOG), WAIT);
            expect(STABLE_MS, sheet(DIALOG), WAIT);
            expect(OPEN_MS, PLUS, WAIT);
            expect(ENTRY_STABLE_MS, PLUS, WAIT);
            assertEquals(Phase.DONE, flow.phase());
            assertEquals(List.of(expectedCommands), commands);
        }
    }

    @Test public void rehearsalNeverSelectsVideoInEitherWindow() {
        for (int window : new int[]{CHAT, DIALOG}) {
            Trial t = new Trial(true);
            t.open();
            t.stable(sheet(window), REHEARSED, Phase.DONE);
            t.assertStopped(EXPAND, OPEN);
        }
    }

    @Test public void liveSelectsOnlyVideoExactlyOnceInEitherWindow() {
        for (int window : new int[]{CHAT, DIALOG}) {
            Trial t = new Trial(false);
            t.open();
            t.stable(sheet(window), VIDEO, Phase.DONE);
            t.assertStopped(EXPAND, OPEN, VIDEO);
        }
    }

    @Test public void alreadyExpandedPanelUsesEntryDelayAndNeverTogglesPlus() {
        for (boolean rehearsal : FLAGS) {
            Trial t = new Trial(rehearsal);
            t.stable(TILE, OPEN, Phase.CHOICES);
            t.stable(sheet(DIALOG), rehearsal ? REHEARSED : VIDEO, Phase.DONE);
            if (rehearsal) t.assertStopped(OPEN);
            else t.assertStopped(OPEN, VIDEO);
        }
    }

    @Test public void preexistingOrOutOfOrderSheetIsRejected() {
        for (boolean expanded : FLAGS) {
            Trial t = new Trial(false);
            if (expanded) t.expand();
            t.expect(1, sheet(CHAT), ERROR);
            if (expanded) t.assertStopped(EXPAND);
            else t.assertStopped();
        }
    }

    @Test public void staleObservationsCannotRepeatPriorActionsOrSkipSteps() {
        Trial t = new Trial(false);
        t.expand();
        t.expect(1, PLUS, WAIT);
        t.expect(ENTRY_STABLE_MS, PLUS, WAIT);
        t.stable(TILE, OPEN, Phase.CHOICES);
        t.expect(1, TILE, WAIT);
        t.expect(STABLE_MS, TILE, WAIT);
        t.expect(STABLE_MS, PLUS, WAIT);
        t.stable(sheet(CHAT), VIDEO, Phase.DONE);
        t.assertStopped(EXPAND, OPEN, VIDEO);
    }

    @Test public void identityMismatchIsTerminalEvenAfterOneGoodFrameAtEveryStage() {
        for (boolean rehearsal : FLAGS) {
            Trial chat = new Trial(rehearsal);
            chat.expect(0, PLUS, WAIT);
            assertEquals(WRONG.reason(), chat.expect(ENTRY_STABLE_MS, WRONG, ERROR).message());
            chat.assertStopped();

            Trial panel = new Trial(rehearsal);
            panel.expand();
            panel.expect(0, TILE, WAIT);
            assertEquals(WRONG.reason(), panel.expect(STABLE_MS, WRONG, ERROR).message());
            panel.assertStopped(EXPAND);

            Trial dialog = new Trial(rehearsal);
            dialog.open();
            dialog.expect(0, sheet(DIALOG), WAIT);
            assertEquals(WRONG.reason(), dialog.expect(STABLE_MS, WRONG, ERROR).message());
            dialog.assertStopped(EXPAND, OPEN);
        }
    }

    @Test public void missingOrChangedChatWindowStopsBeforeInput() {
        Trial missing = new Trial(false);
        missing.expect(0, View.target(Kind.PLUS, -1, PLUS.x(), PLUS.y()), ERROR);
        missing.assertStopped();

        Trial start = new Trial(false);
        start.expect(0, PLUS, WAIT);
        start.expect(ENTRY_STABLE_MS, View.target(Kind.PLUS, 12, PLUS.x(), PLUS.y()), ERROR);
        start.assertStopped();

        Trial panel = new Trial(false);
        panel.expand();
        panel.expect(0, GAP, WAIT);
        panel.expect(STABLE_MS, View.target(Kind.TILE, 12, TILE.x(), TILE.y()), ERROR);
        panel.assertStopped(EXPAND);

        Trial dialog = new Trial(false);
        dialog.open();
        dialog.expect(0, sheet(-1), ERROR);
        dialog.assertStopped(EXPAND, OPEN);
    }

    @Test public void firstSheetWindowRemainsBoundAcrossMissingFrames() {
        for (int first : new int[]{CHAT, DIALOG}) for (boolean gap : FLAGS) {
            Trial t = new Trial(false);
            t.open();
            t.expect(0, sheet(first), WAIT);
            if (gap) t.expect(1, GAP, WAIT);
            t.expect(STABLE_MS, sheet(first == CHAT ? DIALOG : CHAT), ERROR);
            t.assertStopped(EXPAND, OPEN);
        }
    }

    @Test public void missingFrameRestartsStabilityEvenWithIdenticalWindowAndCoordinates() {
        Trial t = new Trial(false);
        t.expect(0, PLUS, WAIT);
        t.expect(ENTRY_STABLE_MS, GAP, WAIT);
        t.expand();
        t.expect(0, TILE, WAIT);
        t.expect(STABLE_MS, GAP, WAIT);
        t.stable(TILE, OPEN, Phase.CHOICES);
        t.expect(0, sheet(DIALOG), WAIT);
        t.expect(STABLE_MS, GAP, WAIT);
        t.stable(sheet(DIALOG), VIDEO, Phase.DONE);
        t.assertStopped(EXPAND, OPEN, VIDEO);
    }

    @Test public void staleFramesCannotAuthorizeOrAdvanceAndRequireFreshStability() {
        for (boolean rehearsal : FLAGS) {
            Trial t = new Trial(rehearsal);
            t.expect(1_461, PLUS, WAIT, 1_461);
            t.expect(1_268, PLUS, WAIT, 1_268);
            t.expect(1_301, PLUS, WAIT, 1_301);
            assertEquals(Phase.CHAT, t.flow.phase());
            t.expect(1_300, PLUS, WAIT, 1_300);
            t.expect(1_300, PLUS, EXPAND, 1_300);
            t.expect(400, TILE, WAIT, 400);
            t.expect(1_301, TILE, WAIT, 1_301);
            assertEquals(Phase.PANEL, t.flow.phase());
            t.stable(TILE, OPEN, Phase.CHOICES);
            t.expect(400, sheet(DIALOG), WAIT, 400);
            t.expect(1_301, sheet(DIALOG), WAIT, 1_301);
            assertEquals(Phase.CHOICES, t.flow.phase());
            t.stable(sheet(DIALOG), rehearsal ? REHEARSED : VIDEO, Phase.DONE);
            if (rehearsal) t.assertStopped(EXPAND, OPEN);
            else t.assertStopped(EXPAND, OPEN, VIDEO);
        }
    }

    @Test public void slowFramesKeepTheOriginalDeadlineAndReportTheProblem() {
        for (boolean rehearsal : FLAGS) {
            Trial entry = new Trial(rehearsal);
            entry.expect(OPEN_MS - 1, PLUS, WAIT, 1_501);
            assertTrue(entry.expect(1, PLUS, ERROR).message().contains("耗时过长"));
            entry.assertStopped();
            Trial panel = new Trial(rehearsal);
            panel.expand();
            panel.expect(STEP_MS - 1, TILE, WAIT, 1_301);
            assertTrue(panel.expect(1, TILE, ERROR).message().contains("耗时过长"));
            panel.assertStopped(EXPAND);
            Trial dialog = new Trial(rehearsal);
            dialog.open();
            dialog.expect(STEP_MS - 1, sheet(DIALOG), WAIT, 1_301);
            assertTrue(dialog.expect(1, sheet(DIALOG), ERROR).message().contains("耗时过长"));
            dialog.assertStopped(EXPAND, OPEN);
        }
    }

    @Test public void slowFramesStillRejectWrongContactsOrChangedWindowsImmediately() {
        Trial t = new Trial(false);
        t.expect(0, PLUS, WAIT);
        assertEquals(WRONG.reason(), t.expect(1_500, WRONG, ERROR, 1_500).message());
        t.assertStopped();
        Trial chat = new Trial(false);
        chat.expect(0, PLUS, WAIT);
        chat.expect(1_500, View.target(Kind.PLUS, 12, PLUS.x(), PLUS.y()), ERROR, 1_500);
        chat.assertStopped();
        Trial dialog = new Trial(false);
        dialog.open();
        dialog.expect(1_500, sheet(DIALOG), WAIT, 1_500);
        dialog.expect(1_500, sheet(CHAT), ERROR, 1_500);
        dialog.assertStopped(EXPAND, OPEN);
    }

    @Test public void unresolvedMovementIsDistinctFromAnAbsentControl() {
        Trial t = new Trial(false);
        t.expect(0, PLUS, WAIT);
        t.expect(OPEN_MS-1, View.target(Kind.PLUS, CHAT, PLUS.x()+1, PLUS.y()), WAIT);
        assertTrue(t.expect(1, PLUS, ERROR).message().contains("加号位置未稳定"));
        t.assertStopped();
    }

    @Test public void movingTargetsAndUnselectedRowMotionRestartStability() {
        Trial t = new Trial(false);
        t.expect(0, View.target(Kind.PLUS, CHAT, PLUS.x() - 1, PLUS.y()), WAIT);
        t.expect(ENTRY_STABLE_MS, PLUS, WAIT);
        t.expect(ENTRY_STABLE_MS - 1, PLUS, WAIT);
        t.expect(1, PLUS, EXPAND);
        t.expect(0, View.target(Kind.TILE, CHAT, TILE.x(), TILE.y() + 1), WAIT);
        t.expect(STABLE_MS, TILE, WAIT);
        t.expect(STABLE_MS - 1, TILE, WAIT);
        t.expect(1, TILE, OPEN);
        t.expect(0, new View(Kind.OPTIONS, CHAT, 570, 1796, new Spacing(3, 178, 207), ""), WAIT);
        t.expect(STABLE_MS, sheet(CHAT), WAIT);
        t.expect(STABLE_MS - 1, sheet(CHAT), WAIT);
        t.expect(1, sheet(CHAT), VIDEO);
        t.assertStopped(EXPAND, OPEN, VIDEO);
    }

    @Test public void malformedOrReversedCallRowsFailBeforeSelectionInBothModes() {
        Spacing normal = new Spacing(0, 179, 206);
        View[] invalid = {
                View.target(Kind.OPTIONS, CHAT, 570, 1796),
                new View(Kind.OPTIONS, CHAT, 0, 1796, normal, ""),
                new View(Kind.OPTIONS, CHAT, 570, -1, normal, ""),
                new View(Kind.OPTIONS, CHAT, 571, 1975, normal, ""),
                new View(Kind.OPTIONS, CHAT, 540, 2181, normal, ""),
                new View(Kind.OPTIONS, CHAT, 571, 1796, new Spacing(6, 179, 206), ""),
                new View(Kind.OPTIONS, CHAT, 571, 1796, new Spacing(0, 0, 206), ""),
                new View(Kind.OPTIONS, CHAT, 571, 1796, new Spacing(0, -179, 206), ""),
                new View(Kind.OPTIONS, CHAT, 571, 1796, new Spacing(0, 179, -206), ""),
                new View(Kind.OPTIONS, CHAT, 571, 1796, new Spacing(0, 169, 246), "")
        };
        for (boolean rehearsal : FLAGS) for (View bad : invalid) {
            Trial t = new Trial(rehearsal);
            t.open();
            t.expect(0, bad, ERROR);
            t.assertStopped(EXPAND, OPEN);
        }
    }

    @Test public void exactDeadlineAndLateFramesBeatEvenStableTargetsAtEachStage() {
        for (long late : new long[]{0, 1, OPEN_MS}) for (boolean rehearsal : FLAGS) {
            Trial entry = new Trial(rehearsal);
            entry.expect(0, PLUS, WAIT);
            assertFalse(entry.flow.expired(START + OPEN_MS - 1));
            assertTrue(entry.flow.expired(START + OPEN_MS));
            entry.expect(OPEN_MS + late, PLUS, ERROR);
            entry.assertStopped();

            Trial panel = new Trial(rehearsal);
            panel.expand();
            panel.expect(0, TILE, WAIT);
            panel.expect(STEP_MS + late, TILE, ERROR);
            panel.assertStopped(EXPAND);

            Trial sheet = new Trial(rehearsal);
            sheet.open();
            sheet.expect(0, sheet(DIALOG), WAIT);
            sheet.expect(STEP_MS + late, sheet(DIALOG), ERROR);
            sheet.assertStopped(EXPAND, OPEN);
        }
    }

    @Test public void gapsDoNotExtendDeadlineAndLastSpecificReasonIsPreserved() {
        Trial t = new Trial(false);
        t.open();
        t.expect(STEP_MS - 2, GAP, WAIT);
        t.expect(1, View.missing(""), WAIT);
        assertEquals(GAP.reason(), t.expect(1, sheet(CHAT), ERROR).message());
        t.assertStopped(EXPAND, OPEN);
    }

    @Test public void onlyAdvancingAStageStartsAFreshDeadline() {
        Trial t = new Trial(false);
        t.expect(OPEN_MS - ENTRY_STABLE_MS - 1, PLUS, WAIT);
        t.expect(ENTRY_STABLE_MS, PLUS, EXPAND);
        t.expect(STEP_MS - STABLE_MS - 1, TILE, WAIT);
        t.expect(STABLE_MS, TILE, OPEN);
        t.expect(STEP_MS - STABLE_MS - 1, sheet(DIALOG), WAIT);
        t.expect(STABLE_MS, sheet(DIALOG), VIDEO);
        t.assertStopped(EXPAND, OPEN, VIDEO);
    }
}
