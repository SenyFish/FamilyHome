package cn.home.family;

import org.junit.Test;
import java.io.IOException;
import static cn.home.family.RecentsControl.*;
import static org.junit.Assert.*;

/** Pure JVM tests. No Root process, Android system service or device is used. */
public final class RecentsControlTest {
    private static final String TOKEN="com.android.server.statusbar.StatusBarShellCommand$StatusBarShellCommandToken@";
    private static final String ID="36ee8fd";
    private static final String HELP="""
              send-disable-flag FLAG...
                Send zero or more disable flags (parsed individually) to StatusBarManager
                    none                - re-enables all components
                    recents             - disable recents/overview
            """;
    // Fields remaining after the on-device sed filter, including an unrelated SystemUI token.
    private static final String DUMP="""
              displayId=0
                mDisabled1=0x1000000
                mDisabled2=0x0
              mDisableRecords.size=2
                [0] userId=0 what1=0x00000000 what2=0x00000000 token=android.os.BinderProxy@f2532a8
                [1] userId=0 what1=0x01000000 what2=0x00000000 token=com.android.server.statusbar.StatusBarShellCommand$StatusBarShellCommandToken@36ee8fd
              mCurrentUserId=0
            """;
    private static final Snapshot EMPTY=new Snapshot("",0,0,0);
    private static final Snapshot ZERO=new Snapshot(ID,0,0,0);
    private static final Snapshot OURS=new Snapshot(ID,RECENTS,0,0);
    private static final Claim ACTIVE=new Claim(7,0,ID);

    @Test public void checkCapabilitiesAndGenerateOnlyTheRequestedOperation() {
        assertTrue(supported(HELP));
        for (String term:new String[]{"send-disable-flag","FLAG...","none","recents"}) {
            assertFalse(supported(HELP.replace(term,"invalid")));
        }
        String on=script(12,true),off=script(0,false);
        assertEquals(1,on.split("send-disable-flag",-1).length-1);
        assertTrue(on.contains("send-disable-flag recents "));
        assertTrue(off.contains("send-disable-flag none "));
        assertFalse(on.contains("disable-for-setup"));
        assertFalse(on.contains("send-disable-flag home"));
        assertTrue(on.contains("get-current-user </dev/null)\" = 12"));
        assertTrue(on.indexOf("cmd statusbar help")<on.indexOf("before=$(snapshot)"));
        assertTrue(on.indexOf("read -r request")<on.indexOf("now=$(snapshot)"));
        assertTrue(on.indexOf("now=$(snapshot)")<on.indexOf("cmd statusbar send-disable-flag"));
        assertTrue(on.contains("dumpsys statusbar </dev/null 2>&1 | /system/bin/sed -nE"));
        assertFalse(on.contains("mIcons"));
        assertThrows(IllegalArgumentException.class,()->script(-1,true));
    }

    @Test public void readsAndroid13MasksAndOnlyCurrentUsersShellToken() {
        assertEquals(OURS,parse(DUMP,0));
        assertEquals(ZERO,parse(DUMP.replace("0x01000000","0x00000000").replace("0x1000000","0x0"),0));
        String multi=DUMP.replace("size=2","size=3").replace("mCurrentUserId",
                "[2] userId=11 what1=0x00400000 what2=0x00000040 token="+TOKEN+"00001234\nmCurrentUserId");
        assertEquals(OURS,parse(multi,0));
        String external=DUMP.replace("0x1000000","0x81000000").replace("0x0\n","0x40\n")
                .replace("[0] userId=0 what1=0x00000000 what2=0x00000000",
                        "[0] userId=0 what1=0x80000000 what2=0x00000040");
        assertEquals(new Snapshot(ID,RECENTS,0,0x80000000),parse(external,0));
        assertEquals(EMPTY,parse("displayId=0\nmDisabled1=0x0\nmDisabled2=0x0\n"
                +"displayId=1\nmDisabled1=0x1000000\nmDisabled2=0x0\n"
                +"mDisableRecords.size=0\nmCurrentUserId=0",0));
    }

