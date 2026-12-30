package galaxyspace.core.telemetry;

import java.lang.ref.WeakReference;
import java.util.LinkedHashMap;
import java.util.Map;
import micdoodle8.mods.galacticraft.core.client.screen.DrawGameScreen;
import net.minecraft.client.renderer.texture.DynamicTexture;
import net.minecraft.world.World;
import net.minecraft.util.math.BlockPos;

/** Reuses GC's drawing code. Each screen keeps its own pixels and texture, so screens in view together never swap uploads. */
public final class SurfaceMapClient {
    private static final int LIMIT = 32;
    static java.util.function.Supplier<DynamicTexture> textures =
            () -> new DynamicTexture(ScreenSurfaceMap.SIZE, ScreenSurfaceMap.SIZE);
    private static WeakReference<World> cachedWorld = new WeakReference<>(null);
    private static final Map<BlockPos, View> cachedMaps = new LinkedHashMap<BlockPos, View>(LIMIT, 0.75F, true);

    private static final class View {
        final ScreenSurfaceMap map = new ScreenSurfaceMap();
        DynamicTexture texture;
        int revision;
    }

    private SurfaceMapClient() { }

    public static void prepare(DrawGameScreen screen) {
        if (screen.driver == null || screen.driver.getWorld() == null) return;
        World world = screen.driver.getWorld();
        if (cachedWorld.get() != world) {
            for (View old : cachedMaps.values()) release(old);
            cachedMaps.clear();
            cachedWorld = new WeakReference<>(world);
        }
        BlockPos position = screen.driver.getPos().toImmutable();
        View view = cachedMaps.get(position);
        if (view == null) {
            view = new View();
            cachedMaps.put(position, view);
            if (cachedMaps.size() > LIMIT) release(cachedMaps.remove(cachedMaps.keySet().iterator().next()));
        }
        ScreenSurfaceMap map = view.map;
        map.update(world, position, world.getTotalWorldTime());
        if (view.texture == null || view.revision != map.revision()) {
            if (view.texture == null) view.texture = textures.get();
            System.arraycopy(map.pixels(), 0, view.texture.getTextureData(), 0, map.pixels().length);
            view.texture.updateDynamicTexture();
            view.revision = map.revision();
        }
        // GC binds this field right after the screen is prepared.
        DrawGameScreen.reusableMap = view.texture;
        screen.localMap = map.pixels();
        screen.mapDone = true;
    }

    private static void release(View view) {
        if (view.texture != null) view.texture.deleteGlTexture();
    }
}
