package newearth;

import com.mojang.authlib.GameProfile;
import java.io.InputStream;
import java.util.Map;
import java.util.UUID;
import net.minecraft.enchantment.*;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.init.Enchantments;
import net.minecraft.init.Items;
import net.minecraft.inventory.ContainerRepair;
import net.minecraft.inventory.EntityEquipmentSlot;
import net.minecraft.item.*;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.util.math.BlockPos;
import net.minecraft.world.World;
import org.objectweb.asm.*;
import org.objectweb.asm.tree.*;
import org.objectweb.asm.tree.analysis.*;

/** GS suits in the real vanilla anvil: which books they take and that nothing stored in the suit is lost. */
final class SuitEnchantingProbe {
    private static final String SUIT = "galaxyspace.systems.SolarSystem.planets.overworld.items.armor.ItemSpaceSuit";
    private static int checks;
    private static void check(boolean value, String label) { if (!value) throw new AssertionError(label); checks++; }

    /** Loads GS's suit classes the way the game does, with the patch applied. Everything else is shared. */
    private static final class Patched extends ClassLoader {
        Patched() { super(SuitEnchantingProbe.class.getClassLoader()); }
        @Override protected Class<?> loadClass(String name, boolean resolve) throws ClassNotFoundException {
            if (!name.startsWith(SUIT)) return super.loadClass(name, resolve);
            Class<?> loaded = findLoadedClass(name);
            if (loaded != null) return loaded;
            try {
                byte[] code = new ManufacturingTransformer().transform(name, name, read(name));
                return defineClass(name, code, 0, code.length);
            } catch (java.io.IOException e) { throw new ClassNotFoundException(name, e); }
        }
        Item suit(EntityEquipmentSlot slot) throws Exception {
            return (Item) loadClass(SUIT + "Light").getConstructor(ItemArmor.ArmorMaterial.class, EntityEquipmentSlot.class)
                    .newInstance(ItemArmor.ArmorMaterial.IRON, slot);
        }
    }

    private static byte[] read(String name) throws java.io.IOException {
        try (InputStream in = SuitEnchantingProbe.class.getResourceAsStream("/" + name.replace('.', '/') + ".class")) {
            java.io.ByteArrayOutputStream out = new java.io.ByteArrayOutputStream();
            byte[] part = new byte[8192];
            for (int n; (n = in.read(part)) != -1;) out.write(part, 0, n);
            return out.toByteArray();
        }
    }

    private static ItemStack book(Object... contents) {
        ItemStack book = new ItemStack(Items.ENCHANTED_BOOK);
        for (int i = 0; i < contents.length; i += 2)
            ItemEnchantedBook.addEnchantment(book, new EnchantmentData((Enchantment) contents[i], (Integer) contents[i + 1]));
        return book;
    }

