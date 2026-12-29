package newearth.preview;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import net.minecraft.client.gui.GuiScreen;
import net.minecraft.client.renderer.GlStateManager;
import net.minecraft.client.renderer.RenderHelper;
import net.minecraft.item.ItemStack;
import net.minecraft.util.math.BlockPos;
import org.lwjgl.input.Mouse;

/** A right-click inventory manifest. The screen never edits counts or asks for a particular quantity. */
final class BuildScreen extends GuiScreen {
    private static final int PAPER = 0xffe4f1f5, DIM = 0xff92aebd, AQUA = 0xff68ecdd, GOLD = 0xffffc287;
    private static final int ROW = 21;
    private static final String[] SOURCES = {"基础工艺", "一阶", "二阶", "三阶", "四阶", "五阶"};
    private final BlockPos pos;
    private final List<StationBill.Line> visible = new ArrayList<>();
    private final ItemStack[] icons = StationBill.LINES.stream().map(StationBill.Line::icon).toArray(ItemStack[]::new);
    private int zone = -1, first, rows, u, v, w, h, rail, stride, ack = -1, timeout;
    private boolean missing = true;
    private LiftLink.Project display;

    BuildScreen(BlockPos pos) { this.pos = pos.toImmutable(); }
    @Override public boolean doesGuiPauseGame() { return false; }

    @Override public void initGui() {
        w = Math.min(430, width - 10);
        rows = Math.max(5, Math.min(10, (height - 103) / ROW));
        h = 93 + rows * ROW;
        rail = w < 360 ? 90 : 106;
        stride = (h - 43) / 9;
        u = (width - w) / 2;
        v = (height - h) / 2;
        refresh();
    }

    private void refresh() {
        display = LiftLink.snapshot;
        if (display == null) return;
        visible.clear();
        for (StationBill.Line line : StationBill.LINES) {
            int goal = line.required(zone);
            if (goal > 0 && (!missing || line.delivered(display.bill.amounts, zone) < goal)) visible.add(line);
        }
        first = Math.min(first, Math.max(0, visible.size() - rows));
    }

    void updated(int n) {
        if (n >= 0) { ack = n; timeout = 46; }
        refresh();
    }

    @Override public void updateScreen() {
        if (timeout > 0) timeout--;
        if (mc.player == null || mc.player.getDistanceSqToCenter(pos) > 36
                || mc.world.getBlockState(pos).getBlock() != LiftBlocks.terminal) mc.displayGuiScreen(null);
    }

    private void rect(int x, int y, int dx, int dy, int c) {
        if (dx > 0 && dy > 0) drawRect(u + x, v + y, u + x + dx, v + y + dy, c);
    }
    private void label(String text, int x, int y, int c) { fontRenderer.drawString(text, u + x, v + y, c); }
    private void number(String text, int x, int y, int c) {
        label(text, x - fontRenderer.getStringWidth(text), y, c);
    }
    private void center(String text, int x, int y, int c) {
        label(text, x - fontRenderer.getStringWidth(text) / 2, y, c);
    }
    private void bar(int x, int y, int length, int a, int b) {
        rect(x, y, length, 2, 0xff355160);
        if (a > 0) rect(x, y, Math.max(1, length * a / b), 2, AQUA);
    }

