package net.j40climb.mallet.client;

import java.util.ArrayList;
import java.util.List;
import net.minecraft.client.gui.GuiGraphicsExtractor;

/** Each pattern has a 16 by 16 thumbnail. Both gradient directions share one icon. */
enum BrushPattern {
    BLEND("texture", "blend",
            "5566655544443433",
            "5665555544433323",
            "6555564444433332",
            "5554445444333232",
            "5544454433333222",
            "4444434343322223",
            "4433433333222323",
            "4333323223223334",
            "3433222223233344",
            "3332221233334445",
            "3322122223444544",
            "2222232334445455",
            "1222333444545565",
            "2223334445555665",
            "3233344555566556",
            "2334445556566655"),
    PATCHES("texture", "patches",
            "5566555555556655",
            "5555555565555555",
            "5333355555555111",
            "5323333555555111",
            "3333223555555111",
            "3333333556655555",
            "5533335565555555",
            "6555555555555335",
            "5555555555333333",
            "5555111555332233",
            "5511111115332222",
            "5511111115533323",
            "5511111115533335",
            "5555111155555555",
            "5655555555655555",
            "5555566555555665"),
    GRADIENT("gradient", "vertical",
            "7777777777777777",
            "7767776677776767",
            "6666666666666666",
            "6566665666666566",
            "5555555555555555",
            "5554555545554555",
            "4445544445444445",
            "4444444444444444",
            "4344443444443434",
            "3334333333433333",
            "3333333333333333",
            "2333233233332333",
            "2222222222222222",
            "2212221222122212",
            "1112111121111111",
            "1111111111111111"),
    SHADOW("weather", "shadow",
            "6666666666666666",
            "5556555555565555",
            "3333333333333333",
            "0000000000000000",
            "1110001111000011",
            "1111111111111123",
            "1121111111122335",
            "2221122221233556",
            "2222222223355565",
            "2232222335555555",
            "3333233555655555",
            "3333355555555655",
            "3335555556555555",
            "3555655555555556",
            "5555555555556555",
            "5555555565555555"),
    GROUND("weather", "ground",
            "6665666666566666",
            "6666665666666566",
            "5666666665666665",
            "6665666666666666",
            "6655665666555666",
            "5565666565665655",
            "5555555565555555",
            "5545555555554355",
            "5455454554554255",
            "4354444454343245",
            "4234344444244214",
            "3214243423242133",
            "2322133232123232",
            "1122121122112111",
            "0111010110111010",
            "1001000010010010"),
    RUNOFF("weather", "runoff",
            "6666655666666556",
            "4444444444444444",
            "0000000000000000",
            "2122221222221222",
            "4123451255421254",
            "5124552255512355",
            "5125654555512256",
            "5125552555512555",
            "5235554555512555",
            "5225655555522556",
            "5525555555523555",
            "5525656555525555",
            "5555555555525556",
            "5525555655555655",
            "5655555555525555",
            "5555655555555556"),
    SOLID("paint", "flat", "4444444444444444"),
    RANDOM("texture", "random",
            "1133226611332255",
            "1133226611332255",
            "5533112266553311",
            "5533112266553311",
            "2266553333116655",
            "2266553333116655",
            "3311226655221133",
            "3311226655221133",
            "5522331155665522",
            "5522331155665522",
            "6633662255113366",
            "6633662255113366",
            "2211553311226633",
            "2211553311226633",
            "3366226611551122",
            "3366226611551122");

    static final List<BrushPattern> STRIP = List.of(values());
    final String mode, pattern;
    private final List<Run> runs;
    private record Run(int x, int y, int end, int color) {}

    // All eight thumbnails use the same value scale. The surrounding UI owns selection color.
    private static int stone(char value) {
        int gray = 0x27 + (value - '0') * 27;
        return 0xff000000 | gray * 0x010101;
    }

    BrushPattern(String mode, String pattern, String... rows) {
        this.mode = mode;
        this.pattern = pattern;
        var pixels = new ArrayList<Run>();
        if (rows.length != 1 && rows.length != 16) throw new IllegalArgumentException(pattern);
        for (int y = 0; y < 16; y++) {
            String row = rows.length == 1 ? rows[0] : rows[y];
            if (row.length() != 16) throw new IllegalArgumentException(pattern);
            for (int x = 0; x < 16;) {
                int start = x++;
                while (x < 16 && row.charAt(x) == row.charAt(start)) x++;
                pixels.add(new Run(start, y, x, stone(row.charAt(start))));
            }
        }
        runs = List.copyOf(pixels);
    }

    void draw(GuiGraphicsExtractor g, int x, int y) {
        for (Run run : runs)
            g.fill(x + run.x, y + run.y, x + run.end, y + run.y + 1, run.color);
    }

    String labelKey() { return this == GRADIENT ? "scheme_gradient" : pattern; }

    static BrushPattern of(BrushDraft draft) {
        return of(draft.mode, draft.pattern);
    }

    static BrushPattern of(String mode, String pattern) {
        return switch (mode) {
            case "single", "paint" -> SOLID;
            case "gradient" -> GRADIENT;
            default -> switch (pattern) {
                case "vertical", "horizontal" -> GRADIENT;
                case "patches" -> PATCHES;
                case "random" -> RANDOM;
                case "ground" -> GROUND;
                case "shadow" -> SHADOW;
                case "runoff" -> RUNOFF;
                default -> BLEND;
            };
        };
    }
}
