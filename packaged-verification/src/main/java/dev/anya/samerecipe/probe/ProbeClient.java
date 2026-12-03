package dev.anya.samerecipe.probe;

import com.google.gson.GsonBuilder;
import dev.anya.samerecipe.client.ClientRecipePicker;
import dev.anya.samerecipe.client.PickerLayout;
import dev.anya.samerecipe.network.SelectPayload;
import dev.emi.emi.api.EmiApi;
import dev.emi.emi.api.widget.RecipeFillButtonWidget;
import dev.emi.emi.screen.RecipeScreen;
import dev.emi.emi.screen.WidgetGroup;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.BooleanSupplier;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Screenshot;
import net.minecraft.client.gui.screens.ConnectScreen;
import net.minecraft.client.gui.screens.DisconnectedScreen;
import net.minecraft.client.gui.screens.TitleScreen;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.client.gui.screens.inventory.CraftingScreen;
import net.minecraft.client.multiplayer.ServerData;
import net.minecraft.client.multiplayer.resolver.ServerAddress;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.ModList;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.RenderFrameEvent;
import net.neoforged.neoforge.network.PacketDistributor;
import org.lwjgl.glfw.GLFW;
import org.lwjgl.system.MemoryStack;

import static dev.anya.samerecipe.probe.ProbeMod.require;

/** Hosted native input on a real client connected to a separate dedicated server. */
@EventBusSubscriber(modid = ProbeMod.ID, value = Dist.CLIENT)
public final class ProbeClient {
    private record Step(String name, BooleanSupplier ready, Runnable action) {}
    private static final List<Step> STEPS = new ArrayList<>();
    private static final List<String> CHECKS = new ArrayList<>();
    private static final List<Map<String, Object>> CAPTURES = new ArrayList<>();
    private static final List<Map<String, Object>> NATIVE_CLICKS = new ArrayList<>();
    private static final Map<Integer, ProbeMod.Reply> REPLIES = new LinkedHashMap<>();
    private static int index, frames;
    private static long started, totalFrames, captureAfter;
    private static boolean initialized, finished, executing, expectedDisconnect;
    private static volatile boolean screenshotDone = true;
    private static String queuedCapture;
    private static ClientRecipePicker.View oldView;
    private static ResourceLocation postReconnectDefault;
    private static ResourceLocation restartChoice;
    private static ResourceLocation replacementFirstChoice;
    private static ClientRecipePicker.View replacementInitial, replacementEmpty;
    private static ResourceLocation shiftChoice;
    private static ClientRecipePicker.View shiftInitial;
    private static ResourceLocation capacityChoice;
    private static ClientRecipePicker.View capacityInitial;

    @SubscribeEvent public static void pre(RenderFrameEvent.Pre e) {
        if (Boolean.getBoolean("samerecipe.focusedProbe") && initialized && !finished) mc().getToasts().clear();
    }
    @SubscribeEvent public static void frame(RenderFrameEvent.Post e) {
        if (!Boolean.getBoolean("samerecipe.focusedProbe") || finished || executing) return;
        executing = true;
        try {
            totalFrames++;
            if (!initialized) {
                initialized = true;
                require("true".equals(System.getenv("GITHUB_ACTIONS")), "Hosted probe must run in Actions");
                require(System.getenv("DISPLAY") != null, "Hosted Xvfb display is required");
                ProbeMod.replies = reply -> {
                    REPLIES.put(reply.action(), reply);
                    if (!reply.success()) fail(new IllegalStateException("Server action " + reply.action() + ": " + reply.detail()));
                };
                sequence(); started = System.nanoTime();
            }
            frames++;
            if (finished) return;
            if (queuedCapture != null && totalFrames >= captureAfter) {
                String name = queuedCapture; queuedCapture = null; captureNow(name);
            }
            require(!(mc().screen instanceof DisconnectedScreen) || expectedDisconnect,
                    "Unexpected disconnect at " + STEPS.get(index).name());
            require(System.nanoTime() - started < 120_000_000_000L,
                    "Timeout at " + STEPS.get(index).name() + " screen=" + mc().screen + " view=" + ClientRecipePicker.view());
            Step s = STEPS.get(index);
            if (s.ready().getAsBoolean()) {
                System.out.println("SAMERECIPE_FOCUSED_STEP " + index + " " + s.name());
                s.action().run(); index++; frames = 0; started = System.nanoTime();
            }
        } catch (Throwable t) { fail(t); }
        finally { executing = false; }
    }

