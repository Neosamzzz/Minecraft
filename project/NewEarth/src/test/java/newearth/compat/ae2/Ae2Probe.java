package newearth.compat.ae2;

import net.minecraft.init.Items;
import net.minecraft.item.ItemStack;

import java.nio.file.*;
import java.io.*;
import java.util.*;
import java.util.zip.*;
import net.minecraftforge.common.config.Configuration;
import net.minecraftforge.common.config.Property;
import org.objectweb.asm.*;
import org.objectweb.asm.tree.*;
import org.objectweb.asm.tree.analysis.*;

/** Configuration merging and pinned UEL bytecode regression; no game or save is opened. */
public final class Ae2Probe {
    private enum Feature { CHANNELS, PROCESSORS, CRAFTING_TOASTS }
    private static int checks;
    private static void check(boolean value, String label) {
        if (!value) throw new AssertionError(label); checks++;
    }
    public static void main(String[] args) throws Exception {
        net.minecraft.launchwrapper.Launch.blackboard = new HashMap<>();
        net.minecraft.launchwrapper.Launch.blackboard.put("fml.deobfuscatedEnvironment", true);
        java.lang.reflect.Field home = net.minecraftforge.fml.relauncher.FMLInjectionData.class.getDeclaredField("minecraftHome");
        home.setAccessible(true); home.set(null, new File(".").getAbsoluteFile());
        Configuration config = new Configuration(new File("merge.cfg"));
        Property channels = config.get("features.networkfeatures", "Channels", true);
        Property processors = config.get("features.craftingcomponents", "Processors", false);
        Property toasts = config.get("features.craftingfeatures", "CraftingToasts", false);
        config.get("client", "showPlacementPreview", true).set(true);
        config.get("client", "SEARCH_MODE", "MANUAL_SEARCH").set("JEI_MANUAL_SEARCH");
        config.get("battery", "wirelessTerminal", 1600000).set(123456);
        config.save();
        byte[] originalConfig = Files.readAllBytes(Paths.get("merge.cfg"));
        check(!newearth.ContentTransformer.readAe2Feature(channels, true, Feature.CHANNELS), "Runtime closes channels");
        check(newearth.ContentTransformer.readAe2Feature(processors, true, Feature.PROCESSORS), "Runtime opens processors");
        check(!newearth.ContentTransformer.readAe2Feature(toasts, true, Feature.CRAFTING_TOASTS), "Runtime keeps the toast preference");
        config.save();
        check(Arrays.equals(originalConfig, Files.readAllBytes(Paths.get("merge.cfg"))),
                "Even a later AE2 save writes the same configuration values");
        Configuration reread = new Configuration(new File("merge.cfg")); reread.load();
        check(reread.get("features.networkfeatures", "Channels", false).getBoolean(), "File keeps its original channel setting");
        check(!reread.get("features.craftingcomponents", "Processors", true).getBoolean(), "File keeps its original processor setting");
        check(reread.get("client", "showPlacementPreview", false).getBoolean(), "File keeps its original preview setting");
        check(reread.get("client", "SEARCH_MODE", "").getString().equals("JEI_MANUAL_SEARCH"), "Existing user search setting preserved");
        check(reread.get("battery", "wirelessTerminal", 0).getInt() == 123456, "Existing battery settings preserved");
        Files.delete(Paths.get("merge.cfg"));
        for (int color = 0; color < 17; color++) {
            check(!Ae2Integration.retired("part", color), "Basic cable retained " + color);
            check(!Ae2Integration.retired("part", 20 + color), "Covered cable retained " + color);
            check(Ae2Integration.retired("part", 40 + color), "Smart cable retired " + color);
            check(Ae2Integration.retired("part", 60 + color), "Dense smart cable retired " + color);
            check(Ae2Integration.retired("part", 500 + color), "Dense covered cable retired " + color);
        }
        for (int meta : new int[]{220,240,260,340,341,360,380,440,480})
            check(!Ae2Integration.retired("part", meta), "Core storage and crafting part retained " + meta);
        check(Ae2Integration.retired("material",59), "Quantum wireless card retired");
        check(!Ae2Integration.retired("material",53), "Crafting card retained until replacement exists");
        check(Ae2Integration.retired("biometric_card",0), "Identity card removed from acquisition");
        check(!Ae2Integration.retired("storage_cell_1k", 0), "Basic item disk remains obtainable");
        check(!Ae2Integration.retired("fluid_storage_cell_1k", 0), "Basic fluid disk remains obtainable");
        for (String tier : new String[]{"4k", "16k", "64k"}) {
            check(Ae2Integration.retired("storage_cell_" + tier, 0), "High-capacity item disk retired: " + tier);
            check(Ae2Integration.retired("fluid_storage_cell_" + tier, 0), "High-capacity fluid disk retired: " + tier);
            check(!Ae2Integration.retired("crafting_storage_" + tier, 0), "Crafting CPU retained: " + tier);
        }
        byte[] absent = {1,2,3};
        newearth.ContentTransformer transformer = new newearth.ContentTransformer();
        check(transformer.transform("unrelated","unrelated",absent) == absent, "Optional mod absence leaves unrelated classes unchanged");
        check(transformer.transform("unrelated","unrelated",null) == null, "Absent class safe");
        String directory = System.getenv("NEWEARTH_RUNTIME_MODS");
        String explicitJar = System.getenv("NEWEARTH_AE2_JAR");
        if (directory == null && explicitJar == null) throw new AssertionError("Set NEWEARTH_AE2_JAR or NEWEARTH_RUNTIME_MODS");
        File runtimeJar = explicitJar != null ? new File(explicitJar) : Paths.get(directory,"ae2-uel-v0.56.6.jar").toFile();
        try (ZipFile jar = new ZipFile(runtimeJar)) {
            byte[] original = read(jar,"appeng/core/AEConfig.class");
            byte[] patched = transformer.transform("appeng.core.AEConfig","appeng.core.AEConfig",original);
            check(!Arrays.equals(original,patched), "Existing early feature hook patches pinned UEL");
            check(transformer.transform("appeng.core.AEConfig","appeng.core.AEConfig",patched) == patched, "Early feature hook is idempotent");
            ClassNode settings = node(patched);
            for (MethodNode method : settings.methods) if ((method.access & (Opcodes.ACC_ABSTRACT | Opcodes.ACC_NATIVE)) == 0)
                new Analyzer<BasicValue>(new BasicVerifier()).analyze(settings.name,method);
            MethodNode preview = settings.methods.stream().filter(m -> m.name.equals("showPlacementPreview") && m.desc.equals("()Z"))
                    .findFirst().get();
            check(preview.instructions.size() == 2 && preview.instructions.getFirst().getOpcode() == Opcodes.ICONST_0,
                    "Placement preview is disabled by its runtime getter");
            String itemBuilder = "appeng.bootstrap.ItemDefinitionBuilder";
            ClassNode definitions = node(transformer.transform(itemBuilder, itemBuilder,
                    read(jar, itemBuilder.replace('.', '/') + ".class")));
            MethodNode buildItem = definitions.methods.stream().filter(m -> m.name.equals("build")).findFirst().get();
            new Analyzer<BasicValue>(new BasicVerifier()).analyze(definitions.name, buildItem);
            check(Arrays.stream(buildItem.instructions.toArray()).anyMatch(i -> i instanceof MethodInsnNode
                    && ((MethodInsnNode) i).name.equals("allowAe2ItemDefinition")), "High-capacity disks filtered before registration");
            Set<String> features = new HashSet<>();
            for (FieldNode field : node(read(jar,"appeng/core/features/AEFeature.class")).fields) features.add(field.name);
            for (String feature : new String[]{"CHANNELS","P2P_TUNNEL","QUANTUM_NETWORK_BRIDGE","QUANTUM_LINKING_CARD","SPATIAL_IO",
                    "CERTUS_ORE","CHARGED_CERTUS_ORE","CERTUS_QUARTZ_WORLD_GEN","METEORITE_WORLD_GEN","SPAWN_PRESSES_IN_METEORITES","METEORITE_COMPASS",
                    "SMART_CABLES","DENSE_CABLES","PORTABLE_CELL","MATTER_CANNON","CHARGED_STAFF","ENTROPY_MANIPULATOR",
                    "COLOR_APPLICATOR","PAINT_BALLS","POWER_GEN","PANELS"}) {
                check(features.contains(feature), "Retired feature exists in pinned version: " + feature);
                check(newearth.ContentTransformer.retiredAe2Feature(feature), "Selected feature disabled: " + feature);
            }
            for (String feature : new String[]{"STORAGE_CELLS","CRAFTING_CPU","PATTERNS","ENERGY_ACCEPTOR","WIRELESS_ACCESS_TERMINAL"})
                check(!newearth.ContentTransformer.retiredAe2Feature(feature), "Essential feature retained: " + feature);
            for (String recipe : new String[]{"tools/network_tool", "network/parts/terminals", "network/parts/terminals_interface"}) {
                String originalJson = new String(read(jar,"assets/appliedenergistics2/recipes/" + recipe + ".json"),"UTF-8");
                com.google.gson.JsonObject json = new com.google.gson.JsonParser().parse(originalJson).getAsJsonObject();
                String output = json.get("result").toString();
                Ae2Integration.rewriteRecipe(json,"appliedenergistics2");
                check(!json.toString().contains("itemIlluminatedPanel") && json.toString().contains("minecraft:glass"), "Actual core recipe survives panel removal: " + recipe);
                check(json.get("result").toString().equals(output), "Core recipe output unchanged: " + recipe);
                com.google.gson.JsonObject other = new com.google.gson.JsonParser().parse(originalJson).getAsJsonObject();
                Ae2Integration.rewriteRecipe(other,"other_mod");
                check(other.toString().contains("itemIlluminatedPanel"), "Unrelated mod recipes not rewritten");
            }
            for (String name : new String[]{"network/blocks/inscribers", "network/parts/import_bus", "network/parts/import_bus_fluid",
                    "network/parts/storage_bus", "network/parts/storage_bus_fluid", "network/parts/oredict_storage_bus"}) {
                com.google.gson.JsonObject recipe = new com.google.gson.JsonParser().parse(new String(
                        read(jar, "assets/appliedenergistics2/recipes/" + name + ".json"), "UTF-8")).getAsJsonObject();
                check(recipe.toString().contains("minecraft:sticky_piston"), "Upstream recipe needs a sticky piston: " + name);
                String output = recipe.get("result").toString();
                Ae2Integration.rewriteRecipe(recipe, "appliedenergistics2");
                check(!recipe.toString().contains("sticky_piston") && recipe.toString().contains("\"minecraft:piston\""),
                        "Plain piston replaces the sticky piston: " + name);
                check(recipe.get("result").toString().equals(output), "Piston recipe output unchanged: " + name);
            }
            for (String name : new String[]{"network/blocks/controller", "misc/grindstone_crank", "tools/paintballs_lumen_pink"}) {
                com.google.gson.JsonObject recipe = new com.google.gson.JsonParser().parse(new String(
                        read(jar, "assets/appliedenergistics2/recipes/" + name + ".json"), "UTF-8")).getAsJsonObject();
                check(Ae2Integration.removedMaterialOutput(recipe, "appliedenergistics2"),
                        "Retired recipe is skipped before ingredient lookup: " + name);
            }
            for (String disk : new String[]{"storage_cell_", "fluid_storage_cell_"}) {
                for (String tier : new String[]{"1k", "4k", "16k", "64k"}) {
                    for (String suffix : new String[]{"", "_storage"}) {
                        String name = disk + tier + suffix;
                        com.google.gson.JsonObject recipe = new com.google.gson.JsonParser().parse(new String(
                                read(jar, "assets/appliedenergistics2/recipes/network/cells/" + name + ".json"), "UTF-8")).getAsJsonObject();
                        check(Ae2Integration.removedMaterialOutput(recipe, "appliedenergistics2") == !tier.equals("1k"),
                                "Only the basic disk recipe remains: " + name);
                    }
                }
            }
            com.google.gson.JsonArray constants = new com.google.gson.JsonParser().parse(new String(
                    read(jar, "assets/appliedenergistics2/recipes/_constants.json"), "UTF-8")).getAsJsonArray();
            for (com.google.gson.JsonElement constant : constants) {
                com.google.gson.JsonObject definition = constant.getAsJsonObject();
                Ae2Integration.rewriteRecipe(definition, "appliedenergistics2");
                if ("appliedenergistics2:knife".equals(definition.get("name").getAsString())) {
                    com.google.gson.JsonArray knives = definition.getAsJsonArray("ingredient");
                    check(knives.size() == 1 && "appliedenergistics2:nether_quartz_cutting_knife".equals(
                            knives.get(0).getAsJsonObject().get("item").getAsString()),
                            "Constants only resolve the registered cutting knife");
                }
            }
            Set<String> originalKeys = keys(new String(read(jar, "assets/appliedenergistics2/lang/en_us.lang"), "UTF-8"));
            Path resource = Paths.get(System.getProperty("newearth.resourceRoot"));
            String chinese = new String(Files.readAllBytes(resource.resolve("assets/appliedenergistics2/lang/zh_cn.lang")), "UTF-8");
            Set<String> translated = keys(chinese);
            for (String key : translated) {
                if (key.endsWith(".newearth.desc") || key.endsWith(".newearth.detail")) {
                    check(originalKeys.contains(key.substring(0, key.lastIndexOf(".newearth.")) + ".name"),
                            "Hover refers to an existing UEL item " + key);
                } else check(originalKeys.contains(key), "Name or GUI translation exists in UEL " + key);
            }
            for (String feature : new String[]{"INSCRIBER","PRINTED_CIRCUITS","PROCESSORS","STORAGE_MONITOR","PART_CONVERSION_MONITOR"})
                check(features.contains(feature) && !newearth.ContentTransformer.retiredAe2Feature(feature),
                        "Restored feature: " + feature);
            String[][] consumers = {
                {"network/parts/terminals", "logic"},
                {"network/parts/terminals_crafting", "calculation"},
                {"network/blocks/storage_drive", "engineering"}
            };
            for (String[] consumer : consumers) {
                com.google.gson.JsonObject recipe = new com.google.gson.JsonParser().parse(new String(read(jar,
                        "assets/appliedenergistics2/recipes/" + consumer[0] + ".json"), "UTF-8")).getAsJsonObject();
                Ae2Integration.rewriteRecipe(recipe, "appliedenergistics2");
                com.google.gson.JsonElement ingredients = recipe.has("key") ? recipe.get("key") : recipe.get("ingredients");
                check(ingredients.toString().contains("material." + consumer[1] + "_processor"),
                        "Original processor ingredient retained: " + consumer[0]);
            }
            check(!Ae2Integration.retired("part", 400) && !Ae2Integration.retired("part", 420)
                    && !Ae2Integration.retired("crafting_monitor", 0), "Three monitors remain obtainable");
            com.google.gson.JsonObject monitor = new com.google.gson.JsonParser().parse(new String(read(jar,
                    "assets/appliedenergistics2/recipes/network/parts/monitors_storage.json"), "UTF-8")).getAsJsonObject();
            Ae2Integration.rewriteRecipe(monitor, "appliedenergistics2");
            check(monitor.get("ingredients").toString().contains("material.silicon_print"), "Silicon plate has a monitor recipe");
            net.minecraft.init.Bootstrap.register();
            checkBusPorts(jar, transformer);
            checkInscriberFaces(jar, transformer);
            try (java.net.URLClassLoader upstream = new java.net.URLClassLoader(
                    new java.net.URL[]{runtimeJar.toURI().toURL()}, Ae2Probe.class.getClassLoader())) {
                checkPressingRecipes(upstream);
                checkInscriberPort(upstream);
                checkPairingPlayerSlots(upstream);
            }
            checkOreDefinitions(jar);
            checkPairingPermissions(jar,transformer);
            checkFluidHover(jar);
            checkDragSplitting(jar);
            checkReplacementRecipes(resource);
            String loader = "appeng.recipes.AERecipeLoader";
            byte[] processing = read(jar, loader.replace('.', '/') + ".class");
            byte[] disabled = transformer.transform(loader, loader, processing);
            MethodNode entry = node(disabled).methods.stream()
                    .filter(m -> m.name.equals("loadProcessingRecipes") && m.desc.equals("()Z"))
                    .findFirst().get();
            check(entry.instructions.size() == 2 && entry.instructions.getFirst().getOpcode() == Opcodes.ICONST_0
                    && entry.instructions.getLast().getOpcode() == Opcodes.IRETURN,
                    "AE2's separate processing loader cannot register removed ingredients");
            new Analyzer<BasicValue>(new BasicVerifier()).analyze(loader, entry);
            String materialType = "appeng.items.materials.ItemMaterial";
            byte[] patchedMaterials = transformer.transform(materialType, materialType, read(jar, materialType.replace('.', '/') + ".class"));
            check(transformer.transform(materialType, materialType, patchedMaterials) == patchedMaterials, "Subtype filter installed once");
            for (MethodNode method : node(patchedMaterials).methods) if (method.name.equals("createMaterial"))
                new Analyzer<BasicValue>(new BasicVerifier()).analyze(materialType, method);

            actualLocale(runtimeJar, resource);
        }
        System.out.println("AE2: " + checks + " checks passed (actual UEL v0.56.6; no game or save modified)");
    }

