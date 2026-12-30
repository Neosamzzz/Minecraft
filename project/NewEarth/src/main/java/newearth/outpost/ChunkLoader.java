package newearth.outpost;

import java.util.*;
import net.minecraft.nbt.*;
import net.minecraft.server.MinecraftServer;
import net.minecraft.tileentity.TileEntity;
import net.minecraft.util.ITickable;
import net.minecraft.util.math.*;
import net.minecraft.world.World;
import net.minecraft.world.storage.WorldSavedData;
import net.minecraftforge.common.DimensionManager;
import newearth.AstroMiningChunks;

/** Keeps a square of chunks running. Forge restores the chunks, but only once something has loaded their dimension. */
public final class ChunkLoader extends ConsoleTile implements ITickable {
    static final int REACH = 2;
    int radius = 1;
    private int held;
    private boolean started;

    /** Every loader on the server. It lives with the overworld, which is always there to be read at startup. */
    public static final class Directory extends WorldSavedData {
        static final String KEY = "newearth_chunk_loaders";
        final Map<Integer, Set<BlockPos>> entries = new TreeMap<>();
        public Directory(String key) { super(key); }
        static Directory get(World world) {
            Directory index = (Directory)world.getMapStorage().getOrLoadData(Directory.class, KEY);
            if (index == null) {
                index = new Directory(KEY);
                world.getMapStorage().setData(KEY, index);
            }
            return index;
        }
        void add(int dimension, BlockPos pos) {
            if (entries.computeIfAbsent(dimension, key -> new LinkedHashSet<>()).add(pos)) markDirty();
        }
        void remove(int dimension, BlockPos pos) {
            Set<BlockPos> there = entries.get(dimension);
            if (there == null || !there.remove(pos)) return;
            if (there.isEmpty()) entries.remove(dimension);
            markDirty();
        }
        @Override public void readFromNBT(NBTTagCompound tag) {
            entries.clear();
            NBTTagList list = tag.getTagList("Loaders", 10);
            for (int i = 0; i < list.tagCount(); i++) {
                NBTTagCompound entry = list.getCompoundTagAt(i);
                entries.computeIfAbsent(entry.getInteger("Dimension"), key -> new LinkedHashSet<>())
                        .add(BlockPos.fromLong(entry.getLong("Pos")));
            }
        }
        @Override public NBTTagCompound writeToNBT(NBTTagCompound tag) {
            NBTTagList list = new NBTTagList();
            entries.forEach((dimension, there) -> there.forEach(pos -> {
                NBTTagCompound entry = new NBTTagCompound();
                entry.setInteger("Dimension", dimension);
                entry.setLong("Pos", pos.toLong());
                list.appendTag(entry);
            }));
            tag.setTag("Loaders", list);
            return tag;
        }
    }

    /** A planet stays unloaded after a restart until someone visits it, so load those that have a loader. */
    public static void wake(MinecraftServer server) {
        Directory index = Directory.get(server.getWorld(0));
        for (int dimension : new ArrayList<>(index.entries.keySet())) {
            if (!DimensionManager.isDimensionRegistered(dimension)) continue;
            World world = server.getWorld(dimension);
            if (world == null) continue;
            for (BlockPos pos : new ArrayList<>(index.entries.get(dimension))) {
                world.getChunkProvider().provideChunk(pos.getX() >> 4, pos.getZ() >> 4);
                TileEntity tile = world.getTileEntity(pos);
                if (tile instanceof ChunkLoader) ((ChunkLoader)tile).hold();
                else index.remove(dimension, pos);
            }
        }
    }

    public Set<ChunkPos> chunks() { return AstroMiningChunks.square(new ChunkPos(pos), radius); }

    private void hold() {
        started = true;
        held = AstroMiningChunks.hold(this);
        Directory.get(world).add(world.provider.getDimension(), pos);
    }
    @Override public void update() {
        if (!world.isRemote && (!started || (world.getTotalWorldTime() + pos.toLong()) % 20 == 0)) hold();
    }
    @Override void removed() {
        AstroMiningChunks.release(this);
        Directory.get(world).remove(world.provider.getDimension(), pos);
    }

    @Override void panel(OutpostMenu menu, NBTTagCompound data) {
        data.setInteger("Radius", radius);
        data.setInteger("Held", held);
    }
    @Override void press(OutpostMenu menu, int action) {
        if (action > REACH || action == radius) return;
        radius = action;
        markDirty();
        hold();
    }
    @Override public NBTTagCompound writeToNBT(NBTTagCompound tag) {
        tag.setInteger("Radius", radius);
        return super.writeToNBT(tag);
    }
    @Override public void readFromNBT(NBTTagCompound tag) {
        super.readFromNBT(tag);
        radius = MathHelper.clamp(tag.getInteger("Radius"), 0, REACH);
    }
}
