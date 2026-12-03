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

/** One ordinary Shift-click with exactly one selected output batch of capacity. */
final class CapacityShiftProbe {
    static final int GRID_INPUTS = 8, RESERVE_INPUTS = 8;
    private static final List<String> CHECKS = new ArrayList<>();
    private static final Map<String, Object> OBSERVATIONS = new LinkedHashMap<>();
    private static List<ItemStack> beforeInventory;
    private static int menuId, perCraft, outputSlot, beforeOutputCount;
    private static long sessionId, initialRevision, selectedRevision;
    private static ResourceLocation initialDefault, chosen;
    private static Item chosenItem, otherItem;
    private static boolean stopWhenEmpty;

    static boolean enabled() { return "shift-capacity".equals(System.getProperty("samerecipe.probeCase")); }

    static void tick(ServerTickEvent.Post event) {
        if (enabled() && stopWhenEmpty && event.getServer().getPlayerList().getPlayerCount() == 0) {
            stopWhenEmpty = false;
            System.out.println("SAMERECIPE_SHIFT_CAPACITY_GRACEFUL_STOP");
            event.getServer().halt(false);
        }
    }

    static void execute(ServerPlayer p, int action) throws Exception {
        require(enabled() && "true".equals(System.getenv("GITHUB_ACTIONS"))
                && "github-hosted".equals(System.getenv("RUNNER_ENVIRONMENT")), "Approved hosted capacity probe required");
        try {
            switch (action) {
                case 70 -> {
                    prepare(p);
                    for (int i = 0; i < 36; i++) p.getInventory().setItem(i, new ItemStack(Items.COBBLESTONE, 64));
                    p.getInventory().setItem(9, new ItemStack(Items.ECHO_SHARD, GRID_INPUTS + RESERVE_INPUTS));
                    p.getInventory().setItem(10, new ItemStack(Items.EMERALD, 61));
                    p.getInventory().setItem(11, new ItemStack(Items.DIAMOND, 62));
                    for (var id : List.of(InputReplacementProbe.FIRST_A, InputReplacementProbe.FIRST_B)) {
                        p.awardRecipes(List.of(p.server.getRecipeManager().byKey(id).orElseThrow()));
                    }
                    p.containerMenu.broadcastChanges();
                    require(gridCount(p) == 0 && p.containerMenu.getCarried().isEmpty(), "Initial grid/cursor is not empty");
                    checkPreparedInventory(p, GRID_INPUTS + RESERVE_INPUTS);
                    OBSERVATIONS.put("initialInventory", inventoryCounts(p));
                    CHECKS.add("Only initial setup supplies ordinary fixture items; all later grid/inventory changes are native input");
                }
                case 71 -> {
                    checkGrid(p, GRID_INPUTS);
                    checkPreparedInventory(p, RESERVE_INPUTS);
                    var snapshot = RecipeChoices.snapshot(p.containerMenu);
                    require(snapshot != null && snapshot.choices().stream().map(c -> c.recipeId()).collect(Collectors.toSet())
                            .equals(Set.of(InputReplacementProbe.FIRST_A, InputReplacementProbe.FIRST_B)), "Unexpected conflict candidates");
                    var grid = ((CraftingAccess) p.containerMenu).samerecipe$grid();
                    var managerDefault = p.server.getRecipeManager().getRecipeFor(RecipeType.CRAFTING, grid.asCraftInput(), p.serverLevel())
                            .orElseThrow().id();
                    require(managerDefault.equals(snapshot.selectedId()), "Initial result differs from the current default");
                    menuId = p.containerMenu.containerId; sessionId = snapshot.sessionId(); initialRevision = snapshot.revision();
                    initialDefault = snapshot.selectedId(); chosen = InputReplacementProbe.opposite(initialDefault);
                    boolean diamond = chosen.equals(InputReplacementProbe.FIRST_A);
                    chosenItem = diamond ? Items.DIAMOND : Items.EMERALD; otherItem = diamond ? Items.EMERALD : Items.DIAMOND;
                    perCraft = diamond ? 2 : 3; outputSlot = diamond ? 11 : 10;
                    beforeOutputCount = count(p, chosenItem);
                    beforeInventory = new ArrayList<>();
                    for (int i = 0; i < p.getInventory().getContainerSize(); i++) beforeInventory.add(p.getInventory().getItem(i).copy());
                    require(outputRoom(p) == perCraft, "Output inventory does not have exactly one batch of room");
                    OBSERVATIONS.put("initialDefault", initialDefault.toString());
                    OBSERVATIONS.put("chosenRecipe", chosen.toString());
                    OBSERVATIONS.put("outputItem", BuiltInRegistries.ITEM.getKey(chosenItem).toString());
                    OBSERVATIONS.put("outputPerCraft", perCraft);
                    OBSERVATIONS.put("outputRoomBefore", outputRoom(p));
                    OBSERVATIONS.put("initialRevision", initialRevision);
                    OBSERVATIONS.put("beforeInventory", inventoryCounts(p));
                    OBSERVATIONS.put("gridInputsBefore", GRID_INPUTS);
                    OBSERVATIONS.put("reserveInputsBefore", RESERVE_INPUTS);
                    CHECKS.add("Native right-click splits sixteen shards; eight enter the grid and eight remain in the occupied inventory slot");
                    CHECKS.add("All 36 output inventory slots are occupied; the chosen item can merge exactly one batch");
                }
                case 72 -> {
                    checkGrid(p, GRID_INPUTS); checkPreparedInventory(p, RESERVE_INPUTS);
                    var snapshot = sameMenu(p);
                    require(chosen.equals(snapshot.selectedId()) && !chosen.equals(initialDefault) && snapshot.revision() > initialRevision,
                            "Native nondefault choice was not acknowledged");
                    checkResult(p);
                    selectedRevision = snapshot.revision();
                    OBSERVATIONS.put("selectedRevision", selectedRevision);
                    OBSERVATIONS.put("nondefaultSelectionAcknowledged", true);
                    CHECKS.add("Server acknowledges a changed recipe and correct preview while all eight crafting inputs remain intact");
                }
                case 73 -> {
                    var snapshot = sameMenu(p);
                    OBSERVATIONS.put("afterInventory", inventoryCounts(p));
                    OBSERVATIONS.put("gridInputsAfter", gridCount(p));
                    OBSERVATIONS.put("reserveInputsAfter", count(p, Items.ECHO_SHARD));
                    OBSERVATIONS.put("actualOutputGain", count(p, chosenItem) - beforeOutputCount);
                    int otherBefore = otherItem == Items.EMERALD ? 61 : 62;
                    OBSERVATIONS.put("otherOutputGain", count(p, otherItem) - otherBefore);
                    OBSERVATIONS.put("outputRoomAfter", outputRoom(p));
                    OBSERVATIONS.put("finalRevision", snapshot.revision());
                    require(chosen.equals(snapshot.selectedId()), "Capacity stop changed the chosen recipe");
                    checkGrid(p, GRID_INPUTS - 1); checkResult(p);
                    require(outputRoom(p) == 0 && count(p, chosenItem) - beforeOutputCount == perCraft,
                            "Capacity boundary did not grant exactly one chosen batch: " + OBSERVATIONS);
                    for (int i = 0; i < beforeInventory.size(); i++) {
                        var expected = beforeInventory.get(i).copy();
                        if (i == outputSlot) expected.grow(perCraft);
                        require(ItemStack.matches(expected, p.getInventory().getItem(i)), "Unexpected inventory or component change at slot " + i);
                    }
                    require(total(p, Items.ECHO_SHARD) == GRID_INPUTS + RESERVE_INPUTS - 1,
                            "Capacity stop consumed more than one input");
                    require(p.serverLevel().getEntitiesOfClass(ItemEntity.class, p.getBoundingBox().inflate(8)).isEmpty(),
                            "Capacity stop dropped an ingredient or output");
                    OBSERVATIONS.put("sameMenuSession", true);
                    OBSERVATIONS.put("otherStacksUnchanged", true);
                    OBSERVATIONS.put("totalInputsAfter", total(p, Items.ECHO_SHARD));
                    OBSERVATIONS.put("cursorEmpty", true); OBSERVATIONS.put("droppedItems", 0);
                    CHECKS.add("One ordinary Shift-click fills only the chosen partial stack and stops after exactly one craft");
                    CHECKS.add("Seven inputs remain in the grid, eight reserve inputs and every other item/component remain unchanged, with no drops");
                    CHECKS.add("The still-valid selected result remains correct for the seven unconsumed inputs");
                    writeReport(p, true, null); stopWhenEmpty = true;
                }
                default -> throw new IllegalArgumentException("Unknown capacity action " + action);
            }
        } catch (Exception e) {
            writeReport(p, false, e); stopWhenEmpty = true; throw e;
        }
    }

