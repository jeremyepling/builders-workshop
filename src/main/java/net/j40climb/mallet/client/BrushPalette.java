package net.j40climb.mallet.client;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Set;
import net.j40climb.mallet.brush.BrushColor;
import net.j40climb.mallet.brush.BrushPreset;
import net.j40climb.mallet.brush.BrushSettings;
import net.j40climb.mallet.brush.PaletteBuilder;
import net.j40climb.mallet.brush.Pigments;

/** Mutable editor state shared by the working draft, history, and palette snapshots. */
final class BrushPalette {
    String start;
    private BrushColor.Pick pick = BrushColor.Pick.AUTO;
    int steps = BrushSettings.DEFAULT_MIX_SIZE, seed;
    PaletteBuilder.Scheme scheme = PaletteBuilder.Scheme.GRADIENT;
    final Map<Integer, String> locked = new HashMap<>();
    List<String> colors = List.of();
    boolean inventory;

    BrushPalette(String start) {
        this.start = start;
    }

    BrushPalette(BrushDraft draft) {
        this(draft, draft.mix.getFirst());
    }

    BrushPalette(BrushDraft draft, String source) {
        this(draft.ordered ? draft.mix.getFirst() : source);
        var pattern = BrushPattern.of(draft);
        scheme = pattern.scheme();
        sync(draft);
    }

    BrushPalette copy() {
        var result = new BrushPalette(start);
        result.pick = pick;
        result.steps = steps;
        result.seed = seed;
        result.scheme = scheme;
        result.locked.putAll(locked);
        result.colors = colors;
        result.inventory = inventory;
        return result;
    }

    /** Adopt a preview without generating anything. All editor indices use the displayed order. */
    void sync(BrushDraft draft) {
        var displayed = draft.settings().paletteStrip();
        if (displayed.equals(colors)) return;
        adopt(displayed);
        if (colors.size() > 1) steps = colors.size();
    }

    private void adopt(List<String> next) {
        // A pin identifies one material in one slot, including when sparse stock repeats it.
        locked.entrySet().removeIf(pin -> pin.getKey() >= next.size()
                || !pin.getValue().equals(next.get(pin.getKey())));
        colors = List.copyOf(next);
    }

    // A pin takes precedence until it is removed, even across changes of style.
    String anchor(boolean first) {
        return first ? locked.getOrDefault(0, start) : locked.get(steps - 1);
    }

    BrushColor.Pick pick() {
        return locked.containsValue(pick.face()) ? pick : pick.forEndpoints(anchor(true), anchor(false));
    }

    void startWith(String id, BrushColor color) {
        start = id;
        locked.remove(0);
        pick = new BrushColor.Pick(id, color);
    }

    void toggle(int index) {
        if (locked.remove(index) == null) locked.put(index, colors.get(index));
    }

    boolean changesSlot(int index, String id, BrushColor color) {
        return !id.equals(locked.get(index)) || index == 0 && pick().forFace(id) != color;
    }

    /** The upper row edits stops and regenerates every automatic slot at the displayed size. */
    void setStop(BrushDraft draft, int index, String id, BrushColor color,
                 Set<String> available, boolean creative, Pigments.Faces faces) {
        locked.put(index, id);
        if (index == 0 || locked.size() == 1) start = id;
        pick = new BrushColor.Pick(id, color);
        regenerateStops(draft, colors.size(), available, creative, faces);
    }

    void clearStop(BrushDraft draft, int index, Set<String> available, boolean creative, Pigments.Faces faces) {
        locked.remove(index);
        // With no remaining reference, keep the displayed colors until the next choice or shuffle.
        if (!locked.isEmpty() && (!inventory || !available.isEmpty()))
            regenerateStops(draft, colors.size(), available, creative, faces);
    }

    private void regenerateStops(BrushDraft draft, int size, Set<String> available, boolean creative, Pigments.Faces faces) {
        var generator = PaletteBuilder.anchored(size, locked, available, creative, pick().matching(faces));
        choose(draft, seed, generator.apply(seed));
    }

