package newearth.preview;

import io.netty.buffer.ByteBuf;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import micdoodle8.mods.galacticraft.api.client.IScreenManager;
import micdoodle8.mods.galacticraft.api.tile.IFuelDock;
import micdoodle8.mods.galacticraft.core.GCItems;
import micdoodle8.mods.galacticraft.core.blocks.BlockAdvanced;
import micdoodle8.mods.galacticraft.core.client.screen.DrawGameScreen;
import micdoodle8.mods.galacticraft.core.tile.TileEntityScreen;
import micdoodle8.mods.galacticraft.core.tile.TileEntityTelemetry;
import net.minecraft.block.Block;
import net.minecraft.client.Minecraft;
import net.minecraft.client.resources.I18n;
import net.minecraft.entity.Entity;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.entity.player.EntityPlayerMP;
import net.minecraft.item.ItemStack;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.nbt.NBTTagList;
import net.minecraft.tileentity.TileEntity;
import net.minecraft.util.EnumActionResult;
import net.minecraft.util.EnumHand;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.text.ITextComponent;
import net.minecraft.util.text.TextComponentString;
import net.minecraft.util.text.TextComponentTranslation;
import net.minecraft.world.World;
import net.minecraft.world.WorldServer;
import net.minecraftforge.event.entity.player.AttackEntityEvent;
import net.minecraftforge.event.entity.player.ItemTooltipEvent;
import net.minecraftforge.event.entity.player.PlayerInteractEvent;
import net.minecraftforge.fml.common.FMLCommonHandler;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.fml.common.eventhandler.SubscribeEvent;
import net.minecraftforge.fml.common.gameevent.PlayerEvent;
import net.minecraftforge.fml.common.gameevent.TickEvent;
import net.minecraftforge.fml.common.network.ByteBufUtils;
import net.minecraftforge.fml.common.network.NetworkRegistry;
import net.minecraftforge.fml.common.network.simpleimpl.IMessage;
import net.minecraftforge.fml.common.network.simpleimpl.IMessageHandler;
import net.minecraftforge.fml.common.network.simpleimpl.MessageContext;
import net.minecraftforge.fml.common.network.simpleimpl.SimpleNetworkWrapper;
import net.minecraftforge.fml.relauncher.Side;
import net.minecraftforge.fml.relauncher.SideOnly;
import newearth.scout.Rover;

/**
 * The hands-on side of telemetry: the module as a remote, the panels, and the readings each client needs for
 * the displays around it. The server words every line and lists every choice. A client only names one of them.
 */
@Mod.EventBusSubscriber(modid = StationPreview.ID)
public final class TelemetryLink {
    static final byte DEVICE = 0, MODULE = 1, DISPLAY = 2;
    static final byte REFRESH = 0, BIND = 1, UNBIND = 2, RENAME = 3, SIGNAL = 4, CLEAR = 5, PICK = 6, AIM = 7, TOUCH = 8, OPEN = 9, INSERT = 10;
    private static final String MEMORY = "NewEarthTarget", USED = "NewEarthUnit", CHOICE = "NewEarthDevice";
    /** Beyond this GC itself stops reporting a unit. */
    private static final int RANGE = 320;
    /** How far away a target can be pointed at with the key. */
    static final int SIGHT = 48;
    private static final int SLOT = 5;
    private static SimpleNetworkWrapper channel;
    private static final Map<UUID, NBTTagList> sent = new HashMap<>();
    /** Client side: the units this player's displays may need, by dimension and position. */
    static final Map<Integer, Map<BlockPos, Telemetry.Unit>> board = new HashMap<>();

    private TelemetryLink() { }

    static void install() {
        channel = NetworkRegistry.INSTANCE.newSimpleChannel("ne_telemetry");
        channel.registerMessage(Shown.class, Panel.class, 0, Side.CLIENT);
        channel.registerMessage(Listed.class, Board.class, 1, Side.CLIENT);
        channel.registerMessage(Chosen.class, Choice.class, 2, Side.CLIENT);
        channel.registerMessage(Asked.class, Request.class, 3, Side.SERVER);
    }

    static void forget() { board.clear(); }
    static void stopped() { sent.clear(); }

    // ------------------------------------------------------------------ messages

    public abstract static class Tagged implements IMessage {
        NBTTagCompound data = new NBTTagCompound();
        @Override public void toBytes(ByteBuf buf) { ByteBufUtils.writeTag(buf, data); }
        @Override public void fromBytes(ByteBuf buf) {
            NBTTagCompound tag = ByteBufUtils.readTag(buf);
            if (tag != null) data = tag;
        }
    }
    public static final class Panel extends Tagged { }
    public static final class Board extends Tagged { }
    public static final class Choice extends Tagged { }
    public static final class Request extends Tagged { }

