package newearth.preview;

import static java.lang.Math.*;
import static org.lwjgl.opengl.GL11.*;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

/** World-space optical model above the assembly terminal. The outer ring is 435 template blocks. */
final class BuildProjection {
    private static final int BLUE = 0x388fbf, ICE = 0xb1eeff, SEA = 0x47ddd8, LIVE = 0xffbb67;
    private static final List<int[]> ROOMS = new ArrayList<>();
    private static int geometry;
    private static LiftLink.Project built;

    static {
        try (BufferedReader input = new BufferedReader(new InputStreamReader(
                BuildProjection.class.getResourceAsStream("/station.rooms"), StandardCharsets.US_ASCII))) {
            String line;
            while ((line = input.readLine()) != null)
                ROOMS.add(java.util.Arrays.stream(line.split(" ")).mapToInt(Integer::parseInt).toArray());
        } catch (IOException e) {
            throw new IllegalStateException(e);
        }
    }

    private static void ink(int rgb, int alpha) {
        glColor4ub((byte)(rgb >>> 16), (byte)(rgb >>> 8), (byte)rgb, (byte)alpha);
    }

    private static void ring(double r, double y, int segments, int rgb, int alpha, double fill) {
        ink(rgb, alpha);
        glBegin(GL_LINE_STRIP);
        for (int i = 0; i <= segments * fill; i++) {
            double a = i * 2 * PI / segments;
            glVertex3d(sin(a) * r, y, cos(a) * r);
        }
        glEnd();
    }

    // Shade the sides separately so overlapping decks keep a visible silhouette.
    private static void unit(double x, double y, double z, double w, double h, double d,
            int c, boolean lit) {
        double x0 = x - w / 2, x1 = x + w / 2, z0 = z - d / 2, z1 = z + d / 2;
        if (lit) {
            ink(c, 118);
            glBegin(GL_QUADS);
            glVertex3d(x0,y+h,z0); glVertex3d(x1,y+h,z0); glVertex3d(x1,y+h,z1); glVertex3d(x0,y+h,z1);
            ink(0x235676, 115);
            for (double side : new double[]{z0, z1}) {
                glVertex3d(x0,y,side); glVertex3d(x1,y,side); glVertex3d(x1,y+h,side); glVertex3d(x0,y+h,side);
            }
            ink(0x277c9d, 126);
            for (double side : new double[]{x0, x1}) {
                glVertex3d(side,y,z0); glVertex3d(side,y,z1); glVertex3d(side,y+h,z1); glVertex3d(side,y+h,z0);
            }
            glEnd();
        }
        for (int edge = 0; edge < 2; edge++) {
            ink(c, lit ? (edge == 0 ? 142 : 215) : 96);
            double level = y + h * edge;
            glBegin(GL_LINE_LOOP);
            glVertex3d(x0,level,z0); glVertex3d(x1,level,z0);
            glVertex3d(x1,level,z1); glVertex3d(x0,level,z1);
            glEnd();
        }
        ink(c, lit ? 115 : 65);
        glBegin(GL_LINES);
        for (int k = 0; k < 4; k++) {
            double a = k % 2 == 0 ? x0 : x1, b = k < 2 ? z0 : z1;
            glVertex3d(a,y,b); glVertex3d(a,y+h,b);
        }
        glEnd();
    }

