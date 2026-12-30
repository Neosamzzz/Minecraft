package newearth;

import java.io.*;
import java.util.*;
import micdoodle8.mods.galacticraft.core.GCItems;
import micdoodle8.mods.galacticraft.core.items.*;
import net.minecraft.init.*;
import net.minecraft.item.*;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.util.*;
import net.minecraft.util.math.BlockPos;
import net.minecraftforge.fluids.*;
import newearth.WoolMachine.Tile;
import org.objectweb.asm.*;
import org.objectweb.asm.tree.*;
import org.objectweb.asm.tree.analysis.*;

/** Oil collection order, container filling, the wool batch and the two patched GS classes. */
final class OilWoolProbe {
    private static int checks;
    private static void check(boolean value, String label) { if (!value) throw new AssertionError(label); checks++; }

    static int run() throws Exception {
        transforms();
        pool();
        Fluid oil = FluidRegistry.getFluid("oil");
        if (oil == null) FluidRegistry.registerFluid(oil = new Fluid("oil", new ResourceLocation("oil"), new ResourceLocation("oil")));
        // Galacticraft asks Forge which mods are present as soon as its canister class loads.
        java.lang.reflect.Field mods = net.minecraftforge.fml.common.Loader.class.getDeclaredField("namedMods");
        mods.setAccessible(true);
        Object loaded = mods.get(net.minecraftforge.fml.common.Loader.instance());
        if (loaded == null) mods.set(net.minecraftforge.fml.common.Loader.instance(), new HashMap<>());
        Item canister = GCItems.oilCanister, bucket = GCItems.bucketOil;
        try {
            GCItems.oilCanister = new ItemOilCanister("oil_canister_partial");
            GCItems.bucketOil = new Item();
            containers();
            glue();
            machine(oil);
        } finally { GCItems.oilCanister = canister; GCItems.bucketOil = bucket; mods.set(net.minecraftforge.fml.common.Loader.instance(), loaded); }
        return checks;
    }

    private static void transforms() throws Exception {
        for (String name : new String[] {"galaxyspace.systems.SolarSystem.planets.overworld.items.tools.ItemGasExtractor",
                "galaxyspace.systems.SolarSystem.planets.overworld.tile.TileEntityLiquidExtractor"}) {
            byte[] bytes;
            try (InputStream in = OilWoolProbe.class.getResourceAsStream("/" + name.replace('.', '/') + ".class")) {
                ByteArrayOutputStream out = new ByteArrayOutputStream(); byte[] part = new byte[8192];
                for (int n; (n = in.read(part)) != -1;) out.write(part, 0, n);
                bytes = out.toByteArray();
            }
            check(new OilTransformer().transform("other", "other", bytes) == bytes, "Other classes pass through untouched");
            ClassNode node = new ClassNode();
            new ClassReader(new OilTransformer().transform(name, name, bytes)).accept(node, ClassReader.EXPAND_FRAMES);
            int calls = 0;
            for (MethodNode method : node.methods) {
                if ((method.access & (Opcodes.ACC_ABSTRACT | Opcodes.ACC_NATIVE)) != 0) continue;
                new Analyzer<BasicValue>(new BasicVerifier()).analyze(node.name, method);
                for (AbstractInsnNode step : method.instructions.toArray())
                    if (step instanceof MethodInsnNode && ((MethodInsnNode) step).owner.equals("newearth/OilPump")) calls++;
            }
            check(calls == 1, "One oil hook in " + name);
        }
    }

