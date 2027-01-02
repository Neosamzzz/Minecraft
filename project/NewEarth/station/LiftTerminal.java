package newearth.preview;

import static newearth.preview.OrbitalLift.G;
import java.util.LinkedHashMap;
import java.util.Map;
import micdoodle8.mods.galacticraft.core.blocks.BlockPanelLighting.PanelType;
import micdoodle8.mods.galacticraft.core.tile.TileEntityPanelLight;
import net.minecraft.block.Block;
import net.minecraft.block.BlockStairs;
import net.minecraft.block.state.IBlockState;
import net.minecraft.init.Blocks;
import net.minecraft.tileentity.TileEntity;
import net.minecraft.util.EnumFacing;
import net.minecraft.util.ResourceLocation;
import net.minecraft.util.math.BlockPos;
import net.minecraft.world.WorldServer;
import net.minecraftforge.fml.common.registry.ForgeRegistries;

/** Ground terminal from the block-lift prototype. Only the car, doors and long shaft are meshes. */
final class LiftTerminal {
    static final Map<BlockPos, String> NAMES = new LinkedHashMap<>();
    static {
        NAMES.put(LiftSite.call(LiftSite.ISLAND.centre), "太空电梯");
        NAMES.put(new BlockPos(2, G + 1, 6), "双环空间站");
        NAMES.put(new BlockPos(5, G + 1, 7), "地球地面站");
    }
    static final String GC = "galacticraftcore:", GS = "galaxyspace:", EP = "extraplanets:";
    static Block block(String id) {
        Block b = ForgeRegistries.BLOCKS.getValue(new ResourceLocation(id));
        if (b == null || b == Blocks.AIR) throw new IllegalStateException("Missing fixture " + id);
        return b;
    }
    static IBlockState style(String id, String variant) {
        Block b = block(id);
        for (IBlockState state : b.getBlockState().getValidStates()) {
            String s = state.toString();
            if (s.contains("=" + variant + "]") || s.contains("=" + variant + ",")) return state;
        }
        throw new IllegalStateException("Missing style " + id + " / " + variant + " " + b.getDefaultState());
    }
    static final Block stairs = block(GC + "tin_stairs_2"), seat = block(GC + "tin_stairs_1"),
                       half = block(GC + "slab_gc_half"), panel = block(GC + "panel_lighting");
    static final IBlockState alloy = style(GC + "basic_block_core", "deco_block_1"),
                             braces = style(GC + "basic_block_core", "deco_block_0"),
                             bare = style(GC + "basic_block_core", "block_aluminum_gc"),
                             aluminium = style(GS + "decoblocks", "deco_aluminum_2"),
                             lattice = style(GS + "decoblocks", "deco_aluminum_1"),
                             cobalt = style(GS + "decoblocks", "deco_cobaltum_2"),
                             joint = style(GS + "decoblocks", "deco_cobaltum_1"),
                             frame = style(GS + "machineframes", "basic_frame"),
                             deck = style(EP + "decorative_blocks", "magnesium_titled_floor"),
                             carbon = style(EP + "decorative_blocks", "carbon_titled_floor"),
                             path = style(EP + "decorative_blocks", "marble_titled_floor"),
                             light = panel.getStateFromMeta(PanelType.LINEAR.ordinal()),
                             sill = half.getStateFromMeta(1), cap = half.getStateFromMeta(9);
    static void lamp(
            WorldServer w, BlockPos at, EnumFacing face, PanelType profile, IBlockState backing, int tint) {
        IBlockState state = panel.getStateFromMeta(profile.ordinal());
        if (w.getBlockState(at) != state) w.setBlockState(at, state, 2);
        TileEntity e = w.getTileEntity(at);
        if (!(e instanceof TileEntityPanelLight))
            throw new IllegalStateException("Missing panel entity at " + at);
        TileEntityPanelLight te = (TileEntityPanelLight) e;
        te.initialise(profile.ordinal(), face, null, true, backing);
        te.color = tint;
        te.markDirty();
        w.notifyBlockUpdate(at, state, state, 2);
    }
    void mount(BlockPos local, IBlockState state) {
        BlockPos target = local.add(offset);
        if (state.getBlock() != panel) {
            if (w.getBlockState(target) != state) w.setBlockState(target, state, 2);
            return;
        }
        int x = local.getX(), z = local.getZ(), a = Math.abs(x);
        int y = local.getY() - G;
        boolean low = y < 0, roof = y >= 4;
        EnumFacing face = low ? EnumFacing.UP
                : roof        ? EnumFacing.DOWN
                : z == -6     ? EnumFacing.SOUTH
                : z == 0      ? (x < 0 ? EnumFacing.EAST : EnumFacing.WEST)
                              : EnumFacing.SOUTH;
        boolean header = z == 6 && a == 2 || z == 13 || z == 7;
        PanelType type = low ? PanelType.SPOTS : header ? PanelType.SF : PanelType.LINEAR;
        lamp(w, target, face, type, low ? deck : frame, low || header ? 0x66edf2 : 0xfff4d6);
    }

