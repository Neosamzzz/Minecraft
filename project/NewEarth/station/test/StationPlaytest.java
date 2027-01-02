package newearth.preview;

import java.lang.reflect.Method;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayDeque;
import java.util.Arrays;
import java.util.Deque;
import java.util.Locale;
import java.util.UUID;
import java.util.function.Consumer;
import micdoodle8.mods.galacticraft.api.galaxies.CelestialBody;
import micdoodle8.mods.galacticraft.core.client.gui.screen.GuiCelestialSelection;
import micdoodle8.mods.galacticraft.core.network.PacketSimple;
import newearth.EntityTier9Rocket;
import javax.imageio.ImageIO;
import micdoodle8.mods.galacticraft.api.GalacticraftRegistry;
import micdoodle8.mods.galacticraft.core.dimension.WorldProviderOverworldOrbit;
import micdoodle8.mods.galacticraft.core.entities.player.GCPlayerStatsClient;
import micdoodle8.mods.galacticraft.core.tile.TileEntityScreen;
import micdoodle8.mods.galacticraft.core.util.WorldUtil;
import micdoodle8.mods.galacticraft.planets.asteroids.tile.TileEntityShortRangeTelepad;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.tileentity.TileEntityRendererDispatcher;
import net.minecraft.client.renderer.tileentity.TileEntitySpecialRenderer;
import net.minecraft.client.settings.KeyBinding;
import net.minecraft.client.gui.GuiButton;
import net.minecraft.client.gui.GuiScreen;
import net.minecraft.client.gui.GuiScreenBook;
import net.minecraft.client.gui.inventory.GuiContainer;
import net.minecraft.entity.item.EntityArmorStand;
import net.minecraft.entity.player.EntityPlayerMP;
import net.minecraft.init.Blocks;
import net.minecraft.init.Items;
import net.minecraft.inventory.ClickType;
import net.minecraft.inventory.IInventory;
import net.minecraft.inventory.Slot;
import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;
import net.minecraft.nbt.NBTTagList;
import net.minecraft.server.integrated.IntegratedServer;
import net.minecraft.tileentity.TileEntity;
import net.minecraft.util.EnumFacing;
import net.minecraft.util.EnumHand;
import net.minecraft.util.ResourceLocation;
import net.minecraft.util.ScreenShotHelper;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Vec3d;
import net.minecraft.util.text.ITextComponent;
import net.minecraft.world.WorldServer;
import net.minecraftforge.client.event.RenderWorldLastEvent;
import net.minecraftforge.fml.client.registry.ClientRegistry;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.fml.common.eventhandler.EventPriority;
import net.minecraftforge.fml.common.eventhandler.SubscribeEvent;
import net.minecraftforge.fml.common.gameevent.TickEvent;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.lwjgl.opengl.GL15;

/** Only loaded in the disposable, offline station test profile. No desktop input or window capture. */
@Mod(modid = "stationtest", name = "NewEarth Station Playtest", version = "1.0",
        clientSideOnly = true, dependencies = "required-after:stationvisit")
@Mod.EventBusSubscriber(modid = "stationtest")
public final class StationPlaytest {
    private static final Logger LOG = LogManager.getLogger("stationtest");
    private static final Path PROFILE = new java.io.File(".").toPath().toAbsolutePath().normalize();
    private static final Path OUTPUT = PROFILE.resolve("../../../build/checks/newearth/station/playtest").normalize();
    private static final Deque<String> queue = new ArrayDeque<>();
    private static final double[] times = new double[12000];
    private static int wait, attempts, frames;
    private static long last;
    private static String bench;
    private static volatile String fault;
    private static volatile boolean groundReady;
    private static boolean initialized, entered;
    private static NBTTagList luggage;
    private static int boardingDim, crossed;
    private static volatile int surfaceDim;
    private static long departed;
    private static boolean ascending;
    private static double previousY;
    private static int platformTicks;
    private static PadProbe probe;

    private static boolean profile(Minecraft mc) {
        return Boolean.getBoolean("newearth.station.test")
                && mc.gameDir.toPath().toAbsolutePath().normalize().equals(PROFILE)
                && PROFILE.endsWith(StationPreview.SURVIVAL ? "station-survival-check" : "station-check") && Files.isRegularFile(PROFILE.resolve(".station-test"))
                && Files.isRegularFile(PROFILE.resolve(".isolated"));
    }

    private static String crossingScreen;
    private static GuiScreen simulatedScreen;

    // Exercise the normal client readiness check, including the missing-ack fallback.
    @SubscribeEvent(priority = net.minecraftforge.fml.common.eventhandler.EventPriority.HIGHEST)
    public static void crossing(TickEvent.ClientTickEvent event) {
        if (event.phase != TickEvent.Phase.END || crossingScreen == null) return;
        Minecraft mc = Minecraft.getMinecraft();
        LiftLink.State state = LiftLink.view;
        if (mc.player == null || mc.getConnection() == null || state == null
                || !new java.net.InetSocketAddress("127.0.0.1", 34726).equals(mc.getConnection().getNetworkManager().getRemoteAddress())) {
            crossingScreen = null;
            simulatedScreen = null;
            return;
        }
        if (state.aboard && state.here(mc.player.dimension)
                && state.step == (state.direction > 0 ? OrbitalLift.CROSS : OrbitalLift.CROSS - 1)) {
            if (simulatedScreen == null) {
                simulatedScreen = "loading".equals(crossingScreen)
                        ? new net.minecraft.client.gui.GuiDownloadTerrain() : new net.minecraft.client.gui.GuiChat();
                LOG.info("CREW crossing with {}", crossingScreen);
            }
            if (mc.currentScreen != simulatedScreen) mc.displayGuiScreen(simulatedScreen);
        } else if (simulatedScreen != null) {
            if (mc.currentScreen == simulatedScreen) mc.displayGuiScreen(null);
            crossingScreen = null;
            simulatedScreen = null;
        }
    }

