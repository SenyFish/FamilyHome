package cn.home.family;

import android.content.Context;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.graphics.Rect;
import android.os.Build;
import android.view.Display;
import android.view.accessibility.AccessibilityNodeInfo;
import android.view.accessibility.AccessibilityWindowInfo;

import java.util.List;

/** Controls verified on standard WeChat 8.0.81 (3240). Resource IDs are build-specific. */
final class WeChat81 {
    private static final String ID = CallFlow.WECHAT + ":id/";

    private WeChat81() {}

    static boolean supported(Context context) {
        if (Build.VERSION.SDK_INT < 33) return false;
        try {
            PackageInfo pkg = context.getPackageManager().getPackageInfo(CallFlow.WECHAT,
                    PackageManager.PackageInfoFlags.of(0));
            return "8.0.81".equals(pkg.versionName) && pkg.getLongVersionCode() == 3240;
        } catch (PackageManager.NameNotFoundException e) {
            throw new IllegalStateException("未安装微信标准版", e);
        }
    }

    static boolean onlyChat(List<AccessibilityWindowInfo> windows, int chat) {
        if (Build.VERSION.SDK_INT < 33 || chat < 0) return false;
        boolean found = false;
        for (AccessibilityWindowInfo window : windows) {
            if (window.getType() != AccessibilityWindowInfo.TYPE_APPLICATION) continue;
            if (found || window.getId() != chat || !window.isActive() || !window.isFocused()
                    || window.getDisplayId() != Display.DEFAULT_DISPLAY) return false;
            found = true;
        }
        return found;
    }

    private static Rect rect(AccessibilityNodeInfo node) {
        Rect r = new Rect();
        node.getBoundsInScreen(r);
        return r;
    }

    private static boolean valid(AccessibilityNodeInfo node, int window) {
        return node != null && node.getWindowId() == window && node.isEnabled()
                && !node.isPassword() && !node.isEditable()
                && CallFlow.WECHAT.equals(String.valueOf(node.getPackageName()))
                && !rect(node).isEmpty();
    }

    private static boolean clickable(AccessibilityNodeInfo node, int window) {
        return valid(node, window) && node.isVisibleToUser() && node.isClickable()
                && node.getActionList().contains(AccessibilityNodeInfo.AccessibilityAction.ACTION_CLICK);
    }

    private static boolean id(AccessibilityNodeInfo node, String id) {
        return node != null && (ID + id).equals(node.getViewIdResourceName());
    }

    static boolean isBar(AccessibilityNodeInfo node) { return id(node, "cob"); }

    private static AccessibilityNodeInfo directChild(AccessibilityNodeInfo parent, String id) {
        List<AccessibilityNodeInfo> nodes = parent.findAccessibilityNodeInfosByViewId(ID + id);
        if (nodes.size() != 1) return null;
        AccessibilityNodeInfo child = nodes.get(0);
        return valid(child, parent.getWindowId()) && id(child, id)
                && parent.equals(child.getParent()) ? child : null;
    }

    // The visible title container has no text in getChild(). A scoped lookup exposes
    // its caption, which Android marks non-visible. Verify the visible parent, actual
    // (unclipped) bounds and identity by two independent lookups on that parent only.
    static CallFlow.ContactBar readBar(AccessibilityNodeInfo bar, Rect viewport) {
        int window = bar.getWindowId();
        if (!isBar(bar) || !bar.refresh() || !valid(bar, window) || !bar.isVisibleToUser()
                || !viewport.contains(rect(bar))) return null;
        AccessibilityNodeInfo back = directChild(bar, "actionbar_up_indicator");
        AccessibilityNodeInfo info = directChild(bar, "fq");
        AccessibilityNodeInfo holder = directChild(bar, "obq");
        if (!clickable(back, window) || !clickable(info, window) || back.equals(info)
                || !"聊天信息".equals(String.valueOf(info.getContentDescription()))
                || holder == null || !holder.isVisibleToUser() || !holder.refresh()) return null;
        Rect area = rect(holder);
        if (!rect(bar).contains(area) || !viewport.contains(area)
                || rect(back).right > area.left || area.right > rect(info).left) return null;
        AccessibilityNodeInfo caption = directChild(holder, "obn");
        if (caption == null || !"android.widget.TextView".equals(String.valueOf(caption.getClassName()))
                || caption.getText() == null || !area.contains(rect(caption))) return null;
        String title = caption.getText().toString();
        if (!CallFlow.validTitle(title)) return null;
        List<AccessibilityNodeInfo> named = holder.findAccessibilityNodeInfosByText(title);
        if (named.size() != 1 || !caption.equals(named.get(0)) || !valid(named.get(0), window)
                || !title.equals(String.valueOf(named.get(0).getText()))
                || !holder.equals(named.get(0).getParent()) || !rect(caption).equals(rect(named.get(0)))
                || !holder.refresh() || !holder.isVisibleToUser() || !area.equals(rect(holder))
                || !bar.equals(holder.getParent())) return null;
        CallFlow.Box left = CallDriver.bounds(back, viewport);
        CallFlow.Box middle = CallDriver.bounds(holder, viewport);
        CallFlow.Box right = CallDriver.bounds(info, viewport);
        if (left == null || middle == null || right == null) return null;
        return new CallFlow.ContactBar(title, left, middle, right);
    }

    // The GridView advertises ACTION_CLICK but rejects it. Never try a second
    // action after a failed click. Only the third grid tile can receive a gesture.
    static Rect menuTile(AccessibilityNodeInfo button, int window) {
        if (!clickable(button, window)) return null;
        AccessibilityNodeInfo grid = button.getParent();
        if (!valid(grid, window) || !grid.isVisibleToUser() || !id(grid, "a1u")
                || !"android.widget.GridView".equals(String.valueOf(grid.getClassName()))
                || grid.getChildCount() < 3) return null;
        String[] labels = {"相册", "拍摄", "视频通话"};
        Rect last = null;
        for (int i = 0; i < labels.length; i++) {
            AccessibilityNodeInfo tile = grid.getChild(i);
            if (!clickable(tile, window) || !grid.equals(tile.getParent())
                    || !rect(grid).contains(rect(tile)) || (i == 2 && !button.equals(tile))) return null;
            Rect r = rect(tile);
            if (last != null && (last.right > r.left || last.top != r.top || last.bottom != r.bottom)) return null;
            AccessibilityNodeInfo label = directChild(tile, "a12");
            if (label == null || !label.isVisibleToUser() || !r.contains(rect(label))
                    || !labels[i].equals(String.valueOf(label.getText()))) return null;
            last = r;
        }
        return last;
    }
}
