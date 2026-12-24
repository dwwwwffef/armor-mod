package wardenchests;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.gui.screen.Screen;
import net.minecraft.client.gui.widget.ButtonWidget;
import net.minecraft.client.gui.widget.TextFieldWidget;
import net.minecraft.item.ItemStack;
import net.minecraft.registry.Registries;
import net.minecraft.text.Text;
import net.minecraft.util.Identifier;

/** The list of valuable items and the settings of taking them. */
public final class LootScreen extends Screen {
    private static final int ROW = 22;
    private final Screen parent;
    private int page;

    public LootScreen(Screen parent) {
        super(Text.literal("Ценные вещи"));
        this.parent = parent;
    }

    private List<Map.Entry<String, String>> items() {
        return new ArrayList<>(ChestConfig.get().valuables.entrySet());
    }

    private int perPage() {
        return Math.max(1, (height - 84) / ROW);
    }

    private int pages() {
        return Math.max(1, (items().size() + perPage() - 1) / perPage());
    }

    @Override
    protected void init() {
        ChestConfig c = ChestConfig.get();
        page = Math.min(page, pages() - 1);
        int left = width / 2 - 140;
        addDrawableChild(ButtonWidget.builder(Loot.autoLabel(), b -> {
            c.autoLoot = !c.autoLoot;
            b.setMessage(Loot.autoLabel());
        }).dimensions(left, 22, 100, 20).build());
        TextFieldWidget delay = new TextFieldWidget(textRenderer, left + 180, 23, 50, 18, Text.literal("Задержка"));
        delay.setMaxLength(5);
        delay.setText(String.valueOf(c.lootDelay));
        delay.setChangedListener(text -> {
            if (text.matches("\\d{1,5}")) {
                c.lootDelay = Math.max(50, Integer.parseInt(text));
            }
        });
        addDrawableChild(delay);
        List<Map.Entry<String, String>> items = items();
        for (int i = 0; i < perPage() && page * perPage() + i < items.size(); i++) {
            String key = items.get(page * perPage() + i).getKey();
            addDrawableChild(ButtonWidget.builder(Text.literal("§cУбрать"), b -> {
                c.valuables.remove(key);
                clearAndInit();
            }).dimensions(left + 222, 48 + i * ROW, 58, 20).build());
        }
        int y = height - 26;
        button("<", left, y, 30, () -> {
            page = Math.max(0, page - 1);
            clearAndInit();
        });
        button(">", left + 32, y, 30, () -> {
            page = Math.min(pages() - 1, page + 1);
            clearAndInit();
        });
        button("Из руки", left + 66, y, 70, () -> {
            Loot.rememberHand(client);
            clearAndInit();
        });
        button("Очистить всё", left + 138, y, 80, () -> {
            c.valuables.clear();
            clearAndInit();
        });
        button("Назад", left + 222, y, 58, this::close);
    }

    private void button(String label, int x, int y, int w, Runnable action) {
        addDrawableChild(ButtonWidget.builder(Text.literal(label), b -> action.run())
                .dimensions(x, y, w, 20).build());
    }

    @Override
    public void render(DrawContext context, int mouseX, int mouseY, float delta) {
        super.render(context, mouseX, mouseY, delta);
        int left = width / 2 - 140;
        List<Map.Entry<String, String>> items = items();
        context.drawCenteredTextWithShadow(textRenderer,
                Text.literal("Ценные вещи: " + items.size() + "  (" + (page + 1) + "/" + pages() + ")"),
                width / 2, 8, 0xFFFFFFFF);
        context.drawTextWithShadow(textRenderer, Text.literal("Задержка, мс"), left + 108, 28, 0xFFCCCCCC);
        if (items.isEmpty()) {
            context.drawCenteredTextWithShadow(textRenderer,
                    Text.literal("Пусто: открой сундук и нажми «Запомнить всё»"), width / 2, 56, 0xFFAAAAAA);
        }
        for (int i = 0; i < perPage() && page * perPage() + i < items.size(); i++) {
            Map.Entry<String, String> item = items.get(page * perPage() + i);
            int top = 48 + i * ROW;
            Identifier id = Identifier.tryParse(item.getKey().substring(0, item.getKey().indexOf('|')));
            if (id != null) {
                context.drawItem(new ItemStack(Registries.ITEM.get(id)), left, top + 2);
            }
            context.drawTextWithShadow(textRenderer,
                    Text.literal(textRenderer.trimToWidth(item.getValue(), 195)), left + 20, top + 6, 0xFFFFFFFF);
        }
    }

    @Override
    public void close() {
        ChestConfig.save();
        client.setScreen(parent);
    }
}
