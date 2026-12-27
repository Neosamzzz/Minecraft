package newearth.preview;

import net.minecraft.client.gui.GuiScreen;
import net.minecraft.client.renderer.GlStateManager;
import net.minecraft.util.ResourceLocation;

/** Empty-hand interaction with the labelled GC panel at the middle seat. */
final class OrbitScreen extends GuiScreen {
    private static final int W = 246, H = 206, ROW = 28;
    private static final int INK = 0xff12212d, WHITE = 0xffeff9fd, MUTED = 0xffb5c9d0, AQUA = 0xff77e4d9;
    private static final OrbitSurface[] OPTIONS = OrbitSurface.values();
    private final ResourceLocation[] icons = new ResourceLocation[OPTIONS.length];

    OrbitScreen() {
        for (OrbitSurface body : OPTIONS)
            icons[body.ordinal()] = new ResourceLocation("galacticraftcore",
                    "textures/gui/celestialbodies/" + body.key + ".png");
    }

    private int row(int x, int y) {
        x -= (width - W) / 2;
        y -= (height - H) / 2 + 37;
        if (x < 10 || x >= W - 10 || y < 0 || y >= ROW * OPTIONS.length || y % ROW >= ROW - 2) return -1;
        return y / ROW;
    }

    @Override public void drawScreen(int x, int y, float time) {
        int hover = row(x, y);
        drawDefaultBackground();
        GlStateManager.pushMatrix();
        GlStateManager.translate((width - W) / 2, (height - H) / 2, 0);
        drawRect(0, 0, W, H, 0xff6d8994);
        drawRect(1, 1, W - 1, H - 1, INK);
        drawRect(11, 11, 14, 25, AQUA);
        fontRenderer.drawString("轨道调度", 22, 14, WHITE);
        String title = "双环站  /  停靠预览";
        fontRenderer.drawString(title, W - 13 - fontRenderer.getStringWidth(title), 14, MUTED);
        for (int i = 0; i < OPTIONS.length; ++i) {
            int top = 37 + i * ROW;
            OrbitSurface body = OPTIONS[i];
            boolean here = body == StationOrbit.view;
            drawRect(10, top, W - 10, top + ROW - 2, hover == i ? 0xff385564 : here ? 0xff21434c : 0xff213340);
            if (hover == i || here) drawRect(10, top, 12, top + ROW - 2, AQUA);
            GlStateManager.color(1, 1, 1, 1);
            mc.getTextureManager().bindTexture(icons[i]);
            drawModalRectWithCustomSizedTexture(20, top + 4, 0, 0, 18, 18, 18, 18);
            fontRenderer.drawString(body.title, 49, top + 9, WHITE);
            fontRenderer.drawString(body.feature, 89, top + 9, MUTED);
            String tag = here ? "当前" : "切换  >";
            fontRenderer.drawString(tag, W - 22 - fontRenderer.getStringWidth(tag), top + 9,
                    here || hover == i ? AQUA : MUTED);
        }
        fontRenderer.drawString("原地切换窗景与投影，地表航线保持不变", 13, H - 18, MUTED);
        GlStateManager.popMatrix();
        GlStateManager.color(1, 1, 1, 1);
    }

    @Override protected void mouseClicked(int x, int y, int button) {
        int i = row(x, y);
        if (button != 0 || i < 0) return;
        mc.player.sendChatMessage("/neorbit " + OPTIONS[i].key);
        mc.displayGuiScreen(null);
    }

    @Override public boolean doesGuiPauseGame() { return false; }
}
