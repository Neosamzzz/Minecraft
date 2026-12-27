package newearth.preview;

import java.io.BufferedInputStream;
import java.io.DataInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.zip.GZIPInputStream;
import micdoodle8.mods.galacticraft.core.blocks.BlockPanelLighting;
import micdoodle8.mods.galacticraft.core.dimension.WorldProviderOverworldOrbit;
import micdoodle8.mods.galacticraft.core.energy.tile.EnergyStorageTile;
import micdoodle8.mods.galacticraft.core.tile.IMultiBlock;
import micdoodle8.mods.galacticraft.core.tile.TileEntityAirLockController;
import micdoodle8.mods.galacticraft.core.tile.TileEntityArclamp;
import micdoodle8.mods.galacticraft.core.tile.TileEntityPanelLight;
import micdoodle8.mods.galacticraft.planets.asteroids.tile.TileEntityShortRangeTelepad;
import net.minecraft.block.Block;
import net.minecraft.block.state.IBlockState;
import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.network.play.server.SPacketChunkData;
import net.minecraft.server.management.PlayerChunkMapEntry;
import net.minecraft.tileentity.TileEntity;
import net.minecraft.util.ResourceLocation;
import net.minecraft.util.math.BlockPos;
import net.minecraft.world.WorldServer;
import net.minecraft.world.chunk.Chunk;
import net.minecraft.world.chunk.storage.ExtendedBlockStorage;
import newearth.outpost.DockBeacon;

/**
 * Development-side loader for the disposable orbit preview. Outside the mod source set.
 * Resolves all states before writing. Never attach this to ordinary world generation.
 */
public final class StationPlan {
    private final Map<Long, Section> sections = new LinkedHashMap<>();
    private final Map<BlockPos, String[]> fittings = new LinkedHashMap<>();
    private final List<BlockPos> machines = new ArrayList<>();
    private final Map<Long, ExtendedBlockStorage[]> chunks = new LinkedHashMap<>();
    private final IBlockState[] palette;
    private final boolean[] tile;

    private static long key(int x, int y, int z) {
        return ((long) x << 32) | (z & 65535L) << 16 | (y & 65535L);
    }

    private static final class Section {
        final ExtendedBlockStorage storage;
        final byte[] attenuation = new byte[4096];
        final int x, y, z;
        final Section[] adjacent = new Section[6];

        Section(int x, int y, int z) {
            this.x = x;
            this.y = y;
            this.z = z;
            this.storage = new ExtendedBlockStorage(y << 4, true);
        }
    }

    private static String text(DataInputStream in) throws IOException {
        byte[] raw = new byte[in.readUnsignedShort()];
        in.readFully(raw);
        return new String(raw, StandardCharsets.UTF_8);
    }

    public StationPlan(InputStream source) throws IOException {
        if (source == null) throw new IOException("Missing station.orb");
        try (DataInputStream in = new DataInputStream(new BufferedInputStream(
                new GZIPInputStream(source)))) {
            if (in.readInt() != 0x4e454f31) throw new IOException("Expected NEO1");
            palette = new IBlockState[in.readUnsignedShort()];
            tile = new boolean[palette.length];
            int[] lum = new int[palette.length], opacity = new int[palette.length];
            for (int i = 0; i < palette.length; i++) {
                ResourceLocation name = new ResourceLocation(text(in));
                int meta = in.readUnsignedByte();
                if (!Block.REGISTRY.containsKey(name)) throw new IOException("Missing " + name);
                Block b = Block.REGISTRY.getObject(name);
                IBlockState state = b.getStateFromMeta(meta);
                if (b.getMetaFromState(state) != meta) throw new IOException(name + " metadata " + meta);
                palette[i] = state;
                tile[i] = b.hasTileEntity(state);
                // GC normally queries panel brightness from the world at placement time.
                // These fixtures are unpowered at installation. Subsequent redstone changes
                // are handled by the block's normal neighbour update.
                lum[i] = b instanceof BlockPanelLighting
                        ? state.getValue(BlockPanelLighting.TYPE).getLight() : state.getLightValue();
                opacity[i] = Math.min(15, Math.max(1, state.getLightOpacity()));
            }
            int count = in.readInt();
            if (count < 1 || count > 4096) throw new IOException("Bad chunk count");
            for (int c = 0; c < count; c++) {
                int x = in.readShort(), z = in.readShort(), size = in.readUnsignedByte();
                if (Math.abs(x) > 30 || Math.abs(z) > 30) throw new IOException("Outside preview");
                ExtendedBlockStorage[] column = new ExtendedBlockStorage[16];
                chunks.put(key(x, 0, z), column);
                for (int s = 0; s < size; s++) {
                    int y = in.readUnsignedByte();
                    Section section = new Section(x, y, z);
                    column[y] = section.storage;
                    sections.put(key(x, y, z), section);
                    for (int p = 0; p < 4096; p++) {
                        int m = in.readUnsignedByte() | in.readUnsignedByte() << 8;
                        int u = p & 15, v = p >>> 8, w = p >>> 4 & 15;
                        section.attenuation[p] = (byte) opacity[m];
                        if (m == 0) continue;
                        section.storage.set(u, v, w, palette[m]);
                        if (lum[m] != 0) section.storage.setBlockLight(u, v, w, lum[m]);
                        if (tile[m]) machines.add(new BlockPos(16*x+u, 16*y+v, 16*z+w));
                    }
                }
            }
            int entries = in.readInt();
            for (int i = 0; i < entries; i++) {
                BlockPos pos = new BlockPos(in.readShort(), in.readUnsignedByte(), in.readShort());
                fittings.put(pos, text(in).split("\t", -1));
            }
            if (in.read() != -1) throw new IOException("Unexpected trailing data");
        }
        illuminate();
    }

