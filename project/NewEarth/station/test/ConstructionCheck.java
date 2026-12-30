package newearth.preview;

import java.util.Arrays;
import java.util.HashSet;
import java.util.ArrayList;
import java.util.List;
import micdoodle8.mods.galacticraft.api.galaxies.CelestialBody;
import micdoodle8.mods.galacticraft.api.galaxies.GalaxyRegistry;
import galaxyspace.systems.SolarSystem.planets.overworld.recipes.AssemblyRecipes;
import micdoodle8.mods.galacticraft.api.recipe.CircuitFabricatorRecipes;
import micdoodle8.mods.galacticraft.api.recipe.CompressorRecipes;
import micdoodle8.mods.galacticraft.core.entities.player.GCPlayerStats;
import micdoodle8.mods.galacticraft.core.tile.TileEntityScreen;
import net.minecraft.block.state.BlockPistonStructureHelper;
import net.minecraft.block.state.IBlockState;
import net.minecraft.entity.player.EntityPlayerMP;
import net.minecraft.init.Blocks;
import net.minecraft.init.Items;
import net.minecraft.inventory.IInventory;
import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;
import net.minecraftforge.fluids.FluidRegistry;
import net.minecraftforge.fluids.FluidStack;
import net.minecraftforge.fluids.capability.CapabilityFluidHandler;
import net.minecraftforge.fluids.capability.IFluidHandler;
import net.minecraft.item.crafting.IRecipe;
import net.minecraft.item.crafting.FurnaceRecipes;
import net.minecraft.tileentity.TileEntity;
import net.minecraft.util.EnumFacing;
import net.minecraft.util.EnumHand;
import net.minecraft.util.math.BlockPos;
import net.minecraft.world.Explosion;
import net.minecraft.world.WorldServer;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.event.world.ExplosionEvent;
import net.minecraftforge.fml.common.registry.ForgeRegistries;
import net.minecraftforge.items.CapabilityItemHandler;
import net.minecraftforge.items.IItemHandler;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

/** Test fixtures for the construction routes of StationPlaytest. Never packaged in the station jar. */
final class ConstructionCheck {
    private static final Logger LOG = LogManager.getLogger("stationtest");
    private static BlockPos centre = new BlockPos(32, 154, -32);
    private static IItemHandler cached;

    private static void check(boolean test, String detail) {
        if (!test) throw new IllegalStateException(detail);
    }

