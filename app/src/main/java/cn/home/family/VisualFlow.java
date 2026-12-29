package cn.home.family;

/**
 * Decisions for a user-initiated, opt-in Root call. Coordinates below come
 * from detected controls in this frame. The protocol independently rejects
 * all final actions for a rehearsal, even if this layer were to request one.
 */
final class VisualFlow {
    static final long MAX_FRAME_MS=1300;
    enum Phase { CHAT, PANEL, CHOICES, DONE }
    enum Kind { WAIT, MISMATCH, PLUS, TILE, OPTIONS }
    enum Action { WAIT, EXPAND, OPEN, VIDEO, REHEARSED, ERROR }
    // Only the first row is a target. Relative spacing preserves the full menu's
    // stability checks without exposing a second pair of actionable coordinates.
    record Spacing(int columnShift, int rowGap, int cancelGap) {
        boolean valid() {
            return columnShift >= -5 && columnShift <= 5 && rowGap >= 169 && rowGap <= 189
                    && cancelGap >= 167 && cancelGap <= 245;
        }
    }
    record View(Kind kind, int window, int x, int y, Spacing spacing, String reason) {
        static View missing(String reason) {return new View(Kind.WAIT,-1,0,0,null,reason);}
        static View mismatch(String reason) {return new View(Kind.MISMATCH,-1,0,0,null,reason);}
        static View target(Kind kind,int window,int x,int y) {return new View(kind,window,x,y,null,"");}
    }
    record Step(Action action,int x,int y,String message) {
        boolean last() {return action==Action.VIDEO;}
    }
    private static final Step WAIT=new Step(Action.WAIT,0,0,"");
    private final boolean rehearsal;
    private Phase phase=Phase.CHAT;
    private long since,until;
    private View candidate;
    private int chat=-1, dialog=-1;
    private String reason="未进入微信单聊，请核对联系人快捷方式";

    VisualFlow(boolean rehearsal,long now) {
        this.rehearsal=rehearsal;until=now+CallFlow.OPEN_MS;
    }
    Phase phase() {return phase;}
    boolean expired(long now) {return now>=until;}
    Step advance(long now,View v,long frameMs) {
        if(phase==Phase.DONE)return WAIT;
        if(expired(now))return stop(candidate==null?reason:switch(candidate.kind) {
            case PLUS -> "微信输入栏的加号位置未稳定，已停止";
            case TILE -> "微信视频通话入口位置未稳定，已停止";
            case OPTIONS -> "微信通话选择框未稳定，已停止";
            default -> reason;
        });
        if(v.kind==Kind.MISMATCH)return stop(v.reason);
        if(v.kind==Kind.WAIT) {
            candidate=null;
            if(!v.reason.isEmpty())reason=v.reason;
            return WAIT;
        }
        if(v.window<0)return stop("无法核对微信窗口，已停止");
        if(phase==Phase.PANEL && v.window!=chat)return stop("微信聊天窗口已经变化，已停止");
        if(v.kind==Kind.OPTIONS && phase!=Phase.CHOICES)return stop("请先关闭已经打开的微信菜单");
        if(v.kind==Kind.OPTIONS) {
            if(dialog!=-1 && dialog!=v.window)return stop("微信通话弹窗已变化，已停止");
            if(!RootScreen.videoCenter(v.x,v.y)||v.spacing==null||!v.spacing.valid())
                return stop("视频通话位置或菜单顺序不符，已停止");
            dialog=v.window;
        }
        if((phase==Phase.PANEL && v.kind!=Kind.TILE)
                || (phase==Phase.CHOICES && v.kind!=Kind.OPTIONS)) {
            candidate=null;
            return WAIT;
        }
        if(candidate!=null && candidate.window!=v.window)return stop("微信窗口已变更，已停止");
        // Check identity and window changes even on slow frames. A stale match
        // must never advance a phase, authorize a tap or extend its deadline.
        if(frameMs>MAX_FRAME_MS) {
            candidate=null;
            reason="微信画面核对耗时过长，已停止";
            return WAIT;
        }
        if(!v.equals(candidate)){
            candidate=v;since=now;
            return WAIT;
        }
        if(now-since<(phase==Phase.CHAT?CallFlow.ENTRY_STABLE_MS:CallFlow.STABLE_MS))return WAIT;
        candidate=null;
        until=now+CallFlow.STEP_MS;
        if(v.kind==Kind.PLUS){
            chat=v.window;
            phase=Phase.PANEL;
            reason="未识别到单人聊天的通话入口，已停止";
            return new Step(Action.EXPAND,v.x,v.y,"");
        }
        if(v.kind==Kind.TILE){
            chat=v.window;
            phase=Phase.CHOICES;
            reason="没有核对到三项微信通话菜单，已停止";
            return new Step(Action.OPEN,v.x,v.y,"");
        }
        phase=Phase.DONE;
        if(rehearsal)return new Step(Action.REHEARSED,0,0,"演练通过，已停在拨出前，没有呼叫");
        return new Step(Action.VIDEO,v.x,v.y,"已点选微信视频通话，请在微信查看连接状态");
    }
    private Step stop(String message) {
        phase=Phase.DONE;
        return new Step(Action.ERROR,0,0,message);
    }
}
