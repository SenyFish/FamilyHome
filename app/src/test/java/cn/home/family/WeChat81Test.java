package cn.home.family;

import android.graphics.Rect;
import android.view.accessibility.AccessibilityNodeInfo;
import android.view.accessibility.AccessibilityWindowInfo;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.Implementation;
import org.robolectric.annotation.Implements;
import org.robolectric.annotation.RealObject;
import org.robolectric.shadows.ShadowAccessibilityNodeInfo;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Predicate;

import static org.junit.Assert.*;
import static org.robolectric.Shadows.shadowOf;

/** Synthetic 8.0.81 controls. No contact, message or screenshot data. */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 33, application = android.app.Application.class, shadows = WeChat81Test.Queries.class)
public final class WeChat81Test {
    private static final Rect VIEWPORT = new Rect(0, 0, 1080, 2400);
    private static final Rect VIDEO = new Rect(539, 1534, 783, 1820);

    @Test public void dispatchNeedsAnExclusiveFocusedChatOnTheDefaultDisplay() {
        AccessibilityWindowInfo chat = new AccessibilityWindowInfo();
        shadowOf(chat).setId(4);
        shadowOf(chat).setType(AccessibilityWindowInfo.TYPE_APPLICATION);
        shadowOf(chat).setFocused(true);
        shadowOf(chat).setActive(true);
        shadowOf(chat).setDisplayId(0);
        AccessibilityWindowInfo guard = new AccessibilityWindowInfo();
        shadowOf(guard).setType(AccessibilityWindowInfo.TYPE_ACCESSIBILITY_OVERLAY);
        assertTrue(WeChat81.onlyChat(List.of(guard, chat), 4));
        assertFalse(WeChat81.onlyChat(List.of(guard), 4));
        assertFalse(WeChat81.onlyChat(List.of(chat), 5));
        AccessibilityWindowInfo sheet = new AccessibilityWindowInfo();
        shadowOf(sheet).setType(AccessibilityWindowInfo.TYPE_APPLICATION);
        shadowOf(sheet).setId(5);
        assertFalse(WeChat81.onlyChat(List.of(sheet, chat), 4));
        assertFalse(WeChat81.onlyChat(List.of(chat, sheet), 4));
        shadowOf(chat).setFocused(false);
        assertFalse(WeChat81.onlyChat(List.of(chat), 4));
        shadowOf(chat).setFocused(true);
        shadowOf(chat).setActive(false);
        assertFalse(WeChat81.onlyChat(List.of(chat), 4));
        shadowOf(chat).setActive(true);
        shadowOf(chat).setDisplayId(2);
        assertFalse(WeChat81.onlyChat(List.of(chat), 4));
    }

    // Robolectric implements the node hierarchy but has no accessibility server for scoped searches.
    @Implements(AccessibilityNodeInfo.class)
    public static class Queries extends ShadowAccessibilityNodeInfo {
        @RealObject private AccessibilityNodeInfo node;

        private List<AccessibilityNodeInfo> find(Predicate<AccessibilityNodeInfo> matches) {
            List<AccessibilityNodeInfo> nodes = new ArrayList<>(), found = new ArrayList<>();
            nodes.add(node);
            for (int i = 0; i < nodes.size(); i++) {
                AccessibilityNodeInfo n = nodes.get(i);
                if (matches.test(n)) found.add(n);
                for (int j = 0; j < n.getChildCount(); j++) nodes.add(n.getChild(j));
            }
            return found;
        }

        @Implementation protected List<AccessibilityNodeInfo> findAccessibilityNodeInfosByViewId(String id) {
            return find(n -> id.equals(n.getViewIdResourceName()));
        }

        @Implementation protected List<AccessibilityNodeInfo> findAccessibilityNodeInfosByText(String text) {
            return find(n -> n.getText() != null && n.getText().toString().contains(text));
        }
    }

    @SuppressWarnings("deprecation") // Robolectric assigns a distinct source ID in obtain().
    private static AccessibilityNodeInfo node(AccessibilityNodeInfo parent, String id,
                                               Rect bounds, boolean button) {
        AccessibilityNodeInfo n = AccessibilityNodeInfo.obtain();
        n.setPackageName(CallFlow.WECHAT);
        n.setViewIdResourceName(CallFlow.WECHAT + ":id/" + id);
        n.setBoundsInScreen(bounds);
        n.setClassName("android.widget.LinearLayout");
        n.setVisibleToUser(true);
        n.setEnabled(true);
        n.setClickable(button);
        if (button) n.addAction(AccessibilityNodeInfo.AccessibilityAction.ACTION_CLICK);
        shadowOf(n).setRefreshReturnValue(true);
        if (parent != null) shadowOf(parent).addChild(n);
        return n;
    }

