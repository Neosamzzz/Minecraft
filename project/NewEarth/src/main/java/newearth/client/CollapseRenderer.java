package newearth.client;

import net.minecraft.block.Block;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.*;
import net.minecraft.client.renderer.entity.Render;
import net.minecraft.client.renderer.entity.RenderManager;
import net.minecraft.client.renderer.texture.TextureMap;
import net.minecraft.client.renderer.vertex.DefaultVertexFormats;
import net.minecraft.util.ResourceLocation;
import net.minecraftforge.client.event.EntityViewRenderEvent;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.fml.client.registry.RenderingRegistry;
import net.minecraftforge.fml.common.eventhandler.SubscribeEvent;
import newearth.CoreCollapse;
import org.lwjgl.opengl.GL11;
import static java.lang.Math.*;
import static newearth.CoreCollapse.*;

/** Deterministic paths keep the five streams in phase for every observer. */
public final class CollapseRenderer extends Render<CoreCollapse> {
    private static final int[] COLORS = {0x48baff,0xff465d,0xb060ff,0xffda50,0x43ffaf};
    private static final double TAU = PI*2;

    public static void register() {
        RenderingRegistry.registerEntityRenderingHandler(CoreCollapse.class, CollapseRenderer::new);
        MinecraftForge.EVENT_BUS.register(new Shake());
    }
    private CollapseRenderer(RenderManager manager) { super(manager); }
    @Override protected ResourceLocation getEntityTexture(CoreCollapse e) { return TextureMap.LOCATION_BLOCKS_TEXTURE; }

    public static final class Shake {
        @SubscribeEvent public void camera(EntityViewRenderEvent.CameraSetup event) {
            net.minecraft.entity.Entity eye = event.getEntity();
            if (eye == null) return;
            for (CoreCollapse e : eye.world.getEntitiesWithinAABB(CoreCollapse.class,eye.getEntityBoundingBox().grow(14))) {
                double t = e.elapsed + event.getRenderPartialTicks() - BURST;
                if (t >= 0 && t < 10)
                    event.setRoll(event.getRoll() + (float)(sin(t*2.6)*1.35*(1-t/10)*max(0,1-eye.getDistance(e)/14)));
            }
        }
    }

