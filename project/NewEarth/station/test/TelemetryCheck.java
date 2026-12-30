package newearth.preview;

import com.mojang.authlib.GameProfile;
import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.lang.reflect.Field;
import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import micdoodle8.mods.galacticraft.core.GCItems;
import micdoodle8.mods.galacticraft.core.entities.EntityTier1Rocket;
import micdoodle8.mods.galacticraft.core.tile.TileEntityLandingPad;
import micdoodle8.mods.galacticraft.core.tile.TileEntityTelemetry;
import net.minecraft.block.Block;
import net.minecraft.block.state.IBlockState;
import net.minecraft.entity.Entity;
import net.minecraft.entity.player.EntityPlayerMP;
import net.minecraft.init.Blocks;
import net.minecraft.init.Bootstrap;
import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.dedicated.DedicatedPlayerList;
import net.minecraft.server.dedicated.DedicatedServer;
import net.minecraft.tileentity.TileEntity;
import net.minecraft.util.FoodStats;
import net.minecraft.util.math.BlockPos;
import net.minecraft.world.World;
import net.minecraft.world.WorldProviderSurface;
import net.minecraft.world.WorldServer;
import net.minecraft.world.chunk.Chunk;
import net.minecraft.world.gen.ChunkProviderServer;
import net.minecraftforge.common.DimensionManager;
import net.minecraftforge.fml.common.FMLCommonHandler;
import net.minecraftforge.fml.common.IFMLSidedHandler;

/**
 * Bindings outlive the entity they started from: a rocket that leaves and comes back as another one, a person
 * who respawns or logs out, a link saved by an older version. Runs on GC's own unit, pad and rocket.
 */
public final class TelemetryCheck {
    private static final BlockPos UNIT = new BlockPos(5, 64, 5), PAD = new BlockPos(12, 64, 5);
    private static sun.misc.Unsafe unsafe;
    private static final Map<UUID, EntityPlayerMP> online = new HashMap<>();
    private static int checks;

    private static void check(boolean ok, String what) {
        if (!ok) throw new AssertionError(what);
        checks++;
    }

    private static <T> T make(Class<T> type) throws Exception { return type.cast(unsafe.allocateInstance(type)); }

    private static void set(Object owner, Class<?> type, Class<?> kind, String[] names, Object value) throws Exception {
        for (Field f : type.getDeclaredFields()) for (String name : names) {
            if (!f.getName().equals(name) || kind != null && !kind.isAssignableFrom(f.getType())) continue;
            if (owner == null) unsafe.putObject(unsafe.staticFieldBase(f), unsafe.staticFieldOffset(f), value);
            else unsafe.putObject(owner, unsafe.objectFieldOffset(f), value);
            return;
        }
        throw new NoSuchFieldException(type + " " + names[0]);
    }

    /** A loaded piece of world with only what a unit asks for. */
    public static final class Ground extends WorldServer {
        long time;
        boolean loaded;
        int updates, dropped;
        Map<BlockPos, TileEntity> tiles;
        Map<UUID, Entity> entities;
        ChunkProviderServer chunks;

        private Ground() { super(null, null, null, 0, null); }
        @Override public long getTotalWorldTime() { return time; }
        @Override public MinecraftServer getMinecraftServer() { return FMLCommonHandler.instance().getMinecraftServerInstance(); }
        @Override public boolean isBlockLoaded(BlockPos pos) { return loaded; }
        @Override public boolean isBlockLoaded(BlockPos pos, boolean empty) { return loaded; }
        @Override public TileEntity getTileEntity(BlockPos pos) { return tiles.get(pos); }
        @Override public IBlockState getBlockState(BlockPos pos) { return Blocks.STONE.getDefaultState(); }
        @Override public Entity getEntityFromUuid(UUID id) { return entities.get(id); }
        @Override public ChunkProviderServer getChunkProvider() { return chunks; }
        @Override public boolean spawnEntity(Entity e) {
            if (e instanceof net.minecraft.entity.item.EntityItem) dropped++;
            return true;
        }
        @Override public void markChunkDirty(BlockPos pos, TileEntity tile) { }
        @Override public void updateComparatorOutputLevel(BlockPos pos, Block block) { }
        @Override public void notifyNeighborsOfStateChange(BlockPos pos, Block block, boolean observers) { updates++; }
    }

