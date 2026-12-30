package newearth;

import java.io.*;
import java.util.*;
import java.util.jar.*;
import micdoodle8.mods.galacticraft.core.energy.EnergyConfigHandler;
import micdoodle8.mods.galacticraft.core.energy.grid.EnergyNetwork;
import micdoodle8.mods.galacticraft.core.energy.tile.*;
import micdoodle8.mods.galacticraft.core.tile.*;
import net.minecraft.init.Blocks;
import net.minecraft.item.ItemStack;
import net.minecraft.tileentity.TileEntity;
import net.minecraft.util.*;
import net.minecraft.util.math.BlockPos;
import net.minecraft.world.chunk.Chunk;
import net.minecraftforge.energy.*;
import org.objectweb.asm.*;
import org.objectweb.asm.tree.*;
import org.objectweb.asm.tree.analysis.*;

/** Runs patched GC energy stores on real GC networks, then checks the installed GC and GS classes. */
public final class EnergyStoreProbe {
    private static final String TILE = "micdoodle8.mods.galacticraft.core.energy.tile.";
    private static final List<String> TARGETS = Arrays.asList(TILE + "TileBaseUniversalElectricalSource", TILE + "TileBaseUniversalElectricalSource$ForgeEmitter",
            "micdoodle8.mods.galacticraft.core.tile.TileEntityEnergyStorageModule",
            "galaxyspace.systems.SolarSystem.planets.overworld.tile.TileEntityModernStorageModule");
    private static int checks;
    private static void check(boolean value, String label) { if (!value) throw new AssertionError(label); checks++; }

    static int run() throws Exception {
        java.lang.reflect.Field mods = net.minecraftforge.fml.common.Loader.class.getDeclaredField("namedMods");
        mods.setAccessible(true);
        Object loaded = mods.get(net.minecraftforge.fml.common.Loader.instance());
        if (loaded == null) mods.set(net.minecraftforge.fml.common.Loader.instance(), new HashMap<>());
        try {
            // The rest of the probes keep the original classes, so the patched ones live in their own loader.
            Class<?> patched = new Patched(EnergyStoreProbe.class.getClassLoader()).loadClass(EnergyStoreProbe.class.getName());
            java.lang.reflect.Method play = patched.getDeclaredMethod("play");
            play.setAccessible(true);
            checks += (Integer) play.invoke(null);
        } finally { mods.set(net.minecraftforge.fml.common.Loader.instance(), loaded); }
        installed();
        display();
        return checks;
    }

    private static final class Patched extends ClassLoader {
        Patched(ClassLoader parent) { super(parent); }
        @Override protected Class<?> loadClass(String name, boolean resolve) throws ClassNotFoundException {
            if (!name.startsWith("newearth.") && !name.startsWith("micdoodle8.") && !name.startsWith("galaxyspace.")) return super.loadClass(name, resolve);
            synchronized (getClassLoadingLock(name)) {
                Class<?> type = findLoadedClass(name);
                if (type != null) return type;
                try (InputStream in = getParent().getResourceAsStream(name.replace('.', '/') + ".class")) {
                    if (in == null) throw new ClassNotFoundException(name);
                    byte[] bytes = new EnergyStoreTransformer().transform(name, name, read(in));
                    return defineClass(name, bytes, 0, bytes.length);
                } catch (IOException error) { throw new ClassNotFoundException(name, error); }
            }
        }
    }

