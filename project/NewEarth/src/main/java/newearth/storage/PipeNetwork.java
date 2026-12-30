package newearth.storage;

import java.util.*;
import newearth.storage.StoragePipe.PipeTile;
import net.minecraft.inventory.ISidedInventory;
import net.minecraft.item.ItemStack;
import net.minecraft.tileentity.TileEntity;
import net.minecraft.util.EnumFacing;
import net.minecraft.util.math.BlockPos;
import net.minecraft.world.World;
import net.minecraftforge.items.CapabilityItemHandler;
import net.minecraftforge.items.IItemHandler;
import net.minecraftforge.items.ItemHandlerHelper;
import net.minecraftforge.items.wrapper.SidedInvWrapper;

/** A snapshot for a single transfer pass or JEI request. Never retains tiles across chunk unloads. */
final class PipeNetwork {
    final Map<BlockPos, PipeTile> pipes = new HashMap<>();
    final List<End> inputs = new ArrayList<>(), outputs = new ArrayList<>(), stores = new ArrayList<>();
    boolean incomplete;

    static final class End implements Comparable<End> {
        final PipeTile pipe;
        final EnumFacing face;
        final TileEntity tile;
        End(PipeTile pipe, EnumFacing face, TileEntity tile) {
            this.pipe = pipe;
            this.face = face;
            this.tile = tile;
        }

        @Override public int compareTo(End other) {
            int byPos = pipe.getPos().compareTo(other.pipe.getPos());
            return byPos != 0 ? byPos : face.compareTo(other.face);
        }

        IItemHandler handler() {
            if (tile == null || tile.isInvalid() || pipe.isInvalid()) return null;
            EnumFacing side = face.getOpposite();
            IItemHandler handler = tile.getCapability(CapabilityItemHandler.ITEM_HANDLER_CAPABILITY, side);
            // Some machines only expose vanilla sided slots.
            if (handler == null && tile instanceof ISidedInventory)
                return new SidedInvWrapper((ISidedInventory) tile, side);
            return handler;
        }
    }

    static PipeNetwork scan(World world, BlockPos origin) {
        PipeNetwork network = new PipeNetwork();
        PipeTile root = StoragePipe.tile(world, origin);
        if (root == null || StoragePipe.partsOnly(world.getBlockState(origin))) return network;
        Queue<BlockPos> queue = new ArrayDeque<>();
        network.pipes.put(origin, root);
        queue.add(origin);
        while (!queue.isEmpty()) {
            BlockPos pos = queue.remove();
            PipeTile pipe = network.pipes.get(pos);
            for (EnumFacing face : EnumFacing.VALUES) {
                PipePort part = pipe.part(face);
                if (part == PipePort.ANCHOR) continue;
                BlockPos next = pos.offset(face);
                if (next.getY() < 0 || next.getY() >= world.getHeight()) {
                    if (part == PipePort.STORAGE) network.stores.add(new End(pipe, face, null));
                    continue;
                }
                if (!world.isBlockLoaded(next)) {
                    network.incomplete = true;
                    continue;
                }
                if (part == PipePort.NONE) {
                    if (!StoragePipe.connectedPipe(world.getBlockState(next))) continue;
                    PipeTile other = StoragePipe.tile(world, next);
                    if (other == null) network.incomplete = true;
                    else if (other.part(face.getOpposite()) == PipePort.NONE
                            && network.pipes.putIfAbsent(next, other) == null) queue.add(next);
                    continue;
                }
                TileEntity tile = world.getTileEntity(next);
                // An installed storage bus reserves this network even with its inventory removed.
                if (tile instanceof PipeTile || tile != null && tile.isInvalid()) tile = null;
                // Workbenches have no tile. The installed face still identifies a JEI endpoint.
                if (part == PipePort.INPUT) network.inputs.add(new End(pipe, face, tile));
                if (part == PipePort.OUTPUT) network.outputs.add(new End(pipe, face, tile));
                if (part == PipePort.STORAGE) network.stores.add(new End(pipe, face, tile));
            }
        }
        Collections.sort(network.inputs);
        Collections.sort(network.outputs);
        Collections.sort(network.stores);
        return network;
    }

    /**
     * When a network works next, shared by its pipes. Each pass hands out a new one, so the halves of a
     * divided network soon keep their own time. It never refers to a tile.
     */
    static final class Schedule {
        static final int PERIOD = 8, LONGEST = 32;
        private long next = Long.MIN_VALUE, turn = Long.MIN_VALUE;
        private int idle;

        boolean due(long time) {
            // A world clock set back must not stop the network.
            return time >= next || next - time > LONGEST;
        }

        /** An inventory or a part has changed, so a resting network looks again at its next regular turn. */
        void wake(long time) {
            if (idle == 0) return;
            idle = 0;
            next = Math.min(next, time < turn ? turn : time + Math.floorMod(turn - time, PERIOD));
        }

