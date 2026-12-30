package newearth;

import java.util.Map;
import net.minecraftforge.fml.relauncher.IFMLLoadingPlugin;

/** Early hooks are needed before EP registers its config-dependent items and worlds. */
@IFMLLoadingPlugin.Name("NewEarthSolarSystem")
@IFMLLoadingPlugin.MCVersion("1.12.2")
@IFMLLoadingPlugin.TransformerExclusions({"newearth.preview.StationLampPlugin", "newearth.PlanetTransformer", "newearth.ContentTransformer", "newearth.EnvironmentTransformer", "newearth.ManufacturingTransformer", "newearth.OilTransformer", "newearth.CannedFoodTransformer", "newearth.EnergyStoreTransformer", "newearth.EnergyDisplayTransformer", "newearth.AstroMiningTransformer", "newearth.worldgen.IslandTransformer", "newearth.DrawerJeiTransformer", "newearth.DrawerReturnTransformer", "newearth.DrawerTakeTransformer", "newearth.InventoryTweaksTransformer", "newearth.DisenchanterTransformer", "newearth.PlanetLoadingPlugin"})
public final class PlanetLoadingPlugin implements IFMLLoadingPlugin {
    public String[] getASMTransformerClass() {
        String[] common = {"newearth.DrawerJeiTransformer", "newearth.DrawerReturnTransformer", "newearth.DrawerTakeTransformer", "newearth.InventoryTweaksTransformer", "newearth.DisenchanterTransformer", "newearth.dimension.HeightTransformer", "newearth.worldgen.IslandTransformer", "newearth.PlanetTransformer", "newearth.ContentTransformer", "newearth.EnvironmentTransformer", "newearth.ManufacturingTransformer", "newearth.OilTransformer", "newearth.CannedFoodTransformer", "newearth.EnergyStoreTransformer", "newearth.EnergyDisplayTransformer", "newearth.AstroMiningTransformer"};
        if (PlanetLoadingPlugin.class.getResource("/META-INF/newearth-station.tsv") == null
                && !Boolean.getBoolean("newearth.station")) return common;
        String[] bundled = java.util.Arrays.copyOf(common, common.length + 1);
        bundled[common.length] = "newearth.preview.StationLampPlugin";
        return bundled;
    }
    public String getModContainerClass() { return null; }
    public String getSetupClass() { return null; }
    public void injectData(Map<String, Object> data) { }
    public String getAccessTransformerClass() { return null; }
}
