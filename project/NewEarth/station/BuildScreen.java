package newearth.preview;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import net.minecraft.client.gui.inventory.GuiContainer;
import net.minecraft.client.renderer.GlStateManager;
import net.minecraft.client.renderer.RenderHelper;
import net.minecraft.inventory.ClickType;
import net.minecraft.inventory.Slot;
import net.minecraft.item.ItemStack;
import org.lwjgl.input.Mouse;
import static newearth.preview.StationStyle.*;

/** The manifest is read-only. Only the intake and individual player slots accept deliveries. */
final class BuildScreen extends GuiContainer {
    private static final int PAPER = SOLID | BONE, DIM = SOLID | DUST, LIVE = SOLID | ORANGE, BASE = SOLID | INK,
            CARD = SOLID | PLATE, LIFTED = SOLID | RAISED, EDGE = SOLID | LINE;
    private static final int ROW = 20, TOP = 55;
    private static final String[] SOURCES = {"基础工艺", "一阶", "二阶", "三阶", "四阶", "五阶"};
    private final BuildMenu menu;
    private final List<StationBill.Line> visible = new ArrayList<>();
    private final ItemStack[] icons = StationBill.LINES.stream().map(StationBill.Line::icon).toArray(ItemStack[]::new);
    private int first, rows, rail, stride, edge, bagX, bagY, dropX, dropY, ack, timeout;
    private boolean missing = true, wide, pickedUp, handled;
    private LiftLink.Project display;
    private StationBill.Line hover;
    private net.minecraft.client.gui.GuiTextField editor;
    private String problem;

    BuildScreen(BuildMenu menu) {
        super(menu);
        this.menu = menu;
    }

    @Override public void initGui() {
        stopEditing();
        wide = width >= 505;
        xSize = Math.min(wide ? 550 : 425, width - 10);
        int footer = wide ? 15 : 113;
        rows = Math.max(3, Math.min(11, (height - TOP - footer - 10) / ROW));
        ySize = TOP + ROW * rows + footer;
        rail = xSize < 360 ? 80 : 94;
        stride = (ySize - 43) / 9;
        edge = xSize - (wide ? 188 : 5);
        bagX = xSize - 174;
        bagY = ySize - 88;
        dropX = wide ? bagX + 80 : (rail + bagX) / 2;
        dropY = wide ? (bagY + 12) / 2 : bagY + 34;
        super.initGui();
        Slot input = menu.getSlot(0);
        input.xPos = dropX - 8;
        input.yPos = dropY - 8;
        for (int i = 0; i < 36; i++) {
            Slot slot = menu.getSlot(i + 1);
            slot.xPos = bagX + i % 9 * 18;
            slot.yPos = bagY + i / 9 * 18 + (i >= 27 ? 5 : 0);
        }
        refresh();
    }

    private void refresh() {
        display = LiftLink.snapshot;
        visible.clear();
        if (display == null) return;
        for (StationBill.Line line : StationBill.LINES) {
            int goal = line.required(menu.zone);
            if (goal > 0 && (!missing || line.delivered(display.bill.amounts, menu.zone) < goal)) visible.add(line);
        }
        scroll(first);
    }

    void updated(int n) {
        if (n >= 0) { ack = n; timeout = 40; }
        refresh();
    }

    @Override public void updateScreen() {
        super.updateScreen();
        if (timeout > 0) timeout--;
        if (editor != null) editor.updateCursorCounter();
    }

    private void rect(int x, int y, int dx, int dy, int c) {
        if (dx > 0 && dy > 0) drawRect(guiLeft + x, guiTop + y, guiLeft + x + dx, guiTop + y + dy, c);
    }
    private void label(String text, int x, int y, int c) {
        fontRenderer.drawString(text, guiLeft + x, guiTop + y, c);
    }
    private void number(String text, int x, int y, int c) {
        label(text, x - fontRenderer.getStringWidth(text), y, c);
    }
    private void center(String text, int x, int y, int c) {
        label(text, x - fontRenderer.getStringWidth(text) / 2, y, c);
    }
    private void bar(int x, int y, int length, int a, int b) {
        rect(x, y, length, 2, LIFTED);
        if (a > 0) rect(x, y, Math.max(1, length * a / b), 2, a >= b ? DIM : PAPER);
    }

