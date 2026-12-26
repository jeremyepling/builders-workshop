package net.j40climb.mallet.brush;

import java.util.*;
import java.util.function.IntFunction;
import net.j40climb.mallet.brush.Pigments.Tone;

/** Builds palettes from visible client faces or the server preview catalog. */
public final class PaletteBuilder {
    private PaletteBuilder() {}

    /** Relationship between colors, independent of how the stroke places them. */
    public enum Scheme { BLEND, GRADIENT }
    public enum Style { TONAL, TEXTURE, ARTISTIC }
    public enum Curve { SMOOTH, FAST }

    /** Start the server preview without requiring access to client textures. */
    public static List<String> automatic(String start, int steps, boolean creative) {
        return generate(start, null, steps, 0, Map.of(), Set.of(), creative);
    }

    public static List<String> generate(String start, String end, int steps, int seed,
                                         Map<Integer,String> locked, Set<String> available, boolean creative) {
        return generate(start, end, steps, seed, locked, available, creative,
                1, 1, Pigments.CATALOG_FACES, Scheme.GRADIENT);
    }

    /** Locks are zero-based. Stock limits suggestions, never the player's explicit swatches. */
    public static List<String> generate(String start, String end, int steps, int seed,
                                         Map<Integer,String> locked, Set<String> available, boolean creative,
                                         int range, int colorShift, Pigments.Faces faces, Scheme scheme) {
        return generate(start, end, steps, seed, locked, available, creative, range, colorShift, faces, scheme,
                Style.TONAL, Curve.SMOOTH);
    }

    public static List<String> generate(String start, String end, int steps, int seed,
                                         Map<Integer,String> locked, Set<String> available, boolean creative,
                                         int range, int colorShift, Pigments.Faces faces, Scheme scheme,
                                         Style style, Curve curve) {
        if (steps < 2 || steps > BrushSettings.MAX_MIX || !BrushSettings.Scale.LEVEL.accepts(range)
                || !BrushSettings.Scale.LEVEL.accepts(colorShift))
            throw new IllegalArgumentException("Invalid palette controls");

        if (scheme == Scheme.BLEND)
            return blend(start, locked, available, creative, faces, style).roll(steps, seed);

        var ramp = new String[steps];
        ramp[0] = start;
        ramp[steps - 1] = end;
        for (int i = 1; i < steps; i++) if (ramp[i] == null) ramp[i] = locked.get(i);

        fillGradient(ramp, 0, steps - 1, candidates(start, available, creative, faces),
                new Controls(colorShift, seed, faces, style), range, curve);
        return List.of(ramp);
    }

    /** Explicit stops override the pattern's usual palette scheme. Rank the ends once per shuffle. */
    public static IntFunction<List<String>> anchored(int size, Map<Integer, String> stops, Set<String> available,
                                                     boolean creative, Pigments.Faces faces) {
        if (size < 1 || size > BrushSettings.MAX_MIX || stops.isEmpty())
            throw new IllegalArgumentException("Invalid palette stops");
        int first = Collections.min(stops.keySet()), last = Collections.max(stops.keySet());
        if (first < 0 || last >= size) throw new IllegalArgumentException("Stop outside the palette");
        var template = new String[size];
        stops.forEach((slot, id) -> template[slot] = id);
        String from = template[first], to = template[last];
        var inside = last - first + 1 > stops.size() ? candidates(from, available, creative, faces) : List.<String>of();
        var left = first > 0 || first == last ? blend(from, stops, available, creative, faces) : null;
        var right = last < size - 1 && last != first ? blend(to, stops, available, creative, faces) : null;
        return seed -> {
            var ramp = template.clone();
            if (first != last)
                fillGradient(ramp, first, last, inside, new Controls(1, seed, faces, Style.TONAL), 1, Curve.SMOOTH);
            // A single stop uses one pool for both sides, so its neighbors do not mirror each other.
            Iterator<String> before = left == null ? Collections.emptyIterator() : left.choices(seed);
            Iterator<String> after = right == null ? before : right.choices(seed);
            for (int distance = 1; first >= distance || last + distance < size; distance++) {
                if (first >= distance) ramp[first - distance] = before.hasNext() ? before.next() : from;
                if (last + distance < size) ramp[last + distance] = after.hasNext() ? after.next() : to;
            }
            return List.of(ramp);
        };
    }

