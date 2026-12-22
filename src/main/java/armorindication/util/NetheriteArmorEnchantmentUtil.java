package armorindication.util;

import armorindication.config.ModConfig;
import armorindication.render.ArmorTextureVariant;
import java.util.Set;
import net.minecraft.component.type.ItemEnchantmentsComponent;
import net.minecraft.enchantment.Enchantment;
import net.minecraft.enchantment.Enchantments;
import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;
import net.minecraft.item.Items;
import net.minecraft.registry.RegistryKey;
import net.minecraft.registry.entry.RegistryEntry;

public final class NetheriteArmorEnchantmentUtil {
    private static final Set<Item> SUPPORTED_ITEMS = Set.of(
            Items.NETHERITE_HELMET, Items.NETHERITE_CHESTPLATE,
            Items.NETHERITE_LEGGINGS, Items.NETHERITE_BOOTS);

    private NetheriteArmorEnchantmentUtil() {
    }

    /** Variant for any item with Protection V and Unbreaking V. */
    public static ArmorTextureVariant enchantmentVariant(ItemStack stack) {
        if (stack.isEmpty()) {
            return ArmorTextureVariant.NONE;
        }
        ItemEnchantmentsComponent enchantments = stack.getEnchantments();
        if (getLevel(enchantments, Enchantments.PROTECTION) != 5
                || getLevel(enchantments, Enchantments.UNBREAKING) != 5) {
            return ArmorTextureVariant.NONE;
        }
        if (ModConfig.get().skipThorns && getLevel(enchantments, Enchantments.THORNS) > 0) {
            return ArmorTextureVariant.NONE;
        }
        return getLevel(enchantments, Enchantments.MENDING) > 0
                ? ArmorTextureVariant.SPECIAL_MENDING : ArmorTextureVariant.SPECIAL;
    }

    public static ArmorTextureVariant resolveTextureVariant(ItemStack stack) {
        return SUPPORTED_ITEMS.contains(stack.getItem()) ? enchantmentVariant(stack) : ArmorTextureVariant.NONE;
    }

    private static int getLevel(ItemEnchantmentsComponent component, RegistryKey<Enchantment> key) {
        for (var entry : component.getEnchantmentEntries()) {
            RegistryEntry<Enchantment> enchantment = entry.getKey();
            if (enchantment.matchesKey(key)) {
                return entry.getIntValue();
            }
        }
        return 0;
    }
}
