package newearth.preview;

import java.awt.BasicStroke;
import java.awt.Color;
import java.awt.Font;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.geom.AffineTransform;
import java.awt.image.BufferedImage;
import java.util.HashMap;
import java.util.Map;
import micdoodle8.mods.galacticraft.api.prefab.entity.EntitySpaceshipBase;
import micdoodle8.mods.galacticraft.api.prefab.entity.EntityTieredRocket;
import micdoodle8.mods.galacticraft.core.energy.tile.EnergyStorageTile;
import net.minecraft.block.state.IBlockState;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.texture.DynamicTexture;
import net.minecraft.tileentity.TileEntity;
import net.minecraft.util.ResourceLocation;
import net.minecraft.util.math.AxisAlignedBB;
import net.minecraft.util.math.BlockPos;
import net.minecraft.world.WorldServer;
import net.minecraftforge.items.CapabilityItemHandler;
import net.minecraftforge.items.IItemHandler;
import static newearth.preview.StationDisplays.*;

/** A small collection of dashboard textures shared by all physical GC displays.
 * Paint when content changes, never once per block or per video frame. */
final class DisplayArt {
    private static final Color BG = new Color(0x071526), GRIDLINE = new Color(0x10263c),
            FAINT = new Color(0x20445a), DIM = new Color(0x699ab3), TEXT = new Color(0xd5eff3),
            AQUA = new Color(0x4de5cf), ICE = new Color(0x66bfff), GOLD = new Color(0xffb866);
    private static final int H = 384;
    private static final Font FONT = new Font("Microsoft YaHei", Font.BOLD, 16).canDisplay('轨')
            ? new Font("Microsoft YaHei", Font.BOLD, 16) : new Font("Dialog", Font.BOLD, 16);
    private static final Map<Integer, DisplayArt> cache = new HashMap<>();
    private static final Map<String, ResourceLocation> names = new HashMap<>();
    private static final String OFF = "未连接", EMPTY = "空泊位";
    private static volatile String west = OFF, east = OFF, storage = OFF;
    private static volatile String drives = OFF, processors = OFF;

    static void reset() {
        west = east = storage = drives = processors = OFF;
    }
    private final int width;
    private final StationDisplays page;
    private final BufferedImage pixels;
    private final DynamicTexture texture;
    private final ResourceLocation key;
    private Graphics2D g;
    private String previous;

    private DisplayArt(StationDisplays page, int width) {
        this.page = page;
        this.width = width;
        pixels = new BufferedImage(width, H, BufferedImage.TYPE_INT_RGB);
        texture = new DynamicTexture(width, H);
        key = Minecraft.getMinecraft().getTextureManager().getDynamicTextureLocation("station-gc", texture);
    }

    // A single black name card, cached once per distinct destination. No
    // dashboard chrome, control hints or per-tile texture allocations.
    static void bindName(String name) {
        Minecraft mc = Minecraft.getMinecraft();
        ResourceLocation key = names.get(name);
        if (key == null) {
            BufferedImage image = new BufferedImage(256, 256, BufferedImage.TYPE_INT_RGB);
            Graphics2D g = image.createGraphics();
            g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
            // The pad's local number is secondary to its destination. Keep
            // the original key so installed signs use the same layout.
            int split = name.indexOf("  ");
            if (split == 3 && name.substring(0, split).matches("[0-9]{3}")) {
                line(g, name.substring(0, split), 76, 49, ICE);
                line(g, name.substring(split + 2), 162, 68, TEXT);
            } else {
                line(g, name, 128, 64, TEXT);
            }
            g.dispose();
            key = mc.getTextureManager().getDynamicTextureLocation("station-area", new DynamicTexture(image));
            names.put(name, key);
        }
        mc.getTextureManager().bindTexture(key);
    }

    private static void line(Graphics2D g, String text, int center, int size, Color ink) {
        g.setColor(ink);
        g.setFont(FONT.deriveFont((float)size));
        int width = g.getFontMetrics().stringWidth(text);
        if (width > 226) g.setFont(FONT.deriveFont(size * 226F / width));
        java.awt.FontMetrics fm = g.getFontMetrics();
        g.drawString(text, (256 - fm.stringWidth(text)) / 2, center + (fm.getAscent() - fm.getDescent()) / 2);
    }

