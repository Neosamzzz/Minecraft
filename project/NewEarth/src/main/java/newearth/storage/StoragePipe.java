package newearth.storage;

import java.util.*;
import javax.annotation.Nullable;
import newearth.NewEarth;
import newearth.Manufacturing;
import newearth.client.PipeParticles;
import net.minecraft.block.Block;
import net.minecraft.block.material.Material;
import net.minecraft.block.properties.PropertyBool;
import net.minecraft.block.properties.PropertyEnum;
import net.minecraft.block.state.BlockFaceShape;
import net.minecraft.block.state.BlockStateContainer;
import net.minecraft.block.state.IBlockState;
import net.minecraft.client.particle.ParticleManager;
import net.minecraft.creativetab.CreativeTabs;
import net.minecraft.entity.Entity;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.init.Blocks;
import net.minecraft.inventory.ISidedInventory;
import net.minecraft.item.ItemStack;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.nbt.NBTTagList;
import net.minecraft.tileentity.TileEntity;
import net.minecraft.util.EnumFacing;
import net.minecraft.util.EnumHand;
import net.minecraft.util.IStringSerializable;
import net.minecraft.util.ITickable;
import net.minecraft.util.ResourceLocation;
import net.minecraft.util.math.AxisAlignedBB;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.RayTraceResult;
import net.minecraft.util.math.Vec3d;
import net.minecraft.world.IBlockAccess;
import net.minecraft.world.World;
import net.minecraftforge.event.world.ChunkEvent;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.fml.common.eventhandler.SubscribeEvent;
import net.minecraftforge.items.CapabilityItemHandler;
import net.minecraftforge.items.IItemHandler;
import net.minecraftforge.items.ItemHandlerHelper;
import net.minecraftforge.fml.relauncher.Side;
import net.minecraftforge.fml.relauncher.SideOnly;
import org.apache.logging.log4j.LogManager;

@Mod.EventBusSubscriber(modid = NewEarth.MOD_ID)
public class StoragePipe extends Block {
    public static final String ID = "storage_pipe";
    private static final EnumFacing[] SIDES = EnumFacing.values();
    private static final PropertyEnum<Connection> DOWN = PropertyEnum.create("down", Connection.class);
    private static final PropertyEnum<Connection> UP = PropertyEnum.create("up", Connection.class);
    private static final PropertyEnum<Connection> NORTH = PropertyEnum.create("north", Connection.class);
    private static final PropertyEnum<Connection> SOUTH = PropertyEnum.create("south", Connection.class);
    private static final PropertyEnum<Connection> WEST = PropertyEnum.create("west", Connection.class);
    private static final PropertyEnum<Connection> EAST = PropertyEnum.create("east", Connection.class);
    private static final PropertyBool STRAIGHT = PropertyBool.create("straight");
    private static final AxisAlignedBB CENTER = box(3, 3, 3, 13, 13, 13);
    private static final AxisAlignedBB ARM = box(4, 4, 0, 12, 12, 8);
    private static final AxisAlignedBB SPAN = box(3, 3, 0, 13, 13, 16);
    private static final AxisAlignedBB[] DEVICE = {
            box(4, 4, 0, 12, 12, 2), box(5, 5, 2, 11, 11, 3), box(6, 6, 3, 10, 10, 5)
    };
    private static final AxisAlignedBB[] PORT = {
            box(4, 4, 0, 12, 12, 2), box(5, 5, 2, 11, 11, 3), box(6, 6, 3, 10, 10, 5),
            box(5, 5, 5, 11, 11, 16)
    };
    private static final WeakHashMap<World, Pass> PASSES = new WeakHashMap<>();

    public StoragePipe() {
        super(Material.IRON);
        setHardness(2F);
        setLightOpacity(0);
        setCreativeTab(CreativeTabs.MISC);
        IBlockState idle = blockState.getBaseState().withProperty(STRAIGHT, false);
        for (EnumFacing side : SIDES) idle = idle.withProperty(property(side), Connection.NONE);
        setDefaultState(idle);
    }

