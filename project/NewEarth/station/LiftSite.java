package newearth.preview;

import java.util.ArrayList;
import java.util.List;
import micdoodle8.mods.galacticraft.api.galaxies.CelestialBody;
import micdoodle8.mods.galacticraft.api.galaxies.GalaxyRegistry;
import micdoodle8.mods.galacticraft.api.galaxies.Satellite;
import net.minecraft.block.Block;
import net.minecraft.entity.EntityLivingBase;
import net.minecraft.entity.player.EntityPlayerMP;
import net.minecraft.init.Blocks;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.util.math.AxisAlignedBB;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.text.TextComponentString;
import net.minecraft.world.WorldServer;

/** Centre of the cabin at the passenger's feet. The 19x19 footprint is three blocks south of it. */
final class LiftSite {
    static final LiftSite ISLAND = new LiftSite(0, new BlockPos(0, OrbitalLift.G, 0), OrbitSurface.EARTH);
    static final BlockPos DOCK = new BlockPos(0, OrbitalLift.O, 0);
    static final BlockPos ORBIT_FREIGHT = DOCK.add(4, 1, 9);
    static final List<BlockPos> FRAME = new ArrayList<>();
    final int dimension;
    final BlockPos centre;
    final OrbitSurface planet;
    static final int MAX_NAME = 8;
    int number;
    String alias = "";

    String label() {
        if (!alias.isEmpty()) return alias;
        return number == 0 ? planet.title : planet.title + (number < 10 ? " 0" : " ") + number;
    }

    // Docking moves the current site to index zero. Never use list position as a permanent ID.
    void assignNumber(List<LiftSite> existing) {
        if (number > 0) return;
        number = 1;
        for (LiftSite other : existing)
            if (other.dimension == dimension) number = Math.max(number, other.number + 1);
    }

    String validateName(String name, List<LiftSite> existing) {
        if (name.isEmpty()) return null;
        if (name.length() > MAX_NAME || !name.matches("[\\p{L}\\p{N} _·-]+")
                || name.matches(".* [0-9]+") && name.startsWith(planet.title + " "))
            return "站名限 8 字，不能占用默认编号";
        for (LiftSite other : existing)
            if (other != this && other.dimension == dimension && name.equalsIgnoreCase(other.label()))
                return "本星球已有同名电梯";
        return null;
    }

    static {
        for (int y = -1; y <= 4; y++)
            for (int z = -6; z <= 12; z++)
                for (int x = -9; x <= 9; x++) {
                    int sides = (Math.abs(x) == 9 ? 1 : 0) + (y == -1 || y == 4 ? 1 : 0)
                            + (z == -6 || z == 12 ? 1 : 0);
                    if (sides >= 2) FRAME.add(new BlockPos(x, y, z));
                }
    }

    LiftSite(int dimension, BlockPos pos, OrbitSurface planet) {
        this.dimension = dimension;
        this.centre = pos.toImmutable();
        this.planet = planet;
    }

    BlockPos terminal() { return centre.add(5, 0, 8); }
    BlockPos freight() { return centre.add(-5, 1, 7); }
    static BlockPos call(BlockPos centre) { return centre.add(-2, 1, 6); }

    NBTTagCompound save() {
        NBTTagCompound tag = new NBTTagCompound();
        tag.setInteger("Dimension", dimension);
        tag.setLong("Centre", centre.toLong());
        tag.setString("Planet", planet.key);
        tag.setInteger("SiteNumber", number);
        tag.setString("SiteName", alias);
        return tag;
    }

    static LiftSite load(NBTTagCompound tag) {
        OrbitSurface body = OrbitSurface.parse(tag.getString("Planet"));
        if (body == null) throw new IllegalArgumentException("Unknown elevator surface " + tag);
        LiftSite site = new LiftSite(tag.getInteger("Dimension"), BlockPos.fromLong(tag.getLong("Centre")), body);
        site.number = tag.getInteger("SiteNumber");
        site.alias = tag.getString("SiteName");
        return site;
    }

