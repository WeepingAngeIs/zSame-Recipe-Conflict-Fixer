package dev.anya.samerecipe.test;

import com.mojang.authlib.GameProfile;
import dev.anya.samerecipe.network.ChoicesPayload;
import dev.anya.samerecipe.network.SelectPayload;
import dev.anya.samerecipe.server.RecipeChoices;
import dev.anya.samerecipe.server.RecipeEligibilityEvent;
import io.netty.channel.embedded.EmbeddedChannel;
import it.unimi.dsi.fastutil.ints.Int2ObjectOpenHashMap;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Consumer;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.network.Connection;
import net.minecraft.network.PacketSendListener;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.PacketFlow;
import net.minecraft.network.protocol.game.ServerboundContainerClickPacket;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.CommonListenerCookie;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.ClickType;
import net.minecraft.world.inventory.CraftingContainer;
import net.minecraft.world.inventory.CraftingMenu;
import net.minecraft.world.inventory.InventoryMenu;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.GameRules;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.network.registration.NetworkRegistry;
import net.neoforged.neoforge.registries.NeoForgeRegistries;

/** Exercises the actual patched menus/result slots on a disposable dedicated GameTest server. */
@PrefixGameTestTemplate(false)
public final class RecipeChoiceGameTests {
    private RecipeChoiceGameTests() {}

    @GameTest(template = "empty", templateNamespace = RecipeTestMod.ID, timeoutTicks = 200)
    public static void tableChoiceConsumesExactlyOnce(GameTestHelper helper) {
        try (Context ctx = open(helper, false)) {
            ctx.input(new ItemStack(Items.ECHO_SHARD));
            ChoicesPayload before = ctx.snapshot();
            helper.assertTrue(before.choices().size() == 2, "Exactly two loaded conflicts should be visible");
            ctx.choose("conflict_b");
            ctx.assertOutput(Items.EMERALD, 3);
            ctx.menu.clicked(0, 0, ClickType.PICKUP, ctx.player);
            helper.assertTrue(ctx.grid.isEmpty(), "One craft must consume the one ingredient");
            helper.assertTrue(ctx.menu.getCarried().is(Items.EMERALD) && ctx.menu.getCarried().getCount() == 3,
                    "Cursor must receive exactly three selected emeralds");
            ctx.menu.clicked(0, 0, ClickType.PICKUP, ctx.player);
            helper.assertTrue(ctx.menu.getCarried().getCount() == 3, "A repeated result click must not duplicate output");
        }
        helper.succeed();
    }

    @GameTest(template = "empty", templateNamespace = RecipeTestMod.ID, timeoutTicks = 200)
    public static void inventoryChoiceAndSingleRecipe(GameTestHelper helper) {
        try (Context ctx = open(helper, true)) {
            ctx.input(new ItemStack(Items.ECHO_SHARD));
            ctx.choose("conflict_b");
            ctx.assertOutput(Items.EMERALD, 3);
            ctx.menu.clicked(0, 0, ClickType.PICKUP, ctx.player);
            helper.assertTrue(ctx.grid.isEmpty(), "Inventory crafting must consume one input");
            helper.assertTrue(ctx.menu.getCarried().is(Items.EMERALD), "Inventory crafting must take the selected output");
            ctx.menu.setCarried(ItemStack.EMPTY);
            ctx.input(new ItemStack(Items.HEART_OF_THE_SEA));
            ctx.assertOutput(Items.GOLD_NUGGET, 4);
            helper.assertTrue(ctx.snapshot().choices().size() <= 1, "Single recipe must not create a branching choice");
            ctx.menu.clicked(0, 0, ClickType.PICKUP, ctx.player);
            helper.assertTrue(ctx.menu.getCarried().is(Items.GOLD_NUGGET) && ctx.menu.getCarried().getCount() == 4,
                    "Single recipe must preserve the native output and count");
        }
        helper.succeed();
    }

