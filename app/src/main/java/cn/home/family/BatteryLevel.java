package cn.home.family;

import android.content.Intent;
import android.os.BatteryManager;

final class BatteryLevel {
    final int percent;
    final boolean powered;
    BatteryLevel(int percent, boolean powered) {
        this.percent=percent;
        this.powered=powered;
    }
    static BatteryLevel from(Intent data) {
        int level = data.getIntExtra(BatteryManager.EXTRA_LEVEL, -1);
        int scale = data.getIntExtra(BatteryManager.EXTRA_SCALE, -1);
        // EXTRA_STATUS can still be CHARGING on the first broadcast after unplugging.
        // EXTRA_PLUGGED describes whether an actual power source is connected.
        boolean supplied = data.getIntExtra(BatteryManager.EXTRA_PLUGGED,0)!=0;
        int pct = level < 0 || scale <= 0 || level > scale ? -1 : (int)(100L*level/scale);
        return new BatteryLevel(pct,supplied);
    }
    boolean low(int threshold) { return percent>=0 && percent<=threshold && !powered; }
    boolean rearm(int threshold) { return powered || percent>threshold; }
}
