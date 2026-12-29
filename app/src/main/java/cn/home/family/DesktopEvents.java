package cn.home.family;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.function.Consumer;

/** One filtered, blocking event stream. It exists only while the family desktop is active. */
@androidx.annotation.RequiresApi(33)
final class DesktopEvents implements AutoCloseable {
    private final Process stream;
    private final Thread reader;
    private volatile boolean closing;

    DesktopEvents(int user, ForegroundGuard tasks, IncomingCalls calls, Consumer<String> notify)
            throws IOException {
        // Event buffer of system_server only. Never collect app logs, notification bodies,
        // view contents or a file of activity history.
        String filter = CallInvitation.filter(user) + "|" + ForegroundGuard.filter(user);
        stream = new ProcessBuilder("/system/bin/logcat", "-b", "events", "--uid=1000",
                "-T", "1", "-v", "raw", "-e", filter, "notification_enqueue:I",
                "notification_canceled:I", "wm_set_resumed_activity:I", "*:S")
                .redirectError(ProcessBuilder.Redirect.INHERIT).start();
        reader = new Thread(() -> {
            try (BufferedReader input = new BufferedReader(new InputStreamReader(
                    stream.getInputStream(), StandardCharsets.UTF_8))) {
                for (String line; !closing && (line = input.readLine()) != null;) {
                    tasks.onEvent(line);
                    calls.onEvent(line);
                }
                if (!closing) notify.accept("FATAL 系统事件流已中断");
            } catch (IOException | RuntimeException error) {
                if (!closing) notify.accept("FATAL 无法读取系统事件 " + error.getClass().getSimpleName());
            }
        }, "Family-events");
        reader.setDaemon(true);
    }

    void start() { reader.start(); }

    @Override public void close() {
        closing = true;
        stream.destroy();
    }
}
