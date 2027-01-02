package newearth.preview;

import java.util.Set;
import java.util.regex.Pattern;

/** Complementary Reimagined surface lighting. RGB values are art direction, not physical flux.
 * Keep light maps, emission, shadows, liquids and status effects under the pack's control. */
enum SurfaceLight {
    LUNAR(0xfff8ed, 0x536484, 0, 0),
    MERCURY(0xffefd8, 0x695b55, 0, 0),
    BASALT(0xe3e4ef, 0x545c73, 0, 0),
    SULFUR(0xffe1aa, 0x856348, 0, 0),
    ICE(0xc5ddf6, 0x698db1, 0, 0),
    OUTER(0xaabedc, 0x556d92, 0, 0),
    DUST(0xffe6c8, 0xca9e89, 0xf0caac, 215),
    ACID(0xffe4ad, 0xe8b774, 0xfbd592, 82),
    AMBER(0xe4b387, 0xcf8950, 0xe7ad76, 75),
    JOVIAN(0xf6d0ab, 0xc09a89, 0xf1af78, 98),
    SATURN(0xf4dfb2, 0xbba487, 0xf6d19c, 112),
    CYAN(0x92dce3, 0x5ca4af, 0x87e3e1, 106),
    BLUE(0x87acf7, 0x4a74bb, 0x5d99ef, 100),
    FROST(0xb6c6dd, 0x637598, 0x8b9ab9, 420),
    RED_DWARF(0xffac83, 0xad6860, 0xe88a69, 170),
    VIOLET(0xffd4cd, 0x988ac2, 0x969fd5, 215),
    OCEAN(0xfbedd5, 0x79b4b8, 0x7ec7db, 240);

    static final String[] INPUTS = {"neSunR", "neSunG", "neSunB", "neFillR", "neFillG", "neFillB",
            "neHazeR", "neHazeG", "neHazeB", "neDensity", "neDust", "neThick", "neSolarRadius"};
    private final double[] values;
    private static final Pattern EARTH_SKY = Pattern.compile(
            "(?m)^[ \\t]*#[ \\t]*define[ \\t]+(AURORA_STYLE_DEFINE|RAINBOWS)[ \\t]+-?\\d+[ \\t]*(?://[^\\r\\n]*)?$");

    SurfaceLight(int sun, int fill, int haze, int range) {
        values = new double[10];
        int i = 0;
        for (int color : new int[]{sun, fill, haze})
            for (int shift = 16; shift >= 0; shift -= 8) values[i++] = ((color >> shift) & 255) / 255.0;
        values[9] = range == 0 ? 0 : 1.0 / range;
    }

    double input(int index, OrbitSurface body) {
        if (index < values.length) return values[index];
        if (index == 10) return this == DUST ? 1 : 0;
        if (index == 11) return this == ACID || this == AMBER || this == JOVIAN
                || this == SATURN || this == BLUE || this == CYAN ? 1 : 0;
        // A solar radius below a pixel is filtered in the sky shader.
        switch (body.parent == null ? body : body.parent) {
            case MERCURY: return .012;
            case VENUS: return .0064;
            case MARS: return .00305;
            case CERES: case ASTEROIDS: return .0017;
            case JUPITER: return .00089;
            case SATURN: return .00049;
            case URANUS: return .00024;
            case NEPTUNE: return .000155;
            case PLUTO: case HAUMEA: case ERIS: case KUIPERBELT: return .00011;
            default: return .00465;
        }
    }

    static SurfaceLight forBody(OrbitSurface body) {
        if (body == null) return null;
        switch (body) {
            case MOON: return LUNAR;
            case MERCURY: return MERCURY;
            case PHOBOS: case DEIMOS: case CERES: case ASTEROIDS:
            case GANYMEDE: case CALLISTO: return BASALT;
            case IO: return SULFUR;
            case EUROPA: case ENCELADUS: case RHEA: case IAPETUS: case BARNARDA_C1: return ICE;
            case MIRANDA: case TITANIA: case OBERON: case TRITON:
            case HAUMEA: case ERIS: case KUIPERBELT: return OUTER;
            case MARS: return DUST;
            case VENUS: return ACID;
            case TITAN: return AMBER;
            case JUPITER: return JOVIAN;
            case SATURN: return SATURN;
            case URANUS: return CYAN;
            case NEPTUNE: return BLUE;
            case PLUTO: return FROST;
            case PROXIMA_B: return RED_DWARF;
            case BARNARDA_C: return VIOLET;
            case TAUCETI_F: case KEPLER22B: return OCEAN;
            default: return null; // Earth, the finale and unrecognised destinations keep their own lighting.
        }
    }

