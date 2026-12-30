package newearth.preview;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.client.Minecraft;
import net.minecraft.client.audio.PositionedSoundRecord;
import net.minecraft.client.gui.GuiScreen;
import net.minecraft.client.gui.GuiTextField;
import net.minecraft.init.SoundEvents;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.nbt.NBTTagList;
import net.minecraft.util.math.BlockPos;
import org.lwjgl.input.Keyboard;
import org.lwjgl.input.Mouse;
import static newearth.preview.StationStyle.*;

/** What a telemetry unit watches, which unit a display shows, or what a module remembers. The server fills it in. */
final class TelemetryPanel extends GuiScreen {
    private static final int LEFT = 122;

    private static final class Line {
        final String text, detail;
        final byte icon;
        final boolean head, live, now;
        final NBTTagCompound link;
        int y;
        Line(String head) { this(head, "", (byte)0, true, false, false, null); }
        Line(String text, String detail, byte icon, boolean head, boolean live, boolean now, NBTTagCompound link) {
            this.text = text;
            this.detail = detail;
            this.icon = icon;
            this.head = head;
            this.live = live;
            this.now = now;
            this.link = link;
        }
        int height() { return head ? 13 : link == null ? 14 : 20; }
    }

    private final byte type;
    private final int w, h;
    private NBTTagCompound data;
    private Telemetry.Unit unit;
    private Telemetry.Reading reading;
    private final List<Line> lines = new ArrayList<>();
    private int scroll, cursor = -1, ticks;
    private GuiTextField naming;

    private TelemetryPanel(NBTTagCompound data) {
        type = data.getByte("Type");
        w = type == TelemetryLink.DEVICE ? 332 : type == TelemetryLink.MODULE ? 196 : 220;
        h = type == TelemetryLink.DEVICE ? 220 : type == TelemetryLink.MODULE ? 136 : 190;
        fill(data);
        // Open on the row in use, not at the top of a long list.
        for (int i = 0; i < lines.size(); i++) if (lines.get(i).now) while (scroll < i && !visible(i)) scroll++;
    }

    static void show(NBTTagCompound data) {
        Minecraft mc = Minecraft.getMinecraft();
        if (data.getBoolean("Open")) {
            mc.displayGuiScreen(new TelemetryPanel(data));
            return;
        }
        // A late answer must not bring back a panel that has been closed.
        if (!(mc.currentScreen instanceof TelemetryPanel)) return;
        TelemetryPanel open = (TelemetryPanel)mc.currentScreen;
        if (open.type == data.getByte("Type") && open.place(data).equals(open.place(open.data))) open.fill(data);
    }

    private BlockPos place(NBTTagCompound n) {
        return BlockPos.fromLong(type == TelemetryLink.DEVICE ? n.getCompoundTag("Unit").getLong("Pos") : n.getLong("Pos"));
    }

    private void fill(NBTTagCompound next) {
        data = next;
        unit = type == TelemetryLink.DEVICE ? Telemetry.Unit.load(next.getCompoundTag("Unit")) : null;
        reading = unit != null ? unit.reading : next.hasKey("Reading") ? Telemetry.Reading.load(next.getCompoundTag("Reading")) : null;
        lines.clear();
        String group = "";
        NBTTagList list = next.getTagList("List", 10);
        for (int i = 0; i < list.tagCount(); i++) {
            NBTTagCompound n = list.getCompoundTagAt(i);
            if (!n.getString("Group").equals(group)) lines.add(new Line(group = n.getString("Group")));
            lines.add(new Line(TelemetryLink.text(n.getString("Name")), TelemetryLink.text(n.getString("Detail")), n.getByte("Icon"), false,
                    n.getBoolean("Live"), n.getBoolean("Now"), n.hasKey("Link") ? n.getCompoundTag("Link") : null));
        }
        if (cursor >= lines.size()) cursor = -1;
        place();
        scroll = Math.min(scroll, last());
    }

    // ------------------------------------------------------------------ the list

    private int listTop() { return 39; }
    private int listLeft() { return type == TelemetryLink.DEVICE ? LEFT + 8 : 10; }

