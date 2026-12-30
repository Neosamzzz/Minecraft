package newearth.preview;

import java.util.List;
import net.minecraft.block.Block;
import net.minecraft.block.SoundType;
import net.minecraft.block.material.Material;
import net.minecraft.block.state.BlockPistonStructureHelper;
import net.minecraft.block.state.IBlockState;
import net.minecraft.client.renderer.block.model.ModelResourceLocation;
import net.minecraft.client.util.ITooltipFlag;
import net.minecraft.creativetab.CreativeTabs;
import net.minecraft.entity.EntityLivingBase;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.entity.player.EntityPlayerMP;
import net.minecraft.item.Item;
import net.minecraft.item.ItemBlock;
import net.minecraft.item.ItemStack;
import net.minecraft.item.crafting.IRecipe;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.tileentity.TileEntity;
import net.minecraft.util.EnumFacing;
import net.minecraft.util.EnumHand;
import net.minecraft.util.ResourceLocation;
import net.minecraft.util.math.BlockPos;
import net.minecraft.world.World;
import net.minecraft.world.WorldServer;
import net.minecraftforge.client.event.ModelRegistryEvent;
import net.minecraftforge.client.model.ModelLoader;
import net.minecraftforge.common.capabilities.Capability;
import net.minecraftforge.event.RegistryEvent;
import net.minecraftforge.event.entity.living.LivingDestroyBlockEvent;
import net.minecraftforge.event.entity.player.PlayerInteractEvent;
import net.minecraftforge.event.world.BlockEvent;
import net.minecraftforge.event.world.ExplosionEvent;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.fml.common.eventhandler.EventPriority;
import net.minecraftforge.fml.common.eventhandler.SubscribeEvent;
import net.minecraftforge.fml.common.registry.ForgeRegistries;
import net.minecraftforge.fml.common.registry.GameRegistry;
import net.minecraftforge.items.CapabilityItemHandler;
import net.minecraftforge.items.IItemHandler;
import net.minecraftforge.fluids.FluidStack;
import net.minecraftforge.fluids.capability.CapabilityFluidHandler;
import net.minecraftforge.fluids.capability.IFluidHandler;
import net.minecraftforge.fluids.capability.IFluidTankProperties;
import net.minecraftforge.oredict.ShapedOreRecipe;

/** Only the construction profile registers machines. Both profiles use native GC call screens. */
@Mod.EventBusSubscriber(modid = StationPreview.ID)
public final class LiftBlocks extends Block {
    static Block base, terminal, freight;

    private LiftBlocks(String id, boolean machine) {
        super(Material.IRON);
        setRegistryName(StationPreview.ID, id);
        setTranslationKey(StationPreview.ID + "." + id);
        setSoundType(SoundType.METAL);
        if (machine) {
            setBlockUnbreakable();
            setResistance(6000000);
            setLightLevel(.55F);
        } else {
            setCreativeTab(CreativeTabs.TRANSPORTATION);
            setHardness(2);
            setHarvestLevel("pickaxe", 1);
        }
    }

    @SubscribeEvent public static void blocks(RegistryEvent.Register<Block> e) {
        if (!StationPreview.CONSTRUCTION) return;
        base = new LiftBlocks("lift_base", false);
        terminal = new LiftBlocks("build_console", true);
        freight = new LiftBlocks("lift_freight", true);
        e.getRegistry().registerAll(base, terminal, freight);
        GameRegistry.registerTileEntity(Port.class, new ResourceLocation(StationPreview.ID, "lift_port"));
    }

    @SubscribeEvent public static void items(RegistryEvent.Register<Item> e) {
        if (base != null) e.getRegistry().register(new ItemBlock(base).setRegistryName(base.getRegistryName()));
    }

    @net.minecraftforge.fml.relauncher.SideOnly(net.minecraftforge.fml.relauncher.Side.CLIENT)
    @SubscribeEvent public static void models(ModelRegistryEvent e) {
        if (base != null) ModelLoader.setCustomModelResourceLocation(Item.getItemFromBlock(base), 0,
                new ModelResourceLocation(base.getRegistryName(), "inventory"));
    }

