package newearth.preview;

import galaxyspace.systems.SolarSystem.planets.overworld.tile.TileEntityHydroponicBase;
import java.util.Collection;
import java.util.HashMap;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.NoSuchElementException;
import java.util.Set;
import java.util.concurrent.locks.LockSupport;
import micdoodle8.mods.galacticraft.api.vector.BlockVec3;
import micdoodle8.mods.galacticraft.core.GCBlocks;
import micdoodle8.mods.galacticraft.core.dimension.WorldProviderOverworldOrbit;
import micdoodle8.mods.galacticraft.core.energy.tile.EnergyStorageTile;
import micdoodle8.mods.galacticraft.core.tile.TileEntityArclamp;
import micdoodle8.mods.galacticraft.core.tile.TileEntityOxygen;
import micdoodle8.mods.galacticraft.core.util.GCCoreUtil;
import micdoodle8.mods.galacticraft.core.util.RedstoneUtil;
import micdoodle8.mods.galacticraft.planets.asteroids.dimension.ShortRangeTelepadHandler;
import micdoodle8.mods.galacticraft.planets.asteroids.tile.TileEntityShortRangeTelepad;
import net.minecraft.block.Block;
import net.minecraft.block.state.IBlockState;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.entity.player.EntityPlayerMP;
import net.minecraft.init.Blocks;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.tileentity.TileEntity;
import net.minecraft.util.EnumFacing;
import net.minecraft.util.math.AxisAlignedBB;
import net.minecraft.util.math.BlockPos;
import net.minecraft.world.EnumSkyBlock;
import net.minecraft.world.World;
import net.minecraft.world.WorldServer;
import net.minecraft.world.chunk.Chunk;
import net.minecraft.world.chunk.storage.ExtendedBlockStorage;
import net.minecraftforge.energy.CapabilityEnergy;
import net.minecraftforge.energy.IEnergyStorage;
import micdoodle8.mods.galacticraft.core.tile.TileEntityFluidTank;
import micdoodle8.mods.galacticraft.core.wrappers.IFluidHandlerWrapper;
import net.minecraftforge.fluids.FluidRegistry;
import net.minecraftforge.fluids.FluidStack;
import newearth.outpost.PowerPanel;

/**
 * Local public supply for the disposable world. The marker belongs to an original
 * fixture at its installed position. No inventory slot contains a creative item.
 * Only loaded, original equipment receives service. A successful pad transfer
 * can additionally load the single chunk containing its exit aisle.
 */
public final class StationServices {
    private static final String MARKER = "NewEarthPreviewSocket";
    private static final int POWER = 1, OXYGEN = 2, PANEL = 4, WATER = 8, TAP = 16, FUEL = 32;
    private static final int SEND_BUDGET = 72;
    private static int remainingSend = SEND_BUDGET;

    private static final Map<EntityPlayerMP, BlockPos> arrivals = new HashMap<>();
    static final LampQueue clientLights = new LampQueue(), serverLights = new LampQueue();

    private StationServices() {}

    public static boolean cabinAir(World world, AxisAlignedBB bounds) {
        if (!StationPreview.constructing() || world == null || bounds == null) return false;
        if (OrbitalLift.enclosed(world, bounds)) return true;
        if (!StationAir.station(world)) return false;
        // GC and EP query either a rider's head or their full body. Never pressurise the wings.
        for (net.minecraft.entity.player.EntityPlayer rider : world.playerEntities) {
            if (rider.getRidingEntity() instanceof newearth.scout.Rover
                    && ((newearth.scout.Rover)rider.getRidingEntity()).aircraft()
                    && rider.getEntityBoundingBox().intersects(bounds)) return true;
        }
        return false;
    }

    static void stop() {
        StationNetwork.close();
        arrivals.clear();
        serverLights.clear();
    }

    // A teleport can find hundreds of chunks already loaded on the integrated
    // server. Charge for the packet and the populated sections the client must
    // decode. A deferred entry stays on PlayerChunkMap's own pending list.
    public static boolean readyToSend(Chunk chunk) {
        if (!chunk.isPopulated()) return false;
        if (!StationPreview.running()) return true;
        World world = chunk.getWorld();
        if (!(world instanceof WorldServer) || !(world.provider instanceof WorldProviderOverworldOrbit)
                || world.playerEntities.size() != 1 || !world.getMinecraftServer().isSinglePlayer()) return true;
        if (remainingSend <= 0) {
            EntityPlayer player = world.playerEntities.get(0);
            int x = (int) Math.floor(player.posX) >> 4;
            int z = (int) Math.floor(player.posZ) >> 4;
            if (Math.abs(chunk.x - x) > 1 || Math.abs(chunk.z - z) > 1) return false;
        }
        --remainingSend;
        for (ExtendedBlockStorage section : chunk.getBlockStorageArray())
            if (section != null && !section.isEmpty()) --remainingSend;
        return true;
    }

