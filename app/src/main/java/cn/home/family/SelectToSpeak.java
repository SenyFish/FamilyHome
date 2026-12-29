package cn.home.family;

import android.Manifest;
import android.accessibilityservice.AccessibilityServiceInfo;
import android.content.ComponentName;
import android.content.pm.ApplicationInfo;
import android.content.pm.ResolveInfo;
import android.content.pm.ServiceInfo;
import android.database.ContentObserver;
import android.os.Handler;
import android.os.Looper;
import android.os.Process;
import android.os.SystemClock;
import android.provider.Settings;
import android.util.Log;
import android.view.accessibility.AccessibilityManager;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Executor;
import java.util.concurrent.Executors;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;

/** A single connection attempt shared by the desktop, settings and any pending call. */
final class SelectToSpeak implements AutoCloseable {
    private static final String TAG = "FamilyReader";
    private static final ComponentName READER = ComponentName.unflattenFromString(SelectToSpeakWriter.TARGET);
    private static final Executor IO = Executors.newSingleThreadExecutor();
    private static final long BIND_MS = 5_000;

    interface Device {
        boolean wanted();
        boolean configured();
        boolean bound();
        void enable(BooleanSupplier stillWanted) throws IOException;
    }

    static boolean contains(String list, ComponentName target) {
        if (list == null || target == null) return false;
        for (String part : list.split(":")) {
            if (target.equals(ComponentName.unflattenFromString(part))) return true;
        }
        return false;
    }

    private static boolean reader(ServiceInfo info) {
        return info != null && READER.getPackageName().equals(info.packageName)
                && READER.getClassName().equals(info.name)
                && Manifest.permission.BIND_ACCESSIBILITY_SERVICE.equals(info.permission);
    }

    // Grant nothing to a third-party APK using the same package or service name.
    static boolean systemReader(ServiceInfo info) {
        if (!reader(info) || !info.enabled) return false;
        ApplicationInfo app = info.applicationInfo;
        return app != null && app.enabled && READER.getPackageName().equals(app.packageName)
                && (app.flags & (ApplicationInfo.FLAG_SYSTEM | ApplicationInfo.FLAG_UPDATED_SYSTEM_APP)) != 0
                && (app.flags & ApplicationInfo.FLAG_SUSPENDED) == 0;
    }

    private static final class Phone implements Device {
        final House app;
        final FamilyService service;
        final AccessibilityManager manager;

        Phone(FamilyService service) {
            this.service = service;
            app = House.of(service);
            manager = app.getSystemService(AccessibilityManager.class);
        }

        @Override public boolean wanted() {
            return FamilyService.current() == service && !app.prefs().getBoolean(VisualDriver.KEY, false)
                    && !app.navigation.temporary();
        }

        @Override public boolean configured() {
            return contains(Settings.Secure.getString(app.getContentResolver(),
                    Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES), READER);
        }

        @Override public boolean bound() {
            for (AccessibilityServiceInfo info : manager.getEnabledAccessibilityServiceList(
                    AccessibilityServiceInfo.FEEDBACK_ALL_MASK)) {
                ResolveInfo result = info.getResolveInfo();
                if (result != null && reader(result.serviceInfo)) return true;
            }
            return false;
        }

        private boolean installed() {
            for (AccessibilityServiceInfo info : manager.getInstalledAccessibilityServiceList()) {
                ResolveInfo result = info.getResolveInfo();
                if (result != null && systemReader(result.serviceInfo)) return true;
            }
            return false;
        }

        @Override public void enable(BooleanSupplier stillWanted) throws IOException {
            if (!installed()) throw new IOException("未找到可用的系统随选朗读服务");
            if (!HomeSelection.resolvesHere(app)) throw new IOException("请先将家人桌面设为默认桌面");
            SelectToSpeakWriter.enable(Process.myUid() / 100_000,
                    () -> stillWanted.getAsBoolean() && HomeSelection.resolvesHere(app) && installed());
            Log.i(TAG, "随选朗读已在系统设置中启用");
        }
    }

