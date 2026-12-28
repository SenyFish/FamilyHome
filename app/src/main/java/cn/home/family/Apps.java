package cn.home.family;

import android.content.*;
import android.content.pm.*;
import android.graphics.drawable.Drawable;
import android.net.*;
import android.widget.Toast;

enum Apps {
    WECHAT("微信", "com.tencent.mm", 0xff078650, R.drawable.bubbles),
    DOUYIN("抖音", "com.ss.android.ugc.aweme", 0xff172036, R.drawable.note),
    HONGGUO("红果短剧", "com.phoenix.read", 0xffc03926, R.drawable.movie);

    final String label, pkg;
    final int color, illustration;

    Apps(String label, String pkg, int color, int illustration) {
        this.label = label;
        this.pkg = pkg;
        this.color = color;
        this.illustration = illustration;
    }

    Intent launchIntent(Context c) {
        Intent intent = c.getPackageManager().getLaunchIntentForPackage(pkg);
        if (intent == null || intent.getComponent() == null || !pkg.equals(intent.getComponent().getPackageName())) return null;
        return intent;
    }

    Drawable icon(Context c) {
        try {
            if (launchIntent(c) != null) return c.getPackageManager().getApplicationIcon(pkg);
        } catch (PackageManager.NameNotFoundException ex) {
            android.util.Log.w("FamilyHome", "应用列表已变化，请刷新桌面");
        }
        return null;
    }

    static boolean wifi(Context c) {
        ConnectivityManager cm = c.getSystemService(ConnectivityManager.class);
        NetworkCapabilities cap = cm.getNetworkCapabilities(cm.getActiveNetwork());
        return cap != null && cap.hasTransport(NetworkCapabilities.TRANSPORT_WIFI);
    }

    static boolean hasNetwork(Context c) {
        ConnectivityManager cm = c.getSystemService(ConnectivityManager.class);
        NetworkCapabilities cap = cm.getNetworkCapabilities(cm.getActiveNetwork());
        return cap != null && cap.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET);
    }

    void open(Context c) {
        Intent intent = launchIntent(c);
        if (intent == null) {
            Toast.makeText(c, label + "未安装或没有可用入口", Toast.LENGTH_LONG).show();
            Voice.say(c, "missing");
            return;
        }
        try {
            c.startActivity(intent);
        } catch (ActivityNotFoundException | SecurityException e) {
            Toast.makeText(c, "系统未能打开" + label, Toast.LENGTH_LONG).show();
            Voice.say(c, "launch");
        }
    }
}
