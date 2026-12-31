package newearth.preview;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import micdoodle8.mods.galacticraft.core.entities.player.GCPlayerStats;
import micdoodle8.mods.galacticraft.core.tile.TileEntityCargoUnloader;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.entity.player.EntityPlayerMP;
import net.minecraft.inventory.InventoryBasic;
import net.minecraft.item.ItemStack;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.nbt.NBTTagList;
import net.minecraft.server.MinecraftServer;
import net.minecraft.tileentity.TileEntity;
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
    static final int CAPACITY = 4 * FreightMenu.PAGE_SIZE;
    private static final String KEY = "newearth_station_project";
    private static final List<Runnable> placements = new ArrayList<>();
    private static StationProject current;
    final List<LiftSite> sites = new ArrayList<>();
    final StationBill bill = new StationBill();
    private int orbit;
    private String construction = "";
    private boolean installed, paused, changed, publicGrid;
    private int startAfter;
    private final FlightTraffic traffic = new FlightTraffic(this::dirty);

    @SubscribeEvent public static void cabin(micdoodle8.mods.galacticraft.api.event.oxygen.GCCoreOxygenSuffocationEvent.Pre event) {
        net.minecraft.entity.Entity craft = event.getEntity().getRidingEntity();
        if (craft instanceof newearth.scout.Rover && ((newearth.scout.Rover)craft).aircraft()
                && StationAir.station(craft.world)) event.setCanceled(true);
    }

    private boolean flights(WorldServer world) {
        return installed && !sites.isEmpty() && traffic.tick(world, sites.get(0), orbit,
                paused || dispatching() || !OrbitalLift.linked(sites.get(0), orbit));
    }

    // Sites[0] is the connected shaft. All other cars are parked at their own bases.
    private LiftSite destination;
    private int countdown, sailing, reserve = 3, recovery;
    private static final int CHARGE = 6000;

    static boolean dispatching() { return current != null && current.destination != null; }

    static void dispatch(EntityPlayerMP player, BlockPos control, int dimension, BlockPos centre, boolean cancel) {
        StationProject project = current;
        if (project == null || !project.installed || project.paused || player.isSpectator()
                || !player.isEntityAlive() || player.getDistanceSqToCenter(control) > 64
                || !player.world.isBlockLoaded(control)) return;
        boolean bridge = player.dimension == project.orbit && StationOrbit.PANEL.equals(control)
                && StationOrbit.panel(player.world.getTileEntity(control));
        if (!bridge && !project.terminal(player.world, control)) return;
        for (LiftSite s : project.sites) {
            if (s.dimension != dimension || !s.centre.equals(centre)) continue;
            if (!bridge && (s.dimension != player.dimension || !s.terminal().equals(control))) return;
            if (cancel) {
                if (project.destination == s && project.sailing == 0) project.stopVoyage(player.getServer(), "已取消换泊");
                return;
            }
            if (dispatching()) { LiftSite.tell(player, "换泊中"); return; }
            LiftSite origin = project.sites.get(0);
            if (s == origin) { LiftSite.tell(player, "已对接"); return; }
            if (project.traffic.blocked(net.minecraftforge.common.DimensionManager.getWorld(project.orbit))) {
                LiftSite.tell(player, "等待归航  " + project.traffic.flights()[0]);
                return;
            }
            if (s.dimension != origin.dimension && project.reserve < 1) {
                LiftSite.tell(player, "推进储备不足"); return;
            }
            if (!OrbitalLift.linked(origin, project.orbit)
                    || !OrbitalLift.landing(player.getServer(), s, project.orbit)) {
                LiftSite.tell(player, "接驳口受阻"); return;
            }
            project.destination = s;
            project.countdown = 0;
            for (EntityPlayerMP p : player.getServer().getPlayerList().getPlayers())
                if (p.dimension == project.orbit) project.countdown = 200;
            project.announce(player.getServer(), "准备换泊  ·  " + s.label() + " " + s.centre.getX() + " / " + s.centre.getZ());
            project.dirty();
            return;
        }
    }

    private void announce(MinecraftServer server, String label) {
        for (EntityPlayerMP p : server.getPlayerList().getPlayers())
            if (p.dimension == orbit || destination != null && p.dimension == destination.dimension)
                LiftSite.tell(p, label);
    }

    private void stopVoyage(MinecraftServer server, String reason) {
        announce(server, reason);
        destination = null;
        sailing = countdown = 0;
        dirty();
    }

    private void navigate(MinecraftServer server) {
        if (!installed || paused || sites.isEmpty()) return;
        if (reserve < 3) {
            markDirty();
            if (++recovery >= CHARGE) {
                recovery = 0;
                reserve++;
                dirty();
            }
        }
        if (destination == null) return;
        markDirty();
        LiftSite origin = sites.get(0);
        if (countdown > 0) {
            if (--countdown % 20 == 0) dirty();
            return;
        }
        if (sailing > 0) {
            if (--sailing % 20 == 0) dirty();
            if (sailing > 0) return;
            if (!OrbitalLift.safeToSwitch(server, origin, orbit)
                    || !OrbitalLift.landing(server, destination, orbit)) {
                stopVoyage(server, "对接中止  ·  保留原泊位");
                return;
            }
            WorldServer station = server.getWorld(orbit);
            StationOrbit.dock(station, destination);
            if (origin.dimension != destination.dimension) reserve--;
            sites.remove(destination);
            sites.add(0, destination);
            OrbitalLift.connect(server.getWorld(0), orbit, destination);
            stopVoyage(server, "已对接  ·  " + destination.label());
            return;
        }
        if (server.getTickCounter() % 10 != 0) return;
        if (traffic.blocked(net.minecraftforge.common.DimensionManager.getWorld(orbit))) {
            stopVoyage(server, "离港取消  ·  等待飞行器归航");
            return;
        }
        if (!OrbitalLift.clearForDeparture(server)) {
            if (server.getTickCounter() % 80 == 0) announce(server, "等待客梯回站或接驳口清空");
            return;
        }
        if (!OrbitalLift.landing(server, destination, orbit)) {
            stopVoyage(server, "目标接驳口受阻");
            return;
        }
        for (net.minecraft.entity.Entity e : server.getWorld(orbit).loadedEntityList) {
            if (e instanceof newearth.scout.Rover && !e.isDead && !e.onGround) {
                announce(server, "等待飞行器停妥  ·  " + e.getPosition());
                return;
            }
        }
        sailing = duration(origin, destination);
        announce(server, "航行中  ·  " + destination.label());
        dirty();
    }

    static int duration(LiftSite from, LiftSite to) {
        return from.dimension == to.dimension ? 160 : to.planet == OrbitSurface.TRARS9 ? 680 : 480;
    }

    // Bind freight to the surface site, even when a different elevator is docked.
    private final java.util.Map<LiftSite, Hold> holds = new java.util.IdentityHashMap<>();

    private final class Hold extends InventoryBasic {
        final LiftSite site;
        final IItemHandler handler = new InvWrapper(this);
        final FreightTanks fluids = new FreightTanks(this::markDirty);
        boolean automatic, pending;
        int cursor;

        Hold(LiftSite site) {
            super("随梯货舱", true, CAPACITY);
            this.site = site;
        }

        @Override public boolean isUsableByPlayer(EntityPlayer player) {
            if (!player.isEntityAlive() || player.isSpectator()) return false;
            BlockPos pos = player.dimension == orbit ? LiftSite.ORBIT_FREIGHT : site.freight();
            return player.getDistanceSqToCenter(pos) <= 36 && atPort(player.world, pos) == this;
        }

        @Override public void markDirty() {
            super.markDirty();
            StationProject.this.markDirty();
        }

        NBTTagList save() {
            NBTTagList items = new NBTTagList();
            for (int i = 0; i < CAPACITY; i++) {
                ItemStack s = getStackInSlot(i);
                if (s.isEmpty()) continue;
                NBTTagCompound row = s.writeToNBT(new NBTTagCompound());
                row.setByte("Slot", (byte)i);
                items.appendTag(row);
            }
            return items;
        }

        void restore(NBTTagList items) {
            for (int i = 0; i < items.tagCount(); i++) {
                NBTTagCompound row = items.getCompoundTagAt(i);
                int slot = row.getByte("Slot") & 255;
                if (slot >= CAPACITY || !getStackInSlot(slot).isEmpty())
                    throw new IllegalArgumentException("Invalid lift cargo slot " + slot);
                setInventorySlotContents(slot, new ItemStack(row));
            }
        }
    }

    public StationProject(String name) { super(name); }

    static void load(WorldServer surface) {
        current = (StationProject)surface.getPerWorldStorage().getOrLoadData(StationProject.class, KEY);
        if (current == null) {
            current = new StationProject(KEY);
            surface.getPerWorldStorage().setData(KEY, current);
        }
        newearth.scout.OrbitReturn.route = current::flights;
        newearth.scout.OrbitReturn.recovered = current.traffic::track;
    }

    static void reset() { newearth.scout.OrbitReturn.recovered = null; newearth.scout.OrbitReturn.route = null; current = null; placements.clear(); }

    @Override public NBTTagCompound writeToNBT(NBTTagCompound tag) {
        NBTTagList stations = new NBTTagList();
        for (LiftSite site : sites) {
            NBTTagCompound entry = site.save();
            entry.setTag("Freight", holds.get(site).save());
            entry.setBoolean("AutoUnload", holds.get(site).automatic);
            entry.setBoolean("DeliveryPending", holds.get(site).pending);
            entry.setTag("Fluids", holds.get(site).fluids.save());
            stations.appendTag(entry);
        }
        tag.setTag("Sites", stations);
        tag.setTag("Airborne", traffic.save());
        tag.setTag("Delivered", bill.save());
        tag.setString("Construction", construction);
        tag.setInteger("Orbit", orbit);
        tag.setBoolean("Installed", installed);
        tag.setBoolean("PublicGrid", publicGrid);
        tag.removeTag("Freight");
        tag.setInteger("Target", sites.indexOf(destination));
        tag.setInteger("Countdown", countdown);
        tag.setInteger("Sailing", sailing);
        tag.setInteger("Reserve", reserve);
        tag.setInteger("Recovery", recovery);
        return tag;
    }

    @Override public void readFromNBT(NBTTagCompound tag) {
        NBTTagList stations = tag.getTagList("Sites", 10);
        traffic.load(tag.getTagList("Airborne", 10));
        sites.clear();
        holds.clear();
        for (int i = 0; i < stations.tagCount(); i++) {
            NBTTagCompound entry = stations.getCompoundTagAt(i);
            LiftSite site = LiftSite.load(entry);
            site.assignNumber(sites);
            sites.add(site);
            Hold cargo = new Hold(site);
            // Older worlds stored only the first car's freight at the root.
            NBTTagCompound source = i == 0 && !entry.hasKey("Freight", 9) ? tag : entry;
            cargo.restore(source.getTagList("Freight", 10));
            cargo.automatic = entry.getBoolean("AutoUnload");
            cargo.pending = cargo.automatic && entry.getBoolean("DeliveryPending");
            cargo.fluids.load(entry.getCompoundTag("Fluids"));
            holds.put(site, cargo);
        }
        int target = tag.getInteger("Target");
        destination = target > 0 && target < sites.size() ? sites.get(target) : null;
        countdown = destination == null ? 0 : Math.max(0, Math.min(200, tag.getInteger("Countdown")));
        sailing = destination == null ? 0 : Math.max(0, Math.min(680, tag.getInteger("Sailing")));
        recovery = Math.max(0, Math.min(CHARGE - 1, tag.getInteger("Recovery")));
        reserve = tag.hasKey("Reserve") ? Math.max(0, Math.min(3, tag.getInteger("Reserve"))) : 3;
        bill.load(tag.getCompoundTag("Delivered"));
        orbit = tag.getInteger("Orbit");
        installed = tag.getBoolean("Installed");
        publicGrid = tag.getBoolean("PublicGrid");
        construction = tag.getString("Construction");
        // The orbit is reserved only after the whole bill was paid.
        if (installed || !construction.isEmpty()) bill.settle();
        paused = orbit != 0 && !installed && construction.isEmpty();
        changed = true;
    }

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
        site.assignNumber(current.sites);
        current.sites.add(site);
        current.holds.put(site, current.new Hold(site));
        current.dirty();
    }

    static void rename(EntityPlayerMP player, int window, String value) {
        if (current == null || !(player.openContainer instanceof BuildMenu)) return;
        BuildMenu menu = (BuildMenu)player.openContainer;
        if (menu.windowId != window || !menu.canInteractWith(player)) return;
        for (LiftSite site : current.sites) {
            if (site.dimension != player.dimension || !site.terminal().equals(menu.terminal())) continue;
            String name = value.trim();
            String problem = site.validateName(name, current.sites);
            if (problem != null) { LiftSite.tell(player, problem); return; }
            site.alias = name;
            current.dirty();
            return;
        }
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

    private static Hold atPort(World world, BlockPos pos) {
        StationProject project = current;
        if (project == null || !project.installed || project.paused || project.sites.isEmpty()
                || !(world instanceof WorldServer) || !world.isBlockLoaded(pos)
                || world.getBlockState(pos).getBlock() != LiftBlocks.freight) return null;
        int dim = world.provider.getDimension();
        LiftSite docked = project.sites.get(0);
        if (dim == project.orbit) {
            return LiftSite.ORBIT_FREIGHT.equals(pos) && OrbitalLift.parked(dim)
                    ? project.holds.get(docked) : null;
        }
        for (LiftSite site : project.sites) {
            if (site.dimension != dim || !site.freight().equals(pos)) continue;
            return site != docked || OrbitalLift.parked(dim) ? project.holds.get(site) : null;
        }
        return null;
    }

    static IItemHandler hold(World world, BlockPos pos) {
        Hold cargo = atPort(world, pos);
        return cargo == null ? null : cargo.handler;
    }

    static FreightTanks fluids(World world, BlockPos pos) {
        Hold cargo = atPort(world, pos);
        return cargo == null ? null : cargo.fluids;
    }

    /** The hold of the docked elevator for the station displays: one bit a slot, and the four tanks. */
    static byte[] manifest(StationReadings.Tank[] tanks) {
        if (current == null || !current.installed || current.sites.isEmpty()) return null;
        Hold cargo = current.holds.get(current.sites.get(0));
        if (cargo == null) return null;
        byte[] used = new byte[(CAPACITY + 7) / 8];
        for (int i = 0; i < CAPACITY; i++)
            if (!cargo.getStackInSlot(i).isEmpty()) used[i >> 3] |= 1 << (i & 7);
        for (int i = 0; i < tanks.length; i++) StationReadings.describe(tanks[i], cargo.fluids.tanks[i].getFluid());
        return used;
    }

    static void sendFreight(WorldServer world, BlockPos pos, EntityPlayerMP player) {
        Hold cargo = atPort(world, pos);
        if (cargo == null || player != null && !cargo.isUsableByPlayer(player)) return;
        if (dispatching() || cargo.site != current.sites.get(0)) {
            if (player != null) LiftSite.tell(player, dispatching() ? "换泊中" : "本站未对接");
            return;
        }
        OrbitalLift.sendFreight(world, player);
        if (!OrbitalLift.parked(world.provider.getDimension())) {
            cargo.pending = cargo.automatic && world.provider.getDimension() != current.orbit;
            cargo.markDirty();
        }
    }

    static boolean supportsGrid() {
        return !StationPreview.constructing() || current != null && current.publicGrid;
    }

    static boolean automatic(InventoryBasic inventory) {
        return inventory instanceof Hold && ((Hold)inventory).automatic;
    }

    static void toggleAutomatic(InventoryBasic inventory) {
        if (!supportsGrid() || !(inventory instanceof Hold)) return;
        Hold hold = (Hold)inventory;
        hold.automatic = !hold.automatic;
        if (!hold.automatic) hold.pending = false;
        hold.markDirty();
    }

    static void cancelDelivery(LiftSite site) {
        Hold cargo = current == null ? null : current.holds.get(site);
        if (cargo != null && cargo.pending) {
            cargo.pending = false;
            cargo.markDirty();
        }
    }

    static boolean delivering(WorldServer w) {
        return current != null && current.installed && !current.paused && !dispatching()
                && !current.sites.isEmpty() && current.orbit == w.provider.getDimension()
                && OrbitalLift.parked(current.orbit) && current.holds.get(current.sites.get(0)).pending;
    }

    // Unattended upward trips only. Never consume a passenger's return supplies.
    static void transfer(WorldServer w) {
        if (!delivering(w)) return;
        Hold hold = atPort(w, LiftSite.ORBIT_FREIGHT);
        if (hold == null) return;
        TileEntity intake = StationNetwork.intake(w);
        IItemHandler target = intake == null ? null : intake.getCapability(
                net.minecraftforge.items.CapabilityItemHandler.ITEM_HANDLER_CAPABILITY, net.minecraft.util.EnumFacing.SOUTH);
        if (target != null && !hold.isEmpty()) {
            for (int n = 0; n < CAPACITY; n++) {
                int slot = hold.cursor++ % CAPACITY;
                ItemStack stack = hold.getStackInSlot(slot);
                if (stack.isEmpty()) continue;
                int left = net.minecraftforge.items.ItemHandlerHelper.insertItemStacked(target, stack.copy(), false).getCount();
                if (left < stack.getCount()) {
                    hold.decrStackSize(slot, stack.getCount() - left);
                    intake.markDirty();
                    hold.markDirty();
                }
                break;
            }
            hold.cursor %= CAPACITY;
        }
        boolean liquid = false;
        for (int i = 0; i < FreightTanks.COUNT; i++) {
            net.minecraftforge.fluids.FluidTank tank = hold.fluids.tanks[i];
            if (tank.getFluidAmount() == 0) continue;
            liquid = true;
            BlockPos pos = new BlockPos(i < 2 ? i - 4 : i + 1, 126, -8);
            if (!w.isBlockLoaded(pos)) continue;
            TileEntity to = w.getTileEntity(pos);
            if (!(to instanceof micdoodle8.mods.galacticraft.core.tile.TileEntityFluidTank)
                    || !StationServices.original(to)) continue;
            int sent = ((micdoodle8.mods.galacticraft.core.tile.TileEntityFluidTank)to).fill(
                    net.minecraft.util.EnumFacing.UP, tank.drain(1000, false), true);
            if (sent > 0) { tank.drain(sent, true); to.markDirty(); }
        }
        if (liquid || !hold.isEmpty() || target == null || w.getTotalWorldTime() % 40 != 0) return;
        // A full network can leave the final stack buffered in the intake.
        for (int i = 0; i < target.getSlots(); i++)
            if (!target.getStackInSlot(i).isEmpty()) return;
        sendFreight(w, LiftSite.ORBIT_FREIGHT, null);
    }

    static final BlockPos RECEIVER = new BlockPos(0, 127, -8);

    // Explicit one-way unload. Returning cargo stays in the car until someone requests a transfer.
    static void unload(EntityPlayerMP player, BlockPos pos) {
        WorldServer world = player.getServerWorld();
        Hold cargo = atPort(world, pos);
        if (!LiftSite.ORBIT_FREIGHT.equals(pos) || !StationAir.station(world)
                || cargo == null || !cargo.isUsableByPlayer(player)) {
            LiftSite.tell(player, "货舱未停靠");
            return;
        }
        TileEntity tile = world.isBlockLoaded(RECEIVER)
                ? world.getTileEntity(RECEIVER) : null;
        if (!(tile instanceof TileEntityCargoUnloader)
                || tile.isInvalid() || !StationServices.original(tile)) {
            LiftSite.tell(player, "接收间未连接");
            return;
        }
        int moved = unloadInto(cargo, (TileEntityCargoUnloader)tile);
        if (moved > 0) LiftSite.tell(player, "北厅转运  ·  " + moved);
        else LiftSite.tell(player, cargo.isEmpty() ? "货舱已空" : "接收间已满");
    }

    private static int unloadInto(Hold cargo, TileEntityCargoUnloader receiver) {
        // Slot zero belongs to GC's battery. Its addCargo mutates even simulated
        // input on partial merges, so use a copy and account for each accepted slot.
        InvWrapper target = new InvWrapper(receiver);
        int moved = 0;
        for (int i = 0; i < cargo.getSizeInventory(); ++i) {
            ItemStack stack = cargo.getStackInSlot(i);
            if (stack.isEmpty()) continue;
            for (int j = 1; j < target.getSlots() && !stack.isEmpty(); ++j) {
                int before = stack.getCount();
                ItemStack left = target.insertItem(j, stack.copy(), false);
                int accepted = before - left.getCount();
                if (accepted <= 0) continue;
                cargo.decrStackSize(i, accepted);
                moved += accepted;
                stack = cargo.getStackInSlot(i);
            }
        }
        if (moved > 0) {
            cargo.markDirty();
            receiver.markDirty();
        }
        return moved;
    }

    static void openFreight(EntityPlayerMP p, BlockPos pos) {
        if (freightAt(p, pos) != null)
            p.openGui(StationPreview.instance, FreightMenu.ID, p.world, pos.getX(), pos.getY(), pos.getZ());
        else LiftSite.tell(p, "货舱未停靠");
    }

    static InventoryBasic freightAt(EntityPlayer p, BlockPos pos) {
        Hold cargo = atPort(p.world, pos);
        return cargo != null && cargo.isUsableByPlayer(p) ? cargo : null;
    }

    private void sync(EntityPlayerMP player, int accepted) {
        LiftLink.project(player, sites, bill.amounts, installed, paused, accepted, sites.indexOf(destination), countdown, sailing, reserve, traffic.flights());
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
        MinecraftServer server = FMLCommonHandler.instance().getMinecraftServerInstance();
        current.navigate(server);
        // An empty orbit may have unloaded during the trip or a server restart.
        if (server.getTickCounter() % 20 == 0 && current.publicGrid && current.installed && !current.paused
                && !current.sites.isEmpty() && current.holds.get(current.sites.get(0)).pending
                && OrbitalLift.parked(current.orbit) && !dispatching()
                && net.minecraftforge.common.DimensionManager.getWorld(current.orbit) == null) {
            WorldServer station = server.getWorld(current.orbit);
            if (station != null && StationAir.station(station)) StationNetwork.tick(station, true);
        }
        if (!current.changed && current.startAfter == 0) return;
        List<EntityPlayerMP> players = server.getPlayerList().getPlayers();
        if (current.changed) {
            current.changed = false;
            for (EntityPlayerMP p : players) current.sync(p, -1);
            if (!current.installed && !current.paused && current.bill.complete()) current.startAfter = 25;
        }
        if (current.startAfter > 0 && !players.isEmpty() && --current.startAfter == 0) {
            if (current.orbit != 0) {
                current.assemble(server, null);
                return;
            }
            for (EntityPlayerMP player : players) {
                if (player.isSpectator() || !player.isEntityAlive()
                        || GCPlayerStats.get(player).getSpaceStationDimensionData().containsKey(0)) continue;
                current.assemble(server, player);
                return;
            }
            // Do not replace a legacy owner's Earth station, or permanently
            // suspend a completed project just because that player joined first.
            current.startAfter = 100;
        }
    }

    // A reserved orbit is private to construction until all template chunks are durable.
    @SubscribeEvent public static void entering(net.minecraftforge.event.entity.EntityTravelToDimensionEvent e) {
        if (current != null && !current.installed && !current.construction.isEmpty()
                && e.getDimension() == current.orbit && !e.getEntity().world.isRemote) e.setCanceled(true);
    }

    private void assemble(MinecraftServer server, EntityPlayerMP player) {
        if (installed || paused || sites.isEmpty() || !bill.complete()) return;
        try {
            LiftSite first = sites.get(0);
            WorldServer earth = server.getWorld(0);
            WorldServer station;
            if (orbit == 0) {
                if (player == null || GCPlayerStats.get(player).getSpaceStationDimensionData().containsKey(0))
                    throw new IOException("Refusing to change an existing GC station");
                station = StationPreview.newOrbit(earth, player);
                orbit = station.provider.getDimension();
                StationOrbit reservation = StationOrbit.data(station);
                if (orbit == 0 || reservation.built || !reservation.construction.isEmpty())
                    throw new IOException("Orbit already reserved");
                construction = java.util.UUID.randomUUID().toString();
                reservation.construction = construction;
                reservation.markDirty();
                station.getPerWorldStorage().saveAllData();
                markDirty();
                server.getPlayerList().saveAllPlayerData();
                server.saveAllWorlds(true);
            } else {
                if (!net.minecraftforge.common.DimensionManager.isDimensionRegistered(orbit))
                    throw new IOException("Missing reserved orbit " + orbit);
                station = server.getWorld(orbit);
            }
            if (station == null || station.provider.getDimension() != orbit
                    || !(station.provider instanceof micdoodle8.mods.galacticraft.core.dimension.WorldProviderOverworldOrbit)
                    || !station.playerEntities.isEmpty() || station.disableLevelSaving)
                throw new IOException("Unsafe construction world " + orbit);
            StationOrbit reservation = StationOrbit.data(station);
            if (construction.isEmpty() || !construction.equals(reservation.construction))
                throw new IOException("Unverified construction reservation " + orbit);
            if (!reservation.built) {
                StationPlan plan = new StationPlan(StationProject.class.getResourceAsStream("/station.orb"));
                LogManager.getLogger(StationPreview.ID).info("Constructed orbit {}: {}", orbit, StationPreview.installOrbit(plan, station));
                station.setBlockState(LiftSite.ORBIT_FREIGHT, LiftBlocks.freight.getDefaultState(), 2);
                StationOrbit.dock(station, first);
                // Persist chunks before advancing either ledger. A restart after this
                // checkpoint only reconnects the lift, never rewrites completed rooms.
                if (!station.getChunkProvider().saveChunks(true))
                    throw new IOException("Incomplete orbit save " + orbit);
                station.getChunkProvider().flushToDisk();
                publicGrid = true;
                reservation.built = true;
                reservation.markDirty();
                station.getPerWorldStorage().saveAllData();
            }
            OrbitalLift.connect(earth, orbit, first);
            installed = true;
            construction = "";
            dirty();
            server.saveAllWorlds(true);
        } catch (IOException | RuntimeException ex) {
            paused = true;
            dirty();
            LogManager.getLogger(StationPreview.ID).error("Construction suspended; keeping ledger and orbit", ex);
        }
    }
}
