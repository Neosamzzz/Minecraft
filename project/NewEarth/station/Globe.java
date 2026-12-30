package newearth.preview;

import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.io.InputStream;
import java.util.EnumMap;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import javax.imageio.ImageIO;
import net.minecraft.client.renderer.BufferBuilder;
import org.apache.logging.log4j.LogManager;

/** A small solid world for the projections, coloured from the same panorama as the windows. */
final class Globe {
    private static final int LON = 64, LAT = 32;
    /** Every globe leans to the south, where the crew stands, so that northern sites stay in view. */
    static final double LEAN = Math.toRadians(28);
    private static final double[] LIGHT = {-.42, .74, .52};
    private static final Map<OrbitSurface, CompletableFuture<int[]>> loaded = new EnumMap<>(OrbitSurface.class);

    private static final Map<OrbitSurface, double[]> shapes = new EnumMap<>(OrbitSurface.class);

    private Globe() { }

    /** Decoded away from the render thread. Until then the globe is a plain sphere. */
    private static int[] colours(OrbitSurface body) {
        return loaded.computeIfAbsent(body, b -> CompletableFuture.supplyAsync(() -> sample(b))).getNow(null);
    }

    static void await(OrbitSurface body) {
        colours(body);
        loaded.get(body).join();
    }

    private static int[] sample(OrbitSurface body) {
        int[] rgb = new int[(LAT + 1) * LON];
        BufferedImage small = null;
        if (!body.belt()) try (InputStream in = Globe.class.getResourceAsStream(StationSky.panorama(body))) {
            if (in == null) throw new IOException("Missing panorama");
            small = new BufferedImage(512, 128, BufferedImage.TYPE_INT_RGB);
            Graphics2D g = small.createGraphics();
            g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR);
            g.drawImage(ImageIO.read(in).getScaledInstance(512, 128, java.awt.Image.SCALE_AREA_AVERAGING), 0, 0, null);
            g.dispose();
        } catch (IOException | RuntimeException error) {
            LogManager.getLogger(StationPreview.ID).warn("Plain projection for {}", body, error);
            small = null;
        }
        // The panorama looks down from the station. Lay the ground out evenly from the pole to the equator,
        // stopping short of the horizon, so that its features keep their proportions.
        double reach = Math.tan(Math.min(Math.toRadians(74), (1 - body.limb) * Math.PI / 2 - .12));
        for (int j = 0; j <= LAT; j++) {
            double polar = Math.PI * j / LAT, half = Math.min(polar, Math.PI - polar) / (Math.PI / 2);
            double down = Math.atan(reach * half);
            // The other half repeats it with a twist, or the equator would look like a mirror.
            int twist = (int)Math.round(Math.max(0, polar - Math.PI / 2) / Math.PI * 1.2 * 512);
            int row = (int)Math.min(127, Math.max(0, 128 * (1 - down / (Math.PI / 2))));
            for (int i = 0; i < LON; i++) {
                if (small != null) rgb[j * LON + i] = small.getRGB((i * 8 + 4 + twist) % 512, row) & 0xffffff;
                else {
                    double a = 2 * Math.PI * i / LON;
                    double grain = .5 + .28 * Math.sin(3 * a + 5 * polar) * Math.sin(polar) + .2 * Math.cos(5 * a - 9 * polar) * Math.sin(polar);
                    rgb[j * LON + i] = body == OrbitSurface.KUIPERBELT ? mix(0x5b7083, 0xc3d6df, grain)
                            : body.belt() ? mix(0x54463c, 0xa48b74, grain) : mix(0x4c6472, 0x9bb7c2, grain);
                }
            }
        }
        return rgb;
    }

    static boolean ready(OrbitSurface body) { return colours(body) != null; }

    /** The radius of the portrait below in its own pixels. Saturn leaves room for the rings. */
    static double span(OrbitSurface body, int size) { return size / (body == OrbitSurface.SATURN ? 4.5 : body.belt() ? 2.9 : 2.2); }

    /** A lit, coarse picture for the displays, meant to be enlarged without smoothing. */
    static BufferedImage portrait(OrbitSurface body, int size) {
        int[] rgb = colours(body);
        BufferedImage out = new BufferedImage(size, size, BufferedImage.TYPE_INT_ARGB);
        double r = span(body, size);
        if (body.belt()) for (int i = 0; i < 26; i++) {
            double a = i * 2.39996, far = 1.12 + .3 * (i * .618 % 1), small = .02 + .07 * (i * .377 % 1);
            ball(out, body, rgb, size / 2. + Math.cos(a) * far * r, size / 2. + Math.sin(a) * far * r, small * r, i);
        }
        ball(out, body, rgb, size / 2., size / 2., r, 0);
        return out;
    }

    private static void ball(BufferedImage out, OrbitSurface body, int[] rgb, double cx, double cy, double r, double turn) {
        int size = out.getWidth();
        double s = Math.sin(LEAN), c = Math.cos(LEAN);
        for (int py = 0; py < size; py++) for (int px = 0; px < size; px++) {
            double x = (px + .5 - cx) / r, y = (cy - py - .5) / r, flat = x * x + y * y;
            if (flat > 6) continue;
            double edge = body.belt() ? lump(body, Math.atan2(y, x) + turn, Math.PI / 2) : 1;
            double front = flat < edge * edge ? Math.sqrt(1 - flat / (edge * edge)) : -9;
            if (body == OrbitSurface.SATURN) {
                // The rings lie in the plane of the leaning equator.
                double depth = -y * c / s, wide = Math.sqrt(flat + depth * depth);
                if (wide > 1.28 && wide < 2.2 && Math.abs(wide - 1.93) > .035 && depth > front) {
                    double shade = .62 + .3 * Math.sin(wide * 31) * Math.sin(wide * 12);
                    out.setRGB(px, py, 0xff000000 | mix(0, 0xe0cba0, shade));
                    continue;
                }
            }
            if (front < 0) {
                double rim = Math.sqrt(flat) - 1;
                if (body.air && !body.belt() && rim < .05)
                    out.setRGB(px, py, (int)(150 * (1 - rim / .05) * Math.max(0, .35 - x * .5 + y * .6)) << 24 & 0xff000000 | 0xbcdcec);
                continue;
            }
            double ux = x, uy = y * c + front * s, uz = -y * s + front * c;
            double row = Math.acos(Math.max(-1, Math.min(1, uy))) / Math.PI * LAT;
            double column = ((Math.atan2(-ux, uz) + turn) / (2 * Math.PI) + 2) % 1 * LON;
            int ground = 0x6d8794;
            if (rgb != null) {
                int j = (int)Math.min(LAT - 1, row), i = (int)column % LON, k = (i + 1) % LON;
                ground = mix(mix(rgb[j * LON + i], rgb[j * LON + k], column - (int)column),
                        mix(rgb[(j + 1) * LON + i], rgb[(j + 1) * LON + k], column - (int)column), row - j);
            }
            double sun = Math.max(0, -.58 * x + .56 * y + .59 * front);
            out.setRGB(px, py, 0xff000000 | mix(0x05070a, ground, .05 + 1.1 * sun));
        }
    }

    static int mix(int from, int to, double t) {
        t = Math.max(0, Math.min(1, t));
        int rgb = 0;
        for (int shift = 0; shift <= 16; shift += 8) {
            int a = from >> shift & 255, b = to >> shift & 255;
            rgb |= (int)(a + (b - a) * t) << shift;
        }
        return rgb;
    }

    static void vertex(BufferBuilder b, double x, double y, double z, int rgb, double k, double alpha) {
        b.pos(x, y, z).color((int)Math.min(255, (rgb >> 16 & 255) * k), (int)Math.min(255, (rgb >> 8 & 255) * k),
                (int)Math.min(255, (rgb & 255) * k), (int)(255 * Math.max(0, Math.min(1, alpha)))).endVertex();
    }

    /** Turns a direction with +Y as the pole of the globe into the leaning frame of the projection. */
    static double[] lean(double x, double y, double z) {
        double s = Math.sin(LEAN), c = Math.cos(LEAN);
        return new double[]{x, y * c - z * s, y * s + z * c};
    }

    static double light(double[] n) {
        return .62 + .50 * Math.max(-.6, n[0] * LIGHT[0] + n[1] * LIGHT[1] + n[2] * LIGHT[2]);
    }

    /** A belt has no planet. One uneven rock carries its elevators. */
    private static double lump(OrbitSurface body, double a, double polar) {
        if (!body.belt()) return 1;
        double s = Math.sin(polar);
        return .87 + .07 * s * Math.sin(2 * a + 1) + .06 * s * Math.cos(3 * a - 4 * polar);
    }

    /** Direction times relief, and light, of every point on a globe. Only its place and size change between frames. */
    private static double[] relief(OrbitSurface body) {
        return shapes.computeIfAbsent(body, w -> {
            double[] shape = new double[(LAT + 1) * (LON + 1) * 4];
            for (int j = 0, p = 0; j <= LAT; j++) for (int i = 0; i <= LON; i++, p += 4) {
                double a = 2 * Math.PI * i / LON, polar = Math.PI * j / LAT;
                // The middle of the panorama is north.
                double[] n = lean(-Math.sin(a) * Math.sin(polar), Math.cos(polar), Math.cos(a) * Math.sin(polar));
                double k = lump(w, a, polar);
                for (int c = 0; c < 3; c++) shape[p + c] = n[c] * k;
                shape[p + 3] = light(n);
            }
            return shape;
        });
    }

    static void draw(BufferBuilder b, OrbitSurface body, double x, double y, double z, double r, boolean near) {
        int[] rgb = colours(body);
        double[] shape = relief(body);
        int step = near ? 1 : 2;
        double[][] ring = new double[2][LON / step * 5 + 5];
        for (int j = 0; j <= LAT; j += step) {
            double[] row = ring[j / step & 1], last = ring[(j / step & 1) ^ 1];
            for (int i = 0; i <= LON; i += step) {
                int p = i / step * 5, q = (j * (LON + 1) + i) * 4;
                row[p] = x + shape[q] * r;
                row[p + 1] = y + shape[q + 1] * r;
                row[p + 2] = z + shape[q + 2] * r;
                row[p + 3] = rgb == null ? 0x4f7f95 : rgb[j * LON + i % LON];
                row[p + 4] = shape[q + 3];
            }
            if (j == 0) continue;
            for (int i = 0; i < LON / step; i++) {
                corner(b, last, i);
                corner(b, last, i + 1);
                corner(b, row, i + 1);
                corner(b, row, i);
            }
        }
        if (body.belt()) rocks(b, body, x, y, z, r);
        if (body == OrbitSurface.SATURN) rings(b, x, y, z, r);
    }

    /** A plain little sphere: a world far from the route, or a star, which has no dark side. */
    static void speck(BufferBuilder b, double x, double y, double z, double r, int rgb, boolean shines) {
        int sides = shines ? 24 : 10, rows = sides / 2;
        for (int j = 0; j < rows; j++) for (int i = 0; i < sides; i++) for (int k = 0; k < 4; k++) {
            double p = Math.PI * (j + (k > 1 ? 1 : 0)) / rows, a = 2 * Math.PI * (i + (k == 1 || k == 2 ? 1 : 0)) / sides;
            double[] n = {Math.sin(p) * Math.sin(a), Math.cos(p), Math.sin(p) * Math.cos(a)};
            vertex(b, x + n[0] * r, y + n[1] * r, z + n[2] * r, rgb, shines ? 1 : light(n), 1);
        }
    }

    private static void corner(BufferBuilder b, double[] row, int i) {
        vertex(b, row[i * 5], row[i * 5 + 1], row[i * 5 + 2], (int)row[i * 5 + 3], row[i * 5 + 4], 1);
    }

    private static void rocks(BufferBuilder b, OrbitSurface body, double x, double y, double z, double r) {
        for (int i = 0; i < 46; i++) {
            double a = i * 2.39996, far = r * (1.18 + .5 * (i * .618 % 1)), size = r * (.018 + .045 * (i * .377 % 1));
            double[] p = lean(Math.sin(a) * far, r * .16 * Math.sin(i * 1.7), Math.cos(a) * far);
            int rgb = body == OrbitSurface.KUIPERBELT ? 0x9db4c2 : 0x8d7763;
            for (int f = 0; f < 4; f++) {
                double u = f * Math.PI / 2 + i, w = u + Math.PI / 2;
                for (int s = -1; s <= 1; s += 2) {
                    vertex(b, x + p[0], y + p[1] + s * size, z + p[2], rgb, s > 0 ? 1 : .5, 1);
                    vertex(b, x + p[0], y + p[1] + s * size, z + p[2], rgb, s > 0 ? 1 : .5, 1);
                    vertex(b, x + p[0] + Math.sin(u) * size, y + p[1], z + p[2] + Math.cos(u) * size, rgb, .8, 1);
                    vertex(b, x + p[0] + Math.sin(w) * size, y + p[1], z + p[2] + Math.cos(w) * size, rgb, .65, 1);
                }
            }
        }
    }

    private static void rings(BufferBuilder b, double x, double y, double z, double r) {
        double[][] bands = {{1.24, 1.42, .62}, {1.43, 1.60, 1}, {1.65, 1.80, .78}};
        for (double[] band : bands) for (int i = 0; i < LON; i++) for (int k = 0; k < 4; k++) {
            double a = 2 * Math.PI * (i + (k == 1 || k == 2 ? 1 : 0)) / LON, far = r * band[k < 2 ? 0 : 1];
            double[] p = lean(Math.sin(a) * far, 0, Math.cos(a) * far);
            vertex(b, x + p[0], y + p[1], z + p[2], 0xd9c39b, band[2], 1);
        }
    }

    /** Thin air around the outline, drawn with additive blending and facing the viewer. */
    static void halo(BufferBuilder b, OrbitSurface body, double x, double y, double z, double r, double[] eye) {
        if (!body.belt()) halo(b, x, y, z, r, eye, 0x5fc4ff, body.air ? 1.13 : 1.045, body.air ? .55 : .3);
    }

    static void halo(BufferBuilder b, double x, double y, double z, double r, double[] eye, int rgb, double wide, double alpha) {
        double[] n = {eye[0] - x, eye[1] - y, eye[2] - z};
        double d = Math.sqrt(n[0] * n[0] + n[1] * n[1] + n[2] * n[2]);
        if (d < r * 1.1) return;
        for (int i = 0; i < 3; i++) n[i] /= d;
        double flat = Math.hypot(n[0], n[2]);
        double[] u = flat < 1e-4 ? new double[]{1, 0, 0} : new double[]{n[2] / flat, 0, -n[0] / flat};
        double[] v = {n[1] * u[2] - n[2] * u[1], n[2] * u[0] - n[0] * u[2], n[0] * u[1] - n[1] * u[0]};
        // The outline of a near sphere lies in front of its centre and is a little smaller.
        double shift = r * r / d, edge = r * Math.sqrt(1 - r * r / (d * d));
        for (int i = 0; i < LON; i++) for (int k = 0; k < 4; k++) {
            double a = 2 * Math.PI * (i + (k == 1 || k == 2 ? 1 : 0)) / LON, far = edge * (k < 2 ? .99 : wide);
            double p = Math.sin(a) * far, q = Math.cos(a) * far;
            vertex(b, x + n[0] * shift + u[0] * p + v[0] * q, y + n[1] * shift + u[1] * p + v[1] * q,
                    z + n[2] * shift + u[2] * p + v[2] * q, rgb, 1, k < 2 ? alpha : 0);
        }
    }
}
