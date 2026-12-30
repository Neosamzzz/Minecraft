package newearth.preview;

import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import micdoodle8.mods.galacticraft.api.prefab.entity.EntityAutoRocket;
import micdoodle8.mods.galacticraft.api.prefab.entity.EntitySpaceshipBase;
import micdoodle8.mods.galacticraft.api.prefab.entity.EntityTieredRocket;
import micdoodle8.mods.galacticraft.api.tile.IFuelDock;
import micdoodle8.mods.galacticraft.api.world.IGalacticraftWorldProvider;
import micdoodle8.mods.galacticraft.core.entities.player.GCPlayerStats;
import micdoodle8.mods.galacticraft.core.tile.TileEntityBuggyFueler;
import micdoodle8.mods.galacticraft.core.tile.TileEntityTelemetry;
import micdoodle8.mods.galacticraft.core.util.OxygenUtil;
import net.minecraft.entity.Entity;
import net.minecraft.entity.EntityList;
import net.minecraft.entity.EntityLivingBase;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.entity.player.EntityPlayerMP;
import net.minecraft.item.ItemStack;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.nbt.NBTTagList;
import net.minecraft.server.MinecraftServer;
import net.minecraft.tileentity.TileEntity;
import net.minecraft.util.math.BlockPos;
import net.minecraft.world.IBlockAccess;
import net.minecraft.world.World;
import net.minecraft.world.WorldServer;
import net.minecraft.world.chunk.Chunk;
import net.minecraft.world.storage.WorldSavedData;
import net.minecraftforge.common.DimensionManager;
import net.minecraftforge.fml.common.FMLCommonHandler;
import net.minecraftforge.fml.relauncher.ReflectionHelper;
import newearth.scout.Rover;

/**
 * What GC's telemetry units watch. GC follows one entity instance, which a landed rocket or a respawned
 * player no longer is. Here a unit is bound to something that lasts: a landing pad, a person, a vehicle,
 * the station or another unit. Whatever entity that currently means is handed to GC, whose own packets
 * and display page keep working. Nothing here loads a chunk or a world.
 */
public final class Telemetry extends WorldSavedData {
    static final byte NONE = 0, PAD = 1, PLAYER = 2, VEHICLE = 3, ENTITY = 4, STATION = 5, RELAY = 6;
    /** Conditions a unit can turn into a redstone signal. */
    static final byte DOCKED = 1, LAUNCHED = 2, AIRLESS = 4;
    static final int REACH = 64, NEAR = 16, PACE = 10, LOW = 20;
    private static final String KEY = "newearth_telemetry", TAG = "NewEarthLink";
    private static Telemetry current;

    private final Map<Integer, Map<BlockPos, Unit>> units = new HashMap<>();
    /** The last readings taken inside the station, which can only be sampled while someone is aboard. */
    private final List<Row> aboard = new ArrayList<>();
    private long aboardAt;

    /** A target by its lasting identity. */
    static final class Link {
        byte kind;
        UUID id;
        BlockPos pos = BlockPos.ORIGIN;
        int dimension;
        String title = "";

        Link() { }

        Link(byte kind, UUID id, String title) {
            this.kind = kind;
            this.id = id;
            this.title = title;
        }

        Link(byte kind, int dimension, BlockPos pos, String title) {
            this.kind = kind;
            this.dimension = dimension;
            this.pos = pos;
            this.title = title;
        }

        boolean same(Link o) {
            return kind == o.kind && Objects.equals(id, o.id) && dimension == o.dimension && pos.equals(o.pos);
        }

        NBTTagCompound save() {
            NBTTagCompound n = new NBTTagCompound();
            n.setByte("Kind", kind);
            if (id != null) n.setUniqueId("Id", id);
            n.setLong("Pos", pos.toLong());
            n.setInteger("Dim", dimension);
            n.setString("Title", title);
            return n;
        }

        static Link load(NBTTagCompound n) {
            Link l = new Link(n.getByte("Kind"), n.getInteger("Dim"), BlockPos.fromLong(n.getLong("Pos")), n.getString("Title"));
            if (n.hasUniqueId("Id")) l.id = n.getUniqueId("Id");
            boolean identified = l.kind != PLAYER && l.kind != VEHICLE && l.kind != ENTITY || l.id != null;
            return l.kind < NONE || l.kind > RELAY || !identified ? new Link() : l;
        }
    }

    static final class Row {
        final String name, value;
        final boolean live;
        Row(String name, String value, boolean live) {
            this.name = name;
            this.value = value;
            this.live = live;
        }
    }

    /** One set of readings, already worded. A title starting with # is a language key. */
    static final class Reading {
        byte icon, facts, signals;
        String title = "", status = "", place = "", gauge = "", amount = "";
        int percent = -1;
        /** Present is false while the target cannot be read. Live marks something in progress or in need of attention. */
        boolean present, live;
        final List<Row> rows = new ArrayList<>();
        final List<String> notes = new ArrayList<>();

