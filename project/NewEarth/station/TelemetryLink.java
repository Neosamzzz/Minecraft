package newearth.preview;

import io.netty.buffer.ByteBuf;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import micdoodle8.mods.galacticraft.api.client.IScreenManager;
import micdoodle8.mods.galacticraft.core.GCItems;
import micdoodle8.mods.galacticraft.core.blocks.BlockAdvanced;
import micdoodle8.mods.galacticraft.core.client.screen.DrawGameScreen;
import micdoodle8.mods.galacticraft.core.entities.player.GCPlayerStats;
import micdoodle8.mods.galacticraft.core.tile.TileEntityTelemetry;
import net.minecraft.block.Block;
import net.minecraft.client.Minecraft;
import net.minecraft.client.resources.I18n;
import net.minecraft.entity.Entity;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.entity.player.EntityPlayerMP;
import net.minecraft.inventory.Slot;
import net.minecraft.item.ItemStack;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.nbt.NBTTagList;
import net.minecraft.server.MinecraftServer;
import net.minecraft.tileentity.TileEntity;
import net.minecraft.util.EnumActionResult;
import net.minecraft.util.EnumHand;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.RayTraceResult;
import net.minecraft.util.math.Vec3d;
import net.minecraft.util.text.ITextComponent;
import net.minecraft.util.text.TextComponentString;
import net.minecraft.util.text.TextComponentTranslation;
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

/**
 * The frequency module as a card: right click a rocket, a vehicle, a mining machine or a person to write it,
 * read it in any slot, and put it in a telemetry unit to see its target on the displays around.
 * The server words every reading. Clients only receive those their modules and displays can show.
 */
@Mod.EventBusSubscriber(modid = StationPreview.ID)
public final class TelemetryLink {
    private static final String MEMORY = "NewEarthTarget";
    /** Where GC keeps the unit a module was tied to by hand, and what 4.1 added to that. */
    private static final String[] TIES = {"teCoordX", "teCoordY", "teCoordZ", "teDim", "NewEarthUnit"};
    /** Beyond this GC itself stops reporting a unit. */
    private static final int RANGE = 320;
    private static final int SLOT = 5;
    private static SimpleNetworkWrapper channel;
    private static final Map<UUID, NBTTagCompound> sent = new HashMap<>();

    /** Client side: a unit in this world, and every target its modules and units name. */
    static final class Shown {
        final String key;
        final boolean auto;
        Shown(String key, boolean auto) {
            this.key = key;
            this.auto = auto;
        }
    }
    static final Map<BlockPos, Shown> units = new HashMap<>();
    static final Map<String, Telemetry.Track> tracks = new HashMap<>();
    private static int dimension;

    private TelemetryLink() { }

    static void install() {
        channel = NetworkRegistry.INSTANCE.newSimpleChannel("ne_telemetry");
        channel.registerMessage(Received.class, Board.class, 0, Side.CLIENT);
    }

    static void forget() {
        units.clear();
        tracks.clear();
    }
    static void stopped() { sent.clear(); }

    // ------------------------------------------------------------------ readings for the client

    public static final class Board implements IMessage {
        NBTTagCompound data = new NBTTagCompound();
        @Override public void toBytes(ByteBuf buf) { ByteBufUtils.writeTag(buf, data); }
        @Override public void fromBytes(ByteBuf buf) {
            NBTTagCompound tag = ByteBufUtils.readTag(buf);
            if (tag != null) data = tag;
        }
    }

    public static final class Received implements IMessageHandler<Board, IMessage> {
        @Override public IMessage onMessage(Board m, MessageContext ctx) {
            client(m, ctx);
            return null;
        }

        @SideOnly(Side.CLIENT)
        private static void client(Board m, MessageContext ctx) {
            Minecraft mc = Minecraft.getMinecraft();
            mc.addScheduledTask(() -> {
                if (mc.getConnection() == ctx.netHandler && mc.world != null) read(m.data);
            });
        }
    }

