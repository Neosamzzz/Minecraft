package newearth;

import java.util.Optional;
import micdoodle8.mods.galacticraft.api.item.IItemElectric;
import micdoodle8.mods.galacticraft.core.energy.EnergyConfigHandler;
import micdoodle8.mods.galacticraft.core.util.FluidUtil;
import net.minecraft.block.*;
import net.minecraft.block.material.Material;
import net.minecraft.block.properties.PropertyBool;
import net.minecraft.block.properties.PropertyDirection;
import net.minecraft.block.state.*;
import net.minecraft.entity.EntityLivingBase;
import net.minecraft.entity.player.*;
import net.minecraft.init.Blocks;
import net.minecraft.inventory.*;
import net.minecraft.item.*;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.tileentity.*;
import net.minecraft.util.*;
import net.minecraft.util.math.BlockPos;
import net.minecraft.world.World;
import net.minecraftforge.common.capabilities.Capability;
import net.minecraftforge.energy.*;
import net.minecraftforge.fluids.*;
import net.minecraftforge.fluids.capability.*;
import net.minecraftforge.oredict.DyeUtils;

/** Spins oil into wool: one bucket makes eight, paper makes white wool and dye selects a colour. */
public final class WoolMachine extends BlockContainer {
    public static final String ID = "wool_machine";
    static final PropertyDirection FACING = BlockHorizontal.FACING;
    static final PropertyBool ACTIVE = PropertyBool.create("active");

    public WoolMachine() {
        super(Material.IRON);
        setDefaultState(blockState.getBaseState().withProperty(FACING, EnumFacing.NORTH).withProperty(ACTIVE, false));
    }

    @Override protected BlockStateContainer createBlockState() { return new BlockStateContainer(this, FACING, ACTIVE); }
    @Override public IBlockState getStateFromMeta(int meta) {
        return getDefaultState().withProperty(FACING, EnumFacing.byHorizontalIndex(meta & 3)).withProperty(ACTIVE, (meta & 4) != 0);
    }
    @Override public int getMetaFromState(IBlockState state) {
        return state.getValue(FACING).getHorizontalIndex() | (state.getValue(ACTIVE) ? 4 : 0);
    }
    @Override public int damageDropped(IBlockState state) { return 0; }
    @Override public int getLightValue(IBlockState state, net.minecraft.world.IBlockAccess world, BlockPos pos) {
        return state.getValue(ACTIVE) ? 7 : 0;
    }
    @Override public void onBlockPlacedBy(World world, BlockPos pos, IBlockState state, EntityLivingBase placer, ItemStack stack) {
        world.setBlockState(pos, state.withProperty(FACING, placer.getHorizontalFacing().getOpposite()), 2);
    }
    @Override public TileEntity createNewTileEntity(World world, int meta) { return new Tile(); }
    @Override public EnumBlockRenderType getRenderType(IBlockState state) { return EnumBlockRenderType.MODEL; }
    @Override public boolean onBlockActivated(World world, BlockPos pos, IBlockState state, EntityPlayer player,
            EnumHand hand, EnumFacing facing, float x, float y, float z) {
        if (world.isRemote) return true;
        TileEntity tile = world.getTileEntity(pos);
        if (!(tile instanceof Tile)) return true;
        if (Tile.holdsOil(player.getHeldItem(hand))
                && net.minecraftforge.fluids.FluidUtil.interactWithFluidHandler(player, hand, ((Tile) tile).intake)) return true;
        player.openGui(NewEarth.instance, ManufacturingGuiHandler.WOOL_GUI_ID, world, pos.getX(), pos.getY(), pos.getZ());
        return true;
    }
    @Override public void breakBlock(World world, BlockPos pos, IBlockState state) {
        TileEntity tile = world.getTileEntity(pos);
        if (tile instanceof Tile) InventoryHelper.dropInventoryItems(world, pos, (Tile) tile);
        super.breakBlock(world, pos, state);
    }