        void row(String name, String value) { row(name, value, false); }
        void row(String name, String value, boolean live) { rows.add(new Row(name, value, live)); }

        void gauge(String name, int percent) { gauge(name, percent, percent + "%"); }
        void gauge(String name, int percent, String amount) {
            gauge = name;
            this.percent = Math.max(0, Math.min(100, percent));
            this.amount = amount;
        }

        NBTTagCompound save() {
            NBTTagCompound n = new NBTTagCompound();
            n.setByteArray("Marks", new byte[]{icon, facts, signals, (byte)percent, (byte)(present ? 1 : 0), (byte)(live ? 1 : 0)});
            n.setString("Title", title);
            n.setString("Status", status);
            n.setString("Place", place);
            n.setString("Gauge", gauge);
            n.setString("Amount", amount);
            n.setTag("Rows", rows(rows));
            StringBuilder text = new StringBuilder();
            for (String s : notes) text.append(s).append('\n');
            n.setString("Notes", text.toString());
            return n;
        }

        static Reading load(NBTTagCompound n) {
            Reading r = new Reading();
            byte[] m = n.getByteArray("Marks");
            if (m.length == 6) {
                r.icon = m[0];
                r.facts = m[1];
                r.signals = m[2];
                r.percent = m[3];
                r.present = m[4] != 0;
                r.live = m[5] != 0;
            }
            r.title = n.getString("Title");
            r.status = n.getString("Status");
            r.place = n.getString("Place");
            r.gauge = n.getString("Gauge");
            r.amount = n.getString("Amount");
            rows(n.getTagList("Rows", 10), r.rows);
            for (String s : n.getString("Notes").split("\n")) if (!s.isEmpty()) r.notes.add(s);
            return r;
        }

        private static NBTTagList rows(List<Row> rows) {
            NBTTagList list = new NBTTagList();
            for (Row r : rows) {
                NBTTagCompound n = new NBTTagCompound();
                n.setString("K", r.name);
                n.setString("V", r.value);
                n.setBoolean("L", r.live);
                list.appendTag(n);
            }
            return list;
        }

        private static void rows(NBTTagList list, List<Row> out) {
            for (int i = 0; i < list.tagCount(); i++) {
                NBTTagCompound n = list.getCompoundTagAt(i);
                out.add(new Row(n.getString("K"), n.getString("V"), n.getBoolean("L")));
            }
        }
    }

    /** One telemetry block. Its binding is stored in the block, its name and last readings also in the catalogue. */
    static final class Unit {
        final int dimension;
        final BlockPos pos;
        String name = "", home = "", age = "";
        Link link = new Link();
        Reading reading = new Reading();
        /** The overworld time of the last successful reading. */
        long at;
        byte mode;
        /** Settled units have been bound, disconnected or linked by hand and are never bound automatically. */
        boolean settled, on;
        /** Bound without being asked. Such a link gives way to any other. */
        boolean auto;
        /** The rocket that left the watched pad. */
        UUID followed;
        /** A frequency module left in the unit for everyone near it. Only the block holds it, never the catalogue. */
        ItemStack module = ItemStack.EMPTY;
        private TileEntityTelemetry tile;
        private Entity fed;

        Unit(int dimension, BlockPos pos) {
            this.dimension = dimension;
            this.pos = pos.toImmutable();
        }

        String label() { return name.isEmpty() ? "遥感装置" : name; }

        private NBTTagCompound config() {
            NBTTagCompound n = new NBTTagCompound();
            n.setTag("Link", link.save());
            n.setString("Name", name);
            n.setByte("Mode", mode);
            n.setBoolean("Settled", settled);
            n.setBoolean("On", on);
            n.setBoolean("Auto", auto);
            if (followed != null) n.setUniqueId("Followed", followed);
            if (!module.isEmpty()) n.setTag("Module", module.writeToNBT(new NBTTagCompound()));
            return n;
        }

        private void configure(NBTTagCompound n) {
            link = Link.load(n.getCompoundTag("Link"));
            name = n.getString("Name");
            mode = n.getByte("Mode");
            settled = n.getBoolean("Settled");
            on = n.getBoolean("On");
            auto = n.getBoolean("Auto");
            followed = n.hasUniqueId("Followed") ? n.getUniqueId("Followed") : null;
            module = n.hasKey("Module", 10) ? new ItemStack(n.getCompoundTag("Module")) : ItemStack.EMPTY;
        }

        NBTTagCompound save() {
            NBTTagCompound n = new NBTTagCompound();
            n.setInteger("Dim", dimension);
            n.setLong("Pos", pos.toLong());
            n.setString("Name", name);
            n.setString("Home", home);
            n.setByte("Mode", mode);
            n.setTag("Link", link.save());
            n.setTag("Reading", reading.save());
            return n;
        }