    static void materials() {
        check(StationPreview.constructing(), "Requires construction profile");
        List<CelestialBody> bodies = new ArrayList<>(GalaxyRegistry.getRegisteredPlanets().values());
        bodies.addAll(GalaxyRegistry.getRegisteredMoons().values());
        int supported = 0;
        for (CelestialBody body : bodies) {
            if (!body.getReachable() || !net.minecraftforge.common.DimensionManager.isDimensionRegistered(body.getDimensionID()))
                continue;
            check(LiftSite.surface(body.getDimensionID()) != null, "Surface missing: " + body.getName());
            supported++;
        }
        LOG.info("ELIGIBLE {} landed surfaces", supported);
        check(LiftSite.FRAME.size() == 160 && new HashSet<>(LiftSite.FRAME).size() == 160, "Bad frame");
        check(StationBill.LINES.size() == 135 && Arrays.equals(StationBill.BY_GRADE, new int[]{16256,55153,219})
                && Arrays.equals(StationBill.TOTAL, new int[]{16987,8126,4818,8321,5809,8197,9750,9620,71628}),
                "Wrong total " + Arrays.toString(StationBill.BY_GRADE));
        int entries = 0;
        List<ItemStack> outputs = new ArrayList<>(FurnaceRecipes.instance().getSmeltingList().values());
        for (IRecipe recipe : ForgeRegistries.RECIPES) outputs.add(recipe.getRecipeOutput());
        for (IRecipe recipe : CompressorRecipes.getRecipeList()) outputs.add(recipe.getRecipeOutput());
        for (IRecipe recipe : AssemblyRecipes.getRecipeList()) outputs.add(recipe.getRecipeOutput());
        for (int i = 0; i < CircuitFabricatorRecipes.getRecipes().size(); i++)
            outputs.add(CircuitFabricatorRecipes.getOutput(i));
        outputs.removeIf(s -> s == null || s.isEmpty());
        int recipes = 0;
        StationBill scratch = new StationBill();
        for (StationBill.Line line : StationBill.LINES) {
            ItemStack icon = line.icon();
            check(!icon.isEmpty() && line.matches(icon), "Unusable material " + line.key);
            if (outputs.stream().anyMatch(line::matches)) recipes++;
            else LOG.info("Outside standard production: {} {}", line.key, icon.getDisplayName());
            if (line.battery) {
                ItemStack charged = line.icon().setStackDisplayName("保留");
                check(!line.matches(charged), "Named battery accepted");
                charged.setTagCompound(new net.minecraft.nbt.NBTTagCompound());
                charged.getTagCompound().setFloat("electricity", 12);
                check(!line.matches(charged), "Charged battery accepted");
            }
            for (int z = 0; z < 8; z++) if (line.need[z] > 0) {
                entries++;
                int need = line.need[z];
                int left = need;
                while (left > 0) {
                    ItemStack input = line.icon();
                    input.setCount(input.getMaxStackSize());
                    int expected = Math.min(input.getCount(), left);
                    check(scratch.accept(input, z, true) == expected && scratch.accept(input, z, false) == expected,
                            "Mismatch " + line.key);
                    left -= expected;
                }
                check(scratch.accept(icon, z, false) == 0, "Overpayment " + line.key);
            }
        }
        check(entries == 552 && scratch.complete(), "Bill not settled");
        StationBill copy = new StationBill();
        copy.load(scratch.save());
        check(copy.complete(), "Ledger roundtrip");
        StationBill paid = new StationBill();
        paid.settle();
        check(paid.complete() && Arrays.equals(paid.amounts, scratch.amounts), "Paid station owes again");
        // A reduction in one zone must not discard credit or let another item use it.
        StationBill.Line stone = StationBill.LINES.get(0);
        net.minecraft.nbt.NBTTagCompound old = scratch.save();
        old.getCompoundTag(stone.key).setInteger(StationBill.ZONE[0], stone.need[0] + 15);
        old.getCompoundTag(stone.key).setInteger(StationBill.ZONE[1], stone.need[1] - 10);
        copy.load(old);
        check(copy.complete(), "Surplus not reassigned");
        copy.load(copy.save());
        check(copy.complete() && copy.save().getCompoundTag(stone.key).getInteger("Surplus") == 5,
                "Surplus lost or duplicated");
        IRecipe recipe = ForgeRegistries.RECIPES.getValue(LiftBlocks.base.getRegistryName());
        check(recipe != null && recipe.getRecipeOutput().getCount() == 4
                && recipe.getRecipeOutput().getCount() * 40 == LiftSite.FRAME.size(), "Frame recipe");
        LOG.info("BILL {} entries, {} items, {} units, {} production matches", entries,
                StationBill.LINES.size(), StationBill.TOTAL[8], recipes);
    }