    @GameTest(template = "empty", templateNamespace = RecipeTestMod.ID, timeoutTicks = 200)
    public static void selectionNeverWritesPlayerOrItemState(GameTestHelper helper) {
        try (Context ctx = open(helper, false)) {
            ctx.player.getInventory().setItem(4, new ItemStack(Items.DIAMOND_SWORD));
            ctx.input(new ItemStack(Items.ECHO_SHARD, 4));
            CompoundTag playerBefore = ctx.player.saveWithoutId(new CompoundTag());
            Set<ResourceLocation> liveAttachmentsBefore = existingAttachments(ctx.player);
            CompoundTag persistentBefore = ctx.player.getPersistentData().copy();
            ListTag inventoryBefore = ctx.player.getInventory().save(new ListTag()).copy();
            List<ItemStack> gridBefore = copyGrid(ctx.grid);
            ctx.choose("conflict_a");
            ctx.choose("conflict_b");
            CompoundTag playerAfter = ctx.player.saveWithoutId(new CompoundTag());
            helper.assertTrue(liveAttachmentsBefore.equals(existingAttachments(ctx.player)),
                    "Choosing must not create live attachments even if their serialized value would be empty");
            helper.assertTrue(playerBefore.contains("neoforge:attachments") == playerAfter.contains("neoforge:attachments"),
                    "Choosing must not introduce an empty serialized attachment root");
            helper.assertTrue(NeoForgeRegistries.ATTACHMENT_TYPES.keySet().stream().noneMatch(key -> key.getNamespace().equals("samerecipe"))
                            && BuiltInRegistries.DATA_COMPONENT_TYPE.keySet().stream().noneMatch(key -> key.getNamespace().equals("samerecipe")),
                    "This chooser must register no saved attachment or item component type");
            helper.assertTrue(playerBefore.getCompound("neoforge:attachments").equals(playerAfter.getCompound("neoforge:attachments")),
                    "Choosing a recipe must not create or change saved player attachments");
            helper.assertTrue(persistentBefore.equals(ctx.player.getPersistentData()),
                    "Choosing a recipe must not change persistent player data");
            helper.assertTrue(inventoryBefore.equals(ctx.player.getInventory().save(new ListTag())),
                    "Choosing a recipe must not mutate inventory items");
            for (int i = 0; i < gridBefore.size(); i++) {
                helper.assertTrue(ItemStack.matches(gridBefore.get(i), ctx.grid.getItem(i)),
                        "Choosing a recipe must not change ingredient count or components at " + i);
            }
            RecipeChoices.close(ctx.player, ctx.menu.containerId, ctx.snapshot().sessionId());
            helper.assertTrue(RecipeChoices.snapshot(ctx.menu) == null, "Closing must release menu-owned selection state");
            helper.assertTrue(persistentBefore.equals(ctx.player.getPersistentData()), "Closing must not persist selection");
        }
        helper.succeed();
    }

    @GameTest(template = "empty", templateNamespace = RecipeTestMod.ID, timeoutTicks = 200)
    public static void staleAndForgedSelectionsCannotChangeResult(GameTestHelper helper) {
        try (Context ctx = open(helper, false)) {
            ctx.input(new ItemStack(Items.ECHO_SHARD));
            ChoicesPayload old = ctx.snapshot();
            ctx.input(new ItemStack(Items.ECHO_SHARD, 2));
            ChoicesPayload current = ctx.snapshot();
            helper.assertTrue(current.revision() != old.revision(), "Changing ingredient count must advance the revision");
            ResourceLocation selected = current.selectedId();
            ResourceLocation alternate = selected.equals(id("conflict_a")) ? id("conflict_b") : id("conflict_a");
            ItemStack output = ctx.menu.getSlot(0).getItem().copy();
            RecipeChoices.select(ctx.player, new SelectPayload(old.menuId(), old.sessionId(), old.revision(), alternate));
            RecipeChoices.select(ctx.player, new SelectPayload(current.menuId() + 1, current.sessionId(), current.revision(), alternate));
            RecipeChoices.select(ctx.player, new SelectPayload(current.menuId(), current.sessionId() + 1, current.revision(), alternate));
            RecipeChoices.select(ctx.player, new SelectPayload(current.menuId(), current.sessionId(), current.revision(), id("missing")));
            helper.assertTrue(ItemStack.matches(output, ctx.menu.getSlot(0).getItem()), "Invalid selections must not change result");
            helper.assertTrue(ctx.grid.getItem(0).getCount() == 2 && ctx.menu.getCarried().isEmpty(),
                    "Invalid selections must not consume or award anything");
        }
        helper.succeed();
    }

