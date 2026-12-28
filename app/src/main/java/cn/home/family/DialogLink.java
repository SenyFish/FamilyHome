package cn.home.family;

/**
 * Android can expose only the focused modal dialog to an accessibility service.
 * Associate that dialog with the menu we just activated. No event text or nodes
 * are retained. One instance per user action. Events arrive on the main thread.
 */
final class DialogLink {
    private int chat=-1, firstWindow=-1, dialog=-1;
    private long actionTime;
    private boolean changed;

    synchronized void opening(int chatWindow,long uptime) {
        chat=chatWindow;
        actionTime=uptime;
    }
    synchronized void event(long time,int id,boolean windowChange,String type) {
        if (chat<0 || time<actionTime || id<0) return;
        if (id==chat) {
            // A new activity, or the old chat resuming after the popup, breaks the link.
            if (windowChange || firstWindow>=0) changed=true;
            return;
        }
        if (firstWindow<0) firstWindow=id;
        if (firstWindow!=id) changed=true;
        if (windowChange) {
            if ("android.app.Dialog".equals(type) || "android.app.AlertDialog".equals(type)) {
                dialog=id;
            } else {
                changed=true;
            }
        }
    }
    synchronized boolean changed() { return changed; }
    synchronized boolean confirms(int chatWindow,int top) {
        return !changed && chatWindow>=0 && top>=0 && chat==chatWindow && dialog==top && firstWindow==top;
    }
}
