package dev.eyesandhands;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

import java.util.Arrays;
import java.util.List;
import org.junit.jupiter.api.Test;

/** A frame sequence's motion numbers and its sheet's size: a white square that moves, and a still picture. */
class SheetTest {
    private static final int W = 20, H = 10;

    private static int[] frame(int squareX) {
        int[] px = new int[W * H];
        for (int y = 2; y < 6; y++) {
            for (int x = squareX; x < squareX + 4; x++) {
                px[y * W + x] = 0xFFFFFF;
            }
        }
        return px;
    }

    @Test
    void aMovingSquareIsMeasuredAndBoxed() {
        var m = Sheet.motion(List.of(frame(2), frame(2), frame(10)), W, H);
        assertEquals(0, m.perStep()[0], 1e-9); // the first two frames are the same
        assertEquals(255.0 * 32 / (W * H), m.perStep()[1], 1e-9); // 16 pixels went dark, 16 lit
        assertEquals(32.0 / (W * H), m.changedShare(), 1e-9);
        assertArrayEquals(new int[] {2, 2, 14, 6}, m.box());
        assertEquals(255, m.heatMax());
        int[] heat = Sheet.heatmap(frame(2), m);
        assertEquals(0xFFFFFF, heat[2 * W + 10]); // where it moved most: white
        assertEquals(0, heat[0]); // a still, black pixel stays black
    }

    @Test
    void aStillPictureHasNoBox() {
        var m = Sheet.motion(List.of(frame(3), frame(3)), W, H);
        assertNull(m.box());
        assertEquals(0, m.changedShare(), 0);
        assertEquals(0, Arrays.stream(Sheet.heatmap(frame(3), m)).filter(p -> (p & 255) > 255 * 35 / 100).count());
    }

    @Test
    void theSheetHoldsEveryCellWithItsGaps() {
        int[] corner = new int[W * H];
        corner[W * H - 1] = 0xFFFFFF; // its last pixel: clear of the label's tag
        var img = Sheet.sheet(List.of(frame(0), corner, frame(2), frame(3), frame(4)), List.of("1", "2", "3", "4", "motion"), W, H, 4);
        assertEquals(4 * W + 5 * 2, img.getWidth());
        assertEquals(2 * H + 3 * 2, img.getHeight());
        assertEquals(0xFFFFFF, img.getRGB(2 + W + 2 + W - 1, 2 + H - 1) & 0xFFFFFF); // the second cell's last pixel
        assertEquals(0x101014, img.getRGB(2 + W, 2 + H - 1) & 0xFFFFFF); // the gap beside the first cell
    }
}
