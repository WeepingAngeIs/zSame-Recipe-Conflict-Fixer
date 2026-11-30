package dev.anya.samerecipe.server;

import dev.anya.samerecipe.SameRecipe;
import dev.anya.samerecipe.network.ChoicesPayload;
import dev.anya.samerecipe.network.SelectPayload;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.concurrent.atomic.AtomicLong;
import net.minecraft.core.NonNullList;
import net.minecraft.network.protocol.game.ClientboundContainerSetSlotPacket;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.TickTask;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.ClickType;
import net.minecraft.world.inventory.CraftingContainer;
import net.minecraft.world.inventory.CraftingMenu;
import net.minecraft.world.inventory.InventoryMenu;
import net.minecraft.world.inventory.ResultContainer;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.crafting.CraftingInput;
import net.minecraft.world.item.crafting.CraftingRecipe;
import net.minecraft.world.item.crafting.RecipeHolder;
import net.minecraft.world.item.crafting.RecipeType;
import net.minecraft.world.level.GameRules;
import net.minecraft.world.level.Level;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.OnDatapackSyncEvent;
import net.neoforged.neoforge.event.entity.player.PlayerContainerEvent;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.tick.PlayerTickEvent;
import net.neoforged.neoforge.network.PacketDistributor;
import org.jetbrains.annotations.Nullable;

/**
 * Server-thread authority for supported vanilla menus. All choices live on the menu itself.
 * Native menu/slot code still transfers outputs, consumes inputs, awards recipes, and handles remainders.
 */
public final class RecipeChoices {
    private static final AtomicLong SESSIONS = new AtomicLong();
    private static final AtomicLong RECIPE_EPOCH = new AtomicLong();
    private RecipeChoices() {}

    public static boolean supported(AbstractContainerMenu menu) {
        return menu.getClass() == CraftingMenu.class || menu.getClass() == InventoryMenu.class;
    }

    private static @Nullable MenuSession state(AbstractContainerMenu menu) {
        return menu instanceof SessionAccess access ? access.samerecipe$session() : null;
    }

    public static @Nullable ChoicesPayload snapshot(AbstractContainerMenu menu) {
        MenuSession session = state(menu);
        return session == null ? null : session.snapshot;
    }

    public static void open(ServerPlayer player, int menuId) {
        AbstractContainerMenu menu = player.containerMenu;
        if (menu.containerId != menuId || !supported(menu) || !menu.stillValid(player) || player.isSpectator()) return;
        if (!SameRecipe.chooserEnabled()) {
            send(player, new ChoicesPayload(menuId, 0, 0, null, List.of(), "Chooser inactive: " + SameRecipe.inactiveReason()));
            return;
        }
        MenuSession old = state(menu);
        if (old != null) {
            if (changed(old, ((CraftingAccess) menu).samerecipe$grid())) refresh(menu, player, true);
            else publish(menu, player);
            return;
        }
        ((SessionAccess) menu).samerecipe$session(new MenuSession(SESSIONS.incrementAndGet()));
        refresh(menu, player, true);
    }

    public static void select(ServerPlayer player, SelectPayload request) {
        AbstractContainerMenu menu = player.containerMenu;
        MenuSession session = state(menu);
        if (!SameRecipe.chooserEnabled() || !supported(menu) || session == null) return;
        long tick = player.serverLevel().getGameTime();
        if (session.lastSelectionTick != tick) { session.lastSelectionTick = tick; session.selectionsThisTick = 0; }
        // Bound rejected traffic too: one final rejection acknowledgement, then no further
        // recipe scans or packet responses until the next server tick.
        int requests = ++session.selectionsThisTick;
        if (requests > 9) return;
        boolean throttled = requests > 8;
        if (request.menuId() != menu.containerId || request.sessionId() != session.id) {
            publish(menu, player);
            return;
        }
        boolean valid = !throttled && !session.inClick && menu.stillValid(player) && !player.isSpectator()
                && request.revision() == session.revision && !changed(session, ((CraftingAccess) menu).samerecipe$grid())
                && session.snapshot != null && session.snapshot.choices().stream().anyMatch(c -> c.recipeId().equals(request.recipeId()));
        if (valid) {
            CraftingInput input = ((CraftingAccess) menu).samerecipe$grid().asCraftInput();
            RecipeHolder<CraftingRecipe> candidate = matching(menu, player, input).stream()
                    .filter(r -> r.id().equals(request.recipeId())).findFirst().orElse(null);
            if (candidate != null) session.selected = candidate.id();
        }
        // A response always advances the revision, including rejected stale choices. No optimistic output.
        refresh(menu, player, true);
        menu.broadcastChanges();
    }

