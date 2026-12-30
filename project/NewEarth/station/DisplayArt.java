package newearth.preview;

import java.awt.BasicStroke;
import java.awt.Color;
import java.awt.Font;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.geom.AffineTransform;
import java.awt.image.BufferedImage;
import java.util.Arrays;
import java.util.HashMap;
import java.util.Map;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.texture.DynamicTexture;
import net.minecraft.util.ResourceLocation;

/**
 * Paints the pages of the station displays. All physical GC screens showing the same page at the same
 * proportions share a texture, repainted only when something on it has changed.
 */
final class DisplayArt {
    private static final Color INK = new Color(StationStyle.INK), PLATE = new Color(StationStyle.PLATE),
            RAISED = new Color(StationStyle.RAISED), LINE = new Color(StationStyle.LINE), DUST = new Color(StationStyle.DUST),
            BONE = new Color(StationStyle.BONE), ORANGE = new Color(StationStyle.ORANGE);
    private static final int H = 384, EDGE = 28;
    private static final Font BOLD = new Font("Microsoft YaHei", Font.BOLD, 16).canDisplay('轨')
            ? new Font("Microsoft YaHei", Font.BOLD, 16) : new Font("Dialog", Font.BOLD, 16);
    private static final Font PLAIN = BOLD.deriveFont(Font.PLAIN);
    private static final String OFF = "未连接";
    private static final String[] ZONES = {"主体推进", "中央交通", "指挥通信", "能源动力", "生命维持", "生态居住", "航天港", "工业仓储"};
    private static final Map<Integer, DisplayArt> cache = new HashMap<>();
    private static final Map<String, ResourceLocation> names = new HashMap<>();
    private static StationReadings data = new StationReadings();
    private static OrbitSurface sitter;
    private static BufferedImage portrait;

    /** Pages for single telemetry units come and go with the units on show. */
    private static final int UNITS = 24;
    private static final Map<String, DisplayArt> unitCache = new java.util.LinkedHashMap<String, DisplayArt>(16, .75F, true) {
        @Override protected boolean removeEldestEntry(Map.Entry<String, DisplayArt> eldest) {
            if (size() <= UNITS) return false;
            Minecraft.getMinecraft().getTextureManager().deleteTexture(eldest.getValue().key);
            return true;
        }
    };

    private final int width;
    private final StationDisplays page;
    private final BufferedImage pixels;
    private final DynamicTexture texture;
    private final ResourceLocation key;
    private Graphics2D g;
    private Telemetry.Unit unit;
    private String previous;
    /** Where the text column starts, and the baseline of its next row. */
    private int column, row;

    private DisplayArt(StationDisplays page, int width) {
        this.page = page;
        this.width = width;
        pixels = new BufferedImage(width, H, BufferedImage.TYPE_INT_RGB);
        texture = new DynamicTexture(width, H);
        key = Minecraft.getMinecraft().getTextureManager().getDynamicTextureLocation("station-gc", texture);
    }

    static void reset() { data = new StationReadings(); }

    static void apply(StationReadings next) {
        data = next;
        ChartProjection.replaced = next.chartReplaced;
    }

    // A single name card, cached once per distinct destination. No
    // dashboard chrome, control hints or per-tile texture allocations.
    static void bindName(String name) {
        Minecraft mc = Minecraft.getMinecraft();
        ResourceLocation key = names.get(name);
        if (key == null) {
            key = mc.getTextureManager().getDynamicTextureLocation("station-area", new DynamicTexture(card(name)));
            names.put(name, key);
        }
        mc.getTextureManager().bindTexture(key);
    }

    private static BufferedImage card(String name) {
        BufferedImage image = new BufferedImage(256, 256, BufferedImage.TYPE_INT_RGB);
        Graphics2D g = image.createGraphics();
        smooth(g);
        g.setColor(INK);
        g.fillRect(0, 0, 256, 256);
        // The pad's local number is secondary to its destination. Keep
        // the original key so installed signs use the same layout.
        int split = name.indexOf("  ");
        if (split == 3 && name.substring(0, split).matches("[0-9]{3}")) {
            line(g, name.substring(0, split), 72, 54, ORANGE);
            line(g, name.substring(split + 2), 164, 68, BONE);
        } else {
            line(g, name, 128, 64, BONE);
        }
        g.dispose();
        return image;
    }

    private static void line(Graphics2D g, String text, int center, int size, Color ink) {
        g.setColor(ink);
        g.setFont(BOLD.deriveFont((float)size));
        int width = g.getFontMetrics().stringWidth(text);
        if (width > 226) g.setFont(BOLD.deriveFont(size * 226F / width));
        java.awt.FontMetrics fm = g.getFontMetrics();
        g.drawString(text, (256 - fm.stringWidth(text)) / 2, center + (fm.getAscent() - fm.getDescent()) / 2);
    }

    private static int across(float w, float h) { return Math.max(256, Math.min(992, Math.round(H * (w - .196F) / (h - .196F)))); }

    /** The page of one telemetry unit, or of a chosen unit that is no longer there. */
    static void bind(Telemetry.Unit unit, float w, float h) {
        int width = across(w, h);
        String k = width + (unit == null ? "" : "/" + unit.dimension + "/" + unit.pos.toLong());
        DisplayArt a = unitCache.get(k);
        if (a == null) {
            a = new DisplayArt(null, width);
            unitCache.put(k, a);
        }
        String state = unit == null ? "" : describe(unit);
        if (!state.equals(a.previous)) {
            a.unit = unit;
            a.paint();
            a.previous = state;
        }
        Minecraft.getMinecraft().getTextureManager().bindTexture(a.key);
    }

    private static String describe(Telemetry.Unit u) { return u.name + "/" + u.home + "/" + u.age + "/" + u.reading.save(); }

    static void bind(StationDisplays page, float w, float h) {
        int width = across(w, h);
        int k = page.ordinal() * 1024 + width;
        DisplayArt a = cache.get(k);
        if (a == null) {
            a = new DisplayArt(page, width);
            cache.put(k, a);
        }
        String state = state(page);
        if (!state.equals(a.previous)) {
            a.paint();
            a.previous = state;
        }
        Minecraft.getMinecraft().getTextureManager().bindTexture(a.key);
    }

