package newearth.outpost;

import java.util.Arrays;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.tileentity.TileEntity;
import net.minecraft.util.EnumFacing;
import net.minecraft.util.ITickable;
import net.minecraft.util.math.BlockPos;
import net.minecraftforge.common.capabilities.Capability;
import net.minecraftforge.energy.*;

/** Back input and four independently switched outputs. GC conductors already speak Forge Energy. */
public final class PowerPanel extends ConsoleTile implements ITickable {
    static final int CAPACITY = 16000, RATE = 800;
    private int stored, enabled = 15, first;
    private int incoming, outgoing;
    private final int[] load = new int[4], draw = new int[4];
    private final Socket[] sockets = new Socket[6];
    private long meterTick = Long.MIN_VALUE;

    public PowerPanel() {
        for (EnumFacing f : EnumFacing.VALUES) sockets[f.getIndex()] = new Socket(f);
    }

    private int branch(EnumFacing side) {
        EnumFacing front = facing();
        if (side == front) return -2;
        if (side == front.getOpposite()) return -1;
        if (side == EnumFacing.UP) return 2;
        if (side == EnumFacing.DOWN) return 3;
        return side == front.rotateY() ? 0 : 1;
    }
    private boolean open(int port) { return port >= 0 && (enabled & (1 << port)) != 0; }

    public int outputLimit() { return enabled == 0 ? 0 : RATE; }

    public int lastOutput() {
        meter();
        return load[0] + load[1] + load[2] + load[3];
    }

    private void meter() {
        long now = world == null ? 0 : world.getTotalWorldTime();
        if (meterTick == now) return;
        System.arraycopy(draw, 0, load, 0, 4);
        Arrays.fill(draw, 0);
        incoming = outgoing = 0;
        meterTick = now;
    }

    private final class Socket implements IEnergyStorage {
        final EnumFacing side;
        Socket(EnumFacing side) { this.side = side; }
        @Override public int getEnergyStored() { return stored; }
        @Override public int getMaxEnergyStored() { return CAPACITY; }
        @Override public boolean canReceive() { return !isInvalid() && branch(side) == -1; }
        @Override public boolean canExtract() { return !isInvalid() && open(branch(side)); }

        @Override public int receiveEnergy(int amount, boolean simulate) {
            if (!canReceive() || amount <= 0) return 0;
            meter();
            int take = Math.min(CAPACITY - stored, Math.min(RATE - incoming, amount));
            if (!simulate && take > 0) { stored += take; incoming += take; markDirty(); }
            return take;
        }
        @Override public int extractEnergy(int amount, boolean simulate) {
            int port = branch(side);
            if (isInvalid() || !open(port) || amount <= 0) return 0;
            meter();
            int sent = Math.min(stored, Math.min(amount, RATE - outgoing));
            if (!simulate && sent > 0) debit(port, sent);
            return sent;
        }
    }

    private void debit(int port, int amount) {
        stored -= amount;
        outgoing += amount;
        draw[port] += amount;
        markDirty();
    }
    @Override public void update() {
        if (world.isRemote) return;
        meter();
        if (stored == 0) return;
        EnumFacing front = facing();
        EnumFacing[] sides = {front.rotateY(), front.rotateYCCW(), EnumFacing.UP, EnumFacing.DOWN};
        // The preferred load gets first refusal; rotate the remaining consumers.
        int offset = (int)(world.getTotalWorldTime() % 3);
        for (int i = 0; i < 4 && stored > 0 && outgoing < RATE; i++) {
            int port = i == 0 ? first : (first + 1 + (offset + i - 1) % 3) % 4;
            if (!open(port)) continue;
            EnumFacing side = sides[port];
            BlockPos adjacent = pos.offset(side);
            if (!world.isBlockLoaded(adjacent)) continue;
            TileEntity tile = world.getTileEntity(adjacent);
            if (tile == null || tile.isInvalid()) continue;
            IEnergyStorage sink = tile.getCapability(CapabilityEnergy.ENERGY, side.getOpposite());
            if (sink == null || !sink.canReceive()) continue;
            int amount = Math.min(stored, RATE - outgoing);
            int sent = Math.min(amount, sink.receiveEnergy(amount, false));
            if (sent > 0) debit(port, sent);
        }
    }

    IEnergyStorage socket(EnumFacing side) {
        return side == null || branch(side) == -2 ? null : sockets[side.getIndex()];
    }
    @Override public boolean hasCapability(Capability<?> cap, EnumFacing side) {
        if (cap == CapabilityEnergy.ENERGY) return side != null && branch(side) != -2;
        return super.hasCapability(cap, side);
    }
    @Override public <T> T getCapability(Capability<T> cap, EnumFacing side) {
        if (cap == CapabilityEnergy.ENERGY) return CapabilityEnergy.ENERGY.cast(socket(side));
        return super.getCapability(cap, side);
    }
    @Override void panel(OutpostMenu menu, NBTTagCompound data) {
        data.setInteger("Stored", stored);
        data.setInteger("Mask", enabled);
        data.setInteger("First", first);
        data.setIntArray("Load", load.clone());
    }
    @Override void press(OutpostMenu menu, int action) {
        if (action >= 0 && action < 4) enabled ^= 1 << action;
        else if (action >= 4 && action < 8) first = action - 4;
        else return;
        markDirty();
        signalChanged();
    }
    @Override public NBTTagCompound writeToNBT(NBTTagCompound tag) {
        tag.setInteger("FE", stored);
        tag.setInteger("Mask", enabled);
        tag.setInteger("First", first);
        return super.writeToNBT(tag);
    }
    @Override public void readFromNBT(NBTTagCompound tag) {
        super.readFromNBT(tag);
        stored = Math.min(CAPACITY, Math.max(0, tag.getInteger("FE")));
        enabled = tag.hasKey("Mask") ? tag.getInteger("Mask") & 15 : 15;
        first = tag.getInteger("First") & 3;
    }
}