    // The hue browser targets exactly one slot. Reusing a block here must
    // leave every other slot and its pin in place, even when colors repeat.
    void paintSlot(BrushDraft draft, int index, String id, BrushColor color) {
        var next = new ArrayList<>(colors);
        if (index == colors.size()) {
            if (index >= BrushSettings.MAX_MIX) return;
            next.add(id);
            steps = next.size();
        } else next.set(index, id);
        locked.put(index, id);
        if (index == 0) {
            start = id;
            pick = new BrushColor.Pick(id, color);
        }
        choose(draft, seed, next);
    }

    void removeSlot(BrushDraft draft, int index) {
        if (colors.size() <= 1) return;
        var next = new ArrayList<>(colors);
        String removed = next.remove(index);
        // Shift by position, even when adjacent swatches use the same block.
        locked.remove(index);
        for (int i = index + 1; i < colors.size(); i++) {
            String pin = locked.remove(i);
            if (pin != null) locked.put(i - 1, pin);
        }
        if (removed.equals(start) && !next.contains(start)) {
            start = next.getFirst();
            pick = BrushColor.Pick.AUTO;
        }
        steps = Math.max(2, next.size());
        choose(draft, seed, next);
    }

    BrushPreset.Controls controls() {
        int pins = 0;
        for (int slot : locked.keySet()) pins |= 1 << slot;
        // A pinned first slot can temporarily hide the original base's chosen accent.
        return new BrushPreset.Controls(start, pick, steps, seed, scheme, pins);
    }

    static BrushPalette restore(BrushPreset preset, boolean inventory) {
        var result = new BrushPalette(new BrushDraft(preset.settings()));
        result.inventory = inventory;
        var controls = preset.controls();
        if (controls == null) return result;
        result.start = controls.start();
        result.pick = controls.pick();
        result.steps = controls.steps();
        result.seed = controls.seed();
        result.scheme = controls.scheme();
        for (int i = 0; i < result.colors.size(); i++) {
            if (controls.pinned(i)) result.toggle(i);
        }
        return result;
    }

    boolean sameControls(BrushPalette other) {
        return start.equals(other.start) && pick.equals(other.pick)
                && locked.equals(other.locked) && steps == other.steps && seed == other.seed
                && scheme == other.scheme;
    }

    void pattern(BrushDraft draft, BrushPattern goal) {
        // A sampled gradient may have a different display order than the stored sample.
        if (!draft.ordered) draft.colors(colors);
        draft.mode = goal.mode;
        // Solid is the Paint mode. Its stored pattern field still needs a valid texture ID.
        draft.pattern = goal == BrushPattern.SOLID ? "patches" : goal.pattern;
        scheme = goal.scheme();
    }

    String base(BrushDraft draft) {
        return BrushPattern.of(draft) == BrushPattern.SOLID ? colors.getFirst() : anchor(true);
    }

    boolean prepareFilter(BrushDraft draft, Set<String> available, boolean creative, Pigments.Faces faces) {
        if (BrushPattern.of(draft) == BrushPattern.SOLID) {
            // A free gradient can sort the original base to the end. Only the
            // first swatch is painted by Solid, so filter that material alone.
            String visible = colors.getFirst();
            if (locked.containsKey(0) || eligible(visible, creative, faces)) return false;
            if (!visible.equals(start)) startWith(visible, BrushColor.MAIN);
        }
        return prepareMatches(available, creative, faces);
    }

    // A locked row or a loaded palette can be outside the current filters. Derive
    // alternatives from the closest eligible face without changing the original row.
    boolean prepareMatches(Set<String> available, boolean creative, Pigments.Faces faces) {
        var match = pick().matching(faces);
        if (inventory && available.isEmpty()) return false;
        String base = anchor(true);
        boolean included = eligible(base, creative, faces);
        if (!locked.isEmpty() || included) {
            // Inventory-only can become empty after filtering, even though the raw
            // stock map still has items. Do not collapse a preview to a repeated base.
            return !inventory || included && available.contains(Pigments.swatch(base)) && faces.supported(Pigments.swatch(base))
                    || !PaletteBuilder.neighbors(base, available, creative, match).isEmpty();
        }
        var options = PaletteBuilder.neighbors(start, available, creative, match);
        if (options.isEmpty()) return false;
        startWith(options.getFirst(), BrushColor.MAIN);
        return true;
    }

