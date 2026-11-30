package dev.anya.samerecipe.mixin;

import dev.anya.samerecipe.server.MenuSession;
import dev.anya.samerecipe.server.RecipeChoices;
import dev.anya.samerecipe.server.SessionAccess;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.ClickType;
import org.jetbrains.annotations.Nullable;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(AbstractContainerMenu.class)
public abstract class AbstractContainerMenuMixin implements SessionAccess {
    @Unique private @Nullable MenuSession samerecipe$session;
    @Override public @Nullable MenuSession samerecipe$session() { return samerecipe$session; }
    @Override public void samerecipe$session(@Nullable MenuSession session) { samerecipe$session = session; }

    @Inject(method = "clicked", at = @At("HEAD"), cancellable = true)
    private void samerecipe$beforeClick(int slot, int button, ClickType type, Player player, CallbackInfo callback) {
        if (!RecipeChoices.beforeClick((AbstractContainerMenu) (Object) this, player, slot, type)) callback.cancel();
    }

    @Inject(method = "clicked", at = @At("RETURN"))
    private void samerecipe$afterClick(int slot, int button, ClickType type, Player player, CallbackInfo callback) {
        RecipeChoices.afterClick((AbstractContainerMenu) (Object) this, player);
    }
}