    /** Puts every line that fits at its height, and the others out of sight. */
    private void place() {
        int y = listTop();
        for (int i = 0; i < lines.size(); i++) {
            Line n = lines.get(i);
            n.y = -1;
            if (i < scroll) continue;
            if (n.head && i > scroll) y += 5;
            // A heading belongs with its first row. Alone at the bottom it says nothing.
            int needed = n.height() + (n.head && i + 1 < lines.size() ? lines.get(i + 1).height() : 0);
            if (y + needed - 1 > h - 10) y = h;
            else n.y = y;
            y += n.height();
        }
    }

    private boolean visible(int i) {
        place();
        return lines.get(i).y >= 0;
    }

    /** The furthest the list can scroll while still filling the panel. */
    private int last() {
        int room = h - 10 - listTop(), i = lines.size();
        while (i > 0) {
            Line n = lines.get(i - 1);
            room -= n.height() + (i < lines.size() && lines.get(i).head ? 5 : 0);
            if (room < -1) break;
            i--;
        }
        return i;
    }

    private void scroll(int by) {
        scroll = Math.max(0, Math.min(last(), scroll + by));
        place();
    }

    private int hit(int x, int y) {
        if (x < listLeft() || x >= w - 16) return -1;
        for (int i = 0; i < lines.size(); i++) {
            Line n = lines.get(i);
            if (n.link != null && n.y >= 0 && y >= n.y && y < n.y + 19) return i;
        }
        return -1;
    }

    // ------------------------------------------------------------------ drawing

    private static void box(int x, int y, int w, int h, int color) { drawRect(x, y, x + w, y + h, SOLID | color); }
    private void text(String s, int x, int y, int color) { fontRenderer.drawString(s, x, y, color); }
    private void right(String s, int x, int y, int color) { text(s, x - fontRenderer.getStringWidth(s), y, color); }
    private void middle(String s, int x, int y, int color) { text(s, x - fontRenderer.getStringWidth(s) / 2, y, color); }
    private String fit(String s, int room) {
        return fontRenderer.getStringWidth(s) <= room ? s : fontRenderer.trimStringToWidth(s, room - fontRenderer.getStringWidth("…")) + "…";
    }

    /** Twelve pixels square: a rocket, an empty pad, a rover, a person, the station's ring, an aerial. */
    private static void icon(int kind, int x, int y, int c) {
        switch (kind) {
            case Telemetry.PAD:
                box(x, y + 10, 12, 2, c);
                box(x + 5, y, 2, 1, c);
                box(x + 4, y + 1, 4, 6, c);
                box(x + 3, y + 5, 6, 3, c);
                box(x + 5, y + 8, 2, 1, c);
                break;
            case Telemetry.NONE:
                box(x, y + 10, 12, 2, c);
                box(x + 2, y + 8, 8, 1, c);
                break;
            case Telemetry.VEHICLE:
                box(x + 3, y + 2, 6, 3, c);
                box(x, y + 5, 12, 4, c);
                box(x + 1, y + 9, 3, 2, c);
                box(x + 8, y + 9, 3, 2, c);
                break;
            case Telemetry.PLAYER: case Telemetry.ENTITY:
                box(x + 4, y, 4, 4, c);
                box(x + 3, y + 5, 6, 4, c);
                box(x + 4, y + 9, 4, 3, c);
                break;
            case Telemetry.STATION:
                box(x + 3, y + 1, 6, 2, c);
                box(x + 3, y + 9, 6, 2, c);
                box(x + 1, y + 3, 2, 6, c);
                box(x + 9, y + 3, 2, 6, c);
                box(x + 5, y + 5, 2, 2, c);
                break;
            default:
                box(x + 2, y + 2, 2, 2, c);
                box(x + 8, y + 2, 2, 2, c);
                box(x + 4, y + 4, 4, 2, c);
                box(x + 5, y + 6, 2, 4, c);
                box(x + 3, y + 10, 6, 2, c);
        }
    }

    private void button(int x, int y, int width, String label, boolean hover) {
        box(x, y, width, 19, hover ? LINE : RAISED);
        middle(label, x + width / 2, y + 6, BONE);
    }