    @Test public void refusesPartialOrAmbiguousReadbacks() {
        for (String value:new String[]{"",DUMP.replace("size=2","size=3"),
                DUMP.replace("0x1000000","0x0"),DUMP.replace("displayId=0","displayId=1"),
                DUMP.replace("mCurrentUserId=0","mCurrentUserId=1"),DUMP.replace("[0]","[1]"),
                DUMP.replace("android.os.BinderProxy@",TOKEN),DUMP.replace("token="+TOKEN,"token=unknown:"),
                DUMP.replace("mDisabled2=0x0","mDisabled2=0x1"),DUMP.replace(ID,"invalid")}) {
            assertThrows(IllegalStateException.class,()->parse(value,0));
        }
        assertThrows(IllegalStateException.class,()->parse(DUMP,10));
        assertEquals(ACTIVE,Claim.read(ACTIVE.encode()));
        assertFalse(Claim.read("7:0:").confirmed());
        for (String bad:new String[]{"7:0","7:0:xyz","-1:0:abc","x:0:abc","7:0:abc:1"}) {
            assertThrows(IllegalStateException.class,()->Claim.read(bad));
        }
    }

    private static final class TestPolicy implements Policy {
        Claim saved;
        Snapshot state=EMPTY,after;
        int opened,writes,closed,code;
        boolean home=true,homeChanged,interrupted,stale,readOnly;
        @Override public Claim read() { return saved; }
        @Override public void save(Claim value) {
            if (readOnly) throw new IllegalStateException("无法保存");
            saved=value;
        }
        @Override public boolean home() { return home; }
        @Override public Session open(int user,boolean on) {
            opened++;
            return new Session() {
                @Override public Snapshot inspect() {
                    if (homeChanged) home=false;
                    return state;
                }
                @Override public Result submit() throws Exception {
                    assertNotNull(saved);
                    assertEquals(!on,saved.confirmed());
                    if (stale) throw new NotSubmitted();
                    writes++;
                    state=after!=null?after:on?OURS:ZERO;
                    if (interrupted) throw new IOException("读取中断");
                    return new Result(code,state);
                }
                @Override public void close() { closed++; }
            };
        }
        void apply(boolean on) throws Exception { update(this,7,0,on); }
    }

    @Test public void idempotentRetriesRecheckLiveStateAndRestoreAnEmptyToken() throws Exception {
        TestPolicy p=new TestPolicy();
        p.apply(true);
        assertEquals(ACTIVE,p.saved);
        p.apply(true);
        assertEquals(2,p.opened);
        assertEquals(1,p.writes);
        p.home=false;
        p.apply(false);
        assertNull(p.saved);
        p.apply(false);
        assertEquals(3,p.opened);
        assertEquals(2,p.writes);
        assertEquals(p.opened,p.closed);
    }

    @Test public void noRootForOldBootReleaseNoRequestWrongUserOrUnknownBoot() throws Exception {
        TestPolicy p=new TestPolicy();
        p.apply(false);
        p.saved=ACTIVE;
        assertThrows(IllegalStateException.class,()->update(p,-1,0,false));
        assertThrows(IllegalStateException.class,()->update(p,6,0,false));
        assertThrows(IllegalStateException.class,()->update(p,7,9,false));
        update(p,8,0,false);
        assertNull(p.saved);
        p.home=false;
        assertThrows(IllegalStateException.class,()->p.apply(true));
        assertEquals(0,p.opened);
    }

    @Test public void newBootCanReapplyButCannotClaimExistingForeignFlag() throws Exception {
        TestPolicy p=new TestPolicy();
        p.saved=ACTIVE;
        p.state=OURS;
        assertThrows(IllegalStateException.class,()->update(p,8,0,true));
        assertEquals(0,p.writes);
        p.state=EMPTY;
        update(p,8,0,true);
        assertEquals(new Claim(8,0,ID),p.saved);
        assertEquals(1,p.writes);
    }

    @Test public void neverOverwriteShellFlagsEvenWithAPreviousClaim() {
        for (Snapshot state:new Snapshot[]{new Snapshot(ID,RECENTS|0x00200000,0,0),
                new Snapshot(ID,RECENTS,1,0),new Snapshot(ID,0,1,0),
                new Snapshot("abc",RECENTS,0,0)}) {
            TestPolicy p=new TestPolicy();
            p.saved=ACTIVE;
            p.state=state;
            assertThrows(IllegalStateException.class,()->p.apply(true));
            assertThrows(IllegalStateException.class,()->p.apply(false));
            assertEquals(0,p.writes);
            assertEquals(ACTIVE,p.saved);
        }
        for (Snapshot state:new Snapshot[]{OURS,new Snapshot("",0,0,RECENTS)}) {
            TestPolicy p=new TestPolicy();
            p.state=state;
            assertThrows(IllegalStateException.class,()->p.apply(true));
            assertNull(p.saved);
            assertEquals(0,p.writes);
        }
    }

