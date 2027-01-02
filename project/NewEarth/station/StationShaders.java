package newearth.preview;

import java.lang.reflect.Field;
import java.util.LinkedHashSet;
import java.util.Set;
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
        if (text.contains("CLOUD_STYLE_DEFINE") && text.contains("LIGHTSHAFT_QUALI_DEFINE"))
            text = override(text, MODES, "#define $1 0", changes);
        return text;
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
