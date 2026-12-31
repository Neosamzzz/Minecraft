package newearth.preview;

import static org.lwjgl.opengl.GL11.*;

import java.awt.Color;
import java.awt.Font;
import java.awt.FontMetrics;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.image.BufferedImage;
import java.util.ArrayList;
import java.util.Collections;
import java.util.EnumMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import net.minecraft.client.renderer.BufferBuilder;
import net.minecraft.client.renderer.Tessellator;
import net.minecraft.client.renderer.vertex.DefaultVertexFormats;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.util.math.BlockPos;
import newearth.client.WarpCurve;

/**
 * The finished station above the terminal of a ground hall: its world, its elevators and the move under way.
 * It only reads what the server reports. Without a report there is no station in the picture.
 */
final class RouteProjection {
    static final int SEA = 0x47ddd8, ICE = 0xb1eeff, LIVE = 0xffb04a, STEEL = 0xa9c4d4, HOME = 0xffc861;
    /** Radii of a globe from its surface to the top of a connected shaft, and to a station that has let go. */
    static final double SHAFT = .72, LIFT = .22;
    static final int COUNTDOWN = 200;

    // The halls in one dimension share their world, so they also share this state.
    private static Object report;
    private static List<LiftSite> sites = Collections.emptyList();
    private static LiftSite target;
    private static int countdown, sailing;
    private static double reported, flown, changed, arrived = -99;
    private static OrbitSurface home;
    private static Voyage voyage;
    private static Map<OrbitSurface, double[]> from = new EnumMap<>(OrbitSurface.class), to = from;

    private RouteProjection() { }

    /** Takes over the latest report. Seconds may only run ahead of it by a moment, never into the berth. */
    static void follow(Object source, List<LiftSite> list, int index, int waiting, int left, LiftSite own, double now) {
        if (source != report || own.planet != home) {
            LiftSite before = sites.isEmpty() ? null : sites.get(0);
            Map<OrbitSurface, double[]> shown = worlds(now);
            boolean known = report != null && own.planet == home;
            if (known && !same(before, list.get(0))) arrived = now;
            report = source;
            home = own.planet;
            sites = new ArrayList<>(list);
            target = index > 0 && index < list.size() ? list.get(index) : null;
            countdown = waiting;
            sailing = target == null ? 0 : left;
            reported = now;
            Map<OrbitSurface, double[]> next = layout();
            if (!known) changed = -99;
            else if (!next.keySet().equals(to.keySet()) || !matches(next, to)) {
                from = shown;
                changed = now;
            }
            to = next;
            flown = sailing > 0 ? (StationProject.duration(sites.get(0), target) - sailing) / 20. : 0;
            voyage = sailing > 0 ? Voyage.resume(sites.get(0).planet, target.planet, true, flown) : null;
        }
        if (voyage == null) return;
        double end = StationProject.duration(sites.get(0), target) / 20. - .1;
        double at = Math.min(end, (StationProject.duration(sites.get(0), target) - sailing) / 20. + Math.min(1.5, now - reported));
        if (at > flown) {
            voyage.advance(at - flown, true);
            flown = at;
        }
    }

    static void forget() {
        report = null;
        sites = Collections.emptyList();
        target = null;
        voyage = null;
        home = null;
        from = to = new EnumMap<>(OrbitSurface.class);
        arrived = -99;
    }

    static boolean same(LiftSite a, LiftSite b) {
        return a != null && b != null && a.dimension == b.dimension && a.centre.equals(b.centre);
    }

    private static boolean matches(Map<OrbitSurface, double[]> a, Map<OrbitSurface, double[]> b) {
        for (OrbitSurface w : a.keySet()) if (!java.util.Arrays.equals(a.get(w), b.get(w))) return false;
        return true;
    }

    /** Centre and radius of each world. One world fills the table, a route runs from left to right. */
    private static Map<OrbitSurface, double[]> layout() {
        Map<OrbitSurface, double[]> map = new EnumMap<>(OrbitSurface.class);
        OrbitSurface origin = sites.get(0).planet, next = target == null ? origin : target.planet;
        if (next != origin) {
            map.put(origin, new double[]{-.63, .80, 0, .34});
            map.put(next, new double[]{.63, .80, 0, .34});
            if (!map.containsKey(home)) map.put(home, new double[]{0, .46, .60, .17});
        } else if (home == origin) map.put(origin, new double[]{0, .92, 0, .52});
        else {
            map.put(origin, new double[]{-.24, .96, -.08, .46});
            map.put(home, new double[]{.72, .56, .36, .22});
        }
        return map;
    }

    private static Map<OrbitSurface, double[]> worlds(double now) {
        return blend(from, to, OrbitalLift.ease((now - changed) / 1.1));
    }

