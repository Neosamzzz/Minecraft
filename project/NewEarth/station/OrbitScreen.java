package newearth.preview;

import java.util.List;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiScreen;
import net.minecraft.client.renderer.GlStateManager;
import net.minecraft.util.ResourceLocation;

/** Shared by the bridge centre seat and the two promenade observation windows. */
final class OrbitScreen extends GuiScreen {
    // Three columns fit every destination into the smallest scaled window, 320 by 240.
    private static final int W = 306, H = 232, ROWS = 12, ROW = 15, COLUMN = 96, TOP = 32;
    private static final int INK = 0xff12212d, WHITE = 0xffeff9fd, MUTED = 0xffb5c9d0, AQUA = 0xff77e4d9;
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

    private void docks(int x, int y) {
        LiftLink.Project p = LiftLink.snapshot;
        if (p == null || !p.installed) return;
        int u = (width - W) / 2, v = (height - H) / 2;
        drawDefaultBackground();
        drawRect(u, v, u + W, v + H, INK);
        fontRenderer.drawString("轨道调度", u + 12, v + 13, WHITE);
        fontRenderer.drawString("推进储备   " + p.reserve + " / 3", u + W - 95, v + 13, AQUA);
        if (p.flights.length > 0) {
            int line = (int)((Minecraft.getSystemTime() / 3000) % p.flights.length);
            fontRenderer.drawString("待归航 " + (line + 1) + "/" + p.flights.length + "   " + p.flights[line],
                    u + 12, v + H - 14, 0xffffbb66);
        }
        for (int i = offset; i < Math.min(offset + 9, p.sites.size()); i++) {
            LiftSite site = p.sites.get(i);
            int top = v + 34 + (i - offset) * 20;
            drawRect(u + 9, top, u + W - 9, top + 19, i == row(x,y) ? 0xff315674 : 0xff182f3f);
            String tag = i == p.target ? p.sailing > 0 ? "航行 " + p.sailing / 20 + "s" :
                    "取消 " + p.countdown / 20 + "s" : i == 0 ? (p.sailing > 0 ? "出发地" : "已对接") :
                    p.target > 0 ? "占用" : "调度";
            fontRenderer.drawString(site.planet.title + "   " + site.dimension + "   /   " + site.centre.getX()
                    + "   " + site.centre.getY() + "   " + site.centre.getZ(), u + 14, top + 5, WHITE);
            fontRenderer.drawString(tag, u + W - 15 - fontRenderer.getStringWidth(tag), top + 5, AQUA);
        }
        if (p.flights.length == 0) fontRenderer.drawString((offset + 1) + " – " + Math.min(offset + 9, p.sites.size()) + " / " + p.sites.size(),
                u + 12, v + H - 14, MUTED);
    }

    @Override public void drawScreen(int x, int y, float time) {
        if (StationPreview.CONSTRUCTION) { docks(x,y); return; }
        int hover = cell(x, y);
        drawDefaultBackground();
        GlStateManager.pushMatrix();
        GlStateManager.translate((width - W) / 2, (height - H) / 2, 0);
        drawRect(0, 0, W, H, 0xff6d8994);
        drawRect(1, 1, W - 1, H - 1, INK);
        drawRect(10, 9, 13, 23, AQUA);
        fontRenderer.drawString("轨道调度", 20, 12, WHITE);
        OrbitSurface selected = StationOrbit.view;
        boolean moving = StationSky.travelling();
        String title = (moving ? "前往  /  " : "停靠  /  ") + selected.title;
        fontRenderer.drawString(title, W - 11 - fontRenderer.getStringWidth(title), 12, MUTED);
        for (int i = 0; i < options.size(); ++i) {
            int left = 9 + i / ROWS * COLUMN, top = TOP + i % ROWS * ROW;
            OrbitSurface body = options.get(i);
            boolean here = body == selected;
            drawRect(left, top, left + COLUMN - 2, top + ROW - 1, hover == i ? 0xff385564 : here ? 0xff21434c : 0xff213340);
            if (hover == i || here) drawRect(left, top, left + 2, top + ROW - 1, AQUA);
            GlStateManager.color(1, 1, 1, 1);
            if (icons[i] != null) {
                mc.getTextureManager().bindTexture(icons[i]);
                drawModalRectWithCustomSizedTexture(left + 6, top + 1, 0, 0, 12, 12, 12, 12);
            }
            fontRenderer.drawString(body.title, left + 23, top + 3, here ? AQUA : WHITE);
        }
        OrbitSurface told = hover < 0 ? selected : options.get(hover);
        String tag = told != selected ? "" : StationSky.status();
        fontRenderer.drawString(told.title + "   " + told.feature + "   /   " + lookout(told), 11, H - 14, WHITE);
        fontRenderer.drawString(tag, W - 11 - fontRenderer.getStringWidth(tag), H - 14, AQUA);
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
