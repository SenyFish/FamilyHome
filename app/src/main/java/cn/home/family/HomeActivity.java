package cn.home.family;

import android.content.Intent;
import android.content.pm.PackageManager;
import android.graphics.Bitmap;
import android.graphics.drawable.Drawable;
import android.net.ConnectivityManager;
import android.net.Network;
import android.os.Bundle;
import android.view.*;
import android.widget.*;
import androidx.activity.ComponentActivity;
import androidx.activity.OnBackPressedCallback;
import java.time.LocalDateTime;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.Locale;
import static cn.home.family.Ui.*;

public final class HomeActivity extends ComponentActivity {
    private static final int CLOCK=0xffffe4a1, CALENDAR=0xffd8f0ef;
    private static final DateTimeFormatter CLOCK_FMT=DateTimeFormatter.ofPattern("HH:mm",Locale.CHINA);
    private static final DateTimeFormatter DATE_FMT=DateTimeFormatter.ofPattern("M月d日",Locale.CHINA);
    private static final DateTimeFormatter WEEK_FMT=DateTimeFormatter.ofPattern("EEEE",Locale.CHINA);
    private TextView clock,date,week,battery,network;
    private ClockFace face;
    private ImageView wifi,plug;
    private LinearLayout apps,family,clockButton,dateButton,torchButton;
    private Flashlight flashlight;
    private int appIconSize;
    private ScrollView shell;
    private long nameRequest;
    private boolean openedByIcon;

