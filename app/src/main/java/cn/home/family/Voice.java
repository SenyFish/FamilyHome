package cn.home.family;

import android.content.Context;
import android.content.res.AssetManager;
import android.media.AudioAttributes;
import android.media.AudioFocusRequest;
import android.media.AudioFormat;
import android.media.AudioManager;
import android.media.AudioTrack;
import android.os.Handler;
import android.os.HandlerThread;
import android.os.Looper;
import android.os.SystemClock;
import android.util.Log;
import android.widget.Toast;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.concurrent.atomic.AtomicLong;

/** Mandarin announcements. Local audio, single audio thread, one fixed accessibility volume per playback. */
public final class Voice {
    private static final String TAG = "FamilyVoice";
    private static final int RATE = 16_000;
    private static final AtomicLong sequence = new AtomicLong();

    private Voice() {}

    public static void time(Context context, LocalTime time) {
        play(context, timeClips(time));
    }

    public static void date(Context context, LocalDate date) {
        play(context, dateClips(date));
    }

    private static final class Main {
        static final Handler UI=new Handler(Looper.getMainLooper());
    }
    private static volatile long lastName=-1;

    public static long name(androidx.activity.ComponentActivity activity,Family.Person person) {
        Context app=activity.getApplicationContext();
        long id=sequence.incrementAndGet();
        lastName=id;
        long tapped=SystemClock.elapsedRealtime();
        Log.d(TAG,"name request="+id);
        Player.worker.post(()->{
            if(id!=sequence.get())return;
            Player.release();
            if(SpeechVolume.get(app)==0){notice(app,id,"已关闭语音播报");return;}
            NameAudio.fetch(app,person,()->id==sequence.get(),new NameAudio.Listener(){
                @Override public void ready(short[] frames) {
                    Main.UI.post(()->{
                        if(id!=sequence.get())return;
                        if(activity.isFinishing() || activity.isDestroyed()
                                || !activity.getLifecycle().getCurrentState().isAtLeast(androidx.lifecycle.Lifecycle.State.RESUMED)
                                || !person.equals(Family.find(app,person.shortcut()))){
                            Log.d(TAG,"name no longer visible request="+id);
                            return;
                        }
                        Player.worker.post(()->{
                            if(id!=sequence.get())return;
                            try {
                                Player.start(app,frames,id);
                                if(Player.track!=null)Log.d(TAG,"name started request="+id+" frames="+frames.length
                                        +" delayMs="+(SystemClock.elapsedRealtime()-tapped));
                            }
                            catch(IOException|RuntimeException error){Voice.failed(app,id,error);}
                        });
                    });
                }
                @Override public void failed(){notice(app,id,"桌面备注无法朗读，请检查文字及语音资源");}
            });
        });
        return id;
    }

    static void stopName() {
        stopName(lastName);
    }
    // The previous page can receive onStop after a tap on the new page.
    static boolean stopName(long request) {
        if(request>0 && request==lastName && sequence.compareAndSet(request,request+1)){
            releaseIfCurrent(request+1);
            return true;
        }
        return false;
    }
    private static void notice(Context app,long id,String text) {
        Main.UI.post(()->{
            if(id==sequence.get())Toast.makeText(app,text,Toast.LENGTH_LONG).show();
        });
    }
    private static void failed(Context app,long id,Exception error) {
        Player.release();
        Log.e(TAG,"普通话播报失败："+error.getClass().getSimpleName());
        String detail=error instanceof IllegalStateException&&error.getMessage()!=null
                ?error.getMessage():"语音播放失败，请检查音频设置";
        notice(app,id,detail);
    }

    public static void say(Context context, String key) {
        switch (key) {
            case "battery": case "missing": case "wechat": case "access":
            case "offline": case "check": case "practice": case "unknown": case "launch":
                play(context, key);
                break;
            default:
                throw new IllegalArgumentException("Unknown voice prompt: " + key);
        }
    }

    static String[] timeClips(LocalTime time) {
        int hour = time.getHour();
        int minute = time.getMinute();
        if (minute == 0) return new String[]{"exact" + hour};
        if (minute == 30) return new String[]{"half" + hour};
        return new String[]{"hour" + hour, "minute" + minute};
    }

    static String[] dateClips(LocalDate date) {
        return new String[]{"month" + date.getMonthValue(), "day" + date.getDayOfMonth(),
                "week" + date.getDayOfWeek().getValue()};
    }

    private static void play(Context context, String... names) {
        Context app = context.getApplicationContext();
        long id = sequence.incrementAndGet();
        Player.worker.post(() -> {
            if (id != sequence.get()) return;
            Player.release();
            try {
                short[] samples = read(app.getAssets(), names);
                if (id == sequence.get()) Player.start(app, samples, id);
            } catch (IOException | RuntimeException error) {
                failed(app,id,error);
            }
        });
    }

