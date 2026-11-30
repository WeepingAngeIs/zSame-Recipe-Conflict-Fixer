package dev.anya.samerecipe.clienttest;

import com.google.gson.GsonBuilder;
import dev.anya.samerecipe.client.ClientRecipePicker;
import dev.anya.samerecipe.client.PickerLayout;
import dev.anya.samerecipe.network.SelectPayload;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.BooleanSupplier;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Screenshot;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.screens.ConnectScreen;
import net.minecraft.client.gui.screens.DisconnectedScreen;
import net.minecraft.client.gui.screens.TitleScreen;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.client.gui.screens.inventory.CraftingScreen;
import net.minecraft.client.gui.screens.inventory.InventoryScreen;
import net.minecraft.client.multiplayer.ServerData;
import net.minecraft.client.multiplayer.resolver.ServerAddress;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.inventory.ClickType;
import net.minecraft.world.item.Items;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.RenderFrameEvent;
import net.neoforged.neoforge.network.PacketDistributor;
import org.lwjgl.glfw.GLFW;

/** Drives real menu widgets and normal Minecraft crafting packets in a hosted client. */
@EventBusSubscriber(modid = InteractionTestMod.ID, value = Dist.CLIENT)
public final class ClientDriver {
    private record Step(String name, BooleanSupplier ready, Runnable action) {}
    private static final List<Step> STEPS = new ArrayList<>();
    private static final List<String> CHECKS = new ArrayList<>();
    private static final List<String> CAPTURES = new ArrayList<>();
    private static final Map<Integer, InteractionTestMod.Reply> REPLIES = new LinkedHashMap<>();
    private static int index;
    private static int frames;
    private static long started;
    private static boolean initialized;
    private static boolean finished;
    private static boolean executingFrame;
    private static boolean expectedDisconnect;
    private static volatile boolean screenshotDone = true;
    private static ClientRecipePicker.View oldView;
    private static ResourceLocation target;
    private static long previousSession;
    private static ResourceLocation intermediateTarget;
    private static String queuedScreenshot;
    private static long captureAfterFrame;
    private static long totalFrames;

    private ClientDriver() {}

    @SubscribeEvent
    public static void beforeFrame(RenderFrameEvent.Pre event) {
        // Disposable QA clients start with introductory, recipe-unlock and social toasts.
        // Clear those before rendering, so screenshots show the tested picker itself.
        if (Boolean.getBoolean("samerecipe.clienttest") && initialized && !finished) mc().getToasts().clear();
    }

    @SubscribeEvent
    public static void frame(RenderFrameEvent.Post event) {
        if (!Boolean.getBoolean("samerecipe.clienttest") || finished || executingFrame) return;
        // Connecting, disconnecting and resizing can synchronously render another frame.
        // Nested RenderFrameEvent callbacks must not run the current test step a second time.
        executingFrame = true;
        try {
            totalFrames++;
            if (!initialized) {
                initialized = true;
                InteractionTestMod.replies = reply -> {
                    if (!reply.success()) fail(new IllegalStateException("Server action " + reply.action() + ": " + reply.detail()));
                    REPLIES.put(reply.action(), reply);
                };
                sequence();
                started = System.nanoTime();
            }
            frames++;
            if (mc().screen instanceof DisconnectedScreen && !expectedDisconnect) {
                throw new IllegalStateException("Unexpected connection loss at " + STEPS.get(index).name()
                        + "; inspect the dedicated server and client logs for the protocol error");
            }
            if (queuedScreenshot != null && totalFrames >= captureAfterFrame) {
                String name = queuedScreenshot;
                queuedScreenshot = null;
                captureNow(name);
            }
            if (intermediateTarget != null && ClientRecipePicker.view()
                    .filter(v -> !v.pending() && !v.stale()).isPresent()) {
                require(intermediateTarget.equals(view().selectedId()), "Intermediate choice was not acknowledged");
                intermediateTarget = null;
                clickChoice(target);
            }
            // Wall-clock timeout is independent of the software renderer's frame rate.
            if (System.nanoTime() - started > 100_000_000_000L) {
                throw new IllegalStateException("Timed out at " + STEPS.get(index).name()
                        + " screen=" + mc().screen + " view=" + ClientRecipePicker.view());
            }
            Step step = STEPS.get(index);
            if (step.ready().getAsBoolean()) {
                System.out.println("SAMERECIPE_CLIENT_STEP " + index + " " + step.name());
                step.action().run();
                index++;
                frames = 0;
                started = System.nanoTime();
            }
        } catch (Throwable failure) { fail(failure); }
        finally { executingFrame = false; }
    }

