package cn.home.family;

/**
 * Android can expose only the focused modal dialog to an accessibility service.
 * Associate that dialog with the menu we just activated. No event text or nodes
 * are retained. One instance per user action. Events arrive on the main thread.
 */
final class DialogLink {
    private int chat=-1, firstWindow=-1, dialog=-1;
    private long actionTime, revision;
    private boolean changed, wechat81Grid, customDialog;

    synchronized void opening(int chatWindow,long uptime) {
        opening(chatWindow,uptime,false);
    }
    synchronized long revision() { return revision; }

    // Run on the dispatch thread immediately before sending the one grid tap.
    // An event during validation or while the tap was queued invalidates it.
    synchronized boolean openGrid(int chatWindow,long uptime,long verifiedRevision) {
        if (changed || chat>=0 || chatWindow<0 || verifiedRevision!=revision) return false;
        opening(chatWindow,uptime,true);
        return true;
    }
    private void opening(int chatWindow,long uptime,boolean wechat81Grid) {
        chat=chatWindow;
        firstWindow=dialog=-1;
        actionTime=uptime;
        this.wechat81Grid=wechat81Grid;
    }
    synchronized void event(long time,int id,boolean windowChange,String type) {
        revision++;
        if (chat<0 || time<actionTime || id<0) return;
        if (id==chat) {
            // A new activity, or the old chat resuming after the popup, breaks the link.
            if (windowChange || firstWindow>=0) changed=true;
            return;
        }
        if (firstWindow<0) firstWindow=id;
        if (firstWindow!=id) changed=true;
        if (windowChange) {
            // This obfuscated class was observed only after the verified 8.0.81 (3240) grid.
            boolean custom=wechat81Grid && "tz5.b4".equals(type);
            boolean standard="android.app.Dialog".equals(type) || "android.app.AlertDialog".equals(type);
            if ((!standard && !custom) || (dialog>=0 && custom!=customDialog)) {
                changed=true;
                return;
            }
            dialog=id;
            customDialog=custom;
        }
    }
    synchronized boolean changed() { return changed; }
    synchronized boolean confirms(int chatWindow,int top) {
        return !changed && chatWindow>=0 && top>=0 && chat==chatWindow && dialog==top && firstWindow==top;
    }
}
