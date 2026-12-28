package cn.home.family;

import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

/**
 * One explicitly started call, one su session. The caller serializes operations on a
 * worker. close() can be called from any thread, including during authorization or a read.
 */
final class RootScreen implements AutoCloseable {
    private static final int HEADER = 16, FRAME = HEADER + 1080 * 2400 * 4;
    private static final int AUTH_SECONDS = 60, CALL_SECONDS = 40;

    // Immutable program. stdin is a small data protocol, never executable shell text.
    // A short deadline covers each child even when killing su doesn't kill its descendants.
    // A second check after screencap invalidates a frame if focus changed while capturing.
    private static final String SCRIPT = """
            [ "$(/system/bin/id -u)" = 0 ] || exit 1
            exec /system/bin/toybox timeout -s KILL 45 /system/bin/sh -c '
            set -o pipefail || exit 1
            reject() { printf "%s" "$1"; exit 1; }
            wechat() {
                focus=$(/system/bin/toybox timeout -s KILL 3 /system/bin/dumpsys window displays </dev/null |
                    /system/bin/grep -E "^[[:space:]]*mCurrentFocus=") || return 1
                case "$focus" in *"
            "*) return 1;; esac
                printf "%s\\n" "$focus" | /system/bin/grep -Eq "^[[:space:]]*mCurrentFocus=Window[{][[:xdigit:]]+[[:space:]]+u0[[:space:]]+com[.]tencent[.]mm/[^}[:space:]]+[}][[:space:]]*$"
            }
            printf R
            IFS= read -r mode || exit 1
            case "$mode" in L|P) ;; *) reject B;; esac
            doneTap=0
            framed=0
            printf K
            while read -r op x y extra; do
                case "$op" in
                    F)
                        [ -z "$x$y$extra" ] || reject B
                        wechat || reject W
                        captured="$focus"
                        printf F
                        /system/bin/toybox timeout -s KILL 5 /system/bin/screencap </dev/null || exit 1
                        wechat && [ "$captured" = "$focus" ] || reject W
                        framed=1
                        ;;
                    T|C)
                        [ -z "$extra" ] && [ "$framed" = 1 ] && [ "$doneTap" = 0 ] || reject B
                        case "$x" in ""|0*|*[!0-9]*|?????*) reject B;; esac
                        case "$y" in ""|0*|*[!0-9]*|?????*) reject B;; esac
                        if [ "$op" = C ]; then
                            [ "$mode" = L ] && [ "$x" -ge 556 ] && [ "$x" -le 586 ] &&
                                [ "$y" -ge 1777 ] && [ "$y" -le 1815 ] || reject B
                            doneTap=1
                        elif [ "$x" -ge 1003 ] && [ "$x" -le 1027 ]; then
                            [ "$y" -ge 2080 ] && [ "$y" -le 2249 ] || reject B
                        else
                            [ "$x" -ge 650 ] && [ "$x" -le 674 ] &&
                                [ "$y" -ge 1539 ] && [ "$y" -le 1733 ] || reject B
                        fi
                        framed=0
                        wechat && [ "$captured" = "$focus" ] || reject W
                        printf Q
                        IFS= read -r confirm && [ "$confirm" = Y ] || exit 1
                        wechat && [ "$captured" = "$focus" ] || reject W
                        /system/bin/toybox timeout -s KILL 3 /system/bin/cmd input tap "$x" "$y" </dev/null >/dev/null || reject I
                        ;;
                    *) reject B;;
                esac
                printf K
            done
            '
            """;

    interface Commit { void run() throws IOException; }
    interface Permit { void send(int x,int y,Commit operation) throws IOException; }
    private final Permit permit;
    private final boolean rehearsal;
    private final CountDownLatch authorized = new CountDownLatch(1);
    private final CountDownLatch stopped = new CountDownLatch(1);
    private volatile boolean expired;
    private OutputStream commands;
    private boolean ready, inFrame, framed, finalSent;
    private final byte[] one = new byte[1];

