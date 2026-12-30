package newearth.preview;

import galaxyspace.systems.SolarSystem.planets.overworld.tile.TileEntityHydroponicBase;
import io.netty.buffer.ByteBuf;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import micdoodle8.mods.galacticraft.api.prefab.entity.EntitySpaceshipBase;
import micdoodle8.mods.galacticraft.api.prefab.entity.EntityTieredRocket;
import micdoodle8.mods.galacticraft.core.energy.tile.EnergyStorageTile;
import micdoodle8.mods.galacticraft.core.tile.TileEntityOxygenStorageModule;
import net.minecraft.block.state.IBlockState;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.tileentity.TileEntity;
import net.minecraft.util.ResourceLocation;
import net.minecraft.util.math.AxisAlignedBB;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.MathHelper;
import net.minecraft.world.WorldServer;
import net.minecraftforge.fluids.FluidStack;
import net.minecraftforge.fml.common.network.ByteBufUtils;
import net.minecraftforge.fml.common.network.simpleimpl.IMessage;
import net.minecraftforge.items.CapabilityItemHandler;
import net.minecraftforge.items.IItemHandler;

/**
 * What the crew can read on the station displays. Every value comes from a machine, an entity or the
 * project ledger. {@link #NONE} means that nothing was there to read, which is not the same as zero.
 * Sampling never loads a chunk.
 */
public final class StationReadings implements IMessage {
    static final byte NONE = -1;
    static final int RACKS = 48, UNITS = 6, STORES = 2, OXYGEN = 6, TRAYS = 8;
    private static final ResourceLocation DRIVE = new ResourceLocation("appliedenergistics2:drive");
    private static final ResourceLocation MONITOR = new ResourceLocation("appliedenergistics2:crafting_monitor");
    private static final int[] TRAY_X = {-51, -43, -34, -26};

    /** One launch silo. */
    static final class Bay {
        static final byte EMPTY = 0, PARKED = 1, COUNTDOWN = 2, FLYING = 3;
        byte phase = NONE;
        int tier, seconds, fuel, tank, height, speed;
    }

    static final class Crew {
        String name;
        int x, y, z;
        boolean outside;
    }

    static final class Tank {
        String fluid = "";
        int amount;
    }

    final Bay west = new Bay(), east = new Bay();
    /** Percentages. */
    final byte[] energy = none(STORES), oxygen = none(OXYGEN), trays = none(TRAYS), water = none(TRAY_X.length);
    /** Storage cells in each ME drive, west column first, bottom row first. */
    final byte[] racks = none(RACKS);
    /** 0 is an unpowered or incomplete crafting CPU, 1 a working one. */
    final byte[] units = none(UNITS);
    /** One bit for each hold slot, null while no hold is docked. */
    byte[] cargo;
    final Tank[] tanks = {new Tank(), new Tank(), new Tank(), new Tank()};
    final List<Crew> crew = new ArrayList<>();
    boolean chartReplaced;

    private static byte[] none(int n) {
        byte[] values = new byte[n];
        Arrays.fill(values, NONE);
        return values;
    }

    /** The average of the machines that answered, or {@link #NONE}. */
    static int average(byte[] values) {
        int sum = 0, n = 0;
        for (byte v : values) if (v != NONE) {
            sum += v;
            n++;
        }
        return n == 0 ? NONE : Math.round(sum / (float)n);
    }

    static int present(byte[] values) {
        int n = 0;
        for (byte v : values) if (v != NONE) n++;
        return n;
    }

    static int sum(byte[] values, int from, int to) {
        int n = 0;
        for (int i = from; i < to; i++) n += Math.max(0, values[i]);
        return n;
    }

    int stowed() {
        int n = 0;
        if (cargo != null) for (byte b : cargo) n += Integer.bitCount(b & 255);
        return n;
    }

    void sample(WorldServer world) {
        chartReplaced = StationOrbit.chartReplaced;
        bay(world, -38, west);
        bay(world, 38, east);
        for (int i = 0; i < STORES; i++) {
            TileEntity te = tile(world, new BlockPos(180, 147, i == 0 ? -36 : -26));
            if (te instanceof EnergyStorageTile)
                energy[i] = percent(((EnergyStorageTile)te).getEnergyStoredGC(), ((EnergyStorageTile)te).getMaxEnergyStoredGC());
        }
        for (int i = 0; i < OXYGEN; i++) {
            TileEntity te = tile(world, new BlockPos(-181, 147, -32 + i));
            if (te instanceof TileEntityOxygenStorageModule)
                oxygen[i] = percent(((TileEntityOxygenStorageModule)te).getOxygenStored(), ((TileEntityOxygenStorageModule)te).getMaxOxygenStored());
        }
        racks(world);
        for (int i = 0; i < UNITS; i++) {
            BlockPos p = new BlockPos(29 + i % 3 * 6, 148, i < 3 ? -179 : -171);
            if (!world.isBlockLoaded(p)) continue;
            IBlockState state = world.getBlockState(p);
            // AE2 UEL BlockCraftingUnit uses the low two bits for powered and formed.
            if (MONITOR.equals(state.getBlock().getRegistryName()))
                units[i] = (byte)((state.getBlock().getMetaFromState(state) & 3) == 3 ? 1 : 0);
        }
        garden(world);
        cargo = StationProject.manifest(tanks);
        for (EntityPlayer p : world.playerEntities) {
            if (p.isSpectator()) continue;
            Crew member = new Crew();
            member.name = p.getName();
            // The plan is coarse. Rounding here keeps a walking crew member from repainting it every time.
            member.x = MathHelper.floor(p.posX) & ~3;
            member.y = MathHelper.floor(p.posY);
            member.z = MathHelper.floor(p.posZ) & ~3;
            member.outside = !StationAir.contains(MathHelper.floor(p.posX), MathHelper.floor(p.posY + .1), MathHelper.floor(p.posZ));
            crew.add(member);
        }
    }

