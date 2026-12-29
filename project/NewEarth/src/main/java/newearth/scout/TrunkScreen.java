package newearth.scout;

import net.minecraft.client.gui.inventory.GuiContainer;
import net.minecraft.client.renderer.GlStateManager;
import net.minecraft.client.resources.I18n;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.inventory.InventoryBasic;
import net.minecraft.item.ItemStack;
import net.minecraft.util.ResourceLocation;
import net.minecraftforge.fml.relauncher.*;

/** The large chest screen, widened from the same texture so resource packs still apply. */
@SideOnly(Side.CLIENT)
public final class TrunkScreen extends GuiContainer {
    private static final ResourceLocation CHEST=new ResourceLocation("textures/gui/container/generic_54.png");
    private static final int TEXT=0x404040,EDGE=7,NINE=9*18,ROWS=125,BOTTOM=215;

    public TrunkScreen(EntityPlayer player){
        // The server fills this copy. The car entity on the client never holds the cargo.
        super(new TrunkMenu(player,new InventoryBasic(Cargo.TITLE,true,Cargo.SIZE){
            @Override public boolean isItemValidForSlot(int slot,ItemStack stack){return Cargo.accepts(stack);}
        }));
        xSize=TrunkMenu.WIDTH;
        ySize=222;
    }
    @Override public void drawScreen(int mouseX,int mouseY,float partial){
        drawDefaultBackground();
        super.drawScreen(mouseX,mouseY,partial);
        renderHoveredToolTip(mouseX,mouseY);
    }
    /** Copies a band of the chest texture and repeats its middle to fill the width. */
    private void band(int top,int height){
        drawTexturedModalRect(guiLeft,guiTop+top,0,top,EDGE,height);
        for(int x=EDGE;x<xSize-EDGE;x+=NINE)
            drawTexturedModalRect(guiLeft+x,guiTop+top,EDGE,top,Math.min(NINE,xSize-EDGE-x),height);
        drawTexturedModalRect(guiLeft+xSize-EDGE,guiTop+top,EDGE+NINE,top,EDGE,height);
    }
    @Override protected void drawGuiContainerBackgroundLayer(float partial,int mouseX,int mouseY){
        GlStateManager.color(1,1,1,1);
        mc.getTextureManager().bindTexture(CHEST);
        band(0,ROWS);
        // The title row is plain, so stretch it behind the player's items and put their slots on top.
        int side=TrunkMenu.PLAYER_X-1;
        for(int y=ROWS;y<BOTTOM;y+=10)for(int x=EDGE;x<xSize-EDGE;x+=NINE)
            drawTexturedModalRect(guiLeft+x,guiTop+y,EDGE,EDGE,Math.min(NINE,xSize-EDGE-x),10);
        drawTexturedModalRect(guiLeft,guiTop+ROWS,0,ROWS,EDGE,BOTTOM-ROWS);
        drawTexturedModalRect(guiLeft+xSize-EDGE,guiTop+ROWS,EDGE+NINE,ROWS,EDGE,BOTTOM-ROWS);
        drawTexturedModalRect(guiLeft+side,guiTop+ROWS,EDGE,ROWS,NINE,BOTTOM-ROWS);
        band(BOTTOM,ySize-BOTTOM);
    }
    @Override protected void drawGuiContainerForegroundLayer(int mouseX,int mouseY){
        fontRenderer.drawString(Cargo.TITLE,8,6,TEXT);
        fontRenderer.drawString(I18n.format("container.inventory"),TrunkMenu.PLAYER_X,128,TEXT);
    }
}
