package newearth;

import net.minecraft.launchwrapper.IClassTransformer;
import org.objectweb.asm.*;
import org.objectweb.asm.tree.*;

/** Lets the GS gas extractor and liquid collector try oil before their own handling. */
public final class OilTransformer implements IClassTransformer, Opcodes {
    private static final String HOOK = "newearth/OilPump";
    private static final String ITEM = "galaxyspace.systems.SolarSystem.planets.overworld.items.tools.ItemGasExtractor";
    private static final String TILE = "galaxyspace.systems.SolarSystem.planets.overworld.tile.TileEntityLiquidExtractor";
    private static final String USE = "(Lnet/minecraft/world/World;Lnet/minecraft/entity/player/EntityPlayer;Lnet/minecraft/util/EnumHand;)Lnet/minecraft/util/ActionResult;";

    @Override public byte[] transform(String name, String transformedName, byte[] bytes) {
        boolean item = ITEM.equals(transformedName), tile = TILE.equals(transformedName);
        if (bytes == null || !(item || tile)) return bytes;
        ClassNode node = new ClassNode(); new ClassReader(bytes).accept(node, 0);
        int changes = 0;
        for (MethodNode method : node.methods) {
            InsnList hook = new InsnList(); LabelNode original = new LabelNode();
            if (item && method.desc.equals(USE) && (method.name.equals("onItemRightClick") || method.name.equals("func_77659_a"))) {
                for (int local = 1; local <= 3; local++) hook.add(new VarInsnNode(ALOAD, local));
                hook.add(new MethodInsnNode(INVOKESTATIC, HOOK, "use", USE, false));
                hook.add(new InsnNode(DUP)); hook.add(new JumpInsnNode(IFNULL, original)); hook.add(new InsnNode(ARETURN));
                hook.add(original);
                hook.add(new FrameNode(F_SAME1, 0, null, 1, new Object[] {"net/minecraft/util/ActionResult"}));
                hook.add(new InsnNode(POP));
            } else if (tile && method.name.equals("smeltItem") && method.desc.equals("(I)V")) {
                hook.add(new VarInsnNode(ALOAD, 0));
                hook.add(new MethodInsnNode(INVOKESTATIC, HOOK, "pumpPool", "(L" + TILE.replace('.', '/') + ";)Z", false));
                hook.add(new JumpInsnNode(IFEQ, original)); hook.add(new InsnNode(RETURN));
                hook.add(original); hook.add(new FrameNode(F_SAME, 0, null, 0, null));
            } else continue;
            method.instructions.insert(hook); changes++;
        }
        if (changes != 1) throw new IllegalStateException("GS collector changed: " + transformedName);
        ClassWriter writer = new ClassWriter(ClassWriter.COMPUTE_MAXS); node.accept(writer); return writer.toByteArray();
    }
}
