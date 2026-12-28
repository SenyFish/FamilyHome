package cn.home.preview.chat;

import android.app.Activity;
import android.content.SharedPreferences;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.TextView;

abstract class Lab extends Activity {
    static final String TITLE = "家人甲";
    static final String ID = "offline-ui-family-a";
    static final int INK = 0xff292242;
    static final int PURPLE = 0xff504288;
    static final int PAPER = 0xfff4f2fb;
    static final int WHITE = 0xffffffff;
    static final int TEAL = 0xff096754;
    static final int MATCH = ViewGroup.LayoutParams.MATCH_PARENT;
    static final int WRAP = ViewGroup.LayoutParams.WRAP_CONTENT;

    SharedPreferences prefs() { return getSharedPreferences("offline", MODE_PRIVATE); }
    int dp(int amount) { return Math.round(amount * getResources().getDisplayMetrics().density); }
    GradientDrawable fill(int color) {
        GradientDrawable d = new GradientDrawable();
        d.setColor(color);
        d.setCornerRadius(dp(12));
        return d;
    }
    LinearLayout lane(int direction) {
        LinearLayout area = new LinearLayout(this);
        area.setOrientation(direction);
        area.setGravity(Gravity.CENTER);
        return area;
    }
    LinearLayout column() { return lane(LinearLayout.VERTICAL); }
    LinearLayout row() { return lane(LinearLayout.HORIZONTAL); }
    void put(LinearLayout parent, View child, float share) {
        LinearLayout.LayoutParams p = parent.getOrientation()==LinearLayout.VERTICAL
                ? new LinearLayout.LayoutParams(MATCH,0,share)
                : new LinearLayout.LayoutParams(0,MATCH,share);
        parent.addView(child,p);
    }
    TextView label(String value, float sp, int color) {
        TextView v = new TextView(this);
        v.setText(value);
        v.setTextSize(sp);
        v.setTextColor(color);
        v.setGravity(Gravity.CENTER);
        v.setPadding(dp(5),0,dp(5),0);
        v.setIncludeFontPadding(false);
        return v;
    }
    TextView title(String value) {
        TextView v = label(value,22,INK);
        v.setTypeface(Typeface.DEFAULT_BOLD);
        return v;
    }
    TextView notice() {
        TextView v=label("本机无联网 UI 测试 · 不会发出通话",15,TEAL);
        v.setTypeface(Typeface.DEFAULT_BOLD);
        return v;
    }
    Button action(String value, int bg, int fg, View.OnClickListener listener) {
        Button b = new Button(this);
        b.setAllCaps(false);
        b.setText(value);
        b.setTextColor(fg);
        b.setTextSize(17);
        b.setMinHeight(0); b.setMinimumHeight(0);
        b.setMinWidth(0); b.setMinimumWidth(0);
        b.setPadding(dp(2),0,dp(2),0);
        b.setBackground(fill(bg));
        b.setGravity(Gravity.CENTER);
        b.setOnClickListener(listener);
        return b;
    }
    String countSummary() {
        SharedPreferences p = prefs();
        int video=p.getInt("video",0), audio=p.getInt("voice",0);
        return "视频 " + video + " 次    语音 " + audio + " 次\n"
                + "最终选项累计 " + (video+audio) + " 次 · 上次 " + p.getString("last","未选择");
    }
}
