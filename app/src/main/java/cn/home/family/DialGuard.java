package cn.home.family;

import android.accessibilityservice.AccessibilityService;
import android.accessibilityservice.AccessibilityServiceInfo;
import android.accessibilityservice.GestureDescription;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.graphics.Path;
import android.graphics.PixelFormat;
import android.graphics.Point;
import android.graphics.Rect;
import android.graphics.Region;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;
import android.view.AttachedSurfaceControl;
import android.view.Display;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.View;
import android.view.ViewConfiguration;
import android.view.WindowManager;
import android.view.accessibility.AccessibilityNodeInfo;
import android.view.accessibility.AccessibilityWindowInfo;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;

import androidx.annotation.RequiresApi;
import androidx.core.content.ContextCompat;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowInsetsCompat;

import java.io.IOException;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.function.BooleanSupplier;

import static android.view.WindowManager.LayoutParams.*;

/**
 * A short-lived window belonging to the accessibility service. The device's
 * navigation settings, notification policy and input devices are never changed.
 * An instance is used for exactly one user-initiated dialing attempt.
 */
final class DialGuard implements RootScreen.Permit, AutoCloseable {
    private final FamilyService service;
    private final WindowManager windows;
    private final Handler main=new Handler(Looper.getMainLooper());
    private final FrameLayout cover;
    private final LinearLayout exits;
    private final Point size=new Point();
    private final boolean visual;
    private boolean registered,added,keys;
    private volatile boolean closed;
    private boolean started;
    private final BroadcastReceiver screen=new BroadcastReceiver() {
        @Override public void onReceive(Context c,Intent i) {
            if(Intent.ACTION_SCREEN_OFF.equals(i.getAction())) stop("屏幕已关闭，已停止拨号");
        }
    };

    @SuppressWarnings("deprecation")
    DialGuard(FamilyService service,boolean visual) {
        this.service=service;
        this.visual=visual;
        windows=service.getSystemService(WindowManager.class);
        windows.getDefaultDisplay().getRealSize(size);
        cover=new FrameLayout(service);
        cover.setClickable(true);
        cover.setOnGenericMotionListener((v,event)->true);
        cover.setMotionEventSplittingEnabled(true);
        cover.setLayoutDirection(View.LAYOUT_DIRECTION_LTR);
        View indicator=new View(service);
        indicator.setBackgroundColor(0xff00a884);
        cover.addView(indicator,new FrameLayout.LayoutParams(Ui.FULL,Ui.px(service,3),Gravity.TOP));
        exits=Ui.row(service);
        exits.setBackgroundColor(Ui.NAVY);
        boolean right=backAtRight();
        View back=button(R.drawable.guard_back,"返回",AccessibilityService.GLOBAL_ACTION_BACK);
        View home=button(R.drawable.guard_home,"回到桌面",AccessibilityService.GLOBAL_ACTION_HOME);
        View blank=new View(service);
        exits.addView(right?blank:back,Ui.flex(Ui.FULL));
        exits.addView(home,Ui.flex(Ui.FULL));
        exits.addView(right?back:blank,Ui.flex(Ui.FULL));
        cover.addView(exits,new FrameLayout.LayoutParams(Ui.FULL,Ui.px(service,44),Gravity.BOTTOM));
        ViewCompat.setOnApplyWindowInsetsListener(cover,(view,insets)->{
            int nav=insets.getInsetsIgnoringVisibility(WindowInsetsCompat.Type.navigationBars()).bottom;
            int bar=Math.max(Ui.px(service,44),nav);
            if(exits.getLayoutParams().height!=bar) {
                exits.getLayoutParams().height=bar;
                exits.requestLayout();
            }
            return insets;
        });
    }