    // Never read a possibly blocked Process pipe on the caller thread. Two small reusable
    // blocks provide backpressure. The third queue slot is reserved for EOF or cancellation.
    private static final class Block {
        final byte[] bytes;
        int length;
        Block(int size) { bytes = new byte[size]; }
    }

    private static final Block END = new Block(0);
    private final Block first = new Block(32768), second = new Block(32768);
    private final ArrayBlockingQueue<Block> free = new ArrayBlockingQueue<>(2);
    private final ArrayBlockingQueue<Block> data = new ArrayBlockingQueue<>(3);
    private Block current;
    private int at;

    RootScreen(boolean rehearsal,Permit permit) throws IOException {
        this.permit=java.util.Objects.requireNonNull(permit);
        this.rehearsal = rehearsal;
        free.add(first);
        free.add(second);
    }

    synchronized void ready() throws IOException {
        checkOpen();
        if (ready) return;
        Process process;
        try {
            process = new ProcessBuilder("su", "-c", SCRIPT)
                    .redirectErrorStream(false).redirectError(new File("/dev/null")).start();
        } catch (IOException | SecurityException e) {
            throw failure("无法启动 su，请检查 Root 授权");
        }
        connect(process);
    }

    private void connect(Process process) throws IOException {
        commands = process.getOutputStream();
        Thread reader = new Thread(() -> pump(process.getInputStream()), "FamilyScreen-reader");
        Thread lifetime = new Thread(() -> supervise(process, reader), "FamilyScreen-lifetime");
        reader.setDaemon(true);
        lifetime.setDaemon(true);
        lifetime.start();
        reader.start();
        expect('R');
        send(rehearsal ? "P\n" : "L\n");
        expect('K');
        ready = true;
        authorized.countDown();
    }

    private void supervise(Process process, Thread reader) {
        try {
            if (!authorized.await(AUTH_SECONDS, TimeUnit.SECONDS)
                    || !stopped.await(CALL_SECONDS, TimeUnit.SECONDS)) expired = true;
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        } finally {
            close();
            reader.interrupt();
            // EOF terminates the inner shell even if su delegates to a separate Root daemon.
            try {
                process.getOutputStream().close();
            } catch (IOException ignored) {
                // Terminate the child regardless of a broken pipe.
            }
            process.destroyForcibly();
        }
    }

    private void pump(InputStream stream) {
        try (InputStream pipe = stream) {
            while (stopped.getCount() != 0) {
                Block block = free.take();
                block.length = pipe.read(block.bytes);
                if (block.length < 0) break;
                if (block.length == 0) free.add(block);
                else data.add(block);
            }
        } catch (IOException e) {
            // Consumers receive an explicit session or Root error via END below.
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        } finally {
            data.offer(END);
            if (stopped.getCount() == 0) eraseBuffers();
        }
    }

    private void eraseBuffers() {
        Arrays.fill(first.bytes, (byte) 0);
        Arrays.fill(second.bytes, (byte) 0);
    }

    private int receive(byte[] dst, int offset, int count) throws IOException {
        checkOpen();
        if (current == null) {
            try {
                current = data.take();
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                throw failure("微信辅助已中断");
            }
            checkOpen();
            if (current == END) throw failure(ready ? "微信取屏通道中断，未能确认结果"
                    : "未获得 Root 授权或手机不支持取屏通道");
            at = 0;
        }
        int n = Math.min(count, current.length - at);
        System.arraycopy(current.bytes, at, dst, offset, n);
        at += n;
        if (at == current.length) {
            Arrays.fill(current.bytes, 0, current.length, (byte) 0);
            free.add(current);
            current = null;
        }
        checkOpen();
        return n;
    }

    private void send(String message) throws IOException {
        // At most one short ASCII record can be outstanding. In particular the final
        // confirmation and concurrent cancellation have a single, well-defined order.
        synchronized (stopped) {
            checkOpen();
            try {
                commands.write(message.getBytes(StandardCharsets.US_ASCII));
                commands.flush();
            } catch (IOException e) {
                throw failure("微信辅助通道写入失败，未能确认结果");
            }
        }
    }