    // Normal 1.12 falloff, propagated across section boundaries before the world sees the chunks.
    private void illuminate() {
        List<Section> index = new ArrayList<>(sections.values());
        Map<Section, Integer> ids = new IdentityHashMap<>();
        ArrayDeque<Integer> queue = new ArrayDeque<>();
        for (int id = 0; id < index.size(); id++) {
            Section s = index.get(id);
            ids.put(s, id);
            s.adjacent[0] = sections.get(key(s.x-1, s.y, s.z));
            s.adjacent[1] = sections.get(key(s.x+1, s.y, s.z));
            s.adjacent[2] = sections.get(key(s.x, s.y, s.z-1));
            s.adjacent[3] = sections.get(key(s.x, s.y, s.z+1));
            s.adjacent[4] = sections.get(key(s.x, s.y-1, s.z));
            s.adjacent[5] = sections.get(key(s.x, s.y+1, s.z));
            for (int p = 0; p < 4096; p++) {
                if (s.storage.getBlockLight(p&15, p>>>8, p>>>4&15) > 1) queue.add(id<<12 | p);
            }
        }
        while (!queue.isEmpty()) {
            int node = queue.removeFirst(), p = node & 4095, id = node >>> 12;
            Section s = index.get(id);
            int value = s.storage.getBlockLight(p&15, p>>>8, p>>>4&15);
            for (int d = 0; d < 6; d++) {
                int shift = (d / 2) * 4;
                int coord = (p >> shift & 15) + ((d & 1) == 0 ? -1 : 1);
                Section other = (coord & 16) != 0 ? s.adjacent[d] : s;
                if (other == null) continue;
                int q = (p & ~(15 << shift)) | (coord & 15) << shift;
                int next = value - other.attenuation[q];
                if (next <= 0 || next <= other.storage.getBlockLight(q&15, q>>>8, q>>>4&15)) continue;
                other.storage.setBlockLight(q&15, q>>>8, q>>>4&15, next);
                if (next > 1) queue.addLast((s == other ? id : ids.get(other)) << 12 | q);
            }
        }
    }

