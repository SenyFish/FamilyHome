package cn.home.family;

import android.content.Context;
import android.content.SharedPreferences;
import android.os.UserHandle;
import android.provider.Settings;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** AOSP three-button navigation. Only set() runs a privileged command, on a worker. */
final class RecentsControl {
    private RecentsControl() {}

    static final int RECENTS = 0x01000000;
    private static final String CLAIM = "recents_owner_v1";
    private static final String CONFLICT = "多任务状态由其他设置控制，未覆盖。请先检查原有设置";
    private static final String UNKNOWN = "无法核实系统多任务状态，请检查当前用户及系统版本";
    private static final String INTERRUPTED = "上次操作中断，无法确认多任务限制归属。请重启手机后再试";
    private static final String FAILED = "多任务命令没有返回可核实的结果，请重新检查";
    private static final String TOKEN =
            "com.android.server.statusbar.StatusBarShellCommand$StatusBarShellCommandToken@";
    private static final Pattern TOKEN_ID = Pattern.compile("[0-9a-fA-F]{1,8}");

    private static SharedPreferences prefs(Context context) {
        return context.getApplicationContext().getSharedPreferences("family_navigation",Context.MODE_PRIVATE);
    }

    private static int boot(Context context) {
        return Settings.Global.getInt(context.getContentResolver(),Settings.Global.BOOT_COUNT,-1);
    }

    private static int user() {
        int id=android.os.Process.myUid()/100_000;
        if (!UserHandle.getUserHandleForUid(id*100_000).equals(android.os.Process.myUserHandle())) {
            throw new IllegalStateException("无法确认当前 Android 用户，未更改多任务设置");
        }
        return id;
    }

    static boolean requested(Context context) {
        return prefs(context).contains(CLAIM);
    }

    /** A successful read-back this boot, not a live check of another app's later changes. */
    static boolean applied(Context context) {
        try {
            Claim claim=Claim.read(prefs(context).getString(CLAIM,null));
            return claim!=null && claim.confirmed() && claim.user()==user() && claim.boot()==boot(context);
        } catch (RuntimeException unavailable) {
            return false;
        }
    }

    static synchronized void set(Context context,boolean enable) throws Exception {
        Context app=context.getApplicationContext();
        SharedPreferences store=prefs(app);
        if (!enable && !store.contains(CLAIM)) return;
        try {
            update(new Policy() {
                @Override public Claim read() { return Claim.read(store.getString(CLAIM,null)); }
                @Override public void save(Claim claim) {
                    if (!store.edit().putString(CLAIM,claim==null?null:claim.encode()).commit()) {
                        throw new IllegalStateException("无法保存多任务设置记录，请检查手机存储");
                    }
                }
                @Override public boolean home() { return HomeSelection.resolvesHere(app); }
                @Override public Session open(int user,boolean on) throws IOException {
                    return new Shell(user,on);
                }
            },boot(app),user(),enable);
        } catch (IOException | SecurityException ex) {
            throw new IllegalStateException("多任务设置读写失败，请检查 Root 授权并重新核实",ex);
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("多任务设置操作中断，请重新核实",ex);
        }
    }

    // An empty ID records an unconfirmed write. It never grants authority to clear a flag.
    record Claim(int boot,int user,String id) {
        boolean confirmed() { return !id.isEmpty(); }
        String encode() { return boot+":"+user+":"+id; }
        static Claim read(String value) {
            if (value==null) return null;
            String[] fields=value.split(":",-1);
            if (fields.length==3 && (fields[2].isEmpty() || TOKEN_ID.matcher(fields[2]).matches())) {
                try {
                    int boot=Integer.parseInt(fields[0]), user=Integer.parseInt(fields[1]);
                    if (boot>=0 && user>=0) return new Claim(boot,user,fields[2]);
                } catch (NumberFormatException bad) {
                    throw new IllegalStateException("多任务设置记录损坏，未改动系统",bad);
                }
            }
            throw new IllegalStateException("多任务设置记录损坏，未改动系统");
        }
    }

    interface Policy {
        Claim read();
        void save(Claim claim);
        boolean home();
        Session open(int user,boolean on) throws Exception;
    }

    interface Session extends AutoCloseable {
        Snapshot inspect() throws Exception;
        Result submit() throws Exception;
        @Override void close();
    }

    record Result(int code,Snapshot state) {}
    record Snapshot(String id,int what1,int what2,int other1) {
        boolean empty() { return what1==0 && what2==0; }
        boolean recentsOnly() { return what1==RECENTS && what2==0 && !id.isEmpty(); }
        boolean otherRecents() { return (other1 & RECENTS)!=0; }
    }

    static final class NotSubmitted extends IllegalStateException {
        NotSubmitted() { super("操作期间用户或系统设置已变化，未执行多任务命令"); }
    }

