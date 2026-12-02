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
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.nbt.TagParser;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.inventory.CraftingMenu;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.crafting.RecipeType;
import net.minecraft.world.level.block.Blocks;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
import net.neoforged.neoforge.registries.NeoForgeRegistries;

import static dev.anya.samerecipe.probe.ProbeMod.*;

/** Runs only in the approved disposable fixture. No production classes are changed. */
final class RestartProbe {
    private static final String BOOT = UUID.randomUUID().toString();
    // Private comparison data stays on the disposable runner and is never an evidence artifact.
    private static final Path BASELINE = Path.of("restart-private-baseline.snbt");
    private static final List<String> CHECKS = new ArrayList<>();
    private static final Map<String, Object> OBSERVATIONS = new LinkedHashMap<>();
    private static CompoundTag baseline;
    private static boolean stopWhenEmpty;

    static boolean enabled() { return "restart".equals(System.getProperty("samerecipe.probeCase")); }
    static String phase() { return System.getProperty("samerecipe.probePhase", "before"); }

    static void tick(ServerTickEvent.Post event) {
        if (enabled() && stopWhenEmpty && event.getServer().getPlayerList().getPlayerCount() == 0) {
            stopWhenEmpty = false;
            System.out.println("SAMERECIPE_RESTART_GRACEFUL_STOP " + phase());
            // Normal server shutdown saves the world. No process kill or fixture rewrite.
            event.getServer().halt(false);
        }
    }

    static void execute(ServerPlayer p, int action) throws Exception {
        require(enabled() && "true".equals(System.getenv("GITHUB_ACTIONS")), "Hosted restart probe required");
        switch (action) {
            case 20 -> {
                require(phase().equals("before") && !Files.exists(BASELINE), "Before phase must use a fresh disposable fixture");
                prepare(p);
                baseline = new CompoundTag();
                baseline.putString("serverBoot", BOOT);
            }
            case 21 -> {
                checkGrid(p, 1);
                var snapshot = RecipeChoices.snapshot(p.containerMenu);
                var defaultId = managerDefault(p);
                require(snapshot != null && defaultId.equals(snapshot.selectedId()), "Initial choice is not active manager default");
                baseline.putString("defaultRecipe", defaultId.toString());
                baseline.putString("selectedRecipe", opposite(defaultId).toString());
                baseline.put("attachments", attachments(p));
                baseline.putBoolean("attachmentRoot", hasAttachmentRoot(p));
                baseline.put("persistent", p.getPersistentData().copy());
                OBSERVATIONS.put("initialManagerDefault", defaultId.toString());
            }
            case 22 -> {
                checkGrid(p, 1);
                var selected = ResourceLocation.parse(baseline.getString("selectedRecipe"));
                require(selected.equals(RecipeChoices.snapshot(p.containerMenu).selectedId()), "Nondefault native choice not acknowledged");
                unchangedPersistence(p);
                OBSERVATIONS.put("selectedBeforeRestart", selected.toString());
                OBSERVATIONS.put("beforeClose", accounting(p));
                CHECKS.add("Actual nondefault conflict selection acknowledged before native Escape close");
            }
            case 24 -> {
                closedInventory(p, 8, 16);
                require(count(p, item(ANOTHER)) == 0 && count(p, item(LETS_DO)) == 0, "Selection awarded an uncrafted output");
                unchangedPersistence(p);
                baseline.put("inventory", p.getInventory().save(new ListTag()));
                Files.writeString(BASELINE, baseline.toString());
                OBSERVATIONS.put("afterNativeClose", accounting(p));
                CHECKS.add("Native close returned all eight sticks and sixteen wool; no output, persistent key or attachment change");
                saveReport(p);
                stopWhenEmpty = true;
            }
            case 25 -> {
                require(phase().equals("after") && Files.isRegularFile(BASELINE), "Restart baseline missing");
                baseline = TagParser.parseTag(Files.readString(BASELINE));
                require(!BOOT.equals(baseline.getString("serverBoot")), "Server process did not restart");
                // Observe the reloaded player's inventory before any fixture manipulation.
                closedInventory(p, 8, 16);
                require(baseline.getList("inventory", Tag.TAG_COMPOUND).equals(p.getInventory().save(new ListTag())),
                        "Saved inventory item/count/component data changed across actual server restart");
                unchangedPersistence(p);
                require(count(p, item(ANOTHER)) == 0 && count(p, item(LETS_DO)) == 0, "Restart introduced an output");
                OBSERVATIONS.put("restoredBeforeAnyMutation", accounting(p));
                OBSERVATIONS.put("previousServerBoot", baseline.getString("serverBoot"));
                OBSERVATIONS.put("savedInventoryExactMatch", true);
                CHECKS.add("Fresh server process loaded exactly the saved inventory; attachments and persistent data match before restart");
                BlockPos table = new BlockPos(0, 64, 0);
                require(p.serverLevel().getBlockState(table).is(Blocks.CRAFTING_TABLE), "Original workbench was not saved");
                p.openMenu(p.serverLevel().getBlockState(table).getMenuProvider(p.serverLevel(), table));
                require(p.containerMenu.getClass() == CraftingMenu.class, "Restart opened unsupported menu");
                require(gridCount(p) == 0, "Closed crafting input persisted unexpectedly");
                p.containerMenu.broadcastChanges();
            }
            case 26 -> {
                checkGrid(p, 1);
                var currentDefault = managerDefault(p);
                var snapshot = RecipeChoices.snapshot(p.containerMenu);
                require(currentDefault.toString().equals(baseline.getString("defaultRecipe")), "Original recipe manager default changed across restart");
                require(snapshot != null && currentDefault.equals(snapshot.selectedId()), "Fresh menu restored an old selected recipe");
                require(!snapshot.selectedId().toString().equals(baseline.getString("selectedRecipe")), "Nondefault choice persisted");
                unchangedPersistence(p);
                OBSERVATIONS.put("afterRestartDefault", snapshot.selectedId().toString());
                CHECKS.add("Native EMI refill uses preserved inputs; fresh chooser follows manager default, not pre-restart selection");
            }
            case 27 -> {
                var selected = ResourceLocation.parse(baseline.getString("selectedRecipe"));
                int amount = selected.equals(ANOTHER) ? 3 : 4;
                require(p.containerMenu.getCarried().is(item(selected)) && p.containerMenu.getCarried().getCount() == amount,
                        "Fresh native result pickup after restart differs from selected recipe");
                require(gridCount(p) == 0 && total(p, Items.STICK) == 6 && total(p, Items.WHITE_WOOL) == 12,
                        "Post-restart pickup consumed other than two sticks and four wool");
                require(count(p, item(ANOTHER)) == 0 && count(p, item(LETS_DO)) == 0, "Output duplicated into inventory before cursor return");
                OBSERVATIONS.put("freshCraftRecipe", selected.toString());
                OBSERVATIONS.put("freshCraftCursorCount", amount);
                CHECKS.add("Fresh post-restart selection and native pickup yield exactly one correct batch");
            }
            case 28 -> {
                closedInventory(p, 6, 12);
                var selected = ResourceLocation.parse(baseline.getString("selectedRecipe"));
                int amount = selected.equals(ANOTHER) ? 3 : 4;
                require(count(p, item(selected)) == amount && count(p, item(opposite(selected))) == 0,
                        "Native close with crafted cursor stack lost or duplicated output");
                unchangedPersistence(p);
                OBSERVATIONS.put("afterCursorReturn", accounting(p));
                OBSERVATIONS.put("craftedOutputInInventory", amount);
                CHECKS.add("Native close returns the crafted cursor stack exactly once; no chooser attachment or persistent key");
                saveReport(p);
                stopWhenEmpty = true;
            }
            default -> throw new IllegalArgumentException("Unknown probe action " + action);
        }
    }

