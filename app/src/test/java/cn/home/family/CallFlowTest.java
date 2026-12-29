package cn.home.family;

import static cn.home.family.CallFlow.Action.*;
import static org.junit.Assert.*;

import cn.home.family.CallFlow.Box;
import cn.home.family.CallFlow.Frame;
import cn.home.family.CallFlow.Item;
import cn.home.family.CallFlow.Step;
import org.junit.Test;

/** Synthetic UI trees only. No phone, app data, network, or actual call. */
public class CallFlowTest {
    private static final String NAME = "家人甲";
    private static final int CHAT = 11, DIALOG = 12;
    private static final int PLUS = 5, TILE = 8, CAM = 9, MIC = 10;
    private static final long TICK = 300;
    private static final Box SCREEN = new Box(0, 0, 1080, 2400);
    private long now;

    private static Frame frame(int id) { return new Frame(CallFlow.WECHAT, id, SCREEN); }

    private static Item word(String label, int x, int y) {
        return new Item(label, new Box(x - 40, y - 11, x + 40, y + 11), -1, null, false);
    }

    private static Item button(String label, int id, int x, int y, int width) {
        return new Item(label, word(label, x, y).box(), id,
                new Box(x - width / 2, y - 26, x + width / 2, y + 26), false);
    }

    private static Frame chat(String name, boolean panel) {
        Frame f = frame(CHAT);
        f.items.add(button("返回", 1, 65, 70, 105));
        f.items.add(word(name, 500, 70));
        f.items.add(button("聊天信息", 2, 935, 70, 110));
        int y = panel ? 585 : 925;
        f.items.add(new Item("", new Box(175, y - 18, 740, y + 18), -1, null, true));
        f.items.add(button(panel ? "更多功能按钮，已展开" : "更多功能按钮，已折叠",
                PLUS, 920, y, 115));
        if (panel) {
            f.items.add(button("相册", 6, 135, 730, 165));
            f.items.add(button("拍摄", 7, 365, 730, 165));
            f.items.add(button("视频通话", TILE, 610, 730, 165));
        }
        return f;
    }

    private static Frame dialog(int id) {
        Frame f = id == CHAT ? chat(NAME, true) : frame(id);
        f.items.add(button("视频通话", CAM, 500, 738, 920));
        f.items.add(button("语音通话", MIC, 500, 818, 920));
        f.items.add(button("取消", 11, 500, 915, 920));
        return f;
    }

    private static Frame scopedChat(String name, boolean panel) {
        Frame f = chat(name, panel);
        Item back = f.items.remove(0);
        Item title = f.items.remove(0);
        f.contactBar = new CallFlow.ContactBar(name, back.box(), title.box(), f.items.get(0).box());
        // The button on the tested phone continues to say "collapsed" after opening.
        if (panel) f.items.set(2, button("更多功能按钮，已折叠", PLUS, 920, 585, 115));
        return f;
    }

    @Test public void scopedBarRehearsalStopsAtLinkedSheetWithNoClickTarget() {
        CallFlow flow = new CallFlow(NAME, true, now);
        assertEquals(MORE, stable(flow, scopedChat(NAME, false), null).action());
        Frame grid = scopedChat(NAME, true);
        assertEquals(MENU, stable(flow, grid, null).action());
        assertTrue(flow.sameChat(grid));
        assertFalse(flow.sameChat(scopedChat("家人乙", true)));
        assertFalse(flow.sameChat(chat(NAME, true)));
        Frame sheet = dialog(DIALOG);
        sheet.modalFrom = CHAT;
        Step complete = stable(flow, sheet, null);
        assertEquals(REHEARSED, complete.action());
        assertNull(complete.target());
        assertEquals(WAIT, see(flow, sheet, null).action());
    }

