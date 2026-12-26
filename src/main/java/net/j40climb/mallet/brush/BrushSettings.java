package net.j40climb.mallet.brush;

import java.util.*;

/** Complete reproducible treatment. A layout shuffle changes only the seed. The intensity field survives for old saves and packets. */
public record BrushSettings(String mode, String pattern, List<String> mix, boolean darker,
        int intensity, int size, int reach, long seed, Tuning tuning) {
    public enum Shape { ALL, FULL, FENCE, WALL, LEAVES, STAIRS, SLAB, PANE, TRAPDOOR, GATE }

    public static final int MAX_MIX = 9;
    public static final int DEFAULT_MIX_SIZE = 5;

    /** Bounds for saved treatments and palette generation. */
    public enum Scale {
        PERCENT(0, 100), BLOCKS(1, 12), LEVEL(0, 2);

        public final int min, max;

        Scale(int min, int max) {
            this.min = min;
            this.max = max;
        }

        public boolean accepts(int value) { return value >= min && value <= max; }
    }

    public record Tuning(int weight, int range, int variation, boolean reversed, boolean ordered, boolean smooth) {
        // Missing fields on older saved brushes default to false, preserving their noise.
        public Tuning(int weight, int range, int variation, boolean reversed, boolean ordered) {
            this(weight, range, variation, reversed, ordered, false);
        }

        public Tuning(int weight, int range, int variation, boolean reversed) {
            this(weight,range,variation,reversed,false);
        }

        // Builder stops have an explicit order. Fresh surface samples use the ordinary lightness sort.
        Tuning sampled() {
            return ordered ? new Tuning(weight,range,variation,false,false,smooth) : this;
        }

        public static final Tuning DEFAULT = new Tuning(70,1,1,false);
        public static final Tuning LEGACY = new Tuning(-1,1,1,false);

        public Tuning {
            if ((weight != -1 && !Scale.PERCENT.accepts(weight))
                    || !Scale.LEVEL.accepts(range) || !Scale.LEVEL.accepts(variation))
                throw new IllegalArgumentException("Invalid palette tuning");
        }
    }

    public BrushSettings(String mode, String pattern, List<String> mix, boolean darker,
            int intensity, int size, int reach, long seed) {
        this(mode,pattern,mix,darker,intensity,size,reach,seed,Tuning.LEGACY);
    }

    public static final Set<String> MODES = Set.of("paint","single","texture","weather","gradient");
    public static final Set<String> PATTERNS = Set.of("patches","random","vertical","horizontal",
            "ground","shadow","runoff","blend");

    public BrushSettings {
        // Preserve the old preset and packet field without restoring a hidden shade preference.
        darker = false;
        if (tuning == null) tuning = Tuning.LEGACY;
        mix = checkedMix(mix);
        // Older journals and saved mixes can still supply colors from the retired mode.
        if ("depth".equals(mode)) {
            mode = "texture";
            pattern = "blend";
        }
        if (!MODES.contains(mode) || !PATTERNS.contains(pattern)
                || !Scale.PERCENT.accepts(intensity)
                || !Scale.BLOCKS.accepts(size) || !Scale.BLOCKS.accepts(reach))
            throw new IllegalArgumentException("Invalid brush settings");
    }

    public static List<String> checkedMix(List<String> mix) {
        if (mix.isEmpty() || mix.size() > MAX_MIX) throw new IllegalArgumentException("Invalid palette size");
        mix = List.copyOf(mix);
        for (String block : mix) {
            if (block.indexOf('[') >= 0 && !Pigments.oriented(block))
                throw new IllegalArgumentException("Invalid paint orientation");
            checkId(Pigments.swatch(block));
        }
        return mix;
    }

    private static void checkId(String id) {
        if (id.length() > 80 || !id.matches("[a-z0-9_.-]+:[a-z0-9_./-]+")) throw new IllegalArgumentException("Invalid material");
    }

    /** Preserve treatment IDs in saved strokes while grouping them by the current wheel. */
    public String wheelMode() {
        return wheelMode(mode);
    }

    public static String wheelMode(String mode) {
        return switch (mode) {
            case "gradient", "weather", "depth" -> "texture";
            case "single" -> "paint";
            default -> mode;
        };
    }

    /** Keep the mode's controls and seed independent from its palette. */
    public BrushSettings withMix(List<String> colors) {
        return new BrushSettings(mode,pattern,colors,darker,intensity,size,reach,seed,tuning);
    }

    /** Older gradients store an unsorted anchor. Display and save the same top-first strip. */
    public List<String> paletteStrip() {
        if (!gradient() || tuning.ordered()) return mix;
        var ramp = Pigments.orderedGradient(this);
        return tuning.reversed() ? ramp : ramp.reversed();
    }

    /** Replace only colors. Keep placement and the user's direction. */
    public BrushSettings withColors(List<String> colors) {
        var ordered = new Tuning(tuning.weight(), tuning.range(), tuning.variation(),
                tuning.ordered() ? tuning.reversed() : !tuning.reversed(), true, tuning.smooth());
        return new BrushSettings(mode,pattern,colors,false,intensity,size,reach,seed,ordered);
    }

    public BrushSettings automaticPalette(boolean creative) {
        return automaticPalette(creative, Set.of());
    }

    public BrushSettings automaticPalette(boolean creative, Set<String> available) {
        var anchor = mix.getFirst();
        if (!Pigments.paintable(anchor,creative)) return this;
        return automaticPalette(creative, available, Pigments.CATALOG_FACES);
    }

    /** The client can supply the active resource pack's faces for the very first stroke. */
    public BrushSettings automaticPalette(boolean creative, Set<String> available, Pigments.Faces faces) {
        return withColors(PaletteBuilder.blend(mix.getFirst(), Map.of(), available, creative, faces)
                .roll(DEFAULT_MIX_SIZE, 0));
    }

    public boolean samePalette(BrushSettings other) {
        return mix.equals(other.mix) && tuning.ordered() == other.tuning.ordered()
                && (!tuning.ordered() || tuning.reversed() == other.tuning.reversed());
    }

    BrushSettings sampled(List<String> colors) {
        return new BrushSettings(mode,pattern,colors,darker,intensity,size,reach,seed,tuning.sampled());
    }

    /** Adopt a different pattern or mode without changing the palette. */
    public BrushSettings withStyle(BrushSettings style) {
        return new BrushSettings(style.mode,style.pattern,mix,darker,intensity,size,reach,seed,tuning);
    }

    public boolean runoff() {
        return pattern.equals("runoff") && (mode.equals("weather") || mode.equals("texture"));
    }

    public boolean gradient() {
        return mode.equals("gradient") || mode.equals("texture") && (pattern.equals("vertical") || pattern.equals("horizontal"));
    }

    public BrushSettings resample(boolean creative) {
        // Generating a new palette opts into current weighting and gradient ordering.
        // Simply opening, applying or saving an older treatment still uses its original settings.
        var active = tuning.weight() >= 0 ? tuning.sampled()
                : new Tuning(Tuning.DEFAULT.weight(),tuning.range(),tuning.variation(),tuning.reversed(),false,tuning.smooth());
        var sampled = new BrushSettings(mode, pattern, List.of(mix.getFirst()), false, intensity, size, reach, seed, active);
        return Pigments.paintable(mix.getFirst(), creative) ? sampled.automaticPalette(creative) : sampled;
    }

    public static BrushSettings defaults(String mode, List<String> mix, long seed) {
        String pattern = switch(mode) {
            case "gradient" -> "vertical";
            case "weather" -> "ground";
            case "texture" -> "blend";
            default -> "patches";
        };
        return new BrushSettings(mode,pattern,mix,false,100,
                3,4,seed,Tuning.DEFAULT);
    }
}
