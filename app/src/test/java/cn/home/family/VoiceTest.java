package cn.home.family;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.assertThrows;

import org.junit.Test;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.Arrays;
import java.util.HashSet;
import java.util.Set;

public class VoiceTest {
    @Test public void midnightNoonAndHalfHoursUseWholePhrases() {
        assertArrayEquals(new String[]{"exact0"}, Voice.timeClips(LocalTime.MIDNIGHT));
        assertArrayEquals(new String[]{"exact12"}, Voice.timeClips(LocalTime.NOON));
        assertArrayEquals(new String[]{"half14"}, Voice.timeClips(LocalTime.of(14, 30)));
        assertArrayEquals(new String[]{"hour15", "minute5"}, Voice.timeClips(LocalTime.of(15, 5, 59)));
        assertArrayEquals(new String[]{"hour23", "minute59"}, Voice.timeClips(LocalTime.MAX));
    }

    @Test public void everyMinuteHasADistinctAnnouncement() {
        Set<String> minuteOfDay = new HashSet<>();
        Set<String> keys = new HashSet<>();
        for (int i = 0; i < 24 * 60; i++) {
            String[] clips = Voice.timeClips(LocalTime.MIDNIGHT.plusMinutes(i));
            assertTrue(minuteOfDay.add(String.join("/", clips)));
            keys.addAll(Arrays.asList(clips));
        }
        assertEquals(1440, minuteOfDay.size());
        assertEquals(24 * 3 + 58, keys.size());
    }

    @Test public void leapDayAndSundayUseIsoDayNumbers() {
        assertArrayEquals(new String[]{"month2", "day29", "week4"},
                Voice.dateClips(LocalDate.of(2024, 2, 29)));
        assertArrayEquals(new String[]{"month12", "day27", "week7"},
                Voice.dateClips(LocalDate.of(2026, 12, 27)));
    }

    @Test public void everyDateInALeapYearHasADistinctAnnouncement() {
        Set<String> dates = new HashSet<>();
        Set<String> keys = new HashSet<>();
        LocalDate first = LocalDate.of(2024, 1, 1);
        for (int day = 0; day < first.lengthOfYear(); day++) {
            String[] clips = Voice.dateClips(first.plusDays(day));
            assertTrue(dates.add(String.join("/", clips)));
            keys.addAll(Arrays.asList(clips));
        }
        assertEquals(366, dates.size());
        assertEquals(12 + 31 + 7, keys.size());
    }

    @Test public void promptKeysAreNotArbitraryAssetPaths() {
        assertThrows(IllegalArgumentException.class, () -> Voice.say(null, "../other-file"));
    }
}
