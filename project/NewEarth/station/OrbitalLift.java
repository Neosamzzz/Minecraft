package newearth.preview;

import java.util.HashSet;
import java.util.Set;
import java.util.UUID;
import micdoodle8.mods.galacticraft.core.dimension.WorldProviderOverworldOrbit;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.entity.player.EntityPlayerMP;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.server.MinecraftServer;
import net.minecraft.tileentity.TileEntity;
import net.minecraft.util.math.AxisAlignedBB;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.text.TextComponentString;
import net.minecraft.world.World;
import net.minecraft.world.WorldServer;
import net.minecraft.world.storage.WorldSavedData;
import net.minecraftforge.event.world.GetCollisionBoxesEvent;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.fml.common.eventhandler.SubscribeEvent;
import net.minecraftforge.fml.common.gameevent.PlayerEvent;
import net.minecraftforge.fml.common.gameevent.TickEvent;
import net.minecraftforge.fml.common.FMLCommonHandler;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

/** One car shared by the first surface terminal and the orbital dock. All trip decisions are server-side. */
@Mod.EventBusSubscriber(modid = StationPreview.ID)
public final class OrbitalLift extends WorldSavedData {
    private static final Logger LOG = LogManager.getLogger(StationPreview.ID);
    static final int G = 69, O = 44, TRIP = 1500, CROSS = 1000;
    static final int START = 74, STOP = TRIP - 50;
    private static final int MAX_LANDING_WAIT = 15 * 20;
    private static final String KEY = "newearth_preview_lift", RIDING = "NewEarthPreviewPassenger";
    private static OrbitalLift current;
    private LiftSite site = LiftSite.ISLAND;
    private int orbit, step, direction, landingWait;
    private final Set<UUID> passengers = new HashSet<>(), pending = new HashSet<>();

    public OrbitalLift(String name) { super(name); }

    @Override public void readFromNBT(NBTTagCompound tag) {
        orbit = tag.getInteger("Orbit");
        if (tag.hasKey("Site")) site = LiftSite.load(tag.getCompoundTag("Site"));
        step = tag.getBoolean("Docked") ? TRIP : 0;
    }

    @Override public NBTTagCompound writeToNBT(NBTTagCompound tag) {
        tag.setInteger("Orbit", orbit);
        tag.setTag("Site", site.save());
        // A stopped server parks the car at the nearer end. Each returning rider
        // is put on their own side of the crossing, never in the open shaft.
        tag.setBoolean("Docked", step >= CROSS);
        return tag;
    }

    static void load(WorldServer surface) {
        current = (OrbitalLift) surface.getPerWorldStorage().getOrLoadData(OrbitalLift.class, KEY);
    }

    static void install(WorldServer surface, int dimension, EntityPlayerMP player) {
        LiftTerminal terminal = new LiftTerminal(surface, LiftSite.ISLAND);
        terminal.levelIsland();
        terminal.build();
        surface.setSpawnPoint(new BlockPos(0, G - 1, 20));
        player.connection.setPlayerLocation(.5, G - 1, 22.5, 180, -12);
        connect(surface, dimension, LiftSite.ISLAND);
    }

    static void connect(WorldServer earth, int dimension, LiftSite first) {
        current = new OrbitalLift(KEY);
        current.orbit = dimension;
        current.site = first;
        earth.getPerWorldStorage().setData(KEY, current);
        current.markDirty();
        for (EntityPlayerMP player : earth.getMinecraftServer().getPlayerList().getPlayers()) current.sync(player);
    }

    public static int parent(int fallback, net.minecraft.world.WorldProvider provider) {
        if (!StationPreview.constructing()) return fallback;
        int dim = provider.getDimension();
        if (current != null && dim == current.orbit) return current.site.dimension;
        LiftLink.State view = LiftLink.view;
        return view != null && dim == view.orbit ? view.site.dimension : fallback;
    }

    static boolean linked(LiftSite surface, int orbit) {
        return current != null && current.orbit == orbit && current.site.dimension == surface.dimension
                && current.site.centre.equals(surface.centre);
    }

    static boolean landing(MinecraftServer server, LiftSite site, int orbit) {
        if (!net.minecraftforge.common.DimensionManager.isDimensionRegistered(site.dimension)
                || !net.minecraftforge.common.DimensionManager.isDimensionRegistered(orbit)) return false;
        OrbitalLift probe = new OrbitalLift(KEY);
        probe.site = site;
        probe.orbit = orbit;
        WorldServer w = server.getWorld(site.dimension);
        return w != null && w.provider.getDimension() == site.dimension
                && w.getBlockState(site.terminal()).getBlock() == LiftBlocks.terminal
                && w.getBlockState(site.freight()).getBlock() == LiftBlocks.freight
                && probe.clearLanding(server, site.dimension) && probe.clearLanding(server, orbit);
    }

