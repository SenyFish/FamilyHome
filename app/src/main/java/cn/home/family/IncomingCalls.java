package cn.home.family;

import android.app.ActivityOptions;
import android.app.Notification;
import android.app.PendingIntent;
import android.content.ComponentName;
import android.content.Intent;
import android.media.AudioManager;
import android.os.IBinder;
import android.service.notification.StatusBarNotification;
import android.util.Log;

import java.lang.reflect.Method;
import java.util.List;
import java.util.function.Consumer;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.TimeUnit;

import static cn.home.family.CallInvitation.*;

/** Runs inside the desktop's privileged worker. EventLog is only a wake-up signal.
 * The decision uses the live WeChat notification and the original full-screen intent. */
@androidx.annotation.RequiresApi(33)
final class IncomingCalls implements AutoCloseable {
    private static final String TAG = "FamilyIncoming";
    private final int user;
    private final String self;
    private final Consumer<String> notify;
    private final CallInvitation invitations;
    private final Object notifications, power, window, audio, tasks, packages;
    private final Method appNotifications, getList, getIntent, isInteractive, isLocked, getMode,
            getTask, getUid;
    private final long since;
    private volatile boolean stopped, outgoing;
    private final ScheduledExecutorService delivery = Executors.newSingleThreadScheduledExecutor(r -> {
        Thread t = new Thread(r, "Family-call-page");
        t.setDaemon(true);
        return t;
    });
    private ScheduledFuture<?> waiting;
    private long generation;
    // SystemUI can decide to launch the same full-screen intent after placing the notification.
    private static final int SYSTEM_UI_WINDOW_MS = 800;

    private static Object service(String name, String type) throws ReflectiveOperationException {
        Object binder = Class.forName("android.os.ServiceManager")
                .getMethod("getService", String.class).invoke(null, name);
        Object remote = Class.forName(type + "$Stub").getMethod("asInterface", IBinder.class)
                .invoke(null, binder);
        if (remote == null) throw new IllegalStateException("系统服务不可用 " + name);
        return remote;
    }

    IncomingCalls(int user, String self, Consumer<String> notify) throws ReflectiveOperationException {
        this.user = user;
        this.self = self;
        this.notify = notify;
        invitations = new CallInvitation(user);
        notifications = service("notification", "android.app.INotificationManager");
        appNotifications = Class.forName("android.app.INotificationManager")
                .getMethod("getAppActiveNotifications", String.class, int.class);
        getList = Class.forName("android.content.pm.ParceledListSlice").getMethod("getList");
        getIntent = PendingIntent.class.getMethod("getIntent");
        packages = service("package", "android.content.pm.IPackageManager");
        getUid = Class.forName("android.content.pm.IPackageManager")
                .getMethod("getPackageUid", String.class, long.class, int.class);
        power = service("power", "android.os.IPowerManager");
        isInteractive = Class.forName("android.os.IPowerManager").getMethod("isInteractive");
        window = service("window", "android.view.IWindowManager");
        isLocked = Class.forName("android.view.IWindowManager").getMethod("isKeyguardLocked");
        audio = service("audio", "android.media.IAudioService");
        getMode = Class.forName("android.media.IAudioService").getMethod("getMode");
        tasks = service("activity_task", "android.app.IActivityTaskManager");
        getTask = Class.forName("android.app.IActivityTaskManager").getMethod("getFocusedRootTaskInfo");
        since = System.currentTimeMillis();
    }

    synchronized void outgoing(boolean active) {
        outgoing = active;
        if (active) cancelPending();
    }

    private void cancelPending() {
        generation++;
        if (waiting != null) waiting.cancel(false);
        waiting = null;
    }

    synchronized void onEvent(String line) {
        if (stopped) return;
        if (invitations.resolved(line)) cancelPending();
        if (!invitations.newPost(line)) return;
        try {
            if (!ready()) return;
            long ticket = ++generation;
            waiting = delivery.schedule(() -> dispatch(ticket), SYSTEM_UI_WINDOW_MS, TimeUnit.MILLISECONDS);
        } catch (ReflectiveOperationException | RuntimeException failed) {
            problem("无法核验来电时的屏幕状态", failed);
        }
    }