    @Test public void scopedBarRejectsWrongOrDuplicateTitlesAndChangedSource() {
        for (String title : new String[]{"家人乙", NAME+"二", NAME+"…", NAME+"(3)"}) {
            Frame frame = scopedChat(title, false);
            frame.items.add(word(NAME, 500, 380));
            assertEquals(ERROR, see(new CallFlow(NAME, true, now), frame, null).action());
        }
        Frame duplicate = scopedChat(NAME, false);
        duplicate.items.add(word(NAME, 500, 70));
        assertEquals(ERROR, see(new CallFlow(NAME, false, now), duplicate, null).action());
        CallFlow call = new CallFlow(NAME, false, now);
        assertEquals(MORE, stable(call, scopedChat(NAME, false), null).action());
        assertEquals(ERROR, see(call, chat(NAME, true), null).action());
    }

    private CallFlow gridDialog() {
        CallFlow flow = new CallFlow(NAME, true, now);
        assertEquals(MORE, stable(flow, scopedChat(NAME, false), null).action());
        assertEquals(MENU, stable(flow, scopedChat(NAME, true), null).action());
        assertTrue(flow.needsGridDialog());
        return flow;
    }

    @Test public void gridWaitsForExclusiveLinkedDialogAndRequiresFreshStableFrames() {
        CallFlow flow = gridDialog();
        assertEquals(WAIT, see(flow, frame(CHAT), null).action());
        Frame sheet = dialog(DIALOG);
        assertEquals(WAIT, see(flow, sheet, frame(CHAT)).action());
        assertEquals(WAIT, see(flow, sheet, null).action());
        sheet.modalFrom = CHAT;
        assertEquals(WAIT, see(flow, sheet, null).action());
        assertEquals(WAIT, see(flow, sheet, scopedChat(NAME, true)).action());
        assertEquals(REHEARSED, stable(flow, sheet, null).action());
    }

    @Test public void gridCannotConfirmAStaleChatAnotherRecipientOrExtraRow() {
        CallFlow flow = gridDialog();
        assertEquals(WAIT, see(flow, dialog(CHAT), null).action());
        assertEquals(ERROR, see(flow, dialog(DIALOG), scopedChat("家人乙", true)).action());
        flow = gridDialog();
        Frame duplicate = dialog(DIALOG);
        duplicate.modalFrom = CHAT;
        duplicate.items.add(word("视频通话", 150, 700));
        assertEquals(ERROR, see(flow, duplicate, null).action());
        flow = gridDialog();
        assertEquals(WAIT, see(flow, dialog(DIALOG), null).action());
        assertEquals(ERROR, flow.observe(now + CallFlow.STEP_MS, dialog(DIALOG), null).action());
    }

    @Test public void contactBarNeedsTheSameInfoButtonAndStablePosition() {
        CallFlow flow = new CallFlow(NAME, true, now);
        Frame missing = scopedChat(NAME, false);
        missing.items.remove(0);
        assertEquals(WAIT, stable(flow, missing, null).action());
        Frame f = scopedChat(NAME, false);
        assertEquals(WAIT, see(flow, f, null).action());
        now += CallFlow.ENTRY_STABLE_MS;
        f.contactBar = new CallFlow.ContactBar(NAME, f.contactBar.back(),
                word(NAME, 520, 70).box(), f.contactBar.info());
        assertEquals(WAIT, see(flow, f, null).action());
        now += CallFlow.ENTRY_STABLE_MS;
        assertEquals(MORE, see(flow, f, null).action());
    }

    @Test public void emptyWindowHintNeverMasksARealChatOrMissingShortcut() {
        CallFlow flow = new CallFlow(NAME, true, 0);
        flow.emptyChatWindow();
        Step result = flow.observe(CallFlow.OPEN_MS, null, null);
        assertEquals(ERROR, result.action());
        assertTrue(result.message().contains("随选朗读"));
        CallFlow absent = new CallFlow(NAME, true, 0);
        assertTrue(absent.observe(CallFlow.OPEN_MS, null, null).message().contains("快捷方式"));
        CallFlow partial = new CallFlow(NAME, true, 0);
        partial.emptyChatWindow();
        assertEquals(WAIT, partial.observe(100, frame(CHAT), null).action());
        partial.emptyChatWindow();
        assertTrue(partial.observe(CallFlow.OPEN_MS, null, null).message().contains("标题"));
    }

