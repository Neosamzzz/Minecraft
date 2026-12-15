package newearth.storage;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import javax.annotation.Nullable;
import micdoodle8.mods.galacticraft.api.block.IPartialSealableBlock;
import newearth.NewEarth;
import newearth.client.PipeParticles;
import net.minecraft.block.Block;
import net.minecraft.block.material.Material;
import net.minecraft.block.properties.IProperty;
import net.minecraft.block.state.BlockFaceShape;
import net.minecraft.block.state.BlockStateContainer;
import net.minecraft.block.state.IBlockState;
import net.minecraft.client.particle.ParticleManager;
import net.minecraft.creativetab.CreativeTabs;
import net.minecraft.entity.Entity;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.item.ItemStack;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.nbt.NBTTagList;
import net.minecraft.network.NetworkManager;
import net.minecraft.network.play.server.SPacketUpdateTileEntity;
import net.minecraft.tileentity.TileEntity;
import net.minecraft.util.EnumFacing;
import net.minecraft.util.EnumHand;
import net.minecraft.util.ITickable;
import net.minecraft.util.ResourceLocation;
import net.minecraft.util.math.AxisAlignedBB;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.RayTraceResult;
import net.minecraft.util.math.Vec3d;
import net.minecraft.world.ChunkCache;
import net.minecraft.world.IBlockAccess;
import net.minecraft.world.World;
import net.minecraft.world.chunk.Chunk;
import net.minecraftforge.common.property.ExtendedBlockState;
import net.minecraftforge.common.property.IExtendedBlockState;
import net.minecraftforge.common.property.IUnlistedProperty;
import net.minecraftforge.event.entity.player.PlayerInteractEvent;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.fml.common.eventhandler.Event;
import net.minecraftforge.fml.common.eventhandler.SubscribeEvent;
import net.minecraftforge.fml.relauncher.Side;
import net.minecraftforge.fml.relauncher.SideOnly;
import org.apache.logging.log4j.LogManager;

@Mod.EventBusSubscriber(modid = NewEarth.MOD_ID)
public class StoragePipe extends Block implements IPartialSealableBlock {
    public static final String ID = "storage_pipe";
    public static final String SEALED_ID = "sealed_storage_pipe";
    // Three bits per face plus a separate mask for the actual path of recent transfers.
    public static final int LIGHT_SHIFT = 18;
    public static final IUnlistedProperty<Integer> SHAPE = new IUnlistedProperty<Integer>() {
        public String getName() { return "pipe_shape"; }
        public boolean isValid(Integer value) { return value >= 0 && value < (1 << 24); }
        public Class<Integer> getType() { return Integer.class; }
        public String valueToString(Integer value) { return value.toString(); }
    };
    private static final AxisAlignedBB CENTER = box(3, 3, 3, 13, 13, 13);
    private static final AxisAlignedBB ARM = box(4, 4, 0, 12, 12, 3);
    private static final AxisAlignedBB SPAN = box(3, 3, 0, 13, 13, 16);
    private static final AxisAlignedBB[] INPUT = {
            box(4, 4, 0, 12, 12, 1), box(5, 5, 1, 11, 11, 2), box(6, 6, 2, 10, 10, 3)
    };
    private static final AxisAlignedBB[] OUTPUT = {
            box(6, 6, 0, 10, 10, 1), box(5, 5, 1, 11, 11, 2), box(4, 4, 2, 12, 12, 3)
    };
    private static final AxisAlignedBB[] STORAGE = {box(3, 3, 0, 13, 13, 2), box(5, 5, 2, 11, 11, 3)};
    private static final AxisAlignedBB[] ANCHOR = {box(6, 6, 0, 10, 10, 1), box(7, 7, 1, 9, 9, 3)};
    private final boolean sealed;

    public StoragePipe() { this(false); }

    private StoragePipe(boolean sealed) {
        super(Material.IRON);
        this.sealed = sealed;
        setHardness(2F);
        setLightOpacity(sealed ? 255 : 0);
        setCreativeTab(CreativeTabs.MISC);
    }

    public static final class Sealed extends StoragePipe {
        public Sealed() { super(true); }
    }

    @Override protected BlockStateContainer createBlockState() {
        // Do not enumerate six independent mount types and light flags in the blockstate registry.
        return new ExtendedBlockState(this, new IProperty<?>[0], new IUnlistedProperty<?>[]{SHAPE});
    }

