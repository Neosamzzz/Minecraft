package newearth;

import java.io.*;
import java.util.jar.*;
import net.minecraft.init.Items;
import net.minecraft.item.ItemStack;
import org.objectweb.asm.*;
import org.objectweb.asm.tree.*;

/** Runs the patched food methods of GC and the installed GC/EP jars and reads every can. */
final class CannedFoodProbe {
    private static final String GC = "micdoodle8.mods.galacticraft.core.items.ItemFood";
    private static final String EP = "com.mjr.extraplanets.items.ItemCannedFood";
    private static int checks;
    private static void check(boolean value, String label) { if (!value) throw new AssertionError(label); checks++; }

    static int run() throws Exception {
        try (InputStream in = CannedFoodProbe.class.getResourceAsStream("/" + GC.replace('.', '/') + ".class")) { vegetables(read(in)); }
        String directory = System.getenv("NEWEARTH_RUNTIME_MODS");
        File[] jars = directory == null ? null : new File(directory).listFiles((folder, name) -> name.endsWith(".jar"));
        if (jars == null) { System.out.println("Installed canned food checks skipped; set NEWEARTH_RUNTIME_MODS"); return checks; }
        int found = 0;
        for (File file : jars) try (JarFile jar = new JarFile(file)) {
            for (String name : new String[] {GC, EP}) {
                JarEntry entry = jar.getJarEntry(name.replace('.', '/') + ".class");
                if (entry == null) continue;
                found++;
                try (InputStream in = jar.getInputStream(entry)) { if (name.equals(GC)) vegetables(read(in)); else fish(read(in)); }
            }
        }
        check(found == 2, "Both installed food classes are found: " + found);
        return checks;
    }

    private static void vegetables(byte[] bytes) throws Exception {
        verify(GC, bytes, new int[] {8, 6, 4, 10, 2, 4, 2, 4, 14, 8}, new float[] {.3F, .6F, .3F, .6F, .1F, .8F, .3F, .6F, 1, .6F});
    }
    private static void fish(byte[] bytes) throws Exception {
        verify(EP, bytes, new int[] {16, 10, 12, 12}, new float[] {.8F, .6F, .8F, .6F});
    }

    private static void verify(String name, byte[] bytes, int[] heal, float[] saturation) throws Exception {
        check(new CannedFoodTransformer().transform("other", "other", bytes) == bytes, "Other classes pass through untouched");
        ClassNode source = new ClassNode(), copy = new ClassNode();
        new ClassReader(new CannedFoodTransformer().transform(name, name, bytes)).accept(source, 0);
        // Installed jars use SRG names and need their whole mod to load, so only the two methods are run.
        copy.visit(Opcodes.V1_8, Opcodes.ACC_PUBLIC, "newearth/Can", null, "java/lang/Object", null);
        for (MethodNode method : source.methods) {
            boolean amount = method.name.equals("getHealAmount") || method.name.equals("func_150905_g");
            if (!amount && !method.name.equals("getSaturationModifier") && !method.name.equals("func_150906_h")) continue;
            method.name = amount ? "heal" : "saturation";
            method.visibleAnnotations = null;
            for (AbstractInsnNode step : method.instructions.toArray())
                if (step instanceof MethodInsnNode && ((MethodInsnNode) step).name.equals("func_77952_i")) ((MethodInsnNode) step).name = "getItemDamage";
            copy.methods.add(method);
        }
        MethodNode constructor = new MethodNode(Opcodes.ACC_PUBLIC, "<init>", "()V", null, null);
        constructor.visitVarInsn(Opcodes.ALOAD, 0);
        constructor.visitMethodInsn(Opcodes.INVOKESPECIAL, "java/lang/Object", "<init>", "()V", false);
        constructor.visitInsn(Opcodes.RETURN); constructor.visitMaxs(1, 1);
        copy.methods.add(constructor);
        ClassWriter writer = new ClassWriter(0); copy.accept(writer);
        byte[] built = writer.toByteArray();
        Class<?> type = new ClassLoader(CannedFoodProbe.class.getClassLoader()) {
            Class<?> define() { return defineClass("newearth.Can", built, 0, built.length); }
        }.define();
        Object can = type.getConstructor().newInstance();
        for (int kind = 0; kind < heal.length; kind++) {
            ItemStack stack = new ItemStack(Items.APPLE, 1, kind);
            // EP takes the can out of the hand before it reads the values.
            if (name.equals(EP)) stack.shrink(1);
            check((Integer) type.getMethod("heal", ItemStack.class).invoke(can, stack) == heal[kind], name + " hunger " + kind);
            check((Float) type.getMethod("saturation", ItemStack.class).invoke(can, stack) == saturation[kind], name + " saturation " + kind);
        }
    }

    private static byte[] read(InputStream in) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream(); byte[] part = new byte[8192];
        for (int n; (n = in.read(part)) != -1;) out.write(part, 0, n);
        return out.toByteArray();
    }
}