    private final Device device;
    private final Executor worker;
    private final Handler main = new Handler(Looper.getMainLooper());
    private final List<Consumer<String>> pending = new ArrayList<>();
    private final ContentObserver changes = new ContentObserver(main) {
        @Override public void onChange(boolean selfChange) { servicesChanged(); }
    };
    private volatile boolean closed;
    private boolean checking;
    private boolean listChanged;
    private String issue;

    SelectToSpeak(FamilyService service) {
        this(new Phone(service), IO);
        service.getContentResolver().registerContentObserver(
                Settings.Secure.getUriFor(Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES), false, changes);
    }

    SelectToSpeak(Device device, Executor worker) {
        this.device = device;
        this.worker = worker;
    }

    private boolean wanted() { return !closed && device.wanted(); }

    void servicesChanged() {
        if (checking) listChanged = true;
        else ensure(null);
    }

    // Main thread. Never change the system's other services or launch a call from an observer.
    void ensure(Consumer<String> done) {
        if (closed) return;
        if (!wanted()) {
            if (done != null) done.accept("无障碍控件模式已退出");
            return;
        }
        if (done != null) pending.add(done);
        if (checking) return;
        checking = true;
        worker.execute(() -> {
            try {
                if (wanted() && !device.configured()) device.enable(this::wanted);
                main.post(() -> checkBinding(SystemClock.elapsedRealtime() + BIND_MS));
            } catch (IOException e) {
                String reason = e.getMessage();
                main.post(() -> finish(reason == null || reason.isEmpty() ? "无法开启随选朗读" : reason));
            } catch (RuntimeException e) {
                Log.e(TAG, "检查随选朗读失败 " + e.getClass().getSimpleName());
                main.post(() -> finish("无法检查系统随选朗读服务"));
            }
        });
    }

    // The settings write completes before Android binds the service. Never
    // repeat the write while waiting, and never count the setting alone as success.
    private void checkBinding(long deadline) {
        if (closed) return;
        if (!wanted()) { finish("无障碍控件模式已退出"); return; }
        boolean configured, ready;
        try {
            configured = device.configured();
            ready = configured && device.bound();
        } catch (RuntimeException e) {
            Log.e(TAG, "检查随选朗读连接失败 " + e.getClass().getSimpleName());
            finish("无法确认随选朗读是否已连接");
            return;
        }
        // Our own write also notifies the observer. Only a new removal can
        // require another activation while the previous binding is pending.
        if (listChanged && !configured) {
            listChanged = false;
            checking = false;
            ensure(null);
            return;
        }
        listChanged = false;
        if (ready) finish(null);
        else if (SystemClock.elapsedRealtime() >= deadline) finish("随选朗读未连接，请检查系统无障碍设置");
        else main.postDelayed(() -> checkBinding(deadline), 100);
    }

    private void finish(String error) {
        if (closed) return;
        checking = false;
        boolean changedDuringWrite = listChanged;
        listChanged = false;
        issue = error;
        if (error != null) Log.e(TAG, error);
        List<Consumer<String>> callbacks = new ArrayList<>(pending);
        pending.clear();
        for (Consumer<String> callback : callbacks) callback.accept(error);
        // A concurrent settings change can invalidate the writer's snapshot.
        // Reconcile the new list independently, without retrying a failed call.
        if (changedDuringWrite) ensure(null);
    }

    String status() {
        if (checking) return "正在连接";
        try {
            if (device.configured() && device.bound()) return "已连接";
            return issue == null ? "未连接" : issue;
        } catch (RuntimeException e) {
            Log.e(TAG, "读取随选朗读状态失败 " + e.getClass().getSimpleName());
            return "状态读取失败";
        }
    }

    @Override public void close() {
        if (closed) return;
        closed = true;
        if (device instanceof Phone phone) phone.app.getContentResolver().unregisterContentObserver(changes);
        main.removeCallbacksAndMessages(null);
        pending.clear();
    }
}
