package newearth.preview;

import java.awt.image.BufferedImage;
import java.io.IOException;
import java.io.InputStream;
import java.lang.reflect.Method;
import java.util.concurrent.CompletableFuture;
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
import net.minecraftforge.client.IRenderHandler;
import newearth.client.WarpCurve;
import newearth.client.WarpField;
import org.lwjgl.opengl.GL14;
import static org.lwjgl.opengl.GL11.*;

/** Retain GC's starfield, sun and spin. Replace only its flat map below the station. */
final class StationSky extends SkyProviderOrbit {
    private static final BooleanSupplier SHADERS = shaderProbe("isShaderPackInUse", false);
    private static final BooleanSupplier SHADOW_PASS = shaderProbe("isRenderingShadowPass", false);
    private static StationSky terrestrial, other;

    // Optional Actinium/Iris. Query the active pack rather than the setting:
    // a pack that failed to load still has its checkbox enabled.
    static boolean shadowPass() {
        return SHADOW_PASS.getAsBoolean();
    }

    private static BooleanSupplier shaderProbe(String method, boolean fallback) {
        try {
            Class<?> api = Class.forName("net.irisshaders.iris.api.v0.IrisApi");
            Object iris = api.getMethod("getInstance").invoke(null);
            Method active = api.getMethod(method);
            return () -> {
                try { return Boolean.TRUE.equals(active.invoke(iris)); }
                catch (ReflectiveOperationException ignored) { return fallback; }
            };
        } catch (ClassNotFoundException absent) {
            return () -> false;
        } catch (ReflectiveOperationException | LinkageError ignored) {
            return () -> fallback;
        }
    }

    private static DynamicTexture surface, ice, parent;
    private static DynamicTexture groundParent;
    private static OrbitSurface groundMoon;
    private static OrbitSurface loaded;
    private static double[] reflected;
    private static double disk;

    static double planetLight(int channel) {
        return voyage == null || loaded != voyage.shown || reflected == null ? 0 : reflected[channel] * disk;
    }
    /** The windows follow the berth at the pace of this voyage. */
    static Voyage voyage;
    private static long clock, settled;
    /** At this many radii the planet is about one degree wide. */
    private static final double DISTANT = 110;
    private static OrbitSurface fetching;
    private static CompletableFuture<Panorama> next;
    private static int globe, rings;
    private final boolean earth;

    private StationSky(boolean earth) {
        super(null, earth, true);
        this.earth = earth;
        spinAngle = -43;
    }

    static void install(Minecraft mc) {
        if (!StationAir.station(mc.world)) return;
        IRenderHandler current = mc.world.provider.getSkyRenderer();
        // Entering the world shows the saved berth at once. Only a later change is a voyage.
        if (!(current instanceof StationSky)) settled = System.nanoTime() + 2_000_000_000L;
        if (StationPreview.CONSTRUCTION) {
            // Only the server starts and completes a move. Joining mid-flight resumes
            // the current leg instead of playing a second voyage after docking.
            LiftLink.Project state = LiftLink.snapshot;
            if (state == null || state.sites.isEmpty()) return;
            LiftSite from = state.sites.get(0);
            if (state.sailing > 0 && state.target > 0 && state.target < state.sites.size()) {
                LiftSite to = state.sites.get(state.target);
                if (flight != state || !(current instanceof StationSky)) {
                    double elapsed = (StationProject.duration(from, to) - state.sailing) / 20.;
                    voyage = Voyage.resume(from.planet, to.planet, WarpField.ready(), elapsed);
                    flight = state;
                    clock = System.nanoTime();
                }
            } else {
                if (flight != null || voyage == null || voyage.shown != from.planet)
                    voyage = new Voyage(from.planet);
                flight = null;
            }
        } else if (voyage == null || System.nanoTime() - settled < 0) voyage = new Voyage(StationOrbit.view);
        boolean earth = voyage.shown == OrbitSurface.EARTH;
        if (current instanceof StationSky && ((StationSky)current).earth == earth) return;
        // GC enables the vanilla Moon in its constructor. Don't show it a second time under a lunar station.
        if (earth && terrestrial == null) terrestrial = new StationSky(true);
        if (!earth && other == null) other = new StationSky(false);
        StationSky sky = earth ? terrestrial : other;
        if (current instanceof SkyProviderOrbit) {
            sky.spinDeltaPerTick = ((SkyProviderOrbit)current).spinDeltaPerTick;
            if (current instanceof StationSky) sky.spinAngle = ((StationSky)current).spinAngle;
        }
        mc.world.provider.setSkyRenderer(sky);
    }

