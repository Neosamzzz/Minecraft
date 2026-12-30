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
        xSize = 288;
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
        if (action < PAGES) {
            if (!menu.enchantItem(mc.player, action)) return;
            positionSlots();
        }
        mc.playerController.sendEnchantPacket(menu.windowId, action);
    }

    @Override protected void mouseClicked(int x, int y, int button) throws IOException {
        int dx = x - guiLeft - 70, dy = y - guiTop;
        if (x >= guiLeft + 178 && x < guiLeft + 282 && button <= 1) {
            if (dy >= 20 && dy < 176 && mc.player.inventory.getItemStack().getCount() == 1)
                select((button == 0 ? FILL : DRAIN) + (dy - 20) / 39);
            if (dy >= 198 && dy < 222 && button == 0 && mc.player.inventory.getItemStack().isEmpty())
                select(SEND);
            return;
        }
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
        int left = x + 178;
        fontRenderer.drawString("储液罐   32 B / 罐", left + 3, y + 7, 0xffb5cbdc);
        for (int i = 0; i < FreightTanks.COUNT; i++) {
            int top = y + 20 + i * 39;
            net.minecraftforge.fluids.FluidStack fluid = menu.fluids.tanks[i].getFluid();
            int amount = fluid == null ? 0 : fluid.amount;
            boolean hover = mouseX >= left && mouseX < left + 104 && mouseY >= top && mouseY < top + 39;
            drawRect(left, top, left + 104, top + 37, hover ? 0xff305068 : 0xff1b3043);
            String name = fluid == null ? "空" : fluid.getLocalizedName();
            fontRenderer.drawString((i + 1) + "  " + fontRenderer.trimStringToWidth(name, 76), left + 5, top + 4, 0xffe0f4fa);
            fontRenderer.drawString(amount + " mB", left + 5, top + 16, 0xff92c3d4);
            drawRect(left + 5, top + 29, left + 99, top + 33, 0xff101e2c);
            if (amount > 0) drawRect(left + 5, top + 29,
                    left + 5 + Math.max(1, 94 * amount / FreightTanks.LIMIT), top + 33, 0xff62d6cd);
        }
        fontRenderer.drawString("单桶  左存  右取", left + 4, y + 181, 0xffb5cbdc);
        boolean send = mouseX >= left && mouseX < left + 104 && mouseY >= y + 198 && mouseY < y + 222;
        drawRect(left, y + 198, left + 104, y + 222, send ? 0xff218d90 : 0xff196268);
        String route = mc.player.dimension == (LiftLink.view == null ? Integer.MIN_VALUE : LiftLink.view.orbit)
                ? "无人下行" : "无人上行";
        fontRenderer.drawString(route, left + 52 - fontRenderer.getStringWidth(route) / 2, y + 206, 0xffe9fbff);
    }
}
