package newearth;

import java.lang.reflect.Field;
import java.util.*;
import micdoodle8.mods.galacticraft.api.transmission.grid.IElectricityNetwork;
import micdoodle8.mods.galacticraft.core.energy.grid.EnergyNetwork;
import micdoodle8.mods.galacticraft.core.energy.tile.*;
import net.minecraft.tileentity.TileEntity;
import net.minecraft.util.EnumFacing;

/** Saving, shared wires and Forge Energy output of GC and GS energy stores. */
public final class EnergyStores {
    private static final Field REQUESTS = field("energyRequests"), ENERGY = field("totalEnergy");
    private EnergyStores() { }

    private static Field field(String name) {
        try {
            Field field = EnergyNetwork.class.getDeclaredField(name);
            field.setAccessible(true);
            return field;
        } catch (NoSuchFieldException error) { throw new IllegalStateException("GC energy network changed", error); }
    }

    /** GC never reports a charge change, so its chunk could be skipped when the world is saved. */
    public static float track(EnergyStorageTile tile, float last) {
        float now = tile.getEnergyStoredGC();
        if (now != last && !tile.getWorld().isRemote) tile.getWorld().markChunkDirty(tile.getPos(), tile);
        return now;
    }

    /**
     * A store with both ends on one network used to count its own charging as demand and lose what it sent.
     * Now the other consumers come first: stores cover what they lack and charge from what they leave.
     * Returns the energy not used, like the network does.
     */
    public static float supply(IElectricityNetwork network, float energy, boolean send, int tier, TileEntity[] sources) {
        TileEntity source = sources[0];
        if (!(network instanceof EnergyNetwork) || !loops(source, network)) return network.produce(energy, send, tier, sources);
        // Open this tick without excluding the store, so sources still see room for spare power.
        network.produce(energy, false, tier);
        float demand = 0;
        List<TileEntity> stores = new ArrayList<>();
        stores.add(source);
        try {
            for (Map.Entry<?, ?> request : ((Map<?, ?>) REQUESTS.get(network)).entrySet()) {
                if (!loops(request.getKey(), network)) demand += (Float) request.getValue();
                else if (request.getKey() != source) stores.add((TileEntity) request.getKey());
            }
            // With no other consumer the network charges the stores by itself.
            if (demand <= 0) return energy;
            TileEntity[] ignored = stores.toArray(new TileEntity[0]);
            float supplied = ENERGY.getFloat(network), given = Math.min(energy, demand - supplied);
            if (given > 0) return energy - given + network.produce(given, send, tier, ignored);
            // GC would share this tick's power between machines and stores. Keep the stores out and hand them the rest.
            network.produce(energy, false, tier, ignored);
            if (send && supplied > demand)
                ENERGY.setFloat(network, supplied - ((EnergyStorageTile) source).storage.receiveEnergyGC((supplied - demand) / ignored.length));
            return energy;
        } catch (IllegalAccessException error) { throw new IllegalStateException(error); }
    }

    private static boolean loops(Object tile, IElectricityNetwork network) {
        if (!(tile instanceof TileBaseUniversalElectricalSource)) return false;
        TileBaseUniversalElectricalSource store = (TileBaseUniversalElectricalSource) tile;
        return touches(store, store.getElectricalInputDirections(), network) && touches(store, store.getElectricalOutputDirections(), network);
    }

    private static boolean touches(TileEntity tile, Set<EnumFacing> sides, IElectricityNetwork network) {
        for (EnumFacing side : sides) {
            if (side == null || !tile.getWorld().isBlockLoaded(tile.getPos().offset(side))) continue;
            TileEntity wire = tile.getWorld().getTileEntity(tile.getPos().offset(side));
            if (wire instanceof TileBaseConductor && network.getTransmitters().contains(wire)) return true;
        }
        return false;
    }

    /** GC passes the opposite of Forge's simulate flag: a trial took the energy and the real call did not. */
    public static float pull(EnergyStorage storage, float amount, boolean inverted) {
        return storage.extractEnergyGC(amount, !inverted);
    }

    /** Targets 2.5 and 11 million gJ over a clear Overworld day. EP still applies its output cap. */
    public static int scaleSolarGeneration(int generated, int tier) {
        return Math.round(generated * (tier == 1 ? 4.19F : 9.12F));
    }

    public static void restoreSolarTier(EnergyStorageTile panel, int metadata) {
        panel.setTierGC(metadata < 4 ? 1 : 2);
    }
}
