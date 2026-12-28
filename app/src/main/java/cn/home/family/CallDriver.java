package cn.home.family;

import android.accessibilityservice.AccessibilityService;
import android.app.KeyguardManager;
import android.graphics.Rect;
import android.os.Build;
import android.os.Handler;
import android.os.HandlerThread;
import android.os.Looper;
import android.os.PowerManager;
import android.os.SystemClock;
import android.view.accessibility.AccessibilityEvent;
import android.view.accessibility.AccessibilityNodeInfo;
import android.view.accessibility.AccessibilityWindowInfo;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.List;

/**
 * Main-thread API for the launcher and its accessibility service. A scan thread
 * exists only during a user action. Accessibility objects live for one scan.
 */
final class CallDriver {
    interface Result { void finish(boolean ok, String message); }

    private static final long SCAN_MS = 160;
    private final AccessibilityService service;
    private final Handler main = new Handler(Looper.getMainLooper());
    private Session current;

    CallDriver(AccessibilityService svc) { service = svc; }

    boolean active() { return current != null; }

    void start(String expectedTitle, boolean rehearsal, Runnable onSubmitted, Result result) {
        if (active()) {
            result.finish(false, "正在操作微信，请不要重复点击");
            return;
        }
        if (!CallFlow.validTitle(expectedTitle)) {
            result.finish(false, "请家人设置单人聊天的完整微信备注");
            return;
        }
        if (locked()) {
            result.finish(false, "请先解锁手机");
            return;
        }
        current = new Session(expectedTitle, rehearsal, onSubmitted, result);
        current.scanner.postDelayed(current, SCAN_MS);
    }

    void event(AccessibilityEvent event) {
        Session session = current;
        if (session == null || event == null || event.getEventTime() < session.started) return;
        int type = event.getEventType();
        if (type != AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED
                && type != AccessibilityEvent.TYPE_WINDOW_CONTENT_CHANGED) return;
        if (event.getWindowId() >= 0 && CallFlow.WECHAT.equals(text(event.getPackageName()))) {
            // Never retain the event or read its contents. A pre-existing chat is
            // not a shortcut launch until a new event for its window arrives.
            session.notifiedWindow = event.getWindowId();
            session.dialog.event(event.getEventTime(),event.getWindowId(),
                    type == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED, text(event.getClassName()));
        }
    }

    void cancel(String reason) {
        Session session = current;
        if (session != null) complete(session, false, session.explain(reason));
    }

    private boolean locked() {
        return service.getSystemService(KeyguardManager.class).isKeyguardLocked()
                || !service.getSystemService(PowerManager.class).isInteractive();
    }

    private void complete(Session session, boolean ok, String message) {
        if (current != session) return;
        session.stopped = true;
        current = null;
        session.worker.quit();
        session.result.finish(ok, message);
    }

    private final class Session implements Runnable {
        final long started = SystemClock.uptimeMillis();
        final HandlerThread worker = new HandlerThread("FamilyHome-Call");
        final Handler scanner;
        final CallFlow flow;
        final DialogLink dialog = new DialogLink();
        final Result result;
        final Runnable onSubmitted;
        final boolean rehearsal;
        volatile int notifiedWindow = -1;
        volatile boolean stopped;
        volatile boolean submitted;
        boolean enteredWechat;

        Session(String title, boolean rehearsal, Runnable onSubmitted, Result result) {
            this.onSubmitted = onSubmitted;
            this.result = result;
            this.rehearsal = rehearsal;
            flow = new CallFlow(title, rehearsal, SystemClock.elapsedRealtime());
            worker.start();
            scanner = new Handler(worker.getLooper());
        }

