package cn.home.family;

import android.accessibilityservice.AccessibilityServiceInfo;
import android.content.res.XmlResourceParser;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;
import org.robolectric.RuntimeEnvironment;
import org.xmlpull.v1.XmlPullParser;

import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class)
@Config(sdk={30,33})
public final class AssistConfigTest {
    @Test public void activeResourceCanRequestKeysButDoesNotListenAtRest() throws Exception {
        String ns="http://schemas.android.com/apk/res/android";
        try(XmlResourceParser xml=RuntimeEnvironment.getApplication().getResources().getXml(R.xml.assist)) {
            int event;
            do { event=xml.next(); }
            while(event!=XmlPullParser.START_TAG && event!=XmlPullParser.END_DOCUMENT);
            assertEquals(XmlPullParser.START_TAG,event);
            assertEquals("accessibility-service",xml.getName());
            assertTrue(xml.getAttributeBooleanValue(ns,"canRequestFilterKeyEvents",false));
            assertTrue(xml.getAttributeBooleanValue(ns,"canRetrieveWindowContent",false));
            assertEquals(android.os.Build.VERSION.SDK_INT >= 33,
                    xml.getAttributeBooleanValue(ns,"canPerformGestures",false));
            assertFalse(xml.getAttributeBooleanValue(ns,"canTakeScreenshot",false));
            assertEquals(CallFlow.WECHAT,xml.getAttributeValue(ns,"packageNames"));
            int flags=xml.getAttributeIntValue(ns,"accessibilityFlags",0);
            assertEquals(0,flags & AccessibilityServiceInfo.FLAG_REQUEST_FILTER_KEY_EVENTS);
            assertNotEquals(0,flags & AccessibilityServiceInfo.FLAG_ENABLE_ACCESSIBILITY_VOLUME);
            assertNotEquals(0,flags & AccessibilityServiceInfo.FLAG_RETRIEVE_INTERACTIVE_WINDOWS);
        }
    }
}
