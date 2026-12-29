package cn.home.preview.chat;

import android.app.Notification;
import android.app.NotificationManager;
import android.app.Service;
import android.content.Intent;
import android.os.Build;
import android.os.IBinder;

/** Isolated fixture for WeChat's simultaneous foreground notification #40 and invitation #41. */
public final class CompanionService extends Service {
    @Override public int onStartCommand(Intent intent, int flags, int startId) {
        CallReceiver.prepare(getSystemService(NotificationManager.class));
        Notification.Builder reminder = CallReceiver.notice(this, CallReceiver.REMINDER, "来电服务")
                .setOnlyAlertOnce(false).setOngoing(true);
        if (Build.VERSION.SDK_INT >= 31) {
            reminder.setForegroundServiceBehavior(Notification.FOREGROUND_SERVICE_IMMEDIATE);
        }
        startForeground(40, reminder.build());
        return START_NOT_STICKY;
    }

    @Override public void onTimeout(int startId) { stopSelf(startId); }
    @Override public IBinder onBind(Intent intent) { return null; }
}
