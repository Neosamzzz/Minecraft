package newearth.preview;

import java.io.File;
import java.io.IOException;
import java.lang.reflect.Field;
import java.util.ArrayDeque;
import java.util.BitSet;
import micdoodle8.mods.galacticraft.core.dimension.SpaceStationWorldData;
import micdoodle8.mods.galacticraft.core.dimension.WorldProviderOverworldOrbit;
import micdoodle8.mods.galacticraft.core.entities.player.GCPlayerStats;
import micdoodle8.mods.galacticraft.core.tile.TileEntityPanelLight;
import micdoodle8.mods.galacticraft.core.util.ConfigManagerCore;
import micdoodle8.mods.galacticraft.core.util.WorldUtil;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Gui;
import net.minecraft.client.gui.GuiMainMenu;
import net.minecraft.client.renderer.GlStateManager;
import net.minecraft.entity.Entity;
import net.minecraft.entity.player.EntityPlayerMP;
import net.minecraft.server.MinecraftServer;
import net.minecraft.tileentity.TileEntity;
import net.minecraft.util.EnumFacing;
import net.minecraft.util.EnumActionResult;
import net.minecraft.util.EnumHand;
import net.minecraft.util.ResourceLocation;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.ChunkPos;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.util.text.TextFormatting;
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
import org.lwjgl.opengl.GL11;

/** Optional local design world. Neither this class nor the template goes in the survival jar. */
@Mod(modid = StationPreview.ID, name = "NewEarth Orbital Preview", version = "1.0",
        clientSideOnly = true, dependencies = "required-after:newearth")
@Mod.EventBusSubscriber(modid = StationPreview.ID)
public final class StationPreview {
    public static final String ID = "stationvisit";
    static final String SAVE = "NE_DoubleRing";
    private static final Logger LOG = LogManager.getLogger(ID);
    private static boolean launched;
    private static volatile boolean active, create;
    private static int menuTicks, playerTicks;
    private static boolean previousEdgeChecks;
    private static final ArrayDeque<Chunk> incoming = new ArrayDeque<>();
    private static final BitSet signPages = new BitSet(256);
    private static final ArrayDeque<ResourceLocation> pendingPages = new ArrayDeque<>();
    private static final int LIGHT_SCAN_END = 16 * 16 * 16;
    private static Field lightCursor;
    private static boolean vanillaLighting;

    static boolean running() { return active; }

    @SubscribeEvent
    public static void screens(TickEvent.RenderTickEvent e) {
        if (e.phase == TickEvent.Phase.START) StationDisplays.beginFrame();
    }

    @Mod.EventHandler
    public void screenPages(FMLPostInitializationEvent event) {
        if (Boolean.getBoolean("newearth.station") && new File(Minecraft.getMinecraft().gameDir, ".isolated").isFile()) {
            StationDisplays.register();
            LiftLink.install();
        }
    }

    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public static void client(TickEvent.ClientTickEvent e) {
        if (!Boolean.getBoolean("newearth.station")) return;
        Minecraft mc = Minecraft.getMinecraft();
        if (e.phase == TickEvent.Phase.START) {
            if (active && mc.world != null && mc.world.provider instanceof WorldProviderOverworldOrbit)
                StationDisplays.beforeRefresh(mc.world);
            if (!incoming.isEmpty()) prepareChunks(mc);
            return;
        }
        if (!launched && mc.currentScreen instanceof GuiMainMenu && ++menuTicks == 10) {
            launched = true;
            // Even with the JVM flag enabled, only a dedicated preview profile may create a world.
            if (!new File(mc.gameDir, ".isolated").isFile()) {
                LOG.warn("Ignored preview flag outside the isolated profile");
                return;
            }
            File save = new File(mc.gameDir, "saves/" + SAVE);
            create = !save.exists();
            if (!create && !new File(save, "level.dat").isFile()) {
                LOG.warn("Existing preview directory is not an intact save; leaving it untouched");
                return;
            }
            WorldSettings settings = new WorldSettings(719940303L, GameType.CREATIVE, false, false, WorldType.DEFAULT)
                    .enableCommands();
            mc.launchIntegratedServer(SAVE, "NewEarth · 双环空间站", settings);
        }
        if (active && mc.world != null && mc.player != null && mc.isIntegratedServerRunning()
                && mc.getIntegratedServer() != null && SAVE.equals(mc.getIntegratedServer().getFolderName())) {
            StationSky.install(mc);
            boolean orbit = mc.world.provider instanceof WorldProviderOverworldOrbit;
            StationStrips.install(orbit);
            StationDisplays.install(orbit);
            if (orbit) StationDisplays.settle(mc.world);
            StationMaterials.install(orbit);
            if (orbit || LiftLink.view != null) loadSignPage(mc);
            StationServices.clientLights.drain(mc.world);
            StationServices.maintainClimate(mc.world);
        } else {
            StationMaterials.install(false);
            StationStrips.install(false);
            StationDisplays.install(false);
            StationServices.clientLights.clear();
            pendingPages.clear();
            signPages.clear();
        }
    }

