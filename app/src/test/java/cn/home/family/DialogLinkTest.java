package cn.home.family;

import org.junit.Test;
import static org.junit.Assert.*;

public class DialogLinkTest {
    @Test public void needsADirectDialogEventAfterTheMenu() {
        DialogLink link=new DialogLink();
        link.event(90,2,true,"android.app.Dialog");
        link.opening(1,100);
        link.event(99,2,true,"android.app.Dialog");
        assertFalse(link.confirms(1,2));
        link.event(101,2,false,"android.widget.FrameLayout");
        assertFalse(link.confirms(1,2));
        link.event(108,2,true,"android.app.Dialog");
        assertTrue(link.confirms(1,2));
        assertFalse(link.confirms(7,2));
        assertFalse(link.confirms(1,7));
        link.event(109,3,false,"android.widget.FrameLayout");
        assertFalse(link.confirms(1,2));
        assertTrue(link.changed());
    }
    @Test public void activityOrChangedRecipientInvalidatesTheDialog() {
        for(int i=0;i<3;i++) {
            DialogLink link=new DialogLink();
            link.opening(1,100);
            link.event(102,1,false,"android.widget.FrameLayout");
            link.event(104,2,true,"android.app.AlertDialog");
            assertTrue(link.confirms(1,2));
            if(i==0)link.event(108,1,true,"ChatActivity");
            if(i==1)link.event(108,1,false,"android.widget.TextView");
            if(i==2)link.event(108,2,true,"OtherActivity");
            link.event(112,2,true,"android.app.AlertDialog");
            assertFalse(link.confirms(1,2));
        }
    }
    @Test public void noOtherWindowCanIntervene() {
        DialogLink link=new DialogLink();
        link.opening(1,100);
        link.event(103,4,false,"android.widget.FrameLayout");
        link.event(114,2,true,"android.app.Dialog");
        assertFalse(link.confirms(1,2));
    }

    @Test public void customSheetNeedsVerifiedGridAndFreshWindowState() {
        DialogLink ordinary=new DialogLink();
        ordinary.opening(1,100);
        ordinary.event(101,2,true,"tz5.b4");
        assertTrue(ordinary.changed());
        assertFalse(ordinary.confirms(1,2));

        DialogLink grid=new DialogLink();
        assertTrue(grid.openGrid(1,100,grid.revision()));
        grid.event(99,4,true,"tz5.b4");
        grid.event(101,2,false,"tz5.b4");
        assertFalse(grid.confirms(1,2));
        grid.event(104,2,true,"tz5.b4");
        assertTrue(grid.confirms(1,2));
        assertFalse(grid.confirms(1,3));
        assertFalse(grid.confirms(3,2));
        grid.event(105,1,false,"android.widget.TextView");
        assertFalse(grid.confirms(1,2));
    }

    @Test public void customSheetRejectsLookalikesAndInterveningWindows() {
        for(String type:new String[]{"tz5.b40","tz5.b5","other.b4","ChatActivity"}) {
            DialogLink grid=new DialogLink();
            assertTrue(grid.openGrid(1,100,grid.revision()));
            grid.event(101,2,true,type);
            grid.event(102,2,true,"tz5.b4");
            assertTrue(grid.changed());
            assertFalse(grid.confirms(1,2));
        }
        DialogLink grid=new DialogLink();
        assertTrue(grid.openGrid(1,100,grid.revision()));
        grid.event(101,3,false,"android.widget.FrameLayout");
        grid.event(102,2,true,"tz5.b4");
        assertFalse(grid.confirms(1,2));
    }

    @Test public void ordinaryOpeningCannotInheritCustomWindowEvidence() {
        DialogLink link=new DialogLink();
        assertTrue(link.openGrid(1,100,link.revision()));
        link.event(101,2,true,"tz5.b4");
        assertTrue(link.confirms(1,2));
        link.opening(1,200);
        assertFalse(link.confirms(1,2));
        link.event(201,2,true,"tz5.b4");
        assertFalse(link.confirms(1,2));
    }

    @Test public void customAndStandardSheetCannotReplaceEachOtherOnTheSameWindow() {
        for(boolean customFirst:new boolean[]{true,false}) {
            DialogLink grid=new DialogLink();
            assertTrue(grid.openGrid(1,100,grid.revision()));
            grid.event(101,2,true,customFirst?"tz5.b4":"android.app.Dialog");
            assertTrue(grid.confirms(1,2));
            grid.event(102,2,true,customFirst?"android.app.Dialog":"tz5.b4");
            assertTrue(grid.changed());
            assertFalse(grid.confirms(1,2));
        }
    }

    @Test public void queuedGestureRejectsAnInterveningWindowOrChatUpdate() {
        for(int id:new int[]{1,2}) for(boolean state:new boolean[]{true,false}) {
            DialogLink grid=new DialogLink();
            long verified=grid.revision();
            grid.event(101,id,state,"tz5.b4");
            assertFalse(grid.openGrid(1,102,verified));
            grid.event(103,2,true,"tz5.b4");
            assertFalse(grid.confirms(1,2));
        }
    }

    @Test public void onlyOneGridActionCanStartAndOnlyItsOwnSheetCanBeLinked() {
        DialogLink grid=new DialogLink();
        grid.event(80,1,true,"ChatActivity");
        long verified=grid.revision();
        assertTrue(grid.openGrid(1,100,verified));
        assertFalse(grid.openGrid(1,101,verified));
        grid.event(99,2,true,"tz5.b4");
        assertFalse(grid.confirms(1,2));
        grid.event(111,2,true,"tz5.b4");
        assertTrue(grid.confirms(1,2));
    }
}
