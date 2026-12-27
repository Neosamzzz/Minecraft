package newearth.preview;

import java.awt.image.BufferedImage;
import java.io.IOException;
import java.io.InputStream;
import java.lang.reflect.Method;
import java.util.function.BooleanSupplier;
import javax.imageio.ImageIO;
import micdoodle8.mods.galacticraft.core.client.SkyProviderOrbit;
import micdoodle8.mods.galacticraft.core.dimension.WorldProviderOverworldOrbit;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.WorldClient;
import net.minecraft.client.renderer.GlStateManager;
import net.minecraft.client.renderer.texture.DynamicTexture;
import net.minecraft.client.renderer.tileentity.TileEntityRendererDispatcher;
import net.minecraft.tileentity.TileEntity;
import newearth.outpost.PlanetProjector;
import net.minecraftforge.client.IRenderHandler;
import static org.lwjgl.opengl.GL11.*;

/** Retain GC's starfield, sun and spin. Replace only its flat map below the station. */
final class StationSky extends SkyProviderOrbit {
    private static final BooleanSupplier SHADERS = shaderProbe();
    private static StationSky terrestrial, other;

    // Optional Actinium/Iris. Query the active pack rather than the setting:
    // a pack that failed to load still has its checkbox enabled.
    private static BooleanSupplier shaderProbe() {
        try {
            Class<?> api = Class.forName("net.irisshaders.iris.api.v0.IrisApi");
            Object iris = api.getMethod("getInstance").invoke(null);
            Method active = api.getMethod("isShaderPackInUse");
            return () -> {
                try { return Boolean.TRUE.equals(active.invoke(iris)); }
                catch (ReflectiveOperationException ignored) { return false; }
            };
        } catch (ReflectiveOperationException | LinkageError ignored) {
            return () -> false;
        }
    }

    private static DynamicTexture surface, ice;
    private static OrbitSurface loaded;
    private static int globe, rings;
    private final boolean earth;

    private StationSky(boolean earth) {
        super(null, earth, true);
        this.earth = earth;
        spinAngle = -43;
    }

    static void install(Minecraft mc) {
        if (!(mc.world.provider instanceof WorldProviderOverworldOrbit) || !mc.isIntegratedServerRunning()
                || !StationPreview.SAVE.equals(mc.getIntegratedServer().getFolderName())) return;
        IRenderHandler current = mc.world.provider.getSkyRenderer();
        boolean earth = StationOrbit.view == OrbitSurface.EARTH;
        if (current instanceof StationSky && ((StationSky)current).earth == earth) return;
        // GC enables the vanilla Moon in its constructor. Don't show it a second time under a lunar station.
        if (earth && terrestrial == null) terrestrial = new StationSky(true);
        if (!earth && other == null) other = new StationSky(false);
        StationSky next = earth ? terrestrial : other;
        if (current instanceof SkyProviderOrbit) {
            next.spinDeltaPerTick = ((SkyProviderOrbit)current).spinDeltaPerTick;
            if (current instanceof StationSky) next.spinAngle = ((StationSky)current).spinAngle;
        }
        mc.world.provider.setSkyRenderer(next);
    }

    /** Keep one panorama on the GPU irrespective of the number of destinations. */
    private static void select(OrbitSurface body) {
        if (loaded == body) return;
        boolean earth = body == OrbitSurface.EARTH;
        String path = earth ? "/earth-limb.jpg" : "/newearth/station/" + body.key + ".jpg";
        try (InputStream in = StationSky.class.getResourceAsStream(path)) {
            if (in == null) throw new IOException("Missing " + path);
            BufferedImage img = ImageIO.read(in);
            if (img == null) throw new IOException("Invalid " + path);
            if (surface != null) surface.deleteGlTexture();
            surface = new DynamicTexture(img);
            surface.setBlurMipmap(true, false);
        } catch (IOException ex) {
            throw new IllegalStateException("Could not load orbital surface " + path, ex);
        }
        if (globe == 0) globe = glGenLists(1);
        glNewList(globe, GL_COMPILE);
        double start = earth ? .061 : body.limb - (body == OrbitSurface.MOON ? .001 : .034);
        double end = earth ? .102 : body.limb;
        // Pin the mesh to the limb. The Moon has a sharp edge without atmospheric glow.
        for (int j = 0; j < 112; j++) {
            glBegin(GL_QUAD_STRIP);
            for (int i = 0; i <= 256; i++) {
                for (int k = 0; k <= 1; k++) {
                    int row = j + k;
                    double u = i / 256.0;
                    double v = row < 16 ? start + (end - start) * row / 16 : end + (1 - end) * (row - 16) / 96;
                    double az = (u - .5) * 2 * Math.PI, el = -v * Math.PI / 2;
                    double t = Math.min(1, row / 16.0);
                    glColor4d(1, 1, 1, t * t * (3 - 2 * t));
                    glTexCoord2d(u, Math.min(.9995, v));
                    glVertex3d(70 * Math.sin(az) * Math.cos(el), 70 * Math.sin(el),
                            -70 * Math.cos(az) * Math.cos(el));
                }
            }
            glEnd();
        }
        glEndList();
        loaded = body;
    }

