package cn.home.family;

import java.io.DataInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.util.Arrays;

import cn.home.family.Ink.Mask;
import cn.home.family.VisualFlow.Kind;
import cn.home.family.VisualFlow.Phase;
import cn.home.family.VisualFlow.Spacing;
import cn.home.family.VisualFlow.View;

/**
 * Portrait Reno5, 1080x2400. Read the raw display stream once, in order.
 * Only the title bar, composer controls and specifically gated menu fields
 * are decoded. All other bytes, including the conversation, pass through
 * a single reusable row. No bitmap, file, log or network feed is produced.
 */
final class RootVision {
    private final String title;
    private boolean verifiedChat; // One RootVision instance per dial attempt.
    private final int[][] pixels=new int[2400][];
    private final byte[] row=new byte[1080*4];
    private static final String CHANGED="未核对到完整微信备注，已停止操作";
    private static final String HEADER="没有识别到微信单聊标题栏";
    private static final String PLUS="没有核对到输入栏的加号，请收起键盘";
    private static final String OPEN_COMPOSER="没有核对到面板展开后的输入栏";
    private static final String GRID="没有核对到相册、拍摄和视频通话";
    private static final String CHOICES="没有同时识别到视频通话、语音通话和取消";
    private static final double WORD_MIN=.86, NAME_MIN=.88;

    RootVision(String name) {
        if(!CallFlow.validTitle(name))throw new IllegalArgumentException("微信备注无效");
        title=name;
    }

    View inspect(InputStream stream,int window,Phase phase) throws IOException {
        DataInputStream in=new DataInputStream(stream);
        try {
            if(Integer.reverseBytes(in.readInt())!=1080 || Integer.reverseBytes(in.readInt())!=2400
                    || Integer.reverseBytes(in.readInt())!=1)throw new IOException("微信画面规格不符");
            in.readInt(); // Android dataspace
            boolean heading=false,identity=false;
            Mask open=null;
            View found=View.missing(HEADER);
            for(int y=0;y<2400;y++){
                in.readFully(row);
                if(y>=125&&y<246){
                    read(y,0,1080);
                    if(y==245) {
                        heading=toolbar();
                        if(heading) {
                            Mask name=area(150,125,930,246);
                            try {
                                identity=name!=null&&Math.abs(name.cx()-540)<=76&&Math.abs(name.cy()-192)<21
                                        &&name.x>150&&name.x+name.w<930&&name.h<96&&name.y>125
                                        &&name.y+name.h<246&&Ink.matches(name,title,NAME_MIN);
                            } finally {if(name!=null)name.erase();}
                            found=identity?View.missing(phase==Phase.CHOICES?CHOICES:PLUS):View.mismatch(CHANGED);
                        }
                    }
                }
                if(!identity)continue;
                // Above the grid only the extreme right-hand composer control strip is considered.
                if(y>=1310&&y<1475) {
                    read(y,845,1080);
                    if(y==1474) {
                        open=composer(1310,1475);
                        if(open==null&&phase==Phase.PANEL)found=View.missing(OPEN_COMPOSER);
                    }
                }
                if(open!=null) {
                    int strip=open.cy();
                    if(phase==Phase.CHOICES) {
                        if(y>=1725&&y<2250)read(y,240,840);
                        if(y==2249)found=sheet(window);
                    } else {
                        if(y>=strip+170&&y<strip+450)read(y,45,805);
                        if(y==strip+449)found=grid(window,strip);
                    }
                } else if(phase==Phase.CHAT && y>=2080&&y<2250){
                    read(y,845,1080);
                    if(y==2249) {
                        Mask closed=composer(2080,2250);
                        if(closed!=null)found=View.target(Kind.PLUS,window,closed.cx(),closed.cy());
                    }
                }
            }
            // Consume the entire frame before ending the session, even on a lost toolbar.
            if(verifiedChat&&!heading)return View.mismatch("已离开微信单聊，停止拨号");
            if(identity)verifiedChat=true;
            return found;
        } finally {
            Arrays.fill(row,(byte)0);
            for(int[] stripe:pixels)if(stripe!=null)Arrays.fill(stripe,0);
        }
    }

    private void read(int y,int from,int to) {
        int[] line=pixels[y];
        if(line==null)line=pixels[y]=new int[1080];
        for(int x=from;x<to;x++)line[x]=row[x*4+1]&255;
    }
    private Mask area(int l,int t,int r,int b) {return Ink.extract(pixels,l,t,r,b);}

