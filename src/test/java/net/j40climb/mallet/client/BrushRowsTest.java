package net.j40climb.mallet.client;

import java.util.List;
import net.j40climb.mallet.brush.BrushColor;
import net.j40climb.mallet.brush.BrushPreset;
import net.j40climb.mallet.brush.BrushSettings;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class BrushRowsTest {
    private static final String BASE = "minecraft:stone";
    private final BrushDraft draft = new BrushDraft(BrushSettings.defaults("texture",
            List.of(BASE, "minecraft:andesite", "minecraft:diorite"), 29));
    private final BrushPalette palette = new BrushPalette(draft);
    private final BrushRows rows = new BrushRows();

    @Test void temporarilyPinnedFirstSlotPreservesAnAccentOnTheUnderlyingBase() {
        String ore = "minecraft:nether_gold_ore";
        draft.pattern(BrushPattern.GRADIENT);
        palette.startWith(ore, BrushColor.ACCENT);
        palette.choose(draft, 34, List.of(BASE, ore));
        palette.toggle(0);
        assertEquals(BrushColor.Pick.AUTO, palette.pick());
        var saved = new BrushPreset(draft.settings(), palette.controls());
        var loaded = rows.load(saved, true);
        assertTrue(loaded.inventory);
        var locked = rows.compare(saved, true).palette();
        assertTrue(locked.sameControls(loaded));
        loaded.toggle(0);
        locked.toggle(0);
        assertEquals(BrushColor.ACCENT, loaded.pick().forFace(ore));
        assertTrue(locked.sameControls(loaded));
        assertTrue(palette.locked.containsKey(0));
    }

    @Test void sameSwatchesWithDifferentNoiseAndPatternAreIndependent() {
        var opening = new BrushPreset(draft.settings(), palette.controls());
        rows.remember(draft, palette);
        draft.seed++;
        var noise = new BrushPreset(draft.settings(), palette.controls());
        draft.pattern(BrushPattern.GRADIENT);
        var gradient = new BrushPreset(draft.settings(), palette.controls());
        var entries = new BrushPaletteList();
        entries.update(List.of(gradient, noise, opening));
        assertEquals(3, entries.recentCount());
        assertEquals(opening.settings(), rows.compare(opening,false).settings());
        assertEquals(noise.settings(), rows.compare(noise,false).settings());
        assertEquals(gradient.settings(), rows.compare(gradient,false).settings());
        assertEquals(opening.settings(), rows.compare(gradient,false).settings());
        assertFalse(rows.comparing());
    }

    @Test void reopenWhileComparingPreservesOriginalWorkingCopyAndDoesNotShareMutablePins() {
        palette.startWith(BASE, BrushColor.ACCENT);
        palette.toggle(1);
        var saved = new BrushPreset(draft.settings(), palette.controls());
        draft.seed++;
        palette.toggle(1);
        palette.steps = 6;
        rows.remember(draft, palette);
        var locked = rows.compare(saved, false);
        var reopened = rows.reopen(new BrushDraft(locked.settings()), BASE, false);
        assertEquals(saved, rows.selected());
        assertEquals(BrushColor.ACCENT, reopened.pick().forFace(BASE));
        assertEquals(draft.mix.get(1), reopened.locked.get(1));
        reopened.toggle(1);
        assertTrue(saved.controls().pinned(1));
        var restored = rows.compare(saved, false);
        assertNull(rows.selected());
        assertEquals(draft.settings(), restored.settings());
        assertEquals(6, restored.palette().steps);
        assertTrue(restored.palette().locked.isEmpty());
    }

    @Test void onlyFourMostRecentEntriesAppearOnHomeAndTheComparisonTracksItsContent() {
        var list = new BrushPaletteList();
        var entries = new java.util.ArrayList<BrushPreset>();
        for (int i = 0; i < 6; i++) {
            draft.seed++;
            entries.addFirst(new BrushPreset(draft.settings(), palette.controls()));
        }
        list.update(List.copyOf(entries));
        assertEquals(4, list.recentCount());
        rows.remember(draft, palette);
        rows.compare(entries.get(2), false);
        entries.removeFirst();
        list.update(List.copyOf(entries));
        assertEquals(1, list.indexOf(rows.selected()));
        entries.remove(1);
        list.update(List.copyOf(entries));
        assertEquals(-1, list.indexOf(rows.selected()));
        assertEquals(4, list.size());
    }

    @Test void staleWheelSettingsCannotResurrectOldPinsOrComparisons() {
        palette.toggle(1);
        rows.remember(draft, palette);
        rows.compare(new BrushPreset(draft.settings(), palette.controls()), false);
        draft.seed++;
        assertTrue(rows.reopen(draft, BASE, false).locked.isEmpty());
        assertFalse(rows.comparing());
    }
}