    @Override public void drawScreen(int x, int y, float delta) {
        hover = null;
        drawDefaultBackground();
        super.drawScreen(x, y, delta);
        if (editor != null) {
            editor.drawTextBox();
            if (problem != null) drawHoveringText(problem, guiLeft + 72, guiTop + 32);
            return;
        }
        if (!mc.player.inventory.getItemStack().isEmpty()) return;
        if (hover != null) {
            String source = hover.id.getNamespace().replace("galacticraftcore", "GC")
                    .replace("galacticraftplanets", "GC").replace("galaxyspace", "GS")
                    .replace("extraplanets", "EP").replace("newearth", "NewEarth")
                    .replace("minecraft", "原版").replace("storagedrawers", "储物抽屉");
            List<String> tips = new ArrayList<>(Arrays.asList(hover.name, "§b" + source + "  ·  " + SOURCES[hover.tier]));
            for (int z = 0; z < StationBill.ZONES; z++) if (hover.need[z] > 0 && (menu.zone < 0 || menu.zone == z))
                tips.add("§7" + StationBill.ZONE[z] + "   " + hover.delivered(display.bill.amounts, z) + " / " + hover.need[z]);
            if (hover.battery) tips.add("§e仅接收空电池");
            if (mc.gameSettings.advancedItemTooltips) tips.add("§8" + hover.key);
            drawHoveringText(tips, x, y);
        } else if (overInput(x, y)) drawHoveringText(Arrays.asList("交料口", "§7左键整组  ·  右键单件", "§7Shift + 点击背包物品"), x, y);
        else renderHoveredToolTip(x, y);
    }

    @Override protected void drawGuiContainerBackgroundLayer(float delta, int mouseX, int mouseY) {
        if (display != LiftLink.snapshot) refresh();
        int mx = mouseX - guiLeft, my = mouseY - guiTop;
        int w = xSize, h = ySize;
        rect(-1, -1, w + 2, h + 2, EDGE);
        rect(0, 0, w, h, BASE);
        label("轨道工程", 11, 14, PAPER);
        if (mx >= w - 27 && mx < w && my > 3 && my < 32) rect(w - 25, 9, 18, 17, LIFTED);
        center("×", w - 16, 14, PAPER);
        if (display == null) return;
        StationBill bill = display.bill;
        int local = localSite();
        if (editor != null) {
            if (local < 0) { stopEditing(); return; }
            rect(w - 104, 8, 43, 18, PAPER);
            center("保存", w - 83, 14, BASE);
            center("取消", w - 44, 14, DIM);
        } else if (local >= 0) {
            LiftSite site = display.sites.get(local);
            label(fontRenderer.trimStringToWidth(site.label(), w - 225), 67, 14, PAPER);
            rect(w - 154, 8, 42, 18, mx >= w - 154 && mx < w - 112 && my >= 8 && my < 26 ? LIFTED : CARD);
            center("改名", w - 133, 14, PAPER);
        }
        int n = bill.delivered(-1), target = StationBill.TOTAL[StationBill.ZONES];
        if (editor == null && display.installed) {
            int here = localSite();
            String status = display.target > 0 ? display.sailing > 0 ? "航行 " + display.sailing / 20 + "s"
                    : display.target == here ? "取消 " + display.countdown / 20 + "s" : "调度中"
                    : here == 0 ? "本梯已接通" : "调至本梯";
            // Bone is a button, orange a countdown that a click cancels, bare text a fact.
            boolean call = here > 0 && display.target < 0, cancel = here > 0 && display.target == here && display.sailing == 0;
            if (call || cancel) rect(w - 105, 8, 76, 18, cancel || mx >= w - 105 && mx < w - 29 && my >= 8 && my < 26 ? LIVE : PAPER);
            center(status, w - 67, 14, call || cancel ? BASE : display.target > 0 ? LIVE : DIM);
        } else if (editor == null) number(StationStyle.number(n) + " / " + StationStyle.number(target), w - 32, 14, PAPER);
        bar(10, 29, w - 20, n, target);
        rect(4, 34, rail - 4, h - 38, CARD);
        for (int i = 0; i <= StationBill.ZONES; i++) {
            int area = i - 1, y = 38 + i * stride;
            int count = bill.delivered(area), total = StationBill.TOTAL[i == 0 ? StationBill.ZONES : area];
            boolean selected = area == menu.zone;
            boolean active = mx >= 5 && mx < rail && my >= y && my < y + stride;
            if (selected || active) rect(5, y, rail - 6, stride - 1, selected ? PAPER : LIFTED);
            int middle = y + (stride - 10) / 2;
            label(i == 0 ? "整站" : StationBill.ZONE[area], 11, middle, selected ? BASE : PAPER);
            number(count == total ? "已齐" : count * 100 / total + "%", rail - 8, middle,
                    selected ? BASE : DIM);
            if (i > 0 && !selected) bar(11, y + stride - 4, rail - 19, count, total);
        }
        table(bill, mx, my);
        inventory(bill, overInput(mouseX, mouseY));
        GlStateManager.color(1, 1, 1, 1);
    }

