package newearth.preview;

import java.util.HashSet;
import java.util.Set;
import java.util.UUID;
import micdoodle8.mods.galacticraft.core.dimension.WorldProviderOverworldOrbit;
import micdoodle8.mods.galacticraft.core.tile.TileEntityPanelLight;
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

/** One car shared by both ends of the isolated Earth route. All trip decisions are server-side. */
@Mod.EventBusSubscriber(modid = StationPreview.ID)
public final class OrbitalLift extends WorldSavedData {
    private static final Logger LOG = LogManager.getLogger(StationPreview.ID);
    static final int G = 69, O = 44, TRIP = 900, CROSS = 550;
    private static final String KEY = "newearth_preview_lift", RIDING = "NewEarthPreviewPassenger";
    private static OrbitalLift current;
    private int orbit, step, direction;
    private final Set<UUID> passengers = new HashSet<>(), pending = new HashSet<>();

    public OrbitalLift(String name) { super(name); }

    @Override public void readFromNBT(NBTTagCompound tag) {
        orbit = tag.getInteger("Orbit");
        step = tag.getBoolean("Docked") ? TRIP : 0;
    }

    @Override public NBTTagCompound writeToNBT(NBTTagCompound tag) {
        tag.setInteger("Orbit", orbit);
        // A stopped server parks the car at the nearer end. Each returning rider
        // is put on their own side of the crossing, never in the open shaft.
        tag.setBoolean("Docked", step >= CROSS);
        return tag;
    }

    static void load(WorldServer surface) {
        current = (OrbitalLift) surface.getPerWorldStorage().getOrLoadData(OrbitalLift.class, KEY);
    }

    static void install(WorldServer surface, int dimension, EntityPlayerMP player) {
        new LiftTerminal(surface).build();
        surface.setSpawnPoint(new BlockPos(0, G - 1, 20));
        current = new OrbitalLift(KEY);
        current.orbit = dimension;
        surface.getPerWorldStorage().setData(KEY, current);
        current.markDirty();
        player.connection.setPlayerLocation(.5, G - 1, 22.5, 180, -12);
        current.sync(player);
        tell(player, "太空电梯  ·  沿灯带进舱，右键右前方的蓝色面板出发");
    }

    static void reset() {
        current = null;
        LiftLink.reset();
    }

    private static void tell(EntityPlayerMP player, String message) {
        player.sendStatusMessage(new TextComponentString(message), true);
    }

    static double ease(double t) {
        t = Math.max(0, Math.min(1, t));
        return t * t * (3 - 2 * t);
    }

    static double altitude(double tick, boolean above) {
        if (above) {
            // Orbit's automatic re-entry starts at Y30. Slow down into the existing Y44 socket.
            double r = Math.max(0, Math.min(1, (850 - tick) / 290));
            return O - 11 * r * r;
        }
        double r = Math.max(0, Math.min(1, (tick - 74) / 466));
        return G + 172 * r * r;
    }

    static double door(int step, int direction, boolean above) {
        int distance = above ? TRIP - step : step;
        boolean leaving = above ? direction < 0 : direction > 0;
        return ease(1 - (distance - (leaving ? 12 : 16)) / 24.);
    }

    static boolean inside(EntityPlayer p) {
        return Math.hypot(p.posX - .5, p.posZ - .5) < 4.55
                && Math.abs(p.posY - (p.dimension == 0 ? G : O)) < 1.5;
    }

    static boolean button(World w, BlockPos pos) {
        if (pos.getX() != -2 || pos.getZ() != 6 || pos.getY() != (w.provider.getDimension() == 0 ? G : O) + 1)
            return false;
        TileEntity tile = w.getTileEntity(pos);
        return tile instanceof TileEntityPanelLight && tile.getTileData().getLong("RouteOrigin") == pos.toLong();
    }

    private static BlockPos callAt(int dim) {
        return new BlockPos(-2, (dim == 0 ? G : O) + 1, 6);
    }

    static boolean operating(EntityPlayer player, boolean holdingGuide) {
        return current != null && player.dimension == current.dimension()
                && (holdingGuide && current.passengers.contains(player.getUniqueID())
                    || current.direction == 0 && LiftPanel.ray(player) >= 0);
    }

    private boolean clearLanding(MinecraftServer server, int dim) {
        WorldServer w = server.getWorld(dim);
        if (w == null || w.provider.getDimension() != dim
                || dim != 0 && !(w.provider instanceof WorldProviderOverworldOrbit)
                || !button(w, callAt(dim))) return false;
        int floor = dim == 0 ? G : O;
        // GC breathable air also has no collision box. Check real support on the bridge.
        if (!w.getBlockState(new BlockPos(0, floor - 1, 8)).isFullCube()) return false;
        for (AxisAlignedBB space : new AxisAlignedBB[]{new AxisAlignedBB(-1, floor, 6, 2, floor + 3, 9),
                new AxisAlignedBB(-4, floor, -4, 5, floor + 3, 5)}) {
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
                || from != 0 && from != lift.orbit || !player.isEntityAlive() || player.isSpectator()) return;
        if (action == LiftLink.READY) {
            if (from == lift.dimension()) lift.pending.remove(player.getUniqueID());
            return;
        }
        if (action == LiftLink.PRESS) {
            if (!inside(player) || LiftPanel.ray(player) < 0 || lift.dimension() != from) return;
        } else if (action == LiftLink.CALL) {
            BlockPos pos = callAt(from);
            if (player.getDistanceSqToCenter(pos) > 26 || !button(player.world, pos)) return;
        } else return;
        if (lift.direction != 0) {
            tell(player, "客梯运行中  ·  请等候到站");
        } else if (action == LiftLink.CALL && lift.dimension() == from) {
            tell(player, "已到站  ·  进舱后右键右前方的面板");
        } else {
            lift.depart(player, action == LiftLink.CALL);
        }
    }