    public static final class Tile extends TileEntityLockable implements ITickable, ISidedInventory {
        public static final int OIL_SLOT = 0, OUTPUT_SLOT = 1, DYE_SLOT = 2, BATTERY_SLOT = 3, SIZE = 4;
        public static final int TANK_CAPACITY = 8000, OIL_PER_BATCH = Fluid.BUCKET_VOLUME, WOOL_PER_BATCH = 8;
        public static final int ENERGY_CAPACITY = 20000, ENERGY_MAX_RECEIVE = 200, ENERGY_PER_TICK = 40, PROCESS_TIME = 100;
        public static final int STATUS_NO_OIL = 0, STATUS_WORKING = 1, STATUS_NO_POWER = 2, STATUS_FULL = 3, STATUS_IDLE = 4;
        /** The window stays lit through short power dips so that the chunk is not redrawn every tick. */
        private static final int WINDOW_HOLD = 20;
        private static final int[] SLOTS = {OIL_SLOT, OUTPUT_SLOT, DYE_SLOT};

        private final NonNullList<ItemStack> inventory = NonNullList.withSize(SIZE, ItemStack.EMPTY);
        private final Battery energy = new Battery();
        final net.minecraftforge.items.IItemHandler automation = new net.minecraftforge.items.wrapper.SidedInvWrapper(this, EnumFacing.DOWN);
        private int oil, processTicks, status, idleTicks;

        /** Pipes and containers may only add oil. */
        final IFluidHandler intake = new IFluidHandler() {
            @Override public IFluidTankProperties[] getTankProperties() {
                Fluid fluid = oilFluid();
                return new IFluidTankProperties[] {new FluidTankProperties(oil == 0 || fluid == null ? null
                        : new FluidStack(fluid, oil), TANK_CAPACITY, true, false)};
            }
            @Override public int fill(FluidStack resource, boolean doFill) {
                if (!oil(resource)) return 0;
                int added = Math.min(resource.amount, TANK_CAPACITY - oil);
                if (doFill && added > 0) { oil += added; markDirty(); }
                return added;
            }
            @Override public FluidStack drain(FluidStack resource, boolean doDrain) { return null; }
            @Override public FluidStack drain(int maxDrain, boolean doDrain) { return null; }
        };

        static boolean oil(FluidStack fluid) {
            return fluid != null && fluid.amount > 0 && FluidUtil.testOil(fluid.getFluid().getName());
        }
        public static Fluid oilFluid() {
            return FluidRegistry.getFluid(micdoodle8.mods.galacticraft.core.util.ConfigManagerCore.useOldOilFluidID ? "oilgc" : "oil");
        }
        public static boolean holdsOil(ItemStack stack) {
            return !stack.isEmpty() && oil(net.minecraftforge.fluids.FluidUtil.getFluidContained(stack));
        }
        /** Paper is the only input for white wool. */
        public static EnumDyeColor dye(ItemStack stack) {
            if (stack.isEmpty()) return null;
            if (stack.getItem() == net.minecraft.init.Items.PAPER) return EnumDyeColor.WHITE;
            Optional<EnumDyeColor> color = DyeUtils.colorFromStack(stack);
            return color.isPresent() && color.get() != EnumDyeColor.WHITE ? color.get() : null;
        }

        private void pour() {
            ItemStack container = inventory.get(OIL_SLOT);
            if (oil >= TANK_CAPACITY || container.getCount() != 1 || !holdsOil(container)) return;
            FluidActionResult result = net.minecraftforge.fluids.FluidUtil.tryEmptyContainer(container, intake, TANK_CAPACITY - oil, null, true);
            if (result.isSuccess()) { inventory.set(OIL_SLOT, result.getResult()); markDirty(); }
        }

        private void charge() {
            ItemStack battery = inventory.get(BATTERY_SLOT);
            int room = Math.min(ENERGY_MAX_RECEIVE, ENERGY_CAPACITY - energy.getEnergyStored());
            if (battery.isEmpty() || room <= 0) return;
            if (battery.getItem() instanceof IItemElectric) {
                IItemElectric electric = (IItemElectric) battery.getItem();
                float limit = Math.min(electric.getMaxElectricityStored(battery), room * EnergyConfigHandler.RF_RATIO);
                int offered = Math.min(room, ManufacturingTile.forgeEnergyFromJoules(electric.discharge(battery, limit, false)));
                if (offered <= 0) return;
                float taken = electric.discharge(battery, offered * EnergyConfigHandler.RF_RATIO, true);
                energy.receiveEnergy(Math.min(room, ManufacturingTile.forgeEnergyFromJoules(taken)), false);
                return;
            }
            IEnergyStorage source = battery.getCapability(CapabilityEnergy.ENERGY, null);
            if (source != null && source.canExtract()) energy.receiveEnergy(source.extractEnergy(room, false), false);
        }

