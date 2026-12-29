package cn.home.family;

import android.app.AlertDialog;
import android.content.*;
import android.content.pm.*;
import android.net.Uri;
import android.os.Bundle;
import android.provider.Settings;
import android.view.*;
import android.widget.*;
import androidx.activity.ComponentActivity;
import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.PickVisualMediaRequest;
import androidx.activity.result.contract.ActivityResultContracts;
import java.io.IOException;
import java.util.List;
import static cn.home.family.Ui.*;

public final class FamilySettings extends ComponentActivity {
    private LinearLayout list;
    private ScrollView scroll;
    private static final java.util.concurrent.ExecutorService ROOT=java.util.concurrent.Executors.newSingleThreadExecutor();
    private final java.util.Set<AlertDialog> dialogs=new java.util.HashSet<>();
    private boolean unlocked;
    private boolean isWriting;
    private long nameRequest;
    private record PhotoRequest(String shortcut,String picture,Uri uri) {}
    private PhotoRequest picking;
    private String outcome="";
    private final ActivityResultContracts.PickVisualMedia pictures=new ActivityResultContracts.PickVisualMedia();
    private final ActivityResultLauncher<Intent> picker=registerForActivityResult(
            new ActivityResultContracts.StartActivityForResult(),
            result->receivePhoto(pictures.parseResult(result.getResultCode(),result.getData())));

    @Override protected void onCreate(Bundle saved) {
        super.onCreate(saved);
        scroll=new ScrollView(this);
        scroll.setBackgroundColor(MILK);
        scroll.setFillViewport(true);
        list=column(this);
        pad(list,Math.max(16,(getResources().getConfiguration().screenWidthDp-580)/2),16);
        scroll.addView(list,new ScrollView.LayoutParams(FULL,AUTO));
        setContentView(scroll);
        insets(this,scroll,true);
        if(saved!=null) {
            String id=saved.getString("picture");
            String key=saved.getString("pictureKey");
            String uri=saved.getString("pickedUri");
            if(id!=null && key!=null) picking=new PhotoRequest(id,key,uri==null?null:Uri.parse(uri));
        }
    }
    private AlertDialog track(AlertDialog dlg) {
        dialogs.add(dlg);
        dlg.setOnDismissListener(x->dialogs.remove(dlg));
        return dlg;
    }
    @Override public void onSaveInstanceState(Bundle b) {
        // The picker can outlive our process. Never restore an unlocked session.
        if(picking!=null) {
            b.putString("picture",picking.shortcut());
            b.putString("pictureKey",picking.picture());
            if(picking.uri()!=null) b.putString("pickedUri",picking.uri().toString());
        }
        super.onSaveInstanceState(b);
    }
    @Override protected void onResume() {
        super.onResume();
        if(isFinishing()) return;
        Navigation.of(this).settings();
        if(unlocked) {
            drawSettings();
        } else if(dialogs.isEmpty()) {
            track(Gate.prompt(this,false,()->{
                unlocked=true;
                drawSettings();
                importPhotoIfReady();
            },()->{ picking=null; finish(); }));
        }
    }
    private void lockSettings() {
        Voice.stopName(nameRequest);
        unlocked=false;
        list.removeAllViews();
        for(AlertDialog d:new java.util.ArrayList<>(dialogs)) d.dismiss();
        dialogs.clear();
    }
    @Override protected void onStop() {
        lockSettings();
        super.onStop();
    }

