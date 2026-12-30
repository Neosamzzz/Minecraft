package newearth.client;

import java.util.*;
import mezz.jei.api.*;
import mezz.jei.api.gui.*;
import mezz.jei.api.ingredients.IIngredients;
import mezz.jei.api.ingredients.VanillaTypes;
import mezz.jei.api.recipe.*;
import net.minecraft.client.Minecraft;
import net.minecraft.client.resources.I18n;
import net.minecraft.init.Blocks;
import net.minecraft.item.*;
import net.minecraftforge.fluids.FluidStack;
import net.minecraftforge.oredict.OreDictionary;
import newearth.Manufacturing;
import newearth.WoolMachine;
import newearth.WoolMachine.Tile;

/** Oil to wool, one page entry per colour. */
@JEIPlugin
public final class WoolJei implements IModPlugin {
    private static final String UID = "newearth." + WoolMachine.ID;

    @Override public void registerCategories(IRecipeCategoryRegistration registration) {
        registration.addRecipeCategories(new Category(registration.getJeiHelpers().getGuiHelper()));
    }

    @Override public void register(IModRegistry registry) {
        List<Recipe> recipes = new ArrayList<>();
        for (EnumDyeColor color : EnumDyeColor.values()) recipes.add(new Recipe(color));
        registry.addRecipes(recipes, UID);
        registry.addRecipeCatalyst(Manufacturing.own(WoolMachine.ID), UID);
        registry.addIngredientInfo(Manufacturing.own(WoolMachine.ID), VanillaTypes.ITEM, "jei.newearth.info." + WoolMachine.ID);
        registry.addIngredientInfo(new ItemStack(galaxyspace.core.GSItems.GAS_EXTRACTOR), VanillaTypes.ITEM, "jei.newearth.info.gas_extractor");
        registry.addIngredientInfo(new ItemStack(galaxyspace.core.GSBlocks.LIQUID_EXTRACTOR), VanillaTypes.ITEM, "jei.newearth.info.liquid_extractor");
    }

    private static final class Recipe implements IRecipeWrapper {
        final List<ItemStack> dyes = new ArrayList<>();
        final ItemStack wool;
        Recipe(EnumDyeColor color) {
            wool = new ItemStack(Blocks.WOOL, Tile.WOOL_PER_BATCH, color.getMetadata());
            if (color == EnumDyeColor.WHITE) {
                dyes.add(new ItemStack(net.minecraft.init.Items.PAPER));
                return;
            }
            String name = color == EnumDyeColor.SILVER ? "LightGray" : color.getTranslationKey();
            for (ItemStack dye : OreDictionary.getOres("dye" + Character.toUpperCase(name.charAt(0)) + name.substring(1), false))
                if (dye.getMetadata() != OreDictionary.WILDCARD_VALUE && Tile.dye(dye) == color) dyes.add(dye);
        }
        @Override public void getIngredients(IIngredients ingredients) {
            ingredients.setInput(VanillaTypes.FLUID, new FluidStack(Tile.oilFluid(), Tile.OIL_PER_BATCH));
            ingredients.setInputLists(VanillaTypes.ITEM, Collections.singletonList(dyes));
            ingredients.setOutput(VanillaTypes.ITEM, wool);
        }
        @Override public void drawInfo(Minecraft mc, int width, int height, int mouseX, int mouseY) {
            String text = I18n.format("newearth.gui.wool.cost", Tile.PROCESS_TIME / 20, Tile.PROCESS_TIME * Tile.ENERGY_PER_TICK);
            mc.fontRenderer.drawString(text, (width - mc.fontRenderer.getStringWidth(text)) / 2, 44, 0x606060);
        }
    }

    private static final class Category implements IRecipeCategory<Recipe> {
        final IDrawable background, slot, tank, icon;
        final IDrawableAnimated arrow;
        final IDrawable arrowTrack;
        Category(IGuiHelper helper) {
            background = helper.createBlankDrawable(140, 54);
            slot = helper.getSlotDrawable();
            tank = helper.createDrawable(WoolGui.REFINERY, 6, 27, 18, 40);
            arrowTrack = helper.createDrawable(WoolGui.FURNACE, 79, 34, 24, 17);
            arrow = helper.drawableBuilder(WoolGui.FURNACE, 176, 14, 24, 17)
                    .buildAnimated(Tile.PROCESS_TIME, IDrawableAnimated.StartDirection.LEFT, false);
            icon = helper.createDrawableIngredient(Manufacturing.own(WoolMachine.ID));
        }
        @Override public String getUid() { return UID; }
        @Override public String getTitle() { return Manufacturing.own(WoolMachine.ID).getDisplayName(); }
        @Override public String getModName() { return "NewEarth"; }
        @Override public IDrawable getBackground() { return background; }
        @Override public IDrawable getIcon() { return icon; }
        @Override public void drawExtras(Minecraft mc) {
            tank.draw(mc, 10, 1);
            slot.draw(mc, 40, 12);
            slot.draw(mc, 108, 12);
            arrowTrack.draw(mc, 71, 12);
            arrow.draw(mc, 71, 12);
        }
        @Override public void setRecipe(IRecipeLayout layout, Recipe recipe, IIngredients ingredients) {
            layout.getFluidStacks().init(0, true, 11, 2, 16, 38, Tile.TANK_CAPACITY, false, null);
            layout.getItemStacks().init(0, true, 40, 12);
            layout.getItemStacks().init(1, false, 108, 12);
            layout.getFluidStacks().set(ingredients);
            layout.getItemStacks().set(ingredients);
        }
    }
}