        static Unit load(NBTTagCompound n) {
            Unit u = new Unit(n.getInteger("Dim"), BlockPos.fromLong(n.getLong("Pos")));
            u.name = n.getString("Name");
            u.home = n.getString("Home");
            u.mode = n.getByte("Mode");
            u.link = Link.load(n.getCompoundTag("Link"));
            u.reading = Reading.load(n.getCompoundTag("Reading"));
            u.at = n.getLong("At");
            u.age = n.getString("Age");
            return u;
        }
    }

    public Telemetry(String name) { super(name); }

    static Telemetry get() { return current; }

    static void load(WorldServer surface) {
        current = (Telemetry)surface.getPerWorldStorage().getOrLoadData(Telemetry.class, KEY);
        if (current == null) {
            current = new Telemetry(KEY);
            surface.getPerWorldStorage().setData(KEY, current);
        }
    }

    static void reset() { current = null; }

    @Override public NBTTagCompound writeToNBT(NBTTagCompound tag) {
        NBTTagList list = new NBTTagList();
        // An unnamed unit is only of interest where it stands, and its block has its settings.
        for (Unit u : all()) if (!u.name.isEmpty()) {
            NBTTagCompound n = u.save();
            n.setLong("At", u.at);
            list.appendTag(n);
        }
        tag.setTag("Units", list);
        tag.setTag("Aboard", Reading.rows(aboard));
        tag.setLong("AboardAt", aboardAt);
        return tag;
    }

    @Override public void readFromNBT(NBTTagCompound tag) {
        units.clear();
        aboard.clear();
        NBTTagList list = tag.getTagList("Units", 10);
        for (int i = 0; i < list.tagCount(); i++) put(Unit.load(list.getCompoundTagAt(i)));
        Reading.rows(tag.getTagList("Aboard", 10), aboard);
        aboardAt = tag.getLong("AboardAt");
    }

    Collection<Unit> all() {
        List<Unit> all = new ArrayList<>();
        for (Map<BlockPos, Unit> world : units.values()) all.addAll(world.values());
        return all;
    }

    Unit at(int dimension, BlockPos pos) {
        Map<BlockPos, Unit> world = units.get(dimension);
        return world == null ? null : world.get(pos);
    }

    private void put(Unit u) { units.computeIfAbsent(u.dimension, k -> new HashMap<>()).put(u.pos, u); }

    static long clock() {
        WorldServer surface = DimensionManager.getWorld(0);
        return surface == null ? 0 : surface.getTotalWorldTime();
    }

    static String age(long at) {
        long seconds = (clock() - at) / 20;
        if (at <= 0 || seconds < 4) return "";
        return seconds < 60 ? "刚才" : seconds < 3600 ? seconds / 60 + " 分钟前" : seconds < 86400 ? seconds / 3600 + " 小时前" : seconds / 86400 + " 天前";
    }

    static String planet(int dimension) {
        OrbitSurface surface = LiftSite.surface(dimension);
        if (surface != null) return surface.title;
        if (dimension == -1) return "下界";
        if (dimension == 1) return "末地";
        World world = DimensionManager.getWorld(dimension);
        if (world == null) return "维度 " + dimension;
        if (StationAir.station(world)) return "空间站";
        return world.provider instanceof micdoodle8.mods.galacticraft.core.dimension.WorldProviderSpaceStation
                ? "轨道" : world.provider.getDimensionType().getName();
    }

    // ------------------------------------------------------------------ the block

    /** Called at the head of GC's own tick, so that the entity handed over is the one GC reports. */
    public static void update(TileEntityTelemetry tile) {
        World world = tile.getWorld();
        if (current == null || !(world instanceof WorldServer)) return;
        Unit u = current.at(world.provider.getDimension(), tile.getPos());
        // GC drops an unresolved link on its second tick. Read it before that.
        if (u == null || u.tile != tile) u = current.adopt(tile);
        else if ((world.getTotalWorldTime() + (tile.getPos().hashCode() & 7)) % PACE != 0) return;
        current.measure(u);
    }

    Unit adopt(TileEntityTelemetry tile) {
        int dimension = tile.getWorld().provider.getDimension();
        Unit u = at(dimension, tile.getPos());
        if (u != null && u.tile == tile) return u;
        Unit known = u;
        u = new Unit(dimension, tile.getPos());
        u.tile = tile;
        NBTTagCompound data = tile.getTileData();
        if (data.hasKey(TAG, 10)) {
            u.configure(data.getCompoundTag(TAG));
            if (known != null && known.link.same(u.link)) {
                u.reading = known.reading;
                u.at = known.at;
            }
        } else {
            UUID old = inherited(tile);
            u.settled = old != null;
            // A worn module takes its link away again when it comes off. Leave that arrangement to GC.
            if (old != null && !person(tile.getWorld().getMinecraftServer(), old)) u.link = new Link(ENTITY, old, "");
        }
        put(u);
        return u;
    }

