package newearth.client;

import java.util.Arrays;
import java.util.Collections;
import net.minecraft.client.gui.inventory.GuiContainer;
import net.minecraft.client.renderer.GlStateManager;
import net.minecraft.client.resources.I18n;
import net.minecraft.entity.player.InventoryPlayer;
import net.minecraft.inventory.Slot;
import net.minecraft.util.ResourceLocation;
import net.minecraftforge.fml.relauncher.*;
import newearth.WoolContainer;
import newearth.WoolMachine.Tile;

/** The GC refinery screen, with its fuel side replaced by dye and wool. */
@SideOnly(Side.CLIENT)
public final class WoolGui extends GuiContainer {
    static final ResourceLocation REFINERY = new ResourceLocation("galacticraftcore", "textures/gui/refinery.png");
    static final ResourceLocation FURNACE = new ResourceLocation("textures/gui/container/furnace.png");
    private static final int PANEL = 0xFFC6C6C6, TEXT = 4210752;
    private static final int TANK_X = 7, TANK_Y = 28, TANK_W = 16, TANK_H = 38, ARROW_X = 85, ARROW_Y = 31;
    private final Tile tile;

    public WoolGui(InventoryPlayer player, Tile tile) {
        super(new WoolContainer(player, tile));
        this.tile = tile;
        this.ySize = 168;
    }

    @Override protected void drawGuiContainerBackgroundLayer(float partialTicks, int mouseX, int mouseY) {
        int x = guiLeft, y = guiTop;
        GlStateManager.color(1F, 1F, 1F, 1F);
        mc.getTextureManager().bindTexture(REFINERY);
        drawTexturedModalRect(x, y, 0, 0, xSize, ySize);
        drawRect(x + 151, y + 5, x + 171, y + 68, PANEL);
        GlStateManager.color(1F, 1F, 1F, 1F);
        for (int slot : new int[] {Tile.OUTPUT_SLOT, Tile.DYE_SLOT})
            drawTexturedModalRect(x + WoolContainer.SLOTS[slot][0] - 1, y + WoolContainer.SLOTS[slot][1] - 1, 6, 6, 18, 18);
        int oil = tile.getField(3) * TANK_H / Tile.TANK_CAPACITY;
        drawTexturedModalRect(x + TANK_X, y + TANK_Y + TANK_H - oil, 176, TANK_H - oil, TANK_W, oil);
        int stored = tile.getField(0);
        if (stored > 0) drawTexturedModalRect(x + 49, y + 16, 208, 0, 11, 10);
        drawTexturedModalRect(x + 63, y + 17, 176, 38, stored * 54 / Tile.ENERGY_CAPACITY, 7);
        mc.getTextureManager().bindTexture(FURNACE);
        drawTexturedModalRect(x + ARROW_X, y + ARROW_Y, 79, 34, 24, 17);
        int done = tile.getField(1) * 24 / Tile.PROCESS_TIME;
        if (done > 0) drawTexturedModalRect(x + ARROW_X, y + ARROW_Y, 176, 14, done, 16);
    }

    @Override protected void drawGuiContainerForegroundLayer(int mouseX, int mouseY) {
        String title = tile.getDisplayName().getUnformattedText();
        fontRenderer.drawString(title, (xSize - fontRenderer.getStringWidth(title)) / 2, 5, TEXT);
        String[] keys = {"nooil", "working", "nopower", "full", "idle"};
        int[] colors = {0xAA0000, 0x007A1F, 0xAA0000, 0x9A5B00, 0x555555};
        int status = Math.max(0, Math.min(tile.getField(2), keys.length - 1));
        String label = I18n.format("newearth.gui.status.label");
        fontRenderer.drawString(label, 62, 56, TEXT);
        fontRenderer.drawString(I18n.format("newearth.gui.status." + keys[status]), 62 + fontRenderer.getStringWidth(label), 56, colors[status]);
        fontRenderer.drawString(I18n.format("container.inventory"), 8, ySize - 93, TEXT);
    }

    private boolean over(int mouseX, int mouseY, int x, int y, int width, int height) {
        return mouseX >= guiLeft + x && mouseX < guiLeft + x + width && mouseY >= guiTop + y && mouseY < guiTop + y + height;
    }

    @Override public void drawScreen(int mouseX, int mouseY, float partialTicks) {
        drawDefaultBackground();
        super.drawScreen(mouseX, mouseY, partialTicks);
        renderHoveredToolTip(mouseX, mouseY);
        if (over(mouseX, mouseY, TANK_X, TANK_Y, TANK_W, TANK_H))
            drawHoveringText(Arrays.asList(I18n.format("newearth.gui.wool.tank"), tile.getField(3) + " / " + Tile.TANK_CAPACITY + " mB"), mouseX, mouseY);
        else if (over(mouseX, mouseY, 49, 15, 70, 11))
            drawHoveringText(Collections.singletonList(tile.getField(0) + " / " + Tile.ENERGY_CAPACITY + " FE"), mouseX, mouseY);
        Slot slot = getSlotUnderMouse();
        if (slot == null || slot.inventory != tile || slot.getHasStack() || !mc.player.inventory.getItemStack().isEmpty()) return;
        String[] hints = {"oil", null, "dye", "battery"};
        if (hints[slot.getSlotIndex()] != null)
            drawHoveringText(fontRenderer.listFormattedStringToWidth(I18n.format("newearth.gui.wool." + hints[slot.getSlotIndex()]), 180), mouseX, mouseY);
    }
}
