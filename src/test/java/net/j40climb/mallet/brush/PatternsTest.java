package net.j40climb.mallet.brush;

import java.util.*;
import java.util.function.Predicate;
import net.j40climb.mallet.brush.BrushSettings.Tuning;
import org.junit.jupiter.api.Test;
import static net.j40climb.mallet.edit.Plan.*;
import static org.junit.jupiter.api.Assertions.*;

class PatternsTest {
    private static final String BASE = "minecraft:stone_bricks";
    private static final String DARK = "minecraft:deepslate_tiles";
    private static final String LIGHT = "minecraft:diorite";
    private static final List<String> MIX = List.of(BASE, LIGHT, DARK);
    private static final Point UP = new Point(0,1,0);

    private static LinkedHashMap<Point,Cell> wall(int width, int height) {
        var cells = new LinkedHashMap<Point,Cell>();
        var piece = Piece.create(Role.WALL);
        for (int x = 0; x < width; x++) for (int y = 0; y < height; y++) {
            cells.put(new Point(x - width / 2, y, 0), new Cell(BASE, piece));
        }
        return cells;
    }

    private static BrushSettings settings(String pattern, List<String> mix, int intensity, boolean darker, long seed) {
        return new BrushSettings("texture", pattern, mix, darker, intensity, 4, 3, seed);
    }

    private static Map<Point,String> paint(Map<Point,Cell> cells, BrushSettings s) {
        return Patterns.paint(cells, Map.of(), s, p -> false);
    }

    private static BrushSettings smooth(String pattern, long seed) {
        return new BrushSettings("texture", pattern, MIX, false, 100, 3, 4, seed,
                new Tuning(70, 1, 1, true, true, true));
    }

    @Test void smoothPatchesVaryCountAndPositionWithoutChangingOnRepaintOrReordering() {
        var cells = wall(31, 17);
        var counts = new HashSet<Long>();
        var layouts = new HashSet<Map<Point, String>>();
        for (long seed = 0; seed < 32; seed++) {
            var shape = new SmoothLayout(cells.keySet(), seed, true, 70);
            long count = cells.keySet().stream().filter(p -> shape.position(p) == 0).count();
            assertTrue(count >= 1 && count <= 4);
            counts.add(count);
            var style = smooth("patches", seed);
            var painted = paint(cells, style);
            assertEquals(painted, paint(cells.reversed(), style));
            var replaced = paint(cells, style.withColors(List.of("minecraft:brick_block", DARK, LIGHT)));
            painted.forEach((p, id) -> assertEquals(style.mix().indexOf(id),
                    List.of("minecraft:brick_block", DARK, LIGHT).indexOf(replaced.get(p))));
            layouts.add(painted);
        }
        assertEquals(Set.of(1L, 2L, 3L, 4L), counts);
        assertTrue(layouts.size() > 28);
    }

    @Test void smoothGradientAndWeatherUseTheChosenOrderAndHaveNoDither() {
        var cells = wall(25, 13);
        var colors = List.of(DARK, BASE, LIGHT);
        for (String pattern : List.of("vertical", "ground", "shadow", "runoff")) {
            var style = smooth(pattern, 4).withColors(colors);
            var next = smooth(pattern, 33).withColors(colors);
            Predicate<Point> overhang = p -> p.y() == 13 && p.z() == -1;
            var painted = Patterns.paint(cells, Map.of(), style, overhang);
            assertEquals(painted, Patterns.paint(cells, Map.of(), next, overhang));
            for (var p : cells.keySet()) assertEquals(painted.get(new Point(0, p.y(), 0)), painted.get(p));
            int y = pattern.equals("ground") ? 0 : pattern.equals("vertical") ? 0 : 12;
            assertEquals(LIGHT, painted.get(new Point(0, y, 0)), pattern);
        }
    }

    @Test void legacyPatchesIgnoreRetiredIntensityAndDarkerFlags() {
        var cells = wall(24, 24);
        var low = paint(cells, settings("patches", MIX, 35, false, 17));
        var high = paint(cells.reversed(), settings("patches", MIX, 70, false, 17));
        var legacy = paint(cells, settings("patches", MIX, 35, true, 17));
        assertEquals(Set.of(LIGHT, DARK), new HashSet<>(low.values()));
        assertEquals(low, legacy);
        assertEquals(low, paint(cells.reversed(), settings("patches", List.of(BASE, DARK, LIGHT), 35, false, 17)));
        assertNotEquals(low, paint(cells, settings("patches", MIX, 35, false, 18)));
        assertEquals(low, high);
        assertEquals(low, paint(cells, settings("patches", MIX, 0, false, 17)));
    }

