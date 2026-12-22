package armorindication.util;

import armorindication.config.ModConfig;
import armorindication.render.ArmorTextureVariant;
import java.util.Locale;
import java.util.OptionalLong;
import net.minecraft.component.DataComponentTypes;
import net.minecraft.component.type.LoreComponent;
import net.minecraft.item.ItemStack;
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
        Match armor = armorMatch(stack);
        return armor != null ? armor : searchMatch(stack);
    }

    /** Any item whose name contains one of the comma separated search words. */
    private static Match searchMatch(ItemStack stack) {
        ModConfig config = ModConfig.get();
        if (!config.search || config.searchName == null || config.searchName.isBlank()) {
            return null;
        }
        String name = normalize(stack.getName().getString());
        boolean found = false;
        for (String word : normalize(config.searchName).split(",")) {
            if (!word.isBlank() && name.contains(word.trim())) {
                found = true;
                break;
            }
        }
        if (!found) {
            return null;
        }
        OptionalLong price = lotPrice(stack);
        if (price.isEmpty() || (config.searchPrice > 0 && price.getAsLong() > config.searchPrice)) {
            return null;
        }
        return new Match(0xFFAA33FF, price.getAsLong());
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