    static void read(NBTTagCompound data) {
        forget();
        dimension = data.getInteger("Dim");
        NBTTagList list = data.getTagList("Units", 10);
        for (int i = 0; i < list.tagCount(); i++) {
            NBTTagCompound n = list.getCompoundTagAt(i);
            units.put(BlockPos.fromLong(n.getLong("Pos")), new Shown(n.getString("Key"), n.getBoolean("Auto")));
        }
        list = data.getTagList("Tracks", 10);
        for (int i = 0; i < list.tagCount(); i++) {
            Telemetry.Track t = Telemetry.Track.load(list.getCompoundTagAt(i));
            tracks.put(t.link.key(), t);
        }
    }

    /** What the unit at this place is showing in the world the client is in, or null. */
    static Shown unit(int dimension, BlockPos pos) { return dimension == TelemetryLink.dimension ? units.get(pos) : null; }

    static NBTTagCompound board(EntityPlayerMP p) {
        Telemetry net = Telemetry.get();
        Map<String, Telemetry.Track> named = new LinkedHashMap<>();
        NBTTagList near = new NBTTagList(), all = new NBTTagList();
        for (Telemetry.Unit u : net.units(p.dimension)) {
            if (u.link.kind == Telemetry.NONE || u.pos.distanceSqToCenter(p.posX, p.posY, p.posZ) >= RANGE * RANGE) continue;
            NBTTagCompound n = new NBTTagCompound();
            n.setLong("Pos", u.pos.toLong());
            n.setString("Key", u.link.key());
            n.setBoolean("Auto", u.auto());
            near.appendTag(n);
            named.put(u.link.key(), net.look(u.link));
        }
        boolean changed = false;
        for (ItemStack stack : p.inventory.mainInventory) changed |= note(stack, true, named);
        changed |= note(p.getHeldItemOffhand(), true, named) | note(worn(p), true, named) | note(p.inventory.getItemStack(), true, named);
        if (changed) p.inventory.markDirty();
        if (p.openContainer != p.inventoryContainer) for (Slot s : p.openContainer.inventorySlots) note(s.getStack(), false, named);
        for (Telemetry.Track t : named.values()) all.appendTag(t.save());
        NBTTagCompound data = new NBTTagCompound();
        data.setInteger("Dim", p.dimension);
        data.setTag("Units", near);
        data.setTag("Tracks", all);
        return data;
    }

    private static boolean note(ItemStack stack, boolean own, Map<String, Telemetry.Track> named) {
        if (!module(stack)) return false;
        boolean changed = own && refresh(stack);
        Telemetry.Link link = remembered(stack);
        if (link != null) named.put(link.key(), Telemetry.get().look(link));
        return changed;
    }

    static void sync(EntityPlayerMP p) {
        if (Telemetry.get() == null || channel == null) return;
        NBTTagCompound data = board(p);
        if (data.equals(sent.put(p.getUniqueID(), data))) return;
        Board m = new Board();
        m.data = data;
        channel.sendTo(m, p);
    }

    @SubscribeEvent public static void tick(TickEvent.ServerTickEvent e) {
        Telemetry net = Telemetry.get();
        MinecraftServer server = FMLCommonHandler.instance().getMinecraftServerInstance();
        if (e.phase != TickEvent.Phase.END || net == null || server == null || server.getTickCounter() % Telemetry.PACE != 0) return;
        if (server.getTickCounter() % 100 == 0) net.sweep();
        for (EntityPlayerMP p : server.getPlayerList().getPlayers()) sync(p);
    }

    @SubscribeEvent public static void left(PlayerEvent.PlayerLoggedOutEvent e) { sent.remove(e.player.getUniqueID()); }

    // ------------------------------------------------------------------ what a module remembers

    static boolean module(ItemStack stack) {
        return !stack.isEmpty() && stack.getItem() == GCItems.basicItem && stack.getItemDamage() == 19;
    }

    /** The target written on a module, or null. GC's own field, from before this mod, still counts. */
    static Telemetry.Link remembered(ItemStack stack) {
        NBTTagCompound n = module(stack) ? stack.getTagCompound() : null;
        if (n == null) return null;
        Telemetry.Link link = Telemetry.Link.load(n.getCompoundTag(MEMORY));
        if (link.kind != Telemetry.NONE) return link;
        return n.hasUniqueId("linkedUUID") ? new Telemetry.Link(Telemetry.ENTITY, n.getUniqueId("linkedUUID"), "") : null;
    }

