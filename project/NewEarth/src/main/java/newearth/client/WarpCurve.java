package newearth.client;

/**
 * Timing of one interstellar jump, in seconds. It has no Minecraft state, so a
 * ship and the station can run it from their own clocks.
 */
public final class WarpCurve {
    public static final double CHARGE = 1.9, SURGE = 1.5, CRUISE = 2.7, EXIT = 1.8;
    /** The earliest moment at which the destination may appear. */
    public static final double READY = CHARGE + SURGE + CRUISE;

    /** Shader inputs. Distance is an integral, so it is kept between frames. */
    public double travel, stretch, light, sheath, well, flash, opacity;
    /** Hull placement: how far it has pulled ahead of the camera, its vibration, and 0 to 1 engine power. */
    public double lead, shake, power;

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
        double charge = ease(0, CHARGE, t), surge = ease(CHARGE, CHARGE + SURGE, t);
        double out = leaving < 0 ? 0 : Math.min(1, leaving / EXIT);
        double slow = 1 - ease(0, .62, out);
        stretch = surge * slow;
        travel += step * (.02 + .22 * charge + 7.5 * Math.pow(surge, 2.2)) * (.04 + .96 * slow);
        light = .85 + .15 * charge + .55 * stretch;
        sheath = ease(CHARGE * .45, CHARGE + SURGE * .85, t) * (1 - ease(0, .55, out));
        well = (.12 * charge + .88 * ease(CHARGE * .7, CHARGE + SURGE, t)) * (1 - ease(.05, .6, out));
        // Half a second of calm precedes the break-through, and only the break-through flashes.
        double hit = (t - CHARGE - SURGE * .72) / .20, back = leaving < 0 ? 9 : (leaving - .12) / .24;
        flash = .85 * Math.exp(-hit * hit) + .45 * Math.exp(-back * back);
        opacity = 1 - ease(.45, 1, out);
        power = Math.max(.35 * charge, ease(CHARGE, CHARGE + SURGE * .6, t)) * (1 - .7 * ease(0, .5, out));
        shake = .7 * charge * (1 - surge) + .25 * stretch;
        lead = -.10 * charge + .30 * surge + 9 * Math.pow(ease(.12, 1, out), 2);
    }

    public static boolean finished(double leaving) { return leaving >= EXIT; }
}