    private void expect(char expected) throws IOException {
        receive(one, 0, 1);
        if (one[0] == expected) return;
        throw failure(switch (one[0]) {
            case 'W' -> "当前前台不是机主微信窗口，已停止";
            case 'B' -> "微信操作超出本次允许的范围，已停止";
            case 'I' -> "系统未能完成点按，请核对微信界面";
            default -> ready ? "微信取屏数据异常，已停止" : "Root 授权失败或响应异常";
        });
    }

    synchronized InputStream frame() throws IOException {
        checkOpen();
        if (!ready || inFrame) throw failure("微信取屏通道未就绪或上一帧未读完");
        framed = false;
        send("F\n");
        expect('F');
        byte[] header = new byte[HEADER];
        for (int i = 0; i < HEADER;) i += receive(header, i, HEADER - i);
        ByteBuffer info = ByteBuffer.wrap(header).order(ByteOrder.LITTLE_ENDIAN);
        if (info.getInt() != 1080 || info.getInt() != 2400 || info.getInt() != 1) {
            throw failure("请使用 1080 × 2400 竖屏和 RGBA 格式");
        }
        inFrame = true;
        return new InputStream() {
            private int position;
            private volatile boolean complete;
            private final byte[] single = new byte[1];

            @Override public int read() throws IOException {
                return read(single, 0, 1) == -1 ? -1 : single[0] & 255;
            }

            @Override public int read(byte[] dst, int off, int len) throws IOException {
                synchronized (RootScreen.this) {
                    if (off < 0 || len < 0 || off > dst.length - len) throw new IndexOutOfBoundsException();
                    if (len == 0) return 0;
                    if (position == FRAME) return -1;
                    checkOpen();
                    int n;
                    if (position < HEADER) {
                        n = Math.min(len, HEADER - position);
                        System.arraycopy(header, position, dst, off, n);
                    } else {
                        n = receive(dst, off, Math.min(len, FRAME - position));
                    }
                    position += n;
                    if (position == FRAME) {
                        expect('K');
                        complete = true;
                        inFrame = false;
                        framed = true;
                    }
                    return n;
                }
            }

            @Override public void close() {
                if (!complete) RootScreen.this.close();
            }
        };
    }

    // Match the measured video label center (571 ± 15, 1796 ± 19) on this
    // 1080 × 2400 profile. The shell independently enforces the same bounds.
    static boolean videoCenter(int x, int y) {
        return x >= 556 && x <= 586 && y >= 1777 && y <= 1815;
    }

    static boolean allowed(int x, int y, boolean finalChoice, boolean rehearsal) {
        if (finalChoice) return !rehearsal && videoCenter(x, y);
        // Only a collapsed composer plus or the grid tile. Neither region
        // intersects either call row, even if a non-final request is malformed.
        return (x >= 1003 && x <= 1027 && y >= 2080 && y <= 2249)
                || (x >= 650 && x <= 674 && y >= 1539 && y <= 1733);
    }

    synchronized void tap(int x, int y, boolean finalChoice) throws IOException {
        checkOpen();
        if (rehearsal && finalChoice) throw failure("演练禁止最终拨号");
        if (finalSent) throw failure("已经提交最终选择，不再重复点按");
        if (!framed || !allowed(x, y, finalChoice, rehearsal)) {
            throw failure("缺少完整画面或点按位置超出允许范围，已停止");
        }
        framed = false;
        if (finalChoice) finalSent = true;
        send((finalChoice ? "C " : "T ") + x + " " + y + "\n");
        expect('Q'); // Focus was checked by the shell. Cancelled sessions cannot commit.
        permit.send(x,y,()->{
            send("Y\n");
            expect('K');
        });
    }

    private void checkOpen() throws IOException {
        if (stopped.getCount() == 0) throw new IOException(expired ? "微信辅助已超时" : "微信辅助已关闭");
    }

    private IOException failure(String message) {
        close();
        return new IOException(message);
    }

    @Override public void close() {
        synchronized (stopped) {
            if (stopped.getCount() == 0) return;
            stopped.countDown();
            authorized.countDown();
            data.offer(END);
            eraseBuffers();
        }
    }
}
