package cn.home.family;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.RectF;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.ScaleGestureDetector;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.SeekBar;
import java.util.function.Consumer;
import static cn.home.family.Ui.*;

/** Square photo editor. The normalized source square is the only committed region. */
final class AvatarEditor extends View {
    private final Bitmap image;
    private final Paint paint=new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
    private final ScaleGestureDetector pinch;
    private final Crop source;
    private final SeekBar zoom;
    private float lastX,lastY;
    private boolean moved;

    static final class Crop {
        final int width,height;
        float x,y,span;
        Crop(int w,int h) {
            if(w<=0||h<=0)throw new IllegalArgumentException("无法读取照片尺寸");
            width=w;height=h;
            reset();
        }
        void reset(){
            span=Math.min(width,height);
            x=(width-span)/2;
            y=(height-span)/2;
        }
        void bounds() {
            x=Math.max(0,Math.min(x,width-span));
            y=Math.max(0,Math.min(y,height-span));
        }
        float factor() {return Math.min(width,height)/span;}
        void zoom(float factor,float anchorX,float anchorY) {
            float next=Math.min(width,height)/Math.max(1f,Math.min(factor,3f));
            x+=(span-next)*anchorX;
            y+=(span-next)*anchorY;
            span=next;
            bounds();
        }
        void drag(float dx,float dy) {
            x-=dx*span;y-=dy*span;
            bounds();
        }
        void draw(Bitmap bitmap,Canvas canvas,int side,Paint p) {
            float scale=side/span;
            canvas.drawBitmap(bitmap,null,new RectF(-x*scale,-y*scale,(width-x)*scale,(height-y)*scale),p);
        }
    }

    AvatarEditor(Context c,Bitmap bitmap,SeekBar zoom) {
        super(c);
        image=bitmap;
        source=new Crop(image.getWidth(),image.getHeight());
        this.zoom=zoom;
        setContentDescription("拖动照片调整头像位置");
        setClickable(true);
        pinch=new ScaleGestureDetector(c,new ScaleGestureDetector.SimpleOnScaleGestureListener(){
            @Override public boolean onScale(ScaleGestureDetector scale){
                float width=Math.max(1,getWidth());
                source.zoom(source.factor()*scale.getScaleFactor(),scale.getFocusX()/width,scale.getFocusY()/width);
                zoom.setProgress(Math.round((source.factor()-1)*100));
                invalidate();return true;
            }
        });
        zoom.setContentDescription("缩放照片");
        zoom.setMax(200);
        zoom.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener(){
            @Override public void onProgressChanged(SeekBar bar,int value,boolean user) {
                if(user) {
                    source.zoom(1f+value/100f,.5f,.5f);
                    invalidate();
                }
            }
            @Override public void onStartTrackingTouch(SeekBar b) {}
            @Override public void onStopTrackingTouch(SeekBar b) {}
        });
    }
    @Override protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        source.draw(image,canvas,getWidth(),paint);
    }
    @Override public boolean onTouchEvent(MotionEvent e) {
        pinch.onTouchEvent(e);
        float x=e.getX(),y=e.getY();
        switch(e.getActionMasked()) {
            case MotionEvent.ACTION_DOWN -> {
                moved=false;
                getParent().requestDisallowInterceptTouchEvent(true);
            }
            case MotionEvent.ACTION_POINTER_DOWN -> moved=true;
            case MotionEvent.ACTION_MOVE -> {
                if(e.getPointerCount()==1&&!pinch.isInProgress()){
                    float size=Math.max(1,getWidth());
                    source.drag((x-lastX)/size,(y-lastY)/size);
                    invalidate();
                }
                moved=true;
            }
            case MotionEvent.ACTION_POINTER_UP -> {
                int i=e.getActionIndex()==0?1:0;
                x=e.getX(i);y=e.getY(i);
            }
            case MotionEvent.ACTION_UP,MotionEvent.ACTION_CANCEL -> {
                getParent().requestDisallowInterceptTouchEvent(false);
                if(!moved&&e.getActionMasked()==MotionEvent.ACTION_UP)performClick();
            }
            default -> { }
        }
        lastX=x;lastY=y;
        return true;
    }
    @Override public boolean performClick(){super.performClick();return true;}
    Bitmap square(){
        Bitmap result=Bitmap.createBitmap(384,384,Bitmap.Config.ARGB_8888);
        source.draw(image,new Canvas(result),384,paint);
        return result;
    }
    static AlertDialog show(Activity activity,Bitmap image,Consumer<Bitmap> save){
        LinearLayout content=column(activity);
        content.setGravity(Gravity.CENTER_HORIZONTAL);
        pad(content,14,12);
        int w=activity.getResources().getConfiguration().screenWidthDp;
        int h=activity.getResources().getConfiguration().screenHeightDp;
        int side=px(activity,Math.max(112,Math.min(316,Math.min(w-98,(int)(h*.50f)))));
        SeekBar bar=new SeekBar(activity);
        AvatarEditor crop=new AvatarEditor(activity,image,bar);
        crop.setBackgroundColor(Color.BLACK);
        content.addView(crop,size(side,side));
        gap(content,12);
        content.addView(bar,size(FULL,px(activity,44)));
        ScrollView body=new ScrollView(activity);
        body.addView(content);
        AlertDialog dialog=new AlertDialog.Builder(activity).setTitle("调整头像").setView(body)
                .setNegativeButton("取消",null).setNeutralButton("还原",null)
                .setPositiveButton("保存头像",(d,i)->save.accept(crop.square())).create();
        dialog.show();
        dialog.getButton(AlertDialog.BUTTON_NEUTRAL).setOnClickListener(v->{
            crop.source.reset();bar.setProgress(0);crop.invalidate();
        });
        return dialog;
    }
}
