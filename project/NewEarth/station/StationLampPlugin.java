package newearth.preview;

import java.util.Map;
import net.minecraft.launchwrapper.IClassTransformer;
import net.minecraftforge.fml.relauncher.IFMLLoadingPlugin;
import org.apache.logging.log4j.LogManager;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.tree.AbstractInsnNode;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.FieldInsnNode;
import org.objectweb.asm.tree.MethodInsnNode;
import org.objectweb.asm.tree.MethodNode;
import org.objectweb.asm.tree.VarInsnNode;

/** Only the optional preview jar registers this hook. Leave GC's tile tick,
 * redstone, removal, NBT and wrench handling in place. */
@IFMLLoadingPlugin.Name("NewEarthStationLamp")
@IFMLLoadingPlugin.MCVersion("1.12.2")
@IFMLLoadingPlugin.SortingIndex(1001)
@IFMLLoadingPlugin.TransformerExclusions("newearth.preview.StationLampPlugin")
public final class StationLampPlugin implements IFMLLoadingPlugin, IClassTransformer {
    private static final String LAMP = "micdoodle8.mods.galacticraft.core.tile.TileEntityArclamp";
    private static final String HOOK = "newearth/preview/StationServices";

    public String[] getASMTransformerClass() {
        return Boolean.getBoolean("newearth.station") ? new String[]{getClass().getName()} : new String[0];
    }
    public String getModContainerClass() { return null; }
    public String getSetupClass() { return null; }
    public void injectData(Map<String, Object> data) { }
    public String getAccessTransformerClass() { return null; }

    @Override
    public byte[] transform(String name, String mapped, byte[] bytes) {
        if (bytes == null || !LAMP.equals(mapped)) return bytes;
        ClassNode node = new ClassNode();
        new ClassReader(bytes).accept(node, 0);
        int ticks = 0, warm = 0, bright = 0, differences = 0;
        for (MethodNode method : node.methods) {
            boolean tick = (method.name.equals("update") || method.name.equals("func_73660_a"))
                    && method.desc.equals("()V");
            boolean light = method.name.equals("lightArea") && method.desc.equals("()V");
            boolean dark = method.name.equals("setDarkerAir");
            if (!tick && !light && !dark) continue;
            for (AbstractInsnNode insn : method.instructions.toArray()) {
                if (insn.getOpcode() != Opcodes.INVOKEVIRTUAL) continue;
                MethodInsnNode call = (MethodInsnNode) insn;
                if (tick && call.owner.equals(node.name) && call.name.equals("lightArea") && call.desc.equals("()V")) {
                    method.instructions.set(call, new MethodInsnNode(Opcodes.INVOKESTATIC, HOOK,
                            "requestLight", "(L" + node.name + ";)V", false));
                    ticks++;
                } else if (light && call.owner.equals("java/util/HashSet") && call.name.equals("removeAll")
                        && call.desc.equals("(Ljava/util/Collection;)Z")) {
                    method.instructions.insertBefore(call, new VarInsnNode(Opcodes.ALOAD, 0));
                    method.instructions.set(call, new MethodInsnNode(Opcodes.INVOKESTATIC, HOOK,
                            "removeLit", "(Ljava/util/Set;Ljava/util/Collection;L" + node.name + ";)Z", false));
                    method.maxStack++;
                    differences++;
                } else if ((light || dark) && call.owner.equals("net/minecraft/block/Block")
                        && (call.name.equals("getDefaultState") || call.name.equals("func_176223_P"))
                        && call.desc.equals("()Lnet/minecraft/block/state/IBlockState;")
                        && call.getPrevious() instanceof FieldInsnNode) {
                    FieldInsnNode source = (FieldInsnNode) call.getPrevious();
                    // Never intercept the two ordinary vacuum states.
                    if (!source.owner.equals("micdoodle8/mods/galacticraft/core/GCBlocks")
                            || !source.name.equals(light ? "brightBreatheableAir" : "breatheableAir")) continue;
                    method.instructions.insertBefore(call, new VarInsnNode(Opcodes.ALOAD, 0));
                    method.instructions.set(call, new MethodInsnNode(Opcodes.INVOKESTATIC, HOOK,
                            "lampAir", "(Lnet/minecraft/block/Block;L" + node.name
                                    + ";)Lnet/minecraft/block/state/IBlockState;", false));
                    method.maxStack++;
                    if (light) bright++; else warm++;
                }
            }
        }
        // A different GC implementation is free to keep its own scheduling.
        if (ticks != 1 || warm != 1 || bright != 1 || differences != 1) {
            LogManager.getLogger("stationvisit").warn("Unrecognised GC arc lamp, retaining standard lighting and climate sweep");
            return bytes;
        }
        ClassWriter writer = new ClassWriter(0);
        node.accept(writer);
        return writer.toByteArray();
    }
}
