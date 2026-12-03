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
import net.minecraft.world.inventory.CraftingMenu;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.crafting.RecipeType;
import net.neoforged.neoforge.event.tick.ServerTickEvent;

import static dev.anya.samerecipe.probe.ProbeMod.*;

/** Observe one ordinary native input replacement on the unchanged packaged candidate. */
final class InputReplacementProbe {
    static final ResourceLocation FIRST_A = id("conflict_a"), FIRST_B = id("conflict_b");
    static final ResourceLocation SECOND_A = id("tag_a"), SECOND_B = id("tag_b");
    private static final List<String> CHECKS = new ArrayList<>();
    private static final Map<String, Object> OBSERVATIONS = new LinkedHashMap<>();
    private static int menuId;
    private static long sessionId, initialRevision, selectedRevision, emptyRevision;
    private static ResourceLocation firstDefault, firstAlternate;
    private static boolean stopWhenEmpty;

    static boolean enabled() { return "input-replacement".equals(System.getProperty("samerecipe.probeCase")); }
    private static ResourceLocation id(String path) { return ResourceLocation.fromNamespaceAndPath("samerecipe_test", path); }
    static ResourceLocation opposite(ResourceLocation current) {
        require(current.equals(FIRST_A) || current.equals(FIRST_B), "Unexpected first default " + current);
        return current.equals(FIRST_A) ? FIRST_B : FIRST_A;
    }

    static void tick(ServerTickEvent.Post event) {
        if (enabled() && stopWhenEmpty && event.getServer().getPlayerList().getPlayerCount() == 0) {
            stopWhenEmpty = false;
            System.out.println("SAMERECIPE_INPUT_REPLACEMENT_GRACEFUL_STOP");
            event.getServer().halt(false);
        }
    }