    // Let an occupied car finish. Return the empty car and its remaining
    // freight to its own base before the station releases that shaft.
    static boolean clearForDeparture(MinecraftServer server) {
        if (current == null || current.direction != 0 || !current.passengers.isEmpty()) return false;
        for (EntityPlayerMP p : server.getPlayerList().getPlayers()) {
            if (p.dimension == current.site.dimension && !p.isSpectator() && p.isEntityAlive()
                    && p.getDistanceSqToCenter(current.site.centre) < 42) return false;
            if (p.dimension == current.orbit && !p.isSpectator() && p.isEntityAlive()
                    && p.getDistanceSqToCenter(LiftSite.DOCK) < 42) return false;
        }
        if (current.step == 0) return true;
        if (current.clearLanding(server, current.site.dimension)) {
            StationProject.cancelDelivery(current.site);
            current.direction = -1;
        }
        return false;
    }

    static boolean safeToSwitch(MinecraftServer server, LiftSite from, int orbit) {
        return linked(from, orbit) && current.step == 0 && clearForDeparture(server);
    }

    static boolean parked(int dim) {
        return current != null && current.direction == 0 && current.dimension() == dim;
    }

    static BlockPos anchor(World world) {
        if (world.isRemote ? LiftLink.view == null : current == null) return null;
        int dim = world.provider.getDimension();
        if (dim == (world.isRemote ? LiftLink.view.orbit : current.orbit)) return LiftSite.DOCK;
        LiftSite surface = world.isRemote ? LiftLink.view.site : current.site;
        return dim == surface.dimension ? surface.centre : null;
    }

    private BlockPos anchor(int dim) { return dim == orbit ? LiftSite.DOCK : site.centre; }

    // The query may be the head or the whole player. Keep the moving volume local
    // to the deck, with a small overlap at the fixed, pressurised orbital vestibule.
    static boolean enclosed(World w, AxisAlignedBB box) {
        BlockPos at = anchor(w);
        if (at == null) return false;
        double x = (box.minX + box.maxX) * .5 - at.getX() - .5;
        double z = (box.minZ + box.maxZ) * .5 - at.getZ() - .5;
        if (Math.abs(x) > 5.25 || z < -5.25 || z > 7.5) return false;
        double y = (box.minY + box.maxY) * .5;
        if (at == LiftSite.DOCK && Math.abs(x) < 1.65 && z > 4 && y >= O && y < O + 3.9)
            return true;
        int step = w.isRemote ? LiftLink.view.step : current.step;
        if ((step >= CROSS) != (at == LiftSite.DOCK)) return false;
        double localY = y - height(step, at);
        return localY >= -.15 && localY < 4 && x * x + z * z < 5.25 * 5.25;
    }

    static void reset() {
        current = null;
        LiftLink.reset();
    }

    private static void tell(EntityPlayerMP player, String message) {
        if (player != null) player.sendStatusMessage(new TextComponentString(message), true);
    }

    static double ease(double t) {
        t = Math.max(0, Math.min(1, t));
        return t * t * (3 - 2 * t);
    }

    static double altitude(double tick, boolean above) {
        if (above) {
            // Orbit's automatic re-entry starts at Y30. Slow down into the existing Y44 socket.
            double r = Math.max(0, Math.min(1, (STOP - tick) / (STOP - CROSS - 10)));
            return O - 11 * r * r;
        }
        double r = Math.max(0, Math.min(1, (tick - START) / (CROSS - 10 - START)));
        return G + 172 * r * r;
    }

    static double height(int step, BlockPos at) {
        return at == LiftSite.DOCK ? altitude(step, true) : altitude(step, false) + at.getY() - G;
    }

    static double door(int step, int direction, boolean above) {
        int distance = above ? TRIP - step : step;
        boolean leaving = above ? direction < 0 : direction > 0;
        return ease(1 - (distance - (leaving ? 12 : 16)) / 24.);
    }

    static boolean inside(EntityPlayer p) {
        BlockPos at = anchor(p.world);
        return at != null && Math.hypot(p.posX - at.getX() - .5, p.posZ - at.getZ() - .5) < 4.55
                && Math.abs(p.posY - at.getY()) < 1.5;
    }

