package dev.eyesandhands;

import java.awt.Color;
import java.awt.Font;
import java.awt.Graphics2D;
import java.awt.image.BufferedImage;
import java.util.List;

/**
 * Phase 5, a frame sequence as one picture: the frames of {@code screenshot_sequence} side by side with their numbers,
 * and how much moved between them (per step, as a share of the picture, as a box, and optionally as a heat map in the
 * sheet's last cell). Plain Java on plain pixels (0xRRGGBB per pixel, row by row): nothing of the game is used here.
 */
final class Sheet {
    /** A pixel whose strongest channel changed by more than this between two frames has moved (0-255). */
    static final int MOVED = 24;
    private static final int GAP = 2, BACK = 0x101014;

    /** What moved over the whole sequence; {@code box} is {x0, y0, x1, y1} in frame pixels (x1, y1 exclusive), or null. */
    record Motion(double[] perStep, double changedShare, int[] box, int[] heat, int heatMax) {
    }

    private Sheet() {
    }

    /**
     * {@code perStep}: the mean change of a pixel between each frame and the next (0-255); {@code heat}: each pixel's
     * change summed over the steps; a pixel counts as changed when any one step moved it by more than {@link #MOVED}.
     */
    static Motion motion(List<int[]> frames, int w, int h) {
        double[] perStep = new double[Math.max(0, frames.size() - 1)];
        int[] heat = new int[w * h];
        boolean[] moved = new boolean[w * h];
        for (int f = 1; f < frames.size(); f++) {
            int[] a = frames.get(f - 1), b = frames.get(f);
            long sum = 0;
            for (int i = 0; i < w * h; i++) {
                int d = Math.max(Math.abs((a[i] >> 16 & 255) - (b[i] >> 16 & 255)),
                        Math.max(Math.abs((a[i] >> 8 & 255) - (b[i] >> 8 & 255)), Math.abs((a[i] & 255) - (b[i] & 255))));
                sum += d;
                heat[i] += d;
                moved[i] |= d > MOVED;
            }
            perStep[f - 1] = (double) sum / (w * h);
        }
        int x0 = w, y0 = h, x1 = -1, y1 = -1, count = 0, max = 0;
        for (int i = 0; i < w * h; i++) {
            max = Math.max(max, heat[i]);
            if (moved[i]) {
                count++;
                x0 = Math.min(x0, i % w);
                x1 = Math.max(x1, i % w);
                y0 = Math.min(y0, i / w);
                y1 = Math.max(y1, i / w);
            }
        }
        return new Motion(perStep, (double) count / (w * h), count == 0 ? null : new int[] {x0, y0, x1 + 1, y1 + 1}, heat, max);
    }

    /** The heat over a dimmed grey copy of the first frame: black, red, yellow, white as a pixel changed more. */
    static int[] heatmap(int[] first, Motion m) {
        int[] out = new int[first.length];
        for (int i = 0; i < first.length; i++) {
            int grey = ((first[i] >> 16 & 255) * 3 + (first[i] >> 8 & 255) * 6 + (first[i] & 255)) / 10 * 35 / 100;
            double t = m.heatMax == 0 ? 0 : Math.sqrt((double) m.heat[i] / m.heatMax); // the root: weak motion still shows
            int r = (int) (255 * Math.min(1, 3 * t)), g = (int) (255 * Math.min(1, Math.max(0, 3 * t - 1))), b = (int) (255 * Math.min(1, Math.max(0, 3 * t - 2)));
            double k = Math.min(1, 1.5 * t);
            out[i] = (int) (grey + (r - grey) * k) << 16 | (int) (grey + (g - grey) * k) << 8 | (int) (grey + (b - grey) * k);
        }
        return out;
    }

    /** The cells left to right, top to bottom, {@code columns} a row, each with its label on a dark tag in its top left corner. */
    static BufferedImage sheet(List<int[]> cells, List<String> labels, int w, int h, int columns) {
        int rows = (cells.size() + columns - 1) / columns;
        BufferedImage img = new BufferedImage(columns * w + (columns + 1) * GAP, rows * h + (rows + 1) * GAP, BufferedImage.TYPE_INT_RGB);
        Graphics2D g = img.createGraphics();
        g.setColor(new Color(BACK));
        g.fillRect(0, 0, img.getWidth(), img.getHeight());
        g.setFont(new Font(Font.MONOSPACED, Font.BOLD, Math.max(10, Math.min(14, w / 16))));
        var metrics = g.getFontMetrics();
        for (int i = 0; i < cells.size(); i++) {
            int x = GAP + i % columns * (w + GAP), y = GAP + i / columns * (h + GAP);
            img.setRGB(x, y, w, h, cells.get(i), 0, w);
            String label = labels.get(i);
            g.setColor(new Color(0, 0, 0, 200));
            g.fillRect(x, y, metrics.stringWidth(label) + 6, metrics.getHeight() + 2);
            g.setColor(Color.WHITE);
            g.drawString(label, x + 3, y + 1 + metrics.getAscent());
        }
        g.dispose();
        return img;
    }
}
