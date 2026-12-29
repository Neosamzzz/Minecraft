package newearth.preview;

import static org.lwjgl.opengl.GL11.*;

import net.minecraft.client.Minecraft;
import net.minecraft.client.audio.ISound;
import net.minecraft.client.audio.MovingSound;
import net.minecraft.client.renderer.BufferBuilder;
import net.minecraft.client.renderer.Tessellator;
import net.minecraft.client.renderer.vertex.DefaultVertexFormats;
import net.minecraft.init.SoundEvents;
import net.minecraft.util.ResourceLocation;
import net.minecraft.util.SoundCategory;
import net.minecraft.util.SoundEvent;
import net.minecraft.util.math.BlockPos;

/** Clamps, exhaust and power lines of a station under way. Positions are block centres in the orbit. */
final class VoyageRenderer {
    /** The mouth of the main nozzle, and of the four outer and four inner attitude thrusters. */
    private static final double[] MAIN = {0, 44, 285, 10.5};
    private static final double[][] SMALL = {
        {-20, 99, 235, 3.6}, {20, 99, 235, 3.6}, {-20, 99, 251, 3.6}, {20, 99, 251, 3.6},
        {-13, 50, 261, 3.6}, {13, 50, 261, 3.6}, {-13, 50, 304, 3.6}, {13, 50, 304, 3.6}};
    /** Height and outer radius of the rings around the engine core, from the injectors to the throat. */
    private static final double[][] RINGS = {
        {89, 11.6}, {85, 11.6}, {77, 8.6}, {75, 8.6}, {66, 10.6}, {64, 10.6}, {58, 7.6}};
    private static final int SIDES = 24;
    /** Distance to the neighbouring shaft on the same world. */
    static final double NEIGHBOUR = 240;

    private VoyageRenderer() { }

    static void draw(Voyage v, boolean shaft, double x, double y, double z, double time) {
        Minecraft mc = Minecraft.getMinecraft();
        boolean dock = shaft && Math.hypot(x, z) < 160 && mc.world.isBlockLoaded(LiftSite.DOCK);
        boolean drive = v.moving() && mc.world.isBlockLoaded(new BlockPos(MAIN[0], MAIN[1], MAIN[2]));
        if (!dock && !drive) return;
        LiftRenderer.enter();
        try {
            glDisable(GL_TEXTURE_2D);
            glEnable(GL_DEPTH_TEST);
            glDepthFunc(GL_LEQUAL);
            glShadeModel(GL_SMOOTH);
            glTranslated(-x, -y, -z);
            Tessellator t = Tessellator.getInstance();
            BufferBuilder b = t.getBuffer();
            if (dock) {
                glDisable(GL_BLEND);
                glDepthMask(true);
                b.begin(GL_QUADS, DefaultVertexFormats.POSITION_COLOR);
                clamps(b, v.latch(), v.moving() && time % 1 < .5);
                t.draw();
            }
            if (drive) {
                glEnable(GL_BLEND);
                glDisable(GL_ALPHA_TEST);
                glBlendFunc(GL_SRC_ALPHA, GL_ONE);
                glDepthMask(false);
                b.begin(GL_QUADS, DefaultVertexFormats.POSITION_COLOR);
                power(b, v.charge(), time);
                fire(b, v, time);
                t.draw();
            }
        } finally {
            LiftRenderer.leave();
        }
    }

    /** Six arms on the underside of the coupling hold the collar of the shaft at Y31. */
    static void clamps(BufferBuilder b, double latch, boolean blink) {
        double swing = Math.toRadians(58 * (1 - latch));
        // A bearing ring around the guides carries the hinges.
        hoop(b, 7.1, 9.6, 34.1, 35.5);
        for (int i = 0; i < 6; i++) {
            double a = Math.PI * (i + .5) / 3;
            // The hinge, the arm and the claw, each a box in the plane of the arm: radius, height, half width.
            slab(b, a, 0, 0, 0, 9.4, 11.4, 33.2, 36.4, 1.5, 0x39485a);
            slab(b, a, swing, 10.4, 34.4, 9.8, 11.2, 26.4, 34.6, 1.05, 0xb9c7d3);
            slab(b, a, swing, 10.4, 34.4, 11.2, 11.6, 27.4, 33.4, .55, 0x223548);
            slab(b, a, swing, 10.4, 34.4, 8.75, 10.6, 26.2, 28.0, 1.25, 0x2d3d4e);
            slab(b, a, swing, 10.4, 34.4, 11.6, 11.72, 28.6, 29.8, .5, latch > .98 ? 0x61f4c0 : blink ? 0xffa53a : 0x5a3a18);
        }
    }

