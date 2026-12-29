package cn.home.family;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Predicate;
import java.util.regex.Pattern;

/**
 * A single, user-initiated WeChat call. Nothing here can open WeChat or send an input
 * event. All clicks refer to the current frame's verified accessibility actions.
 */
final class CallFlow {
    static final String WECHAT = "com.tencent.mm";
    static final long OPEN_MS = 10_000, STEP_MS = 6_000, INVITE_MS = 9_000;
    // Launch animations can keep the same *relative* chat layout while
    // translating the entire window. Check both rectangles over real time.
    static final long ENTRY_STABLE_MS = 650, STABLE_MS = 240;
    private static final Pattern COUNT = Pattern.compile(".*[（(]\\s*[0-9]+\\s*[）)]\\s*$");
    private static final Pattern WAITING = Pattern.compile(
            "(?:正在)?等待对方(?:接受邀请|接听|接听通话)[.。…]*");

    enum Phase { CHAT, PANEL, SHEET, INVITE, DONE }
    enum Action { WAIT, MORE, MENU, VIDEO, REHEARSED, INVITED, ERROR }

    // Coordinates in thousandths of the window, used only to establish layout.
    // A grid gesture uses the freshly verified node's actual bounds.
    record Box(int left, int top, int right, int bottom) {
        int x() { return (left + right) / 2; }
        int y() { return (top + bottom) / 2; }
        int width() { return right - left; }
        int height() { return bottom - top; }
        boolean inRow(Box other) {
            return y() >= other.top && y() <= other.bottom
                    && other.y() >= top && other.y() <= bottom;
        }
        boolean containsCenter(Box inner) {
            return left <= inner.x() && inner.x() <= right
                    && top <= inner.y() && inner.y() <= bottom;
        }
    }

    record Item(String label, Box box, int handle, Box button, boolean editor) {
        boolean named(String... choices) {
            if (editor) return false;
            for (String word : choices) if (word.equals(label)) return true;
            return false;
        }
        boolean actionable() {
            return handle >= 0 && button != null && button.containsCenter(box);
        }
    }

    // A visible action bar with a separately queried caption. Never a click target.
    record ContactBar(String title, Box back, Box caption, Box info) {}

    static final class Frame {
        final String pkg;
        final int id;
        final Box viewport;
        int modalFrom = -1;
        ContactBar contactBar;
        final List<Item> items = new ArrayList<>();

        Frame(String pkg, int id, Box viewport) {
            this.pkg = pkg;
            this.id = id;
            this.viewport = viewport;
        }

        boolean has(Predicate<Item> match) {
            for (Item item : items) if (match.test(item)) return true;
            return false;
        }

        Item single(Predicate<Item> match) {
            Item result = null;
            for (Item item : items) {
                if (!match.test(item)) continue;
                if (result != null) throw new Uncertain("微信里出现了重复选项，已停止操作");
                result = item;
            }
            return result;
        }
    }

    record Step(Action action, Item target, String message) {}
    private static final Step WAIT = new Step(Action.WAIT, null, "");

    private static final class Uncertain extends RuntimeException {
        private static final long serialVersionUID = 1L;
        Uncertain(String message) { super(message); }
    }

    private final String title;
    private final boolean rehearsal;
    private Phase phase = Phase.CHAT;
    private int chatId = -1;
    private boolean usedContactBar;
    private long deadline;
    private String whyWaiting = "没有打开微信聊天，请检查亲友快捷方式";
    private Action pending;
    private long candidateSince;
    private int candidateWindow;
    private Box candidateViewport;
    private Box candidateBox;
    private Box candidateButton;
    private ContactBar candidateBar;
    private boolean sawChatContent;
    private record OtherRows(Box middle, Box middleButton, Box cancel, Box cancelButton) {}
    private OtherRows otherRows;

    CallFlow(String title, boolean rehearsal, long now) {
        this.title = title;
        this.rehearsal = rehearsal;
        deadline = now + OPEN_MS;
    }

    static boolean validTitle(String title) {
        return title != null && !title.trim().isEmpty() && title.equals(title.trim())
                && !COUNT.matcher(title).matches() && !title.endsWith("…")
                && !title.endsWith("...") && !title.contains("\n") && !title.contains("\r");
    }

    Phase phase() { return phase; }
    int chatId() { return chatId; }
    boolean needsGridDialog() { return usedContactBar && phase == Phase.SHEET; }
    boolean expired(long now) { return now >= deadline; }
    void emptyChatWindow() {
        if (phase == Phase.CHAT && !sawChatContent) {
            whyWaiting = "微信未提供控件，请在系统无障碍中开启随选朗读后演练";
        }
    }

