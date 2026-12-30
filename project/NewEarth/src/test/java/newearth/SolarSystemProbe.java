package newearth;

import java.io.File;
import java.util.*;
import java.util.jar.*;
import micdoodle8.mods.galacticraft.api.galaxies.*;
import org.objectweb.asm.*;
import org.objectweb.asm.tree.*;
import org.objectweb.asm.tree.analysis.*;

/** Exercises the real registry and transforms the supplied installed jars without running a world. */
public final class SolarSystemProbe {
    private static int checks;
    private static void check(boolean ok, String message) {
        if (!ok) throw new AssertionError(message);
        checks++;
    }

    public static void main(String[] args) throws Exception {
        net.minecraft.launchwrapper.Launch.blackboard = new HashMap<>();
        net.minecraft.launchwrapper.Launch.blackboard.put("fml.deobfuscatedEnvironment", true);
        java.lang.reflect.Field home = net.minecraftforge.fml.relauncher.FMLInjectionData.class.getDeclaredField("minecraftHome");
        home.setAccessible(true); home.set(null, new File(".").getAbsoluteFile());
        Planet earthReference = new Planet("earth_reference");
        earthReference.setBodyIcon(new net.minecraft.util.ResourceLocation("galacticraftcore", "textures/gui/celestialbodies/earth.png"));
        earthReference.setAtmosphere(new micdoodle8.mods.galacticraft.api.world.AtmosphereInfo(true, true, false, 0, 0, 1));
        earthReference.atmosphere.composition.add(micdoodle8.mods.galacticraft.api.world.EnumAtmosphericGas.OXYGEN);
        SolarSystem targetSystem = new SolarSystem("target_system", "probe");
        Planet destination = new Planet("trars9").setParentSolarSystem(targetSystem);
        newearth.dimension.EndDimension.bindEarthProperties(destination, earthReference, net.minecraft.world.WorldProviderSurface.class, 1020, 6);
        check(destination.getReachable() && destination.getDimensionID() == 1020 && !destination.shouldAutoRegister(), "Destination points to OTG without duplicate registration");
        check(destination.getParentSolarSystem() == targetSystem, "Destination remains in its original star system");
        check(destination.getBodyIcon().equals(earthReference.getBodyIcon()) && destination.getTierRequirement() == 6, "Earth icon and test tier are applied");
        check(destination.atmosphere != earthReference.atmosphere && destination.atmosphere.composition.equals(earthReference.atmosphere.composition), "Earth atmosphere is copied without sharing mutable gas lists");
        check(destination.atmosphere.isBreathable() && destination.atmosphere.hasPrecipitation() && !destination.atmosphere.isCorrosive() && destination.atmosphere.thermalLevel() == 0 && destination.atmosphere.relativeDensity() == 1, "Earth environment properties are retained");
        java.lang.reflect.Field providerField = newearth.dimension.EndDimension.class.getDeclaredField("destinationProvider");
        providerField.setAccessible(true); Object previousProvider = providerField.get(null);
        try {
            providerField.set(null, net.minecraft.world.WorldProviderSurface.class);
            net.minecraft.world.WorldProviderSurface unbound = new net.minecraft.world.WorldProviderSurface();
            unbound.setDimension(1020);
            check(newearth.dimension.EndDimension.mapDimensionName(unbound).equals("trars9"), "Map names an unbound destination provider without querying its World");
            unbound.setDimension(0);
            check(newearth.dimension.EndDimension.mapDimensionName(unbound).equals(micdoodle8.mods.galacticraft.core.util.WorldUtil.getDimensionName(unbound)), "Other dimensions retain GC dimension names");
        } finally { providerField.set(null, previousProvider); }
        jumpTiming();
        jumpHarmony();
        crewFlights();
        crewClocks();
        crewWaiting();
        crewPatches();
        crewSeats();
        List<Planet> gs = new ArrayList<>(), ep = new ArrayList<>();
        for (String name : new String[] {"jupiter", "saturn", "uranus", "neptune", "pluto"}) {
            gs.add(new Planet(name));
            Planet target = new Planet(name + "ep");
            target.setTierRequired(9); GalaxyRegistry.registerPlanet(target); ep.add(target);
        }
        Moon io = moon("io", gs.get(0), 4);
        Moon enceladus = moon("enceladus", gs.get(1), 5);
        Moon titan = moon("titan", gs.get(1), 5);
        Moon miranda = moon("miranda", gs.get(2), 5);
        Moon triton = moon("tritonep", ep.get(3), 7);
        Satellite station = new Satellite("probe_station").setParentBody(gs.get(4));
        GalaxyRegistry.registerSatellite(station);
        Planet eris = new Planet("eris"); eris.setTierRequired(9); GalaxyRegistry.registerPlanet(eris);
        GalaxyRegistry.refreshGalaxies();
        check(GalaxyRegistry.getMoonsForPlanet(gs.get(1)).contains(enceladus), "Precondition: old parent indexed");
        PlanetHooks.integrate(gs, ep, eris);
        check(io.getParentPlanet() == ep.get(0) && io.getTierRequirement() == 4, "GS Io retained at T4 under EP Jupiter");
        check(enceladus.getParentPlanet() == ep.get(1) && enceladus.getTierRequirement() == 5, "GS Enceladus retained at T5");
        check(titan.getParentPlanet() == ep.get(1), "Pending Titan choice is preserved");
        check(miranda.getParentPlanet() == ep.get(2) && miranda.getTierRequirement() == 5, "Miranda stays T5 under pending Uranus gate");
        check(ep.get(2).getTierRequirement() == 5, "Uranus main gate agrees with its T5 exploration stage");
        check(triton.getTierRequirement() == 6 && ep.get(3).getTierRequirement() == 6, "Neptune and EP Triton agree at T6");
        check(station.getParentPlanet() == ep.get(4) && station.getTierRequirement() == 6, "Pluto station parent and stage agree");
        check(GalaxyRegistry.getMoonsForPlanet(gs.get(1)).isEmpty(), "Old moon index removed");
        check(GalaxyRegistry.getMoonsForPlanet(ep.get(1)).contains(enceladus), "New moon index rebuilt");
        check(eris.getTierRequirement() == 6, "Eris tier is six");
        check(!PlanetHooks.allowTransfer(null, eris.getDimensionID(), null), "Missing actual rocket fails Eris authorization");
        check(PlanetHooks.filterDestinations(Arrays.asList(eris.getDimensionID()), null).isEmpty(), "Eris removed from unauthorized selection");
        PlanetHooks.integrate(gs, ep, eris);
        check(GalaxyRegistry.getMoonsForPlanet(ep.get(1)).size() == 2, "Repeated integration does not duplicate moons");
        gs.set(4, null);
        Moon orphan = moon("probe_orphan", null, 1);
        PlanetHooks.integrate(gs, ep, eris);
        check(orphan.getParentPlanet() == null, "Disabled GS Pluto does not capture unrelated null-parent moons");
        check(ep.get(4).getTierRequirement() == 6, "EP Pluto remains valid without a GS Pluto object");
        checkConfig();
        checkCatalogue();
        for (String name : new String[] {"jupiter", "saturn", "uranus", "neptune"})
            check(PlanetHooks.isReplacedDummy(name), "GC fallback suppressed: " + name);
        for (String name : new String[] {"mercury", "ceres", "mars", "haumea"})
            check(!PlanetHooks.isReplacedDummy(name), "Other GC fallback untouched: " + name);
        Moon titania = moon("titaniaep", ep.get(2), 6);
        check(!PlanetHooks.hasReachableMoonCounterpart("titania"), "Display-only counterpart does not hide GS dummy");
        titania.setDimensionInfo(-998, micdoodle8.mods.galacticraft.core.dimension.WorldProviderMoon.class);
        check(PlanetHooks.hasReachableMoonCounterpart("titania"), "Reachable EP Titania replaces GS display moon");
        Moon rhea = moon("rheaep", ep.get(1), 5);
        rhea.setDimensionInfo(-997, micdoodle8.mods.galacticraft.core.dimension.WorldProviderMoon.class);
        check(PlanetHooks.hasReachableMoonCounterpart("rheya"), "GS Rheya alias matches reachable EP Rhea");
        check(!PlanetHooks.hasReachableMoonCounterpart("charon"), "Charon remains when no reachable replacement exists");
        checkNames();
        checkAe2FeaturePolicy();

        String runtime = System.getenv("NEWEARTH_RUNTIME_MODS");
        if (runtime != null && !runtime.isEmpty()) transformRuntime(new File(runtime));
        else System.out.println("Installed-jar bytecode checks skipped; set NEWEARTH_RUNTIME_MODS to a test mods directory");
        String summary = "NewEarth solar system: " + checks + " checks passed (isolated; no world or flight)";
        System.out.println(summary);
        java.nio.file.Files.write(java.nio.file.Paths.get("result.txt"), (summary + "\n").getBytes(java.nio.charset.StandardCharsets.UTF_8));
    }

