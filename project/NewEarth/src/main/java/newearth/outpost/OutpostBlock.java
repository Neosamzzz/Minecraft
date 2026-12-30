package newearth.outpost;

import java.util.Map;
import java.util.function.Supplier;
import net.minecraft.block.Block;
import net.minecraft.block.BlockHorizontal;
import net.minecraft.block.SoundType;
import net.minecraft.block.material.Material;
import net.minecraft.block.state.BlockStateContainer;
import net.minecraft.block.state.IBlockState;
import net.minecraft.entity.EntityLivingBase;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.item.ItemStack;
import net.minecraft.tileentity.TileEntity;
import net.minecraft.util.*;
import net.minecraft.util.math.AxisAlignedBB;
import net.minecraft.util.math.BlockPos;
import net.minecraft.world.*;
import net.minecraftforge.event.RegistryEvent;
import net.minecraftforge.fml.common.registry.GameRegistry;
import newearth.ItemCatalogue;
import newearth.NewEarth;

/** Single-block facilities. Facing always points at the user; all state lives in the tile. */
public final class OutpostBlock extends BlockHorizontal {
    private final Supplier<? extends ConsoleTile> factory;
    private final AxisAlignedBB bounds;
    private final boolean glass, signal;

    public static void register(RegistryEvent.Register<Block> event, Map<String, Block> blocks) {
        add(event, blocks, "airlock_interlock", AirlockInterlock::new, 16, true);
        add(event, blocks, "environment_monitor", EnvironmentMonitor::new, 16, true);
        add(event, blocks, "safety_winch", SafetyWinch::new, 16, false);
        add(event, blocks, "power_panel", PowerPanel::new, 16, false);
        add(event, blocks, "order_filler", OrderFiller::new, 16, true);
        add(event, blocks, "dock_beacon", DockBeacon::new, 13, false);
        add(event, blocks, "vehicle_loader", VehicleLoader::new, 16, false);
        add(event, blocks, "sample_case", SampleCase::new, 16, false);
        add(event, blocks, "planet_projector", PlanetProjector::new, 8, false);
        add(event, blocks, "chunk_loader", ChunkLoader::new, 16, false);
    }

    private static void add(RegistryEvent.Register<Block> event, Map<String, Block> blocks, String id,
            Supplier<? extends ConsoleTile> factory, int height, boolean signal) {
        OutpostBlock machine = new OutpostBlock(id, factory, height, signal);
        event.getRegistry().register(machine);
        blocks.put(id, machine);
        GameRegistry.registerTileEntity(factory.get().getClass(), new ResourceLocation(NewEarth.MOD_ID, id));
    }

    private OutpostBlock(String id, Supplier<? extends ConsoleTile> factory, int height, boolean signal) {
        super(Material.IRON);
        this.factory = factory;
        this.signal = signal;
        this.glass = id.equals("sample_case");
        this.bounds = height == 16 ? FULL_BLOCK_AABB : new AxisAlignedBB(0, 0, 0, 1, height / 16D, 1);
        setRegistryName(NewEarth.MOD_ID, id);
        setTranslationKey("newearth." + id);
        setCreativeTab(ItemCatalogue.TAB);
        setDefaultState(blockState.getBaseState().withProperty(FACING, EnumFacing.NORTH));
        setSoundType(SoundType.METAL);
        setHardness(2.5F);
        setResistance(7F);
        setHarvestLevel("pickaxe", 1);
        setLightOpacity(glass || height != 16 ? 0 : 255);
    }

    @Override protected BlockStateContainer createBlockState() { return new BlockStateContainer(this, FACING); }
    @Override public IBlockState getStateFromMeta(int meta) { return getDefaultState().withProperty(FACING, EnumFacing.byHorizontalIndex(meta & 3)); }
    @Override public int getMetaFromState(IBlockState state) { return state.getValue(FACING).getHorizontalIndex(); }
    @Override public IBlockState withRotation(IBlockState state, Rotation rot) { return state.withProperty(FACING, rot.rotate(state.getValue(FACING))); }
    @Override public IBlockState withMirror(IBlockState state, Mirror mirror) { return withRotation(state, mirror.toRotation(state.getValue(FACING))); }
    @Override public IBlockState getStateForPlacement(World world, BlockPos pos, EnumFacing face, float x, float y, float z, int meta, EntityLivingBase placer) {
        return getDefaultState().withProperty(FACING, placer.getHorizontalFacing().getOpposite());
    }

    @Override public AxisAlignedBB getBoundingBox(IBlockState state, IBlockAccess world, BlockPos pos) { return bounds; }
    @Override public boolean isFullCube(IBlockState state) { return bounds == FULL_BLOCK_AABB; }
    @Override public boolean isOpaqueCube(IBlockState state) { return !glass && isFullCube(state); }
    @Override public BlockRenderLayer getRenderLayer() { return glass ? BlockRenderLayer.CUTOUT : BlockRenderLayer.SOLID; }
    @Override public boolean hasTileEntity(IBlockState state) { return true; }
    @Override public TileEntity createTileEntity(World world, IBlockState state) { return factory.get(); }

    @Override public void onBlockPlacedBy(World world, BlockPos pos, IBlockState state, EntityLivingBase placer, ItemStack stack) {
        if (world.isRemote) return;
        TileEntity tile = world.getTileEntity(pos);
        if (tile instanceof ConsoleTile) ((ConsoleTile)tile).placed(placer, stack);
    }

    @Override public boolean onBlockActivated(World world, BlockPos pos, IBlockState state, EntityPlayer player,
            EnumHand hand, EnumFacing side, float x, float y, float z) {
        if (world.isRemote || hand != EnumHand.MAIN_HAND) return true;
        TileEntity tile = world.getTileEntity(pos);
        if (tile instanceof ConsoleTile && ((ConsoleTile)tile).reachable(player)) ((ConsoleTile)tile).use(player);
        return true;
    }

    @Override public boolean canProvidePower(IBlockState state) { return signal; }
    @Override public boolean shouldCheckWeakPower(IBlockState state, IBlockAccess world, BlockPos pos, EnumFacing side) { return false; }
    @Override public int getWeakPower(IBlockState state, IBlockAccess world, BlockPos pos, EnumFacing side) {
        if (!signal) return 0;
        TileEntity tile = world.getTileEntity(pos);
        return tile instanceof ConsoleTile ? ((ConsoleTile)tile).power(side.getOpposite()) : 0;
    }

    @Override public void breakBlock(World world, BlockPos pos, IBlockState state) {
        TileEntity tile = world.getTileEntity(pos);
        if (!world.isRemote && tile instanceof ConsoleTile) ((ConsoleTile)tile).removed();
        super.breakBlock(world, pos, state);
        if (signal && !world.isRemote) world.notifyNeighborsOfStateChange(pos, this, false);
    }
}