    static Map<OrbitSurface, double[]> blend(Map<OrbitSurface, double[]> from, Map<OrbitSurface, double[]> to, double t) {
        if (t >= 1) return to;
        Map<OrbitSurface, double[]> map = new EnumMap<>(OrbitSurface.class);
        for (OrbitSurface w : OrbitSurface.values()) {
            double[] a = from.get(w), b = to.get(w);
            if (a == null && b == null) continue;
            // A world on the table keeps its place in the map, however small it still is.
            boolean stays = b != null;
            if (a == null) a = new double[]{b[0], b[1], b[2], 0};
            if (b == null) b = new double[]{a[0], a[1], a[2], 0};
            double[] c = new double[4];
            for (int i = 0; i < 4; i++) c[i] = a[i] + (b[i] - a[i]) * t;
            if (stays || c[3] > .01) map.put(w, c);
        }
        return map;
    }

    /** Elevators keep their true bearings from each other. Distances are drawn closer together. */
    static double[] bearing(LiftSite site) { return bearing(site, sites); }

    static double[] bearing(LiftSite site, List<LiftSite> sites) {
        double x = 0, z = 0, far = 0;
        int n = 0;
        for (LiftSite s : sites) if (s.dimension == site.dimension) {
            x += s.centre.getX();
            z += s.centre.getZ();
            n++;
        }
        if (n > 0) { x /= n; z /= n; }
        for (LiftSite s : sites) if (s.dimension == site.dimension)
            far = Math.max(far, Math.hypot(s.centre.getX() - x, s.centre.getZ() - z));
        double dx = site.centre.getX() - x, dz = site.centre.getZ() - z, d = Math.hypot(dx, dz);
        if (n < 2 || d < 1) return Globe.lean(0, 1, 0);
        double polar = Math.toRadians(42) * Math.sqrt(d / far);
        return Globe.lean(Math.sin(polar) * dx / d, Math.cos(polar), Math.sin(polar) * dz / d);
    }

    /** How far along the route the station is, from 0 to 1. */
    static double along() { return voyage == null ? 0 : along(voyage); }

    static double along(Voyage voyage) {
        if (voyage.route == Voyage.Route.SHIFT) return voyage.slide();
        boolean far = voyage.route == Voyage.Route.CROSSING;
        double half = far ? .40 : .5, p = voyage.part;
        switch (voyage.stage) {
            case DEPART: return half * p * p;
            case JUMP: return half + (1 - 2 * half) * Math.min(1, voyage.jumping / (WarpCurve.READY + WarpCurve.EXIT));
            case APPROACH: return 1 - half * (1 - p) * (1 - p);
            case CAPTURE: return 1;
            default: return 0;
        }
    }

    /** The foot of the station at this fraction of the route, its up vector and its size. */
    static double[] place(Map<OrbitSurface, double[]> worlds, double u, double lift) {
        LiftSite origin = sites.get(0);
        double[] n = bearing(origin), c = worlds.get(origin.planet);
        if (target == null) return berth(c, n, lift, 0);
        return place(c, n, worlds.get(target.planet), bearing(target), u, lift, .55, 0);
    }

    /** From bearing n on world c to bearing m on world d. The route leaves and arrives upright and bends by the given rise. */
    static double[] place(double[] c, double[] n, double[] d, double[] m, double u, double lift, double rise, double least) {
        if (u <= 0) return berth(c, n, lift, least);
        if (u >= 1) return berth(d, m, lift, least);
        double[] out = new double[7];
        if (c == d) {
            double dot = Math.max(-1, Math.min(1, n[0] * m[0] + n[1] * m[1] + n[2] * m[2])), a = Math.acos(dot);
            double p = a < 1e-3 ? 1 - u : Math.sin((1 - u) * a) / Math.sin(a), q = a < 1e-3 ? u : Math.sin(u * a) / Math.sin(a);
            double[] up = {n[0] * p + m[0] * q, n[1] * p + m[1] * q, n[2] * p + m[2] * q};
            return berth(c, up, lift + .12 * Math.sin(Math.PI * u), least);
        }
        double[] a = berth(c, n, lift, least), b = berth(d, m, lift, least);
        double v = 1 - u, length = 0;
        for (int i = 0; i < 3; i++) {
            out[i] = v * v * v * a[i] + 3 * v * v * u * (a[i] + n[i] * rise) + 3 * v * u * u * (b[i] + m[i] * rise) + u * u * u * b[i];
            out[3 + i] = v * n[i] + u * m[i];
            length += out[3 + i] * out[3 + i];
        }
        for (int i = 3; i < 6; i++) out[i] /= Math.sqrt(length);
        out[6] = v * a[6] + u * b[6];
        return out;
    }

