package cn.home.family;

import android.app.Activity;
import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.graphics.Color;
import android.util.TypedValue;
import android.view.*;
import android.widget.*;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowCompat;
import androidx.core.view.WindowInsetsCompat;
import androidx.core.view.WindowInsetsControllerCompat;
import androidx.core.graphics.Insets;

final class Ui {
    private Ui() {}
    static final int NAVY = 0xff102335, INK = 0xff132d3a, SOFT = 0xff465e6a, MILK = 0xfff1f5f3,
            MINT = 0xff007462, WHITE = Color.WHITE, BLUE = 0xff1456b8, GREEN = 0xff007447, ERROR = 0xffa32c22;
    static final int FULL = ViewGroup.LayoutParams.MATCH_PARENT, AUTO = ViewGroup.LayoutParams.WRAP_CONTENT;
    static int px(Context c, float dp) {
        return Math.round(dp * c.getResources().getDisplayMetrics().density);
    }
    static void pad(View v, int x, int y) {
        int a=px(v.getContext(),x), b=px(v.getContext(),y);
        v.setPadding(a,b,a,b);
    }
    static void insets(Activity a, View root, boolean light) {
        Window w = a.getWindow();
        WindowCompat.setDecorFitsSystemWindows(w, false);
        WindowInsetsControllerCompat bars = WindowCompat.getInsetsController(w, root);
        bars.setAppearanceLightStatusBars(light);
        bars.setAppearanceLightNavigationBars(light);
        bars.setSystemBarsBehavior(WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE);
        bars.hide(WindowInsetsCompat.Type.statusBars());
        // Older systems can reset fullscreen when a dialog or another app takes focus.
        root.getViewTreeObserver().addOnWindowFocusChangeListener(focused -> {
            if (focused) WindowCompat.getInsetsController(w, root).hide(WindowInsetsCompat.Type.statusBars());
        });
        ViewCompat.setOnApplyWindowInsetsListener(root, (v, window) -> {
            Insets edges = window.getInsets(WindowInsetsCompat.Type.systemBars()
                    | WindowInsetsCompat.Type.displayCutout() | WindowInsetsCompat.Type.ime());
            v.setPadding(edges.left, edges.top, edges.right, edges.bottom);
            return window;
        });
        ViewCompat.requestApplyInsets(root);
    }
    static GradientDrawable shape(Context c, int color, int radius) {
        GradientDrawable d = new GradientDrawable();
        d.setColor(color);
        d.setCornerRadius(px(c,radius));
        return d;
    }
    static void touch(View v, int color, int radius, View.OnClickListener listener) {
        Context c=v.getContext();
        v.setBackground(new RippleDrawable(ColorStateList.valueOf(0x401a8791), shape(c,color,radius), null));
        v.setOnClickListener(listener);
        v.setFocusable(true);
    }
    static LinearLayout column(Context c) {
        LinearLayout v = new LinearLayout(c);
        v.setOrientation(LinearLayout.VERTICAL);
        return v;
    }
    static LinearLayout row(Context c) {
        LinearLayout v = new LinearLayout(c);
        v.setOrientation(LinearLayout.HORIZONTAL);
        v.setGravity(Gravity.CENTER_VERTICAL);
        return v;
    }
    static LinearLayout.LayoutParams size(int w, int h) { return new LinearLayout.LayoutParams(w,h); }
    static LinearLayout.LayoutParams flex(int h) { return new LinearLayout.LayoutParams(0,h,1f); }
    static LinearLayout.LayoutParams top(Context c, int margin) {
        LinearLayout.LayoutParams lp=size(FULL,AUTO);
        lp.topMargin=px(c,margin);
        return lp;
    }
    static void gap(LinearLayout layout, int dp) {
        int s=px(layout.getContext(),dp);
        layout.addView(new Space(layout.getContext()),size(s,s));
    }
    static TextView text(Context c, CharSequence label, int sp, int color, boolean bold) {
        TextView t=new TextView(c);
        t.setText(label);
        t.setTextSize(TypedValue.COMPLEX_UNIT_SP,sp);
        t.setTextColor(color);
        t.setIncludeFontPadding(false);
        t.setGravity(Gravity.CENTER_VERTICAL);
        t.setTypeface(Typeface.create(bold ? "sans-serif-medium" : "sans-serif",bold ? Typeface.BOLD : Typeface.NORMAL));
        return t;
    }
    static TextView fitted(Context c, CharSequence label, int minDp, int maxSp, int color) {
        TextView t=text(c,label,maxSp,color,true);
        t.setMaxLines(1);
        t.setGravity(Gravity.CENTER);
        int min=px(c,minDp);
        int max=Math.round(TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP,maxSp,c.getResources().getDisplayMetrics()));
        t.setAutoSizeTextTypeUniformWithConfiguration(min, Math.max(min+1, max),1,TypedValue.COMPLEX_UNIT_PX);
        t.setFontFeatureSettings("tnum");
        return t;
    }
    static ImageView icon(Context c, int id, int color) {
        ImageView img=new ImageView(c);
        img.setImageResource(id);
        img.setScaleType(ImageView.ScaleType.FIT_CENTER);
        if (color!=0) img.setImageTintList(ColorStateList.valueOf(color));
        img.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        return img;
    }
    static TextView button(Context c, String label, int bg, int fg, View.OnClickListener onClick) {
        TextView b=text(c,label,17,fg,true);
        b.setGravity(Gravity.CENTER);
        b.setMinHeight(px(c,54));
        pad(b,12,12);
        touch(b,bg,15,onClick);
        ViewCompat.setAccessibilityDelegate(b, new androidx.core.view.AccessibilityDelegateCompat(){
            @Override public void onInitializeAccessibilityNodeInfo(View host, androidx.core.view.accessibility.AccessibilityNodeInfoCompat info) {
                super.onInitializeAccessibilityNodeInfo(host,info);
                info.setClassName(Button.class.getName());
            }
        });
        return b;
    }
    static void message(Context context, String msg) {
        Toast.makeText(context,msg,Toast.LENGTH_LONG).show();
    }
}
