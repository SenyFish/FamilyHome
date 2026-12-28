package cn.home.family;

import android.app.Activity;
import android.graphics.Color;
import android.os.Bundle;
import android.view.*;
import android.widget.*;
import static cn.home.family.Ui.*;

public final class ChargeActivity extends Activity {
    static final String PREVIEW="preview";
    boolean preview() { return getIntent().getBooleanExtra(PREVIEW,false); }

    @Override public void onCreate(Bundle state) {
        super.onCreate(state);
        int percent = preview() ? House.of(this).threshold() : House.of(this).level.percent;
        LinearLayout page=column(this);
        page.setGravity(Gravity.CENTER_HORIZONTAL);
        page.setBackground(shape(this,WHITE,24));
        pad(page,22,22);
        ImageView plug=icon(this,R.drawable.charge,0);
        page.addView(plug,size(px(this,150),px(this,128)));
        gap(page,8);
        TextView title=fitted(this,percent+"%  请充电",21,36,ERROR);
        title.setGravity(Gravity.CENTER);
        page.addView(title,size(FULL,px(this,60)));
        gap(page,18);
        LinearLayout ok=row(this);
        ok.setGravity(Gravity.CENTER);
        ok.addView(icon(this,R.drawable.check,WHITE),size(px(this,40),px(this,40)));
        gap(ok,10);
        ok.addView(text(this,"知道了",24,WHITE,true));
        touch(ok,MINT,20,v -> finish());
        ok.setContentDescription("知道了，关闭充电提醒");
        page.addView(ok,size(FULL,px(this,76)));
        setContentView(page);
        Window w=getWindow();
        w.setBackgroundDrawable(new android.graphics.drawable.ColorDrawable(Color.TRANSPARENT));
        w.setLayout(Math.min(px(this,364),getResources().getDisplayMetrics().widthPixels-px(this,34)),AUTO);
        w.setDimAmount(.58f);
        setFinishOnTouchOutside(false);
    }
    @Override protected void onResume() {
        super.onResume();
        House house=House.of(this);
        if (!preview() && !house.level.low(house.threshold())) { finish(); return; }
        house.onAlert(this);
        Voice.say(this,"battery");
    }
    @Override protected void onDestroy() {
        House.of(this).left(this);
        super.onDestroy();
    }
}
