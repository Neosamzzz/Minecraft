package newearth.preview;

import java.io.File;
import java.io.IOException;
import java.lang.reflect.Field;
import java.util.ArrayDeque;
import micdoodle8.mods.galacticraft.core.dimension.SpaceStationWorldData;
import micdoodle8.mods.galacticraft.core.dimension.WorldProviderOverworldOrbit;
import micdoodle8.mods.galacticraft.core.entities.player.GCPlayerStats;
import micdoodle8.mods.galacticraft.core.util.ConfigManagerCore;
import micdoodle8.mods.galacticraft.core.util.WorldUtil;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiMainMenu;
import net.minecraft.client.renderer.GlStateManager;
import net.minecraft.client.renderer.tileentity.TileEntityRendererDispatcher;
import net.minecraft.entity.Entity;
import net.minecraft.entity.player.EntityPlayerMP;
import net.minecraft.server.MinecraftServer;
import net.minecraft.tileentity.TileEntity;
import net.minecraft.util.EnumFacing;
import net.minecraft.util.EnumActionResult;
import net.minecraft.util.EnumHand;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.ChunkPos;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.world.GameType;
import net.minecraft.world.WorldServer;
import net.minecraft.world.WorldSettings;
import net.minecraft.world.WorldType;
import net.minecraft.world.chunk.Chunk;
import net.minecraft.world.chunk.storage.AnvilChunkLoader;
import net.minecraft.world.chunk.storage.ExtendedBlockStorage;
import net.minecraft.world.gen.ChunkProviderServer;
import net.minecraftforge.client.event.EntityViewRenderEvent;
import net.minecraftforge.client.event.RenderWorldLastEvent;
import net.minecraftforge.common.DimensionManager;
import net.minecraftforge.fml.common.Loader;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.fml.common.event.FMLPostInitializationEvent;
import net.minecraftforge.fml.common.event.FMLServerAboutToStartEvent;
import net.minecraftforge.fml.common.event.FMLServerStartingEvent;
import net.minecraftforge.fml.common.event.FMLServerStoppedEvent;
import net.minecraftforge.fml.common.event.FMLServerStoppingEvent;
import net.minecraftforge.event.entity.player.PlayerInteractEvent;
import net.minecraftforge.event.world.ChunkEvent;
import net.minecraftforge.event.world.WorldEvent;
import net.minecraftforge.fml.common.eventhandler.EventPriority;
import net.minecraftforge.fml.common.eventhandler.SubscribeEvent;
import net.minecraftforge.fml.common.gameevent.TickEvent;
import net.minecraftforge.fml.relauncher.ReflectionHelper;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

/** Shared lifecycle. Only the isolated add-on may create or auto-open a demo save. */
@Mod(modid = StationPreview.ID, name = "NewEarth Orbital Station", version = "1.0",
        dependencies = "required-after:newearth")
@Mod.EventBusSubscriber(modid = StationPreview.ID)
public final class StationPreview {
    public static final String ID = "stationvisit";
    @Mod.Instance(ID) public static StationPreview instance;
    static final boolean SURVIVAL = StationLampPlugin.SURVIVAL;
    private static final boolean TOUR = !SURVIVAL && Boolean.getBoolean("newearth.station")
            && net.minecraftforge.fml.common.FMLCommonHandler.instance().getSide().isClient()
            && isolated();
    @net.minecraftforge.fml.relauncher.SideOnly(net.minecraftforge.fml.relauncher.Side.CLIENT)
    private static boolean isolated() {
        return new File(Minecraft.getMinecraft().gameDir, ".isolated").isFile();
    }
    static final boolean CONSTRUCTION = SURVIVAL || TOUR && Boolean.getBoolean("newearth.station.construction");
    static final boolean SAMPLE = CONSTRUCTION && Boolean.getBoolean("newearth.station.sample");
    static final String SAVE = !CONSTRUCTION ? "NE_DoubleRing" : SAMPLE ? "NE_ConstructionSample" : "NE_Construction";
    private static final Logger LOG = LogManager.getLogger(ID);
    private static boolean launched;
    private static volatile boolean active, create;
    private static int menuTicks, playerTicks;
    private static boolean previousCreation;
    private static final ArrayDeque<Chunk> incoming = new ArrayDeque<>();
    private static final int LIGHT_SCAN_END = 16 * 16 * 16;
    private static Field lightCursor;
    private static boolean vanillaLighting;