    static void bind(StationDisplays page, float w, float h) {
        int width = Math.min(992, Math.round(H * (w - .196F) / (h - .196F)));
        int k = page.ordinal() * 1024 + width;
        DisplayArt a = cache.get(k);
        if (a == null) {
            a = new DisplayArt(page, width);
            cache.put(k, a);
        }
        OrbitSurface planet = StationOrbit.view;
        String state = planet.key + StationSky.status();
        if (page == WEST || page == PORT) state += west;
        if (page == EAST || page == PORT) state += east;
        if (page == GRID) state += storage;
        if (page == DATA) state += drives;
        if (page == CPU) state += processors;
        if (page == LIFT && LiftLink.view != null)
            state += LiftLink.view.direction + "/" + liftPercent();
        if (!state.equals(a.previous)) {
            a.paint(planet);
            a.previous = state;
        }
        Minecraft.getMinecraft().getTextureManager().bindTexture(a.key);
    }

    /** Only the values visible on the panels cross the wire. No chunk tickets. */
    public static final class Readings implements net.minecraftforge.fml.common.network.simpleimpl.IMessage {
        private String west = OFF, east = OFF, storage = OFF, drives = OFF, processors = OFF;
        private boolean chartReplaced;
        @Override public void toBytes(io.netty.buffer.ByteBuf buf) {
            for (String text : new String[]{west, east, storage, drives, processors})
                net.minecraftforge.fml.common.network.ByteBufUtils.writeUTF8String(buf, text);
            buf.writeBoolean(chartReplaced);
        }
        @Override public void fromBytes(io.netty.buffer.ByteBuf buf) {
            west = net.minecraftforge.fml.common.network.ByteBufUtils.readUTF8String(buf);
            east = net.minecraftforge.fml.common.network.ByteBufUtils.readUTF8String(buf);
            storage = net.minecraftforge.fml.common.network.ByteBufUtils.readUTF8String(buf);
            drives = net.minecraftforge.fml.common.network.ByteBufUtils.readUTF8String(buf);
            processors = net.minecraftforge.fml.common.network.ByteBufUtils.readUTF8String(buf);
            chartReplaced = buf.readBoolean();
        }

        private static final ResourceLocation DRIVE_BLOCK = new ResourceLocation("appliedenergistics2:drive");
        private static final ResourceLocation CPU_BLOCK = new ResourceLocation("appliedenergistics2:crafting_monitor");
        void sample(WorldServer world) {
            chartReplaced = StationOrbit.chartReplaced;
            west = bay(world, -38);
            east = bay(world, 38);
            drives = disks(world);
            processors = activeProcessors(world);
            float sum = 0, capacity = 0;
            for (int z : new int[]{-36, -26}) {
                BlockPos p = new BlockPos(180, 147, z);
                TileEntity te = world.isBlockLoaded(p) ? world.getTileEntity(p) : null;
                if (!(te instanceof EnergyStorageTile)) { storage = OFF; return; }
                sum += ((EnergyStorageTile)te).getEnergyStoredGC();
                capacity += ((EnergyStorageTile)te).getMaxEnergyStoredGC();
            }
            storage = capacity <= 0 ? OFF : Math.round(sum * 100 / capacity) + "%";
        }

        private static String disks(WorldServer world) {
            int installed = 0, total = 0;
            for (int x = -3; x <= 3; x += 6) for (int z = -4; z <= 3; z++) {
                if (z == -2 || z == 1) continue;
                for (int y = 196; y <= 199; ++y) {
                    BlockPos p = new BlockPos(x, y, z);
                    if (!world.isBlockLoaded(p)) return OFF;
                    if (!DRIVE_BLOCK.equals(world.getBlockState(p).getBlock().getRegistryName())) continue;
                    TileEntity te = world.getTileEntity(p);
                    IItemHandler rack = te == null ? null : te.getCapability(CapabilityItemHandler.ITEM_HANDLER_CAPABILITY, null);
                    if (rack == null) continue;
                    total += rack.getSlots();
                    for (int i = 0; i < rack.getSlots(); ++i)
                        if (!rack.getStackInSlot(i).isEmpty()) ++installed;
                }
            }
            return total == 0 ? OFF : installed + " / " + total;
        }

        private static String activeProcessors(WorldServer world) {
            int active = 0, present = 0;
            for (int z = -179; z <= -171; z += 8) for (int x = 29; x <= 41; x += 6) {
                BlockPos p = new BlockPos(x, 148, z);
                if (!world.isBlockLoaded(p)) return OFF;
                IBlockState state = world.getBlockState(p);
                if (!CPU_BLOCK.equals(state.getBlock().getRegistryName())) continue;
                ++present;
                // AE2 UEL BlockCraftingUnit uses the low two bits for powered and formed.
                if ((state.getBlock().getMetaFromState(state) & 3) == 3) ++active;
            }
            return present == 0 ? OFF : active + " / " + present;
        }

