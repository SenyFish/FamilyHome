package cn.home.family;

import android.content.pm.PackageManager;
import android.hardware.camera2.CameraCharacteristics;
import android.hardware.camera2.CameraManager;
import android.os.Looper;
import android.view.View;
import android.widget.LinearLayout;
import androidx.core.view.accessibility.AccessibilityNodeInfoCompat;
import java.util.ArrayList;
import java.util.concurrent.TimeUnit;
import org.junit.*;
import org.junit.runner.RunWith;
import org.robolectric.*;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.annotation.Config;
import org.robolectric.shadows.ShadowCameraCharacteristics;
import org.robolectric.shadows.ShadowToast;
import static org.junit.Assert.*;
import static org.robolectric.Shadows.shadowOf;

@RunWith(RobolectricTestRunner.class)
@Config(sdk={30,33},qualifiers="zh-rCN-w320dp-h640dp-xhdpi")
public class FlashlightTest {
    private House app;
    private CameraManager manager;

    @Before public void setUp() {
        app=(House)RuntimeEnvironment.getApplication();
        manager=app.getSystemService(CameraManager.class);
        shadowOf(app.getPackageManager()).setSystemFeature(PackageManager.FEATURE_CAMERA_FLASH,true);
    }

    private void add(String id,int facing,boolean flash) {
        CameraCharacteristics info=ShadowCameraCharacteristics.newCameraCharacteristics();
        shadowOf(info).set(CameraCharacteristics.LENS_FACING,facing);
        shadowOf(info).set(CameraCharacteristics.FLASH_INFO_AVAILABLE,flash);
        shadowOf(manager).addCamera(id,info);
    }

    private static void sync() throws Exception {
        Flashlight.camera.submit(()->{}).get(5,TimeUnit.SECONDS);
        shadowOf(Looper.getMainLooper()).idle();
    }

    private static ArrayList<View> find(HomeActivity home,String label) {
        ArrayList<View> result=new ArrayList<>();
        home.getWindow().getDecorView().findViewsWithText(result,label,View.FIND_VIEWS_WITH_CONTENT_DESCRIPTION);
        result.removeIf(v->!v.getContentDescription().toString().startsWith(label));
        return result;
    }

    @Test public void flashlightHasItsOwnFullWidthRowBetweenDateAndApps() throws Exception {
        add("rear",CameraCharacteristics.LENS_FACING_BACK,true);
        try(ActivityController<HomeActivity> controller=Robolectric.buildActivity(HomeActivity.class).setup()) {
            HomeActivity home=controller.get();
            sync();
            View date=find(home,"报日期").get(0);
            View light=find(home,"手电筒").get(0);
            View apps=(View)find(home,"微信").get(0).getParent();
            assertSame(date.getParent(),light.getParent());
            assertSame(apps.getParent(),light.getParent());
            assertTrue(date.getBottom()<light.getTop());
            assertTrue(light.getBottom()<apps.getTop());
            assertEquals(date.getWidth(),light.getWidth());
            assertEquals(apps.getWidth(),light.getWidth());
            assertTrue(light.getHeight()>=Ui.px(home,80));
            for(Apps app:Apps.values()) assertSame(apps,find(home,app.label).get(0).getParent());
        }
    }

    @Test public void homeSelectsRearFlashAndTracksSystemChanges() throws Exception {
        add("0",CameraCharacteristics.LENS_FACING_FRONT,true);
        add("1",CameraCharacteristics.LENS_FACING_BACK,false);
        add("rear",CameraCharacteristics.LENS_FACING_BACK,true);
        try(ActivityController<HomeActivity> controller=Robolectric.buildActivity(HomeActivity.class).setup()) {
            HomeActivity home=controller.get();
            sync();
            // Robolectric does not deliver the initial state when registering the callback.
            manager.setTorchMode("rear",false);
            sync();
            assertEquals(1,find(home,"手电筒").size());
            View tile=find(home,"手电筒").get(0);
            assertTrue(tile.isEnabled());
            assertFalse(tile.isActivated());
            assertTrue(tile.performClick());
            sync();
            assertTrue(shadowOf(manager).getTorchMode("rear"));
            AccessibilityNodeInfoCompat info=AccessibilityNodeInfoCompat.wrap(tile.createAccessibilityNodeInfo());
            assertTrue(info.isCheckable());
            assertEquals(AccessibilityNodeInfoCompat.CHECKED_STATE_TRUE,info.getChecked());
            manager.setTorchMode("0",false);
            sync();
            assertTrue(tile.isActivated());
            assertTrue(tile.performClick());
            sync();
            assertFalse(shadowOf(manager).getTorchMode("rear"));
            assertFalse(tile.isActivated());
            manager.setTorchMode("rear",true);
            sync();
            assertTrue(tile.isActivated());

            controller.pause().stop();
            sync();
            assertTrue(shadowOf(manager).getTorchMode("rear"));
            manager.setTorchMode("rear",false);
            sync();
            assertTrue(tile.isActivated());
            controller.restart().start().resume().visible();
            sync();
            assertFalse(tile.isEnabled());
            manager.setTorchMode("rear",false);
            sync();
            assertSame(tile,find(home,"手电筒").get(0));
            assertTrue(tile.isEnabled());
            assertFalse(tile.isActivated());
        }
    }

    @Test public void unavailableCameraClearsLightAndRecoversWithoutAnOptimisticToggle() throws Exception {
        add("rear",CameraCharacteristics.LENS_FACING_BACK,true);
        View button=new LinearLayout(app);
        Flashlight light=new Flashlight(button);
        try {
            sync();
            manager.setTorchMode("rear",true);
            sync();
            light.onTorchModeUnavailable("other");
            sync();
            assertTrue(button.isActivated());
            light.onTorchModeUnavailable("rear");
            sync();
            assertFalse(button.isEnabled());
            assertFalse(button.isActivated());
            manager.setTorchMode("rear",false);
            sync();
            assertTrue(button.isEnabled());
            shadowOf(manager).removeCamera("rear");
            assertTrue(button.performClick());
            sync();
            assertFalse(button.isActivated());
            assertEquals("手电筒暂时无法切换",ShadowToast.getTextOfLatestToast());
        } finally {
            light.stop();
            sync();
        }
    }

    @Test public void queuedCallbackCannotRelightAStoppedButton() throws Exception {
        add("rear",CameraCharacteristics.LENS_FACING_BACK,true);
        View button=new LinearLayout(app);
        Flashlight light=new Flashlight(button);
        sync();
        light.onTorchModeChanged("rear",true);
        light.stop();
        sync();
        assertFalse(button.isActivated());
    }

    @Test public void noFlashLeavesTheThreeAppShortcutsAlone() {
        shadowOf(app.getPackageManager()).setSystemFeature(PackageManager.FEATURE_CAMERA_FLASH,false);
        try(ActivityController<HomeActivity> controller=Robolectric.buildActivity(HomeActivity.class).setup()) {
            assertTrue(find(controller.get(),"手电筒").isEmpty());
            for(Apps app:Apps.values()) assertEquals(1,find(controller.get(),app.label).size());
        }
    }
}