    // Never block the client, server or an unrelated dimension. The queue has
    // already released its lock and retained the original update timestamp.
    public static void idleLod(boolean noPreUpdates) {
        if (noPreUpdates && StationPreview.running()
                && Thread.currentThread().getName().startsWith("DH-Chunk Update Queue [Space Station:"))
            LockSupport.parkNanos(1_000_000L);
    }

    private static boolean stationLamp(TileEntityArclamp lamp) {
        return StationAir.station(lamp.getWorld())
                && Math.abs(lamp.getPos().getX() >> 4) <= 29 && Math.abs(lamp.getPos().getZ() >> 4) <= 29;
    }

    // Keep the ordinary immutable BlockPos that World.getLightFor receives.
    // No list or unused neighbours are needed when the light search exits early.
    public static Iterator<BlockPos> lightSides(BlockPos center, TileEntityArclamp lamp) {
        if (!stationLamp(lamp)) return GCCoreUtil.getPositionsAdjoining(center).iterator();
        return new Iterator<BlockPos>() {
            private int side = center.getY() > 0 ? 0 : 1;

            public boolean hasNext() { return side < 6; }

            public BlockPos next() {
                if (!hasNext()) throw new NoSuchElementException();
                // GC order is down, up, north, south, west, east, clipped at build height.
                EnumFacing face = EnumFacing.byIndex(side++);
                if (side == 1 && center.getY() >= 255) ++side;
                return center.offset(face);
            }
        };
    }

    // GC uses a bedrock sentinel for an unloaded chunk. A lamp should neither
    // pass through it nor light the vacuum in front of it as if it were a wall.
    // A real bedrock block in a loaded chunk still receives normal lighting.
    public static IBlockState lampNeighbour(BlockVec3 pos, World world, TileEntityArclamp lamp) {
        IBlockState state = pos.getBlockStateSafe_noChunkLoad(world);
        if (state == Blocks.BEDROCK.getDefaultState() && stationLamp(lamp)
                && !world.isBlockLoaded(pos.toBlockPos(), false)) return null;
        return state;
    }

    // GC has already verified breathable air at the destination. Preserve
    // cabin heat at the point of the replacement, including on lamp removal.
    public static IBlockState lampAir(Block air, TileEntityArclamp lamp) {
        return stationLamp(lamp) ? air.getStateFromMeta(1) : air.getDefaultState();
    }

    // GC subtracts a LinkedList of lit cells from a HashSet of old cells.
    // AbstractSet.removeAll can search the whole list once per old cell.
    public static boolean removeLit(Set<?> previous, Collection<?> lit, TileEntityArclamp lamp) {
        if (!stationLamp(lamp)) return previous.removeAll(lit);
        boolean changed = false;
        for (Object pos : lit) changed |= previous.remove(pos);
        // GC subtracts from a working copy. Keep ownership of cells in missing
        // chunks until the next complete trace can tell whether they went dark.
        World world = lamp.getWorld();
        if (world.isRemote && !previous.isEmpty())
            changed |= previous.removeIf(p -> p instanceof BlockVec3
                    && !world.isBlockLoaded(((BlockVec3) p).toBlockPos(), false));
        return changed;
    }

    // A chunk may already contain the correct facing and light. A matching
    // reply must not darken every cell just to light it again on the next tick.
    public static boolean syncFacing(TileEntityArclamp lamp, int facing) {
        boolean turn = lamp.facing != facing;
        lamp.facing = facing;
        return turn || lamp.getWorld() == null || !lamp.getWorld().isRemote || !stationLamp(lamp);
    }

    // Rotation, power-off and removal bypass the normal cone comparison.
    // Light written to a missing client chunk cannot stick. Seeding propagation
    // there can revisit the same boundary until GC fills its entire work list.
    public static int restoreLight(TileEntityArclamp lamp, EnumSkyBlock type, BlockPos pos, int count) {
        World world = lamp.getWorld();
        if (world.isRemote && stationLamp(lamp) && !world.isBlockLoaded(pos, false)) return count;
        return lamp.checkLightPartA(type, pos, count);
    }