    static void remember(ItemStack stack, Telemetry.Link link) {
        NBTTagCompound n = stack.getTagCompound();
        if (n == null) n = new NBTTagCompound();
        n.removeTag("linkedUUIDMost");
        n.removeTag("linkedUUIDLeast");
        for (String tie : TIES) n.removeTag(tie);
        if (link == null || link.kind == Telemetry.NONE) n.removeTag(MEMORY);
        else n.setTag(MEMORY, link.save());
        // Without a tag it stacks with new ones again.
        stack.setTagCompound(n.isEmpty() ? null : n);
    }

    /** Brings an older module up to date. True if that changed the item. */
    static boolean refresh(ItemStack stack) {
        Telemetry.Link link = remembered(stack);
        if (link == null) return false;
        Telemetry.Link better = Telemetry.lasting(link);
        if (better == link) return false;
        remember(stack, better);
        return true;
    }

    private static ItemStack worn(EntityPlayer p) {
        GCPlayerStats stats = GCPlayerStats.get(p);
        ItemStack stack = stats == null ? ItemStack.EMPTY : stats.getExtendedInventory().getStackInSlot(SLOT);
        return module(stack) ? stack : ItemStack.EMPTY;
    }

    /** Whether this person wears a module that GC tied to the unit, its old way of tracking someone. */
    static boolean tied(EntityPlayer p, Telemetry.Unit u) {
        NBTTagCompound n = worn(p).getTagCompound();
        return n != null && n.hasKey("teDim") && n.getInteger("teDim") == u.dimension
                && u.pos.equals(new BlockPos(n.getInteger("teCoordX"), n.getInteger("teCoordY"), n.getInteger("teCoordZ")));
    }

    // ------------------------------------------------------------------ by hand

    private static ITextComponent name(String title) {
        return title.startsWith("#") ? new TextComponentTranslation(title.substring(1)) : new TextComponentString(title);
    }

    private static void tell(EntityPlayer p, String before, String title, String after) {
        p.sendStatusMessage(new TextComponentString(before).appendSibling(name(title)).appendText(after), true);
    }

    private static boolean write(EntityPlayer p, ItemStack stack, Entity target) {
        if (!module(stack) || p.isSpectator() || target == null || target.isDead || !Telemetry.watchable(target)) return false;
        if (!(p instanceof EntityPlayerMP) || Telemetry.get() == null) return true;
        Telemetry.Link link = Telemetry.identify(target);
        remember(stack, link);
        p.inventory.markDirty();
        tell(p, "已绑定  ", target == p ? "你自己" : Telemetry.title(target), link.kind == Telemetry.PAD ? "  ·  飞走后等下一枚" : "");
        sync((EntityPlayerMP)p);
        return true;
    }

    /** A module in hand is pointing at the target. It must not also board it or open it. */
    @SubscribeEvent public static void target(PlayerInteractEvent.EntityInteract e) {
        if (!write(e.getEntityPlayer(), e.getItemStack(), e.getTarget())) return;
        e.setCancellationResult(EnumActionResult.SUCCESS);
        e.setCanceled(true);
    }

    /** GC writes a module by hitting something, animals and monsters included. Those are now simply hit. */
    @SubscribeEvent public static void target(AttackEntityEvent e) {
        EntityPlayer p = e.getEntityPlayer();
        ItemStack held = p.getHeldItemMainhand();
        if (!module(held) || e.getTarget() instanceof EntityPlayer) return;
        if (write(p, held, e.getTarget())) e.setCanceled(true);
    }

    @SubscribeEvent public static void air(PlayerInteractEvent.RightClickItem e) {
        EntityPlayer p = e.getEntityPlayer();
        ItemStack stack = e.getItemStack();
        if (!module(stack) || p.isSpectator()) return;
        // Sneaking with a new module is GC's shortcut for putting it on.
        if (p.isSneaking() && !stack.hasTagCompound()) return;
        e.setCancellationResult(EnumActionResult.SUCCESS);
        e.setCanceled(true);
        if (!(p instanceof EntityPlayerMP) || Telemetry.get() == null) return;
        Vec3d eye = p.getPositionEyes(1);
        RayTraceResult hit = p.world.rayTraceBlocks(eye, eye.add(p.getLookVec().scale(5)));
        if (hit != null && hit.typeOfHit == RayTraceResult.Type.BLOCK) return;
        Telemetry.Link link = remembered(stack);
        if (p.isSneaking()) {
            remember(stack, null);
            p.inventory.markDirty();
            tell(p, "频率模块已清空", "", "");
        } else if (link == null) write(p, stack, p);
        else {
            Telemetry.Track t = Telemetry.get().look(link);
            tell(p, "", t.reading.title.isEmpty() ? "目标" : t.reading.title, "  ·  " + t.reading.status
                    + (t.reading.percent < 0 ? "" : "  ·  " + t.reading.gauge + " " + t.reading.amount)
                    + (t.age.isEmpty() ? "" : "  ·  " + t.age));
        }
    }