    private static void pool() {
        Map<BlockPos, Integer> cells = new HashMap<>();
        // A bowl off to one side of the machine: wide on top, deepest away from the 3x3 footprint.
        for (int x = 0; x <= 8; x++) for (int z = -1; z <= 1; z++) cells.put(new BlockPos(x, 19, z), 2);
        for (int x = 5; x <= 8; x++) for (int y = 16; y <= 18; y++) cells.put(new BlockPos(x, y, 0), 2);
        cells.put(new BlockPos(3, 18, 0), 1);
        cells.put(new BlockPos(12, 19, 0), 2);
        for (int x = 9; x <= 40; x++) cells.put(new BlockPos(x, 16, 0), 2);
        OilPump.Cells world = pos -> cells.getOrDefault(pos, -1);
        BlockPos top = new BlockPos(0, 19, 0);
        List<BlockPos> order = OilPump.sources(world, Collections.singleton(top), top, true);
        check(order.size() == 27 + 12 + 8, "Every connected source within 16 blocks, no flowing oil and no separate pool: " + order.size());
        for (int i = 1; i < order.size(); i++) check(order.get(i - 1).getY() >= order.get(i).getY(), "Higher layers go first");
        check(order.get(0).getX() == 8 && order.get(26).getX() == 0, "The far end of a layer goes first");
        int drained = 0;
        for (int round = 0; round < 60; round++) {
            List<BlockPos> left = OilPump.sources(world, Collections.singleton(top), top, true);
            if (left.isEmpty()) break;
            cells.put(left.get(0), 0); drained++;
        }
        check(drained == 47, "A pool stays reachable through the space already emptied: " + drained);
    }

    private static ItemStack canister(int damage) { return new ItemStack(GCItems.oilCanister, 1, damage); }
    private static NonNullList<ItemStack> bag(ItemStack... stacks) {
        NonNullList<ItemStack> bag = NonNullList.withSize(4, new ItemStack(Items.APPLE));
        for (int i = 0; i < stacks.length; i++) bag.set(i, stacks[i]);
        return bag;
    }

    private static void containers() {
        int empty = ItemCanisterGeneric.EMPTY;
        NonNullList<ItemStack> bag = bag(new ItemStack(Items.BUCKET), canister(empty));
        check(OilPump.store(bag) && bag.get(1).getItemDamage() == 1 && bag.get(0).getItem() == Items.BUCKET, "One bucket fills one canister before a bucket is used");
        check(OilPump.store(bag) && bag.get(0).getItem() == GCItems.bucketOil, "A bucket is filled once the canisters are full");
        check(!OilPump.store(bag), "Nothing left to fill");
        bag = bag(canister(empty), canister(401));
        check(OilPump.store(bag) && bag.get(1).getItemDamage() == 1 && bag.get(0).getItemDamage() == 401, "A part-filled canister is topped up first and nothing is lost");
        bag = bag(canister(401));
        check(!OilPump.store(bag) && bag.get(0).getItemDamage() == 401, "Too little room leaves the canister alone");
        bag = bag(new ItemStack(Items.BUCKET, 5));
        check(!OilPump.store(bag) && bag.get(0).getCount() == 5, "Stacked buckets need a free slot");
        bag = bag(new ItemStack(Items.BUCKET, 5), ItemStack.EMPTY);
        check(OilPump.store(bag) && bag.get(0).getCount() == 4 && bag.get(1).getItem() == GCItems.bucketOil, "A stacked bucket moves to the free slot");
    }

    private static void glue() throws IOException {
        for (String source : new String[] {"bucket", "canister"}) try (Reader in = new InputStreamReader(
                OilWoolProbe.class.getResourceAsStream("/assets/newearth/recipes/bitumen_glue_from_" + source + ".json"))) {
            com.google.gson.JsonObject recipe = new com.google.gson.JsonParser().parse(in).getAsJsonObject();
            com.google.gson.JsonObject input = recipe.getAsJsonArray("ingredients").get(0).getAsJsonObject(), result = recipe.getAsJsonObject("result");
            check(recipe.getAsJsonArray("ingredients").size() == 1 && result.get("count").getAsInt() == 8
                    && result.get("item").getAsString().equals("newearth:bitumen_glue"), "One " + source + " of oil makes eight glue");
            if (!source.equals("canister")) continue;
            net.minecraft.item.crafting.ShapelessRecipes craft = new net.minecraft.item.crafting.ShapelessRecipes("", new ItemStack(Items.SLIME_BALL, 8),
                    NonNullList.from(net.minecraft.item.crafting.Ingredient.EMPTY,
                            net.minecraft.item.crafting.Ingredient.fromStacks(canister(input.get("data").getAsInt()))));
            net.minecraft.inventory.InventoryCrafting grid = new net.minecraft.inventory.InventoryCrafting(new net.minecraft.inventory.Container() {
                @Override public boolean canInteractWith(net.minecraft.entity.player.EntityPlayer player) { return true; }
            }, 2, 2);
            for (int damage : new int[] {2, 401, ItemCanisterGeneric.EMPTY}) {
                grid.setInventorySlotContents(0, canister(damage));
                check(!craft.matches(grid, null), "A canister short of one bucket makes no glue: " + damage);
            }
            grid.setInventorySlotContents(0, canister(1));
            ItemStack left = craft.getRemainingItems(grid).get(0);
            check(craft.matches(grid, null) && left.getItem() == GCItems.oilCanister && left.getItemDamage() == ItemCanisterGeneric.EMPTY,
                    "A full canister comes back empty");
        }
    }