    @GameTest(template = "empty", templateNamespace = RecipeTestMod.ID, timeoutTicks = 200)
    public static void staleNativeResultClickCannotAwardOutput(GameTestHelper helper) {
        try (Context ctx = open(helper, false)) {
            ctx.input(new ItemStack(Items.ECHO_SHARD));
            ctx.choose("conflict_b");
            ctx.assertOutput(Items.EMERALD, 3);
            // Simulate an external mutation that has not emitted slotsChanged yet.
            ctx.grid.getItem(0).shrink(1);
            ctx.menu.clicked(0, 0, ClickType.PICKUP, ctx.player);
            helper.assertTrue(ctx.menu.getCarried().isEmpty(), "A stale displayed result must not be awarded after its input vanished");
            helper.assertTrue(ctx.menu.getSlot(0).getItem().isEmpty(), "The stale native result must be refreshed to empty");
            helper.assertTrue(count(ctx.player, Items.EMERALD) == 0, "No alternate path may award the stale output");
        }
        helper.succeed();
    }

    @GameTest(template = "empty", templateNamespace = RecipeTestMod.ID, timeoutTicks = 200)
    public static void rapidSelectionUsesRevisionAndShiftCraftStaysSelected(GameTestHelper helper) {
        try (Context ctx = open(helper, false)) {
            ctx.input(new ItemStack(Items.ECHO_SHARD, 32));
            ChoicesPayload first = ctx.snapshot();
            SelectPayload b = new SelectPayload(first.menuId(), first.sessionId(), first.revision(), id("conflict_b"));
            RecipeChoices.select(ctx.player, b);
            RecipeChoices.select(ctx.player, b);
            ctx.assertOutput(Items.EMERALD, 3);
            ctx.menu.clicked(0, 0, ClickType.QUICK_MOVE, ctx.player);
            helper.assertTrue(ctx.grid.isEmpty(), "Shift craft must consume all 32 ingredients once");
            helper.assertTrue(count(ctx.player, Items.EMERALD) == 96, "Shift craft must produce 32 times three selected emeralds");
            helper.assertTrue(count(ctx.player, Items.DIAMOND) == 0, "Shift craft must never switch to the other output");
        }
        helper.succeed();
    }

    @GameTest(template = "empty", templateNamespace = RecipeTestMod.ID, timeoutTicks = 200)
    public static void identicalOutputsStillInvalidateOldCraftPacket(GameTestHelper helper) {
        try (Context ctx = open(helper, false)) {
            ctx.input(new ItemStack(Items.LAVA_BUCKET));
            ctx.choose("identical_a");
            int oldState = ctx.menu.getStateId();
            ItemStack sameOutput = ctx.menu.getSlot(0).getItem().copy();
            ctx.choose("identical_b");
            helper.assertTrue(ItemStack.matches(sameOutput, ctx.menu.getSlot(0).getItem()), "This fixture requires identical outputs");
            helper.assertTrue(ctx.menu.getStateId() != oldState, "Different recipe/remainder must advance native click state even when output is identical");
            ctx.player.connection.handleContainerClick(new ServerboundContainerClickPacket(ctx.menu.containerId, oldState,
                    0, 0, ClickType.PICKUP, ItemStack.EMPTY, new Int2ObjectOpenHashMap<>()));
            helper.assertTrue(ctx.menu.getCarried().isEmpty() && ctx.grid.getItem(0).is(Items.LAVA_BUCKET),
                    "Old native result-click packet must not consume or award a newly selected identical output");
            ctx.menu.clicked(0, 0, ClickType.PICKUP, ctx.player);
            helper.assertTrue(ctx.menu.getCarried().is(Items.OBSIDIAN) && ctx.grid.getItem(0).is(Items.GLASS_BOTTLE),
                    "Fresh craft must use the newly selected remainder");
        }
        helper.succeed();
    }

