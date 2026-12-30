package newearth.preview;

import static newearth.preview.OrbitalLift.*;
import static org.lwjgl.opengl.GL11.*;

import java.awt.image.BufferedImage;
import java.io.*;
import java.nio.*;
import java.util.HashMap;
import java.util.Map;
import java.util.zip.GZIPInputStream;
import javax.imageio.ImageIO;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiDownloadTerrain;
import net.minecraft.client.renderer.GlStateManager;
import net.minecraft.entity.Entity;
import net.minecraft.util.math.BlockPos;
import net.minecraftforge.client.event.GuiOpenEvent;
import net.minecraftforge.client.event.RenderWorldLastEvent;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.fml.common.eventhandler.EventPriority;
import net.minecraftforge.fml.common.eventhandler.SubscribeEvent;
import net.minecraftforge.fml.common.gameevent.TickEvent;
import org.lwjgl.BufferUtils;
import org.lwjgl.opengl.GL13;

/** Render the moving assembly against the real island and GC station, not a second sky or station. */
@Mod.EventBusSubscriber(modid = StationPreview.ID, value = net.minecraftforge.fml.relauncher.Side.CLIENT)
public final class LiftRenderer {
    private static final Map<String, int[]> meshes = new HashMap<>();
    private static boolean loaded;
    private static int stage;
    static int texture(BufferedImage image, boolean smooth) {
        int id = glGenTextures();
        glBindTexture(GL_TEXTURE_2D, id);
        int w = image.getWidth(), h = image.getHeight();
        ByteBuffer px = BufferUtils.createByteBuffer(w * h * 4);
        int[] row = new int[w];
        for (int y = 0; y < h; y++) {
            image.getRGB(0, y, w, 1, row, 0, w);
            for (int rgb : row)
                px.put((byte) (rgb >>> 16)).put((byte) (rgb >>> 8)).put((byte) rgb).put((byte) (rgb >>> 24));
        }
        px.flip();
        glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_MAG_FILTER, smooth ? GL_LINEAR : GL_NEAREST);
        glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_MIN_FILTER, GL_LINEAR);
        glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_WRAP_S, GL_REPEAT);
        glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_WRAP_T, GL_REPEAT);
        glTexImage2D(GL_TEXTURE_2D, 0, GL_RGBA8, w, h, 0, GL_RGBA, GL_UNSIGNED_BYTE, px);
        return id;
    }
    private static void load() throws IOException {
        // Gzip. Counts, PNGs and ASCII keys are big-endian length-prefixed.
        // Each batch identifies a texture, a render pass and packed XYZ/UV/RGBA vertices.
        InputStream source = LiftRenderer.class.getResourceAsStream("/lift.mesh");
        if (source == null) throw new IOException("Missing lift.mesh");
        try (DataInputStream in = new DataInputStream(new BufferedInputStream(new GZIPInputStream(source)))) {
            int nt = in.readInt();
            int[] textures = new int[nt + 1];
            for (int k = 1; k <= nt; k++) {
                byte[] b = new byte[in.readInt()];
                in.readFully(b);
                textures[k] = texture(ImageIO.read(new ByteArrayInputStream(b)), k > 3);
            }
            int n = in.readInt();
            for (int i = 0; i < n; i++) {
                byte[] key = new byte[in.readInt()];
                in.readFully(key);
                String name = new String(key, "US-ASCII");
                int nb = in.readInt();
                int[] ids = new int[nb * 2];
                for (int b = 0; b < nb; b++) {
                    int idx = in.readInt(), pass = in.readInt(), count = in.readInt();
                    byte[] bytes = new byte[count * 24];
                    in.readFully(bytes);
                    ByteBuffer verts = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN);
                    int id = glGenLists(1);
                    ids[b * 2] = pass;
                    ids[b * 2 + 1] = id;
                    glNewList(id, GL_COMPILE);
                    if (idx > 0) {
                        glEnable(GL_TEXTURE_2D);
                        glBindTexture(GL_TEXTURE_2D, textures[idx]);
                    } else
                        glDisable(GL_TEXTURE_2D);
                    glBegin(GL_TRIANGLES);
                    for (int j = 0; j < count; j++) {
                        float x = verts.getFloat(), y = verts.getFloat(), z = verts.getFloat(),
                              u = verts.getFloat(), v = verts.getFloat();
                        glColor4ub(verts.get(), verts.get(), verts.get(), verts.get());
                        glTexCoord2f(u, v);
                        glVertex3f(x, y, z);
                    }
                    glEnd();
                    glEndList();
                }
                meshes.put(name, ids);
            }
        }
        loaded = true;
    }
    static void enter() {
        glPushAttrib(GL_ALL_ATTRIB_BITS);
        glPushMatrix();
        GL13.glActiveTexture(GL13.GL_TEXTURE1);
        glDisable(GL_TEXTURE_2D);
        GL13.glActiveTexture(GL13.GL_TEXTURE0);
        glDisable(GL_LIGHTING);
        glDisable(GL_FOG);
        glDisable(GL_CULL_FACE);
        glEnable(GL_BLEND);
        glEnable(GL_ALPHA_TEST);
        glAlphaFunc(GL_GREATER, .013f);
        glBlendFunc(GL_SRC_ALPHA, GL_ONE_MINUS_SRC_ALPHA);
        glColor4f(1, 1, 1, 1);
    }
    static void leave() {
        glPopMatrix();
        glPopAttrib();
    }
    static void draw(String name) {
        int[] ids = meshes.get(name);
        if (ids == null) return;
        for (int i = 0; i < ids.length; i += 2)
            if (ids[i] == stage) glCallList(ids[i + 1]);
    }
    static void at(String name, double x, double y, double z) {
        glPushMatrix();
        glTranslated(x, y, z);
        draw(name);
        glPopMatrix();
    }
    static void door(String name, double open, double width) {
        double dx = open * .52 * width;
        at(name + "1", -dx, 0, 0);
        at(name + "2", dx, 0, 0);
    }
    static final FloatBuffer lens = BufferUtils.createFloatBuffer(16);
    private static final FloatBuffer view = BufferUtils.createFloatBuffer(16);
    private static final double[] clip = new double[16];

    // The extension uses an infinite far plane. Only reject a whole assembly
    // beyond one of the four side planes of the actual camera (including FOV,
    // view bobbing and third person). A normal chunk frustum clips the cable.
    private static boolean outsideView(double x, double y, double z, boolean orbit) {
        lens.clear();
        view.clear();
        GlStateManager.getFloat(GL_PROJECTION_MATRIX, lens);
        GlStateManager.getFloat(GL_MODELVIEW_MATRIX, view);
        for (int col = 0; col < 16; col += 4) {
            for (int row = 0; row < 4; row++) {
                clip[col + row] = lens.get(row) * view.get(col) + lens.get(row + 4) * view.get(col + 1)
                        + lens.get(row + 8) * view.get(col + 2) + lens.get(row + 12) * view.get(col + 3);
            }
        }
        double low = (orbit ? 31 - 131072 : G - 2) - y;
        double high = (orbit ? O + 9 : G + 131072) - y;
        for (int row = 0; row < 2; row++) {
            for (int sign = -1; sign <= 1; sign += 2) {
                double a = clip[3] + sign * clip[row], b = clip[7] + sign * clip[4 + row];
                double c = clip[11] + sign * clip[8 + row], d = clip[15] + sign * clip[12 + row];
                if (d - a * x - c * z + b * (b > 0 ? high : low) + 12 * (Math.abs(a) + Math.abs(c)) < -1)
                    return true;
            }
        }
        return false;
    }
    static int extensionNear, extensionFar;
    static void tone(int rgb, double k) {
        glColor3d(((rgb >> 16) & 255) * k / 255., ((rgb >> 8) & 255) * k / 255., (rgb & 255) * k / 255.);
    }
    // Sixteen sides, with four graphite service channels and pearl armor cheeks.
    static void skin(double y0, double y1, double r, double R, int rgb, boolean core) {
        for (int j = 0; j < 16; j++) {
            double mid = Math.PI * j / 8, a = mid - Math.PI / 16, b = mid + Math.PI / 16;
            double sa = Math.sin(a), ca = Math.cos(a), sb = Math.sin(b), cb = Math.cos(b);
            double noon = .83 + .10 * Math.sin(mid) + .08 * Math.cos(mid);
            int c = !core ? rgb
                          : (j % 4 == 0                  ? 0x182c42
                                            : j % 4 == 1 ? 0xc3d2df
                                            : j % 4 == 2 ? 0x798fa6
                                                         : 0xf0f4f4);
            tone(c, noon);
            glVertex3d(sa * r, y0, ca * r);
            glVertex3d(sb * r, y0, cb * r);
            glVertex3d(sb * R, y1, cb * R);
            glVertex3d(sa * R, y1, ca * R);
        }
    }
    static void fin(double a, double y0, double y1, double r0, double r1, double w0, double w1, int rgb) {
        double s = Math.sin(a), c = Math.cos(a);
        tone(rgb, 1);
        glVertex3d(s * r0 - c * w0, y0, c * r0 + s * w0);
        glVertex3d(s * r0 + c * w0, y0, c * r0 - s * w0);
        glVertex3d(s * r1 + c * w1, y1, c * r1 - s * w1);
        glVertex3d(s * r1 - c * w1, y1, c * r1 + s * w1);
    }
    private static void cheek(double s, double c, double x, double y, double z) {
        glVertex3d(c * x + s * z, y, c * z - s * x);
    }
    static void major(double y) {
        // One pair of locking rings every four shaft sections. Fins flare in from both sides.
        skin(y - 8, y - 4, 6.32, 8.6, 0x46637b, false);
        skin(y - 4, y - 4, 8.55, 8.94, 0x445367, false);
        skin(y - 2.1, y - 2.1, 8.21, 8.94, 0x172e3f, false);
        skin(y + 1.9, y + 1.9, 8.21, 9.27, 0x152432, false);
        skin(y + 4.7, y + 4.7, 8.66, 9.27, 0xdae8f1, false);
        skin(y - 4, y - 2.1, 8.94, 8.94, 0x162637, false);
        skin(y - 2.12, y + 1.9, 8.25, 8.25, 0x1b394b, false);
        skin(y - .54, y + .54, 8.44, 8.44, 0x61f4fa, false);
        skin(y + 1.9, y + 4.7, 9.27, 9.27, 0x253549, false);
        skin(y + 4.7, y + 8, 8.66, 6.55, 0xabb9cb, false);
        skin(y + 3.5, y + 4.4, 9.31, 9.31, 0xd1e1ec, false);
        for (int i = 0; i < 4; i++) {
            double a = Math.PI * (i + .5) * .5;
            int bright = i == 0 || i == 3 ? 0xecf2f6 : 0x8a9fb9;
            fin(a, y - 14, y - 2.8, 6.42, 10.82, 1.14, 2.49, 0x263c53);
            fin(a, y - 2.8, y + 3.8, 10.82, 10.82, 2.49, 2.49, 0x162434);
            fin(a, y + 3.8, y + 13.8, 10.82, 6.45, 2.49, 1.12, bright);
            fin(a, y - 1.4, y + 1.7, 10.91, 10.91, 1.64, 1.64, 0x223c4f);
            fin(a, y - .58, y + .59, 11.03, 11.03, 1.28, 1.28, 0xff9a42);
            double s = Math.sin(a), c = Math.cos(a);
            for (int side : new int[] {-1, 1}) {
                tone(side > 0 ? 0x536b82 : 0xb7c8d8, 1);
                double edge = side * 2.49;
                cheek(s, c, edge, y - 2.8, 10.82);
                cheek(s, c, edge, y + 3.8, 10.82);
                cheek(s, c, edge, y - 2.8, 7);
                cheek(s, c, side * 1.12, y - 14, 6.42);
                cheek(s, c, edge, y + 3.8, 10.82);
                cheek(s, c, side * 1.12, y + 13.8, 6.45);
                cheek(s, c, edge, y + 3.8, 7);
                cheek(s, c, edge, y - 2.8, 7);
            }
        }
    }
    static void ribs(double start, double end) {
        skin(start, end, 6.42, 6.42, 0, true);
        for (int n = 0; n < 4; n++) {
            double a = n * Math.PI / 2;
            fin(a, start, end, 6.39, 6.39, 1.53, 1.53, 0x16273a);
            fin(a, start, end, 6.48, 6.48, .37, .37, 0x50deef);
            fin(a + Math.PI * .25, start, end, 6.47, 6.47, .79, .79, 0x334a63);
        }
    }
    static int towerList(boolean distant) {
        int display = glGenLists(1);
        glNewList(display, GL_COMPILE);
        // Actinium replays every begin/end pair as a separate draw. Bake
        // the fin rotations into the vertices and submit the whole shaft once.
        glBegin(GL_QUADS);
        if (distant) {
            skin(0, 6, 8.7, 8.7, 0x464f62, false);
            skin(6, 12, 8.32, 6.35, 0xd1dbe5, false);
            ribs(7.08, 151.14);
        }
        ribs(151.1, 1080);
        ribs(1080, 3400);
        skin(3400, 16000, 6.42, 6.42, 0x4b687f, false);
        skin(16000, 131072, 6.42, 6.42, 0x425567, false);
        for (int j = distant ? 0 : 8; j <= 54; j++) {
            double y = 23.83 + j * 18;
            if (j % 4 != 2) {
                skin(y - 1, y + 1, 7.35, 7.35, 0x273d50, false);
                skin(y - 1, y - 1, 6.2, 7.35, 0x203745, false);
                skin(y + 1, y + 1, 6.2, 7.35, 0xabbdcb, false);
                skin(y + .22, y + .72, 7.50, 7.50, 0xb2d5df, false);
            }
        }
        for (int j = 2; j < 96; j += 4) major(23.83 + 18 * j);
        glEnd();
        glEndList();
        return display;
    }
    static void extension(boolean distant) {
        lens.clear();
        GlStateManager.getFloat(GL_PROJECTION_MATRIX, lens);
        double n = lens.get(14) / (lens.get(10) - 1.);
        if (n <= 0 || n > 1) return;
        lens.put(10, -1f);
        lens.put(14, (float) (-2 * n));
        glMatrixMode(GL_PROJECTION);
        glPushMatrix();
        glLoadIdentity();
        lens.rewind();
        GlStateManager.multMatrix(lens);
        glMatrixMode(GL_MODELVIEW);
        glDisable(GL_TEXTURE_2D);
        glDisable(GL_BLEND);
        glShadeModel(GL_SMOOTH);
        if (distant) {
            if (extensionFar == 0) extensionFar = towerList(true);
            glCallList(extensionFar);
        } else {
            if (extensionNear == 0) extensionNear = towerList(false);
            glCallList(extensionNear);
        }
        glColor4f(1, 1, 1, 1);
        glEnable(GL_BLEND);
        glMatrixMode(GL_PROJECTION);
        glPopMatrix();
        glMatrixMode(GL_MODELVIEW);
    }

    @SubscribeEvent(priority = EventPriority.LOW)
    public static void render(RenderWorldLastEvent event) {
        Minecraft mc = Minecraft.getMinecraft();
        Entity camera = mc.getRenderViewEntity();
        if (mc.world == null || mc.player == null || camera == null) return;
        int dim = mc.world.provider.getDimension();
        float t = event.getPartialTicks();
        double x = camera.lastTickPosX + (camera.posX - camera.lastTickPosX) * t - .5;
        double y = camera.lastTickPosY + (camera.posY - camera.lastTickPosY) * t;
        double z = camera.lastTickPosZ + (camera.posZ - camera.lastTickPosZ) * t - .5;
        LiftLink.Project project = LiftLink.snapshot;
        if (project != null) {
            for (int i = 0; i < project.sites.size(); i++) {
                LiftSite site = project.sites.get(i);
                if (site.dimension != dim) continue;
                BlockPos p = site.centre;
                double dx = x - p.getX(), dy = y - p.getY() + G, dz = z - p.getZ();
                if (Math.abs(dx - 5) < 22 && Math.abs(dz - 8) < 22 && Math.abs(dy - G) < 12)
                    if (!RouteProjection.show(project, site, dx, dy - G, dz, camera.getEyeHeight()))
                        BuildProjection.draw(project, dx, dy - G, dz, mc.world.getTotalWorldTime() + t);
                if (i != 0 || !project.installed) renderSite(null, false, false, dx, dy, dz);
            }
        }
        LiftSite hall = project == null ? RouteProjection.previewing() : null;
        if (hall != null && hall.dimension == dim && hall.centre.distanceSqToCenter(x + .5, y, z + .5) < 24 * 24)
            RouteProjection.show(null, hall, x - hall.centre.getX(), y - hall.centre.getY(), z - hall.centre.getZ(), camera.getEyeHeight());
        LiftLink.State trip = LiftLink.view;
        Voyage voyage = StationSky.showing(mc) && !StationSky.shadowPass() ? StationSky.voyage : null;
        if (voyage != null) VoyageRenderer.draw(voyage, trip != null && trip.orbit == dim && trip.site.planet == voyage.shown,
                x, y, z, (mc.world.getTotalWorldTime() % 72000 + t) / 20);
        if (voyage != null) ChartProjection.show(mc, t, x + .5, y, z + .5, camera.getEyeHeight());
        if (trip == null) return;
        boolean orbit = dim == trip.orbit;
        if (!orbit && dim != trip.site.dimension) return;
        BlockPos offset = orbit ? BlockPos.ORIGIN : trip.site.centre.subtract(LiftSite.ISLAND.centre);
        renderSite(trip, orbit, trip.aboard && camera == mc.player,
                x - offset.getX(), y - offset.getY(), z - offset.getZ());
    }

    private static void renderSite(LiftLink.State trip, boolean orbit, boolean ride, double x, double y, double z) {
        double distance = Math.hypot(x, z);
        if (orbit && (distance > 512 || !Minecraft.getMinecraft().world.isBlockLoaded(LiftSite.DOCK))) return;
        if (!ride && outsideView(x, y, z, orbit)) return;
        boolean here = trip != null && trip.here(orbit ? trip.orbit : trip.site.dimension);
        double floor = orbit ? O : G;
        double carY = ride ? y : here ? altitude(trip.step, orbit) : floor;
        double open = trip == null ? 0 : OrbitalLift.door(trip.step, trip.direction, orbit);
        Voyage voyage = orbit ? StationSky.voyage : null;
        if (voyage != null) open *= voyage.door();
        double shade = trip == null ? 0 : ease((trip.step - 496) / 36.) * (1 - ease((trip.step - 572) / 34.));
        boolean outside = !ride && (distance > 5.6 || y > floor + 4.6 || y < floor - 1);
        enter();
        try {
            if (!loaded) load();
            glEnable(GL_DEPTH_TEST);
            glDepthFunc(GL_LEQUAL);
            glTranslated(-x, floor - y, -z);
            // The fixed guides end at Y31. Continue below the GC return plane
            // visually, with the same locking rings as the surface shaft.
            if (orbit && !ride && voyage != null && voyage.shown == trip.site.planet && voyage.away() < .55) {
                double slide = voyage.slide() * VoyageRenderer.NEIGHBOUR;
                below(voyage.gap(), -slide);
                // The next shaft on the same world comes in from the other side.
                if (slide > 0) below(voyage.gap(), VoyageRenderer.NEIGHBOUR - slide);
            }
            if (orbit && (distance > 112 || Math.abs(y - O) > 120)) return;
            if (!orbit && !ride && distance > 190) {
                extension(true);
                return;
            }
            for (stage = 0; stage < 3; stage++) {
                glDepthMask(stage == 0);
                glBlendFunc(GL_SRC_ALPHA, stage == 2 ? GL_ONE : GL_ONE_MINUS_SRC_ALPHA);
                door(orbit ? "dock" : "main", open, 3.5);
                if (!orbit && outside) {
                    draw("baseRing");
                    for (int i = 0; i < 8; i++) at("shaft", 0, 18 * i, 0);
                    if (stage == 0) extension(false);
                }
                if (!here) continue;
                glPushMatrix();
                glTranslated(0, carY - floor, 0);
                draw("car");
                if (stage == 0) LiftPanel.draw(trip);
                door("cab", open, 3.51);
                if (shade > .002) at("shutters", 0, (1 - shade) * 4.05, 0);
                if (outside) draw("hull");
                if (ride && (orbit || carY > G + 3.8)) {
                    int index = (int) Math.floor((carY - floor) / 16.);
                    for (int k = index - 5; k <= index + 4; k++) {
                        if (!orbit && k < 1 || orbit && k >= 0) continue;
                        at("guide", 0, floor - carY + 16 * k, 0);
                    }
                }
                glPopMatrix();
            }
        } catch (IOException ex) {
            throw new IllegalStateException("Cannot load lift assembly", ex);
        } finally {
            leave();
        }
    }

    private static void below(double gap, double aside) {
        glPushMatrix();
        glTranslated(aside, 31 - O - gap, 0);
        glScaled(1, -1, 1);
        extension(true);
        glPopMatrix();
    }

    // Keep the last closed-shutter frame in VRAM while the destination dimension loads.
    private static int hold, holdDir;
    private static long captured;
    @SubscribeEvent
    public static void capture(TickEvent.RenderTickEvent event) {
        if (event.phase != TickEvent.Phase.END) return;
        LiftLink.State trip = LiftLink.view;
        if (trip == null || !trip.aboard) {
            if (hold != 0) {
                glDeleteTextures(hold);
                hold = 0;
            }
            return;
        }
        Minecraft mc = Minecraft.getMinecraft();
        if (!loaded || mc.currentScreen != null || mc.player == null) return;
        int left = (CROSS - trip.step) * trip.direction;
        if (trip.here(mc.player.dimension) && left >= 0 && left < 17 && (trip.direction < 0 || left > 0)) {
            enter();
            if (hold == 0) hold = glGenTextures();
            glBindTexture(GL_TEXTURE_2D, hold);
            glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_MIN_FILTER, GL_LINEAR);
            glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_MAG_FILTER, GL_LINEAR);
            glCopyTexImage2D(GL_TEXTURE_2D, 0, GL_RGB8, 0, 0, mc.displayWidth, mc.displayHeight, 0);
            holdDir = trip.direction;
            captured = System.nanoTime();
            leave();
        } else if (hold != 0 && left <= 0 && left > -7 && System.nanoTime() - captured < 5_000_000_000L)
            TransferView.stableFrame();
    }
    private static final class TransferView extends GuiDownloadTerrain {
        @Override
        public void drawScreen(int mouseX, int mouseY, float partial) {
            if (hold == 0 || System.nanoTime() - captured > 5_000_000_000L) {
                super.drawScreen(mouseX, mouseY, partial);
                return;
            }
            stableFrame();
        }
        static void stableFrame() {
            enter();
            glDisable(GL_DEPTH_TEST);
            glDepthMask(false);
            glDisable(GL_BLEND);
            glMatrixMode(GL_PROJECTION);
            glPushMatrix();
            glLoadIdentity();
            glMatrixMode(GL_MODELVIEW);
            glLoadIdentity();
            glEnable(GL_TEXTURE_2D);
            glBindTexture(GL_TEXTURE_2D, hold);
            glBegin(GL_QUADS);
            glTexCoord2f(0, 0);
            glVertex2f(-1, -1);
            glTexCoord2f(1, 0);
            glVertex2f(1, -1);
            glTexCoord2f(1, 1);
            glVertex2f(1, 1);
            glTexCoord2f(0, 1);
            glVertex2f(-1, 1);
            glEnd();
            glMatrixMode(GL_PROJECTION);
            glPopMatrix();
            glMatrixMode(GL_MODELVIEW);
            leave();
        }
    }
    @SubscribeEvent
    public static void loading(GuiOpenEvent e) {
        LiftLink.State trip = LiftLink.view;
        if (trip != null && trip.aboard && holdDir == trip.direction && hold != 0
                && e.getGui() instanceof GuiDownloadTerrain && !(e.getGui() instanceof TransferView))
            e.setGui(new TransferView());
    }
}
