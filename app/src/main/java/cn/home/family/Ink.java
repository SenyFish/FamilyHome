package cn.home.family;

import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Typeface;

import java.util.Arrays;

/** Compare a known, complete label to system-rendered glyphs. No text extraction or OCR service. */
final class Ink {
    private Ink() {}

    static final class Mask {
        final int x,y,w,h;
        final byte[] a;
        Mask(int x,int y,int w,int h,byte[] a) {
            this.x=x;this.y=y;this.w=w;this.h=h;this.a=a;
        }
        int cx() {return x+w/2;}
        int cy() {return y+h/2;}
        int at(int dx,int dy) { return dx>=0 && dx<w && dy>=0 && dy<h ? a[dy*w+dx]&255 : 0; }
        int mass() {int n=0;for(byte v:a) if((v&255)>=128)n++;return n;}
        void erase() {Arrays.fill(a,(byte)0);}
    }

    // A single field on a flat toolbar, grid or sheet. Ignore anti-aliasing at its outer edge.
    static Mask extract(int[][] rows,int l,int t,int r,int b) {
        return extract(rows,null,l,t,r,b);
    }

    // Screen fields are separate grayscale rows. A rendered word occupies one packed
    // bitmap from (0,0) to (r,b). Read its blue channel without copying it into rows.
    private static Mask extract(int[][] rows,int[] bitmap,int l,int t,int r,int b) {
        int stride=bitmap==null?0:r;
        int[] counts=new int[256];
        for(int y=t;y<b;y++) {
            int[] line=bitmap==null?rows[y]:bitmap;
            int offset=y*stride;
            for(int x=l;x<r;x++)counts[line[offset+x]&255]++;
        }
        int paper=0;
        for(int i=1;i<256;i++) if(counts[i]>counts[paper])paper=i;
        int low=0,high=255;
        while(low<255&&counts[low]<3)low++;
        while(high>0&&counts[high]<3)high--;
        int direction=paper-low>=high-paper?-1:1;
        int delta=Math.max(paper-low,high-paper);
        if(delta<32)return null;
        int limit=Math.max(10,delta*32/100);
        int x1=r,y1=b,x2=l-1,y2=t-1;
        for(int y=t;y<b;y++) {
            int[] line=bitmap==null?rows[y]:bitmap;
            int offset=y*stride;
            for(int x=l;x<r;x++) {
                if(direction*((line[offset+x]&255)-paper)<limit) continue;
                x1=Math.min(x1,x);x2=Math.max(x2,x);y1=Math.min(y1,y);y2=Math.max(y2,y);
            }
        }
        if(x2<x1||y2<y1)return null;
        int w=x2-x1+1,h=y2-y1+1;
        byte[] pixels=new byte[w*h];
        for(int y=0;y<h;y++){
            int[] line=bitmap==null?rows[y+y1]:bitmap;
            int offset=(y+y1)*stride+x1;
            for(int x=0;x<w;x++){
                int c=255*direction*((line[offset+x]&255)-paper)/delta;
                pixels[y*w+x]=(byte)Math.min(255,Math.max(0,c));
            }
        }
        return new Mask(x1,y1,w,h,pixels);
    }

    private static Mask render(Paint paint,String word) {
        int width=(int)Math.ceil(paint.measureText(word))+24;
        int height=(int)Math.ceil(paint.getTextSize()*2)+24;
        Bitmap bitmap=Bitmap.createBitmap(width,height,Bitmap.Config.ARGB_8888);
        try {
            Canvas canvas=new Canvas(bitmap);
            canvas.drawColor(Color.WHITE);
            canvas.drawText(word,12,12-paint.ascent(),paint);
            int[] pixels=new int[height*width];
            try {
                bitmap.getPixels(pixels,0,width,0,0,width,height);
                return extract(null,pixels,0,0,width,height);
            } finally {Arrays.fill(pixels,0);}
        } finally {bitmap.recycle();}
    }

    private static double compare(Mask seen,Mask ref,int pieces) {
        if(ref==null || Math.abs(seen.w-ref.w)>Math.max(3,seen.w/25)
                || Math.abs(seen.h-ref.h)>Math.max(3,seen.h/14)) return 0;
        int[] sum=new int[pieces],diff=new int[pieces];
        for(int y=0;y<seen.h;y++){
            int ry=(2*y+1)*ref.h/(2*seen.h);
            for(int x=0;x<seen.w;x++){
                int p=x*pieces/seen.w;
                int left=seen.at(x,y);
                int right=ref.at((2*x+1)*ref.w/(2*seen.w),ry);
                sum[p]+=left+right;diff[p]+=Math.abs(left-right);
            }
        }
        double worst=1;
        int all=0,error=0;
        for(int k=0;k<pieces;k++) {
            if(sum[k]>255*8)worst=Math.min(worst,1.0-(double)diff[k]/sum[k]);
            all+=sum[k]; error+=diff[k];
        }
        return all==0 ? 0 : Math.min(worst+.035,1.0-(double)error/all);
    }

    static boolean matches(Mask seen,String word,double minimum) {
        if(seen==null||seen.w<8||seen.h<12||seen.h>108||word.isEmpty()||word.length()>48)return false;
        Paint paint=new Paint(Paint.ANTI_ALIAS_FLAG);
        paint.setColor(Color.BLACK);
        int parts=word.codePointCount(0,word.length());
        for(int mode=0;mode<4;mode++){
            paint.setTypeface(switch(mode){
                case 1 -> Typeface.create("sans-serif-medium", Typeface.NORMAL);
                case 2 -> Typeface.DEFAULT_BOLD;
                default -> Typeface.DEFAULT;
            });
            paint.setFakeBoldText(mode==3);
            paint.setTextSize(64);
            float base=paint.measureText(word);
            if(!(base>0))continue;
            int size=Math.round((seen.w+4)*64f/base);
            for(int add:new int[]{0,-1,1,-2,2,-3,3,-4,4}){
                int px=size+add;
                if(px<25 || px>106)continue;
                paint.setTextSize(px);
                if(paint.measureText(word)>960)continue;
                Mask ref=render(paint,word);
                if(ref==null)continue;
                try {
                    // Each candidate still has to match the whole word and every part.
                    if(compare(seen,ref,parts)>=minimum)return true;
                } finally {ref.erase();}
            }
        }
        return false;
    }
}
