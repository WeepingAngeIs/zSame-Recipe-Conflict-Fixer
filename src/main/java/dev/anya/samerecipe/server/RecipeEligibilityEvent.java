package dev.anya.samerecipe.server;

import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.crafting.CraftingInput;
import net.minecraft.world.item.crafting.CraftingRecipe;
import net.minecraft.world.item.crafting.RecipeHolder;
import net.neoforged.bus.api.Event;
import net.neoforged.bus.api.ICancellableEvent;

/**
 * Server-side deny hook for mods with per-player restrictions outside RecipeManager.
 * Cancelling excludes a candidate both from display and from selection/craft validation.
 * Recipes removed from the active RecipeManager require no integration.
 */
public final class RecipeEligibilityEvent extends Event implements ICancellableEvent {
    private final ServerPlayer player;
    private final AbstractContainerMenu menu;
    private final CraftingInput input;
    private final RecipeHolder<CraftingRecipe> recipe;
    private final ItemStack output;
    public RecipeEligibilityEvent(ServerPlayer player, AbstractContainerMenu menu, CraftingInput input,
                                  RecipeHolder<CraftingRecipe> recipe, ItemStack output) {
        this.player = player; this.menu = menu; this.input = input; this.recipe = recipe; this.output = output.copy();
    }
    public ServerPlayer player() { return player; }
    public AbstractContainerMenu menu() { return menu; }
    public CraftingInput input() { return input; }
    public RecipeHolder<CraftingRecipe> recipe() { return recipe; }
    public ItemStack output() { return output.copy(); }
}
