package dev.anya.samerecipe.client;

import dev.anya.samerecipe.network.ChoicesPayload;
import dev.anya.samerecipe.network.SelectPayload;
import net.minecraft.ChatFormatting;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.narration.NarratedElementType;
import net.minecraft.client.gui.narration.NarrationElementOutput;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.client.gui.screens.recipebook.RecipeUpdateListener;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.ItemStack;
import net.neoforged.neoforge.network.PacketDistributor;
import org.lwjgl.glfw.GLFW;

import java.util.ArrayList;
import java.util.List;

/** A single narratable focus stop; arrow keys move among the compact row's output slots. */
final class PickerWidget extends AbstractWidget {
    private static final int BORDER = 0xFFB5B9D9;
    private static final int SELECTED = 0xFFBDD6FF;
    private static final int TEXT = 0xFFE8ECFF;
    private final AbstractContainerScreen<?> screen;
    private ChoicesPayload snapshot;
    private List<ItemStack> inputs = List.of();
    private PickerLayout geometry;
    private boolean expanded = true;
    private boolean pending;
    private boolean stale;
    private long pendingRevision;
    private ResourceLocation pendingId;
    private int firstVisible;
    private int focusedIndex;
    private boolean keyboardNavigation;
    private int lastMouseX = Integer.MIN_VALUE;
    private int lastMouseY = Integer.MIN_VALUE;

    PickerWidget(AbstractContainerScreen<?> screen) {
        super(0, 0, 12, 14, Component.translatable("samerecipe.choices"));
        this.screen = screen;
        this.visible = false;
        reposition();
    }

    boolean accept(ChoicesPayload payload) {
        if (snapshot != null && payload.sessionId() < snapshot.sessionId()) return false;
        if (snapshot != null && snapshot.sessionId() == payload.sessionId()
                && payload.revision() < snapshot.revision()) return false;
        boolean newSession = snapshot == null || snapshot.sessionId() != payload.sessionId();
        boolean firstConflict = snapshot == null || snapshot.choices().size() < 2;
        if (newSession || (pending && payload.revision() > pendingRevision)) {
            pending = false;
            pendingId = null;
        }
        snapshot = payload;
        inputs = ClientRecipePicker.copyInputs(screen);
        stale = false;
        if (newSession || firstConflict) expanded = true;
        focusedIndex = selectedIndex();
        reposition();
        revealFocused();
        return true;
    }

    void observeInputs() {
        if (snapshot == null || stale) return;
        List<ItemStack> current = ClientRecipePicker.copyInputs(screen);
        if (current.size() != inputs.size()) {
            stale = true;
        } else {
            for (int i = 0; i < current.size(); i++) {
                if (!ItemStack.matches(current.get(i), inputs.get(i))) {
                    stale = true;
                    break;
                }
            }
        }
        reposition();
    }

    void reposition() {
        Slot result = screen.getMenu().getSlot(0);
        geometry = PickerLayout.calculate(screen.width, screen.height,
                screen.getGuiLeft(), screen.getGuiTop(), screen.getXSize(),
                screen.getGuiLeft() + result.x, screen.getGuiTop() + result.y, count());
        visible = snapshot != null && count() > 1 && !stale && !geometry.trigger().empty()
                && !recipeBookCoversContainer();
        setX(geometry.trigger().x());
        setY(geometry.trigger().y());
        width = geometry.trigger().width();
        height = geometry.trigger().height();
        firstVisible = Math.max(0, Math.min(firstVisible, Math.max(0, count() - geometry.capacity())));
    }

    private boolean recipeBookCoversContainer() {
        return screen.width < 379 && screen instanceof RecipeUpdateListener listener
                && listener.getRecipeBookComponent().isVisible();
    }

    PickerLayout layout() { reposition(); return geometry; }
    long sessionId() { return snapshot == null ? 0 : snapshot.sessionId(); }
    boolean pending() { return pending; }
    void noteKeyboardInput() { keyboardNavigation = true; }
    void noteMouseInput() { keyboardNavigation = false; }

    ClientRecipePicker.View view() {
        return new ClientRecipePicker.View(screen.getMenu().containerId, sessionId(),
                snapshot == null ? 0 : snapshot.revision(), snapshot == null ? null : snapshot.selectedId(),
                snapshot == null ? List.of() : snapshot.choices().stream().map(ChoicesPayload.Choice::recipeId).toList(),
                snapshot == null ? List.of() : snapshot.choices().stream().map(c -> c.output().getCount()).toList(),
                expanded, pending, stale, firstVisible, focusedIndex, visible);
    }

    @Override
    protected void renderWidget(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
        // Drawn in ScreenEvent.Render.Post so recipe tooltips remain above vanilla slots.
        reposition();
    }