    public static void close(ServerPlayer player, int menuId, long sessionId) {
        AbstractContainerMenu menu = player.containerMenu;
        MenuSession session = state(menu);
        if (menu.containerId == menuId && session != null && session.id == sessionId) {
            clear(menu);
            if (supported(menu)) menu.slotsChanged(((CraftingAccess) menu).samerecipe$grid());
        }
    }

    public static void clear(AbstractContainerMenu menu) {
        if (menu instanceof SessionAccess access) access.samerecipe$session(null);
    }

    /** Called after the native recipe calculation; single-recipe results are byte-for-byte unchanged. */
    public static void gridChanged(AbstractContainerMenu menu, Level level, Player player,
                                   CraftingContainer grid, ResultContainer result) {
        if (!level.isClientSide && player instanceof ServerPlayer serverPlayer && SameRecipe.chooserEnabled()
                && supported(menu) && player.containerMenu == menu && state(menu) != null) {
            refresh(menu, serverPlayer, true);
        }
    }

    /** FastBench 9.1.3 bridge: own updates only while this exact vanilla menu has an active session. */
    public static boolean fastBenchUpdate(Level level, Player player, CraftingContainer grid, ResultContainer result, boolean queued) {
        AbstractContainerMenu menu = player.containerMenu;
        MenuSession session = state(menu);
        if (level.isClientSide || !(player instanceof ServerPlayer serverPlayer) || !SameRecipe.chooserEnabled()
                || !supported(menu) || session == null) return false;
        // FastBench's delayed RecipePayload has no menu ID. An old menu's queued update
        // must not overwrite the currently open chooser's result on the client.
        if (((CraftingAccess) menu).samerecipe$grid() != grid) return true;
        // FastBench batches consumption inside one operation. Replacing its cached recipe halfway
        // through that operation would separate the output recipe from its consumption/remainders.
        if (!queued || !session.inClick) refresh(menu, serverPlayer, true);
        return true;
    }

    private static List<RecipeHolder<CraftingRecipe>> matching(AbstractContainerMenu menu, ServerPlayer player, CraftingInput input) {
        List<RecipeHolder<CraftingRecipe>> matches = new ArrayList<>();
        for (RecipeHolder<CraftingRecipe> holder : player.serverLevel().getRecipeManager().getRecipesFor(RecipeType.CRAFTING, input, player.level())) {
            if (eligible(menu, player, input, holder)) matches.add(holder);
        }
        matches.sort(Comparator.comparing(r -> r.id().toString()));
        return matches;
    }

    private static boolean eligible(AbstractContainerMenu menu, ServerPlayer player, CraftingInput input, RecipeHolder<CraftingRecipe> holder) {
        CraftingRecipe recipe = holder.value();
        if (!recipe.matches(input, player.level())) return false;
        if (!recipe.isSpecial() && player.level().getGameRules().getBoolean(GameRules.RULE_LIMITED_CRAFTING)
                && !player.getRecipeBook().contains(holder)) return false;
        ItemStack output = recipe.assemble(input, player.registryAccess());
        if (output.isEmpty() || !output.isItemEnabled(player.level().enabledFeatures())) return false;
        return !NeoForge.EVENT_BUS.post(new RecipeEligibilityEvent(player, menu, input, holder, output)).isCanceled();
    }

