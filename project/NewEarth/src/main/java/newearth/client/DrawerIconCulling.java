package newearth.client;

import java.lang.reflect.Method;
import java.util.Map;
import java.util.WeakHashMap;
import net.minecraft.block.state.IBlockState;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.tileentity.TileEntityRendererDispatcher;
import net.minecraft.client.renderer.tileentity.TileEntitySpecialRenderer;
import net.minecraft.entity.Entity;
import net.minecraft.tileentity.TileEntity;
import net.minecraft.util.EnumFacing;
import net.minecraft.util.math.AxisAlignedBB;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.MathHelper;
import net.minecraft.util.math.Vec3d;
import net.minecraft.world.World;
import net.minecraftforge.fml.relauncher.Side;
import net.minecraftforge.fml.relauncher.SideOnly;

/** Skips Storage Drawers' per-frame icons and status lights while the drawer front cannot be seen. */
@SideOnly(Side.CLIENT)
public final class DrawerIconCulling extends TileEntitySpecialRenderer<TileEntity> {
    private static final String RENDERER = "com.jaquadro.minecraft.storagedrawers.client.renderer.TileEntityDrawersRenderer";
    static final double RANGE = 24;
    /** Reveal a hidden front quickly; a visible one can wait before it is hidden. */
    private static final int HIDDEN_RECHECK = 2, VISIBLE_RECHECK = 10;

    interface Opaque { boolean at(BlockPos pos); }

    private static final class Front {
        EnumFacing facing;
        double offset;
        boolean visible;
        long checked;
    }

    private final TileEntitySpecialRenderer<TileEntity> original;
    private final Map<TileEntity, Front> fronts = new WeakHashMap<>();
    private Method direction;
    private boolean unsupported;

    private DrawerIconCulling(TileEntitySpecialRenderer<TileEntity> original) { this.original = original; }

    /** Storage Drawers binds its renderers while models register, so wrap them after initialization. */
    @SuppressWarnings({"unchecked", "rawtypes"})
    public static void install() {
        TileEntityRendererDispatcher dispatcher = TileEntityRendererDispatcher.instance;
        for (Map.Entry entry : ((Map<?, ?>) dispatcher.renderers).entrySet()) {
            TileEntitySpecialRenderer renderer = (TileEntitySpecialRenderer) entry.getValue();
            if (renderer == null || !renderer.getClass().getName().equals(RENDERER)) continue;
            DrawerIconCulling wrapped = new DrawerIconCulling(renderer);
            wrapped.setRendererDispatcher(dispatcher);
            entry.setValue(wrapped);
        }
    }

    @Override public void render(TileEntity tile, double x, double y, double z, float partial, int destroy, float alpha) {
        if (tile == null || shown(tile, partial)) original.render(tile, x, y, z, partial, destroy, alpha);
    }

    @Override public boolean isGlobalRenderer(TileEntity tile) { return original.isGlobalRenderer(tile); }

    private boolean shown(TileEntity tile, float partial) {
        Minecraft mc = Minecraft.getMinecraft();
        Entity viewer = mc.getRenderViewEntity();
        World world = tile.getWorld();
        if (viewer == null || world == null || unsupported) return true;
        Vec3d eye = viewer.getPositionEyes(partial);
        BlockPos pos = tile.getPos();
        if (eye.squareDistanceTo(pos.getX() + .5, pos.getY() + .5, pos.getZ() + .5) > RANGE * RANGE) return false;
        // The camera is away from the eyes here, so what they see says nothing about the screen.
        if (mc.gameSettings.thirdPersonView != 0) return true;

        Front front = fronts.get(tile);
        long time = world.getTotalWorldTime();
        if (front == null || time < front.checked
                || time - front.checked >= (front.visible ? VISIBLE_RECHECK : HIDDEN_RECHECK)) {
            if (front == null) fronts.put(tile, front = new Front());
            if (!locate(front, tile, world, pos)) return true;
            front.visible = inFront(eye, pos, front.facing, front.offset)
                    && clear(eye, pos, front.facing, front.offset, at -> world.getBlockState(at).isOpaqueCube());
            front.checked = time;
        }
        return front.visible && inFront(eye, pos, front.facing, front.offset);
    }

