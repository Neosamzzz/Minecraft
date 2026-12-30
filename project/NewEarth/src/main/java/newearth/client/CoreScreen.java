package newearth.client;

import micdoodle8.mods.galacticraft.core.client.gui.container.GuiSchematicBuggy;
import net.minecraft.client.renderer.GlStateManager;
import net.minecraft.client.renderer.RenderHelper;
import net.minecraft.client.resources.I18n;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.util.math.BlockPos;
import newearth.CoreBench;

public final class CoreScreen extends GuiSchematicBuggy {
    public CoreScreen(EntityPlayer player,BlockPos pos) {
        super(player.inventory,pos);
        inventorySlots=new CoreBench(player.inventory,pos);
    }

    @Override protected void drawGuiContainerForegroundLayer(int x,int y) {
        fontRenderer.drawString(I18n.format("item.newearth.final_energy_core.name"),9,9,0xb5f4ff);
        fontRenderer.drawSplitString(I18n.format("newearth.core.warning"),9,102,159,0xffce87);
        fontRenderer.drawString(I18n.format("container.inventory"),8,127,0x404040);
    }

    @Override protected void drawGuiContainerBackgroundLayer(float ticks,int x,int y) {
        super.drawGuiContainerBackgroundLayer(ticks,x,y);
        int l=guiLeft,t=guiTop;
        drawRect(l+4,t+124,l+172,t+137,0xffc6c6c6);
        drawGradientRect(l+4,t+4,l+172,t+124,0xff101b30,0xff25344b);
        drawRect(l+9,t+22,l+167,t+23,0xff4a8299);
        drawRect(l+92,t+62,l+123,t+64,0xff7dcde2);
        for(int i=0;i<5;i++) drawRect(l+118+i,t+58+i,l+119+i,t+68-i,0xff7dcde2);
        for(int i=0;i<=9;i++) {
            int sx=l+inventorySlots.getSlot(i).xPos,sy=t+inventorySlots.getSlot(i).yPos;
            int margin=i==0?5:2;
            drawRect(sx-margin,sy-margin,sx+16+margin,sy+16+margin,i==0?0xff89e4ff:0xff58758c);
            drawRect(sx-margin+1,sy-margin+1,sx+15+margin,sy+15+margin,0xff0e1726);
        }
        RenderHelper.enableGUIStandardItemLighting();
        for (int i=1;i<=9;i++) if (!inventorySlots.getSlot(i).getHasStack()) {
            int sx=l+inventorySlots.getSlot(i).xPos,sy=t+inventorySlots.getSlot(i).yPos;
            itemRender.renderItemAndEffectIntoGUI(CoreBench.ingredient(i-1),sx,sy);
            GlStateManager.disableLighting();
            GlStateManager.disableDepth();
            drawRect(sx,sy,sx+16,sy+16,0x990e1726);
            GlStateManager.enableDepth();
            GlStateManager.enableLighting();
        }
        RenderHelper.disableStandardItemLighting();
        GlStateManager.color(1,1,1,1);
    }
}