    private enum Ae2Feature {
        QUANTUM_NETWORK_BRIDGE, QUANTUM_LINKING_CARD, SPATIAL_IO, CHANNELS, WIRELESS_ACCESS_TERMINAL
    }

    private static void checkAe2FeaturePolicy() {
        EnumSet<Ae2Feature> enabled = EnumSet.noneOf(Ae2Feature.class);
        for (Ae2Feature feature : Ae2Feature.values()) ContentTransformer.addAe2Feature(enabled, feature);
        check(enabled.equals(EnumSet.of(Ae2Feature.WIRELESS_ACCESS_TERMINAL)),
                "Quantum, spatial and channel features are disabled; local wireless is retained");
    }

    private static void checkAe2Bytecode(JarFile jar) throws Exception {
        String target = "appeng.core.AEConfig";
        JarEntry entry = jar.getJarEntry("appeng/core/AEConfig.class");
        if (entry == null) return;
        ContentTransformer transformer = new ContentTransformer();
        byte[] original = readEntry(jar, entry);
        byte[] patched = transformer.transform(target, target, original);
        check(!Arrays.equals(original, patched), "Installed AE2 feature initialization is patched");
        check(transformer.transform(target, target, patched) == patched, "AE2 feature patch is idempotent");
        ClassNode node = new ClassNode();
        new ClassReader(patched).accept(node, ClassReader.EXPAND_FRAMES);
        MethodNode constructor = node.methods.stream().filter(method -> method.name.equals("<init>")
                && method.desc.equals("(Ljava/io/File;)V")).findFirst().get();
        new Analyzer<>(new BasicVerifier()).analyze(node.name, constructor);
        long hooks = Arrays.stream(constructor.instructions.toArray()).filter(instruction -> instruction instanceof MethodInsnNode
                && ((MethodInsnNode) instruction).owner.equals("newearth/ContentTransformer")
                && ((MethodInsnNode) instruction).name.equals("addAe2Feature")).count();
        check(hooks == 2, "Both paths into AE2's in-memory feature set are filtered");
        System.out.println("Verified installed AE2 feature initialization: " + jar.getName());
    }

    /** Loading time varies, so the picture must hold for any wait and then always reveal the destination. */
    private static void jumpTiming() {
        for (double wait : new double[] {0, 9}) {
            newearth.client.WarpCurve curve = new newearth.client.WarpCurve();
            double leaving = -1, travelled = 0, opacity = 1;
            boolean covered = true, forward = true, fades = true;
            for (double t = 0; !newearth.client.WarpCurve.finished(leaving); t += .05) {
                if (leaving >= 0) leaving += .05;
                else if (t >= newearth.client.WarpCurve.READY + wait) leaving = 0;
                curve.advance(t, leaving, .05);
                if (leaving < 0) covered &= curve.opacity == 1;
                forward &= curve.travel >= travelled;
                fades &= curve.opacity <= opacity;
                travelled = curve.travel; opacity = curve.opacity;
            }
            check(covered && forward && fades && opacity == 0, "Jump covers loading and clears after " + wait + " s of waiting");
        }
    }

