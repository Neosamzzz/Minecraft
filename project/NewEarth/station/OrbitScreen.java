package newearth.preview;

import java.util.List;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiScreen;
import net.minecraft.client.renderer.GlStateManager;
import net.minecraft.util.ResourceLocation;
import static newearth.preview.StationStyle.*;

/** Shared by the bridge centre seat and the two promenade observation windows. */
final class OrbitScreen extends GuiScreen {
    // Three columns fit every destination into the smallest scaled window, 320 by 240.
    private static final int W = 306, H = 232, ROWS = 12, ROW = 15, COLUMN = 96, TOP = 32;
    private final List<OrbitSurface> options = StationOrbit.berths();
    private final ResourceLocation[] icons = new ResourceLocation[options.size()];

    OrbitScreen() {
        // The registry is fixed for this visit. Avoid searching all planets and moons on every frame.
        for (int i = 0; i < options.size(); ++i) icons[i] = StationOrbit.body(options.get(i)).getBodyIcon();
    }

    private static String lookout(OrbitSurface body) {
        if (body.parent != null) return "北窗 · " + body.parent.title;
        if (body == OrbitSurface.SATURN) return "南窗 · 行星环";
        if (body.belt()) return "舱外 · 岩群";
        return "南窗 · 地平线";
    }

    private int cell(int x, int y) {
        x -= (width - W) / 2 + 9;
        y -= (height - H) / 2 + TOP;
        if (x < 0 || y < 0 || x >= COLUMN * 3 || y >= ROW * ROWS || x % COLUMN >= COLUMN - 2 || y % ROW >= ROW - 1)
            return -1;
        int i = x / COLUMN * ROWS + y / ROW;
        return i < options.size() ? i : -1;
    }

    private int offset;

    private int row(int x, int y) {
        x -= (width - W) / 2;
        y -= (height - H) / 2 + 34;
        return x >= 9 && x < W - 9 && y >= 0 && y < 180 && y % 20 < 19 ? offset + y / 20 : -1;
    }

    @Override public void handleMouseInput() throws java.io.IOException {
        super.handleMouseInput();
        LiftLink.Project project = LiftLink.snapshot;
        if (project == null) return;
        offset = Math.max(0, Math.min(project.sites.size() - 9,
                offset - Integer.signum(org.lwjgl.input.Mouse.getEventDWheel())));
    }

    private void right(String text, int x, int y, int c) {
        fontRenderer.drawString(text, x - fontRenderer.getStringWidth(text), y, c);
    }

    private void icon(OrbitSurface body, int x, int y) {
        int i = options.indexOf(body);
        if (i < 0 || icons[i] == null) return;
        GlStateManager.color(1, 1, 1, 1);
        mc.getTextureManager().bindTexture(icons[i]);
        drawModalRectWithCustomSizedTexture(x, y, 0, 0, 12, 12, 12, 12);
    }

    private void panel(int u, int v) {
        drawDefaultBackground();
        drawRect(u - 1, v - 1, u + W + 1, v + H + 1, SOLID | LINE);
        drawRect(u, v, u + W, v + H, SOLID | INK);
        fontRenderer.drawString("轨道调度", u + 11, v + 13, BONE);
    }

