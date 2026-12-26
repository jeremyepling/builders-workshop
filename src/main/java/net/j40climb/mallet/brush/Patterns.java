package net.j40climb.mallet.brush;

import java.util.*;
import java.util.function.Predicate;
import static net.j40climb.mallet.edit.Noise.*;
import static net.j40climb.mallet.edit.Plan.*;

/** Pure stroke planner. Tone and placement are anchored to world coordinates and the stroke seed. */
public final class Patterns {
    private Patterns() {}

    public static Map<Point,String> paint(Map<Point,Cell> cells, Map<Point,Point> normals,
                                          BrushSettings settings, Predicate<Point> solid) {
        return paint(cells, normals, settings, solid, cells::containsKey);
    }

    public static Map<Point,String> paint(Map<Point,Cell> cells, Map<Point,Point> normals,
                                          BrushSettings settings, Predicate<Point> solid,
                                          Predicate<Point> opaque) {
        String pattern = switch (settings.mode()) {
            case "single", "paint" -> "flat";
            case "gradient" -> settings.pattern().equals("horizontal") ? "horizontal" : "vertical";
            case "weather" -> switch (settings.pattern()) {
                case "shadow", "runoff" -> settings.pattern();
                default -> "ground";
            };
            default -> settings.pattern();
        };
        boolean gradient = pattern.equals("vertical") || pattern.equals("horizontal");
        boolean tuned = settings.tuning().weight() >= 0;
        var mix = gradient ? Pigments.orderedGradient(settings) : settings.mix();
        boolean ordered = settings.tuning().ordered();
        boolean smooth = settings.tuning().smooth();
        var contours = smooth && (pattern.equals("patches") || pattern.equals("blend"))
                ? new SmoothLayout(cells.keySet(), settings.seed(), pattern.equals("patches"), settings.tuning().weight())
                : null;
        double[] weights = gradient && ordered ? gradientWeights(mix.size()) : null;
        // Explicit swatches retain their slots. Legacy treatments infer dark-to-light order.
        var shades = ordered ? mix.reversed() : mix.stream().distinct().sorted(Comparator.comparingDouble(Pigments::lightness)).toList();
        var variations = shades.stream().filter(id -> !id.equals(mix.getFirst())).toList();
        var spans = new HashMap<Point, IntSummaryStatistics>();
        boolean ground = pattern.equals("ground");
        var bases = new HashMap<Point, Integer>();
        var eaves = new HashMap<Piece, Integer>();
        boolean horizontal = pattern.equals("horizontal");
        for (var entry : cells.entrySet()) {
            Point p = entry.getKey();
            if (gradient) {
                Point axis = axis(normal(normals, p), horizontal);
                spans.computeIfAbsent(axis, ignored -> new IntSummaryStatistics()).accept(coordinate(p, axis));
            }
            if (ground) {
                Piece piece = entry.getValue().piece();
                if (piece != null && piece.role() == Role.ROOF) eaves.merge(piece, p.y(), Math::min);
                else if (wall(normal(normals, p), piece)) {
                    // A window or a gap above the bottom of a column is not a second base.
                    bases.merge(column(p), p.y(), Math::min);
                }
            }
        }
        var drips = new HashMap<Point, Integer>();
        if (settings.runoff()) {
            for (Point sill : Runoff.sills(cells.keySet(), normals, opaque))
                drips.put(sill, smooth ? settings.reach() : Runoff.length(sill, settings.seed(), settings.reach()));
        }
        var exposure = new Exposure(cells, solid, bases, eaves, drips, settings.reach(), settings.seed(), smooth);
        var result = new LinkedHashMap<Point,String>();
        for (var entry : cells.entrySet()) {
            Point p = entry.getKey();
            Cell cell = entry.getValue();
            String original = cell.block();
            result.put(p, original);
            Point face = normal(normals, p);
            long seed = settings.seed();
            String source = Pigments.swatch(original);

            boolean requireChange = false;
            String color;
            if (gradient) {
                Point axis = axis(face, horizontal);
                var span = spans.get(axis);
                double width = span.getMax() - (double) span.getMin();
                double t = width == 0 ? .5 : (coordinate(p, axis) - span.getMin()) / width;
                // Dither only the adjacent stops and keep the endpoint rows exact.
                if (smooth) {
                    color = tone(mix, t);
                } else if (weights != null) {
                    color = mix.get(gradientStop(weights, t, p, seed, settings.size()));
                } else if (tuned) {
                    double jitter = .65 * (field(p, seed + 1, settings.size()) - .5)
                            + .35 * (random(p, seed + 2) - .5);
                    int index = (int)Math.round(t * (mix.size() - 1) + jitter);
                    color = mix.get(index);
                } else {
                    t += t * (1 - t) * (field(p, seed + 1, settings.size()) - .5);
                    color = tone(mix, t);
                }
            } else if (contours != null) {
                double t = contours.position(p);
                if (pattern.equals("blend")) color = tone(shades, t);
                else if (t >= 1 || mix.size() == 1 || settings.tuning().weight() == 100) color = mix.getFirst();
                else color = mix.get(mix.size() - 1 - (int) (t * (mix.size() - 1)));
            } else if (tuned && pattern.equals("patches")) {
                color = patch(mix, settings.tuning().weight(), p, seed, settings.size());
            } else if (pattern.equals("flat") || pattern.equals("random")) {
                color = pattern.equals("flat") ? mix.getFirst() : tone(mix, random(p, seed + 1));
            } else {
                double value = smooth ? 0 : field(p, seed + 1, settings.size());
                if (pattern.equals("blend")) {
                    // Dither only near neighboring shade boundaries.
                    value += (random(p, seed + 2) - .5) * .42 / shades.size();
                    color = tone(shades, value);
                } else {
                    var alternatives = !ordered && source.equals(mix.getFirst()) ? variations : shades;
                    if (alternatives.isEmpty()) continue;
                    if (!pattern.equals("patches")) {
                        double influence = exposure.influence(p, face, cell.piece(), pattern);
                        if (influence <= 0) continue;
                        requireChange = drips.containsKey(p) || ground && influence == 1
                                && (cell.piece() == null || cell.piece().role() != Role.ROOF);
                        value = smooth ? 1 - influence : .55 * value + .45 * (1 - influence);
                    }
                    color = tone(alternatives, value);
                }
            }
            // Keep the entire sill and wall base visible even when one stop is the wall itself.
            if (requireChange && source.equals(color)) {
                for (String other : shades) {
                    if (!source.equals(other)) {
                        color = other;
                        break;
                    }
                }
            }
            if (!source.equals(color)) result.put(p,color);
        }
        return result;
    }

