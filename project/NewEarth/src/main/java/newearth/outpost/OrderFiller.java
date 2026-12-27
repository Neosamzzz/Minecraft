package newearth.outpost;

import net.minecraft.entity.player.InventoryPlayer;
import net.minecraft.item.ItemStack;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.util.EnumFacing;
import net.minecraftforge.items.ItemHandlerHelper;
import net.minecraftforge.items.ItemStackHandler;

/** A batch stays latched while it is unloaded. It can never start reordering under an extractor. */
public final class OrderFiller extends StockTile {
    static final int LINES = 9, CAPACITY = 27;
    final ItemStackHandler filters = new ItemStackHandler(LINES);
    final int[] wanted = new int[LINES];
    boolean ready;

    public OrderFiller() { super(CAPACITY); }

    int line(ItemStack stack) {
        if (!stack.isEmpty()) for (int i = 0; i < LINES; i++)
            if (ItemHandlerHelper.canItemStacksStack(stack, filters.getStackInSlot(i))) return i;
        return -1;
    }
    int count(int i) {
        int n = 0;
        for (int j = 0; j < CAPACITY; j++) {
            ItemStack stack = stock.getStackInSlot(j);
            if (!stack.isEmpty() && ItemHandlerHelper.canItemStacksStack(stack, filters.getStackInSlot(i))) n += stack.getCount();
        }
        return n;
    }
    @Override int allowance(ItemStack stack) {
        int i = ready ? -1 : line(stack);
        return i < 0 ? 0 : Math.max(0, wanted[i] - count(i));
    }
    @Override int allowance(int slot, ItemStack stack) {
        int remaining = allowance(stack);
        if (remaining == 0 || !stock.getStackInSlot(slot).isEmpty()) return remaining;
        // A hopper can try an empty low slot before the matching partial stack.
        // Keep that hole available for other lines when this line has enough slots.
        int per = Math.min(stock.getSlotLimit(slot), stack.getMaxStackSize());
        int room = 0;
        for (int i = 0; i < CAPACITY; i++) {
            ItemStack present = stock.getStackInSlot(i);
            if (ItemHandlerHelper.canItemStacksStack(present, stack))
                room += Math.max(0, per - present.getCount());
        }
        return Math.max(0, remaining - room);
    }
    @Override boolean mayExtract() { return ready; }
    // A downward signal would disable the very hopper that has to empty the finished order.
    @Override int power(EnumFacing side) {
        return side.getAxis().isHorizontal() && ready && !empty() ? 15 : 0;
    }

    @Override void contentsChanged() {
        super.contentsChanged();
        if (world != null && world.isRemote) return;
        if (ready) {
            if (empty()) signalChanged();
            return;
        }
        boolean any = false;
        for (int i = 0; i < LINES; i++) {
            if (wanted[i] == 0) continue;
            if (count(i) < wanted[i]) return;
            any = true;
        }
        if (any) { ready = true; signalChanged(); }
    }

    boolean configure(int i, ItemStack sample, int quantity) {
        if (ready || !empty() || i < 0 || i >= LINES) return false;
        if (sample.isEmpty() || quantity <= 0) {
            filters.setStackInSlot(i, ItemStack.EMPTY);
            wanted[i] = 0;
        } else {
            int previous = line(sample);
            if (previous >= 0 && previous != i) return false;
            int room = CAPACITY;
            for (int j = 0; j < LINES; j++) if (j != i && wanted[j] > 0) {
                int per = filters.getStackInSlot(j).getMaxStackSize();
                room -= (wanted[j] + per - 1) / per;
            }
            int limit = room * Math.min(64, sample.getMaxStackSize());
            if (quantity > limit) return false;
            filters.setStackInSlot(i, ItemHandlerHelper.copyStackWithSize(sample, 1));
            wanted[i] = quantity;
        }
        markDirty();
        return true;
    }

    @Override void panel(OutpostMenu menu, NBTTagCompound data) {
        data.setTag("Filters", filters.serializeNBT());
        data.setIntArray("Wanted", wanted);
        int[] totals = new int[LINES];
        for (int i = 0; i < LINES; i++) if (wanted[i] > 0) totals[i] = count(i);
        data.setIntArray("Counts", totals);
        data.setBoolean("Ready", ready);
        data.setBoolean("Empty", empty());
    }

    @Override void press(OutpostMenu menu, int action) {
        InventoryPlayer inv = menu.player.inventory;
        if (action == 60 && empty()) {
            ready = false;
            markDirty();
            signalChanged();
        } else if (action == 61 && !ready) {
            // Never take armour, off-hand or the hotbar.
            for (int i = 9; i < 36 && !ready; i++) {
                ItemStack have = inv.getStackInSlot(i);
                if (allowance(have) <= 0) continue;
                ItemStack rest = ItemHandlerHelper.insertItemStacked(port, have.copy(), false);
                inv.setInventorySlotContents(i, rest);
            }
            inv.markDirty();
        } else if (action >= 0 && action < LINES * 6 && empty() && !ready) {
            int i = action % LINES, op = action / LINES;
            ItemStack sample = filters.getStackInSlot(i);
            if (op == 0) {
                ItemStack cursor = inv.getItemStack();
                if (!cursor.isEmpty()) configure(i, cursor, cursor.getCount());
            } else if (!sample.isEmpty()) {
                int step = op >= 3 ? sample.getMaxStackSize() : 1;
                int next = op == 5 ? 0 : wanted[i] + (op % 2 == 1 ? step : -step);
                configure(i, sample, next);
            }
        }
    }

    @Override public NBTTagCompound writeToNBT(NBTTagCompound tag) {
        tag.setTag("Filters", filters.serializeNBT());
        tag.setIntArray("Wanted", wanted);
        tag.setBoolean("Ready", ready);
        return super.writeToNBT(tag);
    }
    @Override public void readFromNBT(NBTTagCompound tag) {
        super.readFromNBT(tag);
        NBTTagCompound data = tag.getCompoundTag("Filters");
        data.setInteger("Size", LINES);
        filters.deserializeNBT(data);
        int[] sizes = tag.getIntArray("Wanted");
        for (int i = 0; i < LINES; i++) wanted[i] = i < sizes.length && !filters.getStackInSlot(i).isEmpty()
                ? Math.max(0, Math.min(CAPACITY * 64, sizes[i])) : 0;
        ready = tag.getBoolean("Ready");
    }
}