    private static void hoop(BufferBuilder b, double inner, double outer, double low, double high) {
        double[][] edge = {{outer, low}, {outer, high}, {inner, high}, {inner, low}};
        double[] tone = {.9, 1, .5, .55};
        for (int f = 0; f < 4; f++) for (int j = 0; j < SIDES; j++) {
            double[] e = edge[f], g = edge[(f + 1) % 4];
            double p = 2 * Math.PI * j / SIDES, q = 2 * Math.PI * (j + 1) / SIDES;
            int rgb = f == 0 && j % 4 == 0 ? 0x2d3d4e : 0x8b9bab;
            vertex(b, e[0] * Math.sin(p), e[1], e[0] * Math.cos(p), rgb, tone[f], 1);
            vertex(b, e[0] * Math.sin(q), e[1], e[0] * Math.cos(q), rgb, tone[f], 1);
            vertex(b, g[0] * Math.sin(q), g[1], g[0] * Math.cos(q), rgb, tone[f], 1);
            vertex(b, g[0] * Math.sin(p), g[1], g[0] * Math.cos(p), rgb, tone[f], 1);
        }
    }

    /** A box around the shaft axis, swung outwards about a hinge at the given radius and height. */
    private static void slab(BufferBuilder b, double a, double swing, double hr, double hy,
                             double r0, double r1, double y0, double y1, double w, int rgb) {
        double s = Math.sin(a), c = Math.cos(a), sw = Math.sin(swing), cw = Math.cos(swing);
        double[][] p = new double[8][];
        for (int i = 0; i < 8; i++) {
            double r = (i & 1) == 0 ? r0 : r1, y = (i & 2) == 0 ? y0 : y1, u = (i & 4) == 0 ? -w : w;
            double dr = r - hr, dy = y - hy;
            r = hr + dr * cw - dy * sw;
            y = hy + dr * sw + dy * cw;
            p[i] = new double[]{r * s + u * c, y, r * c - u * s};
        }
        int[][] faces = {{0, 1, 3, 2}, {4, 5, 7, 6}, {0, 1, 5, 4}, {2, 3, 7, 6}, {0, 2, 6, 4}, {1, 3, 7, 5}};
        double[] tone = {.74, .84, .56, 1, .66, .92};
        for (int f = 0; f < 6; f++) for (int k : faces[f]) vertex(b, p[k][0], p[k][1], p[k][2], rgb, tone[f], 1);
    }

    private static void vertex(BufferBuilder b, double x, double y, double z, int rgb, double k, double alpha) {
        b.pos(x, y, z).color((int) ((rgb >> 16 & 255) * k), (int) ((rgb >> 8 & 255) * k), (int) ((rgb & 255) * k),
                (int) (255 * Math.max(0, Math.min(1, alpha)))).endVertex();
    }