    // The server sends chunk lighting before GC replies with the lamp head
    // direction. Let the reply arrive before tracing the cone on the client.
    // A fresh request from the same tile uses its latest direction on dispatch.
    public static void requestLight(TileEntityArclamp lamp) {
        World w = lamp.getWorld();
        if (!stationLamp(lamp)) {
            lamp.lightArea();
            return;
        }
        LampQueue queue = w.isRemote ? clientLights : serverLights;
        queue.enqueue(lamp, w.isRemote ? 2 : 0);
    }

    /** One queue per logical thread. Never tick a tile after a teleport unloaded
     * it, and never keep a chunk loaded for a pending lighting pass. */
    static final class LampQueue {
        private static final int LAMP_REACH = 4 + 14;
        private static final int LOCAL_RANGE = 48;
        private static final int MAX_EDGE_DELAY = 60;
        private final Map<TileEntityArclamp, Long> pending = new LinkedHashMap<>();
        private long tick;

        private void enqueue(TileEntityArclamp lamp, int delay) {
            pending.putIfAbsent(lamp, tick + delay);
        }

        void clear() {
            pending.clear();
        }

        // GC starts up to four blocks in front of the head and walks another
        // fourteen. It treats an unloaded neighbour as bedrock. At the edge of
        // the view this would light a fictitious wall, then darken it again
        // on the next pass. Keep the received light while that edge moves.
        private boolean ready(World world, BlockPos pos) {
            if (world.isAreaLoaded(pos, LAMP_REACH, false)) return true;
            // Small view distances and local wrench/redstone edits must work
            // even when the entire cone cannot fit in the loaded area.
            for (EntityPlayer player : world.playerEntities) {
                if (Math.abs(player.posX - pos.getX()) < LOCAL_RANGE
                        && Math.abs(player.posZ - pos.getZ()) < LOCAL_RANGE)
                    return true;
            }
            return false;
        }

        void drain(World world) {
            if (pending.isEmpty()) return;
            ++tick;
            long start = System.nanoTime();
            long budget = world.isRemote ? 2_000_000L : 4_000_000L;
            Iterator<Map.Entry<TileEntityArclamp, Long>> work = pending.entrySet().iterator();
            while (work.hasNext()) {
                Map.Entry<TileEntityArclamp, Long> entry = work.next();
                if (entry.getValue() >= tick) break;
                TileEntityArclamp lamp = entry.getKey();
                BlockPos pos = lamp.getPos();
                if (lamp.getWorld() != world || lamp.isInvalid() || !world.isBlockLoaded(pos, false)) {
                    work.remove();
                    continue;
                }
                // Don't indefinitely defer a remotely switched lamp if the
                // player stops with its cone straddling the loaded boundary.
                if (tick - entry.getValue() <= MAX_EDGE_DELAY && !ready(world, pos)) continue;
                work.remove();
                if (world.getTileEntity(pos) != lamp || RedstoneUtil.isBlockReceivingRedstone(world, pos)) continue;
                lamp.lightArea();
                if (System.nanoTime() - start >= budget) break;
            }
        }
    }

