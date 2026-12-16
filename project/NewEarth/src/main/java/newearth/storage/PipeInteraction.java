package newearth.storage;

import newearth.Manufacturing;
import newearth.NewEarth;
import newearth.storage.StoragePipe.PipeTile;
import net.minecraft.block.Block;
import net.minecraft.block.SoundType;
import net.minecraft.block.state.IBlockState;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.item.Item;
import net.minecraft.item.ItemBlock;
import net.minecraft.item.ItemStack;
import net.minecraft.util.EnumActionResult;
import net.minecraft.util.EnumFacing;
import net.minecraft.util.EnumHand;
import net.minecraft.util.ResourceLocation;
import net.minecraft.util.SoundCategory;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Vec3d;
import net.minecraft.world.World;
import net.minecraftforge.common.util.FakePlayer;
import net.minecraftforge.event.entity.player.PlayerInteractEvent.RightClickBlock;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.fml.common.eventhandler.Event;
import net.minecraftforge.fml.common.eventhandler.EventPriority;
import net.minecraftforge.fml.common.eventhandler.SubscribeEvent;

/** A pipe and up to six independently mounted parts can share one position. */
@Mod.EventBusSubscriber(modid = NewEarth.MOD_ID)
public final class PipeInteraction {
    private static final ResourceLocation AE_HOST = new ResourceLocation("appliedenergistics2", "cable_bus");

    private PipeInteraction() {}

    // Use the ordinary Forge item placement path, including the machine's normal GUI/sneak handling.
    public static final class PortItem extends Item {
        @Override public EnumActionResult onItemUse(EntityPlayer player, World world, BlockPos pos, EnumHand hand,
                EnumFacing side, float x, float y, float z) {
            ItemStack held = player.getHeldItem(hand);
            boolean direct = world.getBlockState(pos).getBlock() instanceof StoragePipe;
            return mount(player, held, direct ? pos : pos.offset(side), direct ? side : side.getOpposite());
        }
    }

    @SubscribeEvent(priority = EventPriority.LOWEST)
    public static void use(RightClickBlock event) {
        if (event.getUseBlock() == Event.Result.DENY || event.getUseItem() == Event.Result.DENY
                || event.getFace() == null || event.getEntityPlayer().isSpectator()) return;
        EntityPlayer player = event.getEntityPlayer();
        ItemStack held = event.getItemStack();
        if (held.isEmpty()) return;
        BlockPos pos = event.getPos();
        World world = event.getWorld();
        IBlockState state = world.getBlockState(pos);
        boolean direct = state.getBlock() instanceof StoragePipe;
        EnumFacing face = event.getFace();
        if (direct && event.getHand() == EnumHand.MAIN_HAND && player.isSneaking()
                && !(player instanceof FakePlayer) && wrench(held)) {
            Vec3d hit = event.getHitVec();
            finish(event, hit == null ? EnumActionResult.FAIL
                    : remove(player, pos, state, face, StoragePipe.local(pos, hit)));
            return;
        }

        PipePort part = PipePort.of(held);
        boolean shared = part == PipePort.STORAGE || part == PipePort.ANCHOR;
        Block core = held.getItem() instanceof ItemBlock ? ((ItemBlock) held.getItem()).getBlock() : null;
        if (!shared && !(core instanceof StoragePipe)) return;
        // AE2 retains its own cables and standalone parts. A machine face addresses the
        // opposite side of a NewEarth host in the adjacent block, just like PartPlacement.
        if (shared && AE_HOST.equals(state.getBlock().getRegistryName())) return;
        if (!(shared ? direct : StoragePipe.partsOnly(state))) {
            pos = pos.offset(face);
            if (!world.isBlockLoaded(pos)) return;
            state = world.getBlockState(pos);
            if (!(state.getBlock() instanceof StoragePipe)) return;
            face = face.getOpposite();
        }
        if (shared) {
            if (direct && part == PipePort.ANCHOR && !(state.getBlock() instanceof StoragePipe.Sealed)
                    && event.getHitVec() != null)
                face = StoragePipe.anchorSide(world, pos, face, StoragePipe.local(pos, event.getHitVec()));
            finish(event, mount(player, held, pos, face));
        } else if (StoragePipe.partsOnly(state)) {
            finish(event, addCore(player, held, pos, face, core));
        }
    }

    private static void finish(RightClickBlock event, EnumActionResult result) {
        event.setCancellationResult(result);
        event.setCanceled(true);
    }

    private static boolean wrench(ItemStack stack) {
        ResourceLocation name = stack.getItem().getRegistryName();
        if (name == null) return false;
        switch (name.toString()) {
            case "appliedenergistics2:certus_quartz_wrench":
            case "appliedenergistics2:nether_quartz_wrench":
            case "appliedenergistics2:network_tool":
            case "galacticraftcore:standard_wrench":
                return true;
            default: return false;
        }
    }