    /** The station is never drawn smaller than the given size, or it would vanish over a little world. */
    private static double[] berth(double[] c, double[] n, double lift, double least) {
        double far = c[3] * (1 + SHAFT + lift);
        return new double[]{c[0] + n[0] * far, c[1] + n[1] * far, c[2] + n[2] * far, n[0], n[1], n[2], Math.max(least, c[3] * .56)};
    }

    private static double lift() { return voyage == null ? 0 : lift(voyage); }

    static double lift(Voyage voyage) { return LIFT * Math.min(1, voyage.gap() / 26); }

    /** The station right now, for the picture and for its check. */
    static double[] station(double now) { return place(worlds(now), along(), lift()); }

    /** What the picture says without its lettering: a berth, a wait, or a stage of the voyage. */
    static String state() {
        return voyage != null ? voyage.stage.name() : target != null ? "WAITING" : sites.isEmpty() ? "NONE" : "DOCKED";
    }

    // --- drawing. Coordinates are blocks above the projector, +Z towards the entrance.

    static void draw(LiftSite own, double x, double y, double z, double now) {
        Map<OrbitSurface, double[]> worlds = worlds(now);
        double[] eye = {x, y, z};
        boolean near = x * x + y * y + z * z < 100;
        Tessellator t = Tessellator.getInstance();
        BufferBuilder b = t.getBuffer();
        glDisable(GL_TEXTURE_2D);
        glShadeModel(GL_SMOOTH);
        glDisable(GL_BLEND);
        glDepthMask(true);
        b.begin(GL_QUADS, DefaultVertexFormats.POSITION_COLOR);
        solid(b, worlds, own, now, near);
        t.draw();
        glEnable(GL_BLEND);
        glDisable(GL_ALPHA_TEST);
        glDepthMask(false);
        glBlendFunc(GL_SRC_ALPHA, GL_ONE);
        b.begin(GL_QUADS, DefaultVertexFormats.POSITION_COLOR);
        glow(b, worlds, own, eye, now);
        t.draw();
        glBlendFunc(GL_SRC_ALPHA, GL_ONE_MINUS_SRC_ALPHA);
        labels(worlds, own, eye);
    }

    static void solid(BufferBuilder b, Map<OrbitSurface, double[]> worlds, LiftSite own, double now, boolean near) {
        for (Map.Entry<OrbitSurface, double[]> w : worlds.entrySet()) {
            double[] c = w.getValue();
            Globe.draw(b, w.getKey(), c[0], c[1], c[2], c[3], near);
        }
        for (LiftSite s : sites) {
            double[] c = worlds.get(s.planet);
            if (c == null) continue;
            double[] n = bearing(s);
            double link = link(s), top = 1 + SHAFT * (.5 + .5 * link);
            Frame f = new Frame(c, n, c[3]);
            f.tube(b, .045, .8, .036, top, 6, same(s, own) ? HOME : STEEL);
            f.tube(b, .085, .97, .06, 1.05, 6, same(s, own) ? HOME : 0x5d7484);
            collar(b, f, top, latch(s), same(s, sites.get(0)) || same(s, target));
        }
        double[] p = place(worlds, along(), lift());
        miniature(b, new Frame(p, new double[]{p[3], p[4], p[5]}, p[6]));
    }

    /** 1 where the shaft reaches up to the station. */
    private static double link(LiftSite s) {
        double u = along();
        if (same(s, sites.get(0))) return voyage == null ? 1 : 1 - OrbitalLift.ease(u / .3);
        return voyage != null && same(s, target) ? OrbitalLift.ease((u - .7) / .3) : 0;
    }

    private static double latch(LiftSite s) {
        if (voyage == null) return same(s, sites.get(0)) ? 1 : 0;
        boolean ending = voyage.stage == Voyage.Stage.CAPTURE;
        return same(s, ending ? target : sites.get(0)) ? voyage.latch() : 0;
    }

    /** Three jaws around the top of a shaft. Closed they form one ring. */
    static void collar(BufferBuilder b, Frame f, double y, double latch, boolean live) {
        double r = .085 + .10 * (1 - latch), span = Math.PI / 3 * (.62 + .38 * latch);
        int rgb = latch > .98 ? 0x5ff0c8 : live ? LIVE : 0x6f8796;
        for (int jaw = 0; jaw < 3; jaw++) for (int i = 0; i < 6; i++) {
            double a = jaw * 2 * Math.PI / 3 - span + 2 * span * i / 6, e = a + 2 * span / 6;
            f.wall(b, a, e, r, y - .045, r, y + .02, rgb);
            f.wall(b, a, e, r, y + .02, r - .03, y + .02, rgb);
            f.wall(b, a, e, r - .03, y + .02, r - .03, y - .045, rgb);
        }
    }