    Step observe(long now, Frame active, Frame behind) {
        if (phase == Phase.DONE) return WAIT;
        if (!validTitle(title)) return fail("请家人设置单人聊天的完整微信备注");
        if (expired(now)) return fail(whyWaiting);
        if (active == null) return waitFor(whyWaiting);
        if (!WECHAT.equals(active.pkg)) return fail("已经离开微信，操作已停止");
        try {
            if (phase == Phase.INVITE) return checkInvitation(active);
            if (phase == Phase.SHEET) return choose(active, behind, now);
            if (phase == Phase.PANEL && active.id != chatId) return fail("微信聊天窗口已变化");
            sawChatContent = true;
            return checkChat(active, now);
        } catch (Uncertain ambiguous) {
            return fail(ambiguous.getMessage());
        }
    }

    private Step checkChat(Frame frame, long now) {
        if (!hasTitle(frame)) {
            if (phase != Phase.CHAT) return fail("无法再核对微信聊天对象，已停止操作");
            return waitFor("无法核对单人聊天标题，请检查微信备注或无障碍权限");
        }

        Item plus = composer(frame);
        if (plus == null) return waitFor("没有找到微信聊天的更多功能按钮");
        if (hasChoiceLabels(frame)) return fail("微信通话菜单已经打开，请先关闭");
        if (frame.has(i -> i.box.top > plus.box.bottom &&
                i.named("多人通话", "群语音通话", "语音通话", "多人音视频通话", "群直播"))) {
            return fail("请使用微信单人聊天的快捷方式");
        }

        // An open panel must be a grid *beneath* the composer. A video call
        // history bubble above the composer can never be the app-panel entry.
        Item menu = frame.single(i -> i.named("视频通话") && i.box.top > plus.box.bottom
                && i.box.y() >= 500);
        if (menu != null) {
            if (!menu.actionable() || menu.button.width() > 420 || menu.button.height() > 240
                    || menu.button.top < plus.box.bottom || menu.handle == plus.handle) {
                return fail("无法核对微信的通话入口");
            }
            Item album = frame.single(i -> i.named("相册", "照片") && i.box.inRow(menu.box));
            Item camera = frame.single(i -> i.named("拍摄") && i.box.inRow(menu.box));
            if (album == null || camera == null || album.box.x() >= camera.box.x()
                    || camera.box.x() >= menu.box.x()) {
                return waitFor("没有核对到微信的相册、拍摄和视频通话菜单");
            }
            if (stable(now, frame, Action.MENU, menu)) {
                chatId = frame.id;
                usedContactBar = frame.contactBar != null;
                enter(Phase.SHEET, now, STEP_MS, "没有出现可核对的微信通话选择框");
                return new Step(Action.MENU, menu, "");
            }
            return WAIT;
        }

        if (phase == Phase.PANEL || plus.named("更多功能按钮，已展开", "更多功能，已展开")) {
            return waitFor("没有找到单人聊天的视频通话入口");
        }
        if (!stable(now, frame, Action.MORE, plus)) return WAIT;
        chatId = frame.id;
        usedContactBar = frame.contactBar != null;
        enter(Phase.PANEL, now, STEP_MS, "微信没有展开更多功能");
        return new Step(Action.MORE, plus, "");
    }

    private boolean hasTitle(Frame frame) {
        Item back = frame.single(i -> i.box.y() < 190 && i.box.x() < 250
                && i.named("返回", "返回按钮"));
        Item info = frame.single(i -> i.box.y() < 190 && i.box.x() > 750
                && i.named("聊天信息", "聊天信息按钮", "聊天详情"));
        if (chatId >= 0 && usedContactBar != (frame.contactBar != null)) return false;
        if (frame.contactBar != null) {
            ContactBar bar = frame.contactBar;
            if (back != null || info == null || !info.actionable() || !info.box.equals(bar.info)
                    || bar.back.x() >= 250 || bar.back.y() >= 190 || bar.back.width() > 400
                    || info.button.width() > 400 || bar.caption.x() <= 230 || bar.caption.x() >= 770
                    || !bar.caption.inRow(bar.back) || !bar.caption.inRow(bar.info)
                    || bar.back.right > bar.caption.left || bar.caption.right > bar.info.left) return false;
            if (!title.equals(bar.title) || frame.has(i -> !i.label.isEmpty()
                    && i.box.x() > 230 && i.box.x() < 770 && i.box.inRow(bar.info))) {
                throw new Uncertain("微信聊天对象不符或标题重复，已停止操作");
            }
            return true;
        }
        if (back == null || info == null || !back.box.inRow(info.box)
                || !back.actionable() || !info.actionable() || back.handle == info.handle
                || back.button.width() > 400 || info.button.width() > 400) return false;

        // An exact match elsewhere, including the transcript, never proves identity.
        Item name = frame.single(i -> !i.editor && !i.label.isEmpty()
                && i.box.x() > 230 && i.box.x() < 770
                && i.box.inRow(back.box) && i.box.inRow(info.box));
        if (name == null) return false;
        if (!name.named(title) || COUNT.matcher(name.label).matches()) {
            throw new Uncertain("微信聊天对象不符，已停止操作");
        }
        return true;
    }