    private void drawSettings() {
        if(!unlocked || isFinishing() || isDestroyed()) return;
        int y=scroll.getScrollY();
        list.removeAllViews();
        LinearLayout head=row(this);
        head.addView(text(this,"家属管理",26,INK,true),flex(AUTO));
        head.addView(button(this,"完成",NAVY,WHITE,v->finish()),size(px(this,78),AUTO));
        list.addView(head);
        LinearLayout people=section("微信家人");
        try {
            List<Family.Person> contacts=Family.all(this);
            FamilyOrder order=new FamilyOrder(scroll,contacts,this::drawSettings);
            for(int i=0;i<contacts.size();i++) person(people,contacts.get(i),i,order);
        } catch (IllegalStateException ex) { note(people,ex.getMessage()); }
        LinearLayout contacts=row(this);
        contacts.addView(button(this,"添加家人",0xffdcefe9,MINT,v->addPerson()),flex(AUTO));
        gap(contacts,8);
        boolean root=House.of(this).prefs().getBoolean(VisualDriver.KEY,false);
        if(android.os.Build.VERSION.SDK_INT>=33){
            View toggle=button(this,root?"Root 识别":"无障碍控件",0xffe7eff9,BLUE,v->chooseCallMode(root));
            toggle.setEnabled(!isWriting);
            contacts.addView(toggle,flex(AUTO));
        }
        people.addView(contacts,top(this,10));
        boolean practice=House.of(this).rehearsal();
        Switch trial=option(people,"演练模式",practice);
        trial.setOnCheckedChangeListener((button,on)->{
            if(!unlocked)return;
            House.of(this).rehearsal(on);
            message(this,on?"演练已开启，点首页摄像机不会拨出":"演练已关闭，点首页摄像机会拨出");
            drawSettings();
        });
        if(practice) {
            String latest=House.of(this).prefs().getString("last_trial","");
            note(people,latest.isEmpty()?"点首页摄像机，停在拨出前。":"上次演练  "+latest);
        }

        LinearLayout sound=section("播报和提醒");
        volume(sound);
        LinearLayout adjust=row(this);
        adjust.addView(button(this,"低电量 "+House.of(this).threshold()+"%",0xffe7eff9,BLUE,v->chooseBattery()),flex(AUTO));
        gap(adjust,9);
        adjust.addView(button(this,"试听弹窗",0xffe7eff9,BLUE,v->
                startActivity(new Intent(this,ChargeActivity.class).putExtra(ChargeActivity.PREVIEW,true))),flex(AUTO));
        sound.addView(adjust,top(this,10));

        LinearLayout desktop=section("桌面和按键");
        HomeSelection home=HomeSelection.read(this);
        pair(desktop,"默认桌面",home.summary(),home.ready());
        LinearLayout choices=row(this);
        choices.addView(button(this,"返回原厂桌面",0xffdcefe9,MINT,v->stock(false)),flex(AUTO));
        gap(choices,8);
        choices.addView(button(this,"选择桌面",0xffdcefe9,MINT,v->stock(true)),flex(AUTO));
        desktop.addView(choices,top(this,10));
        Navigation protection=Navigation.of(this);
        pair(desktop,"桌面保护",protection.status(),protection.running());
        boolean requested=protection.recent();
        Switch recent=option(desktop,"拦截多任务键",requested);
        recent.setEnabled(!isWriting && home.home());
        recent.setOnCheckedChangeListener((v,on)->{
            if(on==requested)return;
            v.setChecked(requested);
            if(unlocked && !isWriting)confirmNavigation(on);
        });
        boolean assist=FamilyService.current()!=null;
        LinearLayout setup=row(this);
        setup.addView(button(this,assist?"无障碍已开":"开启无障碍",assist?MILK:BLUE,assist?INK:WHITE,
                v->system(Settings.ACTION_ACCESSIBILITY_SETTINGS)),flex(AUTO));
        gap(setup,8);
        setup.addView(button(this,"设备状态",MILK,INK,v->showStatus()),flex(AUTO));
        desktop.addView(setup,top(this,6));
        LinearLayout lock=section("应用安装");
        InstallLock.State state=InstallLock.state(this);
        String stateText=switch(state) {
            case OPEN -> "未禁装";
            case OUR_LOCK -> "已禁装";
            case OTHER_LOCK -> "其他管理方限制";
            case UNKNOWN -> "读取失败";
        };
        pair(lock,"当前状态",stateText,state==InstallLock.State.OUR_LOCK);
        if(!outcome.isEmpty())note(lock,outcome);
        if(state==InstallLock.State.OPEN || state==InstallLock.State.OUR_LOCK) {
            boolean enable=state==InstallLock.State.OPEN;
            TextView toggle=button(this,isWriting?"正在核实…":enable?"开启全禁装":"解除禁装，开始维护",
                    enable?MINT:0xffa83c23,WHITE,v->confirmLock(enable));
            toggle.setEnabled(!isWriting);
            lock.addView(toggle,top(this,12));
        } else {
            note(lock,state==InstallLock.State.OTHER_LOCK?"已有其他安装限制，需由原管理方解除。":"无法核实安装状态，未更改。");
        }
        list.addView(button(this,"更改家属密码",WHITE,INK,v->track(Gate.prompt(this,true,
                ()->message(this,"已更新家属密码"),()->{}))),top(this,16));
        scroll.post(()->scroll.scrollTo(0,y));
    }
    private Switch option(LinearLayout parent,String label,boolean checked) {
        Switch toggle=new Switch(this);
        toggle.setText(label);
        toggle.setTextSize(17);
        toggle.setTextColor(INK);
        toggle.setMinHeight(px(this,50));
        toggle.setSwitchPadding(px(this,10));
        toggle.setChecked(checked);
        parent.addView(toggle,top(this,5));
        return toggle;
    }
    private void volume(LinearLayout parent){
        boolean connected=FamilyService.current()!=null;
        LinearLayout row=row(this);
        TextView pct=text(this,"",17,INK,true);
        row.addView(pct,flex(AUTO));
        TextView sample=button(this,"试听",MILK,MINT,v->Voice.time(this,java.time.LocalTime.now()));
        row.addView(sample,size(AUTO,AUTO));
        parent.addView(row,top(this,6));
        int value=SpeechVolume.get(this);
        pct.setText(value==0?"播报已关闭":connected?"固定音量  "+value+"%":"音量随系统");
        sample.setEnabled(value!=0);
        if(!connected){
            note(parent,"开启无障碍后可固定播报音量。");
            if(value!=0)return;
        }
        SeekBar level=new SeekBar(this);
        level.setMax(100);
        level.setProgress(value);
        level.setContentDescription("固定播报音量");
        level.setEnabled(connected||value==0);
        level.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener(){
            @Override public void onProgressChanged(SeekBar b,int percent,boolean user){
                if(!user || !unlocked)return;
                SpeechVolume.set(FamilySettings.this,percent);
                pct.setText(percent==0?"播报已关闭":connected?"固定音量  "+percent+"%":"音量随系统");
                sample.setEnabled(percent!=0);
                Voice.stop();
            }
            @Override public void onStartTrackingTouch(SeekBar b) {}
            @Override public void onStopTrackingTouch(SeekBar b) {}
        });
        parent.addView(level,size(FULL,px(this,48)));
    }
    private void addPerson(){
        track(new AlertDialog.Builder(this).setTitle("添加微信家人")
                .setMessage("在微信通讯录点开好友，选择右上角「···」里的「添加到桌面」。给每个人设置不同的备注。")
                .setPositiveButton("打开微信",(d,i)->Apps.WECHAT.open(this)).setNegativeButton("取消",null).show());
    }
    private void chooseCallMode(boolean root) {
        if(!unlocked||isWriting)return;
        if(!root){chooseRoot(true);return;}
        track(new AlertDialog.Builder(this).setTitle("微信视频通话")
                .setMessage("切换后不截屏。家人桌面会用 Root 自动开启系统「随选朗读」，该服务可以读取屏幕内容。")
                .setPositiveButton("改用无障碍控件",(d,i)->chooseRoot(false)).setNegativeButton("取消",null).show());
    }
    private void showStatus(){
        StringBuilder summary=new StringBuilder("家人桌面 ").append(BuildConfig.VERSION_NAME);
        for(Apps app:Apps.values()) {
            summary.append("\n").append(app.label).append("  ");
            try {
                PackageInfo info=getPackageManager().getPackageInfo(app.pkg,0);
                summary.append(app.launchIntent(this)!=null ? info.versionName : "不可用");
            } catch (PackageManager.NameNotFoundException error) { summary.append("未安装"); }
        }
        if(!House.of(this).prefs().getBoolean(VisualDriver.KEY,false)) {
            summary.append("\n随选朗读  ").append(FamilyService.readerStatus());
        }
        appendCallStatus(summary,House.of(this).prefs());
        track(new AlertDialog.Builder(this).setTitle("设备状态").setMessage(summary.toString())
                .setPositiveButton("关闭",null).show());
    }
    static void appendCallStatus(StringBuilder summary,SharedPreferences prefs) {
        String latest=prefs.getString("latest_check","");
        String issue=prefs.getString("last_dial_issue","");
        if(!latest.isEmpty())summary.append("\n\n上次操作  ").append(latest);
        if(!issue.isEmpty() && !issue.equals(latest))summary.append("\n\n最近一次拨出异常  ").append(issue);
    }
    private void stock(boolean permanent) {
        if(!unlocked || isWriting)return;
        if(permanent)StockHome.chooseHome(this,i->switchHome(i,false));
        else StockHome.open(this,this::track,i->switchHome(i,true));
    }
    private void switchHome(Intent target,boolean temporary) {
        if(!unlocked || isWriting)return;
        Navigation navigation=Navigation.of(this);
        isWriting=true;
        navigation.leave(temporary?target.getComponent():null,error->{
            isWriting=false;
            if(isFinishing() || isDestroyed())return;
            if(error!=null) {
                message(this,error);
                drawSettings();
                return;
            }
            if(!unlocked) {
                if(!temporary)navigation.enter(false);
                return;
            }
            try {
                startActivity(target);
                if(temporary)finish();
            } catch(ActivityNotFoundException | SecurityException unavailable) {
                navigation.enter(temporary);
                message(this,"系统未允许打开选中的桌面");
            }
        });
    }
    private void confirmNavigation(boolean enable) {
        track(new AlertDialog.Builder(this).setTitle(enable?"拦截多任务键？":"恢复多任务键？")
                .setMessage("只在家人桌面模式下生效。")
                .setNegativeButton("取消",null)
                .setPositiveButton("确定",(dialog,which)->{
                    if(!unlocked || isWriting)return;
                    isWriting=true;
                    drawSettings();
                    Navigation.of(this).recents(enable,error->{
                        isWriting=false;
                        drawSettings();
                        if(error!=null)message(this,error);
                    });
                }).show());
    }
    private LinearLayout section(String title) {
        LinearLayout box=column(this);
        box.setBackground(shape(this,WHITE,22));
        pad(box,14,14);
        box.addView(text(this,title,21,INK,true));
        list.addView(box,top(this,16));
        return box;
    }
    private void note(LinearLayout parent,String label) {
        TextView t=text(this,label,15,SOFT,false);
        t.setLineSpacing(px(this,3),1);
        parent.addView(t,top(this,10));
    }
    private void pair(LinearLayout parent,String label,String value,boolean good) {
        LinearLayout line=row(this);
        TextView name=text(this,label,16,INK,false);
        line.addView(name,flex(AUTO));
        TextView status=text(this,value,15,good?MINT:ERROR,true);
        status.setGravity(Gravity.END|Gravity.CENTER_VERTICAL);
        line.addView(status,new LinearLayout.LayoutParams(0,AUTO,1.24f));
        parent.addView(line,top(this,12));
    }
    private void system(String action) {
        if(!unlocked || isWriting)return;
        Intent i=new Intent(action);
        ResolveInfo target=getPackageManager().resolveActivity(i,PackageManager.MATCH_SYSTEM_ONLY|PackageManager.MATCH_DEFAULT_ONLY);
        if(target==null || target.activityInfo==null) {message(this,"系统未提供这个设置入口，请从手机设置打开");return;}
        i.setComponent(new ComponentName(target.activityInfo.packageName,target.activityInfo.name));
        adminLaunch(i,null);
    }
    private void adminLaunch(Intent intent, Family.Person person) {
        if(!unlocked || isWriting)return;
        Navigation protection=Navigation.of(this);
        isWriting=true;
        protection.authorize(intent,error->{
            isWriting=false;
            if(!unlocked || isFinishing() || isDestroyed()) {protection.revoke();return;}
            if(error!=null) {message(this,error);return;}
            try {
                if(person==null)startActivity(intent);
                else {
                    picking=new PhotoRequest(person.shortcut(),person.picture(),null);
                    picker.launch(intent);
                }
                lockSettings();
            } catch(ActivityNotFoundException | SecurityException e) {
                picking=null;
                protection.revoke();
                message(this,person==null?"系统拒绝打开设置":"系统相册不可用，未更换头像");
            }
        });
    }
    private void chooseRoot(boolean enable){
        if(!unlocked||isWriting)return;
        if(!enable){
            House.of(this).prefs().edit().putBoolean(VisualDriver.KEY,false).apply();
            drawSettings();
            FamilyService.prepareControls(error->{
                if(unlocked && !isFinishing() && !isDestroyed()
                        && !House.of(this).prefs().getBoolean(VisualDriver.KEY,false))
                    message(this,error==null?"随选朗读已连接，请先演练":error);
            });
            return;
        }
        track(new AlertDialog.Builder(this).setTitle("启用 Root 识别？")
            .setMessage("适配这台 1080 × 2400 的 Reno5。只有主动点通话或演练时才取屏。在手机内核对顶部联系人和底部按钮并点按，不保存或上传画面。演练不会拨出。")
            .setNegativeButton("取消",null)
            .setPositiveButton("启用",(dialog,which)->{
                if(!unlocked||isWriting)return;
                isWriting=true;
                drawSettings();
                House app=House.of(this);
                ROOT.execute(()->{
                    String result;
                    try(RootScreen test=new RootScreen(true,(x,y,command)->{
                        throw new IOException("权限检查不能发出点按");
                    })){
                        test.ready(); // permission handshake only, no display capture or input
                        app.prefs().edit().putBoolean(VisualDriver.KEY,true).apply();
                        result="Root 识别已启用，请先演练";
                    } catch(IOException ex) {
                        result=ex.getMessage()==null?"Root 授权未通过":ex.getMessage();
                    } catch(RuntimeException ex) {
                        result="无法启用 Root 识别";
                    }
                    String msg=result;
                    runOnUiThread(()->{
                        isWriting=false;
                        message(app,msg);
                        drawSettings();
                    });
                });
            }).show());
    }
    private void chooseBattery() {
        int[] choices={10,15,20,25,30};
        int index=java.util.Arrays.binarySearch(choices,House.of(this).threshold());
        track(new AlertDialog.Builder(this).setTitle("低电量提醒").setSingleChoiceItems(
                new String[]{"10%","15%","20%","25%","30%"},index,(d,i)->{
                    House.of(this).threshold(choices[i]);
                    d.dismiss();
                    drawSettings();
                }).setNegativeButton("取消",null).show());
    }
    private void confirmLock(boolean enable) {
        if(isWriting || !unlocked) return;
        String explain=enable ?
            "需要 Root。当前用户将无法安装和更新应用，微信、抖音、红果短剧也不能更新。请记住家属密码，卸载或清除本桌面数据前务必解除。" :
            "需要 Root。解除后所有应用都可申请安装。维护完成请回到这里，重新开启全禁装。";
        track(new AlertDialog.Builder(this)
                .setTitle(enable?"开启全禁装？":"解除禁装？")
                .setMessage(explain).setNegativeButton("取消",null)
                .setPositiveButton(enable?"开启":"解除",(x,y)->applyLock(enable)).show());
    }
    private void applyLock(boolean enable) {
        if(isWriting || !unlocked) return;
        isWriting=true;
        outcome="";
        drawSettings();
        Context app=getApplicationContext();
        ROOT.execute(()->{
            String result;
            try { result=InstallLock.change(app,enable); }
            catch(Exception ex) { result="操作未确认。"+(ex.getMessage()==null?ex.getClass().getSimpleName():ex.getMessage()); }
            String msg=result;
            runOnUiThread(()->{
                isWriting=false;
                outcome=msg;
                message(app,msg);
                drawSettings();
            });
        });
    }
    private void person(LinearLayout box,Family.Person p,int index,FamilyOrder order) {
        LinearLayout line=row(this);
        FrameLayout editPhoto=new FrameLayout(this);
        editPhoto.addView(HomeActivity.avatar(this,p),new FrameLayout.LayoutParams(FULL,FULL));
        ImageView pencil=icon(this,R.drawable.edit_avatar,WHITE);
        pencil.setBackground(shape(this,NAVY,14));
        pad(pencil,5,5);
        int badge=px(this,24);
        editPhoto.addView(pencil,new FrameLayout.LayoutParams(badge,badge,Gravity.BOTTOM|Gravity.END));
        editPhoto.setContentDescription("自定义"+p.name()+"的头像");
        touch(editPhoto,WHITE,16,v->pickPhoto(p));
        line.addView(editPhoto,size(px(this,60),px(this,60)));
        gap(line,10);
        LinearLayout name=column(this);
        TextView title=text(this,p.name(),18,INK,true);
        title.setMaxLines(2);title.setEllipsize(android.text.TextUtils.TruncateAt.END);
        name.addView(title);
        if(!p.name().equals(p.title())) {
            TextView remark=text(this,p.title(),14,SOFT,false);
            remark.setMaxLines(1);remark.setEllipsize(android.text.TextUtils.TruncateAt.END);
            name.addView(remark);
        }
        line.addView(name,flex(AUTO));
        gap(line,5);
        line.addView(button(this,"管理",MILK,INK,v->edit(p,index)),size(AUTO,AUTO));
        box.addView(line,top(this,12));
        order.bindSetting(line,name);
    }
    private void pickPhoto(Family.Person p) {
        if(!unlocked || isWriting)return;
        Intent pickerRequest=pictures.createIntent(this,new PickVisualMediaRequest.Builder()
                .setMediaType(ActivityResultContracts.PickVisualMedia.ImageOnly.INSTANCE).build());
        adminLaunch(pickerRequest,p);
    }
    private void edit(Family.Person p,int index) {
        String[] options=index==0?new String[]{"自定义头像","修改备注","试听备注","恢复微信头像","移除家人"}
                :new String[]{"自定义头像","修改备注","试听备注","恢复微信头像","移除家人","移到第一位"};
        track(new AlertDialog.Builder(this).setTitle(p.name()).setItems(options,(d,i)->{
            if(!unlocked)return;
            switch(i) {
                case 0 -> pickPhoto(p);
                case 1 -> rename(p);
                case 2 -> nameRequest=Voice.name(this,p);
                case 3 -> restorePhoto(p);
                case 4 -> track(new AlertDialog.Builder(this).setTitle("从桌面移除“"+p.name()+"”？")
                        .setMessage("保留微信好友和聊天记录。").setNegativeButton("取消",null)
                        .setPositiveButton("移除",(dialog,which)->{
                            try {Family.remove(this,p);}
                            catch (IOException ex){message(this,ex.getMessage());}
                            drawSettings();
                        }).show());
                case 5 -> {Family.first(this,p);drawSettings();}
            }
        }).show());
    }
    private void restorePhoto(Family.Person p){
        track(new AlertDialog.Builder(this).setTitle("恢复微信头像？")
                .setMessage("用微信快捷方式的图标替换现在的头像。")
                .setNegativeButton("取消",null)
                .setPositiveButton("恢复",(d,i)->{
                    if(!unlocked)return;
                    Context app=getApplicationContext();
                    Gate.IO.execute(()->{
                        try{
                            LauncherApps host=app.getSystemService(LauncherApps.class);
                            LauncherApps.ShortcutQuery q=new LauncherApps.ShortcutQuery().setPackage(Apps.WECHAT.pkg)
                                .setShortcutIds(java.util.Collections.singletonList(p.shortcut()))
                                .setQueryFlags(LauncherApps.ShortcutQuery.FLAG_MATCH_PINNED);
                            List<ShortcutInfo> found=host.getShortcuts(q,android.os.Process.myUserHandle());
                            if(found==null||found.size()!=1||!FamilyService.valid(found.get(0),p))throw new IOException();
                            android.graphics.drawable.Drawable avatar=host.getShortcutIconDrawable(
                                    found.get(0),app.getResources().getDisplayMetrics().densityDpi);
                            if(avatar==null)throw new IOException();
                            android.graphics.Bitmap original=Family.asBitmap(avatar);
                            runOnUiThread(()->saveAvatar(p,original));
                        } catch (IOException|RuntimeException e){
                            runOnUiThread(()->message(app,"未能获取微信快捷方式头像，原图已保留"));
                        }
                    });
                }).show());
    }
    private void rename(Family.Person p) {
        LinearLayout form=column(this);
        pad(form,20,8);
        form.addView(text(this,"桌面备注（点头像朗读）",14,SOFT,true));
        EditText label=new EditText(this);
        label.setSingleLine();
        label.setText(p.name());
        label.setHint("例如：女儿");
        form.addView(label);
        form.addView(text(this,"微信备注（仅核对单聊标题）",14,SOFT,true),top(this,14));
        EditText full=new EditText(this);
        full.setSingleLine();
        full.setText(p.title());
        form.addView(full);
        ScrollView contents=new ScrollView(this);
        contents.addView(form);
        AlertDialog d=new AlertDialog.Builder(this).setTitle("编辑家人").setView(contents)
                .setPositiveButton("保存",null).setNegativeButton("取消",null).create();
        track(d);
        d.show();
        d.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v->{
            if(label.getText().toString().trim().isEmpty()){
                label.setError("请填写桌面备注");label.requestFocus();return;
            }
            try {
                Family.put(this,new Family.Person(p.shortcut(),full.getText().toString().trim(),
                        label.getText().toString().trim(),p.picture()));
                d.dismiss();
                NameAudio.prepare(this,Family.all(this));
                drawSettings();
            } catch(IllegalArgumentException ex) {full.setError(ex.getMessage());}
        });
    }
    private void receivePhoto(Uri uri) {
        if(picking==null) return;
        picking=uri==null?null:new PhotoRequest(picking.shortcut(),picking.picture(),uri);
        importPhotoIfReady();
    }
    private void importPhotoIfReady() {
        if(!unlocked || picking==null || picking.uri()==null || isFinishing() || isDestroyed()) return;
        PhotoRequest selected=picking;
        picking=null;
        Context app=getApplicationContext();
        Gate.IO.execute(()->{
            try {
                android.graphics.Bitmap image=Family.loadImage(app,selected.uri());
                Family.Person person=Family.find(app,selected.shortcut());
                if(image==null||person==null||!selected.picture().equals(person.picture()))throw new IOException();
                runOnUiThread(()->{
                    if(unlocked&&!isFinishing()&&!isDestroyed()){
                        track(AvatarEditor.show(this,image,crop->saveAvatar(person,crop)));
                    }
                });
            } catch (IOException | RuntimeException ex) {
                runOnUiThread(()->message(app,"无法导入头像，请检查图片或相册权限"));
            }
        });
    }
    private void saveAvatar(Family.Person person,android.graphics.Bitmap crop){
        if(!unlocked||isDestroyed()||isFinishing())return;
        Context app=getApplicationContext();
        Gate.IO.execute(()->{
            try{
                if(!person.equals(Family.find(app,person.shortcut())))throw new IOException("家人已更改");
                Family.savePhoto(app,person,crop);
                runOnUiThread(this::drawSettings);
            } catch(IOException|RuntimeException e){
                runOnUiThread(()->message(app,"头像保存失败，请检查家人信息和手机存储"));
            }
        });
    }
}
