package dev.anya.samerecipe.server;

import net.minecraft.world.inventory.CraftingContainer;
import net.minecraft.world.inventory.ResultContainer;

public interface CraftingAccess {
    CraftingContainer samerecipe$grid();
    ResultContainer samerecipe$result();
}
