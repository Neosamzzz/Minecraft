package newearth.preview;

import net.minecraft.nbt.NBTTagCompound;
import net.minecraftforge.fluids.FluidStack;
import net.minecraftforge.fluids.FluidTank;
import net.minecraftforge.fluids.capability.FluidTankProperties;
import net.minecraftforge.fluids.capability.IFluidHandler;
import net.minecraftforge.fluids.capability.IFluidTankProperties;

/** Four individually selectable tanks with one combined pipe connection. */
final class FreightTanks implements IFluidHandler {
    static final int COUNT = 4, LIMIT = 32000;
    final FluidTank[] tanks = new FluidTank[COUNT];
    int revision;

    FreightTanks(Runnable dirty) {
        for (int i = 0; i < COUNT; i++) {
            tanks[i] = new FluidTank(LIMIT) {
                @Override protected void onContentsChanged() {
                    revision++;
                    dirty.run();
                }
            };
        }
    }

    NBTTagCompound save() {
        NBTTagCompound data = new NBTTagCompound();
        for (int i = 0; i < COUNT; i++)
            if (tanks[i].getFluid() != null)
                data.setTag("Tank" + i, tanks[i].writeToNBT(new NBTTagCompound()));
        return data;
    }

    void load(NBTTagCompound data) {
        for (int i = 0; i < COUNT; i++)
            tanks[i].setFluid(FluidStack.loadFluidStackFromNBT(data.getCompoundTag("Tank" + i)));
    }

    @Override public IFluidTankProperties[] getTankProperties() {
        IFluidTankProperties[] result = new IFluidTankProperties[COUNT];
        for (int i = 0; i < COUNT; i++) {
            FluidStack fluid = tanks[i].getFluid();
            result[i] = new FluidTankProperties(fluid == null ? null : fluid.copy(), LIMIT);
        }
        return result;
    }

    @Override public int fill(FluidStack fluid, boolean commit) {
        if (fluid == null || fluid.amount <= 0) return 0;
        FluidStack rest = fluid.copy();
        // Top up matching tanks before claiming empty ones, even during simulation.
        for (int pass = 0; pass < 2; pass++) {
            for (FluidTank tank : tanks) {
                if ((tank.getFluid() == null) != (pass == 1)) continue;
                rest.amount -= tank.fill(rest, commit);
                if (rest.amount == 0) return fluid.amount;
            }
        }
        return fluid.amount - rest.amount;
    }

    @Override public FluidStack drain(FluidStack request, boolean commit) {
        if (request == null || request.amount <= 0) return null;
        FluidStack result = null;
        int remaining = request.amount;
        for (FluidTank tank : tanks) {
            if (!request.isFluidEqual(tank.getFluid())) continue;
            FluidStack part = tank.drain(remaining, commit);
            if (part == null) continue;
            remaining -= part.amount;
            if (result == null) result = part;
            else result.amount += part.amount;
            if (remaining == 0) break;
        }
        return result;
    }

    @Override public FluidStack drain(int amount, boolean commit) {
        if (amount <= 0) return null;
        for (FluidTank tank : tanks)
            if (tank.getFluid() != null) return drain(new FluidStack(tank.getFluid(), amount), commit);
        return null;
    }
}
