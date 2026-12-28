package cn.home.family;

import android.content.Context;
import android.os.Handler;
import android.os.Looper;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicBoolean;

final class Navigation {
    private Navigation() {}
    static final ExecutorService changes=Executors.newSingleThreadExecutor();
    private static final AtomicBoolean restoring=new AtomicBoolean();

    // Android forgets status-bar shell flags at reboot. Only the selected default
    // Home can restore an explicit family choice, after the owner has unlocked.
    static void restoreAfterStart(Context c) {
        Context app=c.getApplicationContext();
        if(!RecentsControl.requested(app)||RecentsControl.applied(app)
                ||!HomeSelection.resolvesHere(app)||!restoring.compareAndSet(false,true))return;
        changes.execute(()->{
            try {
                if(RecentsControl.requested(app)&&!RecentsControl.applied(app)
                        &&HomeSelection.resolvesHere(app)) RecentsControl.set(app,true);
            } catch(Exception e){
                String msg=e.getMessage()==null?"请在家属管理中核对多任务设置":e.getMessage();
                new Handler(Looper.getMainLooper()).post(()->Ui.message(app,msg));
            } finally {restoring.set(false);}
        });
    }
}
