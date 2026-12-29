package cn.home.family;

import android.app.*;
import android.graphics.Point;
import android.os.*;
import android.view.*;
import android.view.accessibility.AccessibilityNodeInfo;
import android.widget.*;
import java.util.*;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.*;
import org.junit.runner.RunWith;
import org.robolectric.*;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.annotation.Config;
import org.robolectric.shadows.ShadowAlertDialog;
import static org.junit.Assert.*;
import static org.robolectric.Shadows.shadowOf;

@RunWith(RobolectricTestRunner.class)
@Config(sdk={30,33},qualifiers="zh-rCN-w360dp-h800dp-xhdpi")
public class FamilyOrderTest {
    private House app;
    private final List<Family.Person> people=new ArrayList<>();
    private long downTime;

    @Before public void setUp() throws Exception {
        app=(House)RuntimeEnvironment.getApplication();
        app.prefs().edit().clear().commit();
        addUntil(3);
    }
    private void addUntil(int count) throws Exception {
        while(people.size()<count) {
            int i=people.size()+1;
            Family.Person p=new Family.Person("local-"+i,"家人"+i,"称呼"+i,UUID.randomUUID().toString());
            Family.put(app,p);
            short[] pcm=new short[1200];
            pcm[20]=(short)i;
            NameAudio.store(app,p,pcm);
            people.add(p);
        }
    }

    @Test public void moveKeepsShortcutNamesPicturesAndRecordingsAndRejectsStaleRows() throws Exception {
        Family.move(app,people,0,2);
        List<Family.Person> next=List.of(people.get(1),people.get(2),people.get(0));
        assertEquals(next,Family.all(app));
        assertThrows(IllegalStateException.class,()->Family.move(app,people,1,0));
        assertEquals(next,Family.all(app));
        Family.move(app,next,2,1);
        assertEquals(List.of(people.get(1),people.get(0),people.get(2)),Family.all(app));
        for(int i=0;i<3;i++)assertEquals(i+1,NameAudio.read(app,people.get(i))[20]);
        List<Family.Person> before=Family.all(app);
        Family.remove(app,people.get(1));
        assertThrows(IllegalStateException.class,()->Family.move(app,before,0,1));
        assertEquals(List.of(people.get(0),people.get(2)),Family.all(app));
    }

    private static void idle(long ms) {
        shadowOf(Looper.getMainLooper()).idleFor(ms,TimeUnit.MILLISECONDS);
    }
    private static View find(View v,String label) {
        if(label.equals(v.getContentDescription()))return v;
        if(v instanceof ViewGroup group)for(int i=0;i<group.getChildCount();i++) {
            View child=find(group.getChildAt(i),label);
            if(child!=null)return child;
        }
        return null;
    }
    private static View by(Activity activity,String description) {
        View result=find(activity.getWindow().getDecorView(),description);
        assertNotNull(description,result);
        return result;
    }
    private static Point center(View view) {
        int[] xy=new int[2];
        view.getLocationOnScreen(xy);
        return new Point(xy[0]+view.getWidth()/2,xy[1]+view.getHeight()/2);
    }
    private static ScrollView scroll(Activity a) {
        ViewGroup content=a.findViewById(android.R.id.content);
        return (ScrollView)content.getChildAt(0);
    }
    private void touch(Activity a,int action,Point point) {
        if(action==MotionEvent.ACTION_DOWN)downTime=SystemClock.uptimeMillis();
        MotionEvent event=MotionEvent.obtain(downTime,SystemClock.uptimeMillis(),action,point.x,point.y,0);
        try { a.dispatchTouchEvent(event); }
        finally { event.recycle(); }
    }
    private void hold(Activity a,View speaker) {
        touch(a,MotionEvent.ACTION_DOWN,center(speaker));
        idle(ViewConfiguration.getLongPressTimeout()+100);
        assertTrue(((View)speaker.getParent()).getTranslationZ()>0);
    }