    // The two inner edge slots carry accents. Their footprint must survive a color shuffle,
    // even when an accent block is replaced with a visually quiet block.
    private static double[] gradientWeights(int count) {
        var weights = new double[count];
        Arrays.fill(weights, 1);
        if (count >= 5) weights[1] = weights[count - 2] = .35;
        return weights;
    }

    private static int gradientStop(double[] weights, double t, Point p, long seed, int size) {
        int last = weights.length - 1;
        if (t == 0 || last == 0) return 0;
        if (t == 1) return last;
        // Each row blends the nearest stop with its two neighbors. Their influence
        // fades to zero at 1.5 stops, so the blend stays continuous across rows.
        double stop = t * last;
        int mid = (int) Math.round(stop);
        double offset = stop - mid;
        double lower = mid == 0 ? 0 : weights[mid - 1] * (.5 - offset);
        double center = weights[mid] * (1.5 - Math.abs(offset));
        double upper = mid == last ? 0 : weights[mid + 1] * (.5 + offset);
        double value = .6 * field(p, seed + 1, size) + .4 * random(p, seed + 2);
        // Flatten the central peak of the combined noise without losing its clusters.
        value += value * (1 - value) * (2 * value - 1);
        double sample = value * (lower + center + upper);
        if (sample < lower) return mid - 1;
        return upper > 0 && sample >= lower + center ? mid + 1 : mid;
    }