    static void frame(EntityPlayerMP p, String planet) {
        check(!p.isCreative() && StationPreview.constructing(), "Expected a survival character");
        WorldServer world = p.getServerWorld();
        if (planet.equals("moon")) {
            int dim = StationOrbit.body(OrbitSurface.MOON).getDimensionID();
            IInventory gear = GCPlayerStats.get(p).getExtendedInventory();
            String[] ids = {"oxygen_mask", "oxygen_gear", "oxygen_tank_heavy_full", "oxygen_tank_heavy_full"};
            for (int i = 0; i < ids.length; i++)
                gear.setInventorySlotContents(i, new ItemStack(Item.getByNameOrId("galacticraftcore:" + ids[i])));
            for (int i = 0; i < 4; i++)
                gear.setInventorySlotContents(i + 6, new ItemStack(Item.getByNameOrId("galacticraftplanets:thermal_padding"), 1, i));
            String[] suit = {"feet", "legs", "chest", "head"};
            for (int i = 0; i < suit.length; i++)
                p.inventory.armorInventory.set(i, new ItemStack(Item.getByNameOrId("galaxyspace:space_suit_" + suit[i])));
            world = p.getServer().getWorld(dim);
        }
        boolean coast = "coast".equals(planet);
        if (coast) {
            // Rest the demo on the island, leaving existing terrain and structures intact.
            int level = 64;
            for (int cx = 0; cx < 4; cx++) for (int cz = -4; cz <= 0; cz++) world.getChunk(cx, cz);
            for (int x = 21; x <= 43; x++) for (int z = -40; z <= -10; z++)
                level = Math.max(level, world.getHeight(x, z));
            centre = new BlockPos(32, level + 2, -32);
        }
        for (int x = -11; x <= 11; x++) for (int z = -8; z <= 22; z++) {
            BlockPos floor = centre.add(x, -2, z);
            check(world.isAirBlock(floor), "Test plot occupied");
            boolean edge = Math.abs(x) == 11 || z == -8 || z == 22;
            boolean strip = z > 13 && Math.abs(x) == 3;
            world.setBlockState(floor, strip ? LiftTerminal.cobalt : edge ? LiftTerminal.frame : LiftTerminal.deck, 2);
            if (coast && (Math.abs(x) == 10 || x == 0) && (z == -7 || z == 7 || z == 21)) {
                BlockPos foot = floor.down();
                while (foot.getY() > 1 && world.isAirBlock(foot)) {
                    world.setBlockState(foot, LiftTerminal.lattice, 2);
                    foot = foot.down();
                }
            }
        }
        double x = centre.getX() + .5, y = centre.getY() - 1, z = centre.getZ() + 16.6;
        if (p.world != world) p.changeDimension(world.provider.getDimension(),
                (target, entity, a) -> entity.setPositionAndRotation(x, y, z, 180, 0));
        check(p.world == world, "Surface did not load");
        p.connection.setPlayerLocation(x, y, z, 180, -13);
        BlockPos last = centre.add(0, -1, 12);
        for (BlockPos pos : LiftSite.FRAME) if (!last.equals(centre.add(pos)))
            world.setBlockState(centre.add(pos), LiftBlocks.base.getDefaultState(), 2);
        check(LiftSite.find(world, last) == null, "Incomplete frame matched");
        BlockPos box = centre.add(2, 0, 3);
        world.setBlockState(box, Blocks.CHEST.getDefaultState(), 2);
        ((IInventory)world.getTileEntity(box)).setInventorySlotContents(0, new ItemStack(Items.EMERALD, 7));
        p.setHeldItem(EnumHand.MAIN_HAND, new ItemStack(LiftBlocks.base));
        p.getHeldItemMainhand().onItemUse(p, world, last.west(), EnumHand.MAIN_HAND, EnumFacing.EAST, 1, .5F, .5F);
        check(p.getHeldItemMainhand().isEmpty() && world.getBlockState(last).getBlock() == LiftBlocks.base,
                "Last block not used");
    }

    static void blocked(EntityPlayerMP p) {
        WorldServer w = p.getServerWorld();
        BlockPos box = centre.add(2, 0, 3);
        check(((IInventory)w.getTileEntity(box)).getStackInSlot(0).getCount() == 7, "Chest overwritten");
        BlockPos last = centre.add(0, -1, 12);
        check(centre.equals(LiftSite.find(w, last)) && w.isAirBlock(centre.add(5, 0, 8)), "Partial assembly");
        ((IInventory)w.getTileEntity(box)).clear();
        w.setBlockToAir(box);
        // A spawn tick may put livestock on the upper frame. Move only animals
        // in the disposable test plot to the spare strip, leaving game rules alone.
        net.minecraft.util.math.AxisAlignedBB plot =
                new net.minecraft.util.math.AxisAlignedBB(-9, -1, -6, 10, 7, 16).offset(centre);
        for (net.minecraft.entity.EntityLiving mob : w.getEntitiesWithinAABB(net.minecraft.entity.EntityLiving.class, plot)) {
            LOG.info("Clearing test plot for retry: {}", mob);
            mob.setPositionAndUpdate(centre.getX() + 6.5, centre.getY() - 1, centre.getZ() + 20.5);
        }
        check(p.getHeldItemMainhand().isEmpty() && !p.isSneaking(), "Retry needs an empty hand");
        LiftBlocks.base.onBlockActivated(w, last, w.getBlockState(last), p, EnumHand.MAIN_HAND, EnumFacing.SOUTH, .5F, .5F, 1);
        check(w.getBlockState(centre.add(5, 0, 8)).getBlock() == LiftBlocks.terminal, "Free plot did not assemble: " + w.getEntitiesWithinAABB(net.minecraft.entity.EntityLivingBase.class, plot));
        p.inventory.setInventorySlotContents(15, new ItemStack(Blocks.STONE, 64));
        p.inventory.setInventorySlotContents(16, new ItemStack(Blocks.STONE, 3).setStackDisplayName("保留"));
        p.inventory.setInventorySlotContents(17, new ItemStack(Items.DIAMOND, 4));
        p.inventory.setInventorySlotContents(18, new ItemStack(Blocks.STONE, 10));
        p.inventory.setInventorySlotContents(19, new ItemStack(Items.REDSTONE, 63));
        p.inventory.setInventorySlotContents(20, new ItemStack(Items.GOLD_INGOT, 19));
        LOG.info("FRAME at {} in {} protected chest, retry successful", centre, p.dimension);
    }