    @Test public void shortTapReadsButDragOverVideoOnlySortsOnReleaseAndSurvivesRecreation() {
        try(ActivityController<HomeActivity> controller=Robolectric.buildActivity(HomeActivity.class).setup()) {
            HomeActivity a=controller.get();
            idle(80);
            scroll(a).fullScroll(View.FOCUS_DOWN);
            idle(400);
            View speaker=by(a,"播报桌面备注，称呼1");
            View video=by(a,"给称呼3打微信视频");
            AtomicInteger reads=new AtomicInteger(),calls=new AtomicInteger();
            speaker.setOnClickListener(v->reads.incrementAndGet());
            for(Family.Person p:people)
                by(a,"给"+p.name()+"打微信视频").setOnClickListener(v->calls.incrementAndGet());
            Point first=center(speaker),last=center(video);
            touch(a,MotionEvent.ACTION_DOWN,first);
            touch(a,MotionEvent.ACTION_UP,first);
            idle(150);
            assertEquals(1,reads.get());
            hold(a,speaker);
            touch(a,MotionEvent.ACTION_MOVE,last);
            assertTrue(((View)video.getParent()).getTranslationY()<0);
            assertEquals(people,Family.all(app));
            touch(a,MotionEvent.ACTION_UP,last);
            idle(120);
            assertEquals(List.of(people.get(1),people.get(2),people.get(0)),Family.all(app));
            assertEquals(1,reads.get());
            assertEquals(0,calls.get());
            controller.recreate();
            idle(100);
            assertTrue(center(by(controller.get(),"播报桌面备注，称呼1")).y>
                    center(by(controller.get(),"播报桌面备注，称呼3")).y);
        }
    }

    @Test public void cancellationAndFocusLossUndoPreviewWithoutSaving() {
        try(ActivityController<HomeActivity> controller=Robolectric.buildActivity(HomeActivity.class).setup()) {
            HomeActivity a=controller.get();
            idle(80);
            View speaker=by(a,"播报桌面备注，称呼1");
            View row=(View)speaker.getParent();
            Point next=center(by(a,"播报桌面备注，称呼2"));
            hold(a,speaker);
            touch(a,MotionEvent.ACTION_MOVE,next);
            assertTrue(row.getTranslationY()>0);
            touch(a,MotionEvent.ACTION_CANCEL,next);
            assertEquals(0f,row.getTranslationY(),0f);
            assertEquals(0f,row.getTranslationZ(),0f);
            hold(a,speaker);
            touch(a,MotionEvent.ACTION_MOVE,next);
            controller.windowFocusChanged(false);
            touch(a,MotionEvent.ACTION_UP,next);
            idle(60);
            assertEquals(0f,row.getTranslationY(),0f);
            assertEquals(people,Family.all(app));
        }
    }

    @Test public void holdingAtBottomRevealsRowsAndStopsAtEndOfFamilyList() throws Exception {
        addUntil(8);
        try(ActivityController<HomeActivity> controller=Robolectric.buildActivity(HomeActivity.class).setup()) {
            HomeActivity a=controller.get();
            idle(80);
            View speaker=by(a,"播报桌面备注，称呼1");
            ScrollView page=scroll(a);
            Point edge=new Point(center(speaker).x,page.getHeight()-page.getPaddingBottom()-8);
            hold(a,speaker);
            touch(a,MotionEvent.ACTION_MOVE,edge);
            idle(3600);
            assertTrue(page.getScrollY()>0);
            assertEquals(people,Family.all(app));
            touch(a,MotionEvent.ACTION_UP,edge);
            idle(100);
            assertEquals(people.get(0),Family.all(app).get(7));
        }
    }

    @Test public void movingBeforeTheLongPressScrollsWithoutChangingOrder() throws Exception {
        addUntil(5);
        try(ActivityController<HomeActivity> controller=Robolectric.buildActivity(HomeActivity.class).setup()) {
            HomeActivity a=controller.get();
            idle(80);
            View speaker=by(a,"播报桌面备注，称呼1");
            Point start=center(speaker),middle=new Point(start.x,start.y-140),end=new Point(start.x,start.y-280);
            touch(a,MotionEvent.ACTION_DOWN,start);
            idle(35);
            touch(a,MotionEvent.ACTION_MOVE,middle);
            idle(35);
            touch(a,MotionEvent.ACTION_MOVE,end);
            touch(a,MotionEvent.ACTION_UP,end);
            idle(80);
            assertTrue(scroll(a).getScrollY()>0);
            assertEquals(people,Family.all(app));
            assertEquals(0f,((View)speaker.getParent()).getTranslationZ(),0f);
        }
    }

