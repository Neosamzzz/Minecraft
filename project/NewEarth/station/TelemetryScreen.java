package newearth.preview;

import net.minecraft.client.gui.inventory.GuiContainer;
import net.minecraft.client.renderer.GlStateManager;
import net.minecraft.client.resources.I18n;
import net.minecraft.item.ItemStack;
import net.minecraft.util.ResourceLocation;
import net.minecraftforge.fml.relauncher.Side;
import net.minecraftforge.fml.relauncher.SideOnly;

/** The module's slot, and beside it what the unit is showing. */
@SideOnly(Side.CLIENT)
final class TelemetryScreen extends GuiContainer {
    private static final ResourceLocation PANEL = new ResourceLocation("textures/gui/container/dispenser.png");
    private static final int GREY = 0xFFC6C6C6, INK = 0x404040, FAINT = 0x6B6B6B, ALERT = 0x9A4A00;
    private static final int LEFT = 46, ROOM = 122;
    private final TelemetryMenu menu;

    TelemetryScreen(TelemetryMenu menu) {
        super(menu);
        this.menu = menu;
    }

    private Telemetry.Track shown() {
        TelemetryLink.Shown unit = TelemetryLink.unit(menu.tile.getWorld().provider.getDimension(), menu.tile.getPos());
        return unit == null ? null : TelemetryLink.tracks.get(unit.key);
    }

    @Override protected void drawGuiContainerBackgroundLayer(float ticks, int mouseX, int mouseY) {
        GlStateManager.color(1, 1, 1, 1);
        mc.getTextureManager().bindTexture(PANEL);
        drawTexturedModalRect(guiLeft, guiTop, 0, 0, xSize, ySize);
        drawRect(guiLeft + 61, guiTop + 16, guiLeft + 115, guiTop + 70, GREY);
        GlStateManager.color(1, 1, 1, 1);
        drawTexturedModalRect(guiLeft + TelemetryMenu.SLOT_X - 1, guiTop + TelemetryMenu.SLOT_Y - 1, 7, 83, 18, 18);
        Telemetry.Track t = shown();
        if (t == null || t.reading.percent < 0) return;
        int x = guiLeft + LEFT, y = guiTop + 53;
        drawRect(x, y, x + ROOM, y + 4, 0xFF8B8B8B);
        drawRect(x, y, x + ROOM * t.reading.percent / 100, y + 4, t.reading.present ? 0xFF3F7F4F : 0xFF6B6B6B);
    }

    private void line(String text, int y, int ink) { fontRenderer.drawString(fontRenderer.trimStringToWidth(text, ROOM), LEFT, y, ink); }

    private void right(String text, int y, int ink) { fontRenderer.drawString(text, LEFT + ROOM - fontRenderer.getStringWidth(text), y, ink); }

    @Override protected void drawGuiContainerForegroundLayer(int mouseX, int mouseY) {
        fontRenderer.drawString("遥感装置", 8, 6, INK);
        fontRenderer.drawString(I18n.format("container.inventory"), 8, 73, INK);
        ItemStack module = menu.getSlot(0).getStack();
        boolean blank = !module.isEmpty() && TelemetryLink.remembered(module) == null;
        Telemetry.Track t = shown();
        if (t == null) {
            line(module.isEmpty() ? "放入绑定好的频率模块" : blank ? "模块还没有绑定" : "正在读取", 30, INK);
            if (module.isEmpty() || blank) {
                line("拿着模块右键火箭、车、", 44, FAINT);
                line("采矿机或玩家来绑定", 55, FAINT);
            }
            return;
        }
        Telemetry.Reading r = t.reading;
        TelemetryLink.Shown unit = TelemetryLink.unit(menu.tile.getWorld().provider.getDimension(), menu.tile.getPos());
        // A target nobody put in needs an explanation.
        if (unit.auto) right(blank ? "模块是空白的" : "自动看旁边的停机坪", 6, FAINT);
        else if (module.isEmpty()) right("沿用以前的绑定", 6, FAINT);
        line(TelemetryLink.text(r.title.isEmpty() ? "目标" : r.title), 19, INK);
        line(r.status + (t.age.isEmpty() ? "" : "  " + t.age), 30, r.live ? ALERT : FAINT);
        if (r.percent >= 0) {
            line(r.gauge, 42, FAINT);
            right(r.amount, 42, INK);
        }
        if (!r.place.isEmpty()) line((r.present ? "" : "最后在") + r.place, r.percent >= 0 ? 60 : 42, FAINT);
    }

    @Override public void drawScreen(int mouseX, int mouseY, float ticks) {
        drawDefaultBackground();
        super.drawScreen(mouseX, mouseY, ticks);
        renderHoveredToolTip(mouseX, mouseY);
    }
}