    private void table(StationBill bill, int mx, int my) {
        int left = rail + 8, delivered = edge - 54;
        label("物资", left + 3, 41, DIM);
        rect(left + 28, 36, 48, 16, mx >= left + 28 && mx < left + 76 && my >= 36 && my < 52 ? EDGE : LIFTED);
        center(missing ? "只看缺料" : "全部物资", left + 52, 40, PAPER);
        number("已交 / 需求", delivered, 41, DIM);
        number("还缺", edge - 13, 41, DIM);
        for (int row = 0; row < rows && row + first < visible.size(); row++) {
            StationBill.Line line = visible.get(row + first);
            int y = TOP + row * ROW, want = line.required(menu.zone), given = line.delivered(bill.amounts, menu.zone);
            int need = want - given;
            boolean over = mx >= left && mx < edge - 10 && my >= y && my < y + ROW;
            rect(left - 3, y, edge - left - 6, ROW - 1,
                    over ? LIFTED : (row & 1) == 0 ? CARD : BASE);
            if (over) hover = line;
            String title = line.name;
            String count = given + " / " + want;
            int limit = delivered - left - 24 - fontRenderer.getStringWidth(count) - 5;
            if (fontRenderer.getStringWidth(title) > limit)
                title = fontRenderer.trimStringToWidth(title, limit - 8) + "…";
            label(title, left + 21, y + 6, need == 0 ? DIM : PAPER);
            number(count, delivered, y + 6, DIM);
            number(need == 0 ? "已齐" : Integer.toString(need), edge - 13, y + 6, need == 0 ? DIM : PAPER);
        }
        RenderHelper.enableGUIStandardItemLighting();
        for (int row = 0; row < rows && row + first < visible.size(); row++)
            itemRender.renderItemAndEffectIntoGUI(icons[visible.get(first + row).offset / StationBill.ZONES],
                    guiLeft + left, guiTop + TOP + 2 + row * ROW);
        RenderHelper.disableStandardItemLighting();
        GlStateManager.disableLighting();
        GlStateManager.disableDepth();
        int last = Math.max(0, visible.size() - rows);
        if (last > 0) {
            int pixels = rows * ROW - 1, thumb = Math.max(9, pixels * rows / visible.size());
            rect(edge - 7, TOP, 2, pixels, LIFTED);
            rect(edge - 7, TOP + (pixels - thumb) * first / last, 2, thumb, DIM);
        }
        if (visible.isEmpty()) {
            String status = display.paused ? "施工暂停" : display.installed ? "空间站已竣工"
                    : bill.complete() ? "正在对接" : menu.zone > 0 && !bill.trusses() ? "已齐 · 待安装" : "本区物资已齐";
            center(status, (edge + rail) / 2, TOP + rows * ROW / 2, display.paused ? LIVE : PAPER);
        }
    }

