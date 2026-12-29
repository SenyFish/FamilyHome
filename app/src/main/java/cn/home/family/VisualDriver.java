package cn.home.family;

import android.accessibilityservice.AccessibilityService;
import androidx.annotation.RequiresApi;
import android.app.Activity;
import android.app.KeyguardManager;
import android.media.AudioManager;
import android.os.Build;
import android.os.Handler;
import android.os.HandlerThread;
import android.os.Looper;
import android.os.PowerManager;
import android.os.SystemClock;
import android.util.Log;
import android.view.Display;
import android.view.accessibility.AccessibilityNodeInfo;
import android.view.accessibility.AccessibilityWindowInfo;

import java.io.IOException;
import java.io.InputStream;
import java.util.List;

/** Runs only following a call button or a PIN-protected rehearsal in the selected Root mode. */
final class VisualDriver {
    static final String KEY="root_visual";
    private final AccessibilityService service;
    private final Handler main=new Handler(Looper.getMainLooper());
    private Session current;

    VisualDriver(AccessibilityService service) {this.service=service;}
    boolean active(){return current!=null;}
    void cancel(String reason) {
        if(current!=null)finish(current,false,current.describe(reason));
    }
    private void finish(Session s,boolean ok,String message) {
        if(s!=current)return;
        current=null;
        s.stop=true;
        s.channel.close();
        s.thread.quit();
        if(s.rehearsal)Log.i("FamilyCheck","演练结果 "+message);
        else if(!ok&&!s.lastDiagnostic.isEmpty())Log.w("FamilyCheck","拨号停止 "+s.lastDiagnostic);
        s.result.finish(ok,message);
    }
    void start(Activity a,Runnable launch,DialGuard guard,String title,
               boolean rehearsal,CallDriver.Result result) {
        if(active()){result.finish(false,"正在操作微信");return;}
        if(Build.VERSION.SDK_INT<33) {result.finish(false,"此 Root 识别需要 Android 13 或更高版本");return;}
        if(!CallFlow.validTitle(title)){result.finish(false,"请检查家人微信备注");return;}
        try {
            Session s=new Session(title,rehearsal,guard,result);
            current=s;
            s.handler.post(()->{
                try {
                    s.channel.ready();
                    main.post(()->{
                        if(s!=current)return;
                        if(a.isFinishing()||a.isDestroyed()||!a.hasWindowFocus()||!available()||
                                !House.of(a).prefs().getBoolean(KEY,false)){
                            finish(s,false,"已离开家人桌面或权限弹窗仍在显示，操作停止");
                            return;
                        }
                        try {
                            launch.run();
                            s.flow=new VisualFlow(rehearsal,SystemClock.elapsedRealtime());
                            s.handler.postDelayed(s,420);
                        } catch(RuntimeException error) {
                            finish(s,false,"未能打开微信快捷方式，请重新绑定");
                        }
                    });
                } catch(IOException error){ s.end(false,error.getMessage()); }
                catch(RuntimeException error){s.end(false,"无法取得 Root 授权");}
            });
        } catch(IOException error){ result.finish(false,"无法启动 Root 辅助"); }
    }

    private boolean available() {
        return service.getSystemService(PowerManager.class).isInteractive()
                && !service.getSystemService(KeyguardManager.class).isKeyguardLocked()
                && service.getSystemService(AudioManager.class).getMode()==AudioManager.MODE_NORMAL;
    }

    private record Focus(int window,String reason) {
        static Focus pending(String reason) {return new Focus(-1,reason);}
    }