    // Equatorial radius / approximate orbital semi-major axis (km, JPL planetary
    // parameters and satellite elements). The station's enlarged tour is independent.
    static double radius(OrbitSurface moon) {
        switch (moon) {
            case MOON: return Math.asin(6378.1 / 384400);
            case PHOBOS: return Math.asin(3396.2 / 9375);
            case DEIMOS: return Math.asin(3396.2 / 23457);
            case IO: return Math.asin(71492.0 / 421800);
            case EUROPA: return Math.asin(71492.0 / 671100);
            case GANYMEDE: return Math.asin(71492.0 / 1070400);
            case CALLISTO: return Math.asin(71492.0 / 1882700);
            case ENCELADUS: return Math.asin(60268.0 / 238400);
            case RHEA: return Math.asin(60268.0 / 527200);
            case IAPETUS: return Math.asin(60268.0 / 3561700);
            case MIRANDA: return Math.asin(25559.0 / 129850);
            case TITANIA: return Math.asin(25559.0 / 436280);
            case OBERON: return Math.asin(25559.0 / 583510);
            case TRITON: return Math.asin(24764.0 / 354800);
            case BARNARDA_C1: return Math.toRadians(moon.span * .5);
            default: return 0;
        }
    }

    String apply(String text, Set<String> changes) {
        String uniforms = "uniform vec3 fogColor;";
        if (!text.contains("CLOUD_STYLE_DEFINE") || !text.contains("LIGHTSHAFT_QUALI_DEFINE")
                || !text.contains("#define OVERWORLD") || !text.contains(uniforms)) return text;
        changes.add(name());
        text = text.replace(uniforms, uniforms + "\nuniform float " + String.join(", ", INPUTS) + ";");
        boolean clouds = this == VIOLET || this == OCEAN || this == RED_DWARF;
        if (!clouds) text = StationShaders.vacuum(text, changes, false);
        text = StationShaders.override(text, EARTH_SKY, "#define $1 0", changes);
        // Keep the original night and rain factors, and grade sunlight separately from skylight.
        String daylight = "mix(clearLightColor, rainLightColor, rainFactor)";
        String ambient = "mix(clearAmbientColor, rainAmbientColor, rainFactor)";
        text = text.replace(daylight, "mix(" + daylight + ", vec3(neSunR, neSunG, neSunB)"
                + " * (1.18 - 0.64 * rainFactor) * (1.0 - 0.7 * neThick), 0.88 * sunVisibility2)")
                .replace(ambient, "mix(" + ambient + ", vec3(neFillR, neFillG, neFillB)"
                        + " * (0.58 + 0.35 * neThick), 0.82 * sunVisibility2)");

        if (!clouds) {
            // Match the sky seen in surface reflections. Preserve liquid and blindness fog below.
            String air = "pow2(vec3(neHazeR, neHazeG, neHazeB)) * (0.045 + 0.94 * sunVisibility2)";
            text = text.replace("return finalSky;", "return " + air
                    + " * (1.0 - (0.61 - 0.3 * neThick) * max(VdotU, 0.0));");
            String water = "if (isEyeInWater == 1) DoWaterFog(color, lViewPos);";
            text = text.replace(water, "if (isEyeInWater == 0 && neDensity > 0.0) color.rgb = mix(color.rgb, " + air
                    + ", (1.0 - exp2(-max(lViewPos - 9.0, 0.0) * neDensity))"
                    + " * clamp(eyeBrightnessM, 0.0, 1.0));\n    " + water);
            // The stock 1.12 sky-textured pass discards modded bodies. Keep one sun in
            // the same direction as the shadows, with a cool forward-scattering glow at Martian dusk.
            String stars = "color.rgb += GetStars(starCoord, VdotU, VdotS);";
            if (text.contains("#define GBUFFERS_SKYBASIC") && text.contains(stars)) {
                changes.add("surface sky");
                text = text.replace(stars, stars + "\n"
                        + "float neAngle = length(nViewPos - sunVec);\n"
                        + "float nePixel = max(0.0002, length(dFdy(nViewPos)));\n"
                        + "float neDisk = 1.0 - smoothstep(neSolarRadius - nePixel, neSolarRadius + nePixel, neAngle);\n"
                        + "float neSunset = neDust * (1.0 - smoothstep(0.0, 0.30, abs(SdotU)));\n"
                        + "color.rgb = mix(color.rgb, vec3(0.27, 0.52, 0.92), neSunset * exp(-neAngle * 7.0));\n"
                        + "color.rgb += (1.0 - neThick) * (1.0 - rainFactor) * vec3(1.0,0.97,0.91)"
                        + " * (neDisk * 15.0 + 0.28 * exp(-neAngle * 32.0));\n");
            }
            if (text.contains("#define GBUFFERS_SKYTEXTURED"))
                text = text.replace("if (isSun || isMoon) {", "if (isSun || isMoon) { discard;");
            if (text.contains("#define GBUFFERS_SKYBASIC"))
                text = text.replace("#if SUN_MOON_STYLE >= 2", "#if 0");
        }
        return text;
    }
}
