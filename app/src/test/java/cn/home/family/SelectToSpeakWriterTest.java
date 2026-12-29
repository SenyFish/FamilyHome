package cn.home.family;

import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.util.function.BooleanSupplier;

import static cn.home.family.SelectToSpeakWriter.TARGET;
import static org.junit.Assert.*;

public class SelectToSpeakWriterTest {
    private static final String OWN = "cn.home.family/cn.home.family.FamilyService";
    @Rule public TemporaryFolder folder = new TemporaryFolder();

    // Run the production shell logic with all three Android commands replaced.
    // The only state it can read or write lives in the test's temporary folder.
    private static final String PHONE = """
            phone_id() { echo 0; }
            phone_am() { cat user; }
            phone_settings() {
              [ "$1 $2 $4 $5" = '--user 10 secure enabled_accessibility_services' ] || return 1
              case "$3" in
                get) cat services ;;
                put) [ "$#" = 6 ] || return 1
                     echo x >> writes
                     printf '%s' "$6" > services ;;
                *) return 1 ;;
              esac
            }
            """;

    private void set(String key, String value) {
        try { Files.writeString(folder.getRoot().toPath().resolve(key), value); }
        catch (IOException e) { throw new UncheckedIOException(e); }
    }

    private String get(String key) throws IOException {
        return Files.readString(folder.getRoot().toPath().resolve(key));
    }

    private Process shell(String code) throws IOException {
        return new ProcessBuilder("sh", "-c", code).directory(folder.getRoot()).start();
    }

    private void enable(String list, String overrides, BooleanSupplier stillWanted) throws IOException {
        set("user", "10");
        set("services", list);
        set("writes", "");
        String script = SelectToSpeakWriter.script(10).replace("/system/bin/", "phone_");
        SelectToSpeakWriter.run(shell(PHONE + overrides + "\n" + script), stillWanted, 5000);
    }

    @Test public void appendsOnlyToTheSelectedUsersExistingList() throws IOException {
        assertThrows(IllegalArgumentException.class, () -> SelectToSpeakWriter.script(-1));
        for (String own : new String[]{OWN, "cn.home.family/.FamilyService"}) {
            String before = "example/.Outer$Inner:" + own + ":another/.Service";
            enable(before, "", () -> true);
            assertEquals(before + ":" + TARGET, get("services"));
            assertEquals("x\n", get("writes"));
            enable(before + ":", "", () -> true);
            assertEquals(before + ":" + TARGET, get("services"));
            enable(before + ":" + TARGET + "Other", "", () -> true);
            assertEquals(before + ":" + TARGET + "Other:" + TARGET, get("services"));
        }
    }

    @Test public void anAlreadyEnabledServiceIsNeverReorderedOrRewritten() throws IOException {
        String before = TARGET + ":" + OWN + ":another/.Reader";
        enable(before, "", () -> true);
        assertEquals(before, get("services"));
        assertEquals("", get("writes"));
    }

    @Test public void cannotResurrectOurServiceOrWriteAfterPermissionChanges() throws IOException {
        for (String absent : new String[]{"null", "", OWN + "Other", "other/" + OWN}) {
            assertThrows(IOException.class, () -> enable(absent, "", () -> true));
            assertEquals("", get("writes"));
        }
        assertThrows(IOException.class, () -> enable(OWN, "phone_id() { echo 2000; }", () -> true));
        assertEquals("", get("writes"));
        assertThrows(IOException.class, () -> enable(OWN, "", () -> false));
        assertEquals("", get("writes"));
        assertThrows(IOException.class, () -> enable(OWN, "", () -> { set("user", "0"); return true; }));
        assertEquals("", get("writes"));
    }

    @Test public void aConcurrentChangeDuringAuthorizationIsPreserved() throws IOException {
        String changed = OWN + ":other/.Reader";
        IOException failure = assertThrows(IOException.class, () -> enable(OWN, "", () -> {
            set("services", changed);
            return true;
        }));
        assertTrue(failure.getMessage().contains("列表"));
        assertFalse(failure.getMessage().contains(changed));
        assertEquals(changed, get("services"));
        assertEquals("", get("writes"));
    }

    @Test public void exitZeroAloneOrARejectedWriteCannotReportSuccess() {
        assertThrows(IOException.class, () -> SelectToSpeakWriter.run(shell("exit 0"), () -> true, 5000));
        assertThrows(IOException.class, () -> SelectToSpeakWriter.run(shell("echo FH_SPEAK_OK"), () -> true, 5000));
        for (String put : new String[]{"return 0", "return 1"}) {
            String override = "phone_settings() { if [ \"$3\" = get ]; then cat services; else " + put + "; fi; }";
            IOException failure = assertThrows(IOException.class, () -> enable(OWN, override, () -> true));
            assertTrue(failure.getMessage().contains("未确认"));
        }
    }

    @Test public void unansweredRootRequestIsBounded() throws IOException, InterruptedException {
        Process waiting = shell("IFS= read -r answer");
        IOException failure = assertThrows(IOException.class,
                () -> SelectToSpeakWriter.run(waiting, () -> true, 100));
        assertTrue(failure.getMessage().contains("超时"));
        assertTrue(waiting.waitFor(2, java.util.concurrent.TimeUnit.SECONDS));
    }
}
