package autoeat;

import net.minecraft.block.entity.LootableContainerBlockEntity;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.gui.screen.Screen;
import net.minecraft.client.gui.widget.ButtonWidget;
import net.minecraft.client.gui.widget.TextFieldWidget;
import net.minecraft.text.Text;
import net.minecraft.util.hit.BlockHitResult;
import net.minecraft.util.hit.HitResult;
import net.minecraft.util.math.BlockPos;

import java.util.function.Consumer;

public class StorageScreen extends Screen {
    private final Screen parent;
    private String message = "";

    public StorageScreen(Screen parent) {
        super(Text.literal("Склад в сундуки"));
        this.parent = parent;
    }

    @Override
    protected void init() {
        Config c = Config.get();
        int x = width / 2 - 100;
        button(x, 22, 200, "Склад: " + (c.storage ? "ВКЛ" : "ВЫКЛ"), () -> c.storage = !c.storage);
        button(x, 44, 98, "Слотов -1", () -> c.slots = Math.max(1, c.slots - 1));
        button(x + 102, 44, 98, "Слотов +1", () -> c.slots = Math.min(27, c.slots + 1));
        button(x, 66, 200, "Только из города вардена: " + (c.cityOnly ? "ДА" : "НЕТ"), () -> c.cityOnly = !c.cityOnly);
        field(x + 55, 90, c.command1, v -> c.command1 = v);
        field(x + 55, 112, c.command2, v -> c.command2 = v);
        button(x, 134, 200, "Добавить сундук, на который смотрю", this::addChest);
        button(x, 156, 200, "Удалить все сундуки", () -> {
            c.chests.clear();
            message = "Список сундуков очищен";
        });
        button(x, 178, 200, "Назад", this::close);
    }

    private void addChest() {
        HitResult hit = client.crosshairTarget;
        if (!(hit instanceof BlockHitResult block) || hit.getType() != HitResult.Type.BLOCK
                || !(client.world.getBlockEntity(block.getBlockPos()) instanceof LootableContainerBlockEntity)) {
            message = "Сначала наведи прицел на сундук, потом открой меню";
            return;
        }
        BlockPos p = block.getBlockPos();
        Config.Chest chest = new Config.Chest(Storage.worldKey(client), p.getX(), p.getY(), p.getZ());
        if (!Config.get().chests.contains(chest)) Config.get().chests.add(chest);
        message = "Сундук добавлен";
    }

    private void field(int x, int y, String value, Consumer<String> set) {
        TextFieldWidget field = new TextFieldWidget(textRenderer, x, y, 145, 18, Text.empty());
        field.setMaxLength(100);
        field.setText(value);
        field.setChangedListener(set);
        addDrawableChild(field);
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
        int x = width / 2 - 100;
        context.drawCenteredTextWithShadow(textRenderer,
                "Складывать при " + c.slots + " слотах · сундуков: " + c.chests.size(), width / 2, 8, 0xFFFFFFFF);
        context.drawTextWithShadow(textRenderer, "Команда 1", x, 95, 0xFFCCCCCC);
        context.drawTextWithShadow(textRenderer, "Команда 2", x, 117, 0xFFCCCCCC);
        context.drawCenteredTextWithShadow(textRenderer, message, width / 2, 204, 0xFFFFFF55);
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