    private static LiftLink.Project flight;

    static boolean travelling() { return voyage != null && (voyage.moving() || voyage.shown != StationOrbit.view); }

    /** True while the light is fully drawn out. */
    static boolean cruising() {
        return voyage != null && voyage.jump != null && voyage.leaving < 0
                && voyage.jumping > WarpCurve.CHARGE + WarpCurve.SURGE + .4;
    }

    static String status() { return voyage == null ? "已停靠" : voyage.status(); }

    /** What the main engine and the attitude thrusters are doing, 0 to 1. The plumes read the same values. */
    static double thrust() { return voyage == null ? 0 : voyage.thrust; }
    static double jets() { return voyage == null ? 0 : voyage.jets; }

    static boolean showing(Minecraft mc) {
        return mc.world != null && mc.world.provider.getSkyRenderer() instanceof StationSky;
    }

    private static void travel() {
        long now = System.nanoTime();
        double seconds = Math.min(.1, (now - clock) / 1e9);
        clock = now;
        if (!StationPreview.CONSTRUCTION) voyage.follow(StationOrbit.view, WarpField.ready());
        boolean ready = voyage.target == voyage.shown;
        if (!ready) {
            fetch(voyage.target);
            ready = next.isDone();
        }
        voyage.advance(seconds, ready);
    }

    private static final class Panorama {
        final int width, height;
        final int[] pixels;
        /** For a moon, the globe of its planet. */
        Panorama companion;
        Panorama(BufferedImage img) {
            width = img.getWidth();
            height = img.getHeight();
            pixels = img.getRGB(0, 0, width, height, null, 0, width);
        }
    }

    static String panorama(OrbitSurface body) {
        return body == OrbitSurface.EARTH ? "/earth-limb.jpg" : "/newearth/station/" + body.key + ".jpg";
    }

    /** Decode away from the render thread, so that the windows keep moving. */
    private static void fetch(OrbitSurface body) {
        if (fetching == body) return;
        fetching = body;
        next = CompletableFuture.supplyAsync(() -> {
            Panorama img = read(panorama(body));
            if (body.parent != null) img.companion = read("/newearth/station/" + body.key + "-parent.png");
            return img;
        });
    }

    private static Panorama read(String path) {
        try (InputStream in = StationSky.class.getResourceAsStream(path)) {
            if (in == null) throw new IOException("Missing " + path);
            BufferedImage img = ImageIO.read(in);
            if (img == null) throw new IOException("Invalid " + path);
            return new Panorama(img);
        } catch (IOException ex) {
            throw new IllegalStateException("Could not load orbital surface " + path, ex);
        }
    }

    private static DynamicTexture upload(DynamicTexture old, Panorama img) {
        if (old != null) old.deleteGlTexture();
        if (img == null) return null;
        DynamicTexture texture = new DynamicTexture(img.width, img.height);
        System.arraycopy(img.pixels, 0, texture.getTextureData(), 0, img.pixels.length);
        texture.updateDynamicTexture();
        texture.setBlurMipmap(true, false);
        return texture;
    }