    private void dispatch(long ticket) {
        try {
            expand(ticket);
        } catch (PendingIntent.CanceledException cancelled) {
            Log.i(TAG, "来电已撤回");
        } catch (ReflectiveOperationException | RuntimeException failed) {
            problem("无法核验微信来电", failed);
        }
    }

    private void problem(String reason, Exception error) {
        Log.e(TAG, reason + (error == null ? "" : " " + error.getClass().getSimpleName()));
        notify.accept("CALL_ERROR " + reason);
    }

    private boolean ready() throws ReflectiveOperationException {
        if (stopped || outgoing) return false;
        Object task = getTask.invoke(tasks);
        if (task == null || task.getClass().getField("userId").getInt(task) != user) return false;
        ComponentName top = (ComponentName) task.getClass().getField("topActivity").get(task);
        // The family UI and its three apps are the only foreground contexts we own.
        // Leave cellular calls, emergency dialers, permission dialogs and system pickers alone.
        if (top == null || !familyForeground(self, top.getPackageName())) return false;
        int mode = (int) getMode.invoke(audio);
        return eligible((boolean) isInteractive.invoke(power), (boolean) isLocked.invoke(window),
                outgoing, mode != AudioManager.MODE_NORMAL && mode != AudioManager.MODE_RINGTONE,
                WECHAT.equals(top.getPackageName()) && PAGE.equals(top.getClassName()));
    }

    private StatusBarNotification current(int uid) throws ReflectiveOperationException {
        Object result = appNotifications.invoke(notifications, WECHAT, user);
        List<?> records = (List<?>) getList.invoke(result);
        StatusBarNotification found = null;
        for (Object item : records) {
            StatusBarNotification record = (StatusBarNotification) item;
            if (record.getUid() != uid || !WECHAT.equals(record.getPackageName())
                    || record.getTag() != null) continue;
            if (record.getId() == CALL_SERVICE) {
                Notification service = record.getNotification();
                if (!ringingService(service.getChannelId(), service.flags)) return null;
                continue;
            }
            if (record.getId() == INCOMING && record.getPostTime() >= since) found = record;
        }
        return found;
    }

    private void expand(long ticket) throws ReflectiveOperationException, PendingIntent.CanceledException {
        if (!ready()) return;
        int uid = (int) getUid.invoke(packages, WECHAT, 0L, user);
        if (uid < 0) return;
        StatusBarNotification record = current(uid);
        if (record == null) return;
        Notification n = record.getNotification();
        if (!channel(n.getChannelId())) return;
        PendingIntent full = n.fullScreenIntent;
        if (full == null || !full.isActivity() || full.getCreatorUid() != uid
                || !WECHAT.equals(full.getCreatorPackage())) {
            Log.w(TAG, "来电没有可核实的全屏入口");
            return;
        }
        Intent target = (Intent) getIntent.invoke(full);
        if (target == null || !new ComponentName(WECHAT, PAGE).equals(target.getComponent())) {
            problem("微信来电页面与已验证的版本不符", null);
            return;
        }
        // Re-read in case of hang-up, replacement, screen lock, or an existing call.
        StatusBarNotification live = current(uid);
        if (live == null || live.getPostTime() != record.getPostTime()
                || !full.equals(live.getNotification().fullScreenIntent) || !ready()) return;
        synchronized (this) {
            if (stopped || outgoing || ticket != generation) return;
            // Android 13 requires the sender to contribute its permission explicitly when
            // the creator of the full-screen PendingIntent has no visible window.
            ActivityOptions options = ActivityOptions.makeBasic();
            ActivityOptions.class.getMethod("setPendingIntentBackgroundActivityLaunchAllowedByPermission",
                    boolean.class).invoke(options, true);
            full.send(null, 0, null, null, null, null, options.toBundle());
            Log.i(TAG, "已发送微信原始来电全屏入口");
            notify.accept("CALL_SENT");
        }
    }

    @Override public synchronized void close() {
        stopped = true;
        cancelPending();
        delivery.shutdownNow();
    }
}