    static boolean eligible(String id, boolean creative, Pigments.Faces faces) {
        return Pigments.suggestible(id, creative) && faces.included(id);
    }

    // Change only the material generator. Keep the placement seed and explicit pins.
    boolean shuffle(BrushDraft draft, Set<String> available, boolean creative, Pigments.Faces source) {
        if (inventory && available.isEmpty()) return false;
        var faces = pick().matching(source);
        var goal = BrushPattern.of(draft);
        if (goal == BrushPattern.SOLID) {
            if (locked.containsKey(0)) return false;
            String base = colors.getFirst();
            var neighbors = PaletteBuilder.neighbors(base, available, creative, faces).stream()
                    .filter(id -> !colors.contains(id)).toList();
            var pool = PaletteBuilder.neighborhood(base, neighbors, faces, 6);
            if (pool.isEmpty()) return false;
            String next = pool.get(Math.floorMod(seed, pool.size()));
            solid(draft, next, seed + 1);
            return true;
        }
        if (!BrushLayout.canShuffleColors(this)) return false;
        var stops = locked.isEmpty() ? null : PaletteBuilder.anchored(colors.size(), locked, available, creative, faces);
        boolean blend = stops == null && scheme == PaletteBuilder.Scheme.BLEND;
        var matches = blend ? PaletteBuilder.blend(anchor(true), locked, available, creative, faces) : null;
        var current = Set.copyOf(colors);
        List<String> reordered = null;
        int fallbackSeed = 0;
        for (int i = 1; i <= 16; i++) {
            int attempt = seed + i;
            String target = anchor(false);
            if (stops == null && !blend && target == null && goal.mode.equals("weather")) {
                boolean moss = goal == BrushPattern.GROUND && (attempt & 1) == 1;
                target = PaletteBuilder.weatherEnd(anchor(true), available, creative, faces, moss, attempt);
                if (moss && target == null) continue;
            }
            var next = stops != null ? stops.apply(attempt)
                    : blend ? matches.roll(steps, attempt) : roll(attempt, available, creative, faces, target);
            if (next.size() < 2 || next.equals(colors)) continue;
            if (!Set.copyOf(next).equals(current)) {
                choose(draft, attempt, next);
                return true;
            }
            if (reordered == null) {
                reordered = next;
                fallbackSeed = attempt;
            }
        }
        if (reordered == null) return false;
        choose(draft, fallbackSeed, reordered);
        return true;
    }

    // Solid paints only the first slot. The other swatches and pins are still
    // needed when switching back to a multi-color pattern.
    void solid(BrushDraft draft, String first, int nextSeed) {
        if (!first.equals(anchor(true))) startWith(first, BrushColor.MAIN);
        var strip = new ArrayList<>(colors);
        strip.set(0, first);
        choose(draft, nextSeed, strip);
    }

    private List<String> roll(int nextSeed, Set<String> available, boolean creative, Pigments.Faces faces, String target) {
        var next = PaletteBuilder.generate(anchor(true), target, steps, nextSeed, locked,
                available, creative, 1, 1, faces, scheme);
        // Free ramps read light to dark. Pinned slots define their own order.
        if (scheme == PaletteBuilder.Scheme.GRADIENT && locked.isEmpty()) {
            next = next.stream().sorted(Comparator.comparingDouble(
                    (String id) -> PaletteBuilder.lightness(id, faces)).reversed()).toList();
        }
        return next;
    }

    void choose(BrushDraft draft, int nextSeed, List<String> next) {
        seed = nextSeed;
        adopt(next);
        draft.colors(colors);
    }

    void generate(BrushDraft draft, Set<String> available, boolean creative, Pigments.Faces faces) {
        if (locked.isEmpty() || colors.isEmpty()) {
            choose(draft, seed, roll(seed, available, creative, pick().matching(faces), anchor(false)));
        } else {
            regenerateStops(draft, steps, available, creative, faces);
        }
    }
}
