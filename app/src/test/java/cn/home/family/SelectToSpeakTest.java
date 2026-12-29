package cn.home.family;

import android.Manifest;
import android.app.Application;
import android.content.ComponentName;
import android.content.pm.ApplicationInfo;
import android.content.pm.ServiceInfo;
import android.os.Looper;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.LooperMode;

import java.io.IOException;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;
import java.util.function.BooleanSupplier;

import static org.junit.Assert.*;
import static org.robolectric.Shadows.shadowOf;

@RunWith(RobolectricTestRunner.class)
@Config(sdk=33, application=Application.class)
@LooperMode(LooperMode.Mode.PAUSED)
public final class SelectToSpeakTest {
    private static final String PACKAGE="com.google.android.marvin.talkback";
    private static final String CLASS="com.google.android.accessibility.selecttospeak.SelectToSpeakService";

    // Configuration and binding are intentionally independent, as on the phone.
    private static final class Phone implements SelectToSpeak.Device {
        volatile boolean wanted=true, configured, bound;
        int writes;
        IOException failure;
        Runnable beforeWrite=()->{};

        @Override public boolean wanted() { return wanted; }
        @Override public boolean configured() { return configured; }
        @Override public boolean bound() { return bound; }
        @Override public void enable(BooleanSupplier stillWanted) throws IOException {
            assertNotSame(Looper.getMainLooper(), Looper.myLooper());
            beforeWrite.run();
            if(!stillWanted.getAsBoolean())throw new IOException("已取消开启随选朗读");
            if(failure!=null)throw failure;
            writes++;
            configured=true;
        }
    }

    private final Phone phone=new Phone();
    private final ArrayDeque<Runnable> tasks=new ArrayDeque<>();
    private final List<String> results=new ArrayList<>();
    private SelectToSpeak reader;

    @Before public void setUp() { reader=new SelectToSpeak(phone,tasks::addLast); }
    @After public void tearDown() { reader.close(); }

    private void result(String error) {
        assertSame(Looper.getMainLooper(),Looper.myLooper());
        results.add(error);
    }

    private void runWorker() throws Exception {
        shadowOf(Looper.getMainLooper()).idle();
        while(!tasks.isEmpty()) {
            FutureTask<Void> work=new FutureTask<>(tasks.removeFirst(),null);
            new Thread(work,"test-reader").start();
            work.get(5,TimeUnit.SECONDS);
            shadowOf(Looper.getMainLooper()).idle();
        }
    }

    private void settle() {
        shadowOf(Looper.getMainLooper()).idleFor(60,TimeUnit.SECONDS);
    }

    @Test public void backgroundAndCallRequestsShareOneWriteAndWaitForActualBinding() throws Exception {
        reader.ensure(null);
        reader.ensure(this::result);
        reader.ensure(this::result);
        runWorker();
        assertEquals(1,phone.writes);
        assertTrue(results.isEmpty());
        reader.ensure(this::result);
        runWorker();
        assertEquals(1,phone.writes);
        assertTrue(results.isEmpty());
        phone.bound=true;
        settle();
        assertEquals(3,results.size());
        for(String error:results)assertNull(error);
    }

    @Test public void alreadyEnabledServiceDoesNotNeedAnotherWriteWhileBinding() throws Exception {
        phone.configured=true;
        reader.ensure(this::result);
        runWorker();
        assertEquals(0,phone.writes);
        assertTrue(results.isEmpty());
        phone.bound=true;
        settle();
        reader.ensure(this::result);
        runWorker();
        assertEquals(2,results.size());
        assertNull(results.get(0));
        assertNull(results.get(1));
        assertEquals(0,phone.writes);
    }

    @Test public void aLaterDisableIsDetectedEvenAfterASuccessfulCheck() throws Exception {
        phone.configured=phone.bound=true;
        reader.ensure(null);
        runWorker();
        assertEquals(0,phone.writes);
        phone.configured=phone.bound=false;
        reader.ensure(this::result);
        runWorker();
        assertEquals(1,phone.writes);
        assertTrue(results.isEmpty());
        phone.bound=true;
        settle();
        assertEquals(1,results.size());
        assertNull(results.get(0));
    }

    @Test public void disableDuringBindingIsObservedButOurOwnNotificationDoesNotRewrite() throws Exception {
        phone.configured=true;
        reader.ensure(this::result);
        runWorker();
        phone.configured=false;
        reader.servicesChanged();
        shadowOf(Looper.getMainLooper()).idleFor(110,TimeUnit.MILLISECONDS);
        runWorker();
        assertEquals(1,phone.writes);
        assertTrue(results.isEmpty());
        reader.servicesChanged();
        phone.bound=true;
        settle();
        runWorker();
        assertEquals(1,phone.writes);
        assertEquals(1,results.size());
        assertNull(results.get(0));
    }

    @Test public void aNewSettingsEventDoesNotReplayAFailedCall() throws Exception {
        phone.failure=new IOException("无障碍服务列表已变化");
        reader.ensure(this::result);
        reader.servicesChanged();
        runWorker();
        assertEquals(List.of("无障碍服务列表已变化"),results);
        phone.failure=null;
        phone.configured=phone.bound=true;
        reader.servicesChanged();
        runWorker();
        assertEquals("已连接",reader.status());
        assertEquals(1,results.size());
    }