    private void inventory(StationBill bill, boolean over) {
        if (wide) rect(edge, 34, xSize - edge - 4, ySize - 38, CARD);
        else rect(rail + 1, bagY - 21, xSize - rail - 5, 105, CARD);
        int room = StationBill.TOTAL[menu.zone < 0 ? StationBill.ZONES : menu.zone] - bill.delivered(menu.zone);
        ItemStack held = mc.player.inventory.getItemStack();
        int able = display.paused || display.installed ? 0 : bill.accept(held, menu.zone, true);
        boolean accepting = room > 0 && !display.paused && !display.installed;
        int accent = !accepting ? DIM : held.isEmpty() ? PAPER : able > 0 ? LIVE : DIM;
        String status = display.paused ? "暂停" : display.installed ? "已竣工" : room == 0 ? "已齐"
                : !held.isEmpty() ? able > 0 ? "可交 " + able : "不接收"
                : timeout > 0 ? ack > 0 ? "已交 " + ack : "不接收" : "缺 " + room;
        center("交料口", dropX, dropY - 36, PAPER);
        center(status, dropX, dropY + 26, accent);
        rect(dropX - 19, dropY - 19, 38, 38, EDGE);
        rect(dropX - 18, dropY - 18, 36, 36, over ? LIFTED : BASE);
        for (int i : new int[]{-1, 1}) for (int j : new int[]{-1, 1}) {
            rect(dropX + (i < 0 ? -19 : 11), dropY + (j < 0 ? -19 : 17), 8, 2, accent);
            rect(dropX + (i < 0 ? -19 : 17), dropY + (j < 0 ? -19 : 11), 2, 8, accent);
        }
        if (accepting) {
            for (int i = 0; i < 2; i++) {
                int y = dropY + (i == 0 ? -4 : 3);
                for (int j = 0; j < 5; j++) {
                    int color = i == 1 ? accent : EDGE;
                    rect(dropX - 7 + j, y + j, 2, 2, color);
                    rect(dropX + 5 - j, y + j, 2, 2, color);
                }
                rect(dropX - 2, y + 5, 4, 2, i == 1 ? accent : EDGE);
            }
        } else rect(dropX - 5, dropY - 1, 10, 2, DIM);
        label("背包", bagX, bagY - 14, PAPER);
        number("Shift + 点击", bagX + 160, bagY - 14, DIM);
        for (int i = 1; i < menu.inventorySlots.size(); i++) {
            Slot slot = menu.getSlot(i);
            int x = slot.xPos, y = slot.yPos;
            boolean needed = accepting && slot.getHasStack() && bill.accept(slot.getStack(), menu.zone, true) > 0;
            rect(x - 1, y - 1, 18, 18, BASE);
            rect(x, y, 16, 16, needed ? SOLID | EMBER : i >= 28 ? EDGE : LIFTED);
            if (needed) rect(x, y + 15, 16, 1, LIVE);
        }
    }

    private boolean overInput(int x, int y) {
        return Math.abs(x - guiLeft - dropX) < 20 && Math.abs(y - guiTop - dropY) < 20;
    }

    private void deposit(int button) {
        handleMouseClick(menu.getSlot(0), 0, button, ClickType.PICKUP);
    }

    private void stopEditing() {
        if (editor != null) org.lwjgl.input.Keyboard.enableRepeatEvents(false);
        editor = null;
        problem = null;
    }

    @Override public void onGuiClosed() {
        stopEditing();
        super.onGuiClosed();
    }

    private void saveName() {
        int index = localSite();
        if (index < 0) { stopEditing(); return; }
        String value = editor.getText().trim();
        problem = display.sites.get(index).validateName(value, display.sites);
        if (problem != null) return;
        LiftLink.rename(menu.windowId, value);
        stopEditing();
    }