    @SideOnly(Side.CLIENT)
    private static void client(MessageContext ctx, Runnable work) {
        Minecraft mc = Minecraft.getMinecraft();
        mc.addScheduledTask(() -> {
            if (mc.getConnection() == ctx.netHandler && mc.world != null && mc.player != null) work.run();
        });
    }

    public static final class Shown implements IMessageHandler<Panel, IMessage> {
        @Override public IMessage onMessage(Panel m, MessageContext ctx) {
            client(ctx, () -> TelemetryPanel.show(m.data));
            return null;
        }
    }

    public static final class Listed implements IMessageHandler<Board, IMessage> {
        @Override public IMessage onMessage(Board m, MessageContext ctx) {
            client(ctx, () -> list(m.data.getTagList("Units", 10)));
            return null;
        }
    }

    public static final class Chosen implements IMessageHandler<Choice, IMessage> {
        @Override public IMessage onMessage(Choice m, MessageContext ctx) {
            client(ctx, () -> chosen(m.data));
            return null;
        }
    }

    static void list(NBTTagList units) {
        board.clear();
        for (int i = 0; i < units.tagCount(); i++) {
            Telemetry.Unit u = Telemetry.Unit.load(units.getCompoundTagAt(i));
            board.computeIfAbsent(u.dimension, k -> new HashMap<>()).put(u.pos, u);
        }
    }

    @SideOnly(Side.CLIENT)
    private static void chosen(NBTTagCompound data) {
        World world = Minecraft.getMinecraft().world;
        if (world.provider.getDimension() != data.getInteger("Dim")) return;
        NBTTagList cells = data.getTagList("Cells", 4);
        for (int i = 0; i < cells.tagCount(); i++) {
            TileEntity tile = world.getTileEntity(BlockPos.fromLong(((net.minecraft.nbt.NBTTagLong)cells.get(i)).getLong()));
            if (tile instanceof TileEntityScreen) mark(tile, data);
        }
    }

    private static void mark(TileEntity screen, NBTTagCompound choice) {
        if (choice.hasKey("Unit")) screen.getTileData().setLong(CHOICE, choice.getLong("Unit"));
        else screen.getTileData().removeTag(CHOICE);
    }

    @SideOnly(Side.CLIENT)
    static void ask(byte type, byte action, BlockPos pos, NBTTagCompound data) {
        Request r = new Request();
        r.data = data;
        data.setByte("Type", type);
        data.setByte("Do", action);
        data.setInteger("Dim", Minecraft.getMinecraft().player.dimension);
        data.setLong("Pos", pos.toLong());
        channel.sendToServer(r);
    }

    public static final class Asked implements IMessageHandler<Request, IMessage> {
        @Override public IMessage onMessage(Request m, MessageContext ctx) {
            EntityPlayerMP p = ctx.getServerHandler().player;
            p.getServerWorld().addScheduledTask(() -> {
                if (p.connection == ctx.getServerHandler() && p.connection.netManager.isChannelOpen()
                        && p.dimension == m.data.getInteger("Dim") && p.isEntityAlive() && !p.isSpectator()) request(p, m.data);
            });
            return null;
        }
    }

    // ------------------------------------------------------------------ requests

    static void request(EntityPlayerMP p, NBTTagCompound data) {
        Telemetry net = Telemetry.get();
        if (net == null) return;
        byte action = data.getByte("Do");
        if (data.getByte("Type") == MODULE) {
            ItemStack carried = carried(p);
            if (carried.isEmpty()) {
                if (action != REFRESH) tell(p, "附近没有频率模块，可以戴上、放背包或插进遥感装置", "", "");
                return;
            }
            if (action == AIM) {
                Entity target = p.world.getEntityByID(data.getInteger("Entity"));
                if (target != null && target != p && p.getDistance(target) <= SIGHT + 8) aim(p, carried, target);
                return;
            }
            if (action == TOUCH) {
                BlockPos at = BlockPos.fromLong(data.getLong("Pos"));
                if (!p.world.isBlockLoaded(at) || at.distanceSqToCenter(p.posX, p.posY, p.posZ) > 100) return;
                TileEntity touched = p.world.getTileEntity(at);
                if (touched instanceof TileEntityTelemetry) device(p, (TileEntityTelemetry)touched, carried);
                else if (touched instanceof TileEntityScreen && !StationDisplays.named(touched)) display(p, (TileEntityScreen)touched, true);
                return;
            }
            if (action == CLEAR) {
                remember(carried, null);
                changed(p, carried);
            }
            module(p, carried, action == OPEN);
            return;
        }
        BlockPos pos = BlockPos.fromLong(data.getLong("Pos"));
        World world = p.world;
        if (!world.isBlockLoaded(pos) || pos.distanceSqToCenter(p.posX, p.posY, p.posZ) > 100) return;
        TileEntity tile = world.getTileEntity(pos);
        if (data.getByte("Type") == DISPLAY) {
            if (!(tile instanceof TileEntityScreen) || StationDisplays.named(tile)) return;
            if (action == PICK) pick(p, (TileEntityScreen)tile, data);
            display(p, (TileEntityScreen)tile, false);
            return;
        }
        if (!(tile instanceof TileEntityTelemetry)) return;
        Telemetry.Unit u = net.adopt((TileEntityTelemetry)tile);
        switch (action) {
            case BIND:
                Telemetry.Link wanted = Telemetry.Link.load(data.getCompoundTag("Link"));
                // Only something this unit offers right now. The list may have changed since it was drawn.
                for (Entry e : targets(p, u)) if (e.link != null && e.link.same(wanted)) {
                    net.bind(u, e.link);
                    // A target was chosen here, so the module just used on this unit is not meant to be the target.
                    if (own(p) != worn(p)) untie(own(p));
                    break;
                }
                break;
            case UNBIND: net.bind(u, new Telemetry.Link()); break;
            case RENAME: net.rename(u, data.getString("Name")); break;
            case SIGNAL: net.cycle(u); break;
            case INSERT: swap(p, u); break;
            default: net.measure(u);
        }
        device(p, u, false);
    }