    static boolean running() { return active || SURVIVAL && LiftLink.snapshot != null; }
    static boolean constructing() { return running() && CONSTRUCTION; }

    private static float frameTime;
    private static boolean checkedPads;

    @net.minecraftforge.fml.relauncher.SideOnly(net.minecraftforge.fml.relauncher.Side.CLIENT)
    @SubscribeEvent
    public static void screens(TickEvent.RenderTickEvent e) {
        if (e.phase == TickEvent.Phase.START) {
            checkedPads = false;
            frameTime = e.renderTickTime;
            StationDisplays.beginFrame();
            StationStrips.beginFrame();
        }
    }

    @net.minecraftforge.fml.relauncher.SideOnly(net.minecraftforge.fml.relauncher.Side.CLIENT)
    public static void finishPads(int pass) {
        if (!running() || checkedPads || pass != 0) return;
        Minecraft mc = Minecraft.getMinecraft();
        if (mc.world == null || TileEntityRendererDispatcher.instance.world != mc.world
                || !(mc.world.provider instanceof WorldProviderOverworldOrbit) || StationSky.shadowPass()) return;
        checkedPads = true;
        StationStrips.missingPads(mc.world, frameTime, TileEntityRendererDispatcher.staticPlayerX,
                TileEntityRendererDispatcher.staticPlayerY, TileEntityRendererDispatcher.staticPlayerZ);
    }

    @Mod.EventHandler
    public void screenPages(FMLPostInitializationEvent event) {
        if (SURVIVAL || TOUR) {
            StationDisplays.register();
            LiftLink.install();
            TelemetryLink.install();
            if (event.getSide().isClient()) TelemetryKey.register();
            if (TOUR) net.minecraftforge.client.ClientCommandHandler.instance.registerCommand(new StationOrbit.Jump());
            if (CONSTRUCTION)
                net.minecraftforge.fml.common.network.NetworkRegistry.INSTANCE.registerGuiHandler(this, new BuildMenu.Handler());
        }
    }

    @net.minecraftforge.fml.relauncher.SideOnly(net.minecraftforge.fml.relauncher.Side.CLIENT)
    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public static void client(TickEvent.ClientTickEvent e) {
        if (!SURVIVAL && !TOUR) return;
        Minecraft mc = Minecraft.getMinecraft();
        if (e.phase == TickEvent.Phase.START) {
            if (mc.world != null && StationAir.station(mc.world))
                StationDisplays.beforeRefresh(mc.world);
            if (!incoming.isEmpty()) prepareChunks(mc);
            return;
        }
        if (TOUR && !launched && mc.currentScreen instanceof GuiMainMenu && ++menuTicks == 10) {
            launched = true;
            // Even with the JVM flag enabled, only a dedicated preview profile may create a world.
            if (!new File(mc.gameDir, ".isolated").isFile()) {
                LOG.warn("Ignored preview flag outside the isolated profile");
                return;
            }
            File save = new File(mc.gameDir, "saves/" + SAVE);
            if (SAMPLE && !save.exists()) {
                LOG.warn("No staged sample in this profile. Leaving the survival world untouched.");
                return;
            }
            create = !save.exists() && !CONSTRUCTION;
            if (save.exists() && !new File(save, "level.dat").isFile()) {
                LOG.warn("Existing preview directory is not an intact save; leaving it untouched");
                return;
            }
            WorldSettings settings = new WorldSettings(719940303L,
                    CONSTRUCTION ? GameType.SURVIVAL : GameType.CREATIVE, CONSTRUCTION, false, WorldType.DEFAULT);
            if (!CONSTRUCTION) settings.enableCommands();
            mc.launchIntegratedServer(SAVE, !CONSTRUCTION ? "NewEarth · 双环空间站"
                    : SAMPLE ? "NewEarth · 首梯试乘" : "NewEarth · 轨道工程", settings);
        }
        if (running() && mc.world != null && mc.player != null) {
            StationSky.install(mc);
            boolean orbit = StationAir.station(mc.world);
            StationStrips.install(orbit);
            StationDisplays.install(orbit);
            if (orbit) StationDisplays.settle(mc.world);
            StationMaterials.install(orbit);
            VoyageRenderer.sound(mc, orbit ? StationSky.voyage : null);
            StationServices.clientLights.drain(mc.world);
            StationServices.maintainClimate(mc.world);
        } else {
            StationMaterials.install(false);
            StationStrips.install(false);
            StationDisplays.install(false);
            StationServices.clientLights.clear();
        }
    }