    @Override protected void keyTyped(char ch, int key) throws IOException {
        if (editor == null) { super.keyTyped(ch, key); return; }
        if (key == org.lwjgl.input.Keyboard.KEY_ESCAPE) stopEditing();
        else if (key == org.lwjgl.input.Keyboard.KEY_RETURN || key == org.lwjgl.input.Keyboard.KEY_NUMPADENTER) saveName();
        else if (editor.textboxKeyTyped(ch, key)) problem = null;
    }

    private int localSite() {
        if (display == null) return -1;
        for (int i = 0; i < display.sites.size(); i++) {
            LiftSite site = display.sites.get(i);
            if (site.dimension == mc.player.dimension && site.terminal().equals(menu.terminal())) return i;
        }
        return -1;
    }

    @Override protected void mouseClicked(int x, int y, int button) throws IOException {
        int a = x - guiLeft, b = y - guiTop;
        handled = true;
        pickedUp = false;
        if (editor != null) {
            if (button == 0 && b >= 8 && b < 26 && a >= xSize - 104 && a < xSize - 61) saveName();
            else if (button == 0 && b >= 8 && b < 26 && a >= xSize - 61) stopEditing();
            else editor.mouseClicked(x, y, button);
            return;
        }
        if (button == 0 && a >= xSize - 154 && a < xSize - 112 && b >= 8 && b < 26
                && localSite() >= 0 && mc.player.inventory.getItemStack().isEmpty()) {
            editor = new net.minecraft.client.gui.GuiTextField(0, fontRenderer, guiLeft + 65, guiTop + 8, xSize - 178, 18);
            editor.setMaxStringLength(LiftSite.MAX_NAME);
            editor.setText(display.sites.get(localSite()).alias);
            editor.setCanLoseFocus(false);
            editor.setFocused(true);
            editor.setSelectionPos(0);
            org.lwjgl.input.Keyboard.enableRepeatEvents(true);
            return;
        }
        if (button == 0 && display != null && display.installed && a >= xSize - 105 && a < xSize - 29
                && b >= 8 && b < 26) {
            int here = localSite();
            if (here > 0 && (display.target < 0 || display.target == here && display.sailing == 0))
                mc.playerController.sendEnchantPacket(menu.windowId, display.target == here ? 11 : 10);
            return;
        }
        if (button == 0 && a >= xSize - 27 && a < xSize && b > 3 && b < 32) {
            mc.player.closeScreen();
        } else if (button == 0 && a >= 5 && a < rail && b >= 38 && b < 38 + 9 * stride) {
            int action = (b - 38) / stride;
            if (menu.enchantItem(mc.player, action)) {
                mc.playerController.sendEnchantPacket(menu.windowId, action);
                first = timeout = 0;
                refresh();
            }
        } else if (button == 0 && a >= rail + 36 && a < rail + 84 && b >= 36 && b < 52) {
            missing = !missing;
            first = 0;
            refresh();
        } else if (button == 0 && a >= edge - 9 && a < edge && b >= TOP && b < TOP + rows * ROW) {
            scroll((b - TOP) * visible.size() / (rows * ROW) - rows / 2);
        } else if (overInput(x, y)) {
            if (button == 0 || button == 1) deposit(button);
        } else {
            handled = false;
            boolean empty = mc.player.inventory.getItemStack().isEmpty();
            super.mouseClicked(x, y, button);
            pickedUp = button == 0 && empty && !mc.player.inventory.getItemStack().isEmpty();
        }
    }

    @Override protected void mouseReleased(int x, int y, int button) {
        if (handled) { handled = false; return; }
        // Vanilla handles pick-then-place. Also support pressing on the source stack,
        // dragging directly to the enlarged intake and releasing without a second click.
        boolean drop = pickedUp && button == 0 && overInput(x, y);
        pickedUp = false;
        super.mouseReleased(x, y, button);
        if (drop && !mc.player.inventory.getItemStack().isEmpty()) deposit(0);
    }

    private void scroll(int at) { first = Math.max(0, Math.min(visible.size() - rows, at)); }
    @Override public void handleMouseInput() throws IOException {
        super.handleMouseInput();
        int wheel = Mouse.getEventDWheel();
        if (wheel != 0) scroll(first - Integer.signum(wheel) * 3);
    }
}