    private static final class Entry {
        final String group, name, detail;
        final byte icon;
        final boolean live;
        final Telemetry.Link link;
        Entry(String group, byte icon, String name, String detail, boolean live, Telemetry.Link link) {
            this.group = group;
            this.icon = icon;
            this.name = name;
            this.detail = detail;
            this.live = live;
            this.link = link;
        }
    }

    private static NBTTagList save(List<Entry> entries, Telemetry.Link now) {
        NBTTagList list = new NBTTagList();
        for (Entry e : entries) {
            NBTTagCompound n = new NBTTagCompound();
            n.setString("Group", e.group);
            n.setByte("Icon", e.icon);
            n.setString("Name", e.name);
            n.setString("Detail", e.detail);
            n.setBoolean("Live", e.live);
            if (e.link != null) {
                n.setTag("Link", e.link.save());
                n.setBoolean("Now", now != null && e.link.same(now));
            }
            list.appendTag(n);
        }
        return list;
    }

    static String bearing(BlockPos from, double x, double y, double z) {
        double dx = x - from.getX() - .5, dz = z - from.getZ() - .5, dy = y - from.getY();
        long far = Math.round(Math.sqrt(dx * dx + dy * dy + dz * dz));
        if (Math.hypot(dx, dz) < 2) return (dy < 0 ? "下方  " : "上方  ") + far + " 格";
        String[] names = {"东", "东南", "南", "西南", "西", "西北", "北", "东北"};
        return names[(int)Math.round(Math.atan2(dz, dx) * 4 / Math.PI) & 7] + "侧  " + far + " 格";
    }

    /** Everything this unit can be bound to right now, in the order shown. */
    static List<Entry> targets(EntityPlayerMP p, Telemetry.Unit u) {
        List<Entry> all = new ArrayList<>();
        World world = p.world;
        for (TileEntity te : Telemetry.pads(world, u.pos, Telemetry.REACH)) {
            Telemetry.Link link = new Telemetry.Link(Telemetry.PAD, u.dimension, te.getPos(), "停机坪");
            Object docked = ((IFuelDock)te).getDockedEntity();
            boolean own = link.same(u.link) && u.reading.percent >= 0;
            all.add(new Entry("停机坪", (byte)(docked == null && !own ? Telemetry.NONE : Telemetry.PAD),
                    bearing(u.pos, te.getPos().getX() + .5, te.getPos().getY(), te.getPos().getZ() + .5),
                    own ? u.reading.facts == Telemetry.DOCKED ? u.reading.title : u.reading.status
                            : docked instanceof Entity ? Telemetry.title((Entity)docked) : "空", own && u.reading.live, link));
        }
        if (all.isEmpty()) all.add(new Entry("停机坪", (byte)0, "", "64 格内没有", false, null));
        int count = all.size();
        for (Entity e : world.loadedEntityList) if (e instanceof Rover && !e.isDead
                && u.pos.distanceSqToCenter(e.posX, e.posY, e.posZ) <= Telemetry.REACH * Telemetry.REACH) {
            Rover car = (Rover)e;
            all.add(new Entry("车辆", Telemetry.VEHICLE, (car.aircraft() ? "飞行器  " : "探索车  ")
                    + Math.round(Math.sqrt(u.pos.distanceSqToCenter(e.posX, e.posY, e.posZ))) + " 格",
                    "电量 " + car.percent() + "%", car.percent() < 10, Telemetry.identify(car)));
        }
        if (all.size() == count) all.add(new Entry("车辆", (byte)0, "", "64 格内没有", false, null));
        List<EntityPlayerMP> people = new ArrayList<>(p.getServer().getPlayerList().getPlayers());
        people.remove(p);
        people.add(0, p);
        boolean here = u.link.kind != Telemetry.PLAYER;
        for (EntityPlayerMP one : people) {
            Telemetry.Link link = Telemetry.identify(one);
            // Someone waiting to respawn is still a person to follow.
            if (link == null) link = new Telemetry.Link(Telemetry.PLAYER, one.getUniqueID(), one.getName());
            here |= link.same(u.link);
            all.add(new Entry("玩家", Telemetry.PLAYER, one.getName(), one == p ? "你自己" : Telemetry.planet(one.dimension), false, link));
        }
        if (!here) all.add(new Entry("玩家", Telemetry.PLAYER, u.link.title, "不在线", true, u.link));
        if (StationProject.founded()) {
            Telemetry.Link link = new Telemetry.Link(Telemetry.STATION, 0, BlockPos.ORIGIN, "空间站");
            Telemetry.Reading r = new Telemetry.Reading();
            StationProject.report(r);
            all.add(new Entry("空间站", Telemetry.STATION, "空间站", StationProject.finished() ? r.live ? r.status : "停靠" + r.place
                    : "交料 " + r.amount, r.live, link));
        }
        if (StationProject.finished()) for (Telemetry.Unit far : named()) {
            if (far.link.kind == Telemetry.RELAY || far.dimension == u.dimension && far.pos.equals(u.pos)) continue;
            Telemetry.Link link = new Telemetry.Link(Telemetry.RELAY, far.dimension, far.pos, far.name);
            all.add(new Entry("中继", Telemetry.RELAY, far.name, far.home, false, link));
        }
        // What the module remembers is usually too far away to be in the list by itself.
        ItemStack module = carried(p);
        Telemetry.Link aimed = module.isEmpty() ? null : remembered(module);
        if (aimed != null) {
            for (Entry e : all) if (e.link != null && e.link.same(aimed)) return all;
            all.add(0, new Entry("频率模块", aimed.kind, aimed.title.isEmpty() ? "一个目标" : aimed.title, "已记住", false, aimed));
        }
        return all;
    }

