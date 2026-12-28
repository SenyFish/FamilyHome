package cn.home.family;

import org.junit.Test;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.io.SequenceInputStream;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.Collections;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import static org.junit.Assert.*;

/** In-memory protocol fixtures only. No su, devices, screenshots or real input events. */
public final class RootScreenTest {
    private static final RootScreen.Permit TEST_COMMIT = (x,y,operation)->operation.run();

    @Test public void refusedGuardNeverSendsConfirmation() throws Exception {
        Session session=new Session(ascii("RK"),picture("KQK"));
        try(RootScreen root=new RootScreen(false,(x,y,operation)->{
            assertEquals(571,x);
            assertEquals(1796,y);
            throw new IOException("not ready");
        })) {
            connect(root,session);
            frame(root);
            assertThrows(IOException.class,()->root.tap(571,1796,true));
            assertFalse(session.commands().contains("Y"));
        }
    }
    private static final int PIXELS = 1080 * 2400 * 4;

    private static InputStream ascii(String value) {
        return new ByteArrayInputStream(value.getBytes(StandardCharsets.US_ASCII));
    }

    private static InputStream join(InputStream... parts) {
        return new SequenceInputStream(Collections.enumeration(Arrays.asList(parts)));
    }

    private static InputStream header(int width, int height, int format) {
        return new ByteArrayInputStream(ByteBuffer.allocate(16).order(ByteOrder.LITTLE_ENDIAN)
                .putInt(width).putInt(height).putInt(format).putInt(1).array());
    }

    private static InputStream picture(String response) {
        // Generate the body incrementally, including bytes that could look like a status code.
        return join(ascii("F"), header(1080, 2400, 1), new InputStream() {
            private int left = PIXELS;
            @Override public int read() {
                if (left == 0) return -1;
                left--;
                return 'K';
            }
            @Override public int read(byte[] b, int off, int len) {
                if (left == 0) return -1;
                int take = Math.min(Math.min(8191, len), left);
                Arrays.fill(b, off, off + take, (byte) 'K');
                left -= take;
                return take;
            }
        }, ascii(response));
    }

    private static final class Session extends Process {
        final InputStream input;
        final CountDownLatch ended = new CountDownLatch(1);
        final CountDownLatch request = new CountDownLatch(1);
        final CountDownLatch finalRequest = new CountDownLatch(1);
        final ByteArrayOutputStream sent = new ByteArrayOutputStream() {
            @Override public synchronized void flush() {
                String output = commands();
                if (output.endsWith("F\n")) request.countDown();
                if (output.endsWith("C 571 1796\n")) finalRequest.countDown();
            }
        };

        Session(InputStream... response) { input = join(response); }
        String commands() { return new String(sent.toByteArray(), StandardCharsets.US_ASCII); }
        @Override public OutputStream getOutputStream() { return sent; }
        @Override public InputStream getInputStream() { return input; }
        @Override public InputStream getErrorStream() { throw new AssertionError("Never merge stderr"); }
        @Override public int waitFor() throws InterruptedException { ended.await(); return 0; }
        @Override public int exitValue() { return 0; }
        @Override public void destroy() { ended.countDown(); }
    }

    // Use only the private connected process path, so these tests cannot launch su.
    private static void connect(RootScreen root, Session session) throws Exception {
        Method connect = RootScreen.class.getDeclaredMethod("connect", Process.class);
        connect.setAccessible(true);
        try {
            connect.invoke(root, session);
        } catch (InvocationTargetException failure) {
            throw (Exception) failure.getCause();
        }
    }

    private static void frame(RootScreen root) throws IOException {
        try (InputStream frame = root.frame()) {
            byte[] header = new byte[16];
            for (int i = 0; i < 16; ) {
                int n = frame.read(header, i, 1);
                assertEquals(1, n);
                i += n;
            }
            ByteBuffer b = ByteBuffer.wrap(header).order(ByteOrder.LITTLE_ENDIAN);
            assertEquals(1080, b.getInt());
            assertEquals(2400, b.getInt());
            assertEquals(1, b.getInt());
            assertEquals(1, b.getInt());
            byte[] block = new byte[12345];
            int count = 0;
            for (int n; (n = frame.read(block, 3, block.length - 3)) != -1;) {
                assertTrue(n > 0);
                assertEquals('K', block[2+n]);
                count += n;
            }
            assertEquals(PIXELS, count);
            assertEquals(-1, frame.read());
        }
    }

