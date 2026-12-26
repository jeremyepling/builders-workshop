package net.j40climb.mallet.brush;

import java.util.List;
import net.j40climb.mallet.brush.StrokePalettes.Draft;
import net.j40climb.mallet.edit.Plan.Cell;
import java.util.Collections;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class StrokePalettesTest {
    @Test void textureProposalRequiresCurrentAutomaticAnchorAndUnmodifiedControls() {
        var base = BrushSettings.defaults("texture",List.of(WHITE),17);
        var draft = new Draft(base,true);
        var colors = base.withColors(List.of(WHITE, "minecraft:calcite"));
        assertTrue(draft.accepts(5,5,colors));
        assertFalse(draft.accepts(6,5,colors));
        assertFalse(new Draft(base,false).accepts(5,5,colors));
        assertFalse(draft.accepts(5,5,base.withColors(colors.mix().reversed())));
        assertFalse(draft.accepts(5,5,BrushSettings.defaults("texture",List.of(WHITE),18).withColors(colors.mix())));
    }

    @Test void explicitStopsSurviveAutomaticDraftAndRemixReturnsToOrdinarySampling() {
        var colors = List.of(RED,WHITE,BLUE);
        var automatic = new Draft(BrushSettings.defaults("texture",colors,1),true);
        var gradient = new BrushSettings("gradient","vertical",colors,false,100,3,4,8,new BrushSettings.Tuning(70,1,1,true,true));
        var built = automatic.edit(gradient,true,false);
        assertEquals(new Draft(gradient,false),built);
        assertEquals(gradient,automatic.edit(gradient,false,false).settings());
        var remixed = built.edit(gradient,true,true);
        assertTrue(remixed.automatic());
        assertTrue(remixed.settings().tuning().ordered());
        assertEquals(BrushSettings.defaults("texture", List.of(RED), 8).resample(true).mix(), remixed.settings().mix());
        var sample = new StrokePalettes().resolve(built,WHITE,wall(20),true);
        assertEquals(PaletteBuilder.automatic(WHITE,5,true),sample.settings().mix());
        assertTrue(sample.settings().tuning().ordered());
    }

    private static final String WHITE = "minecraft:white_wool", RED = "minecraft:red_wool", BLUE = "minecraft:blue_wool";

    private static List<Cell> wall(int n) { return Collections.nCopies(n,new Cell(WHITE,null)); }

    @Test void newStrokeSamplesTheLiveWallOrUsesTheEditorDefault() {
        var stroke = new StrokePalettes();
        for (String mode : List.of("paint","texture")) {
            var control = BrushSettings.defaults(mode,List.of(RED),29);
            var fallback = new Draft(control,false);
            var fresh = stroke.resolve(fallback,WHITE,wall(65),true);
            assertEquals(WHITE,fresh.settings().mix().getFirst());
            assertEquals(mode.equals("texture") ? 5 : 1,fresh.settings().mix().size());
            for (int size : List.of(1, 16, 17, 64, 143, 144))
                assertEquals(fresh, stroke.resolve(fallback,WHITE,wall(size),true));
            assertEquals(mode.equals("texture"),fresh.automatic());
            assertEquals(29,fresh.settings().seed());
            assertEquals(fallback,stroke.resolve(fallback,null,wall(65),true));
        }
    }

    @Test void mixedSurfaceUsesLiveFrequencyAndBreaksTiesByClickedColor() {
        var wall = List.of(WHITE,RED,RED,BLUE,"minecraft:oak_log[axis=x]","minecraft:oak_log[axis=y]",
                "minecraft:stone","minecraft:dirt").stream().map(id -> new Cell(id,null)).toList();
        var colors = List.of("minecraft:oak_log",RED,WHITE,"minecraft:stone","minecraft:dirt");
        assertEquals(colors,StrokePalettes.palette(wall,WHITE,true));
        assertEquals(colors,StrokePalettes.palette(wall.reversed(),WHITE,true));
        var fresh = new Draft(BrushSettings.defaults("texture",List.of(RED),31),true);
        var result = new StrokePalettes().resolve(fresh,WHITE,wall,false);
        assertEquals(colors,result.settings().mix());
        assertFalse(result.automatic());
    }

    @Test void resetAndManualSampleSurviveModeChangesOnlyDuringThisStroke() {
        var stroke = new StrokePalettes();
        var paint = BrushSettings.defaults("paint",List.of(RED),31);
        var texture = new BrushSettings("texture","patches",List.of(BLUE,WHITE,RED),false,45,4,4,37);
        stroke.put(paint,false);
        stroke.put(texture,true);
        var freshPaint = new Draft(BrushSettings.defaults("paint",List.of(WHITE),41),false);
        var freshTexture = new Draft(BrushSettings.defaults("texture",List.of(WHITE),43),false);
        assertEquals(new Draft(paint,false),stroke.resolve(freshPaint,WHITE,wall(20),true));
        var restored = stroke.resolve(freshTexture,WHITE,wall(144),true);
        assertEquals(new Draft(texture,true),restored);
        var gradient = restored.settings().withStyle(BrushSettings.defaults("gradient",List.of(RED),1));
        assertEquals("vertical",gradient.pattern());
        assertEquals(4,gradient.size());
        assertEquals(texture.mix(),gradient.mix());
        stroke.clear();
        assertEquals(WHITE,stroke.resolve(freshPaint,WHITE,wall(20),true).settings().mix().getFirst());
        assertEquals(WHITE,stroke.resolve(freshTexture,WHITE,wall(20),true).settings().mix().getFirst());
    }

    @Test void selectingGradientKeepsAllSwatchesUntilExplicitRemix() {
        var start = BrushSettings.defaults("texture",List.of("minecraft:stone","minecraft:cobblestone"),7);
        var gradient = start.withStyle(BrushSettings.defaults("gradient",start.mix(),9));
        for (boolean creative : List.of(false,true)) {
            var auto = new Draft(start,true).edit(gradient,creative,false);
            assertTrue(auto.automatic());
            assertEquals(gradient,auto.settings());
            assertEquals(start.mix(),auto.settings().mix());
            var saved = new Draft(start,false);
            assertEquals(gradient,saved.edit(gradient,creative,false).settings());
            assertEquals(gradient.resample(creative),saved.edit(gradient,creative,true).settings());
            var custom = gradient.withMix(List.of("minecraft:stone","minecraft:andesite"));
            assertEquals(new Draft(custom,false),new Draft(start,true).edit(custom,creative,false));
        }
    }

    @Test void unmeasuredMaterialRemainsAUsableSwatch() {
        var ore = "minecraft:diamond_ore";
        var result = BrushSettings.defaults("texture",List.of(ore),11).resample(false);
        assertEquals(List.of(ore),result.mix());
    }

    @Test void freshSamplesUseObtainableItemsWithoutChangingTheSource() {
        String block = "minecraft:reinforced_deepslate";
        var wall = List.of(new Cell(block,null), new Cell("minecraft:infested_stone",null));
        assertEquals(List.of("minecraft:deepslate","minecraft:stone"),StrokePalettes.palette(wall,block,false));
        assertEquals(List.of(block,"minecraft:infested_stone"),StrokePalettes.palette(wall,block,true));
        assertFalse(Pigments.suggestible("minecraft:petrified_oak_slab[type=top]",true));
        assertTrue(Pigments.suggestible("example:reinforced_deepslate",false));
        assertTrue(Pigments.suggestible("minecraft:diamond_ore",false));
    }
}