    private static BrushSettings tuned(String pattern, int intensity, int weight, boolean reverse) {
        boolean solid = pattern.equals("flat");
        return new BrushSettings(solid ? "paint" : "texture", solid ? "patches" : pattern, MIX, false,
                intensity, 3, 4, 29, new Tuning(weight, 1, 1, reverse));
    }

    @Test void organicPatchesGiveTheAnchorMostOfTheWallAndKeepTheirPlacementWhenExtending() {
        var cells = wall(128, 96);
        var style = tuned("patches", 100, 70, false);
        var painted = paint(cells, style);
        var shares = List.of(.7, .2, .1);
        for (int i = 0; i < MIX.size(); i++)
            assertEquals(shares.get(i), Collections.frequency(painted.values(), MIX.get(i)) / (double) cells.size(), .04);
        var smaller = paint(wall(30, 25), style);
        smaller.forEach((p,color) -> assertEquals(color, painted.get(p)));
        assertTrue(transitions(painted) < transitions(paint(cells, tuned("random",100,70,false))) / 2);
    }

    @Test void everyColorPatternCoversTheSelectionEvenWithOldPartialIntensity() {
        var cells = wall(32, 32);
        String before = "minecraft:orange_wool";
        cells.replaceAll((p,c) -> new Cell(before, null));
        for (String pattern : List.of("flat", "random", "blend", "vertical", "horizontal", "patches")) {
            var full = paint(cells, tuned(pattern, 100, 70, false));
            assertEquals(cells.keySet(), full.keySet());
            assertFalse(full.containsValue(before), pattern);
            for (int intensity : List.of(0, 35, 95)) {
                assertEquals(full, paint(cells, tuned(pattern, intensity, 70, false)), pattern);
            }
        }
        assertEquals(Set.of(BASE), new HashSet<>(paint(cells, tuned("patches",100,100,false)).values()));
        assertFalse(paint(cells, tuned("patches",100,0,false)).containsValue(BASE));
    }

    @Test void tunedGradientSortsThePreviewWithoutReorderingTheEditableMixAndReversesEndpoints() {
        var cells = wall(64, 9);
        var style = tuned("vertical", 100, 70, false);
        var reversed = tuned("vertical", 100, 70, true);
        assertEquals(List.of(DARK, BASE, LIGHT), Pigments.orderedGradient(style));
        assertEquals(List.of(LIGHT, BASE, DARK), Pigments.orderedGradient(reversed));
        assertEquals(MIX, style.mix());
        var forward = paint(cells, style);
        var backward = paint(cells, reversed);
        var boundary = new HashSet<String>();
        for (int x = -32; x < 32; x++) {
            assertEquals(DARK, forward.get(new Point(x, 0, 0)));
            assertEquals(LIGHT, forward.get(new Point(x, 8, 0)));
            assertEquals(LIGHT, backward.get(new Point(x, 0, 0)));
            assertEquals(DARK, backward.get(new Point(x, 8, 0)));
            assertEquals(BASE, forward.get(new Point(x, 4, 0)));
            boundary.add(forward.get(new Point(x, 2, 0)));
        }
        assertEquals(Set.of(DARK, BASE), boundary);
    }

    @Test void colorShufflePreservesSlotAtEveryCoordinate() {
        var wall = wall(31,17);
        var a = PaletteBuilder.generate("minecraft:calcite","minecraft:tuff",7,
                0,Map.of(),Set.of(),true);
        var b = List.of("minecraft:spruce_planks","minecraft:red_wool","minecraft:oak_planks",
                "minecraft:quartz_block","minecraft:granite","minecraft:deepslate","minecraft:birch_planks");
        for (String pattern : List.of("vertical","horizontal","patches","blend","random","ground","shadow","runoff")) {
            var style = new BrushSettings("texture",pattern,a,false,100,3,5,29,new Tuning(35,1,1,true,true));
            var before = paint(wall,style);
            var after = paint(wall,style.withMix(b));
            before.forEach((p,id) -> assertEquals(id.equals(BASE) ? BASE : b.get(a.indexOf(id)),
                    after.get(p), () -> pattern + " at " + p));
        }
    }