    private static void sequence() {
        add("connect a real dedicated client", () -> mc().getOverlay() == null && mc().screen != null, ClientDriver::connect);
        add("open workbench", () -> mc().player != null, () -> command(1));
        add("click alternative output", () -> ready(1, 2, CraftingScreen.class), () -> select("conflict_b"));
        add("acknowledged workbench selection", ClientDriver::selected, () -> {
            require(mc().player.containerMenu.getSlot(0).getItem().is(Items.EMERALD),
                    "Normal output was not updated to selection: " + mc().player.containerMenu.getSlot(0).getItem() + " " + view());
            capture("table-choice-scale2.png");
        });
        add("craft acknowledged workbench selection", () -> screenshotDone, () -> craft(ClickType.QUICK_MOVE));
        add("check network shift-click", () -> frames > 15 && screenshotDone, () -> command(2));
        add("open remainder fixture", () -> reply(2), () -> command(3));
        add("choose custom remainder", () -> ready(3, 2, CraftingScreen.class), () -> select("remainder_b"));
        add("craft selected remainder", ClientDriver::selected, () -> craft(ClickType.PICKUP));
        add("check remainder packet result", () -> frames > 15, () -> command(4));
        add("open inventory fixture", () -> reply(4), () -> command(5));
        add("open inventory screen", () -> reply(5) && mc().player.containerMenu == mc().player.inventoryMenu,
                () -> mc().setScreen(new InventoryScreen(mc().player)));
        add("inventory alternative", () -> ready(5, 2, InventoryScreen.class), () -> select("conflict_b"));
        add("inventory acknowledged", ClientDriver::selected, () -> {
            capture("inventory-choice-scale2.png");
        });
        add("craft acknowledged inventory selection", () -> screenshotDone, () -> craft(ClickType.PICKUP));
        add("check inventory craft", () -> frames > 15 && screenshotDone, () -> command(6));
        add("open a single recipe", () -> reply(6), () -> command(7));
        add("single recipe has no chooser", () -> ready(7, 1, CraftingScreen.class), () -> {
            require(!view().visible(), "Chooser appeared for a single recipe");
            require(mc().player.containerMenu.getSlot(0).getItem().is(Items.GOLD_NUGGET), "Single result changed");
            CHECKS.add("single recipe hides chooser and preserves vanilla result");
            craft(ClickType.PICKUP);
        });
        add("check single craft", () -> frames > 15, () -> command(8));
        add("open overflow", () -> reply(8), () -> command(9));
        add("prepare 18-choice keyboard navigation", () -> ready(9, 18, CraftingScreen.class), () -> {
            selectId(view().choices().getFirst());
        });
        add("18 choices keyboard navigation", ClientDriver::selected, () -> {
            checkLayout();
            var widget = pickerWidget();
            widget.setFocused(true);
            mc().screen.setFocused(widget);
            require(widget.keyPressed(GLFW.GLFW_KEY_END, 0, 0), "End key did not navigate choices");
            require(view().focusedIndex() == 17, "End key did not focus last recipe");
            target = view().choices().get(17);
            require(widget.keyPressed(GLFW.GLFW_KEY_ENTER, 0, 0), "Enter did not select recipe");
            require(view().pending(), "Keyboard selection did not await a server acknowledgement");
            CHECKS.add("18 choices: keyboard End + Enter, bounded scrolling");
        });
        add("overflow selection ack", ClientDriver::selected, () -> {
            checkLayout();
            capture("overflow-scale2.png");
        });
        add("scale one", () -> screenshotDone && frames > 6, () -> scale(1, "overflow-scale1.png"));
        add("scale three", () -> screenshotDone && frames > 12, () -> scale(3, "overflow-scale3.png"));
        add("small window", () -> screenshotDone && frames > 12, () -> {
            GLFW.glfwSetWindowSize(mc().getWindow().getWindow(), 640, 480);
            mc().options.guiScale().set(2);
            mc().resizeDisplay();
        });
        add("small window layout", () -> frames > 15 && !view().stale(), () -> {
            checkLayout();
            capture("overflow-640x480.png");
            CHECKS.add("live GUI scales 1/2/3 and 640x480 resize");
        });
        add("prepare stale-input scenario", () -> screenshotDone && frames > 6, () -> {
            GLFW.glfwSetWindowSize(mc().getWindow().getWindow(), 1280, 720);
            mc().options.guiScale().set(2);
            mc().resizeDisplay();
            command(10);
        });
        add("capture old input revision", () -> ready(10, 2, CraftingScreen.class), () -> {
            oldView = view();
            command(11);
        });
        add("send stale real network selection", () -> reply(11) && view().choices().size() == 1 && !view().stale(), () -> {
            PacketDistributor.sendToServer(new SelectPayload(oldView.menuId(), oldView.sessionId(), oldView.revision(), id("conflict_b")));
        });
        add("stale selection did not change output", () -> frames > 15 && !view().pending() && !view().stale(), () -> {
            require(mc().player.containerMenu.getSlot(0).getItem().is(Items.GOLD_NUGGET), "Stale selection changed current result");
            require(view().choices().size() == 1, "Stale selection exposed wrong candidate list");
            CHECKS.add("stale revision packet rejected after same-menu input change");
            command(10);
        });
        add("select before reload", () -> ready(10, 2, CraftingScreen.class), () -> select("conflict_b"));
        add("request actual resource reload", ClientDriver::selected, () -> {
            oldView = view();
            command(12);
        });
        add("reject pre-reload selection", () -> reply(12) && view().revision() > oldView.revision(), () -> {
            PacketDistributor.sendToServer(new SelectPayload(oldView.menuId(), oldView.sessionId(), oldView.revision(), id("conflict_b")));
            CHECKS.add("connected client resynchronized after actual recipe reload");
        });
        add("close with active session", () -> frames > 15 && !view().stale() && !view().pending(), () -> {
            previousSession = view().sessionId();
            mc().player.closeContainer();
        });
        add("screen state removed", () -> frames > 10 && ClientRecipePicker.view().isEmpty(), () -> {
            CHECKS.add("closing screen clears client picker state");
            command(10);
        });
        add("fresh menu session", () -> ready(10, 2, CraftingScreen.class), () -> {
            require(view().sessionId() != previousSession, "Session survived close/reopen");
            previousSession = view().sessionId();
            CHECKS.add("new open menu receives new session");
            expectedDisconnect = true;
            mc().getConnection().getConnection().disconnect(Component.literal("Hosted reconnect verification"));
        });
        add("disconnect cleanup", () -> mc().player == null && frames > 15, () -> {
            require(ClientRecipePicker.view().isEmpty(), "Client selection survived disconnect");
            connect();
        });
        add("reconnected", () -> mc().player != null, () -> command(10));
        add("reconnect fresh session", () -> ready(10, 2, CraftingScreen.class), () -> {
            require(view().sessionId() != previousSession, "Session survived reconnect");
            CHECKS.add("real disconnect/reconnect uses fresh session");
            command(14);
        });
        add("write success evidence", () -> reply(14) && screenshotDone, ClientDriver::finish);
    }