    private static List<Telemetry.Unit> named() {
        List<Telemetry.Unit> list = new ArrayList<>();
        for (Telemetry.Unit u : Telemetry.get().all()) if (!u.name.isEmpty()) list.add(u);
        list.sort(java.util.Comparator.comparing((Telemetry.Unit u) -> u.home).thenComparing(u -> u.name).thenComparing(u -> u.pos));
        return list;
    }

    private static void show(EntityPlayerMP p, byte type, boolean open, NBTTagCompound data) {
        Panel m = new Panel();
        m.data = data;
        data.setByte("Type", type);
        data.setBoolean("Open", open);
        channel.sendTo(m, p);
    }

    private static NBTTagCompound outward(Telemetry.Unit u) {
        NBTTagCompound n = u.save();
        n.setString("Age", u.link.kind == Telemetry.NONE || u.link.kind == Telemetry.STATION ? "" : Telemetry.age(u.at));
        return n;
    }

    static void device(EntityPlayerMP p, Telemetry.Unit u, boolean open) {
        NBTTagCompound data = new NBTTagCompound();
        data.setTag("Unit", outward(u));
        data.setByte("Allowed", Telemetry.allowed(u));
        data.setTag("List", save(targets(p, u), u.link));
        data.setBoolean("Holds", !u.module.isEmpty());
        data.setBoolean("Offers", u.module.isEmpty() && !own(p).isEmpty());
        show(p, DEVICE, open, data);
    }

    // ------------------------------------------------------------------ one display, one unit

    static BlockPos choice(TileEntity screen) {
        NBTTagCompound n = screen.getTileData();
        return n.hasKey(CHOICE, 4) ? BlockPos.fromLong(n.getLong(CHOICE)) : null;
    }

    private static List<Telemetry.Unit> around(World world, BlockPos pos) {
        List<Telemetry.Unit> near = new ArrayList<>();
        int dimension = world.provider.getDimension();
        for (Telemetry.Unit u : Telemetry.get().all())
            if (u.dimension == dimension && u.pos.distanceSq(pos) <= Telemetry.REACH * Telemetry.REACH) near.add(u);
        near.sort(java.util.Comparator.comparingDouble(u -> u.pos.distanceSq(pos)));
        return near;
    }

