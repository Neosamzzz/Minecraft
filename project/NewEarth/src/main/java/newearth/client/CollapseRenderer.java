package newearth.client;

import net.minecraft.block.Block;
import net.minecraft.block.state.IBlockState;
import net.minecraft.util.math.BlockPos;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.*;
import net.minecraft.client.renderer.entity.Render;
import net.minecraft.client.renderer.entity.RenderManager;
import net.minecraft.client.renderer.texture.TextureMap;
import net.minecraft.client.renderer.vertex.DefaultVertexFormats;
import net.minecraft.util.ResourceLocation;
import net.minecraftforge.fml.client.registry.RenderingRegistry;
import newearth.CoreCollapse;
import org.lwjgl.opengl.GL11;
import static java.lang.Math.*;
import static newearth.CoreCollapse.*;

/** Deterministic paths keep the five streams in phase for every observer. */
public final class CollapseRenderer extends Render<CoreCollapse> {
    private static final int[] COLORS = {0x87dfff,0xf6aecf,0xafa2ff,0xffdfae,0x87ffe4};
    private static final double TAU = PI*2;

    public static void register() {
        RenderingRegistry.registerEntityRenderingHandler(CoreCollapse.class, CollapseRenderer::new);
        RenderingRegistry.registerEntityRenderingHandler(Reward.class,
                manager -> new net.minecraft.client.renderer.entity.RenderEntityItem(manager,Minecraft.getMinecraft().getRenderItem()));
    }
    private CollapseRenderer(RenderManager manager) { super(manager); }
    @Override protected ResourceLocation getEntityTexture(CoreCollapse e) { return TextureMap.LOCATION_BLOCKS_TEXTURE; }

    // Use the same world model and orientation as the block that just disappeared.
    private void machine(CoreCollapse e, double scale) {
        BlockPos pos = new BlockPos(e.posX,e.posY,e.posZ).down();
        IBlockState state = Block.getStateById(e.stateId);
        BlockRendererDispatcher dispatcher = Minecraft.getMinecraft().getBlockRendererDispatcher();
        Tessellator tess = Tessellator.getInstance();
        BufferBuilder b = tess.getBuffer();
        GlStateManager.pushMatrix();
        try {
            GlStateManager.scale(scale,scale,scale);
            bindEntityTexture(e);
            b.begin(GL11.GL_QUADS,DefaultVertexFormats.BLOCK);
            b.setTranslation(-pos.getX()-.5,-pos.getY()-1.5,-pos.getZ()-.5);
            dispatcher.getBlockModelRenderer().renderModel(e.world,dispatcher.getModelForState(state),state,pos,b,false);
            tess.draw();
        } finally {
            b.setTranslation(0,0,0);
            GlStateManager.popMatrix();
        }
    }

    private static double smooth(double u) {
        u = min(1,max(0,u));
        return u*u*(3-2*u);
    }

