package wardenchests;

import java.util.Comparator;
import java.util.List;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.gui.screen.Screen;
import net.minecraft.client.gui.widget.ButtonWidget;
import net.minecraft.text.Text;

/** Trial chests from every anarchy that has been visited. */
public final class TrialScreen extends Screen {
    private static final int ROW = 22;
    private final Screen parent;
    private int page;

    public TrialScreen(Screen parent) {
        super(Text.literal("Сундуки испытаний: все анархии"));
        this.parent = parent;
    }

    /** Open chests first, the one closing soonest on top; closed for good ones go last. */
    private static List<ChestConfig.Chest> trials() {
        long now = System.currentTimeMillis();
        return ChestConfig.get().chests.stream()
                .filter(c -> (c.trial || "ender".equals(c.kind)) && ChestTracker.shown(c))
                .sorted(Comparator
                        .<ChestConfig.Chest>comparingInt(c -> ChestTracker.keyTrial(c) ? 0 : 1)
                        .thenComparingInt(c -> c.open ? (c.readyAt > now ? 0 : 2) : 1)
                        .thenComparingLong(c -> c.readyAt))
                .toList();
    }

    private int perPage() {
        return Math.max(1, (height - 66) / ROW);
    }

    private int pages() {
        return Math.max(1, (trials().size() + perPage() - 1) / perPage());
    }

    @Override
    protected void init() {
        int y = height - 26;
        button("<", width / 2 - 128, y, 40, () -> page = Math.max(0, page - 1));
        button(">", width / 2 - 84, y, 40, () -> page = Math.min(pages() - 1, page + 1));
        button("Назад", width / 2 + 2, y, 126, this::close);
    }

    private void button(String label, int x, int y, int w, Runnable action) {
        addDrawableChild(ButtonWidget.builder(Text.literal(label), b -> action.run())
                .dimensions(x, y, w, 20).build());
    }

    @Override
    public void render(DrawContext context, int mouseX, int mouseY, float delta) {
        super.render(context, mouseX, mouseY, delta);
        List<ChestConfig.Chest> list = trials();
        page = Math.min(page, pages() - 1);
        context.drawCenteredTextWithShadow(textRenderer,
                Text.literal("Испытания, все анархии  " + (page + 1) + "/" + pages()), width / 2, 10, 0xFFFFFFFF);
        if (list.isEmpty()) {
            context.drawCenteredTextWithShadow(textRenderer, Text.literal("Пока пусто"), width / 2, 40, 0xFFAAAAAA);
        }
        int left = width / 2 - 140;
        for (int i = 0; i < perPage() && page * perPage() + i < list.size(); i++) {
            ChestConfig.Chest chest = list.get(page * perPage() + i);
            int top = 24 + i * ROW;
            int at = chest.world.lastIndexOf('#');
            String anarchy = at < 0 ? "без номера" : "Ан-" + chest.world.substring(at + 1);
            String state = ChestTracker.status(chest);
            boolean running = chest.readyAt > System.currentTimeMillis();
            if (running) {
                state = chest.open
                        ? "закроется через " + state.replace("ОТКРЫТ ", "")
                        : "откроется через " + state;
            }
            context.fill(left, top, left + 280, top + ROW - 2, 0x60101418);
            context.fill(left, top, left + 2, top + ROW - 2, ChestTracker.kindColor(chest));
            context.drawItem(ChestTracker.icon(chest), left + 5, top + 2);
            context.drawTextWithShadow(textRenderer, Text.literal(anarchy), left + 26, top + 2,
                    ChestTracker.kindColor(chest));
            context.drawTextWithShadow(textRenderer, Text.literal(chest.x + " " + chest.y + " " + chest.z),
                    left + 26, top + 11, 0xFF8A979D);
            context.drawTextWithShadow(textRenderer, Text.literal(state),
                    left + 275 - textRenderer.getWidth(state), top + 6, 0xFFFFFFFF);
        }
    }

    @Override
    public void close() {
        client.setScreen(parent);
    }
}
