package newearth.storage;

import galaxyspace.systems.SolarSystem.planets.overworld.recipes.AssemblyRecipes;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import micdoodle8.mods.galacticraft.api.recipe.CircuitFabricatorRecipes;
import micdoodle8.mods.galacticraft.api.recipe.CompressorRecipes;
import micdoodle8.mods.galacticraft.api.recipe.ShapedRecipesGC;
import micdoodle8.mods.galacticraft.api.recipe.ShapelessOreRecipeGC;
import micdoodle8.mods.galacticraft.core.util.RecipeUtil;
import net.minecraft.inventory.ISidedInventory;
import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;
import net.minecraft.item.crafting.IRecipe;
import net.minecraft.util.EnumFacing;
import net.minecraftforge.items.IItemHandler;
import net.minecraftforge.items.ItemHandlerHelper;
import net.minecraftforge.oredict.OreDictionary;

/** Routes external ingredients into the machine's own grid. There is no staging inventory. */
public final class ProcessingPort implements IItemHandler {
    private static final String GC = "micdoodle8.mods.galacticraft.core.tile.";
    private static final String GS = "galaxyspace.systems.SolarSystem.planets.overworld.tile.";
    private static final Map<List<Object[]>, Map<Long, List<Object[]>>> USES = Collections.synchronizedMap(new IdentityHashMap<>());
    private final ISidedInventory inventory;
    private final int first, size;
    private final IItemHandler original;

    public static IItemHandler wrap(IItemHandler original, ISidedInventory inventory, EnumFacing face) {
        if (face == EnumFacing.DOWN) return original;
        switch (inventory.getClass().getName()) {
            case GC + "TileEntityElectricIngotCompressor": return new ProcessingPort(original, inventory, 3, 9);
            case GS + "TileEntityAssembler": return new ProcessingPort(original, inventory, 6, 9);
            case GC + "TileEntityCircuitFabricator":
            case GS + "TileEntityAdvCircuitFabricator": return new ProcessingPort(original, inventory, 1, 5);
            default: return original;
        }
    }

    private ProcessingPort(IItemHandler original, ISidedInventory inventory, int first, int size) {
        this.original = original;
        this.inventory = inventory;
        this.first = first;
        this.size = size;
    }

    // Initialise after all mods have registered their recipes, on the first actual insertion.
    private static final class Recipes {
        static final List<Object[]> PRESS = layouts(CompressorRecipes.getRecipeList());
        static final List<Object[]> ASSEMBLY = layouts(AssemblyRecipes.getRecipeList());
        static final List<Object[]> CIRCUIT = new ArrayList<>();
        static {
            for (List<?> recipe : CircuitFabricatorRecipes.getRecipes()) CIRCUIT.add(recipe.toArray());
        }

        private static List<Object[]> layouts(List<IRecipe> recipes) {
            List<Object[]> layouts = new ArrayList<>();
            for (IRecipe recipe : recipes) {
                Object[] grid = new Object[9];
                if (recipe instanceof ShapedRecipesGC) {
                    ShapedRecipesGC shaped = (ShapedRecipesGC) recipe;
                    if (shaped.recipeWidth > 3 || shaped.recipeHeight > 3) continue;
                    for (int y = 0; y < shaped.recipeHeight; y++)
                        System.arraycopy(shaped.recipeItems, y * shaped.recipeWidth, grid, y * 3, shaped.recipeWidth);
                } else if (recipe instanceof ShapelessOreRecipeGC) {
                    List<?> inputs = ((ShapelessOreRecipeGC) recipe).getInput();
                    if (inputs.size() > 9) continue;
                    inputs.toArray(grid);
                } else continue;
                layouts.add(grid);
            }
            return layouts;
        }
    }

    @Override public int getSlots() { return size + 1; }
    @Override public int getSlotLimit(int slot) { return slot == 0 ? original.getSlotLimit(0) : inventory.getInventoryStackLimit(); }
    @Override public ItemStack getStackInSlot(int slot) {
        return inventory.getStackInSlot(slot == 0 ? 0 : first + slot - 1);
    }
    @Override public ItemStack extractItem(int slot, int amount, boolean simulate) { return ItemStack.EMPTY; }
    @Override public boolean isItemValid(int slot, ItemStack stack) {
        return !stack.isEmpty() && insertItem(slot, stack, true).getCount() < stack.getCount();
    }

