package armorindication.util;

import armorindication.config.ModConfig;
import armorindication.render.ArmorTextureVariant;
import java.util.List;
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
        LoreComponent lore = stack.get(DataComponentTypes.LORE);
        if (lore == null) {
            return null;
        }
        List<String> lines = lore.lines().stream().map(Text::getString).toList();
        OptionalLong price = PriceParser.fromLore(lines);
        long general = mending ? config.maxPriceMending : config.maxPriceNoMending;
        long limit = pieceLimit > 0 ? pieceLimit : general;
        if (price.isEmpty() || (limit > 0 && price.getAsLong() > limit)) {
            return null;
        }
        return new Match(mending ? 0xFF33FF55 : 0xFF33CCFF, price.getAsLong());
    }
}