    static void restore(BlockPos origin) {
        check(origin.getX() == 32 && origin.getZ() == -32, "Unexpected fixture");
        centre = origin;
    }

    static void focus(EntityPlayerMP p) {
        p.connection.setPlayerLocation(36.48, centre.getY(), -20.45, -158, -5);
    }

    static void remodel(EntityPlayerMP p, boolean orbit) {
        WorldServer w = p.getServerWorld();
        BlockPos at = orbit ? LiftSite.DOCK : centre;
        BlockPos call = LiftSite.call(at), label = at.add(2, 1, 6);
        check(StationPreview.constructing() && OrbitalLift.callScreen(w, call)
                && OrbitalLift.button(w, call) == orbit && StationDisplays.named(w.getTileEntity(label)),
                "Expected registered call screen and separate nameplate");
        List<BlockPos> fixed = orbit ? Arrays.asList(call, LiftSite.ORBIT_FREIGHT)
                : Arrays.asList(call, at.add(5, 0, 8), at.add(-5, 1, 7));
        for (BlockPos pos : fixed) {
            TileEntity original = w.getTileEntity(pos);
            check(original != null && !p.interactionManager.tryHarvestBlock(pos) && w.getTileEntity(pos) == original,
                    "Lost lift control at " + pos);
        }
        Explosion blast = new Explosion(w, null, call.getX(), call.getY(), call.getZ(), 1, false, true);
        blast.getAffectedBlockPositions().addAll(fixed);
        blast.getAffectedBlockPositions().add(label);
        MinecraftForge.EVENT_BUS.post(new ExplosionEvent.Detonate(w, blast, new ArrayList<>()));
        check(blast.getAffectedBlockPositions().equals(Arrays.asList(label)), "Blast protection scope");
        check(!new BlockPistonStructureHelper(w, call.south(), EnumFacing.NORTH, true).canMove()
                && new BlockPistonStructureHelper(w, label.south(), EnumFacing.NORTH, true).canMove(),
                "Piston did not distinguish call screen from nameplate");
        LOG.info("PROTECTED {} in dim {} · mining, blast list, piston", fixed, p.dimension);
        if (orbit) return;

        IBlockState screen = w.getBlockState(label);
        check(p.interactionManager.tryHarvestBlock(label) && w.setBlockState(label, screen)
                && !StationDisplays.named(w.getTileEntity(label)) && p.interactionManager.tryHarvestBlock(label),
                "Nameplate or player screen locked");
        TileEntityScreen button = (TileEntityScreen) w.getTileEntity(call);
        int channel = button.imageType;
        w.setBlockState(call.up(), screen);
        TileEntityScreen adjacent = (TileEntityScreen) w.getTileEntity(call.up());
        adjacent.changeChannel();
        check(!button.isMultiscreen && !adjacent.isMultiscreen && button.imageType == channel,
                "Call screen joined a custom display");
        w.setBlockState(call.up(2), screen);
        adjacent.changeChannel();
        check(adjacent.isMultiscreen && adjacent.connectedUp && !adjacent.connectedDown
                && !button.isMultiscreen && button.imageType == channel, "Cannot join ordinary screens above button");
        LOG.info("SCREEN independent call channel, adjacent player screens joined");
        BlockPos floor = at.add(0, -1, 8), wall = at.add(9, 1, 11);
        check(p.interactionManager.tryHarvestBlock(wall) && w.setBlockState(wall, Blocks.GLASS.getDefaultState()),
                "Cannot remodel wall");
        check(p.interactionManager.tryHarvestBlock(floor) && !OrbitalLift.supported(w, at)
                && w.setBlockState(floor, Blocks.STONE_SLAB.getStateFromMeta(8)) && OrbitalLift.supported(w, at),
                "Expected unsupported gap and supported top slab");
        LOG.info("REMODEL replaced wall, landing floor and adjacent GC screen");
    }

