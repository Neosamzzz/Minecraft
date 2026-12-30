package newearth;

import net.minecraft.launchwrapper.IClassTransformer;
import org.objectweb.asm.*;
import org.objectweb.asm.tree.*;

/** Applies NewEarth's changes to GC, GS and EP power equipment. */
public final class EnergyStoreTransformer implements IClassTransformer, Opcodes {
    private static final String HOOK = "newearth/EnergyStores", CHARGE = "newearth$charge";
    private static final String TILES = "micdoodle8/mods/galacticraft/core/energy/tile/";
    private static final String MODULE = "micdoodle8.mods.galacticraft.core.tile.TileEntityEnergyStorageModule";
    private static final String MODERN = "galaxyspace.systems.SolarSystem.planets.overworld.tile.TileEntityModernStorageModule";
    private static final String SOURCE = "micdoodle8.mods.galacticraft.core.energy.tile.TileBaseUniversalElectricalSource";
    private static final String EMITTER = SOURCE + "$ForgeEmitter";
    private static final String EP_SOLAR = "com.mjr.extraplanets.tileEntities.machines.TileEntitySolar";
    private static final String GS_RECIPES = "galaxyspace.systems.SolarSystem.planets.overworld.recipes.CraftingRecipesOverworld";
    private static final String SYNTHESIZER = "micdoodle8.mods.galacticraft.planets.mars.tile.TileEntityMethaneSynthesizer";

    @Override public byte[] transform(String name, String transformedName, byte[] bytes) {
        boolean store = MODULE.equals(transformedName) || MODERN.equals(transformedName);
        boolean source = SOURCE.equals(transformedName), emitter = EMITTER.equals(transformedName);
        boolean solar = EP_SOLAR.equals(transformedName), fuels = GS_RECIPES.equals(transformedName), methane = SYNTHESIZER.equals(transformedName);
        if (bytes == null || !(store || source || emitter || solar || fuels || methane)) return bytes;
        ClassNode node = new ClassNode(); new ClassReader(bytes).accept(node, 0);
        if (solar) {
            scaleSolarGeneration(node);
            restoreSolarTier(node);
            aimSolarShading(node);
        } else if (fuels) {
            burnMoreHydrogen(node);
            burnLiquidMethaneFaster(node);
        } else if (methane) {
            requireFullHydrogen(node);
        } else {
            patchStorage(node, transformedName, store, source, emitter);
            if (MODERN.equals(transformedName)) raiseModernTier(node);
        }
        ClassWriter writer = new ClassWriter(ClassWriter.COMPUTE_MAXS); node.accept(writer); return writer.toByteArray();
    }

    private static void restoreSolarTier(ClassNode node) {
        for (MethodNode method : node.methods) {
            if (!method.desc.equals("()V") || !(method.name.equals("update") || method.name.equals("func_73660_a"))) continue;
            for (AbstractInsnNode step : method.instructions.toArray()) {
                if (!(step instanceof MethodInsnNode)) continue;
                MethodInsnNode call = (MethodInsnNode) step;
                if (!call.desc.equals("()I") || !(call.name.equals("getBlockMetadata") || call.name.equals("func_145832_p"))) continue;
                // EP's NBT constructor defaults to ultimate and only restores the ultimate tier in update.
                InsnList hook = new InsnList();
                hook.add(new InsnNode(DUP));
                hook.add(new VarInsnNode(ALOAD, 0));
                hook.add(new InsnNode(SWAP));
                hook.add(new MethodInsnNode(INVOKESTATIC, HOOK, "restoreSolarTier", "(L" + TILES + "EnergyStorageTile;I)V", false));
                method.instructions.insert(step, hook);
                return;
            }
        }
        throw new IllegalStateException("ExtraPlanets solar tier restoration changed");
    }

    private static void scaleSolarGeneration(ClassNode node) {
        for (MethodNode method : node.methods) {
            if (!method.name.equals("getGenerate") || !method.desc.equals("()I")) continue;
            for (AbstractInsnNode step : method.instructions.toArray()) {
                if (step.getOpcode() != IRETURN) continue;
                InsnList hook = new InsnList();
                hook.add(new VarInsnNode(ALOAD, 0));
                hook.add(new MethodInsnNode(INVOKEVIRTUAL, node.name, "getTierGC", "()I", false));
                hook.add(new MethodInsnNode(INVOKESTATIC, HOOK, "scaleSolarGeneration", "(II)I", false));
                method.instructions.insertBefore(step, hook);
            }
            return;
        }
        throw new IllegalStateException("ExtraPlanets solar generation method changed");
    }

    /** EP multiplied by 180/pi where it meant to divide, so the ultimate panel looked for shade in random directions. */
    private static void aimSolarShading(ClassNode node) {
        int changes = 0;
        for (MethodNode method : node.methods) for (AbstractInsnNode step : method.instructions.toArray()) {
            if (step.getOpcode() != DMUL || !(step.getPrevious() instanceof LdcInsnNode)
                    || !((LdcInsnNode) step.getPrevious()).cst.equals(180D / Math.PI)) continue;
            method.instructions.set(step, new InsnNode(DDIV)); changes++;
        }
        if (changes != 2) throw new IllegalStateException("ExtraPlanets solar shading changed");
    }