    // Two isolated clients use the same controls as the integrated playtest.
    private static void crew(Minecraft mc) {
        wait = 5;
        Path job = PROFILE.resolve("crew.txt");
        if (!Files.isRegularFile(job)) return;
        try {
            String line = new String(Files.readAllBytes(job), java.nio.charset.StandardCharsets.UTF_8).trim();
            Files.delete(job);
            if ("quit".equals(line)) { mc.shutdown(); return; }
            if (mc.player == null || mc.getConnection() == null) return;
            java.net.SocketAddress remote = mc.getConnection().getNetworkManager().getRemoteAddress();
            if (!new java.net.InetSocketAddress("127.0.0.1", 34726).equals(remote)) return;
            String[] args = line.split(" ");
            net.minecraft.inventory.Container menu = mc.player.openContainer;
            switch (args[0]) {
                case "status": break;
                case "ship":
                    for (EntityTier9Rocket ship : mc.world.getEntitiesWithinAABB(EntityTier9Rocket.class,
                            mc.player.getEntityBoundingBox().grow(5))) {
                        mc.playerController.interactWithEntity(mc.player, ship, EnumHand.MAIN_HAND);
                        break;
                    }
                    break;
                case "ignite":
                    require(mc.player.getRidingEntity() instanceof EntityTier9Rocket, "Board first");
                    micdoodle8.mods.galacticraft.core.GalacticraftCore.packetPipeline.sendToServer(
                            new PacketSimple(PacketSimple.EnumSimplePacket.S_IGNITE_ROCKET, mc.player.dimension, new Object[0]));
                    break;
                case "route":
                    require(mc.currentScreen instanceof GuiCelestialSelection, "Open rocket chart first");
                    GuiCelestialSelection chart = (GuiCelestialSelection)mc.currentScreen;
                    CelestialBody choice = null;
                    for (CelestialBody body : chart.possibleBodies) {
                        LOG.info("CHOICE {} {}", body.getName(), body.getDimensionID());
                        if (args.length == 2 && body.getName().equalsIgnoreCase(args[1])) choice = body;
                    }
                    if (args.length == 2) {
                        require(choice != null && choice.getReachable(), "Destination unavailable");
                        java.lang.reflect.Field field = GuiCelestialSelection.class.getDeclaredField("selectedBody");
                        field.setAccessible(true);
                        field.set(chart, choice);
                        Method launch = GuiCelestialSelection.class.getDeclaredMethod("teleportToSelectedBody");
                        launch.setAccessible(true);
                        launch.invoke(chart);
                    }
                    break;
                case "vessel":
                    net.minecraft.entity.Entity mount = mc.player.getRidingEntity();
                    java.lang.reflect.Field jump = newearth.client.WarpTravel.class.getDeclaredField("jump");
                    jump.setAccessible(true);
                    LOG.info("VESSEL screen={} warp={} mount={} phase={} crew={}",
                            mc.currentScreen == null ? "-" : mc.currentScreen.getClass().getName(), jump.get(null) != null,
                            mount == null ? "-" : mount.getClass().getSimpleName(),
                            mount instanceof EntityTier9Rocket ? ((EntityTier9Rocket)mount).launchPhase : -1,
                            mount == null ? 0 : mount.getPassengers().size());
                    break;
                case "skippoem":
                    require(mc.currentScreen instanceof net.minecraft.client.gui.GuiWinGame
                            && newearth.dimension.EndDimension.isDestination(mc.world), "Wait for arrival text");
                    Method escape;
                    try {
                        escape = GuiScreen.class.getDeclaredMethod("func_73869_a", char.class, int.class);
                    } catch (NoSuchMethodException dev) {
                        escape = GuiScreen.class.getDeclaredMethod("keyTyped", char.class, int.class);
                    }
                    escape.setAccessible(true);
                    escape.invoke(mc.currentScreen, (char)0, org.lwjgl.input.Keyboard.KEY_ESCAPE);
                    break;
                case "respawn":
                    if (mc.player.getHealth() <= 0) mc.player.respawnPlayer();
                    break;
                case "board":
                    for (newearth.scout.Rover car : mc.world.getEntitiesWithinAABB(newearth.scout.Rover.class,
                            mc.player.getEntityBoundingBox().grow(5))) {
                        mc.player.inventory.currentItem = 0;
                        mc.playerController.interactWithEntity(mc.player, car, EnumHand.MAIN_HAND);
                        break;
                    }
                    break;
                case "climb": case "descend": case "hover":
                    KeyBinding.setKeyBindState(mc.gameSettings.keyBindJump.getKeyCode(), "climb".equals(line));
                    KeyBinding.setKeyBindState(mc.gameSettings.keyBindSneak.getKeyCode(), "descend".equals(line));
                    break;
                case "flight":
                    net.minecraft.entity.Entity vehicle = mc.player.getRidingEntity();
                    LOG.info("FLIGHT {} dim={} seat={} id={} pos={} traffic={}", line, mc.player.dimension,
                            vehicle instanceof newearth.scout.Rover ? ((newearth.scout.Rover)vehicle).seat(mc.player) : -1,
                            vehicle == null ? "-" : vehicle.getUniqueID(), mc.player.getPositionVector(),
                            LiftLink.snapshot == null ? "-" : java.util.Arrays.toString(LiftLink.snapshot.flights));
                    break;
                case "pickup":
                    require(menu instanceof FreightMenu, "Open freight first");
                    mc.playerController.windowClick(menu.windowId, Integer.parseInt(args[1]), 0, ClickType.PICKUP, mc.player);
                    break;
                case "tanks":
                    require(menu instanceof FreightMenu, "Open freight first");
                    LOG.info("TANKS {} cursor={}", ((FreightMenu)menu).fluids.save(), mc.player.inventory.getItemStack());
                    break;
                case "freight":
                    require(mc.currentScreen instanceof FreightScreen, "Open freight first");
                    ((FreightScreen)mc.currentScreen).select(Integer.parseInt(args[1]));
                    break;
                case "loading": case "chat":
                    crossingScreen = args[0];
                    break;
                case "aim": case "depart": case "open": case "close":
                    mc.player.inventory.currentItem = 8;
                    require(step(mc, args), "Control unavailable");
                    break;
                case "dispatch":
                    require(menu instanceof BuildMenu, "Open the terminal first");
                    mc.playerController.sendEnchantPacket(menu.windowId, 10);
                    break;
                case "shift":
                    require(menu != mc.player.inventoryContainer, "Open storage first");
                    mc.playerController.windowClick(menu.windowId, Integer.parseInt(args[1]), 0, ClickType.QUICK_MOVE, mc.player);
                    break;
                default: throw new IllegalArgumentException(line);
            }
            LOG.info("CREW {} dim={} pos={} hp={} menu={} step={} target={} inv={}", line,
                    mc.player.dimension, mc.player.getPositionVector(), mc.player.getHealth(),
                    menu.getClass().getSimpleName(), LiftLink.view == null ? "-" : LiftLink.view.step,
                    LiftLink.snapshot == null ? "-" : LiftLink.snapshot.target,
                    mc.player.inventory.mainInventory.stream().filter(s -> !s.isEmpty()).toArray());
        } catch (Exception e) {
            LOG.error("CREW control failed", e);
        }
    }

