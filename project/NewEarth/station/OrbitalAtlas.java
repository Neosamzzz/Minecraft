package newearth.preview;

import java.awt.image.BufferedImage;
import java.io.File;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.util.Arrays;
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
        // Earth shares the ocean panorama from the lift prototype.
        Arrays.stream(OrbitSurface.values()).parallel().filter(b -> b != OrbitSurface.EARTH).forEach(b -> paint(b, out));
        Arrays.stream(OrbitSurface.values()).parallel().filter(b -> b.parent != null).forEach(b -> companion(b, out));
    }

    private static void paint(OrbitSurface body, File out) {
        try {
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
        } catch (IOException ex) {
            throw new UncheckedIOException(ex);
        }
    }

    private static int shade(OrbitSurface body, double v, double n, double x, double z) {
        switch (body) {
            case MOON: return rock(x, z, n, true);
            case MARS: case JUPITER: case SATURN: break;
            case TRARS9: return homeland(v - body.limb, x, z, n);
            case ASTEROIDS: return debris(v, x, z, 0x2a1a12, 0xa98363);
            case KUIPERBELT: return debris(v, x, z, 0x17303a, 0xb7dfe8);
            default: return outer(body, v - body.limb, x, z, n);
        }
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

    private static int outer(OrbitSurface body, double d, double x, double z, double n) {
        // A separate patch of the noise for every body, lit from the same side.
        double u = x + 31.7 * body.ordinal(), w = z - 17.3 * body.ordinal();
        switch (body) {
            case MERCURY: return dust(x, u, w, n, 0x35302e, 0xbfae9b, .93, .12);
            case CALLISTO: return dust(x, u, w, n, 0x211b19, 0xb3a18d, .96, .10);
            case RHEA: return dust(x, u, w, n, 0x68686b, 0xefebe3, .74, .08);
            case OBERON: return dust(x, u, w, n, 0x3a3031, 0xae9c96, .82, .25);
            case DEIMOS: return dust(x, u * .7, w * .7, n, 0x4a4037, 0xb8a78f, .22, .05);
            case ERIS: return dust(x, u, w, n, 0x9ea3ab, 0xfbfaf6, .12, .12);
            case CERES: {
                int c = dust(x, u, w, n, 0x2a2b2f, 0x92918d, .80, .12);
                double r = spot(u * .8, w * .8, .34);
                return mix(c, 0xf6fbff, smooth((.24 - r + .10 * terrain(u * 9, w * 9)) * 9));
            }
            case PHOBOS: {
                int c = dust(x, u, w, n, 0x2c2624, 0x94867a, .94, 0);
                double groove = max(0, 1 - abs(sin((w + .33 * u + .11 * terrain(u, w)) * 5.4)) * 7);
                return tint(c, 1 - .30 * groove);
            }
            case TITANIA: {
                int c = dust(x, u, w, n, 0x4b4a4e, 0xc2bcb6, .58, .12);
                double rift = vein(u, w, .42, 5, .042);
                return tint(c, 1 - .52 * rift + .22 * vein(u + .05, w - .05, .42, 5, .036));
            }
            case IAPETUS: {
                double side = smooth(.5 + (x * .55 - z * .25 + .8 * terrain(u * .8, w * .8)) * 1.1);
                return mix(dust(x, u, w, n, 0x120d0a, 0x4d3a2b, .80, .1), dust(x, u, w, n, 0x8c877e, 0xf4efe4, .80, .1), side);
            }
            case MIRANDA: {
                int c = dust(x, u, w, n, 0x4a4746, 0xc4bdb6, .62, .1);
                double cell = spot(u * .42, w * .42, .72);
                double mask = smooth((1.35 - cell) * 5), angle = cell + .16 * abs(terrain(u * 2, w * 2));
                double step = angle * 7 - floor(angle * 7);
                return tint(c, 1 + mask * (.34 * step - .30 + .2 * terrain(u * 22, w * 4)));
            }
            case HAUMEA: {
                int c = dust(x, u, w, n, 0x8d9bb0, 0xfdfeff, .16, .1);
                double stain = smooth(1.15 - hypot(x - .9, z - 1.6) * .62 + .55 * terrain(u, w));
                return mix(c, 0xc4646c, .72 * stain);
            }
            case GANYMEDE: {
                double patch = smooth((terrain(u * .7, w * .7) + .05) * 7);
                double angle = 3 * noise(floor(u * .9) + 3, floor(w * .9)), way = u * cos(angle) + w * sin(angle);
                double groove = sin(way * 34 + 3 * terrain(u, w)) * patch;
                return tint(mix(dust(x, u, w, n, 0x2a2522, 0x7d7164, .9, .1), dust(x, u, w, n, 0x77716a, 0xd9d3c8, .5, .05), patch),
                        1 + .10 * groove);
            }
            case EUROPA: {
                double f = .5 + .5 * terrain(u * 1.2, w * 1.2) + .28 * terrain(u * 14, w * 14);
                int c = tint(mix(0xc3bcb0, 0xfaf8f2, f), .80 + .20 * n);
                c = mix(c, 0xa98062, .34 * smooth(terrain(u * .8 + 9, w * .8) * 3));
                double line = 0;
                for (int k = 0; k < 6; k++)
                    line = max(line, vein(u * cos(k) + w * sin(k), w * cos(k) - u * sin(k), .38 + .13 * k, 7 * k, .030 - .003 * k));
                return mix(c, 0x7b3b27, .80 * line);
            }
            case ENCELADUS: {
                double f = .55 + .4 * terrain(u * 2, w * 2) + .3 * terrain(u * 17, w * 17);
                int c = tint(mix(0xbcd2df, 0xffffff, f), .83 + .17 * n);
                double fine = max(vein(u, w, 1.3, 3, .045), vein(u, w, 2.6, 8, .05) * .7);
                double tiger = max(0, 1 - abs(sin((x * .9 - z * .35 + .13 * terrain(u, w)) * 4.3)) * 9)
                        * smooth(1.9 - hypot(x - .2, z - 1.3));
                return mix(mix(c, 0x7fb4cf, .55 * fine), 0x2f94b8, .85 * tiger);
            }
            case IO: {
                double f = .55 + .6 * terrain(u * .9, w * .9) + .22 * terrain(u * 11, w * 11);
                int c = mix(0xb77a1e, 0xf7e878, f);
                c = mix(c, 0xf3eedb, smooth((terrain(u * 1.3 + 40, w * 1.3) - .12) * 6) * .8);
                c = mix(c, 0x9c9440, smooth((terrain(u * 1.1 - 40, w * 1.1) - .30) * 5) * .4);
                double r = spot(u * .95, w * .95, .55) + .10 * terrain(u * 6, w * 6), q = spot(u * 2.7 + 9, w * 2.7, .5);
                c = mix(c, 0xb5371a, .80 * max(0, 1 - abs(r - .78) * 4.5));
                c = mix(c, 0x1c1410, smooth((.34 - r) * 8));
                c = mix(c, 0xff8a2a, smooth((.10 - r) * 16));
                return tint(mix(c, 0x2a1c14, smooth((.30 - q) * 8) * .9), .74 + .26 * n);
            }
            case TRITON: {
                double f = .5 + .55 * terrain(u, w) + .2 * terrain(u * 13, w * 13), warp = .5 * terrain(u * 3, w * 3), rind = spot(u * 4 + warp, w * 4 - warp, 1);
                int c = mix(0x9a7f84, 0xf4dcd6, f);
                c = tint(c, 1 - .16 * max(0, 1 - abs(rind - .9) * 3) * smooth(.4 + 1.6 * terrain(u * .7, w * .7)));
                double plume = smooth((terrain(u * 4.2, w * .8 + .5 * u) - .22) * 5) * smooth(z * .7);
                return tint(mix(c, 0x3f3338, .62 * plume), .80 + .20 * n);
            }
            case PLUTO: {
                double basin = .7 * terrain(u * .8, w * .8), heart = smooth((1.5 - hypot(x * .8 - .3, z - 1.9) + basin) * 3);
                double cell = spot(u * 3.1, w * 3.1, 1);
                int c = dust(x, u, w, n, 0x4b2c20, 0xdcbf9f, .42, .55);
                int plain = tint(mix(0xe2cfae, 0xfff6e4, .6 + .4 * terrain(u * 9, w * 9)), 1 - .13 * max(0, 1 - abs(cell - .95) * 5));
                return air(mix(c, plain, heart), d, 0x86a9cf, 0xcfe4f7, .0032, .16);
            }
            case BARNARDA_C1: {
                int c = dust(x, u, w, n, 0x8f95b8, 0xfbfbff, .30, .15);
                double onyx = smooth((terrain(u * 1.1, w * 1.1) - .16) * 8);
                double band = sin(terrain(u * 1.1, w * 1.1) * 60) * .5 + .5;
                return mix(c, tint(mix(0x15131c, 0x6d6580, band * .55), .8 + .3 * n), .92 * onyx);
            }
            case VENUS: {
                double warp = terrain(u * .5, w * .5), f = terrain(u * .8 + 1.4 * warp, w * 2.6 + 1.1 * warp);
                double fine = terrain(u * 3.4 + 2 * f, w * 13 + 3 * warp);
                return air(tint(mix(0xb98544, 0xfff0c4, .56 + .8 * f + .22 * fine), .86 + .14 * n), d, 0xf0cf8c, 0xfffae0, .012, .62);
            }
            case TITAN: {
                double f = terrain(u * .45, w * 1.1) + .16 * terrain(u * 1.8, w * 6);
                int c = air(mix(0xa9651c, 0xe9a94a, .55 + .55 * f), d, 0xe09a3e, 0xffd48a, .013, .80);
                return d > 0 ? c : mix(c, 0x5a60c8, .42 * smooth(-d * 60) * exp(d / .022));
            }
            case URANUS: return air(gas(x, u, w, 0x6fbecb, 0xbdeeee, .32, false), d, 0x9fe0e6, 0xe9ffff, .010, .55);
            case NEPTUNE: return air(gas(x, u, w, 0x15309a, 0x5b8dff, .85, true), d, 0x5c86f2, 0xcfe0ff, .010, .5);
            case PROXIMA_B: return air(living(d, x, u, w, n, body), d, 0xc7683f, 0xffc48c, .008, .7);
            case BARNARDA_C: return air(living(d, x, u, w, n, body), d, 0x6fc7c9, 0xe6fffb, .008, .7);
            case TAUCETI_F: return air(living(d, x, u, w, n, body), d, 0x6aa7dd, 0xe2f3ff, .008, .7);
            case KEPLER22B: return air(living(d, x, u, w, n, body), d, 0xf0b4d2, 0xfff2fb, .009, .7);
            default: throw new IllegalArgumentException("No scenery for " + body);
        }
    }

    private static int air(int land, double d, int haze, int rim, double width, double amount) {
        if (d <= 0) return tint(mix(haze, rim, exp(d / (width * .45))), exp(d / width));
        return mix(mix(land, haze, exp(-d / (.055 + width * 2)) * amount), rim, exp(-d / (width * 1.25)) * .94);
    }

    /** Distance from the centre of the nearest irregular cell, in cell radii. Large if the cell is empty. */
    private static double spot(double x, double z, double density) {
        double best = 9;
        int a = (int)floor(x), b = (int)floor(z);
        for (int i = a - 1; i <= a + 1; i++) for (int j = b - 1; j <= b + 1; j++) {
            if (.5 + .5 * random(i + 71, j - 12) > density) continue;
            best = min(best, hypot(x - i - .5 - .3 * random(i, j + 9), z - j - .5 - .3 * random(i - 9, j)) * 1.7);
        }
        return best;
    }

    /** A long curved line of the given width. */
    private static double vein(double x, double z, double f, int seed, double width) {
        double at = noise(x * f + 13 * seed, z * f - 7 * seed) + .035 * terrain(x * 3, z * 3);
        return max(0, 1 - abs(at) / width);
    }

    private static int dust(double x, double u, double w, double n, int lo, int hi, double impacts, double maria) {
        double basin = terrain(.64 * u + 35, .64 * w - 76), hills = terrain(3.3 * u + 4 * basin, 3.3 * w - 79);
        double grain = terrain(39 * u + 2 * hills, 39 * w - 6);
        double relief = crater(1.24 * u, 1.24 * w, grain, impacts) + .82 * crater(3.81 * u, 3.81 * w, grain, impacts)
                + .56 * crater(11 * u, 11 * w, grain, impacts) + .34 * crater(29 * u, 29 * w, grain, impacts);
        double low = smooth((.09 - basin - .16 * hills) * 6);
        double f = .60 + .38 * hills + .22 * grain - maria * low + .62 * relief;
        return tint(mix(lo, hi, f), .69 + .24 * n + .08 * tanh(x));
    }

    private static int gas(double x, double u, double w, int lo, int hi, double contrast, boolean storm) {
        double lat = w * .9 - .28 * u, eye = 0;
        if (storm) {
            double dx = (x + .2) * 1.3, dz = (w + 17.3 * OrbitSurface.NEPTUNE.ordinal() - 1.5) * 2.7, r = hypot(dx, dz);
            eye = smooth((1.0 - r) * 3);
            lat += .30 * exp(-r * r) * dz;
        }
        double wisp = terrain(u * .9, lat * 4), t = lat + .07 * wisp;
        double f = .5 + contrast * (.28 * sin(t * 5) + .16 * sin(t * 13 + 1) + .07 * sin(t * 57) + .25 * terrain(u * .6, t * 17));
        int c = mix(lo, hi, f);
        if (storm) {
            c = mix(c, 0x0b1a5e, .7 * eye);
            c = mix(c, 0xf4f8ff, smooth((terrain(u * 1.1, lat * 9) - .30) * 2.6) * .8);
        }
        return tint(c, .90 + .08 * tanh(x));
    }

    /** Scattered stones of several sizes against open space. The backdrop has its own faint stars. */
    private static int debris(double v, double x, double z, int lo, int hi) {
        double az = atan2(x, -z), el = v * PI / 2;
        double haze = exp(-pow((v - .16) * 8, 2)) * (.6 + .5 * terrain(az * 5, v * 24));
        int c = tint(mix(lo, hi, .35), .34 * max(0, haze));
        // Wrap in azimuth. Near the nadir the cells narrow, so fade to the larger, closer stones below.
        for (int layer = 0; layer < 5; layer++) {
            int around = new int[] {420, 210, 96, 44, 20}[layer];
            double p = (az / TAU + .5) * around, q = el * around / TAU;
            int i = (int)floor(p), j = (int)floor(q);
            for (int a = i - 1; a <= i + 1; a++) for (int b = j - 1; b <= j + 1; b++) {
                int id = floorMod(a, around) + 977 * layer;
                double centre = (b + .5) * TAU / around, squeeze = cos(min(1.45, centre));
                double crowd = layer < 2 ? .42 * exp(-pow((centre / (PI / 2) - .16) * 6, 2)) + .06 : .13;
                if (centre < .11 + .3 / around || .5 + .5 * random(id, b * 31) > crowd * max(.12, squeeze)) continue;
                double dx = (p - a - .5 - .25 * random(id + 5, b)) * squeeze, dz = q - b - .5 - .25 * random(id, b + 77);
                double size = .13 + .17 * abs(random(id - 8, b + 3)), turn = 3 * random(id, b);
                double e = dx * cos(turn) + dz * sin(turn), g = (dz * cos(turn) - dx * sin(turn)) * (1.3 + .4 * random(id, b - 5));
                double lump = noise(e / size * 1.6 + id, g / size * 1.6 + b), r = hypot(e, g) / size + .30 * lump;
                if (r >= 1) continue;
                double light = .55 - .62 * (dx * .7 + dz * .7) / size + .24 * noise(e / size * 5 + id, g / size * 5);
                int stone = tint(mix(lo, hi, .52 + .38 * lump + .2 * random(id, b + 1)), max(.10, light));
                c = mix(c, stone, smooth((1 - r) * around * .02 * 30 / 4));
            }
        }
        return c;
    }

    private static double height(double x, double z, double level) {
        double land = terrain(.36 * x, .36 * z) + level;
        double range = smooth((terrain(.55 * x + 50, .55 * z + 20) + .02) * 4) * smooth(land * 6);
        double ridge = max(0, 1 - abs(terrain(1.25 * x + 9, 1.25 * z)) * 3.1);
        return land + range * (.08 + .46 * ridge * ridge) + .035 * terrain(6 * x, 6 * z);
    }

    /** Distance to the centre of a smooth meandering channel. */
    private static double river(double x, double z, double f, int seed) {
        double bend = .10 * noise(3.1 * x + seed, 3.1 * z) + .05 * noise(7.3 * x, 7.3 * z - seed) + .02 * noise(17 * x, 17 * z);
        return abs(noise(x * f + 13 * seed, z * f - 7 * seed) + bend) / (f + .5);
    }

    private static double cover(double x, double z, double amount) {
        double drift = terrain(.42 * x - 60, .42 * z + 31);
        return smooth((terrain(1.15 * x + 1.5 * drift + 80, 1.6 * z - 33) + .55 * drift + amount) * 2.5);
    }

    /** Worlds of the last expeditions, coloured after the ground the players walk on. */
    private static int living(double d, double x, double u, double w, double n, OrbitSurface body) {
        int deep, shallow, low, high, wild, peak, cloud;
        double level, clouds;
        switch (body) {
            case EARTH: deep = 0x0b2f6e; shallow = 0x2f93b4; low = 0x6d8a47; high = 0xb0a070; wild = 0x2f6336; peak = 0xffffff;
                cloud = 0xffffff; level = -.30; clouds = -.12; break;
            case PROXIMA_B: deep = 0x1d2430; shallow = 0x4a4f4d; low = 0x7a3b1d; high = 0xc27b3e; wild = 0x4b2a16; peak = 0xe8d9cc;
                cloud = 0xf3cfae; level = .14; clouds = -.38; break;
            case BARNARDA_C: deep = 0x07505f; shallow = 0x35b3a8; low = 0x5b2f86; high = 0x9a78b8; wild = 0x3c1b62; peak = 0xf4fbff;
                cloud = 0xffffff; level = .0; clouds = -.20; break;
            case TAUCETI_F: deep = 0x0a2a63; shallow = 0x3fb7c4; low = 0xc98a72; high = 0xe9c3a0; wild = 0xb1546a; peak = 0xf5e3cf;
                cloud = 0xffffff; level = -.27; clouds = -.17; break;
            default: deep = 0x4a2414; shallow = 0x8a5332; low = 0xf3a7c6; high = 0xffe3ee; wild = 0x8fdcd2; peak = 0xffffff;
                cloud = 0xfff6fa; level = .12; clouds = -.32; break;
        }
        double h = height(u, w, level), fade = smooth(n * 5);
        double slope = .30 * tanh((height(u + .03, w + .022, level) - h) * 5) * fade;
        double moist = terrain(.8 * u - 30, .8 * w + 12), grain = terrain(24 * u, 24 * w) * fade;
        int c = h < 0 ? mix(shallow, deep, smooth(-h * 9))
                : mix(mix(mix(low, high, .45 + moist + .3 * grain), wild, smooth((moist + .02) * 6)), peak, smooth((h - .56) * 6));
        c = tint(c, (h < 0 ? .92 : .90 - slope) + .08 * tanh(x));
        double over = cover(u, w, clouds);
        c = tint(c, 1 - .30 * cover(u + .06, w + .05, clouds) * (1 - over));
        return mix(c, tint(cloud, .90 + .12 * terrain(5 * u, 7 * w)), .90 * over);
    }

    /**
     * The end of the road. Earth below the first station is nearly all sea. Here the
     * continents are dry: rivers with flowers along them, forest up to the snowline.
     */
    private static int homeland(double d, double x, double z, double n) {
        double u = x + 8.4, w = z + 4.1, dawn = smooth(.5 + .16 * x - .05 * z);
        int haze = mix(0x6ea9e8, 0xf3c39c, .55 * dawn), rim = mix(0xe3f3ff, 0xfff0d2, dawn);
        if (d <= 0) return air(0, d, haze, rim, .0085, 1);
        double h = height(u, w, .11), fade = smooth(n * 5);
        double slope = .30 * tanh((height(u + .03, w + .022, .11) - h) * 5) * fade;
        double moist = terrain(.8 * u - 30, .8 * w + 12), grain = terrain(26 * u, 26 * w) * fade;
        int c;
        if (h < 0) {
            c = mix(0x4fc0c4, 0x0d4a86, smooth(-h * 11));
            c = mix(c, 0xf2e3b4, .8 * smooth((h + .010) * 110));
            double glint = exp(-.16 * (pow(x - 2.6, 2) + pow(z + 3.4, 2))) * (.8 + .4 * grain);
            c = mix(c, 0xfff0c4, .55 * glint);
        } else {
            c = mix(0x8fb84a, 0xc9c86a, smooth(.5 - 2.2 * moist) * .75);
            c = mix(c, 0x6fa63e, .5 + .5 * grain);
            double wood = smooth((moist + .10 * grain + .55 * h - .02) * 6) * smooth((.56 - h) * 9);
            c = mix(c, tint(0x2c6a33, 1 + .35 * grain), .92 * wood);
            c = mix(c, tint(0x857a6c, 1 + .3 * grain), smooth((h - .47) * 11));
            c = mix(c, 0xfbfdff, smooth((h - .58 + .08 * grain) * 12));
            c = tint(mix(c, 0xf2e3b4, .7 * smooth((.012 - h) * 120)), .93 - slope);
            // Winding trunks with narrower branches. Both dry out in the hills.
            double lower = smooth((.44 - h) * 9);
            double trunk = river(u, w, .55, 3), branch = river(u, w, 1.35, 8);
            double bank = max(1 - trunk / .075, .8 * (1 - branch / .055));
            double flower = smooth(bank * 2) * smooth((terrain(31 * u, 31 * w) + .05) * 5) * lower * fade;
            c = mix(c, 0x6fbb4c, .7 * smooth(bank * 1.6) * lower);
            c = mix(c, noise(7 * u, 7 * w) > 0 ? 0xf5a3c6 : 0xffdf70, .75 * flower);
            double water = max(smooth((.020 - trunk) * 130), smooth((.012 - branch) * 170)) * lower;
            c = mix(c, 0x2f86c2, .95 * water);
        }
        double over = cover(u, w, -.36);
        c = tint(c, 1 - .34 * cover(u + .055, w + .045, -.36) * (1 - over));
        c = mix(c, tint(mix(0xffffff, 0xffe9cf, .5 * dawn), .92 + .12 * terrain(5 * u, 7 * w)), .93 * over);
        c = tint(c, .94 + .10 * dawn);
        return air(c, d, haze, rim, .0085, .66);
    }

    /** The parent planet as a lit globe on a transparent square, sized for the sky of one moon. */
    private static void companion(OrbitSurface moon, File out) {
        OrbitSurface body = moon.parent;
        int size = (int)ceil(moon.span * body.margin() * 18), fine = 3;
        BufferedImage img = new BufferedImage(size, size, BufferedImage.TYPE_INT_ARGB);
        for (int j = 0; j < size; ++j) for (int i = 0; i < size; ++i) {
            double a = 0, r = 0, g = 0, b = 0;
            int spare = 0;
            for (int k = 0; k < fine * fine; k++) {
                double x = ((i + (k % fine + .5) / fine) / size * 2 - 1) * body.margin();
                double y = (1 - (j + (k / fine + .5) / fine) / size * 2) * body.margin();
                double[] c = globe(body, moon.ordinal(), x, y);
                a += c[1];
                spare = (int)c[0];
                r += (spare >> 16) * c[1];
                g += (spare >> 8 & 255) * c[1];
                b += (spare & 255) * c[1];
            }
            // Clear pixels keep a colour, so that filtering leaves no dark outline.
            int c = a > 0 ? rgb(r / a, g / a, b / a) : spare;
            img.setRGB(i, j, (int)round(a / (fine * fine) * 255) << 24 | c);
        }
        try {
            if (!ImageIO.write(img, "png", new File(out, moon.key + "-parent.png"))) throw new IOException("No PNG encoder");
        } catch (IOException ex) {
            throw new UncheckedIOException(ex);
        }
    }

    /** Colour and opacity at a point of the disc, y upwards, in planetary radii. */
    private static double[] globe(OrbitSurface body, int turn, double px, double py) {
        double roll = body == OrbitSurface.URANUS ? 1.42 : body == OrbitSurface.NEPTUNE ? .47
                : body == OrbitSurface.SATURN ? -.21 : body == OrbitSurface.JUPITER ? .07 : .38;
        double x = px * cos(roll) + py * sin(roll), y = py * cos(roll) - px * sin(roll);
        // The same sun as on the ground below: from the east, a little north and behind the viewer.
        double sx = .66 * cos(roll) + .34 * sin(roll), sy = .34 * cos(roll) - .66 * sin(roll), sz = .67;
        double r = hypot(x, y), n = sqrt(max(0, 1 - r * r));
        double edge = max(r, 1), sun = (x * sx + y * sy) / edge + n * sz, day = smooth((sun + .10) * 1.7);
        boolean saturn = body == OrbitSurface.SATURN;
        int haze, rim;
        switch (body) {
            case EARTH: haze = 0x6fa8ea; rim = 0xd8ecff; break;
            case MARS: haze = 0xce7250; rim = 0xffd2a7; break;
            case URANUS: haze = 0x9fe0e6; rim = 0xe9ffff; break;
            case NEPTUNE: haze = 0x5c86f2; rim = 0xcfe0ff; break;
            case BARNARDA_C: haze = 0x6fc7c9; rim = 0xe6fffb; break;
            default: haze = 0xc89d7a; rim = 0xffefd1; break;
        }
        double alpha = r <= 1 ? 1 : .8 * exp((1 - r) / .012) * day;
        int c = mix(haze, rim, .5);
        if (r <= 1) {
            double lon = atan2(x, n) * 1.5 + .37 * (turn % 5), lat = asin(max(-1, min(1, y))) * 1.5;
            double arc = r < 1e-6 ? 1.5 : asin(r) / r * 1.5, u = x * arc + .9 * (turn % 5), w = -y * arc;
            switch (body) {
                case JUPITER: case SATURN:
                    lon = atan2(x, n) * 1.5;
                    c = bands(lon, (-lat + .32 * lon - .028 * lon * lon) / .91, saturn);
                    break;
                case URANUS: case NEPTUNE: {
                    boolean storm = body == OrbitSurface.NEPTUNE;
                    double z = (-lat + .28 * lon) / .9;
                    c = gas(lon, lon, z - 17.3 * OrbitSurface.NEPTUNE.ordinal(), storm ? 0x15309a : 0x6fbecb,
                            storm ? 0x5b8dff : 0xbdeeee, storm ? .85 : .32, storm);
                    break;
                }
                case MARS: c = rock(u, w + .6, n, false); break;
                default: c = living(1, u, u + 31.7 * body.ordinal(), w - 17.3 * body.ordinal(), n, body);
            }
            c = mix(c, haze, .75 * pow(1 - n, 2.2));
            c = mix(c, rim, .45 * pow(1 - n, 7));
            c = mix(0x04060b, c, day * (.55 + .45 * max(0, min(1, sun * 1.25))));
        }
        if (saturn) {
            double open = Math.toRadians(15), q = hypot(x, y / sin(open)), f = (q - 1.19) / 1.14;
            if (f > 0 && f < 1 && (y < 0 || r > 1)) {
                double grain = .10 * sin(247 * f) + .07 * sin(54 * f) + .05 * sin(131 * f);
                double solid = (f < .23 ? .24 : f < .67 ? .92 : f < .717 ? .05 : .68) * smooth(f * 40) * smooth((1 - f) * 60);
                double depth = -y / tan(open), along = x * sx + y * sy + depth * sz;
                double off = sqrt(max(0, q * q - along * along));
                double lit = along < 0 ? .07 + .93 * smooth((off - .97) * 14) : 1;
                int ice = tint(0xdcc49b, (1 + grain) * lit);
                double total = solid + alpha * (1 - solid);
                c = mix(c, ice, total > 0 ? solid / total : 1);
                alpha = total;
            } else if (r > 1 && alpha < .01) c = 0xdcc49b;
        }
        return new double[] {c, alpha};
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