    static void display(EntityPlayerMP p, TileEntityScreen screen, boolean open) {
        BlockPos chosen = choice(screen);
        List<Entry> list = new ArrayList<>();
        list.add(new Entry("", Telemetry.NONE, "最近的装置", "自动", false, new Telemetry.Link()));
        boolean found = chosen == null;
        for (Telemetry.Unit u : around(p.world, screen.getPos())) {
            found |= u.pos.equals(chosen);
            String place = bearing(screen.getPos(), u.pos.getX() + .5, u.pos.getY(), u.pos.getZ() + .5);
            list.add(new Entry("附近的装置", Telemetry.RELAY, u.name.isEmpty() ? place : u.name,
                    u.link.kind == Telemetry.NONE && u.reading.title.isEmpty() ? "没有目标" : u.reading.title,
                    false, new Telemetry.Link(Telemetry.RELAY, u.dimension, u.pos, u.label())));
        }
        if (!found) list.add(new Entry("附近的装置", Telemetry.RELAY, "选定的装置", "已拆除", true,
                new Telemetry.Link(Telemetry.RELAY, p.dimension, chosen, "")));
        NBTTagCompound data = new NBTTagCompound();
        data.setLong("Pos", screen.getPos().toLong());
        data.setTag("List", save(list, chosen == null ? new Telemetry.Link() : new Telemetry.Link(Telemetry.RELAY, p.dimension, chosen, "")));
        show(p, DISPLAY, open, data);
    }

    private static void pick(EntityPlayerMP p, TileEntityScreen screen, NBTTagCompound data) {
        Telemetry.Link wanted = Telemetry.Link.load(data.getCompoundTag("Link"));
        Choice m = new Choice();
        if (wanted.kind == Telemetry.RELAY) {
            boolean near = false;
            for (Telemetry.Unit u : around(p.world, screen.getPos())) near |= u.pos.equals(wanted.pos);
            if (!near) return;
            m.data.setLong("Unit", wanted.pos.toLong());
        }
        List<TileEntityScreen> group = StationDisplays.group(screen);
        if (group == null) group = java.util.Collections.singletonList(screen);
        NBTTagList cells = new NBTTagList();
        for (TileEntityScreen cell : group) {
            mark(cell, m.data);
            // Choosing a unit is asking to see it.
            if (cell.imageType != 5) {
                cell.imageType = 5;
                cell.updateAllInDimension();
            }
            cell.markDirty();
            cells.appendTag(new net.minecraft.nbt.NBTTagLong(cell.getPos().toLong()));
        }
        m.data.setInteger("Dim", p.dimension);
        m.data.setTag("Cells", cells);
        channel.sendToDimension(m, p.dimension);
    }

    // ------------------------------------------------------------------ the module

    static boolean module(ItemStack stack) {
        return !stack.isEmpty() && stack.getItem() == GCItems.basicItem && stack.getItemDamage() == 19;
    }

    private static ItemStack worn(EntityPlayer p) {
        micdoodle8.mods.galacticraft.core.entities.player.GCPlayerStats stats =
                micdoodle8.mods.galacticraft.core.entities.player.GCPlayerStats.get(p);
        ItemStack stack = stats == null ? ItemStack.EMPTY : stats.getExtendedInventory().getStackInSlot(SLOT);
        return module(stack) ? stack : ItemStack.EMPTY;
    }

    /** The module on this person: in hand, then worn, then anywhere in the pack. */
    private static ItemStack own(EntityPlayer p) {
        if (module(p.getHeldItemMainhand())) return p.getHeldItemMainhand();
        if (module(p.getHeldItemOffhand())) return p.getHeldItemOffhand();
        ItemStack worn = worn(p);
        if (!worn.isEmpty()) return worn;
        for (ItemStack stack : p.inventory.mainInventory) if (module(stack)) return stack;
        return ItemStack.EMPTY;
    }

    /** The module in use. Without one of their own, that of the vehicle they are in, then of the nearest unit. */
    static ItemStack carried(EntityPlayer p) {
        ItemStack own = own(p);
        if (!own.isEmpty()) return own;
        if (p.getRidingEntity() instanceof Rover) {
            net.minecraft.inventory.IInventory trunk = ((Rover)p.getRidingEntity()).trunk();
            for (int i = 0; i < trunk.getSizeInventory(); i++) if (module(trunk.getStackInSlot(i))) return trunk.getStackInSlot(i);
        }
        Telemetry.Unit near = Telemetry.get().shared(p.world, p.posX, p.posY, p.posZ);
        return near == null ? ItemStack.EMPTY : near.module;
    }

    private static void changed(EntityPlayer p, ItemStack module) {
        p.inventory.markDirty();
        if (p.getRidingEntity() instanceof Rover) ((Rover)p.getRidingEntity()).trunk().markDirty();
        Telemetry.get().changed(module);
    }

    /** From here on, putting this module on is only a way of carrying it. */
    private static void untie(ItemStack module) {
        NBTTagCompound n = module.getTagCompound();
        if (n != null) for (String key : new String[]{"teCoordX", "teCoordY", "teCoordZ", "teDim"}) n.removeTag(key);
    }

