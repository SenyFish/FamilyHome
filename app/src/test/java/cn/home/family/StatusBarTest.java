package cn.home.family;

import android.app.Activity;
import android.os.Looper;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowInsets;
import android.view.WindowInsetsAnimation;

import androidx.core.graphics.Insets;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowCompat;
import androidx.core.view.WindowInsetsCompat;
import androidx.core.view.WindowInsetsControllerCompat;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.annotation.Config;

import java.util.List;

import static org.junit.Assert.*;
import static org.robolectric.Shadows.shadowOf;

@RunWith(RobolectricTestRunner.class)
@Config(sdk={30,33},qualifiers="zh-rCN-w360dp-h800dp-xhdpi")
public class StatusBarTest {
    private static View content(Activity activity) {
        ViewGroup frame=activity.findViewById(android.R.id.content);
        return frame.getChildAt(0);
    }

    @Test public void homeHidesOnlyTopBar() {
        try (ActivityController<HomeActivity> c=Robolectric.buildActivity(HomeActivity.class).setup()) {
            HomeActivity a=c.get();
            View root=content(a);
            WindowInsetsControllerCompat bars=WindowCompat.getInsetsController(a.getWindow(),root);
            assertEquals(WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE,
                    bars.getSystemBarsBehavior());
            WindowInsetsCompat current=ViewCompat.getRootWindowInsets(root);
            assertNotNull(current);
            assertFalse(current.isVisible(WindowInsetsCompat.Type.statusBars()));
            assertTrue(current.isVisible(WindowInsetsCompat.Type.navigationBars()));
        }
    }

    @Test public void homeHidesBarAgainAfterReturning() {
        try (ActivityController<HomeActivity> c=Robolectric.buildActivity(HomeActivity.class).setup()) {
            HomeActivity a=c.get();
            View root=content(a);
            // Observe insets animations on the view thread so that Robolectric
            // can advance them along with the main looper on Android 11.
            root.setWindowInsetsAnimationCallback(new WindowInsetsAnimation.Callback(
                    WindowInsetsAnimation.Callback.DISPATCH_MODE_CONTINUE_ON_SUBTREE) {
                @Override public WindowInsets onProgress(WindowInsets current, List<WindowInsetsAnimation> animations) {
                    return current;
                }
            });
            var main=shadowOf(Looper.getMainLooper());
            main.runUntilEmpty();
            assertFalse(ViewCompat.getRootWindowInsets(root).isVisible(WindowInsetsCompat.Type.statusBars()));
            c.windowFocusChanged(false);
            assertFalse(root.hasWindowFocus());
            WindowCompat.getInsetsController(a.getWindow(),root).show(WindowInsetsCompat.Type.statusBars());
            main.runUntilEmpty();
            assertTrue(ViewCompat.getRootWindowInsets(root).isVisible(WindowInsetsCompat.Type.statusBars()));
            c.windowFocusChanged(true);
            main.runUntilEmpty();
            assertTrue(root.hasWindowFocus());
            WindowInsetsCompat restored=ViewCompat.getRootWindowInsets(root);
            assertFalse(restored.isVisible(WindowInsetsCompat.Type.statusBars()));
            assertTrue(restored.isVisible(WindowInsetsCompat.Type.navigationBars()));
        }
    }

    @Test public void familySettingsUseSamePolicy() {
        try (ActivityController<FamilySettings> c=Robolectric.buildActivity(FamilySettings.class).setup()) {
            View root=content(c.get());
            WindowInsetsCompat current=ViewCompat.getRootWindowInsets(root);
            assertNotNull(current);
            assertFalse(current.isVisible(WindowInsetsCompat.Type.statusBars()));
            assertTrue(current.isVisible(WindowInsetsCompat.Type.navigationBars()));
        }
    }

    @Test public void cutoutNavigationAndKeyboardRetainSafeSpace() {
        try (ActivityController<HomeActivity> c=Robolectric.buildActivity(HomeActivity.class).setup()) {
            View root=content(c.get());
            WindowInsetsCompat portrait=new WindowInsetsCompat.Builder()
                    .setInsets(WindowInsetsCompat.Type.displayCutout(),Insets.of(0,72,0,0))
                    .setInsets(WindowInsetsCompat.Type.navigationBars(),Insets.of(0,0,0,120))
                    .build();
            ViewCompat.dispatchApplyWindowInsets(root,portrait);
            assertEquals(72,root.getPaddingTop());
            assertEquals(120,root.getPaddingBottom());
            WindowInsetsCompat landscape=new WindowInsetsCompat.Builder()
                    .setInsets(WindowInsetsCompat.Type.displayCutout(),Insets.of(72,0,0,0))
                    .setInsets(WindowInsetsCompat.Type.navigationBars(),Insets.of(0,0,120,0))
                    .setInsets(WindowInsetsCompat.Type.ime(),Insets.of(0,0,0,320))
                    .build();
            ViewCompat.dispatchApplyWindowInsets(root,landscape);
            assertEquals(72,root.getPaddingLeft());
            assertEquals(0,root.getPaddingTop());
            assertEquals(120,root.getPaddingRight());
            assertEquals(320,root.getPaddingBottom());
        }
    }
}