    @Test public void threeRegionsAreDisjointAndBounded() {
        for (int[] point : new int[][]{{1003,2080},{1027,2249},{1015,2171},
                {650,1539},{674,1733},{662,1634}}) {
            assertTrue(RootScreen.allowed(point[0], point[1], false, true));
            assertFalse(RootScreen.allowed(point[0], point[1], true, false));
        }
        for (int[] point : new int[][]{{556,1777},{586,1815},{571,1796}}) {
            assertTrue(RootScreen.allowed(point[0], point[1], true, false));
            assertFalse(RootScreen.allowed(point[0], point[1], true, true));
            assertFalse(RootScreen.allowed(point[0], point[1], false, false));
        }
        for (int[] point : new int[][]{{0,0},{-1,1400},{1015,2079},{1015,2250},{1002,2171},
                {1028,2171},{662,1538},{662,1734},{675,1600},{649,1700},{555,1796},
                {587,1796},{571,1776},{571,1816},{540,1700},{Integer.MAX_VALUE,Integer.MIN_VALUE}}) {
            assertFalse(RootScreen.allowed(point[0], point[1], false, false));
            assertFalse(RootScreen.allowed(point[0], point[1], true, false));
        }
    }

    @Test public void onlyLiveFinalChoiceMayTouchVideoAndNoCommandCanReachVoice() {
        for (int x=0; x<1080; x++) {
            for (int y=0; y<2400; y++) {
                boolean center = x>=556 && x<=586 && y>=1777 && y<=1815;
                assertEquals(center, RootScreen.allowed(x,y,true,false));
                assertFalse(RootScreen.allowed(x,y,true,true));
                if (y>=1734 && y<=2079) {
                    assertFalse(RootScreen.allowed(x,y,false,false));
                    assertFalse(RootScreen.allowed(x,y,false,true));
                }
            }
        }
    }

    @Test public void shellGuardsMatchTheSameVideoOnlyAndNonFinalRegions() throws Exception {
        // Inspect the immutable program as text. Never run the shell or request Root.
        var field = RootScreen.class.getDeclaredField("SCRIPT");
        field.setAccessible(true);
        String script = ((String) field.get(null)).replaceAll("\\s+", " ");
        String guard = script.substring(script.indexOf("if [ \"$op\" = C ]; then"),
                script.indexOf("fi framed=0"));
        assertEquals("if [ \"$op\" = C ]; then "
                + "[ \"$mode\" = L ] && [ \"$x\" -ge 556 ] && [ \"$x\" -le 586 ] && "
                + "[ \"$y\" -ge 1777 ] && [ \"$y\" -le 1815 ] || reject B doneTap=1 "
                + "elif [ \"$x\" -ge 1003 ] && [ \"$x\" -le 1027 ]; then "
                + "[ \"$y\" -ge 2080 ] && [ \"$y\" -le 2249 ] || reject B "
                + "else [ \"$x\" -ge 650 ] && [ \"$x\" -le 674 ] && "
                + "[ \"$y\" -ge 1539 ] && [ \"$y\" -le 1733 ] || reject B ", guard);
    }

    @Test public void evenAfterAFullFrameTheVoiceRowIsNeverWrittenToThePipe() throws Exception {
        for (boolean finalChoice : new boolean[]{false, true}) {
            Session session = new Session(ascii("RK"), picture("K"));
            try (RootScreen root = new RootScreen(false, TEST_COMMIT)) {
                connect(root, session);
                frame(root);
                assertThrows(IOException.class, () -> root.tap(571, 1975, finalChoice));
                assertEquals("L\nF\n", session.commands());
            }
        }
    }

    @Test public void eachTapNeedsAnEntireNewFrameAndFinalCommitsOnlyOnce() throws Exception {
        Session session = new Session(ascii("RK"), picture("KQK"), picture("KQK"), picture("K"));
        try (RootScreen root = new RootScreen(false, TEST_COMMIT)) {
            connect(root, session);
            frame(root);
            root.tap(1015, 2171, false);
            frame(root);
            root.tap(571, 1796, true);
            frame(root);
            assertThrows(IOException.class, () -> root.tap(571, 1796, true));
            assertEquals("L\nF\nT 1015 2171\nY\nF\nC 571 1796\nY\nF\n", session.commands());
        }
        assertTrue(session.ended.await(2, TimeUnit.SECONDS));
    }

    @Test public void rehearsalCannotRequestOrCommitFinalChoice() throws Exception {
        Session session = new Session(ascii("RK"), picture("K"));
        try (RootScreen root = new RootScreen(true, TEST_COMMIT)) {
            connect(root, session);
            frame(root);
            assertThrows(IOException.class, () -> root.tap(571, 1796, true));
            assertEquals("P\nF\n", session.commands());
        }
    }

