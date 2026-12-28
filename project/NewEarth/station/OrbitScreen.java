package newearth.preview;

import java.util.List;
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

    @Override public void drawScreen(int x, int y, float time) {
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
        String tag = told != selected ? "" : moving ? "转移中" : "已停靠";
        fontRenderer.drawString(told.title + "   " + told.feature + "   /   " + lookout(told), 11, H - 14, WHITE);
        fontRenderer.drawString(tag, W - 11 - fontRenderer.getStringWidth(tag), H - 14, AQUA);
        GlStateManager.popMatrix();
        GlStateManager.color(1, 1, 1, 1);
    }

    @Override protected void mouseClicked(int x, int y, int button) {
        int i = cell(x, y);
        if (button != 0 || i < 0) return;
        mc.player.sendChatMessage("/neorbit " + options.get(i).key);
        mc.displayGuiScreen(null);
    }

    @Override public boolean doesGuiPauseGame() { return false; }
}
