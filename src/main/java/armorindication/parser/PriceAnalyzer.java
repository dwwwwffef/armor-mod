package armorindication.parser;

import armorindication.config.ModConfig;
import armorindication.util.AuctionHighlighter;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.OptionalLong;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.font.TextRenderer;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.sound.PositionedSoundInstance;
import net.minecraft.component.DataComponentTypes;
import net.minecraft.item.ItemStack;
import net.minecraft.screen.slot.Slot;
import net.minecraft.sound.SoundEvents;
import net.minecraft.text.OrderedText;
import net.minecraft.text.Text;

/** Averages the asking prices of one item on the open auction page. */
public final class PriceAnalyzer {
    private static final int MAX_DEALS = 100;
    private static String message;
    private static long messageUntil;

    private PriceAnalyzer() {
    }

    public static void analyze(List<Slot> slots, Slot focused) {
        if (focused == null || focused.getStack().isEmpty()) {
            show("Наведите курсор на предмет на аукционе");
            return;
        }
        ModConfig config = ModConfig.get();
        ItemStack target = focused.getStack();
        List<Long> prices = new ArrayList<>();
        for (Slot slot : slots) {
            ItemStack stack = slot.getStack();
            if (stack.isEmpty() || !same(target, stack, config.parserSameEnchants)) {
                continue;
            }
            OptionalLong price = AuctionHighlighter.lotPrice(stack);
            if (price.isPresent()) {
                prices.add(price.getAsLong() / Math.max(1, stack.getCount()));
            }
        }
        String name = target.getName().getString().replaceAll("§.", "");
        if (prices.isEmpty()) {
            show(name + ": на странице нет лотов с ценой");
            return;
        }
        // Lots far from the median are usually bait and would spoil the average.
        Collections.sort(prices);
        long median = prices.get(prices.size() / 2);
        List<Long> usual = prices.stream().filter(p -> p >= median / 3 && p / 3 <= median).toList();
        long average = Math.round(usual.stream().mapToLong(Long::longValue).average().orElse(median));
        int discount = Math.max(0, Math.min(99, config.discount));
        long suggested = Math.round(average * (100 - discount) / 100.0);

        String key = name + "|" + target.getItem() + (config.parserSameEnchants ? "|" + target.getEnchantments() : "");
        config.deals.removeIf(deal -> deal.key().equals(key));
        config.deals.add(0, new ModConfig.Deal(key, name, average, discount, suggested, usual.size()));
        while (config.deals.size() > MAX_DEALS) {
            config.deals.remove(config.deals.size() - 1);
        }
        ModConfig.save();
        show(name + "\nСредняя: " + money(average) + "\nЛотов: " + usual.size()
                + "\nСо скидкой " + discount + "%: " + money(suggested));
    }

    public static String money(long value) {
        return String.format(Locale.US, "%,d", value);
    }

    private static boolean same(ItemStack a, ItemStack b, boolean enchants) {
        return a.getItem() == b.getItem()
                && a.getName().getString().equals(b.getName().getString())
                && Objects.equals(a.get(DataComponentTypes.POTION_CONTENTS), b.get(DataComponentTypes.POTION_CONTENTS))
                && (!enchants || Objects.equals(a.getEnchantments(), b.getEnchantments()));
    }

    private static void show(String text) {
        message = text;
        int seconds = Math.max(1, ModConfig.get().parserSeconds);
        messageUntil = System.currentTimeMillis() + seconds * 1000L;
        MinecraftClient.getInstance().getSoundManager()
                .play(PositionedSoundInstance.ui(SoundEvents.UI_BUTTON_CLICK, 1.0F));
    }

    /** Box to the left of the container, so it never covers the chest. */
    public static void renderNotice(DrawContext context, int containerX, int containerY) {
        ModConfig config = ModConfig.get();
        if (!config.enabled || !config.parser || message == null || System.currentTimeMillis() > messageUntil) {
            return;
        }
        TextRenderer font = MinecraftClient.getInstance().textRenderer;
        int width = Math.max(80, Math.min(150, containerX - 12));
        List<OrderedText> lines = new ArrayList<>();
        for (String part : message.split("\n")) {
            lines.addAll(font.wrapLines(Text.literal(part), width));
        }
        int left = Math.max(5, containerX - width - 7);
        int top = Math.max(5, containerY + 10);
        int bottom = top + lines.size() * 10;
        context.fill(left - 4, top - 4, left + width + 4, bottom + 3, 0xFFFFC000);
        context.fill(left - 3, top - 3, left + width + 3, bottom + 2, 0xF0101020);
        for (int i = 0; i < lines.size(); i++) {
            context.drawTextWithShadow(font, lines.get(i), left, top + i * 10, 0xFFFFFFFF);
        }
    }
}
