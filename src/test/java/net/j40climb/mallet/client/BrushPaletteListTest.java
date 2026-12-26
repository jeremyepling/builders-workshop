package net.j40climb.mallet.client;

import java.util.List;
import java.util.stream.IntStream;
import net.j40climb.mallet.brush.BrushSettings;
import net.j40climb.mallet.brush.BrushPreset;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class BrushPaletteListTest {
    private final BrushPaletteList list = new BrushPaletteList();
    private final List<BrushPreset> entries = IntStream.range(0, 12)
            .mapToObj(i -> BrushSettings.defaults("paint", List.of("minecraft:stone"), i)).map(BrushPreset::new).toList();

    @Test
    void bothViewsUseTheSameNewestFirstList() {
        list.update(entries);
        assertEquals(4, list.recentCount());
        assertEquals(12, list.size());
        assertSame(entries.getLast(), list.get(11));
        assertEquals(3, list.indexOf(entries.get(3)));
        list.update(entries.subList(1, 3));
        assertEquals(2, list.recentCount());
        assertSame(entries.get(1), list.get(0));
        assertEquals(-1, list.indexOf(entries.getFirst()));
        assertEquals(-1, list.indexOf(null));
    }

    @Test
    void exactSelectionIncludesSettingsAndPinsAndUnderstandsLegacyControls() {
        list.update(entries);
        var entry = entries.get(5);
        var palette = BrushPalette.restore(entry, false);
        assertEquals(5, list.matchingIndex(new BrushPreset(entry.settings(), palette.controls())));
        palette.toggle(0);
        var variant = new BrushPreset(entry.settings(), palette.controls());
        assertEquals(-1, list.matchingIndex(variant));
        list.update(List.of(entry, variant));
        assertEquals(1, list.matchingIndex(variant));
    }
}
