package newearth.preview;

import java.io.IOException;
import net.minecraft.client.gui.inventory.GuiContainer;
import net.minecraft.inventory.Slot;
import static newearth.preview.FreightMenu.*;
import static newearth.preview.StationProject.CAPACITY;
import static newearth.preview.StationStyle.*;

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
            if (menu.available && dy >= 178 && dy < 196 && button == 0 && mc.player.inventory.getItemStack().isEmpty())
                select(AUTO);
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
        drawRect(x - 1, y - 1, x + xSize + 1, y + ySize + 1, SOLID | LINE);
        drawRect(x, y, x + xSize, y + ySize, SOLID | INK);
        fontRenderer.drawString("随梯货舱", x + 8, y + 7, BONE);
        int[] filled = new int[PAGES];
        int used = 0;
        for (int i = 0; i < CAPACITY; i++) if (menu.getSlot(i).getHasStack()) {
            filled[i / PAGE_SIZE]++;
            used++;
        }
        for (int i = 0; i <= SORT; i++) {
            int left = x + 70 + i * 18, right = left + (i == SORT ? 28 : 17);
            boolean hover = mouseX >= left && mouseX < right && mouseY >= y + 3 && mouseY < y + 19, open = i == menu.page;
            drawRect(left, y + 3, right, y + 19, SOLID | (open ? BONE : hover ? LINE : PLATE));
            // How full each sheet is, without having to open it.
            if (i < PAGES && filled[i] > 0)
                drawRect(left, y + 17, left + Math.max(1, 17 * filled[i] / PAGE_SIZE), y + 19, SOLID | (open ? ORANGE : DUST));
            String label = i == SORT ? "整理" : String.valueOf(i + 1);
            fontRenderer.drawString(label, (left + right - fontRenderer.getStringWidth(label)) / 2, y + 6, open ? INK : BONE);
        }
        for (Slot slot : menu.inventorySlots) {
            if (!slot.isEnabled()) continue;
            int a = x + slot.xPos, b = y + slot.yPos;
            drawRect(a, b, a + 16, b + 16, SOLID | (slot.slotNumber < CAPACITY ? RAISED : PLATE));
        }
        fontRenderer.drawString("背包", x + 8, y + 135, DUST);
        String count = "已用 " + used + " / " + CAPACITY;
        fontRenderer.drawString(count, x + 168 - fontRenderer.getStringWidth(count), y + 135, BONE);
        int left = x + 178;
        fontRenderer.drawString("储液罐", left, y + 7, BONE);
        String each = "每罐 32 桶";
        fontRenderer.drawString(each, left + 104 - fontRenderer.getStringWidth(each), y + 7, DUST);
        for (int i = 0; i < FreightTanks.COUNT; i++) {
            int top = y + 20 + i * 39;
            net.minecraftforge.fluids.FluidStack fluid = menu.fluids.tanks[i].getFluid();
            int amount = fluid == null ? 0 : fluid.amount;
            boolean hover = mouseX >= left && mouseX < left + 104 && mouseY >= top && mouseY < top + 39;
            drawRect(left, top, left + 104, top + 37, SOLID | (hover ? RAISED : PLATE));
            String name = fluid == null ? "空罐" : fluid.getLocalizedName();
            fontRenderer.drawString(fontRenderer.trimStringToWidth(name, 82), left + 5, top + 4, amount > 0 ? BONE : DUST);
            String number = String.valueOf(i + 1);
            fontRenderer.drawString(number, left + 99 - fontRenderer.getStringWidth(number), top + 4, DUST);
            if (amount > 0) fontRenderer.drawString(StationStyle.number(amount) + " mB", left + 5, top + 16, DUST);
            drawRect(left + 5, top + 29, left + 99, top + 33, SOLID | INK);
            if (amount > 0) {
                int level = Math.max(1, (int)(94L * amount / FreightTanks.LIMIT));
                drawRect(left + 5, top + 29, left + 5 + level, top + 33, SOLID | BONE);
                drawRect(left + 4 + level, top + 29, left + 5 + level, top + 33, SOLID | ORANGE);
            }
        }
        drawRect(left, y + 178, left + 104, y + 196, SOLID | (menu.automatic ? RAISED : PLATE));
        String mode = menu.available && mc.player.inventory.getItemStack().isEmpty()
                ? (menu.automatic ? "卸货返航  开" : "卸货返航  关") : "手持容器左存右取";
        fontRenderer.drawString(mode, left + 5, y + 183, menu.automatic ? BONE : DUST);
        boolean send = mouseX >= left && mouseX < left + 104 && mouseY >= y + 198 && mouseY < y + 222;
        drawRect(left, y + 198, left + 104, y + 222, SOLID | (send ? ORANGE : BONE));
        String route = mc.player.dimension == (LiftLink.view == null ? Integer.MIN_VALUE : LiftLink.view.orbit)
                ? "无人下行" : "无人上行";
        fontRenderer.drawString(route, left + 52 - fontRenderer.getStringWidth(route) / 2, y + 206, INK);
    }
}
