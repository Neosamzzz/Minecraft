package newearth.preview;

import micdoodle8.mods.galacticraft.core.tile.TileEntityScreen;
import micdoodle8.mods.galacticraft.core.tile.TileEntityTelemetry;
import net.minecraft.client.Minecraft;
import net.minecraft.client.settings.GameSettings;
import net.minecraft.client.settings.KeyBinding;
import net.minecraft.entity.Entity;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.tileentity.TileEntity;
import net.minecraft.util.math.AxisAlignedBB;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.RayTraceResult;
import net.minecraft.util.math.Vec3d;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.fml.client.registry.ClientRegistry;
import net.minecraftforge.fml.common.eventhandler.SubscribeEvent;
import net.minecraftforge.fml.common.gameevent.InputEvent;
import org.lwjgl.input.Keyboard;

/** Uses the module that is worn or carried, whatever is in hand. Right click keeps boarding rockets. */
public final class TelemetryKey {
    private static final KeyBinding KEY = new KeyBinding("使用频率模块", Keyboard.KEY_GRAVE, "NewEarth · 频率模块");

    private TelemetryKey() { }

    static void register() {
        ClientRegistry.registerKeyBinding(KEY);
        MinecraftForge.EVENT_BUS.register(new TelemetryKey());
    }

    static String label() {
        return KEY.getKeyCode() == Keyboard.KEY_GRAVE ? "~" : GameSettings.getKeyDisplayString(KEY.getKeyCode());
    }

    @SubscribeEvent public void press(InputEvent.KeyInputEvent event) { use(); }
    @SubscribeEvent public void press(InputEvent.MouseInputEvent event) { use(); }

    private static void use() {
        Minecraft mc = Minecraft.getMinecraft();
        boolean pressed = false;
        while (KEY.isPressed()) pressed = true;
        if (!pressed || mc.player == null || mc.world == null || mc.currentScreen != null || mc.player.isSpectator()) return;
        NBTTagCompound data = new NBTTagCompound();
        Entity target = sight(mc);
        if (target != null) {
            data.setInteger("Entity", target.getEntityId());
            TelemetryLink.ask(TelemetryLink.MODULE, TelemetryLink.AIM, BlockPos.ORIGIN, data);
            return;
        }
        RayTraceResult hit = mc.objectMouseOver;
        TileEntity tile = hit == null || hit.typeOfHit != RayTraceResult.Type.BLOCK ? null : mc.world.getTileEntity(hit.getBlockPos());
        boolean usable = tile instanceof TileEntityTelemetry || tile instanceof TileEntityScreen && !StationDisplays.named(tile);
        TelemetryLink.ask(TelemetryLink.MODULE, usable ? TelemetryLink.TOUCH : TelemetryLink.OPEN, usable ? tile.getPos() : BlockPos.ORIGIN, data);
    }

    /** The first thing worth watching along the line of sight, much further than an arm reaches. */
    private static Entity sight(Minecraft mc) {
        Vec3d eye = mc.player.getPositionEyes(1), look = mc.player.getLook(1);
        double reach = TelemetryLink.SIGHT;
        RayTraceResult wall = mc.world.rayTraceBlocks(eye, eye.add(look.scale(reach)), false, true, false);
        if (wall != null) reach = wall.hitVec.distanceTo(eye);
        Vec3d end = eye.add(look.scale(reach));
        Entity best = null;
        AxisAlignedBB path = mc.player.getEntityBoundingBox().expand(look.x * reach, look.y * reach, look.z * reach).grow(2);
        for (Entity e : mc.world.getEntitiesWithinAABBExcludingEntity(mc.player, path)) {
            if (!Telemetry.watchable(e) || e == mc.player.getRidingEntity() || e.isRidingSameEntity(mc.player)) continue;
            AxisAlignedBB box = e.getEntityBoundingBox().grow(.3);
            RayTraceResult hit = box.calculateIntercept(eye, end);
            double far = box.contains(eye) ? 0 : hit == null ? Double.MAX_VALUE : hit.hitVec.distanceTo(eye);
            if (far > reach) continue;
            reach = far;
            best = e;
        }
        return best;
    }
}
