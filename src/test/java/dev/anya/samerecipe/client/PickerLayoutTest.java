package dev.anya.samerecipe.client;

import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/** Geometry verification does not need a client, registries, or graphics context. */
final class PickerLayoutTest {
    @Test
    void scaledWindowsKeepEveryControlVisibleAndClearOfActualVanillaSlots() {
        int[][] physicalWindows = {{640, 480}, {1280, 720}, {1920, 1080}, {1024, 768}};
        for (int[] window : physicalWindows) {
            for (int scale = 1; scale <= 4; scale++) {
                // Use the scaled dimensions directly, including sizes below vanilla's
                // usual minimum, to cover clipping and fallback conservatively.
                int width = window[0] / scale;
                int height = window[1] / scale;
                int left = (width - 176) / 2;
                int top = (height - 166) / 2;
                for (boolean inventory : new boolean[]{false, true}) {
                    for (int choices : new int[]{2, 3, 4, 18, 256}) {
                        String context = window[0] + "x" + window[1] + " scale=" + scale
                                + " inventory=" + inventory + " choices=" + choices;
                        PickerLayout layout = PickerLayout.calculate(width, height, left, top, 176,
                                left + (inventory ? 154 : 124), top + (inventory ? 28 : 35), choices);
                        assertTrue(layout.capacity() <= 3, context);
                        assertEquals(layout.capacity(), layout.slots().size(), context);
                        for (PickerLayout.Rect control : controls(layout)) {
                            if (control.empty()) continue;
                            assertTrue(control.inside(0, 0, width, height), context + " clipped " + control);
                            assertTrue(control.inside(left, top, left + 176, top + 166), context + " outside background");
                            for (PickerLayout.Rect slot : vanillaSlots(left, top, inventory)) {
                                assertFalse(overlaps(control, slot), context + " overlaps " + slot);
                            }
                        }
                        for (PickerLayout.Rect slot : layout.slots()) {
                            assertTrue(slot.inside(layout.panel().x(), layout.panel().y(),
                                    layout.panel().right(), layout.panel().bottom()), context);
                        }
                    }
                }
            }
        }
    }

    @Test
    void singleAndEmptyInputsHaveNoPickerGeometry() {
        for (int count : new int[]{0, 1}) {
            PickerLayout layout = PickerLayout.calculate(640, 360, 232, 97, 176, 356, 132, count);
            assertTrue(layout.trigger().empty());
            assertTrue(layout.panel().empty());
            assertEquals(0, layout.capacity());
            assertTrue(layout.slots().isEmpty());
        }
    }

    @Test
    void overflowKeepsAConstantCompactFootprint() {
        PickerLayout small = PickerLayout.calculate(640, 360, 232, 97, 176, 356, 132, 3);
        PickerLayout large = PickerLayout.calculate(640, 360, 232, 97, 176, 356, 132, 256);
        assertEquals(3, small.capacity());
        assertEquals(small.panel(), large.panel());
        assertEquals(small.trigger(), large.trigger());
        assertEquals(small.slots(), large.slots());
        assertFalse(overlaps(large.previous(), large.slots().getFirst()));
        assertFalse(overlaps(large.next(), large.slots().getLast()));
    }

    @Test
    void shortWindowsCollapseTheRowInsteadOfDrawingPastTheBottom() {
        PickerLayout layout = PickerLayout.calculate(176, 60, 0, 0, 176, 124, 35, 18);
        assertFalse(layout.trigger().empty());
        assertTrue(layout.trigger().inside(0, 0, 176, 60));
        assertTrue(layout.panel().empty());
        assertEquals(0, layout.capacity());
    }

    @Test
    void impossiblySmallWindowsHideTheControlInsteadOfClipping() {
        PickerLayout layout = PickerLayout.calculate(80, 40, 0, 0, 176, 124, 35, 18);
        assertTrue(layout.trigger().empty());
        assertTrue(layout.panel().empty());
        assertEquals(0, layout.capacity());
    }

    @Test
    void inventoryUsesTheLeftSideOfTheResultForItsToggle() {
        PickerLayout layout = PickerLayout.calculate(640, 360, 232, 97, 176, 386, 125, 2);
        assertTrue(layout.trigger().right() <= 386);
        assertEquals(2, layout.capacity());
        assertTrue(layout.panel().bottom() <= 97 + 80);
    }

    private static List<PickerLayout.Rect> controls(PickerLayout layout) {
        List<PickerLayout.Rect> controls = new ArrayList<>();
        controls.add(layout.trigger());
        controls.add(layout.panel());
        controls.add(layout.previous());
        controls.add(layout.next());
        controls.addAll(layout.slots());
        return controls;
    }

    private static List<PickerLayout.Rect> vanillaSlots(int left, int top, boolean inventory) {
        List<PickerLayout.Rect> slots = new ArrayList<>();
        slots.add(new PickerLayout.Rect(left + (inventory ? 154 : 124), top + (inventory ? 28 : 35), 16, 16));
        int columns = inventory ? 2 : 3;
        for (int row = 0; row < columns; row++) for (int column = 0; column < columns; column++) {
            slots.add(new PickerLayout.Rect(left + (inventory ? 98 : 30) + column * 18,
                    top + (inventory ? 18 : 17) + row * 18, 16, 16));
        }
        for (int row = 0; row < 3; row++) for (int column = 0; column < 9; column++) {
            slots.add(new PickerLayout.Rect(left + 8 + column * 18, top + 84 + row * 18, 16, 16));
        }
        for (int column = 0; column < 9; column++) slots.add(new PickerLayout.Rect(left + 8 + column * 18, top + 142, 16, 16));
        if (inventory) {
            for (int row = 0; row < 4; row++) slots.add(new PickerLayout.Rect(left + 8, top + 8 + row * 18, 16, 16));
            slots.add(new PickerLayout.Rect(left + 77, top + 62, 16, 16));
        }
        return slots;
    }

    private static boolean overlaps(PickerLayout.Rect a, PickerLayout.Rect b) {
        return !a.empty() && !b.empty() && a.x() < b.right() && a.right() > b.x()
                && a.y() < b.bottom() && a.bottom() > b.y();
    }
}
