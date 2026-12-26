package net.j40climb.mallet.client;

import java.util.List;
import java.util.Map;
import java.util.Set;
import net.j40climb.mallet.brush.BrushColor;
import net.j40climb.mallet.brush.BrushSettings;
import net.j40climb.mallet.brush.PaletteBuilder;
import net.j40climb.mallet.brush.Pigments;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class BrushPaletteTest {
    private static final String LIGHT = "minecraft:calcite", DARK = "minecraft:tuff";

    @Test void oneStopFillsBothSidesAndTwoStopsInterpolateEvenInBlend() {
        var faces = new Pigments.Faces() {};
        var draft = new BrushDraft(BrushSettings.defaults("texture", java.util.Collections.nCopies(7, "minecraft:red_wool"), 81));
        var palette = new BrushPalette(draft);
        draft.pattern(BrushPattern.BLEND);
        palette.setStop(draft, 3, "minecraft:stone", BrushColor.MAIN, Set.of(), true, faces);
        assertEquals(7, draft.mix.size());
        assertFalse(draft.mix.contains("minecraft:red_wool"));
        assertEquals("minecraft:stone", draft.mix.get(3));
        assertNotEquals(draft.mix.get(2), draft.mix.get(4));
        palette.setStop(draft, 1, LIGHT, BrushColor.MAIN, Set.of(), true, faces);
        palette.setStop(draft, 5, DARK, BrushColor.MAIN, Set.of(), true, faces);
        assertEquals(Map.of(1, LIGHT, 3, "minecraft:stone", 5, DARK), palette.locked);
        assertEquals(LIGHT, draft.mix.get(1));
        assertEquals("minecraft:stone", draft.mix.get(3));
        assertEquals(DARK, draft.mix.get(5));
        assertEquals(BrushPattern.BLEND, BrushPattern.of(draft));
        assertEquals(81, draft.seed);
        palette.clearStop(draft, 3, Set.of(), true, faces);
        assertEquals(PaletteBuilder.generate(LIGHT, DARK, 5, 0, Map.of(), Set.of(), true),
                draft.mix.subList(1, 6));
        assertTrue(Pigments.lightness(draft.mix.getFirst()) > Pigments.lightness(draft.mix.getLast()));
        var entry = new net.j40climb.mallet.brush.BrushPreset(draft.settings(), palette.controls());
        var restored = BrushPalette.restore(entry, false);
        assertTrue(palette.sameControls(restored));
        assertEquals(palette.colors, restored.colors);
    }

    @Test void upperRowCanAddAnAutomaticOrChosenSlotWithoutMovingPins() {
        var draft = new BrushDraft(BrushSettings.defaults("texture", List.of("minecraft:stone",LIGHT), 11));
        var palette = new BrushPalette(draft);
        var faces = new Pigments.Faces() {};
        palette.toggle(0);
        palette.appendAutomatic(draft, Set.of(), true, faces);
        assertEquals(3, palette.steps);
        assertEquals(List.of("minecraft:stone",LIGHT), draft.mix.subList(0, 2));
        assertEquals(3, Set.copyOf(draft.mix).size());
        assertEquals(Map.of(0,"minecraft:stone"), palette.locked);
        palette.setStop(draft, 3, DARK, BrushColor.MAIN, Set.of(), true, faces);
        assertEquals(4, palette.steps);
        assertEquals(DARK, draft.mix.getLast());
        palette.removeSlot(draft, 1);
        assertEquals(Map.of(0,"minecraft:stone",2,DARK), palette.locked);
        assertEquals(3, draft.mix.size());
        assertEquals(11, draft.seed);
        for (int i = 0; i < 10; i++) palette.appendAutomatic(draft, Set.of(), true, faces);
        assertEquals(BrushSettings.MAX_MIX, draft.mix.size());
        assertEquals(Map.of(0,"minecraft:stone",2,DARK), palette.locked);
    }

    @Test void automaticSlotsRespectSparseStockAndNeverMoveOrDropPins() {
        var draft = new BrushDraft(BrushSettings.defaults("texture", List.of(LIGHT, DARK, LIGHT, DARK, LIGHT), 24));
        var palette = new BrushPalette(draft);
        var stock = Set.of(LIGHT, DARK, "minecraft:stone", "minecraft:andesite");
        var faces = new Pigments.Faces() {
            @Override public boolean supported(String item) { return !item.equals("minecraft:stone"); }
            @Override public boolean included(String id) { return !id.equals("minecraft:andesite"); }
        };
        palette.inventory = true;
        palette.setStop(draft, 1, DARK, BrushColor.MAIN, stock, false, faces);
        palette.setStop(draft, 3, LIGHT, BrushColor.MAIN, stock, false, faces);
        assertEquals(List.of(DARK, DARK, LIGHT, LIGHT, LIGHT), draft.mix);
        palette.setStop(draft, 3, DARK, BrushColor.MAIN, stock, false, faces);
        assertEquals(java.util.Collections.nCopies(5, DARK), draft.mix);
        palette.clearStop(draft, 1, stock, false, faces);
        palette.clearStop(draft, 3, stock, false, faces);
        assertTrue(palette.locked.isEmpty());
        assertEquals(java.util.Collections.nCopies(5, DARK), draft.mix);
    }

    @Test void everyPatternPreservesTheWorkingColorsAndLayoutSeedUntilShuffled() {
        var draft = new BrushDraft(BrushSettings.defaults("texture", List.of(DARK, LIGHT), 101));
        var palette = new BrushPalette(draft);
        for (var pattern : BrushPattern.STRIP) {
            draft.pattern(pattern);
            assertEquals(List.of(DARK, LIGHT), draft.mix);
            assertEquals(pattern, BrushPattern.of(draft));
            assertEquals(101, draft.seed);
        }
    }

    @Test void shufflePreservesManualPinsAndNoiseAndBackReplaysDeterministically() {
        var faces = new Pigments.Faces() {};
        for (var pattern : List.of(BrushPattern.BLEND, BrushPattern.GRADIENT, BrushPattern.GROUND)) {
            var draft = new BrushDraft(BrushSettings.defaults("texture", List.of("minecraft:stone"), 222));
            var palette = new BrushPalette(draft);
            draft.pattern(pattern);
            palette.generate(draft, Set.of(), true, faces);
            palette.paintSlot(draft, 1, LIGHT, BrushColor.MAIN);
            var before = draft.settings();
            var copy = palette.copy();
            assertTrue(palette.shuffle(draft, Set.of(), true, faces));
            assertNotEquals(before.mix(), draft.mix);
            assertEquals(222, draft.seed);
            assertEquals(before.mix().size(), draft.mix.size());
            assertEquals(LIGHT, draft.mix.get(1));
            assertEquals(LIGHT, palette.locked.get(1));
            assertEquals(pattern, BrushPattern.of(draft));
            var replay = new BrushDraft(before);
            assertTrue(copy.shuffle(replay, Set.of(), true, faces));
            assertEquals(draft.settings(), replay.settings());
        }
    }

    @Test void noShuffleCanInventCompanionsOrBypassStockAndSupport() {
        var draft = new BrushDraft(BrushSettings.defaults("texture", List.of("minecraft:stone", LIGHT), 11));
        var palette = new BrushPalette(draft);
        var before = draft.settings();
        palette.inventory = true;
        var faces = new Pigments.Faces() {
            @Override public boolean supported(String item) { return !item.equals("minecraft:gravel"); }
        };
        for (var stock : List.of(Set.<String>of(), Set.of("minecraft:gravel"), Set.of("minecraft:lime_wool"))) {
            assertFalse(palette.shuffle(draft, stock, false, faces));
            assertEquals(before, draft.settings());
        }
    }

    @Test void identicalStopsAndSeedsGenerateIdenticalPalettesForAllPatterns() {
        List<String> expected = null;
        for (var goal : BrushPattern.STRIP) {
            var draft = new BrushDraft(BrushSettings.defaults("texture", List.of(DARK, DARK, DARK, DARK, LIGHT), 101));
            var palette = new BrushPalette(draft);
            palette.toggle(0);
            palette.toggle(4);
            draft.pattern(goal);
            assertTrue(palette.shuffle(draft, Set.of(), true, new Pigments.Faces() {}));
            if (expected == null) expected = List.copyOf(draft.mix);
            assertEquals(expected, draft.mix, goal.name());
            assertEquals(DARK, draft.mix.getFirst());
            assertEquals(LIGHT, draft.mix.getLast());
            assertEquals(101, draft.seed);
        }
    }

    @Test
    void generateChangesColorsWithoutChangingThePattern() {
        var draft = new BrushDraft(BrushSettings.defaults("paint", List.of(DARK), 123));
        var palette = new BrushPalette(LIGHT);
        assertNull(palette.anchor(false));
        palette.locked.put(0, LIGHT);
        palette.locked.put(palette.steps - 1, DARK);
        assertEquals(List.of(DARK), draft.mix);
        palette.generate(draft, Set.of(), true, new Pigments.Faces() {});
        var settings = draft.settings();
        assertEquals(5, settings.mix().size());
        assertEquals(123, settings.seed());
        assertEquals("paint", settings.mode());
        assertEquals("patches", settings.pattern());
        assertTrue(settings.tuning().ordered());
        assertEquals(LIGHT, settings.mix().getFirst());
        assertEquals(DARK, settings.mix().getLast());
        assertEquals(LIGHT, Pigments.orderedGradient(settings).getLast());
    }

    @Test
    void pinnedBlendColorIsTheGradientEndUntilUnpinned() {
        var draft = new BrushDraft(BrushSettings.defaults("texture", List.of(LIGHT), 101));
        var palette = new BrushPalette(LIGHT);
        var faces = new Pigments.Faces() {};
        palette.scheme = PaletteBuilder.Scheme.BLEND;
        palette.generate(draft, Set.of(), true, faces);
        var pin = palette.colors.getLast();
        assertNotEquals(DARK, pin);
        palette.toggle(palette.steps - 1);
        palette.scheme = PaletteBuilder.Scheme.GRADIENT;
        palette.generate(draft, Set.of(), true, faces);
        assertEquals(pin, palette.anchor(false));
        assertEquals(pin, draft.mix.getLast());
        palette.shuffle(draft, Set.of(), true, faces);
        assertEquals(pin, draft.mix.getLast());
        palette.toggle(palette.steps - 1);
        assertNull(palette.anchor(false));
    }

    @Test
    void removingAnInteriorSlotMovesLaterPinsWithTheirBlocks() {
        var draft = new BrushDraft(BrushSettings.defaults("texture", List.of(LIGHT, DARK, LIGHT, DARK), 321));
        var palette = new BrushPalette(draft);
        palette.toggle(0);
        palette.toggle(1);
        palette.toggle(3);
        palette.removeSlot(draft, 1);
        assertEquals(List.of(LIGHT, LIGHT, DARK), draft.settings().paletteStrip());
        assertEquals(Map.of(0, LIGHT, 2, DARK), palette.locked);
        assertEquals(3, palette.steps);
        assertEquals(321, draft.seed);
        palette.paintSlot(draft, 3, "minecraft:stone", BrushColor.MAIN);
        assertEquals(List.of(LIGHT, LIGHT, DARK, "minecraft:stone"), palette.colors);
        assertEquals(Map.of(0, LIGHT, 2, DARK, 3, "minecraft:stone"), palette.locked);
        assertEquals(4, palette.steps);
        palette.startWith("minecraft:andesite", BrushColor.MAIN);
        assertEquals(Set.of(2, 3), palette.locked.keySet());
    }

    @Test
    void removingTheBaseRetainsTheLastSwatchAndItsPin() {
        var draft = new BrushDraft(BrushSettings.defaults("texture", List.of(LIGHT, DARK), 321));
        var palette = new BrushPalette(draft);
        palette.toggle(1);
        palette.removeSlot(draft, 0);
        assertEquals(DARK, palette.start);
        assertEquals(DARK, palette.anchor(true));
        assertEquals(Map.of(0, DARK), palette.locked);
        assertTrue(palette.controls().pinned(0));
        palette.removeSlot(draft, 0);
        assertEquals(List.of(DARK), draft.settings().mix());
        palette.paintSlot(draft, 1, LIGHT, BrushColor.MAIN);
        assertEquals(List.of(DARK, LIGHT), palette.colors);
        assertEquals(2, palette.steps);
    }

    @Test
    void adoptedAutomaticMixDoesNotRerollOnNavigationOrResizeOnShuffle() {
        var automatic = PaletteBuilder.automatic(LIGHT, 5, true);
        var draft = new BrushDraft(BrushSettings.defaults("texture", automatic, 31));
        draft.ordered = true;
        draft.reversed = true;
        var palette = new BrushPalette(draft, DARK);
        assertEquals(LIGHT, palette.start);
        assertEquals(5, palette.steps);
        draft.pattern = "horizontal";
        draft.reversed = false;
        palette.sync(draft);
        assertEquals(automatic, palette.colors);
        assertEquals(0, palette.seed);
        var before = draft.settings();
        palette.seed++;
        palette.generate(draft, Set.of(), true, new Pigments.Faces() {});
        assertEquals(5, draft.mix.size());
        assertNotEquals(automatic, draft.mix);
        assertEquals(before.withMix(draft.mix), draft.settings());
    }

    @Test
    void manualPicksPinTheExactVariantAcrossResizing() {
        String axis = "minecraft:basalt[axis=z]";
        var draft = new BrushDraft(BrushSettings.defaults("texture", List.of(LIGHT, DARK, "minecraft:stone"), 40));
        var palette = new BrushPalette(draft);
        palette.paintSlot(draft, 1, axis, BrushColor.MAIN);
        assertEquals(axis, palette.locked.get(1));
        palette.steps = 6;
        palette.seed++;
        palette.generate(draft, Set.of(), true, new Pigments.Faces() {});
        assertEquals(axis, draft.mix.get(1));
        assertTrue(draft.ordered);
        assertEquals(40, draft.seed);
        palette.toggle(1);
        assertTrue(palette.locked.isEmpty());
    }

    @Test
    void repeatedColorsKeepSeparatePinsWhenAnotherSlotChanges() {
        var draft = new BrushDraft(BrushSettings.defaults("texture", List.of(LIGHT, DARK, DARK, DARK), 5));
        var palette = new BrushPalette(draft);
        palette.toggle(1);
        palette.toggle(3);
        palette.paintSlot(draft, 2, LIGHT, BrushColor.MAIN);
        assertEquals(List.of(LIGHT, DARK, LIGHT, DARK), draft.mix);
        assertEquals(Set.of(1, 2, 3), palette.locked.keySet());
        palette.toggle(1);
        assertEquals(Set.of(2, 3), palette.locked.keySet());
        assertEquals(LIGHT, palette.locked.get(2));
        assertEquals(DARK, palette.locked.get(3));
    }

    @Test
    void resetSurvivesHistoryEvictionAndCanItselfBeUndone() {
        var history = new BrushHistory();
        var original = BrushSettings.defaults("texture", List.of(LIGHT, DARK), 10);
        var draft = new BrushDraft(original);
        var palette = new BrushPalette(draft);
        palette.toggle(0);
        history.begin(draft, palette);
        for (int i = 0; i < 70; i++) {
            history.remember(BrushHistory.Section.PALETTE, draft, palette);
            draft.seed++;
            palette.seed++;
        }
        var opened = history.reset(draft, palette);
        assertFalse(history.canReset());
        assertEquals(original, opened.settings());
        assertEquals(0, opened.palette().seed);
        opened.palette().toggle(0);
        var previous = history.previous(BrushHistory.Section.PALETTE, draft, palette);
        assertEquals(draft.settings(), previous.settings());
        assertEquals(70, previous.palette().seed);
        assertEquals(LIGHT, history.reset(draft, palette).palette().locked.get(0));
        history.begin(draft, palette);
        assertFalse(history.hasPrevious(BrushHistory.Section.PALETTE));
    }

    @Test
    void previousRestoresEachPreviewIncludingLocalGeneratorStateAndPins() {
        var history = new BrushHistory();
        var draft = new BrushDraft(BrushSettings.defaults("texture", List.of(LIGHT, DARK), 10));
        var initial = draft.settings();
        var palette = new BrushPalette(draft);
        history.remember(BrushHistory.Section.PALETTE, draft, palette);
        palette.steps = 7;
        palette.locked.put(6, DARK);
        palette.scheme = PaletteBuilder.Scheme.GRADIENT;
        palette.seed = 7;
        palette.inventory = true;
        palette.generate(draft, Set.of(), true, new Pigments.Faces() {});
        palette.toggle(2);
        draft.seed++;
        var generated = draft.settings();
        history.remember(BrushHistory.Section.PALETTE, draft, palette);
        palette.toggle(2);
        palette.seed++;
        draft.seed++;
        palette.generate(draft, Set.of(), true, new Pigments.Faces() {});
        var previous = history.previous(BrushHistory.Section.PALETTE, draft, palette);
        assertEquals(draft.seed, previous.settings().seed());
        assertEquals(generated.mix(), previous.settings().mix());
        var restored = previous.palette();
        assertEquals(generated.mix(), restored.colors);
        assertEquals(restored.colors.get(2), restored.locked.get(2));
        assertEquals(7, restored.seed);
        assertEquals(7, restored.steps);
        assertEquals(DARK, restored.anchor(false));
        assertEquals(PaletteBuilder.Scheme.GRADIENT, restored.scheme);
        assertTrue(restored.inventory);
        assertTrue(history.hasPrevious(BrushHistory.Section.PALETTE));
        assertEquals(initial.mix(), history.previous(BrushHistory.Section.PALETTE, draft, palette).settings().mix());
        assertFalse(history.hasPrevious(BrushHistory.Section.PALETTE));
        history.remember(BrushHistory.Section.PALETTE, draft, palette);
        history.begin(draft, palette);
        assertFalse(history.hasPrevious(BrushHistory.Section.PALETTE));
    }

    @Test void onlyTheChosenAnchorCanMatchAnAccentAndItSurvivesHistoryAndReopening() {
        String ore = "minecraft:nether_gold_ore", other = "minecraft:deepslate_gold_ore";
        var red = Pigments.Tone.of(0x6d2d29);
        var gold = Pigments.Tone.of(0xfbdb66);
        var brown = Pigments.Tone.of(0x7f4e30);
        var faces = new Pigments.Faces() {
            @Override public List<Pigments.Tone> components(String id) {
                return id.equals(ore) || id.equals(other) ? List.of(red, gold) : List.of();
            }
            @Override public Pigments.Tone tone(String id) { return brown; }
        };
        var matching = BrushColor.ACCENT.forPalette(faces, ore);
        assertEquals(gold, matching.tone(ore));
        assertEquals(red, matching.tone(other));
        assertEquals(brown, matching.tone(LIGHT));
        assertEquals(brown, BrushColor.AVERAGE.forPalette(faces, ore).tone(ore));
        var draft = new BrushDraft(BrushSettings.defaults("texture", List.of(ore, LIGHT), 7));
        var palette = new BrushPalette(draft);
        palette.startWith(ore, BrushColor.ACCENT);
        var history = new BrushHistory();
        history.remember(BrushHistory.Section.PALETTE, draft, palette);
        var rows = new BrushRows();
        rows.remember(draft, palette);
        palette.startWith(LIGHT, BrushColor.MAIN);
        assertEquals(BrushColor.MAIN, palette.pick().forFace(ore));
        assertEquals(BrushColor.ACCENT, history.previous(BrushHistory.Section.PALETTE, draft, palette).palette().pick().forFace(ore));
        var reopened = rows.reopen(draft, LIGHT, false);
        assertEquals(BrushColor.ACCENT, reopened.pick().forFace(ore));
        assertEquals(ore, reopened.anchor(true));
        var swapped = new BrushDraft(draft.settings());
        reopened.paintSlot(swapped, 1, ore, BrushColor.MAIN);
        assertEquals(gold, reopened.pick().matching(faces).tone(ore));
        reopened.paintSlot(swapped, 0, other, BrushColor.MAIN);
        assertEquals(red, reopened.pick().matching(faces).tone(ore));
        assertEquals(red, reopened.pick().matching(faces).tone(other));
        reopened.paintSlot(swapped, 1, LIGHT, BrushColor.MAIN);
        assertEquals(red, reopened.pick().matching(faces).tone(ore));
        palette.startWith(ore, BrushColor.ACCENT);
        palette.locked.put(0, other);
        assertEquals(BrushColor.Pick.AUTO, palette.pick());
        assertEquals(red, palette.pick().matching(faces).tone(other));
        var fresh = new BrushPalette(draft);
        assertEquals(BrushColor.MAIN, fresh.pick().forFace(ore));
        fresh.startWith(ore, BrushColor.ACCENT);
        fresh.paintSlot(draft, 1, ore, BrushColor.MAIN);
        assertEquals(ore, fresh.anchor(false));
        assertEquals(gold, fresh.pick().matching(faces).tone(ore));
        rows.remember(draft, fresh);
        var restored = rows.reopen(draft, LIGHT, false);
        assertEquals(ore, restored.anchor(false));
        assertEquals(ore, restored.locked.get(1));
        assertEquals(fresh.scheme, restored.scheme);
        assertEquals(gold, restored.pick().matching(faces).tone(ore));
        var saved = new net.j40climb.mallet.brush.BrushPreset(draft.settings(), restored.controls());
        restored.paintSlot(draft, 2, DARK, BrushColor.MAIN);
        restored.paintSlot(draft, 3, LIGHT, BrushColor.MAIN);
        assertEquals(4, restored.steps);
        restored = rows.compare(saved, false).palette();
        assertEquals(2, restored.steps);
        assertEquals(ore, restored.anchor(false));
        assertEquals(gold, restored.pick().matching(faces).tone(ore));
    }

    @Test void transparentPreferenceIsOffByDefaultAndSurvivesRestart(@org.junit.jupiter.api.io.TempDir java.nio.file.Path dir) {
        var preferences = new BrushPreferences(dir);
        assertFalse(preferences.transparent());
        preferences.toggleTransparent();
        var reopened = new BrushPreferences(dir);
        assertTrue(reopened.transparent());
        reopened.toggleTransparent();
        assertFalse(new BrushPreferences(dir).transparent());
    }

    @Test void transparentOnlyStockKeepsThePreviewAndSolidCanOfferItsOnlyReplacement() {
        var glass = "minecraft:pink_stained_glass";
        var faces = new Pigments.Faces() {
            boolean transparent;
            @Override public List<String> materials(boolean creative, BrushSettings.Shape filter) {
                return List.of(LIGHT, glass);
            }
            @Override public boolean included(String id) { return transparent || !id.equals(glass); }
            @Override public Pigments.Tone tone(String id) { return Pigments.Tone.of(Pigments.rgb(id)); }
        };
        var palette = new BrushPalette(new BrushDraft(BrushSettings.defaults("texture", List.of(LIGHT, glass), 1)));
        palette.inventory = true;
        faces.transparent = true;
        assertTrue(palette.copy().prepareMatches(Set.of(glass), false, faces));
        faces.transparent = false;
        assertFalse(palette.copy().prepareMatches(Set.of(glass), false, faces));
        palette.toggle(0);
        assertFalse(palette.copy().prepareMatches(Set.of(glass), false, faces));
        var solid = new BrushPalette(new BrushDraft(BrushSettings.defaults("paint", List.of(glass), 1)));
        solid.inventory = true;
        assertTrue(solid.prepareMatches(Set.of(LIGHT), false, faces));
        assertEquals(LIGHT, solid.anchor(true));
    }

    @Test void solidShuffleChangesTheVisibleFaceUnlessPinned() {
        var faces = new Pigments.Faces() {};
        var draft = new BrushDraft(BrushSettings.defaults("paint", List.of(LIGHT), 15));
        var palette = new BrushPalette(draft);
        assertTrue(palette.shuffle(draft, Set.of(DARK), true, faces));
        assertEquals(List.of(DARK), draft.mix);
        assertEquals(DARK, palette.anchor(true));
        assertEquals(15, draft.seed);
        palette.toggle(0);
        assertFalse(palette.shuffle(draft, Set.of(LIGHT), true, faces));
        assertEquals(List.of(DARK), draft.mix);
    }

    @Test void anExplicitPinSurvivesFilteringAndShuffling() {
        var glass = "minecraft:pink_stained_glass";
        var draft = new BrushDraft(BrushSettings.defaults("texture", List.of("minecraft:stone", glass, LIGHT), 11));
        var palette = new BrushPalette(draft);
        palette.toggle(1);
        var faces = new Pigments.Faces() {
            @Override public boolean included(String id) { return !id.equals(glass); }
        };
        assertTrue(palette.prepareMatches(Set.of(), false, faces));
        assertTrue(palette.shuffle(draft, Set.of(), false, faces));
        assertEquals(glass, draft.mix.get(1));
        assertEquals(glass, palette.locked.get(1));
    }

    @Test void changingSolidBasePreservesInactivePinnedColors() {
        var draft = new BrushDraft(BrushSettings.defaults("paint", List.of(LIGHT, DARK), 15));
        var palette = new BrushPalette(draft);
        palette.toggle(1);
        palette.paintSlot(draft, 0, "minecraft:stone", BrushColor.MAIN);
        assertEquals(List.of("minecraft:stone", DARK), draft.mix);
        assertEquals(DARK, palette.locked.get(1));
        assertEquals(15, draft.seed);
    }

    @Test void independentUndoRestoresOnlyItsSectionAfterReset() {
        var original = BrushSettings.defaults("texture", List.of(DARK, LIGHT), 15).withColors(List.of(DARK, LIGHT));
        var palette = BrushPalette.restore(net.j40climb.mallet.brush.BrushPreset.sampled(original), false);
        var draft = new BrushDraft(original);
        var history = new BrushHistory();
        history.begin(draft, palette);
        draft.pattern(BrushPattern.RUNOFF);
        draft.smooth = true;
        draft.seed++;
        palette.paintSlot(draft, 1, "minecraft:stone", BrushColor.MAIN);
        var beforeReset = draft.settings();
        var reset = history.reset(draft, palette);
        var colors = history.previous(BrushHistory.Section.PALETTE, new BrushDraft(reset.settings()), reset.palette());
        assertEquals(original.withColors(beforeReset.mix()), colors.settings());
        assertEquals(3, colors.palette().controls().pins());
        var both = history.previous(BrushHistory.Section.PATTERN, new BrushDraft(colors.settings()), colors.palette());
        assertEquals(beforeReset, both.settings());
        assertTrue(palette.sameControls(both.palette()));
    }

    @Test void inlineColorEditsChangeOnlyTheirSlotEvenWhenAnotherPinHasThatColor() {
        var original = List.of(LIGHT, "minecraft:stone", DARK);
        for (int slot = 0; slot < original.size(); slot++) {
            var draft = new BrushDraft(BrushSettings.defaults("texture", original, 23));
            var palette = new BrushPalette(draft);
            int other = (slot + 1) % original.size();
            palette.toggle(other);
            var locked = palette.copy();
            String color = original.get(other);
            palette.paintSlot(draft, slot, color, BrushColor.MAIN);
            var expected = new java.util.ArrayList<>(original);
            expected.set(slot, color);
            assertEquals(expected, palette.colors);
            assertEquals(expected, draft.mix);
            assertEquals(23, draft.seed);
            assertEquals(color, palette.locked.get(slot));
            assertEquals(color, palette.locked.get(other));
            assertEquals(original, locked.colors);
            assertFalse(locked.locked.containsKey(slot));
        }
    }

    @Test void retargetingAPinnedFirstSwatchChangesOnlyItsMatchingColor() {
        String ore = "minecraft:nether_gold_ore";
        var draft = new BrushDraft(BrushSettings.defaults("texture", List.of(ore, DARK), 42));
        var palette = new BrushPalette(draft);
        palette.paintSlot(draft, 0, ore, BrushColor.ACCENT);
        var before = draft.settings();
        assertFalse(palette.changesSlot(0, ore, BrushColor.ACCENT));
        assertTrue(palette.changesSlot(0, ore, BrushColor.MAIN));
        palette.paintSlot(draft, 0, ore, BrushColor.MAIN);
        assertEquals(BrushColor.MAIN, palette.pick().forFace(ore));
        assertEquals(before, draft.settings());
        assertEquals(ore, palette.locked.get(0));
    }
}
