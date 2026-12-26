package net.j40climb.mallet.client;

import java.util.List;
import net.j40climb.mallet.brush.BrushPreset;

/** Scrolling moves the window, never the selection or the live preview. */
final class BrushPaletteList {
    static final int RECENT = 4;
    static final int ROWS = 5;
    static final int TOP = 68, STRIDE = 30, HEIGHT = STRIDE * ROWS - 4;
    private final WheelSteps wheel = new WheelSteps();
    private List<BrushPreset> entries = List.of();
    private int first, selected;
    boolean confirming;

    void open() {
        wheel.reset();
        first = 0;
        select(0);
    }

    void update(List<BrushPreset> next) {
        if (entries.equals(next)) return;
        // New saves are prepended. After deletion keep the next row or the last remaining one.
        if (next.size() > entries.size()) open();
        entries = next;
        first = Math.min(first, maxOffset());
        select(Math.min(selected, Math.max(0, entries.size() - 1)));
    }

    void select(int index) {
        selected = index;
        confirming = false;
    }

    int first() { return first; }
    int end() { return Math.min(entries.size(), first + ROWS); }
    int size() { return entries.size(); }
    int indexOf(BrushPreset entry) { return entry == null ? -1 : entries.indexOf(entry); }
    int recentCount() { return Math.min(RECENT, size()); }
    BrushPreset get(int index) { return entries.get(index); }

    BrushPreset visibleSelection() {
        return selected >= first && selected < end() ? entries.get(selected) : null;
    }

    boolean contains(BrushPreset current) {
        for (var entry : entries) {
            if (!entry.settings().equals(current.settings())) continue;
            // Original palettes had no controls. Compare their reconstructed defaults.
            var controls = entry.controls() == null ? BrushPalette.restore(entry, false).controls() : entry.controls();
            if (controls.equals(current.controls())) return true;
        }
        return false;
    }

    private int maxOffset() { return Math.max(0, entries.size() - ROWS); }

    void scroll(double vertical) {
        move(first + wheel.steps("palettes", -vertical));
    }

    private void move(int offset) {
        first = Math.clamp(offset, 0, maxOffset());
        confirming = false;
    }

    int thumbHeight() { return HEIGHT * ROWS / Math.max(ROWS, size()); }

    int thumbTop() {
        return TOP + (HEIGHT - thumbHeight()) * first / Math.max(1, maxOffset());
    }

    void drag(double top) {
        if (maxOffset() > 0) move((int) Math.round((top - TOP) * maxOffset() / (HEIGHT - thumbHeight())));
    }
}