        private ItemStack product() {
            EnumDyeColor color = dye(inventory.get(DYE_SLOT));
            return color == null ? ItemStack.EMPTY : new ItemStack(Blocks.WOOL, WOOL_PER_BATCH, color.getMetadata());
        }
        private boolean fits(ItemStack product) {
            ItemStack present = inventory.get(OUTPUT_SLOT);
            return present.isEmpty() || ItemStack.areItemsEqual(present, product) && ItemStack.areItemStackTagsEqual(present, product)
                    && present.getCount() + product.getCount() <= present.getMaxStackSize();
        }

        @Override public void update() {
            if (world == null || world.isRemote) return;
            work();
            idleTicks = status == STATUS_WORKING ? 0 : Math.min(idleTicks + 1, WINDOW_HOLD);
            IBlockState state = world.getBlockState(pos);
            if (!(state.getBlock() instanceof WoolMachine)) return;
            boolean lit = state.getValue(ACTIVE);
            if (lit ? idleTicks >= WINDOW_HOLD : status == STATUS_WORKING)
                world.setBlockState(pos, state.withProperty(ACTIVE, !lit), 3);
        }

        void work() {
            pour();
            charge();
            ItemStack product = product();
            if (oil < OIL_PER_BATCH) { status = STATUS_NO_OIL; processTicks = 0; return; }
            if (product.isEmpty()) { status = STATUS_IDLE; return; }
            if (!fits(product)) { status = STATUS_FULL; processTicks = 0; return; }
            if (energy.getEnergyStored() < ENERGY_PER_TICK) { status = STATUS_NO_POWER; return; }
            energy.consume(ENERGY_PER_TICK);
            status = STATUS_WORKING;
            if (++processTicks >= PROCESS_TIME) {
                processTicks = 0;
                oil -= OIL_PER_BATCH;
                inventory.get(DYE_SLOT).shrink(1);
                if (inventory.get(OUTPUT_SLOT).isEmpty()) inventory.set(OUTPUT_SLOT, product);
                else inventory.get(OUTPUT_SLOT).grow(product.getCount());
            }
            markDirty();
        }

        @Override public boolean shouldRefresh(World world, BlockPos pos, IBlockState before, IBlockState after) {
            return before.getBlock() != after.getBlock();
        }
        @Override public boolean hasCapability(Capability<?> capability, EnumFacing side) {
            return capability == CapabilityEnergy.ENERGY || capability == CapabilityFluidHandler.FLUID_HANDLER_CAPABILITY
                    || super.hasCapability(capability, side);
        }
        @Override public <T> T getCapability(Capability<T> capability, EnumFacing side) {
            if (capability == CapabilityEnergy.ENERGY) return CapabilityEnergy.ENERGY.cast(energy);
            if (capability == CapabilityFluidHandler.FLUID_HANDLER_CAPABILITY)
                return CapabilityFluidHandler.FLUID_HANDLER_CAPABILITY.cast(intake);
            // Without this, hoppers and pipes would see every slot and could take the dye and the battery.
            if (capability == net.minecraftforge.items.CapabilityItemHandler.ITEM_HANDLER_CAPABILITY)
                return net.minecraftforge.items.CapabilityItemHandler.ITEM_HANDLER_CAPABILITY.cast(automation);
            return super.getCapability(capability, side);
        }

        // ---- synced fields for the GUI: 0 energy, 1 progress, 2 status, 3 oil ----
        @Override public int getField(int id) {
            return id == 0 ? energy.getEnergyStored() : id == 1 ? processTicks : id == 2 ? status : id == 3 ? oil : 0;
        }
        @Override public void setField(int id, int value) {
            if (id == 0) energy.set(value);
            else if (id == 1) processTicks = value;
            else if (id == 2) status = value;
            else if (id == 3) oil = Math.max(0, Math.min(value, TANK_CAPACITY));
        }
        @Override public int getFieldCount() { return 4; }