    @Override public boolean onBlockActivated(World world, BlockPos pos, IBlockState state, EntityPlayer player,
            EnumHand hand, EnumFacing hitSide, float hitX, float hitY, float hitZ) {
        if (world.isRemote) return true;
        TileEntity entity = world.getTileEntity(pos);
        if (!(entity instanceof PipeTile)) return false;
        PipeTile tile = (PipeTile) entity;
        ItemStack held = player.getHeldItem(hand);
        if (tile.part(hitSide) != PipeTile.NONE) {
            ItemStack removed = tile.removePart(hitSide);
            if (!player.capabilities.isCreativeMode && !player.addItemStackToInventory(removed))
                spawnAsEntity(world, pos, removed);
            world.notifyBlockUpdate(pos, state, state, 3);
            return true;
        }
        if (!(held.getItem() instanceof PipePort.BusItem)) return false;
        tile.installPart(hitSide, ((PipePort.BusItem) held.getItem()).inlet);
        if (!player.capabilities.isCreativeMode) held.shrink(1);
        world.notifyBlockUpdate(pos, state, state, 3);
        return true;
    }

    enum Connection implements IStringSerializable {
        NONE("none"), PIPE("pipe"), DEVICE("device"), INPUT("input"), OUTPUT("output");
        private final String name;
        Connection(String name) { this.name = name; }
        @Override public String getName() { return name; }
    }

    private static PropertyEnum<Connection> property(EnumFacing side) {
        switch (side) {
            case DOWN: return DOWN;
            case UP: return UP;
            case NORTH: return NORTH;
            case SOUTH: return SOUTH;
            case WEST: return WEST;
            case EAST: return EAST;
            default: throw new AssertionError(side);
        }
    }

    @Override protected BlockStateContainer createBlockState() {
        return new BlockStateContainer(this, DOWN, UP, NORTH, SOUTH, WEST, EAST, STRAIGHT);
    }

    // Connections are derived from neighbours, so the original block keeps metadata 0 in old saves.
    @Override public IBlockState getStateFromMeta(int meta) { return getDefaultState(); }
    @Override public int getMetaFromState(IBlockState state) { return 0; }
    @Override public boolean isOpaqueCube(IBlockState state) { return false; }
    @Override public boolean isFullCube(IBlockState state) { return false; }
    @Override public BlockFaceShape getBlockFaceShape(IBlockAccess world, IBlockState state, BlockPos pos, EnumFacing side) {
        return BlockFaceShape.UNDEFINED;
    }

    @Override public IBlockState getActualState(IBlockState state, IBlockAccess world, BlockPos pos) {
        for (EnumFacing side : SIDES) {
            BlockPos neighbor = pos.offset(side);
            IBlockState adjacent = world.getBlockState(neighbor);
            Block block = adjacent.getBlock();
            Connection connection = block instanceof StoragePipe ? Connection.PIPE
                    : isDevice(block, world.getTileEntity(neighbor)) ? Connection.DEVICE : Connection.NONE;
            if (world.getTileEntity(pos) instanceof PipeTile) {
                byte part = ((PipeTile) world.getTileEntity(pos)).part(side);
                if (part == PipeTile.INPUT) connection = Connection.INPUT;
                if (part == PipeTile.OUTPUT) connection = Connection.OUTPUT;
            }
            state = state.withProperty(property(side), connection);
        }
        return state.withProperty(STRAIGHT, straightSide(state) != null);
    }

    static boolean isDevice(Block block, @Nullable TileEntity tile) {
        if (DrawerNetwork.isEndpoint(tile) || tile != null && TransferProfiles.outputs(tile) != null) return true;
        ResourceLocation name = block.getRegistryName();
        return block == Blocks.CRAFTING_TABLE || name != null && "galacticraftcore".equals(name.getNamespace())
                && ("magnetic_table".equals(name.getPath()) || "rocket_workbench".equals(name.getPath()));
    }

