package newearth.preview;

import static org.lwjgl.opengl.GL11.*;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.BufferBuilder;
import net.minecraft.client.renderer.Tessellator;
import net.minecraft.client.renderer.vertex.DefaultVertexFormats;
import net.minecraft.tileentity.TileEntity;
import net.minecraft.util.math.BlockPos;
import newearth.outpost.PlanetProjector;

/**
 * The world below the station with its moons, or the route to another one, above the round table of the
 * chart room. It follows the same voyage as the windows and never decides where the station is.
 * Everything stays low, so that the crew sees each other, the wall screens and the windows across it.
 */
final class ChartProjection {
    private static final int SEA = RouteProjection.SEA, ICE = RouteProjection.ICE, LIVE = RouteProjection.LIVE;
    /** The glass of the table ends at five blocks. */
    static final double RIM = 4.75;
    private static final double TURN = 2 * Math.PI, BLEND = 1.2, LEAST = .42;
    /** The planets of the sun from the inside out. Every other star has a single one to visit. */
    private static final List<OrbitSurface> ORDER = Arrays.asList(OrbitSurface.MERCURY, OrbitSurface.VENUS, OrbitSurface.EARTH,
            OrbitSurface.MARS, OrbitSurface.CERES, OrbitSurface.ASTEROIDS, OrbitSurface.JUPITER, OrbitSurface.SATURN,
            OrbitSurface.URANUS, OrbitSurface.NEPTUNE, OrbitSurface.PLUTO, OrbitSurface.HAUMEA, OrbitSurface.KUIPERBELT, OrbitSurface.ERIS);
    private static final int[] STARS = {0xffdc8c, 0xff7d4d, 0xff8f55, 0xffe3a6, 0xfff0c4, 0xd6e8ff};

    /** The server found another projector in the place of the original one. */
    static boolean replaced;
    /** Worlds that this pack can visit. The others stay off the table. */
    static List<OrbitSurface> known = Arrays.asList(OrbitSurface.values());

    /** Positions are blocks above the glass. A world has a centre and a radius, a star a colour as well, an orbit a centre and a radius. */
    static final class Scene {
        final Map<OrbitSurface, double[]> worlds = new EnumMap<>(OrbitSurface.class);
        final List<double[]> stars = new ArrayList<>(), orbits = new ArrayList<>(), specks = new ArrayList<>();
    }

    private static LiftSite origin, goal;
    private static List<LiftSite> sites = Collections.emptyList();
    private static Voyage voyage;
    private static boolean waiting;
    /** Seconds to the departure or the arrival, negative where nobody counts them. */
    private static double left;
    private static Scene scene, before;
    private static Map<OrbitSurface, double[]> frozen;
    private static double[] was, station;
    private static double changed;

    private ChartProjection() { }

    static void forget() {
        origin = goal = null;
        sites = Collections.emptyList();
        voyage = null;
        waiting = false;
        scene = before = null;
        frozen = null;
        was = station = null;
        reported = null;
        demoUntil = 0;
    }

    /**
     * @param list elevators, the connected one first. Empty in the tour, which has no route behind it.
     * @param index the chosen elevator in this list, or -1
     * @param next the world chosen without an elevator, or null
     * @param time seconds of the world clock. Every member of the crew sees the moons in the same place.
     */
    static void follow(Voyage v, List<LiftSite> list, int index, OrbitSurface next, double seconds, double now, double time) {
        boolean moving = v.moving();
        OrbitSurface a = moving ? v.from : v.shown, b = null;
        LiftSite chosen = index > 0 && index < list.size() ? list.get(index) : null;
        if (moving) {
            boolean ending = v.stage == Voyage.Stage.APPROACH || v.stage == Voyage.Stage.CAPTURE;
            b = ending ? v.shown : v.target;
            // A recalled station still has the world it was heading for on the other end of its route.
            if (a == b && v.route != Voyage.Route.SHIFT) {
                OrbitSurface other = goal != null && goal.planet != a ? goal.planet : origin != null && origin.planet != a ? origin.planet : null;
                if (ending && other != null) a = other;
                else b = other;
            }
        } else if (chosen != null) b = chosen.planet;
        else b = next;
        LiftSite from = pick(list.isEmpty() ? null : list.get(0), a, 0), to = b == null ? null : pick(chosen, b, a == b ? 1 : 0);
        boolean fresh = origin == null;
        boolean same = !fresh && RouteProjection.same(origin, from) && (goal == null ? to == null : RouteProjection.same(goal, to));
        origin = from;
        goal = to;
        sites = !list.isEmpty() ? list : to == null ? Collections.singletonList(from) : Arrays.asList(from, to);
        voyage = moving ? v : null;
        waiting = !moving && to != null;
        left = seconds;
        if (!same) {
            before = fresh ? null : scene;
            frozen = fresh ? null : worlds(now);
            was = fresh ? null : station;
            changed = fresh ? now - BLEND : now;
        }
        scene = lay(origin.planet, goal == null ? null : goal.planet, time);
        double[] p = at(along());
        double t = settled(now);
        if (t < 1 && was != null) {
            double length = 0;
            for (int i = 0; i < 7; i++) p[i] = was[i] + (p[i] - was[i]) * t;
            for (int i = 3; i < 6; i++) length += p[i] * p[i];
            for (int i = 3; i < 6; i++) p[i] /= Math.sqrt(Math.max(1e-6, length));
        }
        station = p;
    }

