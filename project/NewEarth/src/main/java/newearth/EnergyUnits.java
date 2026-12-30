package newearth;

import micdoodle8.mods.galacticraft.core.energy.EnergyConfigHandler;
import net.minecraftforge.fml.common.Loader;

/** Shows every energy reading in FE. Stored values and transfer ratios stay in each mod's own unit. */
public final class EnergyUnits {
    private EnergyUnits() { }

    /** GC and AE2 can still switch units in their own way, until the next launch. */
    public static void showForgeEnergy() {
        EnergyConfigHandler.displayEnergyUnitsBC = false;
        EnergyConfigHandler.displayEnergyUnitsIC2 = false;
        EnergyConfigHandler.displayEnergyUnitsMek = false;
        EnergyConfigHandler.displayEnergyUnitsRF = true;
        if (!Loader.isModLoaded("appliedenergistics2")) return;
        try {
            Class<?> type = Class.forName("appeng.core.AEConfig");
            java.lang.reflect.Field unit = type.getDeclaredField("selectedPowerUnit");
            unit.setAccessible(true);
            unit.set(type.getMethod("instance").invoke(null), Class.forName("appeng.api.config.PowerUnits").getField("RF").get(null));
        } catch (ReflectiveOperationException error) { throw new IllegalStateException("AE2 power units changed", error); }
    }

    /** GC passes an amount already converted from gJ. */
    public static String format(float amount) {
        return String.format(java.util.Locale.ROOT, "%,d FE", (int) Math.floor(amount));
    }

    public static int fromJoules(int joules) {
        return (int) Math.floor(joules * EnergyConfigHandler.TO_RF_RATIOdisp);
    }

    /** AE2 prints the enum name, and names Forge Energy after RF. */
    public static String label(String unit) { return "RF".equals(unit) ? "FE" : unit; }
}