    private static void refresh(AbstractContainerMenu menu, ServerPlayer player, boolean publish) {
        MenuSession session = state(menu);
        if (session == null || session.refreshing || !supported(menu)) return;
        session.refreshing = true;
        try {
            CraftingAccess access = (CraftingAccess) menu;
            CraftingContainer grid = access.samerecipe$grid();
            boolean changed = changed(session, grid);
            if (changed && !session.inClick) session.selected = null;
            session.epoch = RECIPE_EPOCH.get();
            session.inputs = copyInputs(grid);
            CraftingInput input = grid.asCraftInput();
            List<RecipeHolder<CraftingRecipe>> candidates = matching(menu, player, input);
            session.candidates = List.copyOf(candidates);
            ResourceLocation wanted = session.inClick ? session.lockedRecipe : session.selected;
            RecipeHolder<CraftingRecipe> chosen = wanted == null ? null : candidates.stream()
                    .filter(r -> r.id().equals(wanted)).findFirst().orElse(null);
            if (chosen == null && !session.inClick) {
                // Preserve the active manager's default when accessible; otherwise use the
                // first allowed candidate (e.g. limited-crafting knows only one alternative).
                var defaultRecipe = player.serverLevel().getRecipeManager().getRecipeFor(RecipeType.CRAFTING, input, player.level());
                if (defaultRecipe.isPresent()) {
                    ResourceLocation defaultId = defaultRecipe.get().id();
                    chosen = candidates.stream().filter(r -> r.id().equals(defaultId)).findFirst().orElse(null);
                }
                if (chosen == null && !candidates.isEmpty()) chosen = candidates.getFirst();
            }
            session.selected = chosen == null ? null : chosen.id();
            ItemStack output = chosen == null ? ItemStack.EMPTY : chosen.value().assemble(input, player.registryAccess());
            if (chosen != null && !access.samerecipe$result().setRecipeUsed(player.level(), player, chosen)) {
                output = ItemStack.EMPTY; session.selected = null;
            }
            if (chosen == null) access.samerecipe$result().setRecipeUsed(null);
            // Bind every chooser revision to vanilla's click state ID, even if two recipes
            // assemble identical stacks but differ in remainders, permissions, or ingredients.
            applyResult(menu, player, access.samerecipe$result(), output, true);
            session.revision++;
            List<ChoicesPayload.Choice> visible = new ArrayList<>();
            for (RecipeHolder<CraftingRecipe> holder : candidates) {
                if (visible.size() >= ChoicesPayload.MAX_CHOICES) break;
                visible.add(new ChoicesPayload.Choice(holder.id(), holder.value().assemble(input, player.registryAccess()).copy()));
            }
            // If the manager's default lies beyond the display cap, keep it represented.
            if (chosen != null && visible.stream().noneMatch(c -> c.recipeId().equals(session.selected)) && !visible.isEmpty()) {
                visible.set(visible.size() - 1, new ChoicesPayload.Choice(chosen.id(), output.copy()));
            }
            String notice = candidates.size() > ChoicesPayload.MAX_CHOICES
                    ? "Showing " + ChoicesPayload.MAX_CHOICES + " of " + candidates.size() + " matching recipes." : "";
            session.snapshot = new ChoicesPayload(menu.containerId, session.id, session.revision, session.selected, visible, notice);
            if (publish && !session.inClick) publish(menu, player);
        } finally {
            session.refreshing = false;
        }
    }

    private static void applyResult(AbstractContainerMenu menu, ServerPlayer player, ResultContainer result, ItemStack output) {
        applyResult(menu, player, result, output, false);
    }

    private static void applyResult(AbstractContainerMenu menu, ServerPlayer player, ResultContainer result, ItemStack output, boolean forceRevision) {
        if (forceRevision || !ItemStack.matches(result.getItem(0), output)) {
            result.setItem(0, output.copy());
            menu.setRemoteSlot(0, output.copy());
            if (player.connection != null) player.connection.send(new ClientboundContainerSetSlotPacket(menu.containerId, menu.incrementStateId(), 0, output.copy()));
        }
    }

    private static void publish(AbstractContainerMenu menu, ServerPlayer player) {
        MenuSession session = state(menu);
        if (session == null || session.snapshot == null || session.publicationQueued || player.getServer() == null) return;
        session.publicationQueued = true;
        // Native handleContainerClick suppresses remote slot updates while clicked() runs.
        // Defer until that stack has unwound, then flush inputs before the chooser snapshot.
        // Coalescing also prevents rapid/replayed requests from flooding duplicate views.
        player.getServer().tell(new TickTask(player.getServer().getTickCount(), () -> {
            if (state(menu) != session) return;
            session.publicationQueued = false;
            if (player.containerMenu != menu || player.connection == null) return;
            menu.broadcastChanges();
            ChoicesPayload payload = session.snapshot;
            if (payload != null) send(player, payload);
        }));
    }

