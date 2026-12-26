package newearth;

import java.util.*;
import galaxyspace.core.GSItems;
import galaxyspace.core.util.GSUtils;
import galaxyspace.systems.SolarSystem.planets.overworld.tile.TileEntityLiquidExtractor;
import micdoodle8.mods.galacticraft.core.GCItems;
import micdoodle8.mods.galacticraft.core.energy.item.ItemElectricBase;
import micdoodle8.mods.galacticraft.core.items.ItemCanisterGeneric;
import micdoodle8.mods.galacticraft.core.util.FluidUtil;
import net.minecraft.block.Block;
import net.minecraft.block.state.IBlockState;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.init.Items;
import net.minecraft.init.SoundEvents;
import net.minecraft.inventory.IInventory;
import net.minecraft.item.ItemStack;
import net.minecraft.util.*;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.RayTraceResult;
import net.minecraft.util.text.TextComponentTranslation;
import net.minecraft.world.World;
import net.minecraftforge.fluids.*;

/** Oil support for the two GS collectors. Every other liquid and gas keeps the GS behaviour. */
public final class OilPump {
    /** Same charge GS takes for one block of natural gas. */
    static final int ENERGY_PER_BUCKET = 100;
    static final int REACH = 16;
    /** A collector with nothing to pump looks for new oil this often. */
    private static final int RESCAN_TICKS = 200;
    private static final Map<TileEntityLiquidExtractor, Pool> POOLS = new WeakHashMap<>();
    private OilPump() { }

    /** What a search may walk through. */
    interface Cells {
        /** 2 oil source, 1 flowing oil, 0 air, -1 anything else. */
        int kind(BlockPos pos);
    }

    static Cells cells(World world) {
        return pos -> {
            if (!world.isBlockLoaded(pos)) return -1;
            IBlockState state = world.getBlockState(pos);
            Block block = state.getBlock();
            if (block instanceof IFluidBlock) {
                Fluid fluid = ((IFluidBlock) block).getFluid();
                if (fluid == null || !FluidUtil.testOil(fluid.getName())) return -1;
                return block.getMetaFromState(state) == 0 ? 2 : 1;
            }
            return block.isAir(state, world, pos) ? 0 : -1;
        };
    }

    /**
     * Oil sources connected to the starting cells, highest layer first and the farthest first within a
     * layer, so that emptying them in order never cuts the pool in two.
     */
    static List<BlockPos> sources(Cells cells, Collection<BlockPos> starts, BlockPos center, boolean throughAir) {
        List<BlockPos> found = new ArrayList<>();
        Set<BlockPos> seen = new HashSet<>();
        ArrayDeque<BlockPos> open = new ArrayDeque<>();
        for (BlockPos start : starts) if (seen.add(start)) open.add(start);
        int top = center.getY();
        while (!open.isEmpty()) {
            BlockPos pos = open.remove();
            int kind = cells.kind(pos);
            if (kind < 0 || kind == 0 && !throughAir) continue;
            if (kind == 2) found.add(pos);
            for (EnumFacing side : EnumFacing.VALUES) {
                BlockPos next = pos.offset(side);
                if (next.getY() < 0 || next.getY() > top || top - next.getY() > REACH
                        || Math.abs(next.getX() - center.getX()) > REACH
                        || Math.abs(next.getZ() - center.getZ()) > REACH) continue;
                if (seen.add(next)) open.add(next);
            }
        }
        found.sort(Comparator.<BlockPos>comparingInt(pos -> -pos.getY())
                .thenComparing(Comparator.<BlockPos>comparingDouble(pos -> center.distanceSq(pos)).reversed()));
        return found;
    }

    // ---- hand-held extractor ----

    /** Returns null when the player is not aiming at oil, so that GS handles the click. */
    public static ActionResult<ItemStack> use(World world, EntityPlayer player, EnumHand hand) {
        if (world.isRemote) return null;
        RayTraceResult hit = GSUtils.getRay(world, player, true);
        if (hit == null || hit.typeOfHit != RayTraceResult.Type.BLOCK) return null;
        Cells cells = cells(world);
        BlockPos aimed = hit.getBlockPos();
        if (cells.kind(aimed) != 2) return null;
        ItemStack tool = player.getHeldItem(hand);
        ActionResult<ItemStack> refused = new ActionResult<>(EnumActionResult.FAIL, tool);
        ItemElectricBase electric = (ItemElectricBase) tool.getItem();
        if (!player.capabilities.isCreativeMode && electric.getElectricityStored(tool) < ENERGY_PER_BUCKET) {
            tell(player, "newearth.oil.power");
            return refused;
        }
        BlockPos source = null;
        for (BlockPos pos : sources(cells, Collections.singleton(aimed), aimed, false))
            if (world.isBlockModifiable(player, pos)) { source = pos; break; }
        if (source == null) return refused;
        if (!store(player.inventory.mainInventory)) {
            tell(player, "newearth.oil.container");
            return refused;
        }
        world.setBlockToAir(source);
        player.inventoryContainer.detectAndSendChanges();
        if (!player.capabilities.isCreativeMode) electric.discharge(tool, ENERGY_PER_BUCKET, true);
        world.playSound(null, player.posX, player.posY, player.posZ, SoundEvents.ITEM_BUCKET_FILL, SoundCategory.PLAYERS, .6F, 1F);
        return new ActionResult<>(EnumActionResult.SUCCESS, tool);
    }

