import shama.addon.util.MirrorReplay;

public class MirrorReplayTest {
    static void check(boolean value, String message) { if (!value) throw new AssertionError(message); }
    public static void main(String[] args) {
        long[] ticks = {10, 11, 12, 13, 14};
        check(MirrorReplay.atOrBefore(ticks.length, i -> ticks[i], 9) == -1, "wait until delay is filled");
        check(MirrorReplay.atOrBefore(ticks.length, i -> ticks[i], 12) == 2, "exact delayed sample");
        check(MirrorReplay.atOrBefore(ticks.length, i -> ticks[i], 20) == 4, "last available sample");
        check(MirrorReplay.atOrBefore(0, i -> 0, 20) == -1, "empty trail");
        check(MirrorReplay.catchUp(false, 4, 3), "begin distant catchup");
        check(MirrorReplay.catchUp(true, 2.5, 3), "don't hand off too far away");
        check(!MirrorReplay.catchUp(true, 1.5, 3), "handoff near player");
        check(!MirrorReplay.catchUp(false, 2.5, 3), "hysteresis after handoff");
        var forward = MirrorReplay.movement(0, 0.2, 0, 0, true, true, false);
        check(forward.forward() && !forward.back() && !forward.jump(), "forward");
        var right = MirrorReplay.movement(-0.2, 0, 0, 0, true, true, false);
        check(right.right() && !right.left(), "right strafe");
        var jump = MirrorReplay.movement(0, 0, .42, 0, true, false, false);
        check(jump.jump() && !jump.forward(), "stationary jump");
        check(!MirrorReplay.movement(0, 0, -.1, 0, true, false, false).jump(), "walking off ledge isn't jump");
        check(MirrorReplay.movement(0, 0, .07, 0, false, false, true).jump(), "swim up");
        System.out.println("13 replay checks passed");
    }
}
