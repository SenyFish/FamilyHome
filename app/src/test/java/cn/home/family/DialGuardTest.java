package cn.home.family;

import android.graphics.Rect;
import android.graphics.Region;
import android.view.KeyEvent;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.GraphicsMode;
import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class)
@Config(sdk=33,qualifiers="zh-rCN-w360dp-h800dp-xxhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
public final class DialGuardTest {
    @Test public void onlyVerifiedPixelIsOutsideCover() {
        for(int[] point:new int[][]{{1015,2171},{661,1642},{571,1796}}) {
            int x=point[0],y=point[1];
            Region blocked=DialGuard.touchRegion(x,y);
            Region all=new Region(0,0,1080,2400);
            assertTrue(all.op(blocked,Region.Op.DIFFERENCE));
            assertTrue(all.isRect());
            assertEquals(new Rect(x,y,x+1,y+1),all.getBounds());
            assertTrue(blocked.contains(540,1975));
            assertTrue(blocked.contains(540,4));
            assertTrue(blocked.contains(953,2320));
        }
    }
    @Test public void navigationExitsAreNotMistakenForTaskOrVolumeKeys() {
        assertTrue(DialGuard.navigationKey(KeyEvent.KEYCODE_HOME));
        assertTrue(DialGuard.navigationKey(KeyEvent.KEYCODE_BACK));
        for(int key:new int[]{KeyEvent.KEYCODE_APP_SWITCH,KeyEvent.KEYCODE_RECENT_APPS,
                KeyEvent.KEYCODE_VOLUME_UP,KeyEvent.KEYCODE_VOLUME_DOWN,KeyEvent.KEYCODE_MENU,
                KeyEvent.KEYCODE_ENTER,KeyEvent.KEYCODE_SPACE})assertFalse(DialGuard.navigationKey(key));
    }
}