    public static final class Person extends EntityPlayerMP {
        private Person() { super(null, null, null, null); }
        @Override public String getName() { return getGameProfile().getName(); }
        @Override public UUID getUniqueID() { return getGameProfile().getId(); }
        @Override public boolean hasCustomName() { return false; }
        @Override public boolean isEntityAlive() { return !isDead; }
        @Override public boolean isCreative() { return false; }
        @Override public boolean isSpectator() { return false; }
        @Override public FoodStats getFoodStats() { return new FoodStats(); }
    }

    private static Ground ground(int dimension) throws Exception {
        Ground w = make(Ground.class);
        w.loaded = true;
        w.time = 1000;
        w.tiles = new HashMap<>();
        w.entities = new HashMap<>();
        WorldProviderSurface provider = new WorldProviderSurface();
        provider.setDimension(dimension);
        set(w, World.class, net.minecraft.world.WorldProvider.class, new String[]{"provider", "field_73011_w"}, provider);
        set(w, World.class, java.util.Random.class, new String[]{"rand", "field_73012_v"}, new java.util.Random(1));
        w.chunks = make(ChunkProviderServer.class);
        Chunk chunk = make(Chunk.class);
        set(chunk, Chunk.class, Map.class, new String[]{"tileEntities", "field_150816_i"}, w.tiles);
        it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap<Chunk> map = new it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap<>();
        map.put(net.minecraft.util.math.ChunkPos.asLong(0, 0), chunk);
        set(w.chunks, ChunkProviderServer.class, null, new String[]{"loadedChunks", "id2ChunkMap", "field_73244_f"}, map);
        Field worlds = DimensionManager.class.getDeclaredField("worlds");
        worlds.setAccessible(true);
        @SuppressWarnings("unchecked") Map<Integer, WorldServer> all = (Map<Integer, WorldServer>)worlds.get(null);
        all.put(dimension, w);
        return w;
    }

    private static <T extends TileEntity> T put(Ground w, BlockPos pos, T tile) {
        tile.setWorld(w);
        tile.setPos(pos);
        w.tiles.put(pos, tile);
        return tile;
    }

    private static EntityTier1Rocket rocket(Ground w) {
        EntityTier1Rocket r = new EntityTier1Rocket(w);
        r.setPosition(PAD.getX() + .5, PAD.getY() + .4, PAD.getZ() + .5);
        w.entities.put(r.getUniqueID(), r);
        return r;
    }

    private static EntityPlayerMP person(Ground w, GameProfile who) throws Exception {
        Person p = make(Person.class);
        set(p, net.minecraft.entity.player.EntityPlayer.class, GameProfile.class, new String[]{"gameProfile", "field_146106_i"}, who);
        // Health is final in a living entity. Borrow a body that has some.
        Entity body = new net.minecraft.entity.passive.EntityCow(w);
        set(p, Entity.class, null, new String[]{"dataManager", "field_70180_af"}, body.getDataManager());
        set(p, net.minecraft.entity.EntityLivingBase.class, null, new String[]{"attributeMap", "field_110155_d"},
                ((net.minecraft.entity.EntityLivingBase)body).getAttributeMap());
        p.world = w;
        p.dimension = w.provider.getDimension();
        p.ticksExisted = 500;
        online.put(who.getId(), p);
        return p;
    }