    @Override public void doRender(CoreCollapse e,double x,double y,double z,float yaw,float partial) {
        double t = e.elapsed + partial;
        if (t >= END) return;
        GlStateManager.pushMatrix();
        GlStateManager.translate(x,y,z);
        try {
            if (t < 40) {
                double q = max(0,(t-30)/10), scale = 1-q*q;
                GlStateManager.pushMatrix();
                GlStateManager.translate(.025*sin(t*3),.018*cos(t*4),.024*sin(t*5));
                GlStateManager.rotate((float)(q*q*220),0,1,0);
                GlStateManager.scale(scale,scale,scale);
                GlStateManager.translate(-.5,-.5,-.5);
                bindEntityTexture(e);
                Minecraft.getMinecraft().getBlockRendererDispatcher().renderBlockBrightness(Block.getStateById(e.stateId),1);
                GlStateManager.popMatrix();
            }
            GlStateManager.disableLighting();
            GlStateManager.disableTexture2D();
            if (t >= 29 && t < 40) {
                // Plates peel away from all six faces, then fall back into the singularity.
                double u = (t-29)/11, r = (.45+.46*sin(PI*u))*(1-u*u);
                for (int i=0;i<24;i++) {
                    GlStateManager.pushMatrix();
                    GlStateManager.rotate((float)(u*u*220),0,1,0);
                    if (i<16) GlStateManager.rotate(90*(i/4),0,1,0);
                    else GlStateManager.rotate(i<20?90:-90,1,0,0);
                    GlStateManager.translate((i%2-.5)*r,((i/2)%2-.5)*r,r);
                    GlStateManager.rotate((float)(u*(140+i*13)),1,1,0);
                    double w=.19*(1-u);
                    float shade=i%3==0?.32f:.72f;
                    RenderGlobal.renderFilledBox(-w,-w,-w*.2,w,w,w*.2,shade,shade+.06f,shade+.14f,1);
                    GlStateManager.popMatrix();
                }
            }
            GlStateManager.disableCull();
            GlStateManager.disableAlpha();
            GlStateManager.enableBlend();
            GlStateManager.blendFunc(GL11.GL_SRC_ALPHA,GL11.GL_ONE);
            GlStateManager.depthMask(false);
            Tessellator tess = Tessellator.getInstance();
            BufferBuilder b = tess.getBuffer();
            b.begin(GL11.GL_QUADS,DefaultVertexFormats.POSITION_COLOR);
            if (t < 40) {
                double reach = min(1,t/14)*min(1,(40-t)/10);
                for (int i=0;i<180;i++) {
                    double u = (i*.618034+t*.032)%1;
                    double a = TAU*(i%5)/5 + t*.14 + u*u*4;
                    double r = (.35+2.4*(1-u))*reach;
                    star(b,r*cos(a),r*.48*sin(a*2+i*.05),r*sin(a),.015+.05*u,COLORS[i%5],.85);
                }
            }
            double flash = max(0,1-abs(t-BURST)/7);
            double size = t<BURST ? .1 + .82*min(1,t/30)*min(1,(40-min(t,39))/10) : 2*flash;
            for(int i=1;i<=12;i++)
                star(b,0,0,0,size*i/8, i<6?0xffffff:0x80ccff, (.04+.32*flash)*(13-i)/12);
            if(t>=BURST) {
                double p=(t-BURST)/(END-BURST);
                double radius=6*(1-pow(1-p,4));
                for(int i=0;i<128;i++) {
                    double a=TAU*i/128, c=TAU*(i+1)/128;
                    for(int j=0;j<5;j++) {
                        double r=radius*(1-j*.018), inner=r-radius*.018;
                        double alpha=(1-p)*(1-p)*(.88-j*.17);
                        vertex(b,r*cos(a),0,r*sin(a),0x99ddff,alpha);
                        vertex(b,r*cos(c),0,r*sin(c),0x99ddff,alpha);
                        vertex(b,inner*cos(c),0,inner*sin(c),0x99ddff,alpha);
                        vertex(b,inner*cos(a),0,inner*sin(a),0x99ddff,alpha);
                    }
                    double h=sin(i*31.7), r=radius*(.12+.62*((i*.618)%1));
                    star(b,r*cos(a),h*r*.7-p*p*1.6,r*sin(a),.055*(1-p),COLORS[i%5],1-p);
                }
            }
            tess.draw();
        } finally {
            GlStateManager.depthMask(true);
            GlStateManager.blendFunc(GL11.GL_SRC_ALPHA,GL11.GL_ONE_MINUS_SRC_ALPHA);
            GlStateManager.disableBlend();
            GlStateManager.enableAlpha();
            GlStateManager.enableCull();
            GlStateManager.enableTexture2D();
            GlStateManager.enableLighting();
            GlStateManager.color(1,1,1,1);
            GlStateManager.popMatrix();
        }
    }

    private static void star(BufferBuilder b,double x,double y,double z,double s,int color,double alpha) {
        double a=ActiveRenderInfo.getRotationX()*s, c=ActiveRenderInfo.getRotationZ()*s;
        double d=ActiveRenderInfo.getRotationYZ()*s, f=ActiveRenderInfo.getRotationXY()*s;
        double h=ActiveRenderInfo.getRotationXZ()*s;
        vertex(b,x-a,y,z-c,color,alpha);
        vertex(b,x+d,y+h,z+f,color,alpha);
        vertex(b,x+a,y,z+c,color,alpha);
        vertex(b,x-d,y-h,z-f,color,alpha);
    }
    private static void vertex(BufferBuilder b,double x,double y,double z,int color,double alpha) {
        b.pos(x,y,z).color(color>>16,(color>>8)&255,color&255,(int)(255*alpha)).endVertex();
    }
}
