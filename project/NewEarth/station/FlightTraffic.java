package newearth.preview;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;
import micdoodle8.mods.galacticraft.api.world.IOrbitDimension;
import net.minecraft.entity.Entity;
import net.minecraft.entity.player.EntityPlayerMP;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.nbt.NBTTagList;
import net.minecraft.util.math.AxisAlignedBB;
import net.minecraft.util.math.BlockPos;
import net.minecraft.world.WorldServer;
import newearth.scout.OrbitReturn;
import newearth.scout.Rover;

/** Only the docked surface and the shared GC orbit participate in this route. */
final class FlightTraffic {
    private final Map<UUID, BlockPos> outside = new LinkedHashMap<>();
    private final Map<UUID, String> pilots = new LinkedHashMap<>();
    private final Runnable dirty;

    FlightTraffic(Runnable dirty) { this.dirty = dirty; }

    NBTTagList save() {
        NBTTagList list = new NBTTagList();
        outside.forEach((id, pos) -> {
            NBTTagCompound entry = new NBTTagCompound();
            entry.setUniqueId("Vehicle", id);
            entry.setLong("Position", pos.toLong());
            entry.setString("Pilot", pilots.get(id));
            list.appendTag(entry);
        });
        return list;
    }

    void load(NBTTagList list) {
        outside.clear();
        pilots.clear();
        for (int i = 0; i < list.tagCount(); i++) {
            NBTTagCompound entry = list.getCompoundTagAt(i);
            UUID id = entry.getUniqueId("Vehicle");
            outside.put(id, BlockPos.fromLong(entry.getLong("Position")));
            pilots.put(id, entry.getString("Pilot"));
        }
    }

    String[] flights() {
        ArrayList<String> lines = new ArrayList<>();
        outside.forEach((id, pos) -> lines.add(pilots.get(id) + "  " + pos.getX() + " / " + pos.getY() + " / " + pos.getZ()));
        return lines.toArray(new String[0]);
    }

    private void track(Rover car) {
        UUID id = car.getUniqueID();
        if (car.isDead || !car.airborne()) {
            if (outside.remove(id) != null) {
                pilots.remove(id);
                dirty.run();
            }
            return;
        }
        BlockPos pos = car.getPosition();
        String name = car.getEntityData().getString("LastPilot");
        if (name.isEmpty()) name = "无人";
        if (!outside.containsKey(id) || car.ticksExisted % 20 == 0) {
            String old = pilots.put(id, name);
            if (!pos.equals(outside.put(id, pos)) || !name.equals(old)) dirty.run();
        }
    }

    boolean blocked(WorldServer world) {
        if (world == null) return !outside.isEmpty();
        for (Entity e : world.loadedEntityList) if (e instanceof Rover) track((Rover)e);
        // A craft can be packed or destroyed between two world ticks. Retain
        // unloaded flights, but discard stale entries in fully loaded chunks.
        for (UUID id : new ArrayList<>(outside.keySet())) {
            BlockPos pos = outside.get(id);
            if (world.getEntityFromUuid(id) == null && world.isAreaLoaded(pos, 32)) {
                outside.remove(id);
                pilots.remove(id);
                dirty.run();
            }
        }
        return !outside.isEmpty();
    }

    private static boolean safeBridge(WorldServer world, BlockPos origin) {
        BlockPos feet = origin.add(0, 0, 8);
        AxisAlignedBB room = new AxisAlignedBB(feet).expand(0, 1, 0);
        return world.getWorldBorder().contains(feet) && OrbitalLift.supported(world, origin)
                && world.getCollisionBoxes(null, room).isEmpty() && !world.containsAnyLiquid(room);
    }

    boolean tick(WorldServer world, LiftSite site, int orbit, boolean closed) {
        int dim = world.provider.getDimension();
        boolean up = dim == site.dimension;
        if (!up && (dim != orbit || !(world.provider instanceof IOrbitDimension))) return false;
        int floor = up ? 0 : ((IOrbitDimension)world.provider).getYCoordToTeleportToPlanet();
        ArrayList<Rover> transfer = new ArrayList<>();
        if (up) {
            if (closed) return false;
            for (net.minecraft.entity.player.EntityPlayer p : world.playerEntities) {
                if (!(p.getRidingEntity() instanceof Rover)) continue;
                Rover car = (Rover)p.getRidingEntity();
                if (car.seat(p) == 0 && car.posY >= world.getHeight() - 12 && car.ascending()
                        && car.transferDelay == 0 && !car.isDead) transfer.add(car);
            }
        } else {
            for (Entity e : world.loadedEntityList) {
                if (!(e instanceof Rover)) continue;
                Rover car = (Rover)e;
                track(car);
                if (car.isDead) continue;
                if (car.posY > floor + 10) continue;
                if (closed || car.transferDelay > 0) {
                    if (car.posY < floor + 6) car.holdAbove(floor);
                } else if (car.posY <= floor + 5 || car.descending()) transfer.add(car);
            }
        }
        for (Rover car : transfer) {
            WorldServer dest = world.getMinecraftServer().getWorld(up ? orbit : site.dimension);
            Rover moved = null;
            if (dest != null && dest.provider.getDimension() == (up ? orbit : site.dimension)
                    && (!up || dest.provider instanceof IOrbitDimension)
                    && (!up || world.getBlockState(site.terminal()).getBlock() == LiftBlocks.terminal)) {
                for (int lane = 0; lane < 5; lane++) {
                    // West of the three hangar berths, or east of the active elevator shaft.
                    int x = up ? -132 : site.centre.getX() + 32;
                    int z = (up ? 319 : site.centre.getZ()) + (lane % 2 == 0 ? lane : -lane) * 16;
                    int y = up ? 153 : Math.min(dest.getHeight() - 32, Math.max(192, site.centre.getY() + 40));
                    BlockPos at = new BlockPos(x, y, z);
                    if (!dest.getWorldBorder().contains(at)) continue;
                    for (int cx = (x - 9) >> 4; cx <= (x + 9) >> 4; cx++)
                        for (int cz = (z - 9) >> 4; cz <= (z + 9) >> 4; cz++) dest.getChunk(cx, cz);
                    AxisAlignedBB box = new AxisAlignedBB(x - 8, y - 5, z - 8, x + 9, y + 9, z + 9);
                    if (!dest.getCollisionBoxes(null, box).isEmpty() || dest.containsAnyLiquid(box)
                            || !dest.getEntitiesWithinAABBExcludingEntity(null, box).isEmpty()) continue;
                    BlockPos source = up ? site.centre : LiftSite.DOCK;
                    BlockPos arrival = up ? LiftSite.DOCK : site.centre;
                    if (car.isBeingRidden() && (!safeBridge(world, source) || !safeBridge(dest, arrival))) break;
                    moved = OrbitReturn.fly(car, dest, x + .5, y, z + .5, up,
                            source.add(0, 0, 8), arrival.add(0, 0, 8));
                    break;
                }
            }
            if (moved == null) {
                car.transferDelay = 40;
                if (!up) car.holdAbove(floor);
                if (car.occupant(0) instanceof EntityPlayerMP) LiftSite.tell((EntityPlayerMP)car.occupant(0), "航线受阻");
            } else {
                track(up ? moved : car);
                org.apache.logging.log4j.LogManager.getLogger(StationPreview.ID).info(
                        "Flight {} from {} to {} with {} riders", moved.getUniqueID(), dim, moved.dimension, moved.getPassengers().size());
            }
        }
        return !up;
    }
}
