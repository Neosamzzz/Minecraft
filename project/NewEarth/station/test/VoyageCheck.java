package newearth.preview;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import net.minecraft.util.math.BlockPos;

/** Timing contract of a voyage and of its projection: fixed totals, no jumps in the picture, and a safe way back at any moment. */
public final class VoyageCheck {
    private static final double STEP = .05;
    private static int checks;

    private static void check(boolean ok, String what) {
        if (!ok) throw new AssertionError(what);
        checks++;
    }

    private static double[] picture(Voyage v) {
        return new double[]{v.away(), v.door(), v.latch(), v.jets, v.thrust, v.charge(), v.alert, v.slide()};
    }

    /** Runs to the berth and returns the seconds taken. Nothing visible may skip between two frames. */
    private static double run(Voyage v, String name, double[] last) {
        double time = 0;
        while (v.moving()) {
            v.advance(STEP, true);
            time += STEP;
            double[] now = picture(v);
            // Once locked on, the new shaft is the one below the station and the sideways count starts again.
            for (int i = 0; i < now.length - (v.moving() ? 0 : 1); i++) {
                if (now[i] < 0 || now[i] > 1.0001 || Math.abs(now[i] - last[i]) >= .25) throw new AssertionError(
                        name + ": channel " + i + " from " + last[i] + " to " + now[i] + " at " + time);
            }
            if (time > 60) throw new AssertionError(name + " never arrives");
            last = now;
        }
        check(v.shown == v.target && v.door() == 1 && v.latch() == 1 && v.gap() == 0 && v.thrust == 0 && v.jets == 0 && v.alert == 0,
                name + " did not lock on");
        return time;
    }

    private static void total(OrbitSurface from, OrbitSurface to, double expected) {
        Voyage v = Voyage.resume(from, to, true, 0);
        double time = run(v, from + " to " + to, picture(v));
        check(Math.abs(time - expected) < .5, from + " to " + to + " took " + time);
    }

    /** The picture in a ground hall, fed with one report per second as the server sends them. */
    private static void projection() {
        LiftSite a = new LiftSite(0, new BlockPos(32, 154, -32), OrbitSurface.EARTH);
        LiftSite b = new LiftSite(0, new BlockPos(1832, 70, 1068), OrbitSurface.EARTH);
        LiftSite moon = new LiftSite(-28, new BlockPos(5, 64, 6), OrbitSurface.MOON);
        LiftSite far = new LiftSite(-60, new BlockPos(5, 64, 6), OrbitSurface.KEPLER22B);
        double now = 100;
        for (LiftSite own : new LiftSite[]{a, b, moon, far}) for (LiftSite to : new LiftSite[]{b, moon, far}) {
            RouteProjection.forget();
            List<LiftSite> sites = Arrays.asList(a, b, moon, far);
            String name = "Projection in " + own.planet + " of a move to " + to.planet;
            RouteProjection.follow(new Object(), sites, -1, 0, 0, own, now);
            check(RouteProjection.state().equals("DOCKED") && RouteProjection.along() == 0, name + " starts elsewhere");
            RouteProjection.follow(new Object(), sites, sites.indexOf(to), 200, 0, own, now += 5);
            check(RouteProjection.state().equals("WAITING") && RouteProjection.along() == 0, name + " leaves early");
            now += 5;
            double[] last = RouteProjection.station(now);
            int total = StationProject.duration(a, to);
            double step = 0;
            for (int left = total; left > 0; left -= 20) {
                Object report = new Object();
                // A late report holds the picture back. It must not lock on by itself.
                for (double t = 0; t < (left == 20 ? 6 : 1); t += STEP) {
                    RouteProjection.follow(report, sites, sites.indexOf(to), 0, left, own, now += STEP);
                    double[] at = RouteProjection.station(now);
                    step = Math.max(step, Math.sqrt(Math.pow(at[0] - last[0], 2) + Math.pow(at[1] - last[1], 2) + Math.pow(at[2] - last[2], 2)));
                    last = at;
                    check(at[1] > .3 && at[1] < 2.6 && Math.hypot(at[0], at[2]) < 1.25, name + " leaves the bay");
                    check(!RouteProjection.state().equals("DOCKED"), name + " docks without the server");
                }
            }
            check(step < .09, name + " skips " + step);
            check(RouteProjection.along() == 1, name + " stops short");
            // A crew member who loads the hall on the way sees the same place.
            double[] early = null;
            for (int pass = 0; pass < 2; pass++) {
                RouteProjection.forget();
                if (pass == 0) for (int left = total; left > total / 2; left -= 20) {
                    Object report = new Object();
                    for (int i = 0; i < 20; i++) RouteProjection.follow(report, sites, sites.indexOf(to), 0, left, own, now += STEP);
                }
                RouteProjection.follow(new Object(), sites, sites.indexOf(to), 0, total / 2, own, now += 1e-6);
                double[] at = RouteProjection.station(now + 9);
                if (early != null) check(Math.hypot(at[0] - early[0], at[1] - early[1]) < .03, name + " differs after joining");
                early = at;
            }
            // Cancelled or refused: back to the berth the server still reports.
            RouteProjection.follow(new Object(), sites, -1, 0, 0, own, now);
            check(RouteProjection.state().equals("DOCKED") && RouteProjection.along() == 0, name + " keeps a cancelled route");
        }
        RouteProjection.forget();
    }

