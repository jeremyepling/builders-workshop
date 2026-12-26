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
        rows.lock(draft, palette);
        var saved = new BrushPreset(draft.settings(), palette.controls());
        var loaded = rows.load(saved, true);
        assertTrue(loaded.inventory);
        var locked = rows.compare(0).palette();
        assertTrue(locked.sameControls(loaded));
        loaded.toggle(0);
        locked.toggle(0);
        assertEquals(BrushColor.ACCENT, loaded.pick().forFace(ore));
        assertTrue(locked.sameControls(loaded));
        assertTrue(palette.locked.containsKey(0));
    }

    @Test void sameSwatchesWithDifferentNoiseAndPatternAreIndependent() {
        var opening = draft.settings();
        rows.lock(draft, palette);
        rows.lock(draft, palette);
        assertEquals(1, rows.size());
        assertEquals(-1, rows.selected());
        draft.seed++;
        var noise = draft.settings();
        rows.lock(draft, palette);
        draft.pattern(BrushPattern.GRADIENT);
        rows.lock(draft, palette);
        assertEquals(3, rows.size());
        assertEquals(opening, rows.compare(0).settings());
        assertEquals(noise, rows.compare(1).settings());
        assertEquals(draft.settings(), rows.compare(2).settings());
    }

    @Test void reopenWhileComparingPreservesOriginalWorkingCopyAndDoesNotShareMutablePins() {
        palette.startWith(BASE, BrushColor.ACCENT);
        palette.toggle(1);
        rows.lock(draft, palette);
        draft.seed++;
        palette.toggle(1);
        palette.steps = 6;
        rows.remember(draft, palette);
        var locked = rows.compare(0);
        var reopened = rows.reopen(new BrushDraft(locked.settings()), BASE, false);
        assertEquals(0, rows.selected());
        assertEquals(BrushColor.ACCENT, reopened.pick().forFace(BASE));
        assertEquals(draft.mix.get(1), reopened.locked.get(1));
        reopened.toggle(1);
        assertEquals(1, rows.get(0).palette().locked.size());
        var restored = rows.compare(0);
        assertEquals(-1, rows.selected());
        assertEquals(draft.settings(), restored.settings());
        assertEquals(6, restored.palette().steps);
        assertTrue(restored.palette().locked.isEmpty());
    }

    @Test void editsAndRemovalCannotOverwriteOtherLooks() {
        rows.lock(draft, palette);
        draft.seed++;
        rows.lock(draft, palette);
        var copy = rows.compare(1);
        rows.remove(0);
        assertEquals(0, rows.selected());
        assertEquals(copy.settings(), rows.get(0).settings());
        rows.remove(0);
        assertFalse(rows.comparing());
        assertEquals(0, rows.size());
        assertTrue(rows.reopen(draft, BASE, false).sameControls(palette));
    }

    @Test void staleWheelSettingsCannotResurrectOldPinsOrComparisons() {
        palette.toggle(1);
        rows.lock(draft, palette);
        rows.compare(0);
        draft.seed++;
        assertTrue(rows.reopen(draft, BASE, false).locked.isEmpty());
        assertEquals(-1, rows.selected());
        assertEquals(1, rows.size());
        assertEquals(0, new BrushRows().size());
    }
}
