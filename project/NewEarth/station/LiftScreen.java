package newearth.preview;

import java.util.Arrays;
import java.util.UUID;
import micdoodle8.mods.galacticraft.core.dimension.WorldProviderOverworldOrbit;
import micdoodle8.mods.galacticraft.core.tile.TileEntityPanelLight;
import net.minecraft.client.gui.GuiScreen;
import net.minecraft.entity.player.EntityPlayerMP;
import net.minecraft.server.integrated.IntegratedServer;
import net.minecraft.tileentity.TileEntity;
import net.minecraft.util.EnumFacing;
import net.minecraft.util.math.AxisAlignedBB;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.text.TextComponentString;
import net.minecraft.world.WorldServer;

/** Direct floor selection for the station's short interior lifts. No ground travel. */
final class LiftScreen extends GuiScreen {
    private final BlockPos panel;
    private final int[] stops;

    LiftScreen(TileEntity tile) {
        panel = tile.getPos();
        stops = tile.getTileData().getIntArray("LiftStops");
    }

    private String label(int y) {
        if (stops[0] == -9) return y == 145 ? "到达大厅" : y == 126 ? "收货夹层" : y == 93 ? "主轴检修" : "稳定环";
        if (stops[0] == 12) return y == 195 ? "服务器与航标" : y == 177 ? "星图与通信" : "指挥廊";
        if (stops[0] == -2) return y == 167 ? "港口调度" : y == 146 ? "双发射井" : "加注检修";
        if (stops[0] == 183) return y == 146 ? "光伏与储能" : "备用与冷却";
        if (stops[0] == -192) return y == 146 ? "制氧充装" : "水处理";
        if (stops[0] == -10) return y == 65 ? "稳定环" : "井壁观察窗";
        switch (y) {
            case 57: return "推进器基座";
            case 61: return "喷口冷却";
            case 74: return "供料回路";
            case 87: return "上层检修";
            case 95: return "姿态推进";
            case 116: return "推进剂处理";
            case 126: return "桁架检修";
            default: return "主通道";
        }
    }

    private int top() { return height / 2 - (stops.length - 2) * 14 - 20; }
    private int hit(int x, int y) {
        int dy = y - top() - 31;
        if (Math.abs(x - width / 2) > 95 || dy < 0 || dy % 28 > 24) return -1;
        return stops.length - 1 - dy / 28;
    }

    @Override public void drawScreen(int x, int y, float partial) {
        drawDefaultBackground();
        int a = width / 2, b = top();
        drawRect(a - 102, b, a + 102, b + 36 + (stops.length - 2) * 28, 0xfb0a1b28);
        drawRect(a - 102, b, a + 102, b + 2, 0xff5adecf);
        fontRenderer.drawString("升降机     /     选择停靠层", a - 90, b + 12, 0xd7f5ff);
        for (int i = stops.length - 1; i >= 2; --i) {
            int j = b + 31 + (stops.length - 1 - i) * 28;
            boolean here = stops[i] == panel.getY() - 1;
            drawRect(a - 95, j, a + 95, j + 24, here ? 0xff164441 : hit(x, y) == i ? 0xff245471 : 0xff102a40);
            fontRenderer.drawString("Y " + stops[i], a - 86, j + 8, 0x7fffe9);
            fontRenderer.drawString(label(stops[i]), a - 34, j + 8, 0xeeffff);
            if (here) fontRenderer.drawString("本层", a + 61, j + 8, 0xb0dedb);
        }
    }

    @Override protected void mouseClicked(int x, int y, int button) {
        int choice = hit(x, y);
        if (button != 0 || choice < 2) return;
        IntegratedServer server = mc.getIntegratedServer();
        if (server == null || mc.player == null) return;
        UUID id = mc.player.getUniqueID();
        int y0 = stops[choice];
        if (y0 != panel.getY() - 1) server.addScheduledTask(() -> ride(server, id, panel, y0));
        mc.displayGuiScreen(null);
    }

    private static void ride(IntegratedServer server, UUID id, BlockPos panel, int height) {
        EntityPlayerMP player = server.getPlayerList().getPlayerByUUID(id);
        if (!StationPreview.running() || player == null || !StationPreview.SAVE.equals(server.getFolderName())
                || !(player.world.provider instanceof WorldProviderOverworldOrbit) || player.isRiding()
                || panel.distanceSqToCenter(player.posX, player.posY, player.posZ) > 49) return;
        WorldServer world = player.getServerWorld();
        TileEntity src = world.getTileEntity(panel);
        if (!(src instanceof TileEntityPanelLight)) return;
        int[] stops = src.getTileData().getIntArray("LiftStops");
        if (stops.length < 4 || Arrays.binarySearch(stops, 2, stops.length, height) < 0) return;
        BlockPos other = new BlockPos(panel.getX(), height + 1, panel.getZ());
        TileEntity dest = world.isBlockLoaded(other) ? world.getTileEntity(other) : null;
        double x = stops[0] + 1.0, z = stops[1] + 1.0;
        AxisAlignedBB body = new AxisAlignedBB(x - .36, height, z - .36, x + .36, height + 1.95, z + .36);
        if (!(dest instanceof TileEntityPanelLight)
                || !Arrays.equals(stops, dest.getTileData().getIntArray("LiftStops"))
                || !world.getCollisionBoxes(player, body).isEmpty()
                || world.getCollisionBoxes(player, body.offset(0, -.7, 0)).isEmpty()) {
            player.sendStatusMessage(new TextComponentString("目标层平台未就绪或出口受阻"), true);
            return;
        }
        player.fallDistance = 0;
        player.motionX = player.motionY = player.motionZ = 0;
        float facing = EnumFacing.byIndex(dest.getTileData().getInteger("RouteFace")).getHorizontalAngle();
        player.connection.setPlayerLocation(x, height + .01, z, facing, 0);
    }

    @Override public boolean doesGuiPauseGame() { return false; }
}