    /** An inclined annulus with a transparent division. The planet occludes the far side. */
    private static void createRings() {
        BufferedImage img = new BufferedImage(2048, 1, BufferedImage.TYPE_INT_ARGB);
        for (int i = 0; i < img.getWidth(); ++i) {
            double f = i / 2047.0;
            double grain = .048 * Math.sin(1500 * f) + .081 * Math.sin(247 * f)
                    + .038 * Math.sin(653 * f) + .057 * Math.sin(54 * f);
            double opacity = f < .23 ? .21 : f < .67 ? .88 : f < .717 ? .041 : .60;
            if ((f > .879 && f < .889) || (f > .562 && f < .566)) opacity = .035;
            if (f < .016 || f > .993) opacity = 0;
            int a = (int)(255 * Math.min(.98, opacity * (1 + grain)));
            int r = (int)(201 * (1 + grain)), g = (int)(178 * (1 + grain)), b = (int)(142 * (1 + grain));
            img.setRGB(i, 0, (a << 24) | (r << 16) | (g << 8) | b);
        }
        ice = new DynamicTexture(img);
        ice.setBlurMipmap(true, false);
        double d = 1 / Math.cos(OrbitSurface.SATURN.limb * Math.PI / 2);
        double tilt = Math.toRadians(28);
        rings = glGenLists(1);
        glNewList(rings, GL_COMPILE);
        glBegin(GL_QUAD_STRIP);
        for (int j = 0; j <= 384; j++) {
            double t = j * Math.PI / 192;
            for (int side = 0; side < 2; side++) {
                double r = side == 0 ? 1.19 : 2.33;
                double s = r * Math.cos(t);
                glTexCoord2d(side, .5);
                glVertex3d(20 * r * Math.sin(t), 20 * (s * Math.cos(tilt) - d), 20 * s * Math.sin(tilt));
            }
        }
        glEnd();
        glEndList();
    }

    @Override
    public void render(float dt, WorldClient w, Minecraft mc) {
        if (SHADERS.getAsBoolean()) return;
        super.render(dt, w, mc);
        planet();
    }

    /**
     * Complementary synthesizes Overworld clouds over custom sky providers.
     * Actinium finishes its world pass immediately before RenderWorldLast. Restore
     * the GC sky only where the completed scene still has the far-plane depth.
     */
    static void behindStation(Minecraft mc, float partial) {
        IRenderHandler sky = mc.world.provider.getSkyRenderer();
        if (!(sky instanceof StationSky) || !SHADERS.getAsBoolean()) return;
        ((StationSky)sky).drawBackdrop(partial, mc);
    }

    private void drawBackdrop(float partial, Minecraft mc) {
        DistantDepth.protect();
        glPushAttrib(GL_ENABLE_BIT | GL_DEPTH_BUFFER_BIT | GL_VIEWPORT_BIT | GL_COLOR_BUFFER_BIT | GL_CURRENT_BIT);
        glEnable(GL_DEPTH_TEST);
        glDepthFunc(GL_EQUAL);
        glDepthMask(false);
        glDepthRange(1, 1);
        glDisable(GL_FOG);
        glDisable(GL_LIGHTING);
        glDisable(GL_BLEND);
        glDisable(GL_TEXTURE_2D);
        glDisable(GL_ALPHA_TEST);
        glDisable(GL_CULL_FACE);
        glMatrixMode(GL_PROJECTION);
        glPushMatrix();
        glLoadIdentity();
        glMatrixMode(GL_MODELVIEW);
        glPushMatrix();
        glLoadIdentity();
        glColor4f(.003F, .006F, .013F, 1);
        glBegin(GL_QUADS);
        glVertex2f(-1, -1);
        glVertex2f(1, -1);
        glVertex2f(1, 1);
        glVertex2f(-1, 1);
        glEnd();
        glPopMatrix();
        glMatrixMode(GL_PROJECTION);
        glPopMatrix();
        glMatrixMode(GL_MODELVIEW);
        glEnable(GL_CULL_FACE);
        glColor4f(1, 1, 1, 1);
        super.render(partial, mc.world, mc);
        planet();
        glPopAttrib();
        // The project's projection rings normally blend without writing depth.
        // Repaint only sky pixels behind those fine lines using the same renderer.
        glPushAttrib(GL_VIEWPORT_BIT | GL_DEPTH_BUFFER_BIT);
        try {
            glDepthRange(1, 1);
            glEnable(GL_DEPTH_TEST);
            glDepthFunc(GL_EQUAL);
            for (TileEntity te : mc.world.loadedTileEntityList) {
                if (!(te instanceof PlanetProjector) || te.isInvalid()
                        || mc.getRenderViewEntity() == null
                        || mc.getRenderViewEntity().getDistanceSq(te.getPos()) > te.getMaxRenderDistanceSquared()) continue;
                TileEntityRendererDispatcher.instance.render(te, partial, -1);
            }
        } finally {
            glPopAttrib();
        }
        GlStateManager.color(1, 1, 1, 1);
    }

    private void planet() {
        OrbitSurface body = StationOrbit.view;
        select(body);
        glPushAttrib(GL_LIGHTING_BIT | GL_ENABLE_BIT | GL_COLOR_BUFFER_BIT | GL_DEPTH_BUFFER_BIT | GL_CURRENT_BIT);
        glDepthMask(false);
        glDisable(GL_FOG);
        glDisable(GL_LIGHTING);
        glEnable(GL_TEXTURE_2D);
        glEnable(GL_BLEND);
        glDisable(GL_ALPHA_TEST);
        glShadeModel(GL_SMOOTH);
        glBlendFunc(GL_SRC_ALPHA, GL_ONE_MINUS_SRC_ALPHA);
        glPushMatrix();
        glRotatef(spinAngle, 0, 1, 0);
        if (body == OrbitSurface.SATURN) {
            if (rings == 0) createRings();
            glDisable(GL_CULL_FACE);
            glColor4f(1, 1, 1, 1);
            GlStateManager.bindTexture(ice.getGlTextureId());
            glCallList(rings);
        }
        GlStateManager.bindTexture(surface.getGlTextureId());
        glCallList(globe);
        glPopMatrix();
        glPopAttrib();
        GlStateManager.color(1, 1, 1, 1);
    }
}
