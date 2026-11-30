package dev.anya.samerecipe.mixin;

import dev.anya.samerecipe.server.CraftingAccess;
import dev.anya.samerecipe.server.RecipeChoices;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.CraftingContainer;
import net.minecraft.world.inventory.CraftingMenu;
import net.minecraft.world.inventory.ResultContainer;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.crafting.CraftingRecipe;
import net.minecraft.world.item.crafting.RecipeHolder;
import net.minecraft.world.level.Level;
import org.jetbrains.annotations.Nullable;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(CraftingMenu.class)
public abstract class CraftingMenuMixin implements CraftingAccess {
    @Shadow @Final private CraftingContainer craftSlots;
    @Shadow @Final private ResultContainer resultSlots;
    @Override public CraftingContainer samerecipe$grid() { return craftSlots; }
    @Override public ResultContainer samerecipe$result() { return resultSlots; }

    @Inject(method = "slotChangedCraftingGrid", at = @At("RETURN"))
    private static void samerecipe$gridChanged(AbstractContainerMenu menu, Level level, Player player,
                                               CraftingContainer grid, ResultContainer result,
                                               @Nullable RecipeHolder<CraftingRecipe> recipe, CallbackInfo callback) {
        RecipeChoices.gridChanged(menu, level, player, grid, result);
    }

    @Inject(method = "quickMoveStack", at = @At("HEAD"), cancellable = true)
    private void samerecipe$beforeQuickMove(Player player, int slot, CallbackInfoReturnable<ItemStack> callback) {
        if (!RecipeChoices.beforeQuickMove((AbstractContainerMenu) (Object) this, player, slot)) callback.setReturnValue(ItemStack.EMPTY);
    }

    @Inject(method = "quickMoveStack", at = @At("RETURN"))
    private void samerecipe$afterQuickMove(Player player, int slot, CallbackInfoReturnable<ItemStack> callback) {
        RecipeChoices.afterQuickMove((AbstractContainerMenu) (Object) this, player);
    }
}
