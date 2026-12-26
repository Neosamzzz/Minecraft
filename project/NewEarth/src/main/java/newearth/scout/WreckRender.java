package newearth.scout;

import net.minecraft.client.renderer.OpenGlHelper;
import net.minecraft.client.renderer.tileentity.TileEntitySpecialRenderer;
import static org.lwjgl.opengl.GL11.*;
import static org.lwjgl.opengl.GL15.*;

final class WreckRender extends TileEntitySpecialRenderer<Wreck.Bay> {
    private PivotMesh shell;
    private boolean failed;
    @Override public void render(Wreck.Bay tile,double x,double y,double z,float pt,int crack,float alpha){
        if(failed||tile.getWorld()==null)return;
        net.minecraft.block.state.IBlockState state=tile.getWorld().getBlockState(tile.getPos());
        if(state.getBlock()!=Wreck.BLOCK)return;
        int meta=state.getValue(Wreck.PART);
        int old=glGetInteger(GL_ARRAY_BUFFER_BINDING),idx=glGetInteger(GL_ELEMENT_ARRAY_BUFFER_BINDING);
        glPushMatrix();glPushAttrib(GL_ALL_ATTRIB_BITS);glPushClientAttrib(GL_CLIENT_VERTEX_ARRAY_BIT);
        try {
            OpenGlHelper.setActiveTexture(OpenGlHelper.lightmapTexUnit);glDisable(GL_TEXTURE_2D);
            OpenGlHelper.setActiveTexture(OpenGlHelper.defaultTexUnit);
            OpenGlHelper.setClientActiveTexture(OpenGlHelper.lightmapTexUnit);glDisableClientState(GL_TEXTURE_COORD_ARRAY);
            OpenGlHelper.setClientActiveTexture(OpenGlHelper.defaultTexUnit);
            glEnable(GL_TEXTURE_2D);glDisable(GL_LIGHTING);glDisable(GL_CULL_FACE);glDisable(GL_ALPHA_TEST);
            glDisable(GL_BLEND);glEnable(GL_DEPTH_TEST);glDepthMask(true);glShadeModel(GL_SMOOTH);
            glTexEnvi(GL_TEXTURE_ENV,GL_TEXTURE_ENV_MODE,GL_MODULATE);
            glTranslated(x+.5,y,z+.5);glRotatef(-90*(meta&3),0,1,0);glTranslated(-2,0,-1);
            if(shell==null)shell=new PivotMesh(true);
            shell.bind(0);shell.draw(0,null);
            if((meta&4)==0)shell.draw(2,null);
            glEnable(GL_BLEND);glBlendFunc(GL_SRC_ALPHA,GL_ONE_MINUS_SRC_ALPHA);glDepthMask(false);
            shell.draw(1,null);
        }catch(Exception ex){failed=true;ex.printStackTrace();}
        finally{
            glPopClientAttrib();glBindBuffer(GL_ARRAY_BUFFER,old);glBindBuffer(GL_ELEMENT_ARRAY_BUFFER,idx);
            glPopAttrib();glPopMatrix();OpenGlHelper.setActiveTexture(OpenGlHelper.defaultTexUnit);
        }
    }
}