    /** A planet with and without moons, near and far moons, belts and other stars. */
    private static final List<OrbitSurface> TRAVELLED = Arrays.asList(OrbitSurface.EARTH, OrbitSurface.MOON, OrbitSurface.MARS,
            OrbitSurface.PHOBOS, OrbitSurface.JUPITER, OrbitSurface.IO, OrbitSurface.CALLISTO, OrbitSurface.SATURN, OrbitSurface.ASTEROIDS,
            OrbitSurface.ERIS, OrbitSurface.BARNARDA_C1, OrbitSurface.TRARS9);

    /** Any two worlds fit on the table in the chart room, and the station moves between them without a skip. */
    private static void chart() {
        double now = 100;
        for (OrbitSurface a : OrbitSurface.values()) for (OrbitSurface b : OrbitSurface.values()) {
            String name = "Chart of a move from " + a + " to " + b;
            for (double time = 0; time < 600; time += 37) for (OrbitSurface to : new OrbitSurface[]{null, b}) {
                ChartProjection.Scene s = ChartProjection.lay(a, to, time);
                check(s.worlds.containsKey(a) && (to == null || s.worlds.containsKey(b)), name + " misses an end");
                List<double[]> all = new ArrayList<>(s.worlds.values());
                all.addAll(s.stars);
                for (int i = 0; i < all.size(); i++) {
                    double[] p = all.get(i);
                    check(Math.hypot(p[0], p[2]) + p[3] < ChartProjection.RIM && p[1] - p[3] > .05 && p[1] + p[3] < 2.5, name + " leaves the table");
                    for (double[] q : all.subList(0, i)) check(Math.sqrt(Math.pow(p[0] - q[0], 2) + Math.pow(p[1] - q[1], 2)
                            + Math.pow(p[2] - q[2], 2)) > p[3] + q[3], name + " puts one world into another at " + time);
                }
            }
            if (!TRAVELLED.contains(a) || !TRAVELLED.contains(b)) continue;
            LiftSite from = new LiftSite(0, new BlockPos(32, 154, -32), a);
            LiftSite to = new LiftSite(a == b ? 0 : 1, new BlockPos(1832, 70, 1068), b);
            for (int tour = 0; tour < 2; tour++) {
                if (tour == 1 && a == b) continue;
                ChartProjection.forget();
                List<LiftSite> sites = tour == 1 ? new ArrayList<>() : Arrays.asList(from, to);
                Voyage v = new Voyage(a);
                ChartProjection.follow(v, sites, -1, null, -1, now, now);
                check(ChartProjection.state().equals("DOCKED"), name + " starts elsewhere");
                double[] last = ChartProjection.station();
                ChartProjection.follow(v, sites, 1, tour == 1 ? b : null, 10, now += STEP, now);
                check(ChartProjection.state().equals("WAITING") && ChartProjection.along() == 0, name + " leaves early");
                for (double t = 0; t < 2; t += STEP) {
                    ChartProjection.follow(v, sites, 1, tour == 1 ? b : null, 10 - t, now += STEP, now);
                    last = smooth(last, name);
                }
                if (a == b) v.shift();
                else v.follow(b, true);
                double reach = 0;
                while (v.moving()) {
                    ChartProjection.follow(v, sites, 1, null, 5, now += STEP, now);
                    reach = ChartProjection.along();
                    last = smooth(last, name);
                    check(!ChartProjection.state().equals("DOCKED"), name + " docks on the way");
                    v.advance(STEP, true);
                }
                check(reach > .99, name + " stops short");
                // The server lists the new berth first.
                List<LiftSite> after = tour == 1 ? sites : Arrays.asList(to, from);
                for (double t = 0; t < 2; t += STEP) {
                    ChartProjection.follow(v, after, -1, null, -1, now += STEP, now);
                    last = smooth(last, name);
                }
                check(ChartProjection.state().equals("DOCKED"), name + " never docks");
            }
            if (a == b) continue;
            // Recalled at any moment, the station goes back the way it came.
            for (double t = 1; t < 24; t += 5) {
                ChartProjection.forget();
                Voyage v = Voyage.resume(a, b, true, t);
                ChartProjection.follow(v, new ArrayList<>(), -1, null, -1, now += STEP, now);
                double[] last = ChartProjection.station();
                v.follow(a, true);
                while (v.moving()) {
                    ChartProjection.follow(v, new ArrayList<>(), -1, null, -1, now += STEP, now);
                    last = smooth(last, name + " recalled at " + t);
                    v.advance(STEP, true);
                }
                for (double w = 0; w < 2; w += STEP) {
                    ChartProjection.follow(v, new ArrayList<>(), -1, null, -1, now += STEP, now);
                    last = smooth(last, name + " recalled at " + t);
                }
            }
        }
        ChartProjection.forget();
    }

