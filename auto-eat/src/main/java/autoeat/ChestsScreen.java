package autoeat;

import net.minecraft.block.entity.LootableContainerBlockEntity;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.gui.screen.Screen;
import net.minecraft.client.gui.widget.ButtonWidget;
import net.minecraft.text.Text;
import net.minecraft.util.hit.BlockHitResult;
import net.minecraft.util.hit.HitResult;
import net.minecraft.util.math.BlockPos;

public class ChestsScreen extends Screen {
    private final Screen parent;
    private String message = "";

    public ChestsScreen(Screen parent) {
        super(Text.literal("Сундуки"));
        this.parent = parent;
    }

    @Override
    protected void init() {
        Config c = Config.get();
        int x = width / 2 - 100;
        button(x, 34, 200, "Это сундук БАЗА (еда и зелья)", () -> add(true));
        button(x, 56, 200, "Это сундук СКЛАД (складывать)", () -> add(false));
        button(x, 78, 98, "Еды -4", () -> c.foodTarget = Math.max(4, c.foodTarget - 4));
        button(x + 102, 78, 98, "Еды +4", () -> c.foodTarget = Math.min(64, c.foodTarget + 4));
        button(x, 100, 98, "Зелий -1", () -> c.potionTarget = Math.max(1, c.potionTarget - 1));
        button(x + 102, 100, 98, "Зелий +1", () -> c.potionTarget = Math.min(9, c.potionTarget + 1));
        button(x, 122, 200, "Забыть, какие склады полные", () -> {
            c.fullChests.clear();
            message = "Все склады снова считаются свободными";
        });
        button(x, 144, 200, "Удалить все сундуки", () -> {
            c.chests.clear();
            c.baseChests.clear();
            c.fullChests.clear();
            message = "Список сундуков очищен";
        });
        button(x, 166, 200, "Назад", this::close);
    }

    private void add(boolean base) {
        HitResult hit = client.crosshairTarget;
        if (!(hit instanceof BlockHitResult block) || hit.getType() != HitResult.Type.BLOCK
                || !(client.world.getBlockEntity(block.getBlockPos()) instanceof LootableContainerBlockEntity)) {
            message = "Сначала наведи прицел на сундук, потом открой меню";
            return;
        }
        Config c = Config.get();
        BlockPos p = block.getBlockPos();
        Config.Chest chest = new Config.Chest(Storage.worldKey(client), p.getX(), p.getY(), p.getZ());
        c.chests.remove(chest);
        c.baseChests.remove(chest);
        c.fullChests.remove(chest);
        (base ? c.baseChests : c.chests).add(chest);
        message = base ? "Добавлен сундук базы" : "Добавлен сундук склада";
    }

    private void button(int x, int y, int w, String label, Runnable action) {
        addDrawableChild(ButtonWidget.builder(Text.literal(label), b -> {
            action.run();
            Config.save();
            if (client.currentScreen == this) clearAndInit();
        }).dimensions(x, y, w, 20).build());
    }

    @Override
    public void render(DrawContext context, int mouseX, int mouseY, float delta) {
        super.render(context, mouseX, mouseY, delta);
        Config c = Config.get();
        context.drawCenteredTextWithShadow(textRenderer, "База: " + c.baseChests.size() + " · склад: "
                + c.chests.size() + " (полных " + c.fullChests.size() + ")", width / 2, 8, 0xFFFFFFFF);
        context.drawCenteredTextWithShadow(textRenderer, "Брать до: еды " + c.foodTarget + ", зелий "
                + c.potionTarget, width / 2, 20, 0xFFCCCCCC);
        context.drawCenteredTextWithShadow(textRenderer, message, width / 2, 192, 0xFFFFFF55);
    }

    @Override
    public void close() {
        Config.save();
        client.setScreen(parent);
    }

    @Override
    public boolean shouldPause() {
        return false;
    }
}
