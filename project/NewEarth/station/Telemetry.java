package newearth.preview;

import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import micdoodle8.mods.galacticraft.api.entity.IDockable;
import micdoodle8.mods.galacticraft.api.entity.ITelemetry;
import micdoodle8.mods.galacticraft.api.prefab.entity.EntityAutoRocket;
import micdoodle8.mods.galacticraft.api.prefab.entity.EntitySpaceshipBase;
import micdoodle8.mods.galacticraft.api.prefab.entity.EntityTieredRocket;
import micdoodle8.mods.galacticraft.api.tile.IFuelDock;
import micdoodle8.mods.galacticraft.api.world.IGalacticraftWorldProvider;
import micdoodle8.mods.galacticraft.core.entities.IControllableEntity;
import micdoodle8.mods.galacticraft.core.entities.player.GCPlayerStats;
import micdoodle8.mods.galacticraft.core.tile.TileEntityBuggyFueler;
import micdoodle8.mods.galacticraft.core.tile.TileEntityTelemetry;
import micdoodle8.mods.galacticraft.core.util.OxygenUtil;
import micdoodle8.mods.galacticraft.planets.asteroids.entities.EntityAstroMiner;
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
import net.minecraft.world.World;
import net.minecraft.world.WorldServer;
import net.minecraft.world.chunk.Chunk;
import net.minecraft.world.storage.WorldSavedData;
import net.minecraftforge.common.DimensionManager;
import net.minecraftforge.fml.common.FMLCommonHandler;
import net.minecraftforge.fml.relauncher.ReflectionHelper;
import newearth.scout.Rover;

/**
 * What frequency modules and GC's telemetry units watch. A module names something that lasts: a landing pad,
 * a person, a vehicle, a mining machine. A unit shows the target of the module in it. Whatever entity that
 * currently means is handed to GC, whose own packets and display page keep working. Distance and planet do
 * not matter, but nothing here loads a chunk or a world: out of reach, the last readings stay.
 */
public final class Telemetry extends WorldSavedData {
    static final byte NONE = 0, PAD = 1, PLAYER = 2, VEHICLE = 3, ENTITY = 4;
    static final int NEAR = 16, PACE = 10, LOW = 20;
    /** Last readings are kept for this many targets, the least recently asked for going first. */
    private static final int KEPT = 256;
    private static final String KEY = "newearth_telemetry", TAG = "NewEarthLink";
    private static Telemetry current;

    private final Map<Integer, Map<BlockPos, Unit>> units = new HashMap<>();
    private final Map<String, Track> tracks = new HashMap<>();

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

        Link(int dimension, BlockPos pad) {
            kind = PAD;
            this.dimension = dimension;
            pos = pad.toImmutable();
            World world = DimensionManager.getWorld(dimension);
            boolean silo = world != null && StationAir.station(world) && Math.abs(Math.abs(pos.getX()) - 38) <= 8
                    && Math.abs(pos.getZ() - 319) <= 8;
            title = !silo ? "停机坪" : pos.getX() < 0 ? "西发射井" : "东发射井";
        }

        String key() { return kind + "/" + (kind == PAD ? dimension + "/" + pos.toLong() : String.valueOf(id)); }

        boolean same(Link o) { return key().equals(o.key()); }

        NBTTagCompound save() {
            NBTTagCompound n = new NBTTagCompound();
            n.setByte("Kind", kind);
            if (id != null) n.setUniqueId("Id", id);
            n.setLong("Pos", pos.toLong());
            n.setInteger("Dim", dimension);
            n.setString("Title", title);
            return n;
        }

