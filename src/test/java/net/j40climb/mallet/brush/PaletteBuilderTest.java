package net.j40climb.mallet.brush;

import java.util.*;
import static net.j40climb.mallet.brush.PaletteBuilder.Scheme;
import org.junit.jupiter.api.Test;
import static net.j40climb.mallet.brush.PaletteBuilder.generate;
import static org.junit.jupiter.api.Assertions.*;

class PaletteBuilderTest {
    private static final String START = "minecraft:calcite", END = "minecraft:tuff";

    @Test void blendKeepsRelatedColorsAndExplicitPinsWithLimitedStock() {
        String anchor = "minecraft:stone";
        var start = Pigments.CATALOG_FACES.tone(anchor);
        var choices = generate(anchor, END, 7, 1, Map.of(), Set.of(), true, 1, 1,
                Pigments.CATALOG_FACES, Scheme.BLEND);
        assertEquals(anchor, choices.getFirst());
        assertEquals(7, Set.copyOf(choices).size());
        for (String id : choices) {
            var tone = Pigments.CATALOG_FACES.tone(id);
            assertTrue(Math.abs(start.l() - tone.l()) <= .15);
            assertTrue(Math.hypot(start.a() - tone.a(), start.b() - tone.b()) <= .045);
        }
        var pinned = generate(anchor, null, 7, 2, Map.of(2, START), Set.of(anchor), false,
                1, 1, Pigments.CATALOG_FACES, Scheme.BLEND);
        assertEquals(START, pinned.get(2));
        assertEquals(Set.of(START, anchor), Set.copyOf(pinned));
    }

    @Test void widerAutomaticChoicesStayRelatedAndKeepTheClosestFirst() {
        var colors = Map.of(
                "gray", new Pigments.Tone(1, .5, 0, 0),
                "near", new Pigments.Tone(2, .51, 0, 0),
                "warm", new Pigments.Tone(3, .64, .03, .02),
                "dark", new Pigments.Tone(4, .34, 0, 0),
                "red", new Pigments.Tone(5, .5, .14, 0),
                "rose", new Pigments.Tone(6, .68, .12, -.09),
                "purple", new Pigments.Tone(7, .5, .1, -.11));
        var faces = new Pigments.Faces() {
            @Override public List<String> materials(boolean creative, BrushSettings.Shape shape) {
                return List.copyOf(colors.keySet());
            }
            @Override public Pigments.Tone tone(String id) { return colors.get(id); }
        };
        assertEquals(List.of("gray","near","warm"), PaletteBuilder.blend("gray", Map.of(), Set.of(), true, faces).roll(5, 0));
        assertEquals(List.of("red","rose"), PaletteBuilder.blend("red", Map.of(), Set.of(), true, faces).roll(5, 0));
    }

    @Test void tonalRampIsReversibleAndCanBeRerolled() {
        for (boolean creative : List.of(false, true)) {
            var expected = generate(START, END, 7, 0, Map.of(), Set.of(), creative);
            assertEquals(7, expected.stream().map(Pigments::rgb).distinct().count());
            assertEquals(START, expected.getFirst());
            assertEquals(END, expected.getLast());
            assertEquals(expected.reversed(), generate(END, START, 7, 0, Map.of(), Set.of(), creative));
            var variation = generate(START, END, 7, 1, Map.of(), Set.of(), creative);
            assertNotEquals(expected, variation);
            assertEquals(variation, generate(START, END, 7, 1, Map.of(), Set.of(), creative));
        }
    }

    @Test void coloredRampsSpendEveryAvailableSlotOnADistinctShade() {
        String first = "minecraft:light_blue_concrete", last = "minecraft:dark_prismarine";
        for (int steps = 2; steps <= 9; steps++) {
            var ramp = generate(first, last, steps, 0, Map.of(), Set.of(), true);
            assertEquals(first, ramp.getFirst());
            assertEquals(last, ramp.getLast());
            assertEquals(steps, ramp.size());
            assertEquals(steps, ramp.stream().map(Pigments::rgb).distinct().count());
        }
        assertThrows(IllegalArgumentException.class, () -> generate(first, last, 1, 0, Map.of(), Set.of(), true));
        assertThrows(IllegalArgumentException.class, () -> generate(first, last, 10, 0, Map.of(), Set.of(), true));
    }

    @Test void lockedSwatchesKeepTheirExactOrientationAndConstrainBothSides() {
        String pillar = "minecraft:quartz_pillar[axis=z]", middle = "minecraft:basalt[axis=x]";
        var locks = Map.of(3, middle, 6, START);
        for (int seed : List.of(0, 1, 2)) {
            var ramp = generate(pillar, null, 7, seed, locks, Set.of(), true);
            assertEquals(pillar, ramp.getFirst());
            assertEquals(middle, ramp.get(3));
            assertEquals(START, ramp.getLast());
            assertTrue(Pigments.lightness(ramp.get(1)) > Pigments.lightness(ramp.get(2)));
            assertTrue(Pigments.lightness(ramp.get(4)) < Pigments.lightness(ramp.get(5)));
        }
    }

