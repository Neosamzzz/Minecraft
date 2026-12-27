package newearth.client;

import micdoodle8.mods.galacticraft.planets.asteroids.blocks.AsteroidBlocks;
import micdoodle8.mods.galacticraft.planets.asteroids.items.AsteroidsItems;
import newearth.Manufacturing;
import newearth.NewEarth;
import newearth.storage.PipePort;
import newearth.storage.StoragePipe;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.block.model.ModelResourceLocation;
import net.minecraft.client.resources.I18n;
import net.minecraft.client.settings.GameSettings;
import net.minecraft.item.Item;
import net.minecraft.util.text.TextFormatting;
import net.minecraftforge.event.entity.player.ItemTooltipEvent;
import net.minecraftforge.client.event.ModelRegistryEvent;
import net.minecraftforge.client.model.ModelLoader;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.fml.common.eventhandler.SubscribeEvent;
import net.minecraftforge.fml.relauncher.Side;

@Mod.EventBusSubscriber(modid=NewEarth.MOD_ID,value=Side.CLIENT)
public final class ManufacturingModels {
    @SubscribeEvent public static void models(ModelRegistryEvent event) {
        net.minecraftforge.client.model.obj.OBJLoader.INSTANCE.addDomain(NewEarth.MOD_ID);
        ModelLoader.setCustomStateMapper(Manufacturing.BLOCKS.get(StoragePipe.ID),
                new net.minecraft.client.renderer.block.statemap.StateMap.Builder().ignore(StoragePipe.PARTS_ONLY).build());
        ModelLoader.setCustomStateMapper(Manufacturing.BLOCKS.get("assembly_station"),
                new net.minecraft.client.renderer.block.statemap.StateMapperBase() {
                    @Override protected ModelResourceLocation getModelResourceLocation(net.minecraft.block.state.IBlockState state) {
                        return new ModelResourceLocation("galacticraftcore:rocket_workbench", "normal");
                    }
                });
        for(Item item:Manufacturing.ITEMS.values()) {
            if (item.getRegistryName().getPath().equals("assembly_station")) {
                ModelLoader.setCustomModelResourceLocation(item, 0,
                        new ModelResourceLocation("galacticraftcore:rocket_workbench", "inventory"));
                continue;
            }
            String path = item.getRegistryName().getPath();
            if (path.equals("tier7_rocket") || path.equals("tier9_rocket") || path.equals("tier10_rocket")) {
                ModelResourceLocation model = new ModelResourceLocation(item.getRegistryName(), "inventory");
                for (int meta = 0; meta < 5; meta++)
                    ModelLoader.setCustomModelResourceLocation(item, meta, model);
                continue;
            }
            int variants=1;
            for(int meta=0;meta<variants;meta++) ModelLoader.setCustomModelResourceLocation(item,meta,new ModelResourceLocation(item.getRegistryName(),"inventory"));
        }
    }
    @SubscribeEvent public static void bake(net.minecraftforge.client.event.ModelBakeEvent event) {
        RocketModel.bake(event);
        for (String name : new String[]{"disassembly_station"}) {
            float scale = .2F;
            net.minecraftforge.common.model.TRSRTransformation transform = new net.minecraftforge.common.model.TRSRTransformation(
                    new javax.vecmath.Vector3f(.5F, 0F, .5F),
                    net.minecraftforge.common.model.TRSRTransformation.quatFromXYZDegrees(new javax.vecmath.Vector3f(30F, 225F, 0F)),
                    new javax.vecmath.Vector3f(scale, scale, scale), null);
            micdoodle8.mods.galacticraft.core.util.ClientUtil.replaceModel(NewEarth.MOD_ID, event, name,
                    "models/block/tier7_workbench.obj",
                    com.google.common.collect.ImmutableList.of(net.minecraftforge.client.model.obj.OBJModel.Group.ALL),
                    null, transform);
        }
    }
    private static void pipeTip(ItemTooltipEvent event, String key) {
        event.getToolTip().addAll(Minecraft.getMinecraft().fontRenderer.listFormattedStringToWidth(
                TextFormatting.GRAY + I18n.format("newearth.pipe." + key), 220));
    }

    private static void pipeSection(ItemTooltipEvent event, String section, String... lines) {
        event.getToolTip().add(TextFormatting.GOLD + I18n.format("newearth.pipe." + section));
        for (String line : lines) pipeTip(event, section + "." + line);
    }

    private static void line(ItemTooltipEvent event, String key) {
        event.getToolTip().addAll(Minecraft.getMinecraft().fontRenderer.listFormattedStringToWidth(
                TextFormatting.GRAY + I18n.format(key), 220));
    }

    /** One line on what the item is for. Shift adds the .detail text. */
    private static void describe(ItemTooltipEvent event, Item item) {
        net.minecraft.util.ResourceLocation id = item.getRegistryName();
        if (id == null || !newearth.NewEarth.MOD_ID.equals(id.getNamespace())) return;
        String key = item.getTranslationKey();
        String hint = "newearth." + id.getPath() + ".hint";
        if (I18n.hasKey(key + ".tip")) line(event, key + ".tip");
        else if (I18n.hasKey(hint)) line(event, hint);
        if (I18n.hasKey(key + ".detail"))
            line(event, net.minecraft.client.gui.GuiScreen.isShiftKeyDown() ? key + ".detail" : "newearth.pipe.shift");
    }

    @SubscribeEvent public static void tooltip(ItemTooltipEvent event) {
        net.minecraft.item.ItemStack stack=event.getItemStack();
        Item item = stack.getItem();
        describe(event, item);
        PipePort port = PipePort.of(stack);
        if (port == PipePort.INPUT || port == PipePort.OUTPUT) {
            boolean shift = net.minecraft.client.gui.GuiScreen.isShiftKeyDown();
            if (port == PipePort.INPUT && shift) {
                pipeSection(event, "priority", "rank", "rule");
                event.getToolTip().add("");
                pipeSection(event, "order", "storage", "output");
                event.getToolTip().add("");
                pipeSection(event, "isolate", "anchor");
            } else {
                pipeTip(event, port == PipePort.INPUT ? "input" : "output");
                pipeTip(event, shift ? "mount" : "shift");
            }
        }
        boolean miner = item == AsteroidsItems.astroMiner;
        if (miner || item == Item.getItemFromBlock(AsteroidBlocks.blockMinerBase)) {
            Minecraft client = Minecraft.getMinecraft();
            if (GameSettings.isKeyDown(client.gameSettings.keyBindSneak)) {
                String key = miner ? "newearth.miner.tooltip.miner_chunks" : "newearth.miner.tooltip.dock_chunks";
                event.getToolTip().addAll(client.fontRenderer.listFormattedStringToWidth(I18n.format(key), 150));
            } else if (miner) {
                String sneakKey = GameSettings.getKeyDisplayString(client.gameSettings.keyBindSneak.getKeyCode());
                event.getToolTip().add(I18n.format("item_desc.shift.name", sneakKey));
            }
        }
        if("extraplanets:wafer".equals(String.valueOf(stack.getItem().getRegistryName())) && stack.getMetadata()==0) {
            String unused=net.minecraft.client.resources.I18n.format("currently.unused.name");
            java.util.List<String> tip=event.getToolTip();
            tip.removeIf(line -> unused.equals(net.minecraft.util.text.TextFormatting.getTextWithoutFormattingCodes(line)));
            if(!tip.isEmpty()) tip.set(0, net.minecraft.client.resources.I18n.format("item.newearth.amethyst_wafer.name"));
            tip.add(net.minecraft.client.resources.I18n.format("item.newearth.amethyst_wafer.desc"));
        }
    }
}