    // No protected building volume. The car, doors and shaft have their own geometry.
    private static boolean fixed(World world, BlockPos pos) {
        if (!StationPreview.running() || !world.isBlockLoaded(pos)) return false;
        IBlockState state = world.getBlockState(pos);
        Block block = state.getBlock();
        return block == terminal || block == freight
                || block.hasTileEntity(state) && OrbitalLift.callScreen(world, pos);
    }

    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public static void mining(PlayerInteractEvent.LeftClickBlock e) {
        if (fixed(e.getWorld(), e.getPos())) e.setCanceled(true);
    }

    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public static void breaking(BlockEvent.BreakEvent e) {
        if (fixed(e.getWorld(), e.getPos())) e.setCanceled(true);
    }

    @SubscribeEvent public static void destroy(LivingDestroyBlockEvent e) {
        if (fixed(e.getEntityLiving().world, e.getPos())) e.setCanceled(true);
    }

    @SubscribeEvent public static void blast(ExplosionEvent.Detonate e) {
        if (StationPreview.running()) e.getAffectedBlocks().removeIf(pos -> fixed(e.getWorld(), pos));
    }

    // GC screens have a DESTROY piston reaction, which bypasses Forge's mining events.
    public static boolean allowPiston(boolean allowed, BlockPistonStructureHelper plan, World world) {
        if (allowed && StationPreview.running())
            for (BlockPos pos : plan.getBlocksToDestroy()) if (fixed(world, pos)) return false;
        return allowed;
    }

    // Changing the channel of a neighbouring GC screen must not reassign the call screen's channel.
    public static TileEntity joinCandidate(TileEntity tile) {
        return StationPreview.running() && StationDisplays.named(tile)
                && OrbitalLift.callScreen(tile.getWorld(), tile.getPos()) ? null : tile;
    }

    private static ItemStack part(String id, int meta) {
        Item item = ForgeRegistries.ITEMS.getValue(new ResourceLocation(id));
        if (item == null || !id.equals(String.valueOf(item.getRegistryName())))
            throw new IllegalStateException("Missing elevator ingredient " + id);
        return new ItemStack(item, 1, meta);
    }

    @SubscribeEvent public static void recipes(RegistryEvent.Register<IRecipe> e) {
        if (base == null) return;
        // Five batches. GS machineframes:1 is the advanced frame, :2 the modern frame.
        e.getRegistry().register(new ShapedOreRecipe(null, new ItemStack(base, 32),
                "TAT", "MFM", "PDP",
                'T', part("galacticraftplanets:item_basic_asteroids", 6),
                'A', part("galaxyspace:hdp", 0),
                'M', part("galaxyspace:compressed_plates", 2),
                'F', part("galaxyspace:machineframes", 1),
                'P', part("galacticraftcore:basic_item", 8),
                'D', part("galacticraftcore:view_screen", 0)).setRegistryName(base.getRegistryName()));
    }

    @net.minecraftforge.fml.relauncher.SideOnly(net.minecraftforge.fml.relauncher.Side.CLIENT)
    @Override public void addInformation(ItemStack stack, World w, List<String> tips, ITooltipFlag flags) {
        tips.add("§b19 × 19 × 6   §7十二条棱  ·  160 块");
        tips.add("§7南侧入口留 3 格，上方保持净空");
    }

    @Override public void onBlockPlacedBy(World w, BlockPos pos, IBlockState state,
            EntityLivingBase placer, ItemStack stack) {
        if (this != base || !(placer instanceof EntityPlayerMP) || !StationPreview.constructing()) return;
        // Wait until Forge has accepted the placement. A cancelled event must not consume the frame.
        StationProject.placed((EntityPlayerMP) placer, pos);
    }

    @Override public boolean onBlockActivated(World w, BlockPos pos, IBlockState state,
            EntityPlayer player, EnumHand hand, EnumFacing face, float x, float y, float z) {
        if (!StationPreview.constructing() || hand != EnumHand.MAIN_HAND || player.isSpectator()) return false;
        if (player.isSneaking()) {
            if (this != freight || !player.getHeldItem(hand).isEmpty() || !StationAir.station(w)
                    || !LiftSite.ORBIT_FREIGHT.equals(pos)) return false;
            if (!w.isRemote && player instanceof EntityPlayerMP) StationProject.unload((EntityPlayerMP)player, pos);
            return true;
        }
        if (this == base && !player.getHeldItem(hand).isEmpty()) return false;
        if (!w.isRemote && player instanceof EntityPlayerMP) {
            EntityPlayerMP p = (EntityPlayerMP) player;
            if (this == base) LiftSite.tryForm((WorldServer) w, pos, p, true);
            else if (this == terminal)
                p.openGui(StationPreview.instance, BuildMenu.ID, w, pos.getX(), pos.getY(), pos.getZ());
            else if (this == freight) StationProject.openFreight(p, pos);
        }
        return true;
    }