    // On the client Forge fires ChunkEvent.Load before the packet has populated
    // the sections. Consume it on the next client tick, before GC ticks its lamps.
    @net.minecraftforge.fml.relauncher.SideOnly(net.minecraftforge.fml.relauncher.Side.CLIENT)
    private static void prepareChunks(Minecraft mc) {
        if (!running() || mc.world == null || !StationAir.station(mc.world)) {
            incoming.clear();
            return;
        }
        while (!incoming.isEmpty()) {
            Chunk chunk = incoming.removeFirst();
            if (chunk.getWorld() != mc.world || !chunk.isLightPopulated()
                    || mc.world.getChunkProvider().getLoadedChunk(chunk.x, chunk.z) != chunk) continue;
            for (TileEntity tile : chunk.getTileEntityMap().values()) {
                StationDisplays.arrived(tile);
            }
            StationServices.heat(chunk, false);
            if (vanillaLighting) continue;
            // The integrated server supplies the complete light arrays. Skip
            // only the duplicate 16^3 scan for this initial full packet.
            // Edits, lamp rotations and later light notifications still run.
            try {
                if (lightCursor == null)
                    lightCursor = ReflectionHelper.findField(Chunk.class, "queuedLightChecks", "field_76649_t");
                if (lightCursor.getInt(chunk) != 0) continue;
                lightCursor.setInt(chunk, LIGHT_SCAN_END);
            } catch (ReflectiveOperationException | RuntimeException error) {
                vanillaLighting = true;
                LOG.warn("Keeping standard lighting checks for this preview", error);
                continue;
            }
            reserveLampLight(chunk);
        }
    }

    // When GC spreads light into an absent section, Chunk.setLightFor rebuilds
    // the whole skylight map. Reserve empty sections only around nearby occupied
    // ones. Match the sky light an absent section would return, column by column.
    private static void reserveLampLight(Chunk chunk) {
        int occupied = 0;
        for (int x = chunk.x - 1; x <= chunk.x + 1; ++x) {
            for (int z = chunk.z - 1; z <= chunk.z + 1; ++z) {
                Chunk other = chunk.getWorld().getChunkProvider().getLoadedChunk(x, z);
                if (other == null) continue;
                ExtendedBlockStorage[] column = other.getBlockStorageArray();
                for (int h = 0; h < column.length; ++h)
                    if (column[h] != null && !column[h].isEmpty()) occupied |= 1 << h;
            }
        }
        int reach = occupied | (occupied << 1) | (occupied >>> 1);
        ExtendedBlockStorage[] column = chunk.getBlockStorageArray();
        boolean sky = chunk.getWorld().provider.hasSkyLight();
        for (int h = 0; h < column.length; ++h) {
            if (column[h] != null || (reach & (1 << h)) == 0) continue;
            ExtendedBlockStorage section = new ExtendedBlockStorage(h << 4, sky);
            if (sky) {
                for (int x = 0; x < 16; ++x) for (int z = 0; z < 16; ++z) {
                    int floor = Math.max(0, chunk.getHeightValue(x, z) - (h << 4));
                    for (int y = floor; y < 16; ++y) section.setSkyLight(x, y, z, 15);
                }
            }
            column[h] = section;
        }
    }