    /** Two rings, eight spokes, a spindle, wings and the drive section in the south. Unit: the radius of the outer ring. */
    static void miniature(BufferBuilder b, Frame f) {
        f.y = .235;
        f.hoop(b, .94, 1.03, -.005, .06, 40, 0xdcecf5);
        f.hoop(b, .44, .51, -.03, .03, 28, 0xc4dbe8);
        for (int i = 0; i < 8; i++) f.beam(b, i * Math.PI / 4, .07, .96, -.012, .024, .022, 0x8fb0c4);
        f.tube(b, .055, -.235, .075, -.06, 8, 0x9db7c8);
        f.tube(b, .075, -.06, .085, .10, 8, 0xe6f2f8);
        f.tube(b, .085, .10, .03, .24, 8, 0xb9cfdc);
        f.box(b, -.045, .045, -.15, .03, .50, .74, 0xf0c08a);
        f.box(b, -.03, .03, -.23, -.15, .60, .68, 0x5b6f80);
        for (int s = -1; s <= 1; s += 2) f.box(b, s > 0 ? .55 : -.90, s > 0 ? .90 : -.55, .02, .035, -.20, .20, 0x4f8fe6);
        f.y = 0;
    }

    /** A local frame that stands on a globe or carries the station. Its Z axis points south along the ground. */
    static final class Frame {
        final double[] o, u, e, s = new double[3];
        final double k;
        double y;

        Frame(double[] origin, double[] up, double scale) {
            o = origin;
            u = up;
            k = scale;
            double[] south = Globe.lean(0, 0, 1);
            double d = south[0] * u[0] + south[1] * u[1] + south[2] * u[2], length = 0;
            for (int i = 0; i < 3; i++) {
                s[i] = south[i] - d * u[i];
                length += s[i] * s[i];
            }
            for (int i = 0; i < 3; i++) s[i] /= Math.sqrt(length);
            e = new double[]{u[1] * s[2] - u[2] * s[1], u[2] * s[0] - u[0] * s[2], u[0] * s[1] - u[1] * s[0]};
        }

        double[] at(double x, double h, double z) {
            double[] p = new double[3];
            for (int i = 0; i < 3; i++) p[i] = o[i] + k * (e[i] * x + u[i] * (h + y) + s[i] * z);
            return p;
        }

        void quad(BufferBuilder b, double[] p, double[] q, double[] r, double[] t, int rgb) {
            double ax = q[0] - p[0], ay = q[1] - p[1], az = q[2] - p[2], bx = t[0] - p[0], by = t[1] - p[1], bz = t[2] - p[2];
            double[] n = {ay * bz - az * by, az * bx - ax * bz, ax * by - ay * bx};
            double d = Math.sqrt(n[0] * n[0] + n[1] * n[1] + n[2] * n[2]);
            if (d > 0) for (int i = 0; i < 3; i++) n[i] /= d;
            // Faces may be wound either way. Point the normal away from the axis they surround.
            double[] mid = {(p[0] + r[0]) / 2 - o[0], (p[1] + r[1]) / 2 - o[1], (p[2] + r[2]) / 2 - o[2]};
            if (n[0] * mid[0] + n[1] * mid[1] + n[2] * mid[2] < 0) for (int i = 0; i < 3; i++) n[i] = -n[i];
            double tone = .12 + Globe.light(n);
            for (double[] v : new double[][]{p, q, r, t}) Globe.vertex(b, v[0], v[1], v[2], rgb, tone, 1);
        }

        void wall(BufferBuilder b, double a, double c, double r0, double y0, double r1, double y1, int rgb) {
            quad(b, at(Math.sin(a) * r0, y0, Math.cos(a) * r0), at(Math.sin(c) * r0, y0, Math.cos(c) * r0),
                    at(Math.sin(c) * r1, y1, Math.cos(c) * r1), at(Math.sin(a) * r1, y1, Math.cos(a) * r1), rgb);
        }

        void tube(BufferBuilder b, double r0, double y0, double r1, double y1, int sides, int rgb) {
            for (int i = 0; i < sides; i++)
                wall(b, 2 * Math.PI * i / sides, 2 * Math.PI * (i + 1) / sides, r0, y0, r1, y1, rgb);
        }

        void hoop(BufferBuilder b, double inner, double outer, double low, double high, int sides, int rgb) {
            tube(b, outer, low, outer, high, sides, rgb);
            tube(b, inner, high, inner, low, sides, Globe.mix(rgb, 0x23465c, .5));
            tube(b, outer, high, inner, high, sides, rgb);
            tube(b, inner, low, outer, low, sides, Globe.mix(rgb, 0x23465c, .5));
        }

