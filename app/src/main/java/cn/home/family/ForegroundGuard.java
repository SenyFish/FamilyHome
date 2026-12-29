package cn.home.family;

import android.content.ComponentName;
import android.content.Intent;
import android.content.pm.ActivityInfo;
import android.content.pm.ApplicationInfo;
import android.os.Bundle;
import android.os.IBinder;
import android.os.Process;
import android.view.Display;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.Arrays;
import java.util.HashSet;
import java.util.Set;
import java.util.function.Consumer;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Observes resumed activities in the root worker. Never removes, clears or force-stops tasks. */
final class ForegroundGuard implements AutoCloseable {
    private final int user;
    private final ComponentName home;
    private final Set<String> allowed;
    private final Consumer<String> notify;
    private final Pattern event;
    private final Endpoint device;
    private String temporary;
    private boolean entered;
    private Focus returning;
    private boolean closed;

    // Android WindowConfiguration activity types, not package or activity-name guesses.
    private static final int RECENTS = 3, DREAM = 5;

    record Focus(int user, int display, int task, int type, ComponentName top, boolean system) {
        boolean systemSurface() {
            if (type == RECENTS || type == DREAM) return true;
            String pkg = top.getPackageName();
            return system && ("android".equals(pkg) || "com.android.systemui".equals(pkg));
        }
    }

    interface Endpoint {
        boolean unlocked(int user) throws ReflectiveOperationException;
        Focus focus() throws ReflectiveOperationException;
        int start(Intent intent, int user) throws ReflectiveOperationException;
    }

    ForegroundGuard(int user, String self, String[] packages, Consumer<String> notify) {
        this(user, self, packages, notify, AndroidTasks.open());
    }

    ForegroundGuard(int user, String self, String[] packages, Consumer<String> notify, Endpoint device) {
        this.user = user;
        this.home = new ComponentName(self, "cn.home.family.HomeActivity");
        this.allowed = new HashSet<>(Arrays.asList(packages));
        this.allowed.add(self);
        this.notify = notify;
        this.event = Pattern.compile(filter(user));
        this.device = device;
    }

    // logcat -b events -v raw -e uses ECMAScript. The caller limits the tag and the writer UID.
    static String filter(int user) {
        if (user < 0) throw new IllegalArgumentException("Android 用户编号无效");
        return "^\\[" + user + ",([A-Za-z][A-Za-z0-9_.]*/[^,/\\r\\n]+),[^\\r\\n]*\\]$";
    }

    /** Only the authenticated settings flow may grant the resolved system package. */
    synchronized void admin(String pkgOrNull) {
        if (closed) return;
        temporary = pkgOrNull;
        entered = false;
    }

    synchronized void onEvent(String rawLine) {
        if (closed || rawLine == null) return;
        Matcher match = event.matcher(rawLine);
        if (!match.matches()) return;
        ComponentName resumed = ComponentName.unflattenFromString(match.group(1));
        if (resumed == null) return;
        // A different resumed component ends the previous visit even if this log entry is
        // already stale when inspected. Never let de-duplication mask a rapid second launch.
        if (returning != null && !resumed.equals(returning.top())) returning = null;
        if (entered && familyApp(resumed.getPackageName())) admin(null);
        // Ordinary navigation inside WeChat and the other allowed apps needs no Binder queries.
        if (temporary == null && returning == null && allowed.contains(resumed.getPackageName())) return;
        check(resumed);
    }

    /** A locked screen might keep its previous task when the user unlocks. */
    synchronized void recheck() {
        if (!closed) check(null);
    }

    private boolean familyApp(String pkg) {
        if (home.getPackageName().equals(pkg)) return true;
        for (Apps app : Apps.values()) if (app.pkg.equals(pkg)) return true;
        return false;
    }