    // A single GC orbit hosts the template even for moons without their own satellite type.
    // The elevator's actual surface endpoint and the sky are stored separately.
    static String installOrbit(StationPlan plan, WorldServer world) throws java.io.IOException {
        StationAir.assembling(world.provider.getDimension());
        try {
            return plan.install(world);
        } finally {
            StationAir.assembling(0);
        }
    }

    static WorldServer newOrbit(WorldServer surface, EntityPlayerMP player) {
        SpaceStationWorldData data = WorldUtil.bindSpaceStationToNewDimension(surface, player, 0);
        data.setAllowedAll(true);
        data.setSpaceStationName("NewEarth · 双环空间站");
        data.markDirty();
        int dim = GCPlayerStats.get(player).getSpaceStationDimensionData().get(0);
        DimensionManager.initDimension(dim);
        return surface.getMinecraftServer().getWorld(dim);
    }

    @SubscribeEvent
    public static void assemble(TickEvent.PlayerTickEvent e) {
        if (!active || !create || e.phase != TickEvent.Phase.END || !(e.player instanceof EntityPlayerMP)) return;
        EntityPlayerMP player = (EntityPlayerMP) e.player;
        MinecraftServer server = player.getServer();
        if (server == null || !server.isSinglePlayer() || !SAVE.equals(server.getFolderName())
                || player.dimension != 0 || ++playerTicks < 20) return;
        create = false;
        if (!GCPlayerStats.get(player).getSpaceStationDimensionData().isEmpty()) {
            LOG.warn("Refusing to change an existing orbit");
            return;
        }
        try {
            StationPlan plan = new StationPlan(StationPreview.class.getResourceAsStream("/station.orb"));
            WorldServer surface = server.getWorld(0);
            WorldServer orbit = newOrbit(surface, player);
            int dim = orbit.provider.getDimension();
            LOG.info("Assembled orbit {}: {}", dim, installOrbit(plan, orbit));
            OrbitalLift.install(surface, dim, player);
            player.inventory.addItemStackToInventory(StationGuide.book());
            server.getPlayerList().saveAllPlayerData();
            server.saveAllWorlds(true);
        } catch (IOException failure) {
            throw new IllegalStateException("Could not assemble the isolated orbital preview", failure);
        }
    }

    /** Already built stations retain their panel lights. Draw the new black
     * name card on those marked faces, without changing their blocks or NBT. */
    @net.minecraftforge.fml.relauncher.SideOnly(net.minecraftforge.fml.relauncher.Side.CLIENT)
    @SubscribeEvent
    public static void labels(RenderWorldLastEvent e) {
        Minecraft mc = Minecraft.getMinecraft();
        if (!running() || mc.world == null) return;
        if (StationAir.station(mc.world)) StationSky.behindStation(mc, e.getPartialTicks());
        else if (LiftLink.view == null || mc.world.provider.getDimension() != LiftLink.view.site.dimension) return;
        Entity camera = mc.getRenderViewEntity();
        if (camera == null) return;
        float t = e.getPartialTicks();
        double x = camera.lastTickPosX + (camera.posX - camera.lastTickPosX) * t;
        double y = camera.lastTickPosY + (camera.posY - camera.lastTickPosY) * t;
        double z = camera.lastTickPosZ + (camera.posZ - camera.lastTickPosZ) * t;
        if (!checkedPads && mc.world.provider instanceof WorldProviderOverworldOrbit)
            StationStrips.missingPads(mc.world, t, x, y, z);
        // Legacy overlays can only occur at original sign locations. Avoid
        // traversing every loaded machine and lamp on every rendered frame.
        int dimension = mc.world.provider.getDimension();
        for (BlockPos pos : StationDisplays.routes(dimension).keySet()) {
            if (pos.distanceSqToCenter(x, y, z) > 24 * 24 || !mc.world.isBlockLoaded(pos)) continue;
            TileEntity te = mc.world.getTileEntity(pos);
            EnumFacing face = StationDisplays.overlay(te, dimension);
            if (face == null) continue;
            String route = StationDisplays.nameOf(te);
            if (route.isEmpty()) continue;
            BlockPos surface = StationDisplays.panelSurface(te);
            double dx = surface.getX() + .5 - x, dz = surface.getZ() + .5 - z;
            if (dx * face.getXOffset() + dz * face.getZOffset() > -.5) continue;
            GlStateManager.pushMatrix();
            GlStateManager.translate(dx, surface.getY() + .5 - y, dz);
            GlStateManager.rotate(-face.getHorizontalAngle(), 0, 1, 0);
            GlStateManager.translate(0, 0, .504);
            GlStateManager.translate(-.5, .5, 0);
            GlStateManager.scale(1, -1, 1);
            GlStateManager.disableCull();
            DisplayArt.bindName(route);
            StationDisplays.draw(1, 1, .05F);
            GlStateManager.enableCull();
            GlStateManager.popMatrix();
        }
    }

