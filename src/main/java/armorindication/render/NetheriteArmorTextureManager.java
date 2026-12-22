package armorindication.render;

import armorindication.ArmorIndicationClient;
import armorindication.config.ModConfig;
import armorindication.util.NetheriteArmorEnchantmentUtil;
import java.util.Map;
import java.util.Optional;
import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;
import net.minecraft.item.Items;
import net.minecraft.util.Identifier;

public final class NetheriteArmorTextureManager {
    private static final Map<Item, String> NAMES = Map.of(
            Items.NETHERITE_HELMET, "netherite_helmet",
            Items.NETHERITE_CHESTPLATE, "netherite_chestplate",
            Items.NETHERITE_LEGGINGS, "netherite_leggings",
            Items.NETHERITE_BOOTS, "netherite_boots");

    private NetheriteArmorTextureManager() {
    }

    public static Optional<Identifier> getReplacementTexture(ItemStack stack) {
        if (!ModConfig.get().enabled || !ModConfig.get().icons) {
            return Optional.empty();
        }
        ArmorTextureVariant variant = NetheriteArmorEnchantmentUtil.resolveTextureVariant(stack);
        String name = NAMES.get(stack.getItem());
        if (!variant.isCustom() || name == null) {
            return Optional.empty();
        }
        String suffix = variant == ArmorTextureVariant.SPECIAL_MENDING ? "_special_mending" : "_special";
        return Optional.of(Identifier.of(ArmorIndicationClient.MOD_ID, "textures/item/" + name + suffix + ".png"));
    }
}