    public static void stop() {
        if (sequence.get() == 0) return;
        releaseIfCurrent(sequence.incrementAndGet());
    }

    private static void releaseIfCurrent(long id) {
        Player.worker.post(() -> {
            if (sequence.get() == id) Player.release();
        });
    }

    // One continuous buffer per announcement keeps clip boundaries gapless.
    private static short[] read(AssetManager assets, String[] names) throws IOException {
        ByteArrayOutputStream data = new ByteArrayOutputStream();
        byte[] block = new byte[8192];
        for (String name : names) {
            int before = data.size();
            try (InputStream input = assets.open("voice/" + name + ".pcm")) {
                int n;
                while ((n = input.read(block)) != -1) data.write(block, 0, n);
            }
            if (before == data.size() || data.size() % 2 != 0) {
                throw new IOException("Invalid 16-bit voice clip: " + name);
            }
        }
        short[] samples = new short[data.size() / 2];
        ByteBuffer.wrap(data.toByteArray()).order(ByteOrder.LITTLE_ENDIAN).asShortBuffer().get(samples);
        return samples;
    }

    // All native resources and callbacks belong to a single audio thread.
    private static final class Player {
        static final Handler worker;
        static {
            HandlerThread thread = new HandlerThread("FamilyVoice");
            thread.start();
            worker = new Handler(thread.getLooper());
        }
        private static AudioTrack track;
        private static AudioFocusRequest focus;
        private static AudioManager manager;
        private static House owner;
        private static SpeechVolume level;

        static void start(Context app, short[] samples, long id) throws IOException {
            int percent=SpeechVolume.get(app);
            if(percent==0)return;
            owner=House.of(app);
            AudioAttributes attrs = new AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_ASSISTANCE_ACCESSIBILITY)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build();
            AudioFormat format = new AudioFormat.Builder()
                    .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                    .setChannelMask(AudioFormat.CHANNEL_OUT_MONO).setSampleRate(RATE).build();
            track = new AudioTrack.Builder().setAudioAttributes(attrs).setAudioFormat(format)
                    .setTransferMode(AudioTrack.MODE_STATIC).setBufferSizeInBytes(samples.length * 2)
                    .build();
            int written = track.write(samples, 0, samples.length, AudioTrack.WRITE_BLOCKING);
            if (written != samples.length) throw new IOException("AudioTrack wrote " + written + " frames");
            track.setPlaybackPositionUpdateListener(new AudioTrack.OnPlaybackPositionUpdateListener() {
                @Override public void onMarkerReached(AudioTrack finished) {
                    if (finished == track) {
                        Log.d(TAG,"completed request="+id+" position="+finished.getPlaybackHeadPosition());
                        release();
                    }
                }
                @Override public void onPeriodicNotification(AudioTrack unused) {}
            }, worker);
            // All clips end in silence. Leave the last 25 ms for marker delivery.
            int marker = track.setNotificationMarkerPosition(samples.length - RATE / 40);
            if (marker != AudioTrack.SUCCESS) throw new IOException("AudioTrack marker: " + marker);
            manager = app.getSystemService(AudioManager.class);
            focus = new AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK)
                    .setAudioAttributes(attrs).setWillPauseWhenDucked(true)
                    .setOnAudioFocusChangeListener(change -> {
                        if (change < 0 && id == sequence.get()) {
                            Log.d(TAG,"audio focus lost request="+id+" change="+change);
                            release();
                        }
                    }, worker).build();
            if (manager.requestAudioFocus(focus) != AudioManager.AUDIOFOCUS_REQUEST_GRANTED) {
                throw new IOException("System declined temporary audio focus");
            }
            if (id != sequence.get()) {
                release();
                return;
            }
            // With the accessibility service off there is no separate speech channel.
            // Keep the normal system level in that explicitly labelled setup state.
            if(FamilyService.current()!=null)level=SpeechVolume.start(app,manager,percent);
            track.play();
        }

        static void release() {
            try {
                if(track!=null)track.release();
            } finally {
                track=null;
                if(level!=null) {
                    try {level.close();}
                    catch(RuntimeException e){
                        Log.e(TAG,"无法恢复无障碍音量："+e.getClass().getSimpleName());
                        Context app=owner;
                        Main.UI.post(()->Ui.message(app,"无法恢复原播报音量，请检查无障碍音量"));
                    } finally {level=null;}
                }
                if(focus!=null&&manager!=null)manager.abandonAudioFocusRequest(focus);
                focus=null;manager=null;owner=null;
            }
        }
    }
}