    @SubscribeEvent public static void tick(TickEvent.ClientTickEvent event) {
        if (event.phase != TickEvent.Phase.END || wait-- > 0) return;
        Minecraft mc = Minecraft.getMinecraft();
        if (PROFILE.getParent() != null && PROFILE.getParent().endsWith("station-multiplayer")
                && (PROFILE.endsWith("one") || PROFILE.endsWith("two"))
                && Boolean.getBoolean("newearth.station.test") && mc.gameDir.toPath().toAbsolutePath().normalize().equals(PROFILE)
                && Files.isRegularFile(PROFILE.resolve(".isolated")) && Files.isRegularFile(PROFILE.resolve(".station-test"))) {
            crew(mc);
            return;
        }
        if (!initialized) {
            if (!profile(mc)) return;
            // Before the integrated server starts. Waiting for a station packet here
            // can deadlock the hidden game on the pause menu before assembly.
            mc.gameSettings.pauseOnLostFocus = false;
            if (StationPreview.SURVIVAL && !(mc.currentScreen instanceof net.minecraft.client.gui.GuiMainMenu)) return;
            initialized = true;
            if (StationPreview.SURVIVAL) {
                net.minecraft.world.WorldSettings settings = new net.minecraft.world.WorldSettings(
                        719940303L, net.minecraft.world.GameType.SURVIVAL, true, false, net.minecraft.world.WorldType.DEFAULT);
                mc.launchIntegratedServer(StationPreview.SAVE, "NewEarth Survival Check", settings);
                return;
            }
        }
        if (!StationPreview.running() || mc.world == null || mc.player == null
                || !(mc.world.provider instanceof WorldProviderOverworldOrbit
                     || StationPreview.constructing() || mc.player.dimension == 0 && LiftLink.view != null
                     || surfaceDim != 0 && mc.player.dimension == surfaceDim)
                || !mc.isIntegratedServerRunning() || mc.getIntegratedServer() == null
                || !StationPreview.SAVE.equals(mc.getIntegratedServer().getFolderName())) return;
        try {
            if (!entered) {
                entered = true;
                mc.gameSettings.hideGUI = true;
                wait = 210;
                return;
            }
            if (fault != null) throw new IllegalStateException(fault);
            if (bench != null) {
                Arrays.sort(times, 0, frames);
                double ms = Arrays.stream(times, 0, frames).sum();
                require(frames > 0, "No frames for " + bench);
                LOG.info(String.format(Locale.ROOT, "BENCH %s frames=%d fps=%.1f p95=%.1fms",
                        bench, frames, frames * 1000 / ms, times[frames * 95 / 100]));
                bench = null;
            }
            if (queue.isEmpty()) {
                Path jobs = PROFILE.resolve("steps.txt");
                if (!Files.isRegularFile(jobs)) {
                    wait = 8;
                    return;
                }
                queue.addAll(Files.readAllLines(jobs, StandardCharsets.UTF_8));
                Files.delete(jobs);
                Files.deleteIfExists(PROFILE.resolve("ready"));
                mc.player.inventory.currentItem = 8;
                mc.gameSettings.hideGUI = true;
            }
            String line = queue.getFirst();
            wait = 5;
            if (attempts == 0) LOG.info("STEP {}", line);
            if (step(mc, line.split(" "))) {
                attempts = 0;
                queue.removeFirst();
            } else if (++attempts > (line.startsWith("walk") || line.startsWith("ride ") ? 420 : 140)) {
                throw new IllegalStateException("Timeout at " + line + ", screen=" + mc.currentScreen
                        + ", dim=" + mc.player.dimension + ", pos=" + mc.player.getPositionVector()
                        + ", lift=" + (LiftLink.view == null ? "-" : LiftLink.view.step));
            }
        } catch (Exception | LinkageError e) {
            LOG.error("STATION FAIL at " + queue.peekFirst(), e);
            queue.clear();
            fault = null;
            mc.shutdown();
        }
    }

    @SubscribeEvent public static void frame(TickEvent.RenderTickEvent event) {
        if (probe != null && event.phase == TickEvent.Phase.START) {
            probe.endOfWorld = false;
            probe.skipped = false;
            probe.submitted = false;
        }
        if (bench == null || event.phase != TickEvent.Phase.END) return;
        long now = System.nanoTime();
        if (last != 0 && frames < times.length) times[frames++] = (now - last) / 1e6;
        last = now;
    }

    private static void require(boolean ok, String what) {
        if (!ok) throw new IllegalStateException(what);
    }

    private static void server(Minecraft mc, Consumer<EntityPlayerMP> test) {
        IntegratedServer server = mc.getIntegratedServer();
        UUID id = mc.player.getUniqueID();
        server.addScheduledTask(() -> {
            try {
                EntityPlayerMP player = server.getPlayerList().getPlayerByUUID(id);
                require(StationPreview.running() && server.isSinglePlayer() && player != null
                        && (player.world.provider instanceof WorldProviderOverworldOrbit || player.dimension == 0
                            || StationPreview.constructing() || player.dimension == surfaceDim)
                        && StationPreview.SAVE.equals(server.getFolderName()), "Left isolated station");
                test.accept(player);
            } catch (RuntimeException | LinkageError e) {
                LOG.error("Server step failed", e);
                fault = e.toString();
            }
        });
        wait = 20;
    }

    private static BlockPos pos(String[] args) {
        return new BlockPos(Integer.parseInt(args[1]), Integer.parseInt(args[2]), Integer.parseInt(args[3]));
    }

    // The actual passenger occupies the center exit. Fill the adjacent spaces
    // one at a time within one server tick, without touching any saved blocks.
    private static void exits(EntityPlayerMP player, BlockPos pad) {
        WorldServer world = player.getServerWorld();
        BlockPos first = StationServices.landing(world, player, pad);
        require(first != null && player.getDistanceSq(first) < 1.1, "Missed the main exit at " + pad);
        EntityArmorStand[] occupied = new EntityArmorStand[2];
        try {
            for (int i = 0; i < occupied.length; i++) {
                BlockPos next = StationServices.landing(world, null, pad);
                require(next != null && next.distanceSq(first) == 1 && next.distanceSq(pad) == 5,
                        "No adjacent exit for passenger " + (i + 2) + " at " + pad);
                occupied[i] = new EntityArmorStand(world, next.getX() + .5, next.getY(), next.getZ() + .5);
                require(world.spawnEntity(occupied[i]), "Could not occupy " + next);
            }
            BlockPos alternate = StationServices.landing(world, null, pad);
            require(alternate != null && alternate.distanceSq(first) > 1, "No alternative side at " + pad);
            LOG.info("EXITS {} first={} adjacent=2 alternate={}", pad, first, alternate);
        } finally {
            for (EntityArmorStand stand : occupied) if (stand != null) world.removeEntity(stand);
        }
    }

    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public static void afterGeometry(RenderWorldLastEvent event) {
        if (probe != null) probe.endOfWorld = true;
    }

