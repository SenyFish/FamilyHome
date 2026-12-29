package cn.home.family;

import android.accessibilityservice.AccessibilityService;
import android.accessibilityservice.AccessibilityServiceInfo;
import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.LauncherApps;
import android.content.pm.ShortcutInfo;
import android.media.AudioManager;
import android.os.Process;
import android.view.accessibility.AccessibilityEvent;
import java.lang.ref.WeakReference;
import java.util.Collections;
import java.util.List;
import java.util.function.Consumer;

public final class FamilyService extends AccessibilityService {
    private static volatile WeakReference<FamilyService> live=new WeakReference<>(null);
    private CallDriver driver;
    private VisualDriver visual;
    private SelectToSpeak reader;
    private DialGuard guard;
    private boolean awaitingShortcut;
    private boolean userCancelled;
    private void disarm() {
        awaitingShortcut=false;
        DialGuard before=guard;
        guard=null;
        if(before!=null) {
            Navigation.of(this).dial(false);
            before.close();
        }
    }
    void cancelGuard(DialGuard owner,String reason) {
        if(owner==guard) {
            userCancelled="已取消微信拨号".equals(reason);
            abort(reason);
        }
    }
    static void focusLeftHome() {
        FamilyService s=current();
        if(s!=null && s.awaitingShortcut)s.abort("已离开桌面，已停止拨号");
    }
    @Override protected boolean onKeyEvent(android.view.KeyEvent e) {
        return guard!=null && guard.key(e);
    }
    static FamilyService current() { return live.get(); }
    static void prepareControls(Consumer<String> done) {
        FamilyService service=current();
        if(service!=null && service.reader!=null) service.reader.ensure(done);
        else if(done!=null) done.accept("请先开启家人桌面的无障碍服务");
    }
    static String readerStatus() {
        FamilyService service=current();
        return service==null || service.reader==null ? "家人桌面无障碍未连接" : service.reader.status();
    }
    boolean isDialing() { return guard!=null || (driver!=null && driver.active()) || (visual!=null && visual.active()); }

    @Override protected void onServiceConnected() {
        super.onServiceConnected();
        abort("微信辅助服务已重新连接");
        // A running Android 13 service can keep the flags from before an in-place update.
        AccessibilityServiceInfo info=getServiceInfo();
        if(info!=null && (info.flags & AccessibilityServiceInfo.FLAG_ENABLE_ACCESSIBILITY_VOLUME)==0) {
            info.flags |= AccessibilityServiceInfo.FLAG_ENABLE_ACCESSIBILITY_VOLUME;
            setServiceInfo(info);
        }
        driver=new CallDriver(this);
        visual=new VisualDriver(this);
        if(reader!=null)reader.close();
        reader=new SelectToSpeak(this);
        live=new WeakReference<>(this);
        Navigation.of(this).serviceReady();
        reader.ensure(null);
        House.of(this).checkBattery();
    }
    @Override public void onAccessibilityEvent(AccessibilityEvent e) {
        if(driver!=null && driver.active() && e!=null && Apps.WECHAT.pkg.contentEquals(e.getPackageName()==null ? "" : e.getPackageName())) {
            driver.event(e);
        }
    }
    @Override public void onInterrupt() { abort("微信通话辅助已中断"); }
    @Override public boolean onUnbind(Intent i) { release(); return super.onUnbind(i); }
    @Override public void onDestroy() { release(); super.onDestroy(); }

