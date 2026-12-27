package newearth.outpost;

import net.minecraft.inventory.InventoryHelper;
import net.minecraft.item.ItemStack;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.util.EnumFacing;
import net.minecraftforge.common.capabilities.Capability;
import net.minecraftforge.items.*;

/** Real cargo and the access rules exposed to hoppers, NewEarth pipes and AE2. */
abstract class StockTile extends ConsoleTile {
    final ItemStackHandler stock;
    final IItemHandler port = new IItemHandler() {
        @Override public int getSlots() { return stock.getSlots(); }
        @Override public ItemStack getStackInSlot(int i) { return stock.getStackInSlot(i); }
        @Override public int getSlotLimit(int i) { return stock.getSlotLimit(i); }
        @Override public boolean isItemValid(int i, ItemStack stack) { return !isInvalid() && allowance(i, stack) > 0; }
        @Override public ItemStack insertItem(int i, ItemStack stack, boolean simulate) {
            if (stack.isEmpty() || isInvalid()) return stack;
            int allowed = Math.min(stack.getCount(), allowance(i, stack));
            if (allowed <= 0) return stack;
            ItemStack offered = ItemHandlerHelper.copyStackWithSize(stack, allowed);
            int sent = allowed - stock.insertItem(i, offered, simulate).getCount();
            return sent == 0 ? stack : ItemHandlerHelper.copyStackWithSize(stack, stack.getCount() - sent);
        }
        @Override public ItemStack extractItem(int i, int amount, boolean simulate) {
            return !isInvalid() && mayExtract() && amount > 0 ? stock.extractItem(i, amount, simulate) : ItemStack.EMPTY;
        }
    };

    StockTile(int size) {
        stock = new ItemStackHandler(size) {
            @Override protected void onContentsChanged(int slot) { contentsChanged(); }
            @Override public boolean isItemValid(int slot, ItemStack stack) { return accepts(stack); }
        };
    }

    boolean accepts(ItemStack stack) { return !stack.isEmpty(); }
    int allowance(int slot, ItemStack stack) { return allowance(stack); }
    int allowance(ItemStack stack) { return accepts(stack) ? stack.getCount() : 0; }
    boolean mayExtract() { return true; }
    void contentsChanged() { markDirty(); }
    boolean empty() {
        for (int i = 0; i < stock.getSlots(); i++) if (!stock.getStackInSlot(i).isEmpty()) return false;
        return true;
    }
    @Override public boolean hasCapability(Capability<?> cap, EnumFacing side) {
        return cap == CapabilityItemHandler.ITEM_HANDLER_CAPABILITY || super.hasCapability(cap, side);
    }
    @Override public <T> T getCapability(Capability<T> cap, EnumFacing side) {
        if (cap == CapabilityItemHandler.ITEM_HANDLER_CAPABILITY) return CapabilityItemHandler.ITEM_HANDLER_CAPABILITY.cast(port);
        return super.getCapability(cap, side);
    }
    @Override void removed() {
        for (int i = 0; i < stock.getSlots(); ++i) {
            ItemStack drop = stock.extractItem(i, 64, false);
            if (!drop.isEmpty()) InventoryHelper.spawnItemStack(world, pos.getX(), pos.getY(), pos.getZ(), drop);
        }
    }
    @Override public NBTTagCompound writeToNBT(NBTTagCompound tag) {
        tag.setTag("Stock", stock.serializeNBT());
        return super.writeToNBT(tag);
    }
    @Override public void readFromNBT(NBTTagCompound tag) {
        super.readFromNBT(tag);
        if (tag.hasKey("Stock", 10)) {
            NBTTagCompound data = tag.getCompoundTag("Stock");
            data.setInteger("Size", stock.getSlots());
            stock.deserializeNBT(data);
        }
    }
}
