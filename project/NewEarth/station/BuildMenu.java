package newearth.preview;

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
import net.minecraftforge.fml.common.network.IGuiHandler;

/** A transient input target plus the 36 real inventory slots. The terminal never owns a pending stack. */
final class BuildMenu extends Container {
    static final int ID = 1;
    private final EntityPlayer owner;
    private final TileEntity port;
    int zone = StationBill.ALL;

    static final class Handler implements IGuiHandler {
        private BuildMenu open(int id, EntityPlayer p, World w, BlockPos pos) {
            if (id != ID || !StationPreview.constructing() || w != p.world || !w.isBlockLoaded(pos)
                    || w.getBlockState(pos).getBlock() != LiftBlocks.terminal) return null;
            TileEntity tile = w.getTileEntity(pos);
            if (!(tile instanceof LiftBlocks.Port)) return null;
            BuildMenu menu = new BuildMenu(p, tile);
            return menu.canInteractWith(p) ? menu : null;
        }
        @Override public Object getServerGuiElement(int id, EntityPlayer p, World w, int x, int y, int z) {
            if (id == TelemetryMenu.ID) return TelemetryMenu.open(p, w, new BlockPos(x, y, z));
            if (id == FreightMenu.ID && p.world == w) {
                BlockPos pos = new BlockPos(x, y, z);
                InventoryBasic cargo = StationProject.freightAt(p, pos);
                return cargo == null ? null : new FreightMenu(p, pos, cargo);
            }
            return open(id, p, w, new BlockPos(x, y, z));
        }
        @Override public Object getClientGuiElement(int id, EntityPlayer p, World w, int x, int y, int z) {
            if (id == TelemetryMenu.ID) {
                TelemetryMenu unit = TelemetryMenu.open(p, w, new BlockPos(x, y, z));
                return unit == null ? null : new TelemetryScreen(unit);
            }
            if (id == FreightMenu.ID)
                return new FreightScreen(new FreightMenu(p, new BlockPos(x, y, z),
                        new InventoryBasic("随梯货舱", true, StationProject.CAPACITY)));
            BuildMenu menu = open(id, p, w, new BlockPos(x, y, z));
            return menu == null ? null : new BuildScreen(menu);
        }
    }

    private BuildMenu(EntityPlayer player, TileEntity terminal) {
        port = terminal;
        owner = player;
        addSlotToContainer(new Slot(new InventoryBasic("交料口", true, 1), 0, 0, 0) {
            @Override public boolean isItemValid(ItemStack stack) { return false; }
            @Override public boolean canTakeStack(EntityPlayer p) { return false; }
        });
        for (int i = 0; i < 36; i++)
            addSlotToContainer(new Slot(player.inventory, (i + 9) % 36, 0, 0));
    }

    @Override public boolean canInteractWith(EntityPlayer p) {
        BlockPos at = port.getPos();
        return owner == p && p.isEntityAlive() && !p.isSpectator() && !port.isInvalid()
                && p.world == port.getWorld() && p.getDistanceSqToCenter(at) <= 36
                && p.world.isBlockLoaded(at) && p.world.getTileEntity(at) == port
                && p.world.getBlockState(at).getBlock() == LiftBlocks.terminal
                && (p.world.isRemote || StationProject.registered(p.world, at));
    }

    BlockPos terminal() { return port.getPos(); }

    // Use the open window's native action channel. The filter belongs to this viewer only.
    @Override public boolean enchantItem(EntityPlayer p, int action) {
        if (!canInteractWith(p)) return false;
        if (action == 10 || action == 11) {
            if (p instanceof net.minecraft.entity.player.EntityPlayerMP)
                StationProject.dispatch((net.minecraft.entity.player.EntityPlayerMP)p, terminal(), p.dimension,
                        terminal().add(-5, 0, -8), action == 11);
            return true;
        }
        if (action < 0 || action > StationBill.ZONES) return false;
        zone = action - 1;
        return true;
    }

    @Override public boolean canDragIntoSlot(Slot slot) { return slot != getSlot(0); }

    @Override public void onContainerClosed(EntityPlayer p) {
        // Normal 1.12 containers drop the cursor stack. Return unspent material
        // to the owner first, using vanilla's overflow handling for a full bag.
        if (p == owner && !p.world.isRemote && p.isEntityAlive()) {
            ItemStack rest = p.inventory.getItemStack();
            if (!rest.isEmpty()) {
                p.inventory.setItemStack(ItemStack.EMPTY);
                p.inventory.placeItemBackInInventory(p.world, rest);
            }
        }
        super.onContainerClosed(p);
    }

    @Override public ItemStack slotClick(int index, int button, ClickType type, EntityPlayer p) {
        if (!canInteractWith(p)) return ItemStack.EMPTY;
        if (index == 0) {
            // Never allow hotbar swap, clone, collect or split-drag to populate the dummy slot.
            resetDrag();
            if (type != ClickType.PICKUP || (button != 0 && button != 1)) return ItemStack.EMPTY;
            return deposit(p, null, button == 1);
        }
        if (type == ClickType.QUICK_MOVE && index > 0) {
            resetDrag();
            return transferStackInSlot(p, index);
        }
        return super.slotClick(index, button, type, p);
    }

    @Override public ItemStack transferStackInSlot(EntityPlayer p, int index) {
        if (index <= 0 || index >= inventorySlots.size() || !canInteractWith(p)) return ItemStack.EMPTY;
        return deposit(p, getSlot(index), false);
    }

    private ItemStack deposit(EntityPlayer p, Slot slot, boolean single) {
        ItemStack stack = slot == null ? p.inventory.getItemStack() : slot.getStack();
        if (stack.isEmpty() || (slot != null && !slot.canTakeStack(p))) return ItemStack.EMPTY;
        ItemStack offer = stack.copy();
        if (single) offer.setCount(1);
        int accepted;
        if (p.world.isRemote) {
            LiftLink.Project state = LiftLink.snapshot;
            accepted = state == null || state.paused || state.installed ? 0 : state.bill.accept(offer, zone, true);
        } else {
            accepted = StationProject.offer(p.world, port.getPos(), offer, zone, false);
        }
        if (accepted > 0) {
            stack.shrink(accepted);
            if (slot == null) {
                if (stack.isEmpty()) p.inventory.setItemStack(ItemStack.EMPTY);
            } else if (stack.isEmpty()) slot.putStack(ItemStack.EMPTY);
            else slot.onSlotChanged();
            p.inventory.markDirty();
        }
        if (p instanceof EntityPlayerMP) StationProject.receipt((EntityPlayerMP)p, accepted);
        // Vanilla compares server and predicted click results. A hopper may have just paid
        // the last units. Reporting the actual quantity makes vanilla resync the cursor too.
        if (accepted == 0) return ItemStack.EMPTY;
        offer.setCount(accepted);
        return offer;
    }
}