    private static void run(Tile tile, int ticks) { for (int i = 0; i < ticks; i++) tile.work(); }

    private static void machine(Fluid oil) {
        net.minecraft.tileentity.TileEntity.register("newearth:wool_machine", Tile.class);
        Tile tile = new Tile();
        check(tile.intake.fill(new FluidStack(FluidRegistry.WATER, 1000), true) == 0, "Only oil is accepted");
        check(tile.intake.fill(new FluidStack(oil, 9000), true) == Tile.TANK_CAPACITY, "The tank stops at its capacity");
        check(tile.intake.drain(1000, true) == null, "Pipes cannot take oil back");
        tile.setField(3, 0);
        tile.setInventorySlotContents(Tile.OIL_SLOT, canister(1));
        check(!tile.canExtractItem(Tile.OIL_SLOT, tile.getStackInSlot(Tile.OIL_SLOT), EnumFacing.DOWN), "A full canister stays in the slot");
        run(tile, 1);
        check(tile.getField(3) == 1000 && tile.getStackInSlot(Tile.OIL_SLOT).getItemDamage() == ItemCanisterGeneric.EMPTY, "A canister pours into the tank and stays as an empty one");
        check(tile.canExtractItem(Tile.OIL_SLOT, tile.getStackInSlot(Tile.OIL_SLOT), EnumFacing.DOWN), "The empty canister can be taken out");
        tile.setInventorySlotContents(Tile.DYE_SLOT, new ItemStack(Items.PAPER));
        tile.work();
        check(tile.getField(2) == Tile.STATUS_NO_POWER, "No power is reported");
        tile.setInventorySlotContents(Tile.OIL_SLOT, canister(1));
        tile.setField(3, 7600);
        tile.work();
        check(tile.getField(3) == 8000 && tile.getStackInSlot(Tile.OIL_SLOT).getItemDamage() == 401, "A nearly full tank takes only what fits");
        tile.setInventorySlotContents(Tile.OIL_SLOT, ItemStack.EMPTY);

        int batch = Tile.PROCESS_TIME * Tile.ENERGY_PER_TICK;
        tile.setField(3, 2500); tile.setField(0, batch * 3);
        tile.setInventorySlotContents(Tile.DYE_SLOT, new ItemStack(Items.DYE, 2, EnumDyeColor.RED.getDyeDamage()));
        run(tile, 40);
        Tile loaded = new Tile(); loaded.readFromNBT(tile.writeToNBT(new NBTTagCompound()));
        check(loaded.getField(1) == 40 && loaded.getField(3) == 2500, "Progress and oil survive a reload");
        run(loaded, 59);
        check(loaded.getStackInSlot(Tile.OUTPUT_SLOT).isEmpty(), "No early product");
        run(loaded, 1);
        ItemStack wool = loaded.getStackInSlot(Tile.OUTPUT_SLOT);
        check(wool.getItem() == Item.getItemFromBlock(Blocks.WOOL) && wool.getCount() == 8 && wool.getMetadata() == EnumDyeColor.RED.getMetadata(), "One bucket and one dye make eight red wool");
        check(loaded.getField(3) == 1500 && loaded.getStackInSlot(Tile.DYE_SLOT).getCount() == 1 && loaded.getField(0) == batch * 2, "Exactly one bucket, one dye and 4000 FE are used");
        loaded.setInventorySlotContents(Tile.DYE_SLOT, new ItemStack(Items.PAPER));
        run(loaded, 100);
        check(loaded.getField(2) == Tile.STATUS_FULL && loaded.getField(3) == 1500 && loaded.getField(0) == batch * 2, "White wool waits for the red stack without using anything");
        loaded.setInventorySlotContents(Tile.OUTPUT_SLOT, ItemStack.EMPTY);
        run(loaded, 100);
        check(loaded.getStackInSlot(Tile.OUTPUT_SLOT).getCount() == 8 && loaded.getStackInSlot(Tile.OUTPUT_SLOT).getMetadata() == 0, "Paper gives white wool");
        check(loaded.getStackInSlot(Tile.DYE_SLOT).isEmpty(), "One paper per batch");
        run(loaded, 5);
        check(loaded.getField(3) == 500 && loaded.getField(2) == Tile.STATUS_NO_OIL, "Half a bucket is not enough");

        loaded.setField(3, Tile.TANK_CAPACITY);
        run(loaded, 200);
        check(loaded.getField(2) == Tile.STATUS_IDLE && loaded.getField(3) == Tile.TANK_CAPACITY
                && loaded.getField(0) == batch && loaded.getStackInSlot(Tile.OUTPUT_SLOT).getCount() == 8, "No input means no oil or power use");
        check(Tile.dye(new ItemStack(Items.DYE, 1, EnumDyeColor.WHITE.getDyeDamage())) == null, "Bone meal is not wasted on white wool");
        for (EnumFacing side : EnumFacing.VALUES) {
            check(tile.canInsertItem(Tile.DYE_SLOT, new ItemStack(Items.PAPER), side) && tile.canInsertItem(Tile.DYE_SLOT, new ItemStack(Items.DYE), side) && !tile.canInsertItem(Tile.OUTPUT_SLOT, new ItemStack(Blocks.WOOL), side), "Items enter their own slot from every side");
            check(tile.canExtractItem(Tile.OUTPUT_SLOT, wool, side) && !tile.canExtractItem(Tile.DYE_SLOT, new ItemStack(Items.DYE), side), "Only products leave");
        }
        Tile piped = new Tile();
        piped.setInventorySlotContents(Tile.BATTERY_SLOT, new ItemStack(Items.REDSTONE));
        piped.setInventorySlotContents(Tile.DYE_SLOT, new ItemStack(Items.DYE, 4, 1));
        piped.setInventorySlotContents(Tile.OIL_SLOT, canister(1));
        piped.setInventorySlotContents(Tile.OUTPUT_SLOT, new ItemStack(Blocks.WOOL, 8));
        int taken = 0;
        for (int slot = 0; slot < piped.automation.getSlots(); slot++) taken += piped.automation.extractItem(slot, 64, false).getCount();
        check(taken == 8 && piped.getStackInSlot(Tile.OUTPUT_SLOT).isEmpty(), "Hoppers and pipes take the wool and leave battery, dye and full canister: " + taken);
        ItemStack left = new ItemStack(Items.DYE, 3, 1);
        for (int slot = 0; slot < piped.automation.getSlots(); slot++) left = piped.automation.insertItem(slot, left, false);
        check(left.isEmpty() && piped.getStackInSlot(Tile.DYE_SLOT).getCount() == 7 && piped.getStackInSlot(Tile.OUTPUT_SLOT).isEmpty(), "Piped dye only reaches the dye slot");
        check(!tile.isItemValidForSlot(Tile.OIL_SLOT, canister(ItemCanisterGeneric.EMPTY)) && tile.isItemValidForSlot(Tile.OIL_SLOT, canister(1)), "The oil slot takes filled containers only");
    }
}
