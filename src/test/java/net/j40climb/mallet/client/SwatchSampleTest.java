package net.j40climb.mallet.client;

import java.util.List;
import net.j40climb.mallet.brush.Pigments.Tone;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class SwatchSampleTest {
    @Test void readsEveryPixelOnceIncludingAnOutlierBeyondTheFirstFrame() {
        int width = 128, height = 256;
        boolean[] seen = new boolean[width * height];
        var sample = SwatchSample.measure(width, height, (x, y) -> {
            int index = y * width + x;
            assertFalse(seen[index]);
            seen[index] = true;
            // A 32 by 32 grid would miss this pixel in both dimensions.
            return x == 1 && y == height - 1 ? 0xffff0000 : 0xff000000;
        });
        for (boolean read : seen) assertTrue(read);
        assertEquals(seen.length, sample.pixelCount());
        assertTrue(sample.components().isEmpty(), "One outlier contributes to variance without creating an accent");
        var red = Tone.of(0xff0000);
        double fraction = 1.0 / seen.length;
        double factor = fraction * (1 - fraction);
        assertEquals(factor * (red.a() * red.a() + red.b() * red.b()), sample.colorVariance(), 1e-15);
        assertEquals(factor * red.l() * red.l(), sample.lightnessVariance(), 1e-15);
    }

    @Test void neighborContrastDistinguishesEqualHistogramsAndIsRotationInvariant() {
        var split = SwatchSample.measure(4, 4, (x,y) -> x < 2 ? 0xff000000 : 0xffffffff);
        var rotated = SwatchSample.measure(4, 4, (x,y) -> y < 2 ? 0xff000000 : 0xffffffff);
        var checker = SwatchSample.measure(4, 4, (x,y) -> (x + y) % 2 == 0 ? 0xff000000 : 0xffffffff);
        assertEquals(split.average(), checker.average());
        assertEquals(split.lightnessVariance(), checker.lightnessVariance());
        assertEquals(split.edgeContrast(), rotated.edgeContrast(), 1e-12);
        assertEquals(checker.edgeContrast() / Math.sqrt(6), split.edgeContrast(), 1e-12);
        assertEquals(1, checker.edgeContrast(), 1e-6);
        // An equal-lightness hue change is still a visible edge.
        var hues = SwatchSample.measure(2, 1, (x,y) -> x == 0 ? 0xffff0000 : 0xff00a600);
        assertTrue(hues.edgeContrast() > .3);
    }

    @Test void neighborContrastSkipsAnimationSeamsAndUnseenPixels() {
        var frames = SwatchSample.measure(8, 6, 4, 3,
                (x,y) -> (x / 4 + y / 3) % 2 == 0 ? 0xff000000 : 0xffffffff);
        assertEquals(0, frames.edgeContrast());
        assertEquals(48, frames.pixelCount());
        var gap = SwatchSample.measure(3, 1, (x,y) -> new int[]{0xff000000, 0x00ff0000, 0xffffffff}[x]);
        assertEquals(0, gap.edgeContrast());
        var partial = SwatchSample.measure(3, 1, (x,y) -> new int[]{0x55ffffff, 0xff000000, 0xff000000}[x]);
        assertEquals(.5, partial.edgeContrast(), 1e-6);
        assertEquals(0, SwatchSample.measure(1, 1, (x,y) -> 0xff666666).edgeContrast());
    }

    @Test void neighborContrastUsesTintAndVariantProbabilityRegardlessOfResolution() {
        var blended = new SwatchSample.Histogram()
                .add(2, 1, (x,y) -> x == 0 ? 0xff000000 : 0xffffffff, 0x00ff00, .25)
                .add(32, 32, (x,y) -> 0xff000000, 0xffffff, .75).finish();
        var green = SwatchSample.measure(1, 2, (x,y) -> y == 0 ? 0xff000000 : 0xff00ff00);
        assertEquals(.5 * green.edgeContrast(), blended.edgeContrast(), 1e-12);
    }

    @Test void flatColorsAndUnseenPixelsHaveNoVariation() {
        assertEquals(new SwatchSample(256, 0, 0, List.of(), Tone.of(0x428c72)), SwatchSample.measure(16, 16, (x, y) -> 0xff428c72));
        assertEquals(new SwatchSample(2, 0, 0, List.of(), Tone.of(0x00ff00), true, true), SwatchSample.measure(2, 1, (x, y) -> x == 0 ? 0xff00ff00 : 0x00ff0000));
        assertEquals(new SwatchSample(2, 0, 0, List.of(), null, true, true), SwatchSample.measure(2, 1, (x, y) -> 0x00ffffff));
    }

    @Test void tintAndVariantWeightsApplyToAllMeasurementsAcrossFramesAndResolutions() {
        var blended = new SwatchSample.Histogram()
                .add(1, 1, (x,y) -> 0xffffffff, 0x652929, .75)
                .add(128, 256, (x,y) -> 0xfffbdb66, 0xffffff, .25).finish();
        var expected = SwatchSample.measure(4, 1, (x,y) -> x == 0 ? 0xfffbdb66 : 0xff652929);
        assertEquals(expected.average(), blended.average());
        assertEquals(expected.components(), blended.components());
        assertEquals(expected.contrast(), blended.contrast(), 1e-12);
        assertEquals(expected.colorVariance(), blended.colorVariance(), 1e-12);
        assertEquals(1 + 128 * 256, blended.pixelCount());
        var frames = SwatchSample.measure(64, 128, (x,y) -> y < 64 ? 0xff000000 : 0xffffffff);
        assertEquals(0xbcbcbc, frames.average().rgb());
        assertEquals(1, frames.contrast());
    }

    @Test void contrastIsUncappedAndPartialOpacityWeightsEachPixel() {
        var sample = SwatchSample.measure(2, 1, (x, y) -> x == 0 ? 0xff000000 : 0x55ffffff);
        double white = Tone.of(0xffffff).l();
        assertEquals(white * white * .75 * .25, sample.lightnessVariance(), 1e-14);
        assertEquals(0, sample.colorVariance(), 1e-14);
        var opaque = SwatchSample.measure(2, 1, (x, y) -> x == 0 ? 0xff000000 : 0xffffffff);
        assertTrue(opaque.lightnessVariance() > sample.lightnessVariance());
    }

    @Test void differentHuesCanVaryAtNearlyConstantLightness() {
        var sample = SwatchSample.measure(2, 1, (x, y) -> x == 0 ? 0xffff0000 : 0xff00a600);
        assertTrue(sample.colorVariance() > .03);
        assertTrue(sample.lightnessVariance() < .00001);
    }

    @Test void includesExactlyTwoPercentAccentEvenWithNonBinaryFrameWeights() {
        var boundary = SwatchSample.measure(10, 10, (x, y) -> y == 0 && x < 2 ? 0xfffbdb66 : 0xff652929);
        var below = SwatchSample.measure(10, 10, (x, y) -> y == 0 && x < 2 ? 0xfefbdb66 : 0xff652929);
        assertEquals(2, boundary.components().size());
        assertTrue(below.components().isEmpty());
    }

    @Test void clearMainColorAndAccentAreIndependentOfPixelOrder() {
        int red = 0xff652929, gold = 0xfffbdb66;
        var a = SwatchSample.measure(3, 1, (x, y) -> x == 0 ? gold : red);
        var b = SwatchSample.measure(3, 1, (x, y) -> x == 2 ? gold : red);
        assertEquals(a, b);
        assertEquals(List.of(Tone.of(red & 0xffffff), Tone.of(gold & 0xffffff)), a.components());
        var equal = SwatchSample.measure(2, 1, (x, y) -> x == 0 ? gold : red);
        assertEquals(2, equal.components().size());
        assertFalse(equal.visibleAverage());
        assertFalse(a.visibleAverage());
        assertTrue(SwatchSample.measure(3, 1, (x, y) -> x == 0 ? 0xffffffff : 0xff111111).components().isEmpty());
        assertTrue(SwatchSample.measure(2, 1, (x, y) -> x == 0 ? 0x01fbdb66 : red).components().isEmpty());
        assertEquals(a.components(), SwatchSample.measure(2, 1, (x, y) ->
                x == 0 ? 0x55fbdb66 : red).components());
    }

    @Test void lightnessHelpsSeparateDistinctTintsButNotOrdinaryShading() {
        var sample = SwatchSample.measure(16, 16, (x, y) -> y * 16 + x < 207 ? 0xff652d2b : 0xffc4ada1);
        assertTrue(sample.dominant());
        assertEquals(0x652d2b, sample.components().getFirst().rgb());
        assertTrue(SwatchSample.measure(2, 1, (x, y) -> x == 0 ? 0xff333333 : 0xffeeeeee).components().isEmpty());
        assertFalse(SwatchSample.measure(10, 1, (x, y) -> x < 5 ? 0xffaa2222 : 0xff22aa22).dominant());
        assertTrue(SwatchSample.measure(10, 1, (x, y) -> x < 6 ? 0xffaa2222 : 0xff22aa22).dominant());
    }
}