    // A working GC pad can still show only particles. In the disposable
    // client, check the actual model draw in a fixed, unobstructed view.
    private static final class PadProbe extends TileEntitySpecialRenderer<TileEntityShortRangeTelepad> {
        final TileEntitySpecialRenderer<TileEntityShortRangeTelepad> delegate =
                TileEntityRendererDispatcher.instance.getRenderer(TileEntityShortRangeTelepad.class);
        final BlockPos target;
        final boolean omit;
        int samples = -1, omitted, recovered, duplicates, late;
        boolean endOfWorld, submitted, skipped;

        PadProbe(BlockPos target, boolean omit) {
            this.target = target;
            this.omit = omit;
        }

        @Override public void render(TileEntityShortRangeTelepad tile, double x, double y, double z,
                                     float t, int damage, float alpha) {
            if (!target.equals(tile.getPos()) || damage >= 0 || StationSky.shadowPass()) {
                delegate.render(tile, x, y, z, t, damage, alpha);
                return;
            }
            if (omit && !skipped) {
                skipped = true;
                ++omitted;
                return;
            }
            if (endOfWorld) ++late;
            if (skipped) ++recovered;
            if (submitted) ++duplicates;
            submitted = true;
            if (samples >= 0 || GL15.glGetQueryi(GL15.GL_SAMPLES_PASSED, GL15.GL_CURRENT_QUERY) != 0) {
                delegate.render(tile, x, y, z, t, damage, alpha);
                return;
            }
            int query = GL15.glGenQueries();
            try {
                GL15.glBeginQuery(GL15.GL_SAMPLES_PASSED, query);
                try {
                    delegate.render(tile, x, y, z, t, damage, alpha);
                } finally {
                    GL15.glEndQuery(GL15.GL_SAMPLES_PASSED);
                }
                samples = GL15.glGetQueryObjecti(query, GL15.GL_QUERY_RESULT);
            } finally {
                GL15.glDeleteQueries(query);
            }
        }
    }