    /** The elevator that the server names, or a stand-in on the same world. */
    private static LiftSite pick(LiftSite named, OrbitSurface world, int spare) {
        if (named != null && named.planet == world) return named;
        return new LiftSite(Integer.MIN_VALUE + world.ordinal(), new BlockPos(1800 * spare, 64, 1100 * spare), world);
    }

    private static double settled(double now) { return OrbitalLift.ease((now - changed) / BLEND); }

    static Map<OrbitSurface, double[]> worlds(double now) {
        return frozen == null ? scene.worlds : RouteProjection.blend(frozen, scene.worlds, settled(now));
    }

    static double along() { return voyage == null ? 0 : RouteProjection.along(voyage); }

    static double[] station() { return station; }

    static String state() {
        return scene == null ? "NONE" : voyage != null ? voyage.stage.name() : waiting ? "WAITING" : "DOCKED";
    }

    private static double[] at(double u) { return place(u, voyage == null ? 0 : RouteProjection.lift(voyage)); }

    private static double[] place(double u, double lift) {
        double[] c = scene.worlds.get(origin.planet), n = RouteProjection.bearing(origin, sites);
        if (goal == null) return RouteProjection.place(c, n, c, n, 0, lift, 0, LEAST);
        double[] d = scene.worlds.get(goal.planet);
        double far = Math.sqrt(Math.pow(c[0] - d[0], 2) + Math.pow(c[1] - d[1], 2) + Math.pow(c[2] - d[2], 2));
        return RouteProjection.place(c, n, d, RouteProjection.bearing(goal, sites), u, lift, Math.min(1.3, .35 + .22 * far), LEAST);
    }

    // --- where the worlds are

    private static OrbitSurface root(OrbitSurface w) { return w.parent == null ? w : w.parent; }

    /** Worlds hover over the glass by their size. */
    private static double[] world(double angle, double far, double r) {
        return new double[]{far * Math.sin(angle), .62 + r * .55, far * Math.cos(angle), r};
    }

    static Scene lay(OrbitSurface a, OrbitSurface b, double time) {
        Scene s = new Scene();
        // The whole picture turns once in ten minutes, so that the worlds keep their distance from each other.
        double turn = time % 600 * TURN / 600;
        if (b == null || root(a) == root(b)) family(s, a, b, turn);
        else if (a.star() == b.star()) planets(s, a, b, turn);
        else stars(s, a, b);
        return s;
    }

    /** A planet and all of its moons. */
    private static void family(Scene s, OrbitSurface a, OrbitSurface b, double turn) {
        OrbitSurface root = root(a);
        s.worlds.put(root, world(0, 0, a == root && (b == null || b == root) ? 1.15 : .8));
        List<OrbitSurface> moons = new ArrayList<>();
        for (OrbitSurface w : OrbitSurface.values()) if (w.parent == root && (known.contains(w) || w == a || w == b)) moons.add(w);
        // The nearer a moon, the wider the planet in its sky.
        moons.sort((p, q) -> Double.compare(q.span, p.span));
        for (int i = 0; i < moons.size(); i++) {
            OrbitSurface w = moons.get(i);
            double far = moons.size() == 1 ? 3.1 : 2.4 + 1.75 * i / (moons.size() - 1);
            s.worlds.put(w, world(2.2 + i * 2.39996 + turn, far, w == a || w == b ? .52 : .24));
            s.orbits.add(new double[]{0, 0, far});
        }
    }

