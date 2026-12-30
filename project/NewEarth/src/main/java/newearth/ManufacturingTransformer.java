package newearth;

import net.minecraft.launchwrapper.IClassTransformer;
import org.objectweb.asm.*;
import org.objectweb.asm.tree.*;

/** Patches verified GS/EP manufacturing entry points without replacing their jars. */
public final class ManufacturingTransformer implements IClassTransformer, Opcodes {
    private static final String H="newearth/ManufacturingHooks";
    @Override public byte[] transform(String name,String n,byte[] bytes) {
        if(bytes==null) return null;
        boolean boss=n!=null && (n.equals("micdoodle8.mods.galacticraft.core.entities.EntitySkeletonBoss")
                || n.startsWith("com.mjr.extraplanets.entities.bosses.")
                || n.equals("galaxyspace.systems.SolarSystem.moons.io.entities.EntityBossGhast"));
        boolean bossBase="micdoodle8.mods.galacticraft.core.entities.EntityBossBase".equals(n);
        boolean item="galaxyspace.core.prefab.items.rockets.ItemTier6Rocket".equals(n);
        boolean rocket="galaxyspace.core.prefab.entities.EntityTier6Rocket".equals(n);
        boolean table="galaxyspace.systems.SolarSystem.planets.overworld.gui.GuiModificationTable".equals(n);
        boolean consume="galaxyspace.core.events.GSEventHandler".equals(n);
        boolean suit="galaxyspace.systems.SolarSystem.planets.overworld.items.armor.ItemSpaceSuit".equals(n);
        boolean assembler="galaxyspace.systems.SolarSystem.planets.overworld.tile.TileEntityAssembler".equals(n);
        if(!(assembler||boss||bossBase||item||rocket||table||consume||suit)) return bytes;
        ClassNode c=new ClassNode();new ClassReader(bytes).accept(c,0);int changes=0;
        for(MethodNode m:c.methods) {
            if(assembler && m.name.equals("compressIntoSlot") && m.desc.equals("(I)V")) {
                for(AbstractInsnNode i:m.instructions.toArray()) if(i instanceof MethodInsnNode
                        && ((MethodInsnNode)i).name.equals("updateInput") && ((MethodInsnNode)i).owner.equals(c.name)) {
                    InsnList hook=new InsnList();
                    hook.add(new VarInsnNode(ALOAD,0));
                    hook.add(new MethodInsnNode(INVOKESTATIC,"newearth/CoreCollapse","finish","(Ljava/lang/Object;)V",false));
                    m.instructions.insert(i,hook);
                    changes++;
                }
            }
            if(suit) {
                boolean book=m.name.equals("isBookEnchantable") && m.desc.equals("(Lnet/minecraft/item/ItemStack;Lnet/minecraft/item/ItemStack;)Z");
                if(book || m.name.equals("canApplyAtEnchantingTable") && m.desc.equals("(Lnet/minecraft/item/ItemStack;Lnet/minecraft/enchantment/Enchantment;)Z")) {
                    m.instructions.clear();m.tryCatchBlocks.clear();if(m.localVariables!=null)m.localVariables.clear();
                    m.instructions.add(new VarInsnNode(ALOAD,1));m.instructions.add(new VarInsnNode(ALOAD,2));
                    m.instructions.add(new MethodInsnNode(INVOKESTATIC,"newearth/SuitEnchanting",book?"acceptsBook":"accepts",m.desc,false));
                    m.instructions.add(new InsnNode(IRETURN));changes++;
                }
            }
            // The modification table eats a whole jetpack. Empty its storage before that happens.
            if(consume && m.name.equals("consumeItemStack") && m.desc.equals("(Lnet/minecraft/inventory/IInventory;Lnet/minecraft/item/ItemStack;)Z")) {
                InsnList hook=new InsnList();hook.add(new VarInsnNode(ALOAD,0));hook.add(new VarInsnNode(ALOAD,1));
                hook.add(new MethodInsnNode(INVOKESTATIC,"newearth/FlightPack","beforeConsume","(Lnet/minecraft/inventory/IInventory;Lnet/minecraft/item/ItemStack;)V",false));
                m.instructions.insert(hook);changes++;
            }
            // GC clears and fills the chest before selecting a random slot for the guaranteed reward.
            // Only intercept that last write, so the extra page cannot replace the rocket licence.
            if(bossBase) {
                boolean reward=false;
                for(AbstractInsnNode i:m.instructions.toArray()) if(i instanceof MethodInsnNode) {
                    MethodInsnNode call=(MethodInsnNode)i;
                    if(call.name.equals("getGuaranteedLoot")) reward=true;
                    if(!reward || !call.owner.equals("micdoodle8/mods/galacticraft/core/tile/TileEntityTreasureChest")
                            || !(call.name.equals("func_70299_a") || call.name.equals("setInventorySlotContents"))
                            || !call.desc.equals("(ILnet/minecraft/item/ItemStack;)V")) continue;
                    m.instructions.insertBefore(i,new VarInsnNode(ALOAD,0));
                    m.instructions.set(i,new MethodInsnNode(INVOKESTATIC,H,"putDungeonReward",
                            "(Lnet/minecraft/inventory/IInventory;ILnet/minecraft/item/ItemStack;Lnet/minecraft/entity/Entity;)V",false));
                    changes++;
                    break;
                }
            }
            if(boss && m.name.equals("getGuaranteedLoot") && m.desc.equals("(Ljava/util/Random;)Lnet/minecraft/item/ItemStack;")) {
                InsnList hook=new InsnList();LabelNode original=new LabelNode();
                hook.add(new VarInsnNode(ALOAD,0));hook.add(new VarInsnNode(ALOAD,1));
                hook.add(new MethodInsnNode(INVOKESTATIC,H,"reward","(Ljava/lang/Object;Ljava/util/Random;)Lnet/minecraft/item/ItemStack;",false));
                hook.add(new InsnNode(DUP));hook.add(new JumpInsnNode(IFNULL,original));hook.add(new InsnNode(ARETURN));
                hook.add(original);hook.add(new FrameNode(F_SAME1,0,null,1,new Object[]{"net/minecraft/item/ItemStack"}));hook.add(new InsnNode(POP));
                m.instructions.insert(hook);changes++;
            }
            if(item && m.name.equals("placeRocketOnPad")) {
                for(AbstractInsnNode i:m.instructions.toArray()) if(i instanceof MethodInsnNode && ((MethodInsnNode)i).name.equals("<init>") && ((MethodInsnNode)i).owner.equals("galaxyspace/core/prefab/entities/EntityTier6Rocket") && ((MethodInsnNode)i).desc.startsWith("(Lnet/minecraft/world/World;DDD")) {
                    InsnList hook=new InsnList();hook.add(new VarInsnNode(ALOAD,1));
                    hook.add(new MethodInsnNode(INVOKESTATIC,H,"swapIfTier7","(Lnet/minecraft/entity/Entity;Lnet/minecraft/item/ItemStack;)Lnet/minecraft/entity/Entity;",false));
                    // EntityTier7Rocket extends EntityTier6Rocket. The original frames still name that type.
                    hook.add(new TypeInsnNode(CHECKCAST,"galaxyspace/core/prefab/entities/EntityTier6Rocket"));
                    m.instructions.insert(i,hook);changes++;
                }
            }
            if(item && m.name.equals("placeRocketOnPad")) {
                int found=0;
                for(AbstractInsnNode i:m.instructions.toArray()) if(i instanceof MethodInsnNode && (((MethodInsnNode)i).name.equals("spawnEntity")||((MethodInsnNode)i).name.equals("func_72838_d"))) {
                    // Stack is World,Entity. Leave both operands for the original call.
                    InsnList hook=new InsnList();hook.add(new InsnNode(DUP));hook.add(new VarInsnNode(ALOAD,1));
                    hook.add(new MethodInsnNode(INVOKESTATIC,H,"placed","(Lnet/minecraft/entity/Entity;Lnet/minecraft/item/ItemStack;)V",false));m.instructions.insertBefore(i,hook);found++;
                }
                if(found!=1) throw new IllegalStateException("GS rocket placement changed");changes++;
            }
            if(rocket) {
                for(AbstractInsnNode i:m.instructions.toArray()) if(i instanceof FieldInsnNode && i.getOpcode()==GETSTATIC && ((FieldInsnNode)i).owner.equals("galaxyspace/core/GSItems") && ((FieldInsnNode)i).name.equals("ROCKET_TIER_6")) {
                    InsnList hook=new InsnList();hook.add(new VarInsnNode(ALOAD,0));hook.add(new MethodInsnNode(INVOKESTATIC,H,"rocketItem","(Lnet/minecraft/entity/Entity;)Lnet/minecraft/item/Item;",false));m.instructions.insertBefore(i,hook);m.instructions.remove(i);changes++;
                }
                if(m.name.equals("onTeleport")) for(AbstractInsnNode i:m.instructions.toArray()) if(i.getOpcode()==RETURN) {
                    InsnList hook=new InsnList();hook.add(new VarInsnNode(ALOAD,0));hook.add(new VarInsnNode(ALOAD,1));hook.add(new MethodInsnNode(INVOKESTATIC,H,"recover","(Lnet/minecraft/entity/Entity;Ljava/lang/Object;)V",false));m.instructions.insertBefore(i,hook);changes++;
                }
                if(m.name.equals("getItemsDropped")) for(AbstractInsnNode i:m.instructions.toArray()) if(i.getOpcode()==ARETURN) {
                    m.instructions.insertBefore(i,new MethodInsnNode(INVOKESTATIC,H,"dropped","(Ljava/util/List;)Ljava/util/List;",false));changes++;
                }
            }
            if(table) for(AbstractInsnNode instruction:m.instructions.toArray()) if(instruction instanceof LdcInsnNode && "Mod. count: ".equals(((LdcInsnNode)instruction).cst)) {
                ((LdcInsnNode)instruction).cst="gui.module.count";
                m.instructions.insert(instruction,new MethodInsnNode(INVOKESTATIC,"micdoodle8/mods/galacticraft/core/util/GCCoreUtil","translate","(Ljava/lang/String;)Ljava/lang/String;",false));
                changes++;
            }
        }
        if(table && changes==0) return bytes;
        if(assembler && changes!=1) throw new IllegalStateException("GS assembler completion changed: "+changes);
        if(suit && changes!=2) throw new IllegalStateException("GS suit enchanting changed: "+changes);
        if(!boss && changes==0) throw new IllegalStateException("Missing manufacturing hooks: "+n);
        if(changes==0) return bytes;
        ClassWriter w=new ClassWriter(ClassWriter.COMPUTE_MAXS);c.accept(w);return w.toByteArray();
    }
}