    private boolean locate(Front front, TileEntity tile, World world, BlockPos pos) {
        try {
            if (direction == null) direction = tile.getClass().getMethod("getDirection");
            front.facing = EnumFacing.byIndex(((Number) direction.invoke(tile)).intValue());
        } catch (ReflectiveOperationException error) {
            unsupported = true;
            return false;
        }
        // Half-depth drawers report half a block, which puts their front on the block centre.
        IBlockState state = world.getBlockState(pos);
        AxisAlignedBB box = state.getBoundingBox(world, pos);
        switch (front.facing) {
            case WEST: front.offset = .5 - box.minX; break;
            case EAST: front.offset = box.maxX - .5; break;
            case NORTH: front.offset = .5 - box.minZ; break;
            case SOUTH: front.offset = box.maxZ - .5; break;
            default: front.offset = .5;
        }
        return true;
    }

    /** Icons are recessed up to one pixel, so leave a little tolerance at the front plane. */
    static boolean inFront(Vec3d eye, BlockPos pos, EnumFacing facing, double offset) {
        double along = (eye.x - pos.getX() - .5) * facing.getXOffset() + (eye.y - pos.getY() - .5) * facing.getYOffset()
                + (eye.z - pos.getZ() - .5) * facing.getZOffset();
        return along > offset - .1;
    }

    /** True when the centre or any corner of the front has a line of sight past full opaque blocks. */
    static boolean clear(Vec3d eye, BlockPos pos, EnumFacing facing, double offset, Opaque opaque) {
        double x = pos.getX() + .5 + facing.getXOffset() * (offset + .01);
        double y = pos.getY() + .5 + facing.getYOffset() * (offset + .01);
        double z = pos.getZ() + .5 + facing.getZOffset() * (offset + .01);
        if (ray(eye, x, y, z, pos, opaque)) return true;
        boolean alongX = facing.getAxis() == EnumFacing.Axis.Z;
        for (int corner = 0; corner < 4; corner++) {
            double side = (corner & 1) == 0 ? -.45 : .45, up = (corner & 2) == 0 ? -.45 : .45;
            if (ray(eye, x + (alongX ? side : 0), y + up, z + (alongX ? 0 : side), pos, opaque)) return true;
        }
        return false;
    }

    /** Visits each block between the eye and the target, ignoring the eye's block and the drawer itself. */
    private static boolean ray(Vec3d eye, double tx, double ty, double tz, BlockPos drawer, Opaque opaque) {
        int x = MathHelper.floor(eye.x), y = MathHelper.floor(eye.y), z = MathHelper.floor(eye.z);
        int ex = MathHelper.floor(tx), ey = MathHelper.floor(ty), ez = MathHelper.floor(tz);
        double dx = tx - eye.x, dy = ty - eye.y, dz = tz - eye.z;
        int sx = dx > 0 ? 1 : -1, sy = dy > 0 ? 1 : -1, sz = dz > 0 ? 1 : -1;
        double nx = next(eye.x, x, dx), ny = next(eye.y, y, dy), nz = next(eye.z, z, dz);
        BlockPos.MutableBlockPos at = new BlockPos.MutableBlockPos();
        for (int steps = Math.abs(ex - x) + Math.abs(ey - y) + Math.abs(ez - z); steps > 0; steps--) {
            if (nx <= ny && nx <= nz) { x += sx; nx += Math.abs(1 / dx); }
            else if (ny <= nz) { y += sy; ny += Math.abs(1 / dy); }
            else { z += sz; nz += Math.abs(1 / dz); }
            if (x == drawer.getX() && y == drawer.getY() && z == drawer.getZ()) continue;
            if (opaque.at(at.setPos(x, y, z))) return false;
        }
        return true;
    }

    private static double next(double from, int block, double delta) {
        return delta == 0 ? Double.POSITIVE_INFINITY : ((delta > 0 ? block + 1 : block) - from) / delta;
    }
}
