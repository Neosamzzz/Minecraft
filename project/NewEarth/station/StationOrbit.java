package newearth.preview;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import micdoodle8.mods.galacticraft.api.galaxies.CelestialBody;
import micdoodle8.mods.galacticraft.api.galaxies.GalaxyRegistry;
import micdoodle8.mods.galacticraft.core.GalacticraftCore;
import micdoodle8.mods.galacticraft.core.dimension.WorldProviderOverworldOrbit;
import net.minecraft.block.state.IBlockState;
import net.minecraft.client.Minecraft;
import net.minecraft.command.CommandBase;
import net.minecraft.command.CommandException;
import net.minecraft.command.ICommandSender;
import net.minecraft.command.WrongUsageException;
import net.minecraft.entity.player.EntityPlayerMP;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.server.MinecraftServer;
import net.minecraft.tileentity.TileEntity;
import net.minecraft.util.math.BlockPos;
import net.minecraft.world.WorldServer;
import net.minecraft.world.storage.WorldSavedData;
import net.minecraftforge.client.IClientCommand;
import newearth.client.WarpTravel;
import newearth.outpost.PlanetProjector;

/**
 * One GC orbit hosts the station. A tour may change the view. A construction
 * world tracks the first elevator's surface, independently of GC's rocket route.
 */
public final class StationOrbit extends WorldSavedData {
    /** The map entry with a surface to visit. GS and EP may both have one, then the unsuffixed name wins. */
    static CelestialBody body(OrbitSurface berth) {
        if (berth == OrbitSurface.EARTH) return GalacticraftCore.planetOverworld;
        List<CelestialBody> all = new ArrayList<>(GalaxyRegistry.getRegisteredPlanets().values());
        all.addAll(GalaxyRegistry.getRegisteredMoons().values());
        CelestialBody found = null;
        for (CelestialBody b : all) {
            // Without the terrain mods the last world is on the map but has no dimension. Its sky still works.
            if (!b.getReachable() && berth != OrbitSurface.TRARS9) continue;
            String name = b.getName().toLowerCase(Locale.ROOT);
            if (name.equals(berth.key)) return b;
            if (name.equals(berth.key + "ep")) found = b;
        }
        return found;
    }

    static List<OrbitSurface> berths() {
        List<OrbitSurface> list = new ArrayList<>();
        for (OrbitSurface b : OrbitSurface.values()) if (body(b) != null) list.add(b);
        return list;
    }

    static final BlockPos PANEL = new BlockPos(-1, 165, -15);
    private static final BlockPos PROJECTOR = new BlockPos(1, 165, -15);
    static final BlockPos CHART = new BlockPos(0, 176, 0);
    /** Another projector stands where the chart table was. It keeps its own planet. */
    static volatile boolean chartReplaced;
    private static final String KEY = "newearth_preview_berth";
    private static final String DISPLAY = "NewEarthBridgeDisplay";
    // The dedicated preview is single player. Publish the selected enum only,
    // never share world objects or tile entities with the render thread.
    static volatile OrbitSurface view = OrbitSurface.EARTH;
    private OrbitSurface berth = OrbitSurface.EARTH;
    private Integer surface;
    private boolean linked;
    String construction = "";
    boolean built;
    private boolean pending = true;
    private boolean chartPending = true;

    public StationOrbit(String name) { super(name); }

    @Override public void readFromNBT(NBTTagCompound tag) {
        OrbitSurface saved = OrbitSurface.parse(tag.getString("Berth"));
        berth = saved == null ? OrbitSurface.EARTH : saved;
        surface = tag.hasKey("Surface") ? tag.getInteger("Surface") : null;
        construction = tag.getString("Construction");
        built = tag.getBoolean("Built");
        linked = tag.getBoolean("Linked");
        pending = tag.getBoolean("Pending") || !linked;
        chartPending = tag.hasKey("ChartPending") ? tag.getBoolean("ChartPending") : pending;
    }

    @Override public NBTTagCompound writeToNBT(NBTTagCompound tag) {
        tag.setString("Berth", berth.key);
        if (surface != null) tag.setInteger("Surface", surface);
        tag.setString("Construction", construction);
        tag.setBoolean("Built", built);
        tag.setBoolean("Linked", linked);
        tag.setBoolean("Pending", pending);
        tag.setBoolean("ChartPending", chartPending);
        return tag;
    }

    static StationOrbit data(WorldServer world) {
        StationOrbit station = (StationOrbit)world.getPerWorldStorage().getOrLoadData(StationOrbit.class, KEY);
        if (station == null) {
            station = new StationOrbit(KEY);
            world.getPerWorldStorage().setData(KEY, station);
            station.markDirty();
        }
        return station;
    }

    static void dock(WorldServer world, LiftSite site) {
        StationOrbit station = data(world);
        // GC uses this saved field for the rocket map, independently of the provider's fall route.
        int orbit = world.provider.getDimension();
        micdoodle8.mods.galacticraft.core.dimension.SpaceStationWorldData data =
                micdoodle8.mods.galacticraft.core.dimension.SpaceStationWorldData.getStationData(world, orbit, null);
        if (data == null) throw new IllegalStateException("Missing GC orbit " + orbit);
        if (data.getHomePlanet() != site.dimension) {
            NBTTagCompound state = data.writeToNBT(new NBTTagCompound());
            state.setInteger("homePlanet", site.dimension);
            data.readFromNBT(state);
            data.markDirty();
        }
        station.berth = site.planet;
        station.surface = site.dimension;
        station.pending = station.chartPending = true;
        station.markDirty();
        update(world);
    }

    static boolean panel(TileEntity tile) {
        if (!StationDisplays.named(tile)) return false;
        String route = tile.getTileData().getString("NewEarthRoute");
        // The bridge label also exists in older preview saves. Other GC lights remain editable.
        return PANEL.equals(tile.getPos()) || "观景调度".equals(route);
    }