    @Nullable
    private static EnumFacing straightSide(IBlockState state) {
        EnumFacing first = null;
        int count = 0;
        for (EnumFacing side : SIDES) {
            Connection connection = state.getValue(property(side));
            if (connection == Connection.INPUT || connection == Connection.OUTPUT) return null;
            if (connection == Connection.PIPE) {
                if (first == null) first = side;
                else if (first.getOpposite() != side) return null;
                count++;
            }
        }
        return count == 2 ? first : null;
    }

    private List<AxisAlignedBB> shape(IBlockState state) {
        List<AxisAlignedBB> boxes = new ArrayList<>();
        EnumFacing straight = straightSide(state);
        if (straight != null) {
            boxes.add(rotate(SPAN, straight));
            return boxes;
        }
        boxes.add(CENTER);
        for (EnumFacing side : SIDES) {
            Connection connection = state.getValue(property(side));
            if (connection == Connection.PIPE) boxes.add(rotate(ARM, side));
            if (connection == Connection.DEVICE)
                for (AxisAlignedBB box : DEVICE) boxes.add(rotate(box, side));
            if (connection == Connection.INPUT || connection == Connection.OUTPUT)
                for (AxisAlignedBB box : PORT) boxes.add(rotate(box, side));
        }
        return boxes;
    }

    @Override public AxisAlignedBB getBoundingBox(IBlockState state, IBlockAccess world, BlockPos pos) {
        List<AxisAlignedBB> boxes = shape(getActualState(state, world, pos));
        AxisAlignedBB bounds = boxes.get(0);
        for (int i = 1; i < boxes.size(); i++) bounds = bounds.union(boxes.get(i));
        return bounds;
    }

    @Override public void addCollisionBoxToList(IBlockState state, World world, BlockPos pos, AxisAlignedBB entityBox,
            List<AxisAlignedBB> collisions, @Nullable Entity entity, boolean actual) {
        for (AxisAlignedBB box : shape(actual ? state : getActualState(state, world, pos)))
            addCollisionBoxToList(pos, entityBox, collisions, box);
    }

    @Override public RayTraceResult collisionRayTrace(IBlockState state, World world, BlockPos pos, Vec3d start, Vec3d end) {
        RayTraceResult nearest = null;
        for (AxisAlignedBB box : shape(getActualState(state, world, pos))) {
            RayTraceResult hit = rayTrace(pos, start, end, box);
            if (hit != null && (nearest == null || hit.hitVec.squareDistanceTo(start) < nearest.hitVec.squareDistanceTo(start)))
                nearest = hit;
        }
        return nearest;
    }

    @Override @SideOnly(Side.CLIENT)
    public boolean addHitEffects(IBlockState state, World world, RayTraceResult target, ParticleManager effects) {
        return PipeParticles.hit(world, target, getDefaultState(), deviceConnections(world, target.getBlockPos()), effects);
    }

    @Override @SideOnly(Side.CLIENT)
    public boolean addDestroyEffects(World world, BlockPos pos, ParticleManager effects) {
        return PipeParticles.destroy(world, pos, getDefaultState(), deviceConnections(world, pos), effects);
    }

    private int deviceConnections(IBlockAccess world, BlockPos pos) {
        IBlockState state = getActualState(getDefaultState(), world, pos);
        int count = 0;
        for (EnumFacing side : SIDES)
            if (state.getValue(property(side)) == Connection.DEVICE) count++;
        return count;
    }

    private static AxisAlignedBB box(int x1, int y1, int z1, int x2, int y2, int z2) {
        return new AxisAlignedBB(x1 / 16D, y1 / 16D, z1 / 16D, x2 / 16D, y2 / 16D, z2 / 16D);
    }

