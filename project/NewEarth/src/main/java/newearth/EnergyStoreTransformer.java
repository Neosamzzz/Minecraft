package newearth;

import net.minecraft.launchwrapper.IClassTransformer;
import org.objectweb.asm.*;
import org.objectweb.asm.tree.*;

/** Connects GC and GS energy stores to EnergyStores. */
public final class EnergyStoreTransformer implements IClassTransformer, Opcodes {
    private static final String HOOK = "newearth/EnergyStores", CHARGE = "newearth$charge";
    private static final String TILES = "micdoodle8/mods/galacticraft/core/energy/tile/";
    private static final String MODULE = "micdoodle8.mods.galacticraft.core.tile.TileEntityEnergyStorageModule";
    private static final String MODERN = "galaxyspace.systems.SolarSystem.planets.overworld.tile.TileEntityModernStorageModule";
    private static final String SOURCE = "micdoodle8.mods.galacticraft.core.energy.tile.TileBaseUniversalElectricalSource";
    private static final String EMITTER = SOURCE + "$ForgeEmitter";

    @Override public byte[] transform(String name, String transformedName, byte[] bytes) {
        boolean store = MODULE.equals(transformedName) || MODERN.equals(transformedName);
        boolean source = SOURCE.equals(transformedName), emitter = EMITTER.equals(transformedName);
        if (bytes == null || !(store || source || emitter)) return bytes;
        ClassNode node = new ClassNode(); new ClassReader(bytes).accept(node, 0);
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
        ClassWriter writer = new ClassWriter(ClassWriter.COMPUTE_MAXS); node.accept(writer); return writer.toByteArray();
    }
}
