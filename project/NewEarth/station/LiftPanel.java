package newearth.preview;
import static org.lwjgl.opengl.GL11.*;
import net.minecraft.client.Minecraft;
import static newearth.preview.OrbitalLift.*;
import java.awt.*;
import java.awt.image.BufferedImage;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.util.math.Vec3d;
import net.minecraft.util.math.RayTraceResult;

/** Recessed flight panel in the B mullion. Both rendering and picking use this plane. */
final class LiftPanel {
    static final double X = .8660254037844386, R = 4.362, Y = 1.73, W = 1.04, H = 1.67;
    static final int[] faces = new int[12];
    static final int white = 0xe6f6ff, mist = 0x9ebdcb, aqua = 0x60eddf, amber = 0xffba60, deep = 0x07131f;
    static final String sans = "Microsoft YaHei", mono = "Consolas";
    static double ray(EntityPlayer p) {
        if (p == null || !inside(p)) return -1;
        Vec3d eye = p.getPositionEyes(1), v = p.getLook(1);
        double a = v.x * X - v.z * .5;
        if (a < .21) return -1;
        net.minecraft.util.math.BlockPos origin = anchor(p.world);
        double dx = eye.x - origin.getX() - .5, dz = eye.z - origin.getZ() - .5, t = (R - X * dx + dz * .5) / a;
        // Use the usual block reach on both sides, including the extra half
        // block in creative. The operator must still be inside and aim at glass.
        if (t < .03 || t > (p.capabilities.isCreativeMode ? 5 : 4.5)) return -1;
        double localX = .5 * (dx + t * v.x) + X * (dz + t * v.z);
        double localY = eye.y + v.y * t - origin.getY() - Y;
        return Math.abs(localX) <= W * .5 && Math.abs(localY) <= H * .5 ? t : -1;
    }
    @net.minecraftforge.fml.relauncher.SideOnly(net.minecraftforge.fml.relauncher.Side.CLIENT)
    static boolean focused() {
        Minecraft mc = Minecraft.getMinecraft();
        LiftLink.State s = LiftLink.view;
        if (s == null || mc.player == null || s.direction != 0 || !s.here(mc.player.dimension)) return false;
        double t = ray(mc.player);
        if (t < 0) return false;
        RayTraceResult h = mc.objectMouseOver;
        return h == null || h.typeOfHit == RayTraceResult.Type.MISS || h.hitVec == null
                || mc.player.getPositionEyes(1).distanceTo(h.hitVec) >= t - .04;
    }
    private static void rectangle(Graphics2D g, int c, int x, int y, int w, int h) {
        g.setColor(new Color(c));
        g.fillRect(x, y, w, h);
    }
    static void words(
            Graphics2D g, int c, String family, int size, String message, int x, int y, boolean center) {
        g.setFont(new Font(family, Font.BOLD, size));
        g.setColor(new Color(c));
        g.drawString(message, x - (center ? g.getFontMetrics().stringWidth(message) / 2 : 0), y);
    }
    static void stroke(Graphics2D g, int c, int w, int x, int y, int x1, int y1) {
        g.setColor(new Color(c));
        g.setStroke(new BasicStroke(w, BasicStroke.CAP_SQUARE, BasicStroke.JOIN_MITER));
        g.drawLine(x, y, x1, y1);
    }
    private static int skin(boolean up, int state) {
        // Ready, selected, locked, moving, docking, arrived.
        BufferedImage b = new BufferedImage(320, 512, BufferedImage.TYPE_INT_ARGB);
        Graphics2D g = b.createGraphics();
        g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        int signal = state == 2 || state == 4 ? amber : aqua, accent = state == 1 ? white : signal;
        rectangle(g, 0x111e2b, 0, 0, 320, 512);
        rectangle(g, 0x324855, 5, 5, 310, 502);
        rectangle(g, 0x08111b, 11, 10, 298, 492);
        g.setPaint(new GradientPaint(0, 20, new Color(0x183548), 0, 420, new Color(0x04101c)));
        g.fillRect(17, 16, 286, 480);
        rectangle(g, signal, 29, 29, 11, 22);
        words(g, white, mono, 23, "LIFT  01", 53, 50, false);
        for (int i = 0; i < 4; i++)
            rectangle(g, i < 3 ? signal : 0x47636c, 246 + i * 12, 46 - i * 5, 7, 6 + i * 5);
        rectangle(g, 0x436271, 29, 67, 262, 3);
        String destination = up ? "双环空间站" : LiftLink.view.site.planet.title + "地面站";
        words(g, white, sans, Math.min(48, 278 / destination.length()), destination, 160, 135, true);
        words(g, mist, mono, 23, up ? "ORBITAL STATION" : "GROUND STATION", 160, 170, true);
        // A luminous, stepped direction mark over a quiet line drawing of the horizon.
        g.setColor(new Color(0x478294));
        g.setStroke(new BasicStroke(3));
        g.drawArc(-12, 286, 344, 174, 30, 120);
        g.setColor(new Color(0x284a62));
        g.drawArc(-12, 295, 344, 174, 30, 120);
        for (int i = 0; i < 15; i++)
            rectangle(g, i % 7 == 0 ? mist : 0x436271, 47 + i * 16, 319, 3, i % 7 == 0 ? 12 : 6);
        if (state == 2) {
            g.setColor(new Color(signal));
            g.setStroke(new BasicStroke(11));
            g.drawRoundRect(135, 204, 50, 66, 46, 46);
            rectangle(g, signal, 120, 229, 80, 48);
            rectangle(g, deep, 155, 239, 10, 24);
        } else if (state == 5) {
            stroke(g, signal, 12, 122, 235, 149, 259);
            stroke(g, signal, 12, 149, 259, 203, 203);
        } else {
            int d = up ? -1 : 1;
            for (int j = 0; j < 2; j++) {
                int y = 237 + d * (j * 32 - 5), c = j == 0 ? 0x367887 : accent;
                stroke(g, c, 11, 125, y - 21 * d, 160, y);
                stroke(g, c, 11, 160, y, 195, y - 21 * d);
            }
        }
        String[] label = {up ? "确认上行" : "确认下行", up ? "确认上行" : "确认下行", "舱门锁定",
                up ? "正在上行" : "正在下行", "正在对接", "已抵达"};
        boolean hi = state == 1;
        rectangle(g, signal, 31, 353, 258, 93);
        if (!hi) rectangle(g, state == 0 ? 0x114353 : 0x102735, 35, 357, 250, 85);
        words(g, hi ? deep : state == 0 ? white : signal, sans, 44, label[state], 160, 416, true);
        for (int i = 0; i < 16; i++) rectangle(g, state == 5 ? signal : 0x345260, 33 + i * 16, 469, 12, 7);
        g.dispose();
        return LiftRenderer.texture(b, true);
    }
    static void paint(int rgb) {
        glColor3ub((byte) (rgb >>> 16), (byte) (rgb >>> 8), (byte) rgb);
    }
    static void flat(double x, double y, double z, double w, double h, int rgb) {
        paint(rgb);
        glBegin(GL_QUADS);
        glVertex3d(x - w / 2, y - h / 2, z);
        glVertex3d(x + w / 2, y - h / 2, z);
        glVertex3d(x + w / 2, y + h / 2, z);
        glVertex3d(x - w / 2, y + h / 2, z);
        glEnd();
    }
    static void draw(LiftLink.State trip) {
        int dir = trip.direction;
        boolean up = dir == 0 ? trip.step == 0 : dir > 0;
        double q = (up ? trip.step : TRIP - trip.step) / (double) TRIP;
        int state = dir == 0 ? (focused() ? 1 : 0) : q < .094 ? 2 : q < .90 ? 3 : q < .97 ? 4 : 5;
        int idx = (up ? 0 : 6) + state;
        if (faces[idx] == 0) faces[idx] = skin(up, state);
        glPushMatrix();
        glTranslated(X * R, Y, -R * .5);
        glRotated(-60, 0, 1, 0);
        glDisable(GL_TEXTURE_2D);
        flat(0, 0, -.095, 1.15, 1.94, 0x1c2936);
        flat(0, 0, -.07, 1.126, 1.845, 0x899da9);
        flat(0, 0, -.04, 1.104, 1.802, 0x111b29);
        for (int i : new int[] {-1, 1}) {
            flat(i * .544, .52, -.008, .021, .423,
                    state == 2 || state == 4 ? amber
                            : state == 1     ? white
                                             : aqua);
            flat(i * .47, -.878, -.002, .085, .018, 0x718993);
        }
        glEnable(GL_TEXTURE_2D);
        glBindTexture(GL_TEXTURE_2D, faces[idx]);
        glColor4f(1, 1, 1, 1);
        glBegin(GL_QUADS);
        glTexCoord2d(0, 1);
        glVertex3d(-W / 2, -H / 2, 0);
        glTexCoord2d(1, 1);
        glVertex3d(W / 2, -H / 2, 0);
        glTexCoord2d(1, 0);
        glVertex3d(W / 2, H / 2, 0);
        glTexCoord2d(0, 0);
        glVertex3d(-W / 2, H / 2, 0);
        glEnd();
        glDisable(GL_TEXTURE_2D);
        if (dir != 0)
            for (int i = 0; i < Math.round(16 * q); i++)
                flat((39 + i * 16 - 160) * W / 320, (256 - 472) * H / 512, .002, .038, .023, aqua);
        flat(0, -.88, -.01, .29, .017, state == 2 || state == 4 ? amber : aqua);
        glColor4f(1, 1, 1, 1);
        glPopMatrix();
    }
}
