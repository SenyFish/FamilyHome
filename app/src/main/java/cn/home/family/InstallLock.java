package cn.home.family;

import android.content.Context;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageManager;
import android.os.UserHandle;
import android.os.UserManager;

import java.io.BufferedReader;
import java.io.File;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.regex.Pattern;

/** Opt-in, per-user restriction. Only change() may start a privileged process. */
final class InstallLock {
    private InstallLock() {}

    enum State { OPEN, OUR_LOCK, OTHER_LOCK, UNKNOWN }

    static State state(Context context) {
        return inspect(new Phone(context));
    }

    // Called on a worker thread. Serialize changes, never block state() on a Root prompt.
    static synchronized String change(Context context, boolean lock) throws Exception {
        return update(new Phone(context), lock);
    }

    interface Policy {
        boolean restricted();
        boolean marked();
        void mark(boolean own);
        void checkApps();
        void run(boolean lock, Runnable beforeWrite) throws Exception;
    }

    static State inspect(Policy policy) {
        try {
            if (!policy.restricted()) return State.OPEN;
            return policy.marked() ? State.OUR_LOCK : State.OTHER_LOCK;
        } catch (RuntimeException unavailable) {
            return State.UNKNOWN;
        }
    }

    static String update(Policy policy, boolean lock) throws Exception {
        State before = inspect(policy);
        if (before == State.UNKNOWN) throw new IllegalStateException("无法读取系统安装限制，未更改");
        if (before == State.OTHER_LOCK) {
            throw new IllegalStateException("已有其他安装限制，请由原管理方解除");
        }
        // An external reset can leave a stale marker. Never use it as proof the lock is active.
        if (before == State.OPEN && policy.marked()) policy.mark(false);
        if (lock && before == State.OUR_LOCK) return "已开启禁装";
        if (!lock && before == State.OPEN) return "已解除禁装";
        if (lock) policy.checkApps();

        try {
            policy.run(lock, () -> {
                // The user can spend an arbitrary time in the Root permission dialog.
                if (lock) policy.checkApps();
                if (inspect(policy) != before) {
                    throw new IllegalStateException("等待授权时安装限制已变化，请重新查看");
                }
                // Write ahead so an app restart after pm runs still permits family maintenance.
                if (lock) policy.mark(true);
            });
        } catch (Exception failure) {
            // A dead shell may have changed the restriction. Retain the journal if uncertain.
            if (inspect(policy) == State.OPEN && policy.marked()) policy.mark(false);
            throw failure;
        }

        State after = inspect(policy);
        if (after == State.UNKNOWN) {
            throw new IllegalStateException("无法回读系统安装限制，请重新查看，暂不能确认结果");
        }
        if (after == State.OPEN && policy.marked()) policy.mark(false);
        if (after != (lock ? State.OUR_LOCK : State.OPEN)) {
            throw new IllegalStateException(lock ? "系统未确认禁装生效" : "系统仍限制安装，未能解锁");
        }
        return lock ? "已禁止安装和更新应用" : "已解除禁装，维护后请重新开启";
    }

    private static final class Phone implements Policy {
        private final Context context;

        Phone(Context context) { this.context = context; }

        @Override public boolean restricted() {
            UserManager users = context.getSystemService(UserManager.class);
            if (users == null) throw new IllegalStateException("系统用户服务不可用");
            return users.hasUserRestriction(UserManager.DISALLOW_INSTALL_APPS);
        }

        private File marker() {
            File directory = context.getNoBackupFilesDir();
            if (directory == null) throw new IllegalStateException("无法读取本机禁装记录");
            return new File(directory, "no_install_apps.owner");
        }

        @Override public boolean marked() { return marker().isFile(); }

        @Override public void mark(boolean own) {
            try {
                if (own) Files.createFile(marker().toPath());
                else Files.deleteIfExists(marker().toPath());
            } catch (IOException | SecurityException failure) {
                throw new IllegalStateException(own ? "不能保存禁装记录，未执行命令"
                        : "系统限制已解除，但未能清理本机禁装记录", failure);
            }
        }

        @Override public void checkApps() {
            checkApp("com.tencent.mm", "微信");
            checkApp("com.ss.android.ugc.aweme", "抖音");
            checkApp("com.phoenix.read", "红果短剧");
        }