    /** Two worlds of the sun on their orbits, among all the others. */
    private static void planets(Scene s, OrbitSurface a, OrbitSurface b, double turn) {
        s.stars.add(new double[]{0, .9, 0, .36, STARS[a.star()]});
        List<OrbitSurface> all = new ArrayList<>();
        for (OrbitSurface w : ORDER) if (known.contains(w) || w == root(a) || w == root(b)) all.add(w);
        double[] far = new double[all.size()];
        for (int i = 0; i < far.length; i++) {
            far[i] = 1.2 + 2.95 * i / Math.max(1, far.length - 1);
            s.orbits.add(new double[]{0, 0, far[i]});
        }
        double start = all.indexOf(root(a)) * 2.39996 + turn;
        ends(s, a, start, far[all.indexOf(root(a))], 0, 0);
        ends(s, b, start + 2.5, far[all.indexOf(root(b))], 0, 0);
        for (int i = 0; i < far.length; i++) {
            OrbitSurface w = all.get(i);
            if (w == root(a) || w == root(b)) continue;
            double angle = i * 2.39996 + turn;
            for (int tries = 0; tries < 12 && crowded(s, far[i] * Math.sin(angle), far[i] * Math.cos(angle)); tries++) angle += .35;
            s.specks.add(new double[]{far[i] * Math.sin(angle), .72, far[i] * Math.cos(angle), w == OrbitSurface.JUPITER || w == OrbitSurface.SATURN ? .10 : .065, tint(w)});
        }
    }

    private static boolean crowded(Scene s, double x, double z) {
        for (double[] w : s.worlds.values()) if (Math.hypot(w[0] - x, w[2] - z) < w[3] + .3) return true;
        return false;
    }

    /** One end of a route, with a small planet beside it where the station serves a moon. */
    private static void ends(Scene s, OrbitSurface w, double angle, double far, double x, double z) {
        double[] c = world(angle, far, .54);
        c[0] += x;
        c[2] += z;
        s.worlds.put(w, c);
        if (w.parent == null) return;
        // Along the orbit, away from the other end of the route.
        double side = angle + .92 / Math.max(.92, far);
        double[] p = world(side, far, .22);
        if (Math.hypot(p[0] + x - c[0], p[2] + z - c[2]) < .82) p = world(angle, far + .9 > 4.4 ? far - .9 : far + .9, .22);
        p[0] += x;
        p[2] += z;
        s.worlds.put(w.parent, p);
    }

    /** Two stars at the ends of the table. The voyage crosses the dark between them. */
    private static void stars(Scene s, OrbitSurface a, OrbitSurface b) {
        for (int i = 0; i < 2; i++) {
            double side = i == 0 ? -1 : 1, x = 3.2 * side;
            OrbitSurface w = i == 0 ? a : b;
            s.stars.add(new double[]{x, .8, 0, .24, STARS[w.star()]});
            s.orbits.add(new double[]{x, 0, 1.3});
            ends(s, w, -side * 1.35, 1.3, x, 0);
        }
    }

    private static int tint(OrbitSurface w) {
        switch (w) {
            case MERCURY: return 0x9a8c84;
            case VENUS: return 0xe8c27a;
            case EARTH: return 0x4f8fd0;
            case MARS: return 0xc8693f;
            case JUPITER: return 0xd8ab7f;
            case SATURN: return 0xe3cb95;
            case URANUS: return 0x8fd6de;
            case NEPTUNE: return 0x4a6fe0;
            default: return 0xa9b6bf;
        }
    }

    // --- drawing. Coordinates are blocks above the middle of the glass, +Z towards the south.

    private static RouteProjection.Frame ground(double x, double z) {
        return new RouteProjection.Frame(new double[]{x, 0, z}, new double[]{0, 1, 0}, 1);
    }