    /** Engines, light, flash and hull act together at the start, and the ship is gone before the destination shows. */
    private static void jumpHarmony() {
        newearth.client.WarpCurve c = new newearth.client.WarpCurve();
        double[] last = null, steepest = new double[3], when = new double[3];
        double flash = 0, flashAt = 0, back = 0, backAt = 0;
        boolean smooth = true, thrusting = true, vanished = true, together = true;
        for (int i = 0; ; i++) {
            double t = i * .01, leaving = t < newearth.client.WarpCurve.READY ? -1 : t - newearth.client.WarpCurve.READY;
            if (newearth.client.WarpCurve.finished(leaving)) break;
            c.advance(t, leaving, .01);
            double[] now = {c.power, c.stretch, c.lead, c.flash, c.size, c.opacity};
            if (last != null) for (int k = 0; k < now.length; k++) {
                smooth &= Math.abs(now[k] - last[k]) < (k == 2 && leaving >= 0 ? 1.2 : .12);
                if (leaving < 0 && k < 3 && now[k] - last[k] > steepest[k]) { steepest[k] = now[k] - last[k]; when[k] = t; }
            }
            if (leaving < 0 && c.flash > flash) { flash = c.flash; flashAt = t; }
            if (leaving >= 0 && c.flash > back) { back = c.flash; backAt = leaving; together = c.lead > 1 && c.lead < 8; }
            // Full power until the ship is far away, and nothing of it left once the picture fades.
            if (leaving >= 0 && c.lead < 12) thrusting &= c.power > .9;
            if (c.opacity < 1) vanished &= c.size == 0 && c.stretch < .1;
            last = now;
        }
        for (double t : when) together &= Math.abs(t - flashAt) < .06;
        check(together, "Engines, light, hull and flash of a jump act together: " + Arrays.toString(when) + " / " + flashAt + ", exit " + backAt);
        check(smooth && thrusting && vanished, "A jumping ship leaves under power and ahead of the fade: " + smooth + thrusting + vanished);
    }

    /** A server with its players' dimensions, and what each player was told. */
    private static final class Server implements CrewFlights.Port {
        final Map<UUID, Integer> where = new HashMap<>();
        final List<String> log = new ArrayList<>();
        final CrewFlights flights = new CrewFlights(this);
        long last;
        UUID join(int dimension) { UUID id = UUID.randomUUID(); where.put(id, dimension); return id; }
        public Integer dimension(UUID player) { return where.get(player); }
        public void start(UUID player, CrewFlights.Flight flight) { log.add("start " + player); last = flight.id; }
        public void cancel(UUID player, CrewFlights.Flight flight) { log.add("cancel " + player); }
        List<String> told() { List<String> result = new ArrayList<>(log); log.clear(); return result; }
        void ticks(int count) { while (count-- > 0) flights.tick(); }
    }

    private static void crewFlights() {
        Server s = new Server();
        UUID a = s.join(0), a1 = s.join(0), a2 = s.join(0), b = s.join(0), b1 = s.join(0), solo = s.join(0);
        s.flights.board(a, Arrays.asList(a2, a1, a), 9, 0);
        s.flights.board(b, Arrays.asList(b1, b), 10, 0);
        s.flights.board(solo, Collections.singletonList(solo), 10, 0);
        check(s.flights.depart(solo, 50, true) == null && s.flights.depart(a1, 50, true) == null && s.told().isEmpty(),
                "A lone pilot and a passenger start no common jump");
        CrewFlights.Flight first = s.flights.depart(a, 50, true);
        long id = s.last;
        check(first.tier == 9 && s.told().equals(Arrays.asList("start " + a2, "start " + a1, "start " + a)), "The whole crew starts together");
        check(s.flights.depart(a, 50, true) == null && s.told().isEmpty(), "Choosing twice starts one jump");
        check(s.flights.travelling(a1) && !s.flights.travelling(b1), "Another ship still waits for its own pilot");
        s.where.put(a, 50); s.ticks(10);
        check(!s.flights.travelling(a) && s.flights.travelling(a1), "Passengers may follow behind the pilot");
        s.flights.depart(b, 1020, true);
        check(s.last != id && s.told().equals(Arrays.asList("start " + b1, "start " + b)), "The second ship has a flight of its own");
        s.where.put(a1, 50); s.where.put(a2, 50); s.where.put(b, 1020); s.where.put(b1, 1020); s.ticks(200);
        check(s.told().isEmpty() && !s.flights.travelling(a2) && !s.flights.travelling(b1), "A normal flight ends without a cancellation");

        s.flights.board(a, Arrays.asList(a1, a2, a), 9, 50);
        s.flights.depart(a, 0, false);
        check(s.told().isEmpty(), "A refused destination starts nothing");
        s.flights.board(a, Arrays.asList(a1, a2, a), 9, 50);
        s.flights.depart(a, 0, true); s.told(); s.ticks(5);
        check(new HashSet<>(s.told()).equals(new HashSet<>(Arrays.asList("cancel " + a, "cancel " + a1, "cancel " + a2))),
                "A pilot who stays behind cancels the jump for everybody");
        s.flights.board(a, Arrays.asList(a1, a2, a), 9, 50);
        s.flights.depart(a, 0, true); s.told();
        s.where.put(a, 0); s.where.remove(a1); s.ticks(1);
        check(s.told().equals(Collections.singletonList("cancel " + a1)) && s.flights.travelling(a2), "One lost connection leaves the others under way");
        s.ticks(98); check(s.flights.travelling(a2), "A slow transfer is not given up early");
        s.ticks(1);
        check(s.told().equals(Collections.singletonList("cancel " + a2)) && !s.flights.travelling(a2), "A passenger who never leaves is released");
        s.where.put(a1, 0);
        s.flights.board(a, Arrays.asList(a1, a), 9, 0);
        s.where.remove(a); s.flights.left(a); s.ticks(5000); s.where.put(a, 0);
        check(s.told().isEmpty() && s.flights.depart(a, 50, true) != null && s.told().equals(Arrays.asList("start " + a1, "start " + a)),
                "A pilot who reconnects still chooses for the whole crew");
        s.where.put(a, 50); s.where.put(a1, 50); s.ticks(1); s.where.put(a, 0); s.where.put(a1, 0);
        s.flights.board(a, Arrays.asList(a1, a), 9, 0); s.flights.left(a1);
        check(s.flights.depart(a, 50, true) == null && s.told().isEmpty(), "A pilot whose passengers left flies alone");
    }

