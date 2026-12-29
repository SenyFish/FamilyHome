package cn.home.family;

import org.junit.Test;

import java.util.regex.Pattern;

import static cn.home.family.CallInvitation.*;
import static org.junit.Assert.*;

public final class CallInvitationTest {
    private static final String INVITE = "[10295,25885,com.tencent.mm,41,NULL,0,"
            + "Notification(channel=voip_norify_channel_silent123456 flags=0x96),0]";
    private static final String CANCEL = "[0|com.tencent.mm|41|null|10295,8,1292,1292,0,-1,-1,NULL]";

    @Test public void eventFilterExcludesOtherAppsUsersTagsAndNotificationIds() {
        Pattern filter = Pattern.compile(CallInvitation.filter(0));
        assertTrue(filter.matcher(INVITE).find());
        assertTrue(filter.matcher(CANCEL).find());
        for (String bad : new String[]{INVITE.replace("mm,", "mm.fake,"), INVITE.replace(".", "x"),
                INVITE.replace("41,", "40,"), INVITE.replace("NULL,", "abc,"),
                INVITE.replace("NULL,0,", "NULL,10,"), CANCEL.replace("41|", "40|"),
                CANCEL.replace("[0|", "[10|"), "notification_enqueue " + INVITE}) {
            assertFalse(bad, filter.matcher(bad).find());
            assertFalse(bad, new CallInvitation(0).newPost(bad));
        }
    }

    @Test public void postUpdatesNeverReopenMinimizedPageButNextInvitationWorks() {
        CallInvitation state = new CallInvitation(0);
        assertTrue(state.newPost(INVITE));
        assertFalse(state.newPost(INVITE));
        assertFalse(state.newPost(CANCEL.replace("41|", "40|")));
        assertFalse(state.newPost("[0,com.tencent.mm/.ui.LauncherUI,resumeTopActivity]"));
        assertFalse(state.newPost(INVITE.replace("),0]", "),1]")));
        assertFalse(state.newPost(CANCEL));
        assertTrue(state.newPost(INVITE));
    }

    @Test public void otherProfileCanOnlyUseOwnStream() {
        CallInvitation state = new CallInvitation(10);
        assertFalse(state.newPost(INVITE));
        String post = INVITE.replace("NULL,0,", "NULL,10,");
        assertTrue(state.newPost(post));
        assertFalse(state.newPost(CANCEL));
        assertFalse(state.newPost(post));
        assertFalse(state.newPost(CANCEL.replace("[0|", "[10|")));
        assertTrue(state.newPost(post));
    }

    @Test public void sameCallIsConsumedBySystemOrTapEvenIfImmediatelyMinimized() {
        CallInvitation state = new CallInvitation(0);
        assertTrue(state.newPost(INVITE));
        for (String seen : new String[]{"[0,com.tencent.mm/.plugin.voip.ui.VideoActivity,resume]",
                "[0,com.tencent.mm/com.tencent.mm.plugin.voip.ui.VideoActivity,resume]"}) {
            assertTrue(state.resolved(seen));
            assertFalse(state.newPost(seen));
            assertFalse(state.newPost(INVITE));
        }
        assertFalse(state.resolved("[0,com.tencent.mm/.plugin.voip.ui.VideoActivityAlias,resume]"));
        assertFalse(state.resolved("[10,com.tencent.mm/.plugin.voip.ui.VideoActivity,resume]"));
        assertTrue(state.resolved(CANCEL));
    }

    @Test public void knownWechatChannelHasDynamicNumericSuffix() {
        assertTrue(channel("voip_norify_channel_silent1798333647043"));
        assertTrue(channel("voip_norify_channel_silent123456"));
        assertFalse(channel("voip_norify_channel_silent_active"));
        assertFalse(channel("reminder_channel_id"));
        assertFalse(channel(null));
    }

    @Test public void wechatForegroundServiceCanAccompanyRingingButNeverTriggersIt() {
        assertTrue(ringingService("reminder_channel_id", 0x42));
        assertFalse(ringingService("reminder_channel_id", 0x02));
        assertFalse(ringingService("reminder_channel_id", 0x40));
        assertFalse(ringingService("reminder_channel_id", 0));
        assertFalse(ringingService("different_channel", 0x42));
        assertFalse(ringingService(null, 0x42));
        CallInvitation state = new CallInvitation(0);
        String reminder = INVITE.replace(",41,", ",40,")
                .replace("voip_norify_channel_silent123456 flags=0x96", "reminder_channel_id flags=0x42");
        assertFalse(state.newPost(reminder));
        assertTrue(state.newPost(INVITE));
        assertFalse(state.newPost(reminder));
        assertFalse(state.newPost(INVITE));
        assertFalse(state.newPost(CANCEL));
        assertFalse(state.newPost(reminder));
        assertFalse(eligible(true, false, false, true, false));
    }

    @Test public void onlyFamilyUiAndItsAppsMayBeCoveredByOurCallPage() {
        String home = "cn.home.family.qa";
        assertTrue(familyForeground(home, home));
        for (Apps allowed : Apps.values()) assertTrue(familyForeground(home, allowed.pkg));
        assertFalse(familyForeground(home, "com.android.phone"));
        assertFalse(familyForeground(home, "com.android.incallui"));
        assertFalse(familyForeground(home, "com.oplus.sos"));
        assertFalse(familyForeground(home, "com.android.launcher"));
        assertFalse(familyForeground(home, "com.tencent.mm.fake"));
    }

    @Test public void requireUnlockedBrightScreenOutsideDialAndCall() {
        assertTrue(eligible(true,false,false,false,false));
        assertFalse(eligible(false,false,false,false,false));
        assertFalse(eligible(true,true,false,false,false));
        assertFalse(eligible(true,false,true,false,false));
        assertFalse(eligible(true,false,false,true,false));
        assertFalse(eligible(true,false,false,false,true));
    }

    @Test public void installedApkPathIsTheOnlyShellArgument() {
        String app = "/data/app/~~abc-xyz==/cn.home.family-AbZ==/base.apk";
        String cmd = DesktopSession.command(app);
        assertTrue(cmd.startsWith("CLASSPATH='" + app + "' exec /system/bin/app_process "));
        for (String bad : new String[]{null, "../test.apk", "/data/'test.apk", "/d/\n.apk", "/data/file"}) {
            assertThrows(IllegalStateException.class, () -> DesktopSession.command(bad));
        }
    }
}