    static void solid(BufferBuilder b, double now, double[] eye) {
        for (Map.Entry<OrbitSurface, double[]> w : worlds(now).entrySet()) {
            double[] c = w.getValue();
            double d = Math.pow(eye[0] - c[0], 2) + Math.pow(eye[1] - c[1], 2) + Math.pow(eye[2] - c[2], 2);
            Globe.draw(b, w.getKey(), c[0], c[1], c[2], c[3], c[3] > .3 && d < 81);
        }
        double t = settled(now);
        for (double[] c : scene.stars) Globe.speck(b, c[0], c[1], c[2], c[3] * t, (int)c[4], true);
        for (double[] c : scene.specks) Globe.speck(b, c[0], c[1], c[2], c[3] * t, (int)c[4], false);
        for (LiftSite s : sites) {
            double[] c = worlds(now).get(s.planet);
            if (c == null || c[3] < .3) continue;
            boolean here = RouteProjection.same(s, origin), next = RouteProjection.same(s, goal);
            double u = along(), link = here ? 1 - OrbitalLift.ease(u / .3) : next ? OrbitalLift.ease((u - .7) / .3) : 0;
            boolean ending = voyage != null && voyage.stage == Voyage.Stage.CAPTURE;
            double latch = ending ? next ? voyage.latch() : 0 : here ? voyage == null ? 1 : voyage.latch() : 0;
            double top = 1 + RouteProjection.SHAFT * (.5 + .5 * link);
            RouteProjection.Frame f = new RouteProjection.Frame(c, RouteProjection.bearing(s, sites), c[3]);
            f.tube(b, .04, .8, .032, top, 6, 0xa9c4d4);
            RouteProjection.collar(b, f, top, latch, here || next);
        }
        double[] p = station;
        RouteProjection.miniature(b, new RouteProjection.Frame(p, new double[]{p[3], p[4], p[5]}, p[6]));
        // A flat metal rim carries the lights of the table. It is no higher than a carpet.
        ground(0, 0).hoop(b, RIM - .22, RIM, .005, .05, 72, 0x4d6575);
        ground(0, 0).hoop(b, .62, .72, .005, .04, 32, 0x4d6575);
    }

    static void glow(BufferBuilder b, double now, double[] eye) {
        double t = settled(now), u = along();
        Map<OrbitSurface, double[]> worlds = worlds(now);
        if (before != null && t < 1) lines(b, before, 1 - t);
        lines(b, scene, t);
        for (Map.Entry<OrbitSurface, double[]> w : worlds.entrySet()) {
            double[] c = w.getValue();
            Globe.halo(b, w.getKey(), c[0], c[1], c[2], c[3], eye);
            // The text of a large world hangs where its thread would be.
            stem(b, c, eye, role(w.getKey(), false).isEmpty());
        }
        for (double[] c : scene.stars) Globe.halo(b, c[0], c[1], c[2], c[3], eye, (int)c[4], 2.1, .7 * t);
        if (goal != null) {
            RouteProjection.Path path = v -> place(v, RouteProjection.LIFT);
            // The line belongs to the new picture. Let the worlds find their places first.
            if (t > .9) {
                RouteProjection.route(b, path, eye, now, waiting, u, voyage == null ? 0 : voyage.thrust, 2.1);
                if (voyage != null && voyage.stage == Voyage.Stage.JUMP)
                    RouteProjection.streaks(b, path, eye, u, station[6], now, voyage.jump.stretch);
            }
            target(b, worlds.get(goal.planet), now, eye, u);
        }
        double[] p = station;
        RouteProjection.Frame f = new RouteProjection.Frame(p, new double[]{p[3], p[4], p[5]}, p[6]);
        // A bright ring that belongs to the station alone, wherever it is.
        f.band(b, .235, 1.22, 1.30, 0, TURN, SEA, .95, .95);
        f.band(b, .235, 1.30, 1.62, 0, TURN, SEA, .40, 0);
        table(b, now, u);
    }

    private static void lines(BufferBuilder b, Scene s, double alpha) {
        for (double[] o : s.orbits) {
            RouteProjection.Frame f = ground(o[0], o[1]);
            f.band(b, .72, o[2] - .012, o[2] + .012, 0, TURN, ICE, .55 * alpha, .55 * alpha);
        }
    }

    /** A thread of light down to the glass shows how far away a world is. */
    private static void stem(BufferBuilder b, double[] c, double[] eye, boolean thread) {
        double foot = c[1] - c[3] * 1.03;
        if (thread && foot > .08) RouteProjection.ribbon(b, new double[]{c[0], .06, c[2]}, new double[]{c[0], foot, c[2]}, eye, .008, SEA, .45);
        ground(c[0], c[2]).band(b, .06, c[3] * .55, c[3] * .55 + .03, 0, TURN, SEA, .5, .5);
    }