    static boolean button(World w, BlockPos pos) {
        BlockPos at = anchor(w);
        return at != null && LiftSite.call(at).equals(pos) && StationDisplays.named(w.getTileEntity(pos));
    }

    static boolean callScreen(World w, BlockPos pos) {
        return button(w, pos) || StationProject.callSite(w, pos) && StationDisplays.named(w.getTileEntity(pos));
    }

    private BlockPos callAt(int dim) {
        return LiftSite.call(anchor(dim));
    }

    static boolean operating(EntityPlayer player, boolean holdingGuide) {
        return current != null && player.dimension == current.dimension()
                && (holdingGuide && current.passengers.contains(player.getUniqueID())
                    || current.direction == 0 && LiftPanel.ray(player) >= 0);
    }

    // A remodel may use e.g. a top slab. Check the walking surface, not the original floor material.
    static boolean supported(World world, BlockPos origin) {
        BlockPos floor = origin.add(0, -1, 8);
        AxisAlignedBB box = world.getBlockState(floor).getCollisionBoundingBox(world, floor);
        return box != null && box.maxY == 1 && box.minX <= 0 && box.maxX >= 1 && box.minZ <= 0 && box.maxZ >= 1;
    }

    private boolean clearLanding(MinecraftServer server, int dim) {
        WorldServer w = server.getWorld(dim);
        if (w == null || w.provider.getDimension() != dim
                || dim == orbit && !(w.provider instanceof WorldProviderOverworldOrbit)
                || !StationDisplays.named(w.getTileEntity(callAt(dim)))) return false;
        BlockPos origin = anchor(dim);
        // GC breathable air also has no collision box. Check real support on the bridge.
        if (!supported(w, origin)) return false;
        for (AxisAlignedBB space : new AxisAlignedBB[]{new AxisAlignedBB(-1, 0, 6, 2, 3, 9).offset(origin),
                new AxisAlignedBB(-4, 0, -4, 5, 3, 5).offset(origin)}) {
            java.util.List<AxisAlignedBB> obstacles = w.getCollisionBoxes(null, space);
            if (!obstacles.isEmpty()) {
                LOG.warn("Lift obstructed in dimension {} at {}", dim, obstacles.get(0));
                return false;
            }
        }
        return true;
    }

    static void request(EntityPlayerMP player, int action, int from) {
        OrbitalLift lift = current;
        if (lift == null || !StationPreview.running() || player.dimension != from
                || from != lift.site.dimension && from != lift.orbit || !player.isEntityAlive() || player.isSpectator()) return;
        if (action == LiftLink.READY) {
            if (from == lift.dimension()) lift.pending.remove(player.getUniqueID());
            return;
        }
        if (StationProject.dispatching()) {
            tell(player, "换泊中");
            return;
        }
        if (action == LiftLink.PRESS) {
            if (!inside(player) || LiftPanel.ray(player) < 0 || lift.dimension() != from) return;
        } else if (action == LiftLink.CALL) {
            BlockPos pos = lift.callAt(from);
            if (player.getDistanceSqToCenter(pos) > 26 || !button(player.world, pos)) return;
        } else return;
        if (lift.direction != 0) {
            tell(player, "客梯运行中");
        } else if (action == LiftLink.CALL && lift.dimension() == from) {
            tell(player, "客梯已停靠");
        } else {
            lift.depart(player.getServer(), player, action == LiftLink.CALL);
        }
    }

    private int dimension() { return step >= CROSS ? orbit : site.dimension; }

    static void sendFreight(WorldServer world, EntityPlayerMP operator) {
        if (parked(world.provider.getDimension())) current.depart(world.getMinecraftServer(), operator, true);
    }