    static OrbitSurface surface(int dimension) {
        if (dimension == 0) return OrbitSurface.EARTH;
        // The chart collapses GS/EP duplicates, but landing on either registered
        // surface must preserve its own dimension for the return trip.
        CelestialBody body = GalaxyRegistry.getCelestialBodyFromDimensionID(dimension);
        if (body == null || body instanceof Satellite || !body.getReachable()) return null;
        String name = body.getName();
        for (OrbitSurface p : OrbitSurface.values())
            if (p.key.equalsIgnoreCase(name) || (p.key + "ep").equalsIgnoreCase(name)) return p;
        return null;
    }

    // The last block can be anywhere along an edge. Only inspect loaded blocks, never populate
    // terrain because someone happens to place a single base block near a chunk boundary.
    static BlockPos find(WorldServer world, BlockPos last) {
        for (BlockPos relative : FRAME) {
            BlockPos origin = last.subtract(relative);
            boolean match = true;
            for (BlockPos v : FRAME) {
                BlockPos at = origin.add(v);
                if (!world.isBlockLoaded(at) || world.getBlockState(at).getBlock() != LiftBlocks.base) {
                    match = false;
                    break;
                }
            }
            if (match) return origin;
        }
        return null;
    }

    private BlockPos obstruction(WorldServer w, EntityPlayerMP player) {
        // The awning and entry stair project three blocks past the front edge.
        for (int z = -6; z <= 15; z++) for (int x = -9; x <= 9; x++) {
            if (z == 15 && Math.abs(x) > 3) continue;
            boolean well = x * x + z * z <= 36;
            int top = well ? w.getActualHeight() - centre.getY() - 1 : 6;
            BlockPos column = centre.add(x, 0, z);
            if (!w.getWorldBorder().contains(column) || !w.isBlockLoaded(column)) return column;
            for (int y = -1; y <= top; y++) {
                BlockPos at = column.up(y);
                if (y <= 6 && (!w.isBlockModifiable(player, at) || w.getTileEntity(at) != null)) return at;
                Block block = w.getBlockState(at).getBlock();
                if (block == LiftBlocks.base && FRAME.contains(new BlockPos(x, y, z))) continue;
                if (block != Blocks.AIR && block != Blocks.TALLGRASS && block != Blocks.SNOW_LAYER
                        && !w.isAirBlock(at)) return at;
            }
        }
        return null;
    }

    static void tryForm(WorldServer w, BlockPos placed, EntityPlayerMP player, boolean manual) {
        if (!StationPreview.constructing() || player.world != w || player.isSpectator()) return;
        BlockPos origin = find(w, placed);
        if (origin == null) {
            if (manual) tell(player, "19 × 19 × 6  ·  十二条棱  ·  160 块");
            return;
        }
        int dim = w.provider.getDimension();
        OrbitSurface body = surface(dim);
        if (body == null || origin.getY() < 1 || origin.getY() + 6 >= w.getActualHeight()) {
            tell(player, "此处无法建站");
            return;
        }
        LiftSite site = new LiftSite(dim, origin, body);
        BlockPos blocked = site.obstruction(w, player);
        if (blocked != null) {
            tell(player, "净空不足  ·  " + blocked.getX() + "  " + blocked.getY() + "  " + blocked.getZ());
            return;
        }
        AxisAlignedBB box = new AxisAlignedBB(-9, -1, -6, 10, 7, 16).offset(origin);
        if (!w.getEntitiesWithinAABB(EntityLivingBase.class, box).isEmpty()) {
            tell(player, "建造范围内有人或生物");
            return;
        }
        // All preconditions above are read-only. Never use the preview's island-levelling pass here.
        LiftTerminal building = new LiftTerminal(w, site);
        for (BlockPos pos : FRAME) w.setBlockToAir(origin.add(pos));
        building.build();
        StationProject.addSite(w, site);
    }

    static void tell(EntityPlayerMP p, String text) {
        p.sendStatusMessage(new TextComponentString(text), true);
    }
}