    private static void fillGradient(String[] ramp, int first, int last, List<String> candidates,
                                     Controls controls, int range, Curve curve) {
        var faces = controls.faces;
        var used = new HashSet<Integer>();
        for (String id : ramp) if (id != null) {
            used.add(tone(id, faces).rgb());
        }

        int left = first;
        for (int right = first + 1; right <= last; right++) {
            if (ramp[right] == null && right < last) continue;
            if (ramp[left].equals(ramp[right])) {
                Arrays.fill(ramp, left + 1, right, ramp[left]);
                left = right;
                continue;
            }
            Tone from = tone(ramp[left], faces);
            if (ramp[right] == null) {
                double span = .16 + .16 * range;
                int direction = from.l() > .55 ? -1 : 1;
                double target = from.l() + direction * span;
                Tone aim = new Tone(0, target, from.a(), from.b());
                ramp[right] = controls.closest(candidates, used, aim, ramp[left], false, 0, 1);
            }
            Tone to = tone(ramp[right], faces);
            // Fill from the lighter end so swapping the anchors reverses the same choices.
            int step = from.l() >= to.l() ? 1 : -1;
            for (int i = (step == 1 ? left : right) + step; i > left && i < right; i += step) {
                boolean accent = right - left >= 4 && (i == left + 1 || i == right - 1);
                double t = (i - left) / (double) (right - left);
                // Ease toward the anchors to give detailed textures room beside a similar shade.
                double ease = (range - 1) * .7 + (accent && curve == Curve.SMOOTH ? 1 : 0);
                t = Math.clamp(t + ease * t * (1 - t) * (2 * t - 1), 0, 1);
                // Bias the ramp toward the darker end, including when the player reverses it.
                if (curve == Curve.FAST) t = step == 1 ? 1 - (1 - t) * (1 - t) : t * t;
                Tone aim = new Tone(0, from.l() + t * (to.l() - from.l()),
                        from.a() + t * (to.a() - from.a()), from.b() + t * (to.b() - from.b()));
                ramp[i] = controls.closest(candidates, used, aim, ramp[i - step], accent,
                        Math.min(from.l(), to.l()), Math.max(from.l(), to.l()));
            }
            // Sparse inventories can put the closest matches out of order. Project onto the
            // segment in OKLab, including hue-only ramps, without moving either anchor.
            Arrays.sort(ramp, left + 1, right, Comparator.comparingDouble(id -> {
                Tone c = tone(id, faces);
                return c.l() * (to.l() - from.l()) + c.a() * (to.a() - from.a()) + c.b() * (to.b() - from.b());
            }));
            left = right;
        }
    }

    // OKLab hue is unreliable near gray. Stay in a narrow neutral band there. On colored
    // walls allow more lightness variation while bounding both hue angle and chroma change.
    private static boolean blends(Tone anchor, Tone other) {
        double light = Math.abs(anchor.l() - other.l());
        double base = Math.hypot(anchor.a(), anchor.b());
        double chroma = Math.hypot(other.a(), other.b());
        if (base < .025) return light <= .08 && chroma <= .032 && ColorMatch.tint(anchor, other) <= .03;
        return light <= .125 && Math.abs(base - chroma) <= .065
                && chroma >= Math.max(.025, .45 * base) && chroma <= 2 * base
                && anchor.a() * other.a() + anchor.b() * other.b() >= base * chroma * Math.cos(Math.toRadians(28));
    }

    /** Rank once per set of suggestions. A sparse stock can shorten the strip, never widen its hue. */
    public static Blend blend(String anchor, Map<Integer,String> locked, Set<String> available,
                              boolean creative, Pigments.Faces faces) {
        return blend(anchor, locked, available, creative, faces, Style.TONAL);
    }

    public static Blend blend(String anchor, Map<Integer,String> locked, Set<String> available,
                              boolean creative, Pigments.Faces faces, Style style) {
        Tone base = tone(anchor, faces);
        var used = new HashSet<Integer>();
        used.add(base.rgb());
        for (String id : locked.values()) {
            used.add(tone(id, faces).rgb());
        }
        var byColor = new LinkedHashMap<Integer, List<String>>();
        for (String id : neighbors(anchor, available, creative, faces)) {
            Tone other = tone(id, faces);
            double light = Math.abs(base.l() - other.l());
            boolean eligible = switch (style) {
                case TONAL -> blends(base, other);
                case TEXTURE -> light <= .13 && ColorMatch.tint(base, other) <= .055;
                case ARTISTIC -> light <= .20 && ColorMatch.tint(base, other) <= .135;
            };
            if (eligible && !used.contains(other.rgb()))
                byColor.computeIfAbsent(other.rgb(), rgb -> new ArrayList<>()).add(id);
        }
        var pool = new ArrayList<>(byColor.values().stream().map(List::getFirst).toList());
        if (style == Style.TONAL)
            pool = new ArrayList<>(neighborhood(anchor, pool, faces, BrushSettings.MAX_MIX - 1));
        // Interleave near matches with contrasting textures or accents. Keep both in the shuffle pool.
        if (style != Style.TONAL) {
            var accents = new ArrayList<>(pool);
            accents.sort(Comparator.comparingDouble(id -> {
                Tone c = tone(id, faces);
                double contrast = Math.abs(faces.contrast(anchor) - faces.contrast(id));
                return style == Style.TEXTURE ? ColorMatch.distance(base, c) - .14 * contrast
                        : Math.abs(c.l() - base.l()) + Math.abs(ColorMatch.tint(base, c) - .095);
            }));
            var mixed = new LinkedHashSet<String>();
            for (int i = 0; i < pool.size(); i++) {
                mixed.add(pool.get(i));
                mixed.add(accents.get(i));
            }
            pool = new ArrayList<>(mixed);
        }
        // Rank colors once, then roll a block within each chosen color. Identical
        // sprites neither crowd out other shades nor permanently hide an item.
        var choices = pool.stream()
                .map(id -> List.copyOf(byColor.get(tone(id, faces).rgb()))).toList();
        return new Blend(anchor, Map.copyOf(locked), choices);
    }

