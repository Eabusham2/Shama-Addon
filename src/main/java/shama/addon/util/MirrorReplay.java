package shama.addon.util;

import java.util.function.IntToLongFunction;

/** Timing and observable movement inference, independent of the Minecraft client. */
public final class MirrorReplay {
    private MirrorReplay() {}

    public record Movement(boolean forward, boolean back, boolean left, boolean right, boolean jump) {}

    /** Latest sample at or before the requested tick, or -1 until the buffer is ready. */
    public static int atOrBefore(int size, IntToLongFunction ticks, long cutoff) {
        int lo = 0, hi = size;
        while (lo < hi) {
            int mid = (lo + hi) >>> 1;
            if (ticks.applyAsLong(mid) <= cutoff) lo = mid + 1;
            else hi = mid;
        }
        return lo - 1;
    }

    public static boolean catchUp(boolean catchingUp, double distance, double threshold) {
        return distance > (catchingUp ? 2.0 : threshold);
    }

    /** Fine alignment is separate from Baritone's coarse two-block arrival radius.
     * Avoid oscillation from normal movement and collisions with a small hysteresis band. */
    public static boolean needsAlignment(boolean aligned, double dx, double dy, double dz, boolean compareHeight) {
        double tolerance = aligned ? 0.35 : 0.20;
        return dx * dx + dz * dz > tolerance * tolerance || (compareHeight && Math.abs(dy) > 0.35);
    }

    /** A remote player sends movement and pose, not their raw keyboard state. */
    public static Movement movement(double dx, double dz, double dy, float yaw, boolean wasGround,
                                    boolean ground, boolean swimming) {
        double heading = Math.toDegrees(Math.atan2(dz, dx)) - 90;
        double rel = ((heading - yaw + 180) % 360 + 360) % 360 - 180;
        boolean moving = dx * dx + dz * dz > 0.000025;
        return new Movement(moving && Math.abs(rel) < 67.5, moving && Math.abs(rel) > 112.5,
            moving && rel < -22.5 && rel > -157.5, moving && rel > 22.5 && rel < 157.5,
            (wasGround && !ground && dy > 0.04) || (swimming && dy > 0.02));
    }
}