        private static String bay(WorldServer world, int x) {
            if (!world.isAreaLoaded(new BlockPos(x, 146, 319), 10)) return OFF;
            for (EntitySpaceshipBase r : world.getEntitiesWithinAABB(EntitySpaceshipBase.class,
                    new AxisAlignedBB(x - 7, 139, 312, x + 8, 300, 327))) {
                if (r.isDead) continue;
                String phase = r.launchPhase == EntitySpaceshipBase.EnumLaunchPhase.IGNITED.ordinal()
                        ? "T − " + (r.timeUntilLaunch + 19) / 20 + " s" : r.getLaunched() ? "离井" : "已停泊";
                String type = r instanceof EntityTieredRocket ? "T" + ((EntityTieredRocket)r).getRocketTier() : "GC";
                return phase + "/" + type + "   " + r.fuelTank.getFluidAmount() + " mB/Y " + (int) r.posY
                        + "   " + Math.round(r.motionY * 20) + " m/s";
            }
            return EMPTY;
        }
    }

    static void apply(Readings data) {
        west = data.west;
        east = data.east;
        storage = data.storage;
        drives = data.drives;
        processors = data.processors;
        ChartProjection.replaced = data.chartReplaced;
    }

    private void fill(Color c, int x, int y, int w, int h) {
        g.setColor(c); g.fillRect(x, y, w, h);
    }

    private void type(Color c, int size, String s, int x, int y) {
        g.setColor(c); g.setFont(FONT.deriveFont((float) size)); g.drawString(s, x, y);
    }

    private void line(Color c, int weight, int... coords) {
        g.setColor(c); g.setStroke(new BasicStroke(weight));
        for (int i = 2; i < coords.length; i += 2)
            g.drawLine(coords[i - 2], coords[i - 1], coords[i], coords[i + 1]);
    }

    private void ring(Color c, int radius, int weight) {
        g.setColor(c); g.setStroke(new BasicStroke(weight));
        g.drawOval(-radius, -radius, radius * 2, radius * 2);
    }

    private void paint(OrbitSurface planet) {
        g = pixels.createGraphics();
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
        fill(BG, 0, 0, width, H);
        for (int x = 0; x < width; x += 24) fill(GRIDLINE, x, 0, 1, H);
        for (int y = 0; y < H; y += 24) fill(GRIDLINE, 0, y, width, 1);
        boolean wide = width >= 505;
        Color tint = page == EAST || page == WEST || page == PORT || page == DRIVE ? GOLD : AQUA;
        fill(FAINT, 19, 63, width - 38, 2);
        fill(tint, 19, 18, 6, 33);
        type(TEXT, 31, page.title, 39, 46);
        type(tint, 18, page.subtitle, width - 164, 44);
        int left = wide ? (int)(width * .29) : width / 2;
        AffineTransform origin = g.getTransform();
        g.translate(left, wide ? 202 : 185);
        if (!wide) g.scale(.83, .83);
        String[] info;
        switch (page) {
            case ORBIT:
                globe(planet);
                info = new String[]{planet.title, planet.feature, StationSky.status()};
                break;
            case DECK:
                plan();
                info = new String[]{planet.title, "北   工业  /  生活", "南   港区  /  推进"};
                break;
            case WEST: case EAST: case PORT:
                String a = page == EAST ? east : west;
                String b = page == PORT ? east : a;
                rocket(a, b);
                info = page == PORT ? new String[]{"双泊位", "西   " + a.split("/")[0], "东   " + b.split("/")[0]}
                        : a.split("/");
                break;
            case GRID:
                wings();
                info = new String[]{storage, "主储能集群", "光伏  /  备用电源"};
                break;
            case LIFT:
                shaft();
                LiftLink.State cabin = LiftLink.view;
                if (cabin == null) {
                    info = new String[]{"主轴", "145   乘降大厅", "126   货舱接收"};
                } else {
                    String position = cabin.direction == 0 ? cabin.step == 0 ? "地面站" : "轨道站"
                            : (cabin.direction > 0 ? "上行 " : "下行 ") + liftPercent() + "%";
                    info = new String[]{position, "103 中央大厅", "102 电梯接驳廊"};
                }
                break;
            case DRIVE:
                engine();
                info = new String[]{"主机剖面", "87   检修栈桥", "61   冷却环"};
                break;
            case AIR: case BOTANY:
                pipes(page == BOTANY);
                info = page == AIR ? new String[]{"供氧路径", "制氧   ›   储氧", "充装   ›   出舱"}
                        : new String[]{"水培系统", "营养液循环", "种植  /  采收"};
                break;
            case DATA: case CPU:
                cells(page == CPU);
                info = page == DATA ? new String[]{drives, "磁盘占用", "数据中心"}
                        : new String[]{processors, "在线机组", "北厅制造区"};
                break;
            default:
                route();
                info = page == CARGO ? new String[]{"货舱接收", "主线   ›   北厅分拣", "支线   ›   侧舱暂存"}
                        : page == FLEET ? new String[]{"通勤平台", "靠泊   ›   充电", "装卸   ›   离站"}
                        : new String[]{"居住区", "餐厅  /  水培", "舷窗  /  休眠"};
        }
        g.setTransform(origin);
        int x = wide ? (int)(width * .56) : 20;
        if (wide) {
            fill(FAINT, x - 14, 98, 2, 205);
            type(tint, 18, page == EAST || page == WEST ? "LAUNCH   /   GC" : "NE   /   ORBITAL", x + 5, 129);
            type(TEXT, Math.min(44, (width - x - 24) / Math.max(4, info[0].length())), info[0], x + 4, 191);
            for (int i = 1; i < info.length; ++i)
                fit(i == 1 ? tint : TEXT, 23, info[i], x + 5, 215 + i * 36, width - x - 24);
        } else {
            type(tint, 25, info[0], x, 313);
            if (info.length > 1) fit(TEXT, 19, info[1], x + 146, 312, width - x - 164);
        }
        fill(FAINT, 19, 333, width - 38, 2);
        type(DIM, 18, (page == WEST || page == EAST || page == PORT || page == GRID || page == DATA || page == CPU
                || page == LIFT && LiftLink.view != null)
                ? "设备读数" :
                page == ORBIT || page == DECK ? "轨道预览" : "结构示意", 20, 365);
        fit(TEXT, 18, planet.title, width - 174, 365, 109);
        for (int i = 0; i < 4; i++) fill(i < 2 ? DIM : tint, width - 58 + 10 * i, 352, 6, 12);
        g.dispose();
        pixels.getRGB(0, 0, width, H, texture.getTextureData(), 0, width);
        texture.updateDynamicTexture();
    }