    private static final class Site extends newearth.scout.ScoutProbe.EmptyWorld {
        final Map<BlockPos, TileEntity> tiles = new HashMap<>();
        final Chunk chunk = new Chunk(this, 0, 0);
        @Override public TileEntity getTileEntity(BlockPos pos) { return tiles.get(pos); }
        @Override public boolean isBlockLoaded(BlockPos pos) { return true; }
        @Override public boolean isBlockLoaded(BlockPos pos, boolean empty) { return true; }
        @Override public Chunk getChunk(int x, int z) { return chunk; }
        @Override public net.minecraft.block.state.IBlockState getBlockState(BlockPos pos) { return Blocks.AIR.getDefaultState(); }
        <T extends TileEntity> T put(T tile, int x, int z) {
            BlockPos pos = new BlockPos(x, 5, z);
            tile.setPos(pos); tile.setWorld(this); tiles.put(pos, tile);
            return tile;
        }
        /** Wires along the given x, z pairs, already joined into one network. */
        EnergyNetwork wires(int... at) {
            EnergyNetwork network = new EnergyNetwork();
            for (int i = 0; i < at.length; i += 2) {
                TileEntityAluminumWire wire = put(new TileEntityAluminumWire(2), at[i], at[i + 1]);
                network.getTransmitters().add(wire);
                wire.setNetwork(network);
            }
            network.refresh();
            return network;
        }
    }

    /** Input on the west side and output on the east, as placed facing north. */
    private static final class Cluster extends TileEntityEnergyStorageModule {
        Cluster(float energy) { super(2); storage.setEnergyStored(energy); }
        @Override public boolean isNetworkedTile() { return false; }
    }

    private static final class Load extends TileBaseUniversalElectrical {
        float need, got;
        Load(float need) { super("load"); this.need = need; inventory = NonNullList.withSize(1, ItemStack.EMPTY); }
        @Override public int[] getSlotsForFace(EnumFacing side) { return new int[0]; }
        @Override public boolean canConnect(EnumFacing side, micdoodle8.mods.galacticraft.api.transmission.NetworkType type) { return true; }
        @Override public float getRequest(EnumFacing side) { return need; }
        @Override public float receiveElectricity(EnumFacing side, float amount, int tier, boolean real) {
            float take = Math.min(need, amount);
            if (real) got += take;
            return take;
        }
    }

    private static float waiting(EnergyNetwork network) throws Exception {
        java.lang.reflect.Field field = EnergyNetwork.class.getDeclaredField("totalEnergy");
        field.setAccessible(true);
        return field.getFloat(network);
    }

    static int play() throws Exception {
        saving();
        for (boolean first : new boolean[] {true, false}) for (int stores = 1; stores <= 3; stores++)
            for (float solar : new float[] {0, 20, 500, 1500}) for (float need : new float[] {0, 100, 1000}) loop(first, stores, solar, need);
        series();
        forgeEnergy();
        modern();
        methane();
        return checks;
    }

    private static void saving() throws Exception {
        Site site = new Site();
        Cluster store = site.put(new Cluster(0), 5, 5);
        EnergyNetwork in = site.wires(4, 5);
        site.chunk.setHasEntities(false);
        store.update();
        site.chunk.setModified(false);
        store.update();
        check(!site.chunk.needsSaving(true), "An idle store does not keep its chunk busy");
        TileEntity solar = new TileEntityAluminumWire(1);
        for (int tick = 0; tick < 100; tick++) {
            EnergyNetwork.tickCount++;
            in.produce(200, true, 1, solar);
            in.tickEnd();
            store.update();
        }
        check(store.getEnergyStoredGC() == 20000 && site.chunk.needsSaving(true), "Charging is saved");
        site.chunk.setModified(false);
        Load machine = site.put(new Load(100), 6, 5);
        store.update(); store.update();
        check(machine.got == 200 && site.chunk.needsSaving(true), "Discharging is saved");
    }

