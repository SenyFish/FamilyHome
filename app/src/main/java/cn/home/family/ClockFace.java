package cn.home.family;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.view.View;
import java.time.LocalTime;

final class ClockFace extends View {
    private final Paint pen = new Paint(Paint.ANTI_ALIAS_FLAG);
    private LocalTime time = LocalTime.now();
    ClockFace(Context c) {
        super(c);
        setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
        pen.setStrokeCap(Paint.Cap.ROUND);
    }
    void setTime(LocalTime value) {
        time=value;
        invalidate();
    }
    @Override protected void onDraw(Canvas c) {
        float unit = Math.min(getWidth(), getHeight()) / 100f;
        c.translate(getWidth()/2f,getHeight()/2f);
        c.scale(unit,unit);
        pen.setColor(Ui.NAVY);
        c.drawCircle(0,0,49,pen);
        pen.setColor(0xfffffcf0);
        c.drawCircle(0,0,42,pen);
        pen.setColor(Ui.NAVY);
        for (int i=0;i<12;i++) {
            pen.setStrokeWidth(i%3==0?4f:2.5f);
            c.drawLine(0,-36,0,i%3==0?-31:-35,pen);
            c.rotate(30);
        }
        c.save();
        c.rotate((time.getHour()%12)*30 + time.getMinute()*.5f);
        pen.setStrokeWidth(8);
        c.drawLine(0,0,0,-19,pen);
        c.restore();
        c.rotate(time.getMinute()*6);
        pen.setStrokeWidth(5);
        c.drawLine(0,0,0,-27,pen);
        pen.setColor(0xffd24331);
        c.drawCircle(0,0,5,pen);
    }
}
