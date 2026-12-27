package newearth.preview;

import java.io.File;
import java.io.IOException;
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
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.text.TextFormatting;
import net.minecraft.world.GameType;
import net.minecraft.world.WorldServer;
import net.minecraft.world.WorldSettings;
import net.minecraft.world.WorldType;
import net.minecraft.world.chunk.Chunk;
import net.minecraftforge.client.event.EntityViewRenderEvent;
import net.minecraftforge.client.event.RenderWorldLastEvent;
import net.minecraftforge.common.DimensionManager;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.fml.common.event.FMLServerAboutToStartEvent;
import net.minecraftforge.fml.common.event.FMLServerStartingEvent;
import net.minecraftforge.fml.common.event.FMLServerStoppedEvent;
import net.minecraftforge.fml.common.event.FMLServerStoppingEvent;
import net.minecraftforge.event.entity.player.PlayerInteractEvent;
import net.minecraftforge.event.world.ChunkEvent;
import net.minecraftforge.fml.common.eventhandler.SubscribeEvent;
import net.minecraftforge.fml.common.gameevent.TickEvent;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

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

    @SubscribeEvent
    public static void client(TickEvent.ClientTickEvent e) {
        if (e.phase != TickEvent.Phase.END || !Boolean.getBoolean("newearth.station")) return;
        Minecraft mc = Minecraft.getMinecraft();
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
            WorldSettings settings = new WorldSettings(612961L, GameType.CREATIVE, false, false, WorldType.FLAT)
                    .setGeneratorOptions("3;minecraft:bedrock,60*minecraft:stone,3*minecraft:stone:5;1;")
                    .enableCommands();
            mc.launchIntegratedServer(SAVE, "NewEarth · 双环空间站", settings);
        }
        if (active && mc.world != null && mc.player != null && mc.isIntegratedServerRunning()
                && mc.getIntegratedServer() != null && SAVE.equals(mc.getIntegratedServer().getFolderName())) {
            StationSky.install(mc);
            StationServices.maintainClimate(mc.world);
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
            WorldUtil.transferEntityToDimension(player, dim, surface, false, null);
            player.setGameType(GameType.CREATIVE);
            player.capabilities.allowFlying = true;
            player.capabilities.isFlying = true;
            player.sendPlayerAbilities();
            player.inventory.addItemStackToInventory(StationGuide.book());
            player.connection.setPlayerLocation(.5, 145.05, 9.5, 180, -4);
            server.getPlayerList().saveAllPlayerData();
            server.saveAllWorlds(true);
        } catch (IOException failure) {
            throw new IllegalStateException("Could not assemble the isolated orbital preview", failure);
        }
    }

    /** Wayfinding is printed on the front of an installed GC panel, with ordinary depth testing. */
    @SubscribeEvent
    public static void labels(RenderWorldLastEvent e) {
        Minecraft mc = Minecraft.getMinecraft();
        if (!active || mc.world == null || !(mc.world.provider instanceof WorldProviderOverworldOrbit)) return;
        StationSky.behindStation(mc, e.getPartialTicks());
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
            String route = te.getTileData().getString("NewEarthRoute");
            if (route.isEmpty()) continue;
            if (StationOrbit.panel(te)) {
                String title = StationOrbit.PANEL.equals(pos) ? "轨道调度" : "观景调度";
                route = title + "\n" + (StationSky.travelling() ? "前往" + StationOrbit.view.title : StationOrbit.view.title)
                        + "\n空手右键";
            }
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
        if (active) event.registerServerCommand(new StationOrbit.Select());
    }

    @SubscribeEvent
    public static void destinations(PlayerInteractEvent.RightClickBlock e) {
        if (!active || e.getHand() != EnumHand.MAIN_HAND || !e.getItemStack().isEmpty()
                || e.getEntityPlayer().isSneaking()
                || !(e.getWorld().provider instanceof WorldProviderOverworldOrbit)
                || !StationOrbit.panel(e.getWorld().getTileEntity(e.getPos()))) return;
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
            if (e instanceof ChunkEvent.Load) StationServices.heat(e.getChunk(), false);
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
        StationOrbit.view = OrbitSurface.EARTH;
        active = false;
        create = false;
    }
}
