package cn.home.preview.chat;

import android.app.Dialog;
import android.content.Intent;
import android.content.SharedPreferences;
import android.graphics.drawable.ColorDrawable;
import android.os.Bundle;
import android.view.Gravity;
import android.view.View;
import android.view.Window;
import android.widget.ImageButton;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

/** No call or networking APIs. A choice only changes these local demonstration views. */
public final class ChatActivity extends Lab {
    private Dialog popup;
    private String heading;
    private boolean useDialog;

    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        reset();
    }

    @Override protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        setIntent(intent);
        reset();
    }

    private void reset() {
        closeDialog();
        heading=prefs().getBoolean("wrong_title",false)?"家人乙":TITLE;
        useDialog=prefs().getBoolean("dialog",false);
        chat(false,false);
    }

    private void closeDialog() {
        if(popup!=null) { popup.dismiss(); popup=null; }
    }

    @Override protected void onDestroy() {
        closeDialog();
        super.onDestroy();
    }

    private LinearLayout page() {
        LinearLayout page=column();
        page.setBackgroundColor(PAPER);
        page.setFitsSystemWindows(true);
        return page;
    }

    private void explain(View unused) {
        Toast.makeText(this,"仅演示控件，不访问实际数据",Toast.LENGTH_SHORT).show();
    }

    private void chat(boolean expanded, boolean inlineSheet) {
        LinearLayout root=page();
        LinearLayout bar=row();
        bar.setBackgroundColor(WHITE);
        put(bar,action("返回",WHITE,PURPLE,v -> finish()),25);
        put(bar,title(heading),50);
        put(bar,action("聊天信息",WHITE,PURPLE,this::explain),25);
        put(root,bar,10);

        LinearLayout status=column();
        put(status,notice(),1);
        put(status,label(useDialog?"独立对话框":"同窗选择框",15,INK),1);
        put(status,label(countSummary(),15,INK),2);
        // This sample transcript text has no action and sits above the composer.
        put(status,label("视频通话",15,0xff685d85),1);
        put(root,status,expanded?31:77);

        LinearLayout composer=row();
        composer.setBackgroundColor(WHITE);
        composer.setPadding(dp(10),dp(6),dp(10),dp(6));
        put(composer,label("按住 说话",18,INK),66);
        put(composer,label("表情",17,INK),17);
        ImageButton plus=new ImageButton(this);
        plus.setImageResource(R.drawable.more);
        plus.setBackground(fill(PURPLE));
        plus.setContentDescription(expanded?"更多功能按钮，已展开":"更多功能按钮，已折叠");
        plus.setOnClickListener(v -> chat(!expanded,false));
        put(composer,plus,17);
        put(root,composer,13);
        if(expanded) {
            LinearLayout panel=row();
            panel.setPadding(dp(6),dp(7),dp(6),dp(7));
            put(panel,action("相册",WHITE,INK,this::explain),1);
            put(panel,action("拍摄",WHITE,INK,this::explain),1);
            put(panel,action("视频通话",TEAL,WHITE,v -> openChoices()),1);
            put(panel,new View(this),1);
            put(root,panel,13);
            put(root,inlineSheet?choices():label("以下区域用于练习选择通话方式",15,INK),33);
        }
        setContentView(root);
    }

    private void openChoices() {
        if(!useDialog) {
            chat(true,true);
            return;
        }
        popup=new Dialog(this,android.R.style.Theme_Material_Light_Dialog_NoActionBar);
        popup.setContentView(choices());
        Window w=popup.getWindow();
        w.setBackgroundDrawable(new ColorDrawable(0x00000000));
        w.setGravity(Gravity.BOTTOM);
        w.setDimAmount(0.15f);
        popup.show();
        int height=Math.min(dp(216),getWindow().getDecorView().getHeight()/3);
        w.setLayout(MATCH,height);
    }

    private LinearLayout choices() {
        LinearLayout rows=column();
        rows.setBackgroundColor(PAPER);
        rows.setPadding(dp(10),dp(4),dp(10),dp(6));
        put(rows,action("视频通话",WHITE,PURPLE,v -> record(true)),1);
        rows.addView(new View(this),MATCH,dp(4));
        put(rows,action("语音通话",WHITE,PURPLE,v -> record(false)),1);
        rows.addView(new View(this),MATCH,dp(7));
        put(rows,action("取消",WHITE,INK,v -> {closeDialog(); chat(false,false);}),1);
        return rows;
    }

    private void record(boolean video) {
        closeDialog();
        String key=video?"video":"voice";
        String choice=video?"视频":"语音";
        SharedPreferences p=prefs();
        p.edit().putInt(key,p.getInt(key,0)+1).putString("last",choice).apply();
        LinearLayout sample=page();
        put(sample,notice(),13);
        put(sample,title(heading),14);
        put(sample,label("本地已选择" + choice + " · 邀请页文字样例",17,TEAL),9);
        put(sample,label("正在等待对方接受邀请...",18,INK),10);
        put(sample,label(countSummary(),18,INK),20);
        put(sample,label("无外部操作 · 挂断按钮仅退出此页",15,TEAL),9);
        LinearLayout bottom=row();
        bottom.setPadding(dp(38),dp(5),dp(38),dp(5));
        put(bottom,action("挂断",0xffa6344a,WHITE,v -> finish()),1);
        put(sample,bottom,14);
        put(sample,new View(this),11);
        setContentView(sample);
    }
}