    public String install(WorldServer w) throws IOException {
        if (!(w.provider instanceof WorldProviderOverworldOrbit)
                || !StationPreview.SAVE.equals(w.getMinecraftServer().getFolderName())
                || !w.getMinecraftServer().isSinglePlayer()) throw new IOException("Not the orbit sandbox");
        // Let the provider populate empty orbit first. Interleaving full sections and new
        // chunks makes vanilla relight the station on each neighbouring chunk generation.
        List<Chunk> changed = new ArrayList<>();
        for (long key : chunks.keySet()) {
            changed.add(w.getChunk((int)(key >> 32), (short)(key >> 16)));
        }
        for (Chunk chunk : changed) {
            for (BlockPos pos : new ArrayList<>(chunk.getTileEntityMap().keySet())) {
                w.removeTileEntity(pos);
            }
            chunk.setStorageArrays(chunks.get(key(chunk.x, 0, chunk.z)));
        }
        for (Chunk chunk : changed) {
            chunk.generateSkylightMap();
            chunk.setLightPopulated(true);
            chunk.markDirty();
        }
        int count = 0;
        for (BlockPos pos : machines) {
            TileEntity te = w.getTileEntity(pos);
            if (te == null) throw new IOException("Missing tile at " + pos + ": " + w.getBlockState(pos));
            StationServices.connect(te);
            if (te instanceof EnergyStorageTile) {
                EnergyStorageTile e = (EnergyStorageTile) te;
                e.storage.setEnergyStored(e.getMaxEnergyStoredGC());
            }
            if (te instanceof IMultiBlock) {
                ((IMultiBlock) te).onCreate(w, pos);
                count++;
            }
            te.markDirty();
        }
        for (Map.Entry<BlockPos, String[]> entry : fittings.entrySet()) {
            BlockPos pos = entry.getKey();
            TileEntity te = w.getTileEntity(pos);
            String[] args = entry.getValue();
            switch (args[0]) {
                case "arc":
                    // Set the initial local angle only. The GC wrench and the
                    // lamp's own NBT manage all subsequent changes.
                    ((TileEntityArclamp) te).facing = Integer.parseInt(args[1]);
                    break;
                case "panel":
                    TileEntityPanelLight panel = (TileEntityPanelLight) te;
                    panel.meta = Integer.parseInt(args[1]);
                    panel.color = Integer.parseInt(args[2]);
                    break;
                case "beacon": {
                    NBTTagCompound data = te.writeToNBT(new NBTTagCompound());
                    data.setString("Name", args[1]);
                    te.readFromNBT(data);
                    ((DockBeacon) te).onLoad();
                    break;
                }
                case "sample": {
                    NBTTagCompound data = te.writeToNBT(new NBTTagCompound());
                    Item item = Item.REGISTRY.getObject(new ResourceLocation(args[1]));
                    if (item == null) throw new IOException("Missing exhibit " + args[1]);
                    data.setTag("Sample", new ItemStack(item, 1, Integer.parseInt(args[2])).writeToNBT(new NBTTagCompound()));
                    data.setString("DisplayBy", "地球 · 馆藏示例");
                    te.readFromNBT(data);
                    break;
                }
                case "route":
                    TileEntityPanelLight board = (TileEntityPanelLight) te;
                    int face = Integer.parseInt(args[1]);
                    board.meta = face ^ 1;
                    board.color = 0x142432;
                    board.getTileData().setInteger("RouteFace", face);
                    board.getTileData().setLong("RouteOrigin", pos.toLong());
                    board.getTileData().setString("NewEarthRoute",
                            String.join("\n", Arrays.copyOfRange(args, 2, args.length)));
                    break;
                case "pad":
                    TileEntityShortRangeTelepad pad = (TileEntityShortRangeTelepad) te;
                    pad.setAddress(Integer.parseInt(args[1]));
                    break;
                case "door":
                    TileEntityAirLockController door = (TileEntityAirLockController) te;
                    door.playerDistanceActivation = args.length == 1;
                    door.redstoneActivation = args.length > 1;
                    door.playerDistanceSelection = 1;
                    door.invertSelection = false;
                    break;
                default: throw new IOException("Unknown fitting " + args[0]);
            }
            te.markDirty();
        }
        fittings.forEach((pos, args) -> {
            if (args[0].equals("pad")) {
                TileEntityShortRangeTelepad pad = (TileEntityShortRangeTelepad) w.getTileEntity(pos);
                pad.setTargetAddress(Integer.parseInt(args[2]));
                pad.markDirty();
            }
        });
        for (Chunk chunk : changed) {
            PlayerChunkMapEntry entry = w.getPlayerChunkMap().getEntry(chunk.x, chunk.z);
            if (entry != null && entry.isSentToPlayers()) entry.sendPacket(new SPacketChunkData(chunk, 65535));
        }
        return changed.size() + " chunks, " + machines.size() + " tiles, " + count
                + " multi-blocks, " + fittings.size() + " fittings";
    }
}
