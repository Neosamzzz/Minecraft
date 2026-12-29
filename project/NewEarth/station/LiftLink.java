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
        channel.registerMessage(SubmitServer.class, Submit.class, 3, Side.SERVER);
    }

    static void reset() {
        view = null;
        snapshot = null;
        reported = false;
    }

    @SubscribeEvent public static void disconnected(FMLNetworkEvent.ClientDisconnectionFromServerEvent event) {
        Minecraft.getMinecraft().addScheduledTask(LiftLink::reset);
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
        int accepted;
        @Override public void toBytes(ByteBuf b) {
            b.writeInt(accepted).writeBoolean(installed).writeBoolean(paused).writeInt(sites.size());
            for (LiftSite site : sites) writeSite(b, site);
            for (int n : bill.amounts) b.writeShort(n);
        }
        @Override public void fromBytes(ByteBuf b) {
            accepted = b.readInt();
            installed = b.readBoolean();
            paused = b.readBoolean();
            int count = b.readInt();
            if (count < 0 || count > (b.readableBytes() - bill.amounts.length * 2) / 13)
                throw new IllegalArgumentException("Invalid station ledger");
            for (int i = 0; i < count; i++) sites.add(readSite(b));
            for (int i = 0; i < bill.amounts.length; i++) bill.amounts[i] = b.readUnsignedShort();
        }
    }

    static void project(EntityPlayerMP player, java.util.List<LiftSite> sites, int[] amounts,
            boolean installed, boolean paused, int accepted) {
        Project message = new Project();
        message.sites.addAll(sites);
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

    public static final class Submit implements IMessage {
        BlockPos pos;
        int zone;
        @Override public void toBytes(ByteBuf b) { b.writeLong(pos.toLong()).writeByte(zone); }
        @Override public void fromBytes(ByteBuf b) { pos = BlockPos.fromLong(b.readLong()); zone = b.readByte(); }
    }

    static void submit(BlockPos pos, int zone) {
        Submit req = new Submit();
        req.pos = pos;
        req.zone = zone;
        channel.sendToServer(req);
    }

    public static final class SubmitServer implements IMessageHandler<Submit, IMessage> {
        @Override public IMessage onMessage(Submit request, MessageContext context) {
            EntityPlayerMP p = context.getServerHandler().player;
            p.getServerWorld().addScheduledTask(() -> {
                if (p.connection == context.getServerHandler() && p.connection.netManager.isChannelOpen())
                    StationProject.submit(p, request.pos, request.zone);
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
        if (crossing && !reported && mc.currentScreen == null
                && mc.world.provider.getDimension() == mc.player.dimension
                && mc.world.isBlockLoaded(new BlockPos(mc.player))
                && OrbitalLift.anchor(mc.world) != null
                && mc.world.getBlockState(OrbitalLift.anchor(mc.world).add(0, -1, 8)).isFullCube()) {
            reported = true;
            request(READY, mc.player);
        }
    }

    // GC normally looks at the block under the player's feet. The cabin floor is a
    // moving collision box, so it would otherwise switch to free flight on arrival.
    @SubscribeEvent public static void deck(ZeroGravityEvent.InFreefall e) {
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

    @SubscribeEvent public static void empty(PlayerInteractEvent.RightClickEmpty e) { press(e); }

    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public static void block(PlayerInteractEvent.RightClickBlock e) {
        if (e.getHand() != EnumHand.MAIN_HAND) return;
        if (!press(e)) {
            if ((e.getWorld().isRemote ? view == null : !StationPreview.running())
                    || !OrbitalLift.button(e.getWorld(), e.getPos())) return;
            if (e.getWorld().isRemote) request(CALL, e.getEntityPlayer());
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
                Minecraft.getMinecraft().displayGuiScreen(new GuiScreenBook(e.getEntityPlayer(), StationGuide.book(), false));
        }
        e.setCancellationResult(EnumActionResult.SUCCESS);
        e.setCanceled(true);
    }
}