    @Test public void missingExceptionMessageNeverCountsAsSuccess() throws Exception {
        phone.failure=new IOException();
        reader.ensure(this::result);
        runWorker();
        assertEquals(List.of("无法开启随选朗读"),results);
    }

    @Test public void switchingModesDuringAuthorizationPreventsTheWrite() throws Exception {
        phone.beforeWrite=()->phone.wanted=false;
        reader.ensure(this::result);
        runWorker();
        settle();
        assertFalse(phone.wanted);
        assertEquals(0,phone.writes);
        assertFalse(results.contains(null));
    }

    @Test public void visualModeNeverRequestsAuthorizationAndCannotResumePendingCalls() throws Exception {
        phone.wanted=false;
        phone.beforeWrite=()->fail("Root 识别模式不应请求开启随选朗读");
        reader.ensure(null);
        runWorker();
        phone.wanted=true;
        phone.configured=true;
        reader.ensure(this::result);
        runWorker();
        assertTrue(results.isEmpty());
        phone.wanted=false;
        phone.bound=true;
        settle();
        assertFalse(results.contains(null));
        assertEquals(0,phone.writes);
    }

    @Test public void closingBeforeWorkerStartsCancelsTheWriteAndAllCallbacks() throws Exception {
        reader.ensure(this::result);
        reader.ensure(this::result);
        reader.close();
        runWorker();
        settle();
        assertEquals(0,phone.writes);
        assertTrue(results.isEmpty());
    }

    @Test public void lateBindingCannotResumeACallAfterServiceTeardown() throws Exception {
        phone.configured=true;
        reader.ensure(this::result);
        runWorker();
        assertTrue(results.isEmpty());
        reader.close();
        phone.bound=true;
        settle();
        assertTrue(results.isEmpty());
    }

    @Test public void successfulWriteWithoutBindingIsNotSuccess() throws Exception {
        reader.ensure(this::result);
        runWorker();
        assertEquals(1,phone.writes);
        settle();
        assertEquals(1,results.size());
        assertNotNull(results.get(0));
        assertFalse(results.get(0).isEmpty());
        phone.bound=true;
        settle();
        assertEquals(1,results.size());
    }

    @Test public void deniedWriteExplainsFailureToEveryWaitingCaller() throws Exception {
        phone.failure=new IOException("无法自动开启随选朗读，请检查 Root 授权");
        reader.ensure(this::result);
        reader.ensure(this::result);
        runWorker();
        assertFalse(phone.configured);
        assertEquals(2,results.size());
        for(String error:results)assertTrue(error!=null && error.contains("Root"));
    }

    @Test public void serviceListMatchesWholeComponentsIncludingShortNames() {
        ComponentName family=new ComponentName("cn.home.family","cn.home.family.FamilyService");
        ComponentName target=new ComponentName(PACKAGE,CLASS);
        String list="cn.home.family/.FamilyService:"+PACKAGE+"/"+CLASS+":other/.Reader";
        assertTrue(SelectToSpeak.contains(list,family));
        assertTrue(SelectToSpeak.contains(list,target));
        assertFalse(SelectToSpeak.contains(null,target));
        assertFalse(SelectToSpeak.contains("",target));
        assertFalse(SelectToSpeak.contains(PACKAGE+"/.TalkBackService",target));
        assertFalse(SelectToSpeak.contains("other/"+CLASS+":"+PACKAGE+"/"+CLASS+"Extra",target));
        assertFalse(SelectToSpeak.contains("not."+family.flattenToString(),family));
    }

    private static ServiceInfo systemReader() {
        ServiceInfo s=new ServiceInfo();
        s.packageName=PACKAGE;
        s.name=CLASS;
        s.enabled=s.exported=true;
        s.permission=Manifest.permission.BIND_ACCESSIBILITY_SERVICE;
        s.applicationInfo=new ApplicationInfo();
        s.applicationInfo.packageName=PACKAGE;
        s.applicationInfo.enabled=true;
        s.applicationInfo.flags=ApplicationInfo.FLAG_INSTALLED|ApplicationInfo.FLAG_SYSTEM;
        return s;
    }

    @Test public void onlyTheEnabledSystemReaderWithTheExpectedPermissionIsTrusted() {
        assertTrue(SelectToSpeak.systemReader(systemReader()));
        ServiceInfo s=systemReader();
        s.name=PACKAGE+".TalkBackService";
        assertFalse(SelectToSpeak.systemReader(s));
        s=systemReader();
        s.packageName=s.applicationInfo.packageName="other.package";
        assertFalse(SelectToSpeak.systemReader(s));
        s=systemReader();
        s.permission=null;
        assertFalse(SelectToSpeak.systemReader(s));
        s=systemReader();
        s.enabled=false;
        assertFalse(SelectToSpeak.systemReader(s));
        s=systemReader();
        s.applicationInfo.enabled=false;
        assertFalse(SelectToSpeak.systemReader(s));
        s=systemReader();
        s.applicationInfo.flags&=~ApplicationInfo.FLAG_SYSTEM;
        assertFalse(SelectToSpeak.systemReader(s));
        s=systemReader();
        s.applicationInfo.flags|=ApplicationInfo.FLAG_SUSPENDED;
        assertFalse(SelectToSpeak.systemReader(s));
    }
}
