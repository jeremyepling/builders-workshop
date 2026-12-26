package net.j40climb.mallet.client;

import net.minecraft.client.gui.GuiGraphicsExtractor;

/** Eight-pixel glyphs shared by the Paintbrush sidebar and its subpages. */
enum BrushIcon {
    STAR(
            "...##...",
            "...##...",
            "..####..",
            "########",
            ".######.",
            "..####..",
            ".######.",
            ".##..##."),
    PENCIL(
            ".....##.",
            "....####",
            ".....##.",
            "..##..#.",
            ".####...",
            "####....",
            "#.#.....",
            "##......"),
    TRANSPARENT(
            "##..##..",
            "##..##..",
            "..##..##",
            "..##..##",
            "##..##..",
            "##..##..",
            "..##..##",
            "..##..##"),
    GRAIN(
            "#..#..#.",
            "..#.#..#",
            ".#...#..",
            "#.#.#..#",
            ".#.#..#.",
            "..#..#.#",
            "#..#..#.",
            ".#..#..#"),
    SMOOTH(
            "........",
            "..####..",
            ".#....#.",
            "#......#",
            "#......#",
            ".#....#.",
            "..####..",
            "........"),
    SHUFFLE(
            "......#.",
            "##...###",
            "..#.#.#.",
            "...#....",
            "...#....",
            "..#.#.#.",
            "##...###",
            "......#."),
    UNDO(
            "..#.....",
            ".##.....",
            "#######.",
            ".##...##",
            "..#....#",
            ".......#",
            "......##",
            "...####."),
    BACK(
            "...#....",
            "..#.....",
            ".#......",
            "########",
            "########",
            ".#......",
            "..#.....",
            "...#...."),
    CLOSE(
            "........",
            ".#....#.",
            "..#..#..",
            "...##...",
            "...##...",
            "..#..#..",
            ".#....#.",
            "........"),
    LEFT(
            "....#...",
            "...##...",
            "..##....",
            ".##.....",
            ".##.....",
            "..##....",
            "...##...",
            "....#..."),
    RIGHT(
            "...#....",
            "...##...",
            "....##..",
            ".....##.",
            ".....##.",
            "....##..",
            "...##...",
            "...#....");

    private final String[] rows;

    BrushIcon(String... rows) {
        this.rows = rows;
    }

    void draw(GuiGraphicsExtractor g, int centerX, int centerY, int color) {
        for (int row = 0; row < rows.length; row++) {
            int y = centerY - 4 + row;
            String pixels = rows[row];
            for (int i = 0; i < pixels.length(); i++) {
                if (pixels.charAt(i) != '#') continue;
                int start = i;
                while (i + 1 < pixels.length() && pixels.charAt(i + 1) == '#') i++;
                g.fill(centerX - 4 + start, y, centerX - 3 + i, y + 1, color);
            }
        }
    }
}
