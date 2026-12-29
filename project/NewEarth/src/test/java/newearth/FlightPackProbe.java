package newearth;

import com.mojang.authlib.GameProfile;
import galaxyspace.systems.SolarSystem.planets.overworld.items.armor.*;
import java.util.UUID;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.init.Blocks;
import net.minecraft.init.Items;
import net.minecraft.inventory.*;
import net.minecraft.item.*;
import net.minecraft.nbt.CompressedStreamTools;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.world.World;

/** Storage in worn flight armour: which armour has it, what fits, and that nothing is lost or copied. */
public final class FlightPackProbe {
    private static int checks;
    private static void check(boolean value, String label) { if (!value) throw new AssertionError(label); checks++; }

    static int run(World world) throws Exception {
        // GC's electric items ask Forge for the game version when they are created.
        java.lang.reflect.Field version = net.minecraftforge.fml.relauncher.FMLInjectionData.class.getDeclaredField("mccversion");
        version.setAccessible(true);
        if (version.get(null) == null) version.set(null, "1.12.2");
        ItemArmor.ArmorMaterial iron = ItemArmor.ArmorMaterial.IRON;
        Item jetpack = new ItemJetpack(iron, EntityEquipmentSlot.CHEST), lightBody = new ItemSpaceSuitLight(iron, EntityEquipmentSlot.CHEST),
                heavyBody = new ItemSpaceSuitTier1(iron, EntityEquipmentSlot.CHEST), lightBoots = new ItemSpaceSuitLight(iron, EntityEquipmentSlot.FEET);
        ItemStack jet = new ItemStack(jetpack), suit = new ItemStack(lightBody);
        ItemStack heavy = module(new ItemStack(heavyBody)), boots = module(new ItemStack(lightBoots));
        check(FlightPack.opens(jet) && FlightPack.opens(heavy), "The jetpack and a chest with the module have storage");
        check(!FlightPack.opens(suit) && !FlightPack.opens(boots) && !FlightPack.opens(new ItemStack(Items.DIAMOND_CHESTPLATE))
                && !FlightPack.opens(ItemStack.EMPTY), "Other armour has none");
        EntityPlayer player = new EntityPlayer(world, new GameProfile(new UUID(3, 4), "pack")) {
            @Override public boolean isSpectator() { return false; }
            @Override public boolean isCreative() { return false; }
        };
        module(suit);
        player.inventory.armorInventory.set(2, suit);
        FlightPack.Storage pack = new FlightPack.Storage(player, suit);
        Container chest = pack.createContainer(player.inventory, player);
        check(pack.getGuiID().equals("minecraft:container") && chest.inventorySlots.size() == FlightPack.SIZE + 36, "It opens the ordinary chest screen");
        player.inventory.setInventorySlotContents(0, new ItemStack(Items.DIAMOND, 40));
        int hotbar = FlightPack.SIZE + 27;
        chest.slotClick(hotbar, 0, ClickType.QUICK_MOVE, player);
        check(player.inventory.getStackInSlot(0).isEmpty() && FlightPack.used(suit) == 1 && FlightPack.load(suit).get(0).getCount() == 40, "Shift-click is saved in the armour at once");
        for (ItemStack bad : new ItemStack[] {new ItemStack(jetpack), new ItemStack(heavyBody),
                new ItemStack(newearth.scout.ScoutProbe.packedCar()), new ItemStack(Blocks.WHITE_SHULKER_BOX)}) {
            player.inventory.setInventorySlotContents(0, bad.copy());
            chest.slotClick(hotbar, 0, ClickType.QUICK_MOVE, player);
            chest.slotClick(3, 0, ClickType.SWAP, player);
            check(pack.getStackInSlot(3).isEmpty() && FlightPack.used(suit) == 1 && !player.inventory.getStackInSlot(0).isEmpty(), "No nesting: " + bad);
            player.inventory.setInventorySlotContents(0, ItemStack.EMPTY);
        }
        ItemStack stored = new ItemStack(lightBody);
        java.io.ByteArrayOutputStream file = new java.io.ByteArrayOutputStream();
        CompressedStreamTools.writeCompressed(suit.getTagCompound(), file);
        stored.setTagCompound(CompressedStreamTools.readCompressed(new java.io.ByteArrayInputStream(file.toByteArray())));
        check(FlightPack.load(stored).get(0).getCount() == 40 && FlightPack.flies(stored), "Saving and loading keeps the contents");
        // Module taken out: things come out, nothing goes in.
        suit.getTagCompound().removeTag("jetpack");
        check(!FlightPack.flies(suit) && FlightPack.opens(suit), "A filled suit without the module still opens");
        player.inventory.setInventorySlotContents(0, new ItemStack(Items.COAL, 5));
        chest.slotClick(hotbar, 0, ClickType.QUICK_MOVE, player);
        check(player.inventory.getStackInSlot(0).getCount() == 5, "It takes nothing new");
        // Armour swapped while the screen is open: the old screen can neither give nor write.
        player.inventory.armorInventory.set(2, heavy);
        check(!pack.isUsableByPlayer(player), "The screen closes when the armour changes");
        chest.slotClick(0, 0, ClickType.QUICK_MOVE, player);
        check(FlightPack.load(suit).get(0).getCount() == 40 && FlightPack.used(heavy) == 0 && !player.inventory.hasItemStack(new ItemStack(Items.DIAMOND)), "Nothing is copied out");
        player.inventory.armorInventory.set(2, suit);
        chest.slotClick(0, 0, ClickType.QUICK_MOVE, player);
        check(FlightPack.used(suit) == 0 && !FlightPack.opens(suit) && !suit.getTagCompound().hasKey(FlightPack.TAG)
                && player.inventory.hasItemStack(new ItemStack(Items.DIAMOND)), "The last item leaves no trace");
        // Fitting a filled jetpack into a suit consumes the jetpack, not its contents.
        player.inventory.clear();
        player.inventory.armorInventory.set(2, jet);
        new FlightPack.Storage(player, jet).setInventorySlotContents(26, new ItemStack(Items.EMERALD, 4));
        FlightPack.Storage reopened = new FlightPack.Storage(player, jet);
        check(reopened.getSizeInventory() == 54 && reopened.getStackInSlot(26).getCount() == 4, "Items from the 27-slot pack stay in place");
        reopened.setInventorySlotContents(53, new ItemStack(Items.EMERALD, 5));
        check(FlightPack.used(jet) == 2 && FlightPack.load(jet).get(53).getCount() == 5, "The last slot is saved too");
        player.inventory.armorInventory.set(2, ItemStack.EMPTY);
        player.inventory.setInventorySlotContents(4, jet);
        FlightPack.beforeConsume(player.inventory, new ItemStack(Items.IRON_INGOT));
        check(FlightPack.used(jet) == 2, "Other materials leave it alone");
        FlightPack.beforeConsume(player.inventory, new ItemStack(jetpack, 1, 32767));
        int emeralds = 0;
        for (ItemStack item : player.inventory.mainInventory) if (item.getItem() == Items.EMERALD) emeralds += item.getCount();
        check(FlightPack.used(jet) == 0 && emeralds == 9, "Its contents return to the player");
        return checks;
    }
    private static ItemStack module(ItemStack stack) {
        if (!stack.hasTagCompound()) stack.setTagCompound(new NBTTagCompound());
        stack.getTagCompound().setBoolean("jetpack", true);
        return stack;
    }
}