    private static final class Bar {
        final AccessibilityNodeInfo bar = node(null, "cob", new Rect(0,115,1080,267), false);
        final AccessibilityNodeInfo back = node(bar, "actionbar_up_indicator", new Rect(-19,115,121,267), true);
        final AccessibilityNodeInfo info = node(bar, "fq", new Rect(902,115,1080,267), true);
        final AccessibilityNodeInfo holder = node(bar, "obq", new Rect(339,155,740,227), false);
        final AccessibilityNodeInfo caption;

        Bar(boolean nested) {
            info.setContentDescription("聊天信息");
            AccessibilityNodeInfo parent = nested ? node(holder, "other", new Rect(340,155,680,227), false) : holder;
            caption = node(parent, "obn", new Rect(342,155,663,227), false);
            caption.setClassName("android.widget.TextView");
            caption.setText("家人甲");
            caption.setVisibleToUser(false);
            shadowOf(caption).setRefreshReturnValue(false);
        }
        CallFlow.ContactBar read() { return WeChat81.readBar(bar, VIEWPORT); }
    }

    @Test public void hiddenTextBelongsToTheVisibleCaptionAndCannotBeClicked() {
        Bar b = new Bar(false);
        CallFlow.ContactBar result = b.read();
        assertNotNull(result);
        assertEquals("家人甲", result.title());
        assertEquals(CallDriver.bounds(b.holder, VIEWPORT), result.caption());
        assertEquals(0, result.back().left());
        assertTrue(shadowOf(b.caption).getPerformedActions().isEmpty());
        b.holder.setVisibleToUser(false);
        assertNull(b.read());
    }

    @Test public void onlyTheUniqueDirectCaptionCanIdentifyAContact() {
        assertNull(new Bar(true).read());
        Bar repeatedId = new Bar(false);
        node(repeatedId.holder, "obn", new Rect(640,155,735,227), false).setText("家人乙");
        assertNull(repeatedId.read());
        Bar repeatedText = new Bar(false);
        node(repeatedText.holder, "other", new Rect(640,155,735,227), false).setText("家人甲");
        assertNull(repeatedText.read());
    }

    @Test public void rejectedCaptionsCannotBeRescuedByClippingOrAnotherPackage() {
        Bar clipped = new Bar(false);
        clipped.caption.setBoundsInScreen(new Rect(330,155,663,227));
        assertNull(clipped.read());
        Bar foreign = new Bar(false);
        foreign.caption.setPackageName("other");
        assertNull(foreign.read());
        Bar stale = new Bar(false);
        shadowOf(stale.holder).setRefreshReturnValue(false);
        assertNull(stale.read());
    }

    private static final class Grid {
        final AccessibilityNodeInfo grid = node(null, "a1u", new Rect(0,1488,1080,2199), false);
        final AccessibilityNodeInfo album = tile(51, "相册");
        final AccessibilityNodeInfo camera = tile(295, "拍摄");
        final AccessibilityNodeInfo video = tile(539, "视频通话");

        Grid() { grid.setClassName("android.widget.GridView"); }
        AccessibilityNodeInfo tile(int x, String label) {
            AccessibilityNodeInfo t = node(grid, "tile", new Rect(x,1534,x+244,1820), true);
            AccessibilityNodeInfo text = node(t, "a12", new Rect(x+16,1736,x+228,1808), false);
            text.setClassName("android.widget.TextView");
            text.setText(label);
            return t;
        }
        Rect read() { return WeChat81.menuTile(video, grid.getWindowId()); }
    }

    @Test public void onlyTheThirdTileInTheSameWindowQualifies() {
        Grid g = new Grid();
        assertEquals(VIDEO, g.read());
        assertNull(WeChat81.menuTile(g.camera, g.grid.getWindowId()));
        assertNull(WeChat81.menuTile(g.video, g.grid.getWindowId()+1));
        g.album.setEnabled(false);
        assertNull(g.read());
    }

    @Test public void displacedOverlappingAndOutOfGridTilesAreRejected() {
        Grid shifted = new Grid();
        shifted.video.setBoundsInScreen(new Rect(539,1535,783,1820));
        assertNull(shifted.read());
        Grid overlap = new Grid();
        overlap.camera.setBoundsInScreen(new Rect(295,1534,550,1820));
        assertNull(overlap.read());
        Grid clipped = new Grid();
        clipped.grid.setBoundsInScreen(new Rect(0,1488,782,2199));
        assertNull(clipped.read());
    }
}