        @Override public void run() {
            if (stopped) return;
            try (Scan scan = new Scan()) {
                if (locked()) {
                    end(false, explain("手机已锁定，操作已停止"));
                    return;
                }
                CallFlow.Frame front = null;
                CallFlow.Frame behind = null;
                AccessibilityNodeInfo root = scan.keep(service.getRootInActiveWindow());
                if (root != null) {
                    String pkg = text(root.getPackageName());
                    if (CallFlow.WECHAT.equals(pkg)) {
                        enteredWechat = true;
                        if (flow.phase() != CallFlow.Phase.CHAT
                                || (notifiedWindow >= 0 && notifiedWindow == root.getWindowId())) {
                            front = scan.capture(root, flow.phase() == CallFlow.Phase.SHEET
                                    && root.getWindowId() != flow.chatId());
                            if (front != null && flow.phase() == CallFlow.Phase.SHEET
                                    && front.id != flow.chatId()) {
                                behind = scan.underlying(front.id, flow.chatId());
                                if (scan.transitional) front = null;
                                else if (scan.modal) {
                                    if (dialog.changed()) {
                                        end(false,"微信通话弹窗来源发生变化，没有拨出");
                                        return;
                                    }
                                    if (dialog.confirms(flow.chatId(), front.id)) front.modalFrom = flow.chatId();
                                    else front = null; // Content often precedes TYPE_WINDOW_STATE_CHANGED.
                                }
                            }
                        }
                    } else if (enteredWechat || !service.getPackageName().equals(pkg)) {
                        end(false, explain("已经离开微信，操作已停止"));
                        return;
                    }
                }
                if (stopped) return;
                CallFlow.Step step = flow.observe(SystemClock.elapsedRealtime(), front, behind);
                switch (step.action()) {
                    case REHEARSED, INVITED -> { end(true, step.message()); return; }
                    case ERROR -> { end(false, step.message()); return; }
                    case WAIT -> { /* Recheck foreground even when WeChat sends no more events. */ }
                    case MORE, MENU, VIDEO -> {
                        boolean finalChoice = step.action() == CallFlow.Action.VIDEO;
                        if (finalChoice && (rehearsal || !step.target().named("视频通话"))) {
                            end(false, "本次操作不能选择视频通话，已停止");
                            return;
                        }
                        boolean opening = step.action() == CallFlow.Action.MENU;
                        if ((opening || finalChoice) && !scan.checkRecipient(flow, front, dialog)) {
                            end(false, "微信联系人已变化，没有拨出");
                            return;
                        }
                        AccessibilityNodeInfo button = scan.verify(step.target(), front.id);
                        if (button == null || locked() || flow.expired(SystemClock.elapsedRealtime())) {
                            end(false, "微信界面已经变化，操作已停止");
                            return;
                        }
                        if (finalChoice && front.modalFrom >= 0 && !dialog.confirms(flow.chatId(),front.id)) {
                            end(false,"微信弹窗已变化，没有拨出");
                            return;
                        }
                        if (opening) dialog.opening(front.id,SystemClock.uptimeMillis());
                        if (stopped) return;
                        if (finalChoice) submitted = true;
                        if (!button.performAction(AccessibilityNodeInfo.ACTION_CLICK)) {
                            end(false, explain("微信未接受点击，操作已停止"));
                            return;
                        }
                        if(finalChoice)main.post(()->{
                            if(current==this && !stopped)onSubmitted.run();
                        });
                    }
                }
            } catch (SecurityException | IllegalStateException | IndexOutOfBoundsException e) {
                end(false, explain("无法核对微信界面，操作已停止（" + e.getClass().getSimpleName() + "）"));
                return;
            }
            if (!stopped) scanner.postDelayed(this, SCAN_MS);
        }

        String explain(String reason) {
            return submitted ? reason + "，请查看微信确认是否发出邀请" : reason;
        }

        void end(boolean ok, String message) {
            main.post(() -> complete(this, ok, message));
        }
    }

    private static String text(CharSequence value) {
        return value == null ? "" : value.toString();
    }

    private static String label(AccessibilityNodeInfo node) {
        if (node.isEditable()) return "";
        String value = text(node.getText());
        return value.isEmpty() ? text(node.getContentDescription()) : value;
    }

    private static CallFlow.Box bounds(AccessibilityNodeInfo node, Rect viewport) {
        Rect r = new Rect();
        node.getBoundsInScreen(r);
        if (!r.intersect(viewport)) return null;
        return new CallFlow.Box(
                (r.left - viewport.left) * 1000 / viewport.width(),
                (r.top - viewport.top) * 1000 / viewport.height(),
                (r.right - viewport.left) * 1000 / viewport.width(),
                (r.bottom - viewport.top) * 1000 / viewport.height());
    }

    private static boolean belongs(AccessibilityNodeInfo node, int window) {
        return node != null && node.getWindowId() == window
                && CallFlow.WECHAT.equals(text(node.getPackageName()));
    }

    private record Branch(int index, int button, CallFlow.Box buttonBox) {}
    private record Source(AccessibilityNodeInfo node, Rect viewport) {}

    private final class Scan implements AutoCloseable {
        private final List<AccessibilityNodeInfo> nodes = new ArrayList<>();
        private final IdentityHashMap<CallFlow.Item, Source> sources = new IdentityHashMap<>();
        private List<AccessibilityWindowInfo> windows;

        AccessibilityNodeInfo keep(AccessibilityNodeInfo node) {
            if (node != null) nodes.add(node);
            return node;
        }

        boolean modal;
        boolean transitional;

        // getWindows() can temporarily lag behind getRootInActiveWindow().
        // If Android still exposes a second application window it must be
        // the exact original chat. A focused, exclusive modal is distinct.
        CallFlow.Frame underlying(int top, int chat) {
            windows = service.getWindows();
            boolean foundTop = false;
            for (AccessibilityWindowInfo w : windows) {
                if (w.getType() != AccessibilityWindowInfo.TYPE_APPLICATION) continue;
                if (!foundTop) {
                    if (w.getId() != top || !w.isActive() || !w.isFocused()) {
                        transitional = w.getId() == chat || w.getId() == top;
                        return null;
                    }
                    foundTop = true;
                } else {
                    if (w.getId() != chat) return null;
                    AccessibilityNodeInfo root = keep(w.getRoot());
                    return belongs(root, chat) ? capture(root, false) : null;
                }
            }
            modal = foundTop;
            transitional = !foundTop;
            return null;
        }

