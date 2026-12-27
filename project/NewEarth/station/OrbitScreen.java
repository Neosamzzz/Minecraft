package newearth.preview;

import java.util.List;
import net.minecraft.client.gui.GuiScreen;
import net.minecraft.client.renderer.GlStateManager;

/** Empty-hand interaction with the labelled GC panel at the middle seat. */
final class OrbitScreen extends GuiScreen {
    // Three columns fit every destination into the smallest scaled window, 320 by 240.
    private static final int W = 306, H = 232, ROWS = 12, ROW = 15, COLUMN = 96, TOP = 32;
    private static final int INK = 0xff12212d, WHITE = 0xffeff9fd, MUTED = 0xffb5c9d0, AQUA = 0xff77e4d9;
    private final List<OrbitSurface> options = StationOrbit.berths();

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
        String title = "双环站  /  停靠预览";
        fontRenderer.drawString(title, W - 11 - fontRenderer.getStringWidth(title), 12, MUTED);
        for (int i = 0; i < options.size(); ++i) {
            int left = 9 + i / ROWS * COLUMN, top = TOP + i % ROWS * ROW;
            OrbitSurface body = options.get(i);
            boolean here = body == StationOrbit.view;
            drawRect(left, top, left + COLUMN - 2, top + ROW - 1, hover == i ? 0xff385564 : here ? 0xff21434c : 0xff213340);
            if (hover == i || here) drawRect(left, top, left + 2, top + ROW - 1, AQUA);
            GlStateManager.color(1, 1, 1, 1);
            mc.getTextureManager().bindTexture(StationOrbit.body(body).getBodyIcon());
            drawModalRectWithCustomSizedTexture(left + 6, top + 1, 0, 0, 12, 12, 12, 12);
            fontRenderer.drawString(body.title, left + 23, top + 3, here ? AQUA : WHITE);
        }
        OrbitSurface told = hover < 0 ? StationOrbit.view : options.get(hover);
        String tag = told == StationOrbit.view ? "当前" : "点击切换";
        fontRenderer.drawString(told.title + "   " + told.feature, 11, H - 14, WHITE);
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