    private static void model(StationBill bill) {
        boolean trusses = bill.trusses();
        double[] fill = new double[8];
        for (int z = 0; z < 8; z++) fill[z] = (double)bill.delivered(z) / StationBill.TOTAL[z];
        double frame = trusses ? 1 : min(.975, fill[0]);
        glLineWidth(1.35F);
        for (int radius : new int[]{435, 210}) {
            int n = radius == 435 ? 64 : 32;
            int y = radius == 435 ? 13 : 0;
            ring(radius, y, 160, BLUE, 185, 1);
            ring(radius - 15, y - 9, 160, BLUE, 96, 1);
            ring(radius, y + 7, 160, ICE, 230, frame);
            ring(radius - 12, y - 6, 160, SEA, 220, frame);
            for (int i = 0; i < n; i++) {
                glPushMatrix();
                glRotated(i * 360. / n, 0, 1, 0);
                boolean present = (i + 1.) / n <= frame;
                if (present || i % 2 == 0)
                    unit(0, y - 6, radius - 8, i % 4 == 0 ? 34 : 19,
                            i % 4 == 0 ? 22 : 12, 28, present ? ICE : BLUE, present);
                glPopMatrix();
            }
        }
        for (int i = 0; i < 8; i++) {
            glPushMatrix();
            glRotated(i * 45, 0, 1, 0);
            ink(BLUE, 145);
            glBegin(GL_LINES);
            glVertex3d(0, 0, 35); glVertex3d(0, 12, 435);
            glEnd();
            if (frame > 0) unit(0, -4, 40 + 194 * frame, 11, 10, 388 * frame, SEA, true);
            glPopMatrix();
        }
        for (int h = -135; h <= 155; h += 29)
            ring(34 + 36 * exp(-h * h / 3200.), h, 24,
                    h < frame * 330 - 135 ? ICE : BLUE, 187, 1);
        unit(0, -177, 0, 39, 363, 39, frame > 0 ? SEA : BLUE, frame > 0);
        for (int[] room : ROOMS) {
            int zone = room[0];
            double f = fill[zone];
            if (f <= 0 || !trusses && zone != 0) continue;
            int hull = f == 1 ? SEA : f >= .5 ? 0x75bed5 : LIVE;
            unit(room[1], (room[2] - 145) * 1.55, room[3], room[4] + 6,
                    (room[5] + 6) * (1 + f), room[6] + 6, hull, f >= .5);
        }
        if (trusses && fill[2] == 1) {
            unit(0, 156, 0, 9, 95, 9, ICE, true);
            for (int s = -1; s <= 1; s += 2) {
                ring(28, 188 + 9 * s, 16, SEA, 240, 1);
                unit(44 * s, 148, 0, 74, 4, 5, ICE, true);
                unit(76 * s, 148, 0, 5, 32, 5, ICE, true);
                glPushMatrix();
                glTranslated(76 * s, 186, 0);
                glRotated(44 * s, 0, 0, 1);
                ring(22, 0, 16, ICE, 220, 1);
                ring(14, -5, 16, SEA, 220, 1);
                glPopMatrix();
            }
        }
        if (trusses && fill[4] == 1)
            for (int i = 0; i < 4; i++) unit(-226, -30, 33 * i - 50, 28, 63, 25, ICE, true);
        if (trusses && fill[6] == 1)
            for (int s = -1; s <= 1; s += 2) ringAt(38 * s, 84, 319, 22);
    }

    private static void ringAt(double x, double y, double z, int radius) {
        glPushMatrix();
        glTranslated(x, y, z);
        ring(radius, 0, 16, LIVE, 245, 1);
        glPopMatrix();
    }

    private static void wings(StationBill bill, double opening) {
        if (!bill.trusses()) return;
        double fraction = (double)bill.delivered(3) / StationBill.TOTAL[3];
        if (fraction <= 0) return;
        for (int s = -1; s <= 1; s += 2) {
            glPushMatrix();
            glTranslated(215 * s, 18, 0);
            glRotated(s * (1 - opening) * 79, 0, 0, 1);
            for (int i = 0; i < 8 * fraction; i++)
                unit(58 * s, 0, i * 25 - 88, 97, 5, 20, fraction == 1 ? 0x74b5ff : BLUE, true);
            glPopMatrix();
        }
    }

    static void draw(LiftLink.Project project, double x, double y, double z, double tick) {
        LiftRenderer.enter();
        try {
            glEnable(GL_DEPTH_TEST);
            glDepthMask(false);
            glDisable(GL_TEXTURE_2D);
            glBlendFunc(GL_SRC_ALPHA, GL_ONE);
            glTranslated(5 - x, 1.015 - y, 8.24 - z);
            ring(.44, 0, 56, SEA, 170, 1);
            ring(.32, .012, 56, ICE, 220, 1);
            ring(.395, .024, 56, project.installed ? SEA : LIVE, 228,
                    (double)project.bill.delivered(-1) / StationBill.TOTAL[8]);
            glBegin(GL_TRIANGLE_STRIP);
            for (int i = 0; i <= 64; i++) {
                double a = PI * i / 32;
                ink(SEA, 58); glVertex3d(sin(a) * .28, .02, cos(a) * .28);
                ink(BLUE, 0); glVertex3d(sin(a) * .96, .94, cos(a) * .96);
            }
            glEnd();
            glTranslated(0, 1.08 + .02 * sin(tick * .032), 0);
            glRotated(25, 1, 0, 0);
            glRotated((tick % 2400) * .15, 0, 1, 0);
            glScaled(.00286, .0037, .00286);
            glBlendFunc(GL_SRC_ALPHA, GL_ONE_MINUS_SRC_ALPHA);
            if (geometry == 0) geometry = glGenLists(1);
            if (built != project) {
                glNewList(geometry, GL_COMPILE);
                model(project.bill);
                glEndList();
                built = project;
            }
            glCallList(geometry);
            wings(project.bill, project.installed ? 1 : 0);
        } finally {
            LiftRenderer.leave();
        }
    }
}