    private static double[] smooth(double[] last, String name) {
        double[] at = ChartProjection.station();
        double step = Math.sqrt(Math.pow(at[0] - last[0], 2) + Math.pow(at[1] - last[1], 2) + Math.pow(at[2] - last[2], 2));
        check(step < .75, name + " skips " + step + " in " + ChartProjection.state());
        check(at[1] > .5 && at[1] < 3.6 && Math.hypot(at[0], at[2]) < 5.4, name + " leaves the table at " + at[0] + " " + at[1] + " " + at[2]);
        return at.clone();
    }

    private static void names() {
        LiftSite first = new LiftSite(0, BlockPos.ORIGIN, OrbitSurface.EARTH);
        LiftSite second = new LiftSite(0, new BlockPos(256, 64, 256), OrbitSurface.EARTH);
        LiftSite moon = new LiftSite(-28, BlockPos.ORIGIN, OrbitSurface.MOON);
        List<LiftSite> sites = new ArrayList<>();
        for (LiftSite site : Arrays.asList(first, second, moon)) {
            site.assignNumber(sites);
            sites.add(site);
        }
        check(first.number == 1 && second.number == 2 && moon.number == 1, "Per-world numbering");
        String original = second.label();
        check(second.validateName("北区油田", sites) == null, "Chinese name");
        second.alias = "北区油田";
        check(first.validateName(second.alias, sites) != null && moon.validateName(second.alias, sites) == null, "Duplicate scope");
        check(first.validateName(original, sites) != null, "Reserved number");
        for (String bad : Arrays.asList("123456789", "A§c", "A\nB"))
            check(first.validateName(bad, sites) != null, "Illegal name");
        java.util.Collections.swap(sites, 0, 1);
        LiftSite restored = LiftSite.load(sites.get(0).save());
        check(restored.label().equals("北区油田") && restored.centre.equals(second.centre), "Name round trip");
        restored.alias = "";
        check(restored.label().equals(original), "Reset after docking");
        net.minecraft.nbt.NBTTagCompound old = first.save();
        old.removeTag("SiteName");
        old.removeTag("SiteNumber");
        LiftSite legacy = LiftSite.load(old);
        legacy.assignNumber(new ArrayList<>());
        check(legacy.label().equals(first.label()), "Legacy number");
        for (String text : Arrays.asList("北区油田", "环山二号采矿基地", "", "环形山二号采矿基地")) {
            LiftLink.Rename sent = new LiftLink.Rename(), received = new LiftLink.Rename();
            sent.window = 37;
            sent.name = text;
            io.netty.buffer.ByteBuf bytes = io.netty.buffer.Unpooled.buffer();
            try {
                sent.toBytes(bytes);
                received.fromBytes(bytes);
                if (text.length() > LiftSite.MAX_NAME) check(received.name == null, "Oversized packet");
                else check(received.window == 37 && text.equals(received.name) && !bytes.isReadable(), "Name packet");
            } finally { bytes.release(); }
        }
    }