    private static void checkPressingRecipes(ClassLoader upstream) throws Exception {
        ItemStack gcSilicon = new ItemStack(Items.COAL, 1, 2);
        List<Object> recipes = Ae2Integration.pressingRecipes(upstream, gcSilicon, Items.STICK, true);
        check(recipes.size() == 7 && Ae2Integration.pressingRecipes(upstream, gcSilicon, Items.STICK, false).size() == 4,
                "Inscriber restores four boards and three optional processors");
        ItemStack[] inputs = {gcSilicon, new ItemStack(Items.GOLD_INGOT), new ItemStack(Items.REDSTONE),
                new ItemStack(Items.QUARTZ), new ItemStack(Items.REDSTONE), new ItemStack(Items.DIAMOND), new ItemStack(Items.REDSTONE)};
        int[] outputs = {20, 18, 22, 16, 23, 17, 24};
        Class<?> type = recipes.get(0).getClass();
        for (int i = 0; i < recipes.size(); i++) {
            Object recipe = recipes.get(i);
            List<?> middle = (List<?>) type.getMethod("getInputs").invoke(recipe);
            List<?> top = (List<?>) type.getMethod("getTopInputs").invoke(recipe);
            List<?> bottom = (List<?>) type.getMethod("getBottomInputs").invoke(recipe);
            check(middle.size() == 1 && ItemStack.areItemStacksEqual(inputs[i], (ItemStack) middle.get(0)),
                    "Inscriber middle ingredient for output " + outputs[i]);
            check(ItemStack.areItemStacksEqual(new ItemStack(Items.STICK, 1, outputs[i]),
                    (ItemStack) type.getMethod("getOutput").invoke(recipe)), "Inscriber output " + outputs[i]);
            String mode = type.getMethod("getProcessType").invoke(recipe).toString();
            if (outputs[i] < 22) {
                check(top.isEmpty() && bottom.isEmpty(), "Board pressing has no mold inputs");
                check(mode.equals("INSCRIBE"), "Board pressing preserves a stray stack in a side slot");
            } else {
                check(mode.equals("PRESS"), "Processor assembly consumes both boards");
                check(top.size() == 1 && ItemStack.areItemStacksEqual(new ItemStack(Items.STICK, 1, outputs[i - 1]),
                        (ItemStack) top.get(0)), "Processor uses its board");
                check(bottom.size() == 1 && ItemStack.areItemStacksEqual(new ItemStack(Items.STICK, 1, 20),
                        (ItemStack) bottom.get(0)), "Processor uses a silicon plate");
            }
        }
    }
    private static void checkInscriberFaces(ZipFile jar, newearth.ContentTransformer transformer) throws Exception {
        String type = "appeng.tile.misc.TileInscriber";
        byte[] patched = transformer.transform(type, type, read(jar, type.replace('.', '/') + ".class"));
        check(transformer.transform(type, type, patched) == patched, "Inscriber port is installed once");
        int faces = 0;
        for (MethodNode method : node(patched).methods) {
            if (method.name.equals("<init>")) new Analyzer<BasicValue>(new BasicVerifier()).analyze(type, method);
            if (!method.name.equals("getItemHandlerForSide")) continue;
            new Analyzer<BasicValue>(new BasicVerifier()).analyze(type, method);
            check(method.instructions.size() == 3 && ((FieldInsnNode) method.instructions.get(1)).name.equals("newearth$port"),
                    "Every inscriber face returns the same stored port");
            faces++;
        }
        check(faces == 1, "Inscriber face lookup found");
    }
    /** Mirrors how the interface tests every pattern ingredient first, then sends them one by one. */
    private static boolean pushPattern(net.minecraftforge.items.IItemHandler port, ItemStack... pattern) {
        for (ItemStack stack : pattern) if (!offer(port, stack, true).isEmpty()) return false;
        for (ItemStack stack : pattern) check(offer(port, stack, false).isEmpty(), "Accepted ingredient is delivered: " + stack);
        return true;
    }
    private static ItemStack offer(net.minecraftforge.items.IItemHandler port, ItemStack stack, boolean simulate) {
        ItemStack rest = stack.copy();
        for (int slot = 0; slot < port.getSlots() && !rest.isEmpty(); slot++) rest = port.insertItem(slot, rest, simulate);
        return rest;
    }
    private static void checkInscriberPort(ClassLoader upstream) throws Exception {
        InscriberPort.learnPlates(Ae2Integration.pressingRecipes(upstream, new ItemStack(Items.COAL, 1, 2), Items.STICK, true));
        net.minecraftforge.items.ItemStackHandler[] slots = new net.minecraftforge.items.ItemStackHandler[3];
        for (int i = 0; i < 3; i++) slots[i] = new net.minecraftforge.items.ItemStackHandler(i == 2 ? 2 : 1) {
            @Override public int getSlotLimit(int slot) { return slot == 1 ? 64 : 1; }
        };
        InscriberPort port = new InscriberPort(slots[0], slots[1], slots[2]);
        ItemStack redstone = new ItemStack(Items.REDSTONE), silicon = new ItemStack(Items.STICK, 1, 20);
        ItemStack[] boards = {new ItemStack(Items.STICK, 1, 18), new ItemStack(Items.STICK, 1, 16), new ItemStack(Items.STICK, 1, 17)};
        for (ItemStack board : boards) for (ItemStack[] pattern : new ItemStack[][]{{board, redstone, silicon}, {silicon, redstone, board}, {redstone, silicon, board}}) {
            check(pushPattern(port, pattern), "One face takes a whole processor pattern in any order");
            check(ItemStack.areItemStacksEqual(slots[0].getStackInSlot(0), board) && ItemStack.areItemStacksEqual(slots[1].getStackInSlot(0), silicon)
                    && ItemStack.areItemStacksEqual(slots[2].getStackInSlot(0), redstone), "Ingredients reach their own slots");
            for (ItemStack[] next : new ItemStack[][]{pattern, {boards[0], redstone, silicon}, {new ItemStack(Items.GOLD_INGOT)}})
                check(!pushPattern(port, next), "A loaded inscriber refuses the next pattern as a whole");
            for (int slot = 0; slot < 4; slot++) check(port.extractItem(slot, 64, false).isEmpty(), "Ingredients stay inside");
            for (net.minecraftforge.items.ItemStackHandler slot : slots) slot.setStackInSlot(0, ItemStack.EMPTY);
        }
        check(pushPattern(port, new ItemStack(Items.GOLD_INGOT)) && slots[2].getStackInSlot(0).getItem() == Items.GOLD_INGOT,
                "Board pressing uses the middle slot");
        check(!pushPattern(port, boards[0], redstone, silicon) && slots[0].getStackInSlot(0).isEmpty(),
                "Nothing is sent while a board is being pressed");
        slots[2].setStackInSlot(0, ItemStack.EMPTY);
        slots[2].setStackInSlot(1, boards[0].copy());
        check(ItemStack.areItemStacksEqual(port.extractItem(3, 64, false), boards[0]), "Any face hands out the product");
        check(offer(port, boards[0], false).isEmpty() && !offer(port, boards[1], true).isEmpty() && slots[1].getStackInSlot(0).isEmpty(),
                "Boards never spill into the silicon slot");
    }
    private static void checkBusPorts(ZipFile jar, newearth.ContentTransformer transformer) throws Exception {
        for (String target : Arrays.asList("appeng.parts.automation.PartSharedItemBus",
                "appeng.parts.automation.PartImportBus", "appeng.parts.automation.PartExportBus",
                "appeng.fluids.parts.PartFluidImportBus", "appeng.fluids.parts.PartFluidExportBus")) {
            byte[] original = read(jar, target.replace('.', '/') + ".class");
            byte[] result = transformer.transform(target, target, original.clone());
            check(Arrays.equals(original, result), "Keep native AE2 bus behavior: " + target);
            boolean items = target.endsWith("PartSharedItemBus");
            if (!items && !target.startsWith("appeng.fluids.")) continue;
            MethodNode work = node(result).methods.stream()
                    .filter(m -> m.name.equals(items ? "getHandler" : "doBusWork")).findFirst().get();
            List<String> lookups = new ArrayList<>();
            for (AbstractInsnNode instruction : work.instructions.toArray()) {
                if (!(instruction instanceof MethodInsnNode)) continue;
                MethodInsnNode call = (MethodInsnNode) instruction;
                if (!call.name.equals("getAdaptor") && !call.name.equals("hasCapability")
                        && !call.name.equals("getCapability")) continue;
                // In the pinned UEL jar func_176734_d is EnumFacing.getOpposite().
                AbstractInsnNode face = call.getPrevious();
                check(face instanceof MethodInsnNode && ((MethodInsnNode) face).name.equals("func_176734_d"),
                        "Lookup uses the machine face touching the bus: " + target);
                lookups.add(call.name);
            }
            check(lookups.equals(items ? Collections.singletonList("getAdaptor") : Arrays.asList("hasCapability", "getCapability")),
                    "Only native face lookups are used: " + target);
        }
    }