    @Override public IBlockState getStateFromMeta(int meta) { return getDefaultState(); }
    @Override public int getMetaFromState(IBlockState state) { return 0; }
    @Override public boolean isOpaqueCube(IBlockState state) { return sealed; }
    @Override public boolean isFullCube(IBlockState state) { return sealed; }
    @Override public boolean isSealed(World world, BlockPos pos, EnumFacing side) { return sealed; }
    @Override public BlockFaceShape getBlockFaceShape(IBlockAccess world, IBlockState state, BlockPos pos, EnumFacing side) {
        return sealed ? BlockFaceShape.SOLID : BlockFaceShape.UNDEFINED;
    }

    @Nullable static PipeTile tile(IBlockAccess world, BlockPos pos) {
        TileEntity tile = world instanceof ChunkCache
                ? ((ChunkCache) world).getTileEntity(pos, Chunk.EnumCreateEntityType.CHECK) : world.getTileEntity(pos);
        return tile instanceof PipeTile && !tile.isInvalid() ? (PipeTile) tile : null;
    }

    static int shape(IBlockAccess world, BlockPos pos) {
        PipeTile self = tile(world, pos);
        int model = self == null ? 0 : self.mounts | (self.lit << LIGHT_SHIFT);
        for (EnumFacing face : EnumFacing.VALUES) {
            if (PipePort.at(model, face.getIndex()) != PipePort.NONE) continue;
            BlockPos neighbor = pos.offset(face);
            if (world instanceof World && !((World) world).isBlockLoaded(neighbor)) continue;
            if (!(world.getBlockState(neighbor).getBlock() instanceof StoragePipe)) continue;
            PipeTile other = tile(world, neighbor);
            if (other != null && other.part(face.getOpposite()) == PipePort.NONE)
                model = PipePort.PIPE.on(model, face.getIndex());
        }
        return model;
    }

    @Override public IBlockState getExtendedState(IBlockState state, IBlockAccess world, BlockPos pos) {
        return ((IExtendedBlockState) state).withProperty(SHAPE, shape(world, pos));
    }

    @Nullable public static EnumFacing straightSide(int model) {
        EnumFacing first = null;
        int count = 0;
        for (EnumFacing side : EnumFacing.VALUES) {
            PipePort port = PipePort.at(model, side.getIndex());
            if (port == PipePort.NONE) continue;
            if (port != PipePort.PIPE) return null;
            if (first == null) first = side;
            else if (first.getOpposite() != side) return null;
            count++;
        }
        return count == 2 ? first : null;
    }

    private List<AxisAlignedBB> boxes(IBlockAccess world, BlockPos pos) {
        List<AxisAlignedBB> result = new ArrayList<>();
        if (sealed) {
            result.add(FULL_BLOCK_AABB);
            return result;
        }
        int model = shape(world, pos);
        EnumFacing straight = straightSide(model);
        if (straight != null) {
            result.add(rotate(SPAN, straight));
            return result;
        }
        result.add(CENTER);
        for (EnumFacing side : EnumFacing.VALUES) {
            PipePort part = PipePort.at(model, side.getIndex());
            if (part == PipePort.NONE) continue;
            if (part == PipePort.PIPE) {
                result.add(rotate(ARM, side));
                continue;
            }
            AxisAlignedBB[] pieces = part == PipePort.INPUT ? INPUT : part == PipePort.OUTPUT ? OUTPUT
                    : part == PipePort.STORAGE ? STORAGE : ANCHOR;
            for (AxisAlignedBB piece : pieces) result.add(rotate(piece, side));
        }
        return result;
    }

    @Override public AxisAlignedBB getBoundingBox(IBlockState state, IBlockAccess world, BlockPos pos) {
        List<AxisAlignedBB> boxes = boxes(world, pos);
        AxisAlignedBB bounds = boxes.get(0);
        for (int i = 1; i < boxes.size(); i++) bounds = bounds.union(boxes.get(i));
        return bounds;
    }

    @Override public void addCollisionBoxToList(IBlockState state, World world, BlockPos pos, AxisAlignedBB entityBox,
            List<AxisAlignedBB> collisions, @Nullable Entity entity, boolean actual) {
        for (AxisAlignedBB box : boxes(world, pos)) addCollisionBoxToList(pos, entityBox, collisions, box);
    }

