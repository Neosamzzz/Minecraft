package newearth.outpost;

import com.mjr.extraplanets.handlers.capabilities.IStatsCapability;
import java.util.Locale;
import micdoodle8.mods.galacticraft.api.world.IGalacticraftWorldProvider;
import micdoodle8.mods.galacticraft.api.world.IZeroGDimension;
import micdoodle8.mods.galacticraft.core.tile.TileEntityOxygenSealer;
import micdoodle8.mods.galacticraft.core.util.OxygenUtil;
import net.minecraft.block.state.IBlockState;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.tileentity.TileEntity;
import net.minecraft.util.EnumFacing;
import net.minecraft.util.ITickable;
import net.minecraft.util.math.AxisAlignedBB;
import net.minecraft.util.math.BlockPos;
import net.minecraft.world.World;
import net.minecraftforge.common.capabilities.Capability;
import net.minecraftforge.common.capabilities.CapabilityInject;

/** Reads air at the face of the instrument. A detector alone cannot prove a whole room is sealed. */
public final class EnvironmentMonitor extends ConsoleTile implements ITickable {
    @CapabilityInject(IStatsCapability.class)
    public static Capability<IStatsCapability> radiation;
    static final int UNKNOWN = -1, VACUUM = 0, AIR = 1, REGULATED = 2, BLOCKED = -2;
    private boolean alarm;

    static int sample(World world, BlockPos p) {
        if (!world.isBlockLoaded(p)) return UNKNOWN;
        IBlockState block = world.getBlockState(p);
        if (block.isFullCube() || block.getMaterial().isLiquid()) return BLOCKED;
        if (world.provider instanceof IGalacticraftWorldProvider) {
            AxisAlignedBB point = new AxisAlignedBB(p).shrink(.32);
            if (OxygenUtil.isAABBInBreathableAirBlock(world, point, true)) return REGULATED;
            if (((IGalacticraftWorldProvider)world.provider).hasBreathableAtmosphere()
                    || OxygenUtil.isAABBInBreathableAirBlock(world, point, false)) return AIR;
            return VACUUM;
        }
        return world.provider.getDimension() == 0 ? AIR : UNKNOWN;
    }

    static String describe(int air) {
        switch (air) {
            case BLOCKED: return "探头被挡";
            case VACUUM: return "不可呼吸";
            case REGULATED: return "可呼吸 · 已温控";
            case AIR: return "可呼吸";
            default: return "未知";
        }
    }

    @Override public void update() {
        if (world.isRemote || (world.getTotalWorldTime() + pos.toLong()) % 20 != 0) return;
        boolean next = sample(world, pos.offset(facing())) <= VACUUM;
        if (alarm != next) { alarm = next; signalChanged(); }
    }
    @Override int power(EnumFacing towards) { return alarm ? 15 : 0; }

    @Override void panel(OutpostMenu menu, NBTTagCompound data) {
        int air = sample(world, pos.offset(facing()));
        data.setString("Air", describe(air));
        String state = "未接供氧机";
        BlockPos back = pos.offset(facing().getOpposite());
        TileEntity te = world.isBlockLoaded(back) ? world.getTileEntity(back) : null;
        if (te instanceof TileEntityOxygenSealer) {
            TileEntityOxygenSealer sealer = (TileEntityOxygenSealer)te;
            state = sealer.calculatingSealed ? "检测中" : sealer.sealed ? "已密封" : sealer.active ? "未密封" : "未运行";
        }
        data.setString("Seal", state);
        IGalacticraftWorldProvider provider = world.provider instanceof IGalacticraftWorldProvider
                ? (IGalacticraftWorldProvider)world.provider : null;
        boolean known = provider != null || world.provider.getDimension() == 0;
        data.setString("Gravity", world.provider instanceof IZeroGDimension ? "失重"
                : !known ? "未知" : provider == null ? "1.00 g"
                : String.format(Locale.ROOT, "%.2f g", (0.08F - provider.getGravity()) / .08F));
        data.setString("Thermal", air == REGULATED ? "本地恒温" : !known ? "未知"
                : provider == null ? "常温" : String.format(Locale.ROOT, "环境系数 %+.1f", provider.getThermalLevelModifier()));
        IStatsCapability stats = radiation == null ? null : menu.player.getCapability(radiation, null);
        data.setString("Radiation", stats == null ? "未知" : String.format(Locale.ROOT, "%.1f / 100", stats.getRadiationLevel()));
        data.setBoolean("Alarm", alarm);
    }
}
