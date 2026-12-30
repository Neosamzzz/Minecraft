package newearth;

import io.netty.buffer.ByteBuf;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import galaxyspace.core.network.trackers.MultiSeatRocketDriverTracker;
import micdoodle8.mods.galacticraft.core.wrappers.ScheduledDimensionChange;
import net.minecraft.entity.Entity;
import net.minecraft.entity.player.EntityPlayerMP;
import net.minecraft.server.MinecraftServer;
import net.minecraftforge.fml.common.FMLCommonHandler;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.fml.common.SidedProxy;
import net.minecraftforge.fml.common.eventhandler.SubscribeEvent;
import net.minecraftforge.fml.common.gameevent.PlayerEvent;
import net.minecraftforge.fml.common.gameevent.TickEvent;
import net.minecraftforge.fml.common.network.NetworkRegistry;
import net.minecraftforge.fml.common.network.simpleimpl.*;
import net.minecraftforge.fml.relauncher.Side;
import newearth.dimension.ArrivalSession;
import newearth.dimension.EndDimension;

/** Starts one jump at one moment for everybody aboard a tier 9 or 10 ship. The transfer itself stays with GC and GS. */
@Mod.EventBusSubscriber(modid = "newearth")
public final class JumpNetwork {
    private static final SimpleNetworkWrapper CHANNEL = NetworkRegistry.INSTANCE.newSimpleChannel("newearth_jump");
    @SidedProxy(modId = "newearth", clientSide = "newearth.client.WarpTravel", serverSide = "newearth.JumpNetwork$ClientBridge")
    public static ClientBridge client;

    public static class ClientBridge {
        /** @param received System.nanoTime() when the message came in, before the game thread was free to handle it */
        public void receive(Jump jump, long received) { }
        public void seats(CrewSeats.Crew crew) { }
    }

    private static final CrewFlights FLIGHTS = new CrewFlights(new CrewFlights.Port() {
        @Override public Integer dimension(UUID id) {
            EntityPlayerMP player = player(id);
            return player == null ? null : player.dimension;
        }
        @Override public void start(UUID id, CrewFlights.Flight flight) {
            EntityPlayerMP player = player(id);
            // The message needs half a round trip, so it arrives that long after the start.
            if (player != null) CHANNEL.sendTo(new Jump(flight, flight.tier, Math.max(0, Math.min(500, player.ping / 2))), player);
        }
        @Override public void cancel(UUID id, CrewFlights.Flight flight) {
            EntityPlayerMP player = player(id);
            if (player != null) CHANNEL.sendTo(new Jump(flight, 0, 0), player);
            if (EndDimension.isDestinationId(flight.target)) ArrivalSession.leave(server().getWorld(flight.target), id);
        }
    });

    static final String WAITING = "DRIVER_PASSENGERS_TRACKED";

    private JumpNetwork() { }

    static void init() {
        CHANNEL.registerMessage(JumpHandler.class, Jump.class, 0, Side.CLIENT);
        CHANNEL.registerMessage(CrewSeats.CrewHandler.class, CrewSeats.Crew.class, 1, Side.CLIENT);
    }
    static void seats(EntityTier9Rocket ship) { CHANNEL.sendToAllTracking(new CrewSeats.Crew(ship), ship); }

    private static MinecraftServer server() { return FMLCommonHandler.instance().getMinecraftServerInstance(); }
    private static EntityPlayerMP player(UUID id) { return server().getPlayerList().getPlayerByUUID(id); }

    static List<UUID> players(List<? extends Entity> crew) {
        List<UUID> result = new ArrayList<>();
        for (Entity member : crew) if (member instanceof EntityPlayerMP) result.add(member.getUniqueID());
        return result;
    }

    /** Call this before the crew leaves its seats for the star map. */
    static void board(EntityTier9Rocket ship) {
        if (ship.getDriver() instanceof EntityPlayerMP)
            FLIGHTS.board(ship.getDriver().getUniqueID(), players(ship.getPassengers()), ship.getRocketTier(), ship.world.provider.getDimension());
    }

    /** Called by GC when a star map choice reaches the server, before the destination loads. */
    public static void scheduled(ScheduledDimensionChange change) {
        EntityPlayerMP pilot = change.getPlayer();
        int target = change.getDimensionId();
        CrewFlights.Flight flight = FLIGHTS.depart(pilot.getUniqueID(), target, PlanetHooks.allowTransfer(pilot, target, null));
        // The passengers follow a few ticks behind the pilot. They still share one arrival.
        if (flight != null && EndDimension.isDestinationId(target) && server().getWorld(target) != null)
            ArrivalSession.prepareCrew(server().getWorld(target), flight.crew);
    }

    public static boolean travelling(UUID player) { return FLIGHTS.travelling(player); }
    static void clear() {
        FLIGHTS.clear();
        waiting().clear();
    }

    /** The passengers GS sends after each pilot. */
    @SuppressWarnings("unchecked")
    private static Map<EntityPlayerMP, ArrayList<EntityPlayerMP>> waiting() {
        return net.minecraftforge.fml.common.ObfuscationReflectionHelper.getPrivateValue(
                MultiSeatRocketDriverTracker.class, MultiSeatRocketDriverTracker.get(), WAITING);
    }

    @SubscribeEvent public static void tick(TickEvent.ServerTickEvent event) {
        if (event.phase == TickEvent.Phase.END) FLIGHTS.tick();
    }
    @SubscribeEvent public static void logout(PlayerEvent.PlayerLoggedOutEvent event) {
        FLIGHTS.left(event.player.getUniqueID());
        CrewFlights.dropped(waiting(), event.player.getUniqueID(), Entity::getUniqueID);
    }
    /** GC reopens the star map for a returning pilot. The passengers are still waiting for that choice. */
    @SubscribeEvent public static void login(PlayerEvent.PlayerLoggedInEvent event) {
        if (event.player instanceof EntityPlayerMP)
            CrewFlights.returned(waiting(), (EntityPlayerMP) event.player, Entity::getUniqueID);
    }

    public static class Jump implements IMessage {
        public long id;
        /** Zero cancels the flight. */
        public int tier;
        public int origin, target, late;
        public Jump() { }
        Jump(CrewFlights.Flight flight, int tier, int late) {
            id = flight.id;
            origin = flight.origin;
            target = flight.target;
            this.tier = tier;
            this.late = late;
        }
        @Override public void fromBytes(ByteBuf buf) {
            id = buf.readLong();
            tier = buf.readUnsignedByte();
            origin = buf.readInt();
            target = buf.readInt();
            late = buf.readUnsignedShort();
        }
        @Override public void toBytes(ByteBuf buf) {
            buf.writeLong(id);
            buf.writeByte(tier);
            buf.writeInt(origin);
            buf.writeInt(target);
            buf.writeShort(late);
        }
    }

    public static class JumpHandler implements IMessageHandler<Jump, IMessage> {
        @Override public IMessage onMessage(Jump message, MessageContext context) {
            client.receive(message, System.nanoTime());
            return null;
        }
    }
}