    /** Everything that can change the picture of this page. */
    private static String state(StationDisplays page) {
        StringBuilder s = new StringBuilder(heading());
        LiftLink.Project p = LiftLink.snapshot;
        switch (page) {
            case ORBIT:
                s.append(Globe.ready(StationOrbit.view));
                if (p != null) s.append(p.target).append('/').append(p.countdown / 20).append('/').append(p.sailing / 20).append('/').append(p.sites.size());
                break;
            case DECK: case CREW:
                for (StationReadings.Crew c : data.crew) s.append(c.name).append(c.x).append('/').append(c.z).append(whereabouts(c));
                // fall through
            case FLEET:
                if (p != null) s.append(p.reserve).append(String.join("|", p.flights));
                break;
            case LIFT:
                LiftLink.State v = LiftLink.view;
                if (v != null) s.append(v.direction).append('/').append(v.step * 50 / OrbitalLift.TRIP).append(liftPercent());
                s.append(data.stowed());
                break;
            case WEST: s.append(describe(data.west)); break;
            case EAST: s.append(describe(data.east)); break;
            case PORT: s.append(describe(data.west)).append(describe(data.east)); break;
            case GRID: s.append(Arrays.toString(data.energy)); break;
            case AIR: s.append(Arrays.toString(data.oxygen)); break;
            case DATA: s.append(Arrays.toString(data.racks)); break;
            case CPU: s.append(Arrays.toString(data.units)); break;
            case BOTANY: s.append(Arrays.toString(data.trays)).append(Arrays.toString(data.water)); break;
            case DRIVE:
                s.append(power(StationSky.thrust())).append('/').append(power(StationSky.jets())).append('/').append(p == null ? -1 : p.reserve);
                break;
            case CARGO:
                s.append(Arrays.toString(data.cargo));
                for (StationReadings.Tank t : data.tanks) s.append(t.fluid).append(t.amount);
                break;
            case LINKS:
                for (Telemetry.Unit u : named()) s.append(describe(u)).append(';');
                break;
            default:
        }
        return s.toString();
    }

    private static String describe(StationReadings.Bay b) {
        return b.phase + "/" + b.tier + "/" + b.seconds + "/" + b.fuel + "/" + b.height + "/" + b.speed + ";";
    }

    /** Steps of five are finer than anyone can see on the plume. */
    private static int power(double level) { return (int)Math.round(level * 20) * 5; }

    private static LiftSite docked() {
        LiftLink.Project p = LiftLink.snapshot;
        return p == null || p.sites.isEmpty() ? null : p.sites.get(0);
    }

    private static LiftSite destination() {
        LiftLink.Project p = LiftLink.snapshot;
        return p == null || p.target <= 0 || p.target >= p.sites.size() ? null : p.sites.get(p.target);
    }

    private static boolean busy() { return destination() != null || StationSky.travelling(); }

    private static String heading() {
        LiftSite next = destination();
        if (next == null) return StationOrbit.view.title + "  ·  " + StationSky.status();
        return "前往" + next.planet.title + "  ·  " + (LiftLink.snapshot.sailing > 0 ? StationSky.status() : "待离港");
    }

    private static String whereabouts(StationReadings.Crew c) {
        if (c.outside) return "舱外";
        for (int[] r : BuildProjection.ROOMS)
            if (Math.abs(c.x + 2 - r[1]) <= r[4] / 2 + 2 && Math.abs(c.z + 2 - r[3]) <= r[6] / 2 + 2
                    && c.y >= r[2] - 2 && c.y < r[2] + r[5]) return ZONES[r[0]];
        return "通道";
    }

    // ------------------------------------------------------------------ page frame

    private static void smooth(Graphics2D g) {
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
        g.setRenderingHint(RenderingHints.KEY_STROKE_CONTROL, RenderingHints.VALUE_STROKE_PURE);
    }

    private boolean wide() { return width >= 505; }

    private void paint() {
        g = pixels.createGraphics();
        smooth(g);
        fill(INK, 0, 0, width, H);
        column = (int)(width * (width > 850 ? .44 : .56));
        row = 262;
        if (page == null) unit();
        else switch (page) {
            case ORBIT: orbit(); break;
            case PORT: port(); break;
            case CREW: crew(); break;
            case LINKS: links(); break;
            default:
                AffineTransform origin = g.getTransform();
                double k = wide() ? 1 : .7;
                g.translate(wide() ? (column + EDGE) / 2 - 10 : width / 2, wide() ? 222 : 164);
                g.scale(k, k);
                switch (page) {
                    case DECK: case FLEET: plan(); break;
                    case LIFT: shaft(); break;
                    case WEST: rocket(data.west); break;
                    case EAST: rocket(data.east); break;
                    case GRID: stores(); break;
                    case AIR: bottles(); break;
                    case DRIVE: engine(); break;
                    case CARGO: hold(); break;
                    case DATA: racks(); break;
                    case CPU: processors(); break;
                    case BOTANY: garden(); break;
                    default:
                }
                g.setTransform(origin);
                words();
        }
        if (page != null) type(BONE, BOLD, 27, page.title, EDGE, 48);
        if (page != null && wide() && page != StationDisplays.DECK && page != StationDisplays.ORBIT)
            right(busy() ? ORANGE : DUST, BOLD, 19, heading(), width - EDGE, 47);
        g.dispose();
        pixels.getRGB(0, 0, width, H, texture.getTextureData(), 0, width);
        texture.updateDynamicTexture();
    }