    @Override public RayTraceResult collisionRayTrace(IBlockState state, World world, BlockPos pos, Vec3d start, Vec3d end) {
        RayTraceResult nearest = null;
        for (AxisAlignedBB box : boxes(world, pos)) {
            RayTraceResult hit = rayTrace(pos, start, end, box);
            if (hit != null && (nearest == null || hit.hitVec.squareDistanceTo(start) < nearest.hitVec.squareDistanceTo(start)))
                nearest = hit;
        }
        return nearest;
    }

    // Clicking an arm or the outer rim also selects a face hidden behind a machine or a parallel pipe.
    static EnumFacing selectedFace(EnumFacing hit, double x, double y, double z, boolean sealed) {
        double best = sealed ? 0.375 : 0.25;
        EnumFacing selected = hit;
        for (EnumFacing side : EnumFacing.VALUES) {
            if (side.getAxis() == hit.getAxis()) continue;
            double offset = side.getXOffset() * (x - 0.5) + side.getYOffset() * (y - 0.5) + side.getZOffset() * (z - 0.5);
            if (offset > best) {
                selected = side;
                best = offset;
            }
        }
        return selected;
    }

    // The AE2 items must not place their own cable host in the block beside this pipe.
    @SubscribeEvent public static void usePart(PlayerInteractEvent.RightClickBlock event) {
        if (event.getUseBlock() == Event.Result.DENY) return;
        boolean detach = event.getHand() == EnumHand.MAIN_HAND && event.getItemStack().isEmpty()
                && event.getEntityPlayer().isSneaking();
        if (!detach && PipePort.of(event.getItemStack()) == PipePort.NONE) return;
        if (event.getWorld().getBlockState(event.getPos()).getBlock() instanceof StoragePipe) {
            event.setUseBlock(Event.Result.ALLOW);
            event.setUseItem(Event.Result.DENY);
        }
    }

    @Override public boolean onBlockActivated(World world, BlockPos pos, IBlockState state, EntityPlayer player,
            EnumHand hand, EnumFacing hit, float x, float y, float z) {
        ItemStack held = player.getHeldItem(hand);
        boolean remove = hand == EnumHand.MAIN_HAND && player.isSneaking() && held.isEmpty();
        PipePort part = PipePort.of(held);
        if (!remove && part == PipePort.NONE) return false;
        EnumFacing face = selectedFace(hit, x, y, z, sealed);
        PipeTile pipe = tile(world, pos);
        if (pipe == null || !world.isBlockModifiable(player, pos) || !player.canPlayerEdit(pos, face, held)) return true;
        if (world.isRemote) return true;
        if (remove) {
            if (pipe.part(face) == PipePort.NONE) return true;
            ItemStack returned = pipe.detach(face);
            if (!player.capabilities.isCreativeMode && !player.addItemStackToInventory(returned))
                spawnAsEntity(world, pos, returned);
        } else {
            if (part != PipePort.ANCHOR && world.isBlockLoaded(pos.offset(face))
                    && world.getBlockState(pos.offset(face)).getBlock() instanceof StoragePipe) return true;
            if (pipe.install(face, part, held) && !player.capabilities.isCreativeMode) held.shrink(1);
        }
        return true;
    }

    @Override public ItemStack getPickBlock(IBlockState state, RayTraceResult target, World world, BlockPos pos, EntityPlayer player) {
        PipeTile pipe = tile(world, pos);
        if (pipe != null && target != null && target.hitVec != null && target.sideHit != null) {
            Vec3d at = target.hitVec.subtract(pos.getX(), pos.getY(), pos.getZ());
            EnumFacing face = selectedFace(target.sideHit, at.x, at.y, at.z, sealed);
            if (pipe.part(face) != PipePort.NONE) return pipe.drop(face);
        }
        return super.getPickBlock(state, target, world, pos, player);
    }

    @Override public void breakBlock(World world, BlockPos pos, IBlockState state) {
        PipeTile pipe = tile(world, pos);
        if (pipe != null && !world.isRemote) {
            for (EnumFacing side : EnumFacing.VALUES) {
                spawnAsEntity(world, pos, pipe.drop(side));
                spawnAsEntity(world, pos, pipe.pending(side));
            }
        }
        super.breakBlock(world, pos, state);
    }

