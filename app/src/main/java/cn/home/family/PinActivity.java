package cn.home.family;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.pm.LauncherApps;
import android.content.pm.ShortcutInfo;
import android.graphics.drawable.Drawable;
import android.os.Bundle;
import android.os.Process;
import android.widget.*;
import java.io.IOException;
import java.util.UUID;
import static cn.home.family.Ui.*;

/** Android sends this request to the chosen HOME handler. Intents embedded in a shortcut are never read or executed here. */
public final class PinActivity extends Activity {
    private LauncherApps.PinItemRequest request;
    private LauncherApps launcher;
    private ShortcutInfo info;
    private AlertDialog activeDialog;
    @Override protected void onStop() {
        if (activeDialog!=null) activeDialog.dismiss();
        if (!isChangingConfigurations() && !isFinishing()) finish();
        super.onStop();
    }

    @Override protected void onCreate(Bundle saved) {
        super.onCreate(saved);
        if (!LauncherApps.ACTION_CONFIRM_PIN_SHORTCUT.equals(getIntent().getAction())) { finish(); return; }
        launcher=getSystemService(LauncherApps.class);
        try {
            request=launcher.getPinItemRequest(getIntent());
            if (request==null || !request.isValid() ||
                    request.getRequestType()!=LauncherApps.PinItemRequest.REQUEST_TYPE_SHORTCUT) {
                reject("快捷方式已失效，请从微信重新添加"); return;
            }
            info=request.getShortcutInfo();
            if (info==null || !Apps.WECHAT.pkg.equals(info.getPackage()) ||
                    !Process.myUserHandle().equals(info.getUserHandle()) || info.getId().trim().isEmpty()) {
                reject("家人桌面只接收当前用户的微信联系人"); return;
            }
        } catch (RuntimeException e) { reject("系统未能核实微信快捷方式"); return; }
        activeDialog=Gate.prompt(this,false,this::confirm,this::finish);
    }
    private void reject(String text) { message(this,text); finish(); }

    private void confirm() {
        String title=info.getShortLabel()==null ? "" : info.getShortLabel().toString().trim();
        Family.Person old=Family.find(this,info.getId());
        LinearLayout form=column(this);
        pad(form,20,6);
        form.addView(text(this,"微信备注（仅核对单聊标题）",14,SOFT,true));
        EditText full=new EditText(this);
        full.setSingleLine();
        full.setText(old==null ? title : old.title());
        full.setHint("微信备注");
        form.addView(full);
        form.addView(text(this,"桌面备注（点头像朗读）",14,SOFT,true),top(this,12));
        EditText label=new EditText(this);
        label.setHint("例如：女儿");
        label.setSingleLine();
        if(old!=null)label.setText(old.name());
        form.addView(label);
        ScrollView scroll=new ScrollView(this);
        scroll.addView(form);
        AlertDialog d=new AlertDialog.Builder(this).setTitle("添加微信家人")
                .setView(scroll).setPositiveButton("添加",null)
                .setNegativeButton("取消",(x,y)->finish()).setOnCancelListener(x->finish()).create();
        activeDialog=d;
        d.show();
        d.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v->{
            if(label.getText().toString().trim().isEmpty()){
                label.setError("请填写桌面备注");label.requestFocus();return;
            }
            Family.Person p;
            try {
                p=new Family.Person(info.getId(),full.getText().toString().trim(),label.getText().toString().trim(),
                        old==null ? UUID.randomUUID().toString() : old.picture());
                Family.check(this,p);
            } catch (IllegalArgumentException e) { full.setError(e.getMessage()); return; }
            try {
                if (!request.isValid() || !request.accept()) {
                    d.dismiss(); reject("微信快捷方式未被系统接受，请重新添加"); return;
                }
                Family.put(this,p);
            } catch (RuntimeException e) { d.dismiss(); reject("系统未能保存微信快捷方式"); return; }
            String notice="已添加，可在家属管理中换照片和演练";
            if (!Family.photo(this,p).exists()) {
                try {
                    Drawable icon=launcher.getShortcutIconDrawable(info,getResources().getDisplayMetrics().densityDpi);
                    if (icon!=null) Family.savePhoto(this,p,Family.asBitmap(icon));
                    else notice="已添加，请在家属管理里补充照片";
                } catch(IOException | RuntimeException e) { notice="已添加，头像读取失败，请在家属管理里换照片"; }
            }
            d.dismiss();
            message(this,notice);
            finish();
        });
    }
}