    // Each piece is symmetric across the two axes perpendicular to its connection.
    private static AxisAlignedBB rotate(AxisAlignedBB box, EnumFacing side) {
        double min = side.getAxisDirection() == EnumFacing.AxisDirection.POSITIVE ? 1 - box.maxZ : box.minZ;
        double max = side.getAxisDirection() == EnumFacing.AxisDirection.POSITIVE ? 1 - box.minZ : box.maxZ;
        switch (side.getAxis()) {
            case X: return new AxisAlignedBB(min, box.minY, box.minX, max, box.maxY, box.maxX);
            case Y: return new AxisAlignedBB(box.minX, min, box.minY, box.maxX, max, box.maxY);
            default: return new AxisAlignedBB(box.minX, box.minY, min, box.maxX, box.maxY, max);
        }
    }

    @Override public boolean hasTileEntity(IBlockState state) { return true; }

    @Override public TileEntity createTileEntity(World world, IBlockState state) { return new PipeTile(); }

    static void invalidateNear(World world, BlockPos pos) {
        if (world == null) return;
        Pass pass = world.isRemote ? null : PASSES.get(world);
        if (pass == null) return;
        pass.remove(pass.routes.get(pos));
        for (EnumFacing side : SIDES) pass.remove(pass.routes.get(pos.offset(side)));
    }

    @Override public void onBlockAdded(World world, BlockPos pos, IBlockState state) { invalidateNear(world, pos); }

    @Override public void breakBlock(World world, BlockPos pos, IBlockState state) {
        invalidateNear(world, pos);
        super.breakBlock(world, pos, state);
    }

    @Override public void neighborChanged(IBlockState state, World world, BlockPos pos, Block block, BlockPos from) {
        Pass pass = world.isRemote ? null : PASSES.get(world);
        Route route = pass == null ? null : pass.routes.get(pos);
        if (route == null || !world.isBlockLoaded(from)) return;
        IBlockState previous = route.boundary.get(from);
        IBlockState current = world.getBlockState(from);
        if (previous != null && previous.getBlock() != current.getBlock()) pass.remove(route);
    }

    @SubscribeEvent public static void chunkLoad(ChunkEvent.Load event) { chunkChanged(event); }
    @SubscribeEvent public static void chunkUnload(ChunkEvent.Unload event) { chunkChanged(event); }

    private static void chunkChanged(ChunkEvent event) {
        Pass pass = PASSES.get(event.getWorld());
        if (pass == null) return;
        Set<Route> affected = pass.chunks.get(chunkKey(event.getChunk().x, event.getChunk().z));
        if (affected != null) for (Route route : new ArrayList<>(affected)) pass.remove(route);
    }

    private static long chunkKey(int x, int z) { return ((long) x << 32) | (z & 0xffffffffL); }

    public static final class PipeTile extends TileEntity implements ITickable {
        static final byte NONE = 0;
        static final byte INPUT = 1;
        static final byte OUTPUT = 2;
        private final byte[] parts = new byte[6];
        private final ItemStack[] pending = new ItemStack[6];

        public PipeTile() { Arrays.fill(pending, ItemStack.EMPTY); }

        byte part(EnumFacing face) { return parts[face.getIndex()]; }
        ItemStack pending(EnumFacing face) { return pending[face.getIndex()]; }

        void installPart(EnumFacing face, boolean inlet) {
            parts[face.getIndex()] = inlet ? INPUT : OUTPUT;
            markDirty();
            invalidateNear(world, pos);
        }

        ItemStack removePart(EnumFacing face) {
            byte part = parts[face.getIndex()];
            parts[face.getIndex()] = NONE;
            ItemStack leftover = pending[face.getIndex()].copy();
            pending[face.getIndex()] = ItemStack.EMPTY;
            if (!leftover.isEmpty() && world != null)
                spawnAsEntity(world, pos, leftover);
            markDirty();
            invalidateNear(world, pos);
            return part == INPUT ? new ItemStack(Manufacturing.ITEMS.get(PipePort.IN))
                    : part == OUTPUT ? new ItemStack(Manufacturing.ITEMS.get(PipePort.OUT)) : ItemStack.EMPTY;
        }