    private static boolean step(Minecraft mc, String[] a) throws Exception {
        switch (a[0]) {
            case "materials":
                ConstructionCheck.materials();
                break;
            case "frame":
                server(mc, p -> ConstructionCheck.frame(p, a[1]));
                wait = 90;
                break;
            case "blocked":
                server(mc, ConstructionCheck::blocked);
                break;
            case "formed":
                if (LiftLink.snapshot == null || LiftLink.snapshot.sites.isEmpty()) return false;
                require(LiftLink.view == null && !LiftLink.snapshot.installed, "Unlocked before construction");
                wait = 33;
                break;
            case "focus":
                server(mc, ConstructionCheck::focus);
                wait = 45;
                break;
            case "manifest":
                return mc.currentScreen instanceof BuildScreen;
            case "pay":
                if (!(mc.currentScreen instanceof BuildScreen)) return false;
                payment(mc, (BuildScreen)mc.currentScreen, a);
                wait = 9;
                break;
            case "hopper":
                server(mc, p -> ConstructionCheck.hopper(p, a[1].equals("check")));
                wait = 38;
                break;
            case "returned":
                server(mc, p -> {
                    int bread = 0, diamonds = 0;
                    for (ItemStack stack : p.inventory.mainInventory) {
                        if (stack.getItem() == Items.BREAD) bread += stack.getCount();
                        if (stack.getItem() == Items.DIAMOND) diamonds += stack.getCount();
                    }
                    require(bread == 16 && diamonds == 16 && p.inventory.getItemStack().isEmpty(),
                            "Closing terminal did not restore cursor items");
                    LOG.info("RETURNED {} bread, {} diamonds, cursor clear", bread, diamonds);
                });
                break;
            case "count":
                return LiftLink.snapshot.bill.delivered(-1) == Integer.parseInt(a[1]);
            case "feed":
                server(mc, ConstructionCheck::feed);
                break;
            case "framefill":
                server(mc, p -> ConstructionCheck.fill(p, false));
                break;
            case "sample":
                int[] ledger = LiftLink.snapshot.bill.amounts.clone();
                server(mc, p -> ConstructionCheck.sample(p, ledger));
                break;
            case "partial":
                if (LiftLink.snapshot == null || !LiftLink.snapshot.bill.trusses()) return false;
                ConstructionCheck.restore(LiftLink.snapshot.sites.get(0).centre);
                require(!LiftLink.snapshot.bill.complete() && LiftLink.view == null, "Expected partial build");
                LOG.info("PARTIAL {}/{} delivered", LiftLink.snapshot.bill.delivered(-1), StationBill.TOTAL[8]);
                wait = 31;
                break;
            case "finishbill":
                server(mc, p -> ConstructionCheck.fill(p, true));
                wait = 65;
                break;
            case "switch":
            case "switched":
                if (LiftLink.snapshot == null || LiftLink.snapshot.sites.size() != 2 || LiftLink.view == null)
                    return false;
                boolean switched = "switched".equals(a[0]);
                if (switched && (LiftLink.snapshot.target > 0 || LiftLink.view.site.planet != OrbitSurface.MOON)) {
                    wait = 10;
                    return false;
                }
                int stationDim = LiftLink.view.orbit;
                if (switched) require(LiftLink.snapshot.reserve == 2, "Expected one propulsion charge");
                server(mc, p -> ConstructionCheck.route(p, switched, stationDim));
                break;
            case "ready":
                if (LiftLink.snapshot == null) return false;
                require(!LiftLink.snapshot.paused, "Construction suspended");
                if (!LiftLink.snapshot.installed || LiftLink.view == null) return false;
                ConstructionCheck.restore(LiftLink.view.site.centre);
                require(LiftLink.snapshot.bill.complete() && LiftLink.snapshot.sites.size() == 1, "Incomplete build");
                LOG.info("BUILT {} at {} -> orbit {}", LiftLink.view.site.planet,
                        LiftLink.view.site.centre, LiftLink.view.orbit);
                break;
            case "remodel":
                boolean dock = mc.world.provider instanceof WorldProviderOverworldOrbit;
                BlockPos call = LiftSite.call(dock ? LiftSite.DOCK : LiftLink.snapshot.sites.get(0).centre);
                if (!OrbitalLift.callScreen(mc.world, call)) return false;
                server(mc, p -> ConstructionCheck.remodel(p, dock));
                wait = 12;
                break;
            case "transitfloor":
                server(mc, p -> ConstructionCheck.transitFloor(p, a[1].equals("restore")));
                break;
            case "board":
                server(mc, ConstructionCheck::board);
                wait = 40;
                break;
            case "freight":
                server(mc, p -> ConstructionCheck.freight(p, a[1]));
                break;
            case "checkhold":
                if (!(mc.currentScreen instanceof FreightScreen)) return false;
                require(mc.player.openContainer.inventorySlots.size() == StationProject.CAPACITY + 36, "Expected one cargo hold");
                ItemStack cargo = mc.player.openContainer.getSlot(0).getStack();
                require(cargo.getCount() == 16 && "地面样本".equals(cargo.getDisplayName()), "Missing freight in UI");
                break;
            case "surface": {
                OrbitSurface body = OrbitSurface.parse(a[1]);
                CelestialBody target = StationOrbit.body(body);
                require(target != null && target.getReachable(), "No surface for " + body);
                int dim = target.getDimensionID();
                if (attempts == 0) {
                    server(mc, player -> {
                        WorldServer world = player.getServer().getWorld(dim);
                        world.getChunk(2, 2);
                        int y = Math.min(240, world.getHeight(32, 32) + 8);
                        surfaceDim = dim;
                        if (player.dimension != dim) player.changeDimension(dim,
                                (w, e, yaw) -> e.setPositionAndRotation(32.5, y, 32.5, 180, 5));
                        player.capabilities.isFlying = true;
                        player.sendPlayerAbilities();
                        player.connection.setPlayerLocation(32.5, y, 32.5, 180, 5);
                    });
                    wait = 90;
                    return false;
                }
                if (mc.player.dimension != dim || mc.world.provider.getDimension() != dim) return false;
                require(LiftSite.surface(dim) == body, "Wrong test surface " + dim);
                require(mc.world.isAirBlock(mc.player.getPosition().up()), "Camera obstructed on " + body);
                LOG.info("SURFACE {} {} at {} sky={}", body, dim, mc.player.getPosition(), mc.world.provider.getSkyRenderer());
                wait = 50;
                break;
            }
            case "station":
                if (mc.world.provider instanceof WorldProviderOverworldOrbit) return true;
                if (attempts == 0) {
                    int dim = LiftLink.view.orbit;
                    server(mc, player -> {
                        WorldUtil.transferEntityToDimension(player, dim, player.getServerWorld(), false, null);
                        player.capabilities.isFlying = true;
                        player.sendPlayerAbilities();
                        player.connection.setPlayerLocation(.5, 145.05, 9.5, 180, -4);
                    });
                    wait = 100;
                }
                return false;
            case "ground":
                require(mc.player.dimension == 0 && LiftLink.view.step == 0, "Start with car on Earth");
                if (attempts == 0) {
                    // A cold first save can still be writing station chunks after
                    // the client receives the lift packet. Wait for a server tick.
                    groundReady = false;
                    server(mc, player -> groundReady = true);
                    return false;
                }
                if (!groundReady || mc.currentScreen != null
                        || !OrbitalLift.button(mc.world, new BlockPos(-2, OrbitalLift.G + 1, 6))) return false;
                wait = 80;
                break;
            case "recovered":
                require(mc.player.dimension == 0 && !mc.player.hasNoGravity()
                        && mc.player.getDistanceSq(.5, OrbitalLift.G, 8.5) < 1
                        && mc.player.inventory.mainInventory.stream().anyMatch(StationGuide::held)
                        && !LiftLink.view.aboard && LiftLink.view.direction == 0 && LiftLink.view.step == 0,
                        "Did not restore a grounded passenger after shutdown at " + mc.player.getPositionVector());
                LOG.info("RECOVERED passenger in lobby with guide");
                break;
            case "aim":
                Vec3d eye = mc.player.getPositionEyes(1);
                BlockPos origin = OrbitalLift.anchor(mc.world);
                double targetX = origin.getX() + .5 + LiftPanel.X * LiftPanel.R - eye.x;
                double targetZ = origin.getZ() + .5 - .5 * LiftPanel.R - eye.z;
                double targetY = origin.getY() + LiftPanel.Y - eye.y;
                mc.player.rotationYaw = (float) -Math.toDegrees(Math.atan2(targetX, targetZ));
                mc.player.rotationPitch = (float) -Math.toDegrees(Math.atan2(targetY, Math.hypot(targetX, targetZ)));
                LOG.info("AIM at {}, panel range={}", mc.player.getPositionVector(), LiftPanel.ray(mc.player));
                wait = 12;
                break;
            case "look":
                mc.player.rotationYaw = Float.parseFloat(a[1]);
                mc.player.rotationPitch = Float.parseFloat(a[2]);
                wait = 12;
                break;
            case "walk":
            case "walkx":
                boolean across = a[0].equals("walkx");
                double remaining = Double.parseDouble(a[1]) - (across ? mc.player.posX : mc.player.posZ);
                if (attempts == 0) {
                    mc.player.rotationYaw = across ? (remaining > 0 ? -90 : 90) : (remaining > 0 ? 0 : 180);
                    mc.player.rotationPitch = 0;
                }
                double yaw = Math.toRadians(mc.player.rotationYaw);
                boolean stop = Math.abs(remaining) < .25 || remaining * (across ? -Math.sin(yaw) : Math.cos(yaw)) < 0;
                // GC reads movement keys directly in zero gravity, bypassing Forge's InputUpdateEvent.
                KeyBinding.setKeyBindState(mc.gameSettings.keyBindForward.getKeyCode(), !stop);
                if (stop) LOG.info("WALK {} at {}", a[1], mc.player.getPositionVector());
                wait = stop ? 14 : 0;
                return stop;
            case "depart":
                require(Math.abs(mc.player.posZ - OrbitalLift.anchor(mc.world).getZ() - .8) < .65, "Slid away from panel stop at " + mc.player.getPositionVector());
                require(OrbitalLift.inside(mc.player) && LiftPanel.focused(), "Panel out of reach at "
                        + mc.player.getPositionVector() + ", aim=" + LiftPanel.ray(mc.player));
                luggage = mc.player.inventory.writeToNBT(new NBTTagList());
                boardingDim = mc.player.dimension;
                departed = System.nanoTime();
                crossed = 0;
                if (a.length > 1) {
                    mc.player.inventory.currentItem = 0;
                    require(StationGuide.held(mc.player.getHeldItemMainhand()), "Expected a guide in the first slot");
                }
                KeyBinding.onTick(mc.gameSettings.keyBindUseItem.getKeyCode());
                wait = 35;
                break;
            case "ride":
                LiftLink.State trip = LiftLink.view;
                require(!(mc.currentScreen instanceof GuiScreenBook), "Guide opened over flight controls");
                require(trip.aboard && trip.direction != 0, "Cabin did not move, step=" + trip.step);
                // Vanilla can replace the client world a tick before the lift's snapshot.
                // Do not inspect the temporary respawn coordinates as a completed crossing.
                if (!trip.here(mc.player.dimension) || mc.world.provider.getDimension() != mc.player.dimension)
                    return false;
                if (mc.player.dimension != boardingDim && crossed == 0) {
                    BlockPos arrival = OrbitalLift.anchor(mc.world);
                    require(Math.hypot(mc.player.posX - arrival.getX() - .5, mc.player.posZ - arrival.getZ() - .5) < 4.6
                            && mc.player.posY > 30 && Math.abs(mc.player.posY
                                - OrbitalLift.height(trip.step, OrbitalLift.anchor(mc.world))) < 1.2,
                            "Arrived outside the cabin at " + mc.player.getPositionVector());
                    crossed = 1;
                    LOG.info("CROSS dim={} at {} tick={}", mc.player.dimension, mc.player.getPositionVector(), trip.step);
                }
                int progress = boardingDim == trip.site.dimension ? trip.step : OrbitalLift.TRIP - trip.step;
                if (progress < Integer.parseInt(a[1])) {
                    wait = 3;
                    return false;
                }
                require(trip.here(mc.player.dimension) && mc.player.posY > 30
                        && Math.abs(mc.player.posY - OrbitalLift.height(trip.step, OrbitalLift.anchor(mc.world))) < 1.2,
                        "Lost moving deck at " + mc.player.getPositionVector());
                break;
            case "land":
                if (LiftLink.view.direction != 0) return false;
                boolean above = a[1].equals("orbit");
                require(crossed == 1 && above == (mc.world.provider instanceof WorldProviderOverworldOrbit)
                        && OrbitalLift.inside(mc.player) && !LiftLink.view.aboard,
                        "Bad landing at " + mc.player.getPositionVector() + " in " + mc.player.dimension);
                require(!mc.player.hasNoGravity() && !LiftLink.view.noGravity, "Gravity not restored on arrival");
                require(luggage.equals(mc.player.inventory.writeToNBT(new NBTTagList())), "Inventory changed en route");
                LOG.info("LAND {} {} seconds at {}, inventory intact", a[1],
                        (System.nanoTime() - departed) / 1.0e9, mc.player.getPositionVector());
                wait = 30;
                break;
            case "docked":
                require(mc.player.dimension == LiftLink.view.orbit && LiftLink.view.direction == 0
                        && LiftLink.view.here(mc.player.dimension) && OrbitalLift.inside(mc.player),
                        "Expected a saved passenger in the orbit cabin");
                break;
            case "luggage":
                luggage = mc.player.inventory.writeToNBT(new NBTTagList());
                break;
            case "exits":
                server(mc, player -> exits(player, pos(a)));
                break;
            case "padview":
                if (probe == null) {
                    probe = new PadProbe(pos(a), a.length == 5);
                    require(probe.delegate != null, "No GC pad renderer");
                    ClientRegistry.bindTileEntitySpecialRenderer(TileEntityShortRangeTelepad.class, probe);
                    wait = 10;
                    return false;
                }
                ClientRegistry.bindTileEntitySpecialRenderer(TileEntityShortRangeTelepad.class, probe.delegate);
                LOG.info("MODEL {} samples={} omitted={} recovered={} duplicates={} late={}",
                        probe.target, probe.samples, probe.omitted, probe.recovered, probe.duplicates, probe.late);
                if (probe.omit) {
                    require(a[4].matches("[a-z0-9_-]+"), "Unsafe screenshot name");
                    ImageIO.write(ScreenShotHelper.createScreenshot(mc.displayWidth, mc.displayHeight, mc.getFramebuffer()),
                            "png", OUTPUT.resolve(a[4] + ".png").toFile());
                    require(probe.omitted > 0 && probe.recovered == probe.omitted,
                            "Not every omitted pad draw was recovered");
                    require(probe.late == 0, "Pad drawn after the shader pass");
                }
                require(probe.duplicates == 0, "Pad submitted twice in one frame");
                require(probe.samples > 64, "No visible GC pad at " + probe.target + ": " + probe.samples);
                probe = null;
                break;
            case "pad":
                if (mc.player.getDistanceSq(Double.parseDouble(a[2]), Double.parseDouble(a[3]),
                        Double.parseDouble(a[4])) > .25) return false;
                require(mc.world.provider instanceof WorldProviderOverworldOrbit
                        && luggage.equals(mc.player.inventory.writeToNBT(new NBTTagList())),
                        "Lost orbit or inventory during transfer to " + a[1]);
                require(Math.abs(Math.IEEEremainder(mc.player.rotationYaw - Double.parseDouble(a[5]), 360)) < 1,
                        "Unexpected exit heading " + mc.player.rotationYaw);
                LOG.info("PAD {} arrived {} yaw={} inventory intact", a[1], mc.player.getPositionVector(), mc.player.rotationYaw);
                wait = 35;
                break;
            case "go":
                mc.player.sendChatMessage("/tp @s " + String.join(" ", Arrays.copyOfRange(a, 2, 7)));
                wait = Integer.parseInt(a[1]);
                break;
            case "sky":
                mc.player.sendChatMessage("/neorbit " + a[1]);
                wait = 30;
                break;
            case "arrived":
                return !StationSky.travelling() && StationOrbit.view == OrbitSurface.parse(a[1]);
            case "shift":
                return StationSky.voyage.shift();
            case "stage":
                return StationSky.voyage.stage == Voyage.Stage.valueOf(a[1])
                        && StationSky.voyage.part >= Double.parseDouble(a[2]);
            case "hologram":
                return RouteProjection.preview(mc.player);
            case "chart":
                return ChartProjection.preview();
            case "charted":
                return ChartProjection.state().equals(a[1]);
            case "projected":
                if (!RouteProjection.state().equals(a[1])) return false;
                wait = 25;
                break;
            case "cruising":
                return StationSky.cruising();
            case "jump":
                if (!newearth.client.WarpTravel.preview(Integer.parseInt(a[1]))) return false;
                wait = 90;
                break;
            case "bench":
                bench = a[1];
                frames = 0;
                last = 0;
                wait = 110;
                break;
            case "shot":
                require(a[1].matches("[a-z0-9_-]+"), "Unsafe screenshot name");
                ImageIO.write(ScreenShotHelper.createScreenshot(mc.displayWidth, mc.displayHeight, mc.getFramebuffer()),
                        "png", OUTPUT.resolve(a[1] + ".png").toFile());
                break;
            case "openbuild":
            case "open":
                boolean engineering = a[0].equals("openbuild");
                BlockPos p = engineering ? LiftLink.snapshot.sites.get(0).terminal() : pos(a);
                if (!mc.world.isBlockLoaded(p) || mc.world.getTileEntity(p) == null) return false;
                EnumFacing face = engineering ? EnumFacing.SOUTH : EnumFacing.valueOf(a[4]);
                mc.playerController.processRightClickBlock(mc.player, mc.world, p, face,
                        new Vec3d(p).add(.5, .5, .5).add(new Vec3d(face.getDirectionVec()).scale(.5)), EnumHand.MAIN_HAND);
                wait = 25;
                break;
            case "close":
                mc.player.closeScreen();
                break;
            case "page":
                if (!(mc.currentScreen instanceof StationDisplays.Pages)) return false;
                GuiScreen menu = mc.currentScreen;
                int n = Integer.parseInt(a[1]);
                click(menu, (menu.width - StationDisplays.Pages.WIDTH) / 2 + StationDisplays.Pages.left(n) + 5,
                        (menu.height - StationDisplays.Pages.HEIGHT) / 2 + StationDisplays.Pages.top(n) + 5);
                wait = 15;
                break;
            case "wall":
                return wall(mc, StationDisplays.valueOf(a[1]));
            case "area":
                BlockPos marker = pos(a);
                TileEntity plate = mc.world.getTileEntity(marker);
                if (mc.world.provider instanceof WorldProviderOverworldOrbit && StationPlan.Directory.moved.containsKey(marker)) {
                    BlockPos facePos = StationPlan.Directory.moved.get(marker);
                    if (plate == null) plate = mc.world.getTileEntity(facePos);
                    if (plate != null) require(StationDisplays.panelSurface(plate).equals(facePos),
                            "Pad sign still behind particles at " + marker);
                }
                if (plate == null) return false;
                String title = String.join(" ", Arrays.copyOfRange(a, 4, a.length));
                require(StationDisplays.nameOf(plate).equals(title), "Unexpected name at " + plate.getPos());
                if (plate instanceof TileEntityScreen)
                    require(GalacticraftRegistry.getGameScreen(((TileEntityScreen)plate).imageType) == StationDisplays.AREA,
                            "Area channel missing at " + plate.getPos());
                require(mc.currentScreen == null, "Right click unexpectedly opened " + mc.currentScreen);
                LOG.info("AREA {} at {} via {}", title, plate.getPos(), plate.getClass().getSimpleName());
                break;
            case "stand":
                mc.player.capabilities.isFlying = false;
                mc.player.sendPlayerAbilities();
                wait = 35;
                break;
            case "platform":
                return platform(mc, Integer.parseInt(a[1]));
            case "book":
                mc.player.inventory.currentItem = 0;
                require(StationGuide.held(mc.player.getHeldItemMainhand()), "No station guide");
                KeyBinding.onTick(mc.gameSettings.keyBindUseItem.getKeyCode());
                wait = 12;
                break;
            case "directory":
                require(mc.currentScreen instanceof GuiScreenBook, "Guide failed to open");
                break;
            case "link":
                GuiScreenBook book = (GuiScreenBook) mc.currentScreen;
                for (int yy = 20; yy < 165; yy += 2) {
                    ITextComponent line = book.getClickedComponentAt(mc.currentScreen.width / 2 - 40, yy);
                    if (line == null || !line.getUnformattedText().contains("电梯接驳廊")) continue;
                    click(book, mc.currentScreen.width / 2 - 40, yy);
                    wait = 30;
                    return true;
                }
                throw new IllegalStateException("Guide link not found");
            case "landing":
                require(mc.currentScreen == null && mc.player.getDistanceSq(.5, 44, 11.5) < .25,
                        "Guide link did not reach the landing");
                LOG.info("GUIDE boarding link reached {}", mc.player.getPositionVector());
                mc.player.inventory.currentItem = 8;
                break;
            case "input":
                server(mc, player -> {
                    require(Math.abs(player.posY - 126) < .25, "Lift did not stop at Y126");
                    WorldServer world = player.getServerWorld();
                    BlockPos input = new BlockPos(0, 127, -8);
                    require(world.isBlockLoaded(input), "Freight intake unavailable");
                    IInventory inv = (IInventory) world.getTileEntity(input);
                    require(inv != null && inv.getStackInSlot(1).isEmpty(), "Intake occupied");
                    inv.setInventorySlotContents(1, new ItemStack(Items.IRON_INGOT, 18));
                    inv.markDirty();
                });
                break;
            case "delivered":
                server(mc, player -> {
                    WorldServer w = player.getServerWorld();
                    BlockPos input = new BlockPos(0, 127, -8);
                    require(w.isBlockLoaded(input) && ((IInventory) w.getTileEntity(input)).getStackInSlot(1).isEmpty(),
                            "Line did not drain");
                });
                break;
            case "bars":
                return bars(mc, a[1]);
            case "button":
                if (mc.currentScreen == null || !mc.currentScreen.getClass().getSimpleName().equals(a[1])) return false;
                GuiButton b = (GuiButton) field(mc.currentScreen, a[2]);
                if (!b.enabled || !b.visible) return false;
                click(mc.currentScreen, b.x + 4, b.y + 4);
                wait = 24;
                break;
            case "inventory":
                server(mc, player -> {
                    int total = player.inventory.mainInventory.stream().filter(StationPlaytest::isRailing)
                            .mapToInt(ItemStack::getCount).sum();
                    require(total == 16 && player.inventory.getItemStack().isEmpty(), "Expected 16 bars in inventory, got " + total);
                    LOG.info("FREIGHT 16 iron bars in player inventory, cursor empty");
                });
                break;
            case "rocket":
                server(mc, StationPlaytest::rocket);
                wait = 55;
                break;
            case "done":
                require(queue.size() == 1, "Unexpected commands after done");
                if (mc.currentScreen != null) mc.player.closeScreen();
                LOG.info("STATION PASS");
                if (a.length == 1) {
                    mc.gameSettings.hideGUI = false;
                    mc.shutdown();
                } else Files.createFile(PROFILE.resolve("ready"));
                break;
            default: throw new IllegalArgumentException(a[0]);
        }
        return true;
    }