    @GameTest(template = "empty", templateNamespace = RecipeTestMod.ID, timeoutTicks = 200)
    public static void eligibilityChangedByCraftStopsRemainingShiftBatch(GameTestHelper helper) {
        try (Context ctx = open(helper, false)) {
            ctx.input(new ItemStack(Items.ECHO_SHARD, 3));
            ctx.choose("conflict_b");
            AtomicBoolean deny = new AtomicBoolean();
            Consumer<RecipeEligibilityEvent> restrict = event -> {
                if (event.player() == ctx.player && event.recipe().id().equals(id("conflict_b")) && deny.get()) event.setCanceled(true);
            };
            Consumer<PlayerEvent.ItemCraftedEvent> crafted = event -> {
                if (event.getEntity() == ctx.player && event.getCrafting().is(Items.EMERALD)) deny.set(true);
            };
            NeoForge.EVENT_BUS.addListener(restrict);
            NeoForge.EVENT_BUS.addListener(crafted);
            try {
                ctx.menu.clicked(0, 0, ClickType.QUICK_MOVE, ctx.player);
                helper.assertTrue(deny.get(), "The real crafting event must have reached the fixture");
                helper.assertTrue(count(ctx.player, Items.EMERALD) == 3,
                        "A rule disabled after the first craft must stop later crafts in the same shift batch");
                helper.assertTrue(ctx.grid.getItem(0).is(Items.ECHO_SHARD) && ctx.grid.getItem(0).getCount() == 2,
                        "Rejected later batch steps must leave both remaining ingredients intact");
                helper.assertTrue(count(ctx.player, Items.DIAMOND) == 0, "A stopped batch must not switch to another recipe");
            } finally {
                NeoForge.EVENT_BUS.unregister(restrict);
                NeoForge.EVENT_BUS.unregister(crafted);
            }
        }
        helper.succeed();
    }

    @GameTest(template = "empty", templateNamespace = RecipeTestMod.ID, timeoutTicks = 200)
    public static void selectedRecipeControlsRemainder(GameTestHelper helper) {
        try (Context ctx = open(helper, false)) {
            ctx.input(new ItemStack(Items.MILK_BUCKET));
            ctx.choose("remainder_b");
            ctx.assertOutput(Items.GLOWSTONE_DUST, 3);
            ctx.menu.clicked(0, 0, ClickType.PICKUP, ctx.player);
            helper.assertTrue(ctx.menu.getCarried().is(Items.GLOWSTONE_DUST) && ctx.menu.getCarried().getCount() == 3,
                    "Selected recipe output must be used");
            helper.assertTrue(ctx.grid.getItem(0).is(Items.GLASS_BOTTLE) && ctx.grid.getItem(0).getCount() == 1,
                    "Selected custom recipe must return its glass bottle instead of the other recipe's bucket");
            helper.assertTrue(count(ctx.player, Items.BUCKET) == 0, "Wrong recipe remainder must not be awarded");
            ctx.menu.setCarried(ItemStack.EMPTY);
            ctx.input(new ItemStack(Items.MILK_BUCKET));
            ctx.choose("remainder_a");
            ctx.menu.clicked(0, 0, ClickType.QUICK_MOVE, ctx.player);
            helper.assertTrue(ctx.grid.getItem(0).is(Items.BUCKET), "Vanilla bucket remainder must survive quick move");
            helper.assertTrue(count(ctx.player, Items.REDSTONE) == 2, "Quick move should give one batch of redstone");
        }
        helper.succeed();
    }

