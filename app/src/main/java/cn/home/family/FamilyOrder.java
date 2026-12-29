package cn.home.family;

import android.view.*;
import android.widget.*;
import androidx.core.view.ViewCompat;
import java.util.ArrayList;
import java.util.List;
import static cn.home.family.Ui.*;

/** Drag within one list. Keep the rows in place until release so a gesture cannot hit a new button. */
final class FamilyOrder implements View.OnAttachStateChangeListener, ViewTreeObserver.OnWindowFocusChangeListener {
    private final ScrollView scroll;
    private final List<Family.Person> shown;
    private final Runnable redraw;
    private final ArrayList<View> rows=new ArrayList<>();
    private final int[] location=new int[2];
    private final Runnable autoScroll=this::scrollAtEdge;
    private View handle;
    private int from,to,startScroll;
    private float startY,y;
    private boolean dragging,moved;

    FamilyOrder(ScrollView scroll,List<Family.Person> shown,Runnable redraw) {
        this.scroll=scroll;
        this.shown=shown;
        this.redraw=redraw;
    }

    void bindHome(View card,View speaker) {
        if(shown.size()<2)return;
        int index=rows.size();
        rows.add(card);
        listen(speaker,index,false);
        actions(speaker,index);
    }

    void bindSetting(LinearLayout line,View name) {
        if(shown.size()<2)return;
        int index=rows.size();
        rows.add(line);
        line.setBackground(shape(line.getContext(),WHITE,12));
        line.setMotionEventSplittingEnabled(false);
        ((ViewGroup)line.getParent()).setMotionEventSplittingEnabled(false);
        listen(name,index,false);
        TextView grip=text(line.getContext(),"≡",26,SOFT,true);
        grip.setGravity(Gravity.CENTER);
        grip.setFocusable(true);
        grip.setContentDescription("拖动排序，"+shown.get(index).name());
        line.addView(grip,line.indexOfChild(name)+1,size(px(line.getContext(),48),px(line.getContext(),56)));
        listen(grip,index,true);
        actions(grip,index);
    }

    private void actions(View v,int i) {
        if(i>0)ViewCompat.addAccessibilityAction(v,"上移一位",(view,args)->move(i,i-1));
        if(i+1<shown.size())ViewCompat.addAccessibilityAction(v,"下移一位",(view,args)->move(i,i+1));
    }
    private boolean move(int source,int destination) {
        try { Family.move(scroll.getContext(),shown,source,destination); }
        catch(IllegalStateException ex) {
            message(scroll.getContext(),ex.getMessage());
            scroll.post(redraw);
            return false;
        }
        scroll.post(redraw);
        return true;
    }

    // The speaker keeps its native short click and ScrollView keeps ordinary swipes.
    private void listen(View v,int index,boolean direct) {
        if(!direct)v.setOnLongClickListener(view->{
            if(handle!=view)return false;
            begin();
            return true;
        });
        v.setOnTouchListener((view,event)->{
            int action=event.getActionMasked();
            if(action==MotionEvent.ACTION_DOWN) {
                if(handle!=null)reset();
                handle=view;
                from=to=index;
                startY=y=event.getRawY();
                if(direct)begin();
            } else if(handle==view) {
                if(action==MotionEvent.ACTION_MOVE && dragging) {
                    y=event.getRawY();
                    if(!moved && Math.abs(y-startY)<ViewConfiguration.get(view.getContext()).getScaledTouchSlop())
                        return direct;
                    moved=true;
                    preview();
                    scroll.removeCallbacks(autoScroll);
                    scroll.postOnAnimation(autoScroll);
                } else if(action==MotionEvent.ACTION_UP) {
                    if(dragging) {
                        y=event.getRawY();
                        preview();
                        if(from!=to)move(from,to);
                        else if(direct && !moved)view.performClick();
                    }
                    reset();
                } else if(action==MotionEvent.ACTION_CANCEL || action==MotionEvent.ACTION_POINTER_DOWN) {
                    view.cancelLongPress();
                    reset();
                }
            }
            return direct;
        });
    }
    private void begin() {
        dragging=true;
        moved=false;
        startScroll=scroll.getScrollY();
        scroll.requestDisallowInterceptTouchEvent(true);
        handle.addOnAttachStateChangeListener(this);
        scroll.getViewTreeObserver().addOnWindowFocusChangeListener(this);
        rows.get(from).setTranslationZ(px(scroll.getContext(),9));
    }
    private void reset() {
        if(dragging) {
            scroll.removeCallbacks(autoScroll);
            scroll.getViewTreeObserver().removeOnWindowFocusChangeListener(this);
            handle.removeOnAttachStateChangeListener(this);
            scroll.requestDisallowInterceptTouchEvent(false);
            rows.get(from).setTranslationZ(0);
            for(View row:rows)row.setTranslationY(0);
            dragging=false;
        }
        handle=null;
    }
    @Override public void onWindowFocusChanged(boolean focused) { if(!focused)reset(); }
    @Override public void onViewAttachedToWindow(View v) {}
    @Override public void onViewDetachedFromWindow(View v) { reset(); }

    private static int middle(View row) { return (row.getTop()+row.getBottom())/2; }
    private void preview() {
        View moving=rows.get(from);
        int last=rows.size()-1;
        float delta=y-startY+scroll.getScrollY()-startScroll;
        delta=Math.max(rows.get(0).getTop()-moving.getTop(),
                Math.min(rows.get(last).getBottom()-moving.getBottom(),delta));
        moving.setTranslationY(delta);
        to=from;
        if(delta>0)while(to<last && moving.getBottom()+delta>middle(rows.get(to+1)))to++;
        else while(to>0 && moving.getTop()+delta<middle(rows.get(to-1)))to--;
        int gap=rows.get(1).getTop()-rows.get(0).getBottom();
        int step=moving.getHeight()+gap;
        for(int i=0;i<=last;i++) {
            if(i!=from)rows.get(i).setTranslationY(
                    i<from && i>=to ? step : i>from && i<=to ? -step : 0);
        }
    }

    // Scroll only while there are more family rows to reveal, never into other settings.
    private void scrollAtEdge() {
        if(!dragging)return;
        scroll.getLocationOnScreen(location);
        int top=location[1]+scroll.getPaddingTop();
        int bottom=location[1]+scroll.getHeight()-scroll.getPaddingBottom();
        int zone=px(scroll.getContext(),52),step=px(scroll.getContext(),7);
        ((View)rows.get(0).getParent()).getLocationOnScreen(location);
        int dy=0;
        if(y<top+zone)dy=Math.max(-step,Math.min(0,location[1]+rows.get(0).getTop()-top));
        else if(y>bottom-zone)dy=Math.min(step,Math.max(0,location[1]+rows.get(rows.size()-1).getBottom()-bottom));
        int before=scroll.getScrollY();
        scroll.scrollBy(0,dy);
        if(scroll.getScrollY()!=before) {
            preview();
            scroll.postOnAnimation(autoScroll);
        }
    }
}
