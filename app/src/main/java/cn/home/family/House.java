package cn.home.family;

import android.app.Application;
import android.app.KeyguardManager;
import android.content.*;
import android.media.AudioManager;
import android.os.Build;
import android.os.PowerManager;
import android.util.Log;
import java.lang.ref.WeakReference;

public final class House extends Application {
    Navigation navigation;
    BatteryLevel level = new BatteryLevel(-1,false);
    private WeakReference<HomeActivity> home = new WeakReference<>(null);
    private WeakReference<ChargeActivity> alert = new WeakReference<>(null);
    private boolean alertStarting;
    private String pendingSpeech;
    void announceOnReturn(String key) {
        pendingSpeech=key;
        speakPending();
    }
    private void speakPending() {
        HomeActivity h=home.get();
        if (pendingSpeech!=null && h!=null && !alertStarting && alert.get()==null &&
                getSystemService(AudioManager.class).getMode()==AudioManager.MODE_NORMAL) {
            Voice.say(h,pendingSpeech);
            pendingSpeech=null;
        }
    }

    static House of(Context c) { return (House)c.getApplicationContext(); }
    SharedPreferences prefs() { return getSharedPreferences("family", MODE_PRIVATE); }
    boolean rehearsal(){return prefs().getBoolean("rehearse_video",false);}
    void rehearsal(boolean value){prefs().edit().putBoolean("rehearse_video",value).apply();}
    int threshold() { return prefs().getInt("battery_pct",20); }
    void threshold(int percent) {
        prefs().edit().putInt("battery_pct",percent).putBoolean("charge_shown",false).apply();
    }

    @Override public void onCreate() {
        super.onCreate();
        navigation = new Navigation(this);
        IntentFilter events = new IntentFilter();
        events.addAction(Intent.ACTION_BATTERY_CHANGED);
        events.addAction(Intent.ACTION_TIME_TICK);
        events.addAction(Intent.ACTION_DATE_CHANGED);
        events.addAction(Intent.ACTION_TIME_CHANGED);
        events.addAction(Intent.ACTION_TIMEZONE_CHANGED);
        events.addAction(Intent.ACTION_USER_PRESENT);
        events.addAction(Intent.ACTION_SCREEN_ON);
        BroadcastReceiver status = new BroadcastReceiver() {
            @Override public void onReceive(Context c, Intent intent) {
                if (Intent.ACTION_USER_PRESENT.equals(intent.getAction())) navigation.unlocked();
                if (Intent.ACTION_BATTERY_CHANGED.equals(intent.getAction())) {
                    level=BatteryLevel.from(intent);
                    if (level.rearm(threshold())) {
                        alertStarting=false;
                        if (prefs().getBoolean("charge_shown",false)) prefs().edit().remove("charge_shown").apply();
                        ChargeActivity shown=alert.get();
                        if (shown!=null && !shown.preview()) shown.finish();
                    }
                }
                HomeActivity h=home.get();
                if (h!=null) h.refresh();
                checkBattery();
            }
        };
        // Read the sticky battery independently. Some builds omit this initial callback
        // when a non-exported receiver subscribes to a filter with several actions.
        Intent initial=registerReceiver(null,new IntentFilter(Intent.ACTION_BATTERY_CHANGED));
        if(initial!=null)level=BatteryLevel.from(initial);
        if (Build.VERSION.SDK_INT>=33) registerReceiver(status,events,Context.RECEIVER_NOT_EXPORTED);
        else registerReceiver(status,events);
    }
    void onHome(HomeActivity h) {
        home=new WeakReference<>(h);
        if (alert.get()==null) alertStarting=false;
        checkBattery();
        speakPending();
    }
    void left(HomeActivity h) { if(home.get()==h) home.clear(); }
    void onAlert(ChargeActivity a) {
        alertStarting=false;
        alert=new WeakReference<>(a);
        if (!a.preview()) prefs().edit().putBoolean("charge_shown",true).apply();
    }
    void left(ChargeActivity a) { if(alert.get()==a) alert.clear(); }
    void checkBattery() {
        if (navigation.temporary() || !level.low(threshold()) || prefs().getBoolean("charge_shown",false) || alertStarting || alert.get()!=null) return;
        HomeActivity h=home.get();
        FamilyService s=FamilyService.current();
        if (h==null && s==null) return;
        if (!getSystemService(PowerManager.class).isInteractive() ||
                getSystemService(KeyguardManager.class).isKeyguardLocked() ||
                getSystemService(AudioManager.class).getMode()!=AudioManager.MODE_NORMAL ||
                (s!=null && s.isDialing())) return;
        try {
            alertStarting=true;
            Context source=h!=null ? h : s;
            source.startActivity(new Intent(source,ChargeActivity.class)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_EXCLUDE_FROM_RECENTS));
        } catch (ActivityNotFoundException | SecurityException ex) {
            alertStarting=false;
            Log.e("FamilyHome","系统拒绝显示充电提醒",ex);
            Ui.message(this,"系统未允许充电提醒，请检查后台弹出权限");
        }
    }
}
