package newearth.client;

import micdoodle8.mods.galacticraft.api.vector.Vector3;
import micdoodle8.mods.galacticraft.core.client.fx.ParticleLaunchFlame;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.BufferBuilder;
import net.minecraft.client.renderer.GlStateManager;
import net.minecraft.client.renderer.Tessellator;
import net.minecraft.client.renderer.vertex.DefaultVertexFormats;
import net.minecraft.util.math.MathHelper;
import net.minecraftforge.fml.relauncher.Side;
import net.minecraftforge.fml.relauncher.SideOnly;
import newearth.EntityTier9Rocket;
import org.lwjgl.opengl.GL11;

/** The jets follow the rendered hull. GC particles trail behind it in world space. */
@SideOnly(Side.CLIENT)
public final class ShuttleExhaust {
    private static final int SIDES = 20;
    private static final float TAU = (float) (Math.PI * 2);

    private ShuttleExhaust() {}

    public static void particle(EntityTier9Rocket ship, Vector3 position, Vector3 motion, boolean launched) {
        Minecraft client = Minecraft.getMinecraft();
        if (client.getRenderViewEntity() == null || client.effectRenderer == null) return;
        ParticleLaunchFlame flame = new ParticleLaunchFlame(ship.world, position, motion, launched, ship.getDriver());
        if (ship.getRocketTier() == 10) flame.setRBGColorF(.63F, .24F, 1);
        else flame.setRBGColorF(.16F, .74F, 1);
        flame.setAlphaF(launched ? .18F : .8F);
        client.effectRenderer.addEffect(flame);
    }

    static void render(boolean singularity, boolean running, boolean launched, float time, float angle, float thrust) {
        Tessellator tessellator = Tessellator.getInstance();
        BufferBuilder buffer = tessellator.getBuffer();
        GlStateManager.disableTexture2D();
        GlStateManager.disableAlpha();
        GlStateManager.enableBlend();
        GlStateManager.tryBlendFuncSeparate(GL11.GL_SRC_ALPHA, GL11.GL_ONE_MINUS_SRC_ALPHA, GL11.GL_ONE, GL11.GL_ZERO);
        GlStateManager.depthMask(false);
        GlStateManager.shadeModel(GL11.GL_SMOOTH);
        try {
            buffer.begin(GL11.GL_QUADS, DefaultVertexFormats.POSITION_COLOR);
            float pulse = 1 + .045F * MathHelper.sin(time * .84F) + .023F * MathHelper.sin(time * 2.37F);
            float orbit = (float) Math.toRadians(angle);
            if (singularity) {
                orbit(buffer, -orbit, 1.56F, .51F, .27F, 0xffbb56);
                orbit(buffer, orbit, 1.44F, .51F, -.30F, 0xe192ff);
            } else {
                orbit(buffer, orbit, 1.43F, .51F, .19F, 0x57faff);
            }
            if (running && singularity) {
                vortex(buffer, (launched ? 7.7F : .72F) * pulse * thrust, time, launched);
            } else if (running) {
                float length = (launched ? 3.35F : .42F) * pulse * thrust;
                plasma(buffer, -.6162F, -.2691F, length);
                plasma(buffer, .6162F, -.2691F, length);
                plasma(buffer, 0, .7137F, length * 1.07F);
            }
            tessellator.draw();
        } finally {
            GlStateManager.depthMask(true);
            GlStateManager.disableBlend();
            GlStateManager.enableAlpha();
            GlStateManager.enableTexture2D();
            GlStateManager.color(1, 1, 1, 1);
        }
    }

    /** The starship has no jets of its own. Six long ice-blue plumes appear only while it jumps. */
    static void starship(BufferBuilder b, float power, float time) {
        float pulse = power * (1 + .05F * MathHelper.sin(time * .84F) + .03F * MathHelper.sin(time * 2.37F));
        for (int i = 0; i < 3; i++) {
            float a = TAU * i / 3 + TAU / 4;
            plume(b, 1.51F * MathHelper.cos(a), 1.51F * MathHelper.sin(a), .60F, 11 * pulse, power);
            plume(b, -.56F * MathHelper.cos(a), -.56F * MathHelper.sin(a), .29F, 6.5F * pulse, power);
        }
    }

    private static void plume(BufferBuilder b, float x, float z, float r, float length, float power) {
        int glow = (int) (150 * power) << 24, core = (int) (250 * power) << 24;
        band(b,x,z,-.05F,r*1.15F,glow | 0x3f9dff,length*.35F,r*.95F,(int) (80 * power) << 24 | 0x3a86ff);
        band(b,x,z,length*.35F,r*.95F,(int) (80 * power) << 24 | 0x3a86ff,length,0,0x002b62ff);
        band(b,x,z,-.05F,r*.72F,core | 0xeafaff,length*.22F,r*.50F,core | 0xb5e6ff);
        band(b,x,z,length*.22F,r*.50F,core | 0xb5e6ff,length*.80F,0,0x0068b9ff);
    }