    private static Frame calling(String name) {
        Frame f = frame(13);
        f.items.add(word(name, 500, 240));
        f.items.add(word("正在等待对方接受邀请...", 500, 315));
        f.items.add(button("挂断", 15, 500, 842, 220));
        return f;
    }

    private Step see(CallFlow flow, Frame active, Frame behind) {
        now += TICK;
        return flow.observe(now, active, behind);
    }

    private Step stable(CallFlow flow, Frame active, Frame behind) {
        assertEquals(WAIT, see(flow, active, behind).action());
        if (flow.phase() == CallFlow.Phase.CHAT) now += CallFlow.ENTRY_STABLE_MS - TICK;
        return see(flow, active, behind);
    }

    private CallFlow toDialog(boolean rehearsal) {
        CallFlow flow = new CallFlow(NAME, rehearsal, now);
        Step open = stable(flow, chat(NAME, false), null);
        assertEquals(MORE, open.action());
        assertEquals(PLUS, open.target().handle());
        Step panel = stable(flow, chat(NAME, true), null);
        assertEquals(MENU, panel.action());
        assertEquals(TILE, panel.target().handle());
        return flow;
    }

    @Test public void movingWindowDoesNotMakeRelativeCoordinatesStable() {
        CallFlow flow = new CallFlow(NAME, false, 0);
        Frame atRest = chat(NAME, false);
        Frame moving = new Frame(CallFlow.WECHAT, CHAT, new Box(0, 60, 1080, 2460));
        moving.items.addAll(atRest.items);
        assertEquals(WAIT, flow.observe(0, atRest, null).action());
        assertEquals(WAIT, flow.observe(660, moving, null).action());
        assertEquals(WAIT, flow.observe(940, atRest, null).action());
        assertEquals(WAIT, flow.observe(1589, atRest, null).action());
        assertEquals(MORE, flow.observe(1590, atRest, null).action());
    }

    @Test public void movingDialogCannotTriggerACall() {
        CallFlow flow = toDialog(false);
        Frame panel = chat(NAME, true);
        Frame sheet = dialog(DIALOG);
        Frame moving = new Frame(CallFlow.WECHAT, DIALOG, new Box(0,1760,1080,2420));
        moving.items.addAll(sheet.items);
        assertEquals(WAIT, see(flow,moving,panel).action());
        assertEquals(WAIT, see(flow,sheet,panel).action());
        assertEquals(VIDEO, see(flow,sheet,panel).action());
    }

    @Test public void videoIsSentOnlyAfterVisibleInvitation() {
        CallFlow flow = toDialog(false);
        Frame choice = dialog(DIALOG);
        Step call = stable(flow, choice, chat(NAME, true));
        assertEquals(VIDEO, call.action());
        assertEquals(CAM, call.target().handle());
        assertEquals(WAIT, stable(flow, choice, chat(NAME, true)).action());
        assertEquals(WAIT, see(flow, chat(NAME, false), null).action());
        Step result = see(flow, calling(NAME), null);
        assertEquals(INVITED, result.action());
        assertFalse(result.message().contains("接通"));
        assertEquals(WAIT, see(flow, choice, chat(NAME, true)).action());
    }

    @Test public void sameWindowSelectsOnlyTheVideoRow() {
        CallFlow flow = toDialog(false);
        Step call = stable(flow, dialog(CHAT), null);
        assertEquals(VIDEO, call.action());
        assertEquals(CAM, call.target().handle());
        assertEquals("视频通话", call.target().label());
        Step result = see(flow, calling(NAME), null);
        assertEquals(INVITED, result.action());
        assertTrue(result.message().contains("视频"));
    }

