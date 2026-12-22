package armorindication.screen;

import armorindication.config.ModConfig;
import armorindication.parser.PriceAnalyzer;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.gui.screen.Screen;
import net.minecraft.client.gui.widget.ButtonWidget;
import net.minecraft.text.Text;

/** Saved suggested prices, newest first. */
public final class DealsScreen extends Screen {
    private static final int ROW = 24;
    private final Screen parent;
    private int page;

    public DealsScreen(Screen parent) {
        super(Text.literal("Список скидок"));
        this.parent = parent;
    }

    private int perPage() {
        return Math.max(1, (height - 70) / ROW);
    }

    private int pages() {
        return Math.max(1, (ModConfig.get().deals.size() + perPage() - 1) / perPage());
    }

    @Override
    protected void init() {
        ModConfig config = ModConfig.get();
        page = Math.max(0, Math.min(page, pages() - 1));
        for (int i = 0; i < perPage(); i++) {
            int index = page * perPage() + i;
            if (index >= config.deals.size()) {
                break;
            }
            button("✕", width / 2 + 135, 30 + i * ROW, 20, () -> {
                config.deals.remove(index);
                ModConfig.save();
                clearAndInit();
            });
        }
        int y = height - 26;
        button("<", width / 2 - 155, y, 30, () -> {
            page--;
            clearAndInit();
        });
        button(">", width / 2 - 121, y, 30, () -> {
            page++;
            clearAndInit();
        });
        button("Очистить всё", width / 2 - 75, y, 110, () -> {
            config.deals.clear();
            ModConfig.save();
            clearAndInit();
        });
        button("Назад", width / 2 + 45, y, 110, this::close);
    }

    private void button(String label, int x, int y, int w, Runnable action) {
        addDrawableChild(ButtonWidget.builder(Text.literal(label), b -> action.run())
                .dimensions(x, y, w, 20).build());
    }

    @Override
    public void render(DrawContext context, int mouseX, int mouseY, float delta) {
        super.render(context, mouseX, mouseY, delta);
        ModConfig config = ModConfig.get();
        context.drawCenteredTextWithShadow(textRenderer,
                Text.literal("Список скидок " + (page + 1) + "/" + pages()), width / 2, 12, 0xFFFFFFFF);
        if (config.deals.isEmpty()) {
            context.drawCenteredTextWithShadow(textRenderer, Text.literal("Пока пусто"), width / 2, 50, 0xFFAAAAAA);
        }
        for (int i = 0; i < perPage(); i++) {
            int index = page * perPage() + i;
            if (index >= config.deals.size()) {
                break;
            }
            ModConfig.Deal deal = config.deals.get(index);
            int y = 30 + i * ROW;
            String first = deal.name() + ": " + PriceAnalyzer.money(deal.suggested());
            String second = "средняя " + PriceAnalyzer.money(deal.average()) + ", -" + deal.discount()
                    + "%, лотов " + deal.lots();
            context.drawTextWithShadow(textRenderer, Text.literal(textRenderer.trimToWidth(first, 280)),
                    width / 2 - 150, y + 1, 0xFF55FF55);
            context.drawTextWithShadow(textRenderer, Text.literal(textRenderer.trimToWidth(second, 280)),
                    width / 2 - 150, y + 11, 0xFFAAAAAA);
        }
    }

    @Override
    public void close() {
        client.setScreen(parent);
    }
}
