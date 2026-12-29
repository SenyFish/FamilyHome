package cn.home.family;

import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;

import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.function.Consumer;

/** One ordered owner for the desktop worker, temporary HOME changes and the legacy shell flag. */
final class Navigation {
    private static final String RECENT = "block_recents_v2", TEMP = "temporary_stock_home";
    private static final ExecutorService io = Executors.newSingleThreadExecutor();
    private final Handler main = new Handler(Looper.getMainLooper());
    private final House app;
    private final ComponentName family;
    private volatile DesktopSession worker;
    private volatile String issue;
    private volatile boolean leaving, starting, choosing;
    private boolean dialing;

    Navigation(House app) {
        this.app = app;
        family = new ComponentName(app, HomeActivity.class);
    }

    static Navigation of(Context c) { return House.of(c).navigation; }

    private SharedPreferences prefs() {
        return app.getSharedPreferences("family_navigation", Context.MODE_PRIVATE);
    }

    boolean recent() { return prefs().getBoolean(RECENT, true); }
    boolean temporary() { return leaving || choosing || prefs().contains(TEMP); }
    boolean running() { return worker != null && !temporary(); }
    String status() {
        if (issue != null) return issue;
        if (starting) return "正在开启";
        if (running()) return "已开启";
        if (temporary()) return "已暂停";
        return "未开启";
    }

    private static String reason(Exception e) {
        if ((e instanceof IllegalStateException || e instanceof IllegalArgumentException)
                && e.getMessage() != null) return e.getMessage();
        return "桌面保护操作失败，请检查 Root 授权";
    }

    private void report(String detail) {
        boolean changed = !detail.equals(issue);
        issue = detail;
        Log.e("FamilyDesktop", detail);
        if (changed && !temporary()) main.post(() -> Ui.message(app, detail));
    }

    private void event(DesktopSession source, String event) {
        io.execute(() -> {
            if (source != worker) return;
            if ("CALL_SENT".equals(event)) {
                Log.i("FamilyDesktop", "已请求打开微信来电页");
                return;
            }
            if (event.startsWith("FATAL ")) {
                worker = null;
                source.disconnect();
            }
            report(event.substring(event.indexOf(' ') + 1));
        });
    }

    private void markStock(ComponentName stock) {
        if (!prefs().edit().putString(TEMP, stock == null ? null : stock.flattenToString()).commit()) {
            throw new IllegalStateException("未能保存桌面切换状态");
        }
    }

    private void stop() throws Exception {
        DesktopSession current = worker;
        worker = null;
        if (current != null) current.close();
        // Retire 1.2.1's persistent shell flag only with that version's ownership check.
        if (RecentsControl.requested(app)) RecentsControl.set(app, false);
    }

    private void start() throws Exception {
        if (Build.VERSION.SDK_INT < 33) throw new IllegalStateException("桌面保护需要 Android 13 或更高版本");
        String[] apps = Allowlist.packages(app.getPackageName(), Allowlist.systemPackages(app));
        if (leaving || choosing) return;
        if (RecentsControl.requested(app)) RecentsControl.set(app, false);
        DesktopSession fresh = new DesktopSession(app, this::event);
        try {
            fresh.open(app, apps, recent());
            if (dialing) fresh.dial(true);
            worker = fresh;
            issue = null;
            Log.i("FamilyDesktop", "桌面保护已开启");
        } catch (Exception e) {
            fresh.disconnect();
            throw e;
        }
    }