    private static void sequence() {
        if (CapacityShiftProbe.enabled()) { capacityShiftSequence(); return; }
        if (ShiftCraftProbe.enabled()) { shiftCraftSequence(); return; }
        if (InputReplacementProbe.enabled()) { inputReplacementSequence(); return; }
        if (CompactProbe.enabled()) { compactSequence(); return; }
        if (RestartProbe.enabled()) { restartSequence(); return; }
        boolean reconnectOnly = Boolean.getBoolean("samerecipe.probeReconnectOnly");
        add("connect exact packaged candidate", () -> mc().getOverlay() == null && mc().screen != null, () -> {
            ProbeMod.provenance();
            require(ModList.get().isLoaded("jei") && ModList.get().isLoaded("emi"), "Both exact viewers must load");
            connect();
        });
        if (!reconnectOnly) {
        add("prepare real workbench and inventory", () -> mc().player != null, () -> command(1));
        add("open original Let’s Do recipe in EMI", () -> readyEmpty(1) && indexed(), () -> show(ProbeMod.LETS_DO));
        add("capture actual recipe viewer", () -> recipeScreen() && frames > 15, () -> capture("01-emi-original-curtain-recipe.png"));
        add("native EMI plus click", () -> screenshotDone, ProbeClient::clickFill);
        add("assert real single-batch viewer fill", ProbeClient::readyChoices, () -> command(2));
        add("expand compact chooser", () -> reply(2), ProbeClient::expand);
        add("select three-curtain option", ProbeClient::expanded, () -> choose(ProbeMod.ANOTHER));
        add("select four-curtain option", () -> selected(ProbeMod.ANOTHER), () -> choose(ProbeMod.LETS_DO));
        add("capture real output identity/count and tooltip", () -> selected(ProbeMod.LETS_DO), () -> {
            output(ProbeMod.LETS_DO, 4); checkLayout(); hoverChoice(ProbeMod.LETS_DO);
            capture("02-real-conflict-four-curtains.png");
        });
        add("native selected result pickup", () -> screenshotDone, ProbeClient::clickResult);
        add("server verifies single selected craft", () -> frames > 15, () -> command(3));
        add("prepare maximum-fill case", () -> reply(3), () -> command(4));
        add("open original recipe for Shift plus", () -> readyEmpty(4) && indexed(), () -> show(ProbeMod.LETS_DO));
        add("hold actual Shift key", () -> recipeScreen() && frames > 12, () -> x11("keydown", "Shift_L"));
        add("native EMI Shift plus", () -> frames > 3, ProbeClient::clickFill);
        add("release actual Shift key", () -> frames > 3, () -> x11("keyup", "Shift_L"));
        add("server verifies all four filled batches", ProbeClient::readyChoices, () -> command(5));
        add("expand after maximum fill", () -> reply(5), ProbeClient::expand);
        add("choose other original mod output", ProbeClient::expanded, () -> choose(ProbeMod.ANOTHER));
        add("capture maximum filled real conflict", () -> selected(ProbeMod.ANOTHER), () -> {
            output(ProbeMod.ANOTHER, 3); checkLayout(); hoverChoice(ProbeMod.ANOTHER);
            capture("03-emi-shift-fill-three-curtain-selection.png");
        });
        add("hold Shift for native result click", () -> screenshotDone, () -> x11("keydown", "Shift_L"));
        add("native shift craft", () -> frames > 3, ProbeClient::clickResult);
        add("release craft Shift", () -> frames > 3, () -> x11("keyup", "Shift_L"));
        add("server verifies exact twelve outputs", () -> frames > 15, () -> command(6));
        }
        add("prepare active selection before reconnect", () -> reconnectOnly ? mc().player != null && frames > 10 : reply(6), () -> command(7));
        add("viewer recipe before reconnect", () -> readyEmpty(7) && indexed(), () -> show(ProbeMod.LETS_DO));
        add("viewer fill before reconnect", () -> recipeScreen() && frames > 12, ProbeClient::clickFill);
        add("expand before reconnect", ProbeClient::readyChoices, ProbeClient::expand);
        add("select before reconnect", ProbeClient::expanded, () -> choose(ProbeMod.LETS_DO));
        add("record ingredients before disconnect", () -> selected(ProbeMod.LETS_DO), () -> command(11));
        add("disconnect with active server selection", () -> reply(11), () -> {
            oldView = view(); expectedDisconnect = true;
            mc().getConnection().getConnection().disconnect(Component.literal("Disposable focused reconnect verification"));
        });
        add("confirm cleanup then reconnect", () -> mc().player == null && frames > 15, () -> {
            require(ClientRecipePicker.view().isEmpty(), "Chooser survived disconnect"); connect();
        });
        add("prepare after dedicated reconnect", () -> mc().player != null, () -> command(8));
        add("viewer rebuilt real recipe after reconnect", () -> readyEmpty(8) && indexed(), () -> show(ProbeMod.LETS_DO));
        add("native viewer fill after reconnect", () -> recipeScreen() && frames > 15, ProbeClient::clickFill);
        add("reject old-session selection over real connection", ProbeClient::readyChoices, () -> {
            require(view().sessionId() != oldView.sessionId(), "Menu session persisted across reconnect");
            postReconnectDefault = view().selectedId();
            var opposite = postReconnectDefault.equals(ProbeMod.LETS_DO) ? ProbeMod.ANOTHER : ProbeMod.LETS_DO;
            PacketDistributor.sendToServer(new SelectPayload(oldView.menuId(), oldView.sessionId(), oldView.revision(), opposite));
        });
        add("old session cannot override new grid", () -> readyChoices() && frames > 15, () -> {
            require(view().selectedId().equals(postReconnectDefault), "Stale pre-reconnect choice changed new result");
            CHECKS.add("Actual dedicated reconnect, viewer reindex/fill, fresh session, old-session packet rejected");
            expand();
        });
        add("post-reconnect select other option", ProbeClient::expanded, () -> choose(ProbeMod.ANOTHER));
        add("post-reconnect choose four curtains", () -> selected(ProbeMod.ANOTHER), () -> choose(ProbeMod.LETS_DO));
        add("capture original post-reconnect gameplay", () -> selected(ProbeMod.LETS_DO), () -> {
            output(ProbeMod.LETS_DO, 4); checkLayout(); move(20, 150);
            capture("04-dedicated-reconnect-real-choice.png");
        });
        add("native pickup after reconnect", () -> screenshotDone, ProbeClient::clickResult);
        add("server verifies post-reconnect craft", () -> frames > 15, () -> command(9));
        add("save server evidence", () -> reply(9), () -> command(10));
        add("save client evidence", () -> reply(10) && screenshotDone, () -> finish(true, null));
    }

