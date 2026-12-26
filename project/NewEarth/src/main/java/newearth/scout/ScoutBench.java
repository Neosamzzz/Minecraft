package newearth.scout;

import java.util.ArrayList;
import java.util.List;
import micdoodle8.mods.galacticraft.api.recipe.SchematicPage;
import micdoodle8.mods.galacticraft.api.recipe.SchematicRegistry;
import micdoodle8.mods.galacticraft.core.GCBlocks;
import micdoodle8.mods.galacticraft.core.GCItems;
import micdoodle8.mods.galacticraft.core.inventory.InventoryBuggyBench;
import micdoodle8.mods.galacticraft.core.inventory.SlotBuggyBench;
import micdoodle8.mods.galacticraft.core.inventory.SlotRocketBenchResult;
import micdoodle8.mods.galacticraft.planets.asteroids.items.AsteroidsItems;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.inventory.Container;
import net.minecraft.inventory.IInventory;
import net.minecraft.inventory.InventoryCraftResult;
import net.minecraft.inventory.Slot;
import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;
import net.minecraft.util.ResourceLocation;
import net.minecraft.util.math.BlockPos;
import net.minecraftforge.fml.relauncher.Side;
import net.minecraftforge.fml.relauncher.SideOnly;

/** Separate NASA page. The stock buggy's slots and recipes stay unchanged. */
public final class ScoutBench extends Container {
    // Stored in GCPlayerStats. Keep stable for existing players.
    private static final int PAGE = 7301;
    // Row-major indices are shared with JEI, drawer transfer and the in-game slot guides.
    private static final String LAYOUT = "WPMPW" + "SAS" + "PMP" + "WPCPW";
    public static final int INPUT_COUNT = LAYOUT.length();
    private static final int FIRST_PLAYER = 1 + LAYOUT.length();
    private final InventoryBuggyBench matrix = new InventoryBuggyBench(this);
    private final InventoryCraftResult output = new InventoryCraftResult();
    private final BlockPos bench;
    private final List<ItemStack> parts = inputs();

    public static void register() {
        if (SchematicRegistry.getMatchingRecipeForID(PAGE) != null)
            throw new IllegalStateException("NASA schematic page already registered: " + PAGE);
        SchematicRegistry.registerSchematicRecipe(new Page());
    }

    public static final class Page extends SchematicPage {
        @Override public int getPageID() { return PAGE; }
        @Override public int getGuiID() { return PAGE; }
        @Override public ItemStack getRequiredItem() { return new ItemStack(Scout.SCHEMATIC); }
        @Override public Container getResultContainer(EntityPlayer player, BlockPos pos) {
            return new ScoutBench(player.inventory, pos);
        }
        @Override @SideOnly(Side.CLIENT)
        public net.minecraft.client.gui.GuiScreen getResultScreen(EntityPlayer player, BlockPos pos) {
            return new ScoutScreen(player, pos);
        }
    }

    public static ItemStack result() { return new ItemStack(PackedScout.ITEM); }

    public static List<ItemStack> inputs() {
        Item mercury = Item.REGISTRY.getObject(new ResourceLocation("extraplanets", "compressed_mercury"));
        if (mercury == null || mercury == net.minecraft.init.Items.AIR)
            throw new IllegalStateException("Missing ExtraPlanets compressed mercury");
        List<ItemStack> stacks = new ArrayList<>();
        for (char type : LAYOUT.toCharArray()) {
            switch (type) {
                case 'W': stacks.add(new ItemStack(GCItems.partBuggy, 1, 0)); break;
                case 'S': stacks.add(new ItemStack(GCItems.partBuggy, 1, 1)); break;
                case 'C': stacks.add(new ItemStack(GCItems.partBuggy, 1, 2)); break;
                case 'P': stacks.add(new ItemStack(AsteroidsItems.basicItem, 1, 5)); break;
                case 'M': stacks.add(new ItemStack(mercury)); break;
                case 'A': stacks.add(new ItemStack(GCItems.basicItem, 1, 14)); break;
                default: throw new AssertionError(type);
            }
        }
        return stacks;
    }

    public static int x(int i) { return 21 + 18 * (i < 5 ? i : i < 8 ? i-4 : i < 11 ? i-7 : i-11); }
    public static int y(int i) { return 41 + 18 * (i < 5 ? 0 : i < 8 ? 1 : i < 11 ? 2 : 3); }

    public ScoutBench(net.minecraft.entity.player.InventoryPlayer inventory, BlockPos pos) {
        EntityPlayer player = inventory.player;
        bench = pos;
        addSlotToContainer(new SlotRocketBenchResult(player, matrix, output, 0, 142, 106));
        for (int i = 0; i < parts.size(); i++) {
            ItemStack expected = parts.get(i);
            addSlotToContainer(new SlotBuggyBench(matrix, i+1, x(i), y(i), pos, player) {
                @Override public boolean isItemValid(ItemStack stack) {
                    return !stack.isEmpty() && ItemStack.areItemsEqual(stack, expected);
                }
            });
        }
        for (int i = 0; i < 36; i++) {
            int slot = (i + 9) % 36;
            addSlotToContainer(new Slot(player.inventory, slot, 8 + i % 9 * 18, i < 27 ? 138 + i / 9 * 18 : 196));
        }
    }

    @Override public boolean canInteractWith(EntityPlayer player) {
        return player.getDistanceSq(bench) <= 64 && player.world.getBlockState(bench).getBlock() == GCBlocks.nasaWorkbench;
    }

    @Override public void onCraftMatrixChanged(IInventory inv) {
        for (int i = 1; i < FIRST_PLAYER; i++) {
            if (!getSlot(i).isItemValid(matrix.getStackInSlot(i))) {
                output.setInventorySlotContents(0, ItemStack.EMPTY);
                return;
            }
        }
        output.setInventorySlotContents(0, result());
    }

    @Override public void onContainerClosed(EntityPlayer player) {
        super.onContainerClosed(player);
        if (!player.world.isRemote) clearContainer(player, player.world, matrix);
    }

    @Override public ItemStack transferStackInSlot(EntityPlayer player, int index) {
        Slot from = getSlot(index);
        if (!from.getHasStack()) return ItemStack.EMPTY;
        ItemStack stack = from.getStack(), before = stack.copy();
        if (index < FIRST_PLAYER) {
            if (!mergeItemStack(stack, FIRST_PLAYER, inventorySlots.size(), true)) return ItemStack.EMPTY;
        } else {
            for (int i = 1; i < FIRST_PLAYER && !stack.isEmpty(); i++) {
                Slot target = getSlot(i);
                if (!target.getHasStack() && target.isItemValid(stack)) target.putStack(stack.splitStack(1));
            }
            if (stack.getCount() == before.getCount()) return ItemStack.EMPTY;
        }
        if (stack.isEmpty()) from.putStack(ItemStack.EMPTY);
        else from.onSlotChanged();
        from.onTake(player, stack);
        return before;
    }
}
