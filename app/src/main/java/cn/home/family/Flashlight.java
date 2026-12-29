package cn.home.family;

import android.hardware.camera2.CameraAccessException;
import android.hardware.camera2.CameraCharacteristics;
import android.hardware.camera2.CameraManager;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;
import android.view.View;
import android.widget.Switch;
import androidx.core.view.AccessibilityDelegateCompat;
import androidx.core.view.ViewCompat;
import androidx.core.view.accessibility.AccessibilityNodeInfoCompat;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** One subscription per visible home screen. Only the camera service confirms a change. */
final class Flashlight extends CameraManager.TorchCallback {
    private static final int OFF=0xffff9035, ON=0xffffe238;
    static final ExecutorService camera = Executors.newSingleThreadExecutor();
    private final Handler main = new Handler(Looper.getMainLooper());
    private final CameraManager manager;
    private final View button;
    private volatile String cameraId;
    private boolean stopped;

    Flashlight(View button) {
        this.button=button;
        manager=button.getContext().getSystemService(CameraManager.class);
        ViewCompat.setAccessibilityDelegate(button,new AccessibilityDelegateCompat() {
            @Override public void onInitializeAccessibilityNodeInfo(View host, AccessibilityNodeInfoCompat info) {
                super.onInitializeAccessibilityNodeInfo(host,info);
                info.setClassName(Switch.class.getName());
                info.setCheckable(true);
                info.setChecked(host.isActivated() ? AccessibilityNodeInfoCompat.CHECKED_STATE_TRUE
                        : AccessibilityNodeInfoCompat.CHECKED_STATE_FALSE);
            }
        });
        show(false,false);
        camera.execute(this::connect);
    }

    private void connect() {
        try {
            for(String id:manager.getCameraIdList()) {
                CameraCharacteristics c=manager.getCameraCharacteristics(id);
                if(Integer.valueOf(CameraCharacteristics.LENS_FACING_BACK).equals(c.get(CameraCharacteristics.LENS_FACING))
                        && Boolean.TRUE.equals(c.get(CameraCharacteristics.FLASH_INFO_AVAILABLE))) {
                    cameraId=id;
                    manager.registerTorchCallback(this,main);
                    return;
                }
            }
            Log.w("FamilyHome","未找到带闪光灯的后置相机");
        } catch(CameraAccessException | IllegalArgumentException | SecurityException e) {
            Log.e("FamilyHome","无法读取手电筒状态",e);
        }
    }

    void stop() {
        stopped=true;
        camera.execute(()->manager.unregisterTorchCallback(this));
    }

    private void set(boolean on) {
        try {
            manager.setTorchMode(cameraId,on);
        } catch(CameraAccessException | IllegalArgumentException | SecurityException e) {
            Log.e("FamilyHome","手电筒切换失败",e);
            main.post(()->{
                if(!stopped) Ui.message(button.getContext(),"手电筒暂时无法切换");
            });
        }
    }

    @Override public void onTorchModeChanged(String id,boolean enabled) {
        if(id.equals(cameraId)) main.post(()->show(true,enabled));
    }

    @Override public void onTorchModeUnavailable(String id) {
        if(id.equals(cameraId)) main.post(()->show(false,false));
    }

    private void show(boolean available,boolean on) {
        if(stopped) return;
        Ui.touch(button,on ? ON : OFF,22,v->camera.execute(()->set(!on)));
        button.setActivated(on);
        button.setEnabled(available);
        button.setAlpha(available ? 1f : .55f);
        button.setContentDescription(available ? "手电筒" : "手电筒，暂不可用");
    }
}