    // Three short luminous arcs orbit the motor even when viewed edge-on from the pad.
    private static void orbit(BufferBuilder b, float phase, float radius, float height, float tilt, int color) {
        for (int i = 0; i < 3; i++) {
            float start = i * TAU / 3 + phase;
            for (int j = 0; j < 14; j++) {
                float a = start + j * .105F, c = a + .105F;
                float y0 = height + tilt * MathHelper.sin(a - phase * .4F);
                float y1 = height + tilt * MathHelper.sin(c - phase * .4F);
                int c0 = color | (15 + j * 17) << 24;
                int c1 = j == 13 ? 0xfffaffff : color | (32 + j * 17) << 24;
                float w = j == 13 ? .046F : .023F;
                vertex(b,0,0,-y0-w,radius,c0,a);
                vertex(b,0,0,-y1-w,radius,c1,c);
                vertex(b,0,0,-y1+w,radius,c1,c);
                vertex(b,0,0,-y0+w,radius,c0,a);
            }
        }
    }

    private static void plasma(BufferBuilder b, float x, float z, float length) {
        band(b,x,z,-.10F,.33F,0xffb5ffff,length*.28F,.23F,0xfaffffff);
        band(b,x,z,length*.28F,.23F,0xfaffffff,length*.75F,.08F,0xd74beeff);
        band(b,x,z,length*.75F,.08F,0xd74beeff,length,0,0x0051adff);
        band(b,x,z,-.085F,.37F,0x892bd7ff,length*.38F,.32F,0x5d28b9ff);
        band(b,x,z,length*.38F,.32F,0x5d28b9ff,length,0,0x002b79ff);
        band(b,x,z,-.06F,.145F,0xffffffff,length*.63F,0,0x3effffff);
    }

    private static void vortex(BufferBuilder b, float length, float time, boolean launched) {
        // The luminous annulus converges to a narrow white core, then unravels into violet.
        band(b,0,0,-.15F,.59F,0xffffb343,length*.10F,.39F,0xfffff2c9);
        band(b,0,0,length*.10F,.39F,0xfffff2c9,length*.29F,.30F,0xffffffff);
        band(b,0,0,length*.29F,.30F,0xffffffff,length*.57F,.13F,0xf5fff0ff);
        band(b,0,0,length*.57F,.13F,0xf5fff0ff,length,0,0x00cb77ff);
        band(b,0,0,-.13F,.87F,0x70ff74db,length*.13F,.66F,0x659235ff);
        band(b,0,0,length*.13F,.66F,0x659235ff,length*.36F,.62F,0x738440ff);
        band(b,0,0,length*.36F,.62F,0x738440ff,length*.77F,.24F,0x4b773cff);
        band(b,0,0,length*.77F,.24F,0x4b773cff,length*1.07F,0,0x007136ff);
        band(b,0,0,-.06F,.32F,0xffffdf98,length*.18F,.21F,0xffffffff);
        band(b,0,0,length*.18F,.21F,0xffffffff,length*.70F,0,0x8df4fcff);
        if (!launched) return;
        // Three traveling ripples taper with the jet, with two interlaced ribbons around them.
        for (int i = 0; i < 3; i++) {
            float phase = (time * .022F + i / 3F) % 1;
            float d = length * (.03F + phase * .80F);
            float r = .98F * (1 - phase * .76F);
            int color = ((int) (245 * MathHelper.sin(phase * (TAU / 2))) << 24) | 0xffce7a;
            band(b,0,0,d-.2F,r*.91F,0x00fd88ff,d,r,color);
            band(b,0,0,d,r,color,d+.10F,r*.96F,0x00ff77ff);
        }
        for (int i = 0; i < 2; i++) {
            float angle = i * TAU / 2 - time * .19F;
            for (int j = 0; j < 52; j++) {
                float a = j / 52F, c = (j + 1) / 52F;
                ribbon(b,angle,length,a,-1);
                ribbon(b,angle,length,a,1);
                ribbon(b,angle,length,c,1);
                ribbon(b,angle,length,c,-1);
                ribbon(b,angle,length,c,-1);
                ribbon(b,angle,length,c,1);
                ribbon(b,angle,length,a,1);
                ribbon(b,angle,length,a,-1);
            }
        }
    }

    private static void ribbon(BufferBuilder b, float angle, float length, float t, int side) {
        float a = angle + t * TAU * 2.12F + side * .17F;
        float r = (1.17F - 1.09F * t) * (1 + .1F * MathHelper.sin(t * TAU * 3));
        b.pos(MathHelper.cos(a) * r, .03F - t * length, MathHelper.sin(a) * r)
                .color(255, side < 0 ? 195 : 126, side < 0 ? 65 : 255, (int) (252 * (1 - t * t))).endVertex();
    }

    private static void band(BufferBuilder b, float x, float z, float y0, float r0, int c0, float y1, float r1, int c1) {
        for (int i = 0; i < SIDES; i++) {
            float a = TAU * i / SIDES, next = TAU * (i + 1) / SIDES;
            vertex(b,x,z,y0,r0,c0,a);
            vertex(b,x,z,y0,r0,c0,next);
            vertex(b,x,z,y1,r1,c1,next);
            vertex(b,x,z,y1,r1,c1,a);
        }
    }

    private static void vertex(BufferBuilder b, float x, float z, float y, float r, int c, float a) {
        b.pos(x + MathHelper.cos(a) * r, -y, z + MathHelper.sin(a) * r)
                .color(c >> 16 & 255, c >> 8 & 255, c & 255, c >>> 24).endVertex();
    }
}