    @Test void orderedGradientsBlendAcrossIntegerRowsAndScatterHighDetailAccents() {
        var mix = PaletteBuilder.generate("minecraft:calcite", "minecraft:tuff", 7,
                0, Map.of(), Set.of(), true);
        var cells = wall(256, 19);
        for (boolean reverse : List.of(false, true)) {
            var style = new BrushSettings("gradient", "vertical", mix, false, 100, 3, 4, 29, new Tuning(70, 1, 1, reverse, true));
            var ramp = reverse ? mix.reversed() : mix;
            assertEquals(ramp, Pigments.orderedGradient(style));
            var painted = paint(cells, style);
            assertEquals(painted, paint(cells.reversed(), style));
            for (int y = 0; y <= 18; y++) {
                var row = new ArrayList<String>();
                for (int x = -128; x < 128; x++) {
                    String color = painted.get(new Point(x, y, 0));
                    row.add(color);
                    int index = ramp.indexOf(color);
                    assertTrue(index >= 0 && Math.abs(index - y / 3.0) <= 1.5);
                }
                if (y == 0 || y == 18) assertEquals(Set.of(ramp.get(y / 3)), Set.copyOf(row));
                else if (y % 3 == 0) assertTrue(Set.copyOf(row).size() > 1);
                if (y == 3 || y == 15) {
                    int accents = Collections.frequency(row, ramp.get(y / 3));
                    assertTrue(accents > 20 && accents < row.size() / 2);
                }
            }
        }
    }

    @Test void blendClustersMoreThanRandomAndUsesEveryShade() {
        var cells = wall(64, 32);
        var mix = Pigments.mix(BASE, Set.of());
        var random = paint(cells, settings("random", mix, 100, false, 12));
        var blend = paint(cells, settings("blend", mix, 100, false, 12));
        assertEquals(Set.copyOf(mix), new HashSet<>(random.values()));
        assertEquals(Set.copyOf(mix), new HashSet<>(blend.values()));
        assertTrue(transitions(blend) < transitions(random) * .8);
    }

    private static long transitions(Map<Point,String> grid) {
        return grid.keySet().stream().filter(p -> !grid.get(p).equals(grid.get(p.offset(1,0,0)))).count();
    }

    @Test void gradientsKeepTheEndpointsAndFollowTheFace() {
        var cells = wall(11, 9);
        var side = settings("horizontal", MIX, 100, false, 42);
        var north = paint(cells, side);
        var vertical = paint(cells, settings("vertical", MIX, 100, false, 42));
        for (int y = 0; y < 9; y++) {
            assertEquals(BASE, north.get(new Point(5,y,0)));
            assertEquals(DARK, north.get(new Point(-5,y,0)));
        }
        for (int x = -5; x <= 5; x++) {
            assertEquals(BASE, vertical.get(new Point(x,0,0)));
            assertEquals(DARK, vertical.get(new Point(x,8,0)));
        }
        var floor = new LinkedHashMap<Point,Cell>();
        var normals = new HashMap<Point,Point>();
        for (var p : cells.keySet()) {
            Point q = new Point(p.x(),0,p.y());
            floor.put(q, new Cell(BASE, null));
            normals.put(q, UP);
        }
        var east = Patterns.paint(floor, normals, side, p -> false);
        assertEquals(BASE, east.get(new Point(-5,0,4)));
        assertEquals(DARK, east.get(new Point(5,0,4)));
    }

    @Test void gradientUsesExactItemsAcrossTheEntireSelection() {
        String before = "minecraft:oak_fence[north=true,waterlogged=false]";
        String low = "minecraft:birch_fence", high = "minecraft:spruce_fence";
        var cells = wall(1, 9);
        cells.replaceAll((p,c) -> new Cell(p.y() == 4 ? BASE : before, c.piece()));
        var gradient = paint(cells, settings("vertical", List.of(low, high), 100, false, 42));
        assertEquals(low, gradient.get(new Point(0,0,0)));
        assertEquals(high, gradient.get(new Point(0,8,0)));
        assertTrue(Set.of(low,high).contains(gradient.get(new Point(0,4,0))));
        var paint = BrushSettings.defaults("paint", List.of("minecraft:oak_planks"), 5);
        assertEquals(Set.of("minecraft:oak_planks"),new HashSet<>(paint(cells,paint).values()));
    }

    @Test void textureRecognizesAnExactBase() {
        for (String path : List.of("oak_fence", "oak_stairs", "oak_slab", "stone_brick_wall",
                "oak_leaves", "oak_log")) {
            String id = "minecraft:" + path;
            String alternate = id.replace("oak", "spruce").replace("stone_brick", "cobblestone");
            var cells = wall(8, 8);
            cells.replaceAll((p,c) -> new Cell(id, null));
            var patches = paint(cells, settings("patches", List.of(id, alternate), 100, false, 11));
            assertEquals(Set.of(alternate), new HashSet<>(patches.values()), id);
        }
    }

