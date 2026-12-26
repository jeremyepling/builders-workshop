package net.j40climb.mallet.client;

import it.unimi.dsi.fastutil.ints.Int2DoubleOpenHashMap;
import it.unimi.dsi.fastutil.ints.Int2ObjectOpenHashMap;
import java.util.Arrays;
import java.util.List;
import java.util.function.IntBinaryOperator;
import net.j40climb.mallet.brush.Pigments.Tone;
import static net.j40climb.mallet.brush.ColorMatch.squared;

/** Alpha-weighted OKLab measurements over every source pixel. Edges stay inside each frame. */
public record SwatchSample(long pixelCount, double colorVariance, double lightnessVariance, List<Tone> components,
                           Tone average, boolean visibleAverage, boolean transparent, boolean dominant,
                           double edgeContrast) {
    SwatchSample(long pixelCount, double colorVariance, double lightnessVariance, List<Tone> components,
                 Tone average, boolean visibleAverage, boolean transparent) {
        this(pixelCount, colorVariance, lightnessVariance, components, average, visibleAverage, transparent, false, 0);
    }

    SwatchSample(long pixelCount, double colorVariance, double lightnessVariance, List<Tone> components, Tone average) {
        this(pixelCount, colorVariance, lightnessVariance, components, average, true, false);
    }
    /** Same pixels as the mean and components. Retain the texture style's normalized scale. */
    public double contrast() { return Math.min(1, 8 * Math.sqrt(lightnessVariance)); }

    private static final double MIN_SEPARATION = .07;
    private static final double MIN_ACCENT_SHARE = .02;

    public static SwatchSample measure(int width, int height, IntBinaryOperator argb) {
        return measure(width, height, width, height, argb);
    }

    public static SwatchSample measure(int width, int height, int frameWidth, int frameHeight, IntBinaryOperator argb) {
        return new Histogram().add(width, height, frameWidth, frameHeight, argb, 0xffffff, 1).finish();
    }

    /** Variant probability is independent of source resolution and number of frames. */
    static final class Histogram {
        private final Int2DoubleOpenHashMap counts = new Int2DoubleOpenHashMap();
        private final Int2ObjectOpenHashMap<Tone> tones = new Int2ObjectOpenHashMap<>();
        private double edgeSquares, edgeWeight;
        private long pixels;
        private boolean transparent;

        Histogram add(int width, int height, IntBinaryOperator argb, int tint, double probability) {
            return add(width, height, width, height, argb, tint, probability);
        }

        Histogram add(int width, int height, int frameWidth, int frameHeight,
                      IntBinaryOperator argb, int tint, double probability) {
            if (probability <= 0) return this;
            if (frameWidth <= 0 || frameHeight <= 0 || width % frameWidth != 0 || height % frameHeight != 0)
                throw new IllegalArgumentException("Invalid sprite frame dimensions");
            long area = (long) width * height;
            pixels += area;
            // Accumulate alpha as integers before normalizing to avoid rounding on repeated pixels.
            var weights = counts.isEmpty() ? counts : new Int2DoubleOpenHashMap();
            // The row holds the previous pixel above x and the current pixel left of x.
            // Normalize each variant by its possible pairs, independent of sprite resolution.
            long pairs = 2 * area - area / frameWidth - area / frameHeight;
            double pairWeight = pairs == 0 ? 0 : probability / pairs;
            var row = new Tone[width];
            var opacity = new int[width];
            for (int y = 0; y < height; y++) for (int x = 0; x < width; x++) {
                int pixel = argb.applyAsInt(x, y);
                int alpha = pixel >>> 24;
                if (alpha < 255) transparent = true;
                if (alpha == 0) {
                    opacity[x] = 0;
                    continue;
                }
                int rgb = pixel & 0xffffff;
                if ((tint & 0xffffff) != 0xffffff)
                    rgb = multiply(pixel >> 16, tint >> 16) << 16 | multiply(pixel >> 8, tint >> 8) << 8
                            | multiply(pixel, tint);
                weights.addTo(rgb, alpha);
                var tone = tones.get(rgb);
                if (tone == null) {
                    tone = Tone.of(rgb);
                    tones.put(rgb, tone);
                }
                if (x % frameWidth != 0 && opacity[x - 1] > 0)
                    edge(tone, row[x - 1], pairWeight * Math.min(alpha, opacity[x - 1]));
                if (y % frameHeight != 0 && opacity[x] > 0)
                    edge(tone, row[x], pairWeight * Math.min(alpha, opacity[x]));
                row[x] = tone;
                opacity[x] = alpha;
            }
            for (var entry : weights.int2DoubleEntrySet()) {
                double weight = probability * entry.getDoubleValue() / area;
                if (weights == counts) entry.setValue(weight);
                else counts.addTo(entry.getIntKey(), weight);
            }
            return this;
        }

        private void edge(Tone first, Tone second, double weight) {
            edgeSquares += weight * squared(first, second);
            edgeWeight += weight;
        }

        private static int multiply(int a, int b) { return ((a & 255) * (b & 255) + 127) / 255; }

        SwatchSample finish() {
            double rms = edgeWeight == 0 ? 0 : Math.sqrt(edgeSquares / edgeWeight);
            return analyze(counts, tones, pixels, transparent, rms);
        }
    }

    private static SwatchSample analyze(Int2DoubleOpenHashMap counts, Int2ObjectOpenHashMap<Tone> tones,
                                        long pixels, boolean transparent, double edgeContrast) {
        if (counts.isEmpty()) return new SwatchSample(pixels, 0, 0, List.of(), null, true, transparent);
        var total = new Cluster();
        int[] keys = counts.keySet().toIntArray();
        Arrays.sort(keys);
        var colors = new Tone[keys.length];
        var weights = new double[keys.length];
        double weight = 0, meanL = 0, meanA = 0, meanB = 0, lightness = 0, color = 0;
        for (int i = 0; i < keys.length; i++) {
            Tone t = colors[i] = tones.get(keys[i]);
            double alpha = weights[i] = counts.get(keys[i]);
            total.add(t, alpha);
            // Weighted Welford update keeps color spread independent of brightness.
            double dl = t.l() - meanL, da = t.a() - meanA, db = t.b() - meanB;
            double fraction = alpha / (weight + alpha);
            double scale = weight * fraction;
            lightness += scale * dl * dl;
            color += scale * (da * da + db * db);
            meanL += fraction * dl;
            meanA += fraction * da;
            meanB += fraction * db;
            weight += alpha;
        }
        var mean = new Tone(0, meanL, meanA, meanB);
        var average = total.tone();
        var split = split(colors, weights, mean);
        var parts = split.colors();
        // Test the actual blended color against visible pixels, allowing for texture shading.
        double near = 0;
        if (!parts.isEmpty()) for (int i = 0; i < colors.length; i++) {
            var t = colors[i];
            double dl = .45 * (t.l() - average.l()), da = t.a() - average.a(), db = t.b() - average.b();
            if (dl * dl + da * da + db * db <= .035 * .035) near += weights[i];
        }
        return new SwatchSample(pixels, color / weight, lightness / weight, parts, average,
                parts.isEmpty() || near >= .12 * weight, transparent, split.dominant(), edgeContrast);
    }

    private record Split(List<Tone> colors, boolean dominant) {
        static final Split NONE = new Split(List.of(), false);
    }

    // Deterministic two-means in OKLab. Two substantial colors can coexist even without a two-thirds majority.
    private static Split split(Tone[] colors, double[] weights, Tone mean) {
        if (colors.length < 2) return Split.NONE;
        Tone second = farthest(colors, mean), first = farthest(colors, second);
        var left = new Cluster();
        var right = new Cluster();
        for (int step = 0; step < 50; step++) {
            left.clear();
            right.clear();
            for (int i = 0; i < colors.length; i++) {
                Tone t = colors[i];
                var side = squared(first, t) <= squared(second, t) ? left : right;
                side.add(t, weights[i]);
            }
            if (left.weight == 0 || right.weight == 0) return Split.NONE;
            var a = left.center();
            var b = right.center();
            if (a.equals(first) && b.equals(second)) break;
            first = a;
            second = b;
        }
        // Strong light/dark contrast can clarify two tints. Shading alone is insufficient.
        double tint = Math.hypot(first.a() - second.a(), first.b() - second.b());
        double lightness = .15 * (first.l() - second.l());
        if (tint < .035 || Math.hypot(tint, lightness) < MIN_SEPARATION) return Split.NONE;
        Cluster main = left.weight >= right.weight ? left : right;
        Cluster accent = main == left ? right : left;
        // A tiny speck or a nearly transparent edge should not add a search result.
        double total = main.weight + accent.weight;
        double tolerance = 8 * Math.ulp(total);
        if (accent.weight + tolerance < MIN_ACCENT_SHARE * total) return Split.NONE;
        // A diffuse cluster can average unrelated details into an invented color. Prefer
        // its most common real pixel in that case. For a close split, lead with the
        // more coherent color instead of letting scattered details win by one pixel.
        if (main.weight < 1.25 * accent.weight && main.diffuse() && !accent.diffuse())
            return new Split(List.of(accent.representative(), main.representative()), false);
        return new Split(List.of(main.representative(), accent.representative()), main.weight >= .60 * total);
    }

    private static Tone farthest(Tone[] colors, Tone target) {
        Tone result = colors[0];
        double best = -1;
        for (Tone t : colors) {
            double d = squared(t, target);
            if (d > best) {
                result = t;
                best = d;
            }
        }
        return result;
    }

    private static final class Cluster {
        double weight;
        double l, a, b, red, green, blue, squares, peakWeight;
        Tone peak;

        void clear() {
            weight = squares = peakWeight = 0;
            l = a = b = red = green = blue = 0;
        }

        void add(Tone t, double w) {
            if (w > peakWeight) {
                peakWeight = w;
                peak = t;
            }
            squares += (t.a() * t.a() + t.b() * t.b()) * w;
            weight += w;
            l += t.l() * w;
            a += t.a() * w;
            b += t.b() * w;
            red += Tone.linear(t.rgb() >> 16) * w;
            green += Tone.linear(t.rgb() >> 8) * w;
            blue += Tone.linear(t.rgb()) * w;
        }

        boolean diffuse() {
            double variance = squares / weight - (a * a + b * b) / (weight * weight);
            return variance > .055 * .055;
        }

        Tone representative() { return diffuse() ? peak : tone(); }

        Tone center() { return new Tone(0, l / weight, a / weight, b / weight); }

        Tone tone() {
            return Tone.of(BrushLayout.channel(red / weight) << 16 | BrushLayout.channel(green / weight) << 8
                    | BrushLayout.channel(blue / weight));
        }
    }
}