    /** Light runs from the injectors down to the throat, ring after ring, with pulses in the four feed columns. */
    static void power(BufferBuilder b, double charge, double time) {
        for (int i = 0; i < RINGS.length; i++) {
            double lit = OrbitalLift.ease(charge * (RINGS.length + 1) - i);
            if (lit <= 0) continue;
            double glow = lit * (.55 + .12 * Math.sin(time * 5 - i * .9));
            double y = RINGS[i][0] + .5, r = RINGS[i][1] + .08;
            band(b, 0, y, MAIN[2], r, y - .5, r, y + .5, 0x9fdcff, glow, glow);
            band(b, 0, y, MAIN[2], r + .3, y - 1.6, r, y, 0x3f8dff, 0, glow * .5);
            band(b, 0, y, MAIN[2], r, y, r + .3, y + 1.6, 0x3f8dff, glow * .5, 0);
        }
        if (charge <= 0) return;
        for (int sx = -1; sx <= 1; sx += 2) for (int sz = -1; sz <= 1; sz += 2) {
            double x = sx * 10.44, z = MAIN[2] + sz * 7;
            for (int y = 64; y < 90; y++) {
                double wave = Math.pow(.5 + .5 * Math.sin(y * .55 + time * 7), 6) * charge * .8;
                double next = Math.pow(.5 + .5 * Math.sin((y + 1) * .55 + time * 7), 6) * charge * .8;
                int rgb = sx < 0 ? 0xffb45e : 0x62b4ff;
                vertex(b, x, y, z - .35, rgb, 1, wave);
                vertex(b, x, y, z + .35, rgb, 1, wave);
                vertex(b, x, y + 1, z + .35, rgb, 1, next);
                vertex(b, x, y + 1, z - .35, rgb, 1, next);
            }
        }
    }

    private static void band(BufferBuilder b, double x, double y, double z, double r0, double y0, double r1, double y1,
                             int rgb, double a0, double a1) {
        for (int j = 0; j < SIDES; j++) {
            double p = 2 * Math.PI * j / SIDES, q = 2 * Math.PI * (j + 1) / SIDES;
            vertex(b, x + r0 * Math.sin(p), y0, z + r0 * Math.cos(p), rgb, 1, a0);
            vertex(b, x + r0 * Math.sin(q), y0, z + r0 * Math.cos(q), rgb, 1, a0);
            vertex(b, x + r1 * Math.sin(q), y1, z + r1 * Math.cos(q), rgb, 1, a1);
            vertex(b, x + r1 * Math.sin(p), y1, z + r1 * Math.cos(p), rgb, 1, a1);
        }
    }

    static void fire(BufferBuilder b, Voyage v, double time) {
        double main = v.thrust * (1 - .85 * v.hush());
        // The nozzles point down, the jump runs north. The plume trails astern as the speed grows.
        double sweep = v.jump == null ? .12 * v.away() : .12 + .8 * v.jump.stretch;
        if (main > .01) {
            double beat = 1 + .025 * Math.sin(time * 31) + .02 * Math.sin(time * 47);
            double length = (26 + 96 * main) * beat;
            plume(b, MAIN, 1.25, length, sweep, 0x2455e0, .10 * main, 1.3);
            plume(b, MAIN, 1.04, length * .93, sweep, 0x2f6dff, .15 * main, .9);
            plume(b, MAIN, .80, length * .80, sweep, 0x58a8ff, .24 * main, .75);
            plume(b, MAIN, .56, length * .66, sweep, 0x9fd0ff, .32 * main, .6);
            plume(b, MAIN, .32, length * .52, sweep, 0xf0f8ff, .60 * main, .4);
        }
        double jets = v.jets;
        if (jets <= .01) return;
        for (int i = 0; i < SMALL.length; i++) {
            // Short bursts out of step with each other, as a pilot would trim.
            double burst = jets * (.55 + .45 * Math.max(0, Math.sin(time * 6.3 + i * 2.4)));
            plume(b, SMALL[i], 1.05, 5 + 17 * burst, sweep, 0x6fb6ff, .22 * burst, 1.35);
            plume(b, SMALL[i], .55, 3 + 10 * burst, sweep, 0xf2f9ff, .55 * burst, .8);
        }
    }