    @GameTest(template = "empty", templateNamespace = RecipeTestMod.ID, timeoutTicks = 200)
    public static void fullInventoryCannotLoseIngredientsOrDuplicateOutput(GameTestHelper helper) {
        try (Context ctx = open(helper, false)) {
            for (int i = 0; i < 36; i++) ctx.player.getInventory().setItem(i, new ItemStack(Items.COBBLESTONE, 64));
            ctx.input(new ItemStack(Items.ECHO_SHARD));
            ctx.choose("conflict_b");
            ctx.menu.clicked(0, 0, ClickType.QUICK_MOVE, ctx.player);
            helper.assertTrue(ctx.grid.getItem(0).is(Items.ECHO_SHARD), "Blocked quick move must leave ingredients intact");
            helper.assertTrue(count(ctx.player, Items.EMERALD) == 0, "Blocked quick move must award nothing");
            ctx.player.getInventory().setItem(0, ItemStack.EMPTY);
            ctx.menu.clicked(0, 0, ClickType.QUICK_MOVE, ctx.player);
            helper.assertTrue(ctx.grid.isEmpty() && count(ctx.player, Items.EMERALD) == 3,
                    "After freeing space exactly one craft should occur");
        }
        helper.succeed();
    }

    @GameTest(template = "empty", templateNamespace = RecipeTestMod.ID, timeoutTicks = 200)
    public static void closeAndReopenRejectsPreviousSession(GameTestHelper helper) {
        try (Context ctx = open(helper, true)) {
            ctx.input(new ItemStack(Items.ECHO_SHARD));
            ctx.choose("conflict_b");
            ChoicesPayload old = ctx.snapshot();
            RecipeChoices.close(ctx.player, ctx.menu.containerId, old.sessionId());
            RecipeChoices.open(ctx.player, ctx.menu.containerId);
            ChoicesPayload reopened = ctx.snapshot();
            helper.assertTrue(reopened.sessionId() != old.sessionId(), "Even the reused inventory menu needs a fresh session");
            ItemStack before = ctx.menu.getSlot(0).getItem().copy();
            ResourceLocation other = reopened.selectedId().equals(id("conflict_a")) ? id("conflict_b") : id("conflict_a");
            RecipeChoices.select(ctx.player, new SelectPayload(old.menuId(), old.sessionId(), old.revision(), other));
            helper.assertTrue(ItemStack.matches(before, ctx.menu.getSlot(0).getItem()), "Old screen session must not affect reopened menu");
        }
        helper.succeed();
    }

    @GameTest(template = "empty", templateNamespace = RecipeTestMod.ID, timeoutTicks = 200)
    public static void disabledRecipesAndLimitedCraftingStayHidden(GameTestHelper helper) {
        boolean previous = helper.getLevel().getGameRules().getBoolean(GameRules.RULE_LIMITED_CRAFTING);
        try (Context ctx = open(helper, false)) {
            ctx.input(new ItemStack(Items.ECHO_SHARD));
            helper.assertTrue(ctx.snapshot().choices().stream().noneMatch(c -> c.recipeId().equals(id("disabled_echo"))),
                    "A false datapack load condition must not expose a disabled recipe");
            helper.getLevel().getGameRules().getRule(GameRules.RULE_LIMITED_CRAFTING).set(true, helper.getLevel().getServer());
            ctx.input(new ItemStack(Items.ECHO_SHARD, 2));
            helper.assertTrue(ctx.snapshot().choices().isEmpty(), "Unlearned recipes must be hidden with limited crafting");
            helper.assertTrue(ctx.menu.getSlot(0).getItem().isEmpty(), "Unlearned recipe must not be craftable");
            var allowed = helper.getLevel().getRecipeManager().byKey(id("conflict_b")).orElseThrow();
            ctx.player.awardRecipes(List.of(allowed));
            ctx.input(new ItemStack(Items.ECHO_SHARD));
            helper.assertTrue(ctx.snapshot().choices().size() == 1 && ctx.snapshot().choices().getFirst().recipeId().equals(id("conflict_b")),
                    "Only the known allowed recipe may be offered");
            ctx.assertOutput(Items.EMERALD, 3);
        } finally {
            helper.getLevel().getGameRules().getRule(GameRules.RULE_LIMITED_CRAFTING).set(previous, helper.getLevel().getServer());
        }
        helper.succeed();
    }

