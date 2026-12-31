package newearth.preview;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.entity.player.EntityPlayerMP;
import net.minecraft.network.play.server.SPacketSetSlot;
import net.minecraftforge.fluids.FluidActionResult;
import net.minecraftforge.fluids.FluidTank;
import net.minecraftforge.fluids.FluidUtil;
import net.minecraft.inventory.ClickType;
import net.minecraft.inventory.Container;
import net.minecraft.inventory.InventoryBasic;
import net.minecraft.inventory.Slot;
import net.minecraft.item.ItemStack;
import net.minecraft.util.math.BlockPos;
import net.minecraftforge.fml.relauncher.Side;
import net.minecraftforge.fml.relauncher.SideOnly;
import static newearth.preview.StationProject.CAPACITY;

/** The window always uses absolute slot numbers. Changing pages never remaps a pending click. */
final class FreightMenu extends Container {
    static final int ID = 2, PAGE_SIZE = 54, PAGES = CAPACITY / PAGE_SIZE, SORT = PAGES;
    static final int SEND = SORT + 1, FILL = SEND + 1, DRAIN = FILL + FreightTanks.COUNT;
    static final int AUTO = DRAIN + FreightTanks.COUNT;
    boolean automatic, available;
    final FreightTanks fluids;
    private int sent = -1;
    private final EntityPlayer owner;
    private final BlockPos port;
    private final InventoryBasic cargo;
    int page;

    FreightMenu(EntityPlayer owner, BlockPos port, InventoryBasic cargo) {
        this.owner = owner;
        this.port = port;
        this.cargo = cargo;
        fluids = owner.world.isRemote ? new FreightTanks(() -> {}) : StationProject.fluids(owner.world, port);
        for (int i = 0; i < CAPACITY; i++) {
            final int sheet = i / PAGE_SIZE;
            addSlotToContainer(new Slot(cargo, i, 8 + i % 9 * 18, 23 + i % PAGE_SIZE / 9 * 18) {
                @SideOnly(Side.CLIENT)
                @Override public boolean isEnabled() { return sheet == page; }
            });
        }
        for (int i = 0; i < 36; i++)
            addSlotToContainer(new Slot(owner.inventory, (i + 9) % 36, 8 + i % 9 * 18,
                    148 + i / 9 * 18 + (i >= 27 ? 4 : 0)));
    }

    @Override public boolean canInteractWith(EntityPlayer p) {
        return owner == p && (p.world.isRemote || StationProject.freightAt(p, port) == cargo);
    }

    @Override public void detectAndSendChanges() {
        super.detectAndSendChanges();
        if (owner instanceof EntityPlayerMP && (automatic != StationProject.automatic(cargo)
                || available != StationProject.supportsGrid())) {
            available = StationProject.supportsGrid();
            automatic = StationProject.automatic(cargo);
            for (net.minecraft.inventory.IContainerListener l : listeners)
                l.sendWindowProperty(this, 0, !available ? 0 : automatic ? 2 : 1);
        }
        if (owner instanceof EntityPlayerMP && sent != fluids.revision && !listeners.isEmpty()) {
            LiftLink.tanks((EntityPlayerMP)owner, windowId, fluids);
            sent = fluids.revision;
        }
    }

    @Override @SideOnly(Side.CLIENT) public void updateProgressBar(int id, int value) {
        if (id == 0) { available = value != 0; automatic = value == 2; }
    }

    @Override public boolean enchantItem(EntityPlayer p, int action) {
        if (!canInteractWith(p)) return false;
        if (action >= 0 && action < PAGES) {
            page = action;
            return true;
        }
        if (!(p instanceof EntityPlayerMP)) return false;
        EntityPlayerMP player = (EntityPlayerMP)p;
        ItemStack held = p.inventory.getItemStack();
        if (action == AUTO && held.isEmpty()) {
            StationProject.toggleAutomatic(cargo);
            detectAndSendChanges();
            return true;
        }
        if (action == SEND && held.isEmpty()) {
            StationProject.sendFreight(player.getServerWorld(), port, player);
            return true;
        }
        if (action >= FILL && action < DRAIN + FreightTanks.COUNT && held.getCount() == 1) {
            FluidTank tank = fluids.tanks[action >= DRAIN ? action - DRAIN : action - FILL];
            FluidActionResult result = action >= DRAIN
                    ? FluidUtil.tryFillContainer(held, tank, FreightTanks.LIMIT, player, true)
                    : FluidUtil.tryEmptyContainer(held, tank, FreightTanks.LIMIT, player, true);
            if (!result.isSuccess()) return false;
            p.inventory.setItemStack(result.getResult());
            player.connection.sendPacket(new SPacketSetSlot(-1, -1, result.getResult()));
            detectAndSendChanges();
            return true;
        }
        if (action != SORT || !held.isEmpty()) return false;
        // Only permute whole stacks. Named items, capabilities and machine contents stay intact.
        List<ItemStack> stacks = new ArrayList<>();
        for (int i = 0; i < CAPACITY; i++) {
            ItemStack stack = cargo.getStackInSlot(i);
            if (!stack.isEmpty()) stacks.add(stack);
        }
        stacks.sort(Comparator.comparing((ItemStack s) -> s.getItem().getRegistryName().toString())
                .thenComparingInt(ItemStack::getItemDamage));
        for (int i = 0; i < CAPACITY; i++)
            cargo.setInventorySlotContents(i, i < stacks.size() ? stacks.get(i) : ItemStack.EMPTY);
        detectAndSendChanges();
        return true;
    }

    @Override public ItemStack slotClick(int index, int button, ClickType mode, EntityPlayer p) {
        if (!canInteractWith(p) || index >= inventorySlots.size()
                || index >= 0 && index < CAPACITY && index / PAGE_SIZE != page) return ItemStack.EMPTY;
        return super.slotClick(index, button, mode, p);
    }

    @Override public ItemStack transferStackInSlot(EntityPlayer p, int index) {
        if (!canInteractWith(p) || index < 0 || index >= inventorySlots.size()) return ItemStack.EMPTY;
        Slot source = getSlot(index);
        if (!source.getHasStack() || !source.canTakeStack(p)) return ItemStack.EMPTY;
        ItemStack stack = source.getStack(), before = stack.copy();
        if (index < CAPACITY) {
            mergeItemStack(stack, CAPACITY, inventorySlots.size(), true);
        } else {
            int start = page * PAGE_SIZE;
            mergeItemStack(stack, start, CAPACITY, false);
            if (!stack.isEmpty() && start > 0) mergeItemStack(stack, 0, start, false);
        }
        if (stack.getCount() == before.getCount()) return ItemStack.EMPTY;
        if (stack.isEmpty()) source.putStack(ItemStack.EMPTY);
        else source.onSlotChanged();
        source.onTake(p, stack);
        return before;
    }
}
