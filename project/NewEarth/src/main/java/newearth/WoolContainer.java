package newearth;

import net.minecraft.entity.player.*;
import net.minecraft.inventory.*;
import net.minecraft.item.ItemStack;
import net.minecraftforge.fml.relauncher.*;

/** Slot positions follow the GC refinery, with wool in place of its fuel side. */
public final class WoolContainer extends Container {
    public static final int[][] SLOTS = {{7, 7}, {138, 31}, {38, 29}, {38, 51}};
    private final WoolMachine.Tile tile;
    private final int[] sent = {-1, -1, -1, -1};

    public WoolContainer(InventoryPlayer player, WoolMachine.Tile tile) {
        this.tile = tile;
        for (int slot = 0; slot < WoolMachine.Tile.SIZE; slot++)
            addSlotToContainer(new Slot(tile, slot, SLOTS[slot][0], SLOTS[slot][1]) {
                @Override public boolean isItemValid(ItemStack stack) { return tile.isItemValidForSlot(getSlotIndex(), stack); }
                @Override public int getSlotStackLimit() { return getSlotIndex() == WoolMachine.Tile.OIL_SLOT ? 1 : 64; }
            });
        for (int row = 0; row < 3; row++)
            for (int col = 0; col < 9; col++) addSlotToContainer(new Slot(player, col + row * 9 + 9, 8 + col * 18, 86 + row * 18));
        for (int col = 0; col < 9; col++) addSlotToContainer(new Slot(player, col, 8 + col * 18, 144));
    }

    @Override public void detectAndSendChanges() {
        super.detectAndSendChanges();
        for (int id = 0; id < sent.length; id++) {
            int value = tile.getField(id);
            if (sent[id] == value) continue;
            for (IContainerListener listener : listeners) listener.sendWindowProperty(this, id, value);
            sent[id] = value;
        }
    }
    @Override public void addListener(IContainerListener listener) {
        super.addListener(listener);
        listener.sendAllWindowProperties(this, tile);
    }
    @Override @SideOnly(Side.CLIENT) public void updateProgressBar(int id, int value) { tile.setField(id, value); }
    @Override public boolean canInteractWith(EntityPlayer player) { return tile.isUsableByPlayer(player); }

    @Override public ItemStack transferStackInSlot(EntityPlayer player, int index) {
        Slot slot = inventorySlots.get(index);
        if (slot == null || !slot.getHasStack()) return ItemStack.EMPTY;
        ItemStack stack = slot.getStack(), before = stack.copy();
        int own = WoolMachine.Tile.SIZE;
        if (index < own) {
            if (!mergeItemStack(stack, own, inventorySlots.size(), true)) return ItemStack.EMPTY;
        } else {
            boolean moved = false;
            for (int target = 0; target < own && !moved; target++)
                if (inventorySlots.get(target).isItemValid(stack)) moved = mergeItemStack(stack, target, target + 1, false);
            if (!moved) return ItemStack.EMPTY;
        }
        if (stack.isEmpty()) slot.putStack(ItemStack.EMPTY); else slot.onSlotChanged();
        if (stack.getCount() == before.getCount()) return ItemStack.EMPTY;
        slot.onTake(player, stack);
        return before;
    }
}
