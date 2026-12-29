package cn.home.family;

import android.app.AlertDialog;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.graphics.Bitmap;
import android.os.BatteryManager;
import android.view.View;
import android.view.ViewGroup;

import org.junit.*;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.annotation.Config;
import org.robolectric.shadows.ShadowAlertDialog;
import java.util.*;
import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class)
@Config(sdk={30,33},qualifiers="zh-rCN-w360dp-h800dp-xhdpi")
public class FamilyAndroidTest {
    private House app;
    private Family.Person one;
    private Family.Person two;

    @Before public void setUp() {
        app=(House)RuntimeEnvironment.getApplication();
        app.prefs().edit().clear().commit();
        one=new Family.Person("synthetic-contact-a","家人甲","家人甲",UUID.randomUUID().toString());
        two=new Family.Person("synthetic-contact-b","家人乙","家人乙",UUID.randomUUID().toString());
    }

    @Test public void lastDialIssueSurvivesCancellationRehearsalAndSuccess() {
        var prefs=app.prefs();
        String first="没有识别到微信单聊标题栏";
        assertEquals("wechat",FamilyService.saveResultAndSelectPrompt(prefs,false,false,false,first));
        assertEquals(first,prefs.getString("last_dial_issue",""));
        assertFalse(prefs.contains("last_trial"));
        StringBuilder status=new StringBuilder();
        FamilySettings.appendCallStatus(status,prefs);
        assertEquals("\n\n上次操作  "+first,status.toString());

        for(String cancel:new String[]{"已回到桌面，停止微信操作","已取消微信拨号"}) {
            assertNull(FamilyService.saveResultAndSelectPrompt(prefs,false,false,true,cancel));
            assertEquals(cancel,prefs.getString("latest_check",""));
            assertEquals(first,prefs.getString("last_dial_issue",""));
        }
        String trial="演练通过，已停在拨出前，没有呼叫";
        assertEquals("practice",FamilyService.saveResultAndSelectPrompt(prefs,true,true,false,trial));
        assertEquals(trial,prefs.getString("last_trial",""));
        String other="未核对到完整微信备注，已停止操作";
        assertEquals("wechat",FamilyService.saveResultAndSelectPrompt(prefs,false,true,false,other));
        assertEquals(other,prefs.getString("last_trial",""));
        assertEquals(other,prefs.getString("latest_check",""));
        String success="微信视频邀请已发出";
        assertNull(FamilyService.saveResultAndSelectPrompt(prefs,true,false,false,success));
        assertEquals(first,prefs.getString("last_dial_issue",""));
        assertEquals(success,prefs.getString("latest_check",""));
        assertEquals(other,prefs.getString("last_trial",""));

        FamilyService.saveResultAndSelectPrompt(prefs,false,false,false,other);
        assertEquals(other,prefs.getString("last_dial_issue",""));
    }

    @Test public void uncertainSubmissionKeepsWechatVerificationPromptWithoutSuggestingRedial() {
        var prefs=app.prefs();
        for(String unknown:new String[]{"无法确认微信是否发出邀请，请查看微信",
                "微信取屏通道中断，未能确认结果，请查看微信确认是否发出邀请"}) {
            assertEquals("unknown",FamilyService.saveResultAndSelectPrompt(prefs,false,false,false,unknown));
            String cancel="已取消微信拨号";
            FamilyService.saveResultAndSelectPrompt(prefs,false,false,true,cancel);
            StringBuilder status=new StringBuilder();
            FamilySettings.appendCallStatus(status,prefs);
            assertEquals("\n\n上次操作  "+cancel+"\n\n最近一次拨出异常  "+unknown,status.toString());
        }
    }

