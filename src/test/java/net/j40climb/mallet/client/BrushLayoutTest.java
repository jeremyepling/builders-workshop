package net.j40climb.mallet.client;

import com.mojang.blaze3d.platform.InputConstants;
import java.util.List;
import net.j40climb.mallet.brush.BrushSettings;
//? if >=26.1 {
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.client.input.MouseButtonInfo;
//?}
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class BrushLayoutTest {
    @Test
    void ordinaryButtonsAcceptOnlyMinecraftLeftClick() {
        assertTrue(sidebarClick(InputConstants.MOUSE_BUTTON_LEFT));
        assertFalse(sidebarClick(InputConstants.MOUSE_BUTTON_RIGHT));
        assertFalse(sidebarClick(InputConstants.MOUSE_BUTTON_MIDDLE));
    }

    private static boolean sidebarClick(int button) {
        //? if >=26.1 {
        var event = new MouseButtonEvent(20, 59, new MouseButtonInfo(button, 0));
        return BrushLayout.acceptsClick(event.button());
        //?} else {
        /*return BrushLayout.acceptsClick(button);
        *///?}
    }

    @Test
    void allSidebarRowsUseTheSameSquareIncludingHoverActions() {
        assertEquals(18, BrushLayout.TILE);
        assertEquals(16, BrushLayout.SPRITE);
        for (int top : List.of(BrushLayout.PATTERN_TOP, BrushLayout.STOPS_TOP, BrushLayout.WORKING_TOP, BrushLayout.PALETTE_HEADER,
                BrushLayout.SAVED_TOP, BrushLayout.ALL_SAVED_TOP)) {
            var tile = BrushLayout.cell(0, top);
            assertEquals(BrushLayout.EDGE, tile.iconX());
            assertEquals(BrushLayout.EDGE - 1, tile.x());
            for (int i = 0; i < BrushSettings.MAX_MIX; i++) {
                assertEquals(BrushLayout.cell(i, top), tile);
                assertEquals(tile.x() + 9, tile.centerX());
                assertEquals(top + 9, tile.centerY());
                assertTrue(tile.contains(tile.x(), top));
                assertTrue(tile.contains(tile.x() + 17, top + 17));
                assertFalse(tile.contains(tile.next().x(), top));
                assertFalse(tile.contains(tile.x(), top + 18));
                tile = tile.next();
            }
            assertEquals(BrushLayout.GRID_LEFT + BrushLayout.GRID_WIDTH, tile.x());
        }
        for (int count = 1; count <= BrushSettings.MAX_MIX; count++) {
            assertEquals(Math.min(count + 1, 9) * BrushLayout.TILE, BrushLayout.savedWidth(count));
        }
        assertTrue(BrushLayout.ALL_SAVED_TOP + net.j40climb.mallet.BrushMemory.MAX_MIXES * BrushLayout.TILE
                <= BrushLayout.MIN_HEIGHT - BrushLayout.FOOTER);
    }

    @Test
    void recentRowsFitAllNineSpritesBeforeTheRightHandPattern() {
        var pattern = BrushLayout.command(BrushLayout.SAVED_TOP, 0);
        assertEquals(BrushLayout.WIDTH - BrushLayout.EDGE, pattern.x() + BrushLayout.TILE);
        for (int count = 1; count <= BrushSettings.MAX_MIX; count++) {
            int pitch = BrushLayout.savedPitch(count, true);
            assertEquals(BrushLayout.TILE, BrushLayout.savedPitch(count, false));
            assertEquals(count == 9 ? 16 : 18, pitch);
            int lastPixel = BrushLayout.EDGE + (count - 1) * pitch + BrushLayout.SPRITE - 1;
            assertTrue(lastPixel < pattern.x());
        }
    }

    @Test
    void narrowWindowsLeaveTheCrosshairClearAndFitTheFullPanel() {
        for (int width : new int[] {320, 371, 372, 640, 960}) {
            for (int height : new int[] {200, 240, 270, 360, 540}) {
                float scale = BrushLayout.scale(width, height);
                assertTrue(scale * BrushLayout.WIDTH <= width / 2f - 8 + .001);
                assertTrue(scale * BrushLayout.MIN_HEIGHT <= height + .001);
                assertTrue(scale <= 1);
            }
        }
    }

    @Test
    void onlyPopulatedHueColumnsShareTheFullWidthAcrossRows() {
        for (int n = 0; n <= BrushAtlas.COLUMNS; n++) {
            int count = n;
            // Permute positions so some layouts omit the first or last logical column.
            var columns = new BrushLayout.AtlasColumns(i -> (i * 5 + 3) % BrushAtlas.COLUMNS < count);
            int next = BrushLayout.EDGE;
            for (int i = 0; i < BrushAtlas.COLUMNS; i++) {
                int width = columns.width(i);
                assertEquals(next, columns.x(i));
                assertEquals(next, columns.x(i + 9 * BrushAtlas.COLUMNS));
                assertEquals(width, columns.width(i + 9 * BrushAtlas.COLUMNS));
                if ((i * 5 + 3) % BrushAtlas.COLUMNS >= count) assertEquals(0, width);
                else assertTrue(Math.abs(width - (BrushLayout.WIDTH - 2.0 * BrushLayout.EDGE) / count) < 1);
                next += width;
            }
            assertEquals(count == 0 ? BrushLayout.EDGE : BrushLayout.WIDTH - BrushLayout.EDGE, next);
        }
    }

    @Test
    void blockRowsCenterEvenAndOddSpans() {
        for (int first = 0; first < BrushColors.SIDE * BrushColors.SIDE; first++) {
            int end = (first / BrushColors.SIDE + 1) * BrushColors.SIDE;
            for (int last = first; last < end; last++) {
                String[] cells = new String[BrushColors.SIDE * BrushColors.SIDE];
                java.util.Arrays.fill(cells, first, last + 1, "face");
                int left = BrushLayout.colorX(first, i -> cells[i]);
                int right = BrushLayout.colorX(last, i -> cells[i]) + BrushLayout.TILE;
                assertEquals(left, BrushLayout.WIDTH - right);
                assertEquals((last - first + 1) * BrushLayout.TILE, right - left);
                assertTrue(left >= BrushLayout.EDGE);
            }
        }
    }

    @Test
    void matchGridFitsAboveTheFooter() {
        var view = new BrushLayout.GridScroll();
        assertTrue(view.y(0) >= BrushLayout.ATLAS_TOP + 48);
        assertTrue(view.y(80) + BrushLayout.TILE < BrushLayout.divider(BrushLayout.MIN_HEIGHT));
    }

    @Test
    void tallerGridsClampTheLastRowToTheResetAndApplyDivider() {
        var view = new BrushLayout.GridScroll();
        view.reset(450);
        view.scrollBy(100);
        for (int panel : new int[] {360, 381, 540, 640}) {
            view.resize(panel, 5);
            assertEquals(panel - 27, BrushLayout.GRID_TOP + view.height());
            assertEquals(Math.max(0, 450 - view.height()), view.offset());
        }
    }

    @Test
    void materialsFitAbovePaginationAtEveryRowBoundary() {
        for (int height = BrushLayout.MIN_HEIGHT; height <= 600; height++) {
            int pager = height - BrushLayout.PAGER;
            int footer = height - BrushLayout.FOOTER;
            assertTrue(footer > 284);
            assertTrue(pager + 16 <= footer);
            int materials = BrushLayout.costRows(height, 0, true);
            assertTrue(materials >= 1 && 80 + materials * 18 <= pager);
            for (int end : new int[] {149, 150, 155, 183, 199, 247, 259, 284}) {
                int rows = BrushLayout.costRows(height, end, false);
                assertTrue(rows >= 0);
                if (rows > 0) assertTrue(footer - 14 - rows * 18 - 5 > end);
            }
        }
    }

    @Test
    void shuffleCanChangeAutomaticSlotsOnEitherSideOfAChosenBlock() {
        var palette = new BrushPalette(new BrushDraft(BrushSettings.defaults("gradient", List.of(
                "minecraft:stone", "minecraft:andesite", "minecraft:diorite"), 1)));
        assertTrue(BrushLayout.canShuffleColors(palette));
        palette.toggle(1);
        assertTrue(BrushLayout.canShuffleColors(palette));
        palette.toggle(2);
        assertTrue(BrushLayout.canShuffleColors(palette));
        palette.toggle(0);
        assertFalse(BrushLayout.canShuffleColors(palette));
        palette.toggle(1);
        assertTrue(BrushLayout.canShuffleColors(palette));
        palette.toggle(2);
        palette.removeSlot(new BrushDraft(BrushSettings.defaults("gradient", palette.colors, 1)), 2);
        palette.toggle(1);
        assertFalse(BrushLayout.canShuffleColors(palette));
    }
}
