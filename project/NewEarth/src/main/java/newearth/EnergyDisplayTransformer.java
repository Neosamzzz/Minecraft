package newearth;

import net.minecraft.launchwrapper.IClassTransformer;
import org.objectweb.asm.*;
import org.objectweb.asm.tree.*;

/** Rewrites the energy text of GC, GS, EP and AE2 to FE. */
public final class EnergyDisplayTransformer implements IClassTransformer, Opcodes {
    private static final String HOOK = "newearth/EnergyUnits", UNITS = "appeng/api/config/PowerUnits", UNIT = "L" + UNITS + ";";
    private static final String EP_COST = "1,000,000 gJ or 625,000 RF";

    @Override public byte[] transform(String name, String transformedName, byte[] bytes) {
        if (bytes == null) return null;
        int expected;
        switch (transformedName) {
            case "micdoodle8.mods.galacticraft.core.energy.EnergyDisplayHelper":
            case "galaxyspace.systems.SolarSystem.planets.overworld.blocks.machines.BlockPanelController":
            case "galaxyspace.systems.SolarSystem.planets.overworld.blocks.machines.BlockSolarWindPanel":
            case "com.mjr.extraplanets.tileEntities.machines.TileEntityBasicDecontaminationUnit":
            case "appeng.util.Platform":
                expected = 1; break;
            case "appeng.items.tools.powered.powersink.AEBasePoweredItem":
            case "appeng.block.AEBaseItemBlockChargeable":
                expected = 2; break;
            default: return bytes;
        }
        ClassNode node = new ClassNode(); new ClassReader(bytes).accept(node, 0);
        int changes = 0;
        for (MethodNode method : node.methods) {
            if (method.name.equals("getEnergyDisplayRF")) changes += format(method);
            else if (method.name.equals("formatPowerLong")) changes += label(method);
            else if (method.name.equals("addCheckedInformation")) changes += itemCharge(method);
            else changes += text(method);
        }
        // Forge strips client-only tooltip methods before this transformer on dedicated servers.
        if (changes == 0 && net.minecraftforge.fml.relauncher.FMLLaunchHandler.side()
                == net.minecraftforge.fml.relauncher.Side.SERVER) return bytes;
        if (changes != expected) throw new IllegalStateException("Energy text changed: " + transformedName);
        ClassWriter writer = new ClassWriter(ClassWriter.COMPUTE_MAXS); node.accept(writer); return writer.toByteArray();
    }

    private static int format(MethodNode method) {
        method.instructions.clear(); method.tryCatchBlocks.clear(); method.localVariables = null;
        method.instructions.add(new VarInsnNode(FLOAD, 0));
        method.instructions.add(new MethodInsnNode(INVOKESTATIC, HOOK, "format", "(F)Ljava/lang/String;", false));
        method.instructions.add(new InsnNode(ARETURN));
        return 1;
    }

    /** "append(int gJ).append(" gJ/t")" in GS, and the power message of the EP decontamination unit. */
    private static int text(MethodNode method) {
        int changes = 0;
        for (AbstractInsnNode step : method.instructions.toArray()) {
            if (!(step instanceof LdcInsnNode) || !(((LdcInsnNode) step).cst instanceof String)) continue;
            LdcInsnNode text = (LdcInsnNode) step;
            String value = (String) text.cst;
            if (value.contains(EP_COST)) { text.cst = value.replace(EP_COST, "625,000 FE"); changes++; }
            if (!value.equals(" gJ/t") || !(step.getPrevious() instanceof MethodInsnNode)) continue;
            MethodInsnNode append = (MethodInsnNode) step.getPrevious();
            if (!append.name.equals("append") || !append.desc.startsWith("(I)")) continue;
            method.instructions.insertBefore(append, new MethodInsnNode(INVOKESTATIC, HOOK, "fromJoules", "(I)I", false));
            text.cst = " FE/t"; changes++;
        }
        return changes;
    }

    private static int label(MethodNode method) {
        int changes = 0;
        for (AbstractInsnNode step : method.instructions.toArray()) {
            if (!(step instanceof MethodInsnNode)) continue;
            MethodInsnNode call = (MethodInsnNode) step;
            if (!call.owner.equals(UNITS) || !call.name.equals("name")) continue;
            method.instructions.insert(call, new MethodInsnNode(INVOKESTATIC, HOOK, "label", "(Ljava/lang/String;)Ljava/lang/String;", false));
            changes++;
        }
        return changes;
    }

    /** AE2 item tooltips always print AE: convert the first number and name the converted unit. The second is a percentage. */
    private static int itemCharge(MethodNode method) {
        int changes = 0;
        boolean converted = false;
        for (AbstractInsnNode step : method.instructions.toArray()) {
            if (!converted && step instanceof MethodInsnNode && ((MethodInsnNode) step).owner.equals("java/lang/Double")
                    && ((MethodInsnNode) step).name.equals("valueOf") && step.getPrevious().getOpcode() == DLOAD) {
                AbstractInsnNode value = step.getPrevious();
                method.instructions.insertBefore(value, new FieldInsnNode(GETSTATIC, UNITS, "AE", UNIT));
                method.instructions.insertBefore(value, new FieldInsnNode(GETSTATIC, UNITS, "RF", UNIT));
                method.instructions.insert(value, new MethodInsnNode(INVOKEVIRTUAL, UNITS, "convertTo", "(" + UNIT + "D)D", false));
                converted = true; changes++;
            } else if (step.getOpcode() == GETSTATIC && ((FieldInsnNode) step).owner.equals(UNITS) && ((FieldInsnNode) step).name.equals("AE")) {
                ((FieldInsnNode) step).name = "RF"; changes++;
            }
        }
        return changes;
    }
}