    @Test public void storesLocalAliasesAndPreventsAmbiguousContacts() throws Exception {
        Family.put(app,one);
        Family.put(app,two);
        assertEquals(2, Family.all(app).size());
        Family.first(app,two);
        assertEquals(two, Family.all(app).get(0));
        Family.Person renamed=new Family.Person(one.shortcut(),one.title(),"称呼",one.picture());
        Family.put(app,renamed);
        assertEquals("称呼",Family.find(app,one.shortcut()).name());
        assertEquals(2,Family.all(app).size());
        try {
            Family.put(app,new Family.Person("other",one.title(),"第三人",UUID.randomUUID().toString()));
            fail("Duplicate title should not be saved");
        } catch(IllegalArgumentException expected) {
            assertTrue(expected.getMessage().contains("重复"));
        }
        Family.remove(app,renamed);
        assertNull(Family.find(app,one.shortcut()));
        assertEquals(1,Family.all(app).size());
    }

    @Test public void corruptContactDataNeverOverwritten() {
        app.prefs().edit().putString("contacts","{bad").commit();
        assertThrows(IllegalStateException.class,()->Family.put(app,one));
        assertEquals("{bad",app.prefs().getString("contacts",""));
    }

    @Test public void invalidContactsRejectedBeforeWriting() {
        for(String title:new String[]{"","  ","家人(3)","家人（5）","家人…","家人\n标题"}) {
            assertThrows(IllegalArgumentException.class,()->new Family.Person("abc",title,"称呼",one.picture()));
        }
        assertThrows(IllegalArgumentException.class,()->new Family.Person("id","名称","家人","../path"));
    }

    @Test public void gateHasNoDefaultOrPlaintextPassword() throws Exception {
        char[] trial="907513".toCharArray();
        assertFalse(Gate.hasPin(app));
        Gate.save(app,trial);
        assertTrue(Gate.hasPin(app));
        assertTrue(Gate.verify(app,trial));
        assertFalse(Gate.verify(app,"907510".toCharArray()));
        String entry=app.prefs().getString("pin_v1","");
        assertFalse(entry.contains(new String(trial)));
        Gate.save(app,trial);
        assertNotEquals(entry,app.prefs().getString("pin_v1",""));
        assertThrows(IllegalArgumentException.class,()->Gate.save(app,"123".toCharArray()));
    }

    @Test public void AndroidBatteryUsesScaleAndChargingFlags() {
        Intent value=new Intent(Intent.ACTION_BATTERY_CHANGED)
                .putExtra(BatteryManager.EXTRA_LEVEL,40)
                .putExtra(BatteryManager.EXTRA_SCALE,200);
        assertEquals(20,BatteryLevel.from(value).percent);
        assertTrue(BatteryLevel.from(value).low(20));
        value.putExtra(BatteryManager.EXTRA_PLUGGED,BatteryManager.BATTERY_PLUGGED_USB);
        assertFalse(BatteryLevel.from(value).low(20));
        value.putExtra(BatteryManager.EXTRA_PLUGGED,0);
        value.putExtra(BatteryManager.EXTRA_STATUS,BatteryManager.BATTERY_STATUS_CHARGING);
        assertFalse(BatteryLevel.from(value).powered);
        assertTrue(BatteryLevel.from(value).low(20));
        value.putExtra(BatteryManager.EXTRA_PLUGGED,BatteryManager.BATTERY_PLUGGED_AC);
        value.putExtra(BatteryManager.EXTRA_STATUS,BatteryManager.BATTERY_STATUS_NOT_CHARGING);
        assertTrue(BatteryLevel.from(value).powered);
        value.putExtra(BatteryManager.EXTRA_SCALE,0);
        assertEquals(-1,BatteryLevel.from(value).percent);
    }

    @Test public void apkCannotPlacePhoneCallsOrReadContacts() {
        for(String p:new String[]{"android.permission.CALL_PHONE","android.permission.READ_CONTACTS",
                "android.permission.READ_CALL_LOG","android.permission.INTERNET",
                "android.permission.RECORD_AUDIO","android.permission.CAMERA","android.permission.QUERY_ALL_PACKAGES"}) {
            assertEquals(PackageManager.PERMISSION_DENIED,app.checkSelfPermission(p));
        }
    }