    private static void inputReplacementSequence() {
        add("connect exact packaged beta.1 for one native input replacement", () -> mc().getOverlay() == null && mc().screen != null, () -> {
            ProbeMod.provenance();
            require(mc().getWindow().getWidth() == 640 && mc().getWindow().getHeight() == 480
                    && mc().getWindow().getGuiScale() == 2, "Expected approved compact viewport");
            connect();
        });
        add("prepare one native workbench and two approved ordinary ingredients", () -> mc().player != null && frames > 10, () -> command(50));
        add("native pickup of echo shard", () -> readyEmpty(50), () -> clickSlot(10));
        add("native echo shard deposit into crafting grid", () -> frames > 5
                && mc().player.containerMenu.getCarried().is(Items.ECHO_SHARD), () -> clickSlot(1));
        add("record first conflict before alternate choice", ProbeClient::replacementFirstReady, () -> {
            replacementInitial = view();
            replacementFirstChoice = InputReplacementProbe.opposite(view().selectedId());
            command(51);
        });
        add("expand first input chooser if needed", () -> reply(51) && replacementFirstReady(), () -> {
            if (!view().expanded()) click(ClientRecipePicker.layout().orElseThrow().trigger());
        });
        add("native choose nondefault echo output", () -> replacementFirstReady() && view().expanded(),
                () -> chooseInputFixture(replacementFirstChoice));
        add("server verifies actual alternate choice", () -> replacementFirstReady()
                && view().selectedId().equals(replacementFirstChoice), () -> command(52));
        add("capture original selected echo output", () -> reply(52) && replacementFirstReady(), () -> {
            var result = mc().player.containerMenu.getSlot(0).getItem();
            boolean diamond = replacementFirstChoice.equals(InputReplacementProbe.FIRST_A);
            require(result.is(diamond ? Items.DIAMOND : Items.EMERALD) && result.getCount() == (diamond ? 2 : 3),
                    "Client first result differs from acknowledged nondefault choice");
            CHECKS.add("Native first choice is nondefault and its normal result matches before any craft");
            move(12, 12); capture("10-packaged-input-replacement-first-choice.png");
        });
        add("native remove the last echo shard from grid", () -> screenshotDone, () -> clickSlot(1));
        add("observe cleared result then native return echo shard", () -> replacementEmptyReady()
                && mc().player.containerMenu.getCarried().is(Items.ECHO_SHARD), () -> clickSlot(10));
        add("server checks empty grid and intact ingredients", () -> replacementEmptyReady()
                && mc().player.containerMenu.getCarried().isEmpty(), () -> command(53));
        add("capture empty grid without stale result or chooser", () -> reply(53) && replacementEmptyReady(), () -> {
            replacementEmpty = view();
            require(view().menuId() == replacementInitial.menuId() && view().sessionId() == replacementInitial.sessionId()
                    && view().revision() > replacementInitial.revision() && !view().visible(), "Empty grid retained or reopened chooser state");
            CHECKS.add("Removing the last input clears the client result and chooser in the same menu session");
            move(12, 12); capture("11-packaged-input-replacement-empty-grid.png");
        });
        add("native pickup of different conflicting ingredient", () -> screenshotDone, () -> clickSlot(11));
        add("native lapis deposit into same crafting cell", () -> frames > 5
                && mc().player.containerMenu.getCarried().is(Items.LAPIS_LAZULI), () -> clickSlot(1));
        add("check replacement default before another selection", ProbeClient::replacementSecondReady, () -> {
            require(view().menuId() == replacementInitial.menuId() && view().sessionId() == replacementInitial.sessionId()
                    && view().revision() > replacementEmpty.revision(), "Replacement reused old revision or reopened menu");
            var result = mc().player.containerMenu.getSlot(0).getItem();
            require(!result.isEmpty() && !result.is(Items.DIAMOND) && !result.is(Items.EMERALD), "Old normal result survived new ingredient");
            command(54);
        });
        add("expand replacement chooser if needed", () -> reply(54) && replacementSecondReady(), () -> {
            if (!view().expanded()) click(ClientRecipePicker.layout().orElseThrow().trigger());
        });
        add("native choose approved replacement output", () -> replacementSecondReady() && view().expanded(),
                () -> chooseInputFixture(InputReplacementProbe.SECOND_B));
        add("server confirms fresh replacement choice", () -> replacementSecondReady()
                && InputReplacementProbe.SECOND_B.equals(view().selectedId()), () -> command(55));
        add("capture new conflict and matching concrete result", () -> reply(55) && replacementSecondReady(), () -> {
            var result = mc().player.containerMenu.getSlot(0).getItem();
            require(result.is(Items.BLUE_CONCRETE) && result.getCount() == 2, "Client replacement output mismatch");
            checkLayout();
            CHECKS.add("Different native ingredient has only its current candidates; fresh blue-concrete choice matches the normal result");
            move(12, 12); capture("12-packaged-input-replacement-new-conflict.png");
        });
        add("native craft from replacement ingredient", () -> screenshotDone, ProbeClient::clickResult);
        add("native deposit replacement craft into inventory", () -> frames > 15
                && mc().player.containerMenu.getCarried().is(Items.BLUE_CONCRETE)
                && mc().player.containerMenu.getCarried().getCount() == 2, () -> clickSlot(11));
        add("server checks exact retained input and delivered output", () -> frames > 15
                && mc().player.containerMenu.getCarried().isEmpty(), () -> command(56));
        add("finish only native input replacement case", () -> reply(56) && screenshotDone, () -> finish(true, null));
    }