    private void check(ComponentName resumed) {
        Focus now;
        try {
            if (!device.unlocked(user)) return;
            now = device.focus();
        } catch (ReflectiveOperationException | RuntimeException e) {
            notify.accept("GUARD_ERROR 无法核实当前用户、锁屏或前台应用");
            return;
        }
        if (now == null || now.user() != user || now.display() != Display.DEFAULT_DISPLAY
                || now.top() == null || (resumed != null && !resumed.equals(now.top()))) return;
        String pkg = now.top().getPackageName();
        if (pkg.equals(temporary)) {
            entered = true;
            returning = null;
            return;
        }
        if (allowed.contains(pkg) || now.systemSurface()) {
            // A pending settings launch can overlap an older event from our own activity.
            // Runtime permission dialogs and phone screens are not a return to the family UI.
            if (temporary != null && familyApp(pkg) && (entered || !home.getPackageName().equals(pkg))) {
                admin(null);
            }
            returning = null;
            return;
        }
        // The window manager may report the same transition twice while Home is coming up.
        // A fresh explicit check or a later visit after Home must be able to act again.
        if (resumed != null && now.equals(returning)) return;
        returning = null;
        admin(null);
        Intent intent = new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME)
                .setComponent(home).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        try {
            int result = device.start(intent, user);
            // START_SUCCESS, START_TASK_TO_FRONT, START_DELIVERED_TO_TOP.
            if (result == 0 || result == 2 || result == 3) returning = now;
            else notify.accept("GUARD_ERROR 系统拒绝返回家人桌面，结果 " + result);
        } catch (ReflectiveOperationException | RuntimeException e) {
            notify.accept("GUARD_ERROR 无法打开家人桌面");
        }
    }

    @Override public synchronized void close() {
        closed = true;
        temporary = null;
        returning = null;
    }

    /** The privileged process has no Activity or app Context. Resolve Binder interfaces just once. */
    private static final class AndroidTasks implements Endpoint {
        private final Object tasks, activity, power, window;
        private final Method focused, currentUser, interactive, keyguard, start;
        private final Field owner, display, task, type, top, details;

        static AndroidTasks open() {
            if (Process.myUid() != 0) throw new IllegalStateException("核对前台应用需要 Root");
            try {
                return new AndroidTasks();
            } catch (ReflectiveOperationException | SecurityException e) {
                throw new IllegalStateException("系统未提供前台应用控制接口", e);
            }
        }

        private static Object service(String name, Class<?> api) throws ReflectiveOperationException {
            Object binder = Class.forName("android.os.ServiceManager")
                    .getMethod("getService", String.class).invoke(null, name);
            Object result = Class.forName(api.getName() + "$Stub")
                    .getMethod("asInterface", IBinder.class).invoke(null, binder);
            if (result == null) throw new IllegalStateException("前台应用系统服务不可用");
            return result;
        }

        AndroidTasks() throws ReflectiveOperationException {
            Class<?> atm = Class.forName("android.app.IActivityTaskManager");
            Class<?> am = Class.forName("android.app.IActivityManager");
            Class<?> pm = Class.forName("android.os.IPowerManager");
            Class<?> wm = Class.forName("android.view.IWindowManager");
            tasks = service("activity_task", atm);
            activity = service("activity", am);
            power = service("power", pm);
            window = service("window", wm);
            focused = atm.getMethod("getFocusedRootTaskInfo");
            currentUser = am.getMethod("getCurrentUserId");
            interactive = pm.getMethod("isInteractive");
            keyguard = wm.getMethod("isKeyguardLocked");
            start = atm.getMethod("startActivityAsUser", Class.forName("android.app.IApplicationThread"),
                    String.class, String.class, Intent.class, String.class, IBinder.class, String.class,
                    int.class, int.class, Class.forName("android.app.ProfilerInfo"), Bundle.class, int.class);
            Class<?> info = Class.forName("android.app.TaskInfo");
            owner = info.getField("userId");
            display = info.getField("displayId");
            task = info.getField("taskId");
            type = info.getField("topActivityType");
            top = info.getField("topActivity");
            details = info.getField("topActivityInfo");
        }

        @Override public boolean unlocked(int user) throws ReflectiveOperationException {
            return (boolean) interactive.invoke(power) && !(boolean) keyguard.invoke(window)
                    && (int) currentUser.invoke(activity) == user;
        }

        @Override public Focus focus() throws ReflectiveOperationException {
            Object state = focused.invoke(tasks);
            if (state == null) return null;
            ComponentName component = (ComponentName) top.get(state);
            if (component == null) return null;
            int user = owner.getInt(state);
            ActivityInfo info = (ActivityInfo) details.get(state);
            ApplicationInfo app = info == null ? null : info.applicationInfo;
            // Multi-window tasks can contain a top activity belonging to a different profile.
            if (app != null && (app.uid < 0 || app.uid / 100_000 != user
                    || !component.getPackageName().equals(app.packageName))) return null;
            return new Focus(user, display.getInt(state), task.getInt(state), type.getInt(state),
                    component, app != null && (app.flags & ApplicationInfo.FLAG_SYSTEM) != 0);
        }

        @Override public int start(Intent intent, int user) throws ReflectiveOperationException {
            return (int) start.invoke(tasks, null, intent.getComponent().getPackageName(), null,
                    intent, null, null, null, -1, 0, null, null, user);
        }
    }
}