    /** The one figure a page is about, with its caption, then up to four quieter rows. */
    private void words() {
        LiftLink.Project p = LiftLink.snapshot;
        switch (page) {
            case DECK:
                LiftSite site = docked(), next = destination();
                focus(next == null ? StationOrbit.view.title : next.planet.title,
                        next == null ? StationSky.status() : p.sailing > 0 ? "前往  ·  " + StationSky.status() : "待离港", busy());
                row("在站船员", data.crew.isEmpty() ? OFF : data.crew.size() + " 人");
                if (site != null) row(p.sailing > 0 ? "出发基站" : "停靠基站", StationStyle.base(site));
                if (p != null && p.installed) {
                    row("在外飞行器", String.valueOf(p.flights.length), p.flights.length > 0);
                    cells("推进储备", p.reserve, 3);
                }
                break;
            case FLEET:
                if (p == null || !p.installed) { focus(OFF, "飞行登记", false); break; }
                focus(String.valueOf(p.flights.length), p.flights.length == 0 ? "没有飞行器在外" : "在外飞行，归航前不能离港", p.flights.length > 0);
                for (String flight : p.flights) {
                    String[] part = flight.split(" {2}", 2);
                    row(part[0], part.length < 2 ? "" : part[1]);
                }
                break;
            case LIFT:
                LiftLink.State v = LiftLink.view;
                if (v == null) focus(OFF, "客梯", false);
                else if (v.direction == 0) focus(v.step == 0 ? "地面站" : "轨道站", "客梯停靠", false);
                else focus(liftPercent() + "%", v.direction > 0 ? "客梯上行" : "客梯下行", true);
                row("103 传送台", "中央大厅");
                row("102 传送台", "电梯接驳廊");
                if (data.cargo != null) row("随梯货舱", data.stowed() + " / " + StationProject.CAPACITY);
                break;
            case WEST: case EAST: bay(page == StationDisplays.WEST ? data.west : data.east); break;
            case GRID:
                int charge = StationReadings.average(data.energy);
                focus(charge < 0 ? OFF : charge + "%", "储能集群", charge >= 0 && charge < 20);
                for (int i = 0; i < data.energy.length; i++) row((i + 1) + " 号", percent(data.energy[i]));
                break;
            case AIR:
                int air = StationReadings.average(data.oxygen);
                focus(air < 0 ? OFF : air + "%", "氧气储量", air >= 0 && air < 20);
                row("储氧模块", StationReadings.present(data.oxygen) + " / " + data.oxygen.length);
                break;
            case DRIVE:
                int main = power(StationSky.thrust());
                focus(main > 0 ? main + "%" : "待机", "主推力", main > 0);
                row("姿态推进", power(StationSky.jets()) > 0 ? power(StationSky.jets()) + "%" : "待机", StationSky.jets() > .02);
                if (p != null && p.installed) cells("推进储备", p.reserve, 3);
                break;
            case CARGO:
                focus(data.cargo == null ? OFF : String.valueOf(data.stowed()), data.cargo == null ? "随梯货舱" : "已用格位，共 " + StationProject.CAPACITY + " 格", false);
                if (data.cargo != null) for (int i = 0; i < data.tanks.length; i++) {
                    StationReadings.Tank t = data.tanks[i];
                    row(t.amount == 0 ? (i + 1) + " 号储罐" : fluid(t), t.amount == 0 ? "空" : StationStyle.number(t.amount) + " mB");
                }
                break;
            case DATA:
                int fitted = StationReadings.present(data.racks), slots = 10 * fitted;
                focus(fitted == 0 ? OFF : String.valueOf(StationReadings.sum(data.racks, 0, 48)), fitted == 0 ? "ME 硬盘柜" : "已装存储盘，共 " + slots + " 个盘位", false);
                row("西列", fitted == 0 ? OFF : StationReadings.sum(data.racks, 0, 24) + " 盘");
                row("东列", fitted == 0 ? OFF : StationReadings.sum(data.racks, 24, 48) + " 盘");
                break;
            case CPU:
                int there = StationReadings.present(data.units), up = StationReadings.sum(data.units, 0, 6);
                focus(there == 0 ? OFF : up + " / " + there, there == 0 ? "合成机组" : "合成机组在线", there > 0 && up < there);
                if (there > 0) row("未通电或未成形", String.valueOf(there - up), up < there);
                break;
            case BOTANY:
                int ripe = 0, planted = 0;
                for (byte t : data.trays) {
                    if (t > 0) planted++;
                    ripe = Math.max(ripe, t);
                }
                int wet = StationReadings.average(data.water);
                focus(wet < 0 ? OFF : planted + " / " + StationReadings.present(data.trays), wet < 0 ? "培养架" : "生长中的培养架", false);
                if (wet >= 0) {
                    row("最快一架", planted == 0 ? "未播种" : ripe + "%");
                    row("平均水量", wet + "%", wet < 20);
                }
                break;
            default:
        }
    }

    private static String percent(int n) { return n < 0 ? OFF : n + "%"; }

    private static String fluid(StationReadings.Tank t) {
        net.minecraftforge.fluids.Fluid fluid = net.minecraftforge.fluids.FluidRegistry.getFluid(t.fluid);
        return fluid == null ? t.fluid : fluid.getLocalizedName(new net.minecraftforge.fluids.FluidStack(fluid, t.amount));
    }

    private void bay(StationReadings.Bay b) {
        focus(phase(b), b.phase == StationReadings.NONE ? "发射井" : b.phase == StationReadings.Bay.EMPTY ? "可以停放火箭"
                : StationStyle.tier(b.tier) + (b.tier > 0 ? "火箭" : ""), b.phase >= StationReadings.Bay.COUNTDOWN);
        if (b.phase <= StationReadings.Bay.EMPTY) return;
        row("燃料", StationStyle.number(b.fuel) + " mB");
        row("高度", "Y " + b.height);
        if (b.phase == StationReadings.Bay.FLYING) row("速度", StationStyle.number(b.speed) + " m/s", true);
    }

    private static String phase(StationReadings.Bay b) {
        switch (b.phase) {
            case StationReadings.Bay.EMPTY: return "空泊位";
            case StationReadings.Bay.PARKED: return "已停泊";
            case StationReadings.Bay.COUNTDOWN: return "T − " + b.seconds;
            case StationReadings.Bay.FLYING: return "升空";
            default: return OFF;
        }
    }

    private void focus(String value, String caption, boolean live) {
        Color ink = live ? ORANGE : value.equals(OFF) ? DUST : BONE;
        if (wide()) {
            fit(ink, PLAIN, 78, value, column, 168, width - EDGE - column);
            fit(DUST, BOLD, 21, caption, column + 3, 206, width - EDGE - column);
        } else {
            fit(ink, PLAIN, 46, value, EDGE - 2, 320, width - 2 * EDGE);
            fit(DUST, BOLD, 19, caption, EDGE, 354, width - 2 * EDGE);
        }
    }

