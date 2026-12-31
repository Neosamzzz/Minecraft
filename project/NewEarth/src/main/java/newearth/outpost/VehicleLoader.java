package newearth.outpost;

import net.minecraft.inventory.IInventory;
import net.minecraft.item.ItemStack;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.util.ITickable;
import net.minecraftforge.items.*;
import net.minecraftforge.items.wrapper.InvWrapper;
import newearth.scout.PackedScout;
import newearth.scout.ScoutPad;

/** One shared nine-slot buffer. No cached entity or client-supplied inventory. */
public final class VehicleLoader extends StockTile implements ITickable {
    static final int STOP = 0, LOAD = 1, UNLOAD = 2;
    int mode;
    private int cursor;
    private boolean finishingOrder;
    private String status = "待机";

    public VehicleLoader() { super(9); }

    // 0 paused, 1/2 armed, 3/4 actually transferring during the last polling interval.
    public int reading() {
        return mode == STOP ? STOP : mode + (world.getTotalWorldTime() - lastMove < 10 ? 2 : 0);
    }
    private long lastMove = -100;
    @Override boolean accepts(ItemStack stack) { return super.accepts(stack) && !(stack.getItem() instanceof PackedScout); }
    @Override int allowance(ItemStack stack) { return mode == LOAD ? super.allowance(stack) : 0; }
    @Override boolean mayExtract() { return mode == UNLOAD; }

    @Override public void update() {
        if (world.isRemote || mode == STOP || (world.getTotalWorldTime() + pos.toLong()) % 8 != 0) return;
        ScoutPad.Port pad = ScoutPad.beside(world, pos);
        if (pad == null) { status = "未连接完整的平台"; return; }
        IInventory trunk = pad.dockedTrunk();
        if (trunk == null) { status = "等待车辆停稳"; return; }
        // Adjacent dispatchers expose their stock only once the entire order is ready.
        if (mode == LOAD && !finishingOrder && world.isBlockLoaded(pos.west())) {
            net.minecraft.tileentity.TileEntity neighbour = world.getTileEntity(pos.west());
            if (neighbour instanceof OrderFiller && !neighbour.isInvalid()) {
                OrderFiller filler = (OrderFiller)neighbour;
                if (move(filler.port, stock) && filler.empty()) {
                    finishingOrder = true;
                    markDirty();
                }
            }
        }
        InvWrapper car = new InvWrapper(trunk);
        boolean moved = mode == LOAD ? move(stock, car) : move(car, stock);
        if (moved) lastMove = world.getTotalWorldTime();
        status = moved ? "正在装卸" : "没有货物或空间不足";
        if (finishingOrder && empty()) {
            finishingOrder = false;
            mode = STOP;
            markDirty();
        }
    }

    // Both handlers are local, synchronous and under our control. Commit only what fits.
    boolean move(IItemHandler source, IItemHandler destination) {
        for (int i = 0; i < source.getSlots(); i++) {
            int slot = (cursor + i) % source.getSlots();
            ItemStack offer = source.extractItem(slot, 16, true);
            if (!accepts(offer)) continue;
            int amount = offer.getCount() - ItemHandlerHelper.insertItemStacked(destination, offer.copy(), true).getCount();
            if (amount <= 0) continue;
            ItemStack actual = source.extractItem(slot, amount, false);
            if (actual.isEmpty()) return false;
            ItemStack rest = ItemHandlerHelper.insertItemStacked(destination, actual, false);
            if (!rest.isEmpty()) {
                rest = source.insertItem(slot, rest, false);
                if (!rest.isEmpty()) net.minecraft.inventory.InventoryHelper.spawnItemStack(world, pos.getX(), pos.getY(), pos.getZ(), rest);
            }
            cursor = (slot + 1) % source.getSlots();
            return true;
        }
        return false;
    }

    @Override void panel(OutpostMenu menu, NBTTagCompound data) {
        ScoutPad.Port pad = ScoutPad.beside(world, pos);
        data.setString("Port", pad == null ? "未连接平台" : pad.berthState());
        data.setString("Status", mode == STOP ? "已暂停" : status);
        data.setInteger("Mode", mode);
    }
    @Override void press(OutpostMenu menu, int action) {
        if (action < STOP || action > UNLOAD) return;
        if (action == UNLOAD) finishingOrder = false;
        mode = action;
        status = "待机";
        markDirty();
    }
    @Override public NBTTagCompound writeToNBT(NBTTagCompound tag) {
        tag.setInteger("Mode", mode);
        tag.setBoolean("FinishingOrder", finishingOrder);
        return super.writeToNBT(tag);
    }
    @Override public void readFromNBT(NBTTagCompound tag) {
        super.readFromNBT(tag);
        finishingOrder = tag.getBoolean("FinishingOrder");
        int stored = tag.getInteger("Mode");
        mode = stored == LOAD || stored == UNLOAD ? stored : STOP;
    }
}
