package net.j40climb.mallet.brush;

import java.util.List;
import java.util.Objects;

/** Item-bound snapshot. Older brushes saved the treatment without editor controls. */
public record BrushPreset(BrushSettings settings, Controls controls) {
    public BrushPreset {
        Objects.requireNonNull(settings);
        if (controls != null && controls.pins() >>> settings.mix().size() != 0)
            throw new IllegalArgumentException("Pin outside palette");
    }

    public BrushPreset(BrushSettings settings) {
        this(settings, null);
    }

    /** Only initial sampling supplies this pin. Later previews keep the player's actual choices. */
    public static BrushPreset sampled(BrushSettings settings) {
        var strip = settings.paletteStrip();
        return new BrushPreset(settings, new Controls(strip.getFirst(), BrushColor.Pick.AUTO,
                Math.max(BrushSettings.DEFAULT_MIX_SIZE, strip.size()), 0, PaletteBuilder.Scheme.BLEND, 1));
    }

    // Pin bits refer to the displayed strip, including repeated blocks. Inventory and
    // availability are live properties of the player and surface, never of a preset.
    public record Controls(String start, BrushColor.Pick pick, int steps, int seed,
                           PaletteBuilder.Scheme scheme, int pins) {
        public Controls {
            Objects.requireNonNull(scheme);
            Objects.requireNonNull(pick.role());
            checkFace(start);
            if (!pick.face().isEmpty()) checkFace(pick.face());
            if (steps < 2 || steps > BrushSettings.MAX_MIX || pins >>> BrushSettings.MAX_MIX != 0)
                throw new IllegalArgumentException("Invalid palette controls");
        }

        private static void checkFace(String id) {
            if (id.length() > 256) throw new IllegalArgumentException("Invalid palette face");
            BrushSettings.checkedMix(List.of(id));
        }

        public boolean pinned(int index) { return (pins & (1 << index)) != 0; }
    }
}
