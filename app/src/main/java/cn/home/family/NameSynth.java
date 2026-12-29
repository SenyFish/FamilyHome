package cn.home.family;

import android.content.Context;
import android.content.res.AssetManager;

import com.k2fsa.sherpa.onnx.GeneratedAudio;
import com.k2fsa.sherpa.onnx.OfflineTts;
import com.k2fsa.sherpa.onnx.OfflineTtsConfig;
import com.k2fsa.sherpa.onnx.OfflineTtsModelConfig;
import com.k2fsa.sherpa.onnx.OfflineTtsVitsModelConfig;

import java.io.IOException;
import java.io.InputStream;

/** Runs on the speech worker. The only inputs to native code are APK assets and checked text. */
final class NameSynth implements AutoCloseable {
    private static final String MODEL = "names/melo-q8.onnx";
    private static final String TOKENS = "names/tokens.txt";
    private static final String LEXICON = "names/lexicon.txt";
    private static final int SOURCE_RATE = 44_100;
    private static final int RATE = 16_000;
    private static final int FRAME = RATE / 100;
    // Play silence through the same track while a standby speaker wakes up.
    static final int LEAD_FRAMES = 12 * FRAME;
    static final int TAIL_FRAMES = 16 * FRAME;
    private static final int TAPS = 64;
    private static final float[][] FILTER = filterBank();
    private OfflineTts engine;

    NameSynth(Context context) throws IOException {
        AssetManager assets = context.getAssets();
        // Missing asset errors must surface before entering the native model loader.
        for (String path : new String[]{MODEL, TOKENS, LEXICON}) {
            try (InputStream in = assets.open(path, AssetManager.ACCESS_STREAMING)) {
                if (in.read() == -1) throw new IOException("内置语音文件为空");
            }
        }
        try {
            OfflineTtsVitsModelConfig vits = new OfflineTtsVitsModelConfig();
            vits.setModel(MODEL);
            vits.setTokens(TOKENS);
            vits.setLexicon(LEXICON);
            vits.setNoiseScale(0.52f);
            vits.setNoiseScaleW(0.36f);
            OfflineTtsModelConfig model = new OfflineTtsModelConfig();
            model.setVits(vits);
            model.setNumThreads(1);
            model.setProvider("cpu");
            model.setDebug(false);
            OfflineTtsConfig config = new OfflineTtsConfig();
            config.setModel(model);
            // sherpa splits at both commas. Synthesize both pauses and the label
            // together, otherwise the pauses never reach the name's duration model.
            config.setMaxNumSentences(3);
            OfflineTts opened = new OfflineTts(assets, config);
            try {
                if (opened.sampleRate() != SOURCE_RATE || opened.numSpeakers() != 1) {
                    throw new IOException("内置语音模型规格不符");
                }
                engine = opened;
            } finally {
                if (engine == null) opened.release();
            }
        } catch (RuntimeException | LinkageError e) {
            throw new IOException("内置语音引擎加载失败", e);
        }
    }

    synchronized short[] speak(String name) throws IOException {
        if (engine == null) throw new IOException("内置语音引擎已关闭");
        Prompt input = prompt(name);
        try {
            GeneratedAudio audio = engine.generate(input.text(), 0, input.speed());
            if (audio == null) throw new IOException("语音引擎没有返回声音");
            return pcm(audio.getSamples(), audio.getSampleRate());
        } catch (RuntimeException | LinkageError e) {
            // Native exception messages may echo the input. Do not propagate them.
            throw new IOException("称呼合成失败 " + e.getClass().getSimpleName());
        }
    }

    @Override public synchronized void close() {
        OfflineTts opened = engine;
        engine = null;
        if (opened != null) opened.release();
    }

    record Prompt(String text, float speed) {}

    static Prompt prompt(String name) throws IOException {
        String label = normalize(name);
        // A full stop can cut off the last vowel in short names. Commas give
        // Melo a natural pause without adding any spoken words to the label.
        if (label.length() == 1) return new Prompt("……………" + label + "。", 0.70f);
        return new Prompt("…，" + label + "，……。", label.length() == 2 ? 0.72f : 0.78f);
    }

    static String normalize(String name) throws IOException {
        if (name == null || name.length() > 256) throw new IOException("称呼为空或过长");
        StringBuilder text = new StringBuilder();
        boolean separate = false;
        int spoken = 0;
        for (int i = 0; i < name.length();) {
            int cp = name.codePointAt(i);
            i += Character.charCount(cp);
            if (cp >= 0xff01 && cp <= 0xff5e) cp -= 0xfee0; // full-width ASCII
            if (cp >= 'A' && cp <= 'Z') cp += 'a' - 'A';
            if (cp >= '0' && cp <= '9') cp = "零一二三四五六七八九".charAt(cp - '0');
            if (cp >= 'a' && cp <= 'z') {
                if (separate && text.length() > 0 && text.charAt(text.length() - 1) <= 'z') {
                    text.append(' ');
                }
            } else if (cp >= 0x4e00 && cp <= 0x9fa5 && "兙兡呣嗧嗯噷桛烪瓧瓰瓱瓼甅覅".indexOf(cp) < 0) {
                // Exact single-character coverage of the pinned lexicon, checked in verify/names.
            } else if (decoration(cp)) {
                separate = true;
                continue;
            } else {
                // sherpa would otherwise discard and log unknown input.
                throw new IOException("称呼包含内置语音词典无法读出的字符");
            }
            separate = false;
            if (++spoken > 64) throw new IOException("称呼超过六十四个可读字符");
            text.appendCodePoint(cp);
        }
        if (spoken == 0) throw new IOException("称呼没有可读文字");
        return text.toString();
    }