    private static void checkOreDefinitions(ZipFile jar) throws Exception {
        ClassNode blocks = node(read(jar,"appeng/core/api/definitions/ApiBlocks.class"));
        Map<String,Set<String>> guards = new HashMap<>(); String current = null;
        for (MethodNode method : blocks.methods) if (method.name.equals("<init>"))
            for (AbstractInsnNode instruction : method.instructions.toArray()) {
                if (instruction instanceof LdcInsnNode && ((LdcInsnNode)instruction).cst instanceof String) {
                    current = (String)((LdcInsnNode)instruction).cst;
                    if (current.equals("quartz_ore") || current.equals("charged_quartz_ore")) guards.put(current,new HashSet<>());
                }
                if (instruction instanceof FieldInsnNode && guards.containsKey(current)) {
                    FieldInsnNode field = (FieldInsnNode)instruction;
                    if (field.owner.equals("appeng/core/features/AEFeature")) guards.get(current).add(field.name);
                }
            }
        check(guards.containsKey("quartz_ore") && guards.get("quartz_ore").contains("CERTUS_ORE"), "Actual quartz ore definition is guarded by the disabled registration feature");
        check(guards.containsKey("charged_quartz_ore") && guards.get("charged_quartz_ore").contains("CHARGED_CERTUS_ORE"), "Actual charged ore definition is guarded before block/item registration");
    }
    private static void checkPairingPermissions(ZipFile jar, newearth.ContentTransformer transformer) throws Exception {
        String type = "appeng.tile.misc.TileSecurityStation";
        byte[] original = read(jar,type.replace('.','/')+".class");
        byte[] patched = transformer.transform(type,type,original);
        check(!Arrays.equals(original,patched), "Actual permission provider disabled");
        check(transformer.transform(type,type,patched) == patched, "Permission hook is idempotent");
        ClassNode after = node(patched); boolean found = false;
        for (MethodNode method : after.methods) {
            if ((method.access & (Opcodes.ACC_ABSTRACT|Opcodes.ACC_NATIVE)) == 0)
                new Analyzer<BasicValue>(new BasicVerifier()).analyze(after.name,method);
            if (method.name.equals("isSecurityEnabled")) {
                found = true; check(method.instructions.size()==2 && method.instructions.getFirst().getOpcode()==Opcodes.ICONST_0,"Pairing station cannot enable player permission enforcement");
            }
        }
        check(found,"Expected permission-provider method found");
        check(after.methods.stream().anyMatch(m->m.name.equals("getSecurityKey")),"Wireless binding identifier retained");
        boolean cacheUsesProvider = false;
        for (MethodNode method : node(read(jar,"appeng/me/cache/SecurityCache.class")).methods)
            if (method.name.equals("isAvailable")) for (AbstractInsnNode i : method.instructions.toArray())
                if (i instanceof MethodInsnNode && ((MethodInsnNode)i).name.equals("isSecurityEnabled")) cacheUsesProvider=true;
        check(cacheUsesProvider,"Actual security grid consults the disabled provider");
    }
    private static void checkPairingPlayerSlots(ClassLoader upstream) throws Exception {
        net.minecraft.inventory.Container container = new net.minecraft.inventory.Container() {
            @Override public boolean canInteractWith(net.minecraft.entity.player.EntityPlayer player) { return true; }
        };
        String prefix = "appeng.container.slot.";
        Class<?> handler = net.minecraftforge.items.IItemHandler.class;
        net.minecraftforge.items.IItemHandler player = new net.minecraftforge.items.ItemStackHandler(36);
        for (int index = 0; index < 36; index++) {
            String type = index < 9 ? "SlotPlayerHotBar" : "SlotPlayerInv";
            Class<?> slot = Class.forName(prefix + type, true, upstream);
            container.inventorySlots.add((net.minecraft.inventory.Slot) slot.getConstructor(handler, int.class, int.class, int.class)
                    .newInstance(player, index, 0, 0));
        }
        Class<?> restricted = Class.forName(prefix + "SlotRestrictedInput", true, upstream);
        Class<?> placeable = Class.forName(prefix + "SlotRestrictedInput$PlacableItemType", true, upstream);
        net.minecraftforge.items.IItemHandler encoder = new net.minecraftforge.items.ItemStackHandler(2);
        net.minecraft.inventory.Slot input = (net.minecraft.inventory.Slot) restricted
                .getConstructor(placeable, handler, int.class, int.class, int.class, net.minecraft.entity.player.InventoryPlayer.class)
                .newInstance(placeable.getField("ENCODABLE_ITEM").get(null), encoder, 0, 0, 0, null);
        net.minecraft.inventory.Slot output = (net.minecraft.inventory.Slot) Class.forName(prefix + "SlotOutput", true, upstream)
                .getConstructor(handler, int.class, int.class, int.class, int.class).newInstance(encoder, 1, 0, 0, -1);
        container.inventorySlots.add(input);
        container.inventorySlots.add(output);
        new GuiWirelessPairing(container);
        for (int index = 0; index < 36; index++) {
            net.minecraft.inventory.Slot slot = container.inventorySlots.get(index);
            check(slot.xPos == 8 + index % 9 * 18 && slot.yPos == (index < 9 ? 142 : 84 + (index / 9 - 1) * 18),
                    "Actual AE2 player slot lands on the matching inventory tile: " + index);
        }
        check(input.xPos == 53 && output.xPos == 107, "Pairing input and output remain in the encoder area");
    }