    private void docks(int x, int y) {
        LiftLink.Project p = LiftLink.snapshot;
        int u = (width - W) / 2, v = (height - H) / 2;
        panel(u, v);
        if (p == null || !p.installed || p.sites.isEmpty()) {
            fontRenderer.drawString(p == null ? "正在读取泊位" : "空间站竣工后可以调度", u + 11, v + 40, DUST);
            return;
        }
        for (int i = 0; i < 3; i++) drawRect(u + W - 71 + i * 21, v + 14, u + W - 53 + i * 21, v + 20, SOLID | (i < p.reserve ? BONE : RAISED));
        right("推进储备", u + W - 77, v + 13, DUST);
        int over = row(x, y);
        LiftSite from = p.sites.get(0);
        for (int i = offset; i < Math.min(offset + 9, p.sites.size()); i++) {
            LiftSite site = p.sites.get(i);
            int top = v + 34 + (i - offset) * 20, ink = top + 5, end = u + W - 9;
            boolean target = i == p.target, open = i > 0 && (p.target < 0 || target && p.sailing == 0);
            drawRect(u + 9, top, end, top + 19, SOLID | (i == over && open ? RAISED : PLATE));
            icon(site.planet, u + 14, top + 3);
            fontRenderer.drawString(fontRenderer.trimStringToWidth(site.label(), 72), u + 31, ink, BONE);
            fontRenderer.drawString("X " + number(site.centre.getX()), u + 105, ink, DUST);
            fontRenderer.drawString("Z " + number(site.centre.getZ()), u + 165, ink, DUST);
            if (target && p.sailing > 0) {
                int whole = StationProject.duration(from, site);
                right("航行中 " + p.sailing / 20 + " 秒", end - 6, ink, ORANGE);
                drawRect(u + 9, top + 17, u + 9 + (W - 18) * Math.max(0, whole - p.sailing) / whole, top + 19, SOLID | ORANGE);
            } else if (i == 0) right(p.sailing > 0 ? "出发地" : "已对接", end - 6, ink, DUST);
            else if (open) {
                drawRect(end - 60, top + 2, end - 2, top + 17, SOLID | (target || i == over ? ORANGE : BONE));
                String act = target ? "取消 " + p.countdown / 20 + " 秒" : "调来此处";
                fontRenderer.drawString(act, end - 31 - fontRenderer.getStringWidth(act) / 2, ink, INK);
            } else right("等待", end - 6, ink, DUST);
        }
        String note;
        boolean warn = false;
        if (p.flights.length > 0) {
            int line = (int)((Minecraft.getSystemTime() / 3000) % p.flights.length);
            note = "等待归航 " + (line + 1) + " / " + p.flights.length + "   " + p.flights[line];
            warn = true;
        } else if (over > 0 && over < p.sites.size() && p.target < 0) {
            boolean far = p.sites.get(over).dimension != from.dimension;
            warn = far && p.reserve < 1;
            note = warn ? "推进储备不足，每 5 分钟恢复 1 格" : far ? "前往另一颗星球，用 1 格推进储备" : "同星球换梯，不用推进储备";
        } else note = p.sites.size() == 1 ? "在别处再建一座电梯，就能把空间站调过去" : "共 " + p.sites.size() + " 座电梯";
        if (over >= 0 && over < p.sites.size() && p.flights.length == 0 && !warn) {
            LiftSite s = p.sites.get(over);
            String place = s.alias.isEmpty() ? s.label() : s.planet.title + " · " + s.alias;
            note = place + "    " + s.centre.getX() + " / " + s.centre.getZ()
                    + (over > 0 && p.target < 0 ? (s.dimension == from.dimension ? "    同星球免费" : "    消耗 1 格") : "");
        }
        fontRenderer.drawString(fontRenderer.trimStringToWidth(note, W - 22), u + 11, v + H - 13, warn ? ORANGE : DUST);
        if (p.sites.size() > 9) {
            int track = 179, thumb = Math.max(12, track * 9 / p.sites.size());
            int at = v + 34 + (track - thumb) * offset / (p.sites.size() - 9);
            drawRect(u + W - 5, at, u + W - 3, at + thumb, SOLID | DUST);
        }
    }

    @Override public void drawScreen(int x, int y, float time) {
        if (StationPreview.CONSTRUCTION) { docks(x,y); return; }
        int hover = cell(x, y);
        panel((width - W) / 2, (height - H) / 2);
        GlStateManager.pushMatrix();
        GlStateManager.translate((width - W) / 2, (height - H) / 2, 0);
        OrbitSurface selected = StationOrbit.view;
        boolean moving = StationSky.travelling();
        right((moving ? "前往" : "") + selected.title + "  ·  " + StationSky.status(), W - 11, 13, moving ? ORANGE : DUST);
        for (int i = 0; i < options.size(); ++i) {
            int left = 9 + i / ROWS * COLUMN, top = TOP + i % ROWS * ROW;
            OrbitSurface body = options.get(i);
            boolean here = body == selected;
            drawRect(left, top, left + COLUMN - 2, top + ROW - 1, SOLID | (here ? BONE : hover == i ? LINE : PLATE));
            icon(body, left + 5, top + 1);
            fontRenderer.drawString(body.title, left + 23, top + 3, here ? INK : BONE);
        }
        OrbitSurface told = hover < 0 ? selected : options.get(hover);
        fontRenderer.drawString(told.title + "   " + told.feature, 11, H - 13, BONE);
        right(lookout(told), W - 11, H - 13, DUST);
        GlStateManager.popMatrix();
        GlStateManager.color(1, 1, 1, 1);
    }

    @Override protected void mouseClicked(int x, int y, int button) {
        if (StationPreview.CONSTRUCTION) {
            LiftLink.Project p = LiftLink.snapshot;
            int r = row(x, y);
            if (button == 0 && p != null && r > 0 && r < p.sites.size()
                    && (p.target < 0 || p.target == r && p.sailing == 0))
                LiftLink.dispatch(p.sites.get(r), p.target == r);
            return;
        }
        int i = cell(x, y);
        if (button != 0 || i < 0) return;
        mc.player.sendChatMessage("/neorbit " + options.get(i).key);
        mc.displayGuiScreen(null);
    }

    @Override public boolean doesGuiPauseGame() { return false; }
}
