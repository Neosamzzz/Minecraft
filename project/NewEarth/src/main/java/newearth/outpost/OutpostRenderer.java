package newearth.outpost;

import java.util.Locale;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.*;
import net.minecraft.client.renderer.block.model.ItemCameraTransforms;
import net.minecraft.client.renderer.tileentity.TileEntitySpecialRenderer;
import net.minecraft.client.renderer.vertex.DefaultVertexFormats;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.util.math.*;
import net.minecraftforge.fml.relauncher.*;
import org.lwjgl.opengl.GL11;

@SideOnly(Side.CLIENT)
final class OutpostRenderer {
    static final class Display extends TileEntitySpecialRenderer<SampleCase> {
        @Override public void render(SampleCase te, double x, double y, double z, float partial, int destroy, float alpha) {
            if (te.sample.isEmpty() || destroy >= 0) return;
            GlStateManager.pushMatrix();
            try {
                GlStateManager.translate(x+.5, y+.475, z+.5);
                GlStateManager.rotate((te.getWorld().getTotalWorldTime()%360 + partial),0,1,0);
                GlStateManager.scale(.63,.63,.63);
                Minecraft.getMinecraft().getRenderItem().renderItem(te.sample, ItemCameraTransforms.TransformType.FIXED);
            } finally {
                GlStateManager.color(1,1,1,1);
                GlStateManager.popMatrix();
            }
        }
    }

    private static void vertex(BufferBuilder b, double x, double y, double z, int rgb, int a) {
        b.pos(x,y,z).color(rgb>>16 & 255, rgb>>8 & 255, rgb & 255, a).endVertex();
    }
    private static void start() {
        GlStateManager.pushMatrix();
        GlStateManager.disableLighting();
        GlStateManager.disableTexture2D();
        GlStateManager.disableCull();
        GlStateManager.enableBlend();
        GlStateManager.tryBlendFuncSeparate(770,771,1,0);
    }
    private static void end() {
        GlStateManager.enableCull();
        GlStateManager.disableBlend();
        GlStateManager.enableTexture2D();
        GlStateManager.enableLighting();
        GlStateManager.color(1,1,1,1);
        GlStateManager.popMatrix();
    }
    static final class Rope extends TileEntitySpecialRenderer<SafetyWinch> {
        @Override public void render(SafetyWinch te, double x, double y, double z, float partial, int destroy, float alpha) {
            if (te.attached == null || destroy >= 0) return;
            EntityPlayer p = te.getWorld().getPlayerEntityByUUID(te.attached);
            if (p == null) return;
            Vec3d origin = new Vec3d(te.getPos()).add(.5,.5,.5).add(new Vec3d(te.facing().getDirectionVec()).scale(.46));
            Vec3d belt = new Vec3d(p.lastTickPosX + (p.posX-p.lastTickPosX)*partial,
                    p.lastTickPosY + (p.posY-p.lastTickPosY)*partial + .85,
                    p.lastTickPosZ + (p.posZ-p.lastTickPosZ)*partial);
            Vec3d span = belt.subtract(origin);
            if (span.length() < .1 || span.length() > 34) return;
            start();
            GlStateManager.translate(x+origin.x-te.getPos().getX(), y+origin.y-te.getPos().getY(), z+origin.z-te.getPos().getZ());
            double sag = Math.min(.32, Math.max(0,(SafetyWinch.RANGE-span.length())*.08));
            Tessellator t = Tessellator.getInstance();
            BufferBuilder b = t.getBuffer();
            b.begin(GL11.GL_QUADS, DefaultVertexFormats.POSITION_COLOR);
            for (int i=0;i<32;i++) {
                int col = (i%5==0) ? 0x374954 : 0xffb14c;
                for(int side=0;side<3;side++) for(int j=0;j<4;j++) {
                    double u=(i+(j==1||j==2?1:0))/32D;
                    double h=(j<2?-.026:.026);
                    vertex(b,span.x*u+(side==0?h:0),span.y*u-4*sag*u*(1-u)+(side==1?h:0),
                            span.z*u+(side==2?h:0),col,255);
                }
            }
            t.draw();
            end();
        }
    }

    /** Faceted planet with an orbital path and a slowly moving marker, entirely local geometry. */
    static final class Planet extends TileEntitySpecialRenderer<PlanetProjector> {
        private int last = Integer.MIN_VALUE;
        private static final int LAT = 24, LON = LAT*2;
        private final int[][] shades = new int[LAT][LON];
        private final double[] sx = new double[LON+1], sz = new double[LON+1];
        private static final double[] S = new double[LON+1], C = new double[LON+1];
        static {
            for (int i=0; i<=LON; i++) {
                S[i]=Math.sin(i*Math.PI/LAT);
                C[i]=Math.cos(i*Math.PI/LAT);
            }
        }
        private boolean rings;