    @Test public void rehearsalNeverEmitsAFinalClickInEitherWindow() {
        for (int id : new int[]{CHAT, DIALOG}) {
            CallFlow flow = toDialog(true);
            Step result = stable(flow, dialog(id), id == CHAT ? null : chat(NAME, true));
            assertEquals(REHEARSED, result.action());
            assertNull(result.target());
            assertEquals(WAIT, see(flow, calling(NAME), null).action());
            assertEquals(WAIT, stable(flow, dialog(CHAT), null).action());
        }
    }

    @Test public void duplicateFramesCannotRepeatAnyClick() {
        CallFlow flow = new CallFlow(NAME, false, now);
        assertEquals(MORE, stable(flow, chat(NAME, false), null).action());
        for (int i = 0; i < 8; i++) assertEquals(WAIT, see(flow, chat(NAME, false), null).action());
        assertEquals(MENU, stable(flow, chat(NAME, true), null).action());
        for (int i = 0; i < 8; i++) assertEquals(WAIT, see(flow, chat(NAME, true), null).action());
        assertEquals(VIDEO, stable(flow, dialog(CHAT), null).action());
        for (int i = 0; i < 8; i++) assertEquals(WAIT, see(flow, dialog(CHAT), null).action());
        assertEquals(ERROR, flow.observe(now + CallFlow.INVITE_MS, null, null).action());
        assertEquals(WAIT, see(flow, dialog(CHAT), null).action());
    }

    @Test public void rejectsEmptyGroupCountAndTruncatedBindings() {
        for (String name : new String[]{null, "", " ", " 甲", "甲…", "小组(4)", "家庭（12）", "甲\n乙"}) {
            assertFalse(CallFlow.validTitle(name));
            assertEquals(ERROR, see(new CallFlow(name, false, now), chat(NAME, false), null).action());
        }
        assertTrue(CallFlow.validTitle("家人小王"));
    }

    @Test public void substringAndMessageBodyCannotIdentifyRecipient() {
        for (String wrong : new String[]{"其他人", NAME + "（8）", NAME + "朋友", "家人"}) {
            Frame chat = chat(wrong, false);
            chat.items.add(word(NAME, 500, 405));
            Step result = see(new CallFlow(NAME, false, now), chat, null);
            assertEquals(ERROR, result.action());
            assertFalse(result.message().contains(wrong));
        }
    }

    @Test public void loneMessageLabelAndBodyCallEntryAreNotControls() {
        Frame chat = chat(NAME, false);
        chat.items.add(button("视频通话", 56, 580, 660, 330));
        CallFlow flow = new CallFlow(NAME, false, now);
        assertEquals(MORE, stable(flow, chat, null).action());
        assertEquals(WAIT, stable(flow, chat, null).action());
        assertEquals(ERROR, flow.observe(now + CallFlow.STEP_MS, chat, null).action());
    }

    @Test public void requiresChatInfoAndComposer() {
        for (int drop : new int[]{0, 1, 2, 3, 4}) {
            Frame chat = chat(NAME, false);
            chat.items.remove(drop);
            CallFlow flow = new CallFlow(NAME, false, now);
            assertEquals(WAIT, stable(flow, chat, null).action());
            assertEquals(ERROR, flow.observe(now + CallFlow.OPEN_MS, chat, null).action());
        }
    }

    @Test public void rejectsDuplicateHeadingOrPlus() {
        for (int duplicate : new int[]{1, 4}) {
            Frame chat = chat(NAME, false);
            chat.items.add(chat.items.get(duplicate));
            assertEquals(ERROR, see(new CallFlow(NAME, false, now), chat, null).action());
        }
    }

    @Test public void refusesGroupCallMenu() {
        Frame exposed = chat(NAME, true);
        exposed.items.add(button("多人通话", 88, 800, 731, 120));
        assertEquals(ERROR, see(new CallFlow(NAME, false, now), exposed, null).action());
    }