        void setPending(EnumFacing face, ItemStack stack) {
            pending[face.getIndex()] = stack;
            markDirty();
        }

        @Override public NBTTagCompound writeToNBT(NBTTagCompound tag) {
            super.writeToNBT(tag);
            writeParts(tag);
            return tag;
        }

        void writeParts(NBTTagCompound tag) {
            tag.setByteArray("Parts", parts);
            NBTTagList items = new NBTTagList();
            for (EnumFacing face : EnumFacing.VALUES) if (!pending(face).isEmpty()) {
                NBTTagCompound entry = new NBTTagCompound();
                entry.setByte("Face", (byte) face.getIndex());
                pending(face).writeToNBT(entry);
                items.appendTag(entry);
            }
            tag.setTag("PendingItems", items);
        }

        @Override public void readFromNBT(NBTTagCompound tag) {
            super.readFromNBT(tag);
            readParts(tag);
        }

        void readParts(NBTTagCompound tag) {
        byte[] saved = tag.getByteArray("Parts");
            System.arraycopy(saved, 0, parts, 0, Math.min(saved.length, parts.length));
            Arrays.fill(pending, ItemStack.EMPTY);
            NBTTagList items = tag.getTagList("PendingItems", 10);
            for (int i = 0; i < items.tagCount(); i++) {
                NBTTagCompound entry = items.getCompoundTagAt(i);
                pending[entry.getByte("Face")] = new ItemStack(entry);
            }
        }

        @Override public void update() {
            if (world.isRemote || world.getTotalWorldTime() % 8 != 0) return;
            Pass pass = PASSES.computeIfAbsent(world, unused -> new Pass());
            if (pass.time != world.getTotalWorldTime()) {
                pass.time = world.getTotalWorldTime();
                pass.visited.clear();
                pass.moved.clear();
            }
            Route route = pass.routes.get(pos);
            if (route != null && !pos.equals(route.leader)) return;
            if (!pass.visited.add(pos)) return;
            try {
                if (route == null) {
                    route = topology(world, pos, true);
                    pass.add(route);
                    pass.visited.add(route.leader);
                }
                if (route.unloaded) return;
                route.distribute(world);
                route.resolveDrawers(world);
                if (route.controller == null || route.multiple || route.incomplete) return;
                IItemHandler target = route.endpoint.getCapability(CapabilityItemHandler.ITEM_HANDLER_CAPABILITY, route.inputFace);
                if (target == null || target.getSlots() == 0) return;
                for (BlockPos neighbor : route.machines) {
                    if (route.invalid || !world.isBlockLoaded(neighbor)) break;
                    TileEntity tile = world.getTileEntity(neighbor);
                    if (tile instanceof ISidedInventory && !pass.moved.contains(neighbor)
                            && TransferProfiles.outputs(tile) != null && singleDestination(world, neighbor, route)
                            && moveOne((ISidedInventory) tile, target)) pass.moved.add(neighbor);
                }
            } catch (RuntimeException error) {
                if (!pass.loggedFailure) {
                    pass.loggedFailure = true;
                    LogManager.getLogger("NewEarth").warn("Storage pipe transfer stopped at {}", pos, error);
                }
            } finally {
                if (route != null) { route.endpoint = null; route.controller = null; }
            }
        }
    }

    private static final class Pass {
        long time = Long.MIN_VALUE;
        boolean loggedFailure;
        final Set<BlockPos> visited = new HashSet<>();
        final Set<BlockPos> moved = new HashSet<>();
        final Map<BlockPos, Route> routes = new HashMap<>();
        final Map<Long, Set<Route>> chunks = new HashMap<>();

        void add(Route route) {
            route.leader = Collections.min(route.pipes);
            for (BlockPos pos : route.pipes) routes.put(pos, route);
            for (long key : route.chunks) chunks.computeIfAbsent(key, unused -> new HashSet<>()).add(route);
        }

