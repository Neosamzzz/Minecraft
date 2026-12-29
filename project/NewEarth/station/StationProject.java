package newearth.preview;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import micdoodle8.mods.galacticraft.core.entities.player.GCPlayerStats;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.entity.player.EntityPlayerMP;
import net.minecraft.inventory.InventoryBasic;
import net.minecraft.item.ItemStack;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.nbt.NBTTagList;
import net.minecraft.server.MinecraftServer;
import net.minecraft.util.math.BlockPos;
import net.minecraft.world.World;
import net.minecraft.world.WorldServer;
import net.minecraft.world.storage.WorldSavedData;
import net.minecraftforge.fml.common.FMLCommonHandler;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.fml.common.eventhandler.SubscribeEvent;
import net.minecraftforge.fml.common.gameevent.PlayerEvent;
import net.minecraftforge.fml.common.gameevent.TickEvent;
import net.minecraftforge.items.IItemHandler;
import net.minecraftforge.items.wrapper.InvWrapper;
import org.apache.logging.log4j.LogManager;

/** The shared ledger lives in dimension zero. A ground terminal owns neither the bill nor the station. */
@Mod.EventBusSubscriber(modid = StationPreview.ID)
public final class StationProject extends WorldSavedData {
    static final int CAPACITY = 27;
    private static final String KEY = "newearth_station_project";
    private static final List<Runnable> placements = new ArrayList<>();
    private static StationProject current;
    final List<LiftSite> sites = new ArrayList<>();
    final StationBill bill = new StationBill();
    private int orbit;
    private boolean installed, paused, changed;
    private int startAfter;

    // A single inventory travels with the car. There are no source/destination copies to reconcile.
    private final InventoryBasic cargo = new InventoryBasic("随梯货舱", true, CAPACITY) {
        @Override public boolean isUsableByPlayer(EntityPlayer player) {
            if (current != StationProject.this || !player.isEntityAlive() || player.isSpectator()) return false;
            BlockPos pos = port(player.dimension);
            return pos != null && player.getDistanceSqToCenter(pos) <= 36
                    && hold(player.world, pos) != null;
        }
        @Override public void markDirty() {
            super.markDirty();
            StationProject.this.markDirty();
        }
    };
    private final IItemHandler handler = new InvWrapper(cargo);

    public StationProject(String name) { super(name); }

    static void load(WorldServer surface) {
        current = (StationProject)surface.getPerWorldStorage().getOrLoadData(StationProject.class, KEY);
        if (current == null) {
            current = new StationProject(KEY);
            surface.getPerWorldStorage().setData(KEY, current);
        }
    }

    static void reset() { current = null; placements.clear(); }

    @Override public NBTTagCompound writeToNBT(NBTTagCompound tag) {
        NBTTagList stations = new NBTTagList();
        for (LiftSite site : sites) stations.appendTag(site.save());
        tag.setTag("Sites", stations);
        tag.setTag("Delivered", bill.save());
        tag.setInteger("Orbit", orbit);
        tag.setBoolean("Installed", installed);
        NBTTagList manifest = new NBTTagList();
        for (int i = 0; i < CAPACITY; i++) {
            ItemStack s = cargo.getStackInSlot(i);
            if (s.isEmpty()) continue;
            NBTTagCompound row = s.writeToNBT(new NBTTagCompound());
            row.setByte("Slot", (byte)i);
            manifest.appendTag(row);
        }
        tag.setTag("Freight", manifest);
        return tag;
    }

    @Override public void readFromNBT(NBTTagCompound tag) {
        NBTTagList stations = tag.getTagList("Sites", 10);
        sites.clear();
        for (int i = 0; i < stations.tagCount(); i++) sites.add(LiftSite.load(stations.getCompoundTagAt(i)));
        bill.load(tag.getCompoundTag("Delivered"));
        orbit = tag.getInteger("Orbit");
        installed = tag.getBoolean("Installed");
        // Never re-apply a chunk template to a dimension that might contain a player's buildings.
        paused = orbit != 0 && !installed;
        changed = true;
        cargo.clear();
        NBTTagList manifest = tag.getTagList("Freight", 10);
        for (int i = 0; i < manifest.tagCount(); i++) {
            NBTTagCompound row = manifest.getCompoundTagAt(i);
            int slot = row.getByte("Slot") & 255;
            if (slot < CAPACITY) cargo.setInventorySlotContents(slot, new ItemStack(row));
        }
    }

    // Uncommissioned and secondary terminals already have a call screen, but cannot dispatch the car.
    static boolean callSite(World world, BlockPos pos) {
        if (!StationPreview.constructing()) return false;
        if (world.isRemote ? LiftLink.snapshot == null : current == null) return false;
        for (LiftSite site : world.isRemote ? LiftLink.snapshot.sites : current.sites)
            if (site.dimension == world.provider.getDimension() && LiftSite.call(site.centre).equals(pos))
                return true;
        return false;
    }

    static void lockedDoors(net.minecraftforge.event.world.GetCollisionBoxesEvent e) {
        if (!StationPreview.constructing()) return;
        World world = e.getWorld();
        List<LiftSite> list;
        boolean complete;
        if (world.isRemote) {
            if (LiftLink.snapshot == null) return;
            list = LiftLink.snapshot.sites;
            complete = LiftLink.snapshot.installed;
        } else {
            if (current == null) return;
            list = current.sites;
            complete = current.installed;
        }
        for (int i = complete ? 1 : 0; i < list.size(); i++) {
            LiftSite site = list.get(i);
            if (world.provider.getDimension() != site.dimension) continue;
            net.minecraft.util.math.AxisAlignedBB gate = new net.minecraft.util.math.AxisAlignedBB(
                    -1.24, 0, 5.59, 2.24, 4, 6.8).offset(site.centre);
            if (gate.intersects(e.getAabb())) e.getCollisionBoxesList().add(gate);
        }
    }