        void beam(BufferBuilder b, double a, double r0, double r1, double y0, double y1, double w, int rgb) {
            double c = Math.cos(a), d = Math.sin(a);
            double[][] p = new double[8][];
            for (int i = 0; i < 8; i++) {
                double r = (i & 1) == 0 ? r0 : r1, v = (i & 4) == 0 ? -w : w;
                p[i] = at(r * d + v * c, (i & 2) == 0 ? y0 : y1, r * c - v * d);
            }
            faces(b, p, rgb);
        }

        void box(BufferBuilder b, double x0, double x1, double y0, double y1, double z0, double z1, int rgb) {
            double[][] p = new double[8][];
            for (int i = 0; i < 8; i++) p[i] = at((i & 1) == 0 ? x0 : x1, (i & 2) == 0 ? y0 : y1, (i & 4) == 0 ? z0 : z1);
            faces(b, p, rgb);
        }

        private void faces(BufferBuilder b, double[][] p, int rgb) {
            for (int[] f : new int[][]{{0, 1, 3, 2}, {4, 5, 7, 6}, {0, 1, 5, 4}, {2, 3, 7, 6}, {0, 2, 6, 4}, {1, 3, 7, 5}})
                quad(b, p[f[0]], p[f[1]], p[f[2]], p[f[3]], rgb);
        }

        /** A flat ring on the ground, or part of one. */
        void band(BufferBuilder b, double h, double r0, double r1, double start, double span, int rgb, double a0, double a1) {
            int n = Math.max(2, (int)Math.ceil(Math.abs(span) / (Math.PI / 32)));
            for (int i = 0; i < n; i++) for (int j = 0; j < 4; j++) {
                double a = start + span * (i + (j == 1 || j == 2 ? 1 : 0)) / n, r = j < 2 ? r0 : r1;
                double[] p = at(Math.sin(a) * r, h, Math.cos(a) * r);
                Globe.vertex(b, p[0], p[1], p[2], rgb, 1, j < 2 ? a0 : a1);
            }
        }
    }

    private static final double TURN = 2 * Math.PI;

    static void glow(BufferBuilder b, Map<OrbitSurface, double[]> worlds, LiftSite own, double[] eye, double now) {
        for (Map.Entry<OrbitSurface, double[]> w : worlds.entrySet()) {
            double[] c = w.getValue();
            Globe.halo(b, w.getKey(), c[0], c[1], c[2], c[3], eye);
        }
        boolean waiting = target != null && voyage == null;
        double u = along();
        for (LiftSite s : sites) {
            double[] c = worlds.get(s.planet);
            if (c == null) continue;
            Frame f = new Frame(c, bearing(s), c[3]);
            boolean mine = same(s, own);
            // Four arrows on the ground point at the elevator in this hall.
            f.band(b, 1.025, .12, .15, 0, TURN, mine ? HOME : ICE, .85, .85);
            if (mine) for (int i = 0; i < 4; i++) {
                double a = i * Math.PI / 2 + Math.PI / 4, in = .19 + .02 * Math.sin(now * 3);
                for (double[] v : new double[][]{{a, in}, {a, in}, {a - .30, in + .13}, {a + .30, in + .13}}) {
                    double[] p = f.at(Math.sin(v[0]) * v[1], 1.03 - v[1] * v[1] * .45, Math.cos(v[0]) * v[1]);
                    Globe.vertex(b, p[0], p[1], p[2], HOME, 1, .95);
                }
            }
            if (!same(s, target)) continue;
            // Rings spread from the chosen elevator while the crew waits, and close in on it as the station arrives.
            double near = voyage == null ? 0 : OrbitalLift.ease((u - .6) / .3);
            for (int i = 0; i < 3; i++) {
                double q = (now * (waiting ? .45 : .8) + i / 3.) % 1;
                double r = waiting ? .16 + .30 * q : .42 - .26 * q, h = 1.03 - r * r * .45;
                double a = waiting ? .9 * (1 - q) : near * Math.sin(Math.PI * q);
                f.band(b, h, r, r + .028, 0, TURN, waiting ? LIVE : SEA, a, a);
            }
        }
        Path path = v -> place(worlds, v, LIFT);
        if (target != null) route(b, path, eye, now, waiting, u, waiting ? 0 : voyage.thrust, 1);
        double[] p = place(worlds, u, lift());
        Frame f = new Frame(p, new double[]{p[3], p[4], p[5]}, p[6]);
        double latch = voyage == null ? 1 : voyage.latch();
        if (latch > 0) f.band(b, -.01, .13, .30, 0, TURN, SEA, .75 * latch, 0);
        double pulse = (now - arrived) / 2.2;
        if (pulse >= 0 && pulse < 1) f.band(b, .02, .2 + 1.5 * pulse, .28 + 1.6 * pulse, 0, TURN, SEA, 0, 1 - pulse);
        if (voyage != null && voyage.stage == Voyage.Stage.JUMP) streaks(b, path, eye, u, p[6], now, voyage.jump.stretch);
        table(b, now, waiting);
    }