    // The guide's 900-block overhead view must fit below the normal fog cutoff.
    // Widen the lens only above the entire station, leaving the FOV setting unchanged.
    @net.minecraftforge.fml.relauncher.SideOnly(net.minecraftforge.fml.relauncher.Side.CLIENT)
    @SubscribeEvent
    public static void overview(EntityViewRenderEvent.FOVModifier e) {
        if (TOUR && active && e.getEntity() != null && e.getEntity().posY > 500
                && e.getEntity().world.provider instanceof WorldProviderOverworldOrbit) {
            e.setFOV(Math.max(e.getFOV(), 102.0F));
        }
    }

    @SubscribeEvent
    public static void power(TickEvent.WorldTickEvent e) {
        if (active && e.world instanceof WorldServer)
            StationServices.tick((WorldServer) e.world, e.phase == TickEvent.Phase.START);
    }

    @Mod.EventHandler
    public void opening(FMLServerAboutToStartEvent event) {
        // This also runs on a manual re-entry after returning to the title screen.
        // Only the initial auto-launch can set create. Reopening never reapplies the template.
        MinecraftServer server = event.getServer();
        if (!SURVIVAL && (!TOUR || !server.isSinglePlayer() || !SAVE.equals(server.getFolderName()))) return;
        previousCreation = ConfigManagerCore.disableSpaceStationCreation;
        if (CONSTRUCTION) ConfigManagerCore.disableSpaceStationCreation = true;
        active = true;
    }

    @Mod.EventHandler
    public void register(FMLServerStartingEvent event) {
        if (!active) return;
        if (!CONSTRUCTION) event.registerServerCommand(new StationOrbit.Select());
        else StationProject.load(event.getServer().getWorld(0));
        OrbitalLift.load(event.getServer().getWorld(0));
        Telemetry.load(event.getServer().getWorld(0));
        // GC checks this directory even before it can generate an overworld map.
        File root = DimensionManager.getCurrentSaveRootDirectory();
        if (root != null) {
            File maps = new File(root, "galacticraft/overworldMap");
            if (!maps.isDirectory() && !maps.mkdirs()) LOG.warn("Cannot prepare GC map directory {}", maps);
        }
    }

    // Xaero reads the single-player map from disk. Its server-side flush and File IO Thread
    // both drain Anvil's queue. In 1.12 they can select the same last key and kill the IO
    // worker, leaving shutdown waiting forever. Serialize one entry at a time, including
    // a pending update to the chunk being written. Preserve vanilla NBT, paths and flushing.
    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public static void worldLoad(WorldEvent.Load event) {
        if (!TOUR || !active || !(event.getWorld() instanceof WorldServer) || !Loader.isModLoaded("xaeroworldmap")) return;
        WorldServer world = (WorldServer) event.getWorld();
        if (world.provider.getDimension() != 0 && !(world.provider instanceof WorldProviderOverworldOrbit)) return;
        ChunkProviderServer provider = world.getChunkProvider();
        if (provider.chunkLoader.getClass() != AnvilChunkLoader.class || provider.getLoadedChunkCount() != 0) return;
        AnvilChunkLoader old = (AnvilChunkLoader) provider.chunkLoader;
        if (old.getPendingSaveCount() != 0) return;
        try {
            Field field = ReflectionHelper.findField(ChunkProviderServer.class, "chunkLoader", "field_73247_e");
            field.set(provider, new AnvilChunkLoader(old.chunkSaveLocation, world.getMinecraftServer().getDataFixer()) {
                @Override public synchronized boolean writeNextIO() { return super.writeNextIO(); }
                @Override protected synchronized void addChunkToPending(ChunkPos pos, NBTTagCompound data) {
                    super.addChunkToPending(pos, data);
                }
            });
            LOG.info("Serializing map and background chunk writes in dimension {}", world.provider.getDimension());
        } catch (ReflectiveOperationException | RuntimeException error) {
            LOG.warn("Keeping the installed chunk loader for this preview", error);
        }
    }