    private static void shiftCraftSequence() {
        add("connect exact packaged beta.1 for native alternate Shift-click", () -> mc().getOverlay() == null && mc().screen != null, () -> {
            ProbeMod.provenance();
            require(ModList.get().isLoaded("jei") && ModList.get().isLoaded("emi"), "Approved viewers must load");
            require(mc().getWindow().getWidth() == 640 && mc().getWindow().getHeight() == 480
                    && mc().getWindow().getGuiScale() == 2, "Expected 640x480 framebuffer and GUI scale 2");
            connect();
        });
        add("prepare eight approved ordinary inputs", () -> mc().player != null && frames > 10, () -> command(60));
        add("native pickup of eight echo shards", () -> readyEmpty(60), () -> clickSlot(10));
        add("native deposit of eight echo shards into grid", () -> frames > 5
                && mc().player.containerMenu.getCarried().is(Items.ECHO_SHARD)
                && mc().player.containerMenu.getCarried().getCount() == ShiftCraftProbe.INPUTS, () -> clickSlot(1));
        add("record current default before native alternate selection", ProbeClient::replacementFirstReady, () -> {
            shiftInitial = view(); shiftChoice = InputReplacementProbe.opposite(view().selectedId()); command(61);
        });
        add("expand eight-input chooser if needed", () -> reply(61) && replacementFirstReady(), () -> {
            if (!view().expanded()) click(ClientRecipePicker.layout().orElseThrow().trigger());
        });
        add("native choose the nondefault output for eight inputs", () -> replacementFirstReady() && view().expanded(),
                () -> chooseInputFixture(shiftChoice));
        add("server verifies nondefault selection before Shift-click", () -> replacementFirstReady()
                && shiftChoice.equals(view().selectedId()) && view().revision() > shiftInitial.revision(), () -> command(62));
        add("capture nondefault result before native Shift-click", () -> reply(62) && replacementFirstReady(), () -> {
            var result = mc().player.containerMenu.getSlot(0).getItem();
            boolean diamond = shiftChoice.equals(InputReplacementProbe.FIRST_A);
            require(result.is(diamond ? Items.DIAMOND : Items.EMERALD) && result.getCount() == (diamond ? 2 : 3),
                    "Client selected output differs before Shift-click");
            require(!shiftChoice.equals(shiftInitial.selectedId()), "The chosen recipe was already the initial result");
            checkLayout(); CHECKS.add("Native choice changed the initial recipe before an eight-input Shift-click batch");
            move(12, 12); capture("13-packaged-alternate-shift-before.png");
        });
        add("hold native Shift for the output batch", () -> screenshotDone, () -> x11("keydown", "Shift_L"));
        add("native Shift-click selected result once", () -> frames > 3 && net.minecraft.client.gui.screens.Screen.hasShiftDown(), () -> {
            CHECKS.add("Minecraft sees the native Shift key held at the single result-slot mouse click");
            clickResult();
        });
        add("release native Shift after result click", () -> frames > 3, () -> x11("keyup", "Shift_L"));
        add("server verifies exact chosen batch and zero other output", () -> frames > 15 && replacementEmptyReady()
                && !net.minecraft.client.gui.screens.Screen.hasShiftDown(), () -> command(63));
        add("capture exact bulk output after native Shift-click", () -> reply(63) && replacementEmptyReady(), () -> {
            boolean diamond = shiftChoice.equals(InputReplacementProbe.FIRST_A);
            int wanted = ShiftCraftProbe.INPUTS * (diamond ? 2 : 3), actual = 0, total = 0;
            for (int slot = 0; slot < mc().player.getInventory().getContainerSize(); slot++) {
                var stack = mc().player.getInventory().getItem(slot); total += stack.getCount();
                if (stack.is(diamond ? Items.DIAMOND : Items.EMERALD)) actual += stack.getCount();
            }
            require(actual == wanted && total == wanted && mc().player.containerMenu.getCarried().isEmpty(),
                    "Client inventory differs from server-confirmed Shift-click output");
            require(view().menuId() == shiftInitial.menuId() && view().sessionId() == shiftInitial.sessionId() && !view().visible(),
                    "Shift batch changed menu or left stale chooser");
            CHECKS.add("Client inventory contains exactly the selected batch output, with empty cursor/result/grid and hidden chooser");
            move(12, 12); capture("14-packaged-alternate-shift-after.png");
        });
        add("finish only the native alternate Shift-click case", () -> screenshotDone, () -> finish(true, null));
    }