    /** The place of the station at a fraction of its route. */
    interface Path { double[] at(double u); }

    static void route(BufferBuilder b, Path path, double[] eye, double now, boolean waiting, double u, double thrust, double wide) {
        int steps = 96;
        double[] last = path.at(0);
        for (int i = 1; i <= steps; i++) {
            double[] next = path.at((double)i / steps);
            double s = (i - .5) / steps;
            boolean done = !waiting && s < u;
            // Waiting: short still dashes. Under way: a solid wake and dashes that run on to the destination.
            boolean dash = waiting ? i % 6 < 3 : (i - now * 9 % 8 + 800) % 8 < 4.5;
            if (done) {
                double fresh = Math.max(0, 1 - (u - s) / .16) * thrust;
                ribbon(b, last, next, eye, .010 * wide, ICE, .75);
                if (fresh > 0) ribbon(b, last, next, eye, (.010 + .03 * fresh) * wide, 0x5aa8ff, .6 * fresh);
            } else if (dash) ribbon(b, last, next, eye, .009 * wide, waiting ? LIVE : SEA,
                    waiting ? .55 + .35 * Math.sin(now * 4) : .7);
            last = next;
        }
    }

    /** Light drawn out along the heading while the station is between two stars. */
    static void streaks(BufferBuilder b, Path path, double[] eye, double u, double size, double now, double power) {
        double[] a = path.at(u - .01), c = path.at(u + .01);
        double[] d = {c[0] - a[0], c[1] - a[1], c[2] - a[2]};
        double length = Math.sqrt(d[0] * d[0] + d[1] * d[1] + d[2] * d[2]);
        for (int i = 0; i < 26; i++) {
            double turn = i * 2.39996, r = size * (.55 + .9 * (i * .618 % 1)), run = (now * 1.7 + i * .381) % 1;
            double reach = (.10 + .34 * power) * (.6 + .4 * (i * .271 % 1)), at = .5 - run;
            double[] p = new double[3], q = new double[3];
            for (int k = 0; k < 3; k++) {
                double mid = (a[k] + c[k]) / 2 + d[k] / length * at + (k == 0 ? 0 : k == 1 ? Math.cos(turn) : Math.sin(turn)) * r;
                p[k] = mid - d[k] / length * reach / 2;
                q[k] = mid + d[k] / length * reach / 2;
            }
            ribbon(b, p, q, eye, .006, i % 3 == 0 ? 0xdff2ff : 0x4f94ff, (.25 + .65 * power) * Math.sin(Math.PI * run));
        }
    }

    static void ribbon(BufferBuilder b, double[] p, double[] q, double[] eye, double w, int rgb, double alpha) {
        double x = q[0] - p[0], y = q[1] - p[1], z = q[2] - p[2], ex = eye[0] - p[0], ey = eye[1] - p[1], ez = eye[2] - p[2];
        double sx = y * ez - z * ey, sy = z * ex - x * ez, sz = x * ey - y * ex, d = Math.sqrt(sx * sx + sy * sy + sz * sz);
        if (d < 1e-9) return;
        sx *= w / d; sy *= w / d; sz *= w / d;
        Globe.vertex(b, p[0] - sx, p[1] - sy, p[2] - sz, rgb, 1, alpha);
        Globe.vertex(b, p[0] + sx, p[1] + sy, p[2] + sz, rgb, 1, alpha);
        Globe.vertex(b, q[0] + sx, q[1] + sy, q[2] + sz, rgb, 1, alpha);
        Globe.vertex(b, q[0] - sx, q[1] - sy, q[2] - sz, rgb, 1, alpha);
    }