    private Item composer(Frame frame) {
        Item more = frame.single(i -> i.box.y() > 350 && i.box.x() > 760 &&
                i.named("更多功能按钮，已折叠", "更多功能按钮，已展开", "更多功能，已折叠",
                        "更多功能，已展开", "更多功能按钮", "更多功能"));
        if (more == null) return null;
        if (!more.actionable() || more.button.width() > 300 || more.button.height() > 185) {
            throw new Uncertain("无法识别微信更多功能按钮");
        }
        boolean row = frame.has(i -> i.box.x() < more.box.x() && i.box.inRow(more.box)
                && (i.editor || i.named("按住 说话", "按住说话", "切换到按住说话",
                "切换到键盘", "表情", "表情按钮", "表情按钮，已折叠")));
        return row ? more : null;
    }

    private static boolean hasChoiceLabels(Frame frame) {
        return frame.has(i -> i.named("语音通话") && i.box.y() > 500)
                && frame.has(i -> i.named("取消") && i.box.y() > 500);
    }

    private Step choose(Frame active, Frame behind, long now) {
        boolean separate = active.id != chatId;
        boolean modal = separate && chatId >= 0 && active.modalFrom == chatId && behind == null;
        Frame chat = separate ? behind : active;
        // On 8.0.81 the previous chat can briefly lose its controls as the
        // dialog takes focus. Never treat that frame or a second visible
        // window as the sheet. The original deadline and event link still apply.
        if (usedContactBar && !modal) {
            if (chat != null && (chat.id != chatId || !WECHAT.equals(chat.pkg)
                    || (chat.contactBar != null && !hasTitle(chat)))) {
                return fail("微信聊天窗口已变化，没有拨出");
            }
            return waitFor("没有出现可核对的独立微信通话选择框，没有拨出");
        }
        Item plus = chat != null && chat.id == chatId && WECHAT.equals(chat.pkg)
                && hasTitle(chat) ? composer(chat) : null;
        if (modal) {
            if (!onlyCallChoices(active)) return fail("微信弹窗中有其他选项，没有拨出");
        } else if (plus == null) {
            return fail("无法再确认微信聊天对象，没有拨出");
        }

        // A separate dialog may occupy only the tail of the screen. Its
        // coordinates are relative to that dialog, not the underlying chat.
        int minY = separate ? 0 : 500;
        Item videoRow = choice(active, "视频通话", minY);
        Item voiceRow = choice(active, "语音通话", minY);
        Item cancel = choice(active, "取消", minY);
        if (videoRow == null || voiceRow == null || cancel == null) {
            return waitFor("没有同时识别到视频通话、语音通话和取消，没有拨出");
        }
        if (modal && active.items.size() != 3) return fail("微信弹窗中有重复选项，没有拨出");
        if (!aligned(videoRow, voiceRow) || !aligned(voiceRow, cancel)
                || videoRow.handle == cancel.handle) {
            // During the slide-in Android can publish new row positions one by one.
            // Wait for a fully separated set in the original deadline. Never accept
            // reversed rows, shared click targets or a call while hit areas overlap.
            if(separate && ordered(videoRow,voiceRow) && ordered(voiceRow,cancel)
                    && videoRow.handle!=cancel.handle) {
                return waitFor("微信通话选项的位置不稳定，没有拨出");
            }
            return fail("微信通话选项的位置无法核对，没有拨出");
        }
        if (!separate && videoRow.box.top <= plus.box.bottom) {
            return fail("无法区分微信通话选项和聊天内容，没有拨出");
        }
        // The lower rows establish identity and stability of the menu only.
        OtherRows rows = new OtherRows(voiceRow.box, voiceRow.button, cancel.box, cancel.button);
        if (!rows.equals(otherRows)) {
            otherRows = rows;
            pending = null;
        }
        if (!stable(now, active, Action.VIDEO, videoRow)) return WAIT;
        if (rehearsal) {
            phase = Phase.DONE;
            return new Step(Action.REHEARSED, null, "演练通过，已停在拨出前，没有呼叫");
        }
        // Advance *before* submitting the irreversible click. No event, timeout,
        // or failure can lead back to a second click in this session.
        enter(Phase.INVITE, now, INVITE_MS, "无法确认微信是否发出邀请，请查看微信");
        return new Step(Action.VIDEO, videoRow, "");
    }

