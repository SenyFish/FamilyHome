package cn.home.family;

import android.content.Context;
import android.content.Intent;
import android.content.pm.LauncherApps;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;

/** Some ROMs grant shortcut privileges but keep routing HOME to their launcher. */
record HomeSelection(boolean home, boolean shortcutHost) {
    static HomeSelection read(Context c) {
        LauncherApps launcher=c.getSystemService(LauncherApps.class);
        return new HomeSelection(resolvesHere(c),launcher.hasShortcutHostPermission());
    }
    static boolean resolvesHere(Context c) {
        Intent intent=new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME);
        ResolveInfo result=c.getPackageManager().resolveActivity(intent,PackageManager.MATCH_DEFAULT_ONLY);
        return result!=null && result.activityInfo!=null && c.getPackageName().equals(result.activityInfo.packageName);
    }
    String summary() {
        if (!home) return shortcutHost ? "系统仍使用其他桌面" : "未设置";
        return shortcutHost ? "已设置" : "未获得快捷方式权限";
    }
    boolean ready() { return home && shortcutHost; }
}
