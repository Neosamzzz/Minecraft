package newearth.preview;

import java.util.IdentityHashMap;
import java.util.Map;
import micdoodle8.mods.galacticraft.core.GCBlocks;
import micdoodle8.mods.galacticraft.core.dimension.WorldProviderOverworldOrbit;
import net.minecraft.block.Block;
import net.minecraft.block.material.Material;
import net.minecraft.block.state.IBlockState;
import net.minecraft.init.Blocks;
import net.minecraft.world.chunk.Chunk;
import net.minecraft.world.chunk.storage.ExtendedBlockStorage;

/** The original GC accessors look up their callers to handle fluid simulation.
 * For the mesh builder their answer is fixed for these exact, dry states.
 * Never key by registry name, metadata or coordinates: a waterlogged grate
 * and a player-modified extended state must still query the original block. */
public final class StationMaterials {
    private static volatile Map<IBlockState, StationMaterials> surfaces;
    private final Block block;
    private final Material material;

    private StationMaterials(Block block) {
        this.block = block;
        material = block.getDefaultState().getMaterial();
    }

    /** Stations are thin shells high above a void. An empty column used to
     * walk from the top of the neighbouring hull all the way down to zero.
     * Inspect the received sections, including any player additions. */
    public static int columnStart(int top, Chunk chunk, int x, int z) {
        if (surfaces == null || chunk.getClass() != Chunk.class || !chunk.getWorld().isRemote
                || !(chunk.getWorld().provider instanceof WorldProviderOverworldOrbit)) return top;
        ExtendedBlockStorage[] parts = chunk.getBlockStorageArray();
        if (top > parts.length * 16 || (top & 15) != 0) return top;
        IBlockState air = Blocks.AIR.getDefaultState();
        for (int i = (top >> 4) - 1; i >= 0; i--) {
            ExtendedBlockStorage section = parts[i];
            if (section == null || section.isEmpty()) continue;
            for (int y = 15; y >= 0; y--)
                if (section.get(x, y, z) != air) return (i << 4) + y + 1;
        }
        return 0;
    }

    static void install(boolean orbit) {
        if (orbit == (surfaces != null)) return;
        if (!orbit) {
            surfaces = null;
            return;
        }
        Map<IBlockState, StationMaterials> values = new IdentityHashMap<>();
        for (Block b : new Block[] { GCBlocks.spaceGlassClear, GCBlocks.spaceGlassTinClear,
                GCBlocks.spaceGlassVanilla, GCBlocks.spaceGlassTinVanilla, GCBlocks.spaceGlassStrong,
                GCBlocks.spaceGlassTinStrong, GCBlocks.grating }) {
            if (b == null) continue;
            StationMaterials face = new StationMaterials(b);
            for (IBlockState state : b.getBlockState().getValidStates()) values.put(state, face);
        }
        // Publish only after construction. The render workers never modify it.
        surfaces = values;
    }

    public static Block block(IBlockState state) {
        Map<IBlockState, StationMaterials> values = surfaces;
        StationMaterials face = values == null ? null : values.get(state);
        return face == null ? state.getBlock() : face.block;
    }

    public static Material material(IBlockState state) {
        Map<IBlockState, StationMaterials> values = surfaces;
        StationMaterials face = values == null ? null : values.get(state);
        return face == null ? state.getMaterial() : face.material;
    }
}