    private static void capacityShiftSequence() {
        add("connect exact packaged beta.1 for one-batch capacity", () -> mc().getOverlay() == null && mc().screen != null, () -> {
            ProbeMod.provenance();
            require(ModList.get().isLoaded("jei") && ModList.get().isLoaded("emi"), "Approved viewers must load");
            require(mc().getWindow().getWidth() == 640 && mc().getWindow().getHeight() == 480
                    && mc().getWindow().getGuiScale() == 2, "Expected 640x480 framebuffer and GUI scale 2");
            connect();
        });
        add("prepare ordinary occupied inventory with room for one batch", () -> mc().player != null && frames > 10, () -> command(70));
        add("native right-click splits sixteen echo shards", () -> readyEmpty(70), () -> rightClickSlot(10));
        add("native deposit of eight split shards into grid", () -> frames > 5
                && mc().player.containerMenu.getCarried().is(Items.ECHO_SHARD)
                && mc().player.containerMenu.getCarried().getCount() == CapacityShiftProbe.GRID_INPUTS, () -> clickSlot(1));
        add("server records current default and one-batch capacity", ProbeClient::replacementFirstReady, () -> {
            capacityInitial = view(); capacityChoice = InputReplacementProbe.opposite(view().selectedId()); command(71);
        });
        add("expand capacity chooser if needed", () -> reply(71) && replacementFirstReady(), () -> {
            if (!view().expanded()) click(ClientRecipePicker.layout().orElseThrow().trigger());
        });
        add("native choose nondefault output at capacity boundary", () -> replacementFirstReady() && view().expanded(),
                () -> chooseInputFixture(capacityChoice));
        add("server acknowledges chosen result before limited Shift-click", () -> replacementFirstReady()
                && capacityChoice.equals(view().selectedId()) && view().revision() > capacityInitial.revision(), () -> command(72));
        add("capture selected output with room for exactly one batch", () -> reply(72) && replacementFirstReady(), () -> {
            require(!capacityChoice.equals(capacityInitial.selectedId()), "Selected capacity output was already the initial result");
            checkLayout(); CHECKS.add("Native alternate choice is acknowledged with eight crafting inputs and exactly one output batch of room");
            move(12, 12); capture("15-packaged-shift-capacity-before.png");
        });
        add("hold native Shift for capacity-limited craft", () -> screenshotDone, () -> x11("keydown", "Shift_L"));
        add("native Shift-click once with one output batch of room", () -> frames > 3 && net.minecraft.client.gui.screens.Screen.hasShiftDown(), () -> {
            CHECKS.add("Minecraft sees the native Shift key held at the single capacity-limited result click");
            clickResult();
        });
        add("release native Shift after limited result click", () -> frames > 3, () -> x11("keyup", "Shift_L"));
        add("capture actual inventory and inputs after limited Shift-click", () -> frames > 15 && replacementReady()
                && !net.minecraft.client.gui.screens.Screen.hasShiftDown(), () -> {
            move(12, 12); capture("16-packaged-shift-capacity-after.png");
        });
        add("server checks one craft and conserved remaining inputs", () -> screenshotDone && frames > 5, () -> command(73));
        add("client verifies exact inventory and still-valid selected result", () -> reply(73) && replacementFirstReady(), () -> {
            boolean diamond = capacityChoice.equals(InputReplacementProbe.FIRST_A);
            for (int i = 0; i < mc().player.getInventory().getContainerSize(); i++) {
                ItemStack expected = i >= 36 ? ItemStack.EMPTY : new ItemStack(Items.COBBLESTONE, 64);
                if (i == 9) expected = new ItemStack(Items.ECHO_SHARD, CapacityShiftProbe.RESERVE_INPUTS);
                if (i == 10) expected = new ItemStack(Items.EMERALD, diamond ? 61 : 64);
                if (i == 11) expected = new ItemStack(Items.DIAMOND, diamond ? 64 : 62);
                require(ItemStack.matches(expected, mc().player.getInventory().getItem(i)), "Client capacity inventory mismatch at " + i);
            }
            var input = mc().player.containerMenu.getSlot(1).getItem();
            var output = mc().player.containerMenu.getSlot(0).getItem();
            require(input.is(Items.ECHO_SHARD) && input.getCount() == CapacityShiftProbe.GRID_INPUTS - 1
                    && output.is(diamond ? Items.DIAMOND : Items.EMERALD) && output.getCount() == (diamond ? 2 : 3)
                    && mc().player.containerMenu.getCarried().isEmpty(), "Client capacity result/input/cursor differs");
            require(view().menuId() == capacityInitial.menuId() && view().sessionId() == capacityInitial.sessionId()
                    && capacityChoice.equals(view().selectedId()), "Capacity stop changed menu or chosen recipe");
            CHECKS.add("Client confirms exactly one chosen batch added, seven crafting inputs retained, all other stacks unchanged and correct preview");
        });
        add("finish only the one-batch capacity case", () -> screenshotDone, () -> finish(true, null));
    }

    private static boolean replacementReady() {
        return mc().screen != null && mc().screen.getClass() == CraftingScreen.class && frames > 5
                && ClientRecipePicker.view().filter(v -> !v.pending() && !v.stale()).isPresent();
    }
    private static boolean replacementFirstReady() {
        return replacementReady() && view().choices().size() == 2
                && view().choices().containsAll(List.of(InputReplacementProbe.FIRST_A, InputReplacementProbe.FIRST_B));
    }
    private static boolean replacementEmptyReady() {
        return replacementReady() && view().choices().isEmpty() && view().selectedId() == null
                && mc().player.containerMenu.getSlot(0).getItem().isEmpty();
    }
    private static boolean replacementSecondReady() {
        return replacementReady() && view().choices().containsAll(List.of(InputReplacementProbe.SECOND_A, InputReplacementProbe.SECOND_B))
                && !view().choices().contains(InputReplacementProbe.FIRST_A) && !view().choices().contains(InputReplacementProbe.FIRST_B);
    }
    private static void chooseInputFixture(ResourceLocation id) {
        var layout = ClientRecipePicker.layout().orElseThrow();
        int index = view().choices().indexOf(id) - view().firstVisible();
        require(view().expanded() && index >= 0 && index < layout.slots().size(), "Approved ordinary choice is not visible " + id);
        click(layout.slots().get(index));
    }

