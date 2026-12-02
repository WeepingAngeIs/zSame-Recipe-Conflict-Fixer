package dev.anya.samerecipe.probe;

import com.google.gson.GsonBuilder;
import dev.anya.samerecipe.server.CraftingAccess;
import dev.anya.samerecipe.server.RecipeChoices;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.IntStream;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.inventory.CraftingMenu;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.crafting.RecipeType;
import net.neoforged.neoforge.event.tick.ServerTickEvent;

import static dev.anya.samerecipe.probe.ProbeMod.*;

/** One packaged compact-overflow case; ordinary recipes reused unchanged from the original fixture. */
final class CompactProbe {
    static final ResourceLocation FIRST = id(0);
    static final ResourceLocation LAST = id(17);
    private static final List<ResourceLocation> IDS = IntStream.range(0, 18).mapToObj(CompactProbe::id).toList();
    private static final List<String> CHECKS = new ArrayList<>();
    private static final Map<String, Object> OBSERVATIONS = new LinkedHashMap<>();
    private static boolean stopWhenEmpty;

    static boolean enabled() { return "compact-overflow".equals(System.getProperty("samerecipe.probeCase")); }
    private static ResourceLocation id(int index) {
        return ResourceLocation.fromNamespaceAndPath("samerecipe_test", "many_" + String.format(java.util.Locale.ROOT, "%02d", index));
    }

    static void tick(ServerTickEvent.Post event) {
        if (enabled() && stopWhenEmpty && event.getServer().getPlayerList().getPlayerCount() == 0) {
            stopWhenEmpty = false;
            System.out.println("SAMERECIPE_COMPACT_GRACEFUL_STOP");
            event.getServer().halt(false);
        }
    }

    static void execute(ServerPlayer p, int action) throws Exception {
        require(enabled() && "true".equals(System.getenv("GITHUB_ACTIONS")), "Hosted compact probe required");
        require("github-hosted".equals(System.getenv("RUNNER_ENVIRONMENT")), "Standard hosted runner required");
        switch (action) {
            case 40 -> {
                prepare(p);
                p.getInventory().clearContent();
                p.getInventory().setItem(9, new ItemStack(Items.NAUTILUS_SHELL));
                for (var id : IDS) p.awardRecipes(List.of(p.server.getRecipeManager().byKey(id).orElseThrow()));
                p.containerMenu.broadcastChanges();
                require(gridCount(p) == 0 && count(p, Items.NAUTILUS_SHELL) == 1, "Fixture must start with one inventory ingredient");
                CHECKS.add("Real placed workbench opened its native CraftingMenu; one ordinary fixture ingredient in inventory");
            }
            case 41 -> {
                checkInput(p);
                var snapshot = RecipeChoices.snapshot(p.containerMenu);
                require(snapshot != null && snapshot.choices().stream().map(c -> c.recipeId()).toList().equals(IDS),
                        "Server chooser must expose exactly the eighteen approved fixture recipes in order");
                OBSERVATIONS.put("initialDefault", snapshot.selectedId().toString());
                OBSERVATIONS.put("candidateCount", snapshot.choices().size());
                CHECKS.add("Native inventory pickup and grid deposit produced all eighteen server-authorized candidates");
            }
            case 42 -> {
                checkInput(p);
                var snapshot = RecipeChoices.snapshot(p.containerMenu);
                require(snapshot != null && LAST.equals(snapshot.selectedId()), "Last-page native choice was not acknowledged by server");
                var result = p.containerMenu.getSlot(0).getItem();
                require(result.is(Items.PRISMARINE_CRYSTALS) && result.getCount() == 1, "Normal result differs from selected overflow output");
                OBSERVATIONS.put("selectedRecipe", snapshot.selectedId().toString());
                OBSERVATIONS.put("selectedOutput", "minecraft:prismarine_crystals");
                OBSERVATIONS.put("selectedOutputCount", result.getCount());
                CHECKS.add("Native last-page choice acknowledged with exactly one prismarine crystal in the normal result");
            }
            case 43 -> {
                require(p.containerMenu.getClass() == CraftingMenu.class && gridCount(p) == 0, "Native craft did not consume the single input");
                require(p.containerMenu.getSlot(0).getItem().isEmpty(), "Empty grid retained a result");
                var carried = p.containerMenu.getCarried();
                require(carried.is(Items.PRISMARINE_CRYSTALS) && carried.getCount() == 1, "Native craft returned wrong cursor output");
                require(count(p, Items.NAUTILUS_SHELL) == 0 && count(p, Items.PRISMARINE_CRYSTALS) == 0,
                        "Input or output duplicated in inventory");
                OBSERVATIONS.put("consumedNautilusShells", 1);
                OBSERVATIONS.put("craftedCursorCount", carried.getCount());
                CHECKS.add("Native normal-result click consumed exactly one shell and produced exactly one selected crystal");
            }
            case 44 -> {
                require(gridCount(p) == 0 && p.containerMenu.getCarried().isEmpty(), "Native output deposit left grid or cursor content");
                require(count(p, Items.NAUTILUS_SHELL) == 0 && count(p, Items.PRISMARINE_CRYSTALS) == 1,
                        "Native inventory deposit lost or duplicated output");
                int inventoryItems = 0;
                for (int i = 0; i < p.getInventory().getContainerSize(); i++) inventoryItems += p.getInventory().getItem(i).getCount();
                require(inventoryItems == 1, "Unexpected additional inventory output");
                OBSERVATIONS.put("finalInventoryOutputCount", inventoryItems);
                CHECKS.add("Native deposit returned exactly one output to inventory with no additional item");
                var report = new LinkedHashMap<String, Object>(provenance());
                report.put("passed", true);
                report.put("probeCase", "compact-overflow");
                report.put("menuClass", p.containerMenu.getClass().getName());
                report.put("scope", "Exact packaged beta.1; unchanged ordinary-item synthetic overflow recipes from original approved fixture");
                report.put("checks", List.copyOf(CHECKS));
                report.put("observations", Map.copyOf(OBSERVATIONS));
                report.put("playerDataExported", false);
                Files.writeString(Path.of("server-results.json"), new GsonBuilder().setPrettyPrinting().create().toJson(report));
                stopWhenEmpty = true;
            }
            default -> throw new IllegalArgumentException("Unknown compact probe action " + action);
        }
    }

    private static void checkInput(ServerPlayer p) {
        require(p.containerMenu.getClass() == CraftingMenu.class, "Compact case must use native workbench menu");
        var grid = ((CraftingAccess) p.containerMenu).samerecipe$grid();
        require(gridCount(p) == 1 && grid.getItem(0).is(Items.NAUTILUS_SHELL)
                        && p.containerMenu.getCarried().isEmpty() && count(p, Items.NAUTILUS_SHELL) == 0,
                "Native fill must move the one shell from inventory into the first crafting cell");
        var matches = p.server.getRecipeManager().getRecipesFor(RecipeType.CRAFTING, grid.asCraftInput(), p.serverLevel());
        require(matches.stream().map(r -> r.id()).sorted().toList().equals(IDS), "Unexpected active recipe set for approved input");
    }
}
