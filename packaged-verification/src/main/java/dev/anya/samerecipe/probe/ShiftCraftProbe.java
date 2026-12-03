package dev.anya.samerecipe.probe;

import com.google.gson.GsonBuilder;
import dev.anya.samerecipe.network.ChoicesPayload;
import dev.anya.samerecipe.server.CraftingAccess;
import dev.anya.samerecipe.server.RecipeChoices;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.inventory.CraftingMenu;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.crafting.RecipeType;
import net.neoforged.neoforge.event.tick.ServerTickEvent;

import static dev.anya.samerecipe.probe.ProbeMod.*;

/** Observe one nondefault native Shift-click batch on the unchanged packaged JAR. */
final class ShiftCraftProbe {
    static final int INPUTS = 8;
    private static final List<String> CHECKS = new ArrayList<>();
    private static final Map<String, Object> OBSERVATIONS = new LinkedHashMap<>();
    private static int menuId, perCraft;
    private static long sessionId, initialRevision, selectedRevision;
    private static ResourceLocation initialDefault, chosen;
    private static Item chosenItem, otherItem;
    private static boolean stopWhenEmpty;

    static boolean enabled() { return "alternate-shift-craft".equals(System.getProperty("samerecipe.probeCase")); }

    static void tick(ServerTickEvent.Post event) {
        if (enabled() && stopWhenEmpty && event.getServer().getPlayerList().getPlayerCount() == 0) {
            stopWhenEmpty = false;
            System.out.println("SAMERECIPE_ALTERNATE_SHIFT_GRACEFUL_STOP");
            event.getServer().halt(false);
        }
    }