    private static void shaders() {
        java.util.Set<String> changes = new java.util.HashSet<>();
        String other = "//#define BORDER_FOG\n#define CLOUD_STYLE_DEFINE 3\n"
                + "#define DISTANCE_FOG 0.8\n#define ATMOSPHERIC_FOG_COLOR vec3(1.)\n#define BLOOM\n";
        check(StationShaders.vacuum(other, changes).equals(other) && changes.isEmpty(), "Unknown shader options");
        String generic = "  #define DISTANCE_FOG // enabled\r\n#define VOLUMETRIC_CLOUDS\r\n";
        check(StationShaders.vacuum(generic, changes).equals("#undef DISTANCE_FOG\r\n#undef VOLUMETRIC_CLOUDS\r\n"),
                "Generic station switches");
        String pack = "#define ATMOSPHERIC_FOG\n#define LIGHTSHAFT_QUALI_DEFINE 2 //[0 1 2 3 4]\n"
                + "#define CLOUD_STYLE_DEFINE -1\n#define BLOOM\n";
        check(StationShaders.vacuum(pack, changes).equals("#undef ATMOSPHERIC_FOG\n#define LIGHTSHAFT_QUALI_DEFINE 0\n"
                + "#define CLOUD_STYLE_DEFINE 0\n#define BLOOM\n"), "Station sky without losing lamp bloom");
        check(StationShaders.source(pack) == pack && StationShaders.select(pack, null, "minecraft:overworld", "world0") == pack,
                "Shared Overworld shaders stay untouched");
        String lighting = pack + "#define FRAGMENT_SHADER\n#define GBUFFERS_TERRAIN\n"
                + "void DoLighting(inout vec4 color, vec3 worldGeoNormal, vec2 lightmap, float emission) {\n"
                + "float shadowMultFloat = 0.; vec3 light = blockLighting + pow2(sceneLighting) + minLighting; }";
        for (String pass : Arrays.asList("GBUFFERS_TERRAIN", "DH_TERRAIN", "GBUFFERS_HAND", "GBUFFERS_ENTITIES")) {
            String result = StationShaders.vacuum(lighting.replace("GBUFFERS_TERRAIN", pass), changes);
            check(result.contains("vec3(nePlanetR, nePlanetG, nePlanetB)") == pass.endsWith("_TERRAIN"),
                    "Planet illumination pass " + pass);
        }
        check(!StationShaders.vacuum(lighting.replace("worldGeoNormal", "otherNormal"), changes).contains("nePlanet"),
                "Skip unknown lighting layout");
        double[] ocean = StationShaders.reflectance(new int[]{0xff0000, 0x5070a0, 0x5070a0}, 1, 3);
        double[] dust = StationShaders.reflectance(new int[]{0xb07040}, 1, 1);
        double[] ice = StationShaders.reflectance(new int[]{0xffffff}, 1, 1);
        check(ocean[2] > ocean[1] && ocean[1] > ocean[0] && dust[0] > dust[1] && dust[1] > dust[2],
                "Sample ocean and dust without the limb");
        check(ice[0] == ice[1] && ice[1] == ice[2] && ice[0] > 0 && ice[0] < .3, "Limit bright ice");
    }