    public record Blend(String anchor, Map<Integer,String> locked, List<List<String>> pool) {
        private Iterator<String> choices(int seed) {
            var options = new ArrayList<>(pool);
            var random = new SplittableRandom(seed);
            if (seed != 0) Collections.shuffle(options, random);
            return options.stream().map(matches -> matches.get(seed == 0 ? 0 : random.nextInt(matches.size()))).iterator();
        }

        public List<String> roll(int steps, int seed) {
            var options = choices(seed);
            var colors = new ArrayList<String>();
            colors.add(anchor);
            int lastPin = locked.isEmpty() ? 0 : Collections.max(locked.keySet());
            for (int i = 1; i < steps; i++) {
                if (locked.containsKey(i)) colors.add(locked.get(i));
                else if (options.hasNext()) colors.add(options.next());
                else if (i < lastPin) colors.add(anchor);
                else break;
            }
            return List.copyOf(colors);
        }
    }

    public static double lightness(String id, Pigments.Faces faces) {
        return tone(id, faces).l();
    }

    private static Tone tone(String id, Pigments.Faces faces) {
        Tone visible = faces.tone(id);
        return visible != null ? visible : Tone.of(Pigments.rgb(id));
    }

    private static List<String> candidates(String start, Set<String> available, boolean creative, Pigments.Faces faces) {
        return Pigments.candidates(start, available, Pigments.paletteShape(start), creative, faces, true);
    }

    /** Rank eligible neighbors for nearby palettes and single-color strokes, closest first. */
    public static List<String> neighbors(String anchor, Set<String> available, boolean creative, Pigments.Faces faces) {
        Tone base = tone(anchor, faces);
        return candidates(anchor, available, creative, faces).stream()
                .filter(id -> !anchor.equals(id))
                .sorted(Comparator.comparingDouble(id -> ColorMatch.squared(base, tone(id, faces)))).toList();
    }

    public static List<String> neighborhood(String anchor, List<String> sorted, Pigments.Faces faces, int needed) {
        return ColorMatch.neighborhood(sorted, tone(anchor, faces), id -> tone(id, faces), needed);
    }

    /** Weathering fades from a darker end back into the wall. Keep the original hue when possible. */
    public static String weatherEnd(String anchor, Set<String> available, boolean creative,
                                    Pigments.Faces faces, boolean moss, int seed) {
        Tone base = tone(anchor, faces);
        double target = Math.max(.16, base.l() - .15 - .055 * Math.floorMod(seed, 5));
        var best = new ColorMatch.Best(seed, .105);
        var aim = new Tone(0, target, moss ? -.055 : base.a(), moss ? .065 : base.b());
        for (String id : candidates(anchor, available, creative, faces)) {
            if (anchor.equals(id)) continue;
            Tone c = tone(id, faces);
            // Ground alternates green and dark endpoints by visible hue, including
            // resource packs and modded blocks with no familiar material name.
            double hue = Math.toDegrees(Math.atan2(c.b(), c.a()));
            boolean green = hue >= 105 && hue <= 165 && Math.hypot(c.a(), c.b()) >= .035;
            if (green != moss || !moss && c.l() >= base.l() - .06) continue;
            best.consider(id, c, ColorMatch.distance(aim, c));
        }
        return best.orElse(null);
    }

    private record Controls(int colorShift, int seed, Pigments.Faces faces, Style style) {
        String closest(List<String> options, Set<Integer> used, Tone aim, String previous, boolean accent,
                       double darkest, double lightest) {
            var closest = new ColorMatch.Best(seed, .065);
            double shift = (colorShift == 2 ? .04 : colorShift * .012) + (style == Style.ARTISTIC ? .055 : 0);
            boolean neutral = Math.hypot(aim.a(), aim.b()) < .025;
            for (String id : options) {
                Tone c = tone(id, faces);
                if (used.contains(c.rgb())) continue;
                double tint = ColorMatch.tint(c, aim);
                double cost = Math.hypot(c.l() - aim.l(), tint - shift);
                // Keep interior shades between the anchors when stock permits. A sparse
                // inventory may still need an outside shade to avoid repeating a block.
                // Nearly equal anchors still need a neighborhood to shuffle through.
                if (lightest - darkest > .08 && (c.l() < darkest || c.l() > lightest)) cost += .15;
                // Avoid introducing a strong hue in an otherwise neutral wall.
                if (neutral) cost += Math.max(0, tint - shift - .015);
                if (style == Style.TEXTURE) {
                    cost += .065 * Math.abs(faces.contrast(id) - (accent ? .85 : .2));
                }
                closest.consider(id, c, cost);
            }
            // Once stock runs out, extend the neighboring shade rather than moving a lock.
            String best = closest.orElse(previous);
            used.add(tone(best, faces).rgb());
            return best;
        }
    }
}