    private void abort(String reason) {
        try {
            if(driver!=null && driver.active())driver.cancel(reason);
            if(visual!=null && visual.active())visual.cancel(reason);
        } finally { disarm(); }
    }
    private void release() {
        if(live.get()==this) live.clear();
        if(reader!=null)reader.close();
        abort("微信通话辅助已关闭");
    }
    static void cancelOnHome() {
        FamilyService s=current();
        if(s!=null && s.isDialing()) {
            s.userCancelled=true;
            s.abort("已回到桌面，停止微信操作");
        }
    }
    static void call(Activity activity,Family.Person person) {
        final boolean rehearsal=House.of(activity).rehearsal();
        FamilyService s=current();
        if (s==null) { inform(activity,"请先开启家人桌面的无障碍服务","access"); return; }
        if (s.isDialing()) { Ui.message(activity,"正在打开微信"); return; }
        if (activity.getSystemService(AudioManager.class).getMode()!=AudioManager.MODE_NORMAL) {
            Ui.message(activity,"通话或录音中，未发起新通话"); return;
        }
        if (!Apps.hasNetwork(activity)) { inform(activity,"未连接网络，请检查 Wi-Fi","offline"); return; }
        if (Apps.WECHAT.launchIntent(activity)==null) { inform(activity,"手机未安装微信标准版","missing"); return; }
        LauncherApps launcher=activity.getSystemService(LauncherApps.class);
        try {
            if (!launcher.hasShortcutHostPermission()) {
                inform(activity,"请先将家人桌面设为默认桌面","check"); return;
            }
            LauncherApps.ShortcutQuery query = new LauncherApps.ShortcutQuery()
                .setPackage(Apps.WECHAT.pkg)
                .setShortcutIds(Collections.singletonList(person.shortcut()))
                .setQueryFlags(LauncherApps.ShortcutQuery.FLAG_MATCH_PINNED);
            List<ShortcutInfo> list=launcher.getShortcuts(query,Process.myUserHandle());
            if(list==null || list.size()!=1 || !valid(list.get(0),person)) {
                inform(activity,"微信快捷方式已失效，请从联系人资料页重新添加","check"); return;
            }
            AccessibilityServiceInfo info=s.getServiceInfo();
            if(info==null || (info.getCapabilities() & AccessibilityServiceInfo.CAPABILITY_CAN_REQUEST_FILTER_KEY_EVENTS)==0) {
                inform(activity,"按键防误触权限还未生效，请重新开启家人桌面无障碍服务","access");
                return;
            }
            Voice.stop();
            boolean root=House.of(s).prefs().getBoolean(VisualDriver.KEY,false);
            boolean needsReader=!root && WeChat81.supported(activity);
            s.userCancelled=false;
            s.awaitingShortcut=true;
            DialGuard current=new DialGuard(s,root);
            s.guard=current;
            Navigation.of(s).dial(true);
            Consumer<String> start=error->{
                // A pending system permission or binding must never resume a cancelled call.
                if(s.guard!=current || current()!=s || !s.awaitingShortcut)return;
                if(activity.isFinishing() || activity.isDestroyed() || !activity.hasWindowFocus()
                        || House.of(activity).rehearsal()!=rehearsal || !Apps.hasNetwork(activity)
                        || House.of(activity).prefs().getBoolean(VisualDriver.KEY,false)!=root
                        || activity.getSystemService(AudioManager.class).getMode()!=AudioManager.MODE_NORMAL) {
                    s.cancelGuard(current,"桌面或网络已变化，已停止拨号");
                    return;
                }
                if(error!=null) { s.report(false,rehearsal,error); return; }
                CallDriver.Result callback=(ok,msg)->s.report(ok,rehearsal,msg);
                try {
                    if(needsReader && (!launcher.hasShortcutHostPermission()
                            || !person.equals(Family.find(activity,person.shortcut())))) {
                        s.report(false,rehearsal,"桌面或家人资料已变化，没有拨出");
                        return;
                    }
                    Runnable launch=()->{
                        if(s.guard!=current)throw new IllegalStateException("已取消拨号");
                        s.awaitingShortcut=false;
                        launcher.startShortcut(list.get(0),null,null);
                    };
                    if(root) {
                        s.visual.start(activity,launch,current,person.title(),rehearsal,callback);
                    } else {
                        s.driver.start(person.title(),rehearsal,current,()->{
                            if(s.guard==current)s.disarm();
                        },callback);
                        if(s.guard==current && s.driver.active())launch.run();
                    }
                } catch(RuntimeException e) {
                    s.abort("未能启动微信快捷方式，请重新绑定");
                    android.util.Log.e("FamilyGuard","快捷方式启动失败 "+e.getClass().getSimpleName());
                }
            };
            current.show(()->{
                if(s.guard!=current)return;
                if(needsReader) s.reader.ensure(start);
                else {
                    // Other WeChat versions can expose their controls independently.
                    if(!root)s.reader.ensure(null);
                    start.accept(null);
                }
            });
        } catch (RuntimeException e) {
            boolean protecting=s.awaitingShortcut;
            s.abort("未能启动微信辅助");
            android.util.Log.e("FamilyGuard","防误触或快捷方式初始化失败 "+e.getClass().getSimpleName());
            inform(activity,protecting?"防误触未启动，请检查家人桌面无障碍服务":"系统不允许访问该快捷方式，请核对默认桌面","check");
        }
    }
    static boolean valid(ShortcutInfo info,Family.Person p) {
        return info.isPinned() && info.isEnabled() && Apps.WECHAT.pkg.equals(info.getPackage())
                && p.shortcut().equals(info.getId()) && Process.myUserHandle().equals(info.getUserHandle());
    }
    private static void inform(Context c,String msg,String key) {
        Ui.message(c,msg);
        Voice.say(c,key);
    }
    // Keep one diagnostic across rehearsals, successful calls and explicit cancellations.
    // A result after submission can be uncertain, so preserve the driver's exact prompt.
    static String saveResultAndSelectPrompt(SharedPreferences prefs,boolean ok,boolean rehearsal,
                                            boolean userCancelled,String message) {
        SharedPreferences.Editor edit=prefs.edit().putString("latest_check",message);
        if(rehearsal)edit.putString("last_trial",message);
        else if(!ok && !userCancelled)edit.putString("last_dial_issue",message);
        edit.apply();
        if(userCancelled || (ok && !rehearsal))return null;
        if(ok)return "practice";
        return message.contains("是否") || message.contains("确认发出") ? "unknown" : "wechat";
    }
    private void report(boolean ok,boolean rehearsal,String message) {
        disarm();
        String key=saveResultAndSelectPrompt(House.of(this).prefs(),ok,rehearsal,userCancelled,message);
        if(key==null)return;
        Ui.message(this,message);
        if (getSystemService(AudioManager.class).getMode()!=AudioManager.MODE_NORMAL) return;
        // Android 15+ accepts audio focus only while foreground. Preserve the
        // on-screen result now and announce it after returning to our home.
        if (android.os.Build.VERSION.SDK_INT>=35) House.of(this).announceOnReturn(key);
        else Voice.say(this,key);
    }
}
