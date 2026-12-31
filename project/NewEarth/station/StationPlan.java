package newearth.preview;

import java.io.BufferedInputStream;
import java.io.DataInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayDeque;
import java.util.ArrayList;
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
import net.minecraft.init.Blocks;
import net.minecraft.init.Items;
import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.nbt.NBTTagList;
import net.minecraft.network.play.server.SPacketChunkData;
import net.minecraft.server.management.PlayerChunkMapEntry;
import net.minecraft.tileentity.TileEntity;
import net.minecraft.util.EnumFacing;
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
    private final boolean ae2 = Block.REGISTRY.containsKey(new ResourceLocation("appliedenergistics2:drive"));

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

    private static DataInputStream open(InputStream source) throws IOException {
        if (source == null) throw new IOException("Missing station.orb");
        return new DataInputStream(new BufferedInputStream(new GZIPInputStream(source)));
    }

    private static Map<BlockPos, String[]> readFittings(DataInputStream in) throws IOException {
        if (in.readInt() != 0x4e454f32) throw new IOException("Expected NEO2");
        int entries = in.readInt();
        if (entries < 0 || entries > 65536) throw new IOException("Bad fitting count");
        Map<BlockPos, String[]> index = new LinkedHashMap<>();
        for (int i = 0; i < entries; i++) {
            BlockPos pos = new BlockPos(in.readShort(), in.readUnsignedByte(), in.readShort());
            index.put(pos, text(in).split("\t", -1));
        }
        return index;
    }

    // Read only the equipment header. Existing previews get current directions
    // without replacing installed blocks or changing a player's save.
    static final class Directory {
        static final Map<BlockPos, String> names = new LinkedHashMap<>();
        static final Map<BlockPos, EnumFacing> faces = new LinkedHashMap<>();
        static final Map<BlockPos, BlockPos> moved = new LinkedHashMap<>();
        static final Map<BlockPos, Integer> arrivals = new LinkedHashMap<>();

        static {
            try (DataInputStream in = open(StationPlan.class.getResourceAsStream("/station.orb"))) {
                readFittings(in).forEach((pos, spec) -> {
                    if ("route".equals(spec[0])) {
                        names.put(pos, spec[1]);
                        faces.put(pos, EnumFacing.byIndex(Integer.parseInt(spec[2])));
                        if (spec.length == 4) {
                            BlockPos old = new BlockPos(pos.getX(), pos.getY(), Integer.parseInt(spec[3]));
                            moved.put(old, pos);
                            names.put(old, spec[1]);
                            faces.put(old, faces.get(pos));
                        }
                    } else if ("pad".equals(spec[0])) {
                        arrivals.put(pos, Integer.parseInt(spec[3]));
                    }
                });
            } catch (IOException ex) {
                throw new IllegalStateException("Cannot read station directory", ex);
            }
        }
    }

    public StationPlan(InputStream source) throws IOException {
        try (DataInputStream in = open(source)) {
            fittings.putAll(readFittings(in));
            palette = new IBlockState[in.readUnsignedShort()];
            tile = new boolean[palette.length];
            int[] lum = new int[palette.length], opacity = new int[palette.length];
            for (int i = 0; i < palette.length; i++) {
                ResourceLocation name = new ResourceLocation(text(in));
                int meta = in.readUnsignedByte();
                // AE2 is optional in NewEarth. Keep backplanes solid without importing an AE class.
                if (!ae2 && "appliedenergistics2".equals(name.getNamespace())) {
                    palette[i] = Block.REGISTRY.getObject(new ResourceLocation("galaxyspace:machineframes"))
                            .getDefaultState();
                    opacity[i] = 15;
                    continue;
                }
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
        if (!(w.provider instanceof WorldProviderOverworldOrbit) || !StationAir.installing(w))
            throw new IOException("Refusing to overwrite an unreserved orbit");
        // Vanilla postpones terrain population until the east/south neighbours exist.
        // Without this border the first visitor triggers full column relighting on the
        // populated station, even though the template already contains light arrays.
        // Finish generation in empty orbit. Only the original template columns are written.
        List<Chunk> changed = new ArrayList<>();
        for (long key : chunks.keySet()) {
            changed.add(w.getChunk((int)(key >> 32), (short)(key >> 16)));
        }
        for (Chunk chunk : changed) {
            for (int x = chunk.x - 1; x <= chunk.x + 1; ++x)
                for (int z = chunk.z - 1; z <= chunk.z + 1; ++z)
                    if (w.getChunkProvider().getLoadedChunk(x, z) == null) w.getChunk(x, z);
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
            if (ae2) StationNetwork.mark(te);
            if (pos.equals(StationOrbit.CHART)) te.getTileData().setBoolean("ChartTable", true);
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
                case "me":
                    if (ae2) {
                        installNetwork(te, args);
                    }
                    break;
                case "drawer": {
                    NBTTagCompound n = te.writeToNBT(new NBTTagCompound());
                    n.setByte("Dir", Byte.parseByte(args[1]));
                    te.readFromNBT(n);
                    break;
                }
                case "pipe": {
                    if (!ae2) continue;
                    NBTTagCompound n = te.writeToNBT(new NBTTagCompound());
                    byte[] parts = new byte[6];
                    parts[Integer.parseInt(args[1])] = Byte.parseByte(args[2]);
                    n.setByteArray("Parts", parts);
                    te.readFromNBT(n);
                    break;
                }
                case "screen":
                    StationDisplays.configure(te, args);
                    break;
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
                    data.setString("DisplayBy", "地球馆藏");
                    te.readFromNBT(data);
                    break;
                }
                case "route":
                    StationDisplays.identify(te, args[1]);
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
            if (te != null) te.markDirty();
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

    private static NBTTagCompound one(String id, int damage) throws IOException {
        Item item = Item.REGISTRY.getObject(new ResourceLocation(id));
        if (item == null) throw new IOException("Missing preview item: " + id);
        return new ItemStack(item, 1, damage).writeToNBT(new NBTTagCompound());
    }

    private static ItemStack part(String id, int meta, int count) throws IOException {
        ItemStack item = new ItemStack(one(id, meta));
        item.setCount(count);
        return item;
    }

    private static ItemStack gc(int meta, int count) throws IOException {
        return part("galacticraftcore:basic_item", meta, count);
    }

    private static void pattern(NBTTagList cards, boolean crafting, ItemStack result, ItemStack... inputs) throws IOException {
        NBTTagList in = new NBTTagList(), out = new NBTTagList();
        for (ItemStack input : inputs)
            in.appendTag(input.isEmpty() ? new NBTTagCompound() : input.writeToNBT(new NBTTagCompound()));
        out.appendTag(result.writeToNBT(new NBTTagCompound()));
        NBTTagCompound recipe = new NBTTagCompound();
        recipe.setTag("in", in);
        recipe.setTag("out", out);
        recipe.setBoolean("crafting", crafting);
        NBTTagCompound stack = one("appliedenergistics2:encoded_pattern", 0);
        stack.setTag("tag", recipe);
        stack.setInteger("Slot", cards.tagCount());
        cards.appendTag(stack);
    }

    // Installed once on new stations. The machines consume the ingredients themselves.
    static NBTTagList patterns(String job) throws IOException {
        NBTTagList cards = new NBTTagList();
        ItemStack iron = new ItemStack(Items.IRON_INGOT), blank = ItemStack.EMPTY;
        switch (job) {
            case "rail":
                pattern(cards, true, new ItemStack(Blocks.IRON_BARS, 16), iron, iron, iron, iron, iron, iron, blank, blank, blank);
                break;
            case "craft":
                ItemStack wire = part("galacticraftcore:aluminum_wire", 0, 1);
                ItemStack wool = new ItemStack(Blocks.WOOL), al = gc(5, 1), glass = new ItemStack(Blocks.GLASS_PANE);
                ItemStack steel = gc(9, 1), chip = gc(13, 1);
                pattern(cards, true, part("galacticraftcore:aluminum_wire", 0, 6), wool,wool,wool, al,al,al, wool,wool,wool);
                pattern(cards, true, part("galacticraftcore:fluid_pipe", 0, 6), glass,glass,glass, blank,blank,blank, glass,glass,glass);
                pattern(cards, true, part("galaxyspace:machineframes", 0, 1), steel,chip,steel, wire,new ItemStack(Blocks.REDSTONE_BLOCK),wire, steel,chip,steel);
                break;
            case "food":
                ItemStack can = part("galacticraftcore:canister", 0, 1);
                ItemStack[] fruit = {new ItemStack(Items.APPLE), new ItemStack(Items.CARROT),
                        new ItemStack(Items.MELON), new ItemStack(Items.POTATO)};
                for (int i = 0; i < fruit.length; i++)
                    pattern(cards, true, part("galacticraftcore:food", i, 1), can, fruit[i], fruit[i],
                            blank, blank, blank, blank, blank, blank);
                break;
            case "plates":
                pattern(cards, false, gc(11, 1), new ItemStack(Items.IRON_INGOT, 2));
                for (int i = 3; i <= 5; i++) pattern(cards, false, gc(i + 3, 1), gc(i, 2));
                break;
            case "steel":
                pattern(cards, false, gc(9, 1), gc(11, 1), new ItemStack(Items.COAL, 2));
                pattern(cards, false, gc(10, 1), gc(6, 1), gc(7, 1));
                pattern(cards, false, part("galaxyspace:compressed_plates", 0, 1), new ItemStack(Items.COAL, 9));
                break;
            case "chips":
                pattern(cards, false, gc(13, 5), new ItemStack(Items.DIAMOND), gc(2, 2), new ItemStack(Items.REDSTONE), new ItemStack(Blocks.REDSTONE_TORCH));
                pattern(cards, false, gc(14, 2), new ItemStack(Items.DIAMOND), gc(2, 2), new ItemStack(Items.REDSTONE), new ItemStack(Items.REPEATER));
                pattern(cards, false, gc(12, 15), new ItemStack(Items.DIAMOND), gc(2, 2), new ItemStack(Items.REDSTONE), new ItemStack(Items.DYE, 1, 4));
                break;
            case "alloy":
                pattern(cards, false, part("galaxyspace:compressed_plates", 4, 1), gc(10, 1), part("galaxyspace:compressed_plates", 0, 1), gc(8, 1));
                pattern(cards, false, part("galaxyspace:gs_basic", 0, 1), gc(9, 8), new ItemStack(Blocks.GLASS_PANE));
                break;
            case "smelt":
                pattern(cards, false, new ItemStack(Items.IRON_INGOT, 2), new ItemStack(Blocks.IRON_ORE));
                pattern(cards, false, new ItemStack(Items.GOLD_INGOT, 2), new ItemStack(Blocks.GOLD_ORE));
                pattern(cards, false, new ItemStack(Blocks.GLASS), new ItemStack(Blocks.SAND));
                break;
            case "recycle":
                pattern(cards, false, part("galaxyspace:gs_basic", 4, 6), part("galaxyspace:gs_basic", 3, 1));
                break;
            case "wool":
                pattern(cards, false, new ItemStack(Blocks.WOOL, 8), new ItemStack(Items.PAPER));
                break;
        }
        return cards;
    }

    /** UEL 0.56.6 native save tags, before the first AE grid tick. Only new templates receive parts. */
    private static void installNetwork(TileEntity te, String[] args) throws IOException {
        NBTTagCompound tag = te.writeToNBT(new NBTTagCompound());
        int side = Integer.parseInt(args[1]);
        String id = te.getBlockType().getRegistryName().getPath();
        if (id.equals("cable_bus")) {
            tag.setTag("def:6", one("appliedenergistics2:part", 16));
            if (args.length > 2) {
                tag.setTag("def:" + side, one("appliedenergistics2:part", Integer.parseInt(args[2])));
                if ("241".equals(args[2])) {
                    NBTTagCompound speed = one("appliedenergistics2:material", 30);
                    speed.setInteger("Slot", 0);
                    NBTTagList cards = new NBTTagList();
                    cards.appendTag(speed);
                    NBTTagCompound upgrades = new NBTTagCompound(), extra = new NBTTagCompound();
                    upgrades.setTag("Items", cards);
                    upgrades.setInteger("Size", 4);
                    extra.setTag("upgrades", upgrades);
                    tag.setTag("extra:" + side, extra);
                } else if ("261".equals(args[2])) {
                    NBTTagCompound oil = new net.minecraftforge.fluids.FluidStack(
                            micdoodle8.mods.galacticraft.core.GCFluids.fluidOil, 1000).writeToNBT(new NBTTagCompound());
                    oil.setLong("Cnt", 1000);
                    NBTTagCompound config = new NBTTagCompound(), extra = new NBTTagCompound();
                    config.setTag("#0", oil);
                    extra.setTag("config", config);
                    tag.setTag("extra:" + side, extra);
                } else if (args.length > 3) {
                    NBTTagCompound extra = new NBTTagCompound();
                    NBTTagCompound item = one(args[3], Integer.parseInt(args[4]));
                    if ("320".equals(args[2])) {
                        NBTTagCompound filter = new NBTTagCompound();
                        int index = 0;
                        for (String ore : new String[]{"coal_ore", "redstone_ore", "lapis_ore", "diamond_ore", "emerald_ore", "quartz_ore"}) {
                            NBTTagCompound entry = one("minecraft:" + ore, 0);
                            entry.setLong("Cnt", 1);
                            filter.setTag("#" + index++, entry);
                        }
                        extra.setTag("config", filter);
                    } else if ("260".equals(args[2])) {
                        // UEL export bus filter. No crafting card: only move finished cans.
                        item.setLong("Cnt", 1);
                        NBTTagCompound config = new NBTTagCompound();
                        config.setTag("#0", item);
                        extra.setTag("config", config);
                    } else {
                        extra.setTag("configuredItem", item);
                        extra.setBoolean("isLocked", true);
                    }
                    tag.setTag("extra:" + side, extra);
                }
            }
        } else {
            tag.setString("forward", net.minecraft.util.EnumFacing.byIndex(side).name());
            tag.setString("up", "UP");
            if (id.equals("drive")) {
                if (args.length > 3) tag.setInteger("priority", Integer.parseInt(args[3]));
                NBTTagCompound inventory = new NBTTagCompound();
                for (int i = 0; i < Integer.parseInt(args[2]); ++i)
                    inventory.setTag("item" + i, one("appliedenergistics2:storage_cell_1k", 0));
                if (te.getPos().equals(new BlockPos(28, 149, -180)))
                    inventory.setTag("item5", one("appliedenergistics2:fluid_storage_cell_1k", 0));
                tag.setTag("inv", inventory);
            } else if (id.equals("interface") && args.length > 2) {
                NBTTagList patterns = patterns(args[2]);
                if (side == 0) {
                    tag.setString("up", "NORTH");
                    tag.setBoolean("omniDirectional", false);
                    tag.setString("BLOCK", "YES");
                }
                NBTTagCompound slots = tag.getCompoundTag("patterns");
                slots.setTag("Items", patterns);
                tag.setTag("patterns", slots);
            }
        }
        te.readFromNBT(tag);
    }
}
