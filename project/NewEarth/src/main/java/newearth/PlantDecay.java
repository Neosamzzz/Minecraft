package newearth;

import galaxyspace.core.GSBlocks;
import galaxyspace.core.configs.GSConfigCore;
import java.util.Iterator;
import java.util.Map;
import java.util.WeakHashMap;
import micdoodle8.mods.galacticraft.api.world.EnumAtmosphericGas;
import micdoodle8.mods.galacticraft.api.world.IGalacticraftWorldProvider;
import micdoodle8.mods.galacticraft.core.util.OxygenUtil;
import net.minecraft.block.Block;
import net.minecraft.block.BlockBush;
import net.minecraft.block.BlockLeaves;
import net.minecraft.entity.player.EntityPlayerMP;
import net.minecraft.init.Blocks;
import net.minecraft.util.math.AxisAlignedBB;
import net.minecraft.util.math.BlockPos;
import net.minecraft.world.World;
import net.minecraft.world.WorldServer;
import net.minecraft.world.chunk.Chunk;
import net.minecraft.world.chunk.storage.ExtendedBlockStorage;
import net.minecraftforge.event.entity.living.LivingEvent;

/** Plants without breathable air wither, as in GalaxySpace. The cost no longer grows with the number of players. */
public final class PlantDecay {
    /** Each chunk has one random column checked in this many ticks, close to the original average. */
    static final int CYCLE = 16;
    private static final Map<World, Long> LAST = new WeakHashMap<>();

    private PlantDecay() { }

    public static void tick(LivingEvent.LivingUpdateEvent event) {
        if (!GSConfigCore.enableOxygenForPlantsAndFoods || !(event.getEntityLiving() instanceof EntityPlayerMP)) return;
        World entered = event.getEntityLiving().world;
        if (!(entered instanceof WorldServer) || !(entered.provider instanceof IGalacticraftWorldProvider)) return;
        WorldServer world = (WorldServer) entered;
        long time = world.getTotalWorldTime();
        Long last = LAST.put(world, time);
        if (last != null && last == time) return;
        IGalacticraftWorldProvider provider = (IGalacticraftWorldProvider) world.provider;
        if (provider.hasBreathableAtmosphere()
                || provider.getCelestialBody().atmosphere.isGasPresent(EnumAtmosphericGas.OXYGEN)) return;
        float thermal = provider.getThermalLevelModifier();
        boolean checkHeat = thermal > 2 || thermal < -1.2F; // GS's own comfort limits
        for (Iterator<Chunk> chunks = world.getPersistentChunkIterable(world.getPlayerChunkMap().getChunkIterator()); chunks.hasNext(); ) {
            Chunk chunk = chunks.next();
            if (due(chunk.x, chunk.z, time)) column(world, chunk, world.rand.nextInt(256), checkHeat);
        }
    }

    static boolean due(int x, int z, long time) { return ((x * 5 + z * 3 + time) & CYCLE - 1) == 0; }

    private static void column(World world, Chunk chunk, int cell, boolean checkHeat) {
        int x = cell & 15, z = cell >> 4;
        BlockPos top = chunk.getPrecipitationHeight(new BlockPos(chunk.x * 16 + x, 0, chunk.z * 16 + z));
        if (!world.isAreaLoaded(top, 1)) return;
        ExtendedBlockStorage[] sections = chunk.getBlockStorageArray();
        for (int y = Math.min(top.getY(), sections.length * 16 - 1); y > 0; y--) {
            ExtendedBlockStorage section = sections[y >> 4];
            if (section == null || section.isEmpty()) { y &= ~15; continue; }
            Block block = section.get(x, y & 15, z).getBlock();
            boolean leaves = block instanceof BlockLeaves;
            if (!leaves && (!(block instanceof BlockBush) || block == Blocks.DEADBUSH)) continue;
            BlockPos pos = new BlockPos(top.getX(), y, top.getZ());
            if (OxygenUtil.isAABBInBreathableAirBlock(world, new AxisAlignedBB(pos), checkHeat)) continue;
            if (leaves) world.setBlockState(pos, GSBlocks.DRY_LEAVES.getDefaultState(), 3);
            else if (world.getBlockState(pos.down()).isBlockNormalCube())
                world.setBlockState(pos, Blocks.DEADBUSH.getDefaultState(), 3);
            else world.setBlockToAir(pos);
        }
    }
}
