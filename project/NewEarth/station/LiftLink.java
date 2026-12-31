package newearth.preview;

import io.netty.buffer.ByteBuf;
import micdoodle8.mods.galacticraft.api.event.ZeroGravityEvent;
import micdoodle8.mods.galacticraft.core.dimension.WorldProviderOverworldOrbit;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiScreenBook;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.entity.player.EntityPlayerMP;
import net.minecraft.util.EnumActionResult;
import net.minecraft.util.EnumHand;
import net.minecraft.util.math.BlockPos;
import net.minecraftforge.event.entity.player.PlayerInteractEvent;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.fml.common.eventhandler.EventPriority;
import net.minecraftforge.fml.common.eventhandler.SubscribeEvent;
import net.minecraftforge.fml.common.gameevent.TickEvent;
import net.minecraftforge.fml.common.network.FMLNetworkEvent;
import net.minecraftforge.fml.common.network.NetworkRegistry;
import net.minecraftforge.fml.common.network.simpleimpl.IMessage;
import net.minecraftforge.fml.common.network.simpleimpl.IMessageHandler;
import net.minecraftforge.fml.common.network.simpleimpl.MessageContext;
import net.minecraftforge.fml.common.network.simpleimpl.SimpleNetworkWrapper;
import net.minecraftforge.fml.relauncher.Side;

/** Clients report intent and completion of terrain loading, never a destination or a passenger list. */
@Mod.EventBusSubscriber(modid = StationPreview.ID)
public final class LiftLink {
    static final int PRESS = 1, CALL = 2, READY = 3;
    static State view;
    static Project snapshot;
    private static SimpleNetworkWrapper channel;
    private static boolean reported;

    static void install() {
        channel = NetworkRegistry.INSTANCE.newSimpleChannel("ne_preview_lift");
        channel.registerMessage(Receive.class, State.class, 0, Side.CLIENT);
        channel.registerMessage(Handle.class, Action.class, 1, Side.SERVER);
        channel.registerMessage(ProjectClient.class, Project.class, 2, Side.CLIENT);
        channel.registerMessage(SelectPage.class, Page.class, 3, Side.SERVER);
        channel.registerMessage(Dispatch.class, Move.class, 4, Side.SERVER);
        channel.registerMessage(Instruments.class, StationReadings.class, 5, Side.CLIENT);
        channel.registerMessage(TankClient.class, TankState.class, 6, Side.CLIENT);
        channel.registerMessage(RenameHandler.class, Rename.class, 7, Side.SERVER);
    }

    public static final class TankState implements IMessage {
        int window;
        net.minecraft.nbt.NBTTagCompound contents;
        @Override public void toBytes(ByteBuf buf) {
            buf.writeInt(window);
            net.minecraftforge.fml.common.network.ByteBufUtils.writeTag(buf, contents);
        }
        @Override public void fromBytes(ByteBuf buf) {
            window = buf.readInt();
            contents = net.minecraftforge.fml.common.network.ByteBufUtils.readTag(buf);
        }
    }

    static void tanks(EntityPlayerMP player, int window, FreightTanks tanks) {
        TankState message = new TankState();
        message.window = window;
        message.contents = tanks.save();
        channel.sendTo(message, player);
    }

    public static final class TankClient implements IMessageHandler<TankState, IMessage> {
        @Override public IMessage onMessage(TankState data, MessageContext ctx) {
            apply(data, ctx);
            return null;
        }
        @net.minecraftforge.fml.relauncher.SideOnly(Side.CLIENT)
        private static void apply(TankState data, MessageContext ctx) {
            Minecraft mc = Minecraft.getMinecraft();
            mc.addScheduledTask(() -> {
                if (mc.getConnection() != ctx.netHandler || mc.player == null || data.contents == null) return;
                net.minecraft.inventory.Container menu = mc.player.openContainer;
                if (menu instanceof FreightMenu && menu.windowId == data.window)
                    ((FreightMenu)menu).fluids.load(data.contents);
            });
        }
    }

    static void instruments(net.minecraft.world.WorldServer world) {
        if (world.getTotalWorldTime() % 10 != 0 || world.playerEntities.isEmpty()) return;
        StationReadings data = new StationReadings();
        data.sample(world);
        channel.sendToDimension(data, world.provider.getDimension());
    }

