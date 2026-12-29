package cn.home.family;

import static org.junit.Assert.*;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Path;

import cn.home.family.VisualFlow.Kind;
import cn.home.family.VisualFlow.Phase;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.Arrays;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.GraphicsMode;

/** Draw artificial controls with the Android renderer. No user images or system input. */
@RunWith(RobolectricTestRunner.class)
@Config(sdk=33,qualifiers="zh-rCN-w360dp-h800dp-xxhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
public class RootVisionTest {
    private static final String TITLE="家人甲";
    private final RootVision vision=new RootVision(TITLE);
    private static final int W=1080,H=2400;

    private static class Scene {
        final Bitmap image=Bitmap.createBitmap(W,H,Bitmap.Config.ARGB_8888);
        final Canvas canvas=new Canvas(image);
        final Paint ink=new Paint(Paint.ANTI_ALIAS_FLAG);
        Scene(String title){
            canvas.drawColor(Color.rgb(237,237,237));
            ink.setColor(Color.BLACK);
            ink.setStyle(Paint.Style.STROKE);
            ink.setStrokeWidth(5);
            Path back=new Path();
            back.moveTo(80,166);back.lineTo(55,191);back.lineTo(80,216);
            canvas.drawPath(back,ink);
            ink.setStyle(Paint.Style.FILL);
            for(int x:new int[]{967,989,1012})canvas.drawCircle(x,193,5,ink);
            label(title,540,192,56);
        }
        void label(String name,int x,int y,int size){
            ink.setColor(Color.BLACK);
            ink.setStyle(Paint.Style.FILL);
            ink.setTextSize(size);
            ink.setTextAlign(Paint.Align.CENTER);
            android.graphics.Rect b=new android.graphics.Rect();
            ink.getTextBounds(name,0,name.length(),b);
            canvas.drawText(name,x,y-b.centerY(),ink);
        }
        void controls(int y,boolean cross) {
            ink.setStyle(Paint.Style.STROKE);
            ink.setStrokeWidth(5);
            ink.setColor(Color.BLACK);
            canvas.drawCircle(1015,y,34,ink);
            canvas.drawCircle(907,y,34,ink);
            canvas.drawLine(994,y,1036,y,ink);
            if(cross)canvas.drawLine(1015,y-21,1015,y+21,ink);
            ink.setStyle(Paint.Style.FILL);
            canvas.drawCircle(893,y-8,7,ink);
            canvas.drawCircle(921,y-8,7,ink);
            canvas.drawRect(887,y+7,927,y+18,ink);
        }
        void panel(String third) {
            panel("相册","拍摄",third);
        }
        void panel(String first,String second,String third) {
            controls(1390,true);
            String[] labels={first,second,third};
            for(int i=0;i<3;i++){
                int x=174+i*244;
                int w=i==2?46:40,h=i==2?25:33;
                canvas.drawRect(x-w,1634-h,x+w,1634+h,ink);
                label(labels[i],x,1774,52);
            }
        }
        void choices(String first,String second,String last) {
            controls(1390,true);
            canvas.drawColor(0x99000000);
            ink.setColor(Color.WHITE);
            canvas.drawRect(0,1705,W,2260,ink);
            ink.setColor(Color.BLACK);
            canvas.drawRect(338,1771,394,1821,ink);
            canvas.drawRect(342,1951,389,1999,ink);
            if(first!=null)label(first,571,1796,74);
            if(second!=null)label(second,571,1975,74);
            if(last!=null)label(last,540,2181,74);
        }
        ByteArrayInputStream stream(){
            ByteBuffer buf=ByteBuffer.allocate(W*H*4+16).order(ByteOrder.LITTLE_ENDIAN);
            buf.putInt(W).putInt(H).putInt(1).putInt(1);
            image.copyPixelsToBuffer(buf);
            image.recycle();
            return new ByteArrayInputStream(buf.array());
        }
    }

    @Test public void matchesOnlyAChatWithACircleAndCross() throws IOException{
        Scene good=new Scene(TITLE);
        good.controls(2171,true);
        var v=vision.inspect(good.stream(),12,Phase.CHAT);
        assertEquals(v.reason(),Kind.PLUS,v.kind());
        assertTrue(Math.abs(v.x()-1015)<3&&Math.abs(v.y()-2171)<3);
        Scene minus=new Scene(TITLE);
        minus.controls(2171,false);
        assertEquals(Kind.WAIT,vision.inspect(minus.stream(),12,Phase.CHAT).kind());
    }
    @Test public void waitOnlyBeforeTheFirstVerifiedChatNotAfterLeavingIt() throws IOException{
        Scene loading=new Scene(TITLE);
        loading.canvas.drawColor(Color.WHITE);
        assertEquals(Kind.WAIT,vision.inspect(loading.stream(),12,Phase.CHAT).kind());
        Scene chat=new Scene(TITLE);
        chat.controls(2171,true);
        assertEquals(Kind.PLUS,vision.inspect(chat.stream(),12,Phase.CHAT).kind());
        Scene left=new Scene(TITLE);
        left.canvas.drawColor(Color.WHITE);
        left.controls(2171,true);
        var frame=left.stream();
        var result=vision.inspect(frame,12,Phase.CHAT);
        assertEquals(Kind.MISMATCH,result.kind());
        assertEquals("已离开微信单聊，停止拨号",result.reason());
        assertEquals(0,frame.available());
    }
    @Test public void differentNameOrExtraGlyphStopsBeforeMenu() throws IOException{
        for(String other:new String[]{"家人乙","家人甲一","家人甲(3)","家人由"}){
            Scene wrong=new Scene(other);
            wrong.controls(2171,true);
            wrong.label(TITLE,540,1090,56); // body must not be used as the toolbar
            assertEquals(other,Kind.MISMATCH,vision.inspect(wrong.stream(),12,Phase.CHAT).kind());
        }
    }
    @Test public void shortAndLongTitlesAreRecheckedEvenAfterMatchingThePanel() throws IOException{
        for(String title:new String[]{"小甲","测试用家人甲"}) {
            RootVision attempt=new RootVision(title);
            Scene chat=new Scene(title);
            chat.controls(2171,true);
            assertEquals(title,Kind.PLUS,attempt.inspect(chat.stream(),12,Phase.CHAT).kind());
            Scene panel=new Scene(title);
            panel.panel("视频通话");
            assertEquals(title,Kind.TILE,attempt.inspect(panel.stream(),12,Phase.PANEL).kind());

            Scene changed=new Scene(title.replace('甲','由'));
            changed.choices("视频通话","语音通话","取消");
            var result=attempt.inspect(changed.stream(),20,Phase.CHOICES);
            assertEquals(title,Kind.MISMATCH,result.kind());
            assertEquals("未核对到完整微信备注，已停止操作",result.reason());
            assertEquals(0,result.x());
            assertEquals(0,result.y());
        }
    }
    @Test public void closedComposerAfterExpansionReportsTheMissingPanel() throws IOException{
        Scene chat=new Scene(TITLE);
        chat.controls(2171,true);
        assertEquals(Kind.PLUS,vision.inspect(chat.stream(),12,Phase.CHAT).kind());
        Scene closed=new Scene(TITLE);
        closed.controls(2171,true);
        var result=vision.inspect(closed.stream(),12,Phase.PANEL);
        assertEquals(Kind.WAIT,result.kind());
        assertEquals("没有核对到面板展开后的输入栏",result.reason());
        assertEquals(0,result.x());
        assertEquals(0,result.y());
    }
    @Test public void verifiesAllGridLabelsBeforeSelectingTheCamera() throws IOException{
        Scene scene=new Scene(TITLE);
        scene.panel("视频通话");
        var v=vision.inspect(scene.stream(),12,Phase.PANEL);
        assertEquals(v.reason(),Kind.TILE,v.kind());
        assertTrue(Math.abs(v.x()-662)<3&&Math.abs(v.y()-1634)<3);
        Scene alternate=new Scene(TITLE);
        alternate.panel("照片","拍摄","视频通话");
        assertEquals(Kind.TILE,vision.inspect(alternate.stream(),12,Phase.PANEL).kind());
        for(String[] labels:new String[][]{
                {"文件","拍摄","视频通话"},{"相册","拍照","视频通话"},{"相册","拍摄","多人通话"}}) {
            Scene wrong=new Scene(TITLE);
            wrong.panel(labels[0],labels[1],labels[2]);
            var result=vision.inspect(wrong.stream(),12,Phase.PANEL);
            assertEquals(Kind.WAIT,result.kind());
            assertEquals("没有核对到相册、拍摄和视频通话",result.reason());
            assertEquals(0,result.x());
            assertEquals(0,result.y());
        }
    }
    @Test public void dimmedSheetRequiresBothChoicesAndCancel() throws IOException{
        for(boolean voice:new boolean[]{false,true})for(boolean cancel:new boolean[]{false,true}){
            Scene scene=new Scene(TITLE);
            scene.choices("视频通话",voice?"语音通话":null,cancel?"取消":null);
            var v=vision.inspect(scene.stream(),20,Phase.CHOICES);
            assertEquals(v.reason(),voice&&cancel?Kind.OPTIONS:Kind.WAIT,v.kind());
            if(voice&&cancel) {
                assertTrue(Math.abs(v.x()-571)<3&&Math.abs(v.y()-1796)<3);
                assertTrue(v.spacing().valid());
                assertTrue(RootScreen.allowed(v.x(),v.y(),true,false));
                assertFalse(RootScreen.allowed(571,1975,true,false));
                assertFalse(RootScreen.allowed(v.x(),v.y(),true,true));
            }
        }
    }
    @Test public void missingVideoReversedRowsAndDuplicatesNeverYieldATarget() throws IOException {
        for(String[] rows:new String[][]{
                {null,"语音通话","取消"}, {"语音通话","视频通话","取消"},
                {"视频通话","视频通话","取消"}, {"语音通话","语音通话","取消"},
                {"视频通话","取消","语音通话"}}) {
            Scene scene=new Scene(TITLE);
            scene.choices(rows[0],rows[1],rows[2]);
            var v=vision.inspect(scene.stream(),20,Phase.CHOICES);
            assertEquals(Kind.WAIT,v.kind());
            assertEquals(0,v.x());
            assertEquals(0,v.y());
        }
    }
    @Test public void badHeaderAndTruncatedStreamNeverYieldCoordinates(){
        assertThrows(IOException.class,()->vision.inspect(new ByteArrayInputStream(new byte[16]),2,Phase.CHAT));
        byte[] partial=ByteBuffer.allocate(1100000).order(ByteOrder.LITTLE_ENDIAN)
                .putInt(W).putInt(H).putInt(1).putInt(1).array();
        assertThrows(IOException.class,()->vision.inspect(new ByteArrayInputStream(partial),2,Phase.CHAT));
    }
    @Test public void onlyBlankRowsAreRetainedAfterRecognition() throws Exception{
        Scene scene=new Scene(TITLE);
        scene.controls(2171,true);
        vision.inspect(scene.stream(),12,Phase.CHAT);
        var buffers=RootVision.class.getDeclaredField("pixels");
        buffers.setAccessible(true);
        int[][] rows=(int[][])buffers.get(vision);
        for(int y=0;y<H;y++){
            if(y>250&&y<1310)assertNull(rows[y]);
            if(rows[y]!=null)assertTrue(Arrays.stream(rows[y]).allMatch(v->v==0));
        }
        var field=RootVision.class.getDeclaredField("row");
        field.setAccessible(true);
        assertArrayEquals(new byte[W*4],(byte[])field.get(vision));
    }
}
