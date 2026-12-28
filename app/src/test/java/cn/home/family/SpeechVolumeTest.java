package cn.home.family;

import android.media.AudioManager;

import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;

import java.util.ArrayList;
import java.util.List;

import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 33)
public class SpeechVolumeTest {
    private House app;

    @Before public void setUp() {
        app = (House) RuntimeEnvironment.getApplication();
        app.prefs().edit().clear().commit();
    }

    @Test public void savedPercentIsIndependentOfSystemVolume() {
        assertEquals(65, SpeechVolume.get(app));
        for (int percent : new int[]{100, 25, 0}) {
            SpeechVolume.set(app, percent);
            assertEquals(percent, SpeechVolume.get(app));
        }
        assertThrows(IllegalArgumentException.class, () -> SpeechVolume.set(app, -1));
        assertThrows(IllegalArgumentException.class, () -> SpeechVolume.set(app, 101));
        assertEquals(0, SpeechVolume.get(app));
    }

    @Test public void missingServiceCannotChangeMediaRingerOrCalls() {
        AudioManager audio = app.getSystemService(AudioManager.class);
        int[] streams = {AudioManager.STREAM_MUSIC, AudioManager.STREAM_RING, AudioManager.STREAM_VOICE_CALL};
        int[] previous = new int[streams.length];
        for (int i = 0; i < streams.length; i++) previous[i] = audio.getStreamVolume(streams[i]);
        assertThrows(IllegalStateException.class, () -> SpeechVolume.start(app, audio, 100));
        for (int i = 0; i < streams.length; i++) assertEquals(previous[i], audio.getStreamVolume(streams[i]));
    }

    private static final class Channel implements SpeechVolume.Channel {
        int min = 1, max = 15, level = 4;
        boolean connected = true, rejectWrite, failAfterWrite, failReadOnce;
        final List<Integer> writes = new ArrayList<>();

        @Override public void checkAccess() {
            if (!connected) throw new IllegalStateException("服务已断开");
        }
        @Override public int minimum() { return min; }
        @Override public int maximum() { return max; }
        @Override public int read() {
            if (failReadOnce) {
                failReadOnce = false;
                throw new IllegalStateException("系统无法读回音量");
            }
            return level;
        }
        @Override public void write(int value) {
            writes.add(value);
            if (rejectWrite) return;
            level = value;
            if (failAfterWrite) {
                failAfterWrite = false;
                failReadOnce = true;
            }
        }
    }

    @Test public void oneUtteranceRestoresItsOwnPreviousLevelOnlyOnce() {
        Channel c = new Channel();
        SpeechVolume lease = SpeechVolume.start(c, 65);
        assertEquals(10, c.level);
        lease.close();
        lease.close();
        assertEquals(List.of(10, 4), c.writes);
        c.level = 9;
        try (SpeechVolume next = SpeechVolume.start(c, 100)) {
            assertEquals(15, c.level);
        }
        assertEquals(9, c.level);
    }

    @Test public void offAndInvalidValuesNeverWriteAnyVolume() {
        Channel c = new Channel();
        for (int percent : new int[]{-1, 0, 101}) {
            assertThrows(IllegalArgumentException.class, () -> SpeechVolume.start(c, percent));
        }
        assertTrue(c.writes.isEmpty());
    }

    @Test public void smallestPositiveValueRemainsAudibleAcrossDifferentRanges() {
        Channel c = new Channel();
        for (int min : new int[]{0, 1, 3}) {
            c.min = min;
            try (SpeechVolume lease = SpeechVolume.start(c, 1)) {
                assertEquals(Math.max(1, min), c.level);
            }
            assertEquals(4, c.level);
        }
    }

    @Test public void sameVolumeDoesNotWriteAndMidSpeechChangesWin() {
        Channel c = new Channel();
        SpeechVolume.start(c, 27).close();
        assertTrue(c.writes.isEmpty());
        SpeechVolume lease = SpeechVolume.start(c, 65);
        c.level = 7;
        lease.close();
        assertEquals(7, c.level);
        assertEquals(List.of(10), c.writes);
    }

    @Test public void serviceDisconnectPreventsRestoringIntoAnAliasedStream() {
        Channel c = new Channel();
        SpeechVolume lease = SpeechVolume.start(c, 65);
        c.connected = false;
        assertThrows(IllegalStateException.class, lease::close);
        assertThrows(IllegalStateException.class, () -> SpeechVolume.start(c, 50));
        assertEquals(List.of(10), c.writes);
    }

    @Test public void fixedOrInvalidRangeIsRejectedBeforeWriting() {
        Channel c = new Channel();
        c.max = c.min;
        assertThrows(IllegalStateException.class, () -> SpeechVolume.start(c, 50));
        c.max = 15;
        c.level = 0;
        assertThrows(IllegalStateException.class, () -> SpeechVolume.start(c, 50));
        assertTrue(c.writes.isEmpty());
    }

    @Test public void anIgnoredWriteIsVisibleAndDoesNotOverwriteSystemPolicy() {
        Channel c = new Channel();
        c.rejectWrite = true;
        assertThrows(IllegalStateException.class, () -> SpeechVolume.start(c, 65));
        assertEquals(4, c.level);
        assertEquals(List.of(10), c.writes);
    }

    @Test public void failureAfterChangingVolumeRollsBackBeforePropagating() {
        Channel c = new Channel();
        c.failAfterWrite = true;
        assertThrows(IllegalStateException.class, () -> SpeechVolume.start(c, 65));
        assertEquals(List.of(10, 4), c.writes);
        assertEquals(4, c.level);
    }

    @Test public void anIgnoredRestoreIsVisible() {
        Channel c = new Channel();
        SpeechVolume lease = SpeechVolume.start(c, 65);
        c.rejectWrite = true;
        assertThrows(IllegalStateException.class, lease::close);
        assertEquals(List.of(10, 4), c.writes);
    }
}
