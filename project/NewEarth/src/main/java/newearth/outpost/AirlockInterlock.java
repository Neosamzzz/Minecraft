package newearth.outpost;

import java.util.*;
import micdoodle8.mods.galacticraft.core.GCBlocks;
import micdoodle8.mods.galacticraft.core.tile.TileEntityAirLock;
import micdoodle8.mods.galacticraft.core.tile.TileEntityAirLockController;
import net.minecraft.entity.EntityLivingBase;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.tileentity.TileEntity;
import net.minecraft.util.*;
import net.minecraft.util.math.*;
import net.minecraft.world.World;
import net.minecraftforge.event.entity.player.PlayerInteractEvent;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.fml.common.eventhandler.SubscribeEvent;
import newearth.NewEarth;

/** One unit next to each GC controller, aligned along the passage. Power means OPEN.
 * An interrupted, unloaded or broken pair never restores an old opening request. */
@Mod.EventBusSubscriber(modid = NewEarth.MOD_ID)
public final class AirlockInterlock extends ConsoleTile implements ITickable {
    static final int DELAY = 20, HOLD = 80, MAX_WAIT = 400;
    private EnumFacing output;
    private int waiting, stable, timer;
    private boolean oxygenRequired;
    private String status = "待机";

    private static TileEntity tile(World world, BlockPos pos) {
        return world.isBlockLoaded(pos) ? world.getTileEntity(pos) : null;
    }

    private EnumFacing doorSide() {
        EnumFacing result = null;
        for (EnumFacing dir : EnumFacing.HORIZONTALS) {
            if (tile(world, pos.offset(dir)) instanceof TileEntityAirLockController) {
                if (result != null) return null;
                result = dir;
            }
        }
        return result;
    }

    private AirlockInterlock partner(EnumFacing side) {
        if (side == null) return null;
        for (int i = 1; i <= 8; i++) {
            BlockPos p = pos.offset(side.getOpposite(), i);
            if (!world.isBlockLoaded(p)) return null;
            TileEntity next = world.getTileEntity(p);
            if (next instanceof AirlockInterlock) {
                AirlockInterlock other = (AirlockInterlock)next;
                return other.doorSide() == side.getOpposite() ? other : null;
            }
        }
        return null;
    }

    private static boolean compatible(TileEntityAirLockController c) {
        return c.redstoneActivation && !c.playerDistanceActivation && !c.invertSelection && !c.horizontalModeEnabled;
    }

    /** Verify the actual rectangular perimeter and every seal block, not just GC's requested state. */
    private static final class Door {
        final World world;
        final TileEntityAirLockController control;
        final EnumFacing across, outward;
        final BlockPos base;
        final int width, height;
        boolean closed = true, blocked, open = true;

        Door(TileEntityAirLockController control, EnumFacing side, BlockPos base, int width, int height) {
            this.control = control;
            this.world = control.getWorld();
            this.outward = side;
            this.across = side.rotateY();
            this.base = base;
            this.width = width;
            this.height = height;
        }

        static Door inspect(World world, BlockPos pos, EnumFacing side) {
            if (side == null) return null;
            BlockPos origin = pos.offset(side);
            TileEntity tile = tile(world, origin);
            if (!(tile instanceof TileEntityAirLockController)) return null;
            EnumFacing across = side.rotateY();
            Set<BlockPos> seen = new HashSet<>();
            Queue<BlockPos> queue = new ArrayDeque<>();
            queue.add(origin);
            int min = 0, max = 0, low = 0, high = 0;
            while (!queue.isEmpty()) {
                BlockPos p = queue.remove();
                if (!seen.add(p)) continue;
                if (!world.isBlockLoaded(p)) return null;
                TileEntity te = world.getTileEntity(p);
                if (!(te instanceof TileEntityAirLock)) continue;
                if (te != tile && te instanceof TileEntityAirLockController) return null;
                BlockPos relative = p.subtract(origin);
                int x = relative.getX()*across.getXOffset() + relative.getZ()*across.getZOffset();
                min = Math.min(min, x); max = Math.max(max, x);
                low = Math.min(low, relative.getY()); high = Math.max(high, relative.getY());
                if (max-min > 12 || high-low > 12) return null;
                queue.add(p.offset(across)); queue.add(p.offset(across.getOpposite()));
                queue.add(p.up()); queue.add(p.down());
            }
            if (max-min < 2 || high-low < 2) return null;
            Door door = new Door((TileEntityAirLockController)tile, side, origin.offset(across, min).up(low),
                    max-min-1, high-low-1);
            for (int x = 0; x <= door.width + 1; x++) for (int y = 0; y <= door.height + 1; y++) {
                BlockPos p = door.base.offset(across, x).up(y);
                if (!world.isBlockLoaded(p)) return null;
                if (x == 0 || x > door.width || y == 0 || y > door.height) {
                    if (!(tile(world,p) instanceof TileEntityAirLock)) return null;
                } else {
                    boolean seal = world.getBlockState(p).getBlock() == GCBlocks.airLockSeal;
                    door.closed &= seal;
                    door.open &= !seal;
                    if (!seal && !world.isAirBlock(p)) door.blocked = true;
                }
            }
            return door;
        }
        int air(boolean outside) {
            BlockPos sample = base.offset(across, (width+1)/2).up(Math.min(2,height));
            return EnvironmentMonitor.sample(world, sample.offset(outside ? outward : outward.getOpposite()));
        }
        boolean occupied() {
            AxisAlignedBB bounds = new AxisAlignedBB(base.offset(across).up())
                    .union(new AxisAlignedBB(base.offset(across,width).up(height)));
            return !world.getEntitiesWithinAABB(EntityLivingBase.class, bounds.grow(.05)).isEmpty();
        }
    }

