package newearth.scout;

import java.util.ArrayList;
import java.util.List;
import micdoodle8.mods.galacticraft.api.vector.Vector3;
import micdoodle8.mods.galacticraft.api.world.IOrbitDimension;
import micdoodle8.mods.galacticraft.core.entities.player.GCPlayerStats;
import micdoodle8.mods.galacticraft.core.util.WorldUtil;
import net.minecraft.entity.Entity;
import net.minecraft.entity.player.EntityPlayerMP;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.nbt.NBTTagDouble;
import net.minecraft.nbt.NBTTagList;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.MathHelper;
import net.minecraft.world.World;
import net.minecraft.world.WorldProvider;
import net.minecraft.world.WorldServer;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.fml.common.eventhandler.EventPriority;
import net.minecraftforge.fml.common.eventhandler.SubscribeEvent;
import net.minecraftforge.fml.common.gameevent.TickEvent;
import newearth.NewEarth;

/**
 * Brings a car that drops out of orbit down in one piece.
 * GC sends every falling entity on its own from one stale list, which parts the riders
 * from the car and can send the same car twice. This runs first and leaves it nothing to send.
 */
@Mod.EventBusSubscriber(modid=NewEarth.MOD_ID)
public final class OrbitReturn {
    public interface Route { boolean handle(WorldServer world); }
    public static Route route;
    public static java.util.function.Consumer<Rover> recovered;

    // GC and the first movement packet after a dimension change can both restore sneak.
    // On a flying craft Shift is a descent request, never an EVA command.
    @SubscribeEvent(priority=EventPriority.HIGHEST)
    public static void descent(net.minecraftforge.event.entity.EntityMountEvent event){
        if(!event.isDismounting()||!(event.getEntityBeingMounted() instanceof Rover))return;
        Rover car=(Rover)event.getEntityBeingMounted();
        Entity rider=event.getEntityMounting();
        if(car.isDead||!car.airborne()||!rider.isEntityAlive()||!rider.isSneaking())return;
        if(rider instanceof EntityPlayerMP&&!((EntityPlayerMP)rider).connection.netManager.isChannelOpen())return;
        event.setCanceled(true);
    }
    private static final int REACH=7, HOVER=40;

    @SubscribeEvent(priority=EventPriority.HIGHEST)
    public static void tick(TickEvent.WorldTickEvent event){
        if(event.phase!=TickEvent.Phase.START||!(event.world instanceof WorldServer))return;
        if(route!=null && route.handle((WorldServer)event.world))return;
        if(!(event.world.provider instanceof IOrbitDimension))return;
        WorldServer orbit=(WorldServer)event.world;
        int floor=((IOrbitDimension)orbit.provider).getYCoordToTeleportToPlanet();
        List<Rover> falling=new ArrayList<>();
        for(Entity e:orbit.loadedEntityList)if(e instanceof Rover&&!e.isDead&&below((Rover)e,floor))falling.add((Rover)e);
        if(falling.isEmpty())return;
        WorldServer planet=planet(orbit);
        if(planet!=null)for(Rover car:falling)land(car,orbit,planet);
    }

    /** A rider can cross the line before the car does. */
    static boolean below(Rover car,int floor){
        if(car.posY<=floor)return true;
        for(Entity e:car.getPassengers())if(e.posY<=floor)return true;
        return false;
    }

    /** Run before either world's entity update, outside the vehicle tick. */
    public static Rover fly(Rover car,WorldServer target,double x,double y,double z,boolean up,
                            BlockPos sourceBridge,BlockPos targetBridge){
        WorldServer from=(WorldServer)car.world;
        if(car.isDead||from==target||target.getEntityFromUuid(car.getUniqueID())!=null)return null;
        List<EntityPlayerMP> crew=new ArrayList<>();
        for(Entity e:car.getPassengers()){
            if(!(e instanceof EntityPlayerMP)||!e.isEntityAlive()||e.world!=from||car.seat(e)<0)return null;
            EntityPlayerMP player=(EntityPlayerMP)e;
            if(player.connection==null||!player.connection.netManager.isChannelOpen()
                    ||!net.minecraftforge.common.ForgeHooks.onTravelToDimension(player,target.provider.getDimension()))return null;
            crew.add(player);
        }
        crew.sort(java.util.Comparator.comparingInt(car::seat));
        for(EntityPlayerMP player:crew)player.closeScreen();
        Rover next=copy(car,target,x,y,z);
        next.transferDelay=40;
        next.motionX=MathHelper.clamp(car.motionX,-.25,.25);
        next.motionZ=MathHelper.clamp(car.motionZ,-.25,.25);
        next.motionY=up?.15:-.12;
        next.forceSpawn=true;
        if(!target.spawnEntity(next))return null;
        for(EntityPlayerMP p:crew)p.setSneaking(false);
        car.removePassengers();
        if(car.isBeingRidden()){
            target.removeEntityDangerously(next);
            for(EntityPlayerMP p:crew)if(!p.isRiding())rescue(p,sourceBridge);
            return null;
        }
        // The real dimension change may still be vetoed after preflight. Keep
        // the original craft until the first rider actually crosses.
        for(EntityPlayerMP p:crew){
            float yaw=p.rotationYaw,pitch=p.rotationPitch;
            if(p.connection.netManager.isChannelOpen())
                p.changeDimension(target.provider.getDimension(),(world,e,a)->e.setPositionAndRotation(x,y,z,yaw,pitch));
            if(p.world!=target){
                if(!car.isDead){
                    target.removeEntityDangerously(next);
                    for(EntityPlayerMP rider:crew){
                        if(!rider.connection.netManager.isChannelOpen() || !rider.startRiding(car,true))
                            rescue(rider,sourceBridge);
                        else car.updatePassenger(rider);
                    }
                    return null;
                }
                rescue(p,sourceBridge);
                continue;
            }
            if(!car.isDead)from.removeEntityDangerously(car);
            p.connection.setPlayerLocation(x,y,z,yaw,pitch);
            p.sendPlayerAbilities();
            p.fallDistance=0;
            if(p.connection.netManager.isChannelOpen() && p.startRiding(next,true))next.updatePassenger(p);
            else rescue(p,targetBridge);
        }
        if(crew.isEmpty())from.removeEntityDangerously(car);
        return next;
    }