    static void transitFloor(EntityPlayerMP p, boolean restore) {
        // Only the disposable copy of the eight-item handoff has the replacement top slab.
        if (!StationPreview.SAMPLE) return;
        WorldServer w = p.getServer().getWorld(0);
        BlockPos floor = centre.add(0, -1, 8);
        if (restore) {
            check(p.dimension == 0 && w.isAirBlock(floor) && w.setBlockState(floor, Blocks.STONE_SLAB.getStateFromMeta(8)),
                    "Return crossing stalled or remodel overwritten");
        } else {
            check(p.dimension != 0 && !OrbitalLift.parked(p.dimension)
                    && w.getBlockState(floor).getBlock() == Blocks.STONE_SLAB && w.setBlockToAir(floor),
                    "Expected the remodelled floor after departure");
        }
        LOG.info("TRANSIT landing floor {} during descent", restore ? "restored" : "removed");
    }

    static void board(EntityPlayerMP p) {
        cached = handler(p.getServerWorld(), centre.add(-5, 1, 7));
        check(cached.getStackInSlot(0).getCount() == 16, "Missing ground freight on boarding");
        p.connection.setPlayerLocation(32.5, centre.getY(), -21.5, 180, 0);
    }
    private static IItemHandler handler(WorldServer w, BlockPos pos) {
        TileEntity tile = w.getTileEntity(pos);
        check(tile instanceof LiftBlocks.Port, "Missing port at " + pos);
        return tile.getCapability(CapabilityItemHandler.ITEM_HANDLER_CAPABILITY, EnumFacing.DOWN);
    }

    static void feed(EntityPlayerMP p) {
        check(p.inventory.getStackInSlot(15).isEmpty() && p.inventory.getStackInSlot(16).getCount() == 3
                && p.inventory.getStackInSlot(17).getCount() == 4, "Wrong inventory debit");
        IItemHandler input = handler(p.getServerWorld(), centre.add(5, 0, 8));
        check(input.extractItem(0, 1, false).isEmpty(), "Engineering payments cannot be withdrawn");
        for (int i = 0; i < 126; i++)
            check(input.insertItem(0, new ItemStack(Blocks.STONE, 64), false).isEmpty(), "Bulk stone");
        input.insertItem(0, new ItemStack(Blocks.STONE, 57), false);
        // Leave 64 redstone and 16 gold for the shift-click and hopper checks.
        for (int i = 0; i < 7; i++)
            check(input.insertItem(0, new ItemStack(Items.REDSTONE, 64), false).isEmpty(), "Bulk redstone");
        check(input.insertItem(0, new ItemStack(Items.GOLD_INGOT, 64), false).isEmpty(), "Bulk gold");
        check(input.insertItem(0, new ItemStack(Items.GOLD_INGOT, 48), false).isEmpty(), "Remaining gold");
        ItemStack batch = new ItemStack(Blocks.STONE, 10);
        check(input.insertItem(0, batch, true).getCount() == 3 && batch.getCount() == 10,
                "Pipe simulation changed the source or overestimated the remaining capacity");
    }

    static void hopper(EntityPlayerMP p, boolean inspect) {
        BlockPos at = centre.add(5, 0, 9);
        WorldServer world = p.getServerWorld();
        if (!inspect) {
            check(world.isAirBlock(at), "Hopper test position occupied");
            world.setBlockState(at, Blocks.HOPPER.getDefaultState()
                    .withProperty(net.minecraft.block.BlockHopper.FACING, EnumFacing.NORTH), 3);
        }
        IInventory funnel = (IInventory)world.getTileEntity(at);
        if (!inspect) {
            funnel.setInventorySlotContents(0, new ItemStack(Items.DIAMOND, 4));
            funnel.setInventorySlotContents(1, new ItemStack(Items.REDSTONE, 4));
            funnel.markDirty();
            return;
        }
        check(funnel.getStackInSlot(0).getCount() == 4 && funnel.getStackInSlot(1).getCount() == 3,
                "Hopper took rejected items or exceeded the remaining requirement");
        check(p.inventory.getItemStack().isEmpty() && p.inventory.getStackInSlot(16).getCount() == 3
                && p.inventory.getStackInSlot(17).getCount() == 4 && p.inventory.getStackInSlot(18).getCount() == 3
                && p.inventory.getStackInSlot(19).isEmpty() && p.inventory.getStackInSlot(20).getCount() == 3,
                "Manual delivery did not conserve inventory");
        LOG.info("PAYMENT drag 64, right-click 1, cursor surplus 3, shift surplus 3, hopper paid 1 and retained 3 + 4 rejected");
        funnel.clear();
        world.setBlockToAir(at);
        for (int i = 18; i <= 20; i++) p.inventory.setInventorySlotContents(i, ItemStack.EMPTY);
        p.inventory.markDirty();
    }