    static void execute(ServerPlayer p, int action) throws Exception {
        require(enabled() && "true".equals(System.getenv("GITHUB_ACTIONS"))
                && "github-hosted".equals(System.getenv("RUNNER_ENVIRONMENT")), "Approved hosted Shift-click probe required");
        switch (action) {
            case 60 -> {
                prepare(p);
                p.getInventory().clearContent();
                p.getInventory().setItem(9, new ItemStack(Items.ECHO_SHARD, INPUTS));
                for (var id : List.of(InputReplacementProbe.FIRST_A, InputReplacementProbe.FIRST_B)) {
                    p.awardRecipes(List.of(p.server.getRecipeManager().byKey(id).orElseThrow()));
                }
                p.containerMenu.broadcastChanges();
                require(gridCount(p) == 0 && count(p, Items.ECHO_SHARD) == INPUTS && inventoryTotal(p) == INPUTS,
                        "Initial disposable ingredients differ");
                CHECKS.add("Only initial fixture setup supplies eight echo shards; every later inventory/grid operation is native input");
            }
            case 61 -> {
                checkGrid(p);
                var snapshot = RecipeChoices.snapshot(p.containerMenu);
                require(snapshot != null && snapshot.choices().stream().map(c -> c.recipeId()).collect(Collectors.toSet())
                        .equals(Set.of(InputReplacementProbe.FIRST_A, InputReplacementProbe.FIRST_B)), "Unexpected conflict candidates");
                var grid = ((CraftingAccess) p.containerMenu).samerecipe$grid();
                var managerDefault = p.server.getRecipeManager().getRecipeFor(RecipeType.CRAFTING, grid.asCraftInput(), p.serverLevel())
                        .orElseThrow().id();
                require(managerDefault.equals(snapshot.selectedId()), "Initial result is not the current manager default");
                menuId = p.containerMenu.containerId; sessionId = snapshot.sessionId(); initialRevision = snapshot.revision();
                initialDefault = snapshot.selectedId(); chosen = InputReplacementProbe.opposite(initialDefault);
                boolean diamond = chosen.equals(InputReplacementProbe.FIRST_A);
                chosenItem = diamond ? Items.DIAMOND : Items.EMERALD;
                otherItem = diamond ? Items.EMERALD : Items.DIAMOND;
                perCraft = diamond ? 2 : 3;
                OBSERVATIONS.put("inputCount", INPUTS);
                OBSERVATIONS.put("initialDefault", initialDefault.toString());
                OBSERVATIONS.put("initialRevision", initialRevision);
                OBSERVATIONS.put("chosenRecipe", chosen.toString());
                OBSERVATIONS.put("outputItem", BuiltInRegistries.ITEM.getKey(chosenItem).toString());
                OBSERVATIONS.put("outputPerCraft", perCraft);
                OBSERVATIONS.put("expectedOutputCount", INPUTS * perCraft);
                CHECKS.add("Native grid contains eight inputs and records the default before choosing the opposite valid recipe");
            }
            case 62 -> {
                checkGrid(p);
                var snapshot = sameMenu(p);
                require(chosen.equals(snapshot.selectedId()) && !chosen.equals(initialDefault) && snapshot.revision() > initialRevision,
                        "Native alternate selection did not change the original result");
                var result = p.containerMenu.getSlot(0).getItem();
                require(result.is(chosenItem) && result.getCount() == perCraft, "Selected normal output differs");
                require(count(p, Items.ECHO_SHARD) == 0 && count(p, chosenItem) == 0 && count(p, otherItem) == 0
                        && inventoryTotal(p) == 0, "Selection consumed ingredients or awarded output");
                selectedRevision = snapshot.revision();
                OBSERVATIONS.put("selectedRevision", selectedRevision);
                OBSERVATIONS.put("nondefaultSelectionAcknowledged", true);
                CHECKS.add("Server acknowledges a nondefault native choice and matching per-craft result before the batch");
            }
            case 63 -> {
                var snapshot = sameMenu(p);
                require(snapshot.revision() > selectedRevision && snapshot.choices().isEmpty() && snapshot.selectedId() == null
                        && gridCount(p) == 0 && p.containerMenu.getSlot(0).getItem().isEmpty(), "Shift batch retained input, result or chooser");
                require(count(p, chosenItem) == INPUTS * perCraft && count(p, otherItem) == 0 && count(p, Items.ECHO_SHARD) == 0
                        && inventoryTotal(p) == INPUTS * perCraft && p.containerMenu.getCarried().isEmpty(),
                        "Shift batch granted an incorrect output/count or consumed incorrect inputs");
                require(p.serverLevel().getEntitiesOfClass(ItemEntity.class, p.getBoundingBox().inflate(8)).isEmpty(),
                        "Shift batch unexpectedly dropped items");
                OBSERVATIONS.put("finalRevision", snapshot.revision());
                OBSERVATIONS.put("sameMenuSession", true);
                OBSERVATIONS.put("finalInventory", Map.of("echoShard", 0, "diamond", count(p, Items.DIAMOND), "emerald", count(p, Items.EMERALD)));
                OBSERVATIONS.put("actualOutputCount", count(p, chosenItem));
                OBSERVATIONS.put("otherOutputCount", count(p, otherItem));
                OBSERVATIONS.put("cursorEmpty", true); OBSERVATIONS.put("droppedItems", 0);
                CHECKS.add("One native Shift-click consumes all eight inputs and grants only the chosen output in the exact quantity");
                var report = new LinkedHashMap<String, Object>(provenance());
                report.put("passed", true); report.put("probeCase", "alternate-shift-craft");
                report.put("menuClass", p.containerMenu.getClass().getName());
                report.put("checks", List.copyOf(CHECKS)); report.put("observations", Map.copyOf(OBSERVATIONS));
                report.put("playerDataExported", false);
                Files.writeString(Path.of("server-results.json"), new GsonBuilder().setPrettyPrinting().create().toJson(report));
                stopWhenEmpty = true;
            }
            default -> throw new IllegalArgumentException("Unknown alternate Shift-click action " + action);
        }
    }

    private static ChoicesPayload sameMenu(ServerPlayer p) {
        var snapshot = RecipeChoices.snapshot(p.containerMenu);
        require(p.containerMenu.getClass() == CraftingMenu.class && p.containerMenu.containerId == menuId
                && snapshot != null && snapshot.sessionId() == sessionId, "Shift craft changed menu session");
        return snapshot;
    }
    private static void checkGrid(ServerPlayer p) {
        require(p.containerMenu.getClass() == CraftingMenu.class && gridCount(p) == INPUTS
                && ((CraftingAccess) p.containerMenu).samerecipe$grid().getItem(0).is(Items.ECHO_SHARD)
                && ((CraftingAccess) p.containerMenu).samerecipe$grid().getItem(0).getCount() == INPUTS
                && p.containerMenu.getCarried().isEmpty(), "Expected eight native-deposited echo shards in the first cell");
    }
    private static int inventoryTotal(ServerPlayer p) {
        int total = 0;
        for (int i = 0; i < p.getInventory().getContainerSize(); i++) total += p.getInventory().getItem(i).getCount();
        return total;
    }
}
