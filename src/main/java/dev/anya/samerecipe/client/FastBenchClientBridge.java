package dev.anya.samerecipe.client;

import dev.anya.samerecipe.SameRecipe;
import dev.anya.samerecipe.network.ChoicesPayload;
import dev.anya.samerecipe.server.CraftingAccess;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.world.item.ItemStack;
import net.neoforged.fml.ModList;

/**
 * FastBench 9.1.3's result slot ignores Slot.set. Its own result packet writes the
 * ResultContainer directly; mirror that sync path only after accepting a server snapshot.
 */
final class FastBenchClientBridge {
    private FastBenchClientBridge() {}

    static void apply(AbstractContainerScreen<?> screen, ChoicesPayload accepted) {
        Minecraft mc = Minecraft.getInstance();
        if (!SameRecipe.chooserEnabled() || accepted.sessionId() <= 0 || mc.level == null
                || !(screen.getMenu() instanceof CraftingAccess access)
                || !ModList.get().getModContainerById("fastbench")
                .map(mod -> mod.getModInfo().getVersion().toString().equals("9.1.3")).orElse(false)) return;
        var selected = accepted.selectedId();
        var output = accepted.choices().stream().filter(choice -> choice.recipeId().equals(selected))
                .map(choice -> choice.output().copy()).findFirst().orElse(ItemStack.EMPTY);
        var recipe = selected == null ? null : mc.level.getRecipeManager().byKey(selected).orElse(null);
        access.samerecipe$result().setRecipeUsed(recipe);
        access.samerecipe$result().setItem(0, output);
    }
}