    private static boolean editable(EntityPlayer player, BlockPos pos, EnumFacing face, ItemStack held) {
        World world = player.world;
        return !player.isSpectator() && pos.getY() >= 0 && pos.getY() < world.getHeight()
                && world.isBlockLoaded(pos) && world.getWorldBorder().contains(pos)
                && world.isBlockModifiable(player, pos) && player.canPlayerEdit(pos, face, held);
    }

    private static IBlockState partsOnly() {
        return Manufacturing.BLOCKS.get(StoragePipe.ID).getDefaultState().withProperty(StoragePipe.PARTS_ONLY, true);
    }

    private static EnumActionResult mount(EntityPlayer player, ItemStack held, BlockPos pos, EnumFacing face) {
        World world = player.world;
        PipePort part = PipePort.of(held);
        if (part == PipePort.NONE || !editable(player, pos, face, held)) return EnumActionResult.FAIL;
        IBlockState state = world.getBlockState(pos);
        boolean create = !(state.getBlock() instanceof StoragePipe);
        PipeTile pipe = StoragePipe.tile(world, pos);
        if (create) {
            if (part != PipePort.INPUT && part != PipePort.OUTPUT) return EnumActionResult.FAIL;
            if (!state.getBlock().isReplaceable(world, pos) || world.getTileEntity(pos) != null
                    || !world.mayPlace(partsOnly().getBlock(), pos, true, face.getOpposite(), player))
                return EnumActionResult.FAIL;
        } else if (pipe == null || pipe.part(face) != PipePort.NONE) return EnumActionResult.FAIL;

        BlockPos neighbor = pos.offset(face);
        if (part != PipePort.ANCHOR && world.isBlockLoaded(neighbor)
                && world.getBlockState(neighbor).getBlock() instanceof StoragePipe) return EnumActionResult.FAIL;
        if (!(state.getBlock() instanceof StoragePipe.Sealed)
                && !world.checkNoEntityCollision(StoragePipe.partBounds(part, face, false).offset(pos)))
            return EnumActionResult.FAIL;
        if (world.isRemote) return EnumActionResult.SUCCESS;
        if (create) {
            if (!world.setBlockState(pos, partsOnly(), 3)) return EnumActionResult.FAIL;
            pipe = StoragePipe.tile(world, pos);
        }
        if (pipe == null || !pipe.install(face, part, held)) {
            if (create) world.setBlockState(pos, state, 3);
            return EnumActionResult.FAIL;
        }
        return placed(player, held, pos);
    }

    private static EnumActionResult addCore(EntityPlayer player, ItemStack held, BlockPos pos, EnumFacing face, Block core) {
        World world = player.world;
        PipeTile pipe = StoragePipe.tile(world, pos);
        if (pipe == null || !editable(player, pos, face, held)
                || !world.checkNoEntityCollision(StoragePipe.coreBounds(core).offset(pos))) return EnumActionResult.FAIL;
        if (world.isRemote) return EnumActionResult.SUCCESS;
        if (!world.setBlockState(pos, core.getDefaultState(), 3)) return EnumActionResult.FAIL;
        pipe.changed();
        return placed(player, held, pos);
    }

    private static EnumActionResult placed(EntityPlayer player, ItemStack held, BlockPos pos) {
        if (!player.capabilities.isCreativeMode) held.shrink(1);
        World world = player.world;
        IBlockState state = world.getBlockState(pos);
        SoundType sound = state.getBlock().getSoundType(state, world, pos, player);
        world.playSound(null, pos, sound.getPlaceSound(), SoundCategory.BLOCKS, (sound.getVolume()+1)/2, sound.getPitch()*.8F);
        return EnumActionResult.SUCCESS;
    }

    private static EnumActionResult remove(EntityPlayer player, BlockPos pos, IBlockState state, EnumFacing hit, Vec3d point) {
        World world = player.world;
        PipeTile pipe = StoragePipe.tile(world, pos);
        StoragePipe block = (StoragePipe) state.getBlock();
        if (pipe == null || !editable(player, pos, hit, player.getHeldItemMainhand())) return EnumActionResult.FAIL;
        EnumFacing face = block.partAt(pipe, hit, point);
        if (face == null && !block.hitsCore(world, pos, point)) return EnumActionResult.FAIL;
        if (world.isRemote) return EnumActionResult.SUCCESS;
        ItemStack drop;
        if (face != null) {
            // Let breakBlock release the last part and its cargo only after removal succeeds.
            if (StoragePipe.partsOnly(state) && pipe.onlyPart(face))
                return block.removedByPlayer(state, world, pos, player, false)
                        ? EnumActionResult.SUCCESS : EnumActionResult.FAIL;
            drop = pipe.detach(face);
        } else {
            drop = Manufacturing.own(block instanceof StoragePipe.Sealed ? StoragePipe.SEALED_ID : StoragePipe.ID);
            if (pipe.hasParts()) {
                if (!world.setBlockState(pos, partsOnly(), 3)) return EnumActionResult.FAIL;
                pipe.changed();
            } else if (!world.setBlockToAir(pos)) return EnumActionResult.FAIL;
        }
        if (!player.capabilities.isCreativeMode) Block.spawnAsEntity(world, pos, drop);
        return EnumActionResult.SUCCESS;
    }
}