    private void pair(int x, int end, int y, String name, String value, int color) {
        text(name, x, y, DUST);
        right(fit(value, end - x - fontRenderer.getStringWidth(name) - 6), end, y, color);
    }

    private void meter(int x, int end, int y) {
        pair(x, end, y, reading.gauge, reading.amount, BONE);
        box(x, y + 12, end - x, 3, LINE);
        box(x, y + 12, (end - x) * reading.percent / 100, 3, BONE);
    }

    private String title() {
        return type == TelemetryLink.DEVICE ? unit.label() : type == TelemetryLink.MODULE ? "频率模块" : "这块屏幕显示";
    }

    private int renameLeft() { return 28 + fontRenderer.getStringWidth(title()) + 9; }

    @Override public void drawScreen(int mouseX, int mouseY, float partial) {
        drawDefaultBackground();
        int u = (width - w) / 2, v = (height - h) / 2, x = mouseX - u, y = mouseY - v;
        net.minecraft.client.renderer.GlStateManager.pushMatrix();
        net.minecraft.client.renderer.GlStateManager.translate(u, v, 0);
        box(-1, -1, w + 2, h + 2, LINE);
        box(0, 0, w, h, INK);
        icon(Telemetry.RELAY, 11, 11, DUST);
        if (naming != null) {
            box(26, 9, 170, 16, PLATE);
            naming.drawTextBox();
        } else {
            text(title(), 28, 13, BONE);
            if (type == TelemetryLink.DEVICE) text("改名", renameLeft(), 13, renaming(x, y) ? BONE : DUST);
        }
        if (!slot().isEmpty()) right(slot(), w - 30, 13, slotting(x, y) ? BONE : DUST);
        middle("×", w - 15, 13, closing(x, y) ? ORANGE : BONE);
        box(10, 31, w - 20, 1, LINE);
        if (type == TelemetryLink.MODULE) module(x, y);
        else {
            if (type == TelemetryLink.DEVICE) card(x, y);
            list(x, y);
        }
        net.minecraft.client.renderer.GlStateManager.popMatrix();
    }

    private void list(int x, int y) {
        int a = listLeft(), room = w - a - 16, over = hit(x, y);
        for (int i = 0; i < lines.size(); i++) {
            Line n = lines.get(i);
            if (n.y < 0) continue;
            if (n.head) text(n.text, a + 3, n.y + 2, DUST);
            else if (n.link == null) text(n.detail, a + 3, n.y + 2, LINE_TEXT);
            else {
                if (i == cursor) box(a - 1, n.y - 1, room + 2, 21, ORANGE);
                box(a, n.y, room, 19, n.now ? BONE : i == over ? LINE : PLATE);
                icon(n.icon, a + 6, n.y + 3, n.now ? INK : DUST);
                String detail = fit(n.detail, room * 2 / 5);
                right(detail, a + room - 7, n.y + 6, n.now ? INK : n.live ? ORANGE : DUST);
                text(fit(n.text, room - 38 - fontRenderer.getStringWidth(detail)), a + 24, n.y + 6, n.now ? INK : BONE);
            }
        }
        int end = last();
        if (end == 0) return;
        int track = h - 10 - listTop(), thumb = Math.max(18, track * (lines.size() - end) / lines.size());
        box(w - 11, listTop(), 2, track, RAISED);
        box(w - 11, listTop() + (track - thumb) * scroll / end, 2, thumb, DUST);
    }

    /** Dim, but still readable on the panel. */
    private static final int LINE_TEXT = 0x7d878c;

    private boolean idle() { return unit.link.kind == Telemetry.NONE && reading.title.isEmpty(); }

