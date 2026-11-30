package dev.anya.samerecipe.client;

import java.util.ArrayList;
import java.util.List;

/**
 * Screen-space layout for the vanilla crafting picker. Coordinates are scaled GUI pixels.
 * The row occupies the unused strip below the result, inside the vanilla background;
 * this deliberately leaves the external recipe-viewer regions alone.
 */
public record PickerLayout(Rect trigger, Rect panel, Rect previous, Rect next,
                           List<Rect> slots, int capacity) {
    public static final int CELL = 20;
    private static final Rect EMPTY = new Rect(0, 0, 0, 0);

    public PickerLayout {
        slots = List.copyOf(slots);
    }

    public static PickerLayout calculate(int screenWidth, int screenHeight,
                                         int guiLeft, int guiTop, int guiWidth,
                                         int resultX, int resultY, int choiceCount) {
        int right = Math.min(guiLeft + guiWidth - 3, screenWidth - 2);
        int tx = resultX + 18;
        if (tx + 12 > right) tx = resultX - 14;
        Rect trigger = new Rect(tx, resultY + 1, 12, 14);
        if (choiceCount < 2 || !trigger.inside(2, 2, screenWidth - 2, screenHeight - 2)
                || !trigger.inside(guiLeft, guiTop, guiLeft + guiWidth, guiTop + 82)) {
            return new PickerLayout(EMPTY, EMPTY, EMPTY, EMPTY, List.of(), 0);
        }

        int left = Math.max(guiLeft + 96, 2);
        int count = Math.min(Math.min(3, choiceCount), Math.max(0, (right - left - 16) / CELL));
        int y = guiTop + 56;
        if (count == 0 || y < 2 || y + 24 > screenHeight - 2) {
            return new PickerLayout(trigger, EMPTY, EMPTY, EMPTY, List.of(), 0);
        }

        int width = 16 + count * CELL;
        int x = right - width;
        List<Rect> slots = new ArrayList<>(count);
        for (int i = 0; i < count; i++) slots.add(new Rect(x + 8 + i * CELL, y + 2, CELL, CELL));
        return new PickerLayout(trigger, new Rect(x, y, width, 24),
                new Rect(x + 1, y + 4, 7, 16),
                new Rect(x + 8 + count * CELL, y + 4, 7, 16), slots, count);
    }

    public record Rect(int x, int y, int width, int height) {
        public int right() { return x + width; }
        public int bottom() { return y + height; }
        public int centerX() { return x + width / 2; }
        public int centerY() { return y + height / 2; }
        public boolean empty() { return width <= 0 || height <= 0; }
        public boolean contains(double mx, double my) {
            return !empty() && mx >= x && mx < right() && my >= y && my < bottom();
        }
        public boolean inside(int left, int top, int right, int bottom) {
            return !empty() && x >= left && y >= top && right() <= right && bottom() <= bottom;
        }
    }
}