    /** Leaves one module in the unit, or takes back the one that is there. It is never in two places or none. */
    static void swap(EntityPlayerMP p, Telemetry.Unit u) {
        if (!u.module.isEmpty()) {
            ItemStack module = u.module;
            Telemetry.get().keep(u, ItemStack.EMPTY);
            if (!p.inventory.addItemStackToInventory(module)) p.dropItem(module, false);
        } else {
            ItemStack module = own(p);
            if (module.isEmpty()) return;
            // GC only notices that a worn module is gone when its slot holds nothing at all.
            boolean worn = module == worn(p);
            ItemStack one = module.splitStack(1);
            if (worn) micdoodle8.mods.galacticraft.core.entities.player.GCPlayerStats.get(p).getExtendedInventory()
                    .setInventorySlotContents(SLOT, module.isEmpty() ? ItemStack.EMPTY : module);
            // What follows its wearer means nothing in a block.
            if (!worn) untie(one);
            Telemetry.get().keep(u, one);
        }
        p.inventory.markDirty();
        p.inventoryContainer.detectAndSendChanges();
    }

    /** A worn module that remembers a target is only being carried there. GC takes any worn module for a tracker. */
    static boolean stowed(EntityPlayer p) {
        NBTTagCompound n = worn(p).getTagCompound();
        return n != null && (n.hasKey(MEMORY, 10) || n.hasUniqueId("linkedUUID"));
    }

    /** GC keeps its own two fields for the same purpose. A module last used in an older version still counts. */
    static Telemetry.Link remembered(ItemStack stack) {
        NBTTagCompound n = stack.getTagCompound();
        if (n == null) return null;
        UUID id = n.hasUniqueId("linkedUUID") ? n.getUniqueId("linkedUUID") : null;
        if (n.hasKey(MEMORY, 10)) {
            Telemetry.Link link = Telemetry.Link.load(n.getCompoundTag(MEMORY));
            if (link.kind != Telemetry.NONE) return link;
        }
        if (id == null) return null;
        Telemetry.Link link = Telemetry.identify(Telemetry.find(id));
        return link != null ? link : new Telemetry.Link(Telemetry.ENTITY, id, "");
    }

    static void remember(ItemStack stack, Entity target) {
        NBTTagCompound n = stack.getTagCompound();
        Telemetry.Link link = Telemetry.identify(target);
        if (link == null) {
            if (n == null) return;
            n.removeTag(MEMORY);
            n.removeTag("linkedUUIDMost");
            n.removeTag("linkedUUIDLeast");
            if (n.isEmpty()) stack.setTagCompound(null);
            return;
        }
        if (n == null) stack.setTagCompound(n = new NBTTagCompound());
        n.setTag(MEMORY, link.save());
        n.setUniqueId("linkedUUID", target.getUniqueID());
    }

    private static Telemetry.Unit linked(ItemStack stack) {
        NBTTagCompound n = stack.getTagCompound();
        if (n != null && n.hasKey(USED, 10)) {
            NBTTagCompound used = n.getCompoundTag(USED);
            return Telemetry.get().at(used.getInteger("Dim"), BlockPos.fromLong(used.getLong("Pos")));
        }
        return n == null || !n.hasKey("teDim") ? null : Telemetry.get().at(n.getInteger("teDim"),
                new BlockPos(n.getInteger("teCoordX"), n.getInteger("teCoordY"), n.getInteger("teCoordZ")));
    }

    static void module(EntityPlayerMP p, ItemStack stack, boolean open) {
        NBTTagCompound data = new NBTTagCompound();
        Telemetry.Link link = remembered(stack);
        if (link != null) data.setTag("Reading", Telemetry.get().probe(link).save());
        Telemetry.Unit u = linked(stack);
        if (u != null) data.setString("Device", u.label());
        show(p, MODULE, open, data);
    }

    private static ITextComponent name(String title) {
        return title.startsWith("#") ? new TextComponentTranslation(title.substring(1)) : new TextComponentString(title);
    }

    private static void tell(EntityPlayer p, String before, String title, String after) {
        p.sendStatusMessage(new TextComponentString(before).appendSibling(name(title)).appendText(after), true);
    }

    private static boolean aim(EntityPlayer p, ItemStack stack, Entity target) {
        if (!module(stack) || p.isSpectator() || target == null || target.isDead || !Telemetry.watchable(target)) return false;
        if (p.world.isRemote || Telemetry.get() == null) return true;
        remember(stack, target);
        changed(p, stack);
        tell(p, "已记住  ", Telemetry.title(target), "  ·  再右键遥感装置");
        return true;
    }

    /** A module in hand is pointing at the target. It must not also board it, trade with it or open it. */
    @SubscribeEvent public static void target(PlayerInteractEvent.EntityInteract e) {
        if (!aim(e.getEntityPlayer(), e.getItemStack(), e.getTarget())) return;
        e.setCancellationResult(EnumActionResult.SUCCESS);
        e.setCanceled(true);
    }

    /** GC's own way of storing a target. Other players are left alone, as GC does. */
    @SubscribeEvent public static void target(AttackEntityEvent e) {
        if (e.getTarget() instanceof EntityPlayer) return;
        if (aim(e.getEntityPlayer(), e.getEntityPlayer().getHeldItemMainhand(), e.getTarget())) e.setCanceled(true);
    }

