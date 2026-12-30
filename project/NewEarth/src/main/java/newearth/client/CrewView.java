package newearth.client;

import java.util.ArrayList;
import java.util.List;
import net.minecraft.client.Minecraft;
import net.minecraft.entity.Entity;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraftforge.client.event.RenderPlayerEvent;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.fml.common.eventhandler.SubscribeEvent;
import net.minecraftforge.fml.common.gameevent.TickEvent;
import net.minecraftforge.fml.relauncher.Side;
import newearth.CrewSeats;
import newearth.EntityTier9Rocket;

/** The crew of a tier 9 or 10 ship as this client sees it. */
@Mod.EventBusSubscriber(modid = "newearth", value = Side.CLIENT)
public final class CrewView {
    /** GC asks a ship for one pivot, without saying whose body it is about to tilt. */
    private static EntityPlayer drawn;

    private CrewView() { }

    @SubscribeEvent public static void frame(TickEvent.RenderTickEvent event) { drawn = null; }
    @SubscribeEvent public static void before(RenderPlayerEvent.Pre event) { drawn = event.getEntityPlayer(); }
    @SubscribeEvent public static void after(RenderPlayerEvent.Post event) { drawn = null; }

    public static boolean pilot(EntityTier9Rocket ship) { return ship.getDriver() == Minecraft.getMinecraft().player; }

    /** The hull tilts about its base, so a body or camera tilts about a point its own seat height below. */
    public static float pivot(EntityTier9Rocket ship) {
        return pivot(ship, drawn == null ? Minecraft.getMinecraft().player : drawn);
    }

    public static float pivot(EntityTier9Rocket ship, Entity rider) {
        return (float) ship.getMountedYOffset(ship.isPassenger(rider) ? rider : ship.getDriver());
    }

    static void seats(CrewSeats.Crew message) {
        Minecraft mc = Minecraft.getMinecraft();
        Entity ship = mc.world == null ? null : mc.world.getEntityByID(message.ship);
        if (!(ship instanceof EntityTier9Rocket)) return;
        List<Entity> crew = new ArrayList<>();
        for (int id : message.riders) {
            Entity rider = mc.world.getEntityByID(id);
            if (rider != null) crew.add(rider);
        }
        if (ship.getPassengers().equals(crew)) return;
        ship.removePassengers();
        for (Entity rider : crew) rider.startRiding(ship, true);
    }
}