    @Test void groundStartsAtEachFloatingWallColumnAndIgnoresHolesAndSurroundings() {
        var cells = new LinkedHashMap<Point,Cell>();
        var normals = new HashMap<Point,Point>();
        var east = new Point(1,0,0);
        for (int z = -2; z <= 2; z++) {
            var foot = new Point(9,80 + Math.abs(z),z);
            for (int dy : List.of(0,1,2,3,5,6)) {
                Point p = foot.offset(0,dy,0);
                cells.put(p, new Cell(dy % 2 == 0 ? BASE : LIGHT, null));
                normals.put(p, east);
            }
            Point floor = foot.offset(0,-1,0);
            cells.put(floor, new Cell(BASE, z < 0 ? Piece.create(Role.FLOOR) : null));
            normals.put(floor, z < 0 ? east : UP);
        }
        var style = settings("ground", List.of(DARK), 100, false, 2);
        Predicate<Point> unexpected = p -> fail("Ground inspected a surrounding block at " + p);
        var result = Patterns.paint(cells, normals, style, unexpected, unexpected);
        assertEquals(result, Patterns.paint(cells.reversed(), normals, style, p -> true));
        cells.forEach((p, cell) -> {
            int height = p.y() - (80 + Math.abs(p.z()));
            assertEquals(height >= 0 && height < 3 ? DARK : cell.block(), result.get(p), p.toString());
        });
    }

    @Test void groundFadesTowardTheTopOfReachAndStopsThere() {
        var cells = wall(256, 5);
        var colors = List.of(LIGHT, DARK);
        var style = settings("ground", colors, 100, false, 2).withColors(colors);
        var result = paint(cells, style);
        int[] dark = new int[3];
        result.forEach((p, color) -> {
            if (p.y() >= style.reach()) assertEquals(BASE, color);
            else if (DARK.equals(color)) dark[p.y()]++;
            else assertEquals(LIGHT, color);
        });
        assertTrue(dark[0] > dark[1] && dark[1] > dark[2], Arrays.toString(dark));
    }

    @Test void groundUsesAnotherColorWhenTheBaseWouldRemainUnchanged() {
        var p = new Point(0,0,0);
        var colors = List.of(DARK, BASE);
        var style = settings("ground", colors, 100, false, -1).withColors(colors);
        assertEquals(DARK, paint(wall(1, 1), style).get(p));
        assertEquals(BASE, paint(wall(1, 1), style.withMix(List.of(BASE))).get(p));
    }

    @Test void shufflingOneColorRunoffMovesDripsButKeepsTheRestOfTheWall() {
        var cells = wall(100, 6);
        Predicate<Point> eave = p -> p.y() == 6 && p.z() == -1;
        var first = Patterns.paint(cells, Map.of(), settings("runoff", List.of(DARK), 100, false, 17), eave);
        var next = Patterns.paint(cells, Map.of(), settings("runoff", List.of(DARK), 100, false, 18), eave);
        assertNotEquals(first, next);
        for (var layout : List.of(first, next)) {
            assertTrue(layout.containsValue(DARK));
            layout.forEach((p, color) -> {
                if (p.y() < 3) assertEquals(BASE, color);
            });
        }
    }

    @Test void framedOpeningStartsANewStreakWhileShadowFallsPastIt() {
        var cells = wall(11, 6);
        cells.remove(new Point(-3, 4, 0));
        Predicate<Point> lip = p -> p.y() == 6 && p.z() == -1 && Math.abs(p.x()) <= 3;
        var shadow = Patterns.paint(cells, Map.of(), settings("shadow", MIX, 100, false, 17), lip);
        var runoff = Patterns.paint(cells, Map.of(), settings("runoff", MIX, 100, false, 17), lip);
        assertNotEquals(BASE, runoff.get(new Point(-3,5,0)));
        assertNotEquals(BASE, runoff.get(new Point(-3,3,0)));
        assertNotEquals(BASE, shadow.get(new Point(-3,3,0)));
        for (int y = 0; y < 6; y++) {
            assertEquals(y < 3, runoff.get(new Point(3,y,0)).equals(BASE));
            assertEquals(BASE, shadow.get(new Point(4,y,0)));
        }
        assertTrue(runoff.values().stream().filter(BASE::equals).count()
                > shadow.values().stream().filter(BASE::equals).count());
    }

    @Test void everySillChangesEvenIfTheWallIsOneOfTheOrderedStops() {
        var cells = wall(9, 3);
        for (int x = -3; x <= 3; x++) cells.remove(new Point(x, 1, 0));
        for (var stops : List.of(List.of(DARK, BASE), List.of(BASE, DARK))) {
            var brush = new BrushSettings("weather", "runoff", stops, false, 100, 3, 1, -1).withColors(stops);
            var result = paint(cells, brush);
            result.forEach((point, block) -> assertEquals(
                    point.y() == 0 && Math.abs(point.x()) <= 3 ? DARK : BASE, block, point.toString()));
            assertEquals(cells.size(), result.size());
        }
    }