    private static String patch(List<String> mix, int weight, Point p, long seed, int size) {
        if (mix.size() == 1 || weight == 100) return mix.getFirst();
        double value = size == 1 ? random(p, seed) : field(p, seed, size);
        // Lattice interpolation concentrates samples in the middle. Flatten that peak without
        // normalizing to this selection, so adding another face cannot move an existing patch.
        if (size > 1) value += .5 * value * (1 - value) * (2 * value - 1);
        if (value * 100 < weight) return mix.getFirst();
        // Divide the remaining weight in descending shares, e.g. 2:1 for two accent colors.
        int count = mix.size() - 1;
        double accent = (value * 100 - weight) / (100 - weight) * count * (count + 1) / 2;
        for (int i = 1; i < count; i++) {
            accent -= mix.size() - i;
            if (accent < 0) return mix.get(i);
        }
        return mix.getLast();
    }

    private static String tone(List<String> tones, double t) {
        t = Math.clamp(t, 0, Math.nextDown(1.0));
        return tones.get((int) (t * tones.size()));
    }

    private static Point normal(Map<Point,Point> normals, Point p) {
        return normals.getOrDefault(p, new Point(0, 0, -1));
    }

    private static Point axis(Point face, boolean horizontal) {
        if (face.y() != 0) return horizontal ? new Point(1, 0, 0) : new Point(0, 0, 1);
        return horizontal ? new Point(face.z(), 0, -face.x()) : new Point(0, 1, 0);
    }

    private static int coordinate(Point p, Point axis) {
        return p.x() * axis.x() + p.y() * axis.y() + p.z() * axis.z();
    }

    private static Point column(Point p) {
        return new Point(p.x(), 0, p.z());
    }

    private static boolean wall(Point face, Piece piece) {
        return face.y() == 0 && (piece == null || piece.role() != Role.FLOOR);
    }

    private record Exposure(Map<Point,Cell> cells, Predicate<Point> solid, Map<Point,Integer> bases,
                            Map<Piece,Integer> eaves, Map<Point,Integer> drips, int reach, long seed, boolean smooth) {
        double influence(Point p, Point face, Piece piece, String pattern) {
            if (piece != null && piece.role() == Role.ROOF && pattern.equals("ground")) {
                return 1 - (p.y() - eaves.get(piece)) / (double) reach;
            }
            if (!wall(face, piece)) return 0;
            if (pattern.equals("ground")) return 1 - (p.y() - bases.get(column(p))) / (double) reach;
            Point outside = p.offset(face.x(), 0, face.z());
            if (solid.test(outside)) return 0;
            for (int d = 1; d <= reach; d++) {
                if (!drips.isEmpty()) {
                    Integer length = drips.get(p.offset(0, d - 1, 0));
                    if (length != null) return d <= length ? 1 - (d - 1.0) / length : 0;
                }
                Point lip = outside.offset(0, d, 0);
                if (solid.test(lip)) {
                    double influence = 1 - (d - 1.0) / reach;
                    if (smooth || pattern.equals("shadow")) return influence;
                    boolean edge = !solid.test(lip.offset(face.z(), 0, -face.x()))
                            || !solid.test(lip.offset(-face.z(), 0, face.x()));
                    // Long unbroken projections occasionally drip between their edges.
                    return edge || random(lip, seed) < .16 ? influence : 0;
                }
                if (pattern.equals("runoff")) {
                    Cell above = cells.get(p.offset(0, d, 0));
                    if (above == null || !Objects.equals(piece, above.piece())) return 0;
                }
            }
            return 0;
        }
    }
}