    public static final class Instruments implements IMessageHandler<StationReadings, IMessage> {
        @Override public IMessage onMessage(StationReadings data, MessageContext ctx) {
            apply(data, ctx);
            return null;
        }

        @net.minecraftforge.fml.relauncher.SideOnly(Side.CLIENT)
        private static void apply(StationReadings data, MessageContext ctx) {
            Minecraft mc = Minecraft.getMinecraft();
            mc.addScheduledTask(() -> {
                if (mc.getConnection() == ctx.netHandler && mc.world != null && StationAir.station(mc.world))
                    DisplayArt.apply(data);
            });
        }
    }

    static void reset() {
        view = null;
        snapshot = null;
        reported = false;
        TelemetryLink.forget();
    }

    @net.minecraftforge.fml.relauncher.SideOnly(net.minecraftforge.fml.relauncher.Side.CLIENT)
    @SubscribeEvent public static void disconnected(FMLNetworkEvent.ClientDisconnectionFromServerEvent event) {
        Minecraft.getMinecraft().addScheduledTask(() -> {
            reset();
            RouteProjection.stop();
            ChartProjection.forget();
            ChartProjection.replaced = false;
        });
    }

    private static void writeSite(ByteBuf buf, LiftSite site) {
        buf.writeInt(site.dimension).writeLong(site.centre.toLong()).writeByte(site.planet.ordinal());
    }

    private static LiftSite readSite(ByteBuf buf) {
        return new LiftSite(buf.readInt(), BlockPos.fromLong(buf.readLong()), OrbitSurface.values()[buf.readUnsignedByte()]);
    }

    public static final class Project implements IMessage {
        final java.util.List<LiftSite> sites = new java.util.ArrayList<>();
        final StationBill bill = new StationBill();
        boolean installed, paused;
        int accepted, target, countdown, sailing, reserve;
        String[] flights = new String[0];
        @Override public void toBytes(ByteBuf b) {
            b.writeInt(accepted).writeBoolean(installed).writeBoolean(paused).writeInt(sites.size());
            b.writeInt(target).writeInt(countdown).writeInt(sailing).writeInt(reserve);
            b.writeInt(flights.length);
            for (String flight : flights) net.minecraftforge.fml.common.network.ByteBufUtils.writeUTF8String(b, flight);
            for (LiftSite site : sites) writeSite(b, site);
            for (int n : bill.amounts) b.writeShort(n);
            for (LiftSite site : sites) {
                b.writeInt(site.number);
                net.minecraftforge.fml.common.network.ByteBufUtils.writeUTF8String(b, site.alias);
            }
        }
        @Override public void fromBytes(ByteBuf b) {
            accepted = b.readInt();
            installed = b.readBoolean();
            paused = b.readBoolean();
            int count = b.readInt();
            target = b.readInt();
            countdown = b.readInt();
            sailing = b.readInt();
            reserve = b.readInt();
            int n = b.readInt();
            if (n < 0 || n > b.readableBytes()) throw new IllegalArgumentException("Invalid flight list");
            flights = new String[n];
            for (int i = 0; i < n; i++) flights[i] = net.minecraftforge.fml.common.network.ByteBufUtils.readUTF8String(b);
            if (count < 0 || count > (b.readableBytes() - bill.amounts.length * 2) / 13)
                throw new IllegalArgumentException("Invalid station ledger");
            for (int i = 0; i < count; i++) sites.add(readSite(b));
            for (int i = 0; i < bill.amounts.length; i++) bill.amounts[i] = b.readUnsignedShort();
            if (b.isReadable()) for (LiftSite site : sites) {
                site.number = b.readInt();
                site.alias = net.minecraftforge.fml.common.network.ByteBufUtils.readUTF8String(b);
            }
        }
    }

