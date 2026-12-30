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
import org.objectweb.asm.tree.FieldNode;
import org.objectweb.asm.tree.FrameNode;
import org.objectweb.asm.tree.InsnList;
import org.objectweb.asm.tree.InsnNode;
import org.objectweb.asm.tree.IntInsnNode;
import org.objectweb.asm.tree.JumpInsnNode;
import org.objectweb.asm.tree.LabelNode;
import org.objectweb.asm.tree.MethodInsnNode;
import org.objectweb.asm.tree.MethodNode;
import org.objectweb.asm.tree.VarInsnNode;

/** Registered by the tour add-on or the integrated survival package.
 * Leave GC's tile tick, redstone, removal, NBT and wrench handling in place. */
@IFMLLoadingPlugin.Name("NewEarthStationLamp")
@IFMLLoadingPlugin.MCVersion("1.12.2")
@IFMLLoadingPlugin.SortingIndex(1001)
@IFMLLoadingPlugin.TransformerExclusions("newearth.preview.StationLampPlugin")
public final class StationLampPlugin implements IFMLLoadingPlugin, IClassTransformer {
    public static final boolean SURVIVAL = StationLampPlugin.class.getResource("/META-INF/newearth-station.tsv") != null;
    private static final String LAMP = "micdoodle8.mods.galacticraft.core.tile.TileEntityArclamp";
    private static final String HOOK = "newearth/preview/StationServices";
    private static final String RENDERER = "com.dhj.actinium.render.terrain.compile.pipeline.VintageBlockRenderer";
    private static final String LOD_QUEUE =
            "com.seibel.distanthorizons.core.api.internal.chunkUpdating.ChunkUpdateQueueManager";

    public String[] getASMTransformerClass() {
        return Boolean.getBoolean("newearth.station") ? new String[]{getClass().getName()} : new String[0];
    }
    public String getModContainerClass() { return null; }
    public String getSetupClass() { return null; }
    public void injectData(Map<String, Object> data) { }
    public String getAccessTransformerClass() { return null; }

