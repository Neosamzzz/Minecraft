package newearth.preview;

import java.io.IOException;
import net.minecraft.client.gui.inventory.GuiContainer;
import net.minecraft.inventory.Slot;
import static newearth.preview.FreightMenu.*;
import static newearth.preview.StationProject.CAPACITY;

final class FreightScreen extends GuiContainer {
    private final FreightMenu menu;

    FreightScreen(FreightMenu menu) {
        super(menu);
        this.menu = menu;
        xSize = 176;
        ySize = 228;
    }

    @Override public void initGui() {
        super.initGui();
        positionSlots();
    }

    private void positionSlots() {
        for (int i = 0; i < CAPACITY; i++)
            menu.getSlot(i).xPos = i / PAGE_SIZE == menu.page ? 8 + i % 9 * 18 : -10000;
    }

    void select(int action) {
        if (action != SORT) {
            if (!menu.enchantItem(mc.player, action)) return;
            positionSlots();
        }
        mc.playerController.sendEnchantPacket(menu.windowId, action);
    }

    @Override protected void mouseClicked(int x, int y, int button) throws IOException {
        int dx = x - guiLeft - 70, dy = y - guiTop;
        if (button == 0 && dy >= 3 && dy < 19 && dx >= 0 && dx < 100) {
            if (dx < 72) select(dx / 18);
            else if (mc.player.inventory.getItemStack().isEmpty()) select(SORT);
            return;
        }
        super.mouseClicked(x, y, button);
    }

    @Override public void drawScreen(int x, int y, float delta) {
        drawDefaultBackground();
        super.drawScreen(x, y, delta);
        renderHoveredToolTip(x, y);
    }

    @Override protected void drawGuiContainerBackgroundLayer(float delta, int mouseX, int mouseY) {
        int x = guiLeft, y = guiTop;
        drawRect(x, y, x + xSize, y + ySize, 0xff101e2c);
        drawRect(x, y, x + xSize, y + 1, 0xff73e1dc);
        fontRenderer.drawString("随梯货舱", x + 8, y + 7, 0xffe0f4fa);
        for (int i = 0; i <= SORT; i++) {
            int left = x + 70 + i * 18, right = left + (i == SORT ? 28 : 17);
            boolean hover = mouseX >= left && mouseX < right && mouseY >= y + 3 && mouseY < y + 19;
            drawRect(left, y + 3, right, y + 19, i == menu.page ? 0xff207a81 : hover ? 0xff386079 : 0xff233d52);
            String label = i == SORT ? "整理" : String.valueOf(i + 1);
            fontRenderer.drawString(label, (left + right - fontRenderer.getStringWidth(label)) / 2, y + 7, 0xffe9fbff);
        }
        int used = 0;
        for (Slot slot : menu.inventorySlots) {
            boolean cargo = slot.slotNumber < CAPACITY;
            if (cargo && slot.getHasStack()) used++;
            if (!slot.isEnabled()) continue;
            int a = x + slot.xPos, b = y + slot.yPos;
            drawRect(a, b, a + 16, b + 16, cargo ? 0xff294259 : 0xff223548);
        }
        fontRenderer.drawString("背包", x + 8, y + 135, 0xffb5cbdc);
        String count = used + " / " + CAPACITY;
        fontRenderer.drawString(count, x + 168 - fontRenderer.getStringWidth(count), y + 135, 0xff77dedb);
    }
}
