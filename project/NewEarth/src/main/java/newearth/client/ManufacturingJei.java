package newearth.client;

import java.util.*;
import newearth.ItemCatalogue;
import newearth.Manufacturing;
import newearth.scout.ScoutBench;
import mezz.jei.api.*;
import mezz.jei.api.gui.*;
import mezz.jei.api.ingredients.IIngredients;
import mezz.jei.api.recipe.*;
import net.minecraft.client.Minecraft;
import net.minecraft.item.ItemStack;

/** Recipe lookup for the stations; GS owns assembler recipe displays. */
@JEIPlugin
public final class ManufacturingJei implements IModPlugin {
    @Override public void registerCategories(IRecipeCategoryRegistration registration) {
        IGuiHelper helper = registration.getJeiHelpers().getGuiHelper();
        for (String id : new String[]{"material_station", "engine_station"}) {
            registration.addRecipeCategories(new Category(id, helper));
        }
        registration.addRecipeCategories(new AssemblyCategory(helper));
        registration.addRecipeCategories(new DisassemblyCategory(helper));
        registration.addRecipeCategories(new ExplorerCategory(helper));
    }

    @Override public void register(IModRegistry registry) {
        registry.addRecipes(Collections.singletonList(new ExplorerRecipe()), "newearth.scout");
        registry.addRecipeCatalyst(new ItemStack(micdoodle8.mods.galacticraft.core.GCBlocks.nasaWorkbench), "newearth.scout");
        registry.addIngredientInfo(new ItemStack(newearth.scout.Scout.SCHEMATIC), ItemStack.class, "newearth.scout_schematic.hint");
        for (String id : new String[]{"material_station", "engine_station"}) {
            List<Wrapper> recipes = new ArrayList<>();
            for (Manufacturing.Batch batch : Manufacturing.batches())
                if (batch.machine.equals(id)) recipes.add(new Wrapper(batch));
            recipes.sort(Comparator.comparingInt(recipe -> ItemCatalogue.rank(recipe.batch.output)));
            registry.addRecipes(recipes, "newearth." + id);
            registry.addRecipeCatalyst(Manufacturing.own(id), "newearth." + id);
        }
        List<AssemblyWrapper> assemblyRecipes = new ArrayList<>();
        List<DisassemblyWrapper> disassemblyRecipes = new ArrayList<>();
        for (int tier : new int[] {7, 9, 10}) {
            ItemStack rocket = newearth.AssemblyStationTile.output(tier);
            assemblyRecipes.add(new AssemblyWrapper(newearth.AssemblyStationTile.inputs(tier), rocket, "T" + tier));
            disassemblyRecipes.add(new DisassemblyWrapper(rocket, newearth.DisassemblyStationTile.parts(rocket)));
        }
        registry.addRecipes(assemblyRecipes, "newearth.assembly_station");
        registry.addRecipeCatalyst(Manufacturing.own("assembly_station"), "newearth.assembly_station");
        registry.addRecipes(disassemblyRecipes, "newearth.disassembly_station");
        registry.addRecipeCatalyst(Manufacturing.own("disassembly_station"), "newearth.disassembly_station");
        for (String id : new String[] {"storage_pipe", "sealed_storage_pipe", "pipe_import_bus", "pipe_export_bus", "material_station",
                "engine_station", "assembly_station", "disassembly_station"})
            registry.addIngredientInfo(Manufacturing.own(id), ItemStack.class, "jei.newearth.info." + id);
    }

    private static final class ExplorerRecipe implements IRecipeWrapper {
        @Override public void getIngredients(IIngredients ingredients) {
            ingredients.setInputs(ItemStack.class, ScoutBench.inputs());
            ingredients.setOutput(ItemStack.class, ScoutBench.result());
        }
    }

    private static final class ExplorerCategory implements IRecipeCategory<ExplorerRecipe> {
        private final IDrawable background, icon;
        ExplorerCategory(IGuiHelper helper) {
            background = helper.createDrawable(new net.minecraft.util.ResourceLocation(
                    "galacticraftcore", "textures/gui/buggybench.png"), 12, 34, 156, 96);
            icon = helper.createDrawableIngredient(new ItemStack(newearth.scout.Scout.SCHEMATIC));
        }
        @Override public String getUid() { return "newearth.scout"; }
        @Override public String getTitle() { return net.minecraft.client.resources.I18n.format("newearth.scout_bench.title"); }
        @Override public String getModName() { return "NewEarth"; }
        @Override public IDrawable getBackground() { return background; }
        @Override public IDrawable getIcon() { return icon; }
        @Override public void setRecipe(IRecipeLayout layout, ExplorerRecipe recipe, IIngredients ingredients) {
            for (int i = 0; i < ScoutBench.INPUT_COUNT; i++)
                layout.getItemStacks().init(i, true, ScoutBench.x(i)-13, ScoutBench.y(i)-35);
            layout.getItemStacks().init(ScoutBench.INPUT_COUNT, false, 129, 71);
            layout.getItemStacks().set(ingredients);
        }
    }