    // On the client Forge fires ChunkEvent.Load before the packet has populated
    // the sections. Consume it on the next client tick, before GC ticks its lamps.
    private static void prepareChunks(Minecraft mc) {
        if (!active || mc.world == null || !(mc.world.provider instanceof WorldProviderOverworldOrbit)
                || !mc.isIntegratedServerRunning() || mc.getIntegratedServer() == null
                || !SAVE.equals(mc.getIntegratedServer().getFolderName())) {
            incoming.clear();
            return;
        }
        while (!incoming.isEmpty()) {
            Chunk chunk = incoming.removeFirst();
            if (chunk.getWorld() != mc.world || !chunk.isLightPopulated()
                    || mc.world.getChunkProvider().getLoadedChunk(chunk.x, chunk.z) != chunk) continue;
            for (TileEntity tile : chunk.getTileEntityMap().values()) {
                StationDisplays.arrived(tile);
                if (tile instanceof TileEntityPanelLight && !tile.isInvalid()) queueSignPages(panelText(tile));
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
            SpaceStationWorldData data = WorldUtil.bindSpaceStationToNewDimension(surface, player, 0);
            data.setAllowedAll(true);
            data.setSpaceStationName("NewEarth · 双环空间站");
            data.markDirty();
            int dim = GCPlayerStats.get(player).getSpaceStationDimensionData().get(0);
            DimensionManager.initDimension(dim);
            WorldServer orbit = server.getWorld(dim);
            LOG.info("Assembled orbit {}: {}", dim, plan.install(orbit));
            OrbitalLift.install(surface, dim, player);
            player.inventory.addItemStackToInventory(StationGuide.book());
            server.getPlayerList().saveAllPlayerData();
            server.saveAllWorlds(true);
        } catch (IOException failure) {
            throw new IllegalStateException("Could not assemble the isolated orbital preview", failure);
        }
    }

    private static String panelText(TileEntity panel) {
        String text = panel.getTileData().getString("NewEarthRoute");
        LiftLink.State trip = LiftLink.view;
        if (trip != null && !text.isEmpty() && OrbitalLift.button(panel.getWorld(), panel.getPos())) {
            boolean earth = panel.getWorld().provider.getDimension() == 0;
            String status = trip.direction != 0 ? (trip.direction > 0 ? "正在上行" : "正在下行")
                    : trip.here(earth ? 0 : trip.orbit) ? "请进舱" : "右键呼叫";
            return "太空电梯\n" + (earth ? "双环站" : "地球地面站") + "\n" + status;
        }
        if (text.isEmpty() || !StationOrbit.panel(panel)) return text;
        String title = StationOrbit.PANEL.equals(panel.getPos()) ? "轨道调度" : "观景调度";
        return title + "\n" + (StationSky.travelling() ? "前往" + StationOrbit.view.title : StationOrbit.view.title)
                + "\n空手右键";
    }

    // A group of Chinese labels can need many different Unicode texture pages
    // on the same frame. Queue only pages used by actual panels in loaded chunks.
    private static void queueSignPages(String text) {
        for (int i = 0; i < text.length(); i++) {
            int page = text.charAt(i) >>> 8;
            if (page < 0x4e || page > 0x9f || signPages.get(page)) continue;
            signPages.set(page);
            String path = "textures/font/unicode_page_" + Integer.toHexString(page) + ".png";
            pendingPages.addLast(new ResourceLocation(path));
        }
    }

    // Keep ownership and resource pack reloads with the game's texture manager.
    private static void loadSignPage(Minecraft mc) {
        while (!pendingPages.isEmpty()) {
            ResourceLocation page = pendingPages.removeFirst();
            if (mc.getTextureManager().getTexture(page) != null) continue;
            int previous = GL11.glGetInteger(GL11.GL_TEXTURE_BINDING_2D);
            try {
                mc.getTextureManager().bindTexture(page);
            } finally {
                GlStateManager.bindTexture(previous);
            }
            return;
        }
    }

    /** Wayfinding is printed on the front of an installed GC panel, with ordinary depth testing. */
    @SubscribeEvent
    public static void labels(RenderWorldLastEvent e) {
        Minecraft mc = Minecraft.getMinecraft();
        if (!active || mc.world == null) return;
        if (mc.world.provider instanceof WorldProviderOverworldOrbit) StationSky.behindStation(mc, e.getPartialTicks());
        else if (LiftLink.view == null || mc.world.provider.getDimension() != 0) return;
        Entity camera = mc.getRenderViewEntity();
        if (camera == null) return;
        float t = e.getPartialTicks();
        double x = camera.lastTickPosX + (camera.posX - camera.lastTickPosX) * t;
        double y = camera.lastTickPosY + (camera.posY - camera.lastTickPosY) * t;
        double z = camera.lastTickPosZ + (camera.posZ - camera.lastTickPosZ) * t;
        for (TileEntity te : mc.world.loadedTileEntityList) {
            if (!(te instanceof TileEntityPanelLight) || te.isInvalid()) continue;
            BlockPos pos = te.getPos();
            if (pos.distanceSqToCenter(x, y, z) > 24 * 24) continue;
            String route = panelText(te);
            if (route.isEmpty()) continue;
            EnumFacing face = EnumFacing.byIndex(te.getTileData().getInteger("RouteFace"));
            double dx = pos.getX() + .5 - x, dz = pos.getZ() + .5 - z;
            if (dx * face.getXOffset() + dz * face.getZOffset() > -.5) continue;
            GlStateManager.pushMatrix();
            GlStateManager.translate(dx, pos.getY() + .5 - y, dz);
            GlStateManager.rotate(-face.getHorizontalAngle(), 0, 1, 0);
            GlStateManager.translate(0, 0, .504);
            GlStateManager.scale(.013F, -.013F, .013F);
            Gui.drawRect(-35, -33, 35, 33, 0xff112230);
            GlStateManager.translate(0, 0, .09);
            Gui.drawRect(-30, -28, -12, -26, 0xff77e6ee);
            String[] rows = route.split("\n");
            for (int i = 0; i < rows.length; i++) {
                String label = TextFormatting.getTextWithoutFormattingCodes(rows[i]);
                mc.fontRenderer.drawString(label, -mc.fontRenderer.getStringWidth(label) / 2,
                        -20 + i * 12, i == 0 ? 0xffffff : 0xb0ecf8);
            }
            GlStateManager.color(1, 1, 1, 1);
            GlStateManager.popMatrix();
        }
    }

    // The guide's 900-block overhead view must fit below the normal fog cutoff.
    // Widen the lens only above the entire station, leaving the FOV setting unchanged.
    @SubscribeEvent
    public static void overview(EntityViewRenderEvent.FOVModifier e) {
        if (active && e.getEntity() != null && e.getEntity().posY > 500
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
        if (!Boolean.getBoolean("newearth.station") || !server.isSinglePlayer()
                || !SAVE.equals(server.getFolderName())
                || !new File(Minecraft.getMinecraft().gameDir, ".isolated").isFile()) return;
        previousEdgeChecks = ConfigManagerCore.enableSealerEdgeChecks;
        ConfigManagerCore.enableSealerEdgeChecks = false;
        active = true;
    }

    @Mod.EventHandler
    public void register(FMLServerStartingEvent event) {
        if (!active) return;
        event.registerServerCommand(new StationOrbit.Select());
        OrbitalLift.load(event.getServer().getWorld(0));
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
        if (!active || !(event.getWorld() instanceof WorldServer) || !Loader.isModLoaded("xaeroworldmap")) return;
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

    @SubscribeEvent
    public static void destinations(PlayerInteractEvent.RightClickBlock e) {
        if (!active || e.getHand() != EnumHand.MAIN_HAND
                || (!e.getItemStack().isEmpty() && !StationGuide.held(e.getItemStack()))
                || e.getEntityPlayer().isSneaking()
                || !(e.getWorld().provider instanceof WorldProviderOverworldOrbit)) return;
        TileEntity tile = e.getWorld().getTileEntity(e.getPos());
        if (tile instanceof TileEntityPanelLight && tile.getTileData().hasKey("LiftStops")) {
            e.setCancellationResult(EnumActionResult.SUCCESS);
            e.setCanceled(true);
            if (e.getWorld().isRemote) Minecraft.getMinecraft().displayGuiScreen(new LiftScreen(tile));
            return;
        }
        if (StationDisplays.open(e, tile)) return;
        if (!StationOrbit.panel(tile)) return;
        e.setCancellationResult(EnumActionResult.SUCCESS);
        e.setCanceled(true);
        if (e.getWorld().isRemote) {
            Minecraft mc = Minecraft.getMinecraft();
            mc.displayGuiScreen(new OrbitScreen());
        }
    }

    // Unloaded lamp blocks may also change air in neighbouring chunks. Restore
    // before a player enters a loaded chunk, even if it last saved mid-sweep.
    @SubscribeEvent
    public static void climate(ChunkEvent e) {
        if (!active || !(e instanceof ChunkEvent.Load || e instanceof ChunkEvent.Unload)
                || !(e.getWorld().provider instanceof WorldProviderOverworldOrbit)) return;
        if (e.getWorld().isRemote) {
            Chunk chunk = e.getChunk();
            if (e instanceof ChunkEvent.Load && Math.abs(chunk.x) <= 29 && Math.abs(chunk.z) <= 29)
                incoming.addLast(chunk);
        } else if (e.getWorld().getMinecraftServer() != null
                && SAVE.equals(e.getWorld().getMinecraftServer().getFolderName())) {
            StationServices.heat(e.getChunk(), true);
        }
    }

    @Mod.EventHandler
    public void closing(FMLServerStoppingEvent event) {
        if (!active) return;
        for (WorldServer world : DimensionManager.getWorlds()) {
            if (!(world.provider instanceof WorldProviderOverworldOrbit)
                    || !SAVE.equals(world.getMinecraftServer().getFolderName())) continue;
            for (Chunk chunk : world.getChunkProvider().getLoadedChunks())
                StationServices.heat(chunk, true);
        }
    }

    @Mod.EventHandler
    public void stopped(FMLServerStoppedEvent event) {
        if (active) ConfigManagerCore.enableSealerEdgeChecks = previousEdgeChecks;
        OrbitalLift.reset();
        StationServices.serverLights.clear();
        StationOrbit.view = OrbitSurface.EARTH;
        StationOrbit.chartInstalled = false;
        DisplayArt.reset();
        active = false;
        create = false;
    }
}