    static void collect(View v,List<String> result) {
        if(v.getContentDescription()!=null) result.add(v.getContentDescription().toString());
        if(v instanceof ViewGroup g) for(int n=0;n<g.getChildCount();n++)collect(g.getChildAt(n),result);
    }

    @Test public void trialUsesDesktopRemarkForSpeechAndKeepsWechatTitlePrivate() throws Exception {
        assertFalse(app.rehearsal());
        app.rehearsal(true);
        Family.Person daughter=new Family.Person(one.shortcut(),"家人甲","女儿",one.picture());
        Family.put(app,daughter);
        NameAudio.store(app,daughter,new short[1600]);
        try(ActivityController<HomeActivity> controller=Robolectric.buildActivity(HomeActivity.class).setup()) {
            List<String> labels=new ArrayList<>();
            collect(controller.get().getWindow().getDecorView(),labels);
            assertTrue(labels.contains("演练给女儿打微信视频，不拨出"));
            assertTrue(labels.contains("播报桌面备注，女儿"));
            assertFalse(labels.stream().anyMatch(t->t.contains("家人甲")));
            assertEquals("家人甲",Family.find(app,daughter.shortcut()).title());
            assertFalse(labels.contains("给女儿打微信视频"));
            assertTrue(House.of(controller.get()).rehearsal());
            controller.pause().stop();
            app.rehearsal(false);
            controller.restart().resume();
            labels.clear();
            collect(controller.get().getWindow().getDecorView(),labels);
            assertTrue(labels.contains("给女儿打微信视频"));
            assertFalse(labels.stream().anyMatch(label->label.contains("演练")));
        }
    }

    @Test public void speechDependsOnDesktopRemarkAndShortcutNotWechatTitle() throws Exception {
        Family.put(app,one);
        short[] sample=new short[1001];
        sample[0]=32767; sample[998]=-1122;
        assertNull(NameAudio.read(app,one));
        NameAudio.store(app,one,sample);
        assertEquals(app.getNoBackupFilesDir(),NameAudio.file(app,one).getParentFile());
        assertArrayEquals(sample,NameAudio.read(app,one));
        Family.Person alias=new Family.Person(one.shortcut(),one.title(),"叔叔",one.picture());
        Family.put(app,alias);
        assertNull(NameAudio.read(app,alias));
        assertThrows(java.io.IOException.class,()->NameAudio.store(app,one,sample));
        NameAudio.store(app,alias,sample);
        assertArrayEquals(sample,NameAudio.read(app,alias));
        Family.Person edit=new Family.Person(one.shortcut(),"新的微信标题",alias.name(),one.picture());
        Family.put(app,edit);
        assertArrayEquals(sample,NameAudio.read(app,edit));
        assertNull(NameAudio.read(app,new Family.Person("other",edit.title(),edit.name(),one.picture())));
        Family.remove(app,edit);
        assertNull(NameAudio.read(app,edit));
        assertThrows(java.io.IOException.class,()->NameAudio.store(app,edit,sample));
    }

    @Test public void oldRecordingsIncludingClippedRemarksAreRegeneratedAfterUpgrade() throws Exception {
        Family.put(app,one);
        short[] sample=new short[1200];
        for(int oldFormat:new int[]{0x46484d31,0x46484d32,0x46484d33}){
            NameAudio.store(app,one,sample);
            try(java.io.RandomAccessFile f=new java.io.RandomAccessFile(NameAudio.file(app,one),"rw")){
                // Keep the same digest and payload to isolate the format check.
                f.writeInt(oldFormat);
            }
            assertNull(NameAudio.read(app,one));
        }
        NameAudio.store(app,one,sample);
        assertArrayEquals(sample,NameAudio.read(app,one));
        Family.remove(app,one);
    }