    private static void add(String name, BooleanSupplier ready, Runnable action) { STEPS.add(new Step(name, ready, action)); }
    private static Minecraft mc() { return Minecraft.getInstance(); }
    private static ClientRecipePicker.View view() { return ClientRecipePicker.view().orElseThrow(); }
    private static ResourceLocation id(String path) { return ResourceLocation.fromNamespaceAndPath("samerecipe_test", path); }

    private static void connect() {
        expectedDisconnect = false;
        ConnectScreen.startConnecting(new TitleScreen(), mc(), ServerAddress.parseString("127.0.0.1:25565"),
                new ServerData("Hosted verification", "127.0.0.1:25565", ServerData.Type.OTHER), false, null);
    }

    private static void command(int action) {
        REPLIES.remove(action);
        PacketDistributor.sendToServer(new InteractionTestMod.Command(action));
    }

    private static boolean reply(int action) { return REPLIES.containsKey(action); }

    private static boolean ready(int action, int choices, Class<?> screenType) {
        return reply(action) && mc().screen != null && screenType.isInstance(mc().screen)
                && ClientRecipePicker.view().filter(v -> v.choices().size() == choices && !v.pending() && !v.stale()).isPresent();
    }

    private static boolean selected() {
        return intermediateTarget == null && target != null && ClientRecipePicker.view()
                .filter(v -> target.equals(v.selectedId()) && !v.pending() && !v.stale()).isPresent();
    }

    private static void select(String recipe) {
        selectId(id(recipe));
    }

    private static void selectId(ResourceLocation desired) {
        target = desired;
        if (target.equals(view().selectedId())) {
            // RecipeManager's default order is deliberately not assumed. Exercise an actual
            // change and its acknowledgement, then return to the output required by the fixture.
            intermediateTarget = view().choices().stream().filter(id -> !id.equals(target)).findFirst().orElseThrow();
            clickChoice(intermediateTarget);
        } else clickChoice(target);
    }