    private static void server() throws Exception {
        MinecraftServer server = make(DedicatedServer.class);
        DedicatedPlayerList list = make(DedicatedPlayerList.class);
        set(list, net.minecraft.server.management.PlayerList.class, Map.class, new String[]{"uuidToPlayerMap", "field_177454_f"}, online);
        set(server, MinecraftServer.class, net.minecraft.server.management.PlayerList.class, new String[]{"playerList", "field_71318_t"}, list);
        set(server, MinecraftServer.class, null, new String[]{"profileCache", "field_152366_X"},
                new net.minecraft.server.management.PlayerProfileCache(null, new java.io.File("absent")));
        set(FMLCommonHandler.instance(), FMLCommonHandler.class, IFMLSidedHandler.class, new String[]{"sidedDelegate"},
                Proxy.newProxyInstance(TelemetryCheck.class.getClassLoader(), new Class<?>[]{IFMLSidedHandler.class},
                        (proxy, method, args) -> method.getName().equals("getServer") ? server : null));
    }

    private static Telemetry.Unit measure(TileEntityTelemetry tile) {
        Telemetry.Unit u = Telemetry.get().adopt(tile);
        Telemetry.get().measure(u);
        return u;
    }

    private static void pads(Ground w) throws Exception {
        TileEntityTelemetry tile = put(w, UNIT, new TileEntityTelemetry());
        Telemetry.Unit u = measure(tile);
        check(u.link.kind == Telemetry.NONE && !u.settled, "A unit on its own waits for a pad");
        TileEntityLandingPad pad = put(w, PAD, new TileEntityLandingPad());
        u = measure(tile);
        check(u.link.kind == Telemetry.PAD && u.link.pos.equals(PAD), "A pad beside the unit binds by itself");
        check(u.reading.present && u.reading.percent < 0 && tile.linkedEntity == null, "An empty pad reads as empty");
        check(u.mode == 0 && Telemetry.power(w, UNIT) == 0 && !Telemetry.wired(w, UNIT), "No unit starts to power anything by itself");

        Telemetry.get().cycle(u);
        check(u.mode == Telemetry.DOCKED && Telemetry.wired(w, UNIT), "First signal is a settled rocket");
        EntityTier1Rocket first = rocket(w);
        pad.dockEntity(first);
        measure(tile);
        check(tile.linkedEntity == first && u.reading.facts == Telemetry.DOCKED && u.reading.title.equals("一阶火箭"), "The docked rocket is read");
        check(Telemetry.power(w, UNIT) == 15 && w.updates > 0, "A settled rocket powers the unit");
        first.launchPhase = 2;
        pad.dockEntity(null);
        measure(tile);
        check(tile.linkedEntity == first && u.reading.facts == Telemetry.LAUNCHED && Telemetry.power(w, UNIT) == 0, "It is followed after launch");
        Telemetry.get().cycle(u);
        check(u.mode == Telemetry.LAUNCHED && Telemetry.power(w, UNIT) == 15, "Launch signal");
        w.entities.remove(first.getUniqueID());
        measure(tile);
        check(tile.linkedEntity == null && u.reading.present && u.reading.percent < 0 && Telemetry.power(w, UNIT) == 0, "Once gone the pad waits");
        EntityTier1Rocket second = rocket(w);
        pad.dockEntity(second);
        measure(tile);
        check(tile.linkedEntity == second, "The next rocket needs no new link");
        Telemetry.get().cycle(u);
        check(u.mode == 0, "Signals end at off");

        w.loaded = false;
        measure(tile);
        check(!u.reading.present && u.reading.live && u.reading.percent >= 0, "An unloaded pad keeps its last readings and says so");
        w.loaded = true;
        Telemetry.get().bind(u, new Telemetry.Link());
        measure(tile);
        check(u.link.kind == Telemetry.NONE && tile.linkedEntity == null, "Disconnecting is final");

        // The block carries its own settings through a save.
        Telemetry.get().bind(u, new Telemetry.Link(Telemetry.PAD, 0, PAD, "停机坪"));
        Telemetry.get().rename(u, " 东\u00a7发射井一二三四五六七八九十 ");
        check(u.name.equals("东发射井一二三四五六七八"), "Name " + u.name);
        NBTTagCompound saved = tile.writeToNBT(new NBTTagCompound());
        TileEntityTelemetry again = new TileEntityTelemetry();
        again.readFromNBT(saved);
        put(w, UNIT, again);
        Telemetry.Unit back = measure(again);
        check(back != u && back.link.same(u.link) && back.name.equals(u.name) && again.linkedEntity == second, "Saved with the block");
        Telemetry.get().bind(back, new Telemetry.Link());
        w.tiles.remove(PAD);
    }