    void draw(GuiGraphics graphics, int mouseX, int mouseY) {
        reposition();
        if (lastMouseX != Integer.MIN_VALUE && (lastMouseX != mouseX || lastMouseY != mouseY)) keyboardNavigation = false;
        lastMouseX = mouseX;
        lastMouseY = mouseY;
        if (!visible) return;
        graphics.pose().pushPose();
        graphics.pose().translate(0, 0, 350);
        PickerLayout.Rect toggle = geometry.trigger();
        box(graphics, toggle, isFocused() ? SELECTED : BORDER,
                toggle.contains(mouseX, mouseY) ? 0xFF4A526C : 0xFF30364C);
        drawBranch(graphics, toggle, expanded);

        if (expanded && geometry.capacity() > 0) {
            Slot output = screen.getMenu().getSlot(0);
            int branchX = screen.getGuiLeft() + output.x + 8;
            int branchY = screen.getGuiTop() + output.y + 17;
            graphics.fill(branchX, branchY, branchX + 1, geometry.panel().y(), BORDER);
            box(graphics, geometry.panel(), BORDER, 0xF020223A);
            drawArrow(graphics, geometry.previous(), "<", firstVisible > 0, mouseX, mouseY);
            drawArrow(graphics, geometry.next(), ">", firstVisible + geometry.capacity() < count(), mouseX, mouseY);
            for (int i = 0; i < geometry.capacity(); i++) {
                int index = firstVisible + i;
                if (index >= count()) break;
                PickerLayout.Rect r = geometry.slots().get(i);
                ChoicesPayload.Choice choice = snapshot.choices().get(index);
                boolean chosen = choice.recipeId().equals(snapshot.selectedId());
                boolean hover = r.contains(mouseX, mouseY);
                boolean keyboard = isFocused() && focusedIndex == index;
                box(graphics, r, chosen ? SELECTED : keyboard ? TEXT : 0xFF737C98,
                        hover || keyboard ? 0xFF4A526C : 0xFF30364C);
                graphics.renderItem(choice.output(), r.x() + 2, r.y() + 2);
                graphics.renderItemDecorations(Minecraft.getInstance().font, choice.output(),
                        r.x() + 2, r.y() + 2, Integer.toString(choice.output().getCount()));
                if (chosen) drawCheck(graphics, r.x() + 1, r.y() + 1);
                if (pending && choice.recipeId().equals(pendingId)) {
                    graphics.fill(r.x() + 1, r.y() + 1, r.right() - 1, r.bottom() - 1, 0x88545F85);
                    graphics.drawCenteredString(Minecraft.getInstance().font, "...", r.centerX(), r.y() + 4, TEXT);
                }
            }
        }
        if (pending) {
            Slot result = screen.getMenu().getSlot(0);
            int x = screen.getGuiLeft() + result.x;
            int y = screen.getGuiTop() + result.y;
            graphics.fill(x, y, x + 16, y + 16, 0x88545F85);
        }
        graphics.pose().popPose();
        drawTooltip(graphics, mouseX, mouseY);
    }

    private void drawTooltip(GuiGraphics graphics, int mouseX, int mouseY) {
        List<Component> lines = new ArrayList<>();
        int index = choiceUnderMouse(mouseX, mouseY);
        boolean keyboardTooltip = index < 0 && isFocused() && keyboardNavigation && expanded && geometry.capacity() > 0;
        if (keyboardTooltip) index = focusedIndex;
        if (index >= 0 && index < count()) {
            ChoicesPayload.Choice choice = snapshot.choices().get(index);
            lines.addAll(Screen.getTooltipFromItem(Minecraft.getInstance(), choice.output()));
            lines.add(Component.translatable("samerecipe.output_count", choice.output().getCount()).withStyle(ChatFormatting.GRAY));
            lines.add(Component.translatable("samerecipe.recipe_id", choice.recipeId().toString()).withStyle(ChatFormatting.DARK_GRAY));
            if (choice.recipeId().equals(snapshot.selectedId())) {
                lines.add(Component.translatable("samerecipe.selected").withStyle(ChatFormatting.AQUA));
            } else {
                lines.add(Component.translatable("samerecipe.choose").withStyle(ChatFormatting.LIGHT_PURPLE));
            }
            lines.add(Component.translatable(pending ? "samerecipe.waiting" : "samerecipe.keyboard_hint").withStyle(ChatFormatting.GRAY));
            if (keyboardTooltip) {
                int cell = Math.max(0, Math.min(index - firstVisible, geometry.slots().size() - 1));
                PickerLayout.Rect r = geometry.slots().get(cell);
                mouseX = r.centerX();
                mouseY = r.bottom();
            }
        } else if (geometry.trigger().contains(mouseX, mouseY) || (isFocused() && keyboardNavigation && !expanded)) {
            lines.add(Component.translatable("samerecipe.choices_count", count()));
            lines.add(Component.translatable(expanded ? "samerecipe.collapse" : "samerecipe.open"));
            lines.add(Component.translatable("samerecipe.keyboard_hint").withStyle(ChatFormatting.GRAY));
            if (geometry.capacity() == 0) lines.add(Component.translatable("samerecipe.small_window").withStyle(ChatFormatting.GRAY));
        } else if (expanded && (geometry.previous().contains(mouseX, mouseY) || geometry.next().contains(mouseX, mouseY))) {
            lines.add(Component.translatable("samerecipe.range", firstVisible + 1,
                    Math.min(count(), firstVisible + geometry.capacity()), count()));
            lines.add(Component.translatable("samerecipe.scroll_hint").withStyle(ChatFormatting.GRAY));
        } else if (blocksResult(mouseX, mouseY)) {
            lines.add(Component.translatable("samerecipe.waiting"));
        }
        if (!lines.isEmpty() && snapshot != null && !snapshot.notice().isBlank()) {
            lines.add(Component.literal(snapshot.notice()).withStyle(ChatFormatting.GRAY));
        }
        if (!lines.isEmpty()) {
            graphics.pose().pushPose();
            graphics.pose().translate(0, 0, 500);
            graphics.renderComponentTooltip(Minecraft.getInstance().font, lines, mouseX, mouseY);
            graphics.pose().popPose();
        }
    }

