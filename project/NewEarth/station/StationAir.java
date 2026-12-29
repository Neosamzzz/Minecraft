package newearth.preview;

import java.io.BufferedInputStream;
import java.io.DataInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.util.BitSet;
import micdoodle8.mods.galacticraft.api.vector.BlockVec3;
import net.minecraft.block.state.IBlockState;
import net.minecraft.init.Blocks;
import micdoodle8.mods.galacticraft.core.dimension.WorldProviderOverworldOrbit;
import net.minecraft.util.math.BlockPos;
import net.minecraft.world.World;

/** Immutable delivered air volume, independent of subsequent furniture and lamp swaps. */
public final class StationAir {
    private static final int RADIUS = 30;
    private static final BitSet[][][] COLUMNS = read();
    private static volatile int assembling;

    private static BitSet[][][] read() {
        BitSet[][][] result = new BitSet[61][61][];
        InputStream file = StationAir.class.getResourceAsStream("/station.air");
        if (file == null) throw new IllegalStateException("Missing station.air");
        try (DataInputStream in = new DataInputStream(new BufferedInputStream(file))) {
            byte[] data = new byte[512];
            int first;
            while ((first = in.read()) != -1) {
                int x = (byte)first + RADIUS, z = in.readByte() + RADIUS, y = in.readUnsignedByte();
                if (x < 0 || z < 0 || x >= result.length || z >= result.length || y >= 16)
                    throw new IOException("Invalid public cabin section");
                if (result[x][z] == null) result[x][z] = new BitSet[16];
                if (result[x][z][y] != null) throw new IOException("Duplicate public cabin section");
                in.readFully(data);
                result[x][z][y] = BitSet.valueOf(data);
            }
        } catch (IOException ex) {
            throw new IllegalStateException("Invalid station.air", ex);
        }
        return result;
    }

    static void assembling(int dim) { assembling = dim; }

    static boolean installing(World world) {
        return assembling != 0 && !world.isRemote && world.provider.getDimension() == assembling;
    }

    static boolean station(World world) {
        return StationPreview.running() && world.provider instanceof WorldProviderOverworldOrbit
                && (installing(world)
                || OrbitalLift.anchor(world) == LiftSite.DOCK);
    }

    static BitSet[] column(int x, int z) {
        return x < -RADIUS || x > RADIUS || z < -RADIUS || z > RADIUS
                ? null : COLUMNS[x + RADIUS][z + RADIUS];
    }

    static boolean contains(int x, int y, int z) {
        if (y < 0 || y >= 256) return false;
        BitSet[] cells = column(x >> 4, z >> 4);
        return cells != null && cells[y >> 4] != null
                && cells[y >> 4].get(((y & 15) << 8) | ((z & 15) << 4) | (x & 15));
    }

    // A native seal search can start outside the mask (e.g. a newly opened airlock).
    // Treat the public supply as a boundary in that search only. Never change the actual block.
    public static IBlockState sample(BlockVec3 pos, World world) {
        if (station(world) && contains(pos.x, pos.y, pos.z)) return Blocks.STONE.getDefaultState();
        return pos.getBlockState_noChunkLoad(world);
    }

    public static IBlockState sampleSafe(BlockVec3 pos, World world) {
        if (station(world) && contains(pos.x, pos.y, pos.z)) return Blocks.STONE.getDefaultState();
        return pos.getBlockStateSafe_noChunkLoad(world);
    }

    public static boolean supplied(World world, BlockPos pos) {
        return station(world) && contains(pos.getX(), pos.getY(), pos.getZ());
    }
}