    @Test public void panelRequiresTwoNeighboringTiles() {
        for (int drop : new int[]{5, 6, 7}) {
            Frame panel = chat(NAME, true);
            panel.items.remove(drop);
            CallFlow flow = new CallFlow(NAME, false, now);
            assertEquals(WAIT, stable(flow, panel, null).action());
            assertEquals(ERROR, flow.observe(now + CallFlow.OPEN_MS, panel, null).action());
        }
    }

    @Test public void openPanelIsNotToggledClosed() {
        CallFlow flow = new CallFlow(NAME, false, now);
        assertEquals(MENU, stable(flow, chat(NAME, true), null).action());
        assertEquals(VIDEO, stable(flow, dialog(CHAT), null).action());
    }

    @Test public void photoPanelLabelIsSupportedWithTheSameLayout() {
        Frame panel = chat(NAME,true);
        panel.items.set(5,button("照片",6,135,730,165));
        assertEquals(MENU,stable(new CallFlow(NAME, false,now),panel,null).action());
    }

    @Test public void confirmedModalNeedsAUniqueUnchangedSetOfChoices() {
        CallFlow flow = toDialog(false);
        Frame sheet = dialog(DIALOG);
        sheet.modalFrom=CHAT;
        assertEquals(VIDEO,stable(flow,sheet,null).action());
        Frame same = dialog(DIALOG);
        assertTrue(flow.sameModal(same,sheet));
        same.items.remove(0);
        assertFalse(flow.sameModal(same,sheet));
        Frame extra = dialog(DIALOG);
        extra.modalFrom=CHAT;
        extra.items.add(word("其他人",500,415));
        assertEquals(ERROR,see(toDialog(false),extra,null).action());
    }

    @Test public void modalCannotOverrideAWrongChatOrAnotherOrigin() {
        Frame sheet=dialog(DIALOG);
        sheet.modalFrom=CHAT;
        assertEquals(ERROR,see(toDialog(false),sheet,chat("其他人",true)).action());
        sheet.modalFrom=88;
        assertEquals(ERROR,see(toDialog(false),sheet,null).action());
        sheet.modalFrom=CHAT;
        assertEquals(REHEARSED,stable(toDialog(true),sheet,null).action());
    }

    @Test public void everyChoiceRowIsRequired() {
        for (int drop : new int[]{0, 1, 2}) {
            Frame incomplete = dialog(DIALOG);
            incomplete.items.remove(drop);
            CallFlow flow = toDialog(false);
            assertEquals(WAIT, stable(flow, incomplete, chat(NAME, true)).action());
            assertEquals(ERROR, flow.observe(now + CallFlow.STEP_MS, incomplete, chat(NAME, true)).action());
        }
    }

    @Test public void ambiguousOrReversedRowsFail() {
        Frame duplicate = dialog(DIALOG);
        duplicate.items.add(button("视频通话", 20, 500, 640, 920));
        assertEquals(ERROR, see(toDialog(false), duplicate, chat(NAME, true)).action());
        Frame reverse = dialog(DIALOG);
        reverse.items.set(1, button("语音通话", MIC, 500, 645, 920));
        assertEquals(ERROR, see(toDialog(false), reverse, chat(NAME, true)).action());
        Frame shared = dialog(DIALOG);
        shared.items.set(1, button("语音通话", CAM, 500, 818, 920));
        assertEquals(ERROR, see(toDialog(false), shared, chat(NAME, true)).action());
    }

