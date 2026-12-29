package cn.home.family;

import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ActivityInfo;
import android.content.pm.ApplicationInfo;
import android.content.pm.LauncherApps;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.os.Process;
import android.os.SystemClock;
import android.os.UserHandle;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.regex.Pattern;

/** Worker-thread HOME switch. The caller persists its intent before changing roles. */
final class HomeRole {
    private HomeRole() {}

    private static final String HOME = "cn.home.family.HomeActivity";
    private static final Pattern PACKAGE = Pattern.compile("[A-Za-z][A-Za-z0-9_]*(?:\\.[A-Za-z][A-Za-z0-9_]*)*");
    private static final Pattern CLASS = Pattern.compile("[A-Za-z_$][A-Za-z0-9_$]*(?:\\.[A-Za-z_$][A-Za-z0-9_$]*)+");

    private static Intent intent() {
        return new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME);
    }

    private static ComponentName usable(ResolveInfo result) {
        ActivityInfo info = result == null ? null : result.activityInfo;
        if (info == null || !info.enabled || !info.exported || info.packageName == null || info.name == null) return null;
        ApplicationInfo app = info.applicationInfo;
        if (app == null || !app.enabled || !info.packageName.equals(app.packageName) || app.uid < 0
                || (app.flags & ApplicationInfo.FLAG_INSTALLED) == 0
                || (app.flags & ApplicationInfo.FLAG_SUSPENDED) != 0
                || !Process.myUserHandle().equals(UserHandle.getUserHandleForUid(app.uid))) return null;
        return new ComponentName(info.packageName, info.name);
    }

    private static boolean handlesHome(Context c, ComponentName component) {
        for (ResolveInfo result : c.getPackageManager().queryIntentActivities(intent(), PackageManager.MATCH_DEFAULT_ONLY)) {
            if (component.equals(usable(result))) return true;
        }
        return false;
    }

    /** A resolver, cross-profile forwarder or unavailable HOME is not a selected desktop. */
    static ComponentName current(Context c) {
        ComponentName selected = usable(c.getPackageManager().resolveActivity(intent(), PackageManager.MATCH_DEFAULT_ONLY));
        return selected != null && handlesHome(c, selected) ? selected : null;
    }

    static synchronized void change(Context c, ComponentName from, ComponentName to) throws Exception {
        change(c.getApplicationContext(), from, to, HomeRole::run);
    }

    interface Command { void execute(String script) throws Exception; }

    static void change(Context c, ComponentName from, ComponentName to, Command command) throws Exception {
        ComponentName family = new ComponentName(c.getPackageName(), HOME);
        boolean returning = family.equals(to);
        if (from == null || to == null || returning == family.equals(from)) {
            throw new IllegalArgumentException("仅能在家人桌面和原厂桌面之间切换");
        }
        ComponentName stock = returning ? from : to;
        if (!StockHome.isSystemHome(c, stock) || !handlesHome(c, family)) {
            throw new IllegalStateException("家人桌面或选中的原厂桌面已不可用");
        }
        if (!from.equals(current(c))) throw new IllegalStateException("默认桌面已改变，未切换");
        int user = Process.myUid() / 100_000;
        if (!Process.myUserHandle().equals(UserHandle.getUserHandleForUid(user * 100_000))) {
            throw new IllegalStateException("无法确认当前 Android 用户");
        }
        command.execute(script(user, from, to));

        // A role grant can precede the LauncherApps callback. A package-only match is
        // insufficient because set-home-activity delegates to the package-based HOME role.
        long deadline = SystemClock.elapsedRealtime() + 5000;
        do {
            ComponentName selected = current(c);
            if (selected != null && !to.equals(selected) && !from.equals(selected)) {
                throw new IllegalStateException("系统实际主屏与所选桌面不符");
            }
            if (to.equals(selected) && (!returning || c.getSystemService(LauncherApps.class)
                    .hasShortcutHostPermission())) return;
            SystemClock.sleep(100);
        } while (SystemClock.elapsedRealtime() < deadline);
        if (!to.equals(current(c))) throw new IllegalStateException("系统未确认新的默认桌面");
        throw new IllegalStateException("已切换家人桌面，但未获得微信快捷方式权限");
    }

    // No arbitrary input, intents or selectors. Even names returned by PackageManager
    // must fit the quoted package/class grammar before crossing the Root boundary.
    static String script(int user, ComponentName from, ComponentName to) {
        if (user < 0 || from.equals(to)) throw new IllegalArgumentException("桌面切换参数无效");
        for (ComponentName component : new ComponentName[]{from, to}) {
            if (!PACKAGE.matcher(component.getPackageName()).matches()
                    || !CLASS.matcher(component.getClassName()).matches()) {
                throw new IllegalArgumentException("桌面组件名称无效");
            }
        }
        return """
                [ "$(/system/bin/id -u)" = 0 ] || exit 70
                same_user() { [ "$(/system/bin/am get-current-user </dev/null)" = '#USER#' ]; }
                read_home() {
                  answer=$(/system/bin/cmd package resolve-activity --brief --user #USER# -a android.intent.action.MAIN -c android.intent.category.HOME -c android.intent.category.DEFAULT </dev/null) || exit 72
                  case "$answer" in priority=*) answer=${answer#*'\n'} ;; esac
                }
                same_user || exit 71
                read_home
                [ "$answer" = '#FROM#' ] || [ "$answer" = '#SHORT_FROM#' ] || exit 73
                same_user || exit 71
                reply=$(/system/bin/cmd package set-home-activity --user #USER# '#TO#' </dev/null)
                code=$?
                same_user || exit 71
                read_home
                [ "$code" = 0 ] && [ "$reply" = Success ] || exit 74
                # RoleManager can still be publishing the selection. The caller verifies the
                # exact target and shortcut host after this script returns.
                case "$answer" in
                  '#TO#'|'#SHORT_TO#'|'#FROM#'|'#SHORT_FROM#') echo FH_HOME_OK ;;
                  *) exit 75 ;;
                esac
                """.replace("#USER#", Integer.toString(user))
                .replace("#FROM#", from.flattenToString()).replace("#SHORT_FROM#", from.flattenToShortString())
                .replace("#TO#", to.flattenToString()).replace("#SHORT_TO#", to.flattenToShortString());
    }

    static ProcessBuilder shell(String script) {
        return new ProcessBuilder("su", "-c", script);
    }

    private static void run(String script) throws Exception {
        try {
            java.lang.Process p = shell(script).redirectErrorStream(true).start();
            try (BufferedReader in = new BufferedReader(new InputStreamReader(
                    p.getInputStream(), StandardCharsets.UTF_8))) {
                boolean verified = false;
                for (String line; (line = in.readLine()) != null;) {
                    if ("FH_HOME_OK".equals(line)) verified = true;
                }
                int code = p.waitFor();
                if (code != 0 || !verified) throw new IllegalStateException(switch (code) {
                    case 71 -> "当前 Android 用户已切换";
                    case 72 -> "无法核实实际默认桌面";
                    case 73 -> "等待 Root 授权时默认桌面已改变，未切换";
                    case 74 -> "系统未确认默认桌面命令已成功执行";
                    case 75 -> "系统实际主屏与所选桌面不符";
                    default -> "未能核实默认桌面切换，请检查 Root 授权";
                });
            } finally {
                p.destroy();
            }
        } catch (IOException e) {
            throw new IllegalStateException("无法执行桌面切换，请检查 Root 授权", e);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("默认桌面切换被中断，请核实当前桌面", e);
        }
    }
}
