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
    private static String inactiveReason = "";

    public SameRecipe(IEventBus modBus) {
        if (ModList.get().isLoaded("polymorph")) inactiveReason = "Polymorph is installed.";
        ModList.get().getModContainerById("fastbench").ifPresent(container -> {
            if (!container.getModInfo().getVersion().toString().equals("9.1.3")) inactiveReason = "This FastBench version has not been verified.";
        });
        chooserEnabled = inactiveReason.isEmpty();
        modBus.addListener(Network::register);
        NeoForge.EVENT_BUS.addListener(RecipeChoices::onContainerClosed);
        NeoForge.EVENT_BUS.addListener(RecipeChoices::onLogout);
        NeoForge.EVENT_BUS.addListener(RecipeChoices::onDatapackSync);
        NeoForge.EVENT_BUS.addListener(RecipeChoices::onPlayerTick);
        if (!chooserEnabled) {
            LOGGER.warn("Same Recipe Conflict Fixer is inactive: {}", inactiveReason);
        }
    }

    public static boolean chooserEnabled() {
        return chooserEnabled;
    }

    public static String inactiveReason() { return inactiveReason; }
}
