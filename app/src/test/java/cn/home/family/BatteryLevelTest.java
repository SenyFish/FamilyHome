package cn.home.family;

import org.junit.Test;
import static org.junit.Assert.*;

public class BatteryLevelTest {
    @Test public void triggersAtBoundaryThroughZero() {
        for(int limit:new int[]{10,15,20,25,30}) {
            for(int n=0;n<=100;n++) {
                BatteryLevel unplugged=new BatteryLevel(n,false);
                assertEquals(n<=limit,unplugged.low(limit));
                assertEquals(n>limit,unplugged.rearm(limit));
                BatteryLevel powered=new BatteryLevel(n,true);
                assertFalse(powered.low(limit));
                assertTrue(powered.rearm(limit));
            }
        }
    }
    @Test public void invalidSampleIsNotZeroOrFull() {
        BatteryLevel missing=new BatteryLevel(-1,false);
        assertFalse(missing.low(20));
        assertFalse(missing.rearm(20));
    }
}
