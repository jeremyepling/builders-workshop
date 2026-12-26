package net.j40climb.mallet.client;

import java.util.ArrayDeque;
import net.j40climb.mallet.brush.BrushSettings;

/** Each section restores its own part of a preview. Locked looks and Reset capture both. */
final class BrushHistory {
    private static final int LIMIT = 64;
    enum Section { PATTERN, PALETTE }
    private final ArrayDeque<Snapshot> palettes = new ArrayDeque<>();
    private final ArrayDeque<Snapshot> patterns = new ArrayDeque<>();

    private Snapshot opening;
    private boolean justReset;

    record Snapshot(BrushSettings settings, BrushPalette palette) {
        Snapshot(BrushDraft draft, BrushPalette palette) {
            this(draft.settings(), palette.copy());
        }

        Snapshot copy() { return new Snapshot(settings, palette.copy()); }
    }

    void begin(BrushDraft draft, BrushPalette palette) {
        palettes.clear();
        patterns.clear();
        justReset = false;
        opening = new Snapshot(draft, palette);
    }

    Snapshot reset(BrushDraft draft, BrushPalette palette) {
        rememberChanges(draft, palette, opening);
        justReset = true;
        return opening.copy();
    }

    void rememberChanges(BrushDraft draft, BrushPalette palette, Snapshot next) {
        var current = new Snapshot(draft, palette);
        if (!current.palette.colors.equals(next.palette.colors) || !current.palette.sameControls(next.palette))
            push(palettes, current);
        if (!samePattern(current.settings, next.settings)) push(patterns, current);
    }

    private static boolean samePattern(BrushSettings a, BrushSettings b) {
        // Normalize legacy ordering before comparing the placement controls.
        return a.withColors(b.mix()).equals(b.withColors(b.mix()));
    }

    private ArrayDeque<Snapshot> stack(Section section) {
        return section == Section.PATTERN ? patterns : palettes;
    }

    void remember(Section section, BrushDraft draft, BrushPalette palette) {
        push(stack(section), new Snapshot(draft, palette));
    }

    private void push(ArrayDeque<Snapshot> history, Snapshot snapshot) {
        justReset = false;
        if (history.size() == LIMIT) history.removeFirst();
        history.addLast(snapshot);
    }

    boolean hasPrevious(Section section) {
        return !stack(section).isEmpty();
    }

    boolean canReset() {
        return (!patterns.isEmpty() || !palettes.isEmpty()) && !justReset;
    }

    Snapshot previous(Section section, BrushDraft draft, BrushPalette palette) {
        justReset = false;
        var prior = stack(section).removeLast();
        var placement = section == Section.PATTERN ? prior.settings : draft.settings();
        var colors = section == Section.PALETTE ? prior.palette : palette;
        // Honor exact legacy presets when restoring both original components.
        var settings = placement.paletteStrip().equals(colors.colors) ? placement
                : samePattern(placement, prior.settings) && prior.palette.colors.equals(colors.colors)
                ? prior.settings : placement.withColors(colors.colors);
        return new Snapshot(settings, colors.copy());
    }
}