    /** A link made before this version, by GC or by the launch control add-on. */
    static UUID inherited(TileEntityTelemetry tile) {
        UUID id = null;
        if (tile.linkedEntity != null) id = tile.linkedEntity.getUniqueID();
        if (id == null) try {
            id = ReflectionHelper.getPrivateValue(TileEntityTelemetry.class, tile, "toUpdate");
        } catch (RuntimeException absent) {
            // Another GC build. Its saved link is still in the tag below.
        }
        if (id == null || id.getMostSignificantBits() == 0 && id.getLeastSignificantBits() == 0) {
            id = null;
            String saved = tile.writeToNBT(new NBTTagCompound()).getString("gslcTrackedUUID");
            if (!saved.isEmpty()) try {
                id = UUID.fromString(saved);
            } catch (IllegalArgumentException damaged) {
                return null;
            }
        }
        return id != null && id.getMostSignificantBits() == 0 && id.getLeastSignificantBits() == 0 ? null : id;
    }

    private static boolean person(MinecraftServer server, UUID id) {
        return server != null && (server.getPlayerList().getPlayerByUUID(id) != null
                || server.getPlayerProfileCache().getProfileByUUID(id) != null);
    }

    private void store(Unit u) {
        u.tile.getTileData().setTag(TAG, u.config());
        u.tile.markDirty();
        markDirty();
    }

    /** The module in the unit goes the way the contents of any broken block go. */
    public static void removed(World world, BlockPos pos) {
        TileEntity tile = world.getTileEntity(pos);
        if (world.isRemote || !(tile instanceof TileEntityTelemetry)) return;
        NBTTagCompound config = tile.getTileData().getCompoundTag(TAG);
        if (!config.hasKey("Module", 10)) return;
        ItemStack module = new ItemStack(config.getCompoundTag("Module"));
        config.removeTag("Module");
        Unit u = current == null ? null : current.at(world.provider.getDimension(), pos);
        if (u != null) u.module = ItemStack.EMPTY;
        net.minecraft.inventory.InventoryHelper.spawnItemStack(world, pos.getX(), pos.getY(), pos.getZ(), module);
    }

    void keep(Unit u, ItemStack module) {
        u.module = module;
        store(u);
    }

    /** The nearest working unit with a module in it, for someone who carries none. */
    Unit shared(World world, double x, double y, double z) {
        Unit best = null;
        double reach = REACH * REACH;
        Map<BlockPos, Unit> here = units.get(world.provider.getDimension());
        if (here != null) for (Unit u : here.values()) {
            double far = u.pos.distanceSqToCenter(x, y, z);
            if (u.module.isEmpty() || u.tile == null || u.tile.isInvalid() || far > reach || !world.isBlockLoaded(u.pos)) continue;
            reach = far;
            best = u;
        }
        return best;
    }

    /** What a module remembers is part of the item. Whoever holds the item has to save it. */
    void changed(ItemStack module) {
        for (Unit u : all()) if (u.module == module && u.tile != null) store(u);
    }

    void bind(Unit u, Link link) {
        u.link = link;
        u.settled = true;
        u.auto = false;
        u.followed = null;
        u.reading = new Reading();
        u.at = 0;
        u.fed = null;
        u.tile.removeTrackedEntity();
        measure(u);
        if (u.mode != 0 && (allowed(u) & u.mode) == 0) u.mode = 0;
        store(u);
        signal(u);
    }

    void rename(Unit u, String name) {
        u.name = clean(name);
        store(u);
    }

    static String clean(String name) {
        name = net.minecraft.util.ChatAllowedCharacters.filterAllowedCharacters(name).trim();
        return name.length() > 12 ? name.substring(0, 12).trim() : name;
    }

    static byte allowed(Unit u) {
        return u.link.kind == PAD ? DOCKED | LAUNCHED : u.link.kind == PLAYER ? AIRLESS : u.reading.signals;
    }

    /** Off, then each condition this target can be in. */
    void cycle(Unit u) {
        int allowed = allowed(u), next = u.mode == 0 ? 1 : u.mode << 1;
        while (next <= AIRLESS && (allowed & next) == 0) next <<= 1;
        u.mode = (byte)(next > AIRLESS ? 0 : next);
        store(u);
        signal(u);
        // Dust next to the block may have to connect or let go.
        u.tile.getWorld().notifyNeighborsOfStateChange(u.pos, u.tile.getBlockType(), false);
    }

    private void signal(Unit u) {
        boolean on = u.reading.present && (u.mode & u.reading.facts) != 0;
        if (on == u.on) return;
        u.on = on;
        store(u);
        u.tile.getWorld().notifyNeighborsOfStateChange(u.pos, u.tile.getBlockType(), false);
    }

    /** The block stays an ordinary solid cube, so nothing attached to it falls off. Only its output changes. */
    public static int power(IBlockAccess world, BlockPos pos) {
        TileEntity tile = world.getTileEntity(pos);
        return tile instanceof TileEntityTelemetry && tile.getTileData().getCompoundTag(TAG).getBoolean("On") ? 15 : 0;
    }

