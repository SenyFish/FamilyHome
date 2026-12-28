package cn.home.family;

import android.accessibilityservice.AccessibilityServiceInfo;
import android.content.Context;
import android.content.pm.PackageManager;
import android.media.AudioAttributes;
import android.media.AudioManager;
import android.os.Build;

/** One announcement, owned by Voice's serial audio thread. */
final class SpeechVolume implements AutoCloseable {
    static final int DEFAULT_PERCENT = 65;
    private static final String KEY = "speech_volume_pct";
    private static final int STREAM = AudioManager.STREAM_ACCESSIBILITY;

    static int get(Context context) {
        return checked(House.of(context).prefs().getInt(KEY, DEFAULT_PERCENT));
    }

    static void set(Context context, int percent) {
        House.of(context).prefs().edit().putInt(KEY, checked(percent)).apply();
    }

    private static int checked(int percent) {
        if (percent < 0 || percent > 100) throw new IllegalArgumentException("播报音量须在 0% 到 100% 之间");
        return percent;
    }

    static SpeechVolume start(Context context, AudioManager audio, int percent) {
        try {
            return start(new Phone(context, audio, FamilyService.current()), percent);
        } catch (SecurityException denied) {
            throw new IllegalStateException("系统不允许调整无障碍音量", denied);
        }
    }

    interface Channel {
        void checkAccess();
        int minimum();
        int maximum();
        int read();
        void write(int level);
    }

    private record Phone(Context context, AudioManager audio, FamilyService owner) implements Channel {
        @Override public void checkAccess() {
            if (owner == null || owner != FamilyService.current()) {
                throw new IllegalStateException("请先开启家人桌面的无障碍服务");
            }
            AccessibilityServiceInfo info = owner.getServiceInfo();
            if (info == null || (info.flags & AccessibilityServiceInfo.FLAG_ENABLE_ACCESSIBILITY_VOLUME) == 0) {
                throw new IllegalStateException("无障碍服务未启用独立播报音量");
            }
            if (audio == null || audio.isVolumeFixed()
                    || context.getPackageManager().hasSystemFeature(PackageManager.FEATURE_LEANBACK)) {
                throw new IllegalStateException("该设备不支持独立调节播报音量");
            }
            if (Build.VERSION.SDK_INT >= 34) {
                int speech = audio.getVolumeGroupIdForAttributes(new AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_ASSISTANCE_ACCESSIBILITY)
                        .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build());
                for (int usage : new int[]{AudioAttributes.USAGE_MEDIA, AudioAttributes.USAGE_VOICE_COMMUNICATION,
                        AudioAttributes.USAGE_NOTIFICATION_RINGTONE}) {
                    int group = audio.getVolumeGroupIdForAttributes(new AudioAttributes.Builder().setUsage(usage).build());
                    if (speech < 0 || group < 0 || speech == group) {
                        throw new IllegalStateException("系统未提供独立的无障碍音量通道");
                    }
                }
            }
        }

        @Override public int minimum() {
            return Build.VERSION.SDK_INT >= 28 ? audio.getStreamMinVolume(STREAM) : 0;
        }
        @Override public int maximum() { return audio.getStreamMaxVolume(STREAM); }
        @Override public int read() { return audio.getStreamVolume(STREAM); }
        @Override public void write(int level) { audio.setStreamVolume(STREAM, level, 0); }
    }

    private final Channel channel;
    private final int previous, requested;
    private boolean closed;

    private SpeechVolume(Channel channel, int previous, int requested) {
        this.channel = channel;
        this.previous = previous;
        this.requested = requested;
    }

    static SpeechVolume start(Channel channel, int percent) {
        // Voice must skip playback at 0%. Never mute a shared system stream to implement "off".
        if (checked(percent) == 0) throw new IllegalArgumentException("已关闭语音播报");
        channel.checkAccess();
        int min = channel.minimum(), max = channel.maximum(), previous = channel.read();
        if (min < 0 || max <= min || previous < min || previous > max) {
            throw new IllegalStateException("无障碍音量范围无效或通道已静音");
        }
        int requested = Math.max(Math.max(1, min), Math.round(max * (percent / 100f)));
        SpeechVolume volume = new SpeechVolume(channel, previous, requested);
        if (previous == requested) return volume;
        try {
            channel.write(requested);
            // AudioService can silently reject an unprivileged or policy-blocked write.
            if (channel.read() != requested) throw new IllegalStateException("系统未应用指定的播报音量");
            return volume;
        } catch (RuntimeException failure) {
            try {
                volume.close();
            } catch (RuntimeException restoreFailure) {
                failure.addSuppressed(restoreFailure);
            }
            throw failure;
        }
    }

    @Override public void close() {
        if (closed) return;
        closed = true;
        if (previous == requested) return;
        try {
            // A disconnected service can leave this stream aliased to media.
            channel.checkAccess();
            if (channel.read() != requested) return; // Keep a volume change made during playback.
            channel.write(previous);
            if (channel.read() != previous) throw new IllegalStateException("系统未恢复原来的无障碍音量");
        } catch (SecurityException denied) {
            throw new IllegalStateException("系统不允许恢复无障碍音量", denied);
        }
    }
}
