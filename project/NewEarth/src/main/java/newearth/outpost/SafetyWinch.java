package newearth.outpost;

import java.lang.ref.WeakReference;
import java.util.*;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.util.ITickable;
import net.minecraft.util.math.*;

/** A tether is an active session only. Logout, death, dimension changes and unload release it. */
public final class SafetyWinch extends ConsoleTile implements ITickable {
    public static final int RANGE = 24;
    private static final Map<UUID, WeakReference<SafetyWinch>> LINES = new HashMap<>();
    UUID attached;
    private int stalled;
    private double previous;

    @Override void use(EntityPlayer player) {
        if (attached != null) {
            if (attached.equals(player.getUniqueID())) { release(); tell(player, "安全绳已解开"); }
            else tell(player, "有人在用这台绞盘");
            return;
        }
        if (player.isRiding() || player.isElytraFlying()) { tell(player, "请先停稳并下车"); return; }
        WeakReference<SafetyWinch> ref = LINES.get(player.getUniqueID());
        SafetyWinch old = ref == null ? null : ref.get();
        if (old != null && old != this && !old.isInvalid() && player.getUniqueID().equals(old.attached)) {
            tell(player, "请先解开上一条安全绳"); return;
        }
        attached = player.getUniqueID();
        LINES.put(attached, new WeakReference<>(this));
        stalled = 0;
        previous = 0;
        visualChanged();
        tell(player, "已系绳 · 最长 24 格 · 按住潜行收绳 · 再次右键解开");
    }

    private void clearLine() {
        if (attached != null && world != null && !world.isRemote) {
            WeakReference<SafetyWinch> ref = LINES.get(attached);
            if (ref != null && ref.get() == this) LINES.remove(attached);
        }
        attached = null;
    }
    private void release() { clearLine(); visualChanged(); }
    @Override public void invalidate() { clearLine(); super.invalidate(); }
    @Override public void onChunkUnload() { clearLine(); super.onChunkUnload(); }
    @Override void removed() { clearLine(); }

    @Override public void update() {
        if (world.isRemote || attached == null) return;
        EntityPlayer p = world.getPlayerEntityByUUID(attached);
        if (p == null || p.world != world || !p.isEntityAlive() || p.isSpectator() || p.isRiding() || p.isElytraFlying()) {
            release(); return;
        }
        Vec3d pull = new Vec3d(pos).add(.5,.5,.5).subtract(p.posX,p.posY+.85,p.posZ);
        double d = pull.length();
        if (d > RANGE + 8) { release(); tell(p, "离绞盘太远，绳子脱开了"); return; }
        if (p.isSneaking() && d > 1.6 && previous - d < .01) stalled++; else stalled = 0;
        previous = d;
        if (stalled >= 45) {
            release();
            tell(p, "收绳时被卡住，绳子已解开");
            return;
        }
        if (d < 1 || (!p.isSneaking() && d < RANGE - 1)) return;
        Vec3d axis = pull.normalize();
        double speed = p.motionX*axis.x + p.motionY*axis.y + p.motionZ*axis.z;
        double goal = p.isSneaking() ? Math.min(.34, (d-1)*.25) : Math.min(.37, (d-RANGE+1)*.24);
        double correction = Math.max(0, Math.min(.45, goal-speed));
        if (correction > 0) {
            p.addVelocity(axis.x*correction, axis.y*correction, axis.z*correction);
            p.velocityChanged = true;
        }
        if (pull.y > 0 && p.motionY > -.25) p.fallDistance = 0;
        if (world.getTotalWorldTime() % 20 == 0)
            tell(p, p.isSneaking() ? "正在收绳 · 松开潜行停止" : "安全绳已拉紧 · 按住潜行返回");
    }

    @Override void writeVisual(NBTTagCompound data) {
        if (attached != null) data.setUniqueId("Rider", attached);
    }
    @Override void readVisual(NBTTagCompound data) { attached = data.hasUniqueId("Rider") ? data.getUniqueId("Rider") : null; }
    @Override public AxisAlignedBB getRenderBoundingBox() { return new AxisAlignedBB(pos).grow(RANGE + 8); }
}