        @Override public NBTTagCompound writeToNBT(NBTTagCompound tag) {
            super.writeToNBT(tag);
            ItemStackHelper.saveAllItems(tag, inventory);
            tag.setInteger("Energy", energy.getEnergyStored());
            tag.setInteger("Oil", oil);
            tag.setInteger("ProcessTicks", processTicks);
            return tag;
        }
        @Override public void readFromNBT(NBTTagCompound tag) {
            super.readFromNBT(tag);
            for (int slot = 0; slot < SIZE; slot++) inventory.set(slot, ItemStack.EMPTY);
            ItemStackHelper.loadAllItems(tag, inventory);
            setField(0, tag.getInteger("Energy"));
            setField(1, tag.getInteger("ProcessTicks"));
            setField(3, tag.getInteger("Oil"));
        }

        @Override public int getSizeInventory() { return SIZE; }
        @Override public boolean isEmpty() { for (ItemStack stack : inventory) if (!stack.isEmpty()) return false; return true; }
        @Override public ItemStack getStackInSlot(int slot) { return inventory.get(slot); }
        @Override public ItemStack decrStackSize(int slot, int count) {
            ItemStack taken = ItemStackHelper.getAndSplit(inventory, slot, count);
            if (!taken.isEmpty()) markDirty();
            return taken;
        }
        @Override public ItemStack removeStackFromSlot(int slot) { ItemStack taken = ItemStackHelper.getAndRemove(inventory, slot); markDirty(); return taken; }
        @Override public void setInventorySlotContents(int slot, ItemStack stack) { inventory.set(slot, stack); markDirty(); }
        @Override public int getInventoryStackLimit() { return 64; }
        @Override public boolean isUsableByPlayer(EntityPlayer player) {
            return world.getTileEntity(pos) == this && player.getDistanceSq(pos.getX() + .5, pos.getY() + .5, pos.getZ() + .5) <= 64;
        }
        @Override public void openInventory(EntityPlayer player) { }
        @Override public void closeInventory(EntityPlayer player) { }
        @Override public boolean isItemValidForSlot(int slot, ItemStack stack) {
            if (slot == OIL_SLOT) return inventory.get(OIL_SLOT).isEmpty() && holdsOil(stack);
            if (slot == DYE_SLOT) return dye(stack) != null;
            return slot == BATTERY_SLOT && ManufacturingTile.battery(stack);
        }
        @Override public void clear() { inventory.clear(); markDirty(); }
        @Override public String getName() { return "tile.newearth." + ID + ".name"; }
        @Override public boolean hasCustomName() { return false; }
        @Override public String getGuiID() { return NewEarth.MOD_ID + ":" + ID; }
        @Override public Container createContainer(InventoryPlayer inventory, EntityPlayer player) { return new WoolContainer(inventory, this); }
        @Override public int[] getSlotsForFace(EnumFacing face) { return SLOTS.clone(); }
        @Override public boolean canInsertItem(int slot, ItemStack stack, EnumFacing face) {
            return (slot == OIL_SLOT || slot == DYE_SLOT) && isItemValidForSlot(slot, stack);
        }
        /** Wool, plus canisters and buckets once they are empty. */
        @Override public boolean canExtractItem(int slot, ItemStack stack, EnumFacing face) {
            return slot == OUTPUT_SLOT || slot == OIL_SLOT && !holdsOil(stack);
        }

        private final class Battery extends EnergyStorage {
            Battery() { super(ENERGY_CAPACITY, ENERGY_MAX_RECEIVE, 0, 0); }
            @Override public int receiveEnergy(int amount, boolean simulate) {
                int received = super.receiveEnergy(amount, simulate);
                if (received > 0 && !simulate) markDirty();
                return received;
            }
            void consume(int amount) { energy -= amount; }
            void set(int value) { energy = Math.max(0, Math.min(value, capacity)); }
        }
    }
}