    @Test public void videoAloneCannotPassWithADuplicatedOrMisplacedLowerRow() {
        Frame duplicateVoice = dialog(DIALOG);
        duplicateVoice.items.add(button("语音通话", 23, 500, 820, 920));
        Frame duplicateCancel = dialog(DIALOG);
        duplicateCancel.items.add(button("取消", 24, 500, 917, 920));
        Frame wrongOrder = dialog(DIALOG);
        wrongOrder.items.set(2, button("取消", 11, 500, 780, 920));
        for (Frame menu : new Frame[]{duplicateVoice, duplicateCancel, wrongOrder}) {
            for (boolean rehearsal : new boolean[]{false, true}) {
                CallFlow flow = toDialog(rehearsal);
                assertEquals(ERROR, see(flow, menu, chat(NAME, true)).action());
                assertEquals(WAIT, stable(flow, dialog(CHAT), null).action());
            }
        }
    }

    @Test public void slidingModalCannotTriggerAnyActionUntilAllThreeRowsStaySeparate() {
        Frame moving=dialog(DIALOG);
        moving.items.set(1,button("语音通话",MIC,500,780,920));
        Frame behind=chat(NAME,true), settled=dialog(DIALOG);
        CallFlow practice=toDialog(true);
        assertEquals(WAIT,see(practice,moving,behind).action());
        assertEquals(WAIT,see(practice,settled,behind).action());
        assertEquals(WAIT,see(practice,moving,behind).action());
        assertEquals(REHEARSED,stable(practice,settled,behind).action());
        CallFlow real=toDialog(false);
        assertEquals(WAIT,stable(real,moving,behind).action());
        assertEquals(ERROR,real.observe(now+30_000,moving,behind).action());
    }

    @Test public void allThreeRowsMustSettleBeforeSelectingVideo() {
        CallFlow flow = toDialog(false);
        Frame menu = dialog(DIALOG);
        Frame chat = chat(NAME, true);
        assertEquals(WAIT, see(flow, menu, chat).action());
        menu.items.set(1, button("语音通话", MIC, 500, 824, 920));
        assertEquals(WAIT, see(flow, menu, chat).action());
        menu.items.set(2, button("取消", 11, 500, 921, 920));
        assertEquals(WAIT, see(flow, menu, chat).action());
        Step result = see(flow, menu, chat);
        assertEquals(VIDEO, result.action());
        assertEquals(CAM, result.target().handle());
    }

    @Test public void separateSheetRequiresOriginalChatBehindIt() {
        for (Frame behind : new Frame[]{null, frame(78), chat("别处", true),
                new Frame("other.package", CHAT, SCREEN)}) {
            assertEquals(ERROR, see(toDialog(false), dialog(DIALOG), behind).action());
        }
    }

    @Test public void changedContactBeforeConfirmationStopsEverything() {
        CallFlow flow = toDialog(false);
        assertEquals(WAIT, see(flow, dialog(DIALOG), chat(NAME, true)).action());
        assertEquals(ERROR, see(flow, dialog(DIALOG), chat("其他人", true)).action());
        assertEquals(WAIT, stable(flow, dialog(DIALOG), chat(NAME, true)).action());
    }

    @Test public void wrongAppAndChangedWindowAbortTheSession() {
        CallFlow flow = toDialog(false);
        assertEquals(ERROR, see(flow, new Frame("other.package", DIALOG, SCREEN), chat(NAME, true)).action());
        assertEquals(WAIT, see(flow, dialog(DIALOG), chat(NAME, true)).action());
        flow = new CallFlow(NAME, false, now);
        assertEquals(MORE, stable(flow, chat(NAME, false), null).action());
        assertEquals(ERROR, see(flow, frame(999), null).action());
    }

    @Test public void stabilityRestartsWhenTargetMovesOrWindowDisappears() {
        CallFlow flow = toDialog(false);
        Frame sheet = dialog(DIALOG);
        Frame chat = chat(NAME, true);
        assertEquals(WAIT, see(flow, sheet, chat).action());
        assertEquals(WAIT, see(flow, null, null).action());
        assertEquals(WAIT, see(flow, sheet, chat).action());
        sheet.items.set(0, button("视频通话", CAM, 500, 690, 920));
        assertEquals(WAIT, see(flow, sheet, chat).action());
        assertEquals(WAIT, flow.observe(now + 1, sheet, chat).action());
        assertEquals(VIDEO, see(flow, sheet, chat).action());
    }