    private void row(String name, String value) { row(name, value, false); }

    private void row(String name, String value, boolean live) {
        if (!wide() || row > 366) return;
        fill(LINE, column, row - 25, width - EDGE - column, 1);
        g.setFont(BOLD.deriveFont(20F));
        int space = width - EDGE - column, taken = Math.min(space * 2 / 3, g.getFontMetrics().stringWidth(value));
        fit(DUST, BOLD, 20, name, column, row, space - taken - 14);
        g.setFont(BOLD.deriveFont(20F));
        float size = Math.min(20F, 20F * taken / Math.max(1, g.getFontMetrics().stringWidth(value)));
        right(live ? ORANGE : BONE, BOLD, size, value, width - EDGE, row);
        row += 34;
    }

    private void cells(String name, int full, int of) {
        if (!wide() || row > 366) return;
        int y = row;
        row(name, "");
        for (int i = 0; i < of; i++) fill(i < full ? BONE : RAISED, width - EDGE - (of - i) * 34 + 6, y - 14, 28, 12);
    }

    // ------------------------------------------------------------------ whole-page layouts

    private void orbit() {
        OrbitSurface planet = StationOrbit.view;
        if (sitter != planet || portrait == null) {
            portrait = Globe.ready(planet) ? Globe.portrait(planet, 150) : null;
            sitter = planet;
        }
        // The world runs off the panel, as it does off the windows.
        double r = wide() ? planet == OrbitSurface.SATURN ? 100 : 196 : planet == OrbitSurface.SATURN ? 74 : 118;
        int cx = wide() ? (int)(column * (planet == OrbitSurface.SATURN ? .34 : .42)) : width / 2, cy = wide() ? 268 : 186;
        for (int i = 0; i < 70; i++) {
            int x = (int)((i * 7919L + 31) % width), y = (int)((i * 5417L + 97) % H);
            if (!wide() || x < column - 12 || y < 76) fill(i % 6 == 0 ? DUST : LINE, x, y, 2, 2);
        }
        if (portrait != null) {
            double k = r / Globe.span(planet, portrait.getWidth());
            int size = (int)(portrait.getWidth() * k);
            g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_NEAREST_NEIGHBOR);
            g.drawImage(portrait, cx - size / 2, cy - size / 2, size, size, null);
        } else ring(LINE, cx, cy, (int)r, 3);
        LiftLink.Project p = LiftLink.snapshot;
        LiftSite next = destination(), site = docked();
        if (!wide()) {
            fill(INK, 0, 296, width, H - 296);
            focus(planet.title, heading().substring(heading().indexOf('·') + 1).trim(), busy());
            return;
        }
        focus(planet.title, planet.feature, false);
        row("空间站", next == null ? StationSky.status() : p.sailing > 0 ? StationSky.status() : "待离港", busy());
        if (next != null) {
            row("目的地", next.planet.title);
            row(p.sailing > 0 ? "抵达" : "离港", (p.sailing > 0 ? p.sailing : p.countdown) / 20 + " 秒后", true);
            return;
        }
        if (planet.parent != null) row("环绕", planet.parent.title);
        if (site != null) {
            int here = 0;
            for (LiftSite s : p.sites) if (s.planet == planet) here++;
            row("停靠基站", StationStyle.base(site));
            row("当地电梯", here + " 座");
        }
    }

    private void port() {
        AffineTransform origin = g.getTransform();
        for (int i = 0; i < 2; i++) {
            StationReadings.Bay b = i == 0 ? data.west : data.east;
            int left = EDGE + i * (width / 2), room = width / 2 - 2 * EDGE + 10;
            g.translate(wide() ? left + 58 : left + room / 2, wide() ? 226 : 176);
            g.scale(wide() ? .92 : .68, wide() ? .92 : .68);
            rocket(b);
            g.setTransform(origin);
            Color ink = b.phase >= StationReadings.Bay.COUNTDOWN ? ORANGE : b.phase == StationReadings.Bay.PARKED ? BONE : DUST;
            if (!wide()) {
                type(DUST, BOLD, 19, i == 0 ? "西井" : "东井", left, 318);
                fit(ink, BOLD, 26, phase(b), left, 350, room);
                continue;
            }
            int x = left + 134, space = room - 134;
            type(DUST, BOLD, 21, i == 0 ? "西井" : "东井", x, 138);
            fit(ink, PLAIN, 42, phase(b), x - 2, 186, space);
            if (b.phase <= StationReadings.Bay.EMPTY) continue;
            fit(BONE, BOLD, 20, StationStyle.tier(b.tier) + (b.tier > 0 ? "火箭" : ""), x, 232, space);
            fit(DUST, BOLD, 20, "燃料 " + (b.tank <= 0 ? 0 : Math.round(100F * b.fuel / b.tank)) + "%", x, 262, space);
            if (b.phase == StationReadings.Bay.FLYING) fit(DUST, BOLD, 20, "Y " + b.height, x, 292, space);
        }
        if (wide()) fill(LINE, width / 2, 96, 1, 250);
    }

    private void crew() {
        int n = data.crew.size();
        boolean many = n > (wide() ? 5 : 4);
        int x = wide() ? (int)(width * .36) : EDGE, y = wide() ? 122 : 108, lines = many ? wide() ? 4 : 3 : n;
        if (wide()) {
            fit(n == 0 ? DUST : BONE, PLAIN, n == 0 ? 60 : 150, n == 0 ? OFF : String.valueOf(n), EDGE - 4, 240, x - EDGE - 30);
            type(DUST, BOLD, 21, n == 0 ? "船员名单" : "人在站", EDGE + 3, 286);
        } else if (n == 0) focus(OFF, "船员名单", false);
        for (int i = 0; i < lines; i++, y += 54) {
            StationReadings.Crew c = data.crew.get(i);
            int space = width - EDGE - x;
            String place = whereabouts(c);
            fit(BONE, BOLD, 27, c.name, x, y, space - 118);
            right(c.outside ? ORANGE : DUST, BOLD, 21, place, width - EDGE, y);
            fill(LINE, x, y + 17, space, 1);
        }
        if (many) type(DUST, BOLD, 21, "另有 " + (n - lines) + " 人", x, y);
    }

    private static java.util.List<Telemetry.Unit> named() {
        java.util.List<Telemetry.Unit> list = new java.util.ArrayList<>();
        for (Map<?, Telemetry.Unit> world : TelemetryLink.board.values())
            for (Telemetry.Unit u : world.values()) if (!u.name.isEmpty()) list.add(u);
        // Whatever needs the crew comes first.
        list.sort(java.util.Comparator.comparing((Telemetry.Unit u) -> !(u.reading.live && u.age.isEmpty()))
                .thenComparing(u -> u.home).thenComparing(u -> u.name).thenComparing(u -> u.pos));
        return list;
    }

    /** One line for each named unit anywhere: which it is, where it stands, what it watches and how that is doing. */
    private void links() {
        java.util.List<Telemetry.Unit> list = named();
        if (list.isEmpty()) {
            AffineTransform origin = g.getTransform();
            double k = wide() ? 1 : .7;
            g.translate(wide() ? (column + EDGE) / 2 - 10 : width / 2, wide() ? 222 : 164);
            g.scale(k, k);
            aerial();
            g.setTransform(origin);
            focus("没有装置", "给遥感装置起名后列在这里", false);
            return;
        }
        int lines = Math.min(list.size(), wide() ? 8 : 6), y = 108, step = wide() ? 34 : 44;
        if (lines < list.size()) lines--;
        for (int i = 0; i < lines; i++, y += step) {
            Telemetry.Unit u = list.get(i);
            Telemetry.Reading r = u.reading;
            boolean live = r.live && u.age.isEmpty();
            String status = r.title.isEmpty() ? "没有目标" : u.age.isEmpty() ? r.status : u.age;
            if (r.percent >= 0 && r.present && u.age.isEmpty()) status += "  ·  " + r.gauge + " " + r.amount;
            if (wide()) {
                int all = width - 2 * EDGE, name = all * 30 / 100, home = all * 14 / 100, target = all * 22 / 100, rest = all - name - home - target;
                fit(BONE, BOLD, 21, u.name, EDGE, y, name - 16);
                fit(DUST, BOLD, 21, u.home, EDGE + name, y, home - 16);
                fit(DUST, BOLD, 21, TelemetryLink.text(r.title), EDGE + name + home, y, target - 16);
                ending(live ? ORANGE : r.present && u.age.isEmpty() ? BONE : DUST, 21, status, y, rest);
            } else {
                int room = width - 2 * EDGE;
                fit(BONE, BOLD, 22, u.name, EDGE, y, room / 2 - 10);
                ending(live ? ORANGE : DUST, 19, r.title.isEmpty() || !u.age.isEmpty() ? status : r.status, y, room / 2);
            }
            fill(LINE, EDGE, y + 11, width - 2 * EDGE, 1);
        }
        if (lines < list.size()) type(DUST, BOLD, 19, "另有 " + (list.size() - lines) + " 台", EDGE, y);
    }

    private void ending(Color ink, float size, String text, int y, int room) {
        g.setFont(BOLD.deriveFont(size));
        int natural = g.getFontMetrics().stringWidth(text);
        right(ink, BOLD, natural > room ? size * room / natural : size, text, width - EDGE, y);
    }

    /** A unit whose target GC has no picture of. */
    private void unit() {
        Telemetry.Reading r = unit == null ? new Telemetry.Reading() : unit.reading;
        String title = unit == null ? "遥测" : unit.label(), corner = unit == null ? "" : unit.age.isEmpty() ? r.place : r.place + "  ·  " + unit.age;
        if (r.gauge.equals("交料")) {
            zones(r);
        } else {
            AffineTransform origin = g.getTransform();
            double k = wide() ? 1 : .7;
            g.translate(wide() ? (column + EDGE) / 2 - 10 : width / 2, wide() ? 222 : 164);
            g.scale(k, k);
            switch (r.icon) {
                case Telemetry.PAD:
                    StationReadings.Bay b = new StationReadings.Bay();
                    b.phase = r.percent < 0 ? StationReadings.Bay.EMPTY : (r.facts & Telemetry.LAUNCHED) != 0 ? StationReadings.Bay.FLYING : StationReadings.Bay.PARKED;
                    b.fuel = r.percent;
                    b.tank = 100;
                    rocket(b);
                    break;
                case Telemetry.VEHICLE: rover(); break;
                case Telemetry.PLAYER: helmet(r); break;
                case Telemetry.STATION: plan(); break;
                default: aerial();
            }
            g.setTransform(origin);
            if (unit == null) focus("装置不在", "空手潜行右键屏幕重选", false);
            else {
                String caption = TelemetryLink.text(r.title.isEmpty() ? "目标" : r.title);
                if (wide()) {
                    int room = width - EDGE - column;
                    fit(r.live ? ORANGE : r.present ? BONE : DUST, PLAIN, 60, r.status, column - 2, 146, room);
                    fit(DUST, BOLD, 21, caption, column + 1, 180, room);
                    row = 226;
                    if (r.percent >= 0) row(r.gauge, r.amount, r.live && r.percent < Telemetry.LOW);
                    for (Telemetry.Row line : r.rows) row(line.name, TelemetryLink.text(line.value), line.live);
                    if (r.rows.isEmpty()) for (String note : r.notes) if (row <= 366) {
                        fit(DUST, BOLD, 20, note, column, row, room);
                        row += 30;
                    }
                } else focus(r.status, caption, r.live);
            }
        }
        g.setFont(BOLD.deriveFont(19F));
        int room = wide() ? g.getFontMetrics().stringWidth(corner) + 24 : 0;
        fit(BONE, BOLD, 27, title, EDGE, 48, width - 2 * EDGE - room);
        if (wide()) right(DUST, BOLD, 19, corner, width - EDGE, 47);
    }

    /** The station before it stands: the whole bill, then its eight parts. */
    private void zones(Telemetry.Reading r) {
        if (!wide()) {
            focus(r.amount, r.status, r.live);
            for (int i = 0; i < r.rows.size(); i++) {
                int y = 88 + i * 24, full = width - 2 * EDGE - 80;
                type(DUST, BOLD, 16, r.rows.get(i).name, EDGE, y + 11);
                fill(RAISED, EDGE + 80, y, full, 12);
                fill(BONE, EDGE + 80, y, full * part(r.rows.get(i)) / 100, 12);
            }
            return;
        }
        int left = (int)(width * .34), x = left + 24, room = width - EDGE - x;
        fit(BONE, PLAIN, 78, r.amount, EDGE - 4, 190, left - EDGE);
        fit(r.live ? ORANGE : DUST, BOLD, 21, r.status, EDGE, 228, left - EDGE);
        for (int i = 0; i < r.rows.size(); i++) {
            Telemetry.Row line = r.rows.get(i);
            int y = 100 + i * 34, share = part(line);
            type(DUST, BOLD, 20, line.name, x, y);
            fill(RAISED, x + 104, y - 13, room - 176, 12);
            fill(BONE, x + 104, y - 13, (room - 176) * share / 100, 12);
            right(share == 100 ? DUST : BONE, BOLD, 20, line.value, width - EDGE, y);
        }
    }

    private static int part(Telemetry.Row line) {
        try {
            return Math.max(0, Math.min(100, Integer.parseInt(line.value.replace("%", ""))));
        } catch (NumberFormatException other) {
            return 0;
        }
    }

    // ------------------------------------------------------------------ drawings, about 280 units square around the origin

    /** The real plan at one scale, north up. Crew and craft stand where they are. */
    private void plan() {
        double k = 138 / 450.;
        band(PLATE, 405, 72, k);
        band(PLATE, 210, 46, k);
        AffineTransform origin = g.getTransform();
        for (int i = 0; i < 8; i++) {
            fill(PLATE, -5, (int)(-400 * k), 10, (int)(360 * k));
            fill(LINE, -5, (int)(-372 * k), 1, (int)(142 * k));
            fill(LINE, 4, (int)(-372 * k), 1, (int)(142 * k));
            g.rotate(Math.PI / 4);
        }
        g.setTransform(origin);
        for (int[] r : BuildProjection.ROOMS)
            fill(LINE, (int)Math.round((r[1] - r[4] / 2.) * k), (int)Math.round((r[3] - r[6] / 2.) * k),
                    Math.max(3, (int)Math.round(r[4] * k)), Math.max(3, (int)Math.round(r[6] * k)));
        for (int radius : new int[]{441, 369, 233, 187}) ring(DUST, 0, 0, (int)Math.round(radius * k), radius == 441 ? 3 : 1);
        disk(PLATE, 0, 0, 17);
        ring(BONE, 0, 0, 17, 3);
        LiftLink.Project p = LiftLink.snapshot;
        if (p != null) for (String flight : p.flights) {
            String[] at = flight.replaceAll("^.* {2}", "").split(" / ");
            try {
                double x = Integer.parseInt(at[0].trim()) * k, z = Integer.parseInt(at[2].trim()) * k;
                double far = Math.max(1, Math.hypot(x, z) / 138);
                g.setColor(ORANGE);
                int u = (int)(x / far), w = (int)(z / far);
                g.fillPolygon(new int[]{u, u + 9, u - 9}, new int[]{w - 11, w + 8, w + 8}, 3);
            } catch (RuntimeException unknown) {
                // A pilot's name may hold anything. The row still lists the flight.
            }
        }
        if (page == StationDisplays.DECK) for (StationReadings.Crew c : data.crew) {
            double far = Math.max(1, Math.hypot(c.x, c.z) * k / 138);
            int u = (int)(c.x * k / far), w = (int)(c.z * k / far);
            disk(INK, u, w, 9);
            disk(ORANGE, u, w, 6);
        }
    }

    private void band(Color c, int radius, int across, double k) {
        g.setColor(c);
        g.setStroke(new BasicStroke((float)(across * k)));
        double r = radius * k;
        g.draw(new java.awt.geom.Ellipse2D.Double(-r, -r, 2 * r, 2 * r));
    }

    private static int liftPercent() {
        LiftLink.State s = LiftLink.view;
        return 100 * (s.direction < 0 ? OrbitalLift.TRIP - s.step : s.step) / OrbitalLift.TRIP;
    }

    private void shaft() {
        java.awt.Shape clip = g.getClip();
        g.clipRect(-140, -150, 280, 288);
        disk(PLATE, 0, 330, 238);
        ring(BONE, 0, 330, 238, 3);
        g.setClip(clip);
        for (int i = 0; i <= 20; i++) fill(i % 5 == 0 ? DUST : LINE, 24, 84 - i * 8, i % 5 == 0 ? 16 : 9, 2);
        fill(DUST, -2, -92, 4, 186);
        // The docked rings seen from the side.
        g.setColor(INK);
        g.fillOval(-122, -122, 244, 40);
        g.setColor(BONE);
        g.setStroke(new BasicStroke(5));
        g.drawOval(-122, -122, 244, 40);
        g.setStroke(new BasicStroke(3));
        g.drawOval(-58, -112, 116, 20);
        fill(BONE, -5, -140, 10, 58);
        fill(BONE, -26, 92, 52, 7);
        LiftLink.State v = LiftLink.view;
        if (v == null) return;
        int y = 74 - 138 * v.step / OrbitalLift.TRIP;
        fill(INK, -19, y - 19, 38, 38);
        fill(ORANGE, -15, y - 15, 30, 30);
        fill(INK, -9, y - 8, 18, 9);
    }

    private void rocket(StationReadings.Bay b) {
        boolean here = b.phase > StationReadings.Bay.EMPTY, flying = b.phase == StationReadings.Bay.FLYING;
        for (int s = -1; s <= 1; s += 2) {
            fill(LINE, s * 62 - 3, -118, 6, 242);
            for (int i = 0; i < 4; i++) fill(LINE, s > 0 ? 46 : -62, -84 + i * 58, 16, 4);
        }
        fill(here ? BONE : LINE, -65, 120, 130, 6);
        if (!here) return;
        AffineTransform origin = g.getTransform();
        if (flying) {
            g.setColor(ORANGE);
            g.fill(flame(70));
            g.translate(0, -26);
        }
        java.awt.geom.Path2D hull = new java.awt.geom.Path2D.Double();
        hull.moveTo(0, -116);
        hull.curveTo(20, -92, 26, -62, 26, -30);
        hull.lineTo(26, 92);
        hull.lineTo(-26, 92);
        hull.lineTo(-26, -30);
        hull.curveTo(-26, -62, -20, -92, 0, -116);
        g.setColor(BONE);
        g.fillPolygon(new int[]{26, 48, 48, 26}, new int[]{36, 74, 110, 92}, 4);
        g.fillPolygon(new int[]{-26, -48, -48, -26}, new int[]{36, 74, 110, 92}, 4);
        fill(DUST, -13, 92, 26, 16);
        g.setColor(BONE);
        g.fill(hull);
        // The propellant seen through the hull, at its real level.
        fill(INK, -17, -34, 34, 118);
        int level = b.tank <= 0 ? 0 : Math.min(110, 110 * b.fuel / b.tank);
        fill(DUST, -13, 80 - level, 26, level);
        fill(ORANGE, -13, 80 - level - (level > 0 ? 0 : 4), 26, 4);
        disk(INK, 0, -62, 8);
        g.setTransform(origin);
    }

    private static java.awt.Shape flame(double length) {
        java.awt.geom.Path2D flame = new java.awt.geom.Path2D.Double();
        flame.moveTo(-12, 80);
        flame.quadTo(-20, 80 + length * .45, 0, 80 + length);
        flame.quadTo(20, 80 + length * .45, 12, 80);
        flame.closePath();
        return flame;
    }

    /** The rover from the side, on the ground line the pad drawing uses. */
    private void rover() {
        fill(LINE, -130, 84, 260, 6);
        g.setColor(BONE);
        g.fillPolygon(new int[]{-112, -96, -40, -18, 62, 92, 112, 112, -112}, new int[]{-4, -20, -24, -72, -72, -20, -8, 44, 44}, 9);
        g.setColor(INK);
        g.fillPolygon(new int[]{-28, -10, 18, 18}, new int[]{-24, -62, -62, -24}, 4);
        g.fillPolygon(new int[]{28, 28, 56, 74}, new int[]{-24, -62, -62, -24}, 4);
        fill(DUST, -112, 18, 224, 6);
        for (int s = -1; s <= 1; s += 2) {
            disk(INK, s * 68, 50, 40);
            disk(DUST, s * 68, 50, 34);
            disk(INK, s * 68, 50, 15);
        }
        fill(ORANGE, -112, 0, 8, 10);
    }

    /** A helmet. Its visor holds the level of the air tanks. */
    private void helmet(Telemetry.Reading r) {
        g.setColor(DUST);
        g.fill(new java.awt.geom.RoundRectangle2D.Double(-74, 72, 148, 46, 30, 30));
        disk(BONE, 0, -8, 96);
        java.awt.Shape clip = g.getClip(), visor = new java.awt.geom.RoundRectangle2D.Double(-66, -52, 132, 92, 72, 72);
        g.setColor(INK);
        g.fill(visor);
        if (r.percent > 0 && r.present) {
            g.clip(visor);
            int level = 92 * r.percent / 100;
            fill(DUST, -66, 40 - level, 132, level);
            fill(ORANGE, -66, 40 - level, 132, 4);
            g.setClip(clip);
        }
        fill(DUST, -108, -28, 16, 44);
        fill(DUST, 92, -28, 16, 44);
    }

    private void aerial() {
        fill(LINE, -5, -10, 10, 106);
        fill(LINE, -52, 96, 104, 8);
        disk(DUST, 0, -20, 13);
        g.setColor(LINE);
        g.setStroke(new BasicStroke(7));
        for (int r = 44; r <= 108; r += 32) {
            g.draw(new java.awt.geom.Arc2D.Double(-r, -20 - r, 2 * r, 2 * r, 130, 100, java.awt.geom.Arc2D.OPEN));
            g.draw(new java.awt.geom.Arc2D.Double(-r, -20 - r, 2 * r, 2 * r, -50, 100, java.awt.geom.Arc2D.OPEN));
        }
    }

    private void stores() {
        for (int i = 0; i < data.energy.length; i++) {
            int x = i * 128 - 116, n = data.energy[i];
            fill(n < 0 ? LINE : DUST, x + 32, -134, 40, 10);
            fill(PLATE, x, -124, 104, 252);
            int lit = n < 0 ? 0 : Math.round(n * 16 / 100F);
            for (int j = 0; j < 16; j++)
                fill(n < 0 || j >= lit ? RAISED : j == lit - 1 ? ORANGE : BONE, x + 8, 112 - j * 15, 88, 10);
        }
    }

    private void bottles() {
        for (int i = 0; i < data.oxygen.length; i++) {
            int x = i * 46 - 132, n = data.oxygen[i];
            java.awt.Shape clip = g.getClip(), bottle = new java.awt.geom.RoundRectangle2D.Double(x, -118, 36, 236, 36, 36);
            fill(n < 0 ? LINE : DUST, x + 12, -130, 12, 14);
            g.setColor(n < 0 ? PLATE : RAISED);
            g.fill(bottle);
            if (n > 0) {
                g.clip(bottle);
                int level = 236 * n / 100;
                fill(BONE, x, 118 - level, 36, level);
                fill(ORANGE, x, 118 - level, 36, 4);
                g.setClip(clip);
            }
        }
    }

    private void engine() {
        double thrust = StationSky.thrust(), jets = StationSky.jets();
        if (thrust > .02) {
            java.awt.geom.Path2D plume = new java.awt.geom.Path2D.Double();
            double end = 74 + 70 * thrust;
            plume.moveTo(-60, 70);
            plume.quadTo(-52, 70 + (end - 70) * .6, 0, end);
            plume.quadTo(52, 70 + (end - 70) * .6, 60, 70);
            plume.closePath();
            g.setColor(ORANGE);
            g.fill(plume);
        }
        for (int s = -1; s <= 1; s += 2) {
            fill(DUST, s > 0 ? 58 : -64, -92, 6, 78);
            fill(DUST, s > 0 ? 30 : -64, -18, 34, 6);
            fill(PLATE, s > 0 ? 82 : -122, -112, 40, 62);
            fill(jets > .02 ? ORANGE : LINE, s > 0 ? 122 : -134, -92, 12, 20);
        }
        fill(PLATE, -82, -132, 164, 62);
        fill(RAISED, -82, -132, 164, 8);
        fill(BONE, -40, -70, 80, 34);
        java.awt.geom.Path2D bell = new java.awt.geom.Path2D.Double();
        bell.moveTo(-22, -36);
        bell.curveTo(-24, 6, -52, 30, -68, 74);
        bell.lineTo(68, 74);
        bell.curveTo(52, 30, 24, 6, 22, -36);
        bell.closePath();
        g.setColor(BONE);
        g.fill(bell);
        java.awt.Shape clip = g.getClip();
        g.clip(bell);
        for (int i = 0; i < 6; i++) fill(INK, -80, -18 + i * 16, 160, 3);
        g.setClip(clip);
    }

    /** All 216 slots, in the same four sheets as the hold's own window. */
    private void hold() {
        for (int i = 0; i < StationProject.CAPACITY; i++) {
            int sheet = i / 54, cell = i % 54;
            boolean used = data.cargo != null && (data.cargo[i >> 3] >> (i & 7) & 1) != 0;
            fill(used ? BONE : data.cargo == null ? PLATE : RAISED, (sheet % 2) * 142 - 136 + cell % 9 * 14, (sheet / 2) * 98 - 128 + cell / 9 * 14, 12, 12);
        }
        for (int i = 0; i < data.tanks.length; i++) {
            int x = i * 70 - 136, level = 58 * Math.min(data.tanks[i].amount, FreightTanks.LIMIT) / FreightTanks.LIMIT;
            fill(data.cargo == null ? PLATE : RAISED, x, 82, 58, 44);
            if (level > 0) {
                fill(BONE, x, 82, level, 44);
                fill(ORANGE, x + Math.max(0, level - 4), 82, 4, 44);
            }
        }
    }

    private void racks() {
        for (int i = 0; i < data.racks.length; i++) {
            int bank = i / 24, x = bank * 146 - 136 + i % 6 * 22, y = 72 - i % 24 / 6 * 64, n = data.racks[i];
            fill(n < 0 ? PLATE : RAISED, x, y, 19, 56);
            if (n >= 0) for (int j = 0; j < 10; j++)
                fill(j < n ? BONE : INK, x + 2 + j % 2 * 8, y + 4 + j / 2 * 10, 7, 7);
        }
    }

    private void processors() {
        for (int i = 0; i < data.units.length; i++) {
            int x = i % 3 * 94 - 137, y = i / 3 * 124 - 112, n = data.units[i];
            for (int j = 0; j < 4; j++) {
                fill(n < 0 ? PLATE : LINE, x + 12 + j * 16, y - 8, 8, 116);
                fill(n < 0 ? PLATE : LINE, x - 4, y + 18 + j * 18, 94, 8);
            }
            fill(n < 0 ? PLATE : RAISED, x + 4, y, 78, 100);
            if (n >= 0) fill(n == 1 ? BONE : ORANGE, x + 22, y + 28, 42, 44);
            if (n == 0) fill(RAISED, x + 27, y + 33, 32, 34);
        }
    }

    private void garden() {
        for (int i = 0; i < 4; i++) {
            int x = i * 70 - 105;
            for (int j = 0; j < 2; j++) {
                int n = data.trays[i * 2 + j], floor = 84 - j * 108;
                fill(n < 0 ? PLATE : DUST, x - 28, floor, 56, 7);
                if (n <= 0) continue;
                int tall = 14 + 74 * n / 100;
                g.setColor(n >= 95 ? ORANGE : BONE);
                g.setStroke(new BasicStroke(4));
                g.drawLine(x, floor - 2, x, floor - tall);
                for (int leaf = 1; leaf * 15 < tall; leaf++) for (int s = -1; s <= 1; s += 2)
                    g.fill(new java.awt.geom.Ellipse2D.Double(s > 0 ? x : x - 20, floor - leaf * 15 - 6, 20, 9));
                disk(n >= 95 ? ORANGE : BONE, x, floor - tall, 6);
            }
            int wet = data.water[i];
            fill(PLATE, x - 28, 102, 56, 24);
            if (wet > 0) fill(LINE, x - 28, 126 - 24 * wet / 100, 56, 24 * wet / 100);
        }
    }

    // ------------------------------------------------------------------ marks

    private void fill(Color c, int x, int y, int w, int h) {
        g.setColor(c);
        g.fillRect(x, y, w, h);
    }

    private void disk(Color c, int x, int y, int r) {
        g.setColor(c);
        g.fill(new java.awt.geom.Ellipse2D.Double(x - r, y - r, 2 * r, 2 * r));
    }

    private void ring(Color c, int x, int y, int r, int weight) {
        g.setColor(c);
        g.setStroke(new BasicStroke(weight));
        g.draw(new java.awt.geom.Ellipse2D.Double(x - r, y - r, 2 * r, 2 * r));
    }

    private void type(Color c, Font face, float size, String s, int x, int y) {
        g.setColor(c);
        g.setFont(face.deriveFont(size));
        g.drawString(s, x, y);
    }

    private void right(Color c, Font face, float size, String s, int x, int y) {
        g.setFont(face.deriveFont(size));
        type(c, face, size, s, x - g.getFontMetrics().stringWidth(s), y);
    }

    private void fit(Color c, Font face, float size, String text, int x, int y, int room) {
        g.setFont(face.deriveFont(size));
        int natural = g.getFontMetrics().stringWidth(text);
        if (natural > room) size = Math.max(1, size * room / natural);
        type(c, face, size, text, x, y);
    }
}