    final WorldServer w;
    final LiftSite site;
    final BlockPos offset;
    final IBlockState snow = aluminium, white = alloy, pillar = lattice, steel = alloy, dark = frame,
                      teal = cobalt, gray = deck, slab = sill, space;
    LiftTerminal(WorldServer world, LiftSite site) {
        if (!StationPreview.running() || world.provider.getDimension() != site.dimension)
            throw new IllegalArgumentException("Only the private test plot");
        w = world;
        this.site = site;
        offset = site.centre.subtract(LiftSite.ISLAND.centre);
        space = block(GC + "space_glass_clear").getDefaultState();
    }
    void place(int x, int y, int z, IBlockState state) {
        BlockPos target = new BlockPos(x, G + y, z);
        mount(target, state);
    }
    static IBlockState stair(Block s, EnumFacing side, boolean top) {
        return s.getDefaultState()
                .withProperty(BlockStairs.FACING, side)
                .withProperty(BlockStairs.HALF, top ? BlockStairs.EnumHalf.TOP : BlockStairs.EnumHalf.BOTTOM);
    }
    void tile(int x, int z) {
        int a = Math.abs(x);
        IBlockState base = gray;
        if (z >= 6) {
            base = a == 9 || z == 12 && a > 3 ? dark
                    : a == 2                  ? (z == 6 || z == 10 || z == 13 ? light : teal)
                    : a == 3                  ? carbon
                    : a < 2                   ? path
                    : a >= 8                  ? gray
                                              : steel;
        } else {
            double r = Math.hypot(x, z);
            base = r < 5.9 ? carbon : r < 7 ? steel : r < 8.5 ? teal : dark;
        }
        place(x, -1, z, base);
    }
    void levelIsland() {
        if (StationPreview.CONSTRUCTION || site != LiftSite.ISLAND) throw new IllegalStateException("Preview only");
        // Called once while assembling a new preview, never when a save is opened.
        // Finish population on both sides of the x=0 chunk seam before levelling the site.
        for (int x = -2; x <= 1; x++)
            for (int z = -2; z <= 2; z++) w.getChunk(x, z);
        for (int x = -12; x <= 12; x++)
            for (int z = -9; z <= 27; z++) {
                if (z > 16 && Math.abs(x) > 7 + (27 - z) / 2) continue;
                int h = w.getHeight(x, z);
                for (int y = G - 3; y >= 60; y--) {
                    BlockPos cell = new BlockPos(x, y, z);
                    if (w.getBlockState(cell).isFullCube()) break;
                    w.setBlockState(cell, Blocks.DIRT.getDefaultState(), 2);
                }
                w.setBlockState(new BlockPos(x, G - 2, z), Blocks.GRASS.getDefaultState(), 2);
                for (int y = Math.max(G + 16, h); y >= G - 1; y--)
                    w.setBlockState(new BlockPos(x, y, z), Blocks.AIR.getDefaultState(), 2);
            }
    }