    @Override public void drawScreen(int mouseX, int mouseY, float delta) {
        drawDefaultBackground();
        if (display != LiftLink.snapshot) refresh();
        if (display == null) return;
        StationBill bill = display.bill;
        int mx = mouseX - u, my = mouseY - v;
        // Recessed GC-style alloy bezel, inset display, separate bank of section selectors.
        rect(-2, -2, w + 4, h + 4, 0xff111a23);
        rect(-1, -1, w + 2, h + 2, 0xff687887);
        rect(0, 0, w, h, 0xffc9d0d0);
        rect(2, 2, w - 4, h - 4, 0xff394958);
        rect(4, 4, w - 8, h - 8, 0xff0d1d2a);
        rect(4, 4, w - 8, 29, 0xff182f3f);
        rect(10, 11, 3, 13, AQUA);
        label("轨道工程", 19, 14, PAPER);
        if (!display.sites.isEmpty()) {
            String place = display.sites.get(0).planet.title;
            label(place + (display.installed ? "  /  已对接" : "  /  首梯"), 67, 14, DIM);
        }
        int n = bill.delivered(-1), target = StationBill.TOTAL[8];
        number(n + " / " + target, w - 32, 14, AQUA);
        center("×", w - 16, 14, mx >= w - 27 && my < 32 ? AQUA : PAPER);
        bar(10, 29, w - 20, n, target);
        rect(4, 34, rail - 4, h - 38, 0xff132737);
        for (int i = 0; i <= 8; i++) {
            int area = i - 1, y = 38 + i * stride;
            int count = bill.delivered(area), total = StationBill.TOTAL[i == 0 ? 8 : area];
            boolean selected = area == zone;
            boolean hover = mx >= 5 && mx < rail && my >= y && my < y + stride;
            if (selected || hover) rect(5, y, rail - 6, stride - 1, selected ? 0xff225161 : 0xff1f3a4d);
            if (selected) rect(5, y, 2, stride - 1, AQUA);
            int middle = y + (stride - 10) / 2;
            label(i == 0 ? "整站" : StationBill.ZONE[area], 12, middle, selected ? AQUA : PAPER);
            number(count == total ? "已齐" : count * 100 / total + "%", rail - 8, middle,
                    count == total ? AQUA : DIM);
            if (i > 0) bar(12, y + stride - 4, rail - 20, count, total);
        }
        int left = rail + 8, delivered = w - (w < 360 ? 56 : 72);
        label("物资", left + 3, 42, DIM);
        number("已交 / 需求", delivered, 42, DIM);
        number("还缺", w - 16, 42, DIM);
        StationBill.Line hovered = null;
        for (int row = 0; row < rows && row + first < visible.size(); row++) {
            StationBill.Line line = visible.get(row + first);
            int y = 55 + row * ROW, want = line.required(zone), given = line.delivered(bill.amounts, zone);
            int need = want - given;
            boolean over = mx >= left && mx < w - 10 && my >= y && my < y + ROW;
            rect(left - 3, y, w - left - 9, ROW - 1,
                    over ? 0xff274759 : (row & 1) == 0 ? 0xff162b3a : 0xff112432);
            if (over) hovered = line;
            String title = line.name;
            int limit = delivered - left - 24 - fontRenderer.getStringWidth("4096 / 4096") - 5;
            if (fontRenderer.getStringWidth(title) > limit)
                title = fontRenderer.trimStringToWidth(title, limit - 8) + "…";
            label(title, left + 21, y + 6, need == 0 ? DIM : PAPER);
            number(given + " / " + want, delivered, y + 6, need == 0 ? AQUA : DIM);
            number(need == 0 ? "已齐" : Integer.toString(need), w - 16, y + 6, need == 0 ? AQUA : GOLD);
        }
        RenderHelper.enableGUIStandardItemLighting();
        for (int row = 0; row < rows && row + first < visible.size(); row++)
            itemRender.renderItemAndEffectIntoGUI(icons[visible.get(first + row).offset / 8],
                    u + left, v + 57 + row * ROW);
        RenderHelper.disableStandardItemLighting();
        GlStateManager.disableLighting();
        GlStateManager.disableDepth();
        int last = Math.max(0, visible.size() - rows);
        if (last > 0) {
            int pixels = rows * ROW - 1, thumb = Math.max(9, pixels * rows / visible.size());
            rect(w - 9, 55, 2, pixels, 0xff29414e);
            rect(w - 9, 55 + (pixels - thumb) * first / last, 2, thumb, 0xff82c6d5);
        }
        if (visible.isEmpty()) {
            String status = display.paused ? "施工暂停" : display.installed ? "空间站已竣工"
                    : bill.complete() ? "正在对接" : zone > 0 && !bill.trusses() ? "已齐 · 待安装" : "本区物资已齐";
            center(status, (w + rail) / 2, h / 2, AQUA);
        }
        int bottom = h - 30;
        rect(left - 3, bottom, 52, 20, missing ? 0xff214c55 : 0xff263d4b);
        center(missing ? "只看缺料" : "全部物资", left + 23, bottom + 6, missing ? AQUA : PAPER);
        if (timeout > 0) label(ack == 0 ? "无可交物资" : "已交 " + ack, left + 57, bottom + 6, ack == 0 ? DIM : AQUA);
        else if (last > 0) label((first + 1) + "–" + Math.min(first + rows, visible.size()) + " / "
                + visible.size(), left + 57, bottom + 6, DIM);
        boolean enabled = canSubmit();
        rect(w - 89, bottom, 78, 20, enabled ? inSubmit(mx, my) ? 0xffa6fbef : 0xff65ddd3 : 0xff26404d);
        center(display.installed ? "已竣工" : display.paused ? "暂停" : bill.complete() ? "对接中"
                : zone == -1 ? "提交全部" : "提交本区", w - 50, bottom + 6, enabled ? 0xff08232c : DIM);
        if (hovered != null) {
            String source = hovered.id.getNamespace().replace("galacticraftcore", "GC")
                    .replace("galacticraftplanets", "GC").replace("galaxyspace", "GS")
                    .replace("extraplanets", "EP").replace("newearth", "NewEarth")
                    .replace("minecraft", "原版").replace("storagedrawers", "储物抽屉");
            List<String> tips = new ArrayList<>(Arrays.asList(hovered.name,
                    "§b" + source + "  ·  " + SOURCES[hovered.tier]));
            for (int z = 0; z < 8; z++) if (hovered.need[z] > 0 && (zone < 0 || zone == z))
                tips.add("§7" + StationBill.ZONE[z] + "   " + hovered.delivered(bill.amounts, z) + " / " + hovered.need[z]);
            if (hovered.battery) tips.add("§e仅接收空电池");
            if (mc.gameSettings.advancedItemTooltips) tips.add("§8" + hovered.key);
            drawHoveringText(tips, mouseX, mouseY);
        }
        GlStateManager.enableDepth();
    }

