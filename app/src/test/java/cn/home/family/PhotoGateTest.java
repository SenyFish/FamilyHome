package cn.home.family;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Intent;
import android.graphics.Bitmap;
import android.net.Uri;
import android.os.Bundle;
import android.os.Looper;
import android.view.View;
import android.view.ViewGroup;
import android.widget.EditText;
import android.widget.TextView;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.annotation.Config;
import org.robolectric.shadows.ShadowAlertDialog;
import static org.junit.Assert.*;
import static org.robolectric.Shadows.shadowOf;

@RunWith(RobolectricTestRunner.class)
@Config(sdk={30,33},qualifiers="zh-rCN-w360dp-h800dp-xhdpi")
public class PhotoGateTest {
    private final Uri image=Uri.parse("content://test.family.photos/portrait.png");
    private final AtomicInteger reads=new AtomicInteger();
    private final String pin="827403";
    private House app;
    private Family.Person person;

    @Before public void prepare() throws Exception {
        app=(House)RuntimeEnvironment.getApplication();
        app.prefs().edit().clear().commit();
        Gate.save(app,pin.toCharArray());
        person=new Family.Person("test-contact","家人甲","家人甲",UUID.randomUUID().toString());
        Family.put(app,person);
        ByteArrayOutputStream png=new ByteArrayOutputStream();
        assertTrue(Bitmap.createBitmap(8,8,Bitmap.Config.ARGB_8888)
                .compress(Bitmap.CompressFormat.PNG,100,png));
        shadowOf(app.getContentResolver()).registerInputStreamSupplier(image,()->{
            reads.incrementAndGet();
            return new ByteArrayInputStream(png.toByteArray());
        });
    }

    private static View named(View view,String text) {
        if(view instanceof TextView t && text.contentEquals(t.getText())) return view;
        if(view instanceof ViewGroup group) for(int i=0;i<group.getChildCount();i++) {
            View match=named(group.getChildAt(i),text);
            if(match!=null) return match;
        }
        return null;
    }

    private static void drainIo() throws Exception {
        Gate.IO.submit(()->{}).get();
        shadowOf(Looper.getMainLooper()).idle();
    }

    private static AlertDialog prompt() {
        AlertDialog dialog=ShadowAlertDialog.getLatestAlertDialog();
        assertTrue(dialog.isShowing());
        assertTrue(dialog.getCurrentFocus() instanceof EditText);
        return dialog;
    }