        private void checkApp(String pkg, String name) {
            try {
                ApplicationInfo info = context.getPackageManager().getApplicationInfo(pkg, 0);
                if ((info.flags & ApplicationInfo.FLAG_INSTALLED) == 0 || !info.enabled
                        || (info.flags & ApplicationInfo.FLAG_SUSPENDED) != 0) {
                    throw new IllegalStateException("请先安装并启用" + name + "标准版");
                }
            } catch (PackageManager.NameNotFoundException e) {
                throw new IllegalStateException("未找到" + name + "标准版，请先安装", e);
            } catch (SecurityException e) {
                throw new IllegalStateException("系统不允许检查" + name + "，未开启禁装", e);
            }
        }

        @Override public void run(boolean lock, Runnable beforeWrite) throws Exception {
            // Android UIDs contain the user number. Cross-check both the public UserHandle
            // and the foreground user in the Root shell. Never assume user 0.
            int user = android.os.Process.myUid() / 100_000;
            if (!UserHandle.getUserHandleForUid(user * 100_000).equals(android.os.Process.myUserHandle())) {
                throw new IllegalStateException("无法确认当前 Android 用户，未更改");
            }
            runRoot(user, lock, beforeWrite);
        }
    }

    private static final String READY = "FAMILY_HOME_PM_READY";
    private static final Pattern SUPPORTED = Pattern.compile(
            "\\s*(?:pm\\s+)?set-user-restriction\\s+\\[?--user\\s+\\S+\\s+\\S+\\s+\\S+.*");

    static boolean supportsCommand(String line) {
        return SUPPORTED.matcher(line).matches();
    }

    static String script(int user, boolean lock) {
        if (user < 0) throw new IllegalArgumentException("Android 用户编号无效");
        String checkUser = "[ \"$(/system/bin/am get-current-user)\" = '" + user + "' ] || exit 72\n";
        // AOSP's default help handler prints valid help and returns -1 (shell status 255).
        // Read the advertised syntax before sending any input to this single su session.
        return "[ \"$(/system/bin/id -u)\" = 0 ] || exit 70\n" + checkUser
                + "/system/bin/pm help\nh=$?\n[ \"$h\" = 0 ] || [ \"$h\" = 255 ] || exit 71\n"
                + "printf '\\n" + READY + "\\n'\n"
                + "IFS= read -r answer && [ \"$answer\" = APPLY ] || exit 73\n"
                + checkUser
                + "exec /system/bin/pm set-user-restriction --user " + user
                + " no_install_apps " + (lock ? "1" : "0");
    }

    private static void runRoot(int user, boolean lock, Runnable beforeWrite) throws Exception {
        Process process;
        try {
            process = new ProcessBuilder("su", "-c", script(user, lock))
                    .redirectErrorStream(true).start();
        } catch (IOException | SecurityException failure) {
            throw new IllegalStateException("无法启动 su，请检查 Root 授权", failure);
        }
        try (BufferedReader reader = new BufferedReader(new InputStreamReader(
                    process.getInputStream(), StandardCharsets.UTF_8));
             OutputStream input = process.getOutputStream()) {
            boolean supported = false, submitted = false;
            String line;
            while ((line = reader.readLine()) != null) {
                if (submitted) continue; // Drain command output without storing or displaying it.
                if (supportsCommand(line)) supported = true;
                if (!READY.equals(line)) continue;
                if (!supported) throw new IllegalStateException("本机 pm 未列出按用户设置限制的命令，未更改");
                beforeWrite.run();
                input.write("APPLY\n".getBytes(StandardCharsets.US_ASCII));
                input.flush();
                submitted = true;
            }
            int code = process.waitFor();
            if (!submitted) {
                if (code == 71) throw new IllegalStateException("无法读取本机 pm 帮助，未更改");
                if (code == 72) throw new IllegalStateException("无法确认当前前台用户，未更改");
                throw new IllegalStateException("未获得 Root 授权或 su 提前退出，退出码 " + code);
            }
            if (code == 72) throw new IllegalStateException("前台用户已改变，未更改");
            if (code != 0) throw new IllegalStateException("设置安装限制失败，退出码 " + code);
        } catch (InterruptedException failure) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("Root 操作中断，请重新查看禁装状态", failure);
        } catch (IOException failure) {
            throw new IllegalStateException("与 su 通信失败，请重新查看禁装状态", failure);
        } finally {
            process.destroy();
        }
    }
}