    /** Every store, one source and one machine share a single network. */
    private static void loop(boolean solarFirst, int count, float solar, float need) throws Exception {
        String label = (solarFirst ? "solar first, " : "stores first, ") + count + " stores, solar " + solar + ", need " + need;
        Site site = new Site();
        List<Cluster> stores = new ArrayList<>();
        List<Integer> path = new ArrayList<>();
        for (int i = 0; i < count; i++) {
            stores.add(site.put(new Cluster(1000000), 5, 5 + i * 2));
            path.addAll(Arrays.asList(4, 5 + i * 2, 6, 5 + i * 2, 4, 6 + i * 2, 5, 6 + i * 2, 6, 6 + i * 2));
        }
        EnergyNetwork network = site.wires(path.stream().mapToInt(Integer::intValue).toArray());
        Load machine = site.put(new Load(need), 3, 5);
        TileEntity source = new TileEntityAluminumWire(1);
        double made = 0;
        int ticks = 200;
        for (int tick = 0; tick < ticks; tick++) {
            EnergyNetwork.tickCount++;
            if (solarFirst && solar > 0) made += solar - network.produce(solar, true, 1, source);
            for (Cluster store : stores) store.update();
            if (!solarFirst && solar > 0) made += solar - network.produce(solar, true, 1, source);
            network.tickEnd();
        }
        double held = waiting(network) + machine.got;
        for (Cluster store : stores) held += store.getEnergyStoredGC();
        double before = 1000000.0 * count;
        check(Math.abs(before + made - held) < 20, label + ": nothing is lost or made, " + (before + made - held));
        check(Math.abs(made - solar * ticks) < 1, label + ": all solar power is used, " + made);
        check(machine.got >= need * (ticks - 1) - 1, label + ": the machine is fully powered, " + machine.got);
    }

    private static void series() throws Exception {
        Site site = new Site();
        Cluster from = site.put(new Cluster(1000000), 5, 5), to = site.put(new Cluster(0), 7, 5);
        EnergyNetwork between = site.wires(6, 5);
        for (int tick = 0; tick < 100; tick++) {
            EnergyNetwork.tickCount++;
            from.update(); to.update();
            between.tickEnd();
        }
        check(to.getEnergyStoredGC() == 180000 && from.getEnergyStoredGC() == 820000, "Separate wires still pass 1800 a tick from store to store");
    }

    private static void forgeEnergy() {
        Cluster store = new Site().put(new Cluster(1000000), 5, 5);
        IEnergyStorage out = store.getCapability(CapabilityEnergy.ENERGY, EnumFacing.EAST);
        int trial = out.extractEnergy(500, true);
        check(trial == 500 && store.getEnergyStoredGC() == 1000000, "A trial leaves the store alone");
        check(out.extractEnergy(500, false) == 500 && Math.abs(1000000 - store.getEnergyStoredGC() - 500 / EnergyConfigHandler.TO_RF_RATIO) < 1, "The real call takes the energy");
        float left = store.getEnergyStoredGC();
        check(store.extractEnergy(EnumFacing.EAST, 500, true) == 500 && store.getEnergyStoredGC() == left
                && store.extractEnergy(EnumFacing.EAST, 500, false) == 500 && store.getEnergyStoredGC() < left, "RF output follows the same rule");
    }

    private static void modern() {
        EnergyStorageTile store = new galaxyspace.systems.SolarSystem.planets.overworld.tile.TileEntityModernStorageModule();
        check(store.getTierGC() == 2 && store.storage.getCapacityGC() == 5500000 && store.storage.getMaxExtract() == 2000,
                "The modern store supplies tier 2 power with its old capacity and output");
    }

    /** The tanks only count amounts, so water stands in for both gases. */
    private static void methane() {
        micdoodle8.mods.galacticraft.planets.mars.tile.TileEntityMethaneSynthesizer machine = new micdoodle8.mods.galacticraft.planets.mars.tile.TileEntityMethaneSynthesizer();
        net.minecraftforge.fluids.Fluid water = net.minecraftforge.fluids.FluidRegistry.WATER;
        machine.gasTank2.fill(new net.minecraftforge.fluids.FluidStack(water, 10), true);
        machine.gasTank.fill(new net.minecraftforge.fluids.FluidStack(water, 15), true);
        check(!machine.canProcess(), "Methane waits for a full batch of hydrogen");
        machine.gasTank.fill(new net.minecraftforge.fluids.FluidStack(water, 1), true);
        check(machine.canProcess(), "16 mB of hydrogen starts a batch");
        machine.doLiquefaction();
        check(machine.gasTank.getFluidAmount() == 0 && machine.gasTank2.getFluidAmount() == 9, "A batch uses 16 mB of hydrogen");
    }