    @Override public boolean hasTileEntity(IBlockState state) { return this != base; }
    @Override public TileEntity createTileEntity(World w, IBlockState state) { return this == base ? null : new Port(); }

    @Override public void neighborChanged(IBlockState state, World w, BlockPos pos, Block block, BlockPos source) {
        if (this != freight || !(w instanceof WorldServer)) return;
        TileEntity tile = w.getTileEntity(pos);
        if (!(tile instanceof Port)) return;
        Port port = (Port)tile;
        boolean powered = w.isBlockPowered(pos);
        if (powered == port.powered) return;
        port.powered = powered;
        port.markDirty();
        if (powered && port.valid()) StationProject.sendFreight((WorldServer)w, pos, null);
    }

    /** Each port rechecks its berth on every access, including previously cached pipe capabilities. */
    public static final class Port extends TileEntity implements IItemHandler, IFluidHandler {
        private boolean powered;

        @Override public NBTTagCompound writeToNBT(NBTTagCompound tag) {
            tag.setBoolean("FreightPowered", powered);
            return super.writeToNBT(tag);
        }
        @Override public void readFromNBT(NBTTagCompound tag) {
            super.readFromNBT(tag);
            powered = tag.getBoolean("FreightPowered");
        }
        private boolean valid() {
            return world instanceof WorldServer && !isInvalid() && StationPreview.constructing()
                    && world.isBlockLoaded(pos) && world.getTileEntity(pos) == this;
        }
        private IItemHandler hold() {
            return valid() && getBlockType() == freight ? StationProject.hold(world, pos) : null;
        }
        @Override public boolean hasCapability(Capability<?> cap, EnumFacing side) {
            if (cap == CapabilityFluidHandler.FLUID_HANDLER_CAPABILITY) return getBlockType() == freight;
            return cap == CapabilityItemHandler.ITEM_HANDLER_CAPABILITY || super.hasCapability(cap, side);
        }
        @Override public <T> T getCapability(Capability<T> cap, EnumFacing side) {
            if (cap == CapabilityFluidHandler.FLUID_HANDLER_CAPABILITY && getBlockType() == freight)
                return CapabilityFluidHandler.FLUID_HANDLER_CAPABILITY.cast(this);
            if (cap == CapabilityItemHandler.ITEM_HANDLER_CAPABILITY)
                return CapabilityItemHandler.ITEM_HANDLER_CAPABILITY.cast(this);
            return super.getCapability(cap, side);
        }
        @Override public int getSlots() { return getBlockType() == terminal ? 1 : StationProject.CAPACITY; }
        @Override public int getSlotLimit(int slot) { return 64; }
        @Override public ItemStack getStackInSlot(int slot) {
            IItemHandler h = hold();
            return h == null ? ItemStack.EMPTY : h.getStackInSlot(slot);
        }
        @Override public ItemStack insertItem(int slot, ItemStack stack, boolean simulate) {
            if (!valid() || stack.isEmpty()) return stack;
            if (getBlockType() == terminal && slot == 0)
                return StationProject.feed(world, pos, stack, simulate);
            IItemHandler h = hold();
            return h == null ? stack : h.insertItem(slot, stack, simulate);
        }
        @Override public ItemStack extractItem(int slot, int count, boolean simulate) {
            IItemHandler h = hold();
            return h == null ? ItemStack.EMPTY : h.extractItem(slot, count, simulate);
        }
        @Override public boolean isItemValid(int slot, ItemStack stack) {
            return !stack.isEmpty() && insertItem(slot, stack, true).getCount() < stack.getCount();
        }

        private FreightTanks fluids() {
            return valid() && getBlockType() == freight ? StationProject.fluids(world, pos) : null;
        }
        @Override public IFluidTankProperties[] getTankProperties() {
            FreightTanks h = fluids();
            return h == null ? new IFluidTankProperties[0] : h.getTankProperties();
        }
        @Override public int fill(FluidStack resource, boolean commit) {
            FreightTanks h = fluids();
            return h == null ? 0 : h.fill(resource, commit);
        }
        @Override public FluidStack drain(FluidStack resource, boolean commit) {
            FreightTanks h = fluids();
            return h == null ? null : h.drain(resource, commit);
        }
        @Override public FluidStack drain(int amount, boolean commit) {
            FreightTanks h = fluids();
            return h == null ? null : h.drain(amount, commit);
        }
    }
}
