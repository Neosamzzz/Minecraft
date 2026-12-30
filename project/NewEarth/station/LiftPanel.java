package newearth.preview;
import static org.lwjgl.opengl.GL11.*;
import static newearth.preview.StationStyle.*;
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
    static final String sans = "Microsoft YaHei";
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
        rectangle(g, LINE, 0, 0, 320, 512);
        rectangle(g, INK, 8, 8, 304, 496);
        String destination = up ? "双环空间站" : LiftLink.view.site.planet.title + "地面站";
        words(g, DUST, sans, 26, state == 5 ? "客梯到达" : "客梯前往", 30, 62, false);
        words(g, BONE, sans, Math.min(50, 258 / destination.length()), destination, 29, 122, false);
        // The shaft between the ground and the rings, with an arrow for the way this trip goes.
        int ink = state == 0 ? BONE : ORANGE;
        g.setStroke(new BasicStroke(4));
        g.setColor(new Color(up ? BONE : LINE));
        g.drawOval(62, 164, 196, 34);
        rectangle(g, LINE, 158, 199, 4, 122);
        g.setColor(new Color(up ? LINE : BONE));
        g.drawArc(-60, 316, 440, 440, 62, 56);
        if (state == 2) {
            rectangle(g, INK, 124, 212, 72, 92);
            g.setColor(new Color(ink));
            g.setStroke(new BasicStroke(9));
            g.drawRoundRect(142, 218, 36, 50, 34, 34);
            rectangle(g, ink, 130, 246, 60, 46);
            rectangle(g, INK, 156, 259, 8, 20);
        } else {
            rectangle(g, INK, 114, 212, 92, 92);
            if (state == 5) {
                stroke(g, ink, 12, 126, 260, 150, 284);
                stroke(g, ink, 12, 150, 284, 196, 232);
            } else {
                int d = up ? 1 : -1;
                g.setColor(new Color(ink));
                g.fillPolygon(new int[]{160, 204, 116}, new int[]{258 - 42 * d, 258 + 8 * d, 258 + 8 * d}, 3);
                g.fillRect(146, d > 0 ? 264 : 216, 28, 36);
            }
        }
        String[] label = {up ? "确认上行" : "确认下行", up ? "确认上行" : "确认下行", "舱门锁定",
                up ? "正在上行" : "正在下行", "正在对接", "已抵达"};
        if (state < 2) rectangle(g, state == 1 ? ORANGE : BONE, 29, 358, 262, 88);
        words(g, state < 2 ? INK : ORANGE, sans, 44, label[state], 160, 418, true);
        for (int i = 0; i < 16; i++) rectangle(g, state == 5 ? ORANGE : RAISED, 33 + i * 16, 469, 12, 7);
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
                    state == 0 ? BONE : ORANGE);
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
                flat((39 + i * 16 - 160) * W / 320, (256 - 472) * H / 512, .002, .038, .023, ORANGE);
        flat(0, -.88, -.01, .29, .017, state == 0 ? BONE : ORANGE);
        glColor4f(1, 1, 1, 1);
        glPopMatrix();
    }
}