    /** The other gas fuels and EP's two shading angles, as shipped. */
    private static void generators(File[] jars) throws Exception {
        String recipes = "galaxyspace.systems.SolarSystem.planets.overworld.recipes.CraftingRecipesOverworld";
        String synthesizer = "micdoodle8.mods.galacticraft.planets.mars.tile.TileEntityMethaneSynthesizer";
        String solar = "com.mjr.extraplanets.tileEntities.machines.TileEntitySolar";
        int found = 0;
        for (File file : jars) try (JarFile jar = new JarFile(file)) {
            for (String name : Arrays.asList(recipes, solar, synthesizer)) {
                JarEntry entry = jar.getJarEntry(name.replace('.', '/') + ".class");
                if (entry == null) continue;
                found++;
                ClassNode node = new ClassNode();
                try (InputStream in = jar.getInputStream(entry)) {
                    new ClassReader(new EnergyStoreTransformer().transform(name, name, read(in))).accept(node, ClassReader.EXPAND_FRAMES);
                }
                List<Integer> drains = new ArrayList<>();
                Map<String, Integer> burns = new HashMap<>();
                int divided = 0;
                for (MethodNode method : node.methods) {
                    if ((method.access & (Opcodes.ACC_ABSTRACT | Opcodes.ACC_NATIVE)) != 0) continue;
                    new Analyzer<BasicValue>(new BasicVerifier()).analyze(node.name, method);
                    for (AbstractInsnNode step : method.instructions.toArray()) {
                        if (step.getOpcode() == Opcodes.DDIV && step.getPrevious() instanceof LdcInsnNode) divided++;
                        if (step instanceof FieldInsnNode && step.getNext() instanceof IntInsnNode && step.getNext().getNext().getNext() instanceof MethodInsnNode
                                && ((MethodInsnNode) step.getNext().getNext().getNext()).owner.endsWith("/TileEntityFuelGenerator"))
                            burns.put(((FieldInsnNode) step).name, ((IntInsnNode) step.getNext()).operand);
                        if (!(step instanceof MethodInsnNode) || !((MethodInsnNode) step).name.equals("registerNewFuel")
                                || !((MethodInsnNode) step).owner.endsWith("/TileEntityGasGenerator")) continue;
                        AbstractInsnNode drain = step.getPrevious();
                        drains.add(drain instanceof IntInsnNode ? ((IntInsnNode) drain).operand : drain.getOpcode() - Opcodes.ICONST_0);
                    }
                }
                if (name.equals(recipes)) {
                    check(drains.equals(Arrays.asList(1, 18, 3)), "Only hydrogen burns faster: " + drains);
                    check(burns.size() == 3 && burns.get("fluidLiquidMethane") == 8 && burns.get("LiquidEthaneMethane") == 20 && burns.get("HeliumHydrogen") == 50,
                            "Only liquid methane burns faster: " + burns);
                } else if (name.equals(solar)) check(divided == 2, "The ultimate panel looks for shade towards the sun");
            }
        }
        check(found == 3, "GS fuels, the EP panel and the GC synthesizer are found");
    }

    private static void installed() throws Exception {
        String directory = System.getenv("NEWEARTH_RUNTIME_MODS");
        File[] jars = directory == null ? null : new File(directory).listFiles((folder, name) -> name.endsWith(".jar"));
        if (jars == null) { System.out.println("Installed energy store checks skipped; set NEWEARTH_RUNTIME_MODS"); return; }
        int found = 0;
        for (File file : jars) try (JarFile jar = new JarFile(file)) {
            for (String name : TARGETS) {
                JarEntry entry = jar.getJarEntry(name.replace('.', '/') + ".class");
                if (entry == null) continue;
                found++;
                ClassNode node = new ClassNode();
                try (InputStream in = jar.getInputStream(entry)) {
                    new ClassReader(new EnergyStoreTransformer().transform(name, name, read(in))).accept(node, ClassReader.EXPAND_FRAMES);
                }
                int hooks = 0;
                for (MethodNode method : node.methods) {
                    if ((method.access & (Opcodes.ACC_ABSTRACT | Opcodes.ACC_NATIVE)) != 0) continue;
                    new Analyzer<BasicValue>(new BasicVerifier()).analyze(node.name, method);
                    for (AbstractInsnNode step : method.instructions.toArray())
                        if (step instanceof MethodInsnNode && ((MethodInsnNode) step).owner.equals("newearth/EnergyStores")) hooks++;
                }
                check(hooks == (name.equals(TARGETS.get(0)) ? 2 : 1), "Installed " + name + " is patched");
            }
        }
        check(found == TARGETS.size(), "Every installed energy store class is found: " + found);
        generators(jars);
    }