    private void card(int x, int y) {
        int a = 18, end = LEFT - 8;
        box(10, 39, LEFT - 10, h - 49, PLATE);
        if (idle()) {
            text("还没有目标", a, 46, BONE);
            text("从右边选一个", a, 61, DUST);
            box(a, 82, end - a, 1, LINE);
            text("目标太远？", a, 92, BONE);
            text("带着频率模块", a, 107, DUST);
            text("对准目标按 " + TelemetryKey.label(), a, 120, DUST);
            text("再回来选它", a, 133, DUST);
            return;
        }
        text("正在看", a, 46, DUST);
        text(fit(TelemetryLink.text(reading.title), end - a), a, 61, BONE);
        String status = reading.status + (reading.place.isEmpty() ? "" : "  ·  " + reading.place);
        text(fit(status, end - a), a, 74, reading.live ? ORANGE : DUST);
        int row = 94, floor = h - (signals() ? 60 : 38);
        if (reading.percent >= 0) {
            meter(a, end, row);
            row += 23;
        }
        int notes = reading.notes.size() + (unit.age.isEmpty() ? 0 : 1);
        for (Telemetry.Row r : reading.rows) {
            if (row + 14 * (notes + 1) > floor) break;
            pair(a, end, row, r.name, TelemetryLink.text(r.value), r.live ? ORANGE : BONE);
            row += 14;
        }
        if (reading.percent >= 0) row += 4;
        if (!unit.age.isEmpty() && row + 9 <= floor) {
            pair(a, end, row, "读数时间", unit.age, DUST);
            row += 14;
        }
        for (String note : reading.notes) {
            if (row + 9 > floor) break;
            text(fit(note, end - a), a, row, DUST);
            row += 14;
        }
        if (signals()) button(a, h - 57, end - a, "红石  " + signal(unit.mode), signal(x, y));
        button(a, h - 35, end - a, "断开", unbinding(x, y));
    }

    private static String signal(byte mode) {
        return mode == Telemetry.DOCKED ? "停稳时" : mode == Telemetry.LAUNCHED ? "起飞后" : mode == Telemetry.AIRLESS ? "缺氧时" : "关";
    }

    private void module(int x, int y) {
        int end = w - 11;
        boolean aimed = reading != null;
        pair(11, end, 41, "已记住", aimed ? (reading.title.isEmpty() ? "一个目标" : TelemetryLink.text(reading.title))
                + (reading.place.isEmpty() ? "" : "  ·  " + reading.place) : "没有目标", aimed ? BONE : DUST);
        String device = data.getString("Device");
        pair(11, end, 56, "已连装置", device.isEmpty() ? "没有" : device, device.isEmpty() ? DUST : BONE);
        if (!aimed) {
            text("对准火箭、车辆、生物或玩家", 11, 80, DUST);
            text("按 " + TelemetryKey.label() + " 记住，再右键遥感装置", 11, 94, DUST);
            return;
        }
        if (reading.percent >= 0) meter(11, end, 76);
        else pair(11, end, 76, "状态", reading.status, reading.live ? ORANGE : BONE);
        button(11, 105, w - 22, "清空目标", clearing(x, y));
    }

    // ------------------------------------------------------------------ input

    private static boolean in(int x, int y, int a, int b, int w, int h) { return x >= a && x < a + w && y >= b && y < b + h; }
    private boolean closing(int x, int y) { return in(x, y, w - 23, 7, 17, 19); }
    private boolean renaming(int x, int y) {
        return type == TelemetryLink.DEVICE && naming == null && in(x, y, 26, 8, renameLeft() + fontRenderer.getStringWidth("改名") - 22, 18);
    }
    /** A module can be left in the unit, so that nobody has to carry one near it. */
    private String slot() {
        return type != TelemetryLink.DEVICE ? "" : data.getBoolean("Holds") ? "取出频率模块" : data.getBoolean("Offers") ? "插入频率模块" : "";
    }
    private boolean slotting(int x, int y) {
        int room = fontRenderer.getStringWidth(slot());
        return room > 0 && in(x, y, w - 32 - room, 8, room + 4, 18);
    }
    private boolean signals() { return !idle() && data.getByte("Allowed") != 0 && unit.link.kind != Telemetry.NONE; }
    private boolean signal(int x, int y) { return signals() && in(x, y, 18, h - 57, LEFT - 26, 19); }
    private boolean unbinding(int x, int y) { return !idle() && in(x, y, 18, h - 35, LEFT - 26, 19); }
    private boolean clearing(int x, int y) { return reading != null && in(x, y, 11, 105, w - 22, 19); }

