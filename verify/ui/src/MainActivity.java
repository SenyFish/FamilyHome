package cn.home.preview.chat;

import android.content.ComponentName;
import android.content.Intent;
import android.content.pm.ShortcutInfo;
import android.content.pm.ShortcutManager;
import android.graphics.drawable.Icon;
import android.os.Bundle;
import android.view.View;
import android.widget.CheckBox;
import android.widget.LinearLayout;
import android.widget.RadioButton;
import android.widget.RadioGroup;
import android.widget.ScrollView;
import android.widget.TextView;

/** The only place a pin request can originate is this screen's dedicated button. */
public final class MainActivity extends Lab {
    private TextView summary, pinStatus, actionStatus;

    private void add(LinearLayout body, View child, int height) {
        LinearLayout.LayoutParams p=new LinearLayout.LayoutParams(MATCH,dp(height));
        p.topMargin=dp(7);
        body.addView(child,p);
    }

    private RadioButton mode(String text) {
        RadioButton button=new RadioButton(this);
        button.setText(text);
        button.setTextSize(17);
        button.setTextColor(INK);
        button.setId(View.generateViewId());
        return button;
    }

    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        ScrollView scroll=new ScrollView(this);
        scroll.setFitsSystemWindows(true);
        scroll.setBackgroundColor(PAPER);
        LinearLayout body=column();
        body.setPadding(dp(18),dp(15),dp(18),dp(24));
        scroll.addView(body,MATCH,WRAP);
        add(body,title("离线界面测试"),38);
        add(body,notice(),30);
        add(body,label("测试联系人 · " + TITLE,18,INK),35);
        RadioGroup group=new RadioGroup(this);
        group.setOrientation(LinearLayout.HORIZONTAL);
        RadioButton inline=mode("同窗选择框");
        RadioButton modal=mode("独立对话框");
        group.addView(inline,new RadioGroup.LayoutParams(0,MATCH,1));
        group.addView(modal,new RadioGroup.LayoutParams(0,MATCH,1));
        group.check(prefs().getBoolean("dialog",false)?modal.getId():inline.getId());
        group.setOnCheckedChangeListener((g,id)->prefs().edit().putBoolean("dialog",id==modal.getId()).apply());
        add(body,group,52);
        CheckBox mismatch=new CheckBox(this);
        mismatch.setText("切换错误标题（显示家人乙）");
        mismatch.setTextSize(17);
        mismatch.setTextColor(INK);
        mismatch.setChecked(prefs().getBoolean("wrong_title",false));
        mismatch.setOnCheckedChangeListener((v,on)->prefs().edit().putBoolean("wrong_title",on).apply());
        add(body,mismatch,48);
        add(body,action("请求添加家人甲到默认桌面", PURPLE,WHITE,v -> pin(ID, TITLE)),54);
        pinStatus=label("",15,INK); add(body,pinStatus,34);
        actionStatus=label("",15,TEAL); add(body,actionStatus,42);
        add(body,action("手动打开练习页",TEAL,WHITE,v -> startActivity(new Intent(this,ChatActivity.class))),51);
        summary=label("",16,INK); add(body,summary,68);
        add(body,action("清零本地选择次数",WHITE,INK,v -> {
            prefs().edit().remove("video").remove("voice").remove("last").apply();
            summary.setText(countSummary());
        }),49);
        add(body,action("排序测试：添加家人乙", PURPLE,WHITE,
                v -> pin("offline-ui-family-b", "家人乙")),54);
        setContentView(scroll);
    }

    @Override protected void onResume() {
        super.onResume();
        summary.setText(countSummary());
        boolean pinned=false;
        for (ShortcutInfo shortcut:getSystemService(ShortcutManager.class).getPinnedShortcuts()) {
            if (ID.equals(shortcut.getId())) pinned=true;
        }
        pinStatus.setText(pinned?"系统已收录该快捷方式":"系统暂未收录该快捷方式");
    }

    private void pin(String id, String title) {
        ShortcutManager manager=getSystemService(ShortcutManager.class);
        if (!manager.isRequestPinShortcutSupported()) {
            actionStatus.setText("默认桌面不支持添加快捷方式");
            return;
        }
        Intent open=new Intent(this,ChatActivity.class).setAction(Intent.ACTION_VIEW)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK|Intent.FLAG_ACTIVITY_CLEAR_TASK);
        ShortcutInfo item=new ShortcutInfo.Builder(this,id)
                .setActivity(new ComponentName(this,MainActivity.class))
                .setShortLabel(title).setLongLabel(title)
                .setIcon(Icon.createWithResource(this,R.drawable.lab_icon))
                .setIntent(open).build();
        boolean sent=manager.requestPinShortcut(item,null);
        actionStatus.setText(sent?"已提出请求，请在桌面确认":"系统没有受理本次请求");
    }
}