    @Override public void doRender(CoreCollapse e,double x,double y,double z,float yaw,float partial) {
        double t = e.elapsed + partial;
        if (t >= END) return;
        GlStateManager.pushMatrix();
        GlStateManager.translate(x,y,z);
        try {
            GlStateManager.disableLighting();
            GlStateManager.shadeModel(GL11.GL_SMOOTH);
            double scale = 1-smooth((t-22)/18);
            if (scale > 0) machine(e,scale);
            GlStateManager.disableTexture2D();
            GlStateManager.disableCull();
            GlStateManager.disableAlpha();
            GlStateManager.enableBlend();
            GlStateManager.blendFunc(GL11.GL_SRC_ALPHA,GL11.GL_ONE);
            GlStateManager.depthMask(false);
            Tessellator tess = Tessellator.getInstance();
            BufferBuilder b = tess.getBuffer();
            b.begin(GL11.GL_QUADS,DefaultVertexFormats.POSITION_COLOR);
            if (t < 42) {
                vortex(b,t);
                if (t < 40) infall(b,t,scale);
            }
            double flash = t < BURST ? smooth((t-BURST+2)/2) : 1-smooth((t-BURST)/9);
            double charge = smooth((t-24)/14)*(1-smooth((t-BURST)/8));
            if (charge > 0 || flash > 0) {
                glow(b,0,0,0,.68+flash*2.4,0x568aff,.36*charge+.35*flash);
                glow(b,0,0,0,.27+flash*1.55,0x8eeaff,.72*charge+.45*flash);
                glow(b,0,0,0,.085+flash*.98,0xffffff,charge);
            }
            if(t>=BURST) {
                double p=(t-BURST)/(END-BURST);
                wave(b,p,6,0x64caff);
                if (t>BURST+4) wave(b,(t-BURST-4)/(END-BURST-4),4.2,0xb38bff);
                sparks(b,p);
            }
            tess.draw();
        } finally {
            GlStateManager.shadeModel(GL11.GL_FLAT);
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

    // A bright spine with a feathered skirt on each side. The two edges
    // follow the projected normal of the segment, even on steep orbits.
    private static void streak(BufferBuilder b,double x,double y,double z,double X,double Y,double Z,
                               double width,int color,double start,double end) {
        double dx=X-x, dy=Y-y, dz=Z-z;
        double ax=ActiveRenderInfo.getRotationX(), az=ActiveRenderInfo.getRotationZ();
        double bx=ActiveRenderInfo.getRotationYZ(), by=ActiveRenderInfo.getRotationXZ(), bz=ActiveRenderInfo.getRotationXY();
        double u=dx*ax+dz*az, v=dx*bx+dy*by+dz*bz;
        double k=width/sqrt(u*u+v*v+1e-10);
        double sx=(u*bx-v*ax)*k, sy=u*by*k, sz=(u*bz-v*az)*k;
        for (int side=-1;side<=1;side+=2) {
            vertex(b,x,y,z,color,start);
            vertex(b,X,Y,Z,color,end);
            vertex(b,X+side*sx,Y+side*sy,Z+side*sz,color,0);
            vertex(b,x+side*sx,y+side*sy,z+side*sz,color,0);
        }
    }

    private static void vortex(BufferBuilder b,double t) {
        double intensity=smooth(t/10)*smooth((42-t)/4);
        double size=1-.95*smooth((t-23)/19);
        double phase=t*.081+3*smooth((t-20)/22);
        for (int arm=0;arm<10;arm++) {
            double x=0,y=0,z=0,prev=0;
            int color=COLORS[arm%5];
            for (int j=0;j<=90;j++) {
                double u=j/90., a=arm*TAU/10+phase+u*4.7;
                double r=size*(2.45-2.18*u+.09*sin(8*u+arm+t*.19));
                double X=r*cos(a), Z=r*sin(a);
                double Y=r*(.18*sin(a*2+phase)+(.28+.32*(arm%2))*sin(a+arm*2.36));
                double light=intensity*sin(PI*u)*(.74+.26*cos(u*15-t*.45+arm));
                if (j>0) {
                    streak(b,x,y,z,X,Y,Z,.18*size,color,prev*.19,light*.19);
                    streak(b,x,y,z,X,Y,Z,.026*size,color,prev*.85,light*.85);
                    if (j%4==0) glow(b,X,Y,Z,.23*size,color,light*.11);
                }
                x=X;y=Y;z=Z;prev=light;
            }
        }
        // A wider cloud rotates more slowly than the inner filaments.
        for (int i=0;i<850;i++) {
            double u=(i*.75487766+t*.015)%1, a=i*2.4+phase*.5+u*u*4;
            double r=size*(2.75-2.55*u);
            double y=r*(.56*sin(i*13.1+a)+.22*cos(3*a+phase));
            double alpha=intensity*sin(u*PI);
            glow(b,r*cos(a),y,r*sin(a),(.009+.023*((i*.4142)%1))*sqrt(size),COLORS[i%5],alpha);
        }
    }

    private static void wave(BufferBuilder b,double p,double range,int color) {
        double radius=range*(1-pow(1-p,4)), fade=(1-p)*(1-p);
        for (int i=0;i<160;i++) {
            double a=TAU*i/160, c=TAU*(i+1)/160;
            double x=radius*cos(a),z=radius*sin(a),X=radius*cos(c),Z=radius*sin(c);
            streak(b,x,0,z,X,0,Z,.17,color,.62*fade,.62*fade);
            streak(b,x,0,z,X,0,Z,.028,0xf2fcff,fade,fade);
            streak(b,x*.94,0,z*.94,X*.94,0,Z*.94,.009,color,.65*fade,.65*fade);
        }
    }

    private static void sparks(BufferBuilder b,double p) {
        double fade=1-smooth(p), travel=1-pow(1-p,3);
        for (int i=0;i<500;i++) {
            double a=i*2.399963, h=sin(i*81.3)*.75;
            double r=(.35+4.1*pow((i*.75487766)%1,2))*travel;
            double x=r*cos(a), z=r*sin(a), y=h*r-.85*p*p;
            double tail=(.08+.24*((i*.316)%1))*fade;
            int color=COLORS[i%5];
            streak(b,x*(1-tail),y-h*r*tail,z*(1-tail),x,y,z,.013*fade,color,0,.86*fade);
            glow(b,x,y,z,.032*fade,0xe2faff,fade);
            if(i%3==0) glow(b,x,y,z,.15*fade,color,.34*fade);
        }
        glow(b,0,0,0,1.35,0x694aff,.44*fade);
    }

    private static void infall(BufferBuilder b,double t,double scale) {
        double strength = smooth(t/13)*smooth((40-t)/5);
        double reach = .18+.82*scale;
        for (int i=0;i<195;i++) {
            int arm = i%5;
            double u = (i*.618034+t*.023)%1;
            double opacity = strength*sin(PI*u);
            double spread = .09*sin(i*37.3);
            // Short, tapered trails follow the same path as their leading spark.
            for (int j=0;j<8;j++) {
                double v = u-j*.003;
                double a = arm*TAU/5 + t*.045 + v*v*3.8 + spread;
                double r = reach*(.28+1.75*(1-v));
                double x = r*cos(a), z = r*sin(a), y = r*(.37*sin(a+arm*2.4)+spread);
                if (j==0) glow(b,x,y,z,.082*reach,COLORS[arm],.18*opacity);
                glow(b,x,y,z,(.021-j*.0015)*reach,j==0?0xedfbff:COLORS[arm],opacity*(1-j/8.));
            }
        }
    }

    private static final int SIDES = 12;
    private static final double[] COS = new double[SIDES+1], SIN = new double[SIDES+1];
    static {
        for (int i=0;i<=SIDES;i++) {
            COS[i]=cos(TAU*i/SIDES);
            SIN[i]=sin(TAU*i/SIDES);
        }
    }

    // Camera-facing disc, fading continuously to zero at the perimeter.
    private static void glow(BufferBuilder b,double x,double y,double z,double s,int color,double alpha) {
        if (alpha < .004 || s <= 0) return;
        double a=ActiveRenderInfo.getRotationX()*s, c=ActiveRenderInfo.getRotationZ()*s;
        double d=ActiveRenderInfo.getRotationYZ()*s, f=ActiveRenderInfo.getRotationXY()*s;
        double h=ActiveRenderInfo.getRotationXZ()*s;
        for (int i=0;i<SIDES;i+=2) {
            vertex(b,x,y,z,color,alpha);
            for (int j=i;j<=i+2;j++)
                vertex(b,x+a*COS[j]+d*SIN[j],y+h*SIN[j],z+c*COS[j]+f*SIN[j],color,0);
        }
    }
    private static void vertex(BufferBuilder b,double x,double y,double z,int color,double alpha) {
        b.pos(x,y,z).color(color>>16,(color>>8)&255,color&255,(int)(255*alpha)).endVertex();
    }
}