    private static ChoicesPayload sameMenu(ServerPlayer p) {
        var snapshot = RecipeChoices.snapshot(p.containerMenu);
        require(p.containerMenu.getClass() == CraftingMenu.class && p.containerMenu.containerId == menuId
                && snapshot != null && snapshot.sessionId() == sessionId, "Capacity check changed menu session");
        return snapshot;
    }
    private static void checkGrid(ServerPlayer p, int expected) {
        var stack = ((CraftingAccess) p.containerMenu).samerecipe$grid().getItem(0);
        require(p.containerMenu.getClass() == CraftingMenu.class && gridCount(p) == expected
                && stack.is(Items.ECHO_SHARD) && stack.getCount() == expected && p.containerMenu.getCarried().isEmpty(),
                "Wrong crafting input/cursor after native action; grid=" + gridCount(p) + ", expected=" + expected);
    }
    private static void checkPreparedInventory(ServerPlayer p, int echoCount) {
        for (int i = 0; i < p.getInventory().getContainerSize(); i++) {
            ItemStack expected = i >= 36 ? ItemStack.EMPTY : new ItemStack(Items.COBBLESTONE, 64);
            if (i == 9) expected = new ItemStack(Items.ECHO_SHARD, echoCount);
            if (i == 10) expected = new ItemStack(Items.EMERALD, 61);
            if (i == 11) expected = new ItemStack(Items.DIAMOND, 62);
            require(ItemStack.matches(expected, p.getInventory().getItem(i)), "Prepared inventory mismatch at " + i);
        }
    }
    private static int outputRoom(ServerPlayer p) {
        int room = 0;
        // The native CraftingMenu routes output only to these 36 inventory/hotbar slots.
        for (int i = 0; i < 36; i++) {
            var stack = p.getInventory().getItem(i);
            if (stack.isEmpty()) room += new ItemStack(chosenItem).getMaxStackSize();
            else if (stack.is(chosenItem)) room += stack.getMaxStackSize() - stack.getCount();
        }
        return room;
    }
    private static void checkResult(ServerPlayer p) {
        var result = p.containerMenu.getSlot(0).getItem();
        require(result.is(chosenItem) && result.getCount() == perCraft, "Wrong selected result at capacity boundary");
    }
    private static Map<String, Integer> inventoryCounts(ServerPlayer p) {
        return Map.of("echoShard", count(p, Items.ECHO_SHARD), "emerald", count(p, Items.EMERALD),
                "diamond", count(p, Items.DIAMOND), "cobblestone", count(p, Items.COBBLESTONE));
    }
    private static void writeReport(ServerPlayer p, boolean passed, Exception failure) throws Exception {
        var report = new LinkedHashMap<String, Object>(provenance());
        report.put("passed", passed); report.put("probeCase", "shift-capacity");
        report.put("menuClass", p.containerMenu.getClass().getName());
        report.put("checks", List.copyOf(CHECKS)); report.put("observations", Map.copyOf(OBSERVATIONS));
        report.put("playerDataExported", false);
        if (failure != null) report.put("failure", failure.toString());
        Files.writeString(Path.of("server-results.json"), new GsonBuilder().setPrettyPrinting().create().toJson(report));
    }
}
