package newearth.client;

import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.zip.ZipFile;
import net.minecraft.util.EnumFacing;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Vec3d;
import newearth.InventoryTweaksTransformer;
import org.objectweb.asm.*;
import org.objectweb.asm.tree.*;
import org.objectweb.asm.tree.analysis.*;

public final class DrawerAutoRefillProbe {
    private static int checks;
    private static void check(boolean result, String message) {
        if (!result) throw new AssertionError(message);
        checks++;
    }
    private static void iconCulling() {
        // A south-facing drawer at the origin: its front is the z = 1 plane, or z = 0.5 at half depth.
        BlockPos drawer = BlockPos.ORIGIN;
        EnumFacing south = EnumFacing.SOUTH;
        check(DrawerIconCulling.inFront(new Vec3d(3, 2, 4), drawer, south, .5), "Viewer in front");
        check(!DrawerIconCulling.inFront(new Vec3d(.5, .5, -5), drawer, south, .5), "Viewer behind");
        check(!DrawerIconCulling.inFront(new Vec3d(5, .5, .7), drawer, south, .5), "Viewer beside a full drawer");
        check(DrawerIconCulling.inFront(new Vec3d(5, .5, .7), drawer, south, 0), "Viewer beside a half drawer");
        for (EnumFacing facing : EnumFacing.HORIZONTALS) {
            Vec3d eye = new Vec3d(.5, 1.6, .5).add(new Vec3d(facing.getDirectionVec()).scale(8));
            check(DrawerIconCulling.inFront(eye, drawer, facing, .5), "Front " + facing);
            check(!DrawerIconCulling.inFront(eye, drawer, facing.getOpposite(), .5), "Back " + facing);
            check(DrawerIconCulling.clear(eye, drawer, facing, .5, at -> false), "Open room " + facing);
            BlockPos wall = drawer.offset(facing, 4);
            check(!DrawerIconCulling.clear(eye, drawer, facing, .5,
                    at -> facing.getAxis() == EnumFacing.Axis.X ? at.getX() == wall.getX() : at.getZ() == wall.getZ()),
                    "Solid wall " + facing);
        }
        Vec3d upstairs = new Vec3d(2.5, 6.6, 6.5), room = new Vec3d(2.5, 1.6, 6.5);
        check(!DrawerIconCulling.clear(upstairs, drawer, south, .5, at -> at.getY() == 4), "Floor hides the storage room");
        check(DrawerIconCulling.clear(room, drawer, south, .5, at -> at.getY() == 4 || at.getY() == -1 || at.getZ() == 0),
                "Neighbouring drawers and the ceiling do not hide the front");
        check(DrawerIconCulling.clear(new Vec3d(12.5, 1.6, 1.3), drawer, south, .5, at -> at.getZ() == 0),
                "Grazing view along a drawer wall");
        check(DrawerIconCulling.clear(room, drawer, south, .5, at -> at.getZ() == 3 && at.getX() <= 0),
                "A front half behind a pillar stays visible");
        check(!DrawerIconCulling.clear(room, drawer, south, .5, at -> at.equals(new BlockPos(0, 0, 1))),
                "A block against the front hides it");
    }
    public static void main(String[] args) throws Exception {
        iconCulling();
        Object player = new Object(), world = new Object();
        DrawerAutoRefill.PendingDeposit pending = new DrawerAutoRefill.PendingDeposit();
        check(!pending.consume(27, "minecraft:stone", 0, true), "Ordinary depletion refills");
        pending.record(player, world, 0, "minecraft:stone", 0, 0);
        pending.observe(player, world, 0, "minecraft:stone", 0, 1_000_000L);
        check(!pending.consume(27, "minecraft:stone", 0, false), "Partial deposits do not suppress a refill");
        pending.observe(player, world, 0, null, 0, 2_000_000_000L);
        check(pending.consume(27, "minecraft:stone", 0, true), "Delayed server empty-slot update suppresses deposit refill");
        check(!pending.consume(27, "minecraft:stone", 0, true), "Suppression is consumed once");
        pending.record(player, world, 4, "minecraft:wool", 3, 0);
        check(!pending.consume(31, "minecraft:wool", 4, true), "Other metadata remains unaffected");
        check(!pending.consume(30, "minecraft:wool", 3, true), "Other slot remains unaffected");
        check(pending.consume(31, "minecraft:wool", 3, true), "Selected hotbar slot and metadata match");
        for (int scenario = 0; scenario < 7; scenario++) {
            pending.record(player, world, 0, "minecraft:stone", 0, 0);
            switch (scenario) {
                case 0: pending.clear(); break; // Other interaction or GUI.
                case 1: pending.observe(new Object(), world, 0, null, 0, 1); break;
                case 2: pending.observe(player, new Object(), 0, null, 0, 1); break;
                case 3: pending.observe(player, world, 1, null, 0, 1); break;
                case 4: pending.observe(player, world, 0, "minecraft:dirt", 0, 1); break;
                case 5: pending.observe(player, world, 0, "minecraft:stone", 1, 1); break;
                case 6: pending.observe(player, world, 0, null, 0, 5_000_000_001L); break;
            }
            check(!pending.consume(27, "minecraft:stone", 0, true), "Context reset " + scenario);
        }
        String mods = System.getenv("NEWEARTH_RUNTIME_MODS");
        if (mods == null) {
            System.out.println("Drawer auto-refill: " + checks + " state checks passed; set NEWEARTH_RUNTIME_MODS for installed binary checks");
            return;
        }
        byte[] input = null;
        Path inventoryJar = null;
        try (java.util.stream.Stream<Path> files = Files.list(Paths.get(mods))) {
            for (Path file : (Iterable<Path>) files.filter(p -> p.toString().endsWith(".jar"))::iterator) {
                try (ZipFile jar = new ZipFile(file.toFile())) {
                    java.util.zip.ZipEntry entry = jar.getEntry("invtweaks/InvTweaksHandlerAutoRefill.class");
                    if (entry != null) {
                        check(input == null, "Only one Inventory Tweaks is installed");
                        inventoryJar = file;
                        try (java.io.InputStream stream = jar.getInputStream(entry)) {
                            java.io.ByteArrayOutputStream out = new java.io.ByteArrayOutputStream();
                            byte[] buffer = new byte[8192]; int count;
                            while ((count = stream.read(buffer)) != -1) out.write(buffer, 0, count);
                            input = out.toByteArray();
                        }
                    }
                }
            }
        }
        check(input != null, "Installed Inventory Tweaks class found");
        InventoryTweaksTransformer transformer = new InventoryTweaksTransformer();
        check(transformer.transform("unrelated", "unrelated", input) == input, "Other classes unchanged");
        check(transformer.transform("invtweaks.InvTweaksHandlerAutoRefill", "invtweaks.InvTweaksHandlerAutoRefill", null) == null,
                "Missing optional mod is harmless");
        byte[] output = transformer.transform("invtweaks.InvTweaksHandlerAutoRefill", "invtweaks.InvTweaksHandlerAutoRefill", input);
        check(output != input, "Installed class is patched");
        check(transformer.transform("invtweaks.InvTweaksHandlerAutoRefill", "invtweaks.InvTweaksHandlerAutoRefill", output) == output,
                "Repeated transformation does not duplicate the guard");
        ClassNode node = new ClassNode(); new ClassReader(output).accept(node, ClassReader.EXPAND_FRAMES);
        int guards = 0;
        int swaps = 0;
        for (MethodNode method : node.methods) {
            if ((method.access & (Opcodes.ACC_ABSTRACT | Opcodes.ACC_NATIVE)) == 0)
                new Analyzer<BasicValue>(new BasicVerifier()).analyze(node.name, method);
            for (AbstractInsnNode instruction : method.instructions.toArray())
                if (instruction instanceof MethodInsnNode) {
                    MethodInsnNode call = (MethodInsnNode) instruction;
                    if (call.owner.equals("newearth/client/DrawerAutoRefill") && call.name.equals("refillSelectedStack")) {
                        swaps++;
                        check(method.name.equals("autoRefillSlot") && call.desc.equals("(IIZ)Z"),
                                "Atomic swap runs in the dispatcher");
                        JumpInsnNode handled = (JumpInsnNode) call.getNext();
                        AbstractInsnNode exit = handled.label.getNext();
                        while (exit.getOpcode() < 0) exit = exit.getNext();
                        check(handled.getOpcode() == Opcodes.IFNE && exit.getOpcode() == Opcodes.RETURN,
                                "Handled refill skips creating and queuing the legacy task");
                    }
                    if (call.owner.equals("newearth/client/DrawerAutoRefill") && call.name.equals("suppress")) {
                        guards++;
                        check(method.name.equals("autoRefillSlot"), "Guard precedes refill scheduling only");
                    }
                }
        }
        check(guards == 1, "Exactly one suppression guard installed");
        check(swaps == 1, "Actual Inventory Tweaks dispatcher receives exactly one atomic swap hook");
        // Load and execute the actual patched class with a true guard, without creating a game or inventory.
        ClassWriter hook = new ClassWriter(0);
        hook.visit(Opcodes.V1_8, Opcodes.ACC_PUBLIC, "newearth/client/DrawerAutoRefill", null, "java/lang/Object", null);
        MethodVisitor stub = hook.visitMethod(Opcodes.ACC_PUBLIC | Opcodes.ACC_STATIC, "suppress", "(ILjava/lang/String;I)Z", null, null);
        stub.visitCode(); stub.visitInsn(Opcodes.ICONST_1); stub.visitInsn(Opcodes.IRETURN); stub.visitMaxs(1, 3); stub.visitEnd();
        hook.visitEnd();
        final byte[] guardClass = hook.toByteArray(), targetClass = output;
        try (java.net.URLClassLoader loader = new java.net.URLClassLoader(new java.net.URL[] {inventoryJar.toUri().toURL()},
                DrawerAutoRefillProbe.class.getClassLoader()) {
            @Override protected Class<?> loadClass(String name, boolean resolve) throws ClassNotFoundException {
                if (name.equals("newearth.client.DrawerAutoRefill") || name.startsWith("invtweaks.")) {
                    Class<?> type = findLoadedClass(name);
                    if (type == null) {
                        byte[] bytes = name.startsWith("newearth.") ? guardClass : targetClass;
                        if (name.startsWith("invtweaks.") && !name.equals("invtweaks.InvTweaksHandlerAutoRefill")) {
                            try (java.io.InputStream stream = findResource(name.replace('.', '/') + ".class").openStream()) {
                                java.io.ByteArrayOutputStream out = new java.io.ByteArrayOutputStream();
                                byte[] buffer = new byte[8192]; int count;
                                while ((count = stream.read(buffer)) != -1) out.write(buffer, 0, count);
                                bytes = out.toByteArray();
                            } catch (java.io.IOException error) { throw new ClassNotFoundException(name, error); }
                        }
                        type = defineClass(name, bytes, 0, bytes.length);
                    }
                    if (resolve) resolveClass(type);
                    return type;
                }
                return super.loadClass(name, resolve);
            }
        }) {
            Class<?> type = loader.loadClass("invtweaks.InvTweaksHandlerAutoRefill");
            java.lang.reflect.Field unsafe = sun.misc.Unsafe.class.getDeclaredField("theUnsafe");
            unsafe.setAccessible(true);
            Object instance = ((sun.misc.Unsafe) unsafe.get(null)).allocateInstance(type);
            type.getMethod("autoRefillSlot", int.class, String.class, int.class).invoke(instance, 27, "minecraft:stone", 0);
            check(true, "Actual patched class verifies and returns before inventory access or deferred task creation");
        }
        System.out.println("Drawer auto-refill compatibility: " + checks + " checks passed (no game or save modified)");
    }
}
