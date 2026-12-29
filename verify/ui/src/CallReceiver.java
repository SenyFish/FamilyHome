package cn.home.preview.chat;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.os.Build;
import android.service.notification.StatusBarNotification;
import android.util.Log;

import cn.home.preview.chat.plugin.voip.ui.VideoActivity;

/** Shell-only, explicit, offline test commands. No receiver path directly launches a page. */
public final class CallReceiver extends BroadcastReceiver {
    private static final String INCOMING = "voip_norify_channel_silent123456";
    static final String REMINDER = "reminder_channel_id";
    private static final String[] COUNTS = {"voice", "video", "accepted", "rejected", "jump"};

    static SharedPreferences history(Context c) {
        return c.getSharedPreferences("incoming", Context.MODE_PRIVATE);
    }

    static void count(Context c, String key) {
        SharedPreferences h = history(c);
        h.edit().putInt(key, h.getInt(key, 0) + 1).apply();
    }

    static void cancel(Context c) {
        c.stopService(new Intent(c, CompanionService.class));
        c.getSystemService(NotificationManager.class).cancelAll();
        history(c).edit().remove("invitation").apply();
    }

    @Override public void onReceive(Context c, Intent command) {
        String op = command.getStringExtra("op");
        try {
            if (op == null) throw new IllegalArgumentException("Missing --es op");
            NotificationManager manager = c.getSystemService(NotificationManager.class);
            switch (op) {
                case "stats" -> { }
                case "cancel" -> cancel(c);
                case "reset" -> {
                    cancel(c);
                    SharedPreferences.Editor editor = history(c).edit();
                    for (String key : COUNTS) editor.remove(key);
                    editor.apply();
                }
                case "voice", "video", "ongoing", "wrong", "nofull", "tagged", "message",
                        "repeat", "withdraw" -> {
                    prepare(manager);
                    post(c, manager, op);
                }
                default -> throw new IllegalArgumentException("Unknown scenario");
            }
            setResult(0, op + " " + stats(c, manager), null);
        } catch (RuntimeException error) {
            Log.e("OfflineCall", "Scenario failed", error);
            setResult(1, error.toString(), null);
        }
    }

    static void prepare(NotificationManager manager) {
        if (!manager.areNotificationsEnabled()) {
            throw new IllegalStateException("Grant POST_NOTIFICATIONS to the test package first");
        }
        if (Build.VERSION.SDK_INT >= 34 && !manager.canUseFullScreenIntent()) {
            throw new IllegalStateException("Full-screen permission missing in the test package");
        }
        NotificationChannel calls = new NotificationChannel(INCOMING, "离线来电",
                NotificationManager.IMPORTANCE_HIGH);
        calls.setSound(null, null);
        calls.enableVibration(false);
        manager.createNotificationChannel(calls);
        manager.createNotificationChannel(new NotificationChannel(REMINDER, "离线消息",
                NotificationManager.IMPORTANCE_LOW));
        if (manager.getNotificationChannel(INCOMING).getImportance() == NotificationManager.IMPORTANCE_NONE
                || manager.getNotificationChannel(REMINDER).getImportance() == NotificationManager.IMPORTANCE_NONE) {
            throw new IllegalStateException("A test notification channel is blocked");
        }
    }

    static Notification.Builder notice(Context c, String channel, String title) {
        return new Notification.Builder(c, channel).setSmallIcon(R.drawable.lab_icon)
                .setContentTitle(title).setContentText("离线界面测试").setOnlyAlertOnce(true);
    }

    private static void post(Context c, NotificationManager manager, String op) {
        if (op.equals("message")) {
            manager.notify(42, notice(c, REMINDER, "普通消息")
                    .setCategory(Notification.CATEGORY_MESSAGE).build());
            return;
        }
        if (op.equals("repeat")) {
            for (StatusBarNotification entry : manager.getActiveNotifications()) {
                if (entry.getId() == 41 && entry.getTag() == null) {
                    manager.notify(41, entry.getNotification());
                    return;
                }
            }
            throw new IllegalStateException("No active invitation to update");
        }
        if (op.equals("ongoing")) {
            manager.notify(40, notice(c, REMINDER, "通话中").setOngoing(true)
                    .setCategory(Notification.CATEGORY_SERVICE).build());
        }
        SharedPreferences h = history(c);
        int id = h.getInt("serial", 0) + 1;
        h.edit().putInt("serial", id).putInt("invitation", id).apply();
        boolean voice = op.equals("voice");
        Intent target = new Intent(c, op.equals("wrong") ? JumpActivity.class : VideoActivity.class)
                .setFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_SINGLE_TOP)
                .putExtra("invitation", id).putExtra("voice", voice);
        PendingIntent page = PendingIntent.getActivity(c, id, target, PendingIntent.FLAG_IMMUTABLE);
        Notification.Builder invitation = notice(c, INCOMING, voice ? "语音来电" : "视频来电")
                .setCategory(Notification.CATEGORY_CALL).setContentIntent(page);
        if (!op.equals("nofull")) invitation.setFullScreenIntent(page, true);
        manager.notify(op.equals("tagged") ? "other" : null, 41, invitation.build());
        if (op.equals("withdraw")) cancel(c);
    }

    private static String stats(Context c, NotificationManager manager) {
        SharedPreferences h = history(c);
        StringBuilder result = new StringBuilder();
        for (String key : COUNTS) result.append(key).append('=').append(h.getInt(key, 0)).append(' ');
        result.append("active=");
        for (StatusBarNotification entry : manager.getActiveNotifications()) {
            result.append(entry.getId());
            if (entry.getTag() != null) result.append('t');
            if (entry.getNotification().fullScreenIntent != null) result.append('f');
            result.append(',');
        }
        return result.toString();
    }
}
