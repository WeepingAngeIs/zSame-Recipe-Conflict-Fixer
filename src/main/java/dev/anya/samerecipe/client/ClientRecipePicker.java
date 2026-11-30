package dev.anya.samerecipe.client;

import dev.anya.samerecipe.network.ChoicesPayload;
import dev.anya.samerecipe.network.ClosePayload;
import dev.anya.samerecipe.network.RequestPayload;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.client.gui.screens.inventory.CraftingScreen;
import net.minecraft.client.gui.screens.inventory.InventoryScreen;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.ModList;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.ScreenEvent;
import net.neoforged.neoforge.network.PacketDistributor;
import org.lwjgl.glfw.GLFW;

import java.util.List;
import java.util.Optional;

/** Only the currently open screen owns client state. Nothing is serialized to an item or player. */
@EventBusSubscriber(modid = "samerecipe", value = Dist.CLIENT)
public final class ClientRecipePicker {
    private static AbstractContainerScreen<?> screen;
    private static PickerWidget widget;
    private static int suppressedMouseButtons;

    private ClientRecipePicker() {}

    public static void accept(ChoicesPayload payload) {
        Minecraft mc = Minecraft.getInstance();
        if (ModList.get().isLoaded("polymorph") || screen == null || widget == null || mc.player == null || mc.screen != screen
                || mc.player.containerMenu != screen.getMenu()
                || payload.menuId() != screen.getMenu().containerId) return;
        if (widget.accept(payload)) FastBenchClientBridge.apply(screen, payload);
    }

    /** Immutable diagnostic view, also useful to client integrations without exposing mutable stacks. */
    public static Optional<View> view() {
        return widget == null ? Optional.empty() : Optional.of(widget.view());
    }

    public static Optional<PickerLayout> layout() {
        return widget == null ? Optional.empty() : Optional.of(widget.layout());
    }

    public record View(int menuId, long sessionId, long revision, ResourceLocation selectedId,
                       List<ResourceLocation> choices, List<Integer> outputCounts,
                       boolean expanded, boolean pending, boolean stale,
                       int firstVisible, int focusedIndex, boolean visible) {
        public View {
            choices = List.copyOf(choices);
            outputCounts = List.copyOf(outputCounts);
        }
    }

    @SubscribeEvent
    public static void initialized(ScreenEvent.Init.Post event) {
        Screen candidate = event.getScreen();
        if (ModList.get().isLoaded("polymorph") || !supported(candidate)) return;
        AbstractContainerScreen<?> container = (AbstractContainerScreen<?>) candidate;
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null || mc.player.containerMenu != container.getMenu()) return;
        if (screen != container || widget == null) {
            clear(true);
            screen = container;
            widget = new PickerWidget(container);
            event.addListener(widget);
            PacketDistributor.sendToServer(new RequestPayload(container.getMenu().containerId));
        } else {
            // Resize and recipe-book reinitialization reuse the same ephemeral session.
            event.addListener(widget);
            widget.reposition();
        }
    }

    @SubscribeEvent
    public static void rendered(ScreenEvent.Render.Post event) {
        if (event.getScreen() == screen && widget != null) {
            widget.draw(event.getGuiGraphics(), event.getMouseX(), event.getMouseY());
        }
    }

    @SubscribeEvent
    public static void closed(ScreenEvent.Closing event) {
        if (event.getScreen() == screen) clear(true);
    }

    @SubscribeEvent
    public static void disconnected(ClientPlayerNetworkEvent.LoggingOut event) { clear(false); }

    @SubscribeEvent
    public static void cloned(ClientPlayerNetworkEvent.Clone event) { clear(false); }

    @SubscribeEvent
    public static void ticked(ClientTickEvent.Post event) {
        if (widget != null && screen != null) {
            Minecraft mc = Minecraft.getInstance();
            if (mc.player == null || mc.player.containerMenu != screen.getMenu()) clear(false);
            else widget.observeInputs();
        }
    }

    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public static void mousePressed(ScreenEvent.MouseButtonPressed.Pre event) {
        if (event.getScreen() == screen && widget != null) widget.noteMouseInput();
        if (event.getScreen() == screen && widget != null
                && widget.blocksResult(event.getMouseX(), event.getMouseY())) {
            if (event.getButton() >= 0 && event.getButton() < 8) suppressedMouseButtons |= 1 << event.getButton();
            event.setCanceled(true);
        }
    }

    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public static void mouseReleased(ScreenEvent.MouseButtonReleased.Pre event) {
        if (event.getScreen() != screen || widget == null) return;
        int mask = event.getButton() >= 0 && event.getButton() < 8 ? 1 << event.getButton() : 0;
        if ((suppressedMouseButtons & mask) != 0 || widget.blocksResult(event.getMouseX(), event.getMouseY())) {
            suppressedMouseButtons &= ~mask;
            event.setCanceled(true);
        }
    }

    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public static void keyboard(ScreenEvent.KeyPressed.Pre event) {
        if (event.getScreen() != screen || widget == null) return;
        widget.noteKeyboardInput();
        if (widget.isFocused() && widget.keyPressed(event.getKeyCode(), event.getScanCode(), event.getModifiers())) {
            event.setCanceled(true);
            return;
        }
        // A server-confirmed selection must arrive before vanilla may predict an output click.
        if (widget.pending() && screen.getSlotUnderMouse() == screen.getMenu().getSlot(0)
                && event.getKeyCode() != GLFW.GLFW_KEY_ESCAPE
                && !Minecraft.getInstance().options.keyInventory.matches(event.getKeyCode(), event.getScanCode())) {
            event.setCanceled(true);
        }
    }

    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public static void scrolled(ScreenEvent.MouseScrolled.Pre event) {
        if (event.getScreen() == screen && widget != null
                && widget.scroll(event.getMouseX(), event.getMouseY(), event.getScrollDeltaY())) {
            event.setCanceled(true);
        }
    }

    static List<ItemStack> copyInputs(AbstractContainerScreen<?> container) {
        int count = container.getClass() == CraftingScreen.class ? 9 : 4;
        return container.getMenu().slots.subList(1, count + 1).stream().map(slot -> slot.getItem().copy()).toList();
    }

    private static boolean supported(Screen candidate) {
        return candidate.getClass() == CraftingScreen.class || candidate.getClass() == InventoryScreen.class;
    }

    private static void clear(boolean notifyServer) {
        if (notifyServer && screen != null && widget != null && widget.sessionId() != 0
                && Minecraft.getInstance().getConnection() != null) {
            PacketDistributor.sendToServer(new ClosePayload(screen.getMenu().containerId, widget.sessionId()));
        }
        screen = null;
        widget = null;
        suppressedMouseButtons = 0;
    }
}