    private static void people(Ground w, Ground moon) throws Exception {
        TileEntityTelemetry tile = (TileEntityTelemetry)w.tiles.get(UNIT);
        Telemetry.Unit u = Telemetry.get().adopt(tile);
        GameProfile alex = new GameProfile(new UUID(3, 4), "Alex");
        EntityPlayerMP p = person(w, alex);
        Telemetry.get().bind(u, Telemetry.identify(p));
        check(tile.linkedEntity == p && u.reading.present && u.reading.title.equals("Alex"), "A person is read");
        p.isDead = true;
        EntityPlayerMP next = person(moon, alex);
        measure(tile);
        check(tile.linkedEntity == next, "Respawning or changing planet keeps the link");
        online.clear();
        measure(tile);
        check(tile.linkedEntity == null && !u.reading.present && u.link.kind == Telemetry.PLAYER && u.reading.title.equals("Alex"), "Logged out");
        EntityPlayerMP back = person(w, alex);
        measure(tile);
        check(tile.linkedEntity == back, "Back without a new link");

        // GC's older way: someone puts on a module that points at this unit.
        EntityPlayerMP worn = person(w, new GameProfile(new UUID(5, 6), "Steve"));
        worn.ticksExisted = 20;
        tile.addTrackedEntity(worn);
        measure(tile);
        check(tile.linkedEntity == back, "Logging in with a module on takes nothing over");
        worn.ticksExisted = 500;
        tile.addTrackedEntity(worn);
        measure(tile);
        check(tile.linkedEntity == worn && u.link.kind == Telemetry.NONE && u.settled, "Putting one on does");
        tile.removeTrackedEntity();
        measure(tile);
        check(tile.linkedEntity == null && u.link.kind == Telemetry.NONE, "And taking it off lets go");

        put(w, PAD, new TileEntityLandingPad());
        tile = put(w, UNIT, new TileEntityTelemetry());
        u = measure(tile);
        check(u.link.kind == Telemetry.PAD, "Bound to the pad meanwhile");
        worn.ticksExisted = 20;
        tile.addTrackedEntity(worn);
        measure(tile);
        check(tile.linkedEntity == worn && u.link.kind == Telemetry.NONE, "A pad found automatically gives way to a returning module");
    }

    private static void inheritance(Ground w) throws Exception {
        TileEntityLandingPad pad = put(w, PAD, new TileEntityLandingPad());
        EntityTier1Rocket r = rocket(w);
        r.launchPhase = 2;
        NBTTagCompound old = put(w, UNIT, new TileEntityTelemetry()).writeToNBT(new NBTTagCompound());
        old.setLong("entityUUIDMost", r.getUniqueID().getMostSignificantBits());
        old.setLong("entityUUIDLeast", r.getUniqueID().getLeastSignificantBits());
        TileEntityTelemetry tile = new TileEntityTelemetry();
        tile.readFromNBT(old);
        put(w, UNIT, tile);
        Telemetry.Unit u = measure(tile);
        check(u.link.kind == Telemetry.ENTITY && tile.linkedEntity == r, "A link saved before this version still holds");
        r.launchPhase = 0;
        pad.dockEntity(r);
        measure(tile);
        check(u.link.kind == Telemetry.PAD && tile.linkedEntity == r, "And moves to the pad once the rocket stands on one");

        old.setLong("entityUUIDMost", 3);
        old.setLong("entityUUIDLeast", 4);
        TileEntityTelemetry worn = new TileEntityTelemetry();
        worn.readFromNBT(old);
        put(w, UNIT, worn);
        u = measure(worn);
        check(u.link.kind == Telemetry.NONE && u.settled, "A worn module leaves its link to GC, pad or no pad");
    }

