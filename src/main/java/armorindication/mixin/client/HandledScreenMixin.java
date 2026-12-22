package armorindication.mixin.client;

import armorindication.render.NetheriteArmorTextureManager;
import armorindication.util.AuctionHighlighter;
import java.util.Optional;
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

@Mixin(HandledScreen.class)
public abstract class HandledScreenMixin {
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