    static void project(EntityPlayerMP player, java.util.List<LiftSite> sites, int[] amounts,
            boolean installed, boolean paused, int accepted, int target, int countdown, int sailing, int reserve, String[] flights) {
        Project message = new Project();
        message.flights = flights;
        message.sites.addAll(sites);
        message.target = target;
        message.countdown = countdown;
        message.sailing = sailing;
        message.reserve = reserve;
        message.accepted = accepted;
        message.installed = installed;
        message.paused = paused;
        System.arraycopy(amounts, 0, message.bill.amounts, 0, amounts.length);
        channel.sendTo(message, player);
    }

    public static final class ProjectClient implements IMessageHandler<Project, IMessage> {
        @Override public IMessage onMessage(Project next, MessageContext context) {
            Minecraft mc = Minecraft.getMinecraft();
            mc.addScheduledTask(() -> {
                if (mc.getConnection() == null || mc.getConnection() != context.netHandler) return;
                snapshot = next;
                if (mc.currentScreen instanceof BuildScreen)
                    ((BuildScreen)mc.currentScreen).updated(next.accepted);
            });
            return null;
        }
    }

    public static final class State implements IMessage {
        LiftSite site;
        int orbit, step, direction;
        boolean aboard, noGravity;

        boolean here(int dim) { return dim == (step >= OrbitalLift.CROSS ? orbit : site.dimension); }

        @Override public void toBytes(ByteBuf buf) {
            writeSite(buf, site);
            buf.writeInt(orbit).writeShort(step).writeByte(direction).writeBoolean(aboard).writeBoolean(noGravity);
        }
        @Override public void fromBytes(ByteBuf buf) {
            site = readSite(buf);
            orbit = buf.readInt();
            step = buf.readUnsignedShort();
            direction = buf.readByte();
            aboard = buf.readBoolean();
            noGravity = buf.readBoolean();
        }
    }

    static void send(EntityPlayerMP p, int orbit, LiftSite site, int step, int direction, boolean aboard) {
        State state = new State();
        state.orbit = orbit;
        state.site = site;
        state.step = step;
        state.direction = direction;
        state.aboard = aboard;
        state.noGravity = p.hasNoGravity();
        channel.sendTo(state, p);
    }

    public static final class Receive implements IMessageHandler<State, IMessage> {
        @Override public IMessage onMessage(State next, MessageContext context) {
            Minecraft mc = Minecraft.getMinecraft();
            mc.addScheduledTask(() -> {
                if (mc.getConnection() == null || mc.getConnection() != context.netHandler) return;
                // The last client constraint may run after vanilla's gravity metadata.
                // Release it with the server's saved value on this exact transition.
                if (view != null && view.aboard && !next.aboard && mc.player != null)
                    mc.player.setNoGravity(next.noGravity);
                view = next;
                if (StationPreview.SURVIVAL) StationOrbit.view = next.site.planet;
            });
            return null;
        }
    }

    public static final class Move implements IMessage {
        int dimension;
        BlockPos centre;
        boolean cancel;
        @Override public void toBytes(ByteBuf b) { b.writeInt(dimension).writeLong(centre.toLong()).writeBoolean(cancel); }
        @Override public void fromBytes(ByteBuf b) {
            dimension = b.readInt();
            centre = BlockPos.fromLong(b.readLong());
            cancel = b.readBoolean();
        }
    }

    static void dispatch(LiftSite site, boolean cancel) {
        Move move = new Move();
        move.dimension = site.dimension;
        move.centre = site.centre;
        move.cancel = cancel;
        channel.sendToServer(move);
    }

    public static final class Dispatch implements IMessageHandler<Move, IMessage> {
        @Override public IMessage onMessage(Move move, MessageContext context) {
            EntityPlayerMP p = context.getServerHandler().player;
            p.getServerWorld().addScheduledTask(() -> {
                if (p.connection == context.getServerHandler() && p.connection.netManager.isChannelOpen()
                        && StationAir.station(p.world))
                    StationProject.dispatch(p, StationOrbit.PANEL, move.dimension, move.centre, move.cancel);
            });
            return null;
        }
    }

    public static final class Rename implements IMessage {
        int window;
        String name;
        @Override public void toBytes(ByteBuf b) {
            b.writeInt(window);
            b.writeCharSequence(name, java.nio.charset.StandardCharsets.UTF_8);
        }
        @Override public void fromBytes(ByteBuf b) {
            window = b.readInt();
            if (b.readableBytes() <= LiftSite.MAX_NAME * 3)
                name = b.readCharSequence(b.readableBytes(), java.nio.charset.StandardCharsets.UTF_8).toString();
        }
    }

