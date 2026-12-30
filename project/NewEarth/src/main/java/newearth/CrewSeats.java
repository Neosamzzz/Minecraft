package newearth;

import io.netty.buffer.ByteBuf;
import java.util.List;
import galaxyspace.core.prefab.entities.EntityMultiSeatRocket;
import micdoodle8.mods.galacticraft.api.prefab.entity.EntitySpaceshipBase;
import net.minecraft.entity.Entity;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.util.text.TextComponentTranslation;
import net.minecraftforge.fml.common.network.simpleimpl.*;

/**
 * Who sits in a multi-seat ship, and who flies it. GS meant only the pilot to steer and ignite, but
 * its client hook is no longer there and GC accepts these messages from anybody.
 */
public final class CrewSeats {
    /** Holding the button repeats the click every four ticks. */
    static final int CLICK = 10;
    /** GC mounts the one rider named in its status packet. No entity has this id, so it changes nobody. */
    static final int NOBODY = -2;

    private CrewSeats() { }

    /** GC sends the client's rotation back whenever the ship turned, from every seat. */
    public static boolean steers(EntityPlayer player, int ship) {
        return flies(player, player.world.getEntityByID(ship));
    }

    static boolean flies(Entity player, Entity ship) {
        return !(ship instanceof EntityMultiSeatRocket) || ((EntityMultiSeatRocket) ship).getDriver() == player;
    }

    /** @param type GC's EnumSimplePacket, checked before GC handles the message */
    public static boolean accepts(EntityPlayer player, Object type, List<Object> data) {
        switch (String.valueOf(type)) {
            case "S_IGNITE_ROCKET":
                if (flies(player, player.getRidingEntity())) return true;
                EntityMultiSeatRocket ship = (EntityMultiSeatRocket) player.getRidingEntity();
                if (ship.launchPhase == EntitySpaceshipBase.EnumLaunchPhase.UNIGNITED.ordinal() && ship.getDriver() != null)
                    player.sendStatusMessage(new TextComponentTranslation("newearth.crew.pilot", ship.getDriver().getDisplayName()), true);
                return false;
            case "S_UPDATE_SHIP_YAW":
            case "S_UPDATE_SHIP_PITCH":
                return flies(player, player.getRidingEntity());
            case "S_UPDATE_SHIP_MOTION_Y":
                return steers(player, (Integer) data.get(0));
            default:
                return true;
        }
    }

    /** The rider is the last whole number GC writes; its text, flag and coordinates follow. */
    static void leaveRiders(List<Object> status) {
        for (int i = status.size() - 1; i >= 0; i--) if (status.get(i) instanceof Integer) {
            status.set(i, NOBODY);
            return;
        }
    }

    /** Everybody aboard in seat order, for clients that missed a change. */
    public static class Crew implements IMessage {
        public int ship;
        public int[] riders;
        public Crew() { }
        Crew(Entity ship) {
            this.ship = ship.getEntityId();
            riders = ship.getPassengers().stream().mapToInt(Entity::getEntityId).toArray();
        }
        @Override public void fromBytes(ByteBuf buf) {
            ship = buf.readInt();
            riders = new int[buf.readUnsignedByte()];
            for (int i = 0; i < riders.length; i++) riders[i] = buf.readInt();
        }
        @Override public void toBytes(ByteBuf buf) {
            buf.writeInt(ship);
            buf.writeByte(riders.length);
            for (int rider : riders) buf.writeInt(rider);
        }
    }

    public static class CrewHandler implements IMessageHandler<Crew, IMessage> {
        @Override public IMessage onMessage(Crew message, MessageContext context) {
            JumpNetwork.client.seats(message);
            return null;
        }
    }
}
