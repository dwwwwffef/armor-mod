package armorindication.util;

import armorindication.config.ModConfig;
import armorindication.render.ArmorTextureVariant;
import java.util.List;
import java.util.OptionalLong;
import net.minecraft.component.DataComponentTypes;
import net.minecraft.component.type.LoreComponent;
import net.minecraft.item.ItemStack;
import net.minecraft.text.Text;

public final class AuctionHighlighter {
    private AuctionHighlighter() {
    }

    /** ARGB colour for a cheap enough lot, or 0 when the slot must not be highlighted. */
    public static int color(ItemStack stack) {
        ArmorTextureVariant variant = NetheriteArmorEnchantmentUtil.enchantmentVariant(stack);
        if (!variant.isCustom()) {
            return 0;
        }
        ModConfig config = ModConfig.get();
        boolean mending = variant == ArmorTextureVariant.SPECIAL_MENDING;
        if (mending ? !config.highlightMending : !config.highlightNoMending) {
            return 0;
        }
        LoreComponent lore = stack.get(DataComponentTypes.LORE);
        if (lore == null) {
            return 0;
        }
        List<String> lines = lore.lines().stream().map(Text::getString).toList();
        OptionalLong price = PriceParser.fromLore(lines);
        long limit = mending ? config.maxPriceMending : config.maxPriceNoMending;
        if (price.isEmpty() || (limit > 0 && price.getAsLong() > limit)) {
            return 0;
        }
        return mending ? 0xFF33FF55 : 0xFF33CCFF;
    }
}