    private static void send(ServerPlayer player, ChoicesPayload payload) {
        if (player.connection != null) PacketDistributor.sendToPlayer(player, payload);
    }

    private static List<ItemStack> copyInputs(CraftingContainer grid) {
        List<ItemStack> inputs = new ArrayList<>(grid.getContainerSize());
        for (int slot = 0; slot < grid.getContainerSize(); slot++) inputs.add(grid.getItem(slot).copy());
        return List.copyOf(inputs);
    }

    private static boolean sameInputs(List<ItemStack> inputs, CraftingContainer grid, boolean includeCount) {
        if (inputs.size() != grid.getContainerSize()) return false;
        for (int i = 0; i < inputs.size(); i++) {
            ItemStack a = inputs.get(i), b = grid.getItem(i);
            if (includeCount ? !ItemStack.matches(a, b) : !ItemStack.isSameItemSameComponents(a, b)) return false;
        }
        return true;
    }

    private static boolean changed(MenuSession session, CraftingContainer grid) {
        return session.epoch != RECIPE_EPOCH.get() || !sameInputs(session.inputs, grid, true);
    }

    /** Rechecks the full inventory snapshot before the native output transfer can begin. */
    public static boolean beforeClick(AbstractContainerMenu menu, Player player, int slot, ClickType type) {
        if (!(player instanceof ServerPlayer serverPlayer) || !SameRecipe.chooserEnabled() || !supported(menu) || slot != 0) return true;
        MenuSession session = state(menu);
        if (session == null) return true;
        if (session.inClick) return prepareBatchStep(menu, serverPlayer);
        CraftingAccess access = (CraftingAccess) menu;
        if (player.containerMenu != menu || !menu.stillValid(player) || player.isSpectator() || changed(session, access.samerecipe$grid())) {
            refresh(menu, serverPlayer, true); resync(menu); return false;
        }
        CraftingInput input = access.samerecipe$grid().asCraftInput();
        RecipeHolder<CraftingRecipe> chosen = matching(menu, serverPlayer, input).stream()
                .filter(r -> r.id().equals(session.selected)).findFirst().orElse(null);
        if (chosen == null || !ItemStack.matches(chosen.value().assemble(input, player.registryAccess()), access.samerecipe$result().getItem(0))) {
            refresh(menu, serverPlayer, true); resync(menu); return false;
        }
        session.inClick = true;
        session.lockedRecipe = chosen.id();
        session.takingRecipe = chosen;
        session.clickInputs = copyInputs(access.samerecipe$grid());
        return true;
    }

    private static boolean prepareBatchStep(AbstractContainerMenu menu, ServerPlayer player) {
        MenuSession session = state(menu);
        if (session == null || !session.inClick) return true;
        CraftingAccess access = (CraftingAccess) menu;
        CraftingInput input = access.samerecipe$grid().asCraftInput();
        RecipeHolder<CraftingRecipe> chosen = matching(menu, player, input).stream()
                .filter(r -> r.id().equals(session.lockedRecipe)).findFirst().orElse(null);
        if (session.epoch != RECIPE_EPOCH.get() || chosen == null
                || !ItemStack.matches(chosen.value().assemble(input, player.registryAccess()), access.samerecipe$result().getItem(0))) {
            applyResult(menu, player, access.samerecipe$result(), ItemStack.EMPTY);
            return false;
        }
        session.takingRecipe = chosen;
        return true;
    }

    public static void afterClick(AbstractContainerMenu menu, Player player) {
        if (!(player instanceof ServerPlayer serverPlayer)) return;
        MenuSession session = state(menu);
        if (session == null || !session.inClick) return;
        CraftingContainer grid = ((CraftingAccess) menu).samerecipe$grid();
        ResourceLocation retained = sameInputs(session.clickInputs, grid, false) ? session.lockedRecipe : null;
        session.inClick = false;
        session.standaloneQuickMove = false;
        session.lockedRecipe = null;
        session.takingRecipe = null;
        session.clickInputs = List.of();
        session.selected = retained;
        // Consumption changed counts; it is a new revision, but can retain a still-matching choice.
        session.inputs = copyInputs(grid);
        refresh(menu, serverPlayer, true);
    }