    /** The list GS keeps: every login makes a new player object with the same identity. */
    private static void crewWaiting() throws Exception {
        Map<Object[], ArrayList<Object[]>> waiting = new java.util.concurrent.ConcurrentHashMap<>();
        java.util.function.Function<Object[], UUID> id = player -> (UUID) player[0];
        Object[] pilot = {UUID.randomUUID()}, one = {UUID.randomUUID()}, two = {UUID.randomUUID()}, other = {UUID.randomUUID()}, third = {UUID.randomUUID()};
        waiting.put(pilot, new ArrayList<>(Arrays.asList(one, two)));
        waiting.put(other, new ArrayList<>(Collections.singletonList(third)));
        CrewFlights.dropped(waiting, id.apply(pilot), id);
        check(waiting.get(pilot).size() == 2, "Passengers stay listed while their pilot is offline");
        Object[] back = {pilot[0]};
        CrewFlights.returned(waiting, back, id); CrewFlights.returned(waiting, back, id);
        check(waiting.size() == 2 && !waiting.containsKey(pilot) && waiting.get(back).equals(Arrays.asList(one, two))
                && waiting.get(other).size() == 1, "A returning pilot takes over exactly the passengers who waited");
        CrewFlights.dropped(waiting, id.apply(one), id); CrewFlights.dropped(waiting, id.apply(third), id);
        check(waiting.size() == 1 && waiting.get(back).equals(Collections.singletonList(two)), "A passenger who leaves is no longer sent along");
        check(Class.forName("galaxyspace.core.network.trackers.MultiSeatRocketDriverTracker", false, SolarSystemProbe.class.getClassLoader())
                .getDeclaredField(JumpNetwork.WAITING).getType() == Map.class, "GS still keeps its waiting passengers in this list");
    }

    /** Real frame times: every client has its own latency and stalls while the destination loads. */
    private static void crewClocks() {
        final long second = 1_000_000_000L, origin = Long.MAX_VALUE - 5 * second;
        // When the client starts by itself, hears of the start, and stalls, and for how long.
        double[][] clients = {{-.12, .06, .3, .9}, {.04, .04, .2, 2.4}, {.25, .25, 9, 0}, {.09, .09, 1.0, .5}};
        double[] times = new double[clients.length], exits = new double[clients.length];
        boolean forward = true, complete = true;
        for (int i = 0; i < clients.length; i++) {
            double[] c = clients[i];
            newearth.client.WarpClock clock = new newearth.client.WarpClock(origin + (long) (c[0] * second));
            boolean stalled = false;
            for (double now = c[0]; exits[i] == 0; now += 1 / 60.0) {
                if (!stalled && now >= c[2]) { now += c[3]; stalled = true; }
                if (now >= c[1]) { clock.join(7, origin); clock.join(7, origin + second); clock.join(8, origin + 3 * second); }
                double before = clock.time, step = clock.frame(origin + (long) (now * second));
                forward &= step >= 0 && clock.time >= before;
                complete &= step <= .3 + 1e-9;
                if (now < 5.5) times[i] = clock.time - now;
                if (clock.time >= newearth.client.WarpCurve.READY) exits[i] = now;
            }
            clock.leave(); double left = clock.time; clock.leave();
            clock.frame(origin + (long) ((exits[i] + 2) * second));
            check(clock.leaving > 0 && clock.time > left, "The exit runs at its own pace");
        }
        for (int i = 0; i < clients.length; i++) forward &= Math.abs(times[i]) < .03 && Math.abs(exits[i] - newearth.client.WarpCurve.READY) < .05;
        check(forward && complete, "A crew is level again before the exit without skipping a part: " + Arrays.toString(times) + Arrays.toString(exits));
        newearth.client.WarpClock alone = new newearth.client.WarpClock(origin);
        alone.frame(origin + 3 * second);
        check(alone.time == .1, "A lone pilot resumes after a stall as before");
        alone.leave(); alone.frame(origin + 3 * second + second / 20);
        check(alone.leaving == .05 && !newearth.client.WarpCurve.finished(alone.leaving), "A cancelled jump fades out from any moment");

        CrewFlights.Flight[] sent = new CrewFlights.Flight[1];
        CrewFlights flights = new CrewFlights(new CrewFlights.Port() {
            public Integer dimension(UUID player) { return 0; }
            public void start(UUID player, CrewFlights.Flight flight) { sent[0] = flight; }
            public void cancel(UUID player, CrewFlights.Flight flight) { }
        });
        UUID pilot = UUID.randomUUID();
        flights.board(pilot, Arrays.asList(UUID.randomUUID(), pilot), 10, -29); flights.depart(pilot, 1020, true);
        io.netty.buffer.ByteBuf bytes = io.netty.buffer.Unpooled.buffer();
        try {
            new JumpNetwork.Jump(sent[0], 10, 480).toBytes(bytes);
            JumpNetwork.Jump got = new JumpNetwork.Jump(); got.fromBytes(bytes);
            check(got.id == sent[0].id && got.id != 0 && got.tier == 10 && got.origin == -29 && got.target == 1020 && got.late == 480
                    && bytes.readableBytes() == 0, "The start of a flight survives the network round trip");
        } finally { bytes.release(); }
    }

    /** A server world with nothing in it but the ship and its crew. */
    private static final class Pad extends net.minecraft.world.World {
        Pad() {
            super(null, new net.minecraft.world.storage.WorldInfo(new net.minecraft.nbt.NBTTagCompound()),
                    new net.minecraft.world.WorldProviderSurface(), new net.minecraft.profiler.Profiler(), false);
        }
        @Override protected net.minecraft.world.chunk.IChunkProvider createChunkProvider() { return null; }
        @Override protected boolean isChunkLoaded(int x, int z, boolean allowEmpty) { return true; }
        @Override public net.minecraft.util.math.BlockPos getSpawnPoint() { return net.minecraft.util.math.BlockPos.ORIGIN; }
    }

    private static final class Rider extends net.minecraft.entity.player.EntityPlayer {
        Rider(net.minecraft.world.World world, String name) { super(world, new com.mojang.authlib.GameProfile(UUID.randomUUID(), name)); }
        @Override public void dismountEntity(net.minecraft.entity.Entity ship) { }
        @Override public boolean isSpectator() { return false; }
        @Override public boolean isCreative() { return false; }
    }