    private static TileEntity tile(WorldServer world, BlockPos p) {
        return world.isBlockLoaded(p) ? world.getTileEntity(p) : null;
    }

    private static byte percent(double value, double capacity) {
        return capacity <= 0 ? NONE : (byte)MathHelper.clamp(Math.round(value * 100 / capacity), 0, 100);
    }

    private void racks(WorldServer world) {
        int i = 0;
        for (int x = -3; x <= 3; x += 6) for (int y = 196; y <= 199; ++y) for (int z = -4; z <= 3; z++) {
            if (z == -2 || z == 1) continue;
            int rack = i++;
            BlockPos p = new BlockPos(x, y, z);
            if (!world.isBlockLoaded(p) || !DRIVE.equals(world.getBlockState(p).getBlock().getRegistryName())) continue;
            TileEntity te = world.getTileEntity(p);
            IItemHandler cells = te == null ? null : te.getCapability(CapabilityItemHandler.ITEM_HANDLER_CAPABILITY, null);
            if (cells == null) continue;
            racks[rack] = 0;
            for (int slot = 0; slot < cells.getSlots(); ++slot)
                if (!cells.getStackInSlot(slot).isEmpty()) racks[rack]++;
        }
    }

    private void garden(WorldServer world) {
        for (int i = 0; i < TRAY_X.length; i++) {
            TileEntity te = tile(world, new BlockPos(TRAY_X[i], 155, -361));
            if (!(te instanceof TileEntityHydroponicBase)) continue;
            TileEntityHydroponicBase base = (TileEntityHydroponicBase)te;
            water[i] = percent(base.waterTank.getFluidAmount(), base.waterTank.getCapacity());
            int[] grown = {base.processTicks_0, base.processTicks_1};
            for (int j = 0; j < 2 && j < base.moduleLevel; j++)
                trays[i * 2 + j] = percent(grown[j], base.processTimeRequired);
        }
    }

    private static void bay(WorldServer world, int x, Bay bay) {
        if (!world.isAreaLoaded(new BlockPos(x, 146, 319), 10)) return;
        bay.phase = Bay.EMPTY;
        for (EntitySpaceshipBase r : world.getEntitiesWithinAABB(EntitySpaceshipBase.class,
                new AxisAlignedBB(x - 7, 139, 312, x + 8, 300, 327))) {
            if (r.isDead) continue;
            bay.phase = r.launchPhase == EntitySpaceshipBase.EnumLaunchPhase.IGNITED.ordinal() ? Bay.COUNTDOWN
                    : r.getLaunched() ? Bay.FLYING : Bay.PARKED;
            bay.seconds = (r.timeUntilLaunch + 19) / 20;
            bay.tier = r instanceof EntityTieredRocket ? ((EntityTieredRocket)r).getRocketTier() : 0;
            bay.fuel = r.fuelTank.getFluidAmount();
            bay.tank = r.fuelTank.getCapacity();
            bay.height = (int)r.posY;
            bay.speed = (int)Math.round(r.motionY * 20);
            return;
        }
    }

    @Override public void toBytes(ByteBuf buf) {
        for (Bay bay : new Bay[]{west, east}) {
            buf.writeByte(bay.phase);
            for (int n : new int[]{bay.tier, bay.seconds, bay.fuel, bay.tank, bay.height, bay.speed}) buf.writeInt(n);
        }
        for (byte[] values : new byte[][]{energy, oxygen, trays, water, racks, units}) buf.writeBytes(values);
        buf.writeByte(cargo == null ? 0 : cargo.length);
        if (cargo != null) buf.writeBytes(cargo);
        for (Tank tank : tanks) {
            ByteBufUtils.writeUTF8String(buf, tank.fluid);
            buf.writeInt(tank.amount);
        }
        buf.writeShort(crew.size());
        for (Crew member : crew) {
            ByteBufUtils.writeUTF8String(buf, member.name);
            buf.writeInt(member.x).writeShort(member.y).writeInt(member.z).writeBoolean(member.outside);
        }
        buf.writeBoolean(chartReplaced);
    }

    @Override public void fromBytes(ByteBuf buf) {
        for (Bay bay : new Bay[]{west, east}) {
            bay.phase = buf.readByte();
            bay.tier = buf.readInt();
            bay.seconds = buf.readInt();
            bay.fuel = buf.readInt();
            bay.tank = buf.readInt();
            bay.height = buf.readInt();
            bay.speed = buf.readInt();
        }
        for (byte[] values : new byte[][]{energy, oxygen, trays, water, racks, units}) buf.readBytes(values);
        int slots = buf.readUnsignedByte();
        if (slots > 0) buf.readBytes(cargo = new byte[slots]);
        for (Tank tank : tanks) {
            tank.fluid = ByteBufUtils.readUTF8String(buf);
            tank.amount = buf.readInt();
        }
        for (int n = buf.readUnsignedShort(); n > 0; n--) {
            Crew member = new Crew();
            member.name = ByteBufUtils.readUTF8String(buf);
            member.x = buf.readInt();
            member.y = buf.readShort();
            member.z = buf.readInt();
            member.outside = buf.readBoolean();
            crew.add(member);
        }
        chartReplaced = buf.readBoolean();
    }

    static void describe(Tank out, FluidStack fluid) {
        if (fluid == null || fluid.amount <= 0) return;
        out.fluid = fluid.getFluid().getName();
        out.amount = fluid.amount;
    }
}