    // Look only at the bottom System UI strip. Do not inspect any app windows.
    @SuppressWarnings("deprecation")
    private boolean backAtRight() {
        Rect b=new Rect();
        var list=service.getWindows();
        try {
            for(AccessibilityWindowInfo w:list) {
                if(w.getType()!=AccessibilityWindowInfo.TYPE_SYSTEM)continue;
                if(Build.VERSION.SDK_INT>=30 && w.getDisplayId()!=Display.DEFAULT_DISPLAY)continue;
                w.getBoundsInScreen(b);
                if(b.top<size.y*3/4 || b.width()<size.x/2)continue;
                AccessibilityNodeInfo root=w.getRoot();
                if(root==null)continue;
                try {
                    if(!"com.android.systemui".contentEquals(root.getPackageName()==null?"":root.getPackageName()))continue;
                    var buttons=root.findAccessibilityNodeInfosByViewId("com.android.systemui:id/back");
                    try {
                        for(AccessibilityNodeInfo key:buttons) {
                            key.getBoundsInScreen(b);
                            if(key.isVisibleToUser() && !b.isEmpty())return b.centerX()>size.x/2;
                        }
                    } finally {
                        if(Build.VERSION.SDK_INT<33)for(AccessibilityNodeInfo key:buttons)key.recycle();
                    }
                } finally {
                    if(Build.VERSION.SDK_INT<33)root.recycle();
                }
            }
        } finally {
            if(Build.VERSION.SDK_INT<33)for(AccessibilityWindowInfo w:list)w.recycle();
        }
        // This is our own visible navigation row, not an inferred system tap.
        return false;
    }

    private View button(int drawable,String label,int action) {
        ImageView v=new ImageView(service);
        v.setImageResource(drawable);
        v.setScaleType(ImageView.ScaleType.CENTER);
        v.setContentDescription(label);
        Ui.touch(v,Ui.NAVY,0,ignored->{
            if(closed)return;
            stop("已取消微信拨号");
            if(!service.performGlobalAction(action))Ui.message(service,"系统未接受导航操作，已停止拨号");
        });
        return v;
    }

    void show(Runnable ready) {
        AccessibilityServiceInfo info=service.getServiceInfo();
        if(info==null || (info.getCapabilities() & AccessibilityServiceInfo.CAPABILITY_CAN_REQUEST_FILTER_KEY_EVENTS)==0)
            throw new IllegalStateException("请重新开启家人桌面无障碍服务");
        info.flags|=AccessibilityServiceInfo.FLAG_REQUEST_FILTER_KEY_EVENTS;
        service.setServiceInfo(info);
        keys=true;
        ContextCompat.registerReceiver(service,screen,new IntentFilter(Intent.ACTION_SCREEN_OFF),
                ContextCompat.RECEIVER_NOT_EXPORTED);
        registered=true;
        WindowManager.LayoutParams p=new WindowManager.LayoutParams(MATCH_PARENT,MATCH_PARENT,
                TYPE_ACCESSIBILITY_OVERLAY,FLAG_NOT_FOCUSABLE|FLAG_NOT_TOUCH_MODAL|FLAG_LAYOUT_IN_SCREEN
                |FLAG_SPLIT_TOUCH,PixelFormat.TRANSLUCENT);
        p.gravity=Gravity.TOP|Gravity.START;
        p.setTitle("FamilyHomeDialGuard");
        if(Build.VERSION.SDK_INT>=30) {
            p.setFitInsetsTypes(0);
            p.layoutInDisplayCutoutMode=LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS;
        } else if(Build.VERSION.SDK_INT>=28) {
            p.layoutInDisplayCutoutMode=LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES;
        }
        cover.addOnLayoutChangeListener((v,l,t,r,b,ol,ot,or,ob)->{
            if(closed)return;
            if(started && (r-l!=or-ol || b-t!=ob-ot)) {
                main.post(()->stop("屏幕方向已改变，已停止拨号"));
                return;
            }
            if(!started) v.postOnAnimation(()->{
                if(closed || started)return;
                if(!usable()) {stop("防误触区域不完整，已停止拨号");return;}
                started=true;
                ready.run();
            });
        });
        windows.addView(cover,p);
        added=true;
        main.postDelayed(()->stop("微信操作超时，已解除防误触"),
                CallFlow.OPEN_MS+2*CallFlow.STEP_MS+CallFlow.INVITE_MS);
    }