    private static void crewSeats() {
        net.minecraft.init.Bootstrap.register();
        Pad pad = new Pad();
        for (EntityTier9Rocket ship : new EntityTier9Rocket[]{new EntityTier9Rocket(pad), new EntityTier10Rocket(pad)}) {
            Rider first = new Rider(pad, "first"), second = new Rider(pad, "second"), third = new Rider(pad, "third"), ashore = new Rider(pad, "ashore");
            for (Rider rider : new Rider[]{first, second, third}) check(rider.startRiding(ship, true), "Boarding");
            check(ship.getDriver() == first && CrewSeats.flies(first, ship) && !CrewSeats.flies(second, ship) && !CrewSeats.flies(third, ship)
                    && !CrewSeats.flies(ashore, ship), "Only the first aboard flies the ship");
            check(CrewSeats.accepts(first, "S_IGNITE_ROCKET", null) && CrewSeats.accepts(first, "S_UPDATE_SHIP_YAW", null)
                    && !CrewSeats.accepts(third, "S_UPDATE_SHIP_PITCH", null) && CrewSeats.accepts(third, "S_OPEN_FUEL_GUI", null),
                    "Passengers keep every order that does not fly the ship");
            for (Rider rider : new Rider[]{first, second, third})
                check(newearth.client.CrewView.pivot(ship, rider) == (float) ship.getMountedYOffset(rider), "Everybody tilts with the hull");
            ArrayList<Object> status = new ArrayList<>();
            ship.getNetworkedData(status);
            check(Collections.frequency(status, CrewSeats.NOBODY) == 1 && !status.contains(third.getEntityId())
                    && status.get(status.indexOf(CrewSeats.NOBODY) + 1) instanceof String, "GC's status packet moves no rider");
            io.netty.buffer.ByteBuf bytes = io.netty.buffer.Unpooled.buffer();
            try {
                new CrewSeats.Crew(ship).toBytes(bytes);
                CrewSeats.Crew got = new CrewSeats.Crew(); got.fromBytes(bytes);
                check(got.ship == ship.getEntityId() && Arrays.equals(got.riders, new int[]{third.getEntityId(), second.getEntityId(), first.getEntityId()})
                        && bytes.readableBytes() == 0, "The seat order survives the network round trip");
            } finally { bytes.release(); }
            first.dismountRidingEntity();
            check(ship.getDriver() == second && CrewSeats.flies(second, ship), "The next in line takes over when the pilot leaves");
            check(first.startRiding(ship) && ship.getDriver() == second, "A pilot who comes back takes a passenger seat");
        }
    }

    private static void crewPatches() throws Exception {
        String[] names = {"micdoodle8.mods.galacticraft.core.tick.TickHandlerServer", "galaxyspace.core.network.trackers.MultiSeatRocketDriverTracker",
                "micdoodle8.mods.galacticraft.core.network.PacketRotateRocket", "micdoodle8.mods.galacticraft.core.network.PacketSimple"};
        String[] calls = {"newearth/JumpNetwork.scheduled", "com/google/common/collect/Maps.newConcurrentMap", "newearth/CrewSeats.steers", "newearth/CrewSeats.accepts"};
        for (int i = 0; i < names.length; i++) {
            ClassNode node = new ClassNode();
            try (java.io.InputStream in = SolarSystemProbe.class.getResourceAsStream("/" + names[i].replace('.', '/') + ".class")) {
                java.io.ByteArrayOutputStream out = new java.io.ByteArrayOutputStream();
                byte[] buffer = new byte[8192];
                for (int n; (n = in.read(buffer)) > 0;) out.write(buffer, 0, n);
                new ClassReader(new PlanetTransformer().transform(names[i], names[i], out.toByteArray())).accept(node, ClassReader.EXPAND_FRAMES);
            }
            int found = 0;
            for (MethodNode method : node.methods) {
                for (AbstractInsnNode instruction : method.instructions.toArray()) if (instruction instanceof MethodInsnNode) {
                    MethodInsnNode call = (MethodInsnNode) instruction;
                    if ((call.owner + "." + call.name).equals(calls[i])) found++;
                }
                if ((method.access & (Opcodes.ACC_ABSTRACT | Opcodes.ACC_NATIVE)) == 0) new Analyzer<>(new BasicVerifier()).analyze(node.name, method);
            }
            check(found == 1, "Crew flights are attached to " + names[i]);
        }
    }

    private static Moon moon(String name, Planet parent, int tier) {
        Moon moon = new Moon(name).setParentPlanet(parent); moon.setTierRequired(tier); GalaxyRegistry.registerMoon(moon); return moon;
    }

