package cn.home.family;

import android.content.Context;
import android.os.Handler;
import android.os.HandlerThread;
import android.util.AtomicFile;
import android.util.Log;
import java.io.*;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.Arrays;
import java.util.List;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.BooleanSupplier;

/**
 * Local PCM cache per contact UUID. Shortcut, desktop label and voice revision
 * are checked every time. No name or WeChat identifier is used in a filename.
 */
final class NameAudio {
    private NameAudio() {}
    // FHM4 regenerates FHM3 clips whose final syllable could end mid-sound.
    private static final int MAGIC=0x46484d34;
    private static final int MAX_FRAMES=16_000*60;
    private static final Handler speech;
    private static final ConcurrentHashMap<String,Family.Person> queued=new ConcurrentHashMap<>();
    private static volatile NameSynth synth;
    private static final Runnable release=()->{
        NameSynth engine=synth;
        synth=null;
        if(engine!=null)engine.close();
    };
    static {
        HandlerThread t=new HandlerThread("FamilyHome-Mandarin",android.os.Process.THREAD_PRIORITY_BACKGROUND);
        t.start();
        speech=new Handler(t.getLooper());
    }
    interface Listener { void ready(short[] pcm); void failed(); }

    static void prepare(Context c,List<Family.Person> contacts) {
        Context app=c.getApplicationContext();
        for(Family.Person p:contacts){
            if(p.equals(queued.put(p.picture(),p)))continue;
            speech.post(()->{
                try { obtain(app,p); }
                catch(IOException|RuntimeException|LinkageError ex) {
                    Log.e("FamilyName","未能预生成备注语音："+ex.getClass().getSimpleName());
                } finally {queued.remove(p.picture(),p);}
            });
        }
    }

    // Called on the playback worker. A cache hit must not wait behind someone
    // else's native synthesis, which cannot be preempted by a front-of-queue post.
    static void fetch(Context c,Family.Person p,BooleanSupplier current,Listener listener){
        Context app=c.getApplicationContext();
        short[] cached;
        try {cached=read(app,p);}
        catch(IOException|RuntimeException ex) {
            Log.e("FamilyName","未能读取备注语音："+ex.getClass().getSimpleName());
            listener.failed();
            return;
        }
        if(cached!=null){
            listener.ready(cached);
            return;
        }
        speech.postAtFrontOfQueue(()->{
            if(!current.getAsBoolean())return;
            // Recheck the cache in obtain: prepare may have finished meanwhile.
            try {listener.ready(obtain(app,p));}
            catch(IOException|RuntimeException|LinkageError ex){
                Log.e("FamilyName","未能读取或生成备注语音："+ex.getClass().getSimpleName());
                listener.failed();
            }
        });
    }
    private static short[] obtain(Context c,Family.Person person) throws IOException {
        if(!matches(c,person))throw new IOException("家人已更改");
        short[] existing=read(c,person);
        if(existing!=null)return existing;
        speech.removeCallbacks(release);
        try {
            if(synth==null)synth=new NameSynth(c);
            short[] pcm=synth.speak(person.name());
            if(!matches(c,person))throw new IOException("家人已更改");
            store(c,person,pcm);
            return pcm;
        } finally {
            // Reuse a model for adjacent contacts. Release native memory while idle.
            speech.postDelayed(release,1800);
        }
    }
    private static boolean matches(Context c,Family.Person person) {
        Family.Person current=Family.find(c,person.shortcut());
        return current!=null&&person.picture().equals(current.picture())&&person.name().equals(current.name());
    }
    private static byte[] binding(Family.Person person){
        try {
            MessageDigest digest=MessageDigest.getInstance("SHA-256");
            digest.update(person.shortcut().getBytes(StandardCharsets.UTF_8));
            digest.update((byte)0);
            return digest.digest(person.name().getBytes(StandardCharsets.UTF_8));
        }catch(NoSuchAlgorithmException error){throw new AssertionError(error);}
    }
    static File file(Context c,Family.Person p){return new File(c.getNoBackupFilesDir(),p.picture()+".namepcm");}
    static synchronized short[] read(Context context,Family.Person p) throws IOException {
        AtomicFile target=new AtomicFile(file(context,p));
        if(!target.getBaseFile().isFile())return null;
        try(DataInputStream in=new DataInputStream(new BufferedInputStream(target.openRead()))){
            if(in.readInt()!=MAGIC)return null;
            byte[] key=new byte[32];
            in.readFully(key);
            if(!Arrays.equals(key,binding(p)))return null;
            int count=in.readInt();
            if(count<=400||count>MAX_FRAMES)throw new IOException("备注音频长度无效");
            byte[] data=new byte[count*2];
            in.readFully(data);
            if(in.read()!=-1)throw new IOException("备注音频格式无效");
            short[] frames=new short[count];
            ByteBuffer.wrap(data).order(ByteOrder.LITTLE_ENDIAN).asShortBuffer().get(frames);
            return frames;
        }
    }
    static synchronized void store(Context c,Family.Person p,short[] pcm)throws IOException{
        if(pcm==null||pcm.length<=400||pcm.length>MAX_FRAMES)throw new IOException("备注合成长度无效");
        if(!matches(c,p))throw new IOException("联系人已更改");
        byte[] data=new byte[pcm.length*2];
        ByteBuffer.wrap(data).order(ByteOrder.LITTLE_ENDIAN).asShortBuffer().put(pcm);
        AtomicFile file=new AtomicFile(file(c,p));
        FileOutputStream raw=file.startWrite();
        try {
            DataOutputStream out=new DataOutputStream(new BufferedOutputStream(raw));
            out.writeInt(MAGIC);out.write(binding(p));out.writeInt(pcm.length);out.write(data);
            out.flush();file.finishWrite(raw);
        }catch(IOException|RuntimeException ex){file.failWrite(raw);throw ex;}
    }
    static synchronized void remove(Context c,Family.Person p)throws IOException {
        AtomicFile target=new AtomicFile(file(c,p));
        target.delete();
        if(target.getBaseFile().exists())throw new IOException("未能删除本机的备注语音");
    }
}