    static void fill(EntityPlayerMP p, boolean finish) {
        IItemHandler input = handler(p.getServerWorld(), centre.add(5, 0, 8));
        for (StationBill.Line line : StationBill.LINES) {
            if (!finish && (line.grade == 3 || line.tier > 3)) continue;
            int count = 0;
            for (;;) {
                ItemStack stack = line.icon();
                stack.setCount(stack.getMaxStackSize());
                int n = stack.getCount() - input.insertItem(0, stack, false).getCount();
                if (n == 0) break;
                count += n;
                check(count <= line.required(-1), "Runaway input " + line.name);
            }
        }
    }

    // Make a playable handoff, with the last eight machines in the player's inventory.
    // This helper runs exclusively in a new check world, after the shared ledger tests.
    static void sample(EntityPlayerMP p, int[] delivered) {
        IItemHandler input = handler(p.getServerWorld(), centre.add(5, 0, 8));
        String[] reserve = {"旋转推进器", "显示屏", "通讯雷达", "终极电池", "重力单元",
                "冬眠舱", "高级燃料装载机", "高级元件制造台"};
        for (StationBill.Line line : StationBill.LINES) {
            ItemStack stack = line.icon();
            int slot = Arrays.asList(reserve).indexOf(line.name);
            int remain = line.required(-1) - line.delivered(delivered, -1);
            if (slot >= 0 && remain > 0) {
                p.inventory.setInventorySlotContents(slot, stack.copy());
                remain--;
            }
            while (remain > 0) {
                stack.setCount(Math.min(remain, stack.getMaxStackSize()));
                check(input.insertItem(0, stack, false).isEmpty(), "Could not stage " + line.name);
                remain -= stack.getCount();
            }
        }
        p.inventory.setInventorySlotContents(16, new ItemStack(Items.BREAD, 16));
        p.inventory.setInventorySlotContents(17, new ItemStack(Items.DIAMOND, 16));
        p.inventory.markDirty();
        p.inventoryContainer.detectAndSendChanges();
        p.getServerWorld().setWorldTime(1000);
        focus(p);
    }

    private static void air(WorldServer w) {
        BlockPos cabin = new BlockPos(0, 45, 12), outside = cabin.down(9);
        check(StationAir.supplied(w, cabin) && !StationAir.supplied(w, outside)
                && !StationAir.supplied(w.getMinecraftServer().getWorld(0), cabin), "Public pressure bounds");
        micdoodle8.mods.galacticraft.core.fluid.OxygenPressureProtocol.onEdgeBlockUpdated(w, cabin);
        micdoodle8.mods.galacticraft.core.fluid.OxygenPressureProtocol.onEdgeBlockUpdated(w, outside);
        try {
            java.lang.reflect.Field field = micdoodle8.mods.galacticraft.core.tick.TickHandlerServer.class
                    .getDeclaredField("edgeChecks");
            field.setAccessible(true);
            Object queue = ((java.util.Map<?, ?>)field.get(null)).get(w.provider.getDimension());
            check(queue instanceof java.util.Set && ((java.util.Set<?>)queue).contains(outside)
                    && !((java.util.Set<?>)queue).contains(cabin), "GC edge checks escaped public boundary");
        } catch (ReflectiveOperationException ex) { throw new AssertionError(ex); }
        IBlockState initial = w.getBlockState(cabin), vacuum = w.getBlockState(outside);
        check(initial.getBlock() == micdoodle8.mods.galacticraft.core.GCBlocks.breatheableAir
                || initial.getBlock() == micdoodle8.mods.galacticraft.core.GCBlocks.brightBreatheableAir, "Cabin missing");
        try {
            w.setBlockState(cabin, Blocks.STONE.getDefaultState(), 2);
            StationServices.heat(w.getChunk(cabin), true);
            check(w.getBlockState(cabin).getBlock() == Blocks.STONE, "Furniture overwritten");
            for (net.minecraft.block.Block air : new net.minecraft.block.Block[]{
                    Blocks.AIR, micdoodle8.mods.galacticraft.core.GCBlocks.brightAir}) {
                w.setBlockState(cabin, air.getDefaultState(), 2);
                StationServices.heat(w.getChunk(cabin), true);
                check(w.getBlockState(cabin) == (air == Blocks.AIR
                        ? micdoodle8.mods.galacticraft.core.GCBlocks.breatheableAir
                        : micdoodle8.mods.galacticraft.core.GCBlocks.brightBreatheableAir).getStateFromMeta(1)
                        && w.getBlockState(outside) == vacuum, "Cabin heat and vacuum");
            }
        } finally { w.setBlockState(cabin, initial, 2); }
        LOG.info("PUBLIC AIR cabin, bright air, furniture, vacuum and native GC checks OK");
    }

