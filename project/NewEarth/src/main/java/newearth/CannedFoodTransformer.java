package newearth;

import net.minecraft.launchwrapper.IClassTransformer;
import org.objectweb.asm.*;
import org.objectweb.asm.tree.*;

/** Passes the hunger and saturation of GC and EP cans through CannedFood. */
public final class CannedFoodTransformer implements IClassTransformer, Opcodes {
    private static final String GC = "micdoodle8.mods.galacticraft.core.items.ItemFood";
    private static final String EP = "com.mjr.extraplanets.items.ItemCannedFood";
    private static final String STACK = "(Lnet/minecraft/item/ItemStack;)";

    @Override public byte[] transform(String name, String transformedName, byte[] bytes) {
        boolean gc = GC.equals(transformedName);
        if (bytes == null || !(gc || EP.equals(transformedName))) return bytes;
        ClassNode node = new ClassNode(); new ClassReader(bytes).accept(node, 0);
        int changes = 0;
        for (MethodNode method : node.methods) {
            boolean heal = method.desc.equals(STACK + "I") && (method.name.equals("getHealAmount") || method.name.equals("func_150905_g"));
            boolean saturation = method.desc.equals(STACK + "F") && (method.name.equals("getSaturationModifier") || method.name.equals("func_150906_h"));
            if (!heal && !saturation) continue;
            String type = heal ? "I" : "F";
            for (AbstractInsnNode step : method.instructions.toArray()) {
                if (step.getOpcode() != (heal ? IRETURN : FRETURN)) continue;
                InsnList hook = new InsnList();
                hook.add(new VarInsnNode(ALOAD, 1));
                hook.add(new MethodInsnNode(INVOKESTATIC, "newearth/CannedFood", gc ? "vegetable" : "fish",
                        "(" + type + "Lnet/minecraft/item/ItemStack;)" + type, false));
                method.instructions.insertBefore(step, hook);
            }
            changes++;
        }
        if (changes != 2) throw new IllegalStateException("Canned food changed: " + transformedName);
        ClassWriter writer = new ClassWriter(ClassWriter.COMPUTE_MAXS); node.accept(writer); return writer.toByteArray();
    }
}