    static void connect(TileEntity tile) {
        String name = tile.getBlockType().getRegistryName().toString();
        int mode = 0;
        switch (name) {
            case "extraplanets:advanced_oxygen_compressor":
                if (tile.getBlockMetadata() < 4) mode = OXYGEN;
                mode |= POWER;
                break;
            case "galaxyspace:oxygen_storage_module_1":
                mode = POWER | OXYGEN;
                break;
            case "galacticraftcore:fluid_tank":
                BlockPos p = tile.getPos();
                if (p.getX() == -181 && p.getY() == 146 && (p.getZ() == -34 || p.getZ() == -26)) mode = TAP;
                if (Math.abs(p.getX()) == 38 && p.getY() == 145 && p.getZ() == 323) mode = FUEL;
                break;
            case "newearth:power_panel":
                mode = PANEL;
                break;
            case "galaxyspace:hydroponic_base":
                mode = POWER | WATER;
                break;
            case "galaxyspace:gravitation_module":
                if (tile.getPos().getX() > 0
                        && tile instanceof micdoodle8.mods.galacticraft.core.energy.tile.TileBaseElectricBlock)
                    ((micdoodle8.mods.galacticraft.core.energy.tile.TileBaseElectricBlock)tile).setDisabled(0, true);
                mode = POWER;
                break;
            case "galacticraftplanets:telepad_short":
            case "extraplanets:vehicle_charger":
            case "extraplanets:advanced_refinery":
            case "extraplanets:advanced_fuel_loader":
            case "extraplanets:basic_purifier":
            case "galaxyspace:adv_circuit_fabricator":
            case "galaxyspace:assembly_machine":
            case "galaxyspace:universal_recycler":
            case "galaxyspace:liquid_separator":
            case "galaxyspace:modern_storage_module":
            case "galacticraftcore:machine_tiered":
            case "galacticraftcore:cargo":
            case "galacticraftcore:machine4":
            case "galacticraftplanets:mars_machine_t2":
                mode = POWER;
                break;
            default:
                return;
        }
        NBTTagCompound data = tile.getTileData();
        data.setLong(MARKER, tile.getPos().toLong());
        data.setInteger(MARKER + "Mode", mode);
        tile.markDirty();
    }

    static boolean original(TileEntity tile) {
        NBTTagCompound data = tile.getTileData();
        return data.hasKey(MARKER) && tile.getPos().toLong() == data.getLong(MARKER);
    }

    // GC handles charge, addresses and the entire transfer. Its arrival packet can
    // leave a player overlapping the upper fake block of a pad in zero gravity.
    private static void boarding(WorldServer world, TileEntityShortRangeTelepad pad) {
        if (!pad.teleporting || pad.teleportTime != TileEntityShortRangeTelepad.MAX_TELEPORT_TIME - 1) return;
        ShortRangeTelepadHandler.TelepadEntry target =
                ShortRangeTelepadHandler.getLocationFromAddress(pad.targetAddress);
        if (target == null || target.dimensionID != world.provider.getDimension()) return;
        BlockPos dest = new BlockPos(target.position.x, target.position.y, target.position.z);
        if (dest.equals(pad.getPos()) || !StationPlan.Directory.arrivals.containsKey(dest)) return;
        AxisAlignedBB area = new AxisAlignedBB(pad.getPos()).expand(0, 1, 0);
        for (EntityPlayerMP passenger : world.getEntitiesWithinAABB(EntityPlayerMP.class, area))
            arrivals.put(passenger, dest);
    }

    private static void disembark(EntityPlayerMP passenger, BlockPos dest) {
        WorldServer world = passenger.getServerWorld();
        if (!passenger.isEntityAlive() || passenger.getDistanceSq(dest) > 10 || !world.isBlockLoaded(dest)) return;
        TileEntity tile = world.getTileEntity(dest);
        if (!(tile instanceof TileEntityShortRangeTelepad) || !original(tile)) return;
        // GC loads the pad, but the first step may cross into the next chunk.
        // Read that existing aisle only on a confirmed arrival. A delay here
        // lets zero-g collisions lift the passenger on top of the pad.
        float yaw = StationPlan.Directory.arrivals.get(dest);
        BlockPos aisle = dest.offset(EnumFacing.fromAngle(yaw), 3);
        if (!world.isBlockLoaded(aisle))
            world.getChunkProvider().loadChunk(aisle.getX() >> 4, aisle.getZ() >> 4);
        BlockPos out = landing(world, passenger, dest);
        if (out == null) return;
        int dx = out.getX() - dest.getX(), dz = out.getZ() - dest.getZ();
        EnumFacing side = EnumFacing.getFacingFromVector(dx, 0, dz);
        if (side != EnumFacing.fromAngle(yaw)) yaw = side.getHorizontalAngle();
        passenger.connection.setPlayerLocation(out.getX() + .5, out.getY(), out.getZ() + .5, yaw, yaw % 90 == 0 ? 0 : -5);
    }

    static BlockPos landing(WorldServer world, EntityPlayer passenger, BlockPos pad) {
        Integer yaw = StationPlan.Directory.arrivals.get(pad);
        if (yaw == null) return null;
        EnumFacing front = EnumFacing.fromAngle(yaw);
        BlockPos spare = null;
        for (EnumFacing side : new EnumFacing[]{front, front.rotateY(), front.rotateYCCW(), front.getOpposite()}) {
            BlockPos center = pad.offset(side, 2);
            for (int offset : new int[]{0, 1, -1}) {
                BlockPos out = center.offset(side.rotateY(), offset);
                if (!clear(world, passenger, out)) continue;
                if (clear(world, passenger, out.offset(side))) return out;
                if (spare == null) spare = out;
            }
        }
        return spare;
    }