    private static final class Wrapper implements IRecipeWrapper {
        final Manufacturing.Batch batch;
        Wrapper(Manufacturing.Batch batch) { this.batch = batch; }
        @Override public void getIngredients(IIngredients ingredients) {
            ingredients.setInputs(ItemStack.class, batch.inputs);
            ingredients.setOutput(ItemStack.class, batch.output);
        }
    }

    private static final class Category implements IRecipeCategory<Wrapper> {
        final String id; final IDrawable background, slot, icon;
        Category(String id, IGuiHelper helper) {
            this.id = id;
            this.background = id.equals("engine_station")
                    ? helper.drawableBuilder(new net.minecraft.util.ResourceLocation(newearth.NewEarth.MOD_ID, "textures/gui/engine_station.png"), 0, 0, 176, 100)
                            .setTextureSize(176, 212).build()
                    : helper.createBlankDrawable(160, 80);
            this.slot = helper.getSlotDrawable();
            this.icon = helper.createDrawableIngredient(Manufacturing.own(id));
        }
        @Override public String getUid() { return "newearth." + id; }
        @Override public String getTitle() { return Manufacturing.own(id).getDisplayName(); }
        @Override public String getModName() { return "NewEarth"; }
        @Override public IDrawable getBackground() { return background; }
        @Override public IDrawable getIcon() { return icon; }
        @Override public void drawExtras(Minecraft mc) {
            if (id.equals("material_station")) {
                for (int i = 0; i < 9; i++) slot.draw(mc, 19 + (i % 3) * 18, 18 + (i / 3) * 18);
                slot.draw(mc, 138, 36);
                return;
            }
            for (int[] pos : newearth.ManufacturingContainer.ENGINE_INPUT_POS) slot.draw(mc, pos[0], pos[1]);
            int[] output = newearth.ManufacturingContainer.ENGINE_OUTPUT_POS;
            slot.draw(mc, output[0], output[1]);
        }
        @Override public void setRecipe(IRecipeLayout layout, Wrapper wrapper, IIngredients ingredients) {
            if (id.equals("material_station")) {
                for (int i = 0; i < wrapper.batch.inputs.size(); i++)
                    layout.getItemStacks().init(i, true, 19 + (i % 3) * 18, 18 + (i / 3) * 18);
                layout.getItemStacks().init(wrapper.batch.inputs.size(), false, 138, 36);
            } else {
                int[][] inputs = newearth.ManufacturingContainer.ENGINE_INPUT_POS;
                for (int i = 0; i < wrapper.batch.inputs.size() && i < inputs.length; i++)
                    layout.getItemStacks().init(i, true, inputs[i][0], inputs[i][1]);
                int[] output = newearth.ManufacturingContainer.ENGINE_OUTPUT_POS;
                layout.getItemStacks().init(wrapper.batch.inputs.size(), false, output[0], output[1]);
            }
            layout.getItemStacks().set(ingredients);
        }
    }

    /** Wrapper for assembly station recipes (T7/T9 rockets). */
    private static final class AssemblyWrapper implements IRecipeWrapper {
        final List<ItemStack> inputs;
        final ItemStack output;
        final String tier;
        AssemblyWrapper(List<ItemStack> inputs, ItemStack output, String tier) {
            this.inputs = inputs; this.output = output; this.tier = tier;
        }
        @Override public void getIngredients(IIngredients ingredients) {
            ingredients.setInputs(ItemStack.class, inputs);
            ingredients.setOutput(ItemStack.class, output);
        }
    }

