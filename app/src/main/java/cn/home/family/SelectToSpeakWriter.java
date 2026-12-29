package cn.home.family;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.function.BooleanSupplier;

/** One privileged operation: append the system Select to Speak service for this user. */
final class SelectToSpeakWriter {
    static final String TARGET = "com.google.android.marvin.talkback/"
            + "com.google.android.accessibility.selecttospeak.SelectToSpeakService";

    private SelectToSpeakWriter() {}

    // The list never leaves the shell. Treat it as quoted data, even if other
    // services have unusual names. Never write back an earlier app-side snapshot.
    static String script(int user) {
        if (user < 0) throw new IllegalArgumentException("Android 用户编号无效");
        return """
                [ "$(/system/bin/id -u </dev/null)" = 0 ] || exit 70
                current() { [ "$(/system/bin/am get-current-user </dev/null)" = '#USER#' ]; }
                services() { /system/bin/settings --user #USER# get secure enabled_accessibility_services </dev/null; }
                current || exit 71
                old=$(services) || exit 72
                case ":$old:" in
                  *:cn.home.family/cn.home.family.FamilyService:*|*:cn.home.family/.FamilyService:*) ;;
                  *) exit 73 ;;
                esac
                echo FH_SPEAK_READY
                IFS= read -r answer && [ "$answer" = APPLY ] || exit 74
                current || exit 71
                now=$(services) || exit 72
                [ "$now" = "$old" ] || exit 75
                case ":$now:" in
                  *:#TARGET#:*) ;;
                  *)
                    next="${now%:}:#TARGET#"
                    /system/bin/settings --user #USER# put secure enabled_accessibility_services "$next" </dev/null >/dev/null || exit 76
                    actual=$(services) || exit 72
                    [ "$actual" = "$next" ] || exit 77 ;;
                esac
                current || exit 71
                echo FH_SPEAK_OK
                """.replace("#USER#", Integer.toString(user)).replace("#TARGET#", TARGET);
    }

    static void enable(int user, BooleanSupplier stillWanted) throws IOException {
        if (!stillWanted.getAsBoolean()) throw new IOException("已取消开启随选朗读");
        Process shell;
        try {
            shell = new ProcessBuilder("su", "-c", script(user)).redirectErrorStream(true).start();
        } catch (IOException | SecurityException e) {
            throw new IOException("无法自动开启随选朗读，请检查 Root 授权", e);
        }
        run(shell, stillWanted, 15_000);
    }

    // Bound the Root prompt as well as the actual command. A late authorization
    // cannot issue APPLY after cancellation, even if su delegated to a daemon.
    static void run(Process shell, BooleanSupplier stillWanted, long timeoutMs) throws IOException {
        FutureTask<String> exchange = new FutureTask<>(() -> {
            try (BufferedReader reader = new BufferedReader(new InputStreamReader(
                    shell.getInputStream(), StandardCharsets.UTF_8));
                 OutputStream input = shell.getOutputStream()) {
                boolean sent = false, verified = false;
                for (String line; (line = reader.readLine()) != null;) {
                    if (!sent && "FH_SPEAK_READY".equals(line)) {
                        if (!stillWanted.getAsBoolean() || Thread.currentThread().isInterrupted()) {
                            return "已取消开启随选朗读";
                        }
                        input.write("APPLY\n".getBytes(StandardCharsets.US_ASCII));
                        input.flush();
                        sent = true;
                    } else if (sent && "FH_SPEAK_OK".equals(line)) verified = true;
                }
                int code = shell.waitFor();
                if (code == 0 && verified) return null;
                return switch (code) {
                    case 71 -> "前台用户已改变，无法确认随选朗读";
                    case 72 -> "无法读取系统无障碍设置";
                    case 73 -> "请先开启家人桌面的无障碍服务";
                    case 75 -> "无障碍服务列表已变化，未更改设置";
                    case 76, 77 -> "系统未确认随选朗读已开启";
                    default -> "无法自动开启随选朗读，请检查 Root 授权";
                };
            }
        });
        Thread pipe = new Thread(exchange, "FamilyHome-SelectToSpeak");
        pipe.setDaemon(true);
        pipe.start();
        try {
            String failure = exchange.get(timeoutMs, TimeUnit.MILLISECONDS);
            if (failure != null) throw new IOException(failure);
        } catch (TimeoutException e) {
            throw new IOException("自动开启随选朗读超时，请检查 Root 授权", e);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IOException("已中断开启随选朗读", e);
        } catch (ExecutionException e) {
            throw new IOException("与 Root 服务通信失败，无法确认随选朗读", e.getCause());
        } finally {
            exchange.cancel(true);
            shell.destroyForcibly();
        }
    }
}