    private static void tell(EntityPlayer player, String key) {
        player.sendStatusMessage(new TextComponentTranslation(key), true);
    }

    /** Stores one whole bucket or nothing: canisters first, part-filled ones before empty ones, then a bucket. */
    static boolean store(NonNullList<ItemStack> inventory) {
        List<Integer> canisters = new ArrayList<>();
        int room = 0;
        for (int slot = 0; slot < inventory.size(); slot++) {
            ItemStack stack = inventory.get(slot);
            if (stack.getItem() != GCItems.oilCanister || stack.getCount() != 1 || stack.getItemDamage() <= 1) continue;
            canisters.add(slot);
            room += Math.min(stack.getItemDamage(), ItemCanisterGeneric.EMPTY) - 1;
        }
        if (room >= Fluid.BUCKET_VOLUME) {
            canisters.sort(Comparator.comparingInt(slot -> inventory.get(slot).getItemDamage()));
            int left = Fluid.BUCKET_VOLUME;
            for (int slot : canisters) {
                ItemStack stack = inventory.get(slot);
                int damage = Math.min(stack.getItemDamage(), ItemCanisterGeneric.EMPTY);
                int added = Math.min(left, damage - 1);
                stack.setItemDamage(damage - added);
                left -= added;
                if (left == 0) return true;
            }
        }
        int bucket = -1, free = -1;
        for (int slot = 0; slot < inventory.size(); slot++) {
            ItemStack stack = inventory.get(slot);
            if (stack.isEmpty()) { if (free < 0) free = slot; }
            else if (stack.getItem() == Items.BUCKET && (bucket < 0 || stack.getCount() == 1)) bucket = slot;
        }
        if (bucket < 0 || GCItems.bucketOil == null) return false;
        if (inventory.get(bucket).getCount() == 1) free = bucket;
        else if (free < 0) return false;
        else inventory.get(bucket).shrink(1);
        inventory.set(free, new ItemStack(GCItems.bucketOil));
        return true;
    }

    // ---- liquid collector block ----

    private static final class Pool {
        final ArrayDeque<BlockPos> queue = new ArrayDeque<>();
        long nextScan;
    }

    /** Takes over a finished cycle of the collector while there is oil under it. */
    public static boolean pumpPool(TileEntityLiquidExtractor machine) {
        World world = machine.getWorld();
        FluidTank tank = machine.waterTank;
        FluidStack held = tank.getFluid();
        if (held != null && !FluidUtil.testOil(held.getFluid().getName())) return false;
        Cells cells = cells(world);
        Pool pool = POOLS.computeIfAbsent(machine, key -> new Pool());
        BlockPos source = next(pool, cells);
        if (source == null && world.getTotalWorldTime() >= pool.nextScan) {
            pool.queue.addAll(sources(cells, below(machine), machine.getPos().down(), true));
            source = next(pool, cells);
            if (source == null) pool.nextScan = world.getTotalWorldTime() + RESCAN_TICKS;
        }
        if (source == null) return false;
        Fluid oil = ((IFluidBlock) world.getBlockState(source).getBlock()).getFluid();
        FluidStack bucket = new FluidStack(oil, Fluid.BUCKET_VOLUME);
        // Wait for room rather than spill the rest of the block.
        if (tank.fill(bucket, false) < bucket.amount) return true;
        tank.fill(bucket, true);
        pool.queue.remove();
        world.setBlockToAir(source);
        machine.markDirty();
        return true;
    }

    private static BlockPos next(Pool pool, Cells cells) {
        while (!pool.queue.isEmpty()) {
            if (cells.kind(pool.queue.peek()) == 2) return pool.queue.peek();
            pool.queue.remove();
        }
        return null;
    }

    /** The layer GS works on: 3x3 under the machine, two blocks wider for each range upgrade. */
    private static List<BlockPos> below(TileEntityLiquidExtractor machine) {
        int range = 1;
        IInventory inventory = machine;
        for (int slot = 3; slot < inventory.getSizeInventory(); slot++) {
            ItemStack upgrade = inventory.getStackInSlot(slot);
            if (upgrade.getItem() == GSItems.UPGRADES && upgrade.getMetadata() == 0) range += 2;
        }
        List<BlockPos> cells = new ArrayList<>();
        for (BlockPos pos : BlockPos.getAllInBox(machine.getPos().add(-range, -1, -range), machine.getPos().add(range, -1, range)))
            cells.add(pos.toImmutable());
        return cells;
    }
}