    @Test public void secondFingerOnVideoDuringDragCannotDialOrSave() {
        try(ActivityController<HomeActivity> controller=Robolectric.buildActivity(HomeActivity.class).setup()) {
            HomeActivity a=controller.get();
            idle(80);
            View speaker=by(a,"播报桌面备注，称呼1");
            View video=by(a,"给称呼2打微信视频");
            AtomicInteger calls=new AtomicInteger();
            for(Family.Person p:people)
                by(a,"给"+p.name()+"打微信视频").setOnClickListener(v->calls.incrementAndGet());
            Point second=center(video),end=new Point(center(speaker).x,second.y);
            hold(a,speaker);
            touch(a,MotionEvent.ACTION_MOVE,end);
            MotionEvent.PointerProperties[] ids=new MotionEvent.PointerProperties[2];
            MotionEvent.PointerCoords[] points=new MotionEvent.PointerCoords[2];
            for(int i=0;i<2;i++) {
                ids[i]=new MotionEvent.PointerProperties();
                ids[i].id=i;
                ids[i].toolType=MotionEvent.TOOL_TYPE_FINGER;
                points[i]=new MotionEvent.PointerCoords();
                points[i].x=i==0?end.x:second.x;
                points[i].y=end.y;
                points[i].pressure=1;
            }
            for(int action:new int[]{MotionEvent.ACTION_POINTER_DOWN,MotionEvent.ACTION_POINTER_UP}) {
                MotionEvent e=MotionEvent.obtain(downTime,SystemClock.uptimeMillis(),
                        action|(1<<MotionEvent.ACTION_POINTER_INDEX_SHIFT),2,ids,points,
                        0,0,1,1,0,0,InputDevice.SOURCE_TOUCHSCREEN,0);
                try { a.dispatchTouchEvent(e); }
                finally { e.recycle(); }
            }
            touch(a,MotionEvent.ACTION_UP,end);
            idle(100);
            assertEquals(people,Family.all(app));
            assertEquals(0,calls.get());
        }
    }

    @Test public void settingsGripReordersImmediatelyAndOffersOnlyAvailableDirections() throws Exception {
        Gate.save(app,"275842".toCharArray());
        try(ActivityController<FamilySettings> controller=Robolectric.buildActivity(FamilySettings.class).setup()) {
            FamilySettings activity=controller.get();
            AlertDialog dialog=ShadowAlertDialog.getLatestAlertDialog();
            ((EditText)dialog.getCurrentFocus()).setText("275842");
            dialog.getButton(AlertDialog.BUTTON_POSITIVE).performClick();
            Gate.IO.submit(()->{}).get();
            idle(80);
            View last=by(activity,"拖动排序，称呼3");
            Point first=center(by(activity,"拖动排序，称呼1"));
            touch(activity,MotionEvent.ACTION_DOWN,center(last));
            touch(activity,MotionEvent.ACTION_MOVE,first);
            touch(activity,MotionEvent.ACTION_UP,first);
            idle(100);
            assertEquals(List.of(people.get(2),people.get(0),people.get(1)),Family.all(app));
            View moved=by(activity,"拖动排序，称呼3");
            AccessibilityNodeInfo node=moved.createAccessibilityNodeInfo();
            assertFalse(node.getActionList().stream().anyMatch(a->"上移一位".equals(a.getLabel())));
            int down=node.getActionList().stream().filter(a->"下移一位".equals(a.getLabel()))
                    .findFirst().orElseThrow().getId();
            assertTrue(moved.performAccessibilityAction(down,null));
            idle(80);
            assertEquals(List.of(people.get(0),people.get(2),people.get(1)),Family.all(app));
        }
    }
}