    private boolean usable() {
        if(!cover.isAttachedToWindow() || !cover.isShown() || exits.getHeight()<=0)return false;
        if(!visual)return true;
        return Build.VERSION.SDK_INT>=33 && coversDisplay(1080,2400) && exits.getTop()>=2250;
    }

    private boolean coversDisplay(int width,int height) {
        int[] pos=new int[2];
        cover.getLocationOnScreen(pos);
        return pos[0]==0 && pos[1]==0 && cover.getWidth()==width && cover.getHeight()==height;
    }

    static boolean navigationKey(int key) {
        return key==KeyEvent.KEYCODE_BACK || key==KeyEvent.KEYCODE_HOME;
    }

    boolean key(KeyEvent e) {
        if(closed)return false;
        int key=e.getKeyCode();
        if(navigationKey(key) || key==KeyEvent.KEYCODE_POWER || key==KeyEvent.KEYCODE_SLEEP) {
            if(e.getAction()==KeyEvent.ACTION_DOWN)stop("已取消微信拨号");
            return false;
        }
        return true;
    }

    private void stop(String why) {
        if(!closed)service.cancelGuard(this,why);
    }

    static Region touchRegion(int width,int height,int x,int y,boolean open) {
        Region r=new Region(0,0,width,height);
        if(open)r.op(x,y,x+1,y+1,Region.Op.DIFFERENCE);
        return r;
    }

    // Only a compact tile in the third column can use a gesture. A full-width
    // video, voice or cancel row must never be reachable through this path.
    static boolean menuTile(Rect tile,Point display,int exitTop) {
        return !tile.isEmpty() && tile.left>=0 && tile.right<=display.x &&
                tile.top>=display.y/2 && tile.bottom<=exitTop && exitTop<=display.y &&
                tile.width()<display.x/2 && tile.centerX()>display.x/2 &&
                tile.centerX()<display.x*3/4;
    }

    private boolean readyToTap(Rect tile) {
        return !closed && usable() && (visual || coversDisplay(size.x,size.y) && menuTile(tile,size,exits.getTop()));
    }

    // Called on the scan thread. Revalidate the chat and tile after the input
    // region settles, then dispatch once while the same guard is still active.
    void tapMenu(Rect tile,RootScreen.Commit verify,BooleanSupplier beforeDispatch) throws IOException {
        if(visual || closed || Build.VERSION.SDK_INT<33)throw new IOException("无法使用微信菜单手势");
        if(Looper.myLooper()==Looper.getMainLooper())throw new IllegalStateException("菜单点按不能阻塞主线程");
        AccessibilityServiceInfo info=service.getServiceInfo();
        if(info==null || (info.getCapabilities() & AccessibilityServiceInfo.CAPABILITY_CAN_PERFORM_GESTURES)==0)
            throw new IOException("请重新开启家人桌面无障碍服务以使用菜单手势");
        Rect target=new Rect(tile);
        if(!menuTile(target,size,size.y))throw new IOException("微信菜单位置无法确认，已停止拨号");
        int x=target.centerX(),y=target.centerY();
        Path point=new Path();
        point.moveTo(x,y);
        GestureDescription gesture=new GestureDescription.Builder().addStroke(
                new GestureDescription.StrokeDescription(point,0,ViewConfiguration.getTapTimeout())).build();
        withPixel(x,y,target,()->{
            verify.run();
            MenuResult result=new MenuResult();
            Runnable submit=()->{
                if(!readyToTap(target)){result.finish("防误触区域已变化，已停止拨号");return;}
                try {
                    if(!beforeDispatch.getAsBoolean()){result.finish("微信菜单窗口已变化，没有拨出");return;}
                    if(!service.dispatchGesture(gesture,result,main))result.finish("系统未接受微信菜单点按");
                } catch(RuntimeException e) {
                    Log.e("FamilyGuard","菜单点按异常 "+e.getClass().getSimpleName());
                    result.finish("无法执行微信菜单点按");
                }
            };
            if(closed || !main.post(submit))throw new IOException("操作已取消");
            try { result.await(); }
            finally { main.removeCallbacks(submit); }
        });
    }

