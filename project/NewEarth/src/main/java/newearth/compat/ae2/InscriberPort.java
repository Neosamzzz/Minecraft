package newearth.compat.ae2;

import java.util.ArrayList;
import java.util.List;
import net.minecraft.item.ItemStack;
import net.minecraftforge.items.IItemHandler;

/** One automation port shared by every inscriber face, so a single interface can deliver a whole pattern. */
public final class InscriberPort implements IItemHandler {
    private static final int TOP = 0, BOTTOM = 1, MIDDLE = 2, OUTPUT = 3;
    private static volatile List<ItemStack> topPlates = new ArrayList<>(), bottomPlates = new ArrayList<>();
    private final IItemHandler top, bottom, side;

    /** AE2's own face handlers keep their stack limits and stay locked while the press moves. */
    public InscriberPort(IItemHandler top, IItemHandler bottom, IItemHandler side) {
        this.top = top;
        this.bottom = bottom;
        this.side = side;
    }

    static void learnPlates(List<?> recipes) throws ReflectiveOperationException {
        List<ItemStack> tops = new ArrayList<>(), bottoms = new ArrayList<>();
        for (Object recipe : recipes) {
            for (Object plate : (List<?>) recipe.getClass().getMethod("getTopInputs").invoke(recipe)) tops.add((ItemStack) plate);
            for (Object plate : (List<?>) recipe.getClass().getMethod("getBottomInputs").invoke(recipe)) bottoms.add((ItemStack) plate);
        }
        topPlates = tops;
        bottomPlates = bottoms;
    }

    /** Each plate has one fixed slot. Two equal plates can therefore never fill both and block the press. */
    private static int target(ItemStack stack) {
        for (ItemStack plate : topPlates) if (ItemStack.areItemsEqual(plate, stack)) return TOP;
        for (ItemStack plate : bottomPlates) if (ItemStack.areItemsEqual(plate, stack)) return BOTTOM;
        return MIDDLE;
    }

    private IItemHandler handler(int slot) {
        if (slot < TOP || slot > OUTPUT) throw new IndexOutOfBoundsException("Inscriber slot " + slot);
        return slot == TOP ? top : slot == BOTTOM ? bottom : side;
    }

    private static int inner(int slot) {
        return slot == OUTPUT ? 1 : 0;
    }

    @Override
    public int getSlots() {
        return 4;
    }

    @Override
    public ItemStack getStackInSlot(int slot) {
        return handler(slot).getStackInSlot(inner(slot));
    }

    @Override
    public ItemStack insertItem(int slot, ItemStack stack, boolean simulate) {
        IItemHandler handler = handler(slot);
        return stack.isEmpty() || slot != target(stack) ? stack : handler.insertItem(inner(slot), stack, simulate);
    }

    @Override
    public ItemStack extractItem(int slot, int amount, boolean simulate) {
        IItemHandler handler = handler(slot);
        return slot == OUTPUT ? handler.extractItem(inner(slot), amount, simulate) : ItemStack.EMPTY;
    }

    @Override
    public int getSlotLimit(int slot) {
        return handler(slot).getSlotLimit(inner(slot));
    }
}