    void build() {
        for (int z = -6; z <= 12; z++)
            for (int x = -9; x <= 9; x++) {
                int a = Math.abs(x);
                tile(x, z);
                // The moving car passes through an open well. No invisible floor or roof over it.
                double r = Math.hypot(x, z);
                if (r >= 6.08 || z >= 6) {
                    IBlockState b = r < 7.4                ? dark
                            : a == 9 || z == -6 || z == 12 ? steel
                            : z >= 7 && a == 2             ? light
                                                           : snow;
                    if (z < 6 && r > 7.25 && a < 9 && z > -6) b = (z % 3 == 0) ? light : steel;
                    place(x, 5, z, b);
                }
                if (z >= 6 && a < 9 && z < 12)
                    place(x, 4, z,
                            a == 2 && z >= 7               ? light
                                    : a == 0               ? dark
                                    : a == 5 && z % 3 == 1 ? light
                                                           : snow);
            }
        for (int y = 0; y <= 4; y++) {
            // Behind the three cabin windows, uninterrupted, recessed GC glazing.
            for (int x = -9; x <= 9; x++) {
                int a = Math.abs(x);
                IBlockState b = a >= 8 ? dark
                        : a == 7       ? pillar
                        : a == 6       ? (y == 2 ? light : teal)
                        : y == 4       ? dark
                                       : space;
                place(x, y, -6, b);
            }
            for (int s : new int[] {-1, 1})
                for (int z = -5; z <= 12; z++) {
                    boolean end = z <= -5 || z == 6 || z >= 11, brace = z == 0;
                    IBlockState b = end        ? (y == 1 || y == 2 ? teal : dark)
                            : brace            ? (y == 2 ? light : steel)
                            : y == 4           ? dark
                            : y == 0 && z >= 6 ? snow
                                               : space;
                    place(s * 9, y, z, b);
                }
            for (int s : new int[] {-1, 1})
                for (int i = 2; i <= 8; i++) {
                    // Passenger doorway and returns. The sliding leaves are the only moving parts here.
                    IBlockState b = i == 2 ? (y == 2 ? light : dark)
                            : i == 3       ? (y == 2 ? teal : steel)
                            : y == 3       ? dark
                            : y == 0       ? gray
                                           : white;
                    place(s * i, y, 6, b);
                }
            for (int x = -9; x <= 9; x++) {
                int a = Math.abs(x);
                if (a <= 2 && y < 4) continue;
                IBlockState b = a <= 2 ? (a == 0 ? light : dark)
                        : a == 3       ? (y == 2 ? light : teal)
                        : a >= 8       ? (a == 8 ? pillar : dark)
                        : y == 0       ? gray
                        : y == 4       ? dark
                                       : space;
                place(x, y, 12, b);
            }
        }
        for (int x = -1; x <= 1; x++) {
            place(x, 4, 6, dark);
            place(x, 3, 6, cap);
        }
        for (int s : new int[] {-1, 1}) {
            // Corner piers, thin window hoods and stair stringers.
            for (int y = 0; y <= 5; y++) {
                place(s * 3, y, 13, y < 1 || y > 3 ? dark : y == 2 ? bare : pillar);
                place(s * 4, y, 13, y == 0 || y == 4 ? steel : y == 1 ? joint : y == 2 ? teal : snow);
                place(s * 8, y, 13, y == 0 ? dark : y == 4 ? teal : snow);
                place(s * 9, y, 13, y == 2 ? light : y == 1 ? joint : dark);
            }
            for (int x = 5; x <= 7; x++) {
                place(s * x, 0, 13, slab);
                place(s * x, 4, 13, stair(stairs, EnumFacing.NORTH, true));
            }
            for (int z = 7; z <= 11; z++) {
                place(s * 8, 0, z,
                        z == 7 || z == 11 ? braces
                                          : stair(seat, s > 0 ? EnumFacing.EAST : EnumFacing.WEST, false));
                if (z == 7 || z == 11) place(s * 8, 1, z, sill);
            }
            for (int i = 0; i < 4; i++) {
                int xx = s * (9 - i);
                place(xx, 6, 12, i == 0 ? slab : i == 1 ? dark : i == 2 ? steel : slab);
            }
            for (int i = 0; i < 6; i++) place(s * 8, 6, 11 - i, i == 5 ? dark : slab);
            for (int i = 0; i <= 2; i++)
                place(s * (9 - i), -1, 14, i == 1 ? steel : stair(stairs, EnumFacing.NORTH, false));
            place(s * 3, -1, 14, steel);
            place(s * 3, 0, 14, slab);
            place(s * 3, -1, 15, light);
            place(s * 4, -1, 14, stair(stairs, EnumFacing.NORTH, false));
            for (int i = 0; i < 3; i++) {
                place(s * 3, 4, 14 - i, i == 1 ? light : dark);
                place(s * 4, 5, 14 - i, steel);
            }
        }
        // Low porch, a real stair up from the island and an open entrance.
        for (int x = -9; x <= 9; x++) {
            int a = Math.abs(x);
            place(x, 5, 13, a == 3 ? teal : a < 3 ? dark : steel);
            if (a <= 3) {
                place(x, 4, 13, a == 3 ? dark : a == 2 ? light : teal);
                place(x, 4, 14, a == 3 ? dark : a == 2 ? light : steel);
                place(x, 5, 14, slab);
                place(x, 4, 15, stair(stairs, EnumFacing.NORTH, true));
            }
            if (a < 3) place(x, -1, 14, stair(stairs, EnumFacing.NORTH, false));
            tile(x, 13);
            if (a <= 2) {
                if (StationPreview.CONSTRUCTION) continue;
                place(x, -2, 15, a == 2 ? teal : gray);
                place(x, -2, 16, a == 2 ? dark : snow);
                place(x, -2, 17, a == 2 ? teal : gray);
            }
        }
        for (int dx = -1; dx <= 1; dx++) {
            int left = -5 + dx, right = 5 + dx;
            place(left, 0, 7, dx == 0 ? frame : braces);
            place(left, 1, 7, dx == 0 ? block(GC + "parachest").getStateFromMeta(3) : alloy);
            place(left, 2, 7, dx == 0 ? frame : aluminium);
            place(left, 3, 7, cap);
            // A recessed, non-emissive backdrop leaves the whole two-block opening clear.
            place(right, 1, 6, frame);
            place(right, 2, 6, frame);
            if (dx == 0) {
                place(right, 0, 7, frame);
                place(right, -1, 9, carbon);
            } else {
                // Keep the lights flush with the worktop and floor, clear of the hologram and feed port.
                lamp(w, site.centre.add(right, 0, 7), EnumFacing.UP, PanelType.SF, alloy, 0x66edf2);
                place(right, 0, 8, stair(seat, EnumFacing.NORTH, true));
                lamp(w, site.centre.add(right, -1, 9), EnumFacing.UP, PanelType.LINEAR, frame, 0x66edf2);
            }
            place(right, 3, 7, cap);
        }
        lamp(w, site.terminal(), EnumFacing.SOUTH, PanelType.SF, frame, 0x51dbe3);
        for (int side : new int[] {-1, 1}) {
            int x = side * 5;
            place(x, 4, 7, aluminium);
            lamp(w, site.centre.add(x, 4, 8), EnumFacing.DOWN, PanelType.LINEAR, frame, 0xdaefff);
            place(side * 3, 1, 6, aluminium);
            place(side * 3, 2, 6, aluminium);
        }

        IBlockState display = block(GC + "view_screen").getStateFromMeta(EnumFacing.SOUTH.getIndex());
        NAMES.forEach((local, title) -> {
            BlockPos pos = local.add(offset);
            if (StationPreview.CONSTRUCTION && local.getX() == 5) return;
            w.setBlockState(pos, display, 2);
            StationDisplays.identify(w.getTileEntity(pos), title);
            w.notifyBlockUpdate(pos, display, display, 2);
        });
        if (StationPreview.CONSTRUCTION) {
            w.setBlockState(site.terminal(), LiftBlocks.terminal.getDefaultState(), 2);
            w.setBlockState(site.freight(), LiftBlocks.freight.getDefaultState(), 2);
        }
    }
}