    static void rename(int window, String name) {
        Rename msg = new Rename();
        msg.window = window;
        msg.name = name;
        channel.sendToServer(msg);
    }

    public static final class RenameHandler implements IMessageHandler<Rename, IMessage> {
        @Override public IMessage onMessage(Rename msg, MessageContext ctx) {
            EntityPlayerMP player = ctx.getServerHandler().player;
            if (msg.name != null) player.getServerWorld().addScheduledTask(() -> {
                if (player.connection == ctx.getServerHandler() && player.connection.netManager.isChannelOpen())
                    StationProject.rename(player, msg.window, msg.name);
            });
            return null;
        }
    }

    public static final class Page implements IMessage {
        BlockPos target;
        int page, dimension;
        @Override public void toBytes(ByteBuf b) { b.writeInt(dimension).writeLong(target.toLong()).writeInt(page); }
        @Override public void fromBytes(ByteBuf b) {
            dimension = b.readInt();
            target = BlockPos.fromLong(b.readLong());
            page = b.readInt();
        }
    }

    static void page(int dimension, BlockPos target, int page) {
        Page request = new Page();
        request.dimension = dimension;
        request.target = target;
        request.page = page;
        channel.sendToServer(request);
    }

    public static final class SelectPage implements IMessageHandler<Page, IMessage> {
        @Override public IMessage onMessage(Page message, MessageContext context) {
            EntityPlayerMP p = context.getServerHandler().player;
            p.getServerWorld().addScheduledTask(() -> {
                if (p.connection == context.getServerHandler() && p.connection.netManager.isChannelOpen()
                        && p.dimension == message.dimension && p.isEntityAlive() && !p.isSpectator())
                    StationDisplays.select(p, message.target, message.page);
            });
            return null;
        }
    }

    public static final class Action implements IMessage {
        int action, from;
        @Override public void toBytes(ByteBuf buf) { buf.writeByte(action).writeInt(from); }
        @Override public void fromBytes(ByteBuf buf) { action = buf.readByte(); from = buf.readInt(); }
    }

    private static void request(int action, EntityPlayer p) {
        Action message = new Action();
        message.action = action;
        message.from = p.dimension;
        channel.sendToServer(message);
    }

    public static final class Handle implements IMessageHandler<Action, IMessage> {
        @Override public IMessage onMessage(Action message, MessageContext context) {
            EntityPlayerMP p = context.getServerHandler().player;
            p.getServerWorld().addScheduledTask(() -> {
                if (p.connection == context.getServerHandler() && p.connection.netManager.isChannelOpen())
                    OrbitalLift.request(p, message.action, message.from);
            });
            return null;
        }
    }

    @net.minecraftforge.fml.relauncher.SideOnly(net.minecraftforge.fml.relauncher.Side.CLIENT)
    @SubscribeEvent public static void client(TickEvent.ClientTickEvent event) {
        if (event.phase != TickEvent.Phase.END || view == null) return;
        Minecraft mc = Minecraft.getMinecraft();
        if (mc.world == null || mc.player == null) return;
        // GC applies space inertia after the movement update. Give the moving
        // deck traction on key release without changing flight elsewhere.
        if (mc.player.dimension == view.orbit && view.here(view.orbit)
                && (view.aboard || view.direction == 0 && OrbitalLift.inside(mc.player)
                    && Math.abs(mc.player.posY - OrbitalLift.O) < .015 && !mc.player.capabilities.isFlying)
                && mc.player.movementInput.moveForward == 0 && mc.player.movementInput.moveStrafe == 0) {
            mc.player.motionX *= .55;
            mc.player.motionZ *= .55;
        }
        if (!view.aboard || !view.here(mc.player.dimension)) {
            reported = false;
            return;
        }
        OrbitalLift.constrain(mc.player, view.step);
        boolean crossing = view.step == (view.direction > 0 ? OrbitalLift.CROSS : OrbitalLift.CROSS - 1);
        if (!crossing) reported = false;
        // Another player may be refitting the hall after departure. Wait for destination chunks,
        // not for a particular floor block to reappear underneath a moving car.
        if (!crossing || reported || mc.currentScreen instanceof net.minecraft.client.gui.GuiDownloadTerrain
                || mc.currentScreen instanceof micdoodle8.mods.galacticraft.core.client.gui.screen.GuiTeleporting
                || mc.world.provider.getDimension() != mc.player.dimension) return;
        BlockPos at = OrbitalLift.anchor(mc.world);
        if (at != null && mc.world.isAreaLoaded(at, 9)) {
            reported = true;
            request(READY, mc.player);
        }
    }