    public static boolean beforeQuickMove(AbstractContainerMenu menu, Player player, int slot) {
        if (!(player instanceof ServerPlayer serverPlayer) || !supported(menu) || slot != 0 || state(menu) == null) return true;
        MenuSession session = state(menu);
        if (session.inClick) return prepareBatchStep(menu, serverPlayer);
        boolean allowed = beforeClick(menu, player, slot, ClickType.QUICK_MOVE);
        if (allowed && session.inClick) session.standaloneQuickMove = true;
        return allowed;
    }

    public static void afterQuickMove(AbstractContainerMenu menu, Player player) {
        MenuSession session = state(menu);
        if (session != null && session.standaloneQuickMove) afterClick(menu, player);
    }

    /** Revalidates every iteration of FastBench's own internal shift-crafting loop. */
    public static boolean fastBenchCanCraft(AbstractContainerMenu menu, Player player, CraftingRecipe recipe, CraftingInput input, Level level) {
        if (!(player instanceof ServerPlayer serverPlayer) || !SameRecipe.chooserEnabled() || !supported(menu)) return recipe.matches(input, level);
        MenuSession session = state(menu);
        if (session == null) return recipe.matches(input, level);
        RecipeHolder<CraftingRecipe> holder = session.takingRecipe;
        if (!session.inClick || session.epoch != RECIPE_EPOCH.get() || player.containerMenu != menu || holder == null
                || holder.value() != recipe || !holder.id().equals(session.lockedRecipe)
                || !menu.stillValid(player) || player.isSpectator()) return false;
        var live = serverPlayer.serverLevel().getRecipeManager().byKey(holder.id());
        return live.isPresent() && live.get().value() == recipe && eligible(menu, serverPlayer, input, holder);
    }

    /** Called within native ResultSlot.onTake while NeoForge's crafting-player context is installed. */
    public static @Nullable NonNullList<ItemStack> remainingItems(Player player, CraftingContainer grid, CraftingInput input) {
        if (!(player instanceof ServerPlayer) || !SameRecipe.chooserEnabled() || !supported(player.containerMenu)) return null;
        MenuSession session = state(player.containerMenu);
        if (session == null || !session.inClick || session.takingRecipe == null
                || ((CraftingAccess) player.containerMenu).samerecipe$grid() != grid) return null;
        return session.takingRecipe.value().getRemainingItems(input);
    }

    /** Vanilla state IDs supplement the chooser revision for the actual result-click packet. */
    public static boolean rejectStaleResultPacket(ServerPlayer player, int menuId, int slot, int stateId) {
        AbstractContainerMenu menu = player.containerMenu;
        if (!SameRecipe.chooserEnabled() || !supported(menu) || state(menu) == null || slot != 0) return false;
        if (menuId != menu.containerId || stateId != menu.getStateId()) {
            refresh(menu, player, true); resync(menu); return true;
        }
        return false;
    }

    private static void resync(AbstractContainerMenu menu) { menu.sendAllDataToRemote(); }

    public static void invalidateAll() { RECIPE_EPOCH.incrementAndGet(); }

    public static void onDatapackSync(OnDatapackSyncEvent event) {
        if (event.getPlayer() == null) {
            invalidateAll();
            event.getRelevantPlayers().forEach(player -> {
                if (state(player.containerMenu) != null) refresh(player.containerMenu, player, true);
            });
        }
    }

    public static void onContainerClosed(PlayerContainerEvent.Close event) { clear(event.getContainer()); }

    public static void onLogout(PlayerEvent.PlayerLoggedOutEvent event) {
        clear(event.getEntity().containerMenu);
        clear(event.getEntity().inventoryMenu);
    }

    public static void onPlayerTick(PlayerTickEvent.Post event) {
        if (!(event.getEntity() instanceof ServerPlayer player)) return;
        if (player.containerMenu != player.inventoryMenu) clear(player.inventoryMenu);
        if (player.tickCount % 20 == 0 && state(player.containerMenu) != null && supported(player.containerMenu)) {
            MenuSession session = state(player.containerMenu);
            if (changed(session, ((CraftingAccess) player.containerMenu).samerecipe$grid())) refresh(player.containerMenu, player, true);
        }
    }
}