    static void update(Policy policy,int boot,int user,boolean enable) throws Exception {
        Claim saved=policy.read();
        if (saved==null && !enable) return;
        if (boot<0 || user<0 || (saved!=null && saved.boot()>boot)) throw new IllegalStateException("无法确认系统启动次数或用户，未改动多任务设置");
        if (saved!=null && saved.user()!=user) throw new IllegalStateException("多任务记录属于其他用户，未改动系统");
        // No shell token survives a reboot. Never prompt for Root to retire an old claim.
        boolean current=saved!=null && saved.boot()==boot;
        if (!enable && !current) { policy.save(null); return; }
        if (enable && !policy.home()) throw new IllegalStateException("请先将家人桌面设为默认桌面");

        try (Session session=policy.open(user,enable)) {
            Snapshot before=session.inspect();
            if (Thread.currentThread().isInterrupted()) throw new InterruptedException();
            if (enable && !policy.home()) throw new IllegalStateException("默认桌面已改变，未设置多任务限制");
            if (!before.empty()) {
                if (!before.recentsOnly()) throw new IllegalStateException(CONFLICT);
                if (current && !saved.confirmed()) throw new IllegalStateException(INTERRUPTED);
                if (!current || !saved.id().equals(before.id())) throw new IllegalStateException(CONFLICT);
                if (enable) return; // An explicit retry has now rechecked our live token.
            } else {
                if (!enable) {
                    policy.save(null);
                    if (before.otherRecents()) throw new IllegalStateException("本桌面未拦截，其他系统设置仍限制多任务");
                    return;
                }
                if (before.otherRecents()) throw new IllegalStateException(CONFLICT);
            }

            // Keep the confirmed owner through a release until read-back succeeds.
            // A new claim only becomes authoritative when the actual token is known.
            if (enable) policy.save(new Claim(boot,user,""));
            Result result;
            try {
                result=session.submit();
            } catch (NotSubmitted changed) {
                if (enable) policy.save(saved);
                throw changed;
            }
            Snapshot after=result.state();
            if (enable) {
                if (after.empty()) {
                    policy.save(saved!=null && !current?saved:null);
                    throw new IllegalStateException("系统未确认拦截多任务键，命令返回 "+result.code());
                }
                if (!after.recentsOnly() || (!before.id().isEmpty() && !before.id().equals(after.id()))) {
                    throw new IllegalStateException(FAILED);
                }
                policy.save(new Claim(boot,user,after.id()));
            } else {
                if (!after.empty()) throw new IllegalStateException("多任务键未恢复，请检查系统设置及 Root 授权");
                policy.save(null);
                if (after.otherRecents()) throw new IllegalStateException("本桌面已解除拦截，其他系统设置仍限制多任务");
            }
            if (result.code()!=0) {
                throw new IllegalStateException("已核实多任务状态，但系统命令返回异常，退出码 "+result.code());
            }
        }
    }

    // Filter in the privileged process. Only numbers, masks and Binder identities cross
    // into the app. In particular a "pkg" field can contain a complete window description.
    static final String FILTER = """
            /^[[:space:]]*(displayId|mDisableRecords\\.size|mCurrentUserId)=[0-9]+[[:space:]]*$/p
            /^[[:space:]]*mDisabled[12]=0x[0-9A-Fa-f]+[[:space:]]*$/p
            s/^[[:space:]]*(\\[[0-9]+\\][[:space:]]+userId=[0-9]+[[:space:]]+what1=0x[0-9A-Fa-f]+[[:space:]]+what2=0x[0-9A-Fa-f]+)[[:space:]]+pkg=.*[[:space:]]+(token=[A-Za-z0-9_.$]+@[0-9A-Fa-f]+)[[:space:]]*$/\\1 \\2/p
            """;
    private static final Pattern ROW=Pattern.compile(
            "\\[(\\d+)]\\s+userId=(\\d+)\\s+what1=0x([\\da-fA-F]{1,8})\\s+what2=0x([\\da-fA-F]{1,8})"
                    +"\\s+token=([A-Za-z0-9_.$]+@[A-Fa-f0-9]{1,8})");

