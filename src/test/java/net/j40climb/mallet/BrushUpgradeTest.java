package net.j40climb.mallet;

import com.google.gson.*;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.*;
import net.j40climb.mallet.brush.BrushSettings;
import net.j40climb.mallet.brush.BrushPreset;
import net.j40climb.mallet.brush.BrushColor;
import net.j40climb.mallet.brush.PaletteBuilder;
import net.j40climb.mallet.brush.Patterns;
import net.j40climb.mallet.brush.Pigments;
import net.j40climb.mallet.edit.Plan.Cell;
import net.j40climb.mallet.edit.Plan.Point;
import net.minecraft.nbt.CompoundTag;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class BrushUpgradeTest {
    @Test void shelfRetainsAccentAndPinOnlyVariantsAcrossStorageAndDeletion() {
        var data = new CompoundTag();
        String ore = "minecraft:nether_gold_ore";
        var settings = BrushSettings.defaults("texture",List.of("minecraft:stone",ore,ore),123);
        var pick = new BrushColor.Pick(ore,BrushColor.ACCENT);
        var a = new BrushPreset(settings,new BrushPreset.Controls(ore,pick,5,42,PaletteBuilder.Scheme.BLEND,2));
        var b = new BrushPreset(settings,new BrushPreset.Controls(ore,pick,5,42,PaletteBuilder.Scheme.BLEND,4));
        data.putString("block_and_brush:brush_mix_0",new Gson().toJson(settings));
        assertTrue(BrushMemory.save(data,a));
        assertTrue(BrushMemory.save(data,b));
        assertFalse(BrushMemory.save(data,a));
        var reopened = data.copy();
        assertEquals(List.of(b,a,new BrushPreset(settings)), BrushMemory.entries(reopened));
        assertTrue(BrushMemory.deleteMix(reopened,a));
        assertFalse(BrushMemory.deleteMix(reopened,a));
        assertEquals(List.of(b,new BrushPreset(settings)), BrushMemory.entries(reopened));
        assertEquals(settings,BrushMemory.read(reopened,null));
        var malformed = new Gson().toJsonTree(a).getAsJsonObject();
        malformed.getAsJsonObject("controls").addProperty("steps",1);
        reopened.putString("block_and_brush:brush_mix_0",malformed.toString());
        assertEquals(List.of(new BrushPreset(settings)), BrushMemory.entries(reopened));
        assertThrows(IllegalArgumentException.class, () -> new BrushPreset(settings,
                new BrushPreset.Controls(ore,pick,5,42,PaletteBuilder.Scheme.BLEND,8)));
    }

    @Test void oldStripsAndPerModePresetsBecomeOneCollectionWithoutLosingOrder() {
        var data = new CompoundTag();
        var saved = BrushSettings.defaults("gradient",List.of("minecraft:stone"),72);
        var paint = BrushSettings.defaults("paint",List.of("minecraft:calcite"),54);
        var colors = List.of("minecraft:quartz_pillar[axis=x]","minecraft:tuff","minecraft:red_wool");
        var json = new Gson();
        data.putString("block_and_brush:brush","texture");
        data.putString("block_and_brush:brush_texture",json.toJson(saved));
        data.putString("block_and_brush:brush_paint",json.toJson(paint));
        data.putString("block_and_brush:brush_colors",json.toJson(colors));
        var before = data.copy();
        var mixes = BrushMemory.mixes(data);
        assertEquals(before,data);
        assertEquals(List.of(saved,paint), mixes.subList(0,2));
        assertEquals(colors,mixes.getLast().paletteStrip());
        var newer = saved.withColors(List.of("minecraft:tuff","minecraft:stone"));
        assertTrue(BrushMemory.save(data,newer));
        assertEquals(List.of(newer,saved,paint,mixes.getLast()),BrushMemory.mixes(data));
        assertFalse(data.contains("block_and_brush:brush_colors"));
        assertTrue(BrushMemory.deleteMix(data,saved));
        assertFalse(BrushMemory.deleteMix(data,saved));
        assertEquals(List.of(newer,paint,mixes.getLast()),BrushMemory.mixes(data));
    }

    @Test void invalidLegacyStripIsIgnoredAndFullLibraryNeverEvictsASavedTreatment() {
        var data = new CompoundTag();
        data.putString("block_and_brush:brush_colors","[\"minecraft:bad[axis=w]\"]");
        assertTrue(BrushMemory.mixes(data).isEmpty());
        for (int i = 0; i < BrushMemory.MAX_MIXES; i++)
            assertTrue(BrushMemory.save(data,BrushSettings.defaults("texture",List.of("minecraft:stone"),i)));
        var before = data.copy();
        var mixes = BrushMemory.mixes(data);
        assertEquals(BrushMemory.MAX_MIXES,mixes.size());
        assertFalse(BrushMemory.save(data,mixes.getFirst()));
        assertFalse(BrushMemory.save(data,BrushSettings.defaults("paint",List.of("minecraft:tuff"),4)));
        assertEquals(before,data);
        assertTrue(BrushMemory.deleteMix(data,mixes.getLast()));
        assertFalse(BrushMemory.save(data,mixes.getFirst()));
    }

    @Test void savedLegacyColorsRetainVisibleOrderAndGradientEndpoints() {
        var data = new CompoundTag();
        var mix = List.of("minecraft:red_wool","minecraft:white_wool","minecraft:black_wool");
        for (boolean reverse : List.of(true,false)) {
            var original = new BrushSettings("gradient","vertical",mix,false,100,3,4,23,new BrushSettings.Tuning(50,1,1,reverse));
            BrushMemory.save(data,original);
            var colors = BrushMemory.mixes(data).getFirst().paletteStrip();
            assertEquals(List.of(mix.get(1),mix.get(0),mix.get(2)),colors);
            var restored = original.withColors(colors);
            assertEquals(Pigments.orderedGradient(original),Pigments.orderedGradient(restored));
            assertEquals(original.paletteStrip(), restored.paletteStrip());
        }
    }

    @Test void chosenFaceSurvivesSavingLoadingAndRemixing() {
        var data = new CompoundTag();
        String end = "minecraft:quartz_pillar[axis=z]";
        var paint = BrushSettings.defaults("paint", List.of(end), 23);
        BrushMemory.save(data, paint);
        assertEquals(paint, BrushMemory.read(data, "paint"));
        assertEquals(end, paint.resample(true).mix().getFirst());
        for (String invalid : List.of("minecraft:quartz_pillar[axis=w]", "minecraft:oak_leaves[persistent=true]"))
            assertThrows(IllegalArgumentException.class, () -> BrushSettings.defaults("paint", List.of(invalid), 23));
    }

    @Test void exactPaintCanReplaceStairsAndCubesWithTheChosenFace() {
        String end = "minecraft:quartz_pillar[axis=z]";
        var paint = new BrushSettings("paint","patches",List.of(end),false,100,3,4,23);
        var cube = new Point(0,0,0);
        var step = new Point(1,0,0);
        var cells = Map.of(cube,new Cell("minecraft:stone",null),step,new Cell("minecraft:stone_stairs",null));
        assertEquals(Map.of(cube,end,step,end),Patterns.paint(cells,Map.of(),paint,p -> false));
    }

    @Test void deletionUndoPreservesOrderAndOtherDataAndRejectsChangedLibraries() {
        var data = new CompoundTag();
        var history = new BrushMemory.Deletions();
        var first = new BrushPreset(BrushSettings.defaults("paint", List.of("minecraft:tuff"), 1));
        var second = new BrushPreset(BrushSettings.defaults("paint", List.of("minecraft:stone"), 2));
        assertTrue(BrushMemory.save(data, first));
        assertTrue(BrushMemory.save(data, second));
        assertTrue(history.delete(data, first));
        assertFalse(history.delete(data, first));
        assertTrue(history.delete(data, second));
        data.putInt("unrelated", 42);
        assertTrue(history.undo(data));
        assertEquals(List.of(second), BrushMemory.entries(data));
        assertTrue(history.undo(data));
        assertEquals(List.of(second, first), BrushMemory.entries(data));
        assertEquals(42, data.getIntOr("unrelated", 0));
        assertFalse(history.available());
        assertFalse(history.undo(data));

        assertTrue(history.delete(data, second));
        assertTrue(BrushMemory.save(data, BrushSettings.defaults("paint", List.of("minecraft:calcite"), 3)));
        var changed = data.copy();
        assertFalse(history.undo(data));
        assertFalse(history.available());
        assertEquals(changed, data);
    }

    @Test void formerLocksAreLoadableButNeverSupplyTheDefaultPaletteOrWheelMode() {
        var data = new CompoundTag();
        var legacy = new BrushSettings("gradient", "horizontal", List.of("minecraft:tuff","minecraft:stone"),
                false,100,4,6,937, new BrushSettings.Tuning(45,2,1,true,true));
        var other = BrushSettings.defaults("paint",List.of("minecraft:calcite"),2);
        var json = new Gson();
        data.putString("block_and_brush:brush_lock_texture",json.toJson(legacy));
        data.putString("block_and_brush:brush_lock_depth",json.toJson(other));
        data.putString("block_and_brush:brush_lock_paint","{}");
        var before = data.copy();
        assertEquals(List.of(legacy),BrushMemory.mixes(data));
        assertNull(BrushMemory.read(data,"texture"));
        assertNull(BrushMemory.read(data,null));
        assertEquals(before,data);
        assertTrue(BrushMemory.save(data,other));
        assertEquals(List.of(other,legacy),BrushMemory.mixes(data));
        assertEquals(other,BrushMemory.read(data,null));
        assertNull(BrushMemory.read(data,"texture"));
        assertTrue(BrushMemory.deleteMix(data,legacy));
        assertFalse(BrushMemory.deleteMix(data,legacy));
        assertEquals(List.of(other),BrushMemory.mixes(data));
    }

    @Test void formerLocksNeverEvictSavedMixesAndCanBeRecoveredWhenSpaceOpens() {
        var data = new CompoundTag();
        for (int i = 0; i < BrushMemory.MAX_MIXES; i++)
            assertTrue(BrushMemory.save(data,BrushSettings.defaults("texture",List.of("minecraft:stone"),i)));
        var library = BrushMemory.mixes(data);
        var legacy = BrushSettings.defaults("paint",List.of("minecraft:red_wool"),9);
        data.putString("block_and_brush:brush_lock_paint",new Gson().toJson(legacy));
        assertEquals(library,BrushMemory.mixes(data));
        assertFalse(BrushMemory.deleteMix(data,legacy));
        var before = data.copy();
        var deleted = new BrushMemory.Deletions();
        assertTrue(deleted.delete(data, new BrushPreset(library.getFirst())));
        assertEquals(BrushMemory.MAX_MIXES,BrushMemory.mixes(data).size());
        assertEquals(legacy,BrushMemory.mixes(data).getLast());
        assertTrue(deleted.undo(data));
        assertEquals(before, data);
        assertNull(BrushMemory.read(data,"paint"));
    }

    @Test void freshBrushStartsWithBlendAndExplicitPaintStillUsesOnlyTheFirstShade() {
        var mix = List.of("minecraft:red_wool", "minecraft:white_wool");
        String initial = Tool.BRUSH.mode(null, null);
        var fresh = BrushSettings.defaults(initial, mix, 17);
        assertEquals("texture", fresh.mode());
        assertEquals("blend", fresh.pattern());
        assertEquals(100, fresh.intensity());
        assertEquals(70, fresh.tuning().weight());

        String paint = Tool.BRUSH.select(initial, "paint");
        var solid = BrushSettings.defaults(Tool.BRUSH.mode(paint, "texture"), mix, 17);
        assertEquals("paint", solid.mode());
        assertEquals(100, solid.intensity());
        var point = new Point(0, 0, 0);
        var surface = Map.of(point, new Cell("minecraft:white_wool", null));
        assertEquals(Map.of(point, "minecraft:red_wool"), Patterns.paint(surface, Map.of(), solid, p -> false));
        assertEquals("texture", Tool.BRUSH.select(paint, "next"));
    }

    @Test void freshMalletStartsWithOutlineAndCyclesThroughCircleAndExtrudeToRoof() {
        assertEquals("line", Tool.MALLET.mode(null, null));
        assertEquals("circle", Tool.MALLET.select("line", "next"));
        assertEquals("extrude", Tool.MALLET.select("circle", "next"));
        assertEquals("roof", Tool.MALLET.select("extrude", "next"));
        assertEquals("extrude", Tool.MALLET.mode("fill", null));
        assertThrows(IllegalStateException.class, () -> Tool.MALLET.select("extrude", "fill"));
        assertEquals("break", Tool.MALLET.select("roof", "next"));
        assertEquals("move", Tool.MALLET.select("break", "next"));
        assertEquals("line", Tool.MALLET.select("move", "next"));
    }

    @Test void shortcutsReturnToTheFirstModeAndBrushCyclingSkipsActionsAndPatterns() {
        assertEquals("outline", Tool.MALLET.shortcut());
        assertEquals("line", Tool.MALLET.select("roof", Tool.MALLET.shortcut()));
        assertEquals("line", Tool.MALLET.select("roof", "line"));
        assertEquals("paint", Tool.BRUSH.select("texture", Tool.BRUSH.shortcut()));
        assertEquals("texture", Tool.BRUSH.select("paint", "next"));
        assertEquals("paint", Tool.BRUSH.select("texture", "next"));
        for (String action : List.of("sample", "single", "gradient", "weather", "depth"))
            assertThrows(IllegalStateException.class, () -> Tool.BRUSH.select("paint", action));
        for (String removed : List.of("wall","single","opening","floor","edit"))
            assertThrows(IllegalStateException.class, () -> Tool.MALLET.select("line",removed));
    }

    @Test void decodedFlatPresetSuppliesTheModeUntilThePlayerChoosesAnother() {
        var flat = BrushSettings.defaults("paint", List.of("minecraft:red_wool"), 47923);
        var saved = BrushMemory.decode(new Gson().toJson(flat));
        assertEquals(flat, saved);
        assertEquals("paint", Tool.BRUSH.mode(null, saved.mode()));
        assertEquals("texture", Tool.BRUSH.mode("texture", saved.mode()));
        assertEquals("texture", Tool.BRUSH.mode(null, "gradient"));
        assertEquals("texture", Tool.BRUSH.mode(null, "weather"));
        assertEquals("paint", Tool.BRUSH.mode(null, "single"));
    }

    @Test void legacyPresetSurvivesSavingAndDeletingAnotherMixInItsMode() {
        var tag = new CompoundTag();
        var mix = List.of("minecraft:white_wool", "minecraft:red_wool");
        var gradient = BrushSettings.defaults("gradient", mix, 91);
        var paint = BrushSettings.defaults("paint", List.of("minecraft:blue_wool"), 32);
        tag.putString("block_and_brush:brush", new Gson().toJson(gradient));
        assertEquals(gradient, BrushMemory.read(tag, null));
        assertEquals(gradient, BrushMemory.read(tag, "texture"));
        assertNull(BrushMemory.read(tag, "paint"));
        BrushMemory.save(tag, paint);
        assertEquals(paint, BrushMemory.read(tag, null));
        assertEquals(gradient, BrushMemory.read(tag, "texture"));
        assertEquals(paint, BrushMemory.read(tag, "paint"));
        var weather = BrushSettings.defaults("weather", mix, 137);
        BrushMemory.save(tag, weather);
        assertEquals(weather, BrushMemory.read(tag, "texture"));
        BrushMemory.deleteMix(tag,paint);
        assertNull(BrushMemory.read(tag, "paint"));
        assertEquals(weather, BrushMemory.read(tag, null));
        BrushMemory.deleteMix(tag,weather);
        assertEquals(gradient, BrushMemory.read(tag, "texture"));
        assertEquals(gradient, BrushMemory.read(tag, null));
    }

    @Test void retiredDepthPresetsKeepOnlyAUsableColorTreatment() {
        var colors = List.of("minecraft:stone", "minecraft:tuff");
        var expected = BrushSettings.defaults("texture", colors, 63);
        var old = new Gson().toJsonTree(expected).getAsJsonObject();
        old.addProperty("mode", "depth");
        old.addProperty("pattern", "patches");
        old.addProperty("depth", 100);
        old.addProperty("mask", 1);
        old.addProperty("stairs", "missing:oak_stairs");
        old.addProperty("shape", "STAIRS");
        old.addProperty("preserveShape", true);
        assertEquals(expected, BrushMemory.decode(old.toString()));
        for (String key : List.of("brush_depth", "brush_lock_depth", "brush_mix_0")) {
            var tag = new CompoundTag();
            tag.putString("block_and_brush:" + key, old.toString());
            assertEquals(List.of(expected), BrushMemory.mixes(tag));
            assertTrue(BrushMemory.deleteMix(tag,expected));
            assertTrue(BrushMemory.mixes(tag).isEmpty());
        }
    }

    @Test void savedMixRestoresItsOwnDistributionAndOldBrushesKeepTheirCoverage() {
        var saved = new BrushSettings("gradient","horizontal",List.of("minecraft:stone","minecraft:tuff"),
                false,85,4,2,53,new BrushSettings.Tuning(55,2,0,true));
        var tag = new CompoundTag();
        BrushMemory.save(tag,saved);
        assertEquals(saved,BrushMemory.read(tag,"texture"));
        var legacy = new Gson().toJsonTree(saved).getAsJsonObject();
        legacy.remove("tuning");
        var loaded = BrushMemory.decode(legacy.toString());
        assertEquals(BrushSettings.Tuning.LEGACY,loaded.tuning());
        assertEquals(new BrushSettings.Tuning(70,1,1,true,true,false),loaded.resample(true).tuning());
        assertEquals(saved.intensity(),loaded.intensity());
        assertEquals(saved.mix(),loaded.mix());
        legacy.add("tuning",JsonParser.parseString("{\"weight\":110}"));
        assertNull(BrushMemory.decode(legacy.toString()));
    }

    @Test void orderedNineStopPalettesSurviveSaveWhileOlderGradientsRemainAutomatic() {
        var tag = new CompoundTag();
        var colors = List.of("minecraft:calcite","minecraft:birch_wood","minecraft:diorite",
                "minecraft:smooth_stone","minecraft:andesite","minecraft:stone",
                "minecraft:mossy_cobblestone","minecraft:tuff","minecraft:deepslate");
        var ramp = new BrushSettings("gradient","vertical",colors,false,100,3,4,8,new BrushSettings.Tuning(70,1,1,true,true));
        BrushMemory.save(tag,ramp);
        assertEquals(ramp,BrushMemory.read(tag,"texture"));

        var old = new Gson().toJsonTree(ramp).getAsJsonObject();
        old.getAsJsonObject("tuning").remove("ordered");
        var restored = BrushMemory.decode(old.toString());
        assertFalse(restored.tuning().ordered());
        assertTrue(restored.tuning().reversed());
    }

    @Test void savedDarkerMixKeepsItsPaletteAndModeWithoutRestoringTheBias() {
        var tag = new CompoundTag();
        var preset = BrushSettings.defaults("weather", List.of("minecraft:white_wool", "minecraft:blue_wool"), 137);
        var legacy = new Gson().toJsonTree(preset).getAsJsonObject();
        legacy.addProperty("darker", true);
        tag.putString("block_and_brush:brush", "texture");
        tag.putString("block_and_brush:brush_texture", legacy.toString());
        tag.putString("block_and_brush:brush_lock_texture", legacy.toString());
        var loaded = BrushMemory.read(tag, null);
        assertEquals(preset, loaded);
        assertFalse(loaded.darker());
        assertEquals(List.of(preset), BrushMemory.mixes(tag));
        assertTrue(BrushMemory.deleteMix(tag,preset));
        assertTrue(BrushMemory.mixes(tag).isEmpty());
        assertEquals("texture", Tool.BRUSH.mode(null, loaded.mode()));
        assertEquals("paint", Tool.BRUSH.mode("paint", loaded.mode()));
    }

    @Test void readsOnlyValidPresetsIncludingTheOriginalSeed() {
        var preset = new BrushSettings("texture", "patches", List.of("minecraft:red_wool", "minecraft:stone"),
                false, 48, 5, 6, Long.MIN_VALUE);
        String saved = new Gson().toJson(preset);
        assertEquals(preset, BrushMemory.decode(saved));
        assertNull(BrushMemory.decode("{}"));
        assertNull(BrushMemory.decode(saved.replace("patches", "unknown_pattern")));
        assertNull(BrushMemory.decode(saved + " ".repeat(2048)));
    }

    @Test void bothUpgradesHaveOneBrushInTheCenterAndOneResult() throws IOException {
        check("paintbrush", "minecraft:gold_ingot", "reinforced_paintbrush");
        check("reinforced_paintbrush", "minecraft:diamond", "masterwork_paintbrush");
    }

    private static void check(String source, String material, String target) throws IOException {
        var path = "/data/block_and_brush/recipe/" + target + ".json";
        try (var reader = new InputStreamReader(Objects.requireNonNull(BrushUpgradeTest.class.getResourceAsStream(path)),
                StandardCharsets.UTF_8)) {
            var recipe = JsonParser.parseReader(reader).getAsJsonObject();
            assertEquals("block_and_brush:brush_upgrade", recipe.get("type").getAsString());
            assertEquals(List.of(" M ", "MTM", " M "),
                    recipe.getAsJsonArray("pattern").asList().stream().map(JsonElement::getAsString).toList());
            var key = recipe.getAsJsonObject("key");
            assertEquals("block_and_brush:" + source, ingredient(key.get("T")));
            assertEquals(material, ingredient(key.get("M")));
            var result = recipe.getAsJsonObject("result");
            assertEquals("block_and_brush:" + target, result.get("id").getAsString());
            assertEquals(1, result.get("count").getAsInt());
        }
    }

    private static String ingredient(JsonElement value) {
        return value.isJsonObject() ? value.getAsJsonObject().get("item").getAsString() : value.getAsString();
    }
}