    /** Every installed class with energy text accepts its patch, and GC prints FE. */
    private static void display() throws Exception {
        check(EnergyUnits.format(312500).equals("312,500 FE") && EnergyUnits.fromJoules(120) == 75, "gJ readings convert to FE");
        check(EnergyUnits.label("RF").equals("FE") && EnergyUnits.label("AE").equals("AE"), "Only the RF label is renamed");
        String directory = System.getenv("NEWEARTH_RUNTIME_MODS");
        File[] jars = directory == null ? null : new File(directory).listFiles((folder, name) -> name.endsWith(".jar"));
        if (jars == null) return;
        String helper = "micdoodle8.mods.galacticraft.core.energy.EnergyDisplayHelper", machines = "galaxyspace.systems.SolarSystem.planets.overworld.blocks.machines.";
        List<String> names = Arrays.asList(helper, machines + "BlockPanelController", machines + "BlockSolarWindPanel",
                "com.mjr.extraplanets.tileEntities.machines.TileEntityBasicDecontaminationUnit", "appeng.util.Platform",
                "appeng.items.tools.powered.powersink.AEBasePoweredItem", "appeng.block.AEBaseItemBlockChargeable");
        int found = 0;
        for (File file : jars) try (JarFile jar = new JarFile(file)) {
            for (String name : names) {
                JarEntry entry = jar.getJarEntry(name.replace('.', '/') + ".class");
                if (entry == null) continue;
                found++;
                byte[] bytes;
                try (InputStream in = jar.getInputStream(entry)) { bytes = new EnergyDisplayTransformer().transform(name, name, read(in)); }
                ClassNode node = new ClassNode(); new ClassReader(bytes).accept(node, ClassReader.EXPAND_FRAMES);
                for (MethodNode method : node.methods) {
                    if ((method.access & (Opcodes.ACC_ABSTRACT | Opcodes.ACC_NATIVE)) != 0) continue;
                    new Analyzer<BasicValue>(new BasicVerifier()).analyze(node.name, method);
                    for (AbstractInsnNode step : method.instructions.toArray())
                        check(!(step instanceof LdcInsnNode) || name.equals(helper) || !String.valueOf(((LdcInsnNode) step).cst).contains("gJ"), name + " has no gJ text left");
                }
                if (!name.equals(helper)) continue;
                Class<?> type = new ClassLoader(EnergyStoreProbe.class.getClassLoader()) {
                    Class<?> define() { return defineClass(helper, bytes, 0, bytes.length); }
                }.define();
                boolean before = EnergyConfigHandler.displayEnergyUnitsRF;
                EnergyConfigHandler.displayEnergyUnitsRF = true;
                try {
                    java.lang.reflect.Method show = type.getMethod("getEnergyDisplayS", float.class);
                    check(show.invoke(null, 500000F).equals("312,500 FE") && show.invoke(null, 5500000F).equals("3,437,500 FE"), "GC shows stored power in FE");
                } finally { EnergyConfigHandler.displayEnergyUnitsRF = before; }
            }
        }
        check(found == names.size(), "Every class with energy text is found: " + found);
    }

    private static byte[] read(InputStream in) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream(); byte[] part = new byte[8192];
        for (int n; (n = in.read(part)) != -1;) out.write(part, 0, n);
        return out.toByteArray();
    }
}