    // Query identity and focus only. No accessibility node text or descendants.
    @RequiresApi(33)
    private Focus activeWeChat() throws IOException {
        if(!available())throw new IOException("手机已锁屏或正在通话，操作已停止");
        // The shortcut and the call sheet change windows. Read both the active
        // root and window list anew instead of polling a cached launcher window.
        service.clearCache();
        AccessibilityNodeInfo root=service.getRootInActiveWindow(0);
        if(root==null||root.getPackageName()==null)return Focus.pending("无障碍服务未取得当前窗口");
        if(!CallFlow.WECHAT.contentEquals(root.getPackageName())){
            if(service.getPackageName().contentEquals(root.getPackageName()))
                return Focus.pending("无障碍服务仍停在家人桌面");
            throw new IOException("已离开微信，操作已停止");
        }
        int id=root.getWindowId();
        List<AccessibilityWindowInfo> list=service.getWindows();
        int focused=-1;
        for(AccessibilityWindowInfo w:list){
            if(w.getDisplayId()!=Display.DEFAULT_DISPLAY)continue;
            if(w.getType()==AccessibilityWindowInfo.TYPE_INPUT_METHOD
                    ||w.isInPictureInPictureMode())throw new IOException("请先收起键盘或小窗");
            if(w.getType()!=AccessibilityWindowInfo.TYPE_APPLICATION)continue;
            if(focused==-1) {
                if(!w.isActive()||!w.isFocused()||id!=w.getId())
                    return Focus.pending("微信窗口与当前焦点不一致");
                focused=id;
            }
        }
        return focused<0?Focus.pending("没有找到前台微信窗口"):new Focus(focused,"");
    }

    private final class Session implements Runnable {
        final HandlerThread thread=new HandlerThread("FamilyHome-Visual");
        final Handler handler;
        final RootScreen channel;
        final RootVision vision;
        final boolean rehearsal;
        final CallDriver.Result result;
        volatile boolean stop,submitted;
        private VisualFlow flow;
        private boolean entered;
        private volatile String lastDiagnostic="";

        Session(String title,boolean rehearsal,DialGuard guard,CallDriver.Result result)throws IOException{
            this.result=result;
            this.rehearsal=rehearsal;
            vision=new RootVision(title);
            channel=new RootScreen(rehearsal,guard);
            thread.start();
            handler=new Handler(thread.getLooper());
        }
        @RequiresApi(33)
        @Override public void run(){
            if(stop)return;
            try {
                long query=SystemClock.elapsedRealtime();
                Focus focus=activeWeChat();
                int window=focus.window();
                VisualFlow.View view;
                long start=SystemClock.elapsedRealtime();
                if(window<0){
                    if(entered){end(false,focus.reason()+"，已停止");return;}
                    view=VisualFlow.View.missing(focus.reason()+"，已停止");
                } else {
                    entered=true;
                    try(InputStream in=channel.frame()) {
                        view=vision.inspect(in,window,flow.phase());
                    }
                    if(stop)return;
                    if(window!=activeWeChat().window()){end(false,"取屏期间微信窗口变化，已停止");return;}
                }
                long now=SystemClock.elapsedRealtime();
                VisualFlow.Phase before=flow.phase();
                VisualFlow.Step step=flow.advance(now,view,now-start);
                lastDiagnostic=before+" "+view.kind()+" "+step.action()+" "+view.reason()
                        +" 窗口="+(start-query)+"ms 核对="+(now-start)+"ms";
                if(rehearsal)Log.i("FamilyCheck",lastDiagnostic);
                switch(step.action()){
                    case ERROR -> {end(false,step.message());return;}
                    case WAIT -> handler.postDelayed(this,115);
                    case EXPAND,OPEN,VIDEO,REHEARSED -> {
                        if(stop)return;
                        if(window<0||window!=activeWeChat().window()||!Apps.hasNetwork(service)){
                            end(false,"界面或网络已变化，请重新确认");return;
                        }
                        if(SystemClock.elapsedRealtime()-start>VisualFlow.MAX_FRAME_MS){
                            end(false,"点按前微信画面已过期，已停止");return;
                        }
                        if(step.action()==VisualFlow.Action.REHEARSED){end(true,step.message());return;}
                        if(step.last()) {
                            if(rehearsal){end(false,"演练不能呼叫，操作已停止");return;}
                            submitted=true;
                        }
                        channel.tap(step.x(),step.y(),step.last());
                        if(step.last()){
                            end(true,step.message());return;
                        }
                        handler.postDelayed(this,520);
                    }
                }
            } catch(IOException e){
                end(false,describe(e.getMessage()==null?"未能核对微信画面":e.getMessage()));
            } catch(RuntimeException e){
                end(false,describe("微信画面核对失败（"+e.getClass().getSimpleName()+"）"));
            }
        }
        String describe(String why){
            return submitted?why+"，请查看微信确认是否发出邀请":why;
        }
        void end(boolean ok,String message) { main.post(()->finish(this,ok,message)); }
    }
}