    private boolean canSubmit() {
        return display != null && !display.paused && !display.installed
                && display.bill.delivered(zone) < StationBill.TOTAL[zone < 0 ? 8 : zone];
    }

    private boolean inSubmit(int x, int y) { return x >= w - 89 && x < w - 11 && y >= h - 30 && y < h - 10; }

    @Override protected void mouseClicked(int x, int y, int button) throws IOException {
        if (button != 0) return;
        int a = x - u, b = y - v;
        if (a >= w - 27 && a < w && b > 3 && b < 32) mc.displayGuiScreen(null);
        else if (a >= 5 && a < rail && b >= 38 && b < 38 + 9 * stride) {
            zone = (b - 38) / stride - 1;
            first = timeout = 0;
            refresh();
        } else if (a >= rail + 5 && a < rail + 57 && b >= h - 30 && b < h - 10) {
            missing = !missing;
            first = 0;
            refresh();
        } else if (inSubmit(a, b) && canSubmit()) LiftLink.submit(pos, zone);
        else if (a >= w - 12 && a < w - 4 && b >= 55 && b < 55 + rows * ROW)
            scroll((b - 55) * visible.size() / (rows * ROW) - rows / 2);
    }

    private void scroll(int at) { first = Math.max(0, Math.min(visible.size() - rows, at)); }
    @Override public void handleMouseInput() throws IOException {
        super.handleMouseInput();
        int wheel = Mouse.getEventDWheel();
        if (wheel != 0) scroll(first - Integer.signum(wheel) * 3);
    }
}
