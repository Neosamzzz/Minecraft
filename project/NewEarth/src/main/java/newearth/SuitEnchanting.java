package newearth;

import net.minecraft.enchantment.Enchantment;
import net.minecraft.enchantment.EnchantmentHelper;
import net.minecraft.init.Enchantments;
import net.minecraft.item.ItemStack;

/**
 * GS suits take enchanted books in an anvil. GS refuses every book, so the two item checks are replaced
 * and vanilla keeps its own costs, conflicts and naming. The table stays closed: a suit's enchantability is zero.
 */
public final class SuitEnchanting {
    private SuitEnchanting() { }

    /** Suits spend power, not durability. Unbreaking would do nothing and Mending would only eat experience. */
    public static boolean accepts(ItemStack suit, Enchantment enchantment) {
        if (enchantment == Enchantments.THORNS) return true;
        return (enchantment == Enchantments.PROTECTION || enchantment == Enchantments.FIRE_PROTECTION
                || enchantment == Enchantments.BLAST_PROTECTION || enchantment == Enchantments.PROJECTILE_PROTECTION
                || enchantment == Enchantments.RESPIRATION || enchantment == Enchantments.AQUA_AFFINITY
                || enchantment == Enchantments.FEATHER_FALLING || enchantment == Enchantments.DEPTH_STRIDER
                || enchantment == Enchantments.FROST_WALKER)
                && enchantment.type.canEnchantItem(suit.getItem());
    }

    /** A book may carry other enchantments too. The anvil leaves those out. */
    public static boolean acceptsBook(ItemStack suit, ItemStack book) {
        for (Enchantment enchantment : EnchantmentHelper.getEnchantments(book).keySet())
            if (accepts(suit, enchantment)) return true;
        return false;
    }
}