    /** The rim of the table repeats the state: a closed ring, a countdown, or the part of the route behind the station. */
    private static void table(BufferBuilder b, double now, boolean waiting) {
        Frame f = new Frame(new double[]{0, 0, 0}, new double[]{0, 1, 0}, 1);
        f.band(b, .004, .435, .447, 0, TURN, SEA, .5, .5);
        f.band(b, .004, .28, .31, 0, TURN, ICE, .5, .15);
        f.band(b, .008, .345, .43, 0, TURN, voyage != null ? 0x2f6f96 : waiting ? 0x7a5320 : 0x1f6f6c, .28, .28);
        for (int i = 0; i < 64; i++) for (int j = 0; j < 4; j++) {
            double a = TURN * (i + (j == 1 || j == 2 ? 1 : 0)) / 64, r = j < 2 ? .28 : .62;
            Globe.vertex(b, Math.sin(a) * r, j < 2 ? .02 : .42, Math.cos(a) * r, SEA, 1, j < 2 ? .16 : 0);
        }
        // North, for the bearings of the elevators.
        for (double[] v : new double[][]{{0, -.53}, {0, -.53}, {-.035, -.465}, {.035, -.465}})
            Globe.vertex(b, v[0], .008, v[1], ICE, 1, .9);
        if (voyage != null) {
            double part = flown * 20 / StationProject.duration(sites.get(0), target);
            // From the west over the south to the east, the way the route runs for a viewer at the terminal.
            f.band(b, .012, .355, .42, -Math.PI / 2 - Math.PI / 4, 1.5 * Math.PI * part, ICE, .9, .9);
            return;
        }
        if (!waiting) {
            f.band(b, .012, .365, .41, 0, TURN, SEA, .8, .8);
            return;
        }
        double left = Math.max(countdown / 20. - 1, countdown / 20. - (now - reported)) * 20 / COUNTDOWN;
        if (countdown > 0) f.band(b, .012, .355, .42, Math.PI, TURN * Math.max(0, Math.min(1, left)), LIVE, .95, .95);
        else for (int i = 0; i < 3; i++) f.band(b, .012, .355, .42, now * 1.4 + i * TURN / 3, .7, LIVE, .9, .9);
    }

    // --- labels

    private static final Map<String, Integer> words = new LinkedHashMap<String, Integer>(32, .75F, true) {
        @Override protected boolean removeEldestEntry(Map.Entry<String, Integer> eldest) {
            if (size() <= 24) return false;
            glDeleteTextures(eldest.getValue());
            return true;
        }
    };

    static String where(LiftSite s) { return (s.number > 0 ? s.label() + "  " : "") + s.centre.getX() + " / " + s.centre.getZ(); }

    /** World name, and below it the coordinates of the elevator that matters there. */
    static String[] caption(OrbitSurface world, LiftSite own) {
        LiftSite origin = sites.get(0);
        String place = "";
        if (world == origin.planet) place = where(origin);
        if (target != null && world == target.planet)
            place = world == origin.planet ? where(origin) + "  →  " + where(target) : where(target);
        if (place.isEmpty()) place = where(own);
        return new String[]{world.title, demo == null ? place : "模拟  ·  " + place};
    }

    static BufferedImage lettering(String title, String place) {
        BufferedImage image = new BufferedImage(512, 128, BufferedImage.TYPE_INT_ARGB);
        Graphics2D g = image.createGraphics();
        g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
        int[] size = {54, 34}, base = {54, 106}, ink = {0xf0faff, 0x9fdcea};
        String[] text = {title, place};
        for (int i = 0; i < 2; i++) {
            Font font = new Font(LiftPanel.sans, Font.BOLD, size[i]);
            FontMetrics m = g.getFontMetrics(font);
            if (m.stringWidth(text[i]) > 500) m = g.getFontMetrics(font = font.deriveFont(size[i] * 500F / m.stringWidth(text[i])));
            g.setFont(font);
            int x = (512 - m.stringWidth(text[i])) / 2;
            g.setColor(new Color(4, 14, 24, 170));
            for (int dx = -2; dx <= 2; dx += 2) for (int dy = -2; dy <= 2; dy += 2) g.drawString(text[i], x + dx, base[i] + dy);
            g.setColor(new Color(ink[i]));
            g.drawString(text[i], x, base[i]);
        }
        g.dispose();
        return image;
    }

    private static void labels(Map<OrbitSurface, double[]> worlds, LiftSite own, double[] eye) {
        if (eye[0] * eye[0] + eye[1] * eye[1] + eye[2] * eye[2] > 144) return;
        glEnable(GL_TEXTURE_2D);
        glColor4f(1, 1, 1, 1);
        for (OrbitSurface w : worlds.keySet()) {
            // Worlds that are leaving the table lose their name first.
            if (!to.containsKey(w)) continue;
            double[] c = worlds.get(w);
            String[] text = caption(w, own);
            sign(text[0], text[1], c[0], c[1] - c[3] - .02, c[2], c[3] * .8, .38, eye);
        }
    }