    /** Sneaking puts the module on. GC only did that for one that had never been used. */
    @SubscribeEvent public static void air(PlayerInteractEvent.RightClickItem e) {
        EntityPlayer p = e.getEntityPlayer();
        if (!module(e.getItemStack()) || p.isSpectator()) return;
        e.setCancellationResult(EnumActionResult.SUCCESS);
        e.setCanceled(true);
        if (!(p instanceof EntityPlayerMP) || Telemetry.get() == null) return;
        if (p.isSneaking()) wear((EntityPlayerMP)p, e.getItemStack());
        else module((EntityPlayerMP)p, e.getItemStack(), true);
    }

    private static void wear(EntityPlayerMP p, ItemStack held) {
        micdoodle8.mods.galacticraft.core.entities.player.GCPlayerStats stats =
                micdoodle8.mods.galacticraft.core.entities.player.GCPlayerStats.get(p);
        if (stats == null || !stats.getExtendedInventory().getStackInSlot(SLOT).isEmpty()) {
            tell(p, "装备栏里已经有频率模块", "", "");
            return;
        }
        stats.getExtendedInventory().setInventorySlotContents(SLOT, held.splitStack(1));
        p.inventory.markDirty();
        p.inventoryContainer.detectAndSendChanges();
        tell(p, "已戴上频率模块，不用再拿在手上", "", "");
    }

    @SubscribeEvent public static void block(PlayerInteractEvent.RightClickBlock e) {
        EntityPlayer p = e.getEntityPlayer();
        if (e.getHand() != EnumHand.MAIN_HAND || p.isSpectator()
                || e.getUseBlock() == net.minecraftforge.fml.common.eventhandler.Event.Result.DENY) return;
        TileEntity tile = e.getWorld().getTileEntity(e.getPos());
        ItemStack held = e.getItemStack();
        boolean module = module(held), bare = held.isEmpty() && p.getHeldItemOffhand().isEmpty();
        if (tile instanceof TileEntityTelemetry) {
            if (!module && p.isSneaking() && !bare) return;
            Block block = e.getWorld().getBlockState(e.getPos()).getBlock();
            if (held.getItem() == GCItems.wrench || block instanceof BlockAdvanced
                    && ((BlockAdvanced)block).isUsableWrench(p, held, e.getPos())) return;
        } else if (tile instanceof TileEntityScreen && !StationDisplays.named(tile)) {
            if (!module && !(bare && p.isSneaking() && ((TileEntityScreen)tile).imageType == 5)) return;
        } else return;
        e.setCancellationResult(EnumActionResult.SUCCESS);
        e.setCanceled(true);
        if (!(p instanceof EntityPlayerMP) || Telemetry.get() == null) return;
        if (tile instanceof TileEntityScreen) display((EntityPlayerMP)p, (TileEntityScreen)tile, true);
        else device((EntityPlayerMP)p, (TileEntityTelemetry)tile, module ? held : ItemStack.EMPTY);
    }

    private static void device(EntityPlayerMP p, TileEntityTelemetry tile, ItemStack module) {
        Telemetry net = Telemetry.get();
        Telemetry.Unit u = net.adopt(tile);
        net.measure(u);
        if (!module.isEmpty()) {
            Telemetry.Link link = remembered(module);
            NBTTagCompound n = module.getTagCompound();
            if (n == null) module.setTagCompound(n = new NBTTagCompound());
            NBTTagCompound used = new NBTTagCompound();
            used.setInteger("Dim", u.dimension);
            used.setLong("Pos", u.pos.toLong());
            n.setTag(USED, used);
            // GC's fields make this unit follow whoever puts the module on. That is only meant with nothing
            // remembered. One that is already worn keeps them, or GC could not let go when it comes off.
            if (module == own(p) && module != worn(p)) {
                if (link == null && module == p.getHeldItemMainhand()) {
                    n.setInteger("teCoordX", u.pos.getX());
                    n.setInteger("teCoordY", u.pos.getY());
                    n.setInteger("teCoordZ", u.pos.getZ());
                    n.setInteger("teDim", u.dimension);
                } else if (link != null) untie(module);
            }
            changed(p, module);
            if (link != null && !link.same(u.link)) {
                net.bind(u, link);
                String title = u.reading.title.isEmpty() ? link.title.isEmpty() ? "目标" : link.title : u.reading.title;
                tell(p, u.reading.present ? "已连接  " : "已绑定  ", title,
                        u.reading.present ? "  ·  " + u.reading.status : "  ·  现在" + u.reading.status + "，出现后自动接上");
                return;
            }
        }
        device(p, u, true);
    }

    @SideOnly(Side.CLIENT)
    static String text(String title) { return title.startsWith("#") ? I18n.format(title.substring(1)) : title; }

