package cn.home.family;

import android.os.Build;
import android.os.Looper;
import android.util.Log;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;

/**
 * Entry point for app_process, loaded from the installed, signed APK. The only
 * control channel is the private pipe inherited from this app. EOF ends the lease.
 */
public final class FamilyWorker {
    private static void reply(String message) {
        System.out.println("FH " + message);
        System.out.flush();
    }

    private static boolean bit(String field) {
        if ("1".equals(field)) return true;
        if ("0".equals(field)) return false;
        throw new IllegalArgumentException("开关值无效");
    }

    private static void run() throws Exception {
        if (android.os.Process.myUid() != 0) throw new IllegalStateException("请授予家人桌面 Root 权限");
        if (Build.VERSION.SDK_INT < 33) throw new IllegalStateException("桌面保护需要 Android 13 或更高版本");
        Looper.prepareMainLooper();
        BufferedReader input = new BufferedReader(new InputStreamReader(System.in, StandardCharsets.UTF_8));
        reply("HELLO");
        String first = input.readLine();
        if (first == null) return;
        String[] config = first.split(" ", -1);
        if (config.length != 5 || !"START".equals(config[0])) throw new IllegalArgumentException("桌面保护参数无效");
        int user = Integer.parseInt(config[1]);
        String self = config[2];
        boolean recent = bit(config[3]);
        String[] packages = config[4].split(",", -1);
        try (StatusBarGuard bars = StatusBarGuard.open(user);
             ForegroundGuard tasks = new ForegroundGuard(user, self, packages, FamilyWorker::reply);
             IncomingCalls calls = new IncomingCalls(user, self, FamilyWorker::reply);
             DesktopEvents events = new DesktopEvents(user, tasks, calls, FamilyWorker::reply)) {
            bars.apply(true, recent);
            events.start();
            tasks.recheck();
            reply("READY");
            for (String line; (line = input.readLine()) != null;) {
                if ("STOP".equals(line)) break;
                if ("CHECK".equals(line)) tasks.recheck();
                else if (line.startsWith("RECENT ")) bars.apply(true, bit(line.substring(7)));
                else if (line.startsWith("DIAL ")) calls.outgoing(bit(line.substring(5)));
                else if (line.startsWith("ADMIN ")) {
                    String name = line.substring(6);
                    tasks.admin("-".equals(name) ? null : name);
                } else throw new IllegalArgumentException("未知桌面保护指令");
                reply("OK");
            }
        }
        reply("STOPPED");
    }

    public static void main(String[] args) {
        int status = 0;
        try {
            run();
        } catch (Exception | LinkageError problem) {
            status = 1;
            String message = problem instanceof IllegalStateException || problem instanceof IllegalArgumentException
                    ? problem.getMessage() : "系统不支持所需接口，桌面保护未完成";
            if (message == null || message.indexOf('\n') >= 0) message = "桌面保护失败";
            StringBuilder cause = new StringBuilder();
            for (Throwable e = problem; e != null; e = e.getCause()) {
                if (cause.length() != 0) cause.append('/');
                cause.append(e.getClass().getSimpleName());
                if (e.getStackTrace().length > 0) {
                    StackTraceElement site = e.getStackTrace()[0];
                    cause.append('@').append(site.getFileName()).append(':').append(site.getLineNumber());
                }
            }
            Log.e("FamilyWorker", message + " " + cause);
            reply("ERROR " + message);
        }
        System.exit(status);
    }
}