    private static void transformRuntime(File directory) throws Exception {
        Set<String> required = new HashSet<>(Arrays.asList(
                "galaxyspace.systems.SolarSystem.SolarSystemBodies",
                "com.mjr.extraplanets.client.gui.screen.CustomCelestialSelection",
                "micdoodle8.mods.galacticraft.core.GalacticraftCore",
                "micdoodle8.mods.galacticraft.core.network.PacketDynamic",
                "micdoodle8.mods.galacticraft.api.GalacticraftRegistry",
                "micdoodle8.mods.galacticraft.core.client.gui.screen.GuiCelestialSelection",
                "micdoodle8.mods.galacticraft.core.util.WorldUtil",
                "micdoodle8.mods.galacticraft.core.tick.TickHandlerServer", "galaxyspace.core.network.trackers.MultiSeatRocketDriverTracker",
                "micdoodle8.mods.galacticraft.core.network.PacketRotateRocket", "micdoodle8.mods.galacticraft.core.network.PacketSimple",
                "galaxyspace.core.prefab.items.rockets.ItemTier6Rocket", "galaxyspace.core.prefab.entities.EntityTier6Rocket",
                "com.mjr.extraplanets.planets.Neptune.WorldProviderNeptune", "com.mjr.extraplanets.planets.Pluto.WorldProviderPluto",
                "com.mjr.extraplanets.planets.Eris.WorldProviderEris",
                "com.mjr.extraplanets.planets.Saturn.spacestation.WorldProviderSaturnOrbit",
                "com.mjr.extraplanets.planets.Neptune.spacestation.WorldProviderNeptuneOrbit",
                "com.mjr.extraplanets.planets.Pluto.spacestation.WorldProviderPlutoOrbit",
                "com.mjr.extraplanets.planets.Eris.spacestation.WorldProviderErisOrbit"));
        File[] jars = directory.listFiles((dir, name) -> name.endsWith(".jar"));
        if (jars == null) throw new IllegalArgumentException("Missing runtime mods directory " + directory);
        PlanetTransformer transformer = new PlanetTransformer();
        File epFile = null;
        Set<String> targets = new HashSet<>(required);
        Set<String> teleportTypes = new HashSet<>();
        int untouched = 0;
        for (File file : jars) try (JarFile jar = new JarFile(file)) {
            checkAe2Bytecode(jar);
            if (jar.getJarEntry("com/mjr/extraplanets/ExtraPlanets.class") != null) epFile = file;
            // A target-only test missed TeleportTypeSaturnOrbit being intercepted.
            // Sweep every non-target class, including all four sibling teleport types.
            Enumeration<JarEntry> entries = jar.entries();
            while (entries.hasMoreElements()) {
                JarEntry entry = entries.nextElement();
                if (!entry.getName().endsWith(".class")) continue;
                String name = entry.getName().substring(0, entry.getName().length() - 6).replace('/', '.');
                if (targets.contains(name)) continue;
                byte[] original = readEntry(jar, entry);
                if (transformer.transform(name, name, original) != original)
                    throw new AssertionError("Non-target class was modified: " + name);
                untouched++;
                for (String planet : new String[] {"Saturn", "Neptune", "Pluto", "Eris"})
                    if (name.equals("com.mjr.extraplanets.planets." + planet + ".spacestation.TeleportType" + planet + "Orbit"))
                        teleportTypes.add(name);
            }
            for (String name : new ArrayList<>(required)) {
                JarEntry entry = jar.getJarEntry(name.replace('.', '/') + ".class");
                if (entry == null) continue;
                byte[] original;
                try (java.io.InputStream input = jar.getInputStream(entry)) {
                    java.io.ByteArrayOutputStream output = new java.io.ByteArrayOutputStream();
                    byte[] buffer = new byte[8192]; int count;
                    while ((count = input.read(buffer)) >= 0) output.write(buffer, 0, count);
                    original = output.toByteArray();
                }
                byte[] patched = transformer.transform(name, name, original);
                check(!Arrays.equals(original, patched), "Installed patch applied: " + name);
                ClassNode node = new ClassNode(); new ClassReader(patched).accept(node, ClassReader.EXPAND_FRAMES);
                for (MethodNode method : node.methods) {
                    if ((method.access & (Opcodes.ACC_ABSTRACT | Opcodes.ACC_NATIVE)) == 0)
                        new Analyzer<>(new BasicVerifier()).analyze(node.name, method);
                }
                check(true, "Installed bytecode dataflow valid: " + name);
                if (name.endsWith("WorldUtil")) {
                    int mapHooks = 0;
                    for (MethodNode method : node.methods) if (method.name.equals("getArrayOfPossibleDimensions"))
                        for (AbstractInsnNode instruction : method.instructions.toArray()) if (instruction instanceof MethodInsnNode) {
                            MethodInsnNode call = (MethodInsnNode) instruction;
                            if (call.owner.equals("newearth/PlanetHooks") && call.name.equals("addEndDestination")) mapHooks++;
                        }
                    check(mapHooks == 1, "Allowed OTG destination survives GC client-map conversion");
                }
                if (name.endsWith("GuiCelestialSelection") || name.endsWith("CustomCelestialSelection")) checkMapPatch(node);
                if (name.endsWith("WorldProviderNeptune") || name.endsWith("WorldProviderPluto") || name.endsWith("WorldProviderEris"))
                    executeGate(node);
                required.remove(name);
                System.out.println("Verified installed target: " + name + " in " + file.getName());
            }
        }
        check(required.isEmpty(), "Every required runtime target found: " + required);
        check(untouched > 0, "Non-target installed classes are unchanged");
        check(teleportTypes.size() == 4, "All four orbit teleport types load without interception");
        System.out.println("Verified " + untouched + " non-target classes unchanged, including four orbit teleport types");
        check(epFile != null, "Installed EP resource pack found");
        checkLanguageLoading(epFile);
    }

    private static void checkLanguageLoading(File epFile) throws Exception {
        net.minecraft.client.resources.data.MetadataSerializer serializer = new net.minecraft.client.resources.data.MetadataSerializer();
        serializer.registerMetadataSectionType(new net.minecraft.client.resources.data.PackMetadataSectionSerializer(),
                net.minecraft.client.resources.data.PackMetadataSection.class);
        net.minecraft.client.resources.IResourcePack addon = new net.minecraft.client.resources.FolderResourcePack(
                new File(System.getProperty("newearth.resourceRoot")));
        net.minecraft.client.resources.data.PackMetadataSection metadata = addon.getPackMetadata(serializer, "pack");
        check(metadata != null && metadata.getPackFormat() == 3, "Forge selects modern lowercase language paths");
        net.minecraft.client.resources.IResourcePack legacyAddon = new net.minecraft.client.resources.LegacyV2Adapter(addon);
        net.minecraft.client.resources.IResourcePack ep = new net.minecraft.client.resources.LegacyV2Adapter(
                new net.minecraft.client.resources.FileResourcePack(epFile));
        net.minecraft.client.resources.SimpleReloadableResourceManager manager = new net.minecraft.client.resources.SimpleReloadableResourceManager(serializer);
        net.minecraft.client.resources.Locale locale = new net.minecraft.client.resources.Locale();
        manager.reloadResources(Arrays.asList(ep, legacyAddon));
        locale.loadLocaleDataFiles(manager, Arrays.asList("en_us", "zh_cn"));
        check(locale.formatMessage("planet.JupiterEP", new Object[0]).contains("2.0"), "Control reproduces old-format addon ignoring lowercase translations");
        manager.reloadResources(Arrays.asList(ep, addon));
        for (String language : new String[] {"en_us", "zh_cn"}) {
            locale.loadLocaleDataFiles(manager, language.equals("zh_cn") ? Arrays.asList("en_us", "zh_cn") : Arrays.asList("en_us"));
            java.util.Properties expected = new java.util.Properties();
            try (java.io.Reader reader = new java.io.InputStreamReader(SolarSystemProbe.class.getResourceAsStream(
                    "/assets/extraplanets/lang/" + language + ".lang"), java.nio.charset.StandardCharsets.UTF_8)) { expected.load(reader); }
            for (String key : expected.stringPropertyNames())
                check(locale.formatMessage(key, new Object[0]).equals(expected.getProperty(key)), "Actual Locale override: " + language + " / " + key);
            for (String mod : new String[] {"galaxyspace", "extraplanets"}) {
                String tag = mod.equals("galaxyspace") ? "GS" : "EP";
                String prefix = "item.newearth." + mod + ".";
                boolean zh = language.equals("zh_cn");
                check(locale.formatMessage(prefix + "advanced_battery.name", new Object[0]).equals(
                        zh ? "高级电池（" + tag + "）" : "Advanced Battery (" + tag + ")"), "Advanced battery source: " + tag);
                check(locale.formatMessage(prefix + "ultimate_battery.name", new Object[0]).equals(
                        zh ? "终极电池（" + tag + "）" : "Ultimate Battery (" + tag + ")"), "Ultimate battery source: " + tag);
            }
            checkMapFacts(locale, language);
            System.out.println("Actual MC Locale " + language + ": " + locale.formatMessage("planet.JupiterEP", new Object[0])
                    + ", " + locale.formatMessage("planet.MercuryEP", new Object[0]));
        }
    }

