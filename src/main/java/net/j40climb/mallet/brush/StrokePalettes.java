package net.j40climb.mallet.brush;

import java.util.*;
import net.j40climb.mallet.edit.Plan.Cell;

/** Drafts belong to a single selection. A fresh stroke reads only its live selection. */
public final class StrokePalettes {
    public record Draft(BrushSettings settings, boolean automatic) {
        /** A texture proposal can change only the companions of the current automatic anchor. */
        public boolean accepts(long revision, long offered, BrushSettings proposal) {
            return automatic && revision == offered && proposal != null
                    && proposal.mix().size() <= BrushSettings.DEFAULT_MIX_SIZE
                    && settings.mix().getFirst().equals(proposal.mix().getFirst())
                    && settings.withColors(proposal.mix()).equals(proposal);
        }

        /** The hover trial and committed picker choice must resolve to the same palette. */
        public Draft edit(BrushSettings requested, boolean creative, boolean remix) {
            if (requested.tuning().ordered() && !remix) return new Draft(requested,false);
            boolean same = settings.mix().equals(requested.mix());
            boolean anchorOnly = !same && settings.mix().size() == requested.mix().size()
                    && settings.mix().subList(1,settings.mix().size()).equals(requested.mix().subList(1,requested.mix().size()));
            boolean regenerate = remix || automatic && creative && anchorOnly;
            if (regenerate && requested.wheelMode().equals("texture"))
                return new Draft(requested.resample(creative),true);
            return new Draft(requested,automatic && same);
        }
    }

    private final Map<String,Draft> drafts = new HashMap<>();

    public void put(BrushSettings settings, boolean automatic) {
        drafts.put(settings.wheelMode(),new Draft(settings,automatic));
    }

    public void clear() {
        drafts.clear();
    }

    public boolean hasDraft(String mode) {
        return drafts.containsKey(BrushSettings.wheelMode(mode));
    }

    /** A uniform wall gets a generated palette. On a mixed wall, show the five most common
     * materials, breaking ties by proximity to the clicked color. */
    static List<String> palette(Collection<Cell> cells, String clicked, boolean creative) {
        var counts = new HashMap<String,Integer>();
        for (var cell : cells) counts.merge(Pigments.sampleItem(cell.block(), creative),1,Integer::sum);
        String anchor = Pigments.sampleItem(clicked, creative);
        return counts.keySet().stream().sorted(Comparator.<String>comparingInt(counts::get).reversed()
                .thenComparing(id -> !id.equals(anchor)).thenComparingDouble(id -> Pigments.distance(anchor, id))
                .thenComparingInt(Pigments::rgb))
                .limit(BrushSettings.DEFAULT_MIX_SIZE).toList();
    }

    public Draft resolve(BrushSettings controls, String clicked, Collection<Cell> cells, boolean creative) {
        var mode = controls.wheelMode();
        var draft = drafts.get(mode);
        if (draft != null) return draft;
        Objects.requireNonNull(clicked, "A fresh brush selection needs a sampled block");
        if (mode.equals("texture")) {
            var mix = palette(cells,clicked,creative);
            var sampled = controls.sampled(mix);
            return mix.size() > 1 ? new Draft(sampled.withColors(mix),false)
                    : new Draft(sampled.automaticPalette(creative),true);
        }
        String base = Pigments.sampleItem(clicked, creative);
        return new Draft(controls.sampled(List.of(base)),false);
    }
}