    /** The same GS texture and coordinates as the real assembly container. */
    private static final class AssemblyCategory implements IRecipeCategory<AssemblyWrapper> {
        final IDrawable background, slot, resultSlot, icon;
        final IDrawable progressTrack;
        final IDrawableAnimated progress;
        AssemblyCategory(IGuiHelper helper) {
            net.minecraft.util.ResourceLocation texture = AssemblyStationGui.TEXTURE;
            this.background = helper.createDrawable(texture, 0, 0, 204, 150);
            this.slot = helper.createDrawable(texture, 204, 75, 20, 20);
            this.resultSlot = helper.createDrawable(texture, 215, 144, 34, 34);
            this.icon = helper.createDrawableIngredient(Manufacturing.own("assembly_station"));
            this.progressTrack = helper.createDrawable(texture, 204, 96, 52, 9);
            this.progress = helper.createAnimatedDrawable(helper.createDrawable(texture, 206, 230, 50, 7),
                    newearth.AssemblyStationTile.processingTime(), IDrawableAnimated.StartDirection.LEFT, false);
        }
        @Override public String getUid() { return "newearth.assembly_station"; }
        @Override public String getTitle() { return Manufacturing.own("assembly_station").getDisplayName(); }
        @Override public String getModName() { return "NewEarth"; }
        @Override public IDrawable getBackground() { return background; }
        @Override public IDrawable getIcon() { return icon; }
        @Override public void drawExtras(Minecraft mc) {
            for (int[] pos : newearth.AssemblyStationContainer.INPUT_POS)
                slot.draw(mc, pos[0] - 2, pos[1] - 2);
            int[] output = newearth.AssemblyStationContainer.OUTPUT_POS;
            resultSlot.draw(mc, output[0] - 9, output[1] - 9);
            progressTrack.draw(mc, 100, 91);
            net.minecraft.client.renderer.GlStateManager.color(0F, 1F, 0F, 1F);
            progress.draw(mc, 101, 92);
            net.minecraft.client.renderer.GlStateManager.color(1F, 1F, 1F, 1F);
        }
        @Override public void setRecipe(IRecipeLayout layout, AssemblyWrapper wrapper, IIngredients ingredients) {
            for (int i = 0; i < newearth.AssemblyStationTile.INPUT_SLOTS; i++) {
                int[] pos = newearth.AssemblyStationContainer.INPUT_POS[i];
                layout.getItemStacks().init(i, true, pos[0] - 1, pos[1] - 1);
            }
            int[] output = newearth.AssemblyStationContainer.OUTPUT_POS;
            layout.getItemStacks().init(10, false, output[0] - 1, output[1] - 1);
            layout.getItemStacks().set(ingredients);
        }
    }

    /** Wrapper for disassembly station recipes (1 rocket -> 9 parts). */
    private static final class DisassemblyWrapper implements IRecipeWrapper {
        final ItemStack input;
        final List<ItemStack> outputs;
        DisassemblyWrapper(ItemStack input, List<ItemStack> outputs) {
            this.input = input; this.outputs = outputs;
        }
        @Override public void getIngredients(IIngredients ingredients) {
            ingredients.setInput(ItemStack.class, input);
            ingredients.setOutputs(ItemStack.class, outputs);
        }
    }

    /** JEI category for the disassembly station (1 input + 9 outputs). */
    private static final class DisassemblyCategory implements IRecipeCategory<DisassemblyWrapper> {
        final IDrawable background, slot, icon;
        DisassemblyCategory(IGuiHelper helper) {
            this.background = helper.createDrawable(AssemblyStationGui.TEXTURE, 0, 0, 204, 150);
            this.slot = helper.createDrawable(AssemblyStationGui.TEXTURE, 204, 75, 20, 20);
            this.icon = helper.createDrawableIngredient(Manufacturing.own("disassembly_station"));
        }
        @Override public String getUid() { return "newearth.disassembly_station"; }
        @Override public String getTitle() { return Manufacturing.own("disassembly_station").getDisplayName(); }
        @Override public String getModName() { return "NewEarth"; }
        @Override public IDrawable getBackground() { return background; }
        @Override public IDrawable getIcon() { return icon; }
        @Override public void drawExtras(Minecraft mc) {
            int[] rocket = newearth.DisassemblyStationContainer.ROCKET_POS;
            slot.draw(mc, rocket[0] - 2, rocket[1] - 2);
            for (int[] pos : newearth.DisassemblyStationContainer.PART_POS)
                slot.draw(mc, pos[0] - 2, pos[1] - 2);
        }
        @Override public void setRecipe(IRecipeLayout layout, DisassemblyWrapper wrapper, IIngredients ingredients) {
            int[] rocket = newearth.DisassemblyStationContainer.ROCKET_POS;
            layout.getItemStacks().init(0, true, rocket[0] - 1, rocket[1] - 1);
            int[][] parts = newearth.DisassemblyStationContainer.PART_POS;
            for (int i = 0; i < parts.length; i++)
                layout.getItemStacks().init(1 + i, false, parts[i][0] - 1, parts[i][1] - 1);
            layout.getItemStacks().set(ingredients);
        }
    }
}
