package newearth;

import net.minecraft.item.ItemStack;

/** A can feeds as much as the two cooked portions packed into it. */
public final class CannedFood {
    private CannedFood() { }

    // GC food: 1 carrot, 3 potato. Potatoes are packed raw but count as baked, like the canned beef.
    public static int vegetable(int original, ItemStack stack) {
        int kind = stack.getItemDamage();
        return kind == 1 ? 6 : kind == 3 ? 10 : original;
    }

    public static float vegetable(float original, ItemStack stack) {
        return stack.getItemDamage() == 3 ? 0.6F : original;
    }

    // EP canned food: 1 fish, 2 salmon. EP used the raw fish values for cooked fish.
    public static int fish(int original, ItemStack stack) {
        int kind = stack.getItemDamage();
        return kind == 1 ? 10 : kind == 2 ? 12 : original;
    }

    public static float fish(float original, ItemStack stack) {
        int kind = stack.getItemDamage();
        return kind == 1 ? 0.6F : kind == 2 ? 0.8F : original;
    }
}
