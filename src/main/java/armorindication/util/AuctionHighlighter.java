package armorindication.util;

import armorindication.config.ModConfig;
import armorindication.render.ArmorTextureVariant;
import java.util.Locale;
import java.util.OptionalLong;
import net.minecraft.component.DataComponentTypes;
import net.minecraft.component.type.ItemEnchantmentsComponent;
import net.minecraft.component.type.LoreComponent;
import net.minecraft.enchantment.Enchantments;
import net.minecraft.item.ItemStack;
import net.minecraft.item.Items;
import net.minecraft.registry.tag.ItemTags;
import net.minecraft.text.Text;

public final class AuctionHighlighter {
    private AuctionHighlighter() {
    }

    /** A lot that matches the settings. */
    public record Match(int color, long price) {
    }

    /** ARGB colour for a matching lot, or 0 when the slot must not be highlighted. */
    public static int color(ItemStack stack) {
        Match match = match(stack);
        return match == null ? 0 : match.color();
    }

    public static Match match(ItemStack stack) {
        if (!ModConfig.get().enabled || stack.isEmpty()) {
            return null;
        }
        Match match = armorMatch(stack);
        if (match == null) {
            match = weaponMatch(stack);
        }
        if (match == null) {
            match = armorNameMatch(stack);
        }
        return match != null ? match : priceOnlyMatch(stack);
    }

    private static Match weaponMatch(ItemStack stack) {
        ModConfig config = ModConfig.get();
        boolean isSword = stack.isIn(ItemTags.SWORDS);
        if (isSword ? !config.sword : !(stack.isOf(Items.CROSSBOW) && config.crossbow)) {
            return null;
        }
        ItemEnchantmentsComponent enchantments = stack.getEnchantments();
        int main = NetheriteArmorEnchantmentUtil.getLevel(enchantments,
                isSword ? Enchantments.SHARPNESS : Enchantments.QUICK_CHARGE);
        int unbreaking = NetheriteArmorEnchantmentUtil.getLevel(enchantments, Enchantments.UNBREAKING);
        if (main < (isSword ? config.swordSharpness : config.crossbowQuickCharge)
                || unbreaking < (isSword ? config.swordUnbreaking : config.crossbowUnbreaking)) {
            return null;
        }
        boolean mending = NetheriteArmorEnchantmentUtil.getLevel(enchantments, Enchantments.MENDING) > 0;
        boolean wanted = mending
                ? (isSword ? config.swordMending : config.crossbowMending)
                : (isSword ? config.swordNoMending : config.crossbowNoMending);
        if (!wanted) {
            return null;
        }
        return priced(stack, isSword ? config.swordPrice : config.crossbowPrice,
                mending ? 0xFF33FF55 : 0xFF33CCFF);
    }

    /** Armour whose name contains one of the comma separated search words. */
    private static Match armorNameMatch(ItemStack stack) {
        ModConfig config = ModConfig.get();
        if (!config.search || config.searchName == null || config.searchName.isBlank() || !wantedArmor(stack)) {
            return null;
        }
        String name = normalize(stack.getName().getString());
        for (String word : normalize(config.searchName).split(",")) {
            if (!word.isBlank() && name.contains(word.trim())) {
                return priced(stack, config.searchPrice, 0xFFAA33FF);
            }
        }
        return null;
    }

    /** Any item at all that is cheap enough. */
    private static Match priceOnlyMatch(ItemStack stack) {
        ModConfig config = ModConfig.get();
        if (!config.anyItem || config.anyItemPrice <= 0) {
            return null;
        }
        return priced(stack, config.anyItemPrice, 0xFFAA33FF);
    }

    private static boolean wantedArmor(ItemStack stack) {
        ModConfig config = ModConfig.get();
        return (config.helmet && stack.isIn(ItemTags.HEAD_ARMOR))
                || (config.chestplate && stack.isIn(ItemTags.CHEST_ARMOR))
                || (config.leggings && stack.isIn(ItemTags.LEG_ARMOR))
                || (config.boots && stack.isIn(ItemTags.FOOT_ARMOR));
    }

    private static Match priced(ItemStack stack, long limit, int color) {
        OptionalLong price = lotPrice(stack);
        if (price.isEmpty() || (limit > 0 && price.getAsLong() > limit)) {
            return null;
        }
        return new Match(color, price.getAsLong());
    }

    private static String normalize(String text) {
        return text.replaceAll("§.", "").toLowerCase(Locale.ROOT).replace('ё', 'е');
    }

    private static OptionalLong lotPrice(ItemStack stack) {
        LoreComponent lore = stack.get(DataComponentTypes.LORE);
        if (lore == null) {
            return OptionalLong.empty();
        }
        return PriceParser.fromLore(lore.lines().stream().map(Text::getString).toList());
    }

    private static Match armorMatch(ItemStack stack) {
        ArmorTextureVariant variant = NetheriteArmorEnchantmentUtil.enchantmentVariant(stack);
        if (!variant.isCustom()) {
            return null;
        }
        ModConfig config = ModConfig.get();
        boolean mending = variant == ArmorTextureVariant.SPECIAL_MENDING;
        if (mending ? !config.highlightMending : !config.highlightNoMending) {
            return null;
        }
        long pieceLimit;
        if (stack.isIn(ItemTags.HEAD_ARMOR)) {
            if (!config.helmet) {
                return null;
            }
            pieceLimit = config.helmetPrice;
        } else if (stack.isIn(ItemTags.CHEST_ARMOR)) {
            if (!config.chestplate) {
                return null;
            }
            pieceLimit = config.chestplatePrice;
        } else if (stack.isIn(ItemTags.LEG_ARMOR)) {
            if (!config.leggings) {
                return null;
            }
            pieceLimit = config.leggingsPrice;
        } else if (stack.isIn(ItemTags.FOOT_ARMOR)) {
            if (!config.boots) {
                return null;
            }
            pieceLimit = config.bootsPrice;
        } else {
            return null;
        }
        OptionalLong price = lotPrice(stack);
        long general = mending ? config.maxPriceMending : config.maxPriceNoMending;
        long limit = pieceLimit > 0 ? pieceLimit : general;
        if (price.isEmpty() || (limit > 0 && price.getAsLong() > limit)) {
            return null;
        }
        return new Match(mending ? 0xFF33FF55 : 0xFF33CCFF, price.getAsLong());
    }
}