    static boolean launcherIcon(Intent intent) {
        return intent!=null && Intent.ACTION_MAIN.equals(intent.getAction())
                && intent.hasCategory(Intent.CATEGORY_LAUNCHER)
                && !intent.hasCategory(Intent.CATEGORY_HOME)
                && (intent.getFlags() & Intent.FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY)==0;
    }
    private final ConnectivityManager.NetworkCallback connectivity = new ConnectivityManager.NetworkCallback() {
        @Override public void onAvailable(Network n) { runOnUiThread(HomeActivity.this::refreshNetwork); }
        @Override public void onLost(Network n) { runOnUiThread(HomeActivity.this::refreshNetwork); }
    };
    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        openedByIcon=state==null && launcherIcon(getIntent());
        getOnBackPressedDispatcher().addCallback(this,new OnBackPressedCallback(true) {
            @Override public void handleOnBackPressed() {
                FamilyService.cancelOnHome();
                if (shell.getScrollY()!=0) shell.smoothScrollTo(0,0);
                else if (!isDefaultHome()) finish();
            }
        });
        build();
    }

    private boolean isDefaultHome() {
        return HomeSelection.resolvesHere(this);
    }
    private void build() {
        shell=new ScrollView(this);
        shell.setBackgroundColor(NAVY);
        shell.setFillViewport(true);
        shell.setVerticalScrollBarEnabled(false);
        LinearLayout page=column(this);
        page.setGravity(Gravity.CENTER_HORIZONTAL);
        int w=getResources().getConfiguration().screenWidthDp;
        int h=getResources().getConfiguration().screenHeightDp;
        boolean hasTorch=getPackageManager().hasSystemFeature(PackageManager.FEATURE_CAMERA_FLASH);
        int clockHeight=Math.max(110,Math.min(156,w/3));
        int appsHeight=Math.max(116,Math.min(148,w/3));
        // Leave space for the first family member below the extra row on short screens.
        boolean compact=hasTorch && h<clockHeight+appsHeight+480;
        int inset=Math.max(14,(w-620)/2);
        page.setPadding(px(this,inset),0,px(this,inset),px(this,18));
        shell.addView(page,new ScrollView.LayoutParams(FULL,AUTO));

        LinearLayout header=row(this);
        pad(header,4,0);
        wifi=icon(this,R.drawable.wifi,0xff93eacb);
        network=text(this,"Wi-Fi",17,WHITE,true);
        header.addView(wifi,size(px(this,26),px(this,26)));
        gap(header,8);
        header.addView(network,flex(AUTO));
        LinearLayout status=row(this);
        pad(status,8,2);
        battery=text(this,"",21,WHITE,true);
        plug=icon(this,R.drawable.battery,0xff93eacb);
        status.addView(battery);
        gap(status,7);
        status.addView(plug,size(px(this,30),px(this,30)));
        status.setMinimumWidth(px(this,100));
        status.setGravity(Gravity.END|Gravity.CENTER_VERTICAL);
        status.setContentDescription("电量，长按进入家属管理");
        status.setOnLongClickListener(v->{ settings(); return true; });
        status.setFocusable(true);
        header.addView(status,size(AUTO,FULL));
        page.addView(header,size(FULL,px(this,compact?48:53)));

        clockButton=row(this);
        pad(clockButton,14,6);
        face=new ClockFace(this);
        clockButton.addView(face,size(px(this,w<350 ? 53 : 62),px(this,w<350 ? 53 : 62)));
        gap(clockButton,6);
        clock=fitted(this,"",31,96,NAVY);
        clock.setLetterSpacing(-.035f);
        clockButton.addView(clock,flex(FULL));
        gap(clockButton,6);
        clockButton.addView(icon(this,R.drawable.speaker,NAVY),size(px(this,27),px(this,27)));
        touch(clockButton,CLOCK,26,v->Voice.time(this,LocalTime.now()));
        page.addView(clockButton,size(FULL,px(this,compact?84:clockHeight)));
        gap(page,compact?8:11);

        dateButton=row(this);
        pad(dateButton,16,8);
        dateButton.addView(icon(this,R.drawable.date,0),size(px(this,45),px(this,45)));
        gap(dateButton,8);
        date=fitted(this,"",16,36,NAVY);
        dateButton.addView(date,new LinearLayout.LayoutParams(0,FULL,1.55f));
        gap(dateButton,6);
        week=fitted(this,"",15,28,0xff125c59);
        dateButton.addView(week,flex(FULL));
        gap(dateButton,8);
        dateButton.addView(icon(this,R.drawable.speaker,NAVY),size(px(this,25),px(this,25)));
        touch(dateButton,CALENDAR,21,v->Voice.date(this,LocalDate.now()));
        page.addView(dateButton,size(FULL,px(this,compact?62:82)));

        if(hasTorch) {
            gap(page,compact?8:11);
            torchButton=row(this);
            pad(torchButton,16,0);
            int side=px(this,compact || w<350 ? 64 : 78);
            ImageView torch=icon(this,R.drawable.flashlight,0);
            torch.setForeground(getDrawable(R.drawable.flashlight_beam));
            torchButton.addView(torch,size(side,side));
            TextView label=fitted(this,"手电筒",24,40,NAVY);
            pad(label,8,0);
            label.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
            torchButton.addView(label,flex(FULL));
            torchButton.addView(icon(this,R.drawable.flashlight_switch,0),size(side,px(this,compact?36:42)));
            page.addView(torchButton,size(FULL,px(this,compact?80:100)));
        }

        gap(page,compact?8:18);
        apps=row(this);
        appIconSize=px(this,compact?56:Math.max(56,Math.min(78,w/6)));
        page.addView(apps,size(FULL,px(this,compact?108:appsHeight)));
        family=column(this);
        family.setMotionEventSplittingEnabled(false);
        page.addView(family,top(this,compact?8:18));
        setContentView(shell);
        insets(this,shell,false);
    }

    private void settings() {
        startActivity(new Intent(this,FamilySettings.class));
    }
    private void populate() {
        apps.removeAllViews();
        for (Apps app:Apps.values()) {
            if(app.ordinal()!=0) gap(apps,10);
            LinearLayout tile=column(this);
            tile.setGravity(Gravity.CENTER);
            pad(tile,5,7);
            Drawable d=app.icon(this);
            ImageView img=new ImageView(this);
            img.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
            img.setScaleType(ImageView.ScaleType.FIT_CENTER);
            if (d!=null) img.setImageDrawable(d);
            else {
                img.setImageResource(app.illustration);
                img.setBackground(shape(this,app.color,19));
                pad(img,12,12);
            }
            tile.addView(img,size(appIconSize,appIconSize));
            gap(tile,6);
            tile.addView(fitted(this,app.label,14,24,NAVY),size(FULL,px(this,32)));
            touch(tile,WHITE,22,v->app.open(this));
            tile.setContentDescription(app.label + (d==null ? "，未安装或不可用" : ""));
            apps.addView(tile,flex(FULL));
        }
        family.removeAllViews();
        List<Family.Person> people;
        try { people=Family.all(this); }
        catch (IllegalStateException err) {
            family.addView(text(this,err.getMessage(),16,WHITE,true));
            return;
        }
        NameAudio.prepare(this,people);
        boolean practice=House.of(this).rehearsal();
        int w=getResources().getConfiguration().screenWidthDp;
        int h=getResources().getConfiguration().screenHeightDp;
        int side=Math.max(82,Math.min(people.size()==1?142:102,Math.min((w-82)/2,h/5)));
        FamilyOrder order=new FamilyOrder(shell,people,this::populate);
        for(Family.Person person:people) {
            if(family.getChildCount()>0) gap(family,12);
            family.addView(contact(person,side,practice,order),size(FULL,px(this,side+55)));
        }
        if(people.isEmpty()) {
            LinearLayout add=row(this);
            add.setGravity(Gravity.CENTER);
            add.addView(icon(this,R.drawable.add,0xffafeedb),size(px(this,36),px(this,36)));
            gap(add,10);
            add.addView(text(this,"添加家人",23,WHITE,true));
            touch(add,0xff244054,22,v->settings());
            add.setContentDescription("家属管理，添加微信家人");
            family.addView(add,size(FULL,px(this,100)));
        }
    }
    private LinearLayout contact(Family.Person person,int side,boolean practice,FamilyOrder order) {
        LinearLayout card=row(this);
        // A second finger during a reorder must never hit the video button.
        card.setMotionEventSplittingEnabled(false);
        card.setBackground(shape(this,0xfff7faf9,24));
        pad(card,10,10);

        LinearLayout speaker=column(this);
        speaker.setGravity(Gravity.CENTER);
        FrameLayout image=new FrameLayout(this);
        ImageView picture=avatar(this,person);
        image.addView(picture,new FrameLayout.LayoutParams(FULL,FULL));
        ImageView sound=icon(this,R.drawable.speaker,WHITE);
        sound.setBackground(shape(this,NAVY,24));
        pad(sound,5,5);
        int badge=px(this,side>110?36:30);
        image.addView(sound,new FrameLayout.LayoutParams(badge,badge,Gravity.BOTTOM|Gravity.END));
        speaker.addView(image,size(px(this,side),px(this,side)));
        gap(speaker,4);
        speaker.addView(fitted(this,person.name(),13,23,NAVY),size(FULL,px(this,29)));
        speaker.setContentDescription("播报桌面备注，"+person.name());
        touch(speaker,0xfff7faf9,18,v->nameRequest=Voice.name(this,person));
        card.addView(speaker,flex(FULL));
        order.bindHome(card,speaker);
        gap(card,12);

        LinearLayout video=column(this);
        video.setGravity(Gravity.CENTER);
        int lens=px(this,Math.min(89,Math.round(side*.67f)));
        video.addView(icon(this,R.drawable.video,WHITE),size(lens,lens));
        gap(video,6);
        video.addView(fitted(this,practice?"演练":"视频",18,28,WHITE),size(FULL,px(this,36)));
        video.setContentDescription(practice?"演练给"+person.name()+"打微信视频，不拨出":"给"+person.name()+"打微信视频");
        touch(video,practice?0xff92500b:BLUE,19,v->{
            if(practice!=House.of(this).rehearsal()) {
                populate();
                message(this,"通话模式已改变，请重新确认");
                return;
            }
            FamilyService.call(this,person);
        });
        card.addView(video,flex(FULL));
        return card;
    }
    static ImageView avatar(android.content.Context c, Family.Person p) {
        Bitmap bitmap=Family.picture(c,p);
        ImageView img=icon(c,R.drawable.profile,0xff446879);
        img.setBackground(shape(c,0xffd4e5ea,18));
        img.setClipToOutline(true);
        if(bitmap==null) { pad(img,10,10); }
        else {
            img.setImageTintList(null);
            img.setScaleType(ImageView.ScaleType.CENTER_CROP);
            img.setImageBitmap(bitmap);
        }
        return img;
    }
    void refresh() {
        LocalDateTime now=LocalDateTime.now();
        clock.setText(CLOCK_FMT.format(now));
        date.setText(DATE_FMT.format(now));
        week.setText(WEEK_FMT.format(now));
        face.setTime(now.toLocalTime());
        clockButton.setContentDescription("报时间，"+clock.getText());
        dateButton.setContentDescription("报日期，"+date.getText()+week.getText());
        House state=House.of(this);
        BatteryLevel b=state.level;
        battery.setText(b.percent>=0 ? b.percent+"%" : "—");
        int color=b.low(state.threshold()) ? 0xffffa398 : 0xff93eacb;
        battery.setTextColor(b.low(state.threshold()) ? color : WHITE);
        plug.setImageResource(b.powered ? R.drawable.plug : R.drawable.battery);
        plug.setImageTintList(android.content.res.ColorStateList.valueOf(color));
        ((View)battery.getParent()).setContentDescription("电量"+battery.getText()+(b.powered?"，已接电源":"")+"，长按进入家属管理");
        refreshNetwork();
    }
    private void refreshNetwork() {
        boolean connected=Apps.wifi(this);
        network.setText(connected ? "Wi-Fi" : "Wi-Fi 未连接");
        wifi.setImageResource(connected ? R.drawable.wifi : R.drawable.no_wifi);
        wifi.setImageTintList(android.content.res.ColorStateList.valueOf(connected?0xff93eacb:0xffffa398));
    }
    @Override protected void onStart() {
        super.onStart();
        if(torchButton!=null) flashlight=new Flashlight(torchButton);
    }
    @Override protected void onStop() {
        if(flashlight!=null) flashlight.stop();
        super.onStop();
    }
    @Override protected void onResume() {
        super.onResume();
        FamilyService.cancelOnHome();
        populate();
        refresh();
        House.of(this).onHome(this);
        Navigation.of(this).enter(openedByIcon);
        FamilyService.prepareControls(null);
        openedByIcon=false;
        getSystemService(ConnectivityManager.class).registerDefaultNetworkCallback(connectivity);
    }
    @Override public void onWindowFocusChanged(boolean focus) {
        super.onWindowFocusChanged(focus);
        if(!focus)FamilyService.focusLeftHome();
    }

    @Override protected void onPause() {
        Voice.stopName(nameRequest);
        House.of(this).left(this);
        getSystemService(ConnectivityManager.class).unregisterNetworkCallback(connectivity);
        super.onPause();
    }
    @Override protected void onNewIntent(Intent i) {
        super.onNewIntent(i);
        setIntent(i);
        openedByIcon=launcherIcon(i);
        shell.scrollTo(0,0);
        FamilyService.cancelOnHome();
    }
}