    private static void compactSequence() {
        add("connect exact packaged beta.1 at compact size", () -> mc().getOverlay() == null && mc().screen != null, () -> {
            ProbeMod.provenance();
            require(ModList.get().isLoaded("jei") && ModList.get().isLoaded("emi"), "Approved viewers must load");
            require(mc().getWindow().getWidth() == 640 && mc().getWindow().getHeight() == 480
                    && mc().getWindow().getGuiScale() == 2, "Expected 640x480 framebuffer and GUI scale 2");
            connect();
        });
        add("prepare native workbench with approved ordinary input", () -> mc().player != null && frames > 10, () -> command(40));
        add("native pickup of one shell from inventory", () -> readyEmpty(40), () -> clickSlot(10));
        add("native deposit into first crafting cell", () -> frames > 5
                && mc().player.containerMenu.getCarried().is(Items.NAUTILUS_SHELL), () -> clickSlot(1));
        add("server verifies eighteen unchanged approved recipes", ProbeClient::readyOverflow, () -> command(41));
        add("expand native compact overflow row", () -> reply(41) && readyOverflow(), () -> {
            if (!view().expanded()) click(ClientRecipePicker.layout().orElseThrow().trigger());
        });
        // The manager's default can start on any page. Reach the first page only through native arrows.
        for (int i = 0; i < 15; i++) {
            final int step = i + 1;
            add("native previous page if needed " + step, () -> readyOverflow() && view().expanded(), () -> {
                if (view().firstVisible() > 0) click(ClientRecipePicker.layout().orElseThrow().previous());
            });
        }
        add("native first-page choice", () -> readyOverflow() && view().firstVisible() == 0, () -> {
            require(view().choices().getFirst().equals(CompactProbe.FIRST), "Unexpected first fixture choice");
            click(ClientRecipePicker.layout().orElseThrow().slots().getFirst());
        });
        for (int i = 0; i < 15; i++) {
            final int expectedFirst = i;
            add("native next page from offset " + i, () -> readyOverflow()
                    && view().selectedId().equals(CompactProbe.FIRST) && view().firstVisible() == expectedFirst,
                    () -> click(ClientRecipePicker.layout().orElseThrow().next()));
        }
        add("native click on originally off-screen eighteenth choice", () -> readyOverflow() && view().firstVisible() == 15, () -> {
            var layout = ClientRecipePicker.layout().orElseThrow();
            require(layout.capacity() == 3 && view().choices().get(17).equals(CompactProbe.LAST), "Unexpected compact overflow capacity/order");
            click(layout.slots().get(2));
        });
        add("server verifies compact selection", () -> readyOverflow() && view().selectedId().equals(CompactProbe.LAST), () -> command(42));
        add("capture acknowledged compact overflow with world visible", () -> reply(42) && readyOverflow(), () -> {
            require(mc().screen.getClass() == CraftingScreen.class, "Must be normal CraftingScreen, not a substitute");
            var result = mc().player.containerMenu.getSlot(0).getItem();
            require(result.is(Items.PRISMARINE_CRYSTALS) && result.getCount() == 1, "Client result differs from server-selected output");
            checkLayout();
            var layout = ClientRecipePicker.layout().orElseThrow();
            require(layout.panel().width() == 76 && layout.panel().height() == 24, "Overflow row expanded beyond compact bounds");
            CHECKS.add("Native previous/next arrow clicks and first/last choices at 640x480 GUI 2; eighteen candidates, three visible");
            CHECKS.add("Server acknowledged eighteenth choice; ordinary crafting result matches one prismarine crystal");
            move(12, 12); capture("08-packaged-compact-overflow-selected.png");
        });
        add("native normal-result click in compact crafting", () -> screenshotDone, ProbeClient::clickResult);
        add("server verifies exact compact craft", () -> frames > 15, () -> command(43));
        add("capture exact crafted cursor output", () -> reply(43) && frames > 5, () -> {
            var carried = mc().player.containerMenu.getCarried();
            require(carried.is(Items.PRISMARINE_CRYSTALS) && carried.getCount() == 1, "Client crafted cursor output differs");
            require(ClientRecipePicker.view().map(v -> !v.visible()).orElse(true), "Chooser remains visible after input consumption");
            move(20, 150); capture("09-packaged-compact-overflow-crafted.png");
        });
        add("native deposit of crafted output into inventory", () -> screenshotDone, () -> clickSlot(10));
        add("server verifies output deposited exactly once", () -> frames > 15, () -> command(44));
        add("finish only the packaged compact-overflow case", () -> reply(44), () -> finish(true, null));
    }

    private static boolean readyOverflow() {
        return mc().screen != null && mc().screen.getClass() == CraftingScreen.class && frames > 5
                && ClientRecipePicker.view().filter(v -> v.choices().size() == 18 && v.visible() && !v.pending() && !v.stale()).isPresent();
    }

    private static void clickSlot(int index) {
        var screen = (AbstractContainerScreen<?>) mc().screen;
        var slot = screen.getMenu().getSlot(index);
        nativeClick(screen.getGuiLeft() + slot.x + 8, screen.getGuiTop() + slot.y + 8);
    }

    private static void restartSequence() {
        boolean before = RestartProbe.phase().equals("before");
        add("connect packaged candidate for restart " + RestartProbe.phase(),
                () -> mc().getOverlay() == null && mc().screen != null, () -> {
                    ProbeMod.provenance();
                    require(ModList.get().isLoaded("jei") && ModList.get().isLoaded("emi"), "Both exact viewers required");
                    require(ClientRecipePicker.view().isEmpty(), "Fresh client started with a persisted chooser");
                    connect();
                });
        add(before ? "prepare only initial restart fixture" : "inspect saved inventory before any mutation",
                () -> mc().player != null && frames > 10, () -> command(before ? 20 : 25));
        add("open original recipe for restart " + RestartProbe.phase(),
                () -> readyEmpty(before ? 20 : 25) && indexed(), () -> show(ProbeMod.LETS_DO));
        add("native viewer fill for restart " + RestartProbe.phase(),
                () -> recipeScreen() && frames > 15, ProbeClient::clickFill);
        add(before ? "observe manager default before selection" : "verify fresh default after actual server restart",
                ProbeClient::readyChoices, () -> {
                    restartChoice = RestartProbe.opposite(view().selectedId());
                    command(before ? 21 : 26);
                });
        add("expand restart chooser", () -> reply(before ? 21 : 26), ProbeClient::expand);
        if (!before) {
            add("capture fresh default after server restart", ProbeClient::expanded, () -> {
                output(view().selectedId(), view().selectedId().equals(ProbeMod.ANOTHER) ? 3 : 4);
                checkLayout(); move(20, 150); capture("06-server-restart-fresh-default.png");
            });
        }
        add("native nondefault selection for restart " + RestartProbe.phase(),
                () -> expanded() && screenshotDone, () -> choose(restartChoice));
        if (before) {
            add("server verifies nondefault before restart", () -> selected(restartChoice), () -> command(22));
            add("capture nondefault before graceful restart", () -> reply(22), () -> {
                output(restartChoice, restartChoice.equals(ProbeMod.ANOTHER) ? 3 : 4);
                checkLayout(); move(20, 150); capture("05-server-restart-selected-before.png");
            });
            add("native Escape collapses chooser", () -> screenshotDone, () -> x11("key", "Escape"));
            add("native Escape closes table before restart", () -> readyChoices() && !view().expanded(),
                    () -> x11("key", "Escape"));
            add("verify native close then save restart baseline", () -> mc().screen == null && frames > 15,
                    () -> { require(ClientRecipePicker.view().isEmpty(), "Closed chooser survived"); command(24); });
            add("finish before phase then allow graceful server save", () -> reply(24), () -> finish(true, null));
        } else {
            add("native fresh result pickup after restart", () -> selected(restartChoice), ProbeClient::clickResult);
            add("server checks exact restored-input craft", () -> frames > 15, () -> command(27));
            add("capture actual post-restart crafted output", () -> reply(27), () -> {
                move(20, 150); capture("07-server-restart-crafted-output.png");
            });
            add("native close returns crafted cursor stack", () -> screenshotDone, () -> x11("key", "Escape"));
            add("verify cursor conservation after close", () -> mc().screen == null && frames > 15, () -> command(28));
            add("finish new persistence case", () -> reply(28), () -> finish(true, null));
        }
    }

