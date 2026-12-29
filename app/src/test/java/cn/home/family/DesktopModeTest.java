package cn.home.family;

import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;

import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class)
@Config(sdk=33)
public final class DesktopModeTest {
    @Test public void onlyFreshLauncherIntentAsksForRestoration() {
        Intent open = new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER);
        assertTrue(HomeActivity.launcherIcon(open));
        assertFalse(HomeActivity.launcherIcon(null));
        assertFalse(HomeActivity.launcherIcon(new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME)));
        assertFalse(HomeActivity.launcherIcon(new Intent(Intent.ACTION_VIEW).addCategory(Intent.CATEGORY_LAUNCHER)));
        assertFalse(HomeActivity.launcherIcon(new Intent(open).addCategory(Intent.CATEGORY_HOME)));
        assertFalse(HomeActivity.launcherIcon(new Intent(open).addFlags(Intent.FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY)));
    }

    @Test public void temporaryDesktopSurvivesRestartWithoutChangingRecentsPreference() {
        House app = (House)RuntimeEnvironment.getApplication();
        SharedPreferences prefs = app.getSharedPreferences("family_navigation", Context.MODE_PRIVATE);
        prefs.edit().clear().commit();
        assertTrue(app.navigation.recent());
        assertFalse(app.navigation.temporary());
        prefs.edit().putBoolean("block_recents_v2", false)
                .putString("temporary_stock_home", "com.android.launcher/com.android.launcher.Launcher").commit();
        Navigation restarted = new Navigation(app);
        restarted.serviceReady();
        restarted.unlocked();
        assertTrue(restarted.temporary());
        assertFalse(restarted.running());
        assertFalse(restarted.recent());
        assertEquals("已暂停", restarted.status());
        prefs.edit().remove("temporary_stock_home").commit();
        assertFalse(restarted.temporary());
        assertFalse(restarted.recent());
    }
}