    /** One hollow, fading tube that starts at a nozzle mouth and bends to the south. */
    private static void plume(BufferBuilder b, double[] mouth, double wide, double length, double sweep, int rgb,
                              double alpha, double flare) {
        int steps = 14;
        double[] at = new double[4], to = new double[4];
        for (int i = 0; i < steps; i++) {
            along(mouth, wide, length, sweep, flare, (double) i / steps, at);
            along(mouth, wide, length, sweep, flare, (i + 1.0) / steps, to);
            double a0 = alpha * fade((double) i / steps), a1 = alpha * fade((i + 1.0) / steps);
            for (int j = 0; j < SIDES; j++) {
                double p = 2 * Math.PI * j / SIDES, q = 2 * Math.PI * (j + 1) / SIDES;
                ring(b, mouth, at, p, rgb, a0);
                ring(b, mouth, at, q, rgb, a0);
                ring(b, mouth, to, q, rgb, a1);
                ring(b, mouth, to, p, rgb, a1);
            }
        }
    }

    private static double fade(double s) { return (1 - s) * (1 - s) * (1 + .35 * Math.cos(s * 26)); }

    /** Height, distance astern, radius and tilt of the tube at this fraction of its length. */
    private static void along(double[] mouth, double wide, double length, double sweep, double flare, double s, double[] out) {
        double bend = sweep * s * 1.25;
        out[0] = mouth[1] + 1 - length * s * (1 - .45 * Math.min(1, sweep) * s);
        out[1] = mouth[2] + length * sweep * s * s;
        out[2] = mouth[3] * wide * (1 + flare * s * .5) * Math.sqrt(1 - .8 * s * s);
        out[3] = Math.min(1.35, bend);
    }

    private static void ring(BufferBuilder b, double[] mouth, double[] at, double angle, int rgb, double alpha) {
        double u = at[2] * Math.sin(angle), w = at[2] * Math.cos(angle);
        vertex(b, mouth[0] + u, at[0] + w * Math.sin(at[3]), at[1] + w * Math.cos(at[3]), rgb, 1, alpha);
    }

    private static Rumble rumble;
    private static Voyage.Stage heard = Voyage.Stage.DOCKED;

    /** Once per tick. The engine is loud in the drive hall and a low hum elsewhere on the station. */
    static void sound(Minecraft mc, Voyage v) {
        if (v == null || mc.player == null) return;
        if (v.stage != heard) {
            if (heard == Voyage.Stage.CAPTURE && v.stage == Voyage.Stage.DOCKED) clank(mc, SoundEvents.BLOCK_ANVIL_LAND, .5F);
            else if (v.stage == Voyage.Stage.RELEASE) clank(mc, SoundEvents.BLOCK_PISTON_CONTRACT, .6F);
            heard = v.stage;
        }
        if (v.moving() && (rumble == null || rumble.isDonePlaying())) {
            rumble = new Rumble(mc);
            mc.getSoundHandler().playSound(rumble);
        }
    }

    private static void clank(Minecraft mc, SoundEvent event, float pitch) {
        double d = mc.player.getDistance(.5, 36, .5);
        if (d < 48) mc.world.playSound(.5, 36, .5, event, SoundCategory.BLOCKS, 3, pitch, false);
    }

    private static final class Rumble extends MovingSound {
        private final Minecraft mc;
        Rumble(Minecraft mc) {
            super(new SoundEvent(new ResourceLocation("galacticraftcore", "shuttle.shuttle")), SoundCategory.BLOCKS);
            this.mc = mc;
            repeat = true;
            repeatDelay = 0;
            volume = .01F;
            attenuationType = ISound.AttenuationType.NONE;
        }
        @Override public void update() {
            Voyage v = StationSky.voyage;
            if (v == null || !v.moving() || mc.player == null || !StationSky.showing(mc)) {
                donePlaying = true;
                return;
            }
            double distance = mc.player.getDistance(MAIN[0], 70, MAIN[2]);
            double near = .10 + .90 * Math.max(0, 1 - distance / 70);
            double wanted = near * Math.max(v.thrust, Math.max(.35 * v.jets, .3 * v.charge())) * (1 - .95 * v.hush());
            volume += (float) (wanted - volume) * .25F;
            pitch = .5F + .25F * (float) v.thrust;
            xPosF = (float) mc.player.posX;
            yPosF = (float) mc.player.posY;
            zPosF = (float) mc.player.posZ;
        }
    }
}