    private static void add(String n, BooleanSupplier r, Runnable a) { STEPS.add(new Step(n, r, a)); }
    private static Minecraft mc() { return Minecraft.getInstance(); }
    private static ClientRecipePicker.View view() { return ClientRecipePicker.view().orElseThrow(); }
    private static boolean reply(int n) { return REPLIES.containsKey(n) && REPLIES.get(n).success(); }
    private static void command(int n) { REPLIES.remove(n); PacketDistributor.sendToServer(new ProbeMod.Command(n)); }
    private static void connect() {
        expectedDisconnect = false;
        ConnectScreen.startConnecting(new TitleScreen(), mc(), ServerAddress.parseString("127.0.0.1:25565"),
                new ServerData("Disposable focused verification", "127.0.0.1:25565", ServerData.Type.OTHER), false, null);
    }
    private static boolean readyEmpty(int command) {
        return reply(command) && mc().screen instanceof CraftingScreen && frames > 10
                && mc().player.containerMenu.getSlot(0).getItem().isEmpty();
    }
    private static boolean indexed() {
        return EmiApi.getRecipeManager().getRecipe(ProbeMod.ANOTHER) != null
                && EmiApi.getRecipeManager().getRecipe(ProbeMod.LETS_DO) != null;
    }
    private static boolean recipeScreen() { return mc().screen instanceof RecipeScreen; }
    private static void show(ResourceLocation id) {
        EmiApi.setSearchText("curtain");
        var recipe = EmiApi.getRecipeManager().getRecipe(id);
        require(recipe != null, "Original recipe absent from viewer " + id);
        EmiApi.displayRecipe(recipe);
    }
    private static boolean readyChoices() {
        return mc().screen instanceof CraftingScreen && ClientRecipePicker.view().filter(v ->
                v.choices().size() == 2 && !v.pending() && !v.stale()).isPresent() && frames > 5;
    }
    private static boolean expanded() { return readyChoices() && view().expanded(); }
    private static boolean selected(ResourceLocation id) { return readyChoices() && view().selectedId().equals(id); }
    private static void expand() { if (!view().expanded()) click(ClientRecipePicker.layout().orElseThrow().trigger()); }
    private static void choose(ResourceLocation id) {
        require(expanded(), "Chooser must be open for native click");
        int i = view().choices().indexOf(id) - view().firstVisible();
        require(i >= 0, "Missing original choice " + id);
        click(ClientRecipePicker.layout().orElseThrow().slots().get(i));
    }
    private static void hoverChoice(ResourceLocation id) {
        int i = view().choices().indexOf(id) - view().firstVisible();
        var r = ClientRecipePicker.layout().orElseThrow().slots().get(i); move(r.centerX(), r.centerY());
    }
    private static void output(ResourceLocation id, int count) {
        var s = mc().player.containerMenu.getSlot(0).getItem();
        require(s.is(ProbeMod.item(id)) && s.getCount() == count, "Normal result differs from acknowledged choice " + s);
        require(view().outputCounts().get(view().choices().indexOf(ProbeMod.ANOTHER)) == 3
                && view().outputCounts().get(view().choices().indexOf(ProbeMod.LETS_DO)) == 4, "Chooser counts differ from originals");
        CHECKS.add("Acknowledged original output " + id + " x" + count);
    }