    /** The destination carries a spinning pointer and rings at its elevator. No other world has them. */
    private static void target(BufferBuilder b, double[] c, double now, double[] eye, double u) {
        int rgb = waiting ? LIVE : SEA;
        double near = OrbitalLift.ease((u - .72) / .2), show = 1 - near;
        RouteProjection.Frame f = new RouteProjection.Frame(c, RouteProjection.bearing(goal, sites), c[3]);
        for (int i = 0; i < 3; i++) {
            double q = (now * (waiting ? .45 : .8) + i / 3.) % 1, r = .16 + .4 * q;
            f.band(b, 1.03 - r * r * .45, r, r + .045, 0, TURN, rgb, .9 * (1 - q), .9 * (1 - q));
        }
        double r = c[3] * 1.32;
        for (int i = 0; i < 4; i++)
            ground(c[0], c[2]).band(b, c[1], r, r + .05, now * .6 + i * TURN / 4, .9, rgb, .95, .95);
        if (show <= 0) return;
        // It points at the elevator itself, for another one on the same world is a destination as well.
        double[] n = RouteProjection.bearing(goal, sites);
        double top = c[3] * (1.08 + RouteProjection.SHAFT / 2), high = .34, wide = .15;
        double x = c[0] + n[0] * top, z = c[2] + n[2] * top, tip = c[1] + n[1] * top + .05 + .05 * Math.sin(now * 3);
        for (int i = 0; i < 4; i++) {
            double p = now * 1.2 + i * TURN / 4, q = p + TURN / 4;
            double[][] v = {{0, 0}, {0, 0}, {p, 1}, {q, 1}};
            for (double[] k : v) Globe.vertex(b, x + Math.sin(k[0]) * wide * k[1], tip + high * k[1],
                    z + Math.cos(k[0]) * wide * k[1], rgb, 1, (k[1] > 0 ? .55 : 1) * show);
        }
    }

    /** The rim repeats the state for those who look at the floor: a closed ring, a countdown, or the part of the route that is done. */
    private static void table(BufferBuilder b, double now, double u) {
        RouteProjection.Frame f = ground(0, 0);
        f.band(b, .055, RIM - .17, RIM - .05, 0, TURN, voyage != null ? 0x2f6f96 : waiting ? 0x7a5320 : 0x1f6f6c, .45, .45);
        // Light rises from the lens in the middle and thins out below the worlds.
        for (int i = 0; i < 48; i++) for (int j = 0; j < 4; j++) {
            double a = TURN * (i + (j == 1 || j == 2 ? 1 : 0)) / 48, r = j < 2 ? .66 : 1.5;
            Globe.vertex(b, Math.sin(a) * r, j < 2 ? .05 : .55, Math.cos(a) * r, SEA, 1, j < 2 ? .16 : 0);
        }
        if (voyage != null) f.band(b, .06, RIM - .16, RIM - .06, Math.PI, TURN * Math.max(.004, u), ICE, .95, .95);
        else if (!waiting) f.band(b, .06, RIM - .14, RIM - .08, 0, TURN, SEA, .85, .85);
        else if (left > 0) f.band(b, .06, RIM - .16, RIM - .06, Math.PI, TURN * Math.min(1, left * 20 / RouteProjection.COUNTDOWN), LIVE, .95, .95);
        else for (int i = 0; i < 3; i++) f.band(b, .06, RIM - .16, RIM - .06, now + i * TURN / 3, .7, LIVE, .9, .9);
    }

    /** What the table says about a world. An empty line for those the route does not touch. */
    static String role(OrbitSurface w, boolean simulated) {
        String text = "";
        int seconds = (int)Math.ceil(left);
        String time = left < 0 ? "" : waiting ? seconds > 0 ? "  ·  " + seconds + " 秒后出发" : "  ·  等待离港" : "  ·  " + Math.max(1, seconds) + " 秒";
        if (goal == null) text = w == origin.planet ? "本站停靠" : "";
        else if (w == goal.planet) text = (w == origin.planet ? "换梯" : "目的地") + time;
        else if (w == origin.planet) text = waiting ? "本站停靠" : "出发地";
        return text.isEmpty() || !simulated ? text : "模拟  ·  " + text;
    }