    private static void relays(Ground w, Ground moon) throws Exception {
        TileEntityTelemetry tile = (TileEntityTelemetry)w.tiles.get(UNIT), far = put(moon, UNIT, new TileEntityTelemetry());
        TileEntityLandingPad pad = put(moon, PAD, new TileEntityLandingPad());
        EntityTier1Rocket r = rocket(moon);
        pad.dockEntity(r);
        Telemetry.Unit source = measure(far), u = Telemetry.get().adopt(tile);
        Telemetry.get().rename(source, "月球发射井");
        Telemetry.Link link = new Telemetry.Link(Telemetry.RELAY, moon.provider.getDimension(), UNIT, source.name);
        Telemetry.get().bind(u, link);
        check(!u.reading.present, "No relay without a station");
        StationProject project = make(StationProject.class);
        Field installed = StationProject.class.getDeclaredField("installed");
        installed.setAccessible(true);
        installed.setBoolean(project, true);
        set(null, StationProject.class, null, new String[]{"current"}, project);
        measure(tile);
        check(u.reading.present && u.reading.title.equals("月球发射井") && u.reading.facts == Telemetry.DOCKED && tile.linkedEntity == null, "Relayed");
        w.time += 20 * 60 * 7;
        measure(tile);
        check(!u.reading.present && u.reading.facts == 0 && u.age.equals("7 分钟前") && u.reading.percent >= 0, "A silent unit shows how old its readings are, " + u.age);

        NBTTagCompound saved = Telemetry.get().writeToNBT(new NBTTagCompound());
        Telemetry copy = new Telemetry("copy");
        copy.readFromNBT(saved);
        check(copy.all().size() == 1 && copy.at(moon.provider.getDimension(), UNIT).name.equals("月球发射井")
                && copy.at(moon.provider.getDimension(), UNIT).reading.percent == source.reading.percent, "Named units survive a restart");
        moon.tiles.remove(UNIT);
        Telemetry.get().sweep();
        measure(tile);
        check(!u.reading.present && u.reading.status.equals("已经拆除"), "A removed unit is reported as such");
        set(null, StationProject.class, null, new String[]{"current"}, null);
    }