    private static boolean clear(WorldServer world, EntityPlayer passenger, BlockPos pos) {
        if (!world.isBlockLoaded(pos)) return false;
        // GS glass is a walkable full block but cannot support an attachment.
        // Test the player's actual footprint, not Forge's solid-side flag.
        BlockPos below = pos.down();
        AxisAlignedBB floor = world.getBlockState(below).getCollisionBoundingBox(world, below);
        if (floor == null || floor.maxY != 1 || floor.minX > .2 || floor.maxX < .8
                || floor.minZ > .2 || floor.maxZ < .8) return false;
        AxisAlignedBB space = new AxisAlignedBB(pos).expand(0, 1, 0).shrink(.05);
        return world.getCollisionBoxes(passenger, space).isEmpty()
                && world.getEntitiesWithinAABBExcludingEntity(passenger, space).isEmpty();
    }

    /**
     * Arc lamps replace GC air with its default (unheated) bright variant and use
     * the same default when switched off. Keep the cabin climate when that happens.
     * Restore missing air only within the delivered volume. Other vacuum stays vacuum.
     * Stagger the sweep across resident sections without loading any more chunks.
     * Lamps already keep the heat, so only the surroundings of a player need the quick round.
     */
    static void maintainClimate(World world) {
        if (!StationAir.station(world)) return;
        // GC runs the lamp on both sides. Full-section resends for large groups
        // of air updates would replace the client's machine data, including
        // lamp head rotation. As with GC, update local air independently.
        long time = world.getTotalWorldTime();
        if (world instanceof WorldServer) {
            // Calling getLoadedChunk server-side would cancel pending unloads.
            for (Chunk chunk : ((WorldServer) world).getChunkProvider().getLoadedChunks()) {
                if (Math.abs(chunk.x) <= 29 && Math.abs(chunk.z) <= 29 && due(world, chunk.x, chunk.z, time))
                    heat(chunk, true);
            }
        } else if (world.isRemote) {
            for (int cx = -29; cx <= 29; cx++) {
                for (int cz = -29; cz <= 29; cz++) {
                    if (!due(world, cx, cz, time)) continue;
                    Chunk chunk = world.getChunkProvider().getLoadedChunk(cx, cz);
                    if (chunk != null) heat(chunk, false);
                }
            }
        }
    }

    /** Every 32 ticks within two chunks of a player, every 256 elsewhere. */
    private static boolean due(World world, int cx, int cz, long time) {
        int turn = cx * 7 + cz * 13 - (int) (time & 255);
        if ((turn & 31) != 0) return false;
        if ((turn & 255) == 0) return true;
        for (EntityPlayer player : world.playerEntities)
            if (Math.abs(((int) Math.floor(player.posX) >> 4) - cx) <= 2
                    && Math.abs(((int) Math.floor(player.posZ) >> 4) - cz) <= 2) return true;
        return false;
    }

    static void heat(Chunk chunk, boolean save) {
        if (!StationAir.station(chunk.getWorld())) return;
        java.util.BitSet[] volume = StationAir.column(chunk.x, chunk.z);
        if (volume == null) return;
        IBlockState cool = GCBlocks.breatheableAir.getDefaultState();
        IBlockState lit = GCBlocks.brightBreatheableAir.getDefaultState();
        IBlockState warm = GCBlocks.breatheableAir.getStateFromMeta(1);
        IBlockState bright = GCBlocks.brightBreatheableAir.getStateFromMeta(1);
        ExtendedBlockStorage[] sections = chunk.getBlockStorageArray();
        boolean changed = false;
        for (int s = 0; s < volume.length; s++) {
            if (volume[s] == null) continue;
            ExtendedBlockStorage section = sections[s];
            if (section == null) continue;
            for (int i = volume[s].nextSetBit(0); i >= 0; i = volume[s].nextSetBit(i + 1)) {
                int x = i & 15, z = i >> 4 & 15, y = i >> 8;
                IBlockState old = section.get(x, y, z);
                // Do not overwrite machinery, glass, fluid or the oxygen system outside the mask.
                if (old != lit && old != cool && old.getBlock() != Blocks.AIR
                        && old.getBlock() != GCBlocks.brightAir) continue;
                section.set(x, y, z, old == lit || old.getBlock() == GCBlocks.brightAir ? bright : warm);
                changed = true;
            }
        }
        if (changed && save) chunk.markDirty();
    }