        /** Networks take their turns on different ticks. One with nothing to move looks less and less often. */
        private void after(long time, int resting, int phase) {
            idle = resting;
            turn = time + PERIOD - Math.floorMod(time + phase, PERIOD);
            next = turn + (Math.min(LONGEST, PERIOD << Math.min(resting, 2)) - PERIOD);
        }
    }

    /** The far side of each target, looked up at most once while a source searches its slots. */
    private static final class Openings {
        private final List<End> targets;
        private final IItemHandler[] handlers;
        private final BitSet known = new BitSet();

        Openings(List<End> targets) {
            this.targets = targets;
            handlers = new IItemHandler[targets.size()];
        }

        int accepting(ItemStack sample, int start) {
            for (int i = 0; i < handlers.length; i++) {
                int target = (start + i) % handlers.length;
                if (!known.get(target)) {
                    known.set(target);
                    handlers[target] = targets.get(target).handler();
                }
                if (handlers[target] != null && ItemHandlerHelper.insertItem(handlers[target], sample.copy(), true).isEmpty())
                    return target;
            }
            return -1;
        }
    }

    static void transfer(World world, BlockPos origin, long time) {
        PipeNetwork network = scan(world, origin);
        int resting = 0;
        for (PipeTile pipe : network.pipes.values()) resting = Math.max(resting, pipe.schedule.idle);
        Schedule schedule = new Schedule();
        for (PipeTile pipe : network.pipes.values()) pipe.schedule = schedule;
        boolean moved = false;
        try {
            moved = network.dispatch(world, time);
        } finally {
            BlockPos first = network.inputs.isEmpty() ? origin : network.inputs.get(0).pipe.getPos();
            schedule.after(time, moved ? 0 : resting + 1, first.hashCode());
        }
    }

    private boolean dispatch(World world, long time) {
        if (incomplete || (outputs.isEmpty() && stores.isEmpty())) return false;
        // Controller slaves for one drawer network have a single destination. Keep the existing
        // ambiguity check for different drawer networks, independently of ordinary inventories.
        TileEntity controller = null;
        for (End end : stores) {
            if (!DrawerNetwork.isEndpoint(end.tile)) continue;
            TileEntity target = DrawerNetwork.resolveEndpoint(world, end.tile);
            if (target == null || (controller != null && controller != target)) return false;
            controller = target;
        }
        boolean moved = false;
        for (End end : inputs) {
            if (end.pipe.isInvalid()) continue;
            if (DrawerNetwork.isEndpoint(end.tile) && DrawerNetwork.resolveEndpoint(world, end.tile) == null) continue;
            moved |= dispatch(end, time);
        }
        return moved;
    }

    private boolean dispatch(End source, long time) {
        PipeTile pipe = source.pipe;
        int index = source.face.getIndex();
        // All inlets take turns on the same output list, even when several send in one tick.
        PipeTile first = inputs.get(0).pipe;
        if (pipe.slotCursors == null) pipe.slotCursors = new int[6];
        ItemStack pending = pipe.pending(source.face);
        IItemHandler handler = null;
        int[] exposed = null, products = null;
        if (pending.isEmpty()) {
            if (source.tile == null || source.tile.isInvalid()) return false;
            products = TransferProfiles.outputs(source.tile);
            if (products != null && source.tile instanceof ISidedInventory) {
                ISidedInventory inventory = (ISidedInventory) source.tile;
                EnumFacing side = source.face.getOpposite();
                exposed = inventory.getSlotsForFace(side);
                handler = new SidedInvWrapper(inventory, side);
            } else {
                // Storage Drawers applies the shared reserve here, including compacting drawers.
                handler = source.handler();
            }
            if (handler == null) return false;
        }
        int slots = handler == null ? 1 : handler.getSlots();
        if (slots <= 0) return false;
        int start = pipe.slotCursors[index] % slots;
        boolean distribute = stores.isEmpty();
        List<End> targets = distribute ? outputs : stores;
        // Nothing changes until the move at the end, so a run of the same refused item is tried once.
        Openings openings = new Openings(targets);
        ItemStack refused = ItemStack.EMPTY;
        for (int offset = 0; offset < slots; offset++) {
            int slot = (start + offset) % slots;
            if (exposed != null && (slot >= exposed.length || !contains(products, exposed[slot]))) continue;
            ItemStack sample = handler == null ? pending : handler.extractItem(slot, 1, true);
            if (sample.isEmpty() || ItemStack.areItemStacksEqual(sample, refused)) continue;
            int target = openings.accepting(sample, distribute ? first.outputCursor : 0);
            if (target < 0) {
                refused = sample;
                continue;
            }
            if (!move(source, handler, slot, sample, targets.get(target))) return false;
            if (distribute) first.outputCursor = (target + 1) % outputs.size();
            if (handler != null) pipe.slotCursors[index] = (slot + 1) % slots;
            pulse(source, targets.get(target), time);
            return true;
        }
        return false;
    }

    private static boolean contains(int[] values, int value) {
        for (int candidate : values) if (value == candidate) return true;
        return false;
    }

