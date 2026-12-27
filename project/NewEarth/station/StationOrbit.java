package newearth.preview;

import java.util.Locale;
import micdoodle8.mods.galacticraft.api.galaxies.CelestialBody;
import micdoodle8.mods.galacticraft.api.galaxies.GalaxyRegistry;
import micdoodle8.mods.galacticraft.core.dimension.WorldProviderOverworldOrbit;
import micdoodle8.mods.galacticraft.core.tile.TileEntityPanelLight;
import net.minecraft.block.state.IBlockState;
import net.minecraft.command.CommandBase;
import net.minecraft.command.CommandException;
import net.minecraft.command.ICommandSender;
import net.minecraft.command.WrongUsageException;
import net.minecraft.entity.player.EntityPlayerMP;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.server.MinecraftServer;
import net.minecraft.tileentity.TileEntity;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.text.TextComponentString;
import net.minecraft.world.WorldServer;
import net.minecraft.world.storage.WorldSavedData;
import newearth.outpost.PlanetProjector;

/**
 * A single station stays in its original orbit dimension. Only the simulated
 * berth, sky and the bridge projector change. Never register another satellite,
 * unlock a destination for a player, change GC ownership or retarget re-entry.
 */
public final class StationOrbit extends WorldSavedData {
    static int dimension(OrbitSurface body) {
        if (body == OrbitSurface.EARTH) return 0;
        Iterable<? extends CelestialBody> list = body == OrbitSurface.MOON
                ? GalaxyRegistry.getRegisteredMoons().values() : GalaxyRegistry.getRegisteredPlanets().values();
        for (CelestialBody b : list) {
            String name = b.getName().toLowerCase(Locale.ROOT);
            if (b.getReachable() && (name.equals(body.key) || name.equals(body.key + "ep")))
                return b.getDimensionID();
        }
        return Integer.MIN_VALUE;
    }

    static final BlockPos PANEL = new BlockPos(-1, 165, -15);
    private static final BlockPos PROJECTOR = new BlockPos(1, 165, -15);
    private static final String KEY = "newearth_preview_berth";
    private static final String DISPLAY = "NewEarthBridgeDisplay";
    // The dedicated preview is single player. Publish the selected enum only,
    // never share world objects or tile entities with the render thread.
    static volatile OrbitSurface view = OrbitSurface.EARTH;
    private OrbitSurface berth = OrbitSurface.EARTH;
    private boolean linked;
    private boolean pending = true;

    public StationOrbit(String name) { super(name); }

    @Override public void readFromNBT(NBTTagCompound tag) {
        OrbitSurface saved = OrbitSurface.parse(tag.getString("Berth"));
        berth = saved == null ? OrbitSurface.EARTH : saved;
        linked = tag.getBoolean("Linked");
        pending = tag.getBoolean("Pending") || !linked;
    }

    @Override public NBTTagCompound writeToNBT(NBTTagCompound tag) {
        tag.setString("Berth", berth.key);
        tag.setBoolean("Linked", linked);
        tag.setBoolean("Pending", pending);
        return tag;
    }

    private static StationOrbit data(WorldServer world) {
        StationOrbit station = (StationOrbit)world.getPerWorldStorage().getOrLoadData(StationOrbit.class, KEY);
        if (station == null) {
            station = new StationOrbit(KEY);
            world.getPerWorldStorage().setData(KEY, station);
            station.markDirty();
        }
        return station;
    }

    static boolean panel(TileEntity tile) {
        return tile instanceof TileEntityPanelLight && PANEL.equals(tile.getPos())
                && tile.getTileData().hasKey("NewEarthRoute");
    }

    static void update(WorldServer world) {
        StationOrbit station = data(world);
        view = station.berth;
        // The command can run from an observation deck hundreds of blocks away.
        // Do not load the hub. A replacement or player-owned projector is independent.
        if (!station.pending || !world.isBlockLoaded(PROJECTOR) || !world.isBlockLoaded(PANEL)) return;
        TileEntity te = world.getTileEntity(PROJECTOR);
        if (!(te instanceof PlanetProjector) || !panel(world.getTileEntity(PANEL))) return;
        if (station.linked && !te.getTileData().getBoolean(DISPLAY)) return;
        int dimension = dimension(station.berth);
        if (dimension == Integer.MIN_VALUE) return;
        te.getTileData().setBoolean(DISPLAY, true);
        NBTTagCompound tag = te.writeToNBT(new NBTTagCompound());
        tag.setInteger("Planet", dimension);
        te.readFromNBT(tag);
        te.markDirty();
        IBlockState state = world.getBlockState(PROJECTOR);
        world.notifyBlockUpdate(PROJECTOR, state, state, 2);
        station.pending = false;
        station.linked = true;
        station.markDirty();
    }

    static final class Select extends CommandBase {
        @Override public String getName() { return "neorbit"; }
        @Override public String getUsage(ICommandSender sender) {
            return "/neorbit earth | moon | mars | jupiter | saturn";
        }
        @Override public int getRequiredPermissionLevel() { return 2; }

        @Override public void execute(MinecraftServer server, ICommandSender sender, String[] args)
                throws CommandException {
            if (!server.isSinglePlayer() || !StationPreview.SAVE.equals(server.getFolderName())
                    || !(sender instanceof EntityPlayerMP)
                    || !(sender.getEntityWorld().provider instanceof WorldProviderOverworldOrbit))
                throw new CommandException("仅限双环空间站预览档内使用");
            OrbitSurface target = args.length == 1 ? OrbitSurface.parse(args[0]) : null;
            if (target == null) throw new WrongUsageException(getUsage(sender));
            if (dimension(target) == Integer.MIN_VALUE) throw new CommandException("未找到对应的可达天体");
            WorldServer world = ((EntityPlayerMP)sender).getServerWorld();
            StationOrbit station = data(world);
            station.berth = target;
            station.pending = true;
            station.markDirty();
            update(world);
            sender.sendMessage(new TextComponentString("停靠预览 · " + target.title + "   " + target.feature));
        }
    }
}