    private static void enter(String digits) throws Exception {
        AlertDialog dialog=prompt();
        ((EditText)dialog.getCurrentFocus()).setText(digits);
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).performClick();
        drainIo(); // PIN verification posts its completion to the main thread.
        drainIo(); // An accepted PIN may have queued the photo import.
    }

    private int openPicker(FamilySettings activity) throws Exception {
        enter(pin);
        View manage=named(activity.getWindow().getDecorView(),"管理");
        assertNotNull(manage);
        manage.performClick();
        shadowOf(ShadowAlertDialog.getLatestAlertDialog()).clickOnItem(0);
        shadowOf(Looper.getMainLooper()).idle();
        assertNull(named(activity.getWindow().getDecorView(),person.name()));
        return shadowOf(activity).getNextStartedActivityForResult().requestCode;
    }

    private void checkLocked(FamilySettings activity) throws Exception {
        drainIo();
        prompt();
        assertNull(named(activity.getWindow().getDecorView(),person.name()));
        assertEquals(0,reads.get());
        assertFalse(Family.photo(app,person).exists());
    }

    @Test public void settingsStoppingAfterAnAvatarTapCannotCancelHomeSpeech() throws Exception {
        NameAudio.store(app,person,new short[8000]);
        SpeechVolume.set(app,0); // Exercise the UI and ownership without device audio.
        try(ActivityController<FamilySettings> settings=Robolectric.buildActivity(FamilySettings.class).setup();
            ActivityController<HomeActivity> home=Robolectric.buildActivity(HomeActivity.class)){
            enter(pin);
            assertTrue(named(settings.get().getWindow().getDecorView(),"管理").performClick());
            shadowOf(ShadowAlertDialog.getLatestAlertDialog()).clickOnItem(2);
            long preview=org.robolectric.util.ReflectionHelpers.getField(settings.get(),"nameRequest");
            assertTrue(preview>0);
            settings.pause();
            home.setup();
            View label=named(home.get().getWindow().getDecorView(),person.name());
            assertTrue(((View)label.getParent()).performClick());
            long tap=org.robolectric.util.ReflectionHelpers.getField(home.get(),"nameRequest");
            assertTrue(tap>preview);
            settings.stop();
            assertFalse(Voice.stopName(preview));
            assertTrue(Voice.stopName(tap));
            assertFalse(Voice.stopName(tap));
        }
    }

    @Test public void returningFromPickerAndCancellingPinNeverReadsImage() throws Exception {
        try(ActivityController<FamilySettings> c=Robolectric.buildActivity(FamilySettings.class).setup()) {
            int request=openPicker(c.get());
            c.pause().stop();
            assertTrue(c.get().getActivityResultRegistry().dispatchResult(request,
                    Activity.RESULT_OK,new Intent().setData(image)));
            c.restart().resume();
            checkLocked(c.get());
            prompt().cancel();
            drainIo();
            assertTrue(c.get().isFinishing());
            assertEquals(0,reads.get());
            assertFalse(Family.photo(app,person).exists());
        }
    }

    @Test public void pickerAndPendingPhotoSurviveRecreationButUnlockDoesNot() throws Exception {
        Bundle inPicker=new Bundle();
        int request;
        try(ActivityController<FamilySettings> c=Robolectric.buildActivity(FamilySettings.class).setup()) {
            request=openPicker(c.get());
            c.pause().stop().saveInstanceState(inPicker);
        }
        Bundle awaitingPin=new Bundle();
        try(ActivityController<FamilySettings> c=Robolectric.buildActivity(FamilySettings.class).setup(inPicker)) {
            assertTrue(c.get().getActivityResultRegistry().dispatchResult(request,
                    Activity.RESULT_OK,new Intent().setData(image)));
            checkLocked(c.get());
            c.pause().stop().saveInstanceState(awaitingPin);
        }
        try(ActivityController<FamilySettings> c=Robolectric.buildActivity(FamilySettings.class).setup(awaitingPin)) {
            enter("000000");
            checkLocked(c.get());
            enter(pin);
            AlertDialog crop=ShadowAlertDialog.getLatestAlertDialog();
            assertTrue(crop.isShowing());
            assertEquals("保存头像",crop.getButton(AlertDialog.BUTTON_POSITIVE).getText().toString());
            assertFalse(Family.photo(app,person).exists());
            crop.getButton(AlertDialog.BUTTON_POSITIVE).performClick();
            shadowOf(Looper.getMainLooper()).idle(); // AlertDialog dispatches button events on main.
            drainIo();
            assertNotNull(Family.picture(app,person));
            assertNotNull(named(c.get().getWindow().getDecorView(),person.name()));
            int opened=reads.get();
            assertTrue(opened>0);
            c.pause().stop().restart().resume();
            prompt();
            enter(pin);
            assertEquals(opened,reads.get());
        }
    }

    @Test public void cancelledCropKeepsExistingPhoto() throws Exception {
        try(ActivityController<FamilySettings> c=Robolectric.buildActivity(FamilySettings.class).setup()) {
            Bitmap original=Bitmap.createBitmap(16,16,Bitmap.Config.ARGB_8888);
            original.eraseColor(android.graphics.Color.BLUE);
            Family.savePhoto(app,person,original);
            byte[] before=java.nio.file.Files.readAllBytes(Family.photo(app,person).toPath());
            int request=openPicker(c.get());
            c.pause().stop();
            assertTrue(c.get().getActivityResultRegistry().dispatchResult(request,
                    Activity.RESULT_OK,new Intent().setData(image)));
            c.restart().resume();
            enter(pin);
            AlertDialog crop=ShadowAlertDialog.getLatestAlertDialog();
            assertEquals("保存头像",crop.getButton(AlertDialog.BUTTON_POSITIVE).getText().toString());
            crop.getButton(AlertDialog.BUTTON_NEGATIVE).performClick();
            shadowOf(Looper.getMainLooper()).idle();
            drainIo();
            assertFalse(crop.isShowing());
            assertArrayEquals(before,java.nio.file.Files.readAllBytes(Family.photo(app,person).toPath()));
        }
    }

    @Test public void partialHeightPickerCancellationStillRequiresPin() throws Exception {
        try(ActivityController<FamilySettings> c=Robolectric.buildActivity(FamilySettings.class).setup()) {
            int request=openPicker(c.get());
            c.pause();
            assertTrue(c.get().getActivityResultRegistry().dispatchResult(request,
                    Activity.RESULT_CANCELED,null));
            c.resume();
            checkLocked(c.get());
            enter(pin);
            assertNotNull(named(c.get().getWindow().getDecorView(),person.name()));
            assertEquals(0,reads.get());
            assertFalse(Family.photo(app,person).exists());
        }
    }

    @Test public void stoppingDuringPasswordChangeDismissesFormAndRelocks() throws Exception {
        try(ActivityController<FamilySettings> c=Robolectric.buildActivity(FamilySettings.class).setup()) {
            enter(pin);
            View root=c.get().getWindow().getDecorView();
            named(root,"更改家属密码").performClick();
            AlertDialog change=prompt();
            c.pause().stop();
            assertFalse(change.isShowing());
            assertNull(named(root,person.name()));
            c.restart().resume();
            assertNotSame(change,prompt());
            enter(pin);
            assertNotNull(named(root,person.name()));
        }
    }
}