    private boolean toolbar() {
        Mask back=area(10,129,135,241);
        Mask dots=area(935,129,1060,241);
        if(back==null||dots==null || Math.abs(back.cy()-dots.cy())>9 || Math.abs(back.cy()-192)>15
                || Math.abs(back.cx()-68)>15 || Math.abs(dots.cx()-989)>15
                || back.w<23||back.w>39||back.h<45||back.h>65||dots.h<7||dots.h>14
                ||dots.w<48||dots.w>65)return false;
        // Left chevron and the three distinct compact marks at right.
        if(!hasInk(back,2,back.h/2,3)||!hasInk(back,back.w-4,3,3)
                ||!hasInk(back,back.w-4,back.h-4,3)||hasInk(back,back.w-5,back.h/2,3))return false;
        int runs=0;
        boolean last=false;
        for(int x=0;x<dots.w;x++) {
            boolean mark=dots.at(x,dots.h/2)>120;
            if(!last&&mark)runs++;
            last=mark;
        }
        return runs==3;
    }

    static boolean hasInk(Mask m,int x,int y,int radius) {
        for(int j=-radius;j<=radius;j++) for(int i=-radius;i<=radius;i++)
            if(m.at(x+i,y+j)>125)return true;
        return false;
    }
    private static boolean circle(Mask m) {
        if(m==null||m.w<66||m.w>81||Math.abs(m.w-m.h)>4)return false;
        int cx=m.w/2,cy=m.h/2;
        for(int i=0;i<12;i++) {
            double angle=i*Math.PI/6.0;
            int x=cx+(int)Math.round((cx-2)*Math.cos(angle));
            int y=cy+(int)Math.round((cy-2)*Math.sin(angle));
            if(!hasInk(m,x,y,2))return false;
        }
        return true;
    }
    static boolean plus(Mask m) {
        if(!circle(m))return false;
        int cx=m.w/2,cy=m.h/2;
        for(int i=-16;i<=16;i+=2) {
            if(!hasInk(m,cx+i,cy,1)||!hasInk(m,cx,cy+i,1))return false;
        }
        for(int x:new int[]{-12,12})for(int y:new int[]{-12,12})
            if(hasInk(m,cx+x,cy+y,3))return false;
        return true;
    }
    private Mask composer(int t,int b) {
        Mask more=area(958,t,1078,b);
        Mask face=area(846,t,954,b);
        if(!plus(more)||!circle(face)||Math.abs(face.cy()-more.cy())>4
                ||Math.abs(more.cx()-1015)>12||Math.abs(more.cx()-face.cx()-108)>10
                ||face.mass()<more.mass()*1.055||plus(face))return null;
        return more;
    }
    private View grid(int window,int y) {
        Mask[] words=new Mask[3],icons=new Mask[3];
        for(int i=0;i<3;i++){
            int cx=174+244*i;
            Mask icon=icons[i]=area(cx-82,y+177,cx+82,y+313);
            Mask word=words[i]=area(cx-117,y+324,cx+117,y+444);
            if(icon==null||word==null||Math.abs(icon.cx()-cx)>12||Math.abs(icon.cy()-y-244)>15
                    || Math.abs(word.cx()-cx)>10 || Math.abs(word.cy()-y-384)>15
                    || Math.abs(word.cx()-icon.cx())>9 || Math.abs(word.cy()-words[0].cy())>6
                    || icon.w<68||icon.w>104||icon.h<43||icon.h>87)return View.missing(GRID);
        }
        Mask camera=icons[2];
        if(camera.w<84 || camera.h>61 || camera.mass()<2750
                || !Ink.matches(words[2],"视频通话",WORD_MIN) || !Ink.matches(words[1],"拍摄",WORD_MIN)
                || (!Ink.matches(words[0],"相册",WORD_MIN)&&!Ink.matches(words[0],"照片",WORD_MIN)))
            return View.missing(GRID);
        return View.target(Kind.TILE,window,camera.cx(),camera.cy());
    }

    private View sheet(int window) {
        Mask video=area(408,1730,840,1855);
        Mask voice=area(408,1910,840,2040);
        Mask cancel=area(240,2120,840,2244);
        Mask cam=area(240,1730,406,1855);
        Mask mic=area(240,1910,406,2040);
        if(video==null || voice==null || cancel==null || cam==null || mic==null ||
                !RootScreen.videoCenter(video.cx(),video.cy()) || Math.abs(voice.cy()-1975)>19 || Math.abs(cancel.cy()-2181)>20 ||
                Math.abs(voice.cx()-571)>15 || Math.abs(cancel.cx()-540)>10 ||
                Math.abs(cam.cx()-365)>12 || Math.abs(mic.cx()-365)>12 ||
                Math.abs(cam.cy()-video.cy())>12 || Math.abs(mic.cy()-voice.cy())>12 ||
                !Ink.matches(video,"视频通话",WORD_MIN) || !Ink.matches(voice,"语音通话",WORD_MIN)
                || !Ink.matches(cancel,"取消",WORD_MIN))return View.missing(CHOICES);
        Spacing spacing = new Spacing(voice.cx()-video.cx(), voice.cy()-video.cy(), cancel.cy()-voice.cy());
        if(!spacing.valid())return View.missing(CHOICES);
        return new View(Kind.OPTIONS,window,video.cx(),video.cy(),spacing,"");
    }
}
