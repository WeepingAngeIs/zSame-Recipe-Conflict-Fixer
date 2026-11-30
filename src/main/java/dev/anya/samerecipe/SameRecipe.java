package dev.anya.samerecipe;

import com.mojang.logging.LogUtils;
import dev.anya.samerecipe.network.Network;
import dev.anya.samerecipe.server.RecipeChoices;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.ModList;
import net.neoforged.fml.common.Mod;
import net.neoforged.neoforge.common.NeoForge;
import org.slf4j.Logger;

@Mod(SameRecipe.MOD_ID)
public final class SameRecipe {
    public static final String MOD_ID = "samerecipe";
    public static final Logger LOGGER = LogUtils.getLogger();
    private static boolean chooserEnabled = true;

    public SameRecipe(IEventBus modBus) {
        chooserEnabled = !ModList.get().isLoaded("polymorph");
        modBus.addListener(Network::register);
        NeoForge.EVENT_BUS.addListener(RecipeChoices::onContainerClosed);
        NeoForge.EVENT_BUS.addListener(RecipeChoices::onLogout);
        NeoForge.EVENT_BUS.addListener(RecipeChoices::onDatapackSync);
        NeoForge.EVENT_BUS.addListener(RecipeChoices::onPlayerTick);
        if (!chooserEnabled) {
            LOGGER.warn("Same Recipe Conflict Fixer is inactive because Polymorph is installed; only one chooser may own crafting.");
        }
    }

    public static boolean chooserEnabled() {
        return chooserEnabled;
    }
}