    @SubscribeEvent public static void block(PlayerInteractEvent.RightClickBlock e) {
        EntityPlayer p = e.getEntityPlayer();
        if (e.getHand() != EnumHand.MAIN_HAND || p.isSpectator()
                || e.getUseBlock() == net.minecraftforge.fml.common.eventhandler.Event.Result.DENY) return;
        TileEntity tile = e.getWorld().getTileEntity(e.getPos());
        if (!(tile instanceof TileEntityTelemetry)) return;
        ItemStack held = e.getItemStack();
        if (p.isSneaking() && !module(held) && !(held.isEmpty() && p.getHeldItemOffhand().isEmpty())) return;
        Block block = e.getWorld().getBlockState(e.getPos()).getBlock();
        if (held.getItem() == GCItems.wrench || block instanceof BlockAdvanced
                && ((BlockAdvanced)block).isUsableWrench(p, held, e.getPos())) return;
        e.setCancellationResult(EnumActionResult.SUCCESS);
        e.setCanceled(true);
        if (!(p instanceof EntityPlayerMP) || Telemetry.get() == null) return;
        BlockPos pos = e.getPos();
        p.openGui(StationPreview.instance, TelemetryMenu.ID, p.world, pos.getX(), pos.getY(), pos.getZ());
    }

    // ------------------------------------------------------------------ what the client draws

    @SideOnly(Side.CLIENT)
    static String text(String title) { return title.startsWith("#") ? I18n.format(title.substring(1)) : title; }

    @SideOnly(Side.CLIENT)
    @SubscribeEvent public static void tooltip(ItemTooltipEvent e) {
        if (!module(e.getItemStack())) return;
        List<String> lines = e.getToolTip();
        Telemetry.Link link = remembered(e.getItemStack());
        if (link == null) {
            lines.add("§f还没有绑定");
            lines.add("§7右键火箭、车、采矿机或玩家来绑定");
            lines.add("§7对空右键绑定自己");
            return;
        }
        Telemetry.Track t = tracks.get(link.key());
        if (t == null) {
            lines.add("§f" + (link.title.isEmpty() ? "一个目标" : text(link.title)));
            return;
        }
        Telemetry.Reading r = t.reading;
        String title = r.title.isEmpty() ? "目标" : text(r.title);
        lines.add("§f" + title + "  " + (r.live ? "§6" : "§7") + r.status + (t.age.isEmpty() ? "" : "  §7" + t.age));
        if (r.percent >= 0) lines.add("§7" + r.gauge + "  §f" + r.amount);
        if (!r.place.isEmpty()) lines.add("§7" + (r.present ? "" : "最后在") + r.place);
    }

    /**
     * Ahead of GC's telemetry page. GC draws anything it has an entity for. A rover, an empty pad or an
     * absent target has none, and is painted in the station's own style instead.
     */
    @SideOnly(Side.CLIENT)
    public static boolean page(float w, float h, IScreenManager manager) {
        if (!(manager instanceof DrawGameScreen)) return false;
        TileEntity screen = ((DrawGameScreen)manager).driver;
        if (screen == null || screen.getWorld() == null) return false;
        TileEntityTelemetry tile = TileEntityTelemetry.getNearest(screen);
        Shown shown = tile == null ? null : unit(screen.getWorld().provider.getDimension(), tile.getPos());
        Telemetry.Track t = shown == null ? null : tracks.get(shown.key);
        if (t == null || t.link.kind != Telemetry.VEHICLE && t.reading.present && tile.clientClass != null) return false;
        DisplayArt.bind(t, w, h);
        StationDisplays.draw(w, h, .098F);
        return true;
    }
}