    private static void checkFluidHover(ZipFile jar) throws IOException {
        String prefix = "appeng/fluids/client/gui/";
        String[][] screens = {
                {"GuiFluidIO", "fluid_filter"},
                {"GuiFluidStorageBus", "fluid_filter"},
                {"GuiFluidInterface", "fluid_stock_config"}
        };
        for (String[] screen : screens) {
            ClassNode gui = node(read(jar, prefix + screen[0] + ".class"));
            check(Ae2Client.supportsGuiHints(gui.name.replace('/', '.')), "Actual fluid GUI exposes standard upgrade hover: " + screen[0]);
            check(Ae2Client.fluidSlotHint(screen[0], true, false).equals("newearth.ae2.slot." + screen[1]),
                    "Fluid setting widget has an action hint: " + screen[0]);
        }
        check("newearth.ae2.slot.fluid_stock_tank".equals(Ae2Client.fluidSlotHint("GuiFluidInterface", false, true)),
                "The interface's tank and configuration widget have different hints");
        ClassNode base = node(read(jar, "appeng/client/gui/AEBaseGui.class"));
        check(base.methods.stream().anyMatch(m -> m.name.equals("getGuiSlots") && m.desc.equals("()Ljava/util/List;")),
                "Actual AE2 GUI exposes its custom fluid widgets");
    }
    /** AE2 reads a private vanilla field while a held stack is dragged across slots; Java rejects it without our access rule. */
    private static void checkDragSplitting(ZipFile jar) throws Exception {
        String owner = "net/minecraft/client/gui/inventory/GuiContainer", field = "field_146987_F";
        check(node(read(jar, "appeng/client/gui/AEBaseGui.class")).methods.stream()
                .flatMap(m -> Arrays.stream(m.instructions.toArray()))
                .anyMatch(i -> i instanceof FieldInsnNode && ((FieldInsnNode) i).name.equals(field)),
                "Actual AE2 GUI still reads the drag splitting limit");
        ClassWriter gui = new ClassWriter(0);
        gui.visit(Opcodes.V1_8, Opcodes.ACC_PUBLIC, owner, null, "java/lang/Object", null);
        gui.visitField(Opcodes.ACC_PRIVATE, field, "I", null, null).visitEnd();
        gui.visitEnd();
        String name = owner.replace('/', '.');
        net.minecraft.launchwrapper.IClassTransformer rules =
                new net.minecraftforge.fml.common.asm.transformers.AccessTransformer("META-INF/newearth_at.cfg") { };
        FieldNode opened = node(rules.transform(name, name, gui.toByteArray())).fields.get(0);
        check((opened.access & Opcodes.ACC_PUBLIC) != 0 && (opened.access & Opcodes.ACC_PRIVATE) == 0,
                "Dragging a stack across AE2 slots may read the splitting limit");
    }
    private static void checkReplacementRecipes(Path resources) throws Exception {
        for (String name : new String[]{"certus_crystal","fluix_crystal","logic_processor","calculation_processor","engineering_processor"}) {
            check(!Files.exists(resources.resolve("assets/newearth/recipes/ae2_"+name+".json")), "Obsolete material recipe removed: "+name);
        }
    }
    private static void actualLocale(File ae2, Path resources) throws Exception {
        net.minecraft.client.resources.data.MetadataSerializer serializer = new net.minecraft.client.resources.data.MetadataSerializer();
        serializer.registerMetadataSectionType(new net.minecraft.client.resources.data.PackMetadataSectionSerializer(),
                net.minecraft.client.resources.data.PackMetadataSection.class);
        net.minecraft.client.resources.IResourcePack upstream = new net.minecraft.client.resources.FileResourcePack(ae2);
        net.minecraft.client.resources.data.PackMetadataSection metadata = upstream.getPackMetadata(serializer,"pack");
        if (metadata == null || metadata.getPackFormat() < 3) upstream = new net.minecraft.client.resources.LegacyV2Adapter(upstream);
        net.minecraft.client.resources.SimpleReloadableResourceManager manager = new net.minecraft.client.resources.SimpleReloadableResourceManager(serializer);
        manager.reloadResources(Arrays.asList(upstream,new net.minecraft.client.resources.FolderResourcePack(resources.toFile())));
        net.minecraft.client.resources.Locale locale = new net.minecraft.client.resources.Locale();
        locale.loadLocaleDataFiles(manager,Arrays.asList("en_us","zh_cn"));
        Properties expected = new Properties();
        try (Reader reader = Files.newBufferedReader(resources.resolve("assets/appliedenergistics2/lang/zh_cn.lang"),java.nio.charset.StandardCharsets.UTF_8)) { expected.load(reader); }
        for (String key : expected.stringPropertyNames())
            check(locale.formatMessage(key,new Object[0]).equals(expected.getProperty(key)), "Actual Minecraft Locale loads AE2 override: " + key);
        Set<String> ae2Keys = new HashSet<>(expected.stringPropertyNames());
        try (ZipFile jar = new ZipFile(ae2)) {
            Properties upstreamChinese = new Properties();
            upstreamChinese.load(new StringReader(new String(read(jar, "assets/appliedenergistics2/lang/zh_cn.lang"), "UTF-8")));
            for (String key : upstreamChinese.stringPropertyNames()) {
                if (key.matches("item\\.appliedenergistics2\\.multi_part\\..*(formation|annihilation)_plane\\.name")
                        || key.matches("gui\\.appliedenergistics2\\.(Fluid)?FormationPlane")) {
                    check(locale.formatMessage(key, new Object[0]).equals(upstreamChinese.getProperty(key)),
                            "Formation and annihilation panels keep their upstream wording: " + key);
                }
            }
            for (String language : Arrays.asList("en_us", "zh_cn")) {
                ae2Keys.addAll(keys(new String(read(jar, "assets/appliedenergistics2/lang/" + language + ".lang"), "UTF-8")));
            }
        }
        try (java.util.stream.Stream<String> lines = Files.lines(resources.resolve("assets/newearth/lang/zh_cn.lang"))) {
            lines.filter(line -> line.startsWith("newearth.ae2.") && line.contains("="))
                    .map(line -> line.substring(0, line.indexOf('='))).forEach(ae2Keys::add);
        }
        for (String key : ae2Keys)
            check(locale.formatMessage(key, new Object[0]).indexOf(0x4e0d) < 0,
                    "Merged Chinese AE2 text contains no disallowed wording: " + key);
    }
    private static Set<String> keys(String text) {
        Set<String> keys = new HashSet<>();
        for (String line : text.split("\\r?\\n")) if (!line.startsWith("#") && !line.startsWith("//") && line.contains("=")) {
            String key = line.substring(0,line.indexOf('='));
            check(keys.add(key), "No duplicate localization key " + key);
        }
        return keys;
    }
    private static byte[] read(ZipFile jar, String path) throws IOException {
        try (InputStream input = jar.getInputStream(jar.getEntry(path))) { return com.google.common.io.ByteStreams.toByteArray(input); }
    }
    private static ClassNode node(byte[] bytes) { ClassNode node = new ClassNode(); new ClassReader(bytes).accept(node,0); return node; }
}
