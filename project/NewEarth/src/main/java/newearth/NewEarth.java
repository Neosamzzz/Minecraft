package newearth;

import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.fml.common.event.FMLInitializationEvent;
import net.minecraftforge.fml.common.event.FMLPostInitializationEvent;
import net.minecraftforge.fml.common.event.FMLPreInitializationEvent;
import net.minecraftforge.fml.common.event.FMLServerStartedEvent;
import net.minecraftforge.fml.common.event.FMLServerStartingEvent;
import net.minecraftforge.fml.common.FMLCommonHandler;
import newearth.dimension.EndDimension;
import net.minecraftforge.fml.common.network.NetworkRegistry;
import net.minecraftforge.fml.common.registry.EntityRegistry;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

@Mod(modid = NewEarth.MOD_ID, name = "NewEarth", version = NewEarth.VERSION,
        dependencies = "required-after:galacticraftcore;required-after:galaxyspace;required-after:extraplanets;after:appliedenergistics2;after:futuremc",
        acceptableRemoteVersions = "[" + NewEarth.VERSION + "]")
public final class NewEarth {
    public static final String MOD_ID = "newearth";
    public static final String VERSION = "4.1.2";
    static final Logger LOG = LogManager.getLogger("NewEarth");

    @Mod.Instance(MOD_ID)
    public static NewEarth instance;

    @Mod.EventHandler
    public void preInit(FMLPreInitializationEvent event) {
        AstroMiningChunks.register(this);
        EndDimension.configure(event.getModConfigurationDirectory());
        newearth.worldgen.WorldGenConfig.load(event.getModConfigurationDirectory());
        newearth.dimension.ArrivalNetwork.init();
        JumpNetwork.init();
        newearth.storage.TransferNetwork.init();
        newearth.scout.Scout.register(this);
        newearth.outpost.OutpostNetwork.register();
        FlightPack.init();
        if (event.getSide().isClient()) {
            newearth.outpost.OutpostClient.register();
            newearth.scout.RideClient.register();
            newearth.client.FlightPackClient.register();
            newearth.client.RocketRenderer.register();
            newearth.client.CollapseRenderer.register();
            newearth.client.DrawerAutoRefill.register();
            if(net.minecraftforge.fml.common.Loader.isModLoaded("jei"))newearth.client.DrawerTransferJei.register();
        }
        EntityRegistry.registerModEntity(new net.minecraft.util.ResourceLocation(MOD_ID, "core_collapse"),
            CoreCollapse.class, "core_collapse", 4, this, 80, 10, false);
        EntityRegistry.registerModEntity(new net.minecraft.util.ResourceLocation(MOD_ID, "core_reward"),
            CoreCollapse.Reward.class, "core_reward", 5, this, 80, 10, true);
        // Register T9/T10 multi-seat rocket entities
        EntityRegistry.registerModEntity(new net.minecraft.util.ResourceLocation(MOD_ID, "tier7_rocket"),
            EntityTier7Rocket.class, "tier7_rocket", 2, this, 256, 1, true);
        EntityRegistry.registerModEntity(new net.minecraft.util.ResourceLocation(MOD_ID, "tier9_rocket"),
            EntityTier9Rocket.class, "tier9_rocket", 0, this, 256, 1, true);
        EntityRegistry.registerModEntity(new net.minecraft.util.ResourceLocation(MOD_ID, "tier10_rocket"),
            EntityTier10Rocket.class, "tier10_rocket", 1, this, 256, 1, true);
    }

    @Mod.EventHandler
    public void init(FMLInitializationEvent event) {
        newearth.scout.ScoutBench.register();
        CoreBench.register();
        NetworkRegistry.INSTANCE.registerGuiHandler(this, new ManufacturingGuiHandler());
        net.minecraftforge.fml.common.registry.GameRegistry.registerWorldGenerator(new newearth.worldgen.IslandVillage(), 10);
    }

    @Mod.EventHandler
    public void serverStarting(FMLServerStartingEvent event) {
        // Shared station only: no private GC, GS or EP stations. GC sends this to every client on login.
        micdoodle8.mods.galacticraft.core.util.ConfigManagerCore.disableSpaceStationCreation = true;
        event.registerServerCommand(new newearth.dimension.ArrivalSession.ReplayCommand());
        JumpNetwork.clear();
    }

    @Mod.EventHandler
    public void serverStarted(FMLServerStartedEvent event) {
        EndDimension.start(FMLCommonHandler.instance().getMinecraftServerInstance());
        newearth.worldgen.IslandHooks.ensureSpawn(FMLCommonHandler.instance().getMinecraftServerInstance());
        newearth.outpost.ChunkLoader.wake(FMLCommonHandler.instance().getMinecraftServerInstance());
    }

    @Mod.EventHandler
    public void postInit(FMLPostInitializationEvent event) {
        PlanetHooks.validateConfiguration();
        ContentPruning.install();
        MaterialUnification.install();
        SolarSystemBridge.install();
        PlanetHooks.integrate();
        EnvironmentHooks.adaptMetadata();
        EndDimension.bindCelestialBody();
        Manufacturing.install();
        ItemCatalogue.distinguishBatteries();
        if (event.getSide().isClient()) {
            ItemCatalogue.repairLegacyIcons();
            newearth.client.DrawerIconCulling.install();
            EnergyUnits.showForgeEnergy();
        }
    }
}
