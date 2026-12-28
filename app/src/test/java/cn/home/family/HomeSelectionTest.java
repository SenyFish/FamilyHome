package cn.home.family;
import org.junit.Test;
import static org.junit.Assert.*;

public class HomeSelectionTest {
    @Test public void aShortcutRoleDoesNotProveWhereHomeGoes() {
        HomeSelection roleOnly=new HomeSelection(false,true);
        assertFalse(roleOnly.ready());
        assertEquals("系统仍使用其他桌面",roleOnly.summary());
    }
    @Test public void shortcutGrantIsSeparateFromHome() {
        HomeSelection noHost=new HomeSelection(true,false);
        assertFalse(noHost.ready());
        assertTrue(noHost.summary().contains("快捷方式"));
    }
    @Test public void bothAreRequiredForReadyStatus() {
        assertFalse(new HomeSelection(false,false).ready());
        assertTrue(new HomeSelection(true,true).ready());
        assertEquals("已设置",new HomeSelection(true,true).summary());
    }
}
