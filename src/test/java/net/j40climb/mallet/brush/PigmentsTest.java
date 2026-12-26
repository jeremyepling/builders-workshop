package net.j40climb.mallet.brush;

import java.util.*;
import net.j40climb.mallet.brush.BrushSettings.Shape;
import net.j40climb.mallet.brush.BrushSettings.Tuning;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class PigmentsTest {
    @Test void exactParentsWinAndUnmappedShapesUseOnlyRegisteredParents() {
        var known = Set.of("minecraft:oak_planks", "minecraft:oak", "minecraft:bamboo_mosaic",
                "minecraft:tuff_bricks", "minecraft:cut_copper", "minecraft:purpur_block");
        assertEquals("minecraft:oak_planks", Pigments.colorSource("minecraft:oak_stairs", known::contains));
        assertEquals("minecraft:bamboo_mosaic", Pigments.colorSource("minecraft:bamboo_mosaic_slab", known::contains));
        assertEquals("minecraft:tuff_bricks", Pigments.colorSource("minecraft:tuff_brick_wall", known::contains));
        assertEquals("minecraft:cut_copper", Pigments.colorSource("minecraft:cut_copper_stairs", known::contains));
        assertEquals("minecraft:purpur_block", Pigments.colorSource("minecraft:purpur_slab", known::contains));
        assertEquals("mod:oak_stairs", Pigments.colorSource("mod:oak_stairs", known::contains));
        String rotated = "minecraft:quartz_pillar[axis=x]";
        assertEquals(rotated, Pigments.colorSource(rotated, known::contains));
    }

    @Test void livePickerAcceptsShortRegistryIdsWithoutAServerColorEntry() {
        var faces = new Pigments.Faces() {
            @Override public List<String> materials(boolean creative, Shape filter) { return List.of("mod:tile"); }
            @Override public Pigments.Tone tone(String choice) { return Pigments.Tone.of(0x757575); }
        };
        assertEquals(List.of("mod:tile"),Pigments.suggestions("minecraft:stone",Set.of(),Shape.ALL,
                false,faces));
    }

    @Test void eachVisibleFaceIsRankedByItsOwnColorAndUsesTheSameInventoryItem() {
        String pillar = "minecraft:quartz_pillar", end = pillar + "[axis=z]", edge = pillar + "[axis=x]";
        var faces = new Pigments.Faces() {
            @Override public List<String> variants(String item, String sample) {
                return item.equals(pillar) ? List.of(pillar, end, edge) : List.of(item);
            }
            @Override public Pigments.Tone tone(String choice) {
                return Pigments.Tone.of(choice.equals(end) ? 0xff0000 : choice.equals(edge) ? 0x00ff00 : 0x101010);
            }
        };
        var inventory = Set.of(pillar);

        assertEquals(List.of(edge, end, pillar), Pigments.suggestions(end, inventory, Shape.ALL, true, faces));
        assertEquals(List.of("minecraft:stone"),
                Pigments.suggestions(end, Set.of("minecraft:stone"), Shape.ALL, true, faces));
    }

    @Test void smithingTablesAreEligibleForAutomaticMixes() {
        String table = "minecraft:smithing_table";
        assertTrue(Pigments.paintable(table, false));
        assertFalse(Pigments.supports(table, true));
        assertEquals(List.of(table), Pigments.suggestions("minecraft:stone", Set.of(table), Shape.ALL, false));
        assertEquals(List.of("minecraft:stone", table), Pigments.mix("minecraft:stone", Set.of(table)));
    }

    @Test void everyCreativeSampleHasFiveDistinctAutomaticColors() {
        for (String sample : Pigments.catalog(true)) {
            var choices = Pigments.suggestions(sample, Set.of(), Shape.ALL, true);
            assertEquals(choices.size(), new HashSet<>(choices).size(), sample);
            assertTrue(choices.contains(sample), sample);
            var mix = Pigments.mix(sample, Set.of(), true);
            assertEquals(sample, mix.getFirst());
            assertEquals(5, mix.size(), sample);
            assertEquals(5, mix.stream().map(Pigments::rgb).distinct().count(), sample);
            assertTrue(Pigments.catalog(true, Shape.ALL).containsAll(mix), sample);
        }
    }

    @Test void pickerRespectsStockAndShape() {
        String red = "minecraft:red_wool", oak = "minecraft:oak_planks", blue = "minecraft:blue_wool";
        String clay = "minecraft:red_terracotta", concrete = "minecraft:red_concrete";
        var stock = Set.of(red, oak, blue, clay, concrete, "minecraft:oak_stairs", "minecraft:diamond_block");
        var all = Pigments.suggestions(red, stock, Shape.ALL, true);
        assertEquals(stock, Set.copyOf(all));
        assertEquals(all, Pigments.suggestions(red, stock, Shape.ALL, false));
        assertEquals(List.of("minecraft:oak_stairs"),
                Pigments.suggestions(oak, stock, Shape.STAIRS, true));
        assertEquals(Pigments.mix("minecraft:oak_log", Set.of(), true),
                Pigments.mix("minecraft:oak_log[axis=z]", Set.of(), true));
    }

    @Test void browserOrdersAllFacesFromLightToDark() {
        String red = "minecraft:red_concrete";
        var all = Pigments.suggestions(red, Set.of(), Shape.ALL, true);
        assertEquals(Pigments.catalog(true, Shape.ALL).stream()
                .sorted(Comparator.comparingDouble(Pigments::lightness).reversed()).toList(), all);
    }

    @Test void browserRanksByVisibleColorRegardlessOfBlockName() {
        var stock = Set.of("minecraft:cobblestone", "minecraft:andesite");
        var faces = new Pigments.Faces() {
            @Override public Pigments.Tone tone(String id) {
                double light = switch (id) {
                    case "minecraft:cobblestone" -> .501;
                    case "minecraft:andesite" -> .51;
                    default -> .5;
                };
                return new Pigments.Tone(0, light, 0, 0);
            }
        };
        assertEquals(List.of("minecraft:andesite", "minecraft:cobblestone"),
                Pigments.suggestions("minecraft:stone", stock, Shape.FULL, false, faces));
    }

    @Test void curatedColorReferencesKeepTheirExistingSwatchOrder() {
        for (String id : List.of("minecraft:amethyst_block", "minecraft:purpur_block", "minecraft:tuff_bricks")) {
            assertTrue(Pigments.catalog(true).contains(id));
            assertFalse(Pigments.catalog(false).contains(id));
            assertFalse(Pigments.supports(id));
        }
        for (String id : List.of("minecraft:gravel", "minecraft:chest", "minecraft:diamond_ore", "minecraft:bedrock"))
            assertFalse(Pigments.supports(id, true));
        assertEquals(Pigments.mix("minecraft:stone_brick_stairs", Set.of(), true),
                Pigments.mix("minecraft:stone_brick_stairs[facing=east]", Set.of(), true));
    }

    @Test void curatedShapeReferencesUseExactItems() {
        var all = Pigments.catalog(false, Shape.ALL);
        for (String path : List.of("oak_log", "stripped_birch_wood", "crimson_stem", "warped_hyphae",
                "mangrove_leaves", "flowering_azalea_leaves", "oak_fence", "stone_brick_wall",
                "spruce_stairs", "smooth_stone_slab")) {
            String id = "minecraft:" + path;
            assertTrue(Pigments.paintable(id, false), id);
            assertTrue(all.contains(id));
            assertFalse(Pigments.supports(id));
            assertTrue(Pigments.catalog(false, Pigments.shape(id)).contains(id));
        }
        assertTrue(Pigments.paintable("minecraft:diamond_block", false));
        for (String path : List.of("oak_fence_gate", "fake_leaves", "oak_slab[type=double]", "oak_wall",
                "stone_fence", "cracked_stone_brick_wall", "gold_block_stairs")) {
            assertFalse(Pigments.paintable("minecraft:" + path, true));
        }
    }

    @Test void leavesShareTheFullBlockPaletteInBothDirections() {
        String leaves = "minecraft:oak_leaves", stone = "minecraft:stone";
        var stock = Set.of(leaves, stone, "minecraft:oak_slab");
        for (var anchor : List.of(leaves, stone)) {
            assertEquals(Set.of(leaves, stone), Set.copyOf(Pigments.suggestions(anchor, stock, Shape.FULL, true)));
            assertEquals(Set.of(leaves, stone), Set.copyOf(Pigments.mix(anchor, stock)));
        }
    }

    @Test void sampledTextureMixAndStockRespectTheExactShape() {
        for (Shape shape : Shape.values()) {
            if (shape == Shape.ALL || shape == Shape.FULL) continue;
            for (String id : Pigments.catalog(false, shape)) {
                var mix = Pigments.mix(id, Set.of());
                assertEquals(id, mix.getFirst());
                assertEquals(5, new HashSet<>(mix).size(), id);
                assertTrue(mix.stream().allMatch(swatch -> Pigments.paletteShape(swatch) == Pigments.paletteShape(id)));
            }
        }
        assertEquals(List.of("minecraft:oak_fence", "minecraft:spruce_fence"),
                Pigments.mix("minecraft:oak_fence[north=true]",
                        Set.of("minecraft:spruce_fence", "minecraft:oak_planks")));
        assertEquals(List.of("minecraft:oak_log", "minecraft:brown_wool"),
                Pigments.mix("minecraft:oak_log[axis=z]", Set.of("minecraft:brown_wool")));
        assertEquals(List.of("minecraft:brown_wool", "minecraft:oak_log"),
                Pigments.mix("minecraft:brown_wool", Set.of("minecraft:oak_log")));
    }

    @Test void remixUsesFiveColorsAndKeepsPatternAndSeed() {
        var sample = List.of("minecraft:amethyst_block");
        var treatment = new BrushSettings("weather", "runoff", sample, true, 60, 4, 5, 8792, Tuning.DEFAULT);
        var remixed = treatment.resample(true);
        assertEquals(sample.getFirst(), remixed.mix().getFirst());
        assertEquals(5, remixed.mix().size());
        assertEquals(treatment.withColors(remixed.mix()), remixed);
        assertEquals(remixed, remixed.resample(true));
    }

    @Test void everySurvivalMaterialCanAnchorFiveDistinctColors() {
        for (String sample : Pigments.catalog()) {
            var mix = Pigments.mix(sample, Set.of());
            assertEquals(sample, mix.getFirst());
            assertEquals(5, mix.size(), sample);
            assertEquals(5, mix.stream().map(Pigments::rgb).distinct().count(), sample);
        }
    }

    @Test void rangeAndVariationChangeAutomaticPalettesIndependently() {
        String base = "minecraft:stone";
        var quiet = Pigments.mix(base, Set.of(), true, new Tuning(70,0,0,false), false);
        var wide = Pigments.mix(base, Set.of(), true, new Tuning(70,2,0,false), false);
        var varied = Pigments.mix(base, Set.of(), true, new Tuning(70,0,2,false), false);
        assertTrue(span(wide) > span(quiet) + .1);
        assertNotEquals(quiet, varied);
        assertEquals(base, varied.getFirst());
    }

    private static double span(List<String> mix) {
        var levels = mix.stream().mapToDouble(Pigments::lightness).summaryStatistics();
        return levels.getMax() - levels.getMin();
    }

    @Test void automaticGradientKeepsAnchorAndEvenLightnessStepsNearBothLimits() {
        for (String sample : List.of("minecraft:stone", "minecraft:white_wool", "minecraft:black_wool")) {
            var mix = Pigments.mix(sample, Set.of(), true, Tuning.DEFAULT, true);
            assertEquals(sample, mix.getFirst());
            var ramp = Pigments.orderedGradient(BrushSettings.defaults("gradient", mix, 11));
            assertEquals(5, ramp.size());
            for (int i = 1; i < ramp.size(); i++)
                assertEquals(.08, Pigments.lightness(ramp.get(i)) - Pigments.lightness(ramp.get(i-1)), .045, sample);
        }
    }

    @Test void variantsUseMeasuredLightnessAndUnsupportedItemsCannotAnchorAMix() {
        String brick = "minecraft:stone_bricks";
        assertTrue(Pigments.mix("minecraft:air", Set.of()).isEmpty());
        assertEquals(Pigments.rgb(brick), Pigments.rgb("minecraft:stone_brick_stairs[facing=east]"));
        assertFalse(Pigments.supports("minecraft:air"));
    }
}
