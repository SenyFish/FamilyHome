package cn.home.family;

import android.app.Notification;

import java.util.regex.Pattern;

/** Accept only the initial, active WeChat invitation. No buttons or notification actions. */
final class CallInvitation {
    private static final String CHANNEL = "voip_norify_channel_silent";
    static final String WECHAT = "com.tencent.mm";
    static final String PAGE = WECHAT + ".plugin.voip.ui.VideoActivity";
    static final int INCOMING = 41;
    static final int CALL_SERVICE = 40;
    private final Pattern posted;
    private final String cancelled, page, shortPage;
    private boolean active;

    CallInvitation(int user) {
        // Only EventLog records written by system_server reach this parser.
        String pkg = Pattern.quote(WECHAT);
        posted = Pattern.compile("^\\[\\d+,\\d+," + pkg + ",41,NULL," + user + ",Notification\\(");
        cancelled = "[" + user + "|" + WECHAT + "|41|null|";
        page = "[" + user + "," + WECHAT + "/" + PAGE + ",";
        shortPage = "[" + user + "," + WECHAT + "/" + PAGE.substring(WECHAT.length()) + ",";
    }

    /** Logcat uses ECMAScript regular expressions, not java.util.regex. */
    static String filter(int user) {
        String pkg = WECHAT.replace(".", "[.]");
        return "^\\[([0-9]+,[0-9]+," + pkg + ",41,NULL," + user + ",|" +
                user + "[|]" + pkg + "[|]41[|]null[|])";
    }

    /** A native launch or a tap consumes this invitation even if the user quickly goes back. */
    boolean resolved(String record) {
        return record.startsWith(cancelled) || record.startsWith(page) || record.startsWith(shortPage);
    }

    boolean newPost(String record) {
        if (record.startsWith(cancelled)) active = false;
        if (active || !posted.matcher(record).find()) return false;
        active = true;
        return true;
    }

    static boolean channel(String id) {
        if (id == null || !id.startsWith(CHANNEL)) return false;
        for (int i = CHANNEL.length(); i < id.length(); i++) {
            char digit = id.charAt(i);
            if (digit < '0' || digit > '9') return false;
        }
        return true;
    }

    // On WeChat 8.0.81 the ringing invitation can coexist with its foreground
    // service (#40). This companion is never itself a signal to launch a page.
    static boolean ringingService(String channel, int flags) {
        int service = Notification.FLAG_FOREGROUND_SERVICE | Notification.FLAG_ONGOING_EVENT;
        return "reminder_channel_id".equals(channel) && (flags & service) == service;
    }

    static boolean familyForeground(String self, String current) {
        if (self.equals(current)) return true;
        for (Apps app : Apps.values()) if (app.pkg.equals(current)) return true;
        return false;
    }

    static boolean eligible(boolean interactive, boolean locked, boolean outgoing,
                            boolean inCall, boolean alreadyShowing) {
        return interactive && !locked && !outgoing && !inCall && !alreadyShowing;
    }
}