    @GameTest(template = "empty", templateNamespace = RecipeTestMod.ID, timeoutTicks = 200)
    public static void manyCandidatesAndTagOverlapAreEnumerated(GameTestHelper helper) {
        try (Context ctx = open(helper, false)) {
            ctx.input(new ItemStack(Items.NAUTILUS_SHELL));
            helper.assertTrue(ctx.snapshot().choices().size() == 18, "All 18 overflow fixture choices must reach the client");
            ctx.choose("many_17");
            ctx.assertOutput(Items.PRISMARINE_CRYSTALS, 1);
            ctx.input(new ItemStack(Items.LAPIS_LAZULI));
            helper.assertTrue(ctx.snapshot().choices().stream().anyMatch(c -> c.recipeId().equals(id("tag_a")))
                            && ctx.snapshot().choices().stream().anyMatch(c -> c.recipeId().equals(id("tag_b"))),
                    "Overlapping tag and exact item recipe must both match alongside vanilla lapis recipes");
            ctx.choose("tag_b");
            ctx.assertOutput(Items.BLUE_CONCRETE, 2);
        }
        helper.succeed();
    }

    @GameTest(template = "empty", templateNamespace = RecipeTestMod.ID, timeoutTicks = 400, batch = "samerecipe_reload")
    public static void resourceReloadInvalidatesOldSelection(GameTestHelper helper) {
        Context ctx = open(helper, false);
        ctx.input(new ItemStack(Items.ECHO_SHARD));
        ctx.choose("conflict_b");
        ChoicesPayload old = ctx.snapshot();
        CompletableFuture<Void> reload = helper.getLevel().getServer()
                .reloadResources(helper.getLevel().getServer().getPackRepository().getSelectedIds());
        helper.startSequence().thenWaitUntil(() -> helper.assertTrue(reload.isDone(), "Resource reload still running"))
                .thenExecute(() -> {
                    try (ctx) {
                        reload.join();
                        RecipeChoices.select(ctx.player, new SelectPayload(old.menuId(), old.sessionId(), old.revision(), id("conflict_b")));
                        ChoicesPayload refreshed = ctx.snapshot();
                        helper.assertTrue(refreshed != null && (refreshed.revision() != old.revision() || refreshed.sessionId() != old.sessionId()),
                                "Reload must invalidate old revision/session");
                        helper.assertTrue(ctx.grid.getItem(0).getCount() == 1 && ctx.menu.getCarried().isEmpty(),
                                "Reload/stale choice must not consume or award items");
                        ctx.choose("conflict_a");
                        ctx.menu.clicked(0, 0, ClickType.PICKUP, ctx.player);
                        helper.assertTrue(ctx.menu.getCarried().is(Items.DIAMOND) && ctx.menu.getCarried().getCount() == 2,
                                "Craft after reload must use refreshed selected recipe");
                    }
                }).thenSucceed();
    }

    private static ResourceLocation id(String path) {
        return ResourceLocation.fromNamespaceAndPath(RecipeTestMod.ID, path);
    }

    private static int count(ServerPlayer player, Item item) {
        int count = 0;
        for (int slot = 0; slot < player.getInventory().getContainerSize(); slot++) {
            ItemStack stack = player.getInventory().getItem(slot);
            if (stack.is(item)) count += stack.getCount();
        }
        return count;
    }

    private static List<ItemStack> copyGrid(CraftingContainer grid) {
        List<ItemStack> result = new ArrayList<>();
        for (int slot = 0; slot < grid.getContainerSize(); slot++) result.add(grid.getItem(slot).copy());
        return result;
    }

    private static Set<ResourceLocation> existingAttachments(ServerPlayer player) {
        Set<ResourceLocation> result = new TreeSet<>();
        for (var type : NeoForgeRegistries.ATTACHMENT_TYPES) {
            if (player.hasData(type)) result.add(NeoForgeRegistries.ATTACHMENT_TYPES.getKey(type));
        }
        return result;
    }