    /** Match every record before trusting the shared shell token or the display's aggregate. */
    static Snapshot parse(String dump,int user) {
        int display=-1, number=-1, rows=0, current=-1, shell1=0, shell2=0, other1=0, other2=0;
        Integer state1=null,state2=null;
        String id="";
        try {
            for (String raw:dump.split("\n")) {
                String line=raw.trim();
                if (line.isEmpty()) continue;
                Matcher match=ROW.matcher(line);
                if (match.matches()) {
                    if (Integer.parseInt(match.group(1))!=rows++) throw new IllegalStateException(UNKNOWN);
                    if (Integer.parseInt(match.group(2))!=user) continue;
                    int one=Integer.parseUnsignedInt(match.group(3),16);
                    int two=Integer.parseUnsignedInt(match.group(4),16);
                    String token=match.group(5);
                    if (token.startsWith(TOKEN)) {
                        if (!id.isEmpty()) throw new IllegalStateException(UNKNOWN);
                        id=token.substring(TOKEN.length());
                        shell1=one;
                        shell2=two;
                    } else {
                        if (token.contains("StatusBarShellCommand")) throw new IllegalStateException(UNKNOWN);
                        other1|=one;
                        other2|=two;
                    }
                    continue;
                }
                int split=line.indexOf('=');
                if (split<=0) throw new IllegalStateException(UNKNOWN);
                String key=line.substring(0,split),value=line.substring(split+1);
                switch (key) {
                    case "displayId" -> display=Integer.parseInt(value);
                    case "mCurrentUserId" -> {
                        if (current!=-1) throw new IllegalStateException(UNKNOWN);
                        current=Integer.parseInt(value);
                    }
                    case "mDisableRecords.size" -> {
                        if (number!=-1) throw new IllegalStateException(UNKNOWN);
                        number=Integer.parseInt(value);
                    }
                    case "mDisabled1","mDisabled2" -> {
                        if (display<0 || !value.startsWith("0x")) throw new IllegalStateException(UNKNOWN);
                        if (display!=0) continue;
                        int flags=Integer.parseUnsignedInt(value.substring(2),16);
                        if (key.equals("mDisabled1") && state1==null) state1=flags;
                        else if (key.equals("mDisabled2") && state2==null) state2=flags;
                        else throw new IllegalStateException(UNKNOWN);
                    }
                    default -> throw new IllegalStateException(UNKNOWN);
                }
            }
        } catch (NumberFormatException bad) {
            throw new IllegalStateException(UNKNOWN,bad);
        }
        if (current!=user || rows!=number || state1==null || state2==null
                || state1!=(shell1|other1) || state2!=(shell2|other2)) {
            throw new IllegalStateException(UNKNOWN);
        }
        return new Snapshot(id,shell1,shell2,other1);
    }

    static boolean supported(String help) {
        return Pattern.compile("(?m)^\\s*send-disable-flag\\s+FLAG\\.\\.\\.\\s*$").matcher(help).find()
                && Pattern.compile("(?m)^\\s*recents\\s+-").matcher(help).find()
                && Pattern.compile("(?m)^\\s*none\\s+-").matcher(help).find();
    }

    static String script(int user,boolean on) {
        if (user<0) throw new IllegalArgumentException("Android 用户编号无效");
        return """
                [ "$(/system/bin/id -u)" = 0 ] || exit 70
                set -o pipefail
                foreground() { [ "$(/system/bin/am get-current-user </dev/null)" = #USER# ]; }
                snapshot() {
                  /system/bin/dumpsys statusbar </dev/null 2>&1 | /system/bin/sed -nE '#FILTER#'
                }
                /system/bin/cmd statusbar help </dev/null
                h=$?
                [ "$h" = 0 ] || [ "$h" = 255 ] || exit 71
                printf '\\nFH_HELP_END\\n'
                foreground || exit 72
                before=$(snapshot) || exit 73
                printf '%s\\nFH_STATE_END\\n' "$before"
                IFS= read -r request && [ "$request" = APPLY ] || exit 74
                now=$(snapshot) && [ "$now" = "$before" ] && foreground || { echo FH_CHANGED; exit 75; }
                /system/bin/cmd statusbar send-disable-flag #ACTION# </dev/null >/dev/null
                code=$?
                echo "FH_RESULT=$code"
                snapshot || exit 76
                echo FH_STATE_END
                """.replace("#USER#",Integer.toString(user)).replace("#FILTER#",FILTER)
                .replace("#ACTION#",on?"recents":"none");
    }

    private static final class Shell implements Session {
        final int user;
        final Process process;
        final BufferedReader out;

        Shell(int user,boolean on) throws IOException {
            this.user=user;
            process=new ProcessBuilder("su","-c",script(user,on)).redirectErrorStream(true).start();
            out=new BufferedReader(new InputStreamReader(process.getInputStream(),StandardCharsets.UTF_8));
        }

        private String section(String end,String error) throws IOException {
            StringBuilder data=new StringBuilder();
            String line;
            while ((line=out.readLine())!=null) {
                if (end.equals(line)) return data.toString();
                data.append(line).append('\n');
            }
            throw new IllegalStateException(error);
        }

        @Override public Snapshot inspect() throws IOException {
            String help=section("FH_HELP_END","无法读取多任务命令帮助，请检查 Root 授权");
            if (!supported(help)) throw new IllegalStateException("本机未提供单独控制多任务键的命令");
            return parse(section("FH_STATE_END",UNKNOWN),user);
        }

        @Override public Result submit() throws IOException,InterruptedException {
            process.getOutputStream().write("APPLY\n".getBytes(StandardCharsets.US_ASCII));
            process.getOutputStream().flush();
            String line=out.readLine();
            if ("FH_CHANGED".equals(line)) throw new NotSubmitted();
            if (line==null || !line.matches("FH_RESULT=[0-9]{1,3}")) throw new IllegalStateException(FAILED);
            int code=Integer.parseInt(line.substring("FH_RESULT=".length()));
            Snapshot after=parse(section("FH_STATE_END",FAILED),user);
            if (process.waitFor()!=0) throw new IllegalStateException(FAILED);
            return new Result(code,after);
        }

        @Override public void close() {
            // A preflight rejection may leave the command waiting for its APPLY line.
            process.destroy();
        }
    }
}