    private static void checkMapPatch(ClassNode node) {
        int hints = 0, renders = 0, legacy = 0;
        for (MethodNode method : node.methods) for (AbstractInsnNode i : method.instructions.toArray()) {
            if (i instanceof MethodInsnNode) {
                MethodInsnNode call = (MethodInsnNode) i;
                if (call.owner.equals("newearth/client/CatalogueHooks") && call.name.equals("drawFacts")) renders++;
                if (call.owner.equals("newearth/client/CatalogueHooks") && call.name.equals("legacyDetails")) legacy++;
            }
            if (method.name.equals("drawButtons") && i.getOpcode() == Opcodes.POP2 && i.getNext().getOpcode() == Opcodes.ICONST_0
                    && i.getNext().getNext().getOpcode() == Opcodes.IFEQ) hints++;
        }
        check(hints == 1, "Zoom hint disabled without altering selection input: " + node.name);
        check(renders > 0, "Right-panel facts drawn after map buttons: " + node.name);
        if (node.name.contains("CustomCelestialSelection")) check(legacy == 1, "Legacy details gated; galaxy controls retained");
    }

    private static void checkMapFacts(net.minecraft.client.resources.Locale locale, String language) throws Exception {
        for (java.lang.reflect.Field field : net.minecraft.client.resources.I18n.class.getDeclaredFields())
            if (field.getType() == net.minecraft.client.resources.Locale.class) { field.setAccessible(true); field.set(null, locale); }
        java.util.Properties expected = new java.util.Properties();
        try (java.io.Reader reader = new java.io.InputStreamReader(SolarSystemProbe.class.getResourceAsStream(
                "/assets/newearth/lang/" + language + ".lang"), java.nio.charset.StandardCharsets.UTF_8)) { expected.load(reader); }
        Object[] values = {"1", "2"};
        for (String key : expected.stringPropertyNames())
            check(locale.formatMessage(key, values).equals(String.format(expected.getProperty(key), values)), "Actual map translation: " + key);
        Planet body = new Planet("mercuryep");
        body.setDimensionInfo(0, net.minecraft.world.WorldProviderSurface.class);
        body.setTierRequired(3);
        body.setAtmosphere(new micdoodle8.mods.galacticraft.api.world.AtmosphereInfo(false, false, false, -5, 0, 0));
        List<String> rows = newearth.client.PlanetFacts.describe(body);
        check(rows.stream().anyMatch(row -> row.endsWith("T3")), "Map uses registered tier");
        check(rows.stream().anyMatch(row -> row.endsWith(expected.getProperty("newearth.map.freezing"))), "Cold classification from game parameter");
        check(rows.stream().anyMatch(row -> row.endsWith(expected.getProperty("newearth.map.resources.mercuryep"))), "EP resource identity retained");
        check(!expected.getProperty("newearth.map.resources.mercury").equals(expected.getProperty("newearth.map.resources.mercuryep")), "GS and EP resources differ");
        body.setUnreachable();
        check(newearth.client.PlanetFacts.describe(body).size() == 2, "Display-only bodies do not claim a landable environment");
        check(newearth.client.PlanetFacts.thermalClass(0).equals("mild") && newearth.client.PlanetFacts.thermalClass(4).equals("scorching"), "Thermal classification boundaries");
    }

    private static void checkNames() throws Exception {
        for (String language : new String[] {"zh_cn", "en_us"}) {
            java.util.Properties names = new java.util.Properties();
            try (java.io.Reader reader = new java.io.InputStreamReader(SolarSystemProbe.class.getResourceAsStream(
                    "/assets/extraplanets/lang/" + language + ".lang"), java.nio.charset.StandardCharsets.UTF_8)) { names.load(reader); }
            check(names.stringPropertyNames().stream().filter(key -> key.startsWith("planet.") || key.startsWith("moon.")).count() == 21, "All EP compatibility celestial names supplied: " + language);
            check(names.getProperty("item.wafer.diamond_wafer.name") != null, "Repurposed wafer has a localized name: " + language);
            check(names.values().stream().noneMatch(value -> value.toString().contains("2.0")), "No 2.0 label remains: " + language);
            check(names.getProperty("planet.MercuryEP").contains("EP"), "Dual Mercury destinations remain distinguishable: " + language);
            check(names.stringPropertyNames().stream().filter(key -> key.startsWith("planet.") || key.startsWith("moon."))
                    .filter(key -> names.getProperty(key).contains("EP")).count() == 2,
                    "Only the two retained dual planets need source labels: " + language);
        }
    }

    private static void checkCatalogue() {
        CatalogueScroll scroll = new CatalogueScroll();
        scroll.contentHeight = 700; scroll.viewportHeight = 200;
        check(scroll.maximum() == 500, "Expanded catalogue overflow measured");
        scroll.offset = 500;
        check(!scroll.wheel(-120) && scroll.offset == 500, "Bottom boundary releases wheel input for map zoom");
        check(scroll.wheel(120) && scroll.offset == 472, "Reversing at bottom scrolls the catalogue");
        scroll.offset = 0;
        check(!scroll.wheel(120) && scroll.offset == 0, "Top boundary releases wheel input for map zoom");
        check(scroll.wheel(-120) && scroll.offset == 28, "Scrollable catalogue consumes wheel and moves two rows");
        check(scroll.rowY(78) == 50 && scroll.rowY(92) == 64, "Drawing and hit tests use the same row offset");
        scroll.drag(10000); check(scroll.offset == 500, "Dragging reaches last row");
        check(scroll.thumbTop() + scroll.thumbHeight() == 200, "Scrollbar reaches bottom of track");
        scroll.drag(-100); check(scroll.offset == 0, "Dragging above track clamps to start");
        scroll.contentHeight = 100; scroll.clamp();
        check(scroll.maximum() == 0 && scroll.thumbHeight() == 200, "Short catalogue needs no scrolling");
        for (int height : new int[] {120, 240, 480}) {
            scroll.viewportHeight = height; scroll.contentHeight = height + 140;
            scroll.drag(height); check(scroll.offset == 140, "Bottom reachable across GUI scales: " + height);
            scroll.drag(0); check(scroll.offset == 0, "Top reachable across GUI scales: " + height);
        }
    }

