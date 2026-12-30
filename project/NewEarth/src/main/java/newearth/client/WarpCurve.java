package newearth.client;

/**
 * Timing of one interstellar jump, in seconds. It has no Minecraft state, so a
 * ship and the station can run it from their own clocks.
 */
public final class WarpCurve {
    public static final double CHARGE = 1.9, SURGE = 1.5, CRUISE = 2.7, EXIT = 1.8;
    /** The earliest moment at which the destination may appear. */
    public static final double READY = CHARGE + SURGE + CRUISE;
    /** The middle of the break-through, in seconds since departure, and of the return, in seconds since the exit began. */
    static final double BREAK = CHARGE + .3, RETURN = .22;
    /** The fraction of the exit at which the ship has vanished ahead and the destination begins to show. */
    static final double GONE = .45;

    /** Shader inputs. Distance is an integral, so it is kept between frames. */
    public double travel, stretch, light, sheath, well, flash, opacity;
    /** Hull placement: how far it has pulled ahead of the camera, its vibration, 0 to 1 engine power, and its size as it vanishes. */
    public double lead, shake, power, size;

    static double ease(double from, double to, double t) {
        t = Math.max(0, Math.min(1, (t - from) / (to - from)));
        return t * t * (3 - 2 * t);
    }

    /**
     * @param t seconds since departure
     * @param leaving seconds since the exit began, or a negative value while still under way
     * @param step seconds since the previous frame
     */
    public void advance(double t, double leaving, double step) {
        double charge = ease(0, CHARGE, t);
        // One blow at BREAK carries everything: the engines, the hull, the flash and the first length of the
        // light rise together. The rest of the surge only draws the lines out to their full length.
        double kick = ease(CHARGE, 2 * BREAK - CHARGE, t), surge = .8 * kick + .2 * ease(CHARGE, CHARGE + SURGE, t);
        double out = leaving < 0 ? 0 : Math.min(1, leaving / EXIT);
        double slow = 1 - ease(.02, .5, out);
        stretch = surge * slow;
        travel += step * (.02 + .22 * charge + 7.5 * Math.pow(surge, 2.2)) * (.04 + .96 * slow);
        light = .85 + .15 * charge + .55 * stretch;
        sheath = ease(CHARGE * .45, 2 * BREAK - CHARGE, t) * (1 - ease(0, .45, out));
        well = (.12 * charge + .88 * ease(CHARGE * .7, 2 * BREAK - CHARGE, t)) * (1 - ease(.02, .45, out));
        double hit = (t - BREAK) / .20, back = leaving < 0 ? 9 : (leaving - RETURN) / .09;
        flash = .85 * Math.exp(-hit * hit) + .55 * Math.exp(-back * back);
        opacity = 1 - ease(GONE, 1, out);
        // The ship leaves at full power. Its engines only fade once it is far ahead.
        power = (.35 * charge + .65 * kick) * (1 - .7 * ease(.30, .5, out));
        shake = .7 * charge * (1 - kick) + .6 * Math.exp(-hit * hit) + .25 * stretch;
        // It darts forward at the blow, the camera catches up, and at the exit it is out of sight before the sky fades.
        lead = -.10 * charge * (1 - kick) + .85 * kick - .55 * ease(2 * BREAK - CHARGE, CHARGE + SURGE + .6, t)
                + 23 * Math.pow(ease(0, GONE, out), 1.3);
        size = 1 - ease(GONE - .1, GONE, out);
    }

    public static boolean finished(double leaving) { return leaving >= EXIT; }
}