    static void route(EntityPlayerMP p, boolean arrived, int orbit) {
        WorldServer moon = p.getServerWorld();
        LiftSite site = new LiftSite(p.dimension, centre, OrbitSurface.MOON);
        check(site.dimension != 0, "Expected the second elevator on the Moon");
        WorldServer earth = p.getServer().getWorld(0);
        earth.getChunk(site.freight());
        IItemHandler home = handler(earth, site.freight()), remote = handler(moon, site.freight());
        check(home.getStackInSlot(1).getCount() == 23, "Original freight lost after moving station");
        if (!arrived) {
            check(remote.getStackInSlot(1).isEmpty() && remote.insertItem(1,
                    new ItemStack(Items.COAL, 11), false).isEmpty(), "Second hold shares freight");
            StationProject.dispatch(p, site.terminal(), site.dimension, site.centre, false);
            check(StationProject.dispatching(), "Ground request refused");
            return;
        }
        WorldServer station = p.getServer().getWorld(orbit);
        check(!StationProject.dispatching() && OrbitalLift.linked(site, orbit) &&
                ((micdoodle8.mods.galacticraft.api.world.IOrbitDimension)station.provider)
                        .getPlanetIdToOrbit() == site.dimension, "GC fall route still targets Earth");
        check(micdoodle8.mods.galacticraft.core.dimension.SpaceStationWorldData
                .getStationData(station, orbit, null).getHomePlanet() == site.dimension, "Wrong GC star map");
        check(remote.getStackInSlot(1).getItem() == Items.COAL && remote.getStackInSlot(1).getCount() == 11,
                "Remote order changed");
        int last = remote.getSlots() - 1;
        check(last == 215 && remote.getStackInSlot(last).isEmpty(), "Expected four freight pages");
        ItemStack sample = new ItemStack(Items.DIAMOND, 13).setStackDisplayName("末格样本");
        check(remote.insertItem(last, sample.copy(), true).isEmpty() && remote.getStackInSlot(last).isEmpty(),
                "Simulated freight insertion changed cargo");
        check(remote.insertItem(last, sample.copy(), false).isEmpty() && home.getStackInSlot(last).isEmpty(),
                "Last slot unavailable or shared across sites");
        check(remote.extractItem(last, 4, true).getCount() == 4
                && ItemStack.areItemStacksEqual(sample, remote.extractItem(last, 64, false))
                && remote.getStackInSlot(last).isEmpty(), "Last slot quantity or tag changed");
        LOG.info("FREIGHT slot 216: simulated and real pipe access, separate holds OK");
        checkFluids(moon, earth, site.freight());
        LOG.info("BERTH Earth to Moon, independent holds, star map and return route OK");
    }

    private static void checkFluids(WorldServer moon, WorldServer earth, BlockPos pos) {
        IFluidHandler h = moon.getTileEntity(pos).getCapability(CapabilityFluidHandler.FLUID_HANDLER_CAPABILITY, EnumFacing.NORTH);
        IFluidHandler other = earth.getTileEntity(pos).getCapability(CapabilityFluidHandler.FLUID_HANDLER_CAPABILITY, EnumFacing.DOWN);
        check(h != null && other != null && h.getTankProperties().length == 4
                && h.drain(1, false) == null && other.drain(1, false) == null, "Expected empty test tanks");
        FluidStack water = new FluidStack(FluidRegistry.WATER, 33000);
        FluidStack lava = new FluidStack(FluidRegistry.LAVA, 70000);
        check(h.fill(water, false) == 33000 && h.drain(1, false) == null && h.fill(water, true) == 33000,
                "Water simulation or split failed");
        check(h.fill(lava, false) == 64000 && h.fill(lava, true) == 64000 && h.fill(lava, true) == 0
                && h.fill(water, true) == 31000 && other.drain(1, false) == null, "Overflow or crossed sites");
        FreightTanks copy = new FreightTanks(() -> {});
        copy.load(StationProject.fluids(moon, pos).save());
        check(copy.drain(lava, true).amount == 64000 && copy.drain(90000, true).amount == 64000,
                "Tank serialization changed contents");
        check(h.drain(lava, false).amount == 64000 && h.drain(lava, true).amount == 64000
                && h.drain(90000, true).amount == 64000 && h.drain(1, false) == null, "Wrong drainage");
        LOG.info("TANKS simulated, split, full, separate holds, save and drain OK");
    }