    @Test public void waitingMessageWithoutCallScreenDoesNotClaimSuccess() {
        CallFlow flow = toDialog(false);
        assertEquals(VIDEO, stable(flow, dialog(CHAT), null).action());
        assertEquals(WAIT, see(flow, calling("其他人"), null).action());
        Frame fake = chat(NAME, false);
        fake.items.addAll(calling(NAME).items);
        assertEquals(WAIT, see(flow, fake, null).action());
        Frame noHangup = calling(NAME);
        noHangup.items.remove(2);
        assertEquals(WAIT, see(flow, noHangup, null).action());
        Step failure = flow.observe(now + CallFlow.INVITE_MS, null, null);
        assertEquals(ERROR, failure.action());
        assertTrue(failure.message().contains("无法确认"));
        assertEquals(WAIT, see(flow, calling(NAME), null).action());
    }

    @Test public void finalPreflightChecksFreshIdentityIncludingWindowAndComposer() {
        CallFlow flow = toDialog(false);
        assertEquals(VIDEO, stable(flow, dialog(DIALOG), chat(NAME, true)).action());
        assertTrue(flow.sameChat(chat(NAME, false)));
        assertFalse(flow.sameChat(null));
        assertFalse(flow.sameChat(chat("他人", true)));
        Frame sameNameOtherWindow = frame(97);
        sameNameOtherWindow.items.addAll(chat(NAME, true).items);
        assertFalse(flow.sameChat(sameNameOtherWindow));
        Frame sameNameNoComposer = chat(NAME, false);
        sameNameNoComposer.items.remove(4);
        assertFalse(flow.sameChat(sameNameNoComposer));
        Frame sameNameDuplicates = chat(NAME, true);
        sameNameDuplicates.items.add(word(NAME, 510, 70));
        assertFalse(flow.sameChat(sameNameDuplicates));
    }

    @Test public void aTextOnlyHeaderCannotPassForChatControls() {
        CallFlow flow = new CallFlow(NAME, false, now);
        Frame chat = chat(NAME, true);
        chat.items.set(2, word("聊天信息", 930, 70));
        assertEquals(WAIT, stable(flow, chat, null).action());
        assertEquals(ERROR, flow.observe(now + CallFlow.OPEN_MS, chat, null).action());
    }

    @Test public void bodyMessageCannotStandInForAnInvitation() {
        CallFlow flow = toDialog(false);
        assertEquals(VIDEO, stable(flow, dialog(CHAT), null).action());
        Frame fake = calling(NAME);
        fake.items.set(1, word("等待对方接听", 500, 950));
        assertEquals(WAIT, see(flow, fake, null).action());
        fake.items.add(word("等待对方接听", 500, 300));
        assertEquals(ERROR, see(flow, fake, null).action());
    }

    @Test public void dialogCannotUseAnUnclickableOrSharedAncestor() {
        CallFlow flow = toDialog(false);
        Frame fake = dialog(DIALOG);
        fake.items.set(2, word("取消", 500, 900));
        assertEquals(WAIT, stable(flow, fake, chat(NAME, true)).action());
        fake.items.set(2, button("取消", CAM, 500, 915, 920));
        assertEquals(ERROR, see(flow, fake, chat(NAME, true)).action());
    }

    @Test public void hiddenAccessibilityTreeEndsWithAnExplicitFailure() {
        CallFlow flow = new CallFlow(NAME, false, now);
        assertEquals(WAIT, see(flow, frame(CHAT), null).action());
        Step failure = flow.observe(CallFlow.OPEN_MS, frame(CHAT), null);
        assertEquals(ERROR, failure.action());
        assertFalse(failure.message().isEmpty());
        assertEquals(WAIT, flow.observe(CallFlow.OPEN_MS + TICK, chat(NAME, false), null).action());
    }
}