        /** Links to the station or to another unit, which 4.1 could make, come back as no link. */
        static Link load(NBTTagCompound n) {
            Link l = new Link(n.getByte("Kind"), n.hasUniqueId("Id") ? n.getUniqueId("Id") : null, n.getString("Title"));
            l.dimension = n.getInteger("Dim");
            l.pos = BlockPos.fromLong(n.getLong("Pos"));
            return l.kind <= NONE || l.kind > ENTITY || l.kind != PAD && l.id == null ? new Link() : l;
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
        String title = "", status = "", place = "", gauge = "", amount = "";
        int percent = -1;
        /** Present is false while the target cannot be read. Live marks something in progress or in need of attention. */
        boolean present, live;
        final List<Row> rows = new ArrayList<>();

        void row(String name, String value) { row(name, value, false); }
        void row(String name, String value, boolean live) { rows.add(new Row(name, value, live)); }

        void gauge(String name, int percent) {
            gauge = name;
            this.percent = Math.max(0, Math.min(100, percent));
            amount = this.percent + "%";
        }

        NBTTagCompound save() {
            NBTTagCompound n = new NBTTagCompound();
            n.setByteArray("Marks", new byte[]{(byte)percent, (byte)(present ? 1 : 0), (byte)(live ? 1 : 0)});
            n.setString("Title", title);
            n.setString("Status", status);
            n.setString("Place", place);
            n.setString("Gauge", gauge);
            n.setString("Amount", amount);
            NBTTagList list = new NBTTagList();
            for (Row r : rows) {
                NBTTagCompound one = new NBTTagCompound();
                one.setString("K", r.name);
                one.setString("V", r.value);
                one.setBoolean("L", r.live);
                list.appendTag(one);
            }
            n.setTag("Rows", list);
            return n;
        }

        static Reading load(NBTTagCompound n) {
            Reading r = new Reading();
            byte[] m = n.getByteArray("Marks");
            if (m.length == 3) {
                r.percent = m[0];
                r.present = m[1] != 0;
                r.live = m[2] != 0;
            }
            r.title = n.getString("Title");
            r.status = n.getString("Status");
            r.place = n.getString("Place");
            r.gauge = n.getString("Gauge");
            r.amount = n.getString("Amount");
            NBTTagList list = n.getTagList("Rows", 10);
            for (int i = 0; i < list.tagCount(); i++) {
                NBTTagCompound one = list.getCompoundTagAt(i);
                r.row(one.getString("K"), one.getString("V"), one.getBoolean("L"));
            }
            return r;
        }
    }

    /** One target and what was last read from it, shared by every module and unit that names it. */
    static final class Track {
        final Link link;
        Reading reading = new Reading();
        /** The overworld time of the last successful reading, and of the last time anyone wanted one. */
        long at, asked;
        String age = "";
        /** The entity the target is right now, if it is loaded anywhere. */
        Entity body;
        /** The rocket that left the watched pad. */
        private UUID followed;
        private long measured = -1;

        Track(Link link) { this.link = link; }

        NBTTagCompound save() {
            NBTTagCompound n = new NBTTagCompound();
            n.setTag("Link", link.save());
            n.setTag("Reading", reading.save());
            n.setString("Age", age);
            return n;
        }

        static Track load(NBTTagCompound n) {
            Track t = new Track(Link.load(n.getCompoundTag("Link")));
            t.reading = Reading.load(n.getCompoundTag("Reading"));
            t.age = n.getString("Age");
            return t;
        }
    }

    /** One loaded telemetry block. The block itself saves everything in here. */
    static final class Unit {
        final int dimension;
        final BlockPos pos;
        final TileEntityTelemetry tile;
        ItemStack module = ItemStack.EMPTY;
        /** A target from before units held modules. It lasts until a module takes over. */
        Link kept = new Link();
        /** Someone wearing a module that GC tied to this unit. */
        UUID wearer;
        /** The pad beside an otherwise idle unit. Looked up, never saved. */
        private Link beside = new Link();
        private long searched = -1;
        /** What the unit shows. */
        Link link = new Link();
        private Entity fed;

        Unit(TileEntityTelemetry tile) {
            this.tile = tile;
            dimension = tile.getWorld().provider.getDimension();
            pos = tile.getPos().toImmutable();
        }