    static ResourceLocation opposite(ResourceLocation id) { return id.equals(ANOTHER) ? LETS_DO : ANOTHER; }
    private static ResourceLocation managerDefault(ServerPlayer p) {
        var input = ((CraftingAccess) p.containerMenu).samerecipe$grid().asCraftInput();
        return p.server.getRecipeManager().getRecipeFor(RecipeType.CRAFTING, input, p.serverLevel()).orElseThrow().id();
    }
    private static CompoundTag attachments(ServerPlayer p) {
        return p.saveWithoutId(new CompoundTag()).getCompound("neoforge:attachments").copy();
    }
    private static boolean hasAttachmentRoot(ServerPlayer p) {
        return p.saveWithoutId(new CompoundTag()).contains("neoforge:attachments");
    }
    private static void unchangedPersistence(ServerPlayer p) {
        require(baseline.getBoolean("attachmentRoot") == hasAttachmentRoot(p)
                        && baseline.getCompound("attachments").equals(attachments(p)), "Saved attachments changed");
        require(baseline.getCompound("persistent").equals(p.getPersistentData()), "Persistent player data changed");
        require(NeoForgeRegistries.ATTACHMENT_TYPES.keySet().stream().noneMatch(k -> k.getNamespace().equals("samerecipe"))
                        && BuiltInRegistries.DATA_COMPONENT_TYPE.keySet().stream().noneMatch(k -> k.getNamespace().equals("samerecipe")),
                "Chooser registered a saved attachment or component");
        require(!p.saveWithoutId(new CompoundTag()).toString().contains("samerecipe"), "Chooser data found in serialized player");
    }
    private static void closedInventory(ServerPlayer p, int sticks, int wool) {
        require(p.containerMenu == p.inventoryMenu && p.inventoryMenu.getCarried().isEmpty() && gridCount(p) == 0,
                "Native close did not clear grid/cursor and restore inventory menu");
        require(count(p, Items.STICK) == sticks && count(p, Items.WHITE_WOOL) == wool && inputDrops(p).isEmpty(),
                "Closed inventory conservation mismatch: " + accounting(p));
    }
    private static void saveReport(ServerPlayer p) throws Exception {
        var report = new LinkedHashMap<String, Object>(provenance());
        report.put("passed", true);
        report.put("scenario", "graceful dedicated server restart with menu-scoped conflict choice");
        report.put("phase", phase());
        report.put("serverBoot", BOOT);
        report.put("checks", List.copyOf(CHECKS));
        report.put("observations", Map.copyOf(OBSERVATIONS));
        report.put("playerDataExported", false);
        Files.writeString(Path.of("server-results-" + phase() + ".json"),
                new GsonBuilder().setPrettyPrinting().create().toJson(report));
    }
}