    @Test public void changesDuringRootPromptOrBeforeSubmissionNeverWrite() {
        for(int i=0;i<3;i++) {
            TestPolicy p=new TestPolicy();
            p.homeChanged=i==0;
            p.stale=i==1;
            p.readOnly=i==2;
            assertThrows(IllegalStateException.class,()->p.apply(true));
            assertNull(p.saved);
            assertEquals(0,p.writes);
            assertEquals(p.opened,p.closed);
        }
    }

    @Test public void shellExitCodeAloneCannotConfirmAnOperation() throws Exception {
        TestPolicy p=new TestPolicy();
        p.after=ZERO;
        assertThrows(IllegalStateException.class,()->p.apply(true));
        assertNull(p.saved);
        p.after=OURS;
        p.apply(true);
        assertThrows(IllegalStateException.class,()->p.apply(false));
        assertEquals(ACTIVE,p.saved);
        p.after=ZERO;
        p.code=1;
        assertThrows(IllegalStateException.class,()->p.apply(false));
        assertNull(p.saved);
    }

    @Test public void interruptedFirstWriteNeverClaimsAnUnknownToken() throws Exception {
        TestPolicy p=new TestPolicy();
        p.interrupted=true;
        assertThrows(IOException.class,()->p.apply(true));
        assertFalse(p.saved.confirmed());
        p.interrupted=false;
        assertThrows(IllegalStateException.class,()->p.apply(true));
        assertThrows(IllegalStateException.class,()->p.apply(false));
        assertEquals(1,p.writes);
        p.state=EMPTY;
        p.apply(true);
        assertEquals(ACTIVE,p.saved);
        p.interrupted=true;
        assertThrows(IOException.class,()->p.apply(false));
        assertEquals(ACTIVE,p.saved);
        p.interrupted=false;
        p.apply(false);
        assertNull(p.saved);
        assertEquals(3,p.writes);
    }

    @Test public void releaseOnlyOurTokenAndReportRemainingExternalRestriction() {
        TestPolicy p=new TestPolicy();
        p.saved=ACTIVE;
        p.state=new Snapshot(ID,RECENTS,0,RECENTS);
        p.after=new Snapshot(ID,0,0,RECENTS);
        assertThrows(IllegalStateException.class,()->p.apply(false));
        assertNull(p.saved);
        assertTrue(p.state.otherRecents());
        assertEquals(1,p.writes);
    }

    @Test public void lostOwnerNeverMistakesAnotherRestrictionForACompleteRelease() {
        TestPolicy p=new TestPolicy();
        p.saved=ACTIVE;
        p.state=new Snapshot("",0,0,RECENTS);
        assertThrows(IllegalStateException.class,()->p.apply(false));
        assertNull(p.saved);
        assertEquals(0,p.writes);
    }

    @Test public void changedShellTokenAfterWritingNeverConfersOwnership() {
        TestPolicy p=new TestPolicy();
        p.state=ZERO;
        p.after=new Snapshot("42",RECENTS,0,0);
        assertThrows(IllegalStateException.class,()->p.apply(true));
        assertFalse(p.saved.confirmed());
        assertThrows(IllegalStateException.class,()->p.apply(false));
        assertEquals(1,p.writes);
    }

    @Test public void unrelatedTokenMasksRemainInEffectAcrossBothOperations() throws Exception {
        TestPolicy p=new TestPolicy();
        int unrelated=0x00240000;
        p.state=new Snapshot("",0,0,unrelated);
        p.after=new Snapshot(ID,RECENTS,0,unrelated);
        p.apply(true);
        assertEquals(unrelated,p.state.other1());
        p.after=new Snapshot(ID,0,0,unrelated);
        p.apply(false);
        assertEquals(unrelated,p.state.other1());
        assertNull(p.saved);
    }
}
