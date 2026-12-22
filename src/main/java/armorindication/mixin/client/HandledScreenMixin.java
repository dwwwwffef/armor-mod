package armorindication.mixin.client;

import armorindication.ArmorIndicationClient;
import armorindication.config.ModConfig;
import armorindication.parser.PriceAnalyzer;
import armorindication.render.NetheriteArmorTextureManager;
import armorindication.util.AuctionHighlighter;
import java.util.HashSet;
import java.util.Locale;
import java.util.Optional;
import java.util.Set;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.input.KeyInput;
import net.minecraft.client.sound.PositionedSoundInstance;
import net.minecraft.screen.ScreenHandler;
import net.minecraft.sound.SoundEvents;
import net.minecraft.text.Text;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import net.minecraft.client.gl.RenderPipelines;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.gui.screen.ingame.HandledScreen;
import net.minecraft.item.ItemStack;
import net.minecraft.screen.slot.Slot;
import net.minecraft.util.Identifier;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.Redirect;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(HandledScreen.class)
public abstract class HandledScreenMixin {
    @Shadow protected int x;
    @Shadow protected Slot focusedSlot;
    @Shadow protected int y;
    @Shadow protected int backgroundWidth;
    @Shadow @Final protected ScreenHandler handler;

    /** Lots already announced on this screen, so the sound plays once for each. */
    @Unique private final Set<String> armorIndication$announced = new HashSet<>();

    @Inject(method = "keyPressed", at = @At("HEAD"), cancellable = true)
    private void armorIndication$parsePrice(KeyInput input, CallbackInfoReturnable<Boolean> cir) {
        ModConfig config = ModConfig.get();
        if (config.enabled && config.parser && ArmorIndicationClient.parseKey.matchesKey(input)) {
            PriceAnalyzer.analyze(handler.slots, focusedSlot);
            cir.setReturnValue(true);
        }
    }

    @Inject(method = "render", at = @At("TAIL"))
    private void armorIndication$parserNotice(DrawContext context, int mouseX, int mouseY, float delta, CallbackInfo ci) {
        PriceAnalyzer.renderNotice(context, x, y);
    }

    @Inject(method = "render", at = @At("TAIL"))
    private void armorIndication$notice(DrawContext context, int mouseX, int mouseY, float delta, CallbackInfo ci) {
        ModConfig config = ModConfig.get();
        if (!config.enabled || (!config.notify && !config.sound)) {
            return;
        }
        int count = 0;
        long cheapest = Long.MAX_VALUE;
        boolean fresh = false;
        for (Slot slot : handler.slots) {
            AuctionHighlighter.Match match = AuctionHighlighter.match(slot.getStack());
            if (match == null) {
                continue;
            }
            count++;
            cheapest = Math.min(cheapest, match.price());
            fresh |= armorIndication$announced.add(slot.id + ":" + slot.getStack().getItem() + ":" + match.price());
        }
        if (count == 0) {
            return;
        }
        MinecraftClient client = MinecraftClient.getInstance();
        if (fresh && config.sound) {
            client.getSoundManager().play(PositionedSoundInstance.ui(SoundEvents.ENTITY_PLAYER_LEVELUP, 1.0F));
        }
        if (!config.notify) {
            return;
        }
        String text = "★ НАЙДЕНО: " + count + "  от " + String.format(Locale.US, "%,d", cheapest) + " ★";
        int textWidth = client.textRenderer.getWidth(text);
        int screenWidth = context.getScaledWindowWidth();
        // Above the container; at the very top of the window when there is little room.
        int left = Math.max(2, Math.min(screenWidth - textWidth - 2, x + (backgroundWidth - textWidth) / 2));
        int top = Math.max(2, y - 14);
        int background = System.currentTimeMillis() / 400 % 2 == 0 ? 0xFF008A20 : 0xFFB06A00;
        context.fill(left - 3, top - 2, left + textWidth + 3, top + 10, background);
        context.drawTextWithShadow(client.textRenderer, Text.literal(text), left, top, 0xFFFFFFFF);
    }

    @Inject(method = "drawSlot", at = @At("HEAD"))
    private void armorIndication$highlightBack(DrawContext context, Slot slot, int mouseX, int mouseY, CallbackInfo ci) {
        int color = AuctionHighlighter.color(slot.getStack());
        if (color != 0) {
            context.fill(slot.x, slot.y, slot.x + 16, slot.y + 16, (color & 0x00FFFFFF) | 0x80000000);
        }
    }

    @Inject(method = "drawSlot", at = @At("TAIL"))
    private void armorIndication$highlightFrame(DrawContext context, Slot slot, int mouseX, int mouseY, CallbackInfo ci) {
        int color = AuctionHighlighter.color(slot.getStack());
        if (color != 0) {
            context.drawStrokedRectangle(slot.x, slot.y, 16, 16, color);
        }
    }

    @Redirect(method = "drawSlot", require = 0, at = @At(value = "INVOKE",
            target = "Lnet/minecraft/client/gui/DrawContext;drawItem(Lnet/minecraft/item/ItemStack;III)V"))
    private void armorIndication$slotItem(DrawContext context, ItemStack stack, int x, int y, int seed) {
        if (!armorIndication$drawCustomTexture(context, stack, x, y)) {
            context.drawItem(stack, x, y, seed);
        }
    }

    @Redirect(method = "drawSlot", require = 0, at = @At(value = "INVOKE",
            target = "Lnet/minecraft/client/gui/DrawContext;drawItemWithoutEntity(Lnet/minecraft/item/ItemStack;III)V"))
    private void armorIndication$slotItemWithoutEntity(DrawContext context, ItemStack stack, int x, int y, int seed) {
        if (!armorIndication$drawCustomTexture(context, stack, x, y)) {
            context.drawItemWithoutEntity(stack, x, y, seed);
        }
    }

    @Redirect(method = "drawItem", require = 0, at = @At(value = "INVOKE",
            target = "Lnet/minecraft/client/gui/DrawContext;drawItem(Lnet/minecraft/item/ItemStack;II)V"))
    private void armorIndication$carriedItem(DrawContext context, ItemStack stack, int x, int y) {
        if (!armorIndication$drawCustomTexture(context, stack, x, y)) {
            context.drawItem(stack, x, y);
        }
    }

    private static boolean armorIndication$drawCustomTexture(DrawContext context, ItemStack stack, int x, int y) {
        Optional<Identifier> texture = NetheriteArmorTextureManager.getReplacementTexture(stack);
        if (texture.isEmpty()) {
            return false;
        }
        context.drawTexture(RenderPipelines.GUI_TEXTURED, texture.get(), x, y, 0.0F, 0.0F, 16, 16, 16, 16);
        return true;
    }
}