    private static void checkConfig() throws Exception {
        File root = new File(System.getProperty("newearth.configRoot"));
        net.minecraftforge.common.config.Configuration gs = config(new File(root, "GalaxySpace/dimensions.conf"));
        for (String name : new String[] {"enableJupiter", "enableSaturn", "enableUranus", "enableNeptune", "enablePluto", "enableTriton"})
            configFlag(gs, "general", name, false);
        for (String name : new String[] {"enableMercury", "enableCeres", "enableIo", "enableEnceladus", "enableMiranda",
                "enablePhobos", "enableEuropa", "enableGanymede", "enableCallisto", "enableTitan",
                "enableJupiterMoons", "enableSaturnMoons", "enableUranusMoons", "enableNeptuneMoons"})
            configFlag(gs, "general", name, true);
        net.minecraftforge.common.config.Configuration ep = config(new File(root, "ExtraPlanets.cfg"));
        for (String name : new String[] {"Mercury & Tier 4 Rocket", "Jupiter & Tier 5 Rocket", "Saturn & Tier 6 Rocket",
                "Uranus & Tier 7 Rocket", "Neptune & Tier 8 Rocket", "Pluto & Tier 9 Rocket", "Eris & Tier 10 Rocket",
                "Ceres", "Triton", "Enable Galaxy Space Compatibility"}) {
            String category = null;
            for (String candidate : ep.getCategoryNames()) if (ep.hasKey(candidate, name)) category = candidate;
            check(category != null, "EP fixed config key exists: " + name);
            configFlag(ep, category, name, true);
        }
        for (String name : new String[] {"Phobos", "IO", "Europa", "Ganymede", "Callisto", "Titan"}) {
            String category = null;
            for (String candidate : ep.getCategoryNames()) if (ep.hasKey(candidate, name)) category = candidate;
            check(category != null, "Excluded EP moon key exists: " + name);
            configFlag(ep, category, name, false);
        }
        int duplicateSurfaces = 0;
        String[][] pairs = {{"enableMercury", "Mercury & Tier 4 Rocket"}, {"enableCeres", "Ceres"},
                {"enablePhobos", "Phobos"}, {"enableIo", "IO"}, {"enableEuropa", "Europa"},
                {"enableGanymede", "Ganymede"}, {"enableCallisto", "Callisto"}, {"enableTitan", "Titan"}, {"enableTriton", "Triton"}};
        for (String[] pair : pairs) {
            boolean epEnabled = false;
            for (String category : ep.getCategoryNames()) if (ep.hasKey(category, pair[1])) epEnabled = ep.getCategory(category).get(pair[1]).getBoolean();
            if (gs.getCategory("general").get(pair[0]).getBoolean() && epEnabled) duplicateSurfaces++;
        }
        check(duplicateSurfaces == 2, "Only Mercury and Ceres retain two landable implementations");
    }

    private static net.minecraftforge.common.config.Configuration config(File file) {
        check(file.isFile(), "Fixed config exists: " + file);
        File input = new File("config", file.getName());
        try {
            input.getParentFile().mkdirs();
            java.nio.file.Files.copy(file.toPath(), input.toPath(), java.nio.file.StandardCopyOption.REPLACE_EXISTING);
        } catch (java.io.IOException e) { throw new IllegalStateException("Cannot prepare isolated config input", e); }
        net.minecraftforge.common.config.Configuration config = new net.minecraftforge.common.config.Configuration(input);
        config.load(); return config;
    }

    private static void configFlag(net.minecraftforge.common.config.Configuration config, String category, String key, boolean value) {
        check(config.hasKey(category, key) && config.getCategory(category).get(key).getBoolean() == value,
                "Fixed config " + key + "=" + value);
    }

    private static byte[] readEntry(JarFile jar, JarEntry entry) throws Exception {
        try (java.io.InputStream input = jar.getInputStream(entry)) {
            java.io.ByteArrayOutputStream output = new java.io.ByteArrayOutputStream();
            byte[] buffer = new byte[8192]; int count;
            while ((count = input.read(buffer)) >= 0) output.write(buffer, 0, count);
            return output.toByteArray();
        }
    }

    private static void executeGate(ClassNode original) throws Exception {
        ClassWriter writer = new ClassWriter(ClassWriter.COMPUTE_FRAMES | ClassWriter.COMPUTE_MAXS);
        String name = "newearth/probe/" + original.name.substring(original.name.lastIndexOf('/') + 1);
        writer.visit(Opcodes.V1_8, Opcodes.ACC_PUBLIC, name, null, "java/lang/Object", null);
        MethodVisitor init = writer.visitMethod(Opcodes.ACC_PUBLIC, "<init>", "()V", null, null);
        init.visitCode(); init.visitVarInsn(Opcodes.ALOAD, 0);
        init.visitMethodInsn(Opcodes.INVOKESPECIAL, "java/lang/Object", "<init>", "()V", false);
        init.visitInsn(Opcodes.RETURN); init.visitMaxs(1, 1); init.visitEnd();
        for (MethodNode method : original.methods) if (method.name.equals("canSpaceshipTierPass")) {
            method.localVariables = null;
            method.accept(writer.visitMethod(method.access, method.name, method.desc, null, null));
        }
        writer.visitEnd(); byte[] bytes = writer.toByteArray();
        Class<?> type = new ClassLoader(SolarSystemProbe.class.getClassLoader()) {
            Class<?> define() { return defineClass(null, bytes, 0, bytes.length); }
        }.define();
        Object instance = type.newInstance();
        for (int tier = 1; tier <= 10; tier++) check((boolean) type.getMethod("canSpaceshipTierPass", int.class).invoke(instance, tier) == (tier >= 6),
                "Actual EP provider gate tier " + tier + " in " + original.name);
    }
}