    @Test public void noInputBeforeFullFrameOrAfterAbandoningFrame() throws Exception {
        Session session = new Session(ascii("RK"), picture("K"));
        try (RootScreen root = new RootScreen(false, TEST_COMMIT)) {
            connect(root, session);
            InputStream frame = root.frame();
            assertTrue(frame.read() >= 0);
            frame.close();
            assertThrows(IOException.class, () -> root.tap(1015, 2171, false));
            assertThrows(IOException.class, root::frame);
            assertEquals("L\nF\n", session.commands());
        }
    }

    @Test public void denialOrUnexpectedOutputDoesNotLeakPrivateText() throws Exception {
        for (String response : new String[]{"", "denied-private", "Rdenied-private"}) {
            try (RootScreen root = new RootScreen(false, TEST_COMMIT)) {
                IOException error = assertThrows(IOException.class,
                        () -> connect(root, new Session(ascii(response))));
                assertTrue(error.getMessage().contains("Root"));
                assertFalse(error.getMessage().contains("private"));
            }
        }
    }

    @Test public void invalidGeometryFormatOrTruncatedHeaderStopsBeforePixels() throws Exception {
        for (InputStream h : new InputStream[]{header(2400, 1080, 1), header(1080, 2400, 2),
                header(1080, 2399, 1), ascii("short")}) {
            Session session = new Session(ascii("RKF"), h);
            try (RootScreen root = new RootScreen(false, TEST_COMMIT)) {
                connect(root, session);
                assertThrows(IOException.class, root::frame);
                assertEquals("L\nF\n", session.commands());
            }
        }
    }

    @Test public void focusMustHoldBeforeAndAfterFrameAndBeforeCommit() throws Exception {
        for (InputStream response : new InputStream[]{ascii("W"), picture("W"), picture("KW")}) {
            Session session = new Session(ascii("RK"), response);
            try (RootScreen root = new RootScreen(false, TEST_COMMIT)) {
                connect(root, session);
                IOException error = assertThrows(IOException.class, () -> {
                    frame(root);
                    root.tap(571, 1796, true);
                });
                assertTrue(error.getMessage().contains("前台"));
                assertFalse(session.commands().contains("Y\n"));
            }
        }
    }

    @Test public void childErrorAfterCommitNeverRetriesFinalTap() throws Exception {
        Session session = new Session(ascii("RK"), picture("KQI"));
        try (RootScreen root = new RootScreen(false, TEST_COMMIT)) {
            connect(root, session);
            frame(root);
            assertThrows(IOException.class, () -> root.tap(571, 1796, true));
            assertThrows(IOException.class, () -> root.tap(571, 1796, true));
            assertEquals("L\nF\nC 571 1796\nY\n", session.commands());
        }
    }

    @Test public void closeInterruptsStalledAuthorizationRawReadOrFinalFocusCheck() throws Exception {
        for (int phase = 0; phase < 3; phase++) {
            boolean authorization = phase == 0, submitting = phase == 2;
            CountDownLatch enteredRead = new CountDownLatch(1);
            CountDownLatch release = new CountDownLatch(1);
            InputStream stall = new InputStream() {
                @Override public int read() {
                    enteredRead.countDown();
                    try { release.await(); } catch (InterruptedException ignored) { }
                    return -1;
                }
            };
            Session session = authorization ? new Session(stall)
                    : submitting ? new Session(ascii("RK"), picture("K"), stall)
                    : new Session(ascii("RKF"), header(1080,2400,1), stall);
            ExecutorService worker = Executors.newSingleThreadExecutor();
            RootScreen root = new RootScreen(false, TEST_COMMIT);
            try {
                Future<IOException> result = worker.submit(() -> assertThrows(IOException.class, () -> {
                    connect(root, session);
                    frame(root);
                    if (submitting) root.tap(571, 1796, true);
                }));
                assertTrue(enteredRead.await(2, TimeUnit.SECONDS));
                if (submitting) assertTrue(session.finalRequest.await(2, TimeUnit.SECONDS));
                if (!authorization) assertTrue(session.request.await(2, TimeUnit.SECONDS));
                root.close();
                root.close();
                assertTrue(result.get(2, TimeUnit.SECONDS).getMessage().contains("关闭"));
                assertTrue(session.ended.await(2, TimeUnit.SECONDS));
                assertFalse(session.commands().contains("Y\n"));
            } finally {
                root.close();
                release.countDown();
                worker.shutdownNow();
            }
        }
    }
}