    private void depart(MinecraftServer server, EntityPlayerMP operator, boolean recall) {
        int from = dimension();
        BlockPos at = anchor(from);
        Set<UUID> group = new HashSet<>();
        for (EntityPlayerMP p : server.getPlayerList().getPlayers()) {
            if (p.dimension != from || p.isSpectator() || !p.isEntityAlive()) continue;
            if (inside(p)) {
                if (recall || p.isRiding() || p.isBeingRidden()) {
                    tell(operator, recall ? "客梯占用中" : "舱内有载具");
                    return;
                }
                group.add(p.getUniqueID());
            } else if (Math.abs(p.posX - at.getX() - .5) < 2.2 && Math.abs(p.posY - at.getY()) < 3.5
                    && p.posZ > at.getZ() + 4 && p.posZ < at.getZ() + 7.4) {
                tell(operator, "舱门受阻");
                return;
            }
        }
        boolean groundReady = clearLanding(server, site.dimension), orbitReady = clearLanding(server, orbit);
        if (!groundReady || !orbitReady) {
            LOG.warn("Lift departure blocked: ground={}, orbit={}", groundReady, orbitReady);
            tell(operator, groundReady ? "轨道站无法接驳" : "地面站无法接驳");
            return;
        }
        passengers.addAll(group);
        LOG.info("Lift departing from {} with {} passengers", from, passengers.size());
        StationProject.cancelDelivery(site);
        direction = from == site.dimension ? 1 : -1;
        for (EntityPlayerMP p : server.getPlayerList().getPlayers()) {
            if (group.contains(p.getUniqueID())) {
                NBTTagCompound marker = new NBTTagCompound();
                // The station may move while this rider is offline, including to a
                // second shaft in the same dimension. Recover on the original side.
                marker.setLong("SurfaceDoor", site.centre.toLong());
                marker.setInteger("SurfaceDimension", site.dimension);
                marker.setBoolean("Flying", p.capabilities.isFlying);
                marker.setBoolean("Floating", p.hasNoGravity());
                p.getEntityData().setTag(RIDING, marker);
                p.capabilities.isFlying = false;
                p.sendPlayerAbilities();
                constrain(p, step);
            }
            sync(p);
        }
        if (recall) tell(operator, "客梯已调度");
    }

    static void constrain(EntityPlayer p, int step) {
        BlockPos at = anchor(p.world);
        if (at == null) return;
        double x = p.posX - at.getX() - .5, z = p.posZ - at.getZ() - .5;
        double r = Math.hypot(x, z), limit = z > 1 && Math.abs(x) > 2.8 ? 3.43 : 4.14;
        double k = r > limit ? limit / r : 1;
        p.setPosition(at.getX() + .5 + x * k, height(step, at), at.getZ() + .5 + z * k);
        p.capabilities.isFlying = false;
        p.setNoGravity(true);
        p.onGround = true;
        p.fallDistance = 0;
        p.motionY = 0;
    }

    private static void release(EntityPlayerMP p, boolean recovery) {
        NBTTagCompound marker = p.getEntityData().getCompoundTag(RIDING);
        p.getEntityData().removeTag(RIDING);
        p.setNoGravity(marker.getBoolean("Floating"));
        p.capabilities.isFlying = marker.getBoolean("Flying") && p.capabilities.allowFlying;
        p.sendPlayerAbilities();
        p.motionY = 0;
        p.fallDistance = 0;
        p.onGround = true;
        BlockPos at = current.anchor(p.dimension);
        if (recovery && marker.hasKey("SurfaceDoor") && p.dimension == marker.getInteger("SurfaceDimension"))
            at = BlockPos.fromLong(marker.getLong("SurfaceDoor"));
        p.connection.setPlayerLocation(recovery ? at.getX() + .5 : p.posX, at.getY(),
                recovery ? at.getZ() + 8.5 : p.posZ, p.rotationYaw, p.rotationPitch);
        if (recovery) tell(p, "行程中断  ·  已返回候乘厅");
    }

    private void cross(EntityPlayerMP p) {
        int destination = dimension();
        BlockPos target = anchor(destination), old = anchor(p.dimension);
        double x = p.posX + target.getX() - old.getX(), y = height(step, target);
        double z = p.posZ + target.getZ() - old.getZ();
        float yaw = p.rotationYaw, pitch = p.rotationPitch;
        p.changeDimension(destination, (world, e, a) -> e.setPositionAndRotation(x, y, z, yaw, pitch));
        if (p.dimension != destination) return;
        p.connection.setPlayerLocation(x, y, z, yaw, pitch);
        pending.add(p.getUniqueID());
    }

    @SubscribeEvent public static void tick(TickEvent.ServerTickEvent event) {
        if (event.phase == TickEvent.Phase.END && current != null && current.direction != 0)
            current.move(FMLCommonHandler.instance().getMinecraftServerInstance());
    }