        /** Nobody asked for this target. It is just the pad next door. */
        boolean auto() { return link == beside && link.kind != NONE; }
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
        List<Track> all = new ArrayList<>(tracks.values());
        all.sort(java.util.Comparator.comparingLong(t -> -t.asked));
        NBTTagList list = new NBTTagList();
        for (Track t : all.subList(0, Math.min(KEPT, all.size()))) if (t.at > 0) {
            NBTTagCompound n = t.save();
            n.setLong("At", t.at);
            n.setLong("Asked", t.asked);
            list.appendTag(n);
        }
        tag.setTag("Tracks", list);
        return tag;
    }

    @Override public void readFromNBT(NBTTagCompound tag) {
        tracks.clear();
        NBTTagList list = tag.getTagList("Tracks", 10);
        for (int i = 0; i < list.tagCount(); i++) {
            Track t = Track.load(list.getCompoundTagAt(i));
            t.at = list.getCompoundTagAt(i).getLong("At");
            t.asked = list.getCompoundTagAt(i).getLong("Asked");
            if (t.link.kind != NONE) tracks.put(t.link.key(), t);
        }
    }

    Collection<Unit> units(int dimension) {
        Map<BlockPos, Unit> world = units.get(dimension);
        return world == null ? java.util.Collections.emptyList() : world.values();
    }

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
        Map<BlockPos, Unit> here = current.units.get(world.provider.getDimension());
        Unit u = here == null ? null : here.get(tile.getPos());
        // GC drops an unresolved link on its second tick. Read it before that.
        if (u == null || u.tile != tile) u = current.adopt(tile);
        else if ((world.getTotalWorldTime() + (tile.getPos().hashCode() & 7)) % PACE != 0) return;
        current.measure(u);
    }

    Unit adopt(TileEntityTelemetry tile) {
        Map<BlockPos, Unit> here = units.computeIfAbsent(tile.getWorld().provider.getDimension(), k -> new HashMap<>());
        Unit u = here.get(tile.getPos());
        if (u != null && u.tile == tile) return u;
        u = new Unit(tile);
        here.put(u.pos, u);
        NBTTagCompound n = tile.getTileData().getCompoundTag(TAG);
        if (!n.isEmpty()) {
            if (n.hasKey("Module", 10)) u.module = new ItemStack(n.getCompoundTag("Module"));
            if (!n.getBoolean("Auto")) u.kept = Link.load(n.getCompoundTag("Link"));
            if (n.hasUniqueId("Wearer")) u.wearer = n.getUniqueId("Wearer");
            if (n.hasKey("Settled")) {
                // 4.1 kept its target apart from the module left in the unit. What was on show stays on show.
                if (!u.module.isEmpty() && u.kept.kind != NONE) {
                    TelemetryLink.remember(u.module, u.kept);
                    u.kept = new Link();
                }
                store(u);
                // It could also power the blocks around it.
                if (n.getBoolean("On")) tile.getWorld().notifyNeighborsOfStateChange(u.pos, tile.getBlockType(), false);
            }
            return u;
        }
        UUID old = inherited(tile);
        if (old == null) return u;
        if (person(tile.getWorld().getMinecraftServer(), old)) u.wearer = old;
        else u.kept = new Link(ENTITY, old, "");
        store(u);
        return u;
    }

    /** A link made before 4.1, by GC or by the launch control add-on. */
    private static UUID inherited(TileEntityTelemetry tile) {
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

    private static void store(Unit u) {
        NBTTagCompound n = new NBTTagCompound();
        n.setTag("Link", u.kept.save());
        if (u.wearer != null) n.setUniqueId("Wearer", u.wearer);
        if (!u.module.isEmpty()) n.setTag("Module", u.module.writeToNBT(new NBTTagCompound()));
        u.tile.getTileData().setTag(TAG, n);
        u.tile.markDirty();
    }

    /** The module goes the way the contents of any broken block go. */
    public static void removed(World world, BlockPos pos) {
        TileEntity tile = world.getTileEntity(pos);
        if (world.isRemote || !(tile instanceof TileEntityTelemetry)) return;
        NBTTagCompound config = tile.getTileData().getCompoundTag(TAG);
        if (!config.hasKey("Module", 10)) return;
        ItemStack module = new ItemStack(config.getCompoundTag("Module"));
        config.removeTag("Module");
        if (current != null) current.adopt((TileEntityTelemetry)tile).module = ItemStack.EMPTY;
        net.minecraft.inventory.InventoryHelper.spawnItemStack(world, pos.getX(), pos.getY(), pos.getZ(), module);
    }

    /** Puts a module in, takes it out, or saves a change to the one inside. */
    void keep(Unit u, ItemStack module) {
        u.module = module.isEmpty() ? ItemStack.EMPTY : module;
        if (TelemetryLink.remembered(u.module) != null) u.kept = new Link();
        store(u);
        measure(u);
    }

    void measure(Unit u) {
        Entity linked = u.tile.linkedEntity;
        // Someone has just put on a module that GC tied to this unit.
        if (linked instanceof EntityPlayerMP && linked != u.fed && !linked.getUniqueID().equals(u.wearer)) {
            u.wearer = linked.getUniqueID();
            store(u);
        }
        MinecraftServer server = FMLCommonHandler.instance().getMinecraftServerInstance();
        EntityPlayerMP wearer = u.wearer == null || server == null ? null : server.getPlayerList().getPlayerByUUID(u.wearer);
        if (wearer != null && wearer.isEntityAlive() && !TelemetryLink.tied(wearer, u)) {
            u.wearer = null;
            store(u);
        }
        if (TelemetryLink.refresh(u.module)) store(u);
        Link kept = lasting(u.kept);
        if (kept != u.kept) {
            u.kept = kept;
            store(u);
        }
        Link link = TelemetryLink.remembered(u.module);
        if (link == null && u.kept.kind != NONE) link = u.kept;
        if (link == null && u.wearer != null) link = new Link(PLAYER, u.wearer, wearer == null ? "" : wearer.getName());
        if (link == null) link = beside(u);
        u.link = link;
        Entity body = link.kind == NONE ? null : look(link).body;
        if (u.tile.linkedEntity != body || u.fed != body) {
            if (body == null) u.tile.removeTrackedEntity();
            else if (u.tile.linkedEntity != body) u.tile.addTrackedEntity(body);
            u.fed = body;
        }
    }

    /** With no module in it a unit watches the pad it stands next to. The station's two port units face their silos. */
    private static Link beside(Unit u) {
        WorldServer world = (WorldServer)u.tile.getWorld();
        if (u.beside.kind != NONE && (!world.isBlockLoaded(u.beside.pos) || dock(world.getTileEntity(u.beside.pos)))) return u.beside;
        long now = world.getTotalWorldTime();
        if (u.searched >= 0 && now - u.searched < 40 && now >= u.searched) return u.beside = new Link();
        u.searched = now;
        BlockPos p = u.pos;
        boolean silo = StationAir.station(world) && p.getY() == 168 && p.getZ() == 311 && Math.abs(p.getX()) == 6;
        List<TileEntity> found = silo ? pads(world, new BlockPos(p.getX() < 0 ? -38 : 38, 145, 319), 8) : pads(world, p, NEAR);
        return u.beside = found.isEmpty() ? new Link() : new Link(u.dimension, found.get(0).getPos());
    }

    /** Forgets units that are gone or asleep. A block brings its settings back with it. */
    void sweep() {
        for (Map.Entry<Integer, Map<BlockPos, Unit>> e : units.entrySet()) {
            WorldServer world = DimensionManager.getWorld(e.getKey());
            e.getValue().values().removeIf(u -> world == null || !world.isBlockLoaded(u.pos) || world.getTileEntity(u.pos) != u.tile);
        }
        if (tracks.size() > 2 * KEPT) tracks.values().removeIf(t -> clock() - t.asked > 24000);
    }

    // ------------------------------------------------------------------ targets

    private static boolean dock(TileEntity te) {
        return te instanceof IFuelDock && !(te instanceof TileEntityBuggyFueler) && !te.isInvalid();
    }

    private static List<TileEntity> pads(World world, BlockPos centre, int radius) {
        List<TileEntity> found = new ArrayList<>();
        for (int x = centre.getX() - radius >> 4; x <= centre.getX() + radius >> 4; x++)
            for (int z = centre.getZ() - radius >> 4; z <= centre.getZ() + radius >> 4; z++) {
                Chunk chunk = world.getChunkProvider().getLoadedChunk(x, z);
                if (chunk == null) continue;
                for (TileEntity te : chunk.getTileEntityMap().values())
                    if (dock(te) && te.getPos().distanceSq(centre) <= radius * radius) found.add(te);
            }
        found.sort(java.util.Comparator.comparingDouble(te -> te.getPos().distanceSq(centre)));
        return found;
    }

    /** Cargo rockets come and go as the same entity. A manned one is an item by the time it lands. */
    private static boolean shuttles(Entity e) { return e instanceof EntityAutoRocket && !(e instanceof EntityTieredRocket); }

    private static Link berth(Entity rocket) {
        if (!(rocket instanceof EntitySpaceshipBase || rocket instanceof ITelemetry) || shuttles(rocket)
                || rocket instanceof EntityAstroMiner) return null;
        for (TileEntity te : pads(rocket.world, new BlockPos(rocket), 6))
            if (((IFuelDock)te).getDockedEntity() == rocket) return new Link(rocket.world.provider.getDimension(), te.getPos());
        return null;
    }

    /** Any distance, any planet, as long as something keeps its chunk loaded. */
    static Entity find(UUID id) {
        if (id == null) return null;
        for (WorldServer world : DimensionManager.getWorlds()) {
            Entity e = world.getEntityFromUuid(id);
            if (e != null && !e.isDead) return e;
        }
        return null;
    }

    /** Rockets, vehicles, mining machines and people. Animals and monsters are not worth a module. */
    static boolean watchable(Entity e) {
        return e instanceof EntityPlayer || !(e instanceof EntityLivingBase) && (e instanceof Rover
                || e instanceof ITelemetry || e instanceof IDockable || e instanceof IControllableEntity);
    }

    /** The lasting identity of something a player points a module at, or null for anything not worth watching. */
    static Link identify(Entity e) {
        if (e == null || e.isDead || !watchable(e)) return null;
        if (e instanceof EntityPlayer) return new Link(PLAYER, e.getUniqueID(), e.getName());
        if (e instanceof Rover) return new Link(VEHICLE, e.getUniqueID(), "探索车");
        Link pad = berth(e);
        return pad != null ? pad : new Link(ENTITY, e.getUniqueID(), title(e));
    }

    /** Older links could name one manned rocket, which is better known by its pad, or an animal. */
    static Link lasting(Link link) {
        if (link.kind != ENTITY) return link;
        Entity e = find(link.id);
        if (e == null) return link;
        if (!watchable(e)) return new Link();
        Link better = identify(e);
        return better.same(link) && !link.title.isEmpty() ? link : better;
    }

    static String title(Entity e) {
        if (e.hasCustomName() && !(e instanceof net.minecraft.inventory.IInventory) || e instanceof EntityPlayer) return e.getName();
        if (e instanceof Rover) return ((Rover)e).aircraft() ? "飞行器" : "探索车";
        if (e instanceof EntityAstroMiner) return "太空采矿机";
        if (e instanceof EntityTieredRocket) {
            int tier = ((EntityTieredRocket)e).getRocketTier();
            return StationStyle.tier(tier) + (tier > 0 && tier <= 10 ? "火箭" : "");
        }
        if (e instanceof EntityAutoRocket) return "货运火箭";
        String key = EntityList.getEntityString(e);
        return key == null ? "目标" : "#entity." + key + ".name";
    }

    // ------------------------------------------------------------------ measuring

    /** The current readings of a target, taken at most once for everyone who asks in the same half second. */
    Track look(Link link) {
        Track t = tracks.computeIfAbsent(link.key(), k -> new Track(link));
        long now = clock();
        t.asked = now;
        if (t.measured < 0 || now < t.measured || now - t.measured >= PACE || t.body != null && t.body.isDead) {
            t.measured = now;
            t.body = null;
            t.reading = read(t);
            if (t.reading.present) t.at = now;
            t.age = t.reading.present ? "" : age(t.at);
            markDirty();
        }
        return t;
    }

    private static Reading read(Track t) {
        Link link = t.link;
        if (link.kind == PAD) return pad(t);
        if (link.kind == PLAYER) {
            MinecraftServer server = FMLCommonHandler.instance().getMinecraftServerInstance();
            EntityPlayerMP p = server == null ? null : server.getPlayerList().getPlayerByUUID(link.id);
            if (p == null) return lost(t, "不在线");
            t.body = p;
            return player(p);
        }
        Entity e = find(link.id);
        if (e == null) return lost(t, "信号中断");
        t.body = e;
        return entity(e);
    }

    /** The target cannot be read. Its last readings stay, marked as such. */
    private static Reading lost(Track t, String status) {
        Reading old = t.reading, r = new Reading();
        r.title = old.title.isEmpty() ? t.link.title : old.title;
        r.place = old.place;
        r.status = status;
        r.live = true;
        r.gauge = old.gauge;
        r.percent = old.percent;
        r.amount = old.amount;
        for (Row row : old.rows) r.row(row.name, row.value);
        return r;
    }

    private static Reading pad(Track t) {
        WorldServer world = DimensionManager.getWorld(t.link.dimension);
        if (world == null || !world.isBlockLoaded(t.link.pos)) return lost(t, "信号中断");
        TileEntity te = world.getTileEntity(t.link.pos);
        Reading r = new Reading();
        r.title = t.link.title;
        r.place = planet(t.link.dimension);
        if (!dock(te)) {
            r.status = "已拆除";
            r.live = true;
            return r;
        }
        Object docked = ((IFuelDock)te).getDockedEntity();
        Entity rocket = docked instanceof Entity && !((Entity)docked).isDead ? (Entity)docked : null;
        if (rocket != null) t.followed = rocket.getUniqueID();
        else {
            // Followed until it is gone or has come to rest somewhere else.
            rocket = find(t.followed);
            if (rocket instanceof EntitySpaceshipBase && ((EntitySpaceshipBase)rocket).launchPhase
                    == EntitySpaceshipBase.EnumLaunchPhase.UNIGNITED.ordinal()) rocket = null;
            if (rocket == null) t.followed = null;
        }
        if (rocket == null) {
            r.present = true;
            r.status = "空着";
            return r;
        }
        t.body = rocket;
        return entity(rocket);
    }

    private static Reading entity(Entity e) {
        if (e instanceof EntityPlayerMP) return player((EntityPlayerMP)e);
        Reading r = new Reading();
        r.present = true;
        r.title = title(e);
        r.place = planet(e.dimension);
        if (e instanceof EntitySpaceshipBase) rocket((EntitySpaceshipBase)e, r);
        else if (e instanceof Rover) rover((Rover)e, r);
        else if (e instanceof EntityAstroMiner) miner((EntityAstroMiner)e, r);
        else {
            boolean moving = speed(e) > .5;
            r.status = moving ? "行驶中" : e.isBeingRidden() ? "有人驾乘" : "停着";
            int fuel = fuel(e);
            if (fuel >= 0) r.gauge("燃料", fuel);
        }
        if (!(e instanceof EntitySpaceshipBase))
            r.row("位置", (int)Math.floor(e.posX) + " / " + (int)Math.floor(e.posY) + " / " + (int)Math.floor(e.posZ));
        return r;
    }

    private static double speed(Entity e) {
        return Math.sqrt(e.motionX * e.motionX + e.motionY * e.motionY + e.motionZ * e.motionZ) * 20;
    }

    /** GC's buggy and the rovers of its add-ons share this method but no type. */
    private static int fuel(Entity e) {
        try {
            return (Integer)e.getClass().getMethod("getScaledFuelLevel", int.class).invoke(e, 100);
        } catch (ReflectiveOperationException | ClassCastException none) {
            return -1;
        }
    }

    private static void rocket(EntitySpaceshipBase e, Reading r) {
        EntitySpaceshipBase.EnumLaunchPhase phase = EntitySpaceshipBase.EnumLaunchPhase.values()[Math.max(0, Math.min(3, e.launchPhase))];
        int capacity = e.fuelTank.getCapacity(), fuel = capacity <= 0 ? 0 : (int)(100L * e.fuelTank.getFluidAmount() / capacity);
        r.live = phase != EntitySpaceshipBase.EnumLaunchPhase.UNIGNITED;
        r.status = phase == EntitySpaceshipBase.EnumLaunchPhase.IGNITED ? "倒计时 " + (e.timeUntilLaunch + 19) / 20
                : phase == EntitySpaceshipBase.EnumLaunchPhase.LAUNCHED ? "飞行中"
                : phase == EntitySpaceshipBase.EnumLaunchPhase.LANDING ? "降落中" : "已停稳";
        r.gauge("燃料", fuel);
        r.row("高度", "Y " + StationStyle.number((int)e.posY), r.live);
        r.row("速度", r.live ? String.format(java.util.Locale.ROOT, "%.1f m/s", speed(e)) : "0 m/s", r.live);
    }

    private static void rover(Rover car, Reading r) {
        StringBuilder crew = new StringBuilder();
        for (int i = 0; i < 4; i++) {
            Entity e = car.occupant(i);
            if (e != null) crew.append(crew.length() == 0 ? "" : "、").append(e instanceof EntityPlayer ? e.getName() : "乘客");
        }
        r.status = car.airborne() ? "飞行中" : car.percent() < 10 ? "电量不足" : crew.length() > 0 ? "有人驾乘" : "停着";
        r.live = car.airborne() || car.percent() < 10;
        r.gauge("电量", car.percent());
        r.row("乘员", crew.length() == 0 ? "空车" : crew.toString());
    }

    private static void miner(EntityAstroMiner e, Reading r) {
        String[] states = {"离线", "停机", "在基站", "前往矿区", "采矿中", "返航中", "正在停靠"};
        int state = e.AIstate + 1;
        r.status = state < 0 || state >= states.length ? "有信号" : state == 1 && e.energyLevel <= 0 ? "没电了" : states[state];
        r.live = state == 1;
        // The scale GC's own page uses.
        r.gauge("电量", e.energyLevel / 120);
    }

    private static Reading player(EntityPlayerMP p) {
        Reading r = new Reading();
        r.present = true;
        r.title = p.getName();
        r.place = planet(p.dimension);
        int air = air(p), health = (int)Math.ceil(100 * p.getHealth() / Math.max(1, p.getMaxHealth()));
        boolean hostile = !p.isCreative() && !p.isSpectator() && p.world.provider instanceof IGalacticraftWorldProvider
                && !((IGalacticraftWorldProvider)p.world.provider).hasBreathableAtmosphere()
                && !OxygenUtil.isAABBInBreathableAirBlock(p);
        boolean gasping = hostile && air < LOW;
        r.status = !p.isEntityAlive() ? "已倒下" : gasping ? air <= 0 ? "没有氧气" : "氧气不足" : "在线";
        r.live = !p.isEntityAlive() || gasping;
        if (air >= 0 || hostile) {
            r.gauge("氧气", Math.max(0, air));
            r.row("生命", health + "%", health < 30);
        } else r.gauge("生命", health);
        r.row("饱食", p.getFoodStats().getFoodLevel() * 5 + "%", p.getFoodStats().getFoodLevel() < 5);
        Entity craft = p.getRidingEntity();
        if (craft instanceof Rover || craft instanceof EntitySpaceshipBase) r.row("乘坐", title(craft));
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
}