    public static boolean wired(IBlockAccess world, BlockPos pos) {
        TileEntity tile = world.getTileEntity(pos);
        if (!(tile instanceof TileEntityTelemetry)) return false;
        World own = tile.getWorld();
        if (own != null && own.isRemote) return TelemetryLink.wired(own.provider.getDimension(), pos);
        return tile.getTileData().getCompoundTag(TAG).getByte("Mode") != 0;
    }

    // ------------------------------------------------------------------ measuring

    void measure(Unit u) {
        TileEntityTelemetry tile = u.tile;
        WorldServer world = (WorldServer)tile.getWorld();
        u.home = planet(u.dimension);
        Entity linked = tile.linkedEntity;
        // Someone has just put on a module that points here. Logging in with an old one on is not a new request.
        if (u.link.kind != NONE && linked instanceof EntityPlayerMP && linked != u.fed && (u.auto || linked.ticksExisted > 100)
                && !TelemetryLink.stowed((EntityPlayer)linked)
                && !linked.getUniqueID().equals(u.link.id)) {
            u.link = new Link();
            u.settled = true;
            u.auto = false;
            u.reading = new Reading();
            u.fed = null;
            store(u);
        }
        if (u.link.kind == NONE && !u.settled && linked == null) settle(u, world);
        // A manned rocket is an item by the time it lands. Its pad is what will still be there.
        if (u.link.kind == ENTITY) {
            Entity e = find(u.link.id);
            Link pad = e instanceof EntityTieredRocket ? berth((EntityTieredRocket)e) : null;
            if (pad != null) {
                u.link = pad;
                store(u);
            }
        }
        Entity[] watched = new Entity[1];
        Reading next = read(u, watched);
        if (u.link.kind != NONE && (tile.linkedEntity != watched[0] || u.fed != watched[0])) {
            if (watched[0] == null) tile.removeTrackedEntity();
            else if (tile.linkedEntity != watched[0]) tile.addTrackedEntity(watched[0]);
            u.fed = watched[0];
        }
        if (next.present && u.link.kind != RELAY) u.at = clock();
        u.age = u.link.kind == NONE ? "" : age(u.at);
        u.reading = next;
        if (!u.name.isEmpty()) markDirty();
        signal(u);
    }

    /** Nearby pads, and the posts the station was built with, need no introduction. */
    private void settle(Unit u, WorldServer world) {
        Link link = null;
        String name = "";
        BlockPos p = u.pos;
        if (StationAir.station(world)) {
            if (p.getY() == 168 && p.getZ() == 311 && Math.abs(p.getX()) == 6) {
                TileEntity pad = nearest(world, new BlockPos(p.getX() < 0 ? -38 : 38, 145, 319), 8);
                if (pad != null) link = new Link(PAD, u.dimension, pad.getPos(), "停机坪");
                name = p.getX() < 0 ? "西发射井" : "东发射井";
            } else if (p.equals(new BlockPos(-12, 178, 0))) {
                link = new Link(STATION, 0, BlockPos.ORIGIN, "空间站");
                name = "空间站";
            }
        }
        if (link == null && name.isEmpty()) {
            TileEntity pad = nearest(world, p, NEAR);
            if (pad != null) link = new Link(PAD, u.dimension, pad.getPos(), "停机坪");
        }
        if (link == null) return;
        u.link = link;
        u.auto = true;
        if (u.name.isEmpty()) u.name = name;
        store(u);
    }

    static List<TileEntity> pads(World world, BlockPos centre, int radius) {
        List<TileEntity> found = new ArrayList<>();
        for (int x = centre.getX() - radius >> 4; x <= centre.getX() + radius >> 4; x++)
            for (int z = centre.getZ() - radius >> 4; z <= centre.getZ() + radius >> 4; z++) {
                Chunk chunk = world.getChunkProvider().getLoadedChunk(x, z);
                if (chunk == null) continue;
                for (TileEntity te : chunk.getTileEntityMap().values())
                    if (te instanceof IFuelDock && !(te instanceof TileEntityBuggyFueler) && !te.isInvalid()
                            && te.getPos().distanceSq(centre) <= radius * radius) found.add(te);
            }
        found.sort(java.util.Comparator.comparingDouble(te -> te.getPos().distanceSq(centre)));
        return found;
    }

    private static TileEntity nearest(World world, BlockPos centre, int radius) {
        List<TileEntity> found = pads(world, centre, radius);
        return found.isEmpty() ? null : found.get(0);
    }

    private static Link berth(EntityTieredRocket rocket) {
        for (TileEntity te : pads(rocket.world, new BlockPos(rocket), 6))
            if (((IFuelDock)te).getDockedEntity() == rocket)
                return new Link(PAD, rocket.world.provider.getDimension(), te.getPos(), "停机坪");
        return null;
    }

