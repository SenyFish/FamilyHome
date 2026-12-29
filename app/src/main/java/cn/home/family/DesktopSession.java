package cn.home.family;

import android.content.Context;
import android.os.UserHandle;
import android.util.Log;

import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;
import java.util.function.BiConsumer;

/** One private, ordered request/response stream to the signed APK's privileged entry point. */
final class DesktopSession implements AutoCloseable {
    private static final String END = "EOF";
    private final Process process;
    private final BufferedWriter writer;
    private final BiConsumer<DesktopSession,String> callback;
    private final LinkedBlockingQueue<String> responses = new LinkedBlockingQueue<>();
    private volatile boolean closing;
    private String temporary;

    static String command(String source) {
        if (source == null || !source.startsWith("/") || !source.endsWith(".apk")
                || source.contains("'") || source.contains("\n") || source.contains("\r")) {
            throw new IllegalStateException("应用安装位置无效");
        }
        return "CLASSPATH='" + source + "' exec /system/bin/app_process /system/bin " +
                "--nice-name=cn.home.family:desktop cn.home.family.FamilyWorker";
    }

    DesktopSession(Context c, BiConsumer<DesktopSession,String> callback) throws IOException {
        this.callback = callback;
        String command = command(c.getApplicationInfo().sourceDir);
        process = new ProcessBuilder("su", "-c", command).redirectErrorStream(true).start();
        writer = new BufferedWriter(new OutputStreamWriter(process.getOutputStream(), StandardCharsets.UTF_8));
        Thread reader = new Thread(() -> read(callback), "Family-desktop-reader");
        reader.setDaemon(true);
        reader.start();
    }

    private void read(BiConsumer<DesktopSession,String> callback) {
        try (BufferedReader input = new BufferedReader(new InputStreamReader(
                process.getInputStream(), StandardCharsets.UTF_8))) {
            for (String line; (line = input.readLine()) != null;) {
                if (!line.startsWith("FH ")) continue;
                String event = line.substring(3);
                if (event.startsWith("GUARD_ERROR ") || event.startsWith("CALL_ERROR ")
                        || event.startsWith("FATAL ") || "CALL_SENT".equals(event)) {
                    callback.accept(this, event);
                } else responses.offer(event);
            }
        } catch (IOException error) {
            if (!closing) Log.e("FamilyDesktop", "无法读取桌面进程状态");
        } finally {
            responses.offer(END);
            if (!closing) callback.accept(this, "FATAL 桌面保护进程已退出");
        }
    }

    private void expect(String expected, long seconds) throws Exception {
        String response = responses.poll(seconds, TimeUnit.SECONDS);
        if (response == null) throw new IllegalStateException("等待桌面保护超时，请检查 Root 授权");
        if (response.startsWith("ERROR ")) throw new IllegalStateException(response.substring(6));
        if (END.equals(response)) throw new IllegalStateException("桌面进程已退出，请检查 Root 授权");
        if (!expected.equals(response)) throw new IllegalStateException("桌面进程返回了未知状态");
    }

    private void send(String command, String expected) throws Exception {
        if (closing && !"STOP".equals(command)) throw new IllegalStateException("桌面进程已经退出");
        try {
            writer.write(command);
            writer.newLine();
            writer.flush();
            expect(expected, 10);
        } catch (Exception problem) {
            // Replies are ordered. A late acknowledgement must never be accepted for
            // another request or leave a temporary system package authorized.
            if (!closing) {
                disconnect();
                callback.accept(this, "FATAL 桌面保护通信已中断");
            }
            throw problem;
        }
    }

    void open(Context c, String[] packages, boolean recent) throws Exception {
        expect("HELLO", 60);
        int user = android.os.Process.myUid() / 100_000;
        if (!UserHandle.getUserHandleForUid(user * 100_000).equals(android.os.Process.myUserHandle())
                || !HomeSelection.resolvesHere(c)) throw new IllegalStateException("默认桌面或用户已变更");
        send("START " + user + " " + c.getPackageName() + (recent ? " 1 " : " 0 ")
                + String.join(",", packages), "READY");
    }

    void admin(String pkg) throws Exception {
        if (pkg == null && temporary == null) return;
        send("ADMIN " + (pkg == null ? "-" : pkg), "OK");
        temporary = pkg;
    }

    void dial(boolean active) throws Exception { send(active ? "DIAL 1" : "DIAL 0", "OK"); }
    void recents(boolean block) throws Exception { send(block ? "RECENT 1" : "RECENT 0", "OK"); }
    void recheck() throws Exception { send("CHECK", "OK"); }

    @Override public void close() throws Exception {
        closing = true;
        try {
            send("STOP", "STOPPED");
            if (!process.waitFor(10, TimeUnit.SECONDS) || process.exitValue() != 0) {
                throw new IllegalStateException("系统未确认桌面保护已退出");
            }
        } finally {
            disconnect();
        }
    }

    void disconnect() {
        closing = true;
        // EOF also reaches the worker when su delegates to the device's Root manager.
        try { writer.close(); }
        catch (IOException error) { Log.w("FamilyDesktop", "桌面进程管道已关闭"); }
        if (process.isAlive()) process.destroy();
    }
}