    static void execute(ServerPlayer p, int action) throws Exception {
        require(enabled() && "true".equals(System.getenv("GITHUB_ACTIONS"))
                && "github-hosted".equals(System.getenv("RUNNER_ENVIRONMENT")), "Approved hosted input-replacement probe required");
        switch (action) {
            case 50 -> {
                prepare(p);
                p.getInventory().clearContent();
                p.getInventory().setItem(9, new ItemStack(Items.ECHO_SHARD));
                p.getInventory().setItem(10, new ItemStack(Items.LAPIS_LAZULI));
                for (var id : List.of(FIRST_A, FIRST_B, SECOND_A, SECOND_B)) {
                    p.awardRecipes(List.of(p.server.getRecipeManager().byKey(id).orElseThrow()));
                }
                p.containerMenu.broadcastChanges();
                require(gridCount(p) == 0 && count(p, Items.ECHO_SHARD) == 1 && count(p, Items.LAPIS_LAZULI) == 1,
                        "Initial disposable ingredients differ");
                CHECKS.add("Only initial setup opens a native workbench and supplies one echo shard plus one lapis; all later grid changes are native input");
            }
            case 51 -> {
                checkGrid(p, Items.ECHO_SHARD);
                var snapshot = RecipeChoices.snapshot(p.containerMenu);
                require(snapshot != null && choiceIds(snapshot).equals(Set.of(FIRST_A, FIRST_B)), "Unexpected first candidate set");
                menuId = p.containerMenu.containerId; sessionId = snapshot.sessionId(); initialRevision = snapshot.revision();
                firstDefault = snapshot.selectedId(); firstAlternate = opposite(firstDefault);
                checkResult(p, snapshot.selectedId());
                OBSERVATIONS.put("initialDefault", firstDefault.toString());
                OBSERVATIONS.put("initialRevision", initialRevision);
                CHECKS.add("First native fill has exactly the two approved echo-shard recipes");
            }
            case 52 -> {
                checkGrid(p, Items.ECHO_SHARD);
                var snapshot = sameMenu(p);
                require(firstAlternate.equals(snapshot.selectedId()) && snapshot.revision() > initialRevision,
                        "Initial alternate native click was not acknowledged");
                checkResult(p, firstAlternate);
                selectedRevision = snapshot.revision();
                require(count(p, Items.ECHO_SHARD) == 0 && count(p, Items.LAPIS_LAZULI) == 1, "First fill changed ingredient conservation");
                require(noFirstOutputs(p), "Selection awarded an uncrafted first output");
                OBSERVATIONS.put("firstAlternate", firstAlternate.toString());
                OBSERVATIONS.put("selectedRevision", selectedRevision);
                OBSERVATIONS.put("firstSelectedOutput", output(p.containerMenu.getSlot(0).getItem()));
                CHECKS.add("Nondefault first output selected by native mouse click without crafting or consuming ingredients");
            }
            case 53 -> {
                var snapshot = sameMenu(p);
                require(gridCount(p) == 0 && p.containerMenu.getSlot(0).getItem().isEmpty(), "Last-input removal left a stale normal result");
                require(snapshot.choices().isEmpty() && snapshot.selectedId() == null && snapshot.revision() > selectedRevision,
                        "Last-input removal retained old chooser state");
                require(p.containerMenu.getCarried().isEmpty() && count(p, Items.ECHO_SHARD) == 1
                        && count(p, Items.LAPIS_LAZULI) == 1 && inventoryTotal(p) == 2 && noFirstOutputs(p),
                        "Native removal/return lost an ingredient or awarded a stale output");
                emptyRevision = snapshot.revision();
                OBSERVATIONS.put("emptyRevision", emptyRevision);
                OBSERVATIONS.put("emptyGridClearedResultAndChoices", true);
                OBSERVATIONS.put("ingredientsAfterRemoval", Map.of("echoShard", 1, "lapis", 1));
                CHECKS.add("Removing the last echo shard clears the normal result and all choices in the same menu session; both inputs remain intact");
            }
            case 54 -> {
                checkGrid(p, Items.LAPIS_LAZULI);
                var snapshot = sameMenu(p);
                require(snapshot.revision() > emptyRevision && choiceIds(snapshot).containsAll(Set.of(SECOND_A, SECOND_B)),
                        "Different ingredient did not produce its approved conflicts");
                require(!choiceIds(snapshot).contains(FIRST_A) && !choiceIds(snapshot).contains(FIRST_B)
                        && !firstAlternate.equals(snapshot.selectedId()), "New input retained an old recipe choice");
                var grid = ((CraftingAccess) p.containerMenu).samerecipe$grid();
                var matches = p.server.getRecipeManager().getRecipesFor(RecipeType.CRAFTING, grid.asCraftInput(), p.serverLevel());
                require(choiceIds(snapshot).equals(matches.stream().map(r -> r.id()).collect(Collectors.toSet())),
                        "Chooser differs from active recipes for the replacement input");
                var managerDefault = p.server.getRecipeManager().getRecipeFor(RecipeType.CRAFTING, grid.asCraftInput(), p.serverLevel()).orElseThrow().id();
                require(managerDefault.equals(snapshot.selectedId()), "New ingredient did not reset to its current manager default");
                checkResult(p, managerDefault);
                require(count(p, Items.ECHO_SHARD) == 1 && count(p, Items.LAPIS_LAZULI) == 0 && noFirstOutputs(p),
                        "Replacing ingredient changed retained items or created an old output");
                OBSERVATIONS.put("replacementRevision", snapshot.revision());
                OBSERVATIONS.put("replacementDefault", managerDefault.toString());
                OBSERVATIONS.put("replacementCandidates", snapshot.choices().stream().map(c -> c.recipeId().toString()).toList());
                OBSERVATIONS.put("replacementDefaultOutput", output(p.containerMenu.getSlot(0).getItem()));
                OBSERVATIONS.put("sameMenuSession", true);
                CHECKS.add("Native lapis insertion in the same menu replaces all echo recipes and uses the new manager default with a matching normal result");
            }
            case 55 -> {
                checkGrid(p, Items.LAPIS_LAZULI);
                var snapshot = sameMenu(p);
                require(SECOND_B.equals(snapshot.selectedId()), "Replacement native choice did not select the approved blue-concrete recipe");
                checkResult(p, SECOND_B);
                OBSERVATIONS.put("replacementSelectedRecipe", SECOND_B.toString());
                OBSERVATIONS.put("replacementSelectedOutput", output(p.containerMenu.getSlot(0).getItem()));
                CHECKS.add("Fresh native replacement choice acknowledged as blue concrete x2, with no old result");
            }
            case 56 -> {
                var snapshot = sameMenu(p);
                require(gridCount(p) == 0 && p.containerMenu.getSlot(0).getItem().isEmpty()
                        && snapshot.choices().isEmpty() && snapshot.selectedId() == null, "Crafted replacement left stale grid/result/choice");
                require(p.containerMenu.getCarried().isEmpty() && count(p, Items.ECHO_SHARD) == 1
                        && count(p, Items.LAPIS_LAZULI) == 0 && count(p, Items.BLUE_CONCRETE) == 2
                        && inventoryTotal(p) == 3 && noFirstOutputs(p), "Replacement craft consumed or awarded incorrect items");
                OBSERVATIONS.put("finalInventory", Map.of("echoShard", 1, "lapis", 0, "blueConcrete", 2, "diamond", 0, "emerald", 0));
                CHECKS.add("Native craft and deposit consume only the replacement lapis, preserve the removed echo shard, and deliver exactly two blue concrete");
                var report = new LinkedHashMap<String, Object>(provenance());
                report.put("passed", true); report.put("probeCase", "input-replacement");
                report.put("menuClass", p.containerMenu.getClass().getName());
                report.put("checks", List.copyOf(CHECKS)); report.put("observations", Map.copyOf(OBSERVATIONS));
                report.put("playerDataExported", false);
                Files.writeString(Path.of("server-results.json"), new GsonBuilder().setPrettyPrinting().create().toJson(report));
                stopWhenEmpty = true;
            }
            default -> throw new IllegalArgumentException("Unknown input-replacement action " + action);
        }
    }