    @Override
    public boolean isMouseOver(double mouseX, double mouseY) {
        return visible && (geometry.trigger().contains(mouseX, mouseY)
                || (expanded && geometry.panel().contains(mouseX, mouseY)));
    }

    @Override
    public boolean mouseClicked(double mouseX, double mouseY, int button) {
        reposition();
        if (!visible || button != GLFW.GLFW_MOUSE_BUTTON_LEFT || !isMouseOver(mouseX, mouseY)) return false;
        screen.setFocused(this);
        setFocused(true);
        keyboardNavigation = false;
        if (geometry.trigger().contains(mouseX, mouseY)) {
            expanded = !expanded;
            revealFocused();
            playDownSound(Minecraft.getInstance().getSoundManager());
        } else if (expanded && geometry.previous().contains(mouseX, mouseY)) {
            movePage(-1);
        } else if (expanded && geometry.next().contains(mouseX, mouseY)) {
            movePage(1);
        } else {
            int index = choiceUnderMouse(mouseX, mouseY);
            if (index >= 0) {
                focusedIndex = index;
                choose(index);
            }
        }
        return true;
    }

    @Override
    public boolean mouseReleased(double mouseX, double mouseY, int button) {
        return button == GLFW.GLFW_MOUSE_BUTTON_LEFT && isMouseOver(mouseX, mouseY);
    }

    @Override
    public boolean keyPressed(int keyCode, int scanCode, int modifiers) {
        if (!visible || !isFocused()) return false;
        keyboardNavigation = true;
        if (keyCode == GLFW.GLFW_KEY_ESCAPE && expanded) {
            expanded = false;
            return true;
        }
        if (keyCode == GLFW.GLFW_KEY_ENTER || keyCode == GLFW.GLFW_KEY_KP_ENTER || keyCode == GLFW.GLFW_KEY_SPACE) {
            if (!expanded) expanded = true;
            else choose(focusedIndex);
            revealFocused();
            return true;
        }
        int target = switch (keyCode) {
            case GLFW.GLFW_KEY_LEFT, GLFW.GLFW_KEY_UP -> Math.max(0, focusedIndex - 1);
            case GLFW.GLFW_KEY_RIGHT, GLFW.GLFW_KEY_DOWN -> Math.min(count() - 1, focusedIndex + 1);
            case GLFW.GLFW_KEY_HOME -> 0;
            case GLFW.GLFW_KEY_END -> count() - 1;
            case GLFW.GLFW_KEY_PAGE_UP -> Math.max(0, focusedIndex - Math.max(1, geometry.capacity()));
            case GLFW.GLFW_KEY_PAGE_DOWN -> Math.min(count() - 1, focusedIndex + Math.max(1, geometry.capacity()));
            default -> -1;
        };
        if (target < 0) return false;
        expanded = true;
        focusedIndex = target;
        revealFocused();
        return true;
    }

    boolean scroll(double mouseX, double mouseY, double delta) {
        reposition();
        if (delta == 0 || !visible || !isMouseOver(mouseX, mouseY)) return false;
        expanded = true;
        movePage(delta < 0 ? 1 : -1);
        return true;
    }

    boolean blocksResult(double mouseX, double mouseY) {
        if (!pending) return false;
        Slot result = screen.getMenu().getSlot(0);
        int x = screen.getGuiLeft() + result.x;
        int y = screen.getGuiTop() + result.y;
        return mouseX >= x - 1 && mouseX < x + 17 && mouseY >= y - 1 && mouseY < y + 17;
    }

