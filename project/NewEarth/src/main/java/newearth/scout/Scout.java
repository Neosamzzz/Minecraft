package newearth.scout;

import net.minecraft.block.Block;
import net.minecraft.creativetab.CreativeTabs;
import net.minecraft.item.Item;
import net.minecraft.item.ItemBlock;
import micdoodle8.mods.galacticraft.api.recipe.ISchematicItem;
import net.minecraft.util.ResourceLocation;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.event.RegistryEvent;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.fml.common.eventhandler.SubscribeEvent;
import net.minecraftforge.fml.common.registry.EntityRegistry;
import net.minecraftforge.fml.common.registry.GameRegistry;
import newearth.NewEarth;

@Mod.EventBusSubscriber(modid=NewEarth.MOD_ID)
public final class Scout {
    private static final class Plan extends Item implements ISchematicItem {}
    public static final Item SCHEMATIC = new Plan()
        .setRegistryName(NewEarth.MOD_ID,"scout_schematic").setTranslationKey("newearth.scout_schematic")
        .setCreativeTab(CreativeTabs.TRANSPORTATION);
    static final Item UPGRADE = new Item()
        .setRegistryName(NewEarth.MOD_ID,"flight_upgrade").setTranslationKey("newearth.flight_upgrade")
        .setCreativeTab(CreativeTabs.TRANSPORTATION).setMaxStackSize(1);

    public static void register(NewEarth mod) {
        DriveInput.init();
        EntityRegistry.registerModEntity(new ResourceLocation(NewEarth.MOD_ID,"scout"),
            Rover.class,"newearth.scout",3,mod,128,1,true);
        GameRegistry.registerTileEntity(ScoutPad.Port.class,new ResourceLocation(NewEarth.MOD_ID,"scout_port"));
        GameRegistry.registerTileEntity(Wreck.Bay.class,new ResourceLocation(NewEarth.MOD_ID,"wreck_bay"));
        MinecraftForge.EVENT_BUS.register(Wreck.BLOCK);
    }

    @SubscribeEvent public static void blocks(RegistryEvent.Register<Block> event) {
        event.getRegistry().registerAll(ScoutPad.BLOCK,Wreck.BLOCK);
    }

    @SubscribeEvent public static void items(RegistryEvent.Register<Item> event) {
        event.getRegistry().registerAll(PackedScout.ITEM,Wreck.CORE,UPGRADE,SCHEMATIC,
            new ItemBlock(ScoutPad.BLOCK).setRegistryName(ScoutPad.BLOCK.getRegistryName()));
    }
}