    // GC normally looks at the block under the player's feet. The cabin floor is a
    // moving collision box, so it would otherwise switch to free flight on arrival.
    @net.minecraftforge.fml.relauncher.SideOnly(net.minecraftforge.fml.relauncher.Side.CLIENT)
    @SubscribeEvent public static void deck(ZeroGravityEvent.InFreefall e) {
        if (e.getEntity().getRidingEntity() instanceof newearth.scout.Rover && StationAir.station(e.getEntity().world)) {
            e.setCanceled(true);
            return;
        }
        if (view == null || !e.getEntity().world.isRemote || e.getEntity().dimension != view.orbit
                || !view.here(view.orbit) || e.getEntity() != Minecraft.getMinecraft().player) return;
        EntityPlayer p = (EntityPlayer) e.getEntity();
        if (view.aboard) {
            e.setCanceled(true);
        } else if (view.direction == 0 && !p.capabilities.isFlying && p.motionY <= 0
                && Math.abs(p.posY - OrbitalLift.O) < .015 && Math.hypot(p.posX - .5, p.posZ - .5) < 5.6) {
            // GC's normal solid-block path also sets this. Cancelling its air
            // test alone leaves the passenger sliding with in-air friction.
            p.onGround = true;
            e.setCanceled(true);
        }
    }

    @net.minecraftforge.fml.relauncher.SideOnly(net.minecraftforge.fml.relauncher.Side.CLIENT)
    private static void openGuide(EntityPlayer player) {
        Minecraft.getMinecraft().displayGuiScreen(new GuiScreenBook(player, StationGuide.book(), false));
    }

    private static boolean press(PlayerInteractEvent e) {
        if (e.getHand() != EnumHand.MAIN_HAND) return false;
        // Vanilla sends the use-item packet before Forge invokes the client hook.
        // Also consume it on the server so a written guide cannot reopen over the ride.
        if (!e.getWorld().isRemote)
            return OrbitalLift.operating(e.getEntityPlayer(), StationGuide.held(e.getItemStack()));
        if (view == null || !LiftPanel.focused()) return false;
        request(PRESS, e.getEntityPlayer());
        return true;
    }

    @net.minecraftforge.fml.relauncher.SideOnly(net.minecraftforge.fml.relauncher.Side.CLIENT)
    @SubscribeEvent public static void empty(PlayerInteractEvent.RightClickEmpty e) { press(e); }

    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public static void block(PlayerInteractEvent.RightClickBlock e) {
        if (!press(e)) {
            if (!StationPreview.running() || !OrbitalLift.callScreen(e.getWorld(), e.getPos())) return;
            if (e.getWorld().isRemote && e.getHand() == EnumHand.MAIN_HAND
                    && OrbitalLift.button(e.getWorld(), e.getPos())) request(CALL, e.getEntityPlayer());
        }
        e.setCancellationResult(EnumActionResult.SUCCESS);
        e.setCanceled(true);
    }

    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public static void held(PlayerInteractEvent.RightClickItem e) {
        if (!press(e)) {
            if (!StationPreview.running() || !StationGuide.held(e.getItemStack())) return;
            // Open this build's directory even for an old guide. The original book,
            // inventory and saved NBT are untouched. Links only apply in the station.
            if (e.getWorld().isRemote && (view == null || !view.aboard)
                    && e.getWorld().provider instanceof WorldProviderOverworldOrbit)
                openGuide(e.getEntityPlayer());
        }
        e.setCancellationResult(EnumActionResult.SUCCESS);
        e.setCanceled(true);
    }
}
