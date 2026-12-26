package net.j40climb.mallet.client;

import net.j40climb.mallet.brush.BrushPreset;
import net.j40climb.mallet.brush.BrushSettings;
import net.j40climb.mallet.client.BrushHistory.Snapshot;

/** A selection owns its working copy and optional comparison. The brush owns all saved entries. */
final class BrushRows {
    private Snapshot working;
    private BrushPreset comparison;

    BrushPreset selected() { return comparison; }
    boolean comparing() { return comparison != null; }

    // Only restore editor metadata if the wheel or server has not changed the treatment.
    BrushPalette reopen(BrushDraft draft, String source, boolean inventory) {
        if (comparing() && comparison.settings().equals(draft.settings())) return BrushPalette.restore(comparison, inventory);
        if (working != null && working.settings().equals(draft.settings())) {
            comparison = null;
            return working.palette().copy();
        }
        var palette = new BrushPalette(draft, source);
        palette.steps = Math.max(BrushSettings.DEFAULT_MIX_SIZE, palette.colors.size());
        palette.inventory = inventory;
        remember(draft, palette);
        return palette;
    }

    BrushPalette load(BrushPreset preset, boolean inventory) {
        var palette = BrushPalette.restore(preset, inventory);
        comparison = null;
        working = new Snapshot(preset.settings(), palette.copy());
        return palette;
    }

    void remember(BrushDraft draft, BrushPalette palette) {
        comparison = null;
        working = new Snapshot(draft, palette);
    }

    Snapshot compare(BrushPreset entry, boolean inventory) {
        comparison = entry.equals(comparison) ? null : entry;
        return comparing() ? new Snapshot(entry.settings(), BrushPalette.restore(entry, inventory)) : working.copy();
    }
}