    // UEL's search, ordering and GUI height may change. Resolve real slots and named
    // buttons after the monitor has synced, instead of replaying desktop coordinates.
    private static boolean platform(Minecraft mc, int destination) {
        double y = mc.player.posY;
        boolean controlled = GCPlayerStatsClient.get(mc.player).getPlatformControlled();
        if (attempts == 0) {
            ascending = destination > y;
            previousY = y;
            platformTicks = 0;
        }
        require(mc.currentScreen == null && Math.abs(y - previousY) < 1.25,
                "Non-continuous lift at " + y + " from " + previousY + " screen " + mc.currentScreen);
        if (controlled && Math.abs(y - previousY) > .01) ++platformTicks;
        previousY = y;
        boolean arrived = !controlled && Math.abs(y - destination) < .25;
        KeyBinding key = ascending ? mc.gameSettings.keyBindJump : mc.gameSettings.keyBindSneak;
        KeyBinding.setKeyBindState(key.getKeyCode(), !controlled && !arrived);
        wait = arrived ? 12 : 0;
        if (arrived) {
            require(platformTicks > 3, "GC platform motion missing");
            LOG.info("GC PLATFORM y={} moving={} ticks", y, platformTicks);
        }
        return arrived;
    }

    private static boolean isRailing(ItemStack stack) {
        return !stack.isEmpty() && stack.getItem() == Item.getItemFromBlock(Blocks.IRON_BARS);
    }