    private static void surfaces() {
        check(SurfaceLight.forBody(null) == null, "Unknown dimension");
        for (OrbitSurface body : OrbitSurface.values()) {
            SurfaceLight light = SurfaceLight.forBody(body);
            if (body == OrbitSurface.EARTH || body == OrbitSurface.TRARS9) {
                check(light == null, "Preserve " + body);
                continue;
            }
            check(light != null, "Missing surface " + body);
            for (int i = 0; i < SurfaceLight.INPUTS.length; i++) {
                double value = light.input(i, body);
                check(value >= 0 && value <= 1, "Invalid " + SurfaceLight.INPUTS[i] + " on " + body);
            }
            check((SurfaceLight.radius(body) > 0) == (body.parent != null && body != OrbitSurface.TITAN),
                    "Visible parent for " + body);
        }
        check(SurfaceLight.radius(OrbitSurface.IO) > SurfaceLight.radius(OrbitSurface.EUROPA)
                && SurfaceLight.radius(OrbitSurface.EUROPA) > SurfaceLight.radius(OrbitSurface.GANYMEDE),
                "Apparent diameter of Jupiter");
        check(SurfaceLight.LUNAR.input(9, OrbitSurface.MOON) == 0
                && SurfaceLight.DUST.input(9, OrbitSurface.MARS) < SurfaceLight.ACID.input(9, OrbitSurface.VENUS),
                "Vacuum, dust and dense atmosphere");
        String pack = "#define OVERWORLD\n#define CLOUD_STYLE_DEFINE -1\n#define LIGHTSHAFT_QUALI_DEFINE 2\n"
                + "uniform vec3 fogColor;\n#define ATMOSPHERIC_FOG\n"
                + "if (isEyeInWater == 1) DoWaterFog(color, lViewPos);\n"
                + "#define GBUFFERS_SKYBASIC\ncolor.rgb += GetStars(starCoord, VdotU, VdotS);\n";
        java.util.Set<String> changes = new java.util.HashSet<>();
        String surface = SurfaceLight.LUNAR.apply(pack, changes);
        check(surface.equals(SurfaceLight.DUST.apply(pack, changes)) && surface.contains("neDensity")
                && surface.contains("DoWaterFog") && surface.contains("neSolarRadius")
                && !surface.contains("nePlanetR") && changes.contains("surface sky"), "Shared surface shader");
        check(SurfaceLight.ICE.apply("#define OVERWORLD\n", changes).equals("#define OVERWORLD\n"),
                "Leave other shader packs untouched");
    }

    public static void main(String[] args) {
        shaders();
        surfaces();
        names();
        OrbitSurface earth = OrbitSurface.EARTH, mars = OrbitSurface.MARS;
        total(earth, earth, 8);
        total(earth, mars, 24);
        total(earth, OrbitSurface.PROXIMA_B, 24);
        total(OrbitSurface.BARNARDA_C, OrbitSurface.BARNARDA_C1, 24);
        total(earth, OrbitSurface.TRARS9, 34);
        for (OrbitSurface to : new OrbitSurface[]{mars, OrbitSurface.PROXIMA_B}) {
            for (double t = .5; t < 24; t += .5) {
                // A cancelled voyage returns to the last berth, whichever stage it had reached.
                Voyage v = Voyage.resume(earth, to, true, t);
                double[] last;
                last = picture(v);
                v.follow(earth, true);
                run(v, "recall at " + t, last);
                check(v.shown == earth, "Recall at " + t + " ended at " + v.shown);
                // A later choice wins over the first.
                v = Voyage.resume(earth, to, true, t);
                last = picture(v);
                v.follow(OrbitSurface.KEPLER22B, true);
                run(v, "redirect at " + t, last);
                check(v.shown == OrbitSurface.KEPLER22B, "Redirect at " + t + " ended at " + v.shown);
            }
        }
        // The picture waits at the farthest point while the destination is still loading.
        Voyage slow = new Voyage(earth);
        slow.follow(mars, true);
        for (int i = 0; i < 1200; i++) slow.advance(STEP, false);
        check(slow.shown == earth && slow.away() == 1, "Did not wait for the destination");
        run(slow, "late picture", picture(slow));
        projection();
        chart();
        System.out.println("Station voyage: " + checks + " checks passed (isolated; no world or server route)");
    }
}