    // Last, so that anything protecting the block has had its say.
    @SubscribeEvent(priority = EventPriority.LOWEST)
    public static void pages(PlayerInteractEvent.RightClickBlock e) {
        if (SURVIVAL || TOUR) StationDisplays.skip(e);
    }

    @SubscribeEvent
    public static void destinations(PlayerInteractEvent.RightClickBlock e) {
        if (!running() || e.getHand() != EnumHand.MAIN_HAND) return;
        TileEntity tile = e.getWorld().getTileEntity(e.getPos());
        boolean control = (e.getItemStack().isEmpty() || StationGuide.held(e.getItemStack()))
                && !e.getEntityPlayer().isSneaking();
        if (StationDisplays.named(tile)) {
            // The GC area channel is a nameplate, never a floor selector.
            e.setCancellationResult(EnumActionResult.SUCCESS);
            e.setCanceled(true);
            if (control && e.getWorld().isRemote && StationOrbit.panel(tile)
                    && (!CONSTRUCTION || StationOrbit.PANEL.equals(e.getPos()) && StationAir.station(e.getWorld())))
                openOrbitScreen();
            return;
        }
        if (control && StationAir.station(e.getWorld()))
            StationDisplays.open(e, tile);
    }

    @net.minecraftforge.fml.relauncher.SideOnly(net.minecraftforge.fml.relauncher.Side.CLIENT)
    private static void openOrbitScreen() {
        Minecraft.getMinecraft().displayGuiScreen(new OrbitScreen());
    }

    // Unloaded lamp blocks may also change air in neighbouring chunks. Restore
    // before a player enters a loaded chunk, even if it last saved mid-sweep.
    @SubscribeEvent
    public static void climate(ChunkEvent e) {
        if (!running() || !(e instanceof ChunkEvent.Load || e instanceof ChunkEvent.Unload)
                || !StationAir.station(e.getWorld())) return;
        if (e.getWorld().isRemote) {
            Chunk chunk = e.getChunk();
            if (e instanceof ChunkEvent.Load && Math.abs(chunk.x) <= 29 && Math.abs(chunk.z) <= 29)
                incoming.addLast(chunk);
        } else if (e.getWorld().getMinecraftServer() != null) {
            StationServices.heat(e.getChunk(), true);
        }
    }

    @Mod.EventHandler
    public void closing(FMLServerStoppingEvent event) {
        if (!active) return;
        for (WorldServer world : DimensionManager.getWorlds()) {
            if (!StationAir.station(world)) continue;
            for (Chunk chunk : world.getChunkProvider().getLoadedChunks())
                StationServices.heat(chunk, true);
        }
    }

    @Mod.EventHandler
    public void stopped(FMLServerStoppedEvent event) {
        if (active) {
            ConfigManagerCore.disableSpaceStationCreation = previousCreation;
        }
        StationAir.assembling(0);
        StationProject.reset();
        Telemetry.reset();
        TelemetryLink.stopped();
        OrbitalLift.reset();
        StationServices.stop();
        StationOrbit.view = OrbitSurface.EARTH;
        StationOrbit.chartReplaced = false;
        if (net.minecraftforge.fml.common.FMLCommonHandler.instance().getSide().isClient()) DisplayArt.reset();
        active = false;
        create = false;
    }
}