    /** A launcher icon opens a temporary session again. A service reconnect never chooses HOME. */
    void enter(boolean icon) {
        if (leaving) return;
        choosing = false;
        if (!icon && prefs().contains(TEMP) && !HomeSelection.resolvesHere(app)) return;
        io.execute(() -> {
            if (leaving || choosing) return;
            try {
                String roleIssue = null;
                String saved = prefs().getString(TEMP, null);
                ComponentName current = HomeRole.current(app);
                if (saved != null && icon && !family.equals(current)) {
                    ComponentName stock = ComponentName.unflattenFromString(saved);
                    if (stock == null || !stock.equals(current)) {
                        throw new IllegalStateException("系统默认桌面已变更，请重新选择家人桌面");
                    }
                    // A successful role change and the shortcut-host grant are separate facts.
                    // Even if the latter fails, protect the desktop Android actually selected.
                    try { HomeRole.change(app, stock, family); }
                    catch (Exception failure) {
                        if (!family.equals(HomeRole.current(app))) throw failure;
                        roleIssue = reason(failure);
                    }
                    current = HomeRole.current(app);
                }
                if (!family.equals(current)) {
                    if (worker != null || RecentsControl.requested(app)) stop();
                    return;
                }
                if (saved != null) {
                    markStock(null);
                    main.post(() -> FamilyService.prepareControls(null));
                }
                if (worker == null) {
                    starting = true;
                    start();
                } else worker.admin(null);
                if (roleIssue != null) {
                    String warning = roleIssue;
                    main.post(() -> Ui.message(app, warning));
                    Log.w("FamilyDesktop", warning);
                }
            } catch (Exception error) {
                String detail = reason(error);
                report(detail);
                if (icon && temporary()) main.post(() -> Ui.message(app, detail));
            } finally { starting = false; }
        });
    }

    void serviceReady() {
        if (!temporary() && !running() && HomeSelection.resolvesHere(app)) enter(false);
    }

    void unlocked() {
        if (temporary()) return;
        if (!running()) { serviceReady(); return; }
        io.execute(() -> {
            try {
                if (worker == null || temporary()) return;
                if (!HomeSelection.resolvesHere(app)) stop();
                else worker.recheck();
            } catch (Exception error) { report(reason(error)); }
        });
    }

    void dial(boolean value) {
        io.execute(() -> {
            if (dialing == value) return;
            dialing = value;
            try { if (worker != null) worker.dial(value); }
            catch (Exception error) { report(reason(error)); }
        });
    }

    void recents(boolean enabled, Consumer<String> done) {
        io.execute(() -> {
            try {
                if (temporary() || !HomeSelection.resolvesHere(app)) {
                    throw new IllegalStateException("请先将家人桌面设为默认桌面");
                }
                if (worker == null) start();
                if (worker == null) throw new IllegalStateException("桌面正在切换");
                worker.recents(enabled);
                if (!prefs().edit().putBoolean(RECENT, enabled).commit()) {
                    throw new IllegalStateException("多任务设置未能保存，请重新核实");
                }
                main.post(() -> done.accept(null));
            } catch (Exception e) { main.post(() -> done.accept(reason(e))); }
        });
    }

    /** The verified system target is the sole temporary exception, revoked on returning. */
    void authorize(Intent intent, Consumer<String> done) {
        if (!running() && !starting) {
            done.accept(null);
            return;
        }
        io.execute(() -> {
            try {
                String pkg = Allowlist.adminPackage(app, intent);
                if (worker == null || temporary()) throw new IllegalStateException("桌面状态已变化");
                worker.admin(pkg);
                main.post(() -> done.accept(null));
            } catch (Exception e) { main.post(() -> done.accept(reason(e))); }
        });
    }

    void settings() {
        if (choosing) enter(false);
        else revoke();
    }

    void revoke() {
        if (worker == null) return;
        io.execute(() -> {
            try { if (worker != null) worker.admin(null); }
            catch (Exception error) { report(reason(error)); }
        });
    }

    /** Persist before changing HOME: RoleManager can terminate the previous host. */
    void leave(ComponentName stock, Consumer<String> done) {
        if (leaving) { done.accept("桌面正在切换"); return; }
        leaving = true;
        io.execute(() -> {
            String error = null;
            try {
                stop();
                if (stock != null) {
                    ComponentName current = HomeRole.current(app);
                    if (family.equals(current)) {
                        markStock(stock);
                        HomeRole.change(app, family, stock);
                    } else if (!stock.equals(current)) throw new IllegalStateException("默认桌面已改变");
                } else {
                    markStock(null);
                    choosing = true;
                }
                issue = null;
            } catch (Exception e) {
                error = reason(e);
            }
            String result = error;
            main.post(() -> {
                leaving = false;
                if (result != null) enter(false);
                done.accept(result);
            });
        });
    }
}