    static int run(World world) throws Exception {
        patch();
        EntityPlayer player = new EntityPlayer(world, new GameProfile(new UUID(5, 6), "anvil")) {
            @Override public boolean isSpectator() { return false; }
            @Override public boolean isCreative() { return false; }
        };
        ContainerRepair anvil = new ContainerRepair(player.inventory, world, BlockPos.ORIGIN, player);
        Patched game = new Patched();
        Item head = game.suit(EntityEquipmentSlot.HEAD), chest = game.suit(EntityEquipmentSlot.CHEST), feet = game.suit(EntityEquipmentSlot.FEET);

        ItemStack suit = worn(chest);
        NBTTagCompound before = suit.getTagCompound().copy();
        ItemStack out = apply(anvil, suit, book(Enchantments.PROTECTION, 4));
        check(level(Enchantments.PROTECTION, out) == 4 && anvil.maximumCost > 0 && anvil.maximumCost < 40, "Protection goes on at a vanilla price");
        NBTTagCompound after = out.getTagCompound().copy();
        after.removeTag("ench");
        after.removeTag("RepairCost");
        check(after.equals(before) && out.getItemDamage() == suit.getItemDamage(), "Power, modules and the flight pack stay as they were");
        check(apply(anvil, out, book(Enchantments.FIRE_PROTECTION, 4)).isEmpty(), "Conflicting protections follow vanilla");
        ItemStack both = apply(anvil, out, book(Enchantments.THORNS, 3));
        check(level(Enchantments.PROTECTION, both) == 4 && level(Enchantments.THORNS, both) == 3, "A second book adds to the first");

        for (Enchantment bad : new Enchantment[] {Enchantments.UNBREAKING, Enchantments.MENDING, Enchantments.BINDING_CURSE,
                Enchantments.VANISHING_CURSE, Enchantments.SHARPNESS, Enchantments.FEATHER_FALLING, Enchantments.RESPIRATION})
            check(apply(anvil, worn(chest), book(bad, 1)).isEmpty(), "The chest refuses " + bad.getName());
        ItemStack mixed = apply(anvil, worn(chest), book(Enchantments.UNBREAKING, 3, Enchantments.PROTECTION, 3, Enchantments.MENDING, 1));
        Map<Enchantment, Integer> kept = EnchantmentHelper.getEnchantments(mixed);
        check(kept.size() == 1 && kept.get(Enchantments.PROTECTION) == 3, "A mixed book gives only what a suit can use");

        for (Enchantment good : new Enchantment[] {Enchantments.RESPIRATION, Enchantments.AQUA_AFFINITY, Enchantments.PROTECTION})
            check(level(good, apply(anvil, worn(head), book(good, 1))) == 1, "The helmet takes " + good.getName());
        for (Enchantment good : new Enchantment[] {Enchantments.FEATHER_FALLING, Enchantments.DEPTH_STRIDER, Enchantments.FROST_WALKER,
                Enchantments.BLAST_PROTECTION, Enchantments.PROJECTILE_PROTECTION})
            check(level(good, apply(anvil, worn(feet), book(good, 1))) == 1, "The boots take " + good.getName());
        check(EnchantmentHelper.calcItemStackEnchantability(new java.util.Random(1), 2, 15, worn(chest)) == 0, "The enchanting table offers nothing");
        return checks;
    }

    /** A suit as it is after being carried: charged, with a module and something in its flight pack. */
    private static ItemStack worn(Item item) {
        ItemStack stack = new ItemStack(item);
        stack.setItemDamage(150);
        NBTTagCompound tag = new NBTTagCompound();
        stack.setTagCompound(tag);
        tag.setFloat("electricity", 50000);
        tag.setInteger("modification_count", 1);
        tag.setBoolean("Unbreakable", true);
        tag.setBoolean("jetpack", true);
        net.minecraft.util.NonNullList<ItemStack> pack = net.minecraft.util.NonNullList.withSize(FlightPack.SIZE, ItemStack.EMPTY);
        pack.set(53, new ItemStack(Items.DIAMOND, 7));
        net.minecraft.inventory.ItemStackHelper.saveAllItems(stack.getOrCreateSubCompound(FlightPack.TAG), pack);
        return stack;
    }

    private static ItemStack apply(ContainerRepair anvil, ItemStack left, ItemStack book) {
        anvil.getSlot(0).putStack(left.copy());
        anvil.getSlot(1).putStack(book);
        anvil.updateRepairOutput();
        return anvil.getSlot(2).getStack().copy();
    }

    private static int level(Enchantment e, ItemStack stack) { return EnchantmentHelper.getEnchantmentLevel(e, stack); }

    private static void patch() throws Exception {
        ClassNode node = new ClassNode();
        new ClassReader(new ManufacturingTransformer().transform(SUIT, SUIT, read(SUIT))).accept(node, 0);
        int hooks = 0;
        for (MethodNode m : node.methods) for (AbstractInsnNode i : m.instructions.toArray())
            if (i instanceof MethodInsnNode && ((MethodInsnNode) i).owner.equals("newearth/SuitEnchanting")) {
                new Analyzer<BasicValue>(new BasicVerifier()).analyze(node.name, m);
                SuitEnchanting.class.getMethod(((MethodInsnNode) i).name, ItemStack.class,
                        m.name.equals("isBookEnchantable") ? ItemStack.class : Enchantment.class);
                hooks++;
            }
        check(hooks == 2, "GS asks NewEarth about books and enchantments");
    }
}