    private static boolean wall(Minecraft mc, StationDisplays page) {
        Object driver = null;
        for (int x = -4; x <= 4; ++x) for (int y = 179; y <= 183; ++y) {
            BlockPos p = new BlockPos(x, y, -11);
            if (!mc.world.isBlockLoaded(p)) return false;
            TileEntity cell = mc.world.getTileEntity(p);
            if (!(cell instanceof TileEntityScreen)) return false;
            TileEntityScreen screen = (TileEntityScreen) cell;
            if (driver == null) driver = screen.screen;
            if (driver == null || driver != screen.screen || !screen.isMultiscreen
                    || screen.screenOffsetx != 4 - x || screen.screenOffsetz != 183 - y
                    || GalacticraftRegistry.getGameScreen(screen.imageType) != page) return false;
        }
        TileEntity side = mc.world.getTileEntity(new BlockPos(-8, 180, -11));
        return side instanceof TileEntityScreen &&
                GalacticraftRegistry.getGameScreen(((TileEntityScreen) side).imageType) == StationDisplays.LIFT;
    }

    private static boolean bars(Minecraft mc, String mode) throws Exception {
        if (!(mc.currentScreen instanceof GuiContainer)) return false;
        GuiContainer gui = (GuiContainer) mc.currentScreen;
        ItemStack carried = mc.player.inventory.getItemStack();
        if (mode.equals("store")) {
            if (!isRailing(carried)) return false;
            require(carried.getCount() == 16, "Only " + carried.getCount() + " bars were extractable");
            for (Slot slot : gui.inventorySlots.inventorySlots) {
                if (slot.getClass().getSimpleName().equals("SlotPlayerInv") && !slot.getHasStack()) {
                    mc.playerController.windowClick(gui.inventorySlots.windowId, slot.slotNumber, 0, ClickType.PICKUP, mc.player);
                    wait = 16;
                    return true;
                }
            }
            throw new IllegalStateException("Player inventory full");
        }
        require(carried.isEmpty(), "Cursor occupied");
        for (Slot slot : gui.inventorySlots.inventorySlots) {
            if (!slot.getClass().getName().equals("appeng.client.me.SlotME") || !isRailing(slot.getStack())) continue;
            Object ae = slot.getClass().getMethod("getAEStack").invoke(slot);
            long count = (Long) ae.getClass().getMethod("getStackSize").invoke(ae);
            if (mode.equals("take") && count < 16) return false;
            if (mode.equals("order")) require(count == 0, "Use a fresh station for the freight case");
            click(gui, gui.getGuiLeft() + slot.xPos + 7, gui.getGuiTop() + slot.yPos + 7);
            wait = 22;
            return true;
        }
        return false;
    }