        boolean checkRecipient(CallFlow flow, CallFlow.Frame front, DialogLink link) {
            try (Scan again = new Scan()) {
                AccessibilityNodeInfo root = again.keep(service.getRootInActiveWindow());
                if (!belongs(root, front.id)) return false;
                if (front.id == flow.chatId()) return flow.sameChat(again.capture(root, false));
                CallFlow.Frame chat = again.underlying(front.id, flow.chatId());
                if (front.modalFrom >= 0) {
                    return again.modal && link.confirms(flow.chatId(),front.id)
                            && flow.sameModal(again.capture(root, true),front);
                }
                return flow.sameChat(chat);
            }
        }

        CallFlow.Frame capture(AccessibilityNodeInfo root, boolean dialog) {
            if (!root.refresh()) return null;
            int id = root.getWindowId();
            if (!belongs(root, id)) return null;
            Rect viewport = new Rect();
            root.getBoundsInScreen(viewport);
            if (viewport.isEmpty()) return null;
            CallFlow.Frame frame = new CallFlow.Frame(CallFlow.WECHAT, id,
                    new CallFlow.Box(viewport.left, viewport.top, viewport.right, viewport.bottom));
            ArrayDeque<Branch> queue = new ArrayDeque<>();
            queue.add(new Branch(nodes.size() - 1, -1, null));
            while (!queue.isEmpty()) {
                Branch branch = queue.removeFirst();
                AccessibilityNodeInfo node = nodes.get(branch.index);
                if (!belongs(node, id) || node.isPassword()) continue;
                CallFlow.Box box = bounds(node, viewport);
                if (box == null) continue;
                // Do not inspect the transcript. The expandable tile grid at
                // the bottom and the bottom sheet are not chat history lists.
                String type = text(node.getClassName());
                if (!dialog && node != root && box.top() < 400 && box.height() > 150 &&
                        (type.endsWith("ListView") || type.endsWith("RecyclerView")
                                || type.endsWith("ScrollView"))) continue;

                int button = branch.button;
                CallFlow.Box buttonBox = branch.buttonBox;
                boolean visible = node.isVisibleToUser() && node.isEnabled();
                if (node.isClickable()) {
                    boolean usable = visible && node.getActionList()
                            .contains(AccessibilityNodeInfo.AccessibilityAction.ACTION_CLICK);
                    button = usable ? branch.index : -1;
                    buttonBox = usable ? box : null;
                }
                if (visible) {
                    String value = label(node);
                    if (!value.isEmpty() || node.isEditable()) {
                        CallFlow.Item item = new CallFlow.Item(value, box, button, buttonBox, node.isEditable());
                        frame.items.add(item);
                        if (button >= 0) sources.put(item, new Source(node, viewport));
                    }
                }
                for (int index = 0; index < node.getChildCount(); index++) {
                    AccessibilityNodeInfo child = keep(node.getChild(index));
                    if (child == null) return null; // A partial tree cannot prove uniqueness.
                    queue.addLast(new Branch(nodes.size() - 1, button, buttonBox));
                }
            }
            if(dialog) {
                // The window can slide between getChild() calls. Never compare rows
                // captured in different coordinate systems as a settled dialog.
                if(!root.refresh() || !belongs(root,id))return null;
                Rect current=new Rect();
                root.getBoundsInScreen(current);
                if(!viewport.equals(current))return null;
            }
            return frame;
        }

        // The semantic label may live inside a clickable row. Refresh both
        // objects and re-check their ancestry before acting on the row.
        AccessibilityNodeInfo verify(CallFlow.Item target, int id) {
            Source origin = sources.get(target);
            if (origin == null) return null;
            AccessibilityNodeInfo button = nodes.get(target.handle());
            AccessibilityNodeInfo leaf = origin.node;
            if (!leaf.refresh() || !belongs(leaf, id) || !leaf.isVisibleToUser()
                    || !leaf.isEnabled() || !target.label().equals(label(leaf))
                    || !target.box().equals(bounds(leaf, origin.viewport))) return null;
            AccessibilityNodeInfo parent = leaf;
            while (parent != null && !parent.isClickable()) parent = keep(parent.getParent());
            if (!button.equals(parent) || !button.refresh() || !belongs(button, id)
                    || !button.isClickable() || !button.isVisibleToUser() || !button.isEnabled()
                    || !button.getActionList().contains(AccessibilityNodeInfo.AccessibilityAction.ACTION_CLICK)
                    || !target.button().equals(bounds(button, origin.viewport))) return null;
            AccessibilityNodeInfo currentRoot = keep(service.getRootInActiveWindow());
            if (currentRoot == null || !currentRoot.refresh() || !belongs(currentRoot, id)) return null;
            Rect viewport = new Rect();
            currentRoot.getBoundsInScreen(viewport);
            return origin.viewport.equals(viewport) ? button : null;
        }

        @SuppressWarnings("deprecation")
        @Override public void close() {
            if (Build.VERSION.SDK_INT < 33) {
                for (AccessibilityNodeInfo node : nodes) node.recycle();
                if (windows != null) for (AccessibilityWindowInfo window : windows) window.recycle();
            }
        }
    }
}