    static void update(WorldServer world) {
        StationOrbit station = data(world);
        view = station.berth;
        if (world.getTotalWorldTime() % 10 == 0 || station.chartPending) {
            TileEntity table = world.isBlockLoaded(CHART) ? world.getTileEntity(CHART) : null;
            boolean original = table instanceof PlanetProjector && table.getTileData().getBoolean("ChartTable");
            if (world.isBlockLoaded(CHART)) chartReplaced = !original;
            if (station.chartPending && world.isBlockLoaded(CHART)) {
                if (original) station.project(world, table);
                station.chartPending = false;
                station.markDirty();
            }
        }
        // The command can run from an observation deck hundreds of blocks away.
        // Do not load the hub. A replacement or player-owned projector is independent.
        if (!station.pending || !world.isBlockLoaded(PROJECTOR) || !world.isBlockLoaded(PANEL)) return;
        TileEntity te = world.getTileEntity(PROJECTOR);
        if (!(te instanceof PlanetProjector) || !panel(world.getTileEntity(PANEL))) return;
        if (station.linked && !te.getTileData().getBoolean(DISPLAY)) return;
        if (!station.project(world, te)) return;
        te.getTileData().setBoolean(DISPLAY, true);
        station.pending = false;
        station.linked = true;
        station.markDirty();
    }

    private boolean project(WorldServer world, TileEntity tile) {
        CelestialBody body = surface == null || surface == 0 ? body(berth)
                : GalaxyRegistry.getCelestialBodyFromDimensionID(surface);
        if (body == null) return false;
        NBTTagCompound tag = tile.writeToNBT(new NBTTagCompound());
        boolean lit = berth == OrbitSurface.EARTH || body.getReachable();
        if (lit) tag.setInteger("Planet", berth == OrbitSurface.EARTH ? 0 : body.getDimensionID());
        // The chart table draws every berth by itself and has no dark one.
        tag.setBoolean("Dark", !lit && !CHART.equals(tile.getPos()));
        tile.readFromNBT(tag);
        tile.markDirty();
        BlockPos p = tile.getPos();
        IBlockState state = world.getBlockState(p);
        world.notifyBlockUpdate(p, state, state, 2);
        return true;
    }

    /** Looks at the jump of one ship, at a move to a neighbouring elevator, or at the projections in a ground hall and in the chart room. It only plays a picture on this client. */
    static final class Jump extends CommandBase implements IClientCommand {
        @Override public String getName() { return "nejump"; }
        @Override public String getUsage(ICommandSender sender) { return "/nejump <7|9|10|dock|hall|chart>"; }
        @Override public int getRequiredPermissionLevel() { return 0; }
        @Override public boolean allowUsageWithoutPrefix(ICommandSender sender, String message) { return false; }
        @Override public List<String> getTabCompletions(MinecraftServer server, ICommandSender sender, String[] args,
                BlockPos target) {
            return args.length == 1 ? getListOfStringsMatchingLastWord(args, "7", "9", "10", "dock", "hall", "chart") : new ArrayList<>();
        }
        @Override public void execute(MinecraftServer server, ICommandSender sender, String[] args)
                throws CommandException {
            if (args.length == 1 && args[0].equals("dock")) {
                if (!StationSky.showing(Minecraft.getMinecraft()) || !StationSky.voyage.shift())
                    throw new CommandException("空间站正在航行，或不在站内");
                return;
            }
            if (args.length == 1 && args[0].equals("hall")) {
                if (!RouteProjection.preview(Minecraft.getMinecraft().player)) throw new CommandException("投影正在预览，或不在地面大厅内");
                return;
            }
            if (args.length == 1 && args[0].equals("chart")) {
                if (!StationSky.showing(Minecraft.getMinecraft()) || !ChartProjection.preview())
                    throw new CommandException("空间站正在航行，或不在站内");
                return;
            }
            if (args.length != 1 || !args[0].matches("7|9|10")) throw new WrongUsageException(getUsage(sender));
            if (!WarpTravel.preview(Integer.parseInt(args[0]))) throw new CommandException("跃迁正在播放，或显卡不支持该效果");
        }
    }

    static final class Select extends CommandBase {
        @Override public String getName() { return "neorbit"; }
        @Override public String getUsage(ICommandSender sender) {
            return "/neorbit <星球>，按 Tab 补全";
        }
        @Override public int getRequiredPermissionLevel() { return 2; }
        @Override public List<String> getTabCompletions(MinecraftServer server, ICommandSender sender, String[] args,
                BlockPos target) {
            List<String> names = new ArrayList<>();
            for (OrbitSurface b : berths()) names.add(b.key);
            return args.length == 1 ? getListOfStringsMatchingLastWord(args, names) : new ArrayList<>();
        }

        @Override public void execute(MinecraftServer server, ICommandSender sender, String[] args)
                throws CommandException {
            if (!server.isSinglePlayer() || !StationPreview.SAVE.equals(server.getFolderName())
                    || !(sender instanceof EntityPlayerMP)
                    || !(sender.getEntityWorld().provider instanceof WorldProviderOverworldOrbit))
                throw new CommandException("仅限双环空间站预览档内使用");
            OrbitSurface target = args.length == 1 ? OrbitSurface.parse(args[0]) : null;
            if (target == null) throw new WrongUsageException(getUsage(sender));
            if (body(target) == null) throw new CommandException("未找到对应的可达天体");
            WorldServer world = ((EntityPlayerMP)sender).getServerWorld();
            StationOrbit station = data(world);
            station.berth = target;
            station.pending = true;
            station.chartPending = true;
            station.markDirty();
            update(world);
        }
    }
}