    private static void clickChoice(ResourceLocation desired) {
        if (!view().expanded()) click(ClientRecipePicker.layout().orElseThrow().trigger());
        int candidate = view().choices().indexOf(desired);
        require(candidate >= 0, "Requested recipe missing: " + desired);
        var layout = ClientRecipePicker.layout().orElseThrow();
        require(layout.capacity() > 0, "No candidate slots at the hosted viewport");
        while (candidate >= view().firstVisible() + layout.capacity()) click(layout.next());
        while (candidate < view().firstVisible()) click(layout.previous());
        click(layout.slots().get(candidate - view().firstVisible()));
        require(view().pending(), "UI did not wait for server acknowledgement");
        CHECKS.add("mouse selected " + desired.getPath());
    }

    private static void click(PickerLayout.Rect rect) {
        require(mc().screen.mouseClicked(rect.centerX(), rect.centerY(), 0), "Picker did not consume click " + rect);
        mc().screen.mouseReleased(rect.centerX(), rect.centerY(), 0);
    }

    private static void craft(ClickType clickType) {
        mc().gameMode.handleInventoryMouseClick(mc().player.containerMenu.containerId, 0, 0, clickType, mc().player);
    }

    private static AbstractWidget pickerWidget() {
        return mc().screen.children().stream().filter(AbstractWidget.class::isInstance).map(AbstractWidget.class::cast)
                .filter(widget -> widget.getClass().getSimpleName().equals("PickerWidget")).findFirst().orElseThrow();
    }

    private static void checkLayout() {
        var screen = (AbstractContainerScreen<?>) mc().screen;
        var layout = ClientRecipePicker.layout().orElseThrow();
        require(!layout.trigger().empty(), "Trigger missing at supported viewport");
        List<PickerLayout.Rect> rectangles = new ArrayList<>();
        rectangles.add(layout.trigger());
        if (view().expanded()) { rectangles.add(layout.panel()); rectangles.addAll(layout.slots()); }
        for (var rect : rectangles) {
            require(rect.inside(0, 0, screen.width, screen.height), "Clipped picker: " + rect);
            for (var slot : screen.getMenu().slots) {
                int x = screen.getGuiLeft() + slot.x;
                int y = screen.getGuiTop() + slot.y;
                require(rect.right() <= x || rect.x() >= x + 16 || rect.bottom() <= y || rect.y() >= y + 16,
                        "Picker overlaps inventory slot " + slot.index + ": " + rect);
            }
        }
    }

    private static void scale(int scale, String screenshot) {
        mc().options.guiScale().set(scale);
        mc().resizeDisplay();
        checkLayout();
        capture(screenshot);
    }

    private static void capture(String screenshot) {
        // Minecraft.execute may run inline on the render thread. Wait for two complete
        // render events, with intro toasts dismissed, before reading the framebuffer.
        require(queuedScreenshot == null, "Screenshot already queued");
        if (mc().screen != null) mc().screen.setFocused(null);
        screenshotDone = false;
        queuedScreenshot = screenshot;
        captureAfterFrame = totalFrames + 2;
    }

    private static void captureNow(String name) {
        screenshotDone = false;
        Screenshot.grab(mc().gameDirectory, name, mc().getMainRenderTarget(), message -> {
            try {
                var file = mc().gameDirectory.toPath().resolve("screenshots").resolve(name);
                require(Files.exists(file) && Files.size(file) > 0, "Screenshot missing: " + message.getString());
                CAPTURES.add(name);
                screenshotDone = true;
            } catch (Throwable failure) { fail(failure); }
        });
    }

    private static void require(boolean condition, String message) {
        if (!condition) throw new IllegalStateException(message);
    }

    private static void finish() {
        try {
            Map<String, Object> report = new LinkedHashMap<>();
            report.put("passed", true);
            report.put("realDedicatedConnection", true);
            report.put("checks", List.copyOf(CHECKS));
            report.put("screenshots", List.copyOf(CAPTURES));
            Files.writeString(mc().gameDirectory.toPath().resolve("samerecipe-clienttest.json"),
                    new GsonBuilder().setPrettyPrinting().create().toJson(report));
            System.out.println("SAMERECIPE_CLIENT_INTERACTION_PASS");
            finished = true;
            mc().stop();
        } catch (Throwable failure) { fail(failure); }
    }

    private static void fail(Throwable failure) {
        finished = true;
        System.err.println("SAMERECIPE_CLIENT_INTERACTION_FAIL step=" + index);
        failure.printStackTrace();
        System.exit(1);
    }
}