    @Test public void cachedTapReadsImmediatelyWithoutWaitingForTheSynthesizer() throws Exception {
        Family.put(app,one);
        short[] sample=new short[8000];
        sample[3000]=1234;
        NameAudio.store(app,one,sample);
        List<short[]> received=new ArrayList<>();
        NameAudio.fetch(app,one,()->true,new NameAudio.Listener(){
            @Override public void ready(short[] frames){received.add(frames);}
            @Override public void failed(){fail("Cached speech failed");}
        });
        assertEquals(1,received.size());
        assertArrayEquals(sample,received.get(0));
        Family.remove(app,one);
    }

    @Test public void damagedAudioIsNotPlayedAsSpeech() throws Exception {
        Family.put(app,one);
        assertThrows(java.io.IOException.class,()->NameAudio.store(app,one,new short[100]));
        NameAudio.store(app,one,new short[1200]);
        try(java.io.RandomAccessFile f=new java.io.RandomAccessFile(NameAudio.file(app,one),"rw")) {
            f.setLength(48);
        }
        assertThrows(java.io.IOException.class,()->NameAudio.read(app,one));
        Family.remove(app,one);
    }

    @Test public void threeAppsAndAvatarSpeechAndVideoOnlyPerPerson() throws Exception {
        Family.put(app,one);
        Family.put(app,two);
        NameAudio.store(app,one,new short[1000]);
        NameAudio.store(app,two,new short[1000]);
        try(ActivityController<HomeActivity> controller=Robolectric.buildActivity(HomeActivity.class).setup()) {
            HomeActivity a=controller.get();
            List<String> labels=new ArrayList<>();
            collect(a.getWindow().getDecorView(),labels);
            assertTrue(labels.toString(),labels.stream().anyMatch(x->x.startsWith("报日期")));
            assertTrue(labels.stream().anyMatch(x->x.startsWith("报时间")));
            for(Apps target:Apps.values()) assertTrue(labels.stream().anyMatch(x->x.startsWith(target.label)));
            assertEquals(3,Apps.values().length);
            for(Family.Person person:Family.all(app)) {
                assertTrue(labels.contains("给"+person.name()+"打微信视频"));
                assertTrue(labels.contains("播报桌面备注，"+person.name()));
                assertFalse(labels.stream().anyMatch(x->x.contains("打微信语音")));
            }
            assertFalse(labels.stream().anyMatch(x->x.contains("拨号盘")||x.contains("钱包")));
        }
    }
    @Test public void firstSettingsEntryNeedsGuardianCode() {
        try(ActivityController<FamilySettings> controller=Robolectric.buildActivity(FamilySettings.class).setup()){
            AlertDialog d=ShadowAlertDialog.getLatestAlertDialog();
            assertNotNull(d);
            assertTrue(d.isShowing());
            android.view.View focus=d.getCurrentFocus();
            assertTrue(focus instanceof android.widget.EditText);
            assertTrue(((android.widget.EditText)focus).getTransformationMethod() instanceof
                    android.text.method.PasswordTransformationMethod);
            assertFalse(Gate.hasPin(app));
            d.cancel();
            org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idle();
            assertTrue(controller.get().isFinishing());
        }
    }
    @Test public void forgedShortcutWithoutPinItemIsRejected() {
        Intent i=new Intent(android.content.pm.LauncherApps.ACTION_CONFIRM_PIN_SHORTCUT);
        try(ActivityController<PinActivity> controller=Robolectric.buildActivity(PinActivity.class,i).create()) {
            assertTrue(controller.get().isFinishing());
            assertTrue(Family.all(app).isEmpty());
        }
    }
    @Test public void noWechatMeansNoRootOrRestriction() {
        assertEquals(InstallLock.State.OPEN,InstallLock.state(app));
        Exception ex=assertThrows(Exception.class,()->InstallLock.change(app,true));
        assertTrue(ex.getMessage().contains("微信"));
        assertEquals(InstallLock.State.OPEN,InstallLock.state(app));
    }
}
