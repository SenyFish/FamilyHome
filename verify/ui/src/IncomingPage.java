package cn.home.preview.chat;

import android.content.Intent;
import android.content.SharedPreferences;
import android.os.Bundle;
import android.widget.LinearLayout;

/** An activity start and a human choice are independent observations. */
public abstract class IncomingPage extends Lab implements SharedPreferences.OnSharedPreferenceChangeListener {
    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        CallReceiver.history(this).registerOnSharedPreferenceChangeListener(this);
        showInvitation(state == null);
    }

    @Override protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        setIntent(intent);
        showInvitation(true);
    }

    private void showInvitation(boolean firstShow) {
        boolean voice = getIntent().getBooleanExtra("voice", false);
        if (firstShow) CallReceiver.count(this, voice ? "voice" : "video");
        if (!active()) {
            finish();
            return;
        }
        LinearLayout body = column();
        body.setFitsSystemWindows(true);
        body.setBackgroundColor(PAPER);
        body.setPadding(dp(18), dp(18), dp(18), dp(18));
        put(body, notice(), 2);
        put(body, title(voice ? "语音来电" : "视频来电"), 4);
        put(body, label("等待手动选择", 20, INK), 2);
        LinearLayout row = row();
        put(row, action("拒绝", 0xffa6344a, WHITE, v -> choose("rejected")), 1);
        row.addView(new android.view.View(this), dp(12), MATCH);
        put(row, action("接听", TEAL, WHITE, v -> choose("accepted")), 1);
        put(body, row, 1);
        put(body, label("仅记录本地选择次数", 16, INK), 2);
        setContentView(body);
    }

    private boolean active() {
        int id = getIntent().getIntExtra("invitation", -1);
        return id > 0 && id == CallReceiver.history(this).getInt("invitation", 0);
    }

    private void choose(String key) {
        if (active()) {
            CallReceiver.count(this, key);
            CallReceiver.cancel(this);
        }
        finish();
    }

    @Override public void onSharedPreferenceChanged(SharedPreferences p, String key) {
        if (!active()) finish();
    }

    @Override protected void onDestroy() {
        CallReceiver.history(this).unregisterOnSharedPreferenceChangeListener(this);
        super.onDestroy();
    }
}