        void remove(Route route) {
            if (route == null) return;
            route.invalid = true;
            for (BlockPos pos : route.pipes) routes.remove(pos, route);
            for (long key : route.chunks) {
                Set<Route> set = chunks.get(key);
                if (set != null && set.remove(route) && set.isEmpty()) chunks.remove(key);
            }
        }
    }

    private static final class Port {
        final BlockPos pos;
        final EnumFacing face;
        Port(BlockPos pos, EnumFacing face) { this.pos = pos; this.face = face; }
        BlockPos inventory() { return pos.offset(face); }
        boolean present(World world, byte type) {
            if (!world.isBlockLoaded(pos)) return false;
            TileEntity tile = world.getTileEntity(pos);
            return tile instanceof PipeTile && ((PipeTile) tile).part(face) == type;
        }
    }

    static final class Rotation {
        int target;
        final int[] sources;
        private int tried;

        Rotation(int targets) { sources = new int[targets]; }

        boolean advance(boolean moved, int sourceCount) {
            sources[target] = (sources[target] + 1) % sourceCount;
            if (++tried < sourceCount && !moved) return false;
            tried = 0;
            target = (target + 1) % sources.length;
            return true;
        }
    }

    static final class Route {
        final Set<BlockPos> pipes = new HashSet<>();
        final Set<BlockPos> machines = new LinkedHashSet<>();
        final Map<BlockPos, IBlockState> boundary = new HashMap<>();
        final Set<Long> chunks = new HashSet<>();
        final List<Port> inputs = new ArrayList<>();
        final List<Port> outputs = new ArrayList<>();
        final List<Port> drawers = new ArrayList<>();
        Rotation rotation;
        BlockPos leader;
        TileEntity controller;
        TileEntity endpoint;
        EnumFacing inputFace;
        boolean multiple;
        boolean incomplete;
        boolean unloaded;
        boolean invalid;

        void resolveDrawers(World world) {
            incomplete = unloaded;
            multiple = false;
            for (Port port : drawers) {
                TileEntity tile = world.isBlockLoaded(port.pos) ? world.getTileEntity(port.pos) : null;
                if (!DrawerNetwork.isEndpoint(tile)) continue;
                TileEntity root = DrawerNetwork.resolveEndpoint(world, tile);
                if (root == null) incomplete = true;
                else if (controller == null) {
                    controller = root;
                    endpoint = tile;
                    inputFace = port.face;
                } else if (root != controller) multiple = true;
            }
        }

        void distribute(World world) {
            if (inputs.isEmpty() || outputs.isEmpty()) return;
            if (rotation == null) rotation = new Rotation(outputs.size());
            int finished = 0;
            for (int budget = 32; budget > 0 && finished < outputs.size() && !invalid; budget--) {
                int target = rotation.target;
                boolean moved = transfer(world, inputs.get(rotation.sources[target]), outputs.get(target));
                if (rotation.advance(moved, inputs.size())) finished++;
            }
        }

        private static boolean transfer(World world, Port input, Port output) {
            if (!input.present(world, PipeTile.INPUT) || !output.present(world, PipeTile.OUTPUT)) return false;
            BlockPos from = input.inventory(), to = output.inventory();
            if (from.equals(to) || !world.isBlockLoaded(from) || !world.isBlockLoaded(to)) return false;
            TileEntity sourceTile = world.getTileEntity(from), targetTile = world.getTileEntity(to);
            if (DrawerNetwork.isEndpoint(sourceTile) && DrawerNetwork.isEndpoint(targetTile)
                    && DrawerNetwork.resolveEndpoint(world, sourceTile) == DrawerNetwork.resolveEndpoint(world, targetTile)) return false;
            TileEntity sourcePipe = world.getTileEntity(input.pos);
            TileEntity targetPipe = world.getTileEntity(output.pos);
            if (!(sourcePipe instanceof PipeTile) || !(targetPipe instanceof PipeTile)) return false;
            return PipePort.transfer((PipeTile) sourcePipe, input.face, (PipeTile) targetPipe, output.face);
        }
    }