    /** Two lines that turn to the viewer, hung below this point and moved towards the viewer by the given reach. */
    static void sign(String title, String place, double x, double y, double z, double reach, double half, double[] eye) {
        String key = title + '\n' + place;
        Integer id = words.get(key);
        if (id == null) words.put(key, id = LiftRenderer.texture(lettering(title, place), true));
        glPushMatrix();
        double yaw = Math.atan2(eye[0] - x, eye[2] - z);
        glTranslated(x + Math.sin(yaw) * reach, y, z + Math.cos(yaw) * reach);
        glRotated(Math.toDegrees(yaw), 0, 1, 0);
        glBindTexture(GL_TEXTURE_2D, id);
        glBegin(GL_QUADS);
        glTexCoord2d(0, 1); glVertex3d(-half, -half / 2, 0);
        glTexCoord2d(1, 1); glVertex3d(half, -half / 2, 0);
        glTexCoord2d(1, 0); glVertex3d(half, 0, 0);
        glTexCoord2d(0, 0); glVertex3d(-half, 0, 0);
        glEnd();
        glPopMatrix();
    }

    // --- a look at every state without a server behind it

    private static LiftSite demo;
    private static double demoStart;
    private static Object demoStep;
    /** Seconds per step, the elevator the station is at, the one it goes to, and whether it is under way. */
    private static final int[][] SCRIPT = {
        {4, 0, 0, 0}, {10, 0, 1, 0}, {8, 0, 1, 1}, {5, 1, 1, 0}, {5, 1, 2, 0}, {24, 1, 2, 1}, {5, 2, 2, 0},
        {5, 2, 0, 0}, {24, 2, 0, 1}, {6, 0, 0, 0}};

    /** Simulated moves between this hall, a second elevator on the same world and one on another world. */
    static boolean preview(EntityPlayer player) {
        LiftSite own = null;
        if (LiftLink.view != null && near(player, LiftLink.view.site)) own = LiftLink.view.site;
        if (LiftLink.snapshot != null) for (LiftSite s : LiftLink.snapshot.sites) if (near(player, s)) own = s;
        if (demo != null || own == null) return false;
        forget();
        demo = own;
        demoStart = System.nanoTime() / 1e9;
        demoStep = null;
        return true;
    }

    private static boolean near(EntityPlayer player, LiftSite site) {
        return player.dimension == site.dimension && player.getDistanceSqToCenter(site.centre) < 20 * 20;
    }

    /** The hall that plays the preview, or null. */
    static LiftSite previewing() { return demo; }

    private static void simulate(double now) {
        OrbitSurface other = demo.planet == OrbitSurface.MARS ? OrbitSurface.MOON : OrbitSurface.MARS;
        LiftSite[] all = {demo, new LiftSite(demo.dimension, demo.centre.add(1800, 0, 1100), demo.planet),
            new LiftSite(Integer.MIN_VALUE, new BlockPos(-420, 64, 260), other)};
        double t = now - demoStart;
        for (int i = 0; i < SCRIPT.length; i++) {
            int[] s = SCRIPT[i];
            if (t >= s[0]) { t -= s[0]; continue; }
            // One report per second, like the server.
            String step = i + ":" + (int)t;
            if (!step.equals(demoStep)) demoStep = step;
            List<LiftSite> list = new ArrayList<>(java.util.Arrays.asList(all));
            LiftSite at = all[s[1]];
            list.remove(at);
            list.add(0, at);
            int left = (s[0] - (int)t) * 20;
            follow(demoStep, list, s[1] == s[2] ? -1 : list.indexOf(all[s[2]]), s[3] == 0 ? left : 0, s[3] == 0 ? 0 : left, demo, now);
            return;
        }
        stop();
    }

    static void stop() {
        demo = null;
        forget();
    }

    /**
     * Draws the hall of this elevator, seen from a camera whose feet are at this distance from the hall's centre.
     * The project is null where no server keeps one. False while the station is still being built.
     */
    static boolean show(LiftLink.Project project, LiftSite own, double x, double y, double z, double eyes) {
        double now = System.nanoTime() / 1e9;
        if (demo != null && same(demo, own)) simulate(now);
        if (demo == null) {
            if (project == null || !project.installed || project.sites.isEmpty()) return false;
            follow(project, project.sites, project.target, project.countdown, project.sailing, own, now);
        }
        if (StationSky.shadowPass()) return true;
        LiftRenderer.enter();
        try {
            glEnable(GL_DEPTH_TEST);
            glDepthFunc(GL_LEQUAL);
            glTranslated(5 - x, 1.015 - y, 8.24 - z);
            draw(own, x - 5, y + eyes - 1.015, z - 8.24, now);
        } finally {
            LiftRenderer.leave();
        }
        return true;
    }
}