    @Override public ItemStack insertItem(int slot, ItemStack stack, boolean simulate) {
        if (stack.isEmpty()) return ItemStack.EMPTY;
        if (slot == 0) return original.insertItem(0, stack, simulate);
        // One entry point per item, including on a simulated pass over all slots.
        int empty = -1, matching = -1;
        for (int i = 1; i <= size; i++) {
            ItemStack here = getStackInSlot(i);
            if (here.isEmpty() && empty == -1) empty = i;
            if (same(here, stack)) { matching = i; break; }
        }
        if (slot != (matching == -1 ? empty : matching)) return stack;
        List<Object[]> recipes = first == 3 ? Recipes.PRESS : first == 6 ? Recipes.ASSEMBLY : Recipes.CIRCUIT;
        ItemStack[] before = new ItemStack[size];
        for (int i = 0; i < size; i++) before[i] = getStackInSlot(i + 1);
        Plan plan = arrange(using(recipes, stack), before, stack, inventory.getInventoryStackLimit());
        if (plan == null) return stack;
        if (!simulate) {
            for (int i = 0; i < size; i++)
                if (!ItemStack.areItemStacksEqual(before[i], plan.grid[i]))
                    inventory.setInventorySlotContents(first + i, plan.grid[i]);
            inventory.markDirty();
        }
        return ItemHandlerHelper.copyStackWithSize(stack, stack.getCount() - plan.accepted);
    }

    static final class Plan {
        final ItemStack[] grid;
        final int accepted;
        Plan(ItemStack[] grid, int accepted) { this.grid = grid; this.accepted = accepted; }
    }

    private static boolean same(ItemStack a, ItemStack b) {
        return ItemStack.areItemsEqual(a, b) && ItemHandlerHelper.canItemStacksStack(a, b);
    }

    private static boolean matches(Object ingredient, ItemStack stack) {
        if (ingredient instanceof List<?>) {
            for (Object alternative : (List<?>) ingredient) if (matches(alternative, stack)) return true;
            return false;
        }
        return ingredient instanceof ItemStack && !((ItemStack) ingredient).isEmpty()
                && OreDictionary.itemMatches((ItemStack) ingredient, stack, false)
                && RecipeUtil.areItemStackTagsEqual((ItemStack) ingredient, stack);
    }

    /** Recipes with a place for this item, in their original order. Automation asks about the same few items all the time. */
    static List<Object[]> using(List<Object[]> recipes, ItemStack stack) {
        if (stack.hasTagCompound()) return recipes;
        Map<Long, List<Object[]>> known = USES.computeIfAbsent(recipes, r -> new ConcurrentHashMap<>());
        long key = (long) Item.getIdFromItem(stack.getItem()) << 32 | stack.getMetadata() & 0xffffffffL;
        List<Object[]> found = known.get(key);
        if (found != null) return found;
        found = new ArrayList<>();
        for (Object[] recipe : recipes) for (Object ingredient : recipe) if (matches(ingredient, stack)) {
            found.add(recipe);
            break;
        }
        if (known.size() >= 4096) known.clear(); // worn tools have many damage values
        known.put(key, found);
        return found;
    }

    // A partial order can fit several recipes (e.g. coal for steel or a coal plate).
    // Reconsider the whole grid when a new ingredient arrives. Never discard old contents.
    static Plan arrange(List<Object[]> recipes, ItemStack[] before, ItemStack incoming, int limit) {
        List<ItemStack> groups = new ArrayList<>();
        groups.add(ItemHandlerHelper.copyStackWithSize(incoming, 1));
        int[] counts = new int[before.length + 1];
        for (ItemStack old : before) {
            if (old.isEmpty()) continue;
            int j = 0;
            while (j < groups.size() && !same(old, groups.get(j))) j++;
            if (j == groups.size()) groups.add(old);
            counts[j] += old.getCount();
        }
        Plan best = null;
        int fewestMissing = Integer.MAX_VALUE;
        int[] owner = new int[before.length], slots = new int[groups.size()];
        candidate: for (Object[] recipe : recipes) {
            Arrays.fill(owner, -1);
            Arrays.fill(slots, 0);
            int missing = 0;
            for (int i = 0; i < recipe.length; i++) {
                Object ingredient = recipe[i];
                if (ingredient == null || ingredient instanceof ItemStack && ((ItemStack) ingredient).isEmpty()) continue;
                for (int j = 0; j < groups.size(); j++) {
                    if (matches(ingredient, groups.get(j))) { owner[i] = j; slots[j]++; break; }
                }
                if (owner[i] < 0) missing++;
            }
            int accepted = incoming.getCount();
            for (int j = 0; j < groups.size(); j++) {
                int space = slots[j] * Math.min(limit, groups.get(j).getMaxStackSize()) - counts[j];
                if (space < 0) continue candidate;
                if (j == 0) accepted = Math.min(accepted, space);
                missing += Math.max(0, slots[j] - counts[j] - (j == 0 ? accepted : 0));
            }
            if (accepted <= 0 || best != null && (accepted < best.accepted
                    || accepted == best.accepted && missing >= fewestMissing)) continue;
            ItemStack[] grid = new ItemStack[before.length];
            Arrays.fill(grid, ItemStack.EMPTY);
            int[] left = counts.clone();
            left[0] += accepted;
            for (int i = 0; i < owner.length; i++) {
                int j = owner[i];
                if (j < 0) continue;
                int n = (left[j] + slots[j] - 1) / slots[j];
                if (n > 0) grid[i] = ItemHandlerHelper.copyStackWithSize(groups.get(j), n);
                left[j] -= n;
                slots[j]--;
            }
            best = new Plan(grid, accepted);
            fewestMissing = missing;
        }
        return best;
    }
}
