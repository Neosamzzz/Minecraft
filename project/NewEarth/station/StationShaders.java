package newearth.preview;

import java.lang.ref.WeakReference;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.LinkedHashSet;
import java.util.Set;
import java.util.function.DoubleSupplier;
import java.util.function.Function;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import micdoodle8.mods.galacticraft.core.dimension.WorldProviderOverworldOrbit;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.WorldClient;
import org.apache.logging.log4j.LogManager;

/** Client-only adapter for Actinium. ProgramSet reads the expanded sources synchronously. */
public final class StationShaders {
    private static final ThreadLocal<Set<String>> ACTIVE = new ThreadLocal<>();
    // Only valueless switches: numeric settings with similar names may be used in GLSL math.
    private static final Pattern FLAGS = Pattern.compile(
            "(?m)^[ \\t]*#[ \\t]*define[ \\t]+(ATMOSPHERIC_FOG|BORDER_FOG|BLOOM_FOG|"
            + "DISTANCE_FOG|VOLUMETRIC_FOG|CAVE_FOG|CLOUD_SHADOWS|VOLUMETRIC_CLOUDS|"
            + "LIGHT_SHAFTS|GODRAYS)[ \\t]*(?://[^\\r\\n]*)?$");
    private static final Pattern MODES = Pattern.compile(
            "(?m)^[ \\t]*#[ \\t]*define[ \\t]+(CLOUD_STYLE_DEFINE|LIGHTSHAFT_QUALI_DEFINE)"
            + "[ \\t]+-?\\d+[ \\t]*(?://[^\\r\\n]*)?$");

    private StationShaders() { }

    private static WeakReference<Object> illuminated = new WeakReference<>(null);

    public static void register(Object programs, Object holder) {
        if (programs == null || programs != illuminated.get()) return;
        try {
            Class<?> frequency = Class.forName("net.coderbot.iris.gl.uniform.UniformUpdateFrequency",
                    false, holder.getClass().getClassLoader());
            Method bind = holder.getClass().getMethod("uniform1f", frequency, String.class, DoubleSupplier.class);
            Object frame = frequency.getField("PER_FRAME").get(null);
            for (int i = 0; i < 3; i++) {
                final int index = i;
                DoubleSupplier channel = () -> StationSky.planetLight(index);
                bind.invoke(holder, frame, "nePlanet" + "RGB".charAt(i), channel);
            }
        } catch (ReflectiveOperationException | RuntimeException | LinkageError failure) {
            LogManager.getLogger("NewEarth").warn("Station planet light unavailable", failure);
        }
    }

    // Sample the disk below the station once, excluding the dark sky and the thin bright limb.
    // Work in the shader's squared diffuse-light scale and cap the contribution of bright ice.
    static double[] reflectance(int[] pixels, int width, int height) {
        double[] light = new double[3];
        int samples = 0;
        for (int y = height / 3; y < height; y += Math.max(1, height / 24)) {
            for (int x = 0; x < width; x += Math.max(1, width / 48)) {
                int rgb = pixels[y * width + x];
                for (int i = 0; i < 3; i++) light[i] += (rgb >> (16 - i * 8)) & 255;
                samples++;
            }
        }
        double peak = Math.max(light[0], Math.max(light[1], light[2]));
        for (int i = 0; i < 3; i++) {
            double color = light[i] / Math.max(155 * samples, peak);
            light[i] = .22 * color * color;
        }
        return light;
    }

    public static Object select(Object original, Object pack, String dimension, String folder) {
        if (!"Space Station".equals(dimension)) return original;
        WorldClient world = Minecraft.getMinecraft().world;
        if (world == null || !(world.provider instanceof WorldProviderOverworldOrbit)) return original;
        try {
            Class<?> type = pack.getClass();
            Class<?> path = Class.forName("net.coderbot.iris.shaderpack.include.AbsolutePackPath", false, type.getClassLoader());
            Object root = path.getMethod("fromAbsolutePath", String.class)
                    .invoke(null, folder == null ? "/" : "/" + folder);
            Field provider = type.getDeclaredField("sourceProvider");
            Field properties = type.getDeclaredField("shaderProperties");
            provider.setAccessible(true);
            properties.setAccessible(true);
            Set<String> changes = new LinkedHashSet<>();
            ACTIVE.set(changes);
            Object station = original.getClass().getConstructor(path, Function.class, properties.getType(), type)
                    .newInstance(root, provider.get(pack), properties.get(pack), pack);
            if (changes.isEmpty()) return original;
            if (changes.contains("planet light")) illuminated = new WeakReference<>(station);
            LogManager.getLogger("NewEarth").info("Space Station shader overrides: {}", changes);
            return station;
        } catch (ReflectiveOperationException | RuntimeException | LinkageError failure) {
            LogManager.getLogger("NewEarth").warn("Keeping original station shaders", failure);
            return original;
        } finally {
            ACTIVE.remove();
        }
    }

    /** After include expansion and player options, before Actinium evaluates conditional code. */
    public static String source(String text) {
        Set<String> changes = ACTIVE.get();
        if (changes == null || text == null) return text;
        return vacuum(text, changes);
    }

    static String vacuum(String text, Set<String> changes) {
        text = override(text, FLAGS, "#undef $1", changes);
        if (text.contains("CLOUD_STYLE_DEFINE") && text.contains("LIGHTSHAFT_QUALI_DEFINE")) {
            text = override(text, MODES, "#define $1 0", changes);
            text = illuminate(text, changes);
        }
        return text;
    }

    // Complementary Reimagined: add diffuse irradiance before AO, material tint and tone mapping.
    // The illuminated disk fills most of the lower hemisphere. Side walls see part of it.
    private static String illuminate(String text, Set<String> changes) {
        String lighting = "void DoLighting(inout vec4 color,";
        String diffuse = "blockLighting + pow2(sceneLighting) + minLighting";
        if (!text.contains("#define FRAGMENT_SHADER")
                || !(text.contains("#define GBUFFERS_TERRAIN") || text.contains("#define DH_TERRAIN"))
                || !text.contains(lighting) || !text.contains(diffuse)
                || !text.contains("vec3 worldGeoNormal, vec2 lightmap,")
                || !text.contains("float shadowMultFloat =") || !text.contains("float emission) {")) return text;
        changes.add("planet light");
        return text.replace(lighting, "uniform float nePlanetR, nePlanetG, nePlanetB;\n" + lighting)
                .replace(diffuse, diffuse + " + vec3(nePlanetR, nePlanetG, nePlanetB)"
                        + " * pow(clamp(0.52 - 0.52 * worldGeoNormal.y, 0.0, 1.0), 2.0)"
                        + " * (1.0 - clamp(shadowMultFloat, 0.0, 1.0))"
                        + " * (1.0 - smoothstep(0.3, 0.9, lightmap.x))"
                        + " * (1.0 - clamp(emission, 0.0, 1.0))");
    }

    private static String override(String text, Pattern pattern, String value, Set<String> changes) {
        Matcher match = pattern.matcher(text);
        if (!match.find()) return text;
        StringBuffer out = new StringBuffer(text.length());
        do {
            changes.add(match.group(1));
            match.appendReplacement(out, value);
        } while (match.find());
        return match.appendTail(out).toString();
    }
}