    private static void module(Ground w) throws Exception {
        GCItems.basicItem = Item.getItemFromBlock(Blocks.WOOL);
        ItemStack stack = new ItemStack(GCItems.basicItem, 1, 19);
        check(TelemetryLink.module(stack) && TelemetryLink.remembered(stack) == null, "A new module is empty");
        TileEntityLandingPad pad = (TileEntityLandingPad)w.tiles.get(PAD);
        EntityTier1Rocket r = rocket(w);
        r.launchPhase = 0;
        pad.dockEntity(r);
        TelemetryLink.remember(stack, r);
        check(TelemetryLink.remembered(stack).kind == Telemetry.PAD, "A manned rocket stands for its pad");
        check(stack.getTagCompound().hasKey("linkedUUIDMost") && stack.getTagCompound().hasKey("linkedUUIDLeast"), "GC's own fields are kept");
        stack.getTagCompound().removeTag("NewEarthTarget");
        check(TelemetryLink.remembered(stack).kind == Telemetry.PAD, "A module from an older version still counts");
        TelemetryLink.remember(stack, null);
        check(!stack.hasTagCompound(), "Cleared, it stacks and wears like a new one");

        // A module left in a unit serves whoever is near, and is saved with the block.
        TelemetryLink.remember(stack, r);
        Telemetry.Unit u = Telemetry.get().adopt((TileEntityTelemetry)w.tiles.get(UNIT));
        check(Telemetry.get().shared(w, 0, 64, 0) == null, "No module here yet");
        Telemetry.get().keep(u, stack);
        check(Telemetry.get().shared(w, 0, 64, 0) == u && Telemetry.get().shared(w, 200, 64, 0) == null, "Shared within reach");
        TelemetryLink.remember(stack, null);
        Telemetry.get().changed(stack);
        NBTTagCompound config = w.tiles.get(UNIT).getTileData().getCompoundTag("NewEarthLink");
        check(config.hasKey("Module", 10) && !config.getCompoundTag("Module").hasKey("tag"), "What it remembers is saved with it");
        w.dropped = 0;
        Telemetry.removed(w, UNIT);
        Telemetry.removed(w, UNIT);
        check(w.dropped == 1 && u.module.isEmpty(), "Breaking the unit drops exactly one module, not " + w.dropped);
        String[] sides = {"东", "南", "西", "北"};
        for (int i = 0; i < 4; i++) check(TelemetryLink.bearing(BlockPos.ORIGIN, .5 + (i == 0 ? 9 : i == 2 ? -9 : 0), 0,
                .5 + (i == 1 ? 9 : i == 3 ? -9 : 0)).equals(sides[i] + "侧  9 格"), sides[i]);
    }

    private static void hooks() throws Exception {
        String[] names = {"core.tile.TileEntityTelemetry", "core.blocks.BlockTelemetry", "core.client.screen.GameScreenText"};
        int[] calls = {2, 5, 1};
        for (int i = 0; i < names.length; i++) {
            String name = "micdoodle8.mods.galacticraft." + names[i];
            ByteArrayOutputStream bytes = new ByteArrayOutputStream();
            try (InputStream in = TelemetryCheck.class.getResourceAsStream("/" + name.replace('.', '/') + ".class")) {
                for (int b; (b = in.read()) >= 0; ) bytes.write(b);
            }
            org.objectweb.asm.tree.ClassNode node = new org.objectweb.asm.tree.ClassNode();
            new org.objectweb.asm.ClassReader(new StationLampPlugin().transform(name, name, bytes.toByteArray())).accept(node, 0);
            int found = 0;
            for (org.objectweb.asm.tree.MethodNode m : node.methods) {
                new org.objectweb.asm.tree.analysis.Analyzer<>(new org.objectweb.asm.tree.analysis.BasicVerifier()).analyze(node.name, m);
                for (org.objectweb.asm.tree.AbstractInsnNode n : m.instructions.toArray())
                    if (n instanceof org.objectweb.asm.tree.MethodInsnNode
                            && ((org.objectweb.asm.tree.MethodInsnNode)n).owner.startsWith("newearth/")) found++;
            }
            check(found == calls[i], names[i] + " has " + found + " hooks");
        }
    }

    public static void main(String[] args) throws Exception {
        Field field = sun.misc.Unsafe.class.getDeclaredField("theUnsafe");
        field.setAccessible(true);
        unsafe = (sun.misc.Unsafe)field.get(null);
        Bootstrap.register();
        net.minecraftforge.fml.common.registry.GameRegistry.registerTileEntity(TileEntityTelemetry.class,
                new net.minecraft.util.ResourceLocation("galacticraftcore", "gc_telemetry_unit"));
        server();
        Ground earth = ground(0), moon = ground(-28);
        set(null, Telemetry.class, null, new String[]{"current"}, new Telemetry("check"));
        pads(earth);
        people(earth, moon);
        inheritance(earth);
        relays(earth, moon);
        module(earth);
        hooks();
        System.out.println("Telemetry bindings: " + checks + " checks passed");
    }
}