    private void fit(Color c, int size, String text, int x, int y, int room) {
        int natural = g.getFontMetrics(FONT.deriveFont((float) size)).stringWidth(text);
        if (natural > room) size = Math.max(1, size * room / natural);
        type(c, size, text, x, y);
    }

    private void plan() {
        ring(FAINT, 124, 2);
        ring(ICE, 112, 7);
        ring(DIM, 101, 2);
        ring(AQUA, 54, 7);
        for (int i = 0; i < 8; ++i) {
            line(DIM, 3, 0, 17, 0, 111);
            fill(i == 0 ? GOLD : TEXT, -10, 101, 20, 16);
            fill(AQUA, -5, 46, 10, 14);
            g.rotate(Math.PI / 4);
        }
        for (int i = 0; i < 48; i++) {
            fill(DIM, -1, -128, 2, 6);
            g.rotate(Math.PI / 24);
        }
        ring(TEXT, 19, 4);
        ring(AQUA, 9, 9);
        line(GOLD, 3, -32, 80, -32, 100, 32, 100, 32, 80);
    }

    private void globe(OrbitSurface planet) {
        g.rotate(-.32);
        ring(FAINT, 109, 2);
        ring(ICE, 90, 5);
        Color c = planet == OrbitSurface.MARS || planet == OrbitSurface.JUPITER ? GOLD : AQUA;
        for (int i = -80; i <= 80; i += 10) {
            int span = (int)Math.sqrt(88*88 - i*i);
            line(DIM, 2, -span, i, span, i);
        }
        for (int r : new int[]{23, 47, 72}) g.drawOval(-r, -88, r*2, 176);
        g.setColor(c); g.setStroke(new BasicStroke(3));
        g.drawOval(-132, -32, 264, 64);
        g.fillOval(96, -26, 12, 12);
        g.drawArc(-99,-99,198,198,20,82);
    }

    private void rocket(String a, String b) {
        boolean pair = page == PORT;
        for (int i = 0; i < (pair ? 2 : 1); ++i) {
            int x = pair ? (i == 0 ? -62 : 62) : 0;
            g.translate(x, 0);
            String status = i == 0 ? a : b;
            boolean occupied = !status.equals(OFF) && !status.equals(EMPTY);
            for (int sign : new int[]{-1, 1}) {
                g.scale(sign, 1);
                line(FAINT, 3, 50, 93, 50, -101, 32, -101);
                line(occupied ? TEXT : DIM, 3, 0,-108, 15,-73, 15,34, 35,68, 35,88, 10,77, 0,77);
                line(DIM, 3, 0,-64, 15,-64, 15,-49, 0,-49);
                line(occupied ? AQUA : FAINT, 5, 5, -41, 5, 43);
                line(GOLD, 6, 0, 106, 48, 106);
                g.scale(sign, 1);
            }
            g.translate(-x, 0);
        }
    }