    /** Keep one panorama, and the parent of a moon, on the GPU irrespective of the number of destinations. */
    private static void select(OrbitSurface body) {
        if (loaded == body) return;
        boolean earth = body == OrbitSurface.EARTH;
        fetch(body);
        Panorama img = next.join();
        fetching = null;
        next = null;
        surface = upload(surface, img);
        reflected = body.belt() ? null : StationShaders.reflectance(img.pixels, img.width, img.height);
        parent = upload(parent, img.companion);
        if (globe == 0) globe = glGenLists(1);
        glNewList(globe, GL_COMPILE);
        double start = earth ? .061 : body.belt() ? .02 : body.limb - (body.air ? .034 : .001);
        double end = earth ? .102 : body.limb;
        // Pin the mesh to the limb. A body without air has a sharp edge.
        for (int j = 0; j < 112; j++) {
            glBegin(GL_QUAD_STRIP);
            for (int i = 0; i <= 256; i++) {
                for (int k = 0; k <= 1; k++) {
                    int row = j + k;
                    double u = i / 256.0;
                    double v = row < 16 ? start + (end - start) * row / 16 : end + (1 - end) * (row - 16) / 96;
                    double az = (u - .5) * 2 * Math.PI, el = -v * Math.PI / 2;
                    // Only the limb changes colour. On Cleanroom even a redundant
                    // colour command gets replayed on the CPU for every frame.
                    // The final vertex of strip 15 leaves solid white for the cap.
                    if (j < 16) {
                        double t = row / 16.0;
                        double edge = t * t * (3 - 2 * t);
                        if (body.belt()) glColor4d(edge, edge, edge, 1);
                        else glColor4d(1, 1, 1, edge);
                    }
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
        // Repaint only projections actually drawn this frame. No full scan of
        // loaded tile entities or second rendering of tables outside the view.
        glPushAttrib(GL_VIEWPORT_BIT | GL_DEPTH_BUFFER_BIT);
        try {
            glDepthRange(1, 1);
            glEnable(GL_DEPTH_TEST);
            glDepthFunc(GL_EQUAL);
            // Resolve inherited methods against Minecraft's mapped class.
            for (TileEntity te : StationStrips.projections) {
                if (te.isInvalid() || te.getWorld() != mc.world) continue;
                TileEntityRendererDispatcher.instance.render(te, partial, -1);
            }
        } finally {
            glPopAttrib();
        }
        GlStateManager.color(1, 1, 1, 1);
    }

    /** The parent planet of a moon, framed by the northern bridge windows. The moon itself is drawn over it. */
    private void companion(OrbitSurface moon, double near) {
        double radius = moon.span / 2;
        // The glazing over the middle seat is clear from 2 to 32 degrees above the horizon.
        double height = Math.min(17, radius + 6);
        double half = 90 * Math.tan(Math.toRadians(radius)) * moon.parent.margin() * Math.pow(near, .85);
        glPushMatrix();
        glRotatef(spinAngle + 43, 0, 1, 0);
        glRotated(height, 1, 0, 0);
        glColor4d(1, 1, 1, Math.min(1, (1 - voyage.away()) * 5));
        globeQuad(parent, half);
        glPopMatrix();
    }

    // Complementary discards legacy custom sky textures. Only replace the missing disk
    // on the adapted pipeline. A tidally locked near-side observer sees it in a fixed direction.
    static void surfaceParent(Minecraft mc) {
        OrbitSurface moon = StationShaders.moon(mc.world.provider.getDimension());
        if (moon == null || !SHADERS.getAsBoolean() || shadowPass() || mc.player == null
                || mc.player.isInWater() || mc.player.isInLava()
                || mc.player.isPotionActive(net.minecraft.init.MobEffects.BLINDNESS)) return;
        if (groundMoon != moon) {
            groundParent = upload(groundParent, read("/newearth/station/" + moon.key + "-parent.png"));
            groundMoon = moon;
        }
        double radius = SurfaceLight.radius(moon);
        double half = 90 * Math.tan(radius) * moon.parent.margin();
        DistantDepth.protect();
        glPushAttrib(GL_ENABLE_BIT | GL_DEPTH_BUFFER_BIT | GL_VIEWPORT_BIT | GL_COLOR_BUFFER_BIT | GL_CURRENT_BIT);
        glPushMatrix();
        try {
            glEnable(GL_DEPTH_TEST);
            glDepthFunc(GL_EQUAL);
            glDepthMask(false);
            glDepthRange(1, 1);
            glDisable(GL_FOG);
            glDisable(GL_LIGHTING);
            glDisable(GL_CULL_FACE);
            glDisable(GL_ALPHA_TEST);
            glEnable(GL_TEXTURE_2D);
            glEnable(GL_BLEND);
            glBlendFunc(GL_SRC_ALPHA, GL_ONE_MINUS_SRC_ALPHA);
            glColor4f(1, 1, 1, 1);
            glRotated(Math.max(20, Math.toDegrees(radius) + 9), 1, 0, 0);
            globeQuad(groundParent, half);
        } finally {
            glPopMatrix();
            glPopAttrib();
            GlStateManager.color(1, 1, 1, 1);
        }
    }

    private static void globeQuad(DynamicTexture image, double half) {
        GlStateManager.bindTexture(image.getGlTextureId());
        glBegin(GL_QUADS);
        glTexCoord2f(0, 1); glVertex3d(-half, -half, -90);
        glTexCoord2f(1, 1); glVertex3d(half, -half, -90);
        glTexCoord2f(1, 0); glVertex3d(half, half, -90);
        glTexCoord2f(0, 0); glVertex3d(-half, half, -90);
        glEnd();
    }

    private void planet() {
        travel();
        disk = 0;
        WarpCurve jump = voyage.jump;
        double away = voyage.away();
        if (jump != null) {
            // North is the heading in every window, whatever the spin of the sky.
            WarpField.STATION.draw(jump, voyage.jumping, Math.min(1, voyage.jumping / .6) * jump.opacity);
            if (voyage.leaving < 0) return;
        }
        OrbitSurface body = voyage.shown;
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
        // Recede by a constant ratio. Shrinking the planet as well keeps it before the far plane.
        // A belt surrounds the station and has no outline to shrink, so it thins out instead.
        double near = body.belt() ? 1 : Math.pow(DISTANT, -away * away * (3 - 2 * away));
        if (body.parent != null) companion(body, near);
        glPushMatrix();
        // Turn it so that its northern edge stays at the same height in the bridge windows.
        double dip = body.limb * Math.PI / 2;
        double edge = Math.atan2(near * Math.cos(dip), near * Math.sin(dip) + 1 - near);
        // Projected area of the moving disk. The next terrain pass sees the sky just drawn.
        disk = Math.sin(edge) * Math.sin(edge) * (1 - away);
        glRotated(90 - Math.toDegrees(dip + edge), 1, 0, 0);
        if (body == OrbitSurface.SATURN) {
            if (rings == 0) createRings();
            glDisable(GL_CULL_FACE);
            glColor4f(1, 1, 1, 1);
            GlStateManager.bindTexture(ice.getGlTextureId());
            // The rings belong to a whole sphere, the panorama only to its visible cap. Match their outlines.
            glPushMatrix();
            double reach = Math.sin(edge) / Math.cos(dip);
            glScaled(reach, reach, reach);
            glTranslated(0, 20 / Math.cos(dip) - 20 / Math.sin(edge), 0);
            glRotatef(spinAngle, 0, 1, 0);
            glCallList(rings);
            glPopMatrix();
        }
        if (body.belt()) {
            GL14.glBlendColor(0, 0, 0, (float)Math.max(0, 1 - 1.5 * away));
            glBlendFunc(GL_CONSTANT_ALPHA, GL_ONE);
        }
        glScaled(near, near, near);
        glTranslated(0, 70 - 70 / near, 0);
        glRotatef(spinAngle, 0, 1, 0);
        GlStateManager.bindTexture(surface.getGlTextureId());
        glCallList(globe);
        glPopMatrix();
        glPopAttrib();
        GlStateManager.color(1, 1, 1, 1);
    }
}
