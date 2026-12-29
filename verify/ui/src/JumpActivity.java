package cn.home.preview.chat;

import android.content.Intent;
import android.os.Bundle;
import android.provider.Settings;
import android.widget.LinearLayout;

/** Started explicitly from the lab shell to exercise actual cross-package jumps. */
public final class JumpActivity extends Lab {
    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        if (state == null) CallReceiver.count(this, "jump");
        LinearLayout body = column();
        body.setFitsSystemWindows(true);
        body.setBackgroundColor(PAPER);
        body.setPadding(dp(20), dp(20), dp(20), dp(20));
        put(body, title("跨应用跳转测试"), 3);
        put(body, action("打开系统设置", PURPLE, WHITE, v -> settings(0)), 1);
        body.addView(new android.view.View(this), MATCH, dp(12));
        put(body, action("新任务打开系统设置", TEAL, WHITE,
                v -> settings(Intent.FLAG_ACTIVITY_NEW_TASK)), 1);
        put(body, label("离线练习应用", 16, INK), 3);
        setContentView(body);
    }

    private void settings(int flags) {
        startActivity(new Intent(Settings.ACTION_SETTINGS).setPackage("com.android.settings")
                .addFlags(flags));
    }
}