    @Override @SideOnly(Side.CLIENT)
    public boolean addHitEffects(IBlockState state, World world, RayTraceResult target, ParticleManager effects) {
        return !sealed && PipeParticles.hit(world, target, getDefaultState(), deviceConnections(world, target.getBlockPos()), effects);
    }

    @Override @SideOnly(Side.CLIENT)
    public boolean addDestroyEffects(World world, BlockPos pos, ParticleManager effects) {
        return !sealed && PipeParticles.destroy(world, pos, getDefaultState(), deviceConnections(world, pos), effects);
    }

    private int deviceConnections(IBlockAccess world, BlockPos pos) {
        PipeTile pipe = tile(world, pos);
        int count = 0;
        if (pipe != null) for (EnumFacing side : EnumFacing.VALUES) if (pipe.part(side) != PipePort.NONE) count++;
        return count;
    }

    private static AxisAlignedBB box(int x1, int y1, int z1, int x2, int y2, int z2) {
        return new AxisAlignedBB(x1 / 16D, y1 / 16D, z1 / 16D, x2 / 16D, y2 / 16D, z2 / 16D);
    }

    private static AxisAlignedBB rotate(AxisAlignedBB box, EnumFacing side) {
        double min = side.getAxisDirection() == EnumFacing.AxisDirection.POSITIVE ? 1 - box.maxZ : box.minZ;
        double max = side.getAxisDirection() == EnumFacing.AxisDirection.POSITIVE ? 1 - box.minZ : box.maxZ;
        switch (side.getAxis()) {
            case X: return new AxisAlignedBB(min, box.minY, box.minX, max, box.maxY, box.maxX);
            case Y: return new AxisAlignedBB(box.minX, min, box.minY, max, box.maxX, box.maxZ);
            default: return new AxisAlignedBB(box.minX, box.minY, min, box.maxX, box.maxY, max);
        }
    }

    @Override public boolean hasTileEntity(IBlockState state) { return true; }
    @Override public TileEntity createTileEntity(World world, IBlockState state) { return new PipeTile(); }

    public static final class PipeTile extends TileEntity implements ITickable {
        private volatile int mounts;
        private volatile int lit;
        private long[] until;
        private NBTTagCompound partTags;
        private final ItemStack[] held = new ItemStack[6];
        int[] slotCursors;
        int outputCursor;
        long lastScan = Long.MIN_VALUE;
        private boolean loggedFailure;

        public PipeTile() { Arrays.fill(held, ItemStack.EMPTY); }

        PipePort part(EnumFacing face) { return PipePort.at(mounts, face.getIndex()); }
        ItemStack pending(EnumFacing face) { return held[face.getIndex()]; }

        boolean install(EnumFacing face, PipePort part, ItemStack stack) {
            if (part == PipePort.NONE || part == PipePort.PIPE || part(face) != PipePort.NONE) return false;
            mounts = part.on(mounts, face.getIndex());
            if (stack.hasTagCompound()) {
                if (partTags == null) partTags = new NBTTagCompound();
                partTags.setTag(face.getName(), stack.getTagCompound().copy());
            }
            changed();
            return true;
        }

        ItemStack drop(EnumFacing face) {
            ItemStack stack = part(face).item();
            if (!stack.isEmpty() && partTags != null && partTags.hasKey(face.getName(), 10))
                stack.setTagCompound(partTags.getCompoundTag(face.getName()).copy());
            return stack;
        }

        ItemStack detach(EnumFacing face) {
            ItemStack stack = drop(face);
            if (world != null && !pending(face).isEmpty()) spawnAsEntity(world, pos, pending(face));
            held[face.getIndex()] = ItemStack.EMPTY;
            mounts = PipePort.NONE.on(mounts, face.getIndex());
            if (partTags != null) partTags.removeTag(face.getName());
            changed();
            return stack;
        }

        void keep(EnumFacing face, ItemStack remainder) {
            held[face.getIndex()] = remainder;
            markDirty();
        }

        private void changed() {
            if (world == null) return;
            lit = 0;
            until = null;
            markDirty();
            sync();
        }