    /** Electrolysed water used to return 4.4 times the power spent. At 18 mB instead of 3 the loop runs at a loss. */
    private static void burnMoreHydrogen(ClassNode node) {
        int changes = 0;
        for (MethodNode method : node.methods) {
            Object fluid = null;
            for (AbstractInsnNode step : method.instructions.toArray()) {
                if (step instanceof LdcInsnNode && ((LdcInsnNode) step).cst instanceof String) fluid = ((LdcInsnNode) step).cst;
                else if (step instanceof FieldInsnNode) fluid = null;
                if (!(step instanceof MethodInsnNode) || !((MethodInsnNode) step).name.equals("registerNewFuel")) continue;
                if ("hydrogen".equals(fluid) && ((MethodInsnNode) step).owner.endsWith("/TileEntityGasGenerator") && step.getPrevious().getOpcode() == ICONST_3) {
                    method.instructions.set(step.getPrevious(), new IntInsnNode(BIPUSH, 18)); changes++;
                }
                fluid = null;
            }
        }
        if (changes != 1) throw new IllegalStateException("GalaxySpace hydrogen fuel changed");
    }

    /** Methane made from electrolysed water and liquefied used to return about 5 times the power spent. */
    private static void burnLiquidMethaneFaster(ClassNode node) {
        int changes = 0;
        for (MethodNode method : node.methods) for (AbstractInsnNode step : method.instructions.toArray()) {
            if (!(step instanceof FieldInsnNode) || !((FieldInsnNode) step).name.equals("fluidLiquidMethane")) continue;
            AbstractInsnNode ticks = step.getNext(), call = ticks.getNext().getNext();
            if (!(ticks instanceof IntInsnNode) || ((IntInsnNode) ticks).operand != 50 || !(call instanceof MethodInsnNode)
                    || !((MethodInsnNode) call).name.equals("registerNewFuel") || !((MethodInsnNode) call).owner.endsWith("/TileEntityFuelGenerator")) continue;
            ((IntInsnNode) ticks).operand = 8; changes++;
        }
        if (changes != 1) throw new IllegalStateException("GalaxySpace liquid methane fuel changed");
    }

    /** A batch takes 16 mB, but GC started it with any hydrogen at all and charged only what was there. */
    private static void requireFullHydrogen(ClassNode node) {
        for (MethodNode method : node.methods) {
            if (!method.name.equals("canProcess") || !method.desc.equals("()Z")) continue;
            for (AbstractInsnNode step : method.instructions.toArray()) {
                if (step.getOpcode() != IFLE || !(step.getPrevious() instanceof FieldInsnNode) || !((FieldInsnNode) step.getPrevious()).name.equals("amount")) continue;
                method.instructions.insertBefore(step, new IntInsnNode(BIPUSH, 16));
                ((JumpInsnNode) step).setOpcode(IF_ICMPLT);
                return;
            }
        }
        throw new IllegalStateException("Galacticraft methane synthesizer changed");
    }

    /** GS leaves its largest store at tier 1. Capacity and output still follow the original tier number. */
    private static void raiseModernTier(ClassNode node) {
        int changes = 0;
        for (MethodNode method : node.methods) for (AbstractInsnNode step : method.instructions.toArray()) {
            if (!(step instanceof MethodInsnNode) || !((MethodInsnNode) step).name.equals("setTierGC") || step.getPrevious().getOpcode() != ILOAD) continue;
            method.instructions.set(step.getPrevious(), new InsnNode(ICONST_2)); changes++;
        }
        if (changes != 1) throw new IllegalStateException("GalaxySpace modern storage tier changed");
    }

    private static void patchStorage(ClassNode node, String transformedName, boolean store, boolean source, boolean emitter) {
        int changes = 0;
        for (MethodNode method : node.methods) for (AbstractInsnNode step : method.instructions.toArray()) {
            if (store && method.desc.equals("()V") && (method.name.equals("update") || method.name.equals("func_73660_a")) && step.getOpcode() == RETURN) {
                InsnList hook = new InsnList();
                hook.add(new VarInsnNode(ALOAD, 0));
                hook.add(new VarInsnNode(ALOAD, 0));
                hook.add(new VarInsnNode(ALOAD, 0));
                hook.add(new FieldInsnNode(GETFIELD, node.name, CHARGE, "F"));
                hook.add(new MethodInsnNode(INVOKESTATIC, HOOK, "track", "(L" + TILES + "EnergyStorageTile;F)F", false));
                hook.add(new FieldInsnNode(PUTFIELD, node.name, CHARGE, "F"));
                method.instructions.insertBefore(step, hook); changes++;
            }
            if (!(step instanceof MethodInsnNode)) continue;
            MethodInsnNode call = (MethodInsnNode) step;
            if (source && method.name.equals("produce") && method.desc.equals("(Z)F") && call.name.equals("produce") && call.owner.endsWith("/IElectricityNetwork")) {
                method.instructions.set(call, new MethodInsnNode(INVOKESTATIC, HOOK, "supply", "(L" + call.owner + ";" + call.desc.substring(1), false)); changes++;
            }
            if (method.name.equals("extractEnergy") && call.name.equals("extractEnergyGC") && call.owner.equals(TILES + "EnergyStorage")
                    && method.desc.equals(emitter ? "(IZ)I" : "(Lnet/minecraft/util/EnumFacing;IZ)I")) {
                method.instructions.set(call, new MethodInsnNode(INVOKESTATIC, HOOK, "pull", "(L" + call.owner + ";" + call.desc.substring(1), false)); changes++;
            }
        }
        if (changes != (source ? 2 : 1)) throw new IllegalStateException("Energy storage changed: " + transformedName);
        if (store) node.fields.add(new FieldNode(ACC_PRIVATE | ACC_SYNTHETIC, CHARGE, "F", null, null));
    }
}
