package dev.anya.samerecipe.mixin;

import dev.anya.samerecipe.server.RecipeChoices;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.CraftingContainer;
import net.minecraft.world.inventory.ResultContainer;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.crafting.CraftingInput;
import net.minecraft.world.item.crafting.CraftingRecipe;
import net.minecraft.world.item.crafting.Recipe;
import net.minecraft.world.item.crafting.RecipeInput;
import net.minecraft.world.level.Level;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Coerce;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.Redirect;
import org.spongepowered.asm.mixin.injection.Group;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Optional bridge for the exact FastBench version shipped by the supplied Unyielding manifest. */
@Pseudo
@Mixin(targets = "dev.shadowsoffire.fastbench.util.FastBenchUtil", remap = false)
public abstract class FastBenchMixin {
    @Inject(method = "queueSlotUpdate", at = @At("HEAD"), cancellable = true)
    private static void samerecipe$queuedUpdate(Level level, Player player, @Coerce Object grid, ResultContainer result, CallbackInfo callback) {
        if (grid instanceof CraftingContainer crafting && RecipeChoices.fastBenchUpdate(level, player, crafting, result, true)) callback.cancel();
    }

    @Inject(method = "slotChangedCraftingGrid", at = @At("HEAD"), cancellable = true)
    private static void samerecipe$immediateUpdate(Level level, Player player, @Coerce Object grid, ResultContainer result, CallbackInfo callback) {
        if (grid instanceof CraftingContainer crafting && RecipeChoices.fastBenchUpdate(level, player, crafting, result, false)) callback.cancel();
    }

    @Inject(method = "handleShiftCraft(Lnet/minecraft/world/entity/player/Player;Lnet/minecraft/world/inventory/AbstractContainerMenu;Lnet/minecraft/world/inventory/Slot;Ldev/shadowsoffire/fastbench/util/CraftingInventoryExt;Lnet/minecraft/world/inventory/ResultContainer;Ldev/shadowsoffire/fastbench/util/FastBenchUtil$OutputMover;)Lnet/minecraft/world/item/ItemStack;", at = @At("HEAD"), cancellable = true)
    private static void samerecipe$beforeShift(Player player, AbstractContainerMenu menu, Slot slot,
                                               @Coerce Object grid, ResultContainer result, @Coerce Object mover,
                                               CallbackInfoReturnable<ItemStack> callback) {
        if (!RecipeChoices.beforeQuickMove(menu, player, 0)) callback.setReturnValue(ItemStack.EMPTY);
    }

    @Inject(method = "handleShiftCraft(Lnet/minecraft/world/entity/player/Player;Lnet/minecraft/world/inventory/AbstractContainerMenu;Lnet/minecraft/world/inventory/Slot;Ldev/shadowsoffire/fastbench/util/CraftingInventoryExt;Lnet/minecraft/world/inventory/ResultContainer;Ldev/shadowsoffire/fastbench/util/FastBenchUtil$OutputMover;)Lnet/minecraft/world/item/ItemStack;", at = @At("RETURN"))
    private static void samerecipe$afterShift(Player player, AbstractContainerMenu menu, Slot slot,
                                              @Coerce Object grid, ResultContainer result, @Coerce Object mover,
                                              CallbackInfoReturnable<ItemStack> callback) {
        RecipeChoices.afterQuickMove(menu, player);
    }

    @Group(name = "samerecipe_batch_validation", min = 1, max = 1)
    @Redirect(method = "handleShiftCraft(Lnet/minecraft/world/entity/player/Player;Lnet/minecraft/world/inventory/AbstractContainerMenu;Lnet/minecraft/world/inventory/Slot;Ldev/shadowsoffire/fastbench/util/CraftingInventoryExt;Lnet/minecraft/world/inventory/ResultContainer;Ldev/shadowsoffire/fastbench/util/FastBenchUtil$OutputMover;)Lnet/minecraft/world/item/ItemStack;", at = @At(value = "INVOKE", target = "Lnet/minecraft/world/item/crafting/CraftingRecipe;matches(Lnet/minecraft/world/item/crafting/RecipeInput;Lnet/minecraft/world/level/Level;)Z"), require = 0)
    private static boolean samerecipe$validateBatch(CraftingRecipe recipe, RecipeInput input, Level level,
                                                    Player player, AbstractContainerMenu menu, Slot slot,
                                                    @Coerce Object grid, ResultContainer result, @Coerce Object mover) {
        return RecipeChoices.fastBenchCanCraft(menu, player, recipe, (CraftingInput) input, level);
    }

    @Group(name = "samerecipe_batch_validation", min = 1, max = 1)
    @Redirect(method = "handleShiftCraft(Lnet/minecraft/world/entity/player/Player;Lnet/minecraft/world/inventory/AbstractContainerMenu;Lnet/minecraft/world/inventory/Slot;Ldev/shadowsoffire/fastbench/util/CraftingInventoryExt;Lnet/minecraft/world/inventory/ResultContainer;Ldev/shadowsoffire/fastbench/util/FastBenchUtil$OutputMover;)Lnet/minecraft/world/item/ItemStack;", at = @At(value = "INVOKE", target = "Lnet/minecraft/world/item/crafting/Recipe;matches(Lnet/minecraft/world/item/crafting/RecipeInput;Lnet/minecraft/world/level/Level;)Z"), require = 0)
    private static boolean samerecipe$validateBatchInterface(Recipe<?> recipe, RecipeInput input, Level level,
                                                             Player player, AbstractContainerMenu menu, Slot slot,
                                                             @Coerce Object grid, ResultContainer result, @Coerce Object mover) {
        return RecipeChoices.fastBenchCanCraft(menu, player, (CraftingRecipe) recipe, (CraftingInput) input, level);
    }
}