    @Test void framedAirSeedsEveryColumnWithRepeatableLengthsBoundedByReach() {
        var cells = wall(31, 12);
        for (int x = -12; x <= 12; x++) for (int y = 5; y <= 8; y++) cells.remove(new Point(x,y,0));
        var brush = settings("runoff", List.of(DARK), 100, false, 17);
        var first = paint(cells, brush);
        assertEquals(first, paint(cells.reversed(), brush));
        assertNotEquals(first, paint(cells, settings("runoff", List.of(DARK), 100, false, 18)));
        var lengths = new HashSet<Integer>();
        for (int x = -12; x <= 12; x++) {
            int length = 0;
            while (length < 5 && DARK.equals(first.get(new Point(x,4-length,0)))) length++;
            assertTrue(length > 0 && length <= brush.reach());
            lengths.add(length);
            for (int y = 4-length; y >= 0; y--) assertEquals(BASE, first.get(new Point(x,y,0)));
        }
        assertTrue(lengths.size() >= 2);
        assertTrue(first.entrySet().stream().filter(e -> e.getValue().equals(DARK))
                .allMatch(e -> Math.abs(e.getKey().x()) <= 12 && e.getKey().y() <= 4));
        assertTrue(paint(cells, settings("shadow", List.of(DARK), 100, false, 17)).values().stream().allMatch(BASE::equals));
    }

    @Test void runoffRequiresAClosedFrameAndIgnoresMissingSelectionCellsOnAnOpaqueWall() {
        var cells = wall(11, 9);
        cells.remove(new Point(0, 5, 0));
        var brush = settings("runoff", List.of(DARK), 100, false, 17);
        var intact = Patterns.paint(cells, Map.of(), brush, p -> false, p -> true);
        assertTrue(intact.values().stream().allMatch(BASE::equals));
        for (int x = 1; x <= 5; x++) cells.remove(new Point(x,5,0));
        assertTrue(paint(cells, brush).values().stream().allMatch(BASE::equals));
        var gap = wall(11, 9);
        for (int y = 5; y < 9; y++) gap.remove(new Point(0,y,0));
        assertTrue(paint(gap, brush).values().stream().allMatch(BASE::equals));
    }

    @Test void sparseWallSelectionsShareOneOpeningScanBudget() {
        var cells = new HashSet<Point>();
        for (int z = 0; z < 2; z++) {
            cells.add(new Point(-80, 0, z));
            cells.add(new Point(0, 0, z));
            cells.add(new Point(80, 150, z));
        }
        assertThrows(IllegalStateException.class, () -> Runoff.sills(cells, Map.of(), cells::contains));
    }

    @Test void eastFacingWindowsRespectSteppedBottomEdgesAndOneBlockReach() {
        var cells = new LinkedHashMap<Point,Cell>();
        var normals = new HashMap<Point,Point>();
        wall(11, 9).forEach((p, cell) -> {
            if (Math.abs(p.x()) < 4 && p.y() >= 4 + Math.abs(p.x()) && p.y() < 8) return;
            var at = new Point(9,p.y(),p.x());
            cells.put(at, cell);
            normals.put(at, new Point(1,0,0));
        });
        var brush = new BrushSettings("weather","runoff",List.of(DARK),false,100,3,1,17);
        var result = Patterns.paint(cells, normals, brush, p -> false);
        result.forEach((p, color) -> assertEquals(Math.abs(p.z()) < 4 && p.y() == 3 + Math.abs(p.z()) ? DARK : BASE, color));
    }

    @Test void separateRoofEavesUseEachPiecesOwnHeightAndKeepUnchangedShapes() {
        var cells = new LinkedHashMap<Point,Cell>();
        var normals = new HashMap<Point,Point>();
        String stair = "minecraft:stone_brick_stairs[facing=east,half=bottom]";
        for (int y : List.of(4, 12)) {
            var roof = Piece.create(Role.ROOF);
            for (int x = 0; x < 5; x++) {
                var p = new Point(x,y+x,0);
                cells.put(p, new Cell(stair, roof));
                normals.put(p, UP);
            }
        }
        var result = Patterns.paint(cells, normals, settings("ground", MIX, 100, false, 8), p -> false);
        for (Point p : cells.keySet()) assertEquals(p.x() >= 3, result.get(p).equals(stair));
    }
}
