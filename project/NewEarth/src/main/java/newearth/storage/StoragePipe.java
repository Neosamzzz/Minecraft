package newearth.storage;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import javax.annotation.Nullable;
import micdoodle8.mods.galacticraft.api.block.IPartialSealableBlock;
import newearth.client.PipeParticles;
import net.minecraft.block.Block;
import net.minecraft.block.material.Material;
import net.minecraft.block.properties.IProperty;
import net.minecraft.block.properties.PropertyBool;
import net.minecraft.block.state.BlockFaceShape;
import net.minecraft.block.state.BlockStateContainer;
import net.minecraft.block.state.IBlockState;
import net.minecraft.client.particle.ParticleManager;
import net.minecraft.creativetab.CreativeTabs;
import net.minecraft.entity.Entity;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.init.Items;
import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.nbt.NBTTagList;
import net.minecraft.network.NetworkManager;
import net.minecraft.network.play.server.SPacketUpdateTileEntity;
import net.minecraft.tileentity.TileEntity;
import net.minecraft.util.EnumFacing;
import net.minecraft.util.ITickable;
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
import net.minecraftforge.fml.relauncher.Side;
import net.minecraftforge.fml.relauncher.SideOnly;
import org.apache.logging.log4j.LogManager;

public class StoragePipe extends Block implements IPartialSealableBlock {
    public static final String ID = "storage_pipe";
    public static final String SEALED_ID = "sealed_storage_pipe";
    // Meta 0 keeps every existing pipe intact. Meta 1 holds only the mounted parts.
    public static final PropertyBool PARTS_ONLY = PropertyBool.create("parts_only");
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
    private static final AxisAlignedBB STRAIGHT_ARM = box(3, 3, 0, 13, 13, 3);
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
        if (!sealed) setDefaultState(getDefaultState().withProperty(PARTS_ONLY, false));
        setHardness(2F);
        setLightOpacity(sealed ? 255 : 0);
        setCreativeTab(CreativeTabs.MISC);
    }

    public static final class Sealed extends StoragePipe {
        public Sealed() { super(true); }
    }

    @Override protected BlockStateContainer createBlockState() {
        // Do not enumerate six independent mount types and light flags in the blockstate registry.
        IProperty<?>[] listed = this instanceof Sealed ? new IProperty<?>[0] : new IProperty<?>[]{PARTS_ONLY};
        return new ExtendedBlockState(this, listed, new IUnlistedProperty<?>[]{SHAPE});
    }

    public static boolean partsOnly(IBlockState state) {
        return state.getBlock() instanceof StoragePipe && !((StoragePipe) state.getBlock()).sealed
                && state.getValue(PARTS_ONLY);
    }

    static boolean connectedPipe(IBlockState state) {
        return state.getBlock() instanceof StoragePipe && !partsOnly(state);
    }

    @Override public IBlockState getStateFromMeta(int meta) {
        return !sealed && meta == 1 ? getDefaultState().withProperty(PARTS_ONLY, true) : getDefaultState();
    }
    @Override public int getMetaFromState(IBlockState state) { return partsOnly(state) ? 1 : 0; }
    @Override public Item getItemDropped(IBlockState state, java.util.Random random, int fortune) {
        return partsOnly(state) ? Items.AIR : super.getItemDropped(state, random, fortune);
    }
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
        if (partsOnly(world.getBlockState(pos))) return self == null ? 0 : self.mounts;
        int model = self == null ? 0 : self.mounts | (self.lit << LIGHT_SHIFT);
        for (EnumFacing face : EnumFacing.VALUES) {
            if (PipePort.at(model, face.getIndex()) != PipePort.NONE) continue;
            BlockPos neighbor = pos.offset(face);
            if (world instanceof World && !((World) world).isBlockLoaded(neighbor)) continue;
            if (!connectedPipe(world.getBlockState(neighbor))) continue;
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
        if (!partsOnly(world.getBlockState(pos))) result.add(CENTER);
        for (EnumFacing side : EnumFacing.VALUES) {
            PipePort part = PipePort.at(model, side.getIndex());
            if (part == PipePort.NONE) continue;
            if (part == PipePort.PIPE) {
                result.add(rotate(ARM, side));
                continue;
            }
            for (AxisAlignedBB piece : pieces(part)) result.add(rotate(piece, side));
        }
        return result;
    }

    @Override public AxisAlignedBB getBoundingBox(IBlockState state, IBlockAccess world, BlockPos pos) {
        List<AxisAlignedBB> boxes = boxes(world, pos);
        if (boxes.isEmpty()) return new AxisAlignedBB(0, 0, 0, 0, 0, 0);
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

    static AxisAlignedBB coreBounds(Block block) {
        return block instanceof Sealed ? FULL_BLOCK_AABB : CENTER;
    }

    boolean hitsCore(World world, BlockPos pos, Vec3d point) {
        if (partsOnly(world.getBlockState(pos))) return false;
        if (coreBounds(this).grow(1e-5).contains(point)) return true;
        if (sealed) return false;
        int shape = shape(world, pos);
        EnumFacing straight = straightSide(shape);
        if (straight != null) return rotate(SPAN, straight).grow(1e-5).contains(point);
        for (EnumFacing side : EnumFacing.VALUES)
            if (PipePort.at(shape, side.getIndex()) == PipePort.PIPE && rotate(ARM, side).grow(1e-5).contains(point))
                return true;
        return false;
    }

    private static AxisAlignedBB[] pieces(PipePort part) {
        switch (part) {
            case INPUT: return INPUT;
            case OUTPUT: return OUTPUT;
            case STORAGE: return STORAGE;
            case ANCHOR: return ANCHOR;
            default: throw new IllegalArgumentException("No mounted shape for " + part);
        }
    }

    static AxisAlignedBB partBounds(PipePort part, EnumFacing side, boolean flush) {
        AxisAlignedBB[] pieces = pieces(part);
        if (flush) {
            // The sealed model displays only the front plate, flush against the solid casing.
            double i = pieces[0].minX;
            return rotate(new AxisAlignedBB(i, i, 0, 1-i, 1-i, 1D/64), side);
        }
        AxisAlignedBB bounds = pieces[0];
        for (int i = 1; i < pieces.length; i++) bounds = bounds.union(pieces[i]);
        return rotate(bounds, side);
    }

    @Nullable EnumFacing partAt(PipeTile pipe, EnumFacing hit, Vec3d local) {
        for (EnumFacing side : EnumFacing.VALUES) {
            PipePort part = pipe.part(side);
            if (part == PipePort.NONE) continue;
            if (sealed) {
                if (side == hit && partBounds(part, side, true).grow(1e-5).contains(local)) return side;
            } else {
                for (AxisAlignedBB piece : pieces(part))
                    if (rotate(piece, side).grow(1e-5).contains(local)) return side;
            }
        }
        return null;
    }

    static Vec3d local(BlockPos pos, Vec3d point) {
        return point.subtract(pos.getX(), pos.getY(), pos.getZ());
    }

    // A cable anchor aimed at the side of a connecting arm cuts that specific link.
    static EnumFacing anchorSide(World world, BlockPos pos, EnumFacing hit, Vec3d local) {
        int shape = shape(world, pos);
        AxisAlignedBB arm = straightSide(shape) == null ? ARM : STRAIGHT_ARM;
        for (EnumFacing side : EnumFacing.VALUES) {
            if (PipePort.at(shape, side.getIndex()) != PipePort.PIPE) continue;
            if (rotate(arm, side).grow(1e-5).contains(local) && !CENTER.grow(1e-5).contains(local)) return side;
        }
        return hit;
    }

    @Override @SideOnly(Side.CLIENT)
    public AxisAlignedBB getSelectedBoundingBox(IBlockState state, World world, BlockPos pos) {
        RayTraceResult target = net.minecraft.client.Minecraft.getMinecraft().objectMouseOver;
        PipeTile pipe = tile(world, pos);
        if (pipe != null && target != null && pos.equals(target.getBlockPos()) && target.hitVec != null) {
            EnumFacing face = partAt(pipe, target.sideHit, local(pos, target.hitVec));
            if (face != null) return partBounds(pipe.part(face), face, sealed).offset(pos);
        }
        if (sealed || partsOnly(state)) return getBoundingBox(state, world, pos).offset(pos);
        int shape = shape(world, pos);
        AxisAlignedBB bounds = CENTER;
        for (EnumFacing face : EnumFacing.VALUES)
            if (PipePort.at(shape, face.getIndex()) == PipePort.PIPE) bounds = bounds.union(rotate(ARM, face));
        return bounds.offset(pos);
    }

    @Override public ItemStack getPickBlock(IBlockState state, RayTraceResult target, World world, BlockPos pos, EntityPlayer player) {
        PipeTile pipe = tile(world, pos);
        if (pipe != null && target != null && target.hitVec != null && target.sideHit != null) {
            EnumFacing face = partAt(pipe, target.sideHit, local(pos, target.hitVec));
            if (face != null) return pipe.drop(face);
        }
        return partsOnly(state) ? ItemStack.EMPTY : super.getPickBlock(state, target, world, pos, player);
    }

    private static boolean changingCore(IBlockState before, IBlockState after) {
        return before.getBlock() instanceof StoragePipe && after.getBlock() instanceof StoragePipe
                && partsOnly(before) != partsOnly(after);
    }

    @Override public boolean removedByPlayer(IBlockState state, World world, BlockPos pos, EntityPlayer player, boolean harvest) {
        PipeTile pipe = tile(world, pos);
        if (pipe != null) pipe.creativeBreak = player.capabilities.isCreativeMode;
        try {
            return super.removedByPlayer(state, world, pos, player, harvest);
        } finally {
            if (pipe != null) pipe.creativeBreak = false;
        }
    }

    @Override public void breakBlock(World world, BlockPos pos, IBlockState state) {
        // Switching between a sealed casing and a part-only host changes the block ID.
        if (changingCore(state, world.getBlockState(pos))) return;
        PipeTile pipe = tile(world, pos);
        if (pipe != null && !world.isRemote) {
            for (EnumFacing side : EnumFacing.VALUES) {
                if (!pipe.creativeBreak) spawnAsEntity(world, pos, pipe.drop(side));
                spawnAsEntity(world, pos, pipe.pending(side));
            }
        }
        super.breakBlock(world, pos, state);
    }

    @Override @SideOnly(Side.CLIENT)
    public boolean addHitEffects(IBlockState state, World world, RayTraceResult target, ParticleManager effects) {
        BlockPos pos = target.getBlockPos();
        PipeTile pipe = tile(world, pos);
        EnumFacing side = pipe == null ? null : partAt(pipe, target.sideHit, local(pos, target.hitVec));
        if (sealed && side == null) return false;
        return PipeParticles.hit(world, target, getDefaultState(), side == null ? PipePort.NONE : pipe.part(side), effects);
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
            case Y: return new AxisAlignedBB(box.minX, min, box.minY, box.maxX, max, box.maxY);
            default: return new AxisAlignedBB(box.minX, box.minY, min, box.maxX, box.maxY, max);
        }
    }

    /** Neighbouring inventories report every change here, so a resting network need not poll them. */
    @Override public void onNeighborChange(IBlockAccess access, BlockPos pos, BlockPos neighbor) {
        if (!(access instanceof World) || ((World) access).isRemote) return;
        PipeTile pipe = tile(access, pos);
        if (pipe != null) pipe.schedule.wake(((World) access).getTotalWorldTime());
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
        PipeNetwork.Schedule schedule = new PipeNetwork.Schedule();
        private boolean loggedFailure;
        private boolean creativeBreak;

        public PipeTile() { Arrays.fill(held, ItemStack.EMPTY); }

        @Override public boolean shouldRefresh(World world, BlockPos pos, IBlockState before, IBlockState after) {
            return !changingCore(before, after) && super.shouldRefresh(world, pos, before, after);
        }

        boolean hasParts() { return mounts != 0; }
        boolean onlyPart(EnumFacing side) { return PipePort.NONE.on(mounts, side.getIndex()) == 0; }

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

        void changed() {
            if (world == null) return;
            lit = 0;
            until = null;
            schedule.wake(world.getTotalWorldTime());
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
            if (mounts == 0 || !schedule.due(time) || partsOnly(world.getBlockState(pos))) return;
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