    static final class MenuResult extends AccessibilityService.GestureResultCallback {
        private final CountDownLatch done=new CountDownLatch(1);
        private String error;
        @Override public void onCompleted(GestureDescription gesture) {finish(null);}
        @Override public void onCancelled(GestureDescription gesture) {finish("微信菜单点按已取消");}
        void finish(String failure) {
            if(done.getCount()==0)return;
            error=failure;
            done.countDown();
        }
        void await() throws IOException {
            try {
                if(!done.await(CallFlow.STABLE_MS*3,TimeUnit.MILLISECONDS))
                    throw new IOException("微信菜单点按未完成，已停止拨号");
            } catch(InterruptedException interrupted) {
                Thread.currentThread().interrupt();
                throw new IOException("微信菜单点按已中止",interrupted);
            }
            if(error!=null)throw new IOException(error);
        }
    }

    @Override public void send(int x,int y,RootScreen.Commit commit) throws IOException {
        if(!visual || Build.VERSION.SDK_INT<33 || closed)throw new IOException("防误触已结束");
        withPixel(x,y,null,commit);
    }

    @RequiresApi(33)
    private void withPixel(int x,int y,Rect tile,RootScreen.Commit commit) throws IOException {
        try {
            change(x,y,tile,true);
            if(closed)throw new IOException("操作已取消");
            commit.run();
        } finally {
            if(!closed)change(x,y,tile,false);
        }
    }

    @RequiresApi(33)
    private void change(int x,int y,Rect tile,boolean open) throws IOException {
        CountDownLatch applied=new CountDownLatch(1);
        boolean[] ok={false};
        main.post(()->{
            if(closed || (open && !readyToTap(tile))){applied.countDown();return;}
            try {
                AttachedSurfaceControl surface=cover.getRootSurfaceControl();
                if(surface==null){applied.countDown();return;}
                // Android 13 can retain the last non-null region when given null.
                // Explicitly cover the pixel again before proceeding to the next frame.
                surface.setTouchableRegion(touchRegion(cover.getWidth(),cover.getHeight(),x,y,open));
                cover.invalidate();
                cover.postOnAnimation(()->cover.postOnAnimation(()->{
                    ok[0]=open?readyToTap(tile):!closed && usable();
                    applied.countDown();
                }));
            } catch(RuntimeException ex) {
                Log.e("FamilyGuard","未能更新触摸区域 "+ex.getClass().getSimpleName());
                applied.countDown();
            }
        });
        try {
            if(!applied.await(CallFlow.STABLE_MS*3,TimeUnit.MILLISECONDS) || !ok[0] || closed)
                throw new IOException("未能确认防误触区域，已停止拨号");
        } catch(InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            throw new IOException("防误触操作已中止");
        }
    }

    @Override public void close() {
        if(closed)return;
        closed=true;
        main.removeCallbacksAndMessages(null);
        try {
            if(added)windows.removeViewImmediate(cover);
        } finally {
            if(registered)service.unregisterReceiver(screen);
            if(keys) {
                AccessibilityServiceInfo info=service.getServiceInfo();
                if(info!=null) {
                    info.flags&=~AccessibilityServiceInfo.FLAG_REQUEST_FILTER_KEY_EVENTS;
                    service.setServiceInfo(info);
                }
            }
        }
    }
}