    static Context open(GameTestHelper helper, boolean inventory) {
        var server = helper.getLevel().getServer();
        var cookie = CommonListenerCookie.createInitial(new GameProfile(UUID.randomUUID(), "RecipeTest"), false);
        ServerPlayer player = new ServerPlayer(server, helper.getLevel(), cookie.gameProfile(), cookie.clientInformation());
        Connection connection = new Connection(PacketFlow.SERVERBOUND) {
            @Override
            public boolean isMemoryConnection() { return true; }

            @Override
            public void send(Packet<?> packet, PacketSendListener listener, boolean flush) {
                // This test client accepts server packets; native menu code still constructs every packet.
            }
        };
        EmbeddedChannel channel = new EmbeddedChannel(connection);
        NetworkRegistry.configureMockConnection(connection);
        server.getPlayerList().placeNewPlayer(connection, player, cookie);
        player.setGameMode(GameType.SURVIVAL);
        BlockPos table = helper.absolutePos(new BlockPos(1, 1, 1));
        player.teleportTo(table.getX() + 0.5, table.getY() + 0.5, table.getZ() + 0.5);
        if (!inventory) {
            helper.getLevel().setBlockAndUpdate(table, Blocks.CRAFTING_TABLE.defaultBlockState());
            player.openMenu(Blocks.CRAFTING_TABLE.defaultBlockState().getMenuProvider(helper.getLevel(), table));
        }
        AbstractContainerMenu menu = player.containerMenu;
        helper.assertTrue(inventory ? menu.getClass() == InventoryMenu.class : menu.getClass() == CraftingMenu.class,
                "Fixture must exercise the exact supported vanilla menu class");
        Set<ResourceLocation> beforeOpen = existingAttachments(player);
        CompoundTag persistentBeforeOpen = player.getPersistentData().copy();
        RecipeChoices.open(player, menu.containerId);
        helper.assertTrue(beforeOpen.equals(existingAttachments(player)) && persistentBeforeOpen.equals(player.getPersistentData()),
                "Opening the chooser must not create live attachments or persistent player data");
        return new Context(helper, player, menu, (CraftingContainer) menu.getSlot(1).container, channel);
    }

    record Context(GameTestHelper helper, ServerPlayer player, AbstractContainerMenu menu,
                           CraftingContainer grid, EmbeddedChannel channel) implements AutoCloseable {
        void input(ItemStack stack) {
            for (int slot = 0; slot < grid.getContainerSize(); slot++) grid.setItem(slot, ItemStack.EMPTY);
            grid.setItem(0, stack);
            menu.slotsChanged(grid);
        }

        ChoicesPayload snapshot() {
            ChoicesPayload snapshot = RecipeChoices.snapshot(menu);
            helper.assertTrue(snapshot != null, "Opened menu must have an ephemeral snapshot");
            return snapshot;
        }

        void choose(String recipe) {
            ChoicesPayload snapshot = snapshot();
            RecipeChoices.select(player, new SelectPayload(snapshot.menuId(), snapshot.sessionId(), snapshot.revision(), id(recipe)));
            helper.assertTrue(id(recipe).equals(snapshot().selectedId()), "Server must accept valid selected recipe " + recipe);
        }

        void assertOutput(Item item, int amount) {
            ItemStack result = menu.getSlot(0).getItem();
            helper.assertTrue(result.is(item) && result.getCount() == amount, "Expected output " + item + " x" + amount + ", got " + result);
        }

        @Override
        public void close() {
            ChoicesPayload snapshot = RecipeChoices.snapshot(menu);
            if (snapshot != null) RecipeChoices.close(player, menu.containerId, snapshot.sessionId());
            menu.setCarried(ItemStack.EMPTY);
            grid.clearContent();
            player.getInventory().clearContent();
            player.getServer().getPlayerList().remove(player);
            channel.finishAndReleaseAll();
        }
    }
}
