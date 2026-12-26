package net.j40climb.mallet.client;

import com.mojang.blaze3d.platform.InputConstants;
import net.j40climb.mallet.brush.BrushSettings;
import java.util.function.IntFunction;
import java.util.function.IntPredicate;

/** Sidebar dimensions and control availability before narrow-screen scaling. */
final class BrushLayout {
    static final int EDGE = 6, WIDTH = 178, MIN_HEIGHT = 360, FOOTER = 48, PAGER = FOOTER + 20;

    static final int TILE = 18, SPRITE = TILE - 2, GRID_WIDTH = TILE * BrushSettings.MAX_MIX;
    static final int GRID_LEFT = EDGE - (TILE - SPRITE) / 2;
    static final int PATTERN_HEADER = 23, PATTERN_TOP = 42, PALETTE_HEADER = 68;
    static final int STOPS_TOP = 92, WORKING_TOP = STOPS_TOP + TILE;
    static final int SAVED_HEADER = 141, SAVED_TOP = SAVED_HEADER + TILE + 1, ALL_SAVED_TOP = 46;

    /** One logical click target. The one-pixel inset belongs to the tile even without a frame. */
    record Square(int x, int y) {
        int iconX() { return x + 1; }
        int iconY() { return y + 1; }
        int centerX() { return x + TILE / 2; }
        int centerY() { return y + TILE / 2; }
        boolean contains(int mx, int my) { return mx >= x && mx < x + TILE && my >= y && my < y + TILE; }
        Square next() { return new Square(x + TILE, y); }
    }

    static Square cell(int index, int top) {
        return new Square(GRID_LEFT + index * TILE, top);
    }

    static Square command(int header, int fromRight) {
        return new Square(WIDTH - EDGE - (fromRight + 1) * TILE, header);
    }

    static int savedWidth(int count) {
        return Math.min(count + 1, BrushSettings.MAX_MIX) * TILE;
    }

    // Recent entries are a single click target. Close the gaps only when all nine
    // swatches need to fit beside the right-aligned pattern.
    static int savedPitch(int count, boolean recent) {
        return recent && count == BrushSettings.MAX_MIX ? SPRITE : TILE;
    }

    private BrushLayout() {}

    static final int SEARCH_TOP = 70, SEARCH_HEIGHT = 16;
    static final int ATLAS_TOP = SEARCH_TOP + SEARCH_HEIGHT + 4, GRID_TOP = ATLAS_TOP + 52;
    static int gridTop(int atlasRows) {
        return Math.min(GRID_TOP, ATLAS_TOP + 12 * atlasRows + 4);
    }

    static int divider(int panelHeight) { return panelHeight - FOOTER + 21; }

    /** Both search results and stacked hues use the space up to the footer line. */
    static final class GridScroll {
        private int top = GRID_TOP;
        private int height = divider(MIN_HEIGHT) - top;
        private int offset;
        private int content;

        void resize(int panelHeight, int atlasRows) {
            top = gridTop(atlasRows);
            height = divider(panelHeight) - top;
            offset = Math.min(offset, maximum());
        }

        void reset(int pixels) {
            content = pixels;
            offset = 0;
        }

        int top() { return top; }
        int y(int slot) { return top + slot / BrushColors.SIDE * TILE; }
        int height() { return height; }
        int content() { return content; }
        int offset() { return offset; }
        int maximum() { return Math.max(0, content - height); }
        void jump(int y) { offset = Math.clamp(y, 0, maximum()); }
        void scrollBy(int rows) { jump(offset + rows * TILE); }
    }

    // Keep hue IDs stable. Only populated columns advance the screen boundary.
    static final class AtlasColumns {
        private final int[] edges = new int[BrushAtlas.COLUMNS + 1];

        AtlasColumns(IntPredicate populated) {
            int count = 0;
            for (int i = 0; i < BrushAtlas.COLUMNS; i++) {
                if (populated.test(i)) count++;
                edges[i + 1] = count;
            }
            for (int i = 0; i < edges.length; i++)
                edges[i] = EDGE + (edges[i] * (WIDTH - 2 * EDGE) + count / 2) / Math.max(1, count);
        }

        int x(int slot) { return edges[slot % BrushAtlas.COLUMNS]; }

        int width(int slot) {
            int column = slot % BrushAtlas.COLUMNS;
            return edges[column + 1] - edges[column];
        }
    }

    // Only the hue cluster centers the occupied span of each row.
    static int colorX(int slot, IntFunction<String> blocks) {
        int first = slot - slot % BrushColors.SIDE, last = first + BrushColors.SIDE - 1;
        while (first < last && blocks.apply(first) == null) first++;
        while (last > first && blocks.apply(last) == null) last--;
        return (WIDTH - (last - first + 1) * TILE) / 2 + (slot - first) * TILE;
    }

    static boolean acceptsClick(int button) {
        return button == InputConstants.MOUSE_BUTTON_LEFT;
    }

    static float scale(int width, int height) {
        return Math.min(1f, Math.min((width / 2f - 8) / WIDTH, height / (float) MIN_HEIGHT));
    }

    static int channel(double linear) {
        double srgb = linear <= .0031308 ? linear * 12.92 : 1.055 * Math.pow(linear, 1 / 2.4) - .055;
        return (int) Math.round(srgb * 255);
    }

    static int costRows(int height, int contentEnd, boolean paged) {
        // The full list starts below Back and ends above the pager. Inline rows
        // grow up from the footer, leaving a rule and heading below the controls.
        return paged ? (height - PAGER - 80) / 18 : Math.max(0, (height - FOOTER - contentEnd - 23) / 18);
    }

    static boolean canShuffleColors(BrushPalette palette) {
        return palette.locked.size() < palette.colors.size();
    }
}