    private void move(MinecraftServer server) {
        int before = dimension();
        // All riders have already changed dimension. Bound the shared pause without
        // releasing a slow client in midair or unlocking the hold before arrival.
        if (!pending.isEmpty() && ++landingWait >= MAX_LANDING_WAIT) {
            LOG.warn("Resuming lift with {} outstanding landing confirmations", pending.size());
            pending.clear();
        }
        if (pending.isEmpty()) {
            landingWait = 0;
            step += direction;
        }
        boolean crossing = dimension() != before;
        if (crossing) markDirty();
        boolean arrive = step == 0 || step == TRIP;
        if (arrive) {
            direction = 0;
            markDirty();
        }
        for (EntityPlayerMP p : server.getPlayerList().getPlayers()) {
            UUID id = p.getUniqueID();
            if (passengers.contains(id)) {
                if (crossing && p.dimension == before) cross(p);
                if (p.dimension != dimension() || !p.isEntityAlive()) {
                    passengers.remove(id);
                    pending.remove(id);
                    if (p.dimension == site.dimension || p.dimension == orbit) release(p, true);
                } else if (arrive) {
                    passengers.remove(id);
                    release(p, false);
                } else {
                    constrain(p, step);
                    // The moving cabin has no block floor for vanilla's flight check.
                    galaxyspace.GalaxySpace.proxy.resetPlayerInAirTime(p);
                }
            }
            sync(p);
        }
    }

    private void sync(EntityPlayerMP player) {
        LiftLink.send(player, orbit, site, step, direction, passengers.contains(player.getUniqueID()));
    }

    @SubscribeEvent public static void login(PlayerEvent.PlayerLoggedInEvent event) {
        if (current == null || !(event.player instanceof EntityPlayerMP)) return;
        EntityPlayerMP p = (EntityPlayerMP) event.player;
        NBTTagCompound marker = p.getEntityData().getCompoundTag(RIDING);
        if (p.getEntityData().hasKey(RIDING) && (p.dimension == current.site.dimension || p.dimension == current.orbit
                || marker.hasKey("SurfaceDoor") && marker.getInteger("SurfaceDimension") == p.dimension))
            release(p, true);
        current.sync(p);
    }

    @SubscribeEvent public static void logout(PlayerEvent.PlayerLoggedOutEvent e) {
        if (current == null) return;
        current.passengers.remove(e.player.getUniqueID());
        current.pending.remove(e.player.getUniqueID());
    }

    private static final AxisAlignedBB[] SHELL = shell(0);
    private static AxisAlignedBB[] shell(int y) {
        AxisAlignedBB[] boxes = new AxisAlignedBB[25];
        boxes[0] = new AxisAlignedBB(-5.1, y - 1, -5.18, 6.1, y, 6.15);
        boxes[1] = new AxisAlignedBB(-5.05, y + 3.98, -5.05, 6.05, y + 4.29, 5.65);
        boxes[2] = new AxisAlignedBB(-5.4, y, 5.49, -1.198, y + 4.25, 6.85);
        boxes[3] = new AxisAlignedBB(2.198, y, 5.49, 6.4, y + 4.25, 6.85);
        for (int i = 2; i <= 22; i++) {
            double a = i * Math.PI / 12;
            double x = .5 + Math.sin(a) * 5.29, z = .5 + Math.cos(a) * 5.29;
            boxes[i + 2] = new AxisAlignedBB(x - .61, y, z - .62, x + .61, y + 4.23, z + .62);
        }
        return boxes;
    }

    @SubscribeEvent public static void collision(GetCollisionBoxesEvent e) {
        if (!(e.getEntity() instanceof EntityPlayer) || e.getAabb() == null) return;
        World w = e.getWorld();
        StationProject.lockedDoors(e);
        BlockPos at = anchor(w);
        if (at == null) return;
        AxisAlignedBB box = e.getAabb().offset(-at.getX(), -at.getY(), -at.getZ());
        if (box.minY > 5 || box.maxY < -1 || box.minX > 7 || box.maxX < -6
                || box.minZ > 7 || box.maxZ < -6) return;
        boolean above = at == LiftSite.DOCK;
        int tick = w.isRemote ? LiftLink.view.step : current.step;
        int direction = w.isRemote ? LiftLink.view.direction : current.direction;
        if (door(tick, direction, above) < .9) {
            AxisAlignedBB gate = new AxisAlignedBB(-1.24, 0, 5.59, 2.24, 4, 6.8);
            if (gate.intersects(box)) e.getCollisionBoxesList().add(gate.offset(at));
        }
        if (above ? tick >= STOP : tick <= START)
            for (AxisAlignedBB part : SHELL)
                if (part.intersects(box)) e.getCollisionBoxesList().add(part.offset(at));
    }
}