    static Entity find(UUID id) {
        if (id == null) return null;
        for (WorldServer world : DimensionManager.getWorlds()) {
            Entity e = world.getEntityFromUuid(id);
            if (e != null && !e.isDead) return e;
        }
        return null;
    }

    /** The lasting identity of something a player points a module at, or null for anything not worth watching. */
    static Link identify(Entity e) {
        if (e == null || e.isDead) return null;
        if (e instanceof EntityPlayer) return new Link(PLAYER, e.getUniqueID(), e.getName());
        if (e instanceof Rover) return new Link(VEHICLE, e.getUniqueID(), "探索车");
        if (e instanceof EntityTieredRocket) {
            Link pad = berth((EntityTieredRocket)e);
            if (pad != null) {
                pad.title = title(e);
                return pad;
            }
        }
        return watchable(e) ? new Link(ENTITY, e.getUniqueID(), title(e)) : null;
    }

    static boolean watchable(Entity e) {
        return e instanceof Rover || e instanceof micdoodle8.mods.galacticraft.api.entity.ITelemetry
                || e instanceof EntityLivingBase && !(e instanceof net.minecraft.entity.item.EntityArmorStand);
    }

    static String title(Entity e) {
        if (e.hasCustomName() || e instanceof EntityPlayer) return e.getName();
        if (e instanceof EntityTieredRocket) {
            int tier = ((EntityTieredRocket)e).getRocketTier();
            return StationStyle.tier(tier) + (tier > 0 && tier <= 10 ? "火箭" : "");
        }
        if (e instanceof EntityAutoRocket) return "货运火箭";
        String key = EntityList.getEntityString(e);
        return key == null ? "目标" : "#entity." + key + ".name";
    }

    private Reading read(Unit u, Entity[] watched) {
        Link link = u.link;
        Reading r = new Reading();
        r.icon = link.kind;
        r.title = link.title;
        switch (link.kind) {
            case NONE:
                Entity worn = u.tile == null ? null : u.tile.linkedEntity;
                if (worn == null) return r;
                r.icon = worn instanceof EntityPlayer ? PLAYER : ENTITY;
                return entity(worn, r);
            case PAD: return pad(u, r, watched);
            case PLAYER:
                MinecraftServer server = FMLCommonHandler.instance().getMinecraftServerInstance();
                EntityPlayerMP p = server == null ? null : server.getPlayerList().getPlayerByUUID(link.id);
                if (p == null) return lost(u, "不在线", false, "最后在" + place(u), "上线后自动接上", "不用重新绑定");
                watched[0] = p;
                return player(p, r);
            case VEHICLE:
                Entity car = find(link.id);
                return car instanceof Rover ? vehicle((Rover)car, r)
                        : lost(u, "没有信号", true, "最后在" + place(u), "已收起或区域未加载");
            case ENTITY:
                Entity e = find(link.id);
                if (e == null) return lost(u, "没有信号", true, "最后在" + place(u), "已消失或区域未加载");
                watched[0] = e;
                return entity(e, r);
            case STATION:
                r.title = "空间站";
                if (!StationProject.founded()) {
                    r.status = "还没有开工";
                    return r;
                }
                StationProject.report(r);
                if (StationProject.finished()) {
                    r.rows.addAll(aboard);
                    String age = age(aboardAt);
                    if (!aboard.isEmpty() && !age.isEmpty()) r.row("站内读数", age);
                }
                r.present = true;
                return r;
            case RELAY: return relay(u, r);
            default: return r;
        }
    }

    private static String place(Unit u) { return u.reading.place.isEmpty() ? "未知位置" : u.reading.place; }

    /** The target cannot be read. Keep what is worth keeping and say plainly why. */
    private static Reading lost(Unit u, String status, boolean values, String... notes) {
        Reading old = u.reading, r = new Reading();
        r.icon = u.link.kind;
        r.title = old.title.isEmpty() ? u.link.title : old.title;
        r.place = old.place;
        r.status = status;
        r.live = true;
        r.signals = old.signals;
        if (values && old.percent >= 0) {
            r.gauge(old.gauge, old.percent, old.amount);
            for (Row row : old.rows) r.row(row.name, row.value);
        }
        r.notes.addAll(java.util.Arrays.asList(notes));
        return r;
    }