    @Test void stockLimitsOnlySuggestedMaterialsAndShortagesKeepLocksInPlace() {
        var stock = Set.of("minecraft:stone", "minecraft:diamond_block", "minecraft:smithing_table");
        var ramp = generate(START, END, 7, 0, Map.of(3, "minecraft:diorite"), stock, false);
        assertEquals("minecraft:diorite", ramp.get(3));
        assertEquals(Set.of(START, END, "minecraft:diorite", "minecraft:stone", "minecraft:diamond_block", "minecraft:smithing_table"), Set.copyOf(ramp));
        assertEquals(ramp, generate(START, END, 7, 0, Map.of(3, "minecraft:diorite"), stock, true));
        var stairs = generate("minecraft:oak_stairs", null, 9, 0, Map.of(), Set.of(), false);
        assertTrue(stairs.stream().allMatch(id -> Pigments.shape(id) == BrushSettings.Shape.STAIRS));
    }

    @Test void measuredFacesOverrideCatalogColorsForEveryCandidate() {
        String tile = "mod:tile", end = "minecraft:quartz_pillar[axis=x]";
        var faces = new Pigments.Faces() {
            @Override public Pigments.Tone tone(String id) {
                if (id.equals(tile)) return Pigments.Tone.of(Pigments.rgb(START));
                if (id.equals(end)) return Pigments.Tone.of(Pigments.rgb(END));
                if (id.equals(START)) return Pigments.Tone.of(0x123456);
                return Pigments.Faces.super.tone(id);
            }
        };
        assertEquals(Pigments.lightness(START), PaletteBuilder.lightness(tile, faces));
        assertEquals(Pigments.lightness(END), PaletteBuilder.lightness(end, faces));
        assertEquals(Pigments.Tone.of(0x123456).l(), PaletteBuilder.lightness(START, faces));
        var fallback = generate(tile, end, 7, 0, Map.of(), Set.of(), true, 1, 1, faces, Scheme.GRADIENT);
        var reference = generate(tile, END, 7, 0, Map.of(), Set.of(), true, 1, 1, faces, Scheme.GRADIENT);
        assertEquals(reference.subList(1, 6), fallback.subList(1, 6));
        assertEquals(tile, fallback.getFirst());
        assertEquals(end, fallback.getLast());
    }

    @Test void automaticEndUsesRangeAndColorShiftChangesIntermediateChoices() {
        var narrow = generate(START, null, 7, 0, Map.of(), Set.of(), true, 0, 1, Pigments.CATALOG_FACES, Scheme.GRADIENT);
        var wide = generate(START, null, 7, 0, Map.of(), Set.of(), true, 2, 1, Pigments.CATALOG_FACES, Scheme.GRADIENT);
        assertTrue(Pigments.lightness(narrow.getLast()) > Pigments.lightness(wide.getLast()) + .15);
        var base = generate(START, END, 7, 0, Map.of(), Set.of(), true);
        assertNotEquals(base, generate(START, END, 7, 0, Map.of(), Set.of(), true, 1, 2, Pigments.CATALOG_FACES, Scheme.GRADIENT));
    }

    @Test void fastDarkeningPreservesBothEndsAndWorksInReverse() {
        var faces = Pigments.CATALOG_FACES;
        String light = "minecraft:white_concrete", dark = "minecraft:black_concrete";
        var smooth = generate(light, dark, 7, 0, Map.of(), Set.of(), true, 1, 1, faces, Scheme.GRADIENT);
        var fast = generate(light, dark, 7, 0, Map.of(), Set.of(), true, 1, 1, faces, Scheme.GRADIENT,
                PaletteBuilder.Style.TONAL, PaletteBuilder.Curve.FAST);
        assertEquals(light, fast.getFirst());
        assertEquals(dark, fast.getLast());
        assertTrue(Pigments.lightness(fast.get(3)) + .10 < Pigments.lightness(smooth.get(3)));
        var stone = generate("minecraft:smooth_stone", "minecraft:deepslate", 7, 0, Map.of(), Set.of(), true,
                1, 1, faces, Scheme.GRADIENT, PaletteBuilder.Style.TONAL, PaletteBuilder.Curve.FAST);
        for (int i = 1; i < stone.size(); i++)
            assertTrue(Pigments.lightness(stone.get(i - 1)) >= Pigments.lightness(stone.get(i)), stone.toString());
        assertEquals(fast.reversed(), generate(dark, light, 7, 0, Map.of(), Set.of(), true, 1, 1, faces,
                Scheme.GRADIENT, PaletteBuilder.Style.TONAL, PaletteBuilder.Curve.FAST));
    }