    private void cells(boolean cpu) {
        for (int j = 0; j < 2; ++j) {
            for (int i = -1; i <= 1; ++i) {
                int x = 80*i, y = 86*j - 43;
                fill(FAINT, x-35, y-33, 70, 66);
                fill(BG, x-32, y-30, 64, 60);
                if (cpu) {
                    fill(DIM, x-23, y-22, 46, 44);
                    fill(GRIDLINE, x-19, y-18, 38, 36);
                    fill(AQUA, x-12, y-11, 24, 22);
                } else for (int k = -2; k <= 2; k++) {
                    fill(ICE, x-26, y+11*k, 39, 4);
                    fill(AQUA, x+18, y+11*k, 7, 4);
                }
            }
        }
    }

    private static int liftPercent() {
        LiftLink.State s = LiftLink.view;
        return 100 * (s.direction < 0 ? OrbitalLift.TRIP - s.step : s.step) / OrbitalLift.TRIP;
    }

    private void shaft() {
        for (int x : new int[]{-42,42}) {
            fill(ICE, x-2, -118, 4, 236);
            fill(DIM, x-9, -118, 18, 5);
            for (int i = -90; i <= 90; i += 30) fill(DIM, x-8, i, 16, 3);
        }
        int offset = 0;
        if (LiftLink.view != null) {
            int pct = LiftLink.view.direction < 0 ? 100 - liftPercent() : liftPercent();
            offset = 92 - 139 * pct / 100;
        }
        g.translate(0, offset);
        fill(FAINT,-67,-68,134,84); fill(AQUA,-67,-68,134,7);
        for (int i = -1; i < 2; i++) fill(ICE, i*38-13, -50, 26, 42);
        g.translate(0, -offset);
        line(TEXT, 3, -98, 80, -98,-57,-114,-41,-98,-57,-82,-41);
        line(GOLD, 3, 98,-70, 98,68, 82,52, 98,68, 114,52);
    }

    private void wings() {
        for (int side : new int[]{-1, 1}) {
            g.scale(side, 1);
            for (int i = 0; i < 4; i++) {
                int y = i*56 - 109;
                fill(FAINT, 22, y, 104, 50);
                fill(AQUA, 16, y+23, 7, 6);
                for (int j = 0; j < 7; j++) fill(ICE, 28+j*14, y+5, 8, 40);
            }
            g.scale(side, 1);
        }
        fill(TEXT, -12, -116, 24, 232);
        fill(BG,-8,-106,16,212);
        fill(AQUA,-5,-104,10,208);
    }

    private void pipes(boolean plants) {
        line(ICE, 5, -95, -95, 95, -95, 95, 95, -95, 95, -95, -95);
        for (int i = -1; i <= 1; i++) {
            int x = i*76;
            fill(AQUA, x-3, -96, 6, 192);
            g.setColor(FAINT); g.fillRoundRect(x-29,-71,58,142,42,42);
            g.setColor(ICE); g.drawRoundRect(x-29,-71,58,142,42,42);
            for (int j = -2; j <= 2; j++) {
                if (plants) {
                    g.setColor(AQUA);
                    g.fillOval(x-19, j*21, 18, 10); g.fillOval(x, j*21-6, 18, 10);
                } else fill(AQUA, x-18, j*21, 36, 4);
            }
        }
    }

    private void engine() {
        for (int i : new int[]{-1,1}) {
            g.scale(i,1);
            line(DIM,5, 0,-102,72,-102,72,-58,107,-58,107,32,75,32);
            line(TEXT,4, 0,-81,59,-81,59,-7,31,26,74,104,0,104);
            for (int k = 0; k < 5; ++k) fill(ICE,0,-64+k*12,67,5);
            line(GOLD,6, 21,28,58,94,0,94);
            g.scale(i,1);
        }
    }

    private void route() {
        String[] lines = page == FLEET ? new String[]{"01   中央", "02   出舱", "03   外环"}
                : page == CREW ? new String[]{"154   居住", "146   休眠", "145   大厅"}
                : new String[]{"126   收货", "146   分拣", "146   制造"};
        fill(DIM,-97,-75,4,150);
        for (int i = 0; i < 3; i++) {
            int y = (i-1)*75;
            fill(i == 0 ? GOLD : AQUA,-105,y-10,20,20);
            type(TEXT, 28, lines[i], -60, y+10);
        }
    }
}
