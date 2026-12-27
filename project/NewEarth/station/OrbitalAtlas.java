package newearth.preview;

import java.awt.image.BufferedImage;
import java.io.File;
import java.io.IOException;
import javax.imageio.IIOImage;
import javax.imageio.ImageIO;
import javax.imageio.ImageWriteParam;
import javax.imageio.ImageWriter;
import javax.imageio.stream.ImageOutputStream;

import static java.lang.Math.*;

/**
 * Offline scenery for the orbital preview. Ray/sphere intersection keeps
 * features continuous across the panorama seam, foreshortens them near the
 * limb and converges to one point at the nadir. No terrain or map scans.
 */
public final class OrbitalAtlas {
    private static final int WIDTH = 4096, HEIGHT = 1024;
    private static final double TAU = 2 * PI;

    public static void main(String[] args) throws IOException {
        File out = new File(args[0]);
        if (!out.isDirectory() && !out.mkdirs()) throw new IOException("Cannot create " + out);
        for (OrbitSurface body : OrbitSurface.values()) {
            if (body == OrbitSurface.EARTH) continue; // Shared ocean panorama from the lift prototype
            BufferedImage img = new BufferedImage(WIDTH, HEIGHT, BufferedImage.TYPE_INT_RGB);
            double observer = 1 / cos(body.limb * PI * .5);
            for (int j = 0; j < HEIGHT; ++j) {
                double v = (j + .5) / HEIGHT;
                double theta = max(v, body.limb) * PI * .5;
                double normal = sqrt(max(0, 1 - pow(observer * cos(theta), 2)));
                double ray = (observer * sin(theta) - normal) * cos(theta);
                double radius = ray / (observer - 1);
                for (int i = 0; i < WIDTH; ++i) {
                    double a = ((i + .5) / WIDTH - .5) * TAU;
                    double x = sin(a) * radius, z = -cos(a) * radius;
                    img.setRGB(i, j, shade(body, v, normal, x, z));
                }
            }
            ImageWriter encoder = ImageIO.getImageWritersByFormatName("jpeg").next();
            try (ImageOutputStream output = ImageIO.createImageOutputStream(new File(out, body.key + ".jpg"))) {
                encoder.setOutput(output);
                ImageWriteParam p = encoder.getDefaultWriteParam();
                p.setCompressionMode(ImageWriteParam.MODE_EXPLICIT);
                p.setCompressionQuality(.94F);
                encoder.write(null, new IIOImage(img, null, null), p);
            } finally {
                encoder.dispose();
            }
        }
    }

    private static int shade(OrbitSurface body, double v, double n, double x, double z) {
        if (body == OrbitSurface.MOON) return rock(x, z, n, true);
        double distance = v - body.limb;
        double width = body == OrbitSurface.MARS ? .005 : .008;
        int rim = body == OrbitSurface.MARS ? 0xffd2a7 : 0xffefd1;
        int haze = body == OrbitSurface.MARS ? 0xce7250 : 0xc89d7a;
        if (distance <= 0) return tint(mix(haze, rim, exp(distance / (width * .45))), exp(distance / width));
        int land;
        if (body == OrbitSurface.MARS) land = rock(x, z, n, false);
        else land = bands(x, z, body == OrbitSurface.SATURN);
        double mist = exp(-distance / (.055 + width * 2));
        return mix(mix(land, haze, mist * .66), rim, exp(-distance / (width * 1.25)) * .94);
    }

    // Signed, repeatable value noise. Rotate each octave to avoid an axis-aligned grid.
    private static double random(int x, int z) {
        int v = x * 0x3a9b81d1 + z * 0x7ad31f35;
        v = (v ^ (v >>> 16)) * 0x45d9f3b;
        v = (v ^ (v >>> 16)) * 0x45d9f3b;
        return (v ^ (v >>> 16)) / 2147483648.0;
    }

    private static double noise(double x, double z) {
        int i = (int)floor(x), j = (int)floor(z);
        double u = smooth(x - i), v = smooth(z - j);
        return (random(i, j) * (1 - u) + random(i + 1, j) * u) * (1 - v)
                + (random(i, j + 1) * (1 - u) + random(i + 1, j + 1) * u) * v;
    }

    private static double terrain(double x, double z) {
        double f = 0, amp = .57;
        for (int i = 0; i < 7; ++i) {
            f += amp * noise(x, z);
            double oldX = x;
            x = 1.63 * x - 1.28 * z + 17;
            z = 1.28 * oldX + 1.63 * z - 13;
            amp *= .57;
        }
        return f;
    }

    // A sun-facing rim, shadowed inner slope, rough ejecta and a smaller central peak.
    private static double crater(double x, double z, double grain, double density) {
        int i = (int)floor(x), j = (int)floor(z);
        if (.5 + .5 * random(i - 33, j + 141) > density) return 0;
        double radius = .196 + .155 * random(i + 90, j - 47);
        double dx = (x - i - .5 + .143 * random(i, j + 222)) / radius;
        double dz = (z - j - .5 + .143 * random(i - 45, j)) / radius;
        double r = sqrt(dx * dx + dz * dz) + .07 * grain;
        if (r > 1.36) return 0;
        double light = (.82 * dx - .56 * dz) / max(r, .01);
        double rim = max(0, 1 - abs(r - 1.035) * 6.5);
        double bowl = max(0, 1 - abs(r - .765) * 3.1);
        double peak = max(0, 1 - r * 7);
        return rim * (.41 + .56 * light) - bowl * (.23 + .79 * light)
                - .19 * smooth((1 - r) * 9) + peak * .34;
    }