    private static Object field(Object target, String name) throws ReflectiveOperationException {
        java.lang.reflect.Field f = target.getClass().getDeclaredField(name);
        f.setAccessible(true);
        return f.get(target);
    }

    private static void click(GuiScreen menu, int x, int y) throws ReflectiveOperationException {
        Method click = GuiScreen.class.getDeclaredMethod("func_73864_a", int.class, int.class, int.class);
        click.setAccessible(true);
        click.invoke(menu, x, y, 0);
    }

    private static void payment(Minecraft mc, BuildScreen screen, String[] args) throws Exception {
        int id = Integer.parseInt(args[2]);
        int cursor = Integer.parseInt(args[3]);
        if (args[1].equals("shift")) {
            mc.playerController.windowClick(mc.player.openContainer.windowId, id, 0, ClickType.QUICK_MOVE, mc.player);
        } else {
            Slot slot = mc.player.openContainer.getSlot(id), input = mc.player.openContainer.getSlot(0);
            int x = screen.getGuiLeft() + slot.xPos + 8, y = screen.getGuiTop() + slot.yPos + 8;
            if (args[1].equals("zone")) {
                x = screen.getGuiLeft() + 23;
                y = screen.getGuiTop() + 40 + id * ((screen.getYSize() - 43) / 9);
            }
            int button = args[1].equals("one") ? 1 : 0;
            Method press = GuiScreen.class.getDeclaredMethod("func_73864_a", int.class, int.class, int.class);
            Method release = GuiScreen.class.getDeclaredMethod("func_146286_b", int.class, int.class, int.class);
            press.setAccessible(true);
            release.setAccessible(true);
            press.invoke(screen, x, y, button);
            if (args[1].equals("drag")) {
                x = screen.getGuiLeft() + input.xPos + 8;
                y = screen.getGuiTop() + input.yPos + 8;
            }
            release.invoke(screen, x, y, button);
        }
        require(mc.player.inventory.getItemStack().getCount() == cursor,
                "Wrong carried stack after " + args[1] + " " + id + ": " + mc.player.inventory.getItemStack());
    }

    private static void rocket(EntityPlayerMP player) {
        WorldServer world = player.getServerWorld();
        BlockPos pad = new BlockPos(38, 145, 319);
        require(world.isBlockLoaded(pad), "East pad unavailable");
        ItemStack old = player.getHeldItemMainhand();
        try {
            ItemStack rocket = new ItemStack(Item.REGISTRY.getObject(new ResourceLocation("newearth:tier10_rocket")));
            player.setHeldItem(EnumHand.MAIN_HAND, rocket);
            require(rocket.getItem().onItemUse(player, world, pad, EnumHand.MAIN_HAND, EnumFacing.UP, .5F, 1, .5F)
                    == net.minecraft.util.EnumActionResult.SUCCESS, "Could not place T10");
        } finally {
            player.setHeldItem(EnumHand.MAIN_HAND, old);
        }
    }
}