    private static boolean decoration(int cp) {
        int type = Character.getType(cp);
        return Character.isSpaceChar(cp)
                || type == Character.CONNECTOR_PUNCTUATION || type == Character.DASH_PUNCTUATION
                || type == Character.START_PUNCTUATION || type == Character.END_PUNCTUATION
                || type == Character.INITIAL_QUOTE_PUNCTUATION || type == Character.FINAL_QUOTE_PUNCTUATION
                || type == Character.OTHER_PUNCTUATION || "+=~|<>^".indexOf(cp) >= 0
                || (cp >= 0x1f300 && cp <= 0x1faff) || (cp >= 0x1f1e6 && cp <= 0x1f1ff)
                || (cp >= 0x2600 && cp <= 0x27bf) || (cp >= 0x2b05 && cp <= 0x2b55)
                || cp == 0x200d || cp == 0x20e3 || cp == 0xfe0e || cp == 0xfe0f
                || (cp >= 0xe0020 && cp <= 0xe007f);
    }

    // Windowed-sinc low-pass filter, 160 fractional phases for the exact 441:160 ratio.
    private static float[][] filterBank() {
        float[][] table = new float[160][TAPS];
        final double cutoff = 2.0 * 7200 / SOURCE_RATE;
        for (int phase = 0; phase < table.length; phase++) {
            double sum = 0;
            for (int k = 0; k < TAPS; k++) {
                double x = k - (TAPS / 2 - 1) - phase / 160.0;
                double a = 2 * Math.PI * x / TAPS;
                double window = 0.42 + 0.5 * Math.cos(a) + 0.08 * Math.cos(2 * a);
                double sinc = x == 0 ? cutoff : Math.sin(Math.PI * cutoff * x) / (Math.PI * x);
                table[phase][k] = (float) (sinc * window);
                sum += table[phase][k];
            }
            for (int k = 0; k < TAPS; k++) table[phase][k] /= (float) sum;
        }
        return table;
    }

    static short[] pcm(float[] samples, int rate) throws IOException {
        if (rate != SOURCE_RATE || samples == null || samples.length < rate / 3
                || samples.length > rate * 59) throw new IOException("称呼语音格式或长度错误");
        for (float x : samples) {
            if (!Float.isFinite(x)) throw new IOException("语音采样值无效");
        }
        float[] signal = new float[samples.length * 160 / 441];
        double peak = 0;
        for (int i = 0; i < signal.length; i++) {
            int position = i * 441;
            int first = position / 160 - (TAPS / 2 - 1);
            float[] kernel = FILTER[position % 160];
            float y = 0;
            int end = Math.min(TAPS, samples.length - first);
            for (int k = Math.max(0, -first); k < end; k++) y += samples[first + k] * kernel[k];
            signal[i] = y;
            peak = Math.max(peak, Math.abs(y));
        }
        if (!Double.isFinite(peak) || peak < 0.001) throw new IOException("称呼语音为空或失真");

        // Match the fixed announcements: 10 ms RMS detection, 0.146 voiced RMS,
        // 0.88 peak and 5 ms fades. Keep faint consonants outside the RMS gate.
        double[] power = new double[signal.length / FRAME];
        double loudest = 0;
        for (int i = 0; i < power.length; i++) {
            double sum = 0;
            for (int j = i * FRAME; j < (i + 1) * FRAME; j++) sum += (double) signal[j] * signal[j];
            power[i] = sum / FRAME;
            loudest = Math.max(loudest, power[i]);
        }
        int first = power.length, last = -1, count = 0;
        double total = 0;
        for (int i = 0; i < power.length; i++) {
            if (power[i] > loudest * 0.0001) {
                first = Math.min(first, i);
                last = i;
            }
            if (power[i] > loudest * 0.01) {
                total += power[i];
                count++;
            }
        }
        if (count < 12 || last - first < 25) throw new IOException("称呼语音过短或无法辨认");
        int from = Math.max(0, (first - 6) * FRAME);
        // A Mandarin final can continue quietly after the last detected frame.
        int end = Math.min(signal.length, (last + 1 + 10) * FRAME);
        double gain = 32767 * Math.min(0.146 / Math.sqrt(total / count), 0.88 / peak);
        int length = end - from;
        short[] result = new short[LEAD_FRAMES + length + TAIL_FRAMES];
        int ramp = RATE / 200 - 1;
        for (int i = 0; i < length; i++) {
            int edge = Math.min(i, length - 1 - i);
            result[LEAD_FRAMES + i] = (short) Math.round(signal[from + i] * gain * Math.min(ramp, edge) / ramp);
        }
        return result;
    }
}