    private Reading pad(Unit u, Reading r, Entity[] watched) {
        WorldServer world = DimensionManager.getWorld(u.link.dimension);
        r.signals = DOCKED | LAUNCHED;
        if (world == null || !world.isBlockLoaded(u.link.pos))
            return lost(u, "没有信号", true, "停机坪区域未加载");
        TileEntity te = world.getTileEntity(u.link.pos);
        r.title = "停机坪";
        r.place = planet(u.link.dimension);
        if (!(te instanceof IFuelDock)) {
            r.status = "已经拆除";
            r.live = true;
            r.notes.add("从右边另选一个");
            return r;
        }
        Object docked = ((IFuelDock)te).getDockedEntity();
        Entity rocket = docked instanceof Entity && !((Entity)docked).isDead ? (Entity)docked : null;
        if (rocket != null) {
            if (!rocket.getUniqueID().equals(u.followed)) {
                u.followed = rocket.getUniqueID();
                if (u.tile != null) store(u);
            }
        } else if (u.followed != null) {
            rocket = world.getEntityFromUuid(u.followed);
            if (rocket == null || rocket.isDead) {
                rocket = null;
                u.followed = null;
                if (u.tile != null) store(u);
            }
        }
        r.present = true;
        if (rocket == null) {
            r.status = "空着";
            r.notes.add("火箭停上来就显示");
            return r;
        }
        watched[0] = rocket;
        r.title = title(rocket);
        if (rocket instanceof EntitySpaceshipBase) rocket((EntitySpaceshipBase)rocket, r);
        if (r.facts != 0) r.notes.add(r.facts == DOCKED ? "起飞后继续跟随" : "飞走后等下一枚");
        return r;
    }

    private static void rocket(EntitySpaceshipBase e, Reading r) {
        EntitySpaceshipBase.EnumLaunchPhase phase = EntitySpaceshipBase.EnumLaunchPhase.values()[Math.max(0, Math.min(3, e.launchPhase))];
        int capacity = e.fuelTank.getCapacity(), fuel = capacity <= 0 ? 0 : (int)(100L * e.fuelTank.getFluidAmount() / capacity);
        r.signals = DOCKED | LAUNCHED;
        switch (phase) {
            case IGNITED:
                r.status = "倒计时 " + (e.timeUntilLaunch + 19) / 20;
                break;
            case LAUNCHED:
                r.status = "飞行中";
                r.facts = LAUNCHED;
                break;
            case LANDING:
                r.status = "降落中";
                break;
            default:
                r.status = fuel >= 99 ? "燃料已满" : "已停稳";
                r.facts = DOCKED;
        }
        r.live = phase != EntitySpaceshipBase.EnumLaunchPhase.UNIGNITED;
        r.gauge("燃料", fuel);
        r.row("高度", "Y " + StationStyle.number((int)e.posY), r.live);
        double speed = Math.sqrt(e.motionX * e.motionX + e.motionY * e.motionY + e.motionZ * e.motionZ) * 20;
        r.row("速度", r.live ? String.format(java.util.Locale.ROOT, "%.1f m/s", speed) : "0 m/s", r.live);
    }

    private static Reading entity(Entity e, Reading r) {
        r.present = true;
        r.title = title(e);
        r.place = planet(e.dimension);
        if (e instanceof EntityPlayerMP) return player((EntityPlayerMP)e, r);
        if (e instanceof EntitySpaceshipBase) {
            rocket((EntitySpaceshipBase)e, r);
            return r;
        }
        r.status = "有信号";
        if (e instanceof EntityLivingBase) {
            EntityLivingBase body = (EntityLivingBase)e;
            r.gauge("生命", (int)Math.ceil(100 * body.getHealth() / Math.max(1, body.getMaxHealth())));
        }
        r.row("位置", (int)Math.floor(e.posX) + " / " + (int)Math.floor(e.posZ));
        r.row("高度", "Y " + (int)e.posY);
        return r;
    }

    private static Reading player(EntityPlayerMP p, Reading r) {
        r.present = true;
        r.title = p.getName();
        r.place = planet(p.dimension);
        r.signals = AIRLESS;
        int air = air(p), health = (int)Math.ceil(100 * p.getHealth() / Math.max(1, p.getMaxHealth()));
        boolean hostile = !p.isCreative() && !p.isSpectator() && p.world.provider instanceof IGalacticraftWorldProvider
                && !((IGalacticraftWorldProvider)p.world.provider).hasBreathableAtmosphere()
                && !OxygenUtil.isAABBInBreathableAirBlock(p);
        boolean gasping = hostile && air < LOW;
        r.status = !p.isEntityAlive() ? "已倒下" : gasping ? air <= 0 ? "没有氧气" : "氧气不足" : "在线";
        r.live = !p.isEntityAlive() || gasping;
        if (gasping) r.facts = AIRLESS;
        if (air >= 0 || hostile) {
            r.gauge("氧气", Math.max(0, air));
            r.row("生命", health + "%", health < 30);
        } else r.gauge("生命", health);
        r.row("饱食", p.getFoodStats().getFoodLevel() * 5 + "%", p.getFoodStats().getFoodLevel() < 5);
        Entity craft = p.getRidingEntity();
        if (craft instanceof Rover || craft instanceof EntitySpaceshipBase)
            r.row("乘坐", craft instanceof Rover ? "探索车" : title(craft));
        return r;
    }