    private static int rock(double x, double z, double n, boolean lunar) {
        double basin = terrain(.64 * x + 35, .64 * z - 76);
        double hills = terrain(3.3 * x + 4 * basin, 3.3 * z - 79);
        double grain = terrain(39 * x + 2 * hills, 39 * z - 6);
        double impacts = lunar ? .82 : .098;
        double relief = crater(1.24 * x + 2.8, 1.24 * z - 11.5, grain, impacts)
                + .82 * crater(3.81 * x, 3.81 * z, grain, impacts)
                + .56 * crater(11 * x, 11 * z, grain, impacts)
                + .34 * crater(29 * x, 29 * z, grain, impacts);
        if (lunar) {
            double maria = smooth((.09 - basin - .16 * hills - .04 * grain) * 6);
            double alb = .66 + .4 * hills + .24 * grain - .39 * maria + .66 * relief * (1 - .45 * maria);
            return tint(mix(0x272b34, 0xb4b3ae, alb), .67 + .22 * n + .08 * tanh(x));
        }
        // Long branching chasms, cut across smooth dusty uplands and darker basalt.
        double wind = terrain(1.4 * x + 35, (z + .36 * x + .095 * hills) * 15);
        double scar = z + .42 * x - 1.45 + .23 * basin + .093 * hills + .034 * grain;
        double fork = scar + .27 * sin(1.7 * x) - .27 + .035 * wind;
        double rim = min(abs(scar), abs(fork) * 1.7);
        double edge = smooth((.085 - rim + hills * .067) * 21);
        double hillslope = terrain(13 * x + 2.2 * hills, 16 * z + basin * 2.9);
        double ridge = max(0, 1 - abs(hillslope + .22 * basin) * 7) * smooth(.51 + hills);
        double dust = .62 + .85 * basin + .27 * hills + .13 * grain + .24 * relief + .175 * wind;
        int ground = mix(0x642a21, 0xe2945d, dust);
        ground = mix(ground, 0x502329, .86 * edge);
        double lip = max(0, 1 - abs(rim - .092 + .035 * hills) * 29);
        return tint(ground, .74 + .23 * n + .093 * tanh(x) + .33 * relief
                + .17 * lip + .15 * ridge + .055 * hillslope + .09 * wind);
    }

    private static int bands(double x, double z, boolean saturn) {
        double lat = z * .91 - .32 * x + .028 * x * x;
        double swirl = 0, eye = 0;
        if (!saturn) {
            double dx = (x + .36) * 1.71, dz = (lat - 1.49) * 3.12;
            double r = hypot(dx, dz);
            swirl = exp(-.48 * r * r);
            eye = smooth((1.18 - r) * 3.9);
            double angle = 4.7 * swirl;
            lat = 1.49 + (dz * cos(angle) - dx * sin(angle)) / 3.12;
            x = (dx * cos(angle) + dz * sin(angle)) / 1.71 - .36;
        }
        double wisp = terrain(x * 1.35 + 40, lat * 3.4 + 43);
        double t = lat + wisp * (saturn ? .015 : .101 + .16 * swirl);
        double flow = terrain(x * 2 + 20, t * 29 + 89);
        double stripes = sin(t * 8) * .25 + sin(t * 19 + .73) * .18 + sin(t * 83) * .051
                + sin(t * 120 + 4 * wisp) * .046 + sin(t * 236) * .034;
        double f = .52 + stripes + .22 * flow + .12 * wisp;
        if (saturn) {
            double shadow = smooth((lat + .13) * 14) * smooth((.51 - lat) * 19);
            return tint(mix(0xb38a57, 0xffebbb, f), .91 - shadow * .41 + .05 * tanh(x));
        }
        int clouds = mix(0x773a26, 0xf8ebd4, f);
        return tint(mix(clouds, mix(0x862f21, 0xf5a167, f + .18 * wisp), eye),
                .85 + .10 * tanh(x) + .09 * flow + .13 * wisp);
    }

    private static double smooth(double f) {
        f = max(0, min(1, f));
        return f * f * (3 - 2 * f);
    }

    private static int rgb(double r, double g, double b) {
        return (int)max(0, min(255, r)) << 16 | (int)max(0, min(255, g)) << 8 | (int)max(0, min(255, b));
    }

    private static int tint(int c, double f) {
        return rgb((c >> 16) * f, (c >> 8 & 255) * f, (c & 255) * f);
    }

    private static int mix(int a, int b, double f) {
        f = max(0, min(1, f));
        return rgb((a >> 16) * (1 - f) + (b >> 16) * f,
                (a >> 8 & 255) * (1 - f) + (b >> 8 & 255) * f, (a & 255) * (1 - f) + (b & 255) * f);
    }
}
