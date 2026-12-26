package newearth.outpost;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.*;
import net.minecraft.client.renderer.GlStateManager;
import net.minecraft.util.math.*;
import net.minecraftforge.client.event.RenderGameOverlayEvent;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.event.entity.player.ItemTooltipEvent;
import net.minecraftforge.event.world.WorldEvent;
import net.minecraftforge.fml.client.registry.ClientRegistry;
import net.minecraftforge.fml.common.eventhandler.SubscribeEvent;
import net.minecraftforge.fml.relauncher.*;

@SideOnly(Side.CLIENT)
public final class OutpostClient {
    private static BlockPos target;
    private static String name, state;
    private static int dimension, expiry;
    private static net.minecraft.client.multiplayer.WorldClient destinationWorld;

    public static void register() {
        ClientRegistry.bindTileEntitySpecialRenderer(SampleCase.class, new OutpostRenderer.Display());
        ClientRegistry.bindTileEntitySpecialRenderer(PlanetProjector.class, new OutpostRenderer.Planet());
        ClientRegistry.bindTileEntitySpecialRenderer(SafetyWinch.class, new OutpostRenderer.Rope());
        MinecraftForge.EVENT_BUS.register(new OutpostClient());
    }

    static void receive(OutpostNetwork.Update msg) {
        Minecraft mc = Minecraft.getMinecraft();
        mc.addScheduledTask(() -> {
            if (mc.player == null || msg.data == null) return;
            if (msg.window == -1) {
                target = msg.data.hasKey("Name") ? msg.pos : null;
                name = msg.data.getString("Name");
                state = msg.data.getString("Status");
                dimension = msg.data.getInteger("Dimension");
                expiry = mc.player.ticksExisted + 50;
                destinationWorld = target == null ? null : mc.world;
            } else if (mc.player.openContainer instanceof OutpostMenu) {
                OutpostMenu menu = (OutpostMenu)mc.player.openContainer;
                if (menu.windowId == msg.window && menu.tile.getPos().equals(msg.pos)) menu.data = msg.data;
            }
        });
    }

    @SubscribeEvent public void tip(ItemTooltipEvent e) {
        if (!(e.getItemStack().getItem() instanceof net.minecraft.item.ItemBlock)) return;
        net.minecraft.block.Block b = net.minecraft.block.Block.getBlockFromItem(e.getItemStack().getItem());
        if (!(b instanceof OutpostBlock)) return;
        String key = b.getTranslationKey()+".tip";
        String tip = net.minecraft.client.resources.I18n.format(key);
        if (!tip.equals(key)) e.getToolTip().addAll(Minecraft.getMinecraft().fontRenderer.listFormattedStringToWidth("§7"+tip, 210));
    }

    @SubscribeEvent public void route(RenderGameOverlayEvent.Post e) {
        if (e.getType() != RenderGameOverlayEvent.ElementType.ALL || target == null) return;
        Minecraft mc = Minecraft.getMinecraft();
        if (mc.world != destinationWorld || mc.player == null || mc.player.dimension != dimension
                || mc.player.ticksExisted > expiry) {
            target = null;
            destinationWorld = null;
            return;
        }
        if (mc.gameSettings.hideGUI || mc.gameSettings.showDebugInfo) return;
        double dx = target.getX()+.5-mc.player.posX, dz = target.getZ()+.5-mc.player.posZ;
        int dy = (int)Math.round(target.getY()-mc.player.posY);
        double distance = Math.hypot(dx,dz);
        double yaw = Math.toDegrees(Math.atan2(-dx, dz));
        double relative = MathHelper.wrapDegrees(yaw - mc.player.rotationYaw);
        String heading = distance < 4 ? "到达" : Math.abs(relative) <= 5 ? "正前"
                : (relative < 0 ? "左" : "右") + Math.round(Math.abs(relative)) + "°";
        String line = name + "  " + heading + "  " + Math.round(distance) + "m  " + (dy >= 0 ? "+" : "") + dy
                + "  " + state;
        FontRenderer font = mc.fontRenderer;
        int width = e.getResolution().getScaledWidth();
        line = font.trimStringToWidth(line, width-20);
        int x = (width-font.getStringWidth(line))/2;
        GlStateManager.pushMatrix();
        Gui.drawRect(x-5, 4, width-x+5, 20, 0xb5172831);
        Gui.drawRect(x-5, 19, width-x+5, 20, 0xff5ddcd7);
        font.drawStringWithShadow(line, x, 8, 0xffd8fcff);
        GlStateManager.popMatrix();
        GlStateManager.color(1,1,1,1);
    }

    @SubscribeEvent public void leave(WorldEvent.Unload event) {
        if (event.getWorld() == destinationWorld) {
            destinationWorld = null;
            target = null;
        }
    }
}