    private static void serviceTank(WorldServer world, TileEntityFluidTank tank, int mode) {
        if (mode == TAP) {
            if (tank.fluidTank.getFluidAmount() < 16000 && tank.fill(EnumFacing.UP,
                    new FluidStack(FluidRegistry.WATER, 100), true) > 0) tank.markDirty();
            return;
        }
        if (mode != FUEL || tank.fluidTank.getFluidAmount() == 0) return;
        BlockPos pos = tank.getPos().north();
        if (!world.isBlockLoaded(pos)) return;
        TileEntity loader = world.getTileEntity(pos);
        if (!(loader instanceof IFluidHandlerWrapper) || !original(loader)
                || !"extraplanets:advanced_fuel_loader".equals(loader.getBlockType().getRegistryName().toString())) return;
        FluidStack offer = tank.fluidTank.drain(100, false);
        if (offer == null) return;
        // EP checks its configured input side, fuel type and remaining capacity.
        for (EnumFacing side : EnumFacing.VALUES) {
            int sent = ((IFluidHandlerWrapper)loader).fill(side, offer, true);
            if (sent <= 0) continue;
            tank.fluidTank.drain(sent, true);
            tank.markDirty();
            loader.markDirty();
            break;
        }
    }

    public static void tick(WorldServer world, boolean before) {
        if (!StationAir.station(world)) return;
        if (!before) {
            serverLights.drain(world);
            StationOrbit.update(world);
            LiftLink.instruments(world);
            maintainClimate(world);
            arrivals.forEach(StationServices::disembark);
            arrivals.clear();
            return;
        }
        boolean delivery = StationProject.delivering(world);
        if (StationProject.supportsGrid() && world.getTotalWorldTime() % 20 == 0) StationNetwork.tick(world, delivery);
        if (delivery && world.getTotalWorldTime() % 4 == 0) StationProject.transfer(world);
        remainingSend = SEND_BUDGET;
        // A capability query may load a neighbouring chunk and register more tiles.
        // Snapshot this tick's list and never ask the world to load a missing chunk.
        for (TileEntity tile : world.loadedTileEntityList.toArray(new TileEntity[0])) {
            if (!(tile instanceof EnergyStorageTile || tile instanceof PowerPanel || tile instanceof TileEntityFluidTank)
                    || tile.isInvalid() || !world.isBlockLoaded(tile.getPos())) continue;
            if (!original(tile) || world.getTileEntity(tile.getPos()) != tile) continue;
            if (tile instanceof TileEntityShortRangeTelepad) boarding(world, (TileEntityShortRangeTelepad) tile);
            int mode = tile.getTileData().getInteger(MARKER + "Mode");
            if (tile instanceof TileEntityFluidTank) {
                if ((world.getTotalWorldTime() & 3) == 0) serviceTank(world, (TileEntityFluidTank)tile, mode);
                continue;
            }
            if ((mode & POWER) != 0 && tile instanceof EnergyStorageTile) {
                EnergyStorageTile unit = (EnergyStorageTile) tile;
                unit.storage.receiveEnergyGC(400, false);
            }
            if ((mode & OXYGEN) != 0 && tile instanceof TileEntityOxygen) {
                TileEntityOxygen gas = (TileEntityOxygen) tile;
                if (gas.getOxygenStored() < gas.getMaxOxygenStored())
                    gas.setOxygenStored(Math.min(gas.getOxygenStored()+24, gas.getMaxOxygenStored()));
            }
            // A running base drinks 1 mB a tick.
            if ((mode & WATER) != 0 && tile instanceof TileEntityHydroponicBase)
                ((TileEntityHydroponicBase) tile).waterTank.fill(new FluidStack(FluidRegistry.WATER, 4), true);
            if ((mode & PANEL) != 0 && tile instanceof PowerPanel) {
                EnumFacing socket = EnumFacing.byHorizontalIndex(tile.getBlockMetadata()).getOpposite();
                IEnergyStorage input = tile.getCapability(CapabilityEnergy.ENERGY, socket);
                if (input != null) input.receiveEnergy(800, false);
            }
        }
    }
}