    static Route scan(World world, BlockPos origin, boolean fromPipe) {
        Route route = topology(world, origin, fromPipe);
        route.resolveDrawers(world);
        return route;
    }

    private static Route topology(World world, BlockPos origin, boolean fromPipe) {
        Route route = new Route();
        Queue<BlockPos> pending = new ArrayDeque<>();
        pending.add(origin);
        if (fromPipe) route.pipes.add(origin);
        while (!pending.isEmpty()) {
            BlockPos current = pending.remove();
            TileEntity currentTile = world.getTileEntity(current);
            if (currentTile instanceof PipeTile) {
                PipeTile pipe = (PipeTile) currentTile;
                for (EnumFacing face : SIDES) {
                    if (pipe.part(face) == PipeTile.INPUT) route.inputs.add(new Port(current.toImmutable(), face));
                    else if (pipe.part(face) == PipeTile.OUTPUT) route.outputs.add(new Port(current.toImmutable(), face));
                }
            }
            for (EnumFacing side : SIDES) {
                BlockPos next = current.offset(side);
                if (next.getY() < 0 || next.getY() >= world.getHeight()) continue;
                route.chunks.add(chunkKey(next.getX() >> 4, next.getZ() >> 4));
                if (!world.isBlockLoaded(next)) {
                    route.unloaded |= fromPipe || !current.equals(origin);
                    continue;
                }
                IBlockState state = world.getBlockState(next);
                Block block = state.getBlock();
                if (block instanceof StoragePipe) {
                    if (route.pipes.add(next)) pending.add(next);
                    continue;
                }
                route.boundary.put(next, state);
                TileEntity tile = world.getTileEntity(next);
                if (DrawerNetwork.isEndpoint(tile)) route.drawers.add(new Port(next, side.getOpposite()));
                else if (fromPipe && tile instanceof ISidedInventory) route.machines.add(next);
            }
        }
        Comparator<Port> order = Comparator.comparing((Port port) -> port.pos)
                .thenComparingInt(port -> port.face.getIndex());
        route.inputs.sort(order);
        route.outputs.sort(order);
        return route;
    }

    private static boolean singleDestination(World world, BlockPos machine, Route current) {
        for (EnumFacing side : SIDES) {
            BlockPos next = machine.offset(side);
            if (next.getY() < 0 || next.getY() >= world.getHeight()) continue;
            if (!world.isBlockLoaded(next)) return false;
            TileEntity neighbor = world.getTileEntity(next);
            if ((neighbor instanceof PipeTile && !current.pipes.contains(next)) || DrawerNetwork.isEndpoint(neighbor)) {
                Route all = scan(world, machine, false);
                return !all.multiple && !all.incomplete && all.controller == current.controller;
            }
        }
        return true;
    }

    static boolean moveOne(ISidedInventory source, IItemHandler target) {
        int[] outputs = TransferProfiles.outputs(source);
        if (outputs == null) return false;
        for (int slot : outputs) {
            if (slot >= source.getSizeInventory()) continue;
            ItemStack before = source.getStackInSlot(slot).copy();
            if (before.isEmpty() || !exposesOutput(source, slot, before)) continue;
            ItemStack offered = before.copy();
            offered.setCount(1);
            if (!ItemHandlerHelper.insertItem(target, offered, true).isEmpty()) continue;
            ItemStack removed = source.decrStackSize(slot, 1);
            if (removed.isEmpty()) continue;
            if (ItemHandlerHelper.insertItem(target, removed, false).isEmpty()) {
                source.markDirty();
                return true;
            }
            source.setInventorySlotContents(slot, before);
            source.markDirty();
        }
        return false;
    }

    private static boolean exposesOutput(ISidedInventory source, int slot, ItemStack stack) {
        for (EnumFacing side : SIDES)
            for (int exposed : source.getSlotsForFace(side))
                if (exposed == slot && source.canExtractItem(slot, stack, side)) return true;
        return false;
    }
}