    private static void labels(double now, double[] eye, boolean simulated) {
        glEnable(GL_TEXTURE_2D);
        glColor4f(1, 1, 1, 1);
        for (Map.Entry<OrbitSurface, double[]> w : worlds(now).entrySet()) {
            if (!scene.worlds.containsKey(w.getKey())) continue;
            double[] c = w.getValue();
            String role = role(w.getKey(), simulated);
            boolean main = !role.isEmpty();
            // The text of a low world would sink into the glass.
            double half = main ? .85 : .5, y = Math.max(half / 2 + .08, c[1] - c[3] - .02);
            RouteProjection.sign(w.getKey().title, role, c[0], y, c[2], c[3] + .06, half, eye);
        }
        double[] p = station;
        RouteProjection.sign("本站", "", p[0], p[1] + p[6] * .6 + .5, p[2], 0, .7, eye);
    }

    // --- the table in the chart room

    private static LiftLink.Project reported;
    private static double received;
    private static double demoUntil;
    private static OrbitSurface demoTarget;

    /** Ten seconds of waiting, which the tour never does by itself. */
    static boolean preview() {
        if (StationPreview.CONSTRUCTION || StationSky.voyage == null || StationSky.voyage.moving() || demoUntil > 0) return false;
        demoTarget = StationSky.voyage.shown == OrbitSurface.MARS ? OrbitSurface.EARTH : OrbitSurface.MARS;
        demoUntil = System.nanoTime() / 1e9 + 10;
        return true;
    }

    static boolean table(TileEntity tile) { return StationOrbit.CHART.equals(tile.getPos()) && !replaced; }

    static void show(Minecraft mc, float partial, double x, double y, double z, double eyes) {
        double now = System.nanoTime() / 1e9;
        double dx = x - .5, dy = y - 177, dz = z - .5;
        if (StationSky.voyage == null || dx * dx + dy * dy + dz * dz > 48 * 48 || !mc.world.isBlockLoaded(StationOrbit.CHART)) return;
        TileEntity tile = mc.world.getTileEntity(StationOrbit.CHART);
        if (!(tile instanceof PlanetProjector) || !table(tile) || !((PlanetProjector)tile).lit()) return;
        List<LiftSite> list = Collections.emptyList();
        int index = -1;
        double seconds = -1;
        OrbitSurface next = null;
        LiftLink.Project report = LiftLink.snapshot;
        if (StationPreview.CONSTRUCTION) {
            if (report == null || report.sites.isEmpty()) return;
            if (report != reported) {
                reported = report;
                received = now;
            }
            list = report.sites;
            index = report.target;
            // A late report holds the clock instead of running it down.
            if (index > 0) seconds = Math.max(0, (report.sailing > 0 ? report.sailing : report.countdown) / 20. - Math.min(1, now - received));
        } else if (demoUntil > 0) {
            seconds = demoUntil - now;
            if (seconds <= 0 || StationSky.voyage.moving()) {
                demoUntil = 0;
                seconds = -1;
            } else next = demoTarget;
        }
        if (scene == null) known = StationOrbit.berths();
        follow(StationSky.voyage, list, index, next, seconds, now, (mc.world.getTotalWorldTime() + (double)partial) / 20);
        // The projector block lies under the glass. Test the picture itself against walls and floors.
        if (StationSky.shadowPass() || StationStrips.hidden(tile, partial, 2.4, RIM)) return;
        double[] eye = {dx, dy + eyes, dz};
        LiftRenderer.enter();
        try {
            glEnable(GL_DEPTH_TEST);
            glDepthFunc(GL_LEQUAL);
            glDisable(GL_TEXTURE_2D);
            glShadeModel(GL_SMOOTH);
            glTranslated(-dx, -dy, -dz);
            Tessellator t = Tessellator.getInstance();
            BufferBuilder b = t.getBuffer();
            glDisable(GL_BLEND);
            glDepthMask(true);
            b.begin(GL_QUADS, DefaultVertexFormats.POSITION_COLOR);
            solid(b, now, eye);
            t.draw();
            glEnable(GL_BLEND);
            glDisable(GL_ALPHA_TEST);
            glDepthMask(false);
            glBlendFunc(GL_SRC_ALPHA, GL_ONE);
            b.begin(GL_QUADS, DefaultVertexFormats.POSITION_COLOR);
            glow(b, now, eye);
            t.draw();
            glBlendFunc(GL_SRC_ALPHA, GL_ONE_MINUS_SRC_ALPHA);
            if (dx * dx + dy * dy + dz * dz < 400) labels(now, eye, !StationPreview.CONSTRUCTION);
        } finally {
            LiftRenderer.leave();
        }
    }
}