    static void placed(EntityPlayerMP p, BlockPos pos) {
        WorldServer w = p.getServerWorld();
        BlockPos at = pos.toImmutable();
        placements.add(() -> {
            if (p.world == w && p.isEntityAlive() && w.isBlockLoaded(at)
                    && w.getBlockState(at).getBlock() == LiftBlocks.base)
                LiftSite.tryForm(w, at, p, false);
        });
    }

    static void addSite(WorldServer world, LiftSite site) {
        if (current == null || site.dimension != world.provider.getDimension()) throw new IllegalStateException();
        current.sites.add(site);
        current.dirty();
    }

    private void dirty() {
        changed = true;
        markDirty();
    }

    private boolean terminal(World w, BlockPos pos) {
        if (!(w instanceof WorldServer) || !w.isBlockLoaded(pos)
                || w.getBlockState(pos).getBlock() != LiftBlocks.terminal) return false;
        for (LiftSite s : sites)
            if (s.dimension == w.provider.getDimension() && s.terminal().equals(pos)) return true;
        return false;
    }

    static boolean registered(World w, BlockPos pos) {
        return current != null && current.terminal(w, pos);
    }

    static int offer(World w, BlockPos pos, ItemStack stack, int zone, boolean simulate) {
        if (!registered(w, pos) || current.installed || current.paused) return 0;
        int n = current.bill.accept(stack, zone, simulate);
        if (!simulate && n > 0) current.dirty();
        return n;
    }

    static void receipt(EntityPlayerMP player, int accepted) {
        if (current != null) current.sync(player, accepted);
    }

    static ItemStack feed(World w, BlockPos pos, ItemStack stack, boolean simulate) {
        int n = offer(w, pos, stack, StationBill.ALL, simulate);
        if (n == 0) return stack;
        if (n == stack.getCount()) return ItemStack.EMPTY;
        ItemStack rest = stack.copy();
        rest.shrink(n);
        return rest;
    }

    private BlockPos port(int dim) {
        if (!installed || sites.isEmpty()) return null;
        if (dim == orbit) return LiftSite.ORBIT_FREIGHT;
        LiftSite first = sites.get(0);
        return first.dimension == dim ? first.freight() : null;
    }

    static IItemHandler hold(World world, BlockPos pos) {
        if (current == null || !(world instanceof WorldServer) || !world.isBlockLoaded(pos)) return null;
        int dim = world.provider.getDimension();
        if (!pos.equals(current.port(dim)) || !OrbitalLift.parked(dim)
                || world.getBlockState(pos).getBlock() != LiftBlocks.freight) return null;
        return current.handler;
    }

    static void openFreight(EntityPlayerMP p, BlockPos pos) {
        if (hold(p.world, pos) != null && current.cargo.isUsableByPlayer(p)) p.displayGUIChest(current.cargo);
        else LiftSite.tell(p, "货舱未停靠");
    }

    private void sync(EntityPlayerMP player, int accepted) {
        LiftLink.project(player, sites, bill.amounts, installed, paused, accepted);
    }

    @SubscribeEvent public static void login(PlayerEvent.PlayerLoggedInEvent e) {
        if (current != null && e.player instanceof EntityPlayerMP) current.sync((EntityPlayerMP)e.player, -1);
    }

    @SubscribeEvent public static void tick(TickEvent.ServerTickEvent e) {
        if (e.phase != TickEvent.Phase.END || current == null || !StationPreview.constructing()) return;
        if (!placements.isEmpty()) {
            List<Runnable> queued = new ArrayList<>(placements);
            placements.clear();
            queued.forEach(Runnable::run);
        }
        if (!current.changed && current.startAfter == 0) return;
        MinecraftServer server = FMLCommonHandler.instance().getMinecraftServerInstance();
        List<EntityPlayerMP> players = server.getPlayerList().getPlayers();
        if (current.changed) {
            current.changed = false;
            for (EntityPlayerMP p : players) current.sync(p, -1);
            if (!current.installed && !current.paused && current.bill.complete()) current.startAfter = 25;
        }
        if (current.startAfter > 0 && !players.isEmpty() && --current.startAfter == 0)
            current.assemble(server, players.get(0));
    }

    private void assemble(MinecraftServer server, EntityPlayerMP player) {
        if (installed || paused || orbit != 0 || sites.isEmpty() || !bill.complete()) return;
        try {
            if (!GCPlayerStats.get(player).getSpaceStationDimensionData().isEmpty())
                throw new IOException("Refusing to change an existing GC station");
            LiftSite first = sites.get(0);
            StationPlan plan = new StationPlan(StationProject.class.getResourceAsStream("/station.orb"));
            WorldServer earth = server.getWorld(0);
            WorldServer station = StationPreview.newOrbit(earth, player);
            orbit = station.provider.getDimension();
            // Reserve this fresh, empty orbit before writing its first chunk.
            markDirty();
            server.getPlayerList().saveAllPlayerData();
            server.saveAllWorlds(true);
            LogManager.getLogger(StationPreview.ID).info("Constructed orbit {}: {}", orbit, plan.install(station));
            station.setBlockState(LiftSite.ORBIT_FREIGHT, LiftBlocks.freight.getDefaultState(), 2);
            StationOrbit.dock(station, first);
            OrbitalLift.connect(earth, orbit, first);
            installed = true;
            dirty();
            server.saveAllWorlds(true);
        } catch (IOException | RuntimeException ex) {
            paused = true;
            dirty();
            LogManager.getLogger(StationPreview.ID).error("Construction suspended; keeping ledger and orbit", ex);
        }
    }
}
