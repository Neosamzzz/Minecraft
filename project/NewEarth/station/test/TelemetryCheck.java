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
import micdoodle8.mods.galacticraft.planets.asteroids.entities.EntityAstroMiner;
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
        // Readings are shared for half a second.
        for (World w : DimensionManager.getWorlds()) ((Ground)w).time += 40;
        Telemetry.Unit u = Telemetry.get().adopt(tile);
        Telemetry.get().measure(u);
        return u;
    }

    private static ItemStack card(Entity target) {
        ItemStack stack = new ItemStack(GCItems.basicItem, 1, 19);
        TelemetryLink.remember(stack, Telemetry.identify(target));
        return stack;
    }

    private static TileEntityTelemetry reload(Ground w, TileEntityTelemetry tile) {
        TileEntityTelemetry again = new TileEntityTelemetry();
        again.readFromNBT(tile.writeToNBT(new NBTTagCompound()));
        return put(w, UNIT, again);
    }

    private static void pads(Ground w) throws Exception {
        TileEntityTelemetry tile = put(w, UNIT, new TileEntityTelemetry());
        Telemetry.Unit u = measure(tile);
        check(u.link.kind == Telemetry.NONE, "A unit on its own shows nothing");
        TileEntityLandingPad pad = put(w, PAD, new TileEntityLandingPad());
        u = measure(tile);
        check(u.link.kind == Telemetry.PAD && u.link.pos.equals(PAD) && u.auto(), "With no module it watches the pad beside it");
        Telemetry.Track t = Telemetry.get().look(u.link);
        check(t.reading.present && t.reading.percent < 0 && t.reading.status.equals("空着") && tile.linkedEntity == null, "An empty pad reads as empty");

        EntityTier1Rocket first = rocket(w);
        pad.dockEntity(first);
        ItemStack card = card(first);
        check(TelemetryLink.remembered(card).same(u.link), "A manned rocket stands for its pad");
        Telemetry.get().keep(u, card);
        measure(tile);
        check(!u.auto() && tile.linkedEntity == first && t.reading.title.equals("一阶火箭") && t.reading.status.equals("已停稳"), "The docked rocket is read");
        first.launchPhase = 2;
        pad.dockEntity(null);
        measure(tile);
        check(tile.linkedEntity == first && t.reading.status.equals("飞行中"), "It is followed after launch");
        w.entities.remove(first.getUniqueID());
        measure(tile);
        check(tile.linkedEntity == null && t.reading.present && t.reading.percent < 0, "Once gone the pad waits");
        EntityTier1Rocket second = rocket(w);
        pad.dockEntity(second);
        measure(tile);
        check(tile.linkedEntity == second, "The next rocket needs no new link");

        w.loaded = false;
        measure(tile);
        check(!t.reading.present && t.reading.status.equals("信号中断") && t.reading.percent >= 0, "An unloaded pad keeps its last readings and says so");
        w.time += 20 * 60 * 7;
        measure(tile);
        check(t.age.equals("7 分钟前"), "And how old they are, " + t.age);
        w.loaded = true;

        TileEntityTelemetry again = reload(w, tile);
        Telemetry.Unit back = measure(again);
        check(back != u && ItemStack.areItemStacksEqual(back.module, card) && again.linkedEntity == second, "The module is saved with the block");
        Telemetry copy = new Telemetry("copy");
        copy.readFromNBT(Telemetry.get().writeToNBT(new NBTTagCompound()));
        w.loaded = false;
        Telemetry.Track old = copy.look(back.link);
        check(!old.reading.present && old.reading.percent == t.reading.percent && old.at > 0, "Last readings survive a restart");
        w.loaded = true;

        ItemStack taken = back.module;
        w.tiles.remove(PAD);
        Telemetry.get().keep(back, ItemStack.EMPTY);
        measure(again);
        check(back.link.kind == Telemetry.NONE && again.linkedEntity == null && TelemetryLink.remembered(taken) != null, "Taken out, the unit stops and the module still knows");
    }

    private static void people(Ground w, Ground moon) throws Exception {
        TileEntityTelemetry tile = put(w, UNIT, new TileEntityTelemetry());
        Telemetry.Unit u = Telemetry.get().adopt(tile);
        GameProfile alex = new GameProfile(new UUID(3, 4), "Alex");
        EntityPlayerMP p = person(w, alex);
        Telemetry.get().keep(u, card(p));
        measure(tile);
        Telemetry.Track t = Telemetry.get().look(u.link);
        check(tile.linkedEntity == p && t.reading.present && t.reading.title.equals("Alex"), "A person is read");
        p.isDead = true;
        EntityPlayerMP next = person(moon, alex);
        measure(tile);
        check(tile.linkedEntity == next, "Respawning or changing planet keeps the link");
        online.clear();
        measure(tile);
        check(tile.linkedEntity == null && t.reading.status.equals("不在线") && t.reading.title.equals("Alex"), "Logged out");
        EntityPlayerMP back = person(w, alex);
        measure(tile);
        check(tile.linkedEntity == back, "Back without a new link");

        // GC's older way: someone puts on a module that GC tied to this unit.
        EntityPlayerMP steve = person(w, new GameProfile(new UUID(5, 6), "Steve"));
        tile.addTrackedEntity(steve);
        measure(tile);
        check(tile.linkedEntity == back && u.link.id.equals(alex.getId()), "The module in the unit comes first");
    }

    /** Any planet and any distance, whatever moves. */
    private static void machines(Ground w, Ground moon) throws Exception {
        TileEntityTelemetry tile = put(w, UNIT, new TileEntityTelemetry());
        Telemetry.Unit u = Telemetry.get().adopt(tile);
        EntityAstroMiner miner = make(EntityAstroMiner.class);
        set(miner, Entity.class, UUID.class, new String[]{"entityUniqueID", "field_96093_i"}, new UUID(7, 8));
        miner.world = moon;
        miner.dimension = moon.provider.getDimension();
        miner.posX = 90000;
        miner.energyLevel = 6000;
        miner.AIstate = EntityAstroMiner.AISTATE_MINING;
        moon.entities.put(miner.getUniqueID(), miner);
        ItemStack card = card(miner);
        Telemetry.get().keep(u, card);
        measure(tile);
        Telemetry.Track t = Telemetry.get().look(u.link);
        check(tile.linkedEntity == miner && t.reading.title.equals("太空采矿机") && t.reading.status.equals("采矿中")
                && t.reading.percent == 50, "A mining machine on another planet, " + t.reading.status + t.reading.percent);
        moon.entities.clear();
        measure(tile);
        check(tile.linkedEntity == null && t.reading.status.equals("信号中断") && t.reading.percent == 50, "Its chunk unloads");
        moon.entities.put(miner.getUniqueID(), miner);
        measure(tile);
        check(tile.linkedEntity == miner && t.reading.present, "And loads again");

        Entity buggy = new micdoodle8.mods.galacticraft.core.entities.EntityBuggy(w), cow = new net.minecraft.entity.passive.EntityCow(w),
                zombie = new net.minecraft.entity.monster.EntityZombie(w), rover = new newearth.scout.Rover(w);
        check(Telemetry.identify(buggy).kind == Telemetry.ENTITY && Telemetry.identify(rover).kind == Telemetry.VEHICLE, "Vehicles");
        check(Telemetry.identify(cow) == null && Telemetry.identify(zombie) == null, "No animals, no monsters");
        w.entities.put(buggy.getUniqueID(), buggy);
        check(Telemetry.get().look(Telemetry.identify(buggy)).reading.gauge.equals("燃料"), "A buggy has fuel");
        w.entities.put(rover.getUniqueID(), rover);
        check(Telemetry.get().look(Telemetry.identify(rover)).reading.gauge.equals("电量"), "A rover has charge");
        Telemetry.get().keep(u, card(rover));
        measure(tile);
        int[] data = {-1, -1, 0, -1, -1};
        String[] text = {"", "", "", "", ""};
        ((newearth.scout.Rover)tile.linkedEntity).transmitData(data);
        ((newearth.scout.Rover)rover).receiveData(data, text);
        check(text[0].equals("停着") && text[3].equals("电量: 100%"), "GC's own page has a rover to draw, " + text[0] + text[3]);
    }

    /** Units as GC and as 4.1 left them. */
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
        check(u.kept.kind == Telemetry.ENTITY && tile.linkedEntity == r, "A link saved by GC still holds");
        r.launchPhase = 0;
        pad.dockEntity(r);
        measure(tile);
        check(u.kept.kind == Telemetry.PAD && !u.auto() && tile.linkedEntity == r, "And moves to the pad once the rocket stands on one");
        measure(reload(w, tile));
        check(Telemetry.get().adopt((TileEntityTelemetry)w.tiles.get(UNIT)).kept.kind == Telemetry.PAD, "It is saved");

        Entity cow = new net.minecraft.entity.passive.EntityCow(w);
        w.entities.put(cow.getUniqueID(), cow);
        ItemStack hit = new ItemStack(GCItems.basicItem, 1, 19);
        hit.setTagCompound(new NBTTagCompound());
        hit.getTagCompound().setUniqueId("linkedUUID", cow.getUniqueID());
        check(TelemetryLink.refresh(hit) && !hit.hasTagCompound(), "A module written with an animal turns blank");
        hit.setTagCompound(new NBTTagCompound());
        hit.getTagCompound().setUniqueId("linkedUUID", r.getUniqueID());
        check(TelemetryLink.refresh(hit) && TelemetryLink.remembered(hit).kind == Telemetry.PAD && !TelemetryLink.refresh(hit), "One written with a rocket moves to its pad");

        // 4.1: kind, automatic, module inside, powering its surroundings -> what is kept.
        UUID alex = new UUID(3, 4);
        for (int kind = 1; kind <= 6; kind++) for (int with = 0; with < 2; with++) for (int auto = 0; auto < 2; auto++) {
            if (auto == 1 && kind != Telemetry.PAD) continue;
            Telemetry.Link link = kind == Telemetry.PAD ? new Telemetry.Link(0, PAD) : new Telemetry.Link((byte)kind, alex, "Alex");
            NBTTagCompound n = new NBTTagCompound();
            n.setTag("Link", link.save());
            n.setString("Name", "旧名");
            n.setByte("Mode", (byte)1);
            n.setBoolean("Settled", true);
            n.setBoolean("On", true);
            n.setBoolean("Auto", auto == 1);
            ItemStack inside = new ItemStack(GCItems.basicItem, 1, 19);
            if (with == 1) n.setTag("Module", inside.writeToNBT(new NBTTagCompound()));
            tile = new TileEntityTelemetry();
            tile.getTileData().setTag("NewEarthLink", n);
            put(w, UNIT, tile);
            int updates = w.updates;
            u = Telemetry.get().adopt(tile);
            boolean lasts = kind <= Telemetry.ENTITY && auto == 0;
            Telemetry.Link inModule = TelemetryLink.remembered(u.module);
            check(u.module.isEmpty() == (with == 0), "No module is lost or made, kind " + kind);
            check(with == 0 ? lasts == (u.kept.kind == kind) : lasts == (inModule != null && inModule.same(link)) && u.kept.kind == Telemetry.NONE,
                    "What 4.1 showed stays, kind " + kind + " module " + with + " auto " + auto);
            check(w.updates == updates + 1 && !tile.getTileData().getCompoundTag("NewEarthLink").hasKey("Settled"), "Old redstone output is switched off once");
        }
    }

    private static void module(Ground w) throws Exception {
        ItemStack stack = new ItemStack(GCItems.basicItem, 1, 19);
        check(TelemetryLink.module(stack) && TelemetryLink.remembered(stack) == null, "A new module is empty");
        EntityTier1Rocket r = rocket(w);
        ((TileEntityLandingPad)w.tiles.get(PAD)).dockEntity(r);
        TelemetryLink.remember(stack, Telemetry.identify(r));
        check(TelemetryLink.remembered(stack).kind == Telemetry.PAD, "Written");
        TelemetryLink.remember(stack, null);
        check(!stack.hasTagCompound(), "Cleared, it stacks and wears like a new one");

        // The slot, with real clicks.
        TileEntityTelemetry tile = put(w, UNIT, new TileEntityTelemetry());
        EntityPlayerMP p = person(w, new GameProfile(new UUID(9, 9), "Hand"));
        p.setPosition(UNIT.getX(), UNIT.getY(), UNIT.getZ());
        p.inventory = new net.minecraft.entity.player.InventoryPlayer(p);
        TelemetryMenu menu = TelemetryMenu.open(p, w, UNIT);
        ItemStack three = card(r);
        three.setCount(3);
        p.inventory.setInventorySlotContents(0, three);
        p.inventory.setInventorySlotContents(1, new ItemStack(Blocks.STONE, 5));
        menu.transferStackInSlot(p, 29);
        check(Telemetry.get().adopt(tile).module.isEmpty(), "Only a module fits");
        menu.transferStackInSlot(p, 28);
        Telemetry.Unit u = Telemetry.get().adopt(tile);
        check(u.module.getCount() == 1 && p.inventory.getStackInSlot(0).getCount() == 2 && u.link.kind == Telemetry.PAD && !u.auto(), "One module goes in");
        menu.slotClick(0, 0, net.minecraft.inventory.ClickType.PICKUP, p);
        check(u.module.isEmpty() && p.inventory.getItemStack().getCount() == 1, "And is picked up again");
        menu.slotClick(0, 0, net.minecraft.inventory.ClickType.PICKUP, p);
        check(u.module.getCount() == 1 && p.inventory.getItemStack().isEmpty(), "And put back");
        check(tile.getTileData().getCompoundTag("NewEarthLink").hasKey("Module", 10), "Every move is saved in the block");

        w.dropped = 0;
        Telemetry.removed(w, UNIT);
        Telemetry.removed(w, UNIT);
        check(w.dropped == 1 && u.module.isEmpty(), "Breaking the unit drops exactly one module, not " + w.dropped);
        w.tiles.remove(UNIT);
        menu.slotClick(28, 0, net.minecraft.inventory.ClickType.QUICK_MOVE, p);
        check(u.module.isEmpty() && p.inventory.getStackInSlot(0).getCount() == 2, "A late click puts nothing into a broken unit");
    }

    private static void hooks() throws Exception {
        String[] names = {"core.tile.TileEntityTelemetry", "core.blocks.BlockTelemetry"};
        int[] calls = {1, 1};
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
        GCItems.basicItem = Item.getItemFromBlock(Blocks.WOOL);
        pads(earth);
        people(earth, moon);
        machines(earth, moon);
        inheritance(earth);
        module(earth);
        hooks();
        System.out.println("Telemetry bindings: " + checks + " checks passed");
    }
}