    private static boolean move(End source, IItemHandler handler, int slot, ItemStack sample, End target) {
        IItemHandler destination = target.handler();
        if (destination == null || source.pipe.isInvalid()) return false;
        ItemStack before = handler instanceof SidedInvWrapper ? handler.getStackInSlot(slot).copy() : ItemStack.EMPTY;
        ItemStack taken = handler == null ? sample : handler.extractItem(slot, 1, false);
        if (taken.isEmpty()) return false;
        ItemStack rest = taken;
        try {
            if (ItemStack.areItemStacksEqual(taken, sample))
                rest = ItemHandlerHelper.insertItem(destination, taken.copy(), false);
            if (rest.isEmpty()) return true;
            // A slot may accept a simulation and refuse the actual insert. Restore the exact
            // machine output slot if unchanged, otherwise keep anything the source cannot take.
            if (handler != null) {
                if (!before.isEmpty() && ItemHandlerHelper.canItemStacksStack(before, rest)
                        && before.getCount() == rest.getCount() + handler.getStackInSlot(slot).getCount()
                        && (handler.getStackInSlot(slot).isEmpty() || ItemHandlerHelper.canItemStacksStack(before, handler.getStackInSlot(slot)))) {
                    ((SidedInvWrapper) handler).setStackInSlot(slot, before);
                    rest = ItemStack.EMPTY;
                } else rest = handler.insertItem(slot, rest.copy(), false);
            }
            return false;
        } finally {
            if (handler == null ? !ItemStack.areItemStacksEqual(rest, sample) : !rest.isEmpty())
                source.pipe.keep(source.face, rest);
        }
    }

    // The path is traced only for committed transfers. A cross-link can be blocked on either
    // face even when both of its pipes belong to the same component via a different route.
    void pulse(End from, End to, long time) {
        BlockPos start = from.pipe.getPos(), finish = to.pipe.getPos();
        Map<BlockPos, EnumFacing> back = new HashMap<>();
        Queue<BlockPos> queue = new ArrayDeque<>();
        queue.add(start);
        back.put(start, null);
        while (!queue.isEmpty() && !back.containsKey(finish)) {
            BlockPos current = queue.remove();
            PipeTile pipe = pipes.get(current);
            for (EnumFacing face : EnumFacing.VALUES) {
                if (pipe.part(face) != PipePort.NONE) continue;
                BlockPos next = current.offset(face);
                PipeTile neighbor = pipes.get(next);
                if (neighbor == null || back.containsKey(next) || neighbor.part(face.getOpposite()) != PipePort.NONE) continue;
                back.put(next, face.getOpposite());
                queue.add(next);
            }
        }
        if (!back.containsKey(finish)) return;
        EnumFacing towardTarget = to.face;
        BlockPos current = finish;
        while (true) {
            EnumFacing towardSource = current.equals(start) ? from.face : back.get(current);
            pipes.get(current).pulse((1 << towardSource.getIndex()) | (1 << towardTarget.getIndex()), time);
            if (current.equals(start)) break;
            current = current.offset(towardSource);
            towardTarget = towardSource.getOpposite();
        }
    }

    /** A crafting station reads one drawer network through an output and a passive storage port. */
    static final class Drawers {
        TileEntity controller;
        private PipeNetwork path;
        private End start, finish;

        private void add(World world, TileEntity endpoint, PipeNetwork network, End storage, End output) {
            TileEntity resolved = DrawerNetwork.resolveEndpoint(world, endpoint);
            if (resolved == null) throw new IllegalArgumentException("抽屉传动方块未连接");
            if (controller != null && controller != resolved)
                throw new IllegalArgumentException("连接了多个抽屉网络，请只保留一个网络");
            if (controller == null || network == null) {
                controller = resolved;
                path = network;
                start = storage;
                finish = output;
            }
        }

        void pulse(long time) {
            if (path != null) path.pulse(start, finish, time);
        }
    }

    static Drawers drawers(World world, BlockPos station) {
        Drawers result = new Drawers();
        if (station == null) return result;
        Set<BlockPos> visited = new HashSet<>();
        for (EnumFacing side : EnumFacing.VALUES) {
            BlockPos next = station.offset(side);
            if (!world.isBlockLoaded(next)) continue;
            TileEntity tile = world.getTileEntity(next);
            if (DrawerNetwork.isEndpoint(tile)) {
                result.add(world, tile, null, null, null);
                continue;
            }
            EnumFacing face = side.getOpposite();
            if (!(tile instanceof PipeTile) || ((PipeTile) tile).part(face) != PipePort.OUTPUT || visited.contains(next)) continue;
            PipeNetwork network = scan(world, next);
            if (network.incomplete) throw new IllegalArgumentException("管道线路未完整加载");
            visited.addAll(network.pipes.keySet());
            End stationEnd = new End((PipeTile) tile, face, null);
            for (End store : network.stores) if (DrawerNetwork.isEndpoint(store.tile))
                result.add(world, store.tile, network, store, stationEnd);
        }
        return result;
    }
}
