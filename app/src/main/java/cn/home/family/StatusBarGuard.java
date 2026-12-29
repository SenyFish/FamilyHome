package cn.home.family;

import android.os.Binder;
import android.os.Build;
import android.os.IBinder;
import android.os.Process;

import java.lang.reflect.Method;
import java.util.Arrays;

/** A lease on our own Binder token, held only by the privileged app_process worker. */
final class StatusBarGuard implements AutoCloseable {
    // StatusBarManager, Android 10+. Leave notification alerts, Home, Back and power alone.
    private static final int EXPAND = 0x00010000, RECENT = 0x01000000;
    private static final int QUICK_SETTINGS = 1, NOTIFICATION_SHADE = 4;
    private static final int[] CLEAR = {0, 0};

    interface Endpoint {
        void write(int group, int flags);
        int[] read();
    }

    private final Endpoint endpoint;
    private final int[] held = {0, 0};
    private boolean closed;

    static StatusBarGuard open(int userId) {
        if (userId < 0) throw new IllegalArgumentException("需要明确的 Android 用户编号");
        if (Build.VERSION.SDK_INT < 29) {
            throw new UnsupportedOperationException("核实状态栏和多任务限制需要 Android 10 或更高版本");
        }
        if (Process.myUid() != 0) throw new IllegalStateException("控制状态栏和多任务需要 Root");
        try {
            return new StatusBarGuard(new SystemBar(userId));
        } catch (ReflectiveOperationException | SecurityException e) {
            throw new IllegalStateException("系统未提供可核实的状态栏控制接口", e);
        }
    }

    StatusBarGuard(Endpoint endpoint) {
        this.endpoint = endpoint;
        verify(CLEAR);
    }

    synchronized void apply(boolean shade, boolean recents) {
        if (closed) throw new IllegalStateException("状态栏控制已释放");
        int[] wanted = {(shade ? EXPAND : 0) | (recents ? RECENT : 0),
                shade ? QUICK_SETTINGS | NOTIFICATION_SHADE : 0};
        try {
            for (int i = 0; i < wanted.length; i++) {
                if (wanted[i] == held[i]) continue;
                // A failed Binder reply doesn't imply the service ignored the request.
                // Keep both old and requested flags marked for release until read-back.
                held[i] |= wanted[i];
                endpoint.write(i, wanted[i]);
            }
            verify(wanted);
            System.arraycopy(wanted, 0, held, 0, held.length);
        } catch (RuntimeException failure) {
            try { close(); }
            catch (RuntimeException release) { failure.addSuppressed(release); }
            throw failure;
        }
    }

    private void verify(int[] wanted) {
        if (!Arrays.equals(wanted, endpoint.read())) {
            throw new IllegalStateException("系统回读的状态栏或多任务限制不符");
        }
    }

    @Override public synchronized void close() {
        if (closed) return;
        closed = true;
        RuntimeException failure = null;
        for (int i = 0; i < held.length; i++) {
            if (held[i] == 0) continue;
            try { endpoint.write(i, 0); }
            catch (RuntimeException e) {
                if (failure == null) failure = e;
                else failure.addSuppressed(e);
            }
        }
        if (failure != null) throw failure;
        verify(CLEAR);
    }

    // StatusBarManagerService also drops this specific token on Binder death. Never
    // use the shared shell token or the display-wide aggregate as an ownership test.
    private static final class SystemBar implements Endpoint {
        private final Binder token = new Binder();
        private final int user;
        private final Object service;
        private final Method[] set;
        private final Method get;

        SystemBar(int user) throws ReflectiveOperationException {
            this.user = user;
            String name = "com.android.internal.statusbar.IStatusBarService";
            Object binder = Class.forName("android.os.ServiceManager").getMethod("getService", String.class)
                    .invoke(null, "statusbar");
            service = Class.forName(name + "$Stub").getMethod("asInterface", IBinder.class)
                    .invoke(null, binder);
            if (service == null) throw new IllegalStateException("系统状态栏服务不可用");
            Class<?> api = Class.forName(name);
            Class<?>[] args = {int.class, IBinder.class, String.class, int.class};
            set = new Method[]{api.getMethod("disableForUser", args), api.getMethod("disable2ForUser", args)};
            get = api.getMethod("getDisableFlags", IBinder.class, int.class);
        }

        @Override public void write(int group, int flags) {
            try {
                set[group].invoke(service, flags, token, "cn.home.family", user);
            } catch (ReflectiveOperationException e) {
                throw new IllegalStateException("系统拒绝更改状态栏或多任务限制", e);
            }
        }

        @Override public int[] read() {
            try {
                return (int[]) get.invoke(service, token, user);
            } catch (ReflectiveOperationException | ClassCastException e) {
                throw new IllegalStateException("无法核实状态栏和多任务限制", e);
            }
        }
    }
}