        private void sync() {
            if (world == null || world.isRemote || isInvalid()) return;
            IBlockState state = world.getBlockState(pos);
            world.notifyBlockUpdate(pos, state, state, 2);
        }

        // Pulse only when a transfer has committed. Continuous traffic refreshes the local expiry
        // without sending another packet or rebuilding the chunk every eight ticks.
        void pulse(int mask, long time) {
            if (until == null) until = new long[6];
            for (int i = 0; i < 6; i++) if ((mask & (1 << i)) != 0) until[i] = time + 10;
            if ((lit & mask) != mask) {
                lit |= mask;
                sync();
            }
        }

        int lights() { return lit; }

        void expire(long time) {
            int previous = lit;
            if (previous == 0) return;
            for (int i = 0; i < 6; i++) if (until[i] <= time) lit &= ~(1 << i);
            if (previous != lit) sync();
        }

        @Override public NBTTagCompound writeToNBT(NBTTagCompound tag) {
            return writeParts(super.writeToNBT(tag));
        }

        NBTTagCompound writeParts(NBTTagCompound tag) {
            byte[] parts = new byte[6];
            NBTTagList items = new NBTTagList();
            for (EnumFacing face : EnumFacing.VALUES) {
                parts[face.getIndex()] = (byte) part(face).ordinal();
                if (!pending(face).isEmpty()) {
                    NBTTagCompound entry = pending(face).writeToNBT(new NBTTagCompound());
                    entry.setByte("Face", (byte) face.getIndex());
                    items.appendTag(entry);
                }
            }
            tag.setByteArray("Parts", parts);
            if (partTags != null) tag.setTag("PartTags", partTags.copy());
            tag.setTag("PendingItems", items);
            return tag;
        }

        @Override public void readFromNBT(NBTTagCompound tag) {
            super.readFromNBT(tag);
            readParts(tag);
        }

        void readParts(NBTTagCompound tag) {
            byte[] saved = tag.getByteArray("Parts");
            int next = 0;
            for (int i = 0; i < Math.min(6, saved.length); i++) next = PipePort.saved(saved[i]).on(next, i);
            mounts = next;
            partTags = tag.hasKey("PartTags", 10) ? tag.getCompoundTag("PartTags").copy() : null;
            Arrays.fill(held, ItemStack.EMPTY);
            NBTTagList items = tag.getTagList("PendingItems", 10);
            for (int i = 0; i < items.tagCount(); i++) {
                NBTTagCompound entry = items.getCompoundTagAt(i);
                int index = entry.getByte("Face");
                if (index >= 0 && index < held.length) held[index] = new ItemStack(entry);
            }
            lit = 0;
            until = null;
        }

        @Override public NBTTagCompound getUpdateTag() {
            NBTTagCompound tag = super.writeToNBT(new NBTTagCompound());
            tag.setInteger("Mounts", mounts);
            tag.setInteger("Lit", lit);
            return tag;
        }

        @Override public SPacketUpdateTileEntity getUpdatePacket() {
            return new SPacketUpdateTileEntity(pos, 0, getUpdateTag());
        }

        @Override public void handleUpdateTag(NBTTagCompound tag) {
            int previous = mounts;
            mounts = tag.getInteger("Mounts");
            lit = tag.getInteger("Lit");
            if (world != null && world.isRemote) {
                int r = previous == mounts ? 0 : 1;
                world.markBlockRangeForRenderUpdate(pos.add(-r, -r, -r), pos.add(r, r, r));
            }
        }

        @Override public void onDataPacket(NetworkManager net, SPacketUpdateTileEntity packet) {
            handleUpdateTag(packet.getNbtCompound());
        }

        @Override public void update() {
            if (world == null || world.isRemote || isInvalid()) return;
            long time = world.getTotalWorldTime();
            expire(time);
            if (mounts == 0 || time % 8 != 0 || lastScan == time) return;
            for (EnumFacing face : EnumFacing.VALUES) if (part(face) == PipePort.INPUT) {
                try {
                    PipeNetwork.transfer(world, pos, time);
                } catch (RuntimeException error) {
                    if (!loggedFailure) LogManager.getLogger("NewEarth").warn("Transfer paused at {}", pos, error);
                    loggedFailure = true;
                }
                break;
            }
        }
    }
}