    private int dimension() { return step >= CROSS ? orbit : 0; }

    private void depart(EntityPlayerMP operator, boolean recall) {
        MinecraftServer server = operator.getServer();
        int from = dimension();
        Set<UUID> group = new HashSet<>();
        for (EntityPlayerMP p : server.getPlayerList().getPlayers()) {
            if (p.dimension != from || p.isSpectator() || !p.isEntityAlive()) continue;
            if (inside(p)) {
                if (recall || p.isRiding() || p.isBeingRidden()) {
                    tell(operator, "客梯有人或有载具  ·  请稍候");
                    return;
                }
                group.add(p.getUniqueID());
            } else if (Math.abs(p.posX - .5) < 2.2 && Math.abs(p.posY - (from == 0 ? G : O)) < 3.5
                    && p.posZ > 4 && p.posZ < 7.4) {
                tell(operator, "请先让出舱门");
                return;
            }
        }
        boolean groundReady = clearLanding(server, 0), orbitReady = clearLanding(server, orbit);
        if (!groundReady || !orbitReady) {
            LOG.warn("Lift departure blocked: ground={}, orbit={}", groundReady, orbitReady);
            tell(operator, "乘梯口未就绪  ·  请检查两端廊桥、呼叫面板和舱内净空");
            return;
        }
        passengers.addAll(group);
        LOG.info("Lift departing from {} with {} passengers", from, passengers.size());
        direction = from == 0 ? 1 : -1;
        for (EntityPlayerMP p : server.getPlayerList().getPlayers()) {
            if (group.contains(p.getUniqueID())) {
                NBTTagCompound marker = new NBTTagCompound();
                marker.setBoolean("Flying", p.capabilities.isFlying);
                marker.setBoolean("Floating", p.hasNoGravity());
                p.getEntityData().setTag(RIDING, marker);
                p.capabilities.isFlying = false;
                p.sendPlayerAbilities();
                constrain(p, step);
            }
            sync(p);
        }
        if (recall) tell(operator, "空舱已出发  ·  请稍候");
    }

    static void constrain(EntityPlayer p, int step) {
        double x = p.posX - .5, z = p.posZ - .5;
        double r = Math.hypot(x, z), limit = z > 1 && Math.abs(x) > 2.8 ? 3.43 : 4.14;
        double k = r > limit ? limit / r : 1;
        p.setPosition(.5 + x * k, altitude(step, p.dimension != 0), .5 + z * k);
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
        p.connection.setPlayerLocation(recovery ? .5 : p.posX, p.dimension == 0 ? G : O,
                recovery ? 8.5 : p.posZ, p.rotationYaw, p.rotationPitch);
        tell(p, recovery ? "行程已中断  ·  已返回候乘厅" : p.dimension == 0
                ? "地球地面站  ·  请从舱门离开" : "双环站  ·  出舱直行，站上 102 号传送台前往大厅");
    }

    private void cross(EntityPlayerMP p) {
        int destination = dimension();
        double x = p.posX, y = altitude(step, destination != 0), z = p.posZ;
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
        // Only advance once every passenger sees the destination floor. Disconnects
        // leave the pending set immediately; a slow renderer keeps its shutters closed.
        if (pending.isEmpty()) step += direction;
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
                    if (p.dimension == 0 || p.dimension == orbit) release(p, true);
                } else if (arrive) {
                    passengers.remove(id);
                    release(p, false);
                } else constrain(p, step);
            }
            sync(p);
        }
    }

    private void sync(EntityPlayerMP player) {
        LiftLink.send(player, orbit, step, direction, passengers.contains(player.getUniqueID()));
    }

    @SubscribeEvent public static void login(PlayerEvent.PlayerLoggedInEvent event) {
        if (current == null || !(event.player instanceof EntityPlayerMP)) return;
        EntityPlayerMP p = (EntityPlayerMP) event.player;
        if (p.getEntityData().hasKey(RIDING) && (p.dimension == 0 || p.dimension == current.orbit))
            release(p, true);
        current.sync(p);
    }

    @SubscribeEvent public static void logout(PlayerEvent.PlayerLoggedOutEvent e) {
        if (current == null) return;
        current.passengers.remove(e.player.getUniqueID());
        current.pending.remove(e.player.getUniqueID());
    }

    private static final AxisAlignedBB[][] SHELL = {shell(G), shell(O)};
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
        if (w.isRemote ? LiftLink.view == null : current == null) return;
        int dim = w.provider.getDimension();
        if (dim != 0 && dim != (w.isRemote ? LiftLink.view.orbit : current.orbit)) return;
        AxisAlignedBB box = e.getAabb();
        int y = dim == 0 ? G : O;
        if (box.minY > y + 5 || box.maxY < y - 1 || box.minX > 7 || box.maxX < -6
                || box.minZ > 7 || box.maxZ < -6) return;
        int tick = w.isRemote ? LiftLink.view.step : current.step;
        int direction = w.isRemote ? LiftLink.view.direction : current.direction;
        if (door(tick, direction, dim != 0) < .9) {
            AxisAlignedBB gate = new AxisAlignedBB(-1.24, y, 5.59, 2.24, y + 4, 6.8);
            if (gate.intersects(box)) e.getCollisionBoxesList().add(gate);
        }
        if (dim == 0 ? tick <= 74 : tick >= 850)
            for (AxisAlignedBB part : SHELL[dim == 0 ? 0 : 1])
                if (part.intersects(box)) e.getCollisionBoxesList().add(part);
    }
}