    @SuppressWarnings("unchecked") private static void clickFill() {
        try {
            // Observe only rendered widget geometry; the actual click goes through OS/GLFW input.
            var field = RecipeScreen.class.getDeclaredField("currentPage"); field.setAccessible(true);
            for (var group : (List<WidgetGroup>) field.get(mc().screen)) for (var widget : group.widgets) {
                if (widget instanceof RecipeFillButtonWidget) {
                    var b = widget.getBounds(); nativeClick(group.x() + b.x() + b.width() / 2,
                            group.y() + b.y() + b.height() / 2); return;
                }
            }
            throw new IllegalStateException("Real EMI fill button absent");
        } catch (ReflectiveOperationException e) { throw new IllegalStateException(e); }
    }
    private static void clickResult() {
        var s = (AbstractContainerScreen<?>) mc().screen; var slot = s.getMenu().getSlot(0);
        nativeClick(s.getGuiLeft() + slot.x + 8, s.getGuiTop() + slot.y + 8);
    }
    private static void rightClickSlot(int slotIndex) {
        var s = (AbstractContainerScreen<?>) mc().screen; var slot = s.getMenu().getSlot(slotIndex);
        int x = s.getGuiLeft() + slot.x + 8, y = s.getGuiTop() + slot.y + 8;
        NATIVE_CLICKS.add(Map.of("step", STEPS.get(index).name(), "guiX", x, "guiY", y, "button", "right",
                "frame", totalFrames, "screen", mc().screen.getClass().getName()));
        move(x, y); x11("click", "3");
    }
    private static void click(PickerLayout.Rect r) { nativeClick(r.centerX(), r.centerY()); }
    private static void nativeClick(int x, int y) {
        NATIVE_CLICKS.add(Map.of("step", STEPS.get(index).name(), "guiX", x, "guiY", y,
                "frame", totalFrames, "screen", mc().screen.getClass().getName()));
        move(x, y); x11("click", "1");
    }
    private static void move(int x, int y) {
        try (var stack = MemoryStack.stackPush()) {
            var wx = stack.mallocInt(1); var wy = stack.mallocInt(1);
            GLFW.glfwGetWindowPos(mc().getWindow().getWindow(), wx, wy);
            double scale = mc().getWindow().getGuiScale();
            x11("mousemove", Integer.toString(wx.get(0) + (int) (x * scale)), Integer.toString(wy.get(0) + (int) (y * scale)));
        }
    }
    private static void x11(String... args) {
        try {
            var command = new ArrayList<String>(); command.add("xdotool"); command.addAll(List.of(args));
            var process = new ProcessBuilder(command).redirectErrorStream(true).start();
            require(process.waitFor(3, java.util.concurrent.TimeUnit.SECONDS), "Native X11 input timed out");
            require(process.exitValue() == 0, "Native X11 input failed: " + new String(process.getInputStream().readAllBytes()));
        } catch (Exception e) { throw new IllegalStateException("Hosted native input failed", e); }
    }
    private static void checkLayout() {
        var l = ClientRecipePicker.layout().orElseThrow(); var screen = (AbstractContainerScreen<?>) mc().screen;
        List<PickerLayout.Rect> rects = new ArrayList<>(l.slots()); rects.add(l.trigger()); rects.add(l.panel());
        for (var r : rects) {
            require(r.inside(0, 0, screen.width, screen.height), "Chooser clipped " + r);
            require(EmiApi.getHoveredStack(r.centerX(), r.centerY(), false).isEmpty(), "EMI item overlay overlaps chooser " + r);
            for (var slot : screen.getMenu().slots) {
                int x = screen.getGuiLeft() + slot.x, y = screen.getGuiTop() + slot.y;
                require(r.right() <= x || r.x() >= x + 16 || r.bottom() <= y || r.y() >= y + 16,
                        "Chooser overlaps native slot " + slot.index);
            }
        }
        CHECKS.add("Archived EMI layout: picker bounds clear of inventory slots and EMI item hit targets at "
                + mc().getWindow().getWidth() + "x" + mc().getWindow().getHeight() + ", GUI " + mc().getWindow().getGuiScale());
    }
    private static void capture(String name) {
        require(queuedCapture == null, "Capture already pending");
        screenshotDone = false; queuedCapture = name; captureAfter = totalFrames + 3;
    }
    private static void captureNow(String name) {
        Screenshot.grab(mc().gameDirectory, name, mc().getMainRenderTarget(), msg -> {
            try {
                require(Files.size(mc().gameDirectory.toPath().resolve("screenshots").resolve(name)) > 0, "Empty capture");
                var data = new LinkedHashMap<String, Object>();
                data.put("file", name); data.put("scenario", STEPS.get(Math.max(0, index - 1)).name());
                data.put("candidateJarSha256", ProbeMod.JAR_SHA);
                data.put("framebufferWidth", mc().getWindow().getWidth());
                data.put("framebufferHeight", mc().getWindow().getHeight());
                data.put("guiScale", mc().getWindow().getGuiScale());
                data.put("screen", mc().screen == null ? "none" : mc().screen.getClass().getName());
                data.put("picker", ClientRecipePicker.view().map(Object::toString).orElse("none"));
                CAPTURES.add(data); screenshotDone = true;
            } catch (Throwable t) { fail(t); }
        });
    }
    private static void finish(boolean passed, Throwable failure) {
        if (finished) return;
        finished = true;
        try {
            x11("keyup", "Shift_L");
            var report = new LinkedHashMap<String, Object>(ProbeMod.provenance());
            report.put("passed", passed); report.put("realDedicatedConnection", true);
            report.put("reconnectOnly", Boolean.getBoolean("samerecipe.probeReconnectOnly"));
            report.put("probeCase", System.getProperty("samerecipe.probeCase", "reconnect"));
            report.put("phase", RestartProbe.phase());
            report.put("nativeInput", "xdotool XTest -> Xvfb -> GLFW -> Minecraft/EMI screen handlers");
            report.put("checks", List.copyOf(CHECKS)); report.put("screenshots", List.copyOf(CAPTURES));
            report.put("nativeClicks", List.copyOf(NATIVE_CLICKS));
            report.put("lastStep", index < STEPS.size() ? STEPS.get(index).name() : "complete");
            if (failure != null) report.put("failure", failure.toString());
            String reportName = RestartProbe.enabled() ? "client-results-" + RestartProbe.phase() + ".json" : "client-results.json";
            Files.writeString(mc().gameDirectory.toPath().resolve(reportName),
                    new GsonBuilder().setPrettyPrinting().create().toJson(report));
            System.out.println(passed ? "SAMERECIPE_FOCUSED_PASS" : "SAMERECIPE_FOCUSED_FAIL");
            mc().stop();
        } catch (Throwable t) { t.printStackTrace(); System.exit(1); }
    }
    private static void fail(Throwable t) {
        if (finished) return;
        t.printStackTrace();
        finish(false, t);
    }
}