    private static ChoicesPayload sameMenu(ServerPlayer p) {
        var snapshot = RecipeChoices.snapshot(p.containerMenu);
        require(p.containerMenu.getClass() == CraftingMenu.class && p.containerMenu.containerId == menuId
                && snapshot != null && snapshot.sessionId() == sessionId, "Input replacement reopened or changed menu session");
        return snapshot;
    }
    private static void checkGrid(ServerPlayer p, Item item) {
        require(p.containerMenu.getClass() == CraftingMenu.class && gridCount(p) == 1
                && ((CraftingAccess) p.containerMenu).samerecipe$grid().getItem(0).is(item)
                && p.containerMenu.getCarried().isEmpty(), "Expected exactly one native-deposited ingredient in the first cell");
    }
    private static Set<ResourceLocation> choiceIds(ChoicesPayload snapshot) {
        return snapshot.choices().stream().map(c -> c.recipeId()).collect(Collectors.toSet());
    }
    private static void checkResult(ServerPlayer p, ResourceLocation id) {
        var recipe = p.server.getRecipeManager().byKey(id).orElseThrow();
        var grid = ((CraftingAccess) p.containerMenu).samerecipe$grid();
        var crafting = p.server.getRecipeManager().getRecipesFor(RecipeType.CRAFTING, grid.asCraftInput(), p.serverLevel())
                .stream().filter(r -> r.id().equals(recipe.id())).findFirst().orElseThrow();
        require(ItemStack.matches(crafting.value().assemble(grid.asCraftInput(), p.registryAccess()), p.containerMenu.getSlot(0).getItem()),
                "Normal result does not match the selected valid recipe for current input");
    }
    private static boolean noFirstOutputs(ServerPlayer p) { return count(p, Items.DIAMOND) == 0 && count(p, Items.EMERALD) == 0; }
    private static int inventoryTotal(ServerPlayer p) {
        int count = 0;
        for (int i = 0; i < p.getInventory().getContainerSize(); i++) count += p.getInventory().getItem(i).getCount();
        return count;
    }
    private static Map<String, Object> output(ItemStack stack) {
        return Map.of("item", BuiltInRegistries.ITEM.getKey(stack.getItem()).toString(), "count", stack.getCount());
    }
}