    @Override
    public byte[] transform(String name, String mapped, byte[] bytes) {
        if (bytes == null) return null;
        if ("micdoodle8.mods.galacticraft.core.dimension.WorldProviderOverworldOrbit".equals(mapped))
            return homePlanet(bytes);
        if ("micdoodle8.mods.galacticraft.core.fluid.ThreadFindSeal".equals(mapped))
            return sealBoundary(bytes);
        if ("micdoodle8.mods.galacticraft.core.fluid.OxygenPressureProtocol".equals(mapped))
            return publicAir(bytes);
        if ((SURVIVAL || Boolean.getBoolean("newearth.station.construction"))
                && "micdoodle8.mods.galacticraft.core.util.OxygenUtil".equals(mapped)) return liftAir(bytes);
        if ("net.minecraft.block.state.BlockPistonStructureHelper".equals(mapped)) return pistonPlan(bytes);
        if ("micdoodle8.mods.galacticraft.core.tile.TileEntityScreen".equals(mapped)) return screenJoins(bytes);
        if (!SURVIVAL && "net.minecraft.world.chunk.Chunk".equals(mapped)) return columnStart(bytes);
        if (!SURVIVAL && "net.minecraft.server.management.PlayerChunkMapEntry".equals(mapped)) return initialSend(bytes);
        if ("net.minecraft.client.renderer.tileentity.TileEntityRendererDispatcher".equals(mapped))
            return padPass(bytes);
        if ("micdoodle8.mods.galacticraft.core.client.render.tile.TileEntityArclampRenderer".equals(mapped))
            return lampDisplay(bytes);
        if (RENDERER.equals(mapped)) return renderMaterials(bytes);
        if ("micdoodle8.mods.galacticraft.core.tile.TileEntityTelemetry".equals(mapped)) return telemetryUnit(bytes);
        if ("micdoodle8.mods.galacticraft.core.blocks.BlockTelemetry".equals(mapped)) return telemetrySignal(bytes);
        if ("micdoodle8.mods.galacticraft.core.client.screen.GameScreenText".equals(mapped)) return telemetryPage(bytes);
        if (!SURVIVAL && LOD_QUEUE.equals(mapped)) return deferredLod(bytes);
        if (!LAMP.equals(mapped)) return bytes;
        ClassNode node = new ClassNode();
        new ClassReader(bytes).accept(node, 0);
        int ticks = 0, warm = 0, bright = 0, differences = 0;
        for (MethodNode method : node.methods) {
            if (method.name.equals("updateClient") && method.desc.equals("(Ljava/util/List;)V"))
                syncFacing(method, node.name);
            if (method.name.equals("getRawLight") && method.desc.equals(
                    "(Lnet/minecraft/util/math/BlockPos;Lnet/minecraft/world/EnumSkyBlock;)I"))
                lightIterator(method, node.name);
            boolean tick = (method.name.equals("update") || method.name.equals("func_73660_a"))
                    && method.desc.equals("()V");
            boolean light = method.name.equals("lightArea") && method.desc.equals("()V");
            boolean dark = method.name.equals("setDarkerAir");
            boolean revert = method.name.equals("revertAir") && method.desc.equals("()V");
            if (!tick && !light && !dark && !revert) continue;
            if (light) skipMissingNeighbours(method, node.name);
            for (AbstractInsnNode insn : method.instructions.toArray()) {
                if (insn.getOpcode() != Opcodes.INVOKEVIRTUAL) continue;
                MethodInsnNode call = (MethodInsnNode) insn;
                if (revert && call.owner.equals(node.name) && call.name.equals("checkLightPartA")
                        && call.desc.equals("(Lnet/minecraft/world/EnumSkyBlock;Lnet/minecraft/util/math/BlockPos;I)I")) {
                    method.instructions.set(call, new MethodInsnNode(Opcodes.INVOKESTATIC, HOOK,
                            "restoreLight", "(L" + node.name + ";" + call.desc.substring(1), false));
                } else if (tick && call.owner.equals(node.name) && call.name.equals("lightArea") && call.desc.equals("()V")) {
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

    // Hand GC the entity its unit is bound to before it reports, and let a display name its own unit.
    private static byte[] telemetryUnit(byte[] bytes) {
        ClassNode node = new ClassNode();
        new ClassReader(bytes).accept(node, 0);
        String self = "L" + node.name + ";", tile = "Lnet/minecraft/tileentity/TileEntity;";
        for (MethodNode method : node.methods) {
            InsnList head = new InsnList();
            if ((method.name.equals("update") || method.name.equals("func_73660_a")) && method.desc.equals("()V")) {
                head.add(new VarInsnNode(Opcodes.ALOAD, 0));
                head.add(new MethodInsnNode(Opcodes.INVOKESTATIC, "newearth/preview/Telemetry", "update", "(" + self + ")V", false));
            } else if (method.name.equals("getNearest") && method.desc.equals("(" + tile + ")" + self)) {
                LabelNode search = new LabelNode();
                head.add(new VarInsnNode(Opcodes.ALOAD, 0));
                head.add(new MethodInsnNode(Opcodes.INVOKESTATIC, "newearth/preview/TelemetryLink", "chosen", "(" + tile + ")" + self, false));
                head.add(new InsnNode(Opcodes.DUP));
                head.add(new JumpInsnNode(Opcodes.IFNULL, search));
                head.add(new InsnNode(Opcodes.ARETURN));
                head.add(search);
                head.add(new FrameNode(Opcodes.F_SAME1, 0, null, 1, new Object[]{node.name}));
                head.add(new InsnNode(Opcodes.POP));
            } else continue;
            method.instructions.insert(head);
            method.maxStack = Math.max(2, method.maxStack);
        }
        ClassWriter out = new ClassWriter(0);
        node.accept(out);
        return out.toByteArray();
    }

    // GC's unit has no redstone side. Forge's two questions keep the block a normal solid cube: declaring it a
    // power source outright would drop whatever is attached to it.
    private static byte[] telemetrySignal(byte[] bytes) {
        ClassNode node = new ClassNode();
        new ClassReader(bytes).accept(node, 0);
        String state = "Lnet/minecraft/block/state/IBlockState;", access = "Lnet/minecraft/world/IBlockAccess;",
                pos = "Lnet/minecraft/util/math/BlockPos;", side = "Lnet/minecraft/util/EnumFacing;",
                asked = "(" + state + access + pos + side + ")", hook = "newearth/preview/Telemetry";
        for (String name : new String[]{"getWeakPower", "func_180656_a"}) {
            MethodNode power = new MethodNode(Opcodes.ACC_PUBLIC, name, asked + "I", null, null);
            power.instructions.add(new VarInsnNode(Opcodes.ALOAD, 2));
            power.instructions.add(new VarInsnNode(Opcodes.ALOAD, 3));
            power.instructions.add(new MethodInsnNode(Opcodes.INVOKESTATIC, hook, "power", "(" + access + pos + ")I", false));
            power.instructions.add(new InsnNode(Opcodes.IRETURN));
            power.maxStack = 2;
            power.maxLocals = 5;
            node.methods.add(power);
        }
        // GC calls this for every way a block can go, before its tile does.
        String gone = "(Lnet/minecraft/world/World;" + pos + state + ")V";
        MethodNode drop = new MethodNode(Opcodes.ACC_PUBLIC, "dropEntireInventory", gone, null, null);
        drop.instructions.add(new VarInsnNode(Opcodes.ALOAD, 1));
        drop.instructions.add(new VarInsnNode(Opcodes.ALOAD, 2));
        drop.instructions.add(new MethodInsnNode(Opcodes.INVOKESTATIC, hook, "removed", "(Lnet/minecraft/world/World;" + pos + ")V", false));
        for (int i = 0; i < 4; i++) drop.instructions.add(new VarInsnNode(Opcodes.ALOAD, i));
        drop.instructions.add(new MethodInsnNode(Opcodes.INVOKESPECIAL, node.superName, "dropEntireInventory", gone, false));
        drop.instructions.add(new InsnNode(Opcodes.RETURN));
        drop.maxStack = 4;
        drop.maxLocals = 4;
        node.methods.add(drop);
        for (String name : new String[]{"canConnectRedstone", "shouldCheckWeakPower"}) {
            boolean through = name.equals("shouldCheckWeakPower");
            LabelNode other = new LabelNode();
            MethodNode ask = new MethodNode(Opcodes.ACC_PUBLIC, name, asked + "Z", null, null);
            ask.instructions.add(new VarInsnNode(Opcodes.ALOAD, 2));
            ask.instructions.add(new VarInsnNode(Opcodes.ALOAD, 3));
            ask.instructions.add(new MethodInsnNode(Opcodes.INVOKESTATIC, hook, "wired", "(" + access + pos + ")Z", false));
            ask.instructions.add(new JumpInsnNode(Opcodes.IFEQ, other));
            ask.instructions.add(new InsnNode(through ? Opcodes.ICONST_0 : Opcodes.ICONST_1));
            ask.instructions.add(new InsnNode(Opcodes.IRETURN));
            ask.instructions.add(other);
            ask.instructions.add(new FrameNode(Opcodes.F_SAME, 0, null, 0, null));
            for (int i = 0; i < 5; i++) ask.instructions.add(new VarInsnNode(Opcodes.ALOAD, i));
            ask.instructions.add(new MethodInsnNode(Opcodes.INVOKESPECIAL, node.superName, name, asked + "Z", false));
            ask.instructions.add(new InsnNode(Opcodes.IRETURN));
            ask.maxStack = 5;
            ask.maxLocals = 5;
            node.methods.add(ask);
        }
        ClassWriter out = new ClassWriter(0);
        node.accept(out);
        return out.toByteArray();
    }

    // GC's page can only draw an entity. Everything else a unit may watch is painted before it starts.
    private static byte[] telemetryPage(byte[] bytes) {
        ClassNode node = new ClassNode();
        new ClassReader(bytes).accept(node, 0);
        String manager = "Lmicdoodle8/mods/galacticraft/api/client/IScreenManager;";
        for (MethodNode method : node.methods) {
            if (!method.name.equals("render") || !method.desc.equals("(IFFF" + manager + ")V")) continue;
            LabelNode normal = new LabelNode();
            InsnList head = new InsnList();
            head.add(new VarInsnNode(Opcodes.FLOAD, 3));
            head.add(new VarInsnNode(Opcodes.FLOAD, 4));
            head.add(new VarInsnNode(Opcodes.ALOAD, 5));
            head.add(new MethodInsnNode(Opcodes.INVOKESTATIC, "newearth/preview/TelemetryLink", "page", "(FF" + manager + ")Z", false));
            head.add(new JumpInsnNode(Opcodes.IFEQ, normal));
            head.add(new InsnNode(Opcodes.RETURN));
            head.add(normal);
            head.add(new FrameNode(Opcodes.F_SAME, 0, null, 0, null));
            method.instructions.insert(head);
            method.maxStack = Math.max(3, method.maxStack);
        }
        ClassWriter out = new ClassWriter(0);
        node.accept(out);
        return out.toByteArray();
    }

    // GC tries to join a neighbouring screen in each of four directions when changing channels.
    private static byte[] screenJoins(byte[] bytes) {
        ClassNode node = new ClassNode();
        new ClassReader(bytes).accept(node, 0);
        String tile = "Lnet/minecraft/tileentity/TileEntity;";
        for (MethodNode method : node.methods) {
            if (!method.name.startsWith("canJoin") || !method.desc.equals("()Z")) continue;
            for (AbstractInsnNode n : method.instructions.toArray()) {
                if (!(n instanceof MethodInsnNode)) continue;
                MethodInsnNode call = (MethodInsnNode)n;
                if (call.name.equals("getTileEntityOnSide") && call.desc.endsWith(")" + tile))
                    method.instructions.insert(n, new MethodInsnNode(Opcodes.INVOKESTATIC, "newearth/preview/LiftBlocks",
                            "joinCandidate", "(" + tile + ")" + tile, false));
            }
        }
        ClassWriter out = new ClassWriter(0);
        node.accept(out);
        return out.toByteArray();
    }

    // Forge 1.12 has no piston event. Check the finished destruction list before any block drops.
    private static byte[] pistonPlan(byte[] bytes) {
        ClassNode node = new ClassNode();
        new ClassReader(bytes).accept(node, 0);
        // Bundled core plugin runs before Forge remaps vanilla 1.12.2 names.
        boolean raw = node.name.equals("awn");
        String world = raw ? "Lamu;" : "Lnet/minecraft/world/World;";
        FieldNode field = node.fields.stream().filter(f -> f.desc.equals(world)).findFirst().orElse(null);
        if (field == null) return bytes;
        for (MethodNode method : node.methods) {
            if (!method.desc.equals("()Z") || !(method.name.equals("canMove")
                    || method.name.equals("func_177253_a") || raw && method.name.equals("a"))) continue;
            for (AbstractInsnNode n : method.instructions.toArray()) {
                if (n.getOpcode() != Opcodes.IRETURN) continue;
                InsnList hook = new InsnList();
                hook.add(new VarInsnNode(Opcodes.ALOAD, 0));
                hook.add(new VarInsnNode(Opcodes.ALOAD, 0));
                hook.add(new FieldInsnNode(Opcodes.GETFIELD, node.name, field.name, world));
                hook.add(new MethodInsnNode(Opcodes.INVOKESTATIC, "newearth/preview/LiftBlocks", "allowPiston",
                        "(ZL" + node.name + ";" + world + ")Z", false));
                method.instructions.insertBefore(n, hook);
            }
            method.maxStack = Math.max(3, method.maxStack);
            ClassWriter out = new ClassWriter(0);
            node.accept(out);
            return out.toByteArray();
        }
        return bytes;
    }

    // Preserve the provider's original answer in every other orbit, including old private stations.
    private static byte[] homePlanet(byte[] bytes) {
        ClassNode node = new ClassNode();
        new ClassReader(bytes).accept(node, 0);
        for (MethodNode method : node.methods) {
            if (!method.name.equals("getPlanetIdToOrbit") || !method.desc.equals("()I")) continue;
            for (AbstractInsnNode insn : method.instructions.toArray()) {
                if (insn.getOpcode() != Opcodes.IRETURN) continue;
                InsnList redirect = new InsnList();
                redirect.add(new VarInsnNode(Opcodes.ALOAD, 0));
                redirect.add(new MethodInsnNode(Opcodes.INVOKESTATIC, "newearth/preview/OrbitalLift",
                        "parent", "(ILnet/minecraft/world/WorldProvider;)I", false));
                method.instructions.insertBefore(insn, redirect);
            }
            method.maxStack++;
            ClassWriter writer = new ClassWriter(0);
            node.accept(writer);
            return writer.toByteArray();
        }
        return bytes;
    }

    private static byte[] sealBoundary(byte[] bytes) {
        ClassNode node = new ClassNode();
        new ClassReader(bytes).accept(node, 0);
        int reads = 0;
        for (MethodNode method : node.methods) {
            for (AbstractInsnNode insn : method.instructions.toArray()) {
                if (!(insn instanceof MethodInsnNode)) continue;
                MethodInsnNode call = (MethodInsnNode)insn;
                if (!call.owner.equals("micdoodle8/mods/galacticraft/api/vector/BlockVec3")
                        || !call.desc.equals("(Lnet/minecraft/world/World;)Lnet/minecraft/block/state/IBlockState;")) continue;
                boolean safe = call.name.equals("getBlockStateSafe_noChunkLoad");
                if (!safe && !call.name.equals("getBlockState_noChunkLoad")) continue;
                method.instructions.set(call, new MethodInsnNode(Opcodes.INVOKESTATIC, "newearth/preview/StationAir",
                        safe ? "sampleSafe" : "sample", "(L" + call.owner + ";" + call.desc.substring(1), false));
                reads++;
            }
        }
        LogManager.getLogger("stationvisit").info("GC public air boundary: {} reads", reads);
        ClassWriter out = new ClassWriter(0);
        node.accept(out);
        return out.toByteArray();
    }

    private static byte[] publicAir(byte[] bytes) {
        ClassNode node = new ClassNode();
        new ClassReader(bytes).accept(node, 0);
        for (MethodNode method : node.methods) {
            if (!method.name.equals("onEdgeBlockUpdated")
                    || !method.desc.equals("(Lnet/minecraft/world/World;Lnet/minecraft/util/math/BlockPos;)V")
                    || (method.access & Opcodes.ACC_STATIC) == 0) continue;
            LabelNode normal = new LabelNode();
            InsnList head = new InsnList();
            head.add(new VarInsnNode(Opcodes.ALOAD, 0));
            head.add(new VarInsnNode(Opcodes.ALOAD, 1));
            head.add(new MethodInsnNode(Opcodes.INVOKESTATIC, "newearth/preview/StationAir", "supplied",
                    "(Lnet/minecraft/world/World;Lnet/minecraft/util/math/BlockPos;)Z", false));
            head.add(new JumpInsnNode(Opcodes.IFEQ, normal));
            head.add(new InsnNode(Opcodes.RETURN));
            head.add(normal);
            head.add(new FrameNode(Opcodes.F_SAME, 0, null, 0, null));
            method.instructions.insert(head);
            method.maxStack = Math.max(2, method.maxStack);
            ClassWriter out = new ClassWriter(0);
            node.accept(out);
            return out.toByteArray();
        }
        LogManager.getLogger("stationvisit").error("Missing GC edge callback, retaining native pressure checks");
        return bytes;
    }

    // The moving cabin has no air blocks. EP suits and GC thermal checks use this query.
    private static byte[] liftAir(byte[] bytes) {
        ClassNode node = new ClassNode();
        new ClassReader(bytes).accept(node, 0);
        for (MethodNode method : node.methods) {
            if (!method.name.equals("isAABBInBreathableAirBlock")
                    || !method.desc.equals("(Lnet/minecraft/world/World;Lnet/minecraft/util/math/AxisAlignedBB;Z)Z")
                    || (method.access & Opcodes.ACC_STATIC) == 0) continue;
            LabelNode normal = new LabelNode();
            InsnList head = new InsnList();
            head.add(new VarInsnNode(Opcodes.ALOAD, 0));
            head.add(new VarInsnNode(Opcodes.ALOAD, 1));
            head.add(new MethodInsnNode(Opcodes.INVOKESTATIC, HOOK, "cabinAir",
                    "(Lnet/minecraft/world/World;Lnet/minecraft/util/math/AxisAlignedBB;)Z", false));
            head.add(new JumpInsnNode(Opcodes.IFEQ, normal));
            head.add(new InsnNode(Opcodes.ICONST_1));
            head.add(new InsnNode(Opcodes.IRETURN));
            head.add(normal);
            head.add(new FrameNode(Opcodes.F_SAME, 0, null, 0, null));
            method.instructions.insert(head);
            method.maxStack = Math.max(2, method.maxStack);
            ClassWriter out = new ClassWriter(0);
            node.accept(out);
            return out.toByteArray();
        }
        LogManager.getLogger("stationvisit").error("No GC atmosphere query for lift cabin");
        return bytes;
    }

    // GC assigns the head, reverts the old cone, then invalidates its bounds
    // and schedules a scan. Skip only the revert for a redundant direction.
    private static void syncFacing(MethodNode method, String lamp) {
        if (method.maxLocals != 2 || !method.tryCatchBlocks.isEmpty()) return;
        for (AbstractInsnNode n : method.instructions.toArray()) {
            if (n instanceof FrameNode || n instanceof JumpInsnNode) return;
        }
        for (AbstractInsnNode n : method.instructions.toArray()) {
            if (n.getOpcode() != Opcodes.PUTFIELD) continue;
            FieldInsnNode field = (FieldInsnNode) n;
            if (!field.owner.equals(lamp) || !field.name.equals("facing") || !field.desc.equals("I")) continue;
            AbstractInsnNode self = nextOpcode(n);
            if (!variable(self, Opcodes.ALOAD, 0) || !(nextOpcode(self) instanceof MethodInsnNode)) return;
            MethodInsnNode reset = (MethodInsnNode) nextOpcode(self);
            if (reset.getOpcode() != Opcodes.INVOKESPECIAL || !reset.owner.equals(lamp)
                    || !reset.name.equals("revertAir") || !reset.desc.equals("()V")) return;
            LabelNode done = new LabelNode();
            method.instructions.insert(n, new JumpInsnNode(Opcodes.IFEQ, done));
            method.instructions.set(n, new MethodInsnNode(Opcodes.INVOKESTATIC, HOOK, "syncFacing",
                    "(L" + lamp + ";I)Z", false));
            method.instructions.insert(reset, done);
            method.instructions.insert(done, new FrameNode(Opcodes.F_SAME, 0, null, 0, null));
            return;
        }
    }

    // GC iterates the list once in getRawLight. Other propagation passes may
    // retain positions, so never replace their collection or the utility itself.
    private static void lightIterator(MethodNode method, String lamp) {
        String pos = "Lnet/minecraft/util/math/BlockPos;";
        for (AbstractInsnNode n : method.instructions.toArray()) {
            if (n.getOpcode() != Opcodes.INVOKESTATIC) continue;
            MethodInsnNode call = (MethodInsnNode) n;
            if (!call.owner.equals("micdoodle8/mods/galacticraft/core/util/GCCoreUtil")
                    || !call.name.equals("getPositionsAdjoining")
                    || !call.desc.equals("(" + pos + ")Ljava/util/List;")) continue;
            if (!(call.getNext() instanceof MethodInsnNode)) return;
            MethodInsnNode iter = (MethodInsnNode) call.getNext();
            if (iter.getOpcode() != Opcodes.INVOKEINTERFACE || !iter.owner.equals("java/util/List")
                    || !iter.name.equals("iterator") || !iter.desc.equals("()Ljava/util/Iterator;")) return;
            method.instructions.set(call, new VarInsnNode(Opcodes.ALOAD, 0));
            method.instructions.set(iter, new MethodInsnNode(Opcodes.INVOKESTATIC, HOOK, "lightSides",
                    "(" + pos + "L" + lamp + ";)Ljava/util/Iterator;", false));
            method.maxStack++;
            return;
        }
    }

    // Only the neighbour loop has an explicit "null means skip this side"
    // branch. The other four lookups have different contracts.
    private static void skipMissingNeighbours(MethodNode method, String lamp) {
        MethodInsnNode target = null;
        String vec = "micdoodle8/mods/galacticraft/api/vector/BlockVec3";
        for (AbstractInsnNode n : method.instructions.toArray()) {
            if (n.getOpcode() != Opcodes.INVOKEVIRTUAL) continue;
            MethodInsnNode call = (MethodInsnNode) n;
            if (!call.owner.equals(vec) || !call.name.equals("getBlockStateSafe_noChunkLoad")
                    || !call.desc.equals("(Lnet/minecraft/world/World;)Lnet/minecraft/block/state/IBlockState;"))
                continue;
            AbstractInsnNode store = nextOpcode(call);
            if (!(store instanceof VarInsnNode) || store.getOpcode() != Opcodes.ASTORE) continue;
            AbstractInsnNode read = nextOpcode(store);
            if (!variable(read, Opcodes.ALOAD, ((VarInsnNode) store).var)) continue;
            AbstractInsnNode branch = nextOpcode(read);
            if (branch == null || branch.getOpcode() != Opcodes.IFNONNULL) continue;
            if (target != null) return;
            target = call;
        }
        if (target == null) return;
        method.instructions.insertBefore(target, new VarInsnNode(Opcodes.ALOAD, 0));
        method.instructions.set(target, new MethodInsnNode(Opcodes.INVOKESTATIC, HOOK, "lampNeighbour",
                "(L" + vec + ";Lnet/minecraft/world/World;L" + lamp + ";)Lnet/minecraft/block/state/IBlockState;", false));
        method.maxStack++;
    }

    private static AbstractInsnNode nextOpcode(AbstractInsnNode previous) {
        AbstractInsnNode n = previous.getNext();
        while (n != null && n.getOpcode() < 0) n = n.getNext();
        return n;
    }

    // Only the initial send has this readiness check and a vanilla retry
    // path. Never delay an edit, tile update or unload for a watched chunk.
    private static byte[] initialSend(byte[] bytes) {
        ClassNode node = new ClassNode();
        new ClassReader(bytes).accept(node, 0);
        for (MethodNode method : node.methods) {
            if (!method.desc.equals("()Z") || !(method.name.equals("sendToPlayers")
                    || method.name.equals("func_187272_b"))) continue;
            for (AbstractInsnNode n : method.instructions.toArray()) {
                if (n.getOpcode() != Opcodes.INVOKEVIRTUAL) continue;
                MethodInsnNode call = (MethodInsnNode) n;
                if (!call.owner.equals("net/minecraft/world/chunk/Chunk") || !call.desc.equals("()Z")
                        || !(call.name.equals("isPopulated") || call.name.equals("func_150802_k"))) continue;
                AbstractInsnNode branch = nextOpcode(call);
                if (branch == null || branch.getOpcode() != Opcodes.IFNE) return bytes;
                AbstractInsnNode zero = nextOpcode(branch);
                if (zero == null || zero.getOpcode() != Opcodes.ICONST_0) return bytes;
                AbstractInsnNode exit = nextOpcode(zero);
                if (exit == null || exit.getOpcode() != Opcodes.IRETURN) return bytes;
                method.instructions.set(call, new MethodInsnNode(Opcodes.INVOKESTATIC, HOOK,
                        "readyToSend", "(Lnet/minecraft/world/chunk/Chunk;)Z", false));
                ClassWriter writer = new ClassWriter(0);
                node.accept(writer);
                return writer.toByteArray();
            }
        }
        return bytes;
    }

    // Only lower the initial Y of the client height scan. Keep vanilla's
    // opacity lookup, rain reset, minimum, dirty flag and partial updates.
    private static byte[] columnStart(byte[] bytes) {
        ClassNode node = new ClassNode();
        new ClassReader(bytes).accept(node, 0);
        for (MethodNode method : node.methods) {
            if (!method.desc.equals("()V") || !(method.name.equals("generateHeightMap")
                    || method.name.equals("func_76590_a"))) continue;
            // In 1.12.2 this is 'topSegment + 16', nested inside the X and Z
            // loops. Refuse any different local layout or expression.
            for (AbstractInsnNode add : method.instructions.toArray()) {
                if (add.getOpcode() != Opcodes.IADD || !variable(add.getNext(), Opcodes.ISTORE, 4)) continue;
                AbstractInsnNode end = add.getPrevious();
                if (!(end instanceof IntInsnNode) || ((IntInsnNode) end).operand != 16
                        || !variable(end.getPrevious(), Opcodes.ILOAD, 1)) continue;
                AbstractInsnNode store = end.getPrevious().getPrevious();
                while (store != null && store.getOpcode() < 0) store = store.getPrevious();
                if (store == null || store.getOpcode() != Opcodes.IASTORE) continue;
                AbstractInsnNode index = store.getPrevious();
                for (int i = 0; i < 4 && index != null; i++) index = index.getPrevious();
                if (!variable(index, Opcodes.ILOAD, 3) || !variable(index.getPrevious(), Opcodes.ILOAD, 2))
                    continue;
                InsnList hook = new InsnList();
                hook.add(new VarInsnNode(Opcodes.ALOAD, 0));
                hook.add(new VarInsnNode(Opcodes.ILOAD, 2));
                hook.add(new VarInsnNode(Opcodes.ILOAD, 3));
                hook.add(new MethodInsnNode(Opcodes.INVOKESTATIC, "newearth/preview/StationMaterials",
                        "columnStart", "(ILnet/minecraft/world/chunk/Chunk;II)I", false));
                method.instructions.insert(add, hook);
                method.maxStack = Math.max(method.maxStack, 4);
                ClassWriter writer = new ClassWriter(0);
                node.accept(writer);
                return writer.toByteArray();
            }
        }
        return bytes;
    }

    private static boolean variable(AbstractInsnNode insn, int opcode, int index) {
        return insn instanceof VarInsnNode && insn.getOpcode() == opcode && ((VarInsnNode) insn).var == index;
    }

    // DH 3.3.3 immediately polls a not-yet-due chunk again for up to 250 ms.
    // Instrument only the return after that requeue. A successful dispatch,
    // an empty queue and all executor errors keep their original control flow.
    private static byte[] deferredLod(byte[] bytes) {
        ClassNode node = new ClassNode();
        new ClassReader(bytes).accept(node, 0);
        String queue = node.name.substring(0, node.name.lastIndexOf('/') + 1) + "ChunkPosQueue";
        String descriptor = "L" + queue + ";";
        if (node.fields.stream().noneMatch(f -> f.name.equals("preUpdateQueue") && f.desc.equals(descriptor)
                && (f.access & Opcodes.ACC_STATIC) == 0))
            return bytes;
        for (MethodNode method : node.methods) {
            if (!method.name.equals("tryDispatchReadyChunkUpdate") || !method.desc.equals("()V")) continue;
            for (AbstractInsnNode n : method.instructions.toArray()) {
                if (!(n instanceof FieldInsnNode) || n.getOpcode() != Opcodes.GETSTATIC
                        || !((FieldInsnNode) n).name.equals("UPDATE_DEBOUNCE_NANOS")) continue;
                AbstractInsnNode compare = n.getNext();
                if (compare == null || compare.getOpcode() != Opcodes.LCMP || compare.getNext() == null
                        || compare.getNext().getOpcode() != Opcodes.IFGE) return bytes;
                AbstractInsnNode end = ((JumpInsnNode) compare.getNext()).label;
                for (AbstractInsnNode it = compare.getNext().getNext(); it != null && it != end; it = it.getNext()) {
                    if (!(it instanceof MethodInsnNode) || it.getOpcode() != Opcodes.INVOKEVIRTUAL) continue;
                    MethodInsnNode call = (MethodInsnNode) it;
                    AbstractInsnNode exit = nextOpcode(call);
                    if (!call.owner.equals(queue) || !call.name.equals("addItem") || !call.desc.endsWith(")V")
                            || exit == null || exit.getOpcode() != Opcodes.RETURN) continue;
                    InsnList tail = new InsnList();
                    tail.add(new VarInsnNode(Opcodes.ALOAD, 0));
                    tail.add(new FieldInsnNode(Opcodes.GETFIELD, node.name, "preUpdateQueue", descriptor));
                    tail.add(new MethodInsnNode(Opcodes.INVOKEVIRTUAL, queue, "isEmpty", "()Z", false));
                    tail.add(new MethodInsnNode(Opcodes.INVOKESTATIC, HOOK, "idleLod", "(Z)V", false));
                    method.instructions.insert(it, tail);
                    ClassWriter writer = new ClassWriter(0);
                    node.accept(writer);
                    return writer.toByteArray();
                }
            }
        }
        return bytes;
    }

    // Keep the GC lamp's real pose and material. Restrict both substitutions
    // to the known, single glow quad. Other GC versions retain their renderer.
    private static byte[] lampDisplay(byte[] bytes) {
        ClassNode node = new ClassNode();
        new ClassReader(bytes).accept(node, 0);
        String lamp = LAMP.replace('.', '/');
        String target = "newearth/preview/StationStrips";
        for (MethodNode method : node.methods) {
            if (!method.desc.equals("(L" + lamp + ";DDDFIF)V")) continue;
            MethodInsnNode power = null, texture = null;
            for (AbstractInsnNode n : method.instructions.toArray()) {
                if (!(n instanceof MethodInsnNode)) continue;
                MethodInsnNode call = (MethodInsnNode)n;
                if (call.owner.equals(lamp) && call.name.equals("getEnabled") && call.desc.equals("()Z")
                        && call.getOpcode() == Opcodes.INVOKEVIRTUAL) {
                    if (power != null) return bytes;
                    power = call;
                }
                if (call.owner.equals("net/minecraft/client/renderer/GlStateManager")
                        && call.getOpcode() == Opcodes.INVOKESTATIC && call.desc.equals("()V")
                        && (call.name.equals("disableTexture2D") || call.name.equals("func_179090_x"))) {
                    if (texture != null || power == null) return bytes;
                    texture = call;
                }
            }
            if (power == null || texture == null) return bytes;
            method.instructions.set(power, new MethodInsnNode(Opcodes.INVOKESTATIC, target,
                    "lampEnabled", "(L" + lamp + ";)Z", false));
            method.instructions.set(texture, new MethodInsnNode(Opcodes.INVOKESTATIC, target, "lampFace", "()V", false));
            ClassWriter writer = new ClassWriter(0);
            node.accept(writer);
            return writer.toByteArray();
        }
        return bytes;
    }

    // Both Forge and Actinium finish their block-entity pass here. This is
    // still inside the shader pipeline, before post-processing changes colour.
    private static byte[] padPass(byte[] bytes) {
        ClassNode node = new ClassNode();
        new ClassReader(bytes).accept(node, 0);
        for (MethodNode method : node.methods) {
            if (!method.name.equals("drawBatch") || !method.desc.equals("(I)V")
                    || (method.access & Opcodes.ACC_STATIC) != 0) continue;
            InsnList check = new InsnList();
            check.add(new VarInsnNode(Opcodes.ILOAD, 1));
            check.add(new MethodInsnNode(Opcodes.INVOKESTATIC, "newearth/preview/StationPreview",
                    "finishPads", "(I)V", false));
            method.instructions.insert(check);
            method.maxStack = Math.max(method.maxStack, 1);
            ClassWriter writer = new ClassWriter(0);
            node.accept(writer);
            return writer.toByteArray();
        }
        return bytes;
    }

    // Actinium repeats the material and block lookup per quad. Restrict the
    // shortcuts to these render-only queries, never GC's liquid/world logic.
    private static byte[] renderMaterials(byte[] bytes) {
        ClassNode node = new ClassNode();
        new ClassReader(bytes).accept(node, 0);
        String state = "net/minecraft/block/state/IBlockState";
        int changes = 0;
        for (MethodNode method : node.methods) {
            boolean block = method.name.equals("writeGeometry");
            if (!block && !method.name.equals("isCurrentFluid") && !method.name.equals("resolveRenderMaterial"))
                continue;
            String result = block ? "Lnet/minecraft/block/Block;" : "Lnet/minecraft/block/material/Material;";
            for (AbstractInsnNode insn : method.instructions.toArray()) {
                if (insn.getOpcode() != Opcodes.INVOKEINTERFACE) continue;
                MethodInsnNode call = (MethodInsnNode) insn;
                if (!state.equals(call.owner) || !call.desc.equals("()" + result)) continue;
                if (!call.name.equals(block ? "getBlock" : "getMaterial")
                        && !call.name.equals(block ? "func_177230_c" : "func_185904_a")) continue;
                method.instructions.set(call, new MethodInsnNode(Opcodes.INVOKESTATIC,
                        "newearth/preview/StationMaterials", block ? "block" : "material",
                        "(L" + state + ";)" + result, false));
                changes++;
            }
        }
        if (changes == 0) return bytes;
        ClassWriter writer = new ClassWriter(0);
        node.accept(writer);
        return writer.toByteArray();
    }
}
