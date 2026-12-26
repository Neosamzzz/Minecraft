package newearth.server;

import net.minecraft.launchwrapper.IClassTransformer;
import org.apache.logging.log4j.LogManager;
import org.objectweb.asm.*;
import org.objectweb.asm.tree.*;

/** 断线原因写进日志之后、发给玩家之前，交给 VersionNotice 换成中文提示。 */
public final class NoticeTransformer implements IClassTransformer, Opcodes {
    private static final String DISPATCHER = "net/minecraftforge/fml/common/network/handshake/NetworkDispatcher";

    public byte[] transform(String name, String transformedName, byte[] bytes) {
        if (bytes == null || !DISPATCHER.replace('/', '.').equals(transformedName)) return bytes;
        ClassNode node = new ClassNode();
        new ClassReader(bytes).accept(node, 0);
        for (MethodNode method : node.methods) {
            if (!method.name.equals("kickWithMessage") || !method.desc.equals("(Ljava/lang/String;)V")) continue;
            for (AbstractInsnNode instruction : method.instructions.toArray()) {
                if (instruction.getOpcode() != INVOKESPECIAL) continue;
                MethodInsnNode call = (MethodInsnNode) instruction;
                if (!call.owner.equals("net/minecraft/util/text/TextComponentString") || !call.desc.equals("(Ljava/lang/String;)V")) continue;
                InsnList hook = new InsnList();
                hook.add(new VarInsnNode(ALOAD, 0));
                hook.add(new MethodInsnNode(INVOKESTATIC, "newearth/server/VersionNotice", "replace",
                        "(Ljava/lang/String;L" + DISPATCHER + ";)Ljava/lang/String;", false));
                method.instructions.insertBefore(call, hook);
                ClassWriter writer = new ClassWriter(ClassWriter.COMPUTE_MAXS);
                node.accept(writer);
                return writer.toByteArray();
            }
        }
        // 只影响提示文字，找不到位置时照常开服。
        LogManager.getLogger("NewEarth Server Pause").warn("Version notice is unavailable: kickWithMessage has changed.");
        return bytes;
    }
}