        private void build(int dimension) {
            String key = PlanetProjector.key(dimension).toLowerCase(Locale.ROOT);
            rings = key.contains("saturn");
            boolean gas = rings || key.contains("jupiter") || key.contains("uranus") || key.contains("neptune");
            int base = 0x8399ac, light = 0xcbe7ee;
            if (key.contains("mars")) { base=0xb25132; light=0xffbc72; }
            if (key.contains("venus") || key.contains("io")) { base=0xc67f36; light=0xffdf85; }
            if (key.contains("mercury") || key.contains("callisto")) { base=0x817675; light=0xc9b6a5; }
            if (key.contains("europa") || key.contains("enceladus")) { base=0x709fbc; light=0xd3ecec; }
            if (key.contains("neptune") || key.contains("uranus")) { base=0x274cb0; light=0x65d4ec; }
            if (rings || key.contains("jupiter")) { base=0xa56842; light=0xffdfaf; }
            for(int v=0;v<LAT;v++) for(int u=0;u<LON;u++) {
                double a=u*Math.PI/LAT, h=v*Math.PI/LAT, seed=dimension*.431;
                double terrain=Math.sin(a*3+h*5+seed)+Math.cos(a*7-h*3+seed)+.6*Math.sin(a*5-h*11);
                int color;
                if (dimension==0) {
                    color = terrain>2.09 ? 0x65c6ac : terrain>1.74 ? 0x259dcb : terrain>.48 ? 0x2167b9 : 0x163c81;
                    double cloud = Math.sin(a*5+h*18+1.9*Math.sin(h*5)) + Math.cos(a*2-h*7);
                    if (cloud>1.42) color=0x80c3ed;
                    if (v==0 || v==LAT-1 || cloud>1.78) color=0xc5effe;
                } else if (gas) color = Math.sin(h*12+.25*Math.cos(a*3))+Math.sin(h*5)>.2 ? light : base;
                else color = terrain>.72 ? light : base;
                shades[v][u] = color;
            }
            last = dimension;
        }

        @Override public void render(PlanetProjector te, double x, double y, double z, float partial, int destroy, float alpha) {
            if (!te.enabled || destroy>=0) return;
            if (last!=te.dimension) build(te.dimension);
            double time=(te.getWorld().getTotalWorldTime()%1440+partial)*Math.PI/720;
            start();
            GlStateManager.translate(x+.5,y+1.56,z+.5);
            Tessellator t=Tessellator.getInstance();
            BufferBuilder b=t.getBuffer();
            boolean near=te.getDistanceSq(rendererDispatcher.entityX,rendererDispatcher.entityY,rendererDispatcher.entityZ)<225;
            int step=near?1:2;
            double rad=.732, rotation= Math.sin(time), roll=Math.cos(time);
            // Compute the rotation once per projection. Keep all colour channels in byte range.
            for (int i=0;i<=LON;i+=step) {
                sx[i]=S[i]*roll+C[i]*rotation;
                sz[i]=C[i]*roll-S[i]*rotation;
            }
            b.begin(GL11.GL_QUADS, DefaultVertexFormats.POSITION_COLOR);
            for (int v=0;v<LAT;v+=step) for(int u=0;u<LON;u+=step) {
                double sun=Math.min(1,.75+.27*((sz[u]*.86-sx[u]*.49)*S[v]-.55*C[v]));
                int c=shades[v][u];
                for(int j=0;j<4;j++) {
                    int a=v+(j>1?step:0), l=u+(j==1||j==2?step:0);
                    b.pos(rad*S[a]*sx[l],-rad*C[a],rad*S[a]*sz[l])
                        .color((int)((c>>16&255)*sun),(int)((c>>8&255)*sun),(int)((c&255)*sun),224).endVertex();
                }
            }
            t.draw();
            GlStateManager.depthMask(false);
            b.begin(GL11.GL_QUADS,DefaultVertexFormats.POSITION_COLOR);
            band(b,.25,.04,0,-1.04,0,0x71f1ff,212);
            band(b,.37,.014,0,-1.035,0,0x52adff,191);
            band(b,1.03,.016,-.23,0,.31,0x77dfff,218);
            if (near) for(int i=2;i<LAT;i+=2) {
                band(b,rad*S[i]+.003,.005,0,-rad*C[i],0,0x77dfff,119);
            }
            if (rings) {
                band(b,.88,.13,.14,0,-.19,0xffcc8c,191);
                band(b,1.035,.054,.14,0,-.19,0xffecbc,202);
            }
            double mx=Math.cos(time*4)*1.036,mz=Math.sin(time*4)*1.036;
            band(b,.001,.068,-.23,-.23*mx+.31*mz,.31,0xffb95f,255,mx,mz);
            for(int j=0;j<6;j++) {
                double a=j*Math.PI/3+time;
                for(int k=0;k<4;k++) {
                    double r=k<2?.25:.34, l=a+(k==1||k==2?.15:0);
                    vertex(b,r*Math.cos(l),k<2?-1.03:-.57,r*Math.sin(l),0x80ffff,k<2?117:18);
                }
            }
            t.draw();
            GlStateManager.depthMask(true);
            end();
        }
        private void band(BufferBuilder b,double radius,double width,double dx,double y,double dz,int color,int alpha,double... center) {
            for(int i=0;i<72;i++) for(int k=0;k<4;k++) {
                double a=(i+(k==1||k==2?1:0))*Math.PI/36;
                double r=radius+(k<2?0:width),x=r*Math.cos(a),z=r*Math.sin(a);
                vertex(b,x+(center.length>0?center[0]:0),y+x*dx+z*dz,z+(center.length>0?center[1]:0),color,alpha);
            }
        }
    }
}
