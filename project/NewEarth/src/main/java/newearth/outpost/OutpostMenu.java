package newearth.outpost;

import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.entity.player.EntityPlayerMP;
import net.minecraft.inventory.ClickType;
import net.minecraft.inventory.Container;
import net.minecraft.inventory.Slot;
import net.minecraft.item.ItemStack;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraftforge.items.SlotItemHandler;

/** Real inventory slots use vanilla transactions. Filters are never inventory slots. */
public final class OutpostMenu extends Container {
    final EntityPlayer player;
    final ConsoleTile tile;
    final int slots;
    NBTTagCompound data = new NBTTagCompound();
    private int ticks;
    int page;

    public OutpostMenu(EntityPlayer player, ConsoleTile tile) {
        this.player = player;
        this.tile = tile;
        slots = tile instanceof StockTile ? ((StockTile)tile).stock.getSlots() : 0;
        int first = tile instanceof OrderFiller ? 79 : 94;
        for (int i = 0; i < slots; i++) {
            addSlotToContainer(new SlotItemHandler(((StockTile)tile).stock, i, 37 + i%9*18, first + i/9*18) {
                @Override public boolean isItemValid(ItemStack stack) {
                    return !tile.isInvalid() && !(tile instanceof OrderFiller) && super.isItemValid(stack);
                }
                @Override public boolean canTakeStack(EntityPlayer p) { return !tile.isInvalid() && super.canTakeStack(p); }
                // Vanilla clicks change the stack in place, which the item handler does not notice.
                @Override public void onSlotChanged() {
                    super.onSlotChanged();
                    ((StockTile)tile).contentsChanged();
                }
            });
        }
        for (int i = 0; i < 27; i++)
            addSlotToContainer(new Slot(player.inventory, i+9, 37+i%9*18, 141+i/9*18));
        for (int i = 0; i < 9; i++)
            addSlotToContainer(new Slot(player.inventory, i, 37+i*18, 199));
    }

    @Override public boolean canInteractWith(EntityPlayer p) { return p == player && tile.reachable(p); }

    @Override public ItemStack slotClick(int index, int button, ClickType type, EntityPlayer p) {
        // A block at the same coordinates may already belong to a different inventory.
        return canInteractWith(p) ? super.slotClick(index, button, type, p) : ItemStack.EMPTY;
    }

    @Override public ItemStack transferStackInSlot(EntityPlayer p, int index) {
        if (index < 0 || index >= inventorySlots.size() || !canInteractWith(p)) return ItemStack.EMPTY;
        Slot slot = getSlot(index);
        if (!slot.getHasStack()) return ItemStack.EMPTY;
        ItemStack stack = slot.getStack(), before = stack.copy();
        if (index < slots) {
            if (!mergeItemStack(stack, slots, inventorySlots.size(), true)) return ItemStack.EMPTY;
        } else if (tile instanceof StockTile) {
            ItemStack rest = net.minecraftforge.items.ItemHandlerHelper.insertItemStacked(((StockTile)tile).port, stack.copy(), false);
            if (rest.getCount() == stack.getCount()) return ItemStack.EMPTY;
            stack.setCount(rest.getCount());
        } else if (index < slots + 27) {
            if (!mergeItemStack(stack, slots+27, slots+36, false)) return ItemStack.EMPTY;
        } else if (!mergeItemStack(stack, slots, slots+27, false)) return ItemStack.EMPTY;
        if (stack.isEmpty()) slot.putStack(ItemStack.EMPTY);
        else slot.onSlotChanged();
        slot.onTake(p, stack);
        return before;
    }

    @Override public boolean enchantItem(EntityPlayer p, int action) {
        if (p.world.isRemote || !canInteractWith(p) || action < 0 || action > 127) return false;
        tile.press(this, action);
        refresh();
        return true;
    }

    @Override public void detectAndSendChanges() {
        super.detectAndSendChanges();
        if (player instanceof EntityPlayerMP && player.openContainer == this && ticks++ % 5 == 0
                && canInteractWith(player)) refresh();
    }

    void refresh() {
        if (!(player instanceof EntityPlayerMP)) return;
        NBTTagCompound next = new NBTTagCompound();
        tile.panel(this, next);
        if (next.equals(data)) return;
        data = next;
        OutpostNetwork.panel((EntityPlayerMP)player, this, next);
    }
}
