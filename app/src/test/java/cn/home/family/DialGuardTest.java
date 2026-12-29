package cn.home.family;

import android.graphics.Point;
import android.graphics.Rect;
import android.graphics.Region;
import android.view.KeyEvent;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.GraphicsMode;
import java.io.IOException;
import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class)
@Config(sdk=33,qualifiers="zh-rCN-w360dp-h800dp-xxhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
public final class DialGuardTest {
    @Test public void onlyVerifiedPixelIsOutsideCover() {
        for(int[] point:new int[][]{{1015,2171},{661,1642},{571,1796}}) {
            int x=point[0],y=point[1];
            Region blocked=DialGuard.touchRegion(1080,2400,x,y,true);
            Region all=new Region(0,0,1080,2400);
            assertTrue(all.op(blocked,Region.Op.DIFFERENCE));
            assertTrue(all.isRect());
            assertEquals(new Rect(x,y,x+1,y+1),all.getBounds());
            assertTrue(blocked.contains(540,1975));
            assertTrue(blocked.contains(540,4));
            assertTrue(blocked.contains(953,2320));
        }
    }
    @Test public void menuUsesActualDisplayAndClosesItsOnlyPixel() {
        Point display=new Point(720,1600);
        Rect tile=new Rect(359,1022,522,1213);
        assertTrue(DialGuard.menuTile(tile,display,1512));
        int x=tile.centerX(),y=tile.centerY();
        Region open=DialGuard.touchRegion(display.x,display.y,x,y,true);
        assertFalse(open.contains(x,y));
        Region closed=DialGuard.touchRegion(display.x,display.y,x,y,false);
        assertTrue(closed.isRect());
        assertEquals(new Rect(0,0,display.x,display.y),closed.getBounds());
        assertTrue(closed.op(open,Region.Op.DIFFERENCE));
        assertEquals(new Rect(x,y,x+1,y+1),closed.getBounds());
    }
    @Test public void menuCannotTargetCallRowsOtherColumnsOrNavigation() {
        Point screen=new Point(1080,2400);
        Rect videoTile=new Rect(539,1534,783,1820);
        assertTrue(DialGuard.menuTile(videoTile,screen,2268));
        assertFalse(DialGuard.menuTile(videoTile,screen,1819));
        for(Rect invalid:new Rect[]{
                new Rect(),new Rect(0,1705,1080,1885),new Rect(0,1885,1080,2065),
                new Rect(0,2065,1080,2268),new Rect(295,1534,539,1820),
                new Rect(783,1534,1027,1820),new Rect(539,115,783,267),
                new Rect(539,2100,783,2300),new Rect(539,2100,783,2401)})
            assertFalse(invalid.toString(),DialGuard.menuTile(invalid,screen,2268));
    }
    @Test public void gestureMustReportCompletion() throws IOException {
        DialGuard.MenuResult completed=new DialGuard.MenuResult();
        completed.onCompleted(null);
        completed.await();
        DialGuard.MenuResult cancelled=new DialGuard.MenuResult();
        cancelled.onCancelled(null);
        cancelled.onCompleted(null);
        assertTrue(assertThrows(IOException.class,cancelled::await).getMessage().contains("取消"));
        DialGuard.MenuResult refused=new DialGuard.MenuResult();
        refused.finish("拒绝");
        assertEquals("拒绝",assertThrows(IOException.class,refused::await).getMessage());
        DialGuard.MenuResult missing=new DialGuard.MenuResult();
        assertTrue(assertThrows(IOException.class,missing::await).getMessage().contains("未完成"));
    }
    @Test public void navigationExitsAreNotMistakenForTaskOrVolumeKeys() {
        assertTrue(DialGuard.navigationKey(KeyEvent.KEYCODE_HOME));
        assertTrue(DialGuard.navigationKey(KeyEvent.KEYCODE_BACK));
        for(int key:new int[]{KeyEvent.KEYCODE_APP_SWITCH,KeyEvent.KEYCODE_RECENT_APPS,
                KeyEvent.KEYCODE_VOLUME_UP,KeyEvent.KEYCODE_VOLUME_DOWN,KeyEvent.KEYCODE_MENU,
                KeyEvent.KEYCODE_ENTER,KeyEvent.KEYCODE_SPACE})assertFalse(DialGuard.navigationKey(key));
    }
}
