package cn.home.family;

import android.app.AlertDialog;
import android.os.Looper;
import android.view.View;
import android.widget.EditText;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.LooperMode;
import org.robolectric.shadows.ShadowAlertDialog;
import org.robolectric.shadows.ShadowToast;
import org.robolectric.util.ReflectionHelpers;

import java.lang.ref.WeakReference;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.concurrent.TimeUnit;
import java.util.function.BooleanSupplier;

import static org.junit.Assert.*;
import static org.robolectric.Shadows.shadowOf;

@RunWith(RobolectricTestRunner.class)
@Config(sdk=33,qualifiers="zh-rCN-w360dp-h800dp-xhdpi")
@LooperMode(LooperMode.Mode.PAUSED)
public class ReaderSettingsTest {
    private static AlertDialog openMode(View page) {
        ArrayList<View> matches=new ArrayList<>();
        page.findViewsWithText(matches,"Root 识别",View.FIND_VIEWS_WITH_TEXT);
        assertEquals(1,matches.size());
        assertTrue(matches.get(0).performClick());
        AlertDialog dialog=ShadowAlertDialog.getLatestAlertDialog();
        assertTrue(dialog.isShowing());
        assertEquals("改用无障碍控件",dialog.getButton(AlertDialog.BUTTON_POSITIVE).getText().toString());
        return dialog;
    }

    @Test public void onlyConfirmedModeChangeStartsReaderAndReportsBinding() throws Exception {
        House app=(House)RuntimeEnvironment.getApplication();
        app.prefs().edit().clear().putBoolean(VisualDriver.KEY,true).commit();
        String pin="503627";
        Gate.save(app,pin.toCharArray());
        var main=shadowOf(Looper.getMainLooper());
        var tasks=new ArrayDeque<Runnable>();
        // Do not bind a real accessibility service or construct its privileged writer.
        FamilyService service=new FamilyService();
        var device=new SelectToSpeak.Device() {
            boolean configured,bound;
            @Override public boolean wanted() { return !app.prefs().getBoolean(VisualDriver.KEY,true); }
            @Override public boolean configured() { return configured; }
            @Override public boolean bound() { return bound; }
            @Override public void enable(BooleanSupplier wanted) {
                assertTrue(wanted.getAsBoolean());
                configured=true;
            }
        };
        WeakReference<FamilyService> previous=ReflectionHelpers.getStaticField(FamilyService.class,"live");
        try(SelectToSpeak reader=new SelectToSpeak(device,tasks::addLast)) {
            ReflectionHelpers.setField(service,"reader",reader);
            ReflectionHelpers.setStaticField(FamilyService.class,"live",new WeakReference<>(service));
            try(var settings=Robolectric.buildActivity(FamilySettings.class).setup()) {
                AlertDialog gate=ShadowAlertDialog.getLatestAlertDialog();
                ((EditText)gate.getCurrentFocus()).setText(pin);
                gate.getButton(AlertDialog.BUTTON_POSITIVE).performClick();
                Gate.IO.submit(()->{}).get(5,TimeUnit.SECONDS);
                main.idle();
                assertFalse(gate.isShowing());
                View page=settings.get().getWindow().getDecorView();
                openMode(page).getButton(AlertDialog.BUTTON_NEGATIVE).performClick();
                main.idle();
                assertTrue(app.prefs().getBoolean(VisualDriver.KEY,false));
                assertTrue(tasks.isEmpty());

                openMode(page).getButton(AlertDialog.BUTTON_POSITIVE).performClick();
                main.idle();
                assertFalse(app.prefs().getBoolean(VisualDriver.KEY,true));
                assertEquals(1,tasks.size());
                tasks.removeFirst().run();
                main.idle();
                assertTrue(device.configured);
                assertEquals("正在连接",FamilyService.readerStatus());
                device.bound=true;
                main.idleFor(1,TimeUnit.SECONDS);
                assertEquals("已连接",FamilyService.readerStatus());
                assertEquals("随选朗读已连接，请先演练",ShadowToast.getTextOfLatestToast());
                assertTrue(tasks.isEmpty());
            }
        } finally {
            ReflectionHelpers.setStaticField(FamilyService.class,"live",previous);
            ReflectionHelpers.setField(service,"reader",null);
            app.prefs().edit().clear().commit();
        }
    }
}