    private static void rescue(EntityPlayerMP p,BlockPos bridge){
        p.motionX=p.motionY=p.motionZ=0;
        p.fallDistance=0;
        p.connection.setPlayerLocation(bridge.getX()+.5,bridge.getY(),bridge.getZ()+.5,p.rotationYaw,p.rotationPitch);
    }

    private static WorldServer planet(WorldServer orbit){
        IOrbitDimension station=(IOrbitDimension)orbit.provider;
        int id=station.getPlanetIdToOrbit();
        if(id==Integer.MIN_VALUE){
            WorldProvider body=WorldUtil.getProviderForNameServer(station.getPlanetToOrbit());
            if(body==null)return null;
            id=body.getDimension();
        }
        return orbit.getMinecraftServer().getWorld(id);
    }

    static void land(Rover car,WorldServer orbit,WorldServer planet){
        List<EntityPlayerMP> riders=new ArrayList<>();
        for(Entity e:car.getPassengers())if(e instanceof EntityPlayerMP&&e.isEntityAlive())riders.add((EntityPlayerMP)e);
        double x=car.posX,z=car.posZ;
        if(!riders.isEmpty()){
            // The place this player last took off from, as GC does for a fall on foot.
            GCPlayerStats stats=GCPlayerStats.get(riders.get(0));
            x=stats.getCoordsTeleportedFromX();z=stats.getCoordsTeleportedFromZ();
        }
        int top=surface(planet,MathHelper.floor(x),MathHelper.floor(z));
        double y=Math.min(car.expanded()&&!riders.isEmpty()?top+HOVER:top+1,planet.getHeight()-16);
        // An open trunk returns the stack on the cursor before the cargo is copied.
        for(EntityPlayerMP p:riders)p.closeScreen();
        Rover copy=copy(car,planet,x,Math.max(y,top+1),z);
        // A car split by an older version may already have left its twin down there.
        if(planet.getEntityFromUuid(copy.getUniqueID())!=null)copy.setUniqueId(MathHelper.getRandomUUID(planet.rand));
        copy.forceSpawn=true;
        if(!planet.spawnEntity(copy))return;
        car.removePassengers();
        orbit.removeEntityDangerously(car);
        for(EntityPlayerMP p:riders){
            WorldUtil.teleportEntitySimple(planet,planet.provider.getDimension(),p,new Vector3(copy.posX,copy.posY,copy.posZ));
            p.sendPlayerAbilities();
            p.startRiding(copy,true);
        }
    }

    /** The same car in another world: cargo, charge, form and reserved seats, at rest. */
    static Rover copy(Rover car,World world,double x,double y,double z){
        NBTTagCompound saved=car.writeToNBT(new NBTTagCompound());
        saved.removeTag("Passengers");
        saved.setTag("Pos",vector(x,y,z));
        saved.setTag("Motion",vector(0,0,0));
        saved.setInteger("Dimension",world.provider.getDimension());
        saved.setFloat("FallDistance",0);
        saved.setBoolean("OnGround",false);
        saved.setBoolean("FlightParked",false);
        Rover copy=new Rover(world);
        copy.readFromNBT(saved);
        return copy;
    }
    private static NBTTagList vector(double x,double y,double z){
        NBTTagList list=new NBTTagList();
        list.appendTag(new NBTTagDouble(x));list.appendTag(new NBTTagDouble(y));list.appendTag(new NBTTagDouble(z));
        return list;
    }

    /** Highest surface under the widest wings, with the chunks loaded first. */
    private static int surface(WorldServer world,int x,int z){
        int top=0;
        for(int i=x-REACH;i<=x+REACH;i++)for(int k=z-REACH;k<=z+REACH;k++){
            world.getChunk(i>>4,k>>4);
            top=Math.max(top,world.getHeight(i,k));
        }
        return top;
    }
}
