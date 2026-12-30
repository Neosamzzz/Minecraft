package newearth.preview;

import micdoodle8.mods.galacticraft.core.tile.TileEntityTelemetry;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.entity.player.EntityPlayerMP;
import net.minecraft.inventory.ClickType;
import net.minecraft.inventory.Container;
import net.minecraft.inventory.InventoryBasic;
import net.minecraft.inventory.Slot;
import net.minecraft.item.ItemStack;
import net.minecraft.tileentity.TileEntity;
import net.minecraft.util.math.BlockPos;
import net.minecraft.world.World;

/** A telemetry unit has one slot. The module in it is the block's own, so two people at it see the same one. */
final class TelemetryMenu extends Container {
    static final int ID = 3, SLOT_X = 17, SLOT_Y = 35;
    final TileEntityTelemetry tile;
    private final EntityPlayer owner;
    private String shown = "";

    static TelemetryMenu open(EntityPlayer p, World w, BlockPos pos) {
        if (w != p.world || !w.isBlockLoaded(pos)) return null;
        TileEntity tile = w.getTileEntity(pos);
        if (!(tile instanceof TileEntityTelemetry) || !w.isRemote && Telemetry.get() == null) return null;
        TelemetryMenu menu = new TelemetryMenu(p, (TileEntityTelemetry)tile);
        return menu.canInteractWith(p) ? menu : null;
    }

    TelemetryMenu(EntityPlayer owner, TileEntityTelemetry tile) {
        this.owner = owner;
        this.tile = tile;
        addSlotToContainer(owner.world.isRemote ? new Bay() : new Held());
        for (int i = 0; i < 36; i++)
            addSlotToContainer(new Slot(owner.inventory, (i + 9) % 36, 8 + i % 9 * 18, 84 + i / 9 * 18 + (i >= 27 ? 4 : 0)));
    }

    private static class Bay extends Slot {
        Bay() { super(new InventoryBasic("遥感装置", true, 1), 0, SLOT_X, SLOT_Y); }
        @Override public boolean isItemValid(ItemStack stack) { return TelemetryLink.module(stack); }
        @Override public int getSlotStackLimit() { return 1; }
    }

    /** Reads and writes the block directly. */
    private final class Held extends Bay {
        private Telemetry.Unit unit() { return Telemetry.get().adopt(tile); }
        @Override public ItemStack getStack() { return unit().module; }
        @Override public void putStack(ItemStack stack) { Telemetry.get().keep(unit(), stack); }
        @Override public void onSlotChanged() { putStack(getStack()); }
        @Override public ItemStack decrStackSize(int count) {
            Telemetry.Unit u = unit();
            ItemStack taken = u.module.splitStack(count);
            Telemetry.get().keep(u, u.module);
            return taken;
        }
    }

    @Override public boolean canInteractWith(EntityPlayer p) {
        BlockPos at = tile.getPos();
        return owner == p && p.isEntityAlive() && !p.isSpectator() && !tile.isInvalid() && p.world == tile.getWorld()
                && p.world.isBlockLoaded(at) && p.world.getTileEntity(at) == tile && p.getDistanceSqToCenter(at) <= 64;
    }

    /** A click can arrive in the tick the block was broken in. Its module is already on the ground then. */
    @Override public ItemStack slotClick(int slot, int button, ClickType type, EntityPlayer p) {
        return canInteractWith(p) ? super.slotClick(slot, button, type, p) : ItemStack.EMPTY;
    }

    @Override public void detectAndSendChanges() {
        super.detectAndSendChanges();
        if (!(owner instanceof EntityPlayerMP) || !canInteractWith(owner)) return;
        String now = Telemetry.get().adopt(tile).link.key();
        if (now.equals(shown)) return;
        shown = now;
        TelemetryLink.sync((EntityPlayerMP)owner);
    }

    @Override public ItemStack transferStackInSlot(EntityPlayer p, int index) {
        Slot slot = inventorySlots.get(index);
        if (!slot.getHasStack()) return ItemStack.EMPTY;
        ItemStack stack = slot.getStack(), before = stack.copy();
        boolean moved = index == 0 ? mergeItemStack(stack, 1, 37, true)
                : TelemetryLink.module(stack) && !inventorySlots.get(0).getHasStack() ? mergeItemStack(stack, 0, 1, false)
                : index < 28 ? mergeItemStack(stack, 28, 37, false) : mergeItemStack(stack, 1, 28, false);
        if (!moved) return ItemStack.EMPTY;
        if (stack.isEmpty()) slot.putStack(ItemStack.EMPTY);
        else slot.onSlotChanged();
        slot.onTake(p, stack);
        return before;
    }
}