    private static boolean onlyCallChoices(Frame sheet) {
        return !sheet.has(i -> !i.named("视频通话","语音通话","取消"));
    }

    // A system modal hides the originating chat. Verify that the visible
    // dialog is still exactly the same one, including labels and hit areas.
    boolean sameModal(Frame fresh, Frame previous) {
        return fresh != null && previous.modalFrom == chatId && chatId >= 0
                && fresh.id == previous.id && fresh.id != chatId && WECHAT.equals(fresh.pkg)
                && fresh.viewport.equals(previous.viewport) && onlyCallChoices(fresh)
                && fresh.items.size() == 3 && fresh.items.equals(previous.items);
    }

    private static Item choice(Frame frame, String text, int minY) {
        return frame.single(i -> i.named(text) && i.box.y() > minY
                && Math.abs(i.box.x() - 500) <= 95 && i.actionable()
                && i.button.width() >= 480 && Math.abs(i.button.x() - 500) <= 115);
    }

    private static boolean ordered(Item a, Item b) {
        return a.handle!=b.handle && a.button.y()<b.button.y()
                && a.box.y()<b.box.y() && Math.abs(a.box.x()-b.box.x())<=60;
    }

    private static boolean aligned(Item a, Item b) {
        return a.handle != b.handle && a.button.bottom <= b.button.top
                && a.box.bottom <= b.box.top && Math.abs(a.box.x() - b.box.x()) <= 60;
    }

    private Step checkInvitation(Frame frame) {
        // An ACTION_CLICK result or a disappearing bottom sheet alone is not proof.
        if (frame.has(i -> i.editor || i.named("聊天信息", "聊天信息按钮", "聊天详情"))
                || hasChoiceLabels(frame)) return waitFor(whyWaiting);
        Item name = frame.single(i -> i.named(title) && i.box.y() < 650);
        Item waiting = frame.single(i -> !i.editor && WAITING.matcher(i.label).matches());
        Item hangUp = frame.single(i -> i.named("挂断", "挂断按钮", "挂断通话")
                && i.actionable() && i.box.y() > 480);
        if (name == null || waiting == null || hangUp == null || name == waiting
                || name.box.bottom >= hangUp.box.top || waiting.box.bottom >= hangUp.box.top) {
            return waitFor(whyWaiting);
        }
        phase = Phase.DONE;
        return new Step(Action.INVITED, null, "微信视频邀请已发出");
    }

    // Last check on a freshly retrieved chat immediately before the call button.
    boolean sameChat(Frame chat) {
        try {
            return chat != null && chat.id == chatId && WECHAT.equals(chat.pkg)
                    && hasTitle(chat) && composer(chat) != null;
        } catch (Uncertain ambiguous) {
            return false;
        }
    }

    private boolean stable(long now, Frame frame, Action action, Item target) {
        if (pending == action && candidateWindow == frame.id && frame.viewport.equals(candidateViewport)
                && java.util.Objects.equals(candidateBar, frame.contactBar)
                && target.box.equals(candidateBox) && target.button.equals(candidateButton)) {
            return now - candidateSince >= (phase == Phase.CHAT ? ENTRY_STABLE_MS : STABLE_MS);
        }
        pending = action;
        candidateWindow = frame.id;
        candidateViewport = frame.viewport;
        candidateBar = frame.contactBar;
        candidateSince = now;
        candidateBox = target.box;
        candidateButton = target.button;
        return false;
    }

    private Step waitFor(String reason) {
        pending = null;
        whyWaiting = reason;
        return WAIT;
    }

    private Step fail(String reason) {
        boolean mayHaveSent = phase == Phase.INVITE;
        phase = Phase.DONE;
        if (mayHaveSent && !reason.contains("是否发出")) reason += "，请查看微信确认是否发出邀请";
        return new Step(Action.ERROR, null, reason);
    }

    private void enter(Phase next, long now, long allowance, String reason) {
        phase = next;
        deadline = now + allowance;
        whyWaiting = reason;
        pending = null;
    }
}
