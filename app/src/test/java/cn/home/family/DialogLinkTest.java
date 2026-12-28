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
}