    @SideOnly(Side.CLIENT)
    @SubscribeEvent public static void tooltip(ItemTooltipEvent e) {
        if (!module(e.getItemStack())) return;
        NBTTagCompound n = e.getItemStack().getTagCompound();
        List<String> lines = e.getToolTip();
        String title = n == null ? "" : n.getCompoundTag(MEMORY).getString("Title");
        boolean aimed = n != null && (n.hasKey(MEMORY, 10) || n.hasUniqueId("linkedUUID"));
        lines.add("§7已记住  §f" + (aimed ? title.isEmpty() ? "一个目标" : text(title) : "没有目标"));
        if (!net.minecraft.client.gui.GuiScreen.isShiftKeyDown()) {
            lines.add("§8按住 Shift 查看用法");
            return;
        }
        lines.add("§7潜行右键戴上，也可放背包、探索车后备箱，或插进遥感装置共用");
        lines.add("§7对准火箭、车辆、生物或玩家按 §f" + TelemetryKey.label() + "§7 记住");
        lines.add("§7再对准遥感装置按 §f" + TelemetryKey.label() + "§7 接上");
        lines.add("§7对空按查看读数，对准显示屏按选择装置");
        lines.add("§7拿在手上时，右键也能做这些");
    }

    // ------------------------------------------------------------------ readings for the displays

    @SubscribeEvent public static void tick(TickEvent.ServerTickEvent e) {
        Telemetry net = Telemetry.get();
        if (e.phase != TickEvent.Phase.END || net == null) return;
        net.minecraft.server.MinecraftServer server = FMLCommonHandler.instance().getMinecraftServerInstance();
        if (server == null || server.getTickCounter() % Telemetry.PACE != 0) return;
        if (server.getTickCounter() % 100 == 0) net.sweep();
        for (EntityPlayerMP p : server.getPlayerList().getPlayers()) {
            // The overview lists every named unit, and only the station can show it.
            boolean everything = StationAir.station(p.world);
            NBTTagList list = new NBTTagList();
            for (Telemetry.Unit u : net.all())
                if (u.dimension == p.dimension && u.pos.distanceSqToCenter(p.posX, p.posY, p.posZ) < RANGE * RANGE
                        || everything && !u.name.isEmpty()) list.appendTag(outward(u));
            if (list.equals(sent.put(p.getUniqueID(), list))) continue;
            Board m = new Board();
            m.data.setTag("Units", list);
            channel.sendTo(m, p);
        }
    }

    @SubscribeEvent public static void left(PlayerEvent.PlayerLoggedOutEvent e) { sent.remove(e.player.getUniqueID()); }

    static Telemetry.Unit known(int dimension, BlockPos pos) {
        Map<BlockPos, Telemetry.Unit> world = board.get(dimension);
        return world == null ? null : world.get(pos);
    }

    static boolean wired(int dimension, BlockPos pos) {
        Telemetry.Unit u = known(dimension, pos);
        return u != null && u.mode != 0;
    }

    /** Ahead of GC's search for the nearest unit: the one this display was told to show, if it is loaded. */
    public static TileEntityTelemetry chosen(TileEntity screen) {
        BlockPos pos = screen == null || screen.getWorld() == null ? null : choice(screen);
        if (pos == null || !screen.getWorld().isBlockLoaded(pos)) return null;
        TileEntity tile = screen.getWorld().getTileEntity(pos);
        return tile instanceof TileEntityTelemetry ? (TileEntityTelemetry)tile : null;
    }

    /**
     * Ahead of GC's telemetry page. GC draws anything it has an entity for. A vehicle, the station, a relayed
     * unit, an empty pad or an absent target has none, and is painted in the station's own style instead.
     */
    @SideOnly(Side.CLIENT)
    public static boolean page(float w, float h, IScreenManager manager) {
        if (!(manager instanceof DrawGameScreen)) return false;
        TileEntity screen = ((DrawGameScreen)manager).driver;
        if (screen == null || screen.getWorld() == null) return false;
        BlockPos chosen = choice(screen);
        TileEntityTelemetry tile = TileEntityTelemetry.getNearest(screen);
        BlockPos pos = chosen != null ? chosen : tile == null ? null : tile.getPos();
        Telemetry.Unit u = pos == null ? null : known(screen.getWorld().provider.getDimension(), pos);
        if (u == null) {
            // Nothing has been reported for the chosen unit: it is gone.
            if (chosen == null || tile != null && chosen.equals(tile.getPos())) return false;
        } else if (u.link.kind == Telemetry.NONE || u.link.kind <= Telemetry.ENTITY && u.link.kind != Telemetry.VEHICLE
                && u.reading.present && tile != null && tile.clientClass != null) return false;
        DisplayArt.bind(u, w, h);
        StationDisplays.draw(w, h, .098F);
        return true;
    }
}