    @Test void liveBlendUsesTextureAndArtisticAccentsWithoutIgnoringStock() {
        var faces = new Pigments.Faces() {
            @Override public List<String> materials(boolean creative, BrushSettings.Shape shape) {
                return List.of("base", "near", "closer", "grain", "moss");
            }
            @Override public Pigments.Tone tone(String id) {
                return switch (id) {
                    case "near" -> new Pigments.Tone(1, .51, 0, 0);
                    case "closer" -> new Pigments.Tone(2, .505, 0, 0);
                    case "grain" -> new Pigments.Tone(3, .55, 0, 0);
                    case "moss" -> new Pigments.Tone(4, .51, -.08, .05);
                    default -> new Pigments.Tone(5, .5, 0, 0);
                };
            }
            @Override public double contrast(String id) { return id.equals("grain") ? 1 : 0; }
        };
        var tonal = PaletteBuilder.blend("base", Map.of(), Set.of(), true, faces);
        assertEquals(List.of("base", "closer", "near"), tonal.roll(3, 0));
        assertFalse(tonal.roll(5, 0).contains("moss"));
        var texture = PaletteBuilder.blend("base", Map.of(), Set.of(), true, faces, PaletteBuilder.Style.TEXTURE);
        assertEquals(List.of("base", "closer", "grain"), texture.roll(3, 0));
        var art = PaletteBuilder.blend("base", Map.of(), Set.of("near", "moss"), false, faces, PaletteBuilder.Style.ARTISTIC);
        assertEquals(List.of("base", "near", "moss"), art.roll(5, 0));
    }

    @Test void shuffleCanReachEveryBlockWithTheSameColorWithoutRepeatingTheShade() {
        var faces = new Pigments.Faces() {
            @Override public List<String> materials(boolean creative, BrushSettings.Shape shape) {
                return List.of("base", "copper", "waxed_copper");
            }
            @Override public Pigments.Tone tone(String id) {
                return Pigments.Tone.of(id.equals("base") ? 0x888888 : 0x898989);
            }
        };
        for (var style : PaletteBuilder.Style.values()) {
            var blend = PaletteBuilder.blend("base", Map.of(), Set.of(), true, faces, style);
            var seen = new HashSet<String>();
            for (int seed = 1; seed <= 24; seed++) {
                var row = blend.roll(5, seed);
                assertEquals(2, row.size());
                assertEquals(row, blend.roll(5, seed));
                seen.add(row.getLast());
            }
            assertEquals(Set.of("copper", "waxed_copper"), seen);
            var pinned = PaletteBuilder.blend("base", Map.of(1, "waxed_copper"), Set.of(), true, faces, style);
            assertEquals(List.of("base", "waxed_copper"), pinned.roll(5, 1));
        }
    }

    @Test void equallyRankedFacesCanBothAppearInGradients() {
        var faces = new Pigments.Faces() {
            @Override public List<String> materials(boolean creative, BrushSettings.Shape shape) {
                return List.of("first", "second");
            }
            @Override public Pigments.Tone tone(String id) {
                return Pigments.Tone.of(id.equals(START) ? 0xeeeeee : id.equals(END) ? 0x111111 : 0x888888);
            }
        };
        for (var style : PaletteBuilder.Style.values()) {
            var gradients = new HashSet<String>();
            for (int seed = 1; seed <= 32; seed++) {
                gradients.add(generate(START, END, 3, seed, Map.of(), Set.of(), true, 1, 1,
                        faces, Scheme.GRADIENT, style, PaletteBuilder.Curve.SMOOTH).get(1));
            }
            assertEquals(Set.of("first", "second"), gradients);
        }
    }

    @Test void theClosestVisibleColorWinsRegardlessOfMaterialName() {
        for (String path : List.of("stripped_oak_log", "stripped_oak_wood", "gravel", "smithing_table",
                "bookshelf", "fletching_table", "white_glazed_terracotta", "dead_brain_coral_block", "diorite")) {
            String exact = "minecraft:" + path;
            var faces = new Pigments.Faces() {
                @Override public List<String> materials(boolean creative, BrushSettings.Shape shape) {
                    return List.of("minecraft:stone", exact);
                }
                @Override public Pigments.Tone tone(String id) {
                    if (id.equals(START)) return new Pigments.Tone(1, .8, 0, 0);
                    if (id.equals(END)) return new Pigments.Tone(2, .2, 0, 0);
                    if (id.equals(exact)) return new Pigments.Tone(3, .5, 0, 0);
                    return new Pigments.Tone(4, .51, 0, 0);
                }
            };
            assertEquals(exact, generate(START, END, 3, 0, Map.of(), Set.of(), true, 1, 0,
                    faces, Scheme.GRADIENT).get(1));
        }
        String log = "minecraft:stripped_oak_log", wood = "minecraft:stripped_oak_wood";
        assertEquals(Set.of(log, wood), Set.copyOf(PaletteBuilder.neighbors(START, Set.of(log, wood),
                true, Pigments.CATALOG_FACES)));
    }
}