    static void freight(EntityPlayerMP p, String step) {
        WorldServer w = p.getServerWorld();
        IItemHandler h = handler(w, step.equals("orbit") ? LiftSite.ORBIT_FREIGHT : centre.add(-5, 1, 7));
        if (step.equals("ground")) {
            ItemStack batch = new ItemStack(Items.DIAMOND, 16).setStackDisplayName("地面样本");
            check(h.insertItem(0, batch, false).isEmpty() && h.getStackInSlot(0).getCount() == 16, "Cargo input");
        } else if (step.equals("locked")) {
            check(cached != null && cached.extractItem(0, 1, false).isEmpty() && h.getStackInSlot(0).isEmpty()
                    && !h.insertItem(1, new ItemStack(Items.EMERALD), false).isEmpty(), "Cargo unlocked during trip");
        } else if (step.equals("orbit")) {
            check(p.isEntityAlive() && p.getHealth() > 0, "Passenger did not survive in transit");
            net.minecraft.util.math.AxisAlignedBB deck = new net.minecraft.util.math.AxisAlignedBB(
                    .2, 44.00, .2, .8, 45.8, .8);
            check(micdoodle8.mods.galacticraft.core.util.OxygenUtil.isAABBInBreathableAirBlock(w, deck, true)
                    && micdoodle8.mods.galacticraft.core.util.OxygenUtil.isAABBInBreathableAirBlock(w, deck, false)
                    && !micdoodle8.mods.galacticraft.core.util.OxygenUtil.isAABBInBreathableAirBlock(w,
                            deck.offset(0, -8, 0), true), "Cabin air bounds");
            air(w);
            LOG.info("CABIN pressure and oxygen on deck, vacuum underneath, health={}", p.getHealth());
            unload(p, h);
            check(h.insertItem(1, new ItemStack(Items.EMERALD, 23), false).isEmpty(), "Return freight");
        } else {
            check(h.getStackInSlot(1).getCount() == 23 && h.getStackInSlot(0).isEmpty()
                    && p.getDistanceSq(32.5, centre.getY(), -21.5) < 8, "Wrong return site or cargo");
        }
        LOG.info("HOLD {} at {} · dim {}", step, p.getPositionVector(), p.dimension);
    }

    private static void unload(EntityPlayerMP p, IItemHandler h) {
        WorldServer world = p.getServerWorld();
        BlockPos pos = LiftSite.ORBIT_FREIGHT;
        IInventory receiver = (IInventory)world.getTileEntity(StationProject.RECEIVER);
        check(receiver != null && receiver.getSizeInventory() == 15, "Missing central unloader");
        for (int i = 0; i < receiver.getSizeInventory(); i++)
            check(receiver.getStackInSlot(i).isEmpty(), "Test receiver already in use");
        check(p.getHeldItemMainhand().isEmpty(), "Unloading requires an empty hand");
        boolean sneaking = p.isSneaking();
        try {
            p.setSneaking(true);
            for (int i = 1; i < receiver.getSizeInventory(); i++)
                receiver.setInventorySlotContents(i, new ItemStack(Items.IRON_INGOT, 64));
            receiver.setInventorySlotContents(1, new ItemStack(Items.DIAMOND, 60).setStackDisplayName("地面样本"));
            for (int n = 0; n < 2; n++) {
                check(LiftBlocks.freight.onBlockActivated(world, pos, world.getBlockState(pos), p,
                        EnumHand.MAIN_HAND, EnumFacing.WEST, .5F, .5F, .5F), "Transfer click ignored");
                check(receiver.getStackInSlot(1).getCount() == 64 && h.getStackInSlot(0).getCount() == 12
                        && receiver.getStackInSlot(0).isEmpty(), "Full receiver lost or duplicated freight");
            }
            receiver.clear();
            StationProject.unload(p, pos);
            StationProject.unload(p, pos);
            ItemStack s = receiver.getStackInSlot(1);
            check(h.getStackInSlot(0).isEmpty() && s.getCount() == 12 && s.getItem() == Items.DIAMOND
                    && s.getDisplayName().equals("地面样本") && receiver.getStackInSlot(2).isEmpty(),
                    "Wrong cargo or duplicate after retry");
            LOG.info("TRANSFER Y44 to Y126: 4 + 12, battery slot untouched, repeated unload OK");
        } finally {
            p.setSneaking(sneaking);
            receiver.clear();
            receiver.markDirty();
        }
    }
}
