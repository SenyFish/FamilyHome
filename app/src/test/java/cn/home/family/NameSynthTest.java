package cn.home.family;

import org.junit.Test;

import java.io.IOException;
import java.util.Arrays;

import static org.junit.Assert.*;
import static cn.home.family.NameSynth.LEAD_FRAMES;
import static cn.home.family.NameSynth.TAIL_FRAMES;

public class NameSynthTest {
    @Test public void speaksTheFullNameIncludingDigitsAndLetters() throws IOException {
        assertEquals("林青禾", NameSynth.normalize("林青禾"));
        assertEquals("大女儿", NameSynth.normalize("🌸大女儿❤️"));
        assertEquals("二姐零八", NameSynth.normalize("👨‍👩‍👧‍👦２姐0８👍🏽"));
        assertEquals("小云三号", NameSynth.normalize("小云（3号）"));
        assertEquals("lily chen阿姨", NameSynth.normalize("Ｌｉｌｙ Chen · 阿姨"));
        assertEquals("曾小云", NameSynth.normalize("曾小云"));
        assertEquals("单小雨", NameSynth.normalize("单小雨"));
        assertEquals("单身", NameSynth.normalize("单身"));
    }

    @Test public void neverAddsOrStripsWordsFromTheDesktopRemark() throws IOException {
        assertEquals("妈", NameSynth.normalize("❤妈"));
        assertEquals("小女儿", NameSynth.normalize("小女儿"));
        assertEquals("这是我的家", NameSynth.normalize("这是我的家"));
    }

    @Test public void givesShortNamesRoomToFinishWithoutSpeakingExtraWords() throws IOException {
        assertEquals(new NameSynth.Prompt("……………周。", 0.70f), NameSynth.prompt("周"));
        assertEquals(new NameSynth.Prompt("…，小焕，……。", 0.72f), NameSynth.prompt("🌸小焕。"));
        assertEquals(new NameSynth.Prompt("…，大女儿，……。", 0.78f), NameSynth.prompt("大女儿"));
    }

    @Test public void rejectsIncompleteOrUnreadableTextWithoutDisclosingIt() {
        String[] invalid = {null, "", " … ", "⭐😊", "兙", "张𠮷", "小林é", "乔\u0000安",
                "李\u202e四", "小\uD83D云", "吴あ姨", "😊".repeat(128) + "小云", "林".repeat(65)};
        for (String name : invalid) {
            IOException e = assertThrows(IOException.class, () -> NameSynth.normalize(name));
            if (name != null && !name.isEmpty()) assertFalse(e.getMessage().contains(name));
        }
    }

    @Test public void outputIsLevelledResampledFadedAndPadded() throws IOException {
        short[] audio = NameSynth.pcm(tone(0.07, 800), 44_100);
        assertEquals(1_920 + 16_000 + 2_560, audio.length);
        for (int i = 0; i <= LEAD_FRAMES; i++) assertEquals(0, audio[i]);
        for (int i = LEAD_FRAMES + 15_999; i < audio.length; i++) assertEquals(0, audio[i]);
        double power = 0;
        for (int i = LEAD_FRAMES; i < LEAD_FRAMES + 16_000; i++) power += (double) audio[i] * audio[i];
        assertEquals(0.146, Math.sqrt(power / 16_000) / 32767, 0.003);
    }

    @Test public void removesOutOfBandNoiseBeforeDecimation() throws IOException {
        float[] voice = tone(0.1, 1000);
        float[] noise = tone(0.5, 12_000);
        for (int i = 0; i < voice.length; i++) voice[i] += noise[i];
        short[] resampled = NameSynth.pcm(voice, 44_100);
        double speech = 0, alias = 0;
        for (int i = 160; i < 15_840; i++) {
            speech += resampled[LEAD_FRAMES+i] * Math.sin(2 * Math.PI * 1000 * i / 16_000);
            alias += resampled[LEAD_FRAMES+i] * Math.sin(2 * Math.PI * 4000 * i / 16_000);
        }
        assertTrue(speech > 0);
        assertTrue(Math.abs(alias / speech) < 0.001);
    }

    @Test public void trimsLongPausesAndKeepsConsonantMargins() throws IOException {
        float[] speech = new float[44_100 * 3];
        System.arraycopy(tone(0.2, 750), 0, speech, 44_100, 44_100);
        short[] pcm = NameSynth.pcm(speech, 44_100);
        int retained = pcm.length - LEAD_FRAMES - TAIL_FRAMES;
        assertTrue(retained >= 18_560 && retained <= 18_880);
        for (short s : pcm) assertTrue(Math.abs((int) s) <= 28835);
    }

    @Test public void keepsAQuietInitialBeforeTheFirstLoudSyllable() throws IOException {
        float[] speech = new float[44_100 * 3];
        // Quiet 50 ms fricative below the -40 dB detection threshold, then a vowel.
        System.arraycopy(tone(0.001, 4800), 0, speech, 44_100 - 2205, 2205);
        System.arraycopy(tone(0.2, 750), 0, speech, 44_100, 44_100);
        short[] pcm = NameSynth.pcm(speech, 44_100);
        int audible = 0;
        for (int i = 200; i < 700; i++) if (Math.abs(pcm[LEAD_FRAMES+i]) >= 10) audible++;
        assertTrue("The quiet onset must survive trimming", audible > 280);
    }

    @Test public void keepsAQuietNasalEndingBeforeTheSilentTail() throws IOException {
        float[] speech = new float[44_100 * 2];
        System.arraycopy(tone(0.2, 750), 0, speech, 0, 44_100);
        // A quiet 90 ms final below the -40 dB trim threshold, then a long pause.
        System.arraycopy(tone(0.001, 250), 0, speech, 44_100, 3969);
        short[] pcm = NameSynth.pcm(speech, 44_100);
        int audible = 0;
        for (int i = 16_960; i < 17_360; i++) if (Math.abs(pcm[LEAD_FRAMES+i]) >= 10) audible++;
        assertTrue("The final must still be present 60–85 ms after the vowel", audible > 240);
        for (int i = pcm.length - TAIL_FRAMES; i < pcm.length; i++) assertEquals(0, pcm[i]);
    }

    @Test public void rejectsWrongFormatAndEmptyOrDamagedAudio() {
        assertThrows(IOException.class, () -> NameSynth.pcm(null, 44_100));
        assertThrows(IOException.class, () -> NameSynth.pcm(tone(0.5, 440), 16_000));
        assertThrows(IOException.class, () -> NameSynth.pcm(new float[80], 44_100));
        assertThrows(IOException.class, () -> NameSynth.pcm(new float[44_100], 44_100));
        float[] x = new float[44_100];
        x[20_000] = 0.9f;
        assertThrows(IOException.class, () -> NameSynth.pcm(x, 44_100));
        Arrays.fill(x, Float.NaN);
        assertThrows(IOException.class, () -> NameSynth.pcm(x, 44_100));
    }

    private static float[] tone(double amplitude, int hz) {
        float[] x = new float[44_100];
        for (int i = 0; i < x.length; i++) x[i] = (float) (amplitude * Math.sin(2 * Math.PI * hz * i / 44_100));
        return x;
    }
}