    /** What is left in both tanks, or -1 with none fitted. GC keeps the live figure apart from the item. */
    private static int air(EntityPlayerMP p) {
        GCPlayerStats stats = GCPlayerStats.get(p);
        if (stats == null) return -1;
        int left = 0, room = 0;
        ItemStack[] tanks = {stats.getTankInSlot1(), stats.getTankInSlot2()};
        for (int i = 0; i < 2; i++) {
            if (tanks[i].isEmpty() || tanks[i].getMaxDamage() <= 0) continue;
            // Creative and infinite tanks never run down.
            if (!(tanks[i].getItem() instanceof micdoodle8.mods.galacticraft.core.items.ItemOxygenTank)) return 100;
            left += Math.max(0, i == 0 ? stats.getAirRemaining() : stats.getAirRemaining2());
            room += tanks[i].getMaxDamage();
        }
        return room == 0 ? -1 : Math.min(100, (int)Math.ceil(100D * left / room));
    }

    private static Reading vehicle(Rover car, Reading r) {
        r.present = true;
        r.title = car.hasCustomName() ? car.getName() : car.aircraft() ? "飞行器" : "探索车";
        r.place = planet(car.dimension);
        StringBuilder crew = new StringBuilder();
        for (int i = 0; i < 4; i++) {
            Entity e = car.occupant(i);
            if (e != null) crew.append(crew.length() == 0 ? "" : "、").append(e instanceof EntityPlayer ? e.getName() : "乘客");
        }
        r.status = car.airborne() ? "飞行中" : car.percent() < 10 ? "电量不足" : crew.length() > 0 ? "有人驾乘" : "停着";
        r.live = car.airborne() || car.percent() < 10;
        r.gauge("电量", car.percent());
        r.row("乘员", crew.length() == 0 ? "空车" : crew.toString());
        r.row("位置", (int)Math.floor(car.posX) + " / " + (int)Math.floor(car.posZ));
        if (car.airborne()) r.row("高度", "Y " + (int)car.posY, true);
        return r;
    }

    private Reading relay(Unit u, Reading r) {
        Unit source = at(u.link.dimension, u.link.pos);
        if (source == null) {
            r.status = "已经拆除";
            r.live = true;
            r.notes.add("从右边另选一个");
            return r;
        }
        if (!StationProject.finished()) return lost(u, "没有中继", true, "空间站竣工后可用");
        Reading from = source.reading;
        r.icon = from.icon;
        r.title = source.label();
        r.place = source.home;
        r.status = from.status;
        r.row("目标", from.title);
        if (from.percent >= 0) r.gauge(from.gauge, from.percent, from.amount);
        r.signals = from.signals;
        u.at = source.at;
        // A unit whose chunk is not loaded stands still. What it last reported is not what is happening now.
        r.present = from.present && clock() - source.at <= 3 * PACE;
        if (r.present) {
            r.live = from.live;
            r.facts = from.facts;
        } else r.notes.add(from.present ? "装置所在区域未加载" : "装置收不到目标");
        for (Row row : from.rows) r.row(row.name, row.value, row.live && r.present);
        return r;
    }

    /** What a module shows for the target it remembers, without a unit. */
    Reading probe(Link link) {
        Unit u = new Unit(0, BlockPos.ORIGIN);
        u.link = link;
        return read(u, new Entity[1]);
    }

    /** Called with each sample of the station's rooms. */
    static void aboard(StationReadings data) {
        if (current == null) return;
        Reading r = new Reading();
        int energy = StationReadings.average(data.energy), oxygen = StationReadings.average(data.oxygen);
        r.row("在站船员", data.crew.size() + " 人");
        if (energy >= 0) r.row("储能", energy + "%", energy < LOW);
        if (oxygen >= 0) r.row("氧气", oxygen + "%", oxygen < LOW);
        for (int i = 0; i < 2; i++) {
            StationReadings.Bay b = i == 0 ? data.west : data.east;
            if (b.phase != StationReadings.NONE) r.row(i == 0 ? "西井" : "东井", b.phase == StationReadings.Bay.EMPTY ? "空"
                    : b.phase == StationReadings.Bay.PARKED ? StationStyle.tier(b.tier) + (b.tier > 0 ? "火箭" : "")
                    : b.phase == StationReadings.Bay.COUNTDOWN ? "倒计时 " + b.seconds : "飞行中", b.phase >= StationReadings.Bay.COUNTDOWN);
        }
        current.aboard.clear();
        current.aboard.addAll(r.rows);
        current.aboardAt = clock();
        current.markDirty();
    }

    /** Forgets units that are no longer there. Only a loaded chunk can prove that. */
    void sweep() {
        for (Unit u : all()) {
            WorldServer world = DimensionManager.getWorld(u.dimension);
            if (world == null || !world.isBlockLoaded(u.pos) || world.getTileEntity(u.pos) instanceof TileEntityTelemetry) continue;
            units.get(u.dimension).remove(u.pos);
            markDirty();
        }
    }
}