    private void choose(int index) {
        if (pending || stale || snapshot == null || index < 0 || index >= count()) return;
        ResourceLocation id = snapshot.choices().get(index).recipeId();
        if (id.equals(snapshot.selectedId())) return;
        pending = true;
        pendingRevision = snapshot.revision();
        pendingId = id;
        PacketDistributor.sendToServer(new SelectPayload(snapshot.menuId(), snapshot.sessionId(), snapshot.revision(), id));
        playDownSound(Minecraft.getInstance().getSoundManager());
    }

    private int choiceUnderMouse(double x, double y) {
        if (!expanded) return -1;
        for (int i = 0; i < geometry.slots().size(); i++) {
            if (geometry.slots().get(i).contains(x, y)) return firstVisible + i;
        }
        return -1;
    }

    private int selectedIndex() {
        if (snapshot == null) return 0;
        for (int i = 0; i < count(); i++) {
            if (snapshot.choices().get(i).recipeId().equals(snapshot.selectedId())) return i;
        }
        return 0;
    }

    private int count() { return snapshot == null ? 0 : snapshot.choices().size(); }

    private void movePage(int direction) {
        int limit = Math.max(0, count() - geometry.capacity());
        firstVisible = Math.max(0, Math.min(limit, firstVisible + direction));
        focusedIndex = Math.max(firstVisible, Math.min(focusedIndex,
                Math.min(count() - 1, firstVisible + Math.max(1, geometry.capacity()) - 1)));
    }

    private void revealFocused() {
        if (geometry.capacity() == 0) return;
        if (focusedIndex < firstVisible) firstVisible = focusedIndex;
        if (focusedIndex >= firstVisible + geometry.capacity()) firstVisible = focusedIndex - geometry.capacity() + 1;
        firstVisible = Math.max(0, Math.min(firstVisible, Math.max(0, count() - geometry.capacity())));
    }

    @Override
    protected void updateWidgetNarration(NarrationElementOutput output) {
        output.add(NarratedElementType.TITLE, Component.translatable("samerecipe.choices_count", count()));
        if (expanded && count() > 0) {
            ChoicesPayload.Choice choice = snapshot.choices().get(Math.min(focusedIndex, count() - 1));
            output.add(NarratedElementType.POSITION, Component.translatable("samerecipe.narrate_choice",
                    focusedIndex + 1, count(), choice.output().getHoverName(), choice.output().getCount()));
            if (choice.recipeId().equals(snapshot.selectedId())) {
                output.add(NarratedElementType.HINT, Component.translatable("samerecipe.selected"));
            }
        }
        output.add(NarratedElementType.USAGE, Component.translatable(pending ? "samerecipe.waiting" : "samerecipe.keyboard_hint"));
    }

    private static void box(GuiGraphics g, PickerLayout.Rect r, int border, int background) {
        if (r.empty()) return;
        g.fill(r.x(), r.y(), r.right(), r.bottom(), border);
        g.fill(r.x() + 1, r.y() + 1, r.right() - 1, r.bottom() - 1, background);
    }

    private static void drawArrow(GuiGraphics g, PickerLayout.Rect r, String arrow, boolean active, int mx, int my) {
        if (active && r.contains(mx, my)) g.fill(r.x(), r.y(), r.right(), r.bottom(), 0xFF535D80);
        g.drawCenteredString(Minecraft.getInstance().font, arrow, r.centerX(), r.y() + 4,
                active ? TEXT : 0xFF70768F);
    }

    private static void drawBranch(GuiGraphics g, PickerLayout.Rect r, boolean open) {
        int x = r.x() + 3;
        int y = r.y() + 3;
        g.fill(x, y, x + 1, y + 8, TEXT);
        g.fill(x, y + 2, x + 5, y + 3, TEXT);
        g.fill(x, y + 6, x + 5, y + 7, TEXT);
        g.fill(x + 4, y + 1, x + 6, y + 4, open ? SELECTED : BORDER);
        g.fill(x + 4, y + 5, x + 6, y + 8, open ? SELECTED : BORDER);
    }

    private static void drawCheck(GuiGraphics g, int x, int y) {
        g.fill(x, y + 2, x + 2, y + 4, 0xFF152138);
        g.fill(x + 2, y + 3, x + 4, y + 5, 0xFF152138);
        g.fill(x + 4, y, x + 6, y + 4, 0xFF152138);
        g.fill(x, y + 2, x + 1, y + 3, 0xFFB5F1CC);
        g.fill(x + 1, y + 3, x + 3, y + 4, 0xFFB5F1CC);
        g.fill(x + 3, y + 2, x + 4, y + 3, 0xFFB5F1CC);
        g.fill(x + 4, y, x + 5, y + 2, 0xFFB5F1CC);
    }
}
