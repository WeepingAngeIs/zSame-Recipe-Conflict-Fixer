package dev.anya.samerecipe.server;

import dev.anya.samerecipe.network.ChoicesPayload;
import java.util.List;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.crafting.CraftingRecipe;
import net.minecraft.world.item.crafting.RecipeHolder;
import org.jetbrains.annotations.Nullable;

/** Ordinary in-memory menu state. Not an attachment, component, capability, or saved data. */
public final class MenuSession {
    final long id;
    long revision;
    long epoch;
    List<ItemStack> inputs = List.of();
    List<RecipeHolder<CraftingRecipe>> candidates = List.of();
    @Nullable ResourceLocation selected;
    @Nullable ResourceLocation lockedRecipe;
    @Nullable RecipeHolder<CraftingRecipe> takingRecipe;
    @Nullable ChoicesPayload snapshot;
    boolean inClick;
    boolean standaloneQuickMove;
    boolean refreshing;
    boolean publicationQueued;
    List<ItemStack> clickInputs = List.of();
    long lastSelectionTick = Long.MIN_VALUE;
    int selectionsThisTick;
    MenuSession(long id) { this.id = id; }
}