    @Override int power(EnumFacing towards) { return output == towards ? 15 : 0; }

    private void close(String message) {
        waiting = stable = timer = 0;
        status = message;
        if (output != null) { output = null; signalChanged(); }
    }

    @Override public void update() {
        if (world.isRemote || (waiting == 0 && output == null)) return;
        if (output == null) waiting++;
        if (timer > 0) timer--;
        if (world.getTotalWorldTime() % 5 != 0) return;
        EnumFacing side = doorSide();
        AirlockInterlock other = partner(side);
        if (other == null || other.output != null || (output != null && output != side)) {
            close("配对已断开"); return;
        }
        Door here = Door.inspect(world, pos, side);
        Door there = Door.inspect(world, other.pos, side.getOpposite());
        if (here == null || there == null || !compatible(here.control) || !compatible(there.control)) {
            close("门框或红石设置有误"); return;
        }
        if (output != null) {
            if (!there.closed || here.blocked) { close("对侧未密封或门口受阻"); return; }
            status = here.open ? "通行中" : "正在开门";
            if (timer == 0 && !here.occupied()) close("已自动关门");
            return;
        }
        if (waiting > MAX_WAIT) { close("气闸超时 · 供氧或门框异常"); return; }
        if (here.blocked || there.blocked) { close("门口有障碍物"); return; }
        if (!here.closed || !there.closed) {
            status = "等待两道门密封"; stable = 0; return;
        }
        int outside = here.air(true), inside = here.air(false);
        if (outside < 0 || inside < 0) { status = "等待两侧读数"; stable = 0; return; }
        if (((oxygenRequired || outside > 0) && inside <= 0) || (oxygenRequired && outside <= 0)) {
            status = "氧气不足，等待供氧"; stable = 0; return;
        }
        // GC has no continuous pressure value. Leave a dwell period after a confirmed seal.
        status = "即将开门";
        stable += 5;
        if (stable >= DELAY) {
            waiting = 0;
            timer = HOLD;
            output = side;
            signalChanged();
        }
    }

    @Override void panel(OutpostMenu menu, NBTTagCompound data) {
        EnumFacing side = doorSide();
        AirlockInterlock other = partner(side);
        Door a = Door.inspect(world, pos, side);
        Door b = other == null ? null : Door.inspect(world, other.pos, side.getOpposite());
        data.setString("Here", describe(a));
        data.setString("There", describe(b));
        data.setString("Status", other == null ? "未找到配对的联锁器" : status);
        data.setBoolean("Require", oxygenRequired);
        data.setString("Air", a == null ? "未连接" : EnvironmentMonitor.describe(a.air(false)));
    }
    private String describe(Door d) {
        if (d == null) return "检查门框";
        if (!compatible(d.control)) return "待配置";
        return d.blocked ? "受阻" : d.closed ? "已密封" : d.open ? "打开" : "正在关闭";
    }
    private boolean canSet(EntityPlayer p, TileEntityAirLockController c) {
        return c.ownerName.isEmpty() || c.ownerName.equals(p.getName()) || p.canUseCommand(2, "setblock");
    }
    @Override void press(OutpostMenu menu, int action) {
        EnumFacing side = doorSide();
        AirlockInterlock other = partner(side);
        if (action == 1) { close("关闭"); return; }
        if (other == null) { status = "未找到配对的联锁器"; return; }
        if (action == 3) {
            Door a = Door.inspect(world, pos, side);
            Door b = Door.inspect(world, other.pos, side.getOpposite());
            if (a == null || b == null) { status = "两侧均需完整门框"; return; }
            if (!canSet(menu.player, a.control) || !canSet(menu.player, b.control)) {
                status = "无配置权限"; return;
            }
            close("已配置"); other.close("已配置");
            for (TileEntityAirLockController c : new TileEntityAirLockController[] {a.control, b.control}) {
                c.redstoneActivation = true;
                c.playerDistanceActivation = false;
                c.invertSelection = false;
                c.markDirty();
            }
        } else if (action == 2) {
            TileEntityAirLockController door = (TileEntityAirLockController)tile(world, pos.offset(side));
            if (!canSet(menu.player, door)) return;
            oxygenRequired = !oxygenRequired;
            markDirty();
        } else if (action == 0) {
            if (other.output != null || other.waiting > 0) { status = "对侧正在使用"; return; }
            if (output != null) { timer = HOLD; return; }
            waiting = 1; stable = 0; status = "正在检查两道门";
        }
    }

    /** Make a panel reachable from the outside of its door as well as the vestibule. */
    @SubscribeEvent public static void controllerClick(PlayerInteractEvent.RightClickBlock event) {
        EntityPlayer player = event.getEntityPlayer();
        World w = event.getWorld();
        if (!player.isSneaking() || event.getHand() != EnumHand.MAIN_HAND || !event.getItemStack().isEmpty()
                || !(tile(w, event.getPos()) instanceof TileEntityAirLockController)) return;
        for (EnumFacing face : EnumFacing.HORIZONTALS) {
            TileEntity t = tile(w, event.getPos().offset(face));
            if (t instanceof AirlockInterlock && ((AirlockInterlock)t).doorSide() == face.getOpposite()) {
                if (!w.isRemote && ((AirlockInterlock)t).reachable(player)) ((AirlockInterlock)t).use(player);
                event.setCancellationResult(EnumActionResult.SUCCESS);
                event.setCanceled(true);
                return;
            }
        }
    }
    @Override public NBTTagCompound writeToNBT(NBTTagCompound tag) {
        tag.setBoolean("RequireOxygen", oxygenRequired);
        return super.writeToNBT(tag);
    }
    @Override public void readFromNBT(NBTTagCompound tag) {
        super.readFromNBT(tag);
        oxygenRequired = tag.getBoolean("RequireOxygen");
    }
}
