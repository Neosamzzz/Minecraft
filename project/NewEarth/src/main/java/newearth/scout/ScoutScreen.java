package newearth.scout;

import java.util.List;
import micdoodle8.mods.galacticraft.core.client.gui.container.GuiSchematicBuggy;
import net.minecraft.client.renderer.GlStateManager;
import net.minecraft.client.renderer.RenderHelper;
import net.minecraft.client.resources.I18n;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.item.ItemStack;
import net.minecraft.util.math.BlockPos;

/** Keep GC's page navigation, player inventory and buggy silhouette. */
final class ScoutScreen extends GuiSchematicBuggy {
    private final List<ItemStack> guides = ScoutBench.inputs();

    ScoutScreen(EntityPlayer player, BlockPos pos) {
        super(player.inventory, pos);
        inventorySlots = new ScoutBench(player.inventory, pos);
    }

    @Override protected void drawGuiContainerForegroundLayer(int x, int y) {
        fontRenderer.drawString(I18n.format("item.newearth.packed_scout.name"), 8, 9, 0x404040);
        fontRenderer.drawString(I18n.format("container.inventory"), 8, 127, 0x404040);
    }

    @Override protected void drawGuiContainerBackgroundLayer(float ticks, int mouseX, int mouseY) {
        super.drawGuiContainerBackgroundLayer(ticks, mouseX, mouseY);
        // Mask the buggy's three optional storage slots. Our trunk is built into the chassis.
        drawTexturedModalRect(guiLeft+86, guiTop+6, 5, 6, 80, 29);
        RenderHelper.enableGUIStandardItemLighting();
        for (int i = 0; i < guides.size(); i++) {
            if (inventorySlots.getSlot(i+1).getHasStack()) continue;
            int x = guiLeft + ScoutBench.x(i), y = guiTop + ScoutBench.y(i);
            itemRender.renderItemAndEffectIntoGUI(guides.get(i), x, y);
            GlStateManager.disableLighting();
            GlStateManager.disableDepth();
            drawRect(x, y, x+16, y+16, 0x99808080);
            GlStateManager.enableDepth();
            GlStateManager.enableLighting();
        }
        RenderHelper.disableStandardItemLighting();
        GlStateManager.color(1,1,1,1);
    }
}
