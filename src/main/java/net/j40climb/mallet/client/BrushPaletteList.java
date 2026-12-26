package net.j40climb.mallet.client;

import java.util.List;
import net.j40climb.mallet.brush.BrushPreset;

/** The sidebar and All saved are views of the same newest-first item data. */
final class BrushPaletteList {
    static final int RECENT = 4;
    private List<BrushPreset> entries = List.of();

    void update(List<BrushPreset> next) { entries = List.copyOf(next); }

    int size() { return entries.size(); }
    int indexOf(BrushPreset entry) { return entry == null ? -1 : entries.indexOf(entry); }
    int recentCount() { return Math.min(RECENT, size()); }
    BrushPreset get(int index) { return entries.get(index); }

    int matchingIndex(BrushPreset current) {
        for (int i = 0; i < entries.size(); i++) {
            var entry = entries.get(i);
            if (!entry.settings().equals(current.settings())) continue;
            // Original palettes had no controls. Compare their reconstructed defaults.
            var controls = entry.controls() == null ? BrushPalette.restore(entry, false).controls() : entry.controls();
            if (controls.equals(current.controls())) return i;
        }
        return -1;
    }
}