    private void click() { mc.getSoundHandler().playSound(PositionedSoundRecord.getMasterRecord(SoundEvents.UI_BUTTON_CLICK, 1)); }

    private void send(byte action, NBTTagCompound extra) {
        TelemetryLink.ask(type, action, place(data), extra);
        ticks = 0;
    }

    private void act(byte action) {
        click();
        send(action, new NBTTagCompound());
    }

    private void choose(int i) {
        if (i < 0 || i >= lines.size() || lines.get(i).link == null) return;
        NBTTagCompound extra = new NBTTagCompound();
        extra.setTag("Link", lines.get(i).link);
        click();
        send(type == TelemetryLink.DISPLAY ? TelemetryLink.PICK : TelemetryLink.BIND, extra);
        // The answer is on the display itself.
        if (type == TelemetryLink.DISPLAY) mc.displayGuiScreen(null);
    }

    private void named(boolean keep) {
        if (keep) {
            NBTTagCompound extra = new NBTTagCompound();
            extra.setString("Name", naming.getText());
            send(TelemetryLink.RENAME, extra);
        }
        naming = null;
        Keyboard.enableRepeatEvents(false);
    }

    @Override protected void mouseClicked(int mouseX, int mouseY, int button) {
        int x = mouseX - (width - w) / 2, y = mouseY - (height - h) / 2;
        if (naming != null) {
            if (in(x, y, 26, 9, 170, 16)) {
                naming.mouseClicked(x, y, button);
                return;
            }
            named(true);
        }
        if (button != 0) return;
        if (closing(x, y)) mc.displayGuiScreen(null);
        else if (type == TelemetryLink.MODULE) {
            if (clearing(x, y)) act(TelemetryLink.CLEAR);
        } else if (type == TelemetryLink.DEVICE && renaming(x, y)) {
            naming = new GuiTextField(0, fontRenderer, 30, 13, 162, 12);
            naming.setEnableBackgroundDrawing(false);
            naming.setMaxStringLength(12);
            naming.setTextColor(BONE);
            naming.setText(unit.name);
            naming.setFocused(true);
            Keyboard.enableRepeatEvents(true);
        } else if (slotting(x, y)) act(TelemetryLink.INSERT);
        else if (type == TelemetryLink.DEVICE && signal(x, y)) act(TelemetryLink.SIGNAL);
        else if (type == TelemetryLink.DEVICE && unbinding(x, y)) act(TelemetryLink.UNBIND);
        else choose(hit(x, y));
    }

    @Override public void handleMouseInput() throws IOException {
        super.handleMouseInput();
        int wheel = Mouse.getEventDWheel();
        if (wheel != 0 && type != TelemetryLink.MODULE) scroll(wheel > 0 ? -2 : 2);
    }

    @Override protected void keyTyped(char typed, int code) throws IOException {
        if (naming != null) {
            if (code == Keyboard.KEY_ESCAPE) named(false);
            else if (code == Keyboard.KEY_RETURN || code == Keyboard.KEY_NUMPADENTER) named(true);
            else naming.textboxKeyTyped(typed, code);
            return;
        }
        int step = code == Keyboard.KEY_DOWN ? 1 : code == Keyboard.KEY_UP ? -1 : 0;
        if (step != 0 && type != TelemetryLink.MODULE) {
            int i = cursor < 0 && step < 0 ? lines.size() : cursor;
            do i += step; while (i >= 0 && i < lines.size() && lines.get(i).link == null);
            if (i < 0 || i >= lines.size()) return;
            cursor = i;
            if (cursor < scroll) scroll(cursor - scroll);
            while (!visible(cursor) && scroll < last()) scroll(1);
        } else if (code == Keyboard.KEY_RETURN || code == Keyboard.KEY_NUMPADENTER) choose(cursor);
        else super.keyTyped(typed, code);
    }

    @Override public void updateScreen() {
        if (naming != null) naming.updateCursorCounter();
        if (++ticks % 20 == 0) send(TelemetryLink.REFRESH, new NBTTagCompound());
    }

    @Override public void onGuiClosed() { Keyboard.enableRepeatEvents(false); }
    @Override public boolean doesGuiPauseGame() { return false; }
}
