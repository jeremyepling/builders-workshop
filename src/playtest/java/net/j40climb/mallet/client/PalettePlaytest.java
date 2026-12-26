package net.j40climb.mallet.client;

import static net.j40climb.mallet.client.BrushPlaytest.NOISE_TOGGLE_X;
import static net.j40climb.mallet.client.BrushPlaytest.PATTERN_Y;
import static net.j40climb.mallet.client.BrushPlaytest.SHUFFLE_Y;
import static net.j40climb.mallet.client.BrushPlaytest.SHUFFLE_X;
import static net.j40climb.mallet.client.BrushPlaytest.require;
import static net.j40climb.mallet.client.MalletWheelInput.screen;

import com.mojang.blaze3d.platform.InputConstants;
import com.mojang.blaze3d.platform.NativeImage;
import com.mojang.logging.LogUtils;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.function.Consumer;
import java.util.function.Supplier;
import net.j40climb.mallet.BrushMemory;
import net.j40climb.mallet.DimensionProbe;
import net.j40climb.mallet.ToolTarget;
import net.j40climb.mallet.WorkshopStates;
import net.j40climb.mallet.brush.BrushColor;
import net.j40climb.mallet.brush.BrushPreset;
import net.j40climb.mallet.brush.BrushPreview;
import net.j40climb.mallet.brush.BrushSettings;
import net.j40climb.mallet.brush.ColorMatch;
import net.j40climb.mallet.brush.PaletteBuilder;
import net.j40climb.mallet.brush.Pigments;
import net.j40climb.mallet.edit.Plan.Point;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.texture.TextureAtlas;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.FallingBlock;
import net.minecraft.world.level.block.ScaffoldingBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;

/** Build blank and windowed canvases, then drive the real picker, pattern strip and Apply. */
final class PalettePlaytest {
    private static final BlockPos CENTER = new BlockPos(7, 156, 14);
    private static final String DIRT_PATH = "minecraft:dirt_path";
    private static final int HALF_WIDTH = 15, HALF_HEIGHT = 8, CELLS = 31 * 17;
    private static final BlockState BACKDROP = WorkshopStates.decode("minecraft:black_concrete");
    private static final BlockState BLANK = WorkshopStates.decode("minecraft:magenta_concrete");
    private final BrushPlaytest test;
    private final int[][] stoneFaces = new int[7][256];
    private final List<String> stone = new ArrayList<>(7);
    private final Set<Map<Point, String>> layouts = new HashSet<>();
    private BrushPreview preview, original, stoneGradient, committed;
    private BrushPreview opening, patches, saved, kept;
    private long stoneSeed;
    private Set<String> supportedFaces;

    PalettePlaytest(BrushPlaytest test) {
        this.test = test;
    }

    void steps() {
        var atlas = new AtlasReload();
        test.client("read precomputed block sprite metadata before opening the Paintbrush", atlas::before);
        test.server("prepare the Creative palette studio in clear daylight", p -> {
            var level = PlaytestWorld.level(p);
            p.setGameMode(GameType.CREATIVE);
            p.setItemInHand(InteractionHand.OFF_HAND, ItemStack.EMPTY);
            p.inventoryMenu.broadcastChanges();
            PlaytestWorld.freezeTimeAndWeather(p);
            // The backdrop is one block behind the selection so it won't join the exposed plane.
            for (var pos : BlockPos.betweenClosed(CENTER.offset(-19, -11, 1), CENTER.offset(19, 11, 1)))
                level.setBlock(pos, BACKDROP, Block.UPDATE_CLIENTS);
            wallSupport(level, BACKDROP);
            level.setBlock(new BlockPos(7, 154, -5), Blocks.STONE.defaultBlockState(), Block.UPDATE_CLIENTS);
            return PlaytestWorld.teleport(p, level, 7.5, 155, -4.5, 0);
        });
        test.client("frame the 31 by 17 wall at eye level", mc -> {
            if (mc.gameMode.getPlayerMode() != GameType.CREATIVE || !mc.player.getOffhandItem().isEmpty()) return false;
            mc.options.fov().set(54);
            return true;
        });
        gradient("stone", "calcite", "tuff");
        patternWall("stone-patches", "patches");
        patternWall("stone-scatter", "random");
        patternWall("stone-blend", "blend");
        gradient("brown", "birch_planks", "dark_oak_wood");
        gradient("red", "red_wool", "nether_bricks");
        gradient("teal", "light_blue_concrete", "dark_prismarine");
        worldHistory();
        missingPalettes();
        compactPalettes();
        legacyCoverage();
        savedRows();
        shorterSavedRow();
        automaticAnchors();
        mixedWallSampling();
        freshSelectionSampling();
        savedSnapshots();
        pinkBlend();
        floatingPinkBlend();
        windowRunoff();
        floatingGround();
        test.select(0);
        floorClearance();
        var barrel = new DimensionProbe.BarrelHistory(new BlockPos(11, 155, -2));
        test.server("open barrel rollback, exact tool and vanilla spills, powered lamp and inert golem replay", barrel::advance);
        stockedPalette();
        test.client("reload resources and verify fresh block sprite metadata", atlas::reload);
        test.client("Palette Builder complete", mc -> screen(mc) == null && BrushTerrain.current() == null);
    }

    private record SpriteSnapshot(SwatchSprite contents, NativeImage image, SwatchSample sample,
                                  int frameWidth, int frameHeight) {}

    private static final class AtlasReload {
        private final Map<String, SpriteSnapshot> initial = new HashMap<>();
        private CompletableFuture<Void> pending;

        boolean before(Minecraft mc) {
            if (PlaytestWorld.loading(mc)) return false;
            for (String block : List.of("prismarine", "oak_leaves", "oak_planks")) initial.put(block, read(mc, block));
            var opaque = initial.get("oak_planks");
            require(!opaque.sample().transparent() && opaque.frameWidth() == opaque.image().getWidth()
                    && opaque.frameHeight() == opaque.image().getHeight(), "Need a static opaque sprite for the edge scan");
            double expected = opaqueEdgeRms(opaque.image());
            require(expected > 0 && Math.abs(expected - opaque.sample().edgeContrast()) < 1e-12,
                    "Sprite edge contrast differs from an independent neighbor scan: " + opaque.sample().edgeContrast()
                            + " versus " + expected);
            return true;
        }

        private static double opaqueEdgeRms(NativeImage image) {
            int width = image.getWidth(), height = image.getHeight();
            var tones = new Pigments.Tone[height][width];
            for (int y = 0; y < height; y++) for (int x = 0; x < width; x++) {
                tones[y][x] = Pigments.Tone.of(PlaytestFrame.pixel(image, x, y) & 0xffffff);
            }
            double squared = 0;
            for (int y = 0; y < height; y++) for (int x = 0; x < width - 1; x++)
                squared += ColorMatch.squared(tones[y][x], tones[y][x + 1]);
            for (int y = 0; y < height - 1; y++) for (int x = 0; x < width; x++)
                squared += ColorMatch.squared(tones[y][x], tones[y + 1][x]);
            long pairs = (long) (width - 1) * height + (long) width * (height - 1);
            return Math.sqrt(squared / pairs);
        }

        boolean reload(Minecraft mc) {
            if (pending == null) {
                if (PlaytestWorld.loading(mc) || screen(mc) != null || BrushTerrain.current() != null) return false;
                initial.forEach((block, old) -> require(read(mc, block).sample() == old.sample(),
                        "Brush use replaced cached metadata for " + block));
                pending = mc.reloadResourcePacks();
                return false;
            }
            if (!pending.isDone()) return false;
            pending.join();
            if (PlaytestWorld.loading(mc)) return false;
            initial.forEach((block, old) -> {
                var fresh = read(mc, block);
                require(fresh.contents() != old.contents() && fresh.image() != old.image()
                        && fresh.sample() != old.sample(), "Reload retained stale sprite data for " + block);
                require(fresh.sample().equals(old.sample()), "Unchanged resource measured differently for " + block);
            });
            return true;
        }

        // Read the atlas directly. Querying a brush swatch first could hide lazy initialization.
        private static SpriteSnapshot read(Minecraft mc, String block) {
            var id = Identifier.parse("minecraft:block/" + block);
            //? if >=26.1 {
            var contents = mc.getAtlasManager().getAtlasOrThrow(net.minecraft.data.AtlasIds.BLOCKS).getSprite(id).contents();
            //?} else {
            /*var contents = mc.getTextureAtlas(TextureAtlas.LOCATION_BLOCKS).apply(id).contents();
            *///?}
            require(id.equals(contents.name()), "Missing block sprite " + id);
            var sprite = (SwatchSprite) (Object) contents;
            var sample = sprite.workshop$metadata();
            require(sample != null && sample == sprite.workshop$metadata(), "Missing or unstable metadata for " + id);
            var image = sprite.workshop$originalImage();
            long area = (long) image.getWidth() * image.getHeight();
            require(area > 0 && sample.pixelCount() == area && validEdgeContrast(sample.edgeContrast()),
                    "Invalid sprite measurement for " + id + ": " + sample);
            if (block.equals("prismarine"))
                require(area > (long) contents.width() * contents.height(), "Expected animated prismarine sheet");
            return new SpriteSnapshot(sprite, image, sample, contents.width(), contents.height());
        }
    }

    private static boolean validEdgeContrast(double edge) {
        return Double.isFinite(edge) && edge >= 0;
    }

    private static Iterable<BlockPos> wall() {
        return BlockPos.betweenClosed(CENTER.offset(-HALF_WIDTH, -HALF_HEIGHT, 0), CENTER.offset(HALF_WIDTH, HALF_HEIGHT, 0));
    }

    private static void wallSupport(Level level, BlockState state) {
        // Cover the fronts of the support blocks so they do not join the exposed wall.
        for (var pos : BlockPos.betweenClosed(CENTER.offset(-HALF_WIDTH, -HALF_HEIGHT - 1, -1),
                CENTER.offset(HALF_WIDTH, -HALF_HEIGHT - 1, 0)))
            level.setBlock(pos, state, Block.UPDATE_CLIENTS);
    }

    private void canvas(String name) {
        test.server("reset the blank canvas for " + name, p -> {
            for (var pos : wall()) p.level().setBlock(pos, BLANK, Block.UPDATE_CLIENTS);
            return true;
        });
        test.select(0);
        test.client("aim at the blank wall for " + name, mc -> {
            var hit = ToolTarget.pick(mc.player);
            if (hit == null || !hit.getBlockPos().equals(CENTER) || !matches(mc.level, null)) return false;
            PlaytestFrame.hideGui(mc, false);
            return true;
        });
        test.openEditor();
        test.client("remember the initial " + name + " draft", mc -> {
            preview = ((BrushScreen) screen(mc)).preview();
            if (name.equals("stone")) {
                automaticBlend(preview, "minecraft:magenta_concrete", false);
                opening = preview;
            }
            PlaytestInput.move(mc, 300, 150);
            return true;
        });
    }

    // Consume only a fresh server answer. Reusing the previous frame could make Previous appear to work.
    private void revision(String name, Consumer<BrushPreview> check) {
        test.client(name, mc -> {
            var next = ((BrushScreen) screen(mc)).preview();
            if (next.id() == preview.id()) return false;
            check.accept(next);
            preview = next;
            return true;
        });
    }

    private void gradient(String name, String start, String end) {
        boolean first = name.equals("stone");
        String from = "minecraft:" + start, to = "minecraft:" + end;
        var expected = first ? stone : new ArrayList<String>(7);
        canvas(name);
        if (first) {
            test.client("the fresh Creative brush opens on Blend with five swatches", mc -> {
                require(Component.translatable("brush.block_and_brush.pattern").getString().equals("Pattern")
                        && Component.translatable("brush.block_and_brush.palette").getString().equals("Palette"),
                        "Expected singular Pattern and Palette headers");
                require(opening.settings().pattern().equals("blend") && opening.settings().mix().size() == 5,
                        "Wrong opening brush: " + opening.settings());
                return true;
            });
            int[] ticks = {0};
            test.client("let the held item name fade before capturing Blend", mc -> ++ticks[0] >= 45);
            clearFeedback();
            test.frame("palette-opening-blend", image -> BrushPlaytest.home(image) && distinctIcons(image)
                    && BrushPlaytest.gray(image, 42, 70, 0x20) && blankSizeControls(image) && idleEmptySwatches(image)
                    && sameShuffleIcons(image)
                    && savedStar(image, 0xf5f5f5)
                    && undoButton(image, false));
            previewSlotHover();
            test.client("the opening Blend shows one editable palette and no locks", mc -> {
                var editor = (BrushScreen) screen(mc);
                require(!PlaytestInput.click(editor, 34 * editor.scale(), 77 * editor.scale()),
                        "The plain Palette heading still opens Edit");
                require(editor.selectedSaved() == -1 && editor.savedCount() == 0
                        && editor.workingColors().equals(opening.settings().paletteStrip())
                        && new HashSet<>(editor.workingColors()).size() == 5, "Wrong opening Blend palette");
                return true;
            });
            patternStrip();
            editControls();
            searchControls();
        }
        pattern("vertical");
        // Each freshly opened surface starts with its own sampled palette.
        if (first) {
            test.emptySwatch("click an empty slot beyond the end of the working strip", 8);
            test.frame("palette-empty-swatch-editor", image -> BrushPlaytest.subpage(image)
                    && BrushPlaytest.mint(image, 95, 56) && BrushPlaytest.gray(image, 104, 56, 0x39));
            test.back("cancel the empty swatch without adding a color");
            unchangedPreview();
        }
        appendMaterial(5, "minecraft:andesite");
        test.swatch("target the sixth color before unpinning it for Gradient", 5);
        test.click("unpin the sixth color", BrushPlaytest.cellCenter(5), 56);
        test.back("return after unpinning the sixth color");
        appendMaterial(6, to);
        pinMaterial(0, from);
        appendMaterial(7, "minecraft:black_concrete");
        test.removeSwatch("remove the newly pinned eighth swatch", 7);
        revision("removing the eighth swatch preserves the previous seven colors", next -> {
            var strip = preview.settings().paletteStrip().subList(0, 7);
            require(next.settings().equals(preview.settings().withColors(strip)), "Removal moved an earlier swatch");
            verifyTerrain(next);
        });
        test.client("both endpoints remain pinned after removing a different pin", mc -> {
            var editor = (BrushScreen) screen(mc);
            require(editor.pinned(0) && editor.pinned(6) && !editor.pinned(5), "Removal lost or moved a pin");
            return true;
        });
        test.click("regenerate the unpinned interior between the two endpoints", SHUFFLE_X, SHUFFLE_Y);
        revision("receive seven live Gradient stops for " + name, next -> {
            var settings = next.settings();
            var live = settings.mix();
            var faces = gradientFaces(next);
            boolean generated = java.util.stream.IntStream.rangeClosed(1, 16).anyMatch(seed -> live.equals(
                    PaletteBuilder.generate(from, to, 7, seed, Map.of(0, from, 6, to), Set.of(), true,
                            1, 1, faces, PaletteBuilder.Scheme.GRADIENT)));
            require(settings.tuning().ordered() && generated && new HashSet<>(live).size() == 7
                    && live.getFirst().equals(from) && live.getLast().equals(to)
                    && settings.equals(preview.settings().withColors(live)), "Wrong live Gradient settings: " + settings);
            expected.addAll(live);
        });
        if (first) {
            pattern("patches");
            test.click("star the original Patches palette", BrushPlaytest.SAVE_X, BrushPlaytest.SAVED_Y);
            revision("save Patches without editing the preview", next -> {
                patches = preview;
                require(next.settings().pattern().equals("patches"), "Expected the chosen Patches pattern");
                samePreview(patches, next);
            });
            test.server("the brush carries one complete Patches palette", p -> checkMemory(p, patches));
            suggestionHistory();
        }
        pattern("vertical");
        if (first) {
            captureSidebar();
            checkHistory();
        }
        apply(name, expected, true);
    }

    private static boolean blankSizeControls(NativeImage image) {
        for (int y = 130; y < 138; y++) for (int x = 96; x < 172; x++)
            if (!BrushPlaytest.gray(image, x, y, 0x20)) return false;
        return true;
    }

    private static boolean idleEmptySwatches(NativeImage image) {
        for (int slot = 5; slot < 9; slot++) {
            if (!BrushPlaytest.gray(image, 14 + slot * 18, 119, 0x39)) return false;
        }
        return true;
    }

    private static boolean sameShuffleIcons(NativeImage image) {
        int ink = 0;
        for (int y = -4; y < 4; y++) for (int x = -4; x < 4; x++) {
            int palette = sidebarPixel(image, SHUFFLE_X + x, SHUFFLE_Y + y);
            if (palette != sidebarPixel(image, SHUFFLE_X + x, PATTERN_Y + y)) return false;
            if (palette == 0xf5f5f5) ink++;
        }
        return ink > 5;
    }

    private static boolean savedStar(NativeImage image, int ink) {
        return sidebarPixel(image, 161, 146) == 0x202020 && sidebarPixel(image, 165, 149) == ink
                && sidebarPixel(image, 163, 146) == ink && sidebarPixel(image, 159, 149) == ink;
    }

    private static boolean blankPatternCommand(NativeImage image, int center) {
        for (int y = PATTERN_Y - 4; y < PATTERN_Y + 4; y++) {
            for (int x = center - 4; x < center + 4; x++) {
                if (!BrushPlaytest.gray(image, x, y, 0x20)) return false;
            }
        }
        return true;
    }

    private void previewSlotHover() {
        hoverPalettePoint("hover only Shuffle", SHUFFLE_X, SHUFFLE_Y);
        test.frame("palette-opening-shuffle-hover", image -> BrushPlaytest.home(image)
                && BrushPlaytest.gray(image, 119, 77, 0x52) && BrushPlaytest.gray(image, 137, 77, 0x20)
                && tooltip(image, SHUFFLE_Y));
        hoverPalettePoint("hover an occupied swatch that can be removed", BrushPlaytest.cellCenter(2), BrushPlaytest.WORKING_Y);
        test.frame("palette-working-swatch-remove-hover", image -> BrushPlaytest.home(image)
                && BrushPlaytest.gray(image, 41, 119, 0xf5) && tooltip(image, 141));
        hoverPalettePoint("hover the ninth empty swatch", BrushPlaytest.cellCenter(8), BrushPlaytest.WORKING_Y);
        test.frame("palette-empty-swatch-hover", image -> BrushPlaytest.home(image)
                && BrushPlaytest.gray(image, 158, 119, 0x52) && tooltip(image, 119));
        hoverPalettePoint("move away from the palette controls", 300, 150);
    }

    private void hoverPalettePoint(String action, int x, int y) {
        test.client(action, mc -> {
            var editor = (BrushScreen) screen(mc);
            PlaytestInput.move(mc, x * editor.scale(), y * editor.scale());
            return true;
        });
    }

    // Sample the full sprite without its colored selection border. Only Solid is uniformly gray.
    private static boolean distinctIcons(NativeImage image) {
        if (image.getWidth() != 1280 || image.getHeight() != 720) return false;
        var icons = new HashSet<List<Integer>>();
        for (int i = 0; i < 8; i++) {
            var pixels = new ArrayList<Integer>(256);
            int darkest = 255, lightest = 0;
            for (int y = 43; y <= 58; y++) for (int x = 6; x <= 21; x++) {
                int rgb = PlaytestFrame.pixel(image, 2 * (x + 18 * i), 2 * y);
                int r = rgb >> 16 & 255, g = rgb >> 8 & 255, b = rgb & 255;
                if (Math.max(r, Math.max(g, b)) - Math.min(r, Math.min(g, b)) > 4) return false;
                int shade = (r + g + b) / 3;
                if (shade < 0x27 - 4 || shade > 0xe5 + 4) return false;
                darkest = Math.min(darkest, shade);
                lightest = Math.max(lightest, shade);
                pixels.add(shade);
            }
            if (!icons.add(pixels)) return false;
            if (BrushPlaytest.PATTERNS.get(i).equals("flat")) {
                if (lightest - darkest > 4 || darkest < 0x93 - 4 || lightest > 0x93 + 4) return false;
            } else if (lightest - darkest < 32) return false;
        }
        return true;
    }

    private void selectSwatch(int slot) {
        test.click("target swatch " + slot + " in the inline color editor", BrushPlaytest.cellCenter(slot), 56);
        test.client("targeting a swatch only changes the browser selection", mc -> {
            var editor = (BrushScreen) screen(mc);
            require(editor.editingSwatch() == slot && editor.workingColors().get(slot).equals(BrushPlaytest.selectedColor(editor))
                    && preview.equals(editor.preview()), "Wrong editor target " + slot);
            verifyTerrain(preview);
            return true;
        });
    }

    private void replaceFromMap(int slot, boolean withinGroup) {
        var chosen = new String[1];
        var click = new GridClick();
        test.client("choose a different visible tile without changing the target", mc -> {
            var editor = (BrushScreen) screen(mc);
            require(editor.editingSwatch() == slot, "The previous choice lost the targeted swatch");
            if (withinGroup) {
                for (int i = 0; i < editor.colorSlots(); i++) {
                    String id = editor.colorBlock(i);
                    if (id == null || editor.workingColors().contains(id) || isFalling(id)
                            || editor.colorGroup(id) != editor.activeColorGroup() || !fullyVisible(editor, i)) continue;
                    chosen[0] = id;
                    return click.choose(editor, i);
                }
                throw new AssertionError("No distinct member for slot " + slot);
            }
            int height = Math.min(12, 48 / Math.clamp(editor.atlasRows(), 1, ATLAS_ROWS));
            for (int row = 0; row < editor.atlasRows(); row++) {
                for (int column = 0; column < COLUMNS; column++) {
                    int group = row * COLUMNS + column;
                    String id = editor.atlasBlock(group);
                    if (id == null || editor.workingColors().contains(id) || isFalling(id)) continue;
                    if (editor.colorMembers(group).stream().noneMatch(other -> !other.equals(id)
                            && !editor.workingColors().contains(other) && !isFalling(other)
                            && editor.colorGroup(other) == group)) continue;
                    chosen[0] = id;
                    require(PlaytestInput.click(editor, BrushPlaytest.atlasCenter(editor, group) * editor.scale(),
                            (90 + row * height + height / 2) * editor.scale()), "Ignored atlas choice " + id);
                    return true;
                }
            }
            throw new AssertionError("No distinct representative for slot " + slot);
        });
        revision("change only swatch " + slot + " without rerolling any other slot", next -> {
            var expected = new ArrayList<>(preview.settings().paletteStrip());
            expected.set(slot, chosen[0]);
            require(next.settings().equals(preview.settings().withColors(expected))
                    && !next.blocks().equals(preview.blocks()), "Unexpected slot edit " + next.settings());
            verifyTerrain(next);
        });
        test.client("the chosen face stays selected and is pinned in the selected slot", mc -> {
            var editor = (BrushScreen) screen(mc);
            require(editor.editingSwatch() == slot && editor.pinned(slot)
                    && chosen[0].equals(BrushPlaytest.selectedColor(editor)) && editor.workingColors().equals(preview.settings().paletteStrip()),
                    "Lost the pin or inline browser target");
            if (withinGroup) click.verify(editor);
            PlaytestInput.move(mc, 300, 150);
            return true;
        });
        if (withinGroup) test.frame("palette-edit-swatch-member", image ->
                BrushPlaytest.subpage(image) && click.grid.highlight(image));
    }

    static void typeSearch(BrushScreen editor, String text) {
        for (char c : text.toCharArray()) {
            //? if >=26.1 {
            require(editor.charTyped(new net.minecraft.client.input.CharacterEvent(c)), "Ignored search character " + c);
            //?} else {
            /*require(editor.charTyped(c, 0), "Ignored search character " + c);
            *///?}
        }
    }

    private void searchControls() {
        openColor("open Automatic palette to search outside the magenta group");
        test.click("focus block search", 40, 78);
        var start = new double[2];
        test.client("hold W while entering a search character", mc -> {
            var editor = (BrushScreen) screen(mc);
            start[0] = mc.player.getX();
            start[1] = mc.player.getZ();
            PlaytestInput.press(editor, InputConstants.KEY_W);
            typeSearch(editor, "w");
            return true;
        });
        int[] ticks = {0};
        test.client("typing WASD must not move the player or change the preview", mc -> {
            var editor = (BrushScreen) screen(mc);
            require(!mc.options.keyUp.isDown() && Math.abs(mc.player.getX() - start[0]) < .001
                    && Math.abs(mc.player.getZ() - start[1]) < .001, "W moved the player during search");
            if (++ticks[0] < 5) return false;
            PlaytestInput.release(editor, InputConstants.KEY_W);
            int[] keys = {InputConstants.KEY_A, InputConstants.KEY_S, InputConstants.KEY_D};
            for (int i = 0; i < keys.length; i++) {
                PlaytestInput.press(editor, keys[i]);
                typeSearch(editor, "asd".substring(i, i + 1));
                require(!mc.options.keyLeft.isDown() && !mc.options.keyDown.isDown() && !mc.options.keyRight.isDown(),
                        "Movement key reached the player while searching");
                PlaytestInput.release(editor, keys[i]);
            }
            require(editor.searchText().equals("wasd") && editor.preview().equals(preview), "Search altered the draft");
            return true;
        });
        test.client("Escape clears the search without closing the editor", mc -> {
            var editor = (BrushScreen) screen(mc);
            PlaytestInput.press(editor, InputConstants.KEY_ESCAPE);
            PlaytestInput.release(editor, InputConstants.KEY_ESCAPE);
            require(screen(mc) == editor && editor.searchText().isEmpty() && editor.editingAutomatic() && editor.editingSwatch() == 0
                    && editor.preview().equals(preview), "Escape left the editor or kept the query");
            return true;
        });
        test.click("focus search again", 40, 78);
        test.client("clear stone with one X click before the next frame", mc -> {
            var editor = (BrushScreen) screen(mc);
            typeSearch(editor, "stone");
            require(editor.searchText().equals("stone"), "Expected stone before X, got '" + editor.searchText() + "'");
            boolean handled = PlaytestInput.click(editor, 164 * editor.scale(), 78 * editor.scale());
            require(handled && screen(mc) == editor && editor.searchText().isEmpty() && editor.preview().equals(preview),
                    "First X click handled=" + handled + ", sameEditor=" + (screen(mc) == editor)
                            + ", searchText='" + editor.searchText() + "', previewUnchanged=" + editor.preview().equals(preview)
                            + ", revision=" + editor.preview().id() + " (expected " + preview.id() + ")");
            return true;
        });
        var layouts = new ArrayList<List<String>>();
        searchDiorite(-1, layouts);
        test.swatch("search for a replacement in the third swatch", 2);
        searchDiorite(2, layouts);
        searchExtended(null);
    }

    private void searchExtended(String color) {
        boolean wool = color != null;
        String query = wool ? color + " wool" : "minecraft";
        var before = new BrushPreview[1];
        openColor("open the opaque browser for " + query);
        test.click("focus block search for " + query, 40, 78);
        test.client("enter " + query, mc -> {
            var editor = (BrushScreen) screen(mc);
            before[0] = preview;
            require(!editor.transparentBlocks(), "Expected the default opaque browser");
            typeSearch(editor, query);
            PlaytestInput.move(mc, 300, 150);
            return true;
        });
        String[] chosen = new String[1];
        // The editor builds the search index and hit regions when it draws the first results.
        test.frame(wool ? "palette-search-" + color + "-wool-query" : "palette-search-extended",
                BrushPlaytest::subpage);
        if (!wool) {
            test.client("wheel over the new search rows above the footer", mc -> {
                var editor = (BrushScreen) screen(mc);
                chosen[0] = editor.searchResult(9);
                require(chosen[0] != null && editor.mouseScrolled(89 * editor.scale(),
                        (editor.panelHeight() - 35) * editor.scale(), 0, -1), "Search did not accept the wheel");
                return true;
            });
        }
        int[] target = new int[3];
        test.client("locate the " + (wool ? query : "partly visible last row") + " result", mc -> {
            var editor = (BrushScreen) screen(mc);
            require(editor.searchText().equals(query) && editor.preview().equals(preview),
                    "Searching changed the palette or query: '" + editor.searchText() + "'");
            if (wool) {
                chosen[0] = "minecraft:" + color + "_wool";
                require(chosen[0].equals(editor.searchResult(0)) && fullyVisible(editor, 0),
                        "Expected visible " + chosen[0] + " first for '" + editor.searchText()
                                + "', got " + editor.searchResult(0));
                target[0] = editor.colorX(0);
                target[1] = editor.colorY(0);
                return true;
            }
            require(chosen[0].equals(editor.searchResult(0)), "Search did not scroll by one row");
            int bottom = editor.panelHeight() - 27;
            int row = (bottom - 143) / 18;
            for (int i = row * 9; i < row * 9 + 9; i++) {
                String id = editor.searchResult(i);
                if (id == null || editor.workingColors().contains(id) || isFalling(id)) continue;
                int y = editor.colorY(i);
                require(y >= 304 && y < bottom && y + 18 > bottom, "Expected a clipped result at the divider");
                chosen[0] = id;
                target[0] = editor.colorX(i);
                target[1] = y;
                target[2] = bottom;
                return true;
            }
            throw new AssertionError("Missing extended search results");
        });
        if (wool) test.frame("palette-search-" + color + "-wool-result", image -> {
            int x = target[0], y = target[1];
            if (!BrushPlaytest.gray(image, x, y, 0x39)) return false;
            for (int i = x + 2; i < x + 16; i++)
                if (!BrushPlaytest.gray(image, i, y + 9, 0x39) && !BrushPlaytest.gray(image, i, y + 9, 0x20)) return true;
            return false;
        });
        else test.frame("palette-search-clipped", image -> {
            int x = target[0], y = target[1], divider = target[2];
            // The tile border extends one pixel left of the footer rule.
            if (!BrushPlaytest.gray(image, x, divider - 1, 0x39)
                    || !BrushPlaytest.gray(image, x + 1, divider, 0x47)
                    || !BrushPlaytest.gray(image, x, divider + 1, 0x20)) return false;
            for (int i = x + 1; i < x + 17; i++)
                if (!BrushPlaytest.gray(image, i, y + 4, 0x39) && !BrushPlaytest.gray(image, i, y + 4, 0x20)) return true;
            return false;
        });
        test.client("click the visible part of the " + query + " result", mc -> {
            var editor = (BrushScreen) screen(mc);
            require(wool ? clickColor(editor, 0) : PlaytestInput.click(editor, (target[0] + 9) * editor.scale(),
                    ((target[1] + target[2]) / 2) * editor.scale()), "Ignored search result for " + query);
            return true;
        });
        revision("apply the exact result from " + query, next -> {
            colorRevision(next);
            require(chosen[0].equals(next.settings().mix().getFirst()), "Wrong block selected from search");
        });
        var grid = new GridProof();
        test.client("reveal the group selected by " + query, mc -> {
            var editor = (BrushScreen) screen(mc);
            require(editor.searchText().isEmpty() && chosen[0].equals(BrushPlaytest.selectedColor(editor)),
                    "Search did not reveal the chosen block");
            grid.read(editor, false);
            if (wool) checkWoolColumn(editor, color);
            if ("magenta".equals(color)) {
                logOpaqueGroups(editor);
                var slots = new ArrayList<String>();
                for (int i = 0; i < editor.colorSlots(); i++) if (editor.colorBlock(i) != null)
                    slots.add(i + "=" + editor.colorBlock(i) + "@" + editor.colorX(i) + "," + editor.colorY(i));
                LogUtils.getLogger().info("Magenta slots {}", String.join(" ", slots));
            }
            PlaytestInput.move(mc, 300, 150);
            return true;
        });
        test.frame(wool ? "palette-search-" + color + "-wool" : "palette-search-extended-selected",
                image -> BrushPlaytest.automaticEditor(image) && grid.highlight(image)
                        && (!wool || grid.firstRowVisible(image)));
        leaveColor("return from the " + query + " result");
        test.previous("undo the " + query + " result");
        revision("restore the opening palette after " + query, next -> samePreview(before[0], next));
    }

    private static void checkWoolColumn(BrushScreen editor, String color) {
        int column = switch (color) {
            case "red" -> 1;
            case "black" -> 0;
            case "magenta" -> 6;
            case "brown" -> 2;
            default -> throw new AssertionError(color);
        };
        var layout = gridLayout(editor);
        var seen = new HashSet<String>();
        for (String id : layout) if (id != null)
            require(seen.add(id), "Repeated " + color + " face " + id);
        var candidates = new HashSet<String>();
        for (int i = 0; i < editor.atlasRows() * COLUMNS; i++) candidates.addAll(editor.colorMembers(i));
        var expected = hueFaces(editor, column, candidates);
        require(seen.equals(expected), "Incomplete " + color + " hue grid");
        if (column == 1) require(seen.containsAll(List.of("minecraft:red_wool", "minecraft:red_nether_bricks",
                "minecraft:nether_quartz_ore", "minecraft:nether_gold_ore")), "Missing red block in " + seen);
        if (column == 0) require(seen.contains("minecraft:sculk")
                && editor.colorGroup("minecraft:sculk") == editor.activeColorGroup(), "Sculk is missing from black");
    }

    private void resizeBrowser(int width, int height) {
        test.client("resize the hidden picker to " + width + " by " + height, mc -> {
            PlaytestFrame.resize(mc, width, height);
            return true;
        });
        test.client("wait for the picker viewport to settle", mc -> screen(mc) instanceof BrushScreen editor
                && editor.width == width / 2 && editor.height == height / 2);
    }

    private void searchDiorite(int slot, List<List<String>> layouts) {
        String id = "minecraft:diorite", name = slot < 0 ? "base" : "swatch";
        int targetSlot = Math.max(0, slot);
        test.client("the " + name + " search starts clear in a different hue", mc -> {
            var editor = (BrushScreen) screen(mc);
            require(editor.searchText().isEmpty() && editor.editingAutomatic() == (slot < 0)
                    && editor.editingSwatch() == targetSlot && editor.preview().equals(preview)
                    && editor.activeColorGroup() != editor.colorGroup(id),
                    "Wrong initial " + name + " search state: searchText='" + editor.searchText()
                            + "', editingSwatch=" + editor.editingSwatch() + " (expected " + targetSlot + ")"
                            + ", previewUnchanged=" + editor.preview().equals(preview)
                            + ", revision=" + editor.preview().id() + " (expected " + preview.id() + ")"
                            + ", activeGroup=" + editor.activeColorGroup() + ", dioriteGroup=" + editor.colorGroup(id));
            return true;
        });
        test.click("focus " + name + " search", 40, 78);
        test.client("search for diorite", mc -> {
            var editor = (BrushScreen) screen(mc);
            typeSearch(editor, "diorite");
            require(editor.searchText().equals("diorite"), "Incomplete diorite search");
            PlaytestInput.move(mc, 300, 150);
            return true;
        });
        test.frame("palette-search-" + name + "-results", BrushPlaytest::subpage);
        test.client("click the exact Diorite result for " + name, mc -> {
            var editor = (BrushScreen) screen(mc);
            require(editor.preview().equals(preview), "Typing committed a block");
            new GridProof().read(editor, true);
            int found = -1;
            for (int i = 0; i < searchSlots(editor); i++) {
                String result = editor.searchResult(i);
                if (result == null) continue;
                require(Pigments.swatch(result).contains("diorite"), "Unrelated result for diorite: " + result);
                if (id.equals(result)) found = i;
            }
            require(found >= 0, "Diorite missing from search");
            require(clickColor(editor, found), "Ignored Diorite search result for " + name);
            return true;
        });
        revision("apply only the searched " + name + " to the live preview", next -> {
            if (slot < 0) {
                colorRevision(next);
                require(id.equals(next.settings().mix().getFirst()), "Search did not regenerate from Diorite");
            } else {
                var expected = new ArrayList<>(preview.settings().paletteStrip());
                expected.set(slot, id);
                require(next.settings().equals(preview.settings().withColors(expected))
                        && !next.blocks().equals(preview.blocks()), "Search changed other swatches");
                verifyTerrain(next);
            }
        });
        var grid = new GridProof();
        test.client("show the Diorite group and clear the " + name + " query", mc -> {
            var editor = (BrushScreen) screen(mc);
            int group = editor.colorGroup(id);
            require(editor.searchText().isEmpty() && editor.editingAutomatic() == (slot < 0)
                    && editor.editingSwatch() == targetSlot && editor.activeColorGroup() == group
                    && group >= 0 && group / COLUMNS < editor.atlasRows()
                    && id.equals(BrushPlaytest.selectedColor(editor)) && editor.workingColors().equals(preview.settings().paletteStrip()),
                    "Search failed to restore the selected tile in its group");
            if (slot < 0) require(id.equals(editor.colorBase()), "Diorite did not become the base");
            for (int i = 0; i < editor.workingColors().size(); i++)
                require(editor.pinned(i) == (i == 0 || i == targetSlot), "Wrong pin after search at " + i);
            layouts.add(gridLayout(editor));
            require(layouts.getFirst().equals(layouts.getLast()), "Editor modes disagree on the Diorite grid");
            grid.read(editor, false);
            PlaytestInput.move(mc, 300, 150);
            return true;
        });
        test.frame("palette-search-" + name + "-selected", image -> BrushPlaytest.subpage(image)
                && grid.highlight(image) && (slot < 0 || BrushPlaytest.mint(image, 54, 50)));
        leaveColor("return home after searching the " + name);
        test.previous("undo the searched " + name);
        revision("restore the initial magenta preview after search", next -> samePreview(opening, next));
    }

    private void logOpaqueGroups(BrushScreen editor) {
        var faces = new SwatchFace(preview, false);
        for (String block : List.of("sculk", "pink_wool", "magenta_wool", "copper_block", "red_wool", "nether_quartz_ore")) {
            String id = "minecraft:" + block;
            int group = editor.colorGroup(id);
            require(group >= 0, "Missing opaque group for " + id);
            var shown = editor.colorMembers(group).stream().filter(face -> editor.colorGroup(face) == group).sorted().toList();
            LogUtils.getLogger().info("Opaque color {} group {} tile {} visible {}", id, group,
                    editor.atlasBlock(group), String.join(",", shown));
        }
        for (String id : List.of("minecraft:nether_quartz_ore", "minecraft:sculk"))
            LogUtils.getLogger().info("Opaque sample {} main {} measurements {}", id,
                    BrushColor.MAIN.tone(faces, id), faces.measured(id));
    }

    private void editControls() {
        test.client("both editor views use the Edit block heading", mc -> {
            require(Component.translatable("brush.block_and_brush.edit_block").getString().equals("Edit block"),
                    "Wrong Edit block title");
            return true;
        });
        openColor("the first A tile opens its automatic swatch picker");
        test.frame("palette-automatic-editor", PalettePlaytest::editPage);
        leaveColor("return to the working strip before choosing an individual swatch");
        test.swatch("open the strip editor on the second swatch", 1);
        selectSwatch(2);
        test.click("focus the swatch search before switching hue", 40, 78);
        test.client("start a query without changing the targeted swatch", mc -> {
            var editor = (BrushScreen) screen(mc);
            typeSearch(editor, "wool");
            require(editor.searchText().equals("wool") && editor.preview().equals(preview), "Search changed the swatch");
            return true;
        });
        test.frame("palette-search-before-atlas", BrushPlaytest::subpage);
        replaceFromMap(2, false);
        var first = new BrushPreview[1];
        var grid = new GridProof();
        test.client("the selected pin is the only new pin", mc -> {
            var editor = (BrushScreen) screen(mc);
            first[0] = preview;
            require(editor.searchText().isEmpty(), "Clicking the hue map kept the search query");
            grid.read(editor, false);
            for (int i = 0; i < editor.workingColors().size(); i++)
                require(editor.pinned(i) == (i == 0 || i == 2), "Wrong pin at " + i);
            return true;
        });
        test.frame("palette-edit-swatch", image -> BrushPlaytest.subpage(image) && grid.highlight(image)
                && BrushPlaytest.gray(image, 5, 56, 0x20) && BrushPlaytest.mint(image, 41, 56)
                && BrushPlaytest.mint(image, 54, 50));
        replaceFromMap(2, true);
        leaveColor("keep the second replacement and return home");
        test.editPalette();
        test.client("targeting A keeps the pinned palette and selects its first swatch", mc -> {
            var editor = (BrushScreen) screen(mc);
            require(editor.editingAutomatic() && editor.editingSwatch() == 0 && editor.pinned(2)
                    && editor.workingColors().getFirst().equals(BrushPlaytest.selectedColor(editor))
                    && editor.preview().equals(preview), "A selection changed the pinned preview");
            return true;
        });
        leaveColor("finish editing the pinned swatch");
        test.previous("undo only the second replacement");
        revision("recover the first pinned replacement", next -> samePreview(first[0], next));
        test.previous("undo the first replacement");
        revision("recover the exact opening Blend", next -> samePreview(opening, next));
        test.client("undo removed the temporary pin", mc -> !((BrushScreen) screen(mc)).pinned(2));
    }

    private void patternStrip() {
        var drafts = new ArrayDeque<BrushPreview>();
        for (int index : new int[]{1, 2, 3, 4, 5, 6, 7, 0}) {
            var name = BrushPlaytest.PATTERNS.get(index);
            test.client("hover " + name + " on the pattern strip", mc -> {
                var editor = (BrushScreen) screen(mc);
                PlaytestInput.move(mc, BrushPlaytest.cellCenter(index) * editor.scale(), 51 * editor.scale());
                return true;
            });
            test.frame("palette-icon-" + name, image -> BrushPlaytest.home(image) && tooltip(image, 51));
            test.pattern(name);
            revision("select " + name + " from the pattern strip", next -> {
                drafts.push(preview);
                require(selected(next.settings(), name) && next.settings().seed() == opening.settings().seed()
                        && next.settings().paletteStrip().equals(opening.settings().paletteStrip()),
                        "Wrong pattern, colors or seed from " + name + ": " + next.settings());
                verifyTerrain(next);
            });
            test.client("keep the sampled pin when selecting " + name, mc -> {
                var editor = (BrushScreen) screen(mc);
                checkAutomaticPins(editor, 1);
                PlaytestInput.move(mc, 300, 150);
                return true;
            });
            if (name.equals("flat") || name.equals("random")) {
                boolean solid = name.equals("flat");
                test.frame(solid ? "palette-solid-home" : "palette-random-pattern-commands",
                        image -> BrushPlaytest.home(image) && blankPatternCommand(image, NOISE_TOGGLE_X)
                                && (solid ? blankPatternCommand(image, SHUFFLE_X) : sameShuffleIcons(image)));
                test.client(name + " rejects unavailable Pattern commands", mc -> {
                    var editor = (BrushScreen) screen(mc);
                    double y = PATTERN_Y * editor.scale();
                    require(!PlaytestInput.click(editor, NOISE_TOGGLE_X * editor.scale(), y),
                            name + " accepted a Noise toggle");
                    if (solid) require(!PlaytestInput.click(editor, SHUFFLE_X * editor.scale(), y),
                            "Solid accepted Pattern Shuffle");
                    require(editor.preview().equals(preview), "An unavailable command changed the preview");
                    return true;
                });
            }
            if (name.equals("ground")) {
                clearFeedback();
                test.frame("palette-ground-home", image -> BrushPlaytest.home(image)
                        && BrushPlaytest.mint(image, 5 + 18 * index, 51));
            }
        }
        for (int i = 0; i < BrushPlaytest.PATTERNS.size(); i++) {
            test.undoPattern("undo a pattern icon choice");
            revision("restore the previous pattern and all its cells", next -> samePreview(drafts.pop(), next));
        }
    }

    private static boolean selected(BrushSettings settings, String name) {
        return name.equals("flat") ? settings.mode().equals("paint")
                : !settings.mode().equals("paint") && settings.pattern().equals(name);
    }

    private void pattern(String pattern) {
        test.client("choose " + pattern + " unless already active", mc -> {
            if (selected(preview.settings(), pattern)) return true;
            var editor = (BrushScreen) screen(mc);
            int x = BrushPlaytest.cellCenter(BrushPlaytest.PATTERNS.indexOf(pattern));
            return PlaytestInput.click(editor, x * editor.scale(), 51 * editor.scale());
        });
        test.client("switch to " + pattern + " without changing colors or seed", mc -> {
            var next = ((BrushScreen) screen(mc)).preview();
            if (!selected(next.settings(), pattern)) return false;
            var settings = next.settings();
            require(settings.mix().equals(preview.settings().mix()) && settings.seed() == preview.settings().seed(),
                    "Pattern changed the palette or seed: " + settings);
            preview = next;
            return true;
        });
    }

    private void clearFeedback() {
        test.client("clear initial recipe toasts before capturing Palette", mc -> {
            //? if >=26.3 {
            /*mc.gui.toastManager().clear();
            *///?} else if >=26.1 {
            mc.getToastManager().clear();
            //?} else {
            /*mc.getToasts().clear();
            *///?}
            return true;
        });
        test.waitForActionBar();
    }

    private void chooseDifferentBase() {
        var chosen = new String[1];
        test.client("click a distinct representative in the automatic palette map", mc -> {
            var editor = (BrushScreen) screen(mc);
            require(editor.editingAutomatic() && editor.editingSwatch() == 0, "Expected the first automatic target");
            int height = Math.min(12, 48 / Math.clamp(editor.atlasRows(), 1, ATLAS_ROWS));
            for (int row = 0; row < editor.atlasRows(); row++) {
                for (int col = 0; col < COLUMNS; col++) {
                    int group = row * COLUMNS + col;
                    String id = editor.atlasBlock(group);
                    if (id == null || id.equals(editor.colorBase()) || editor.workingColors().contains(id) || isFalling(id))
                        continue;
                    chosen[0] = id;
                    return PlaytestInput.click(editor, BrushPlaytest.atlasCenter(editor, group) * editor.scale(),
                            (90 + row * height + height / 2) * editor.scale());
                }
            }
            throw new AssertionError("No distinct Base representative");
        });
        test.client("the automatic palette retains the selected Base and highlights it", mc -> {
            var editor = (BrushScreen) screen(mc);
            if (editor.preview().id() == preview.id()) return false;
            require(editor.editingAutomatic() && editor.editingSwatch() == 0 && editor.pinned(0)
                    && chosen[0].equals(editor.workingColors().getFirst())
                    && chosen[0].equals(BrushPlaytest.selectedColor(editor)) && chosen[0].equals(editor.preview().settings().mix().getFirst()),
                    "Wrong Base after choosing " + chosen[0]);
            PlaytestInput.move(mc, 300, 150);
            return true;
        });
    }

    private void suggestionHistory() {
        clearFeedback();
        test.frame("palette-patches-home", image -> BrushPlaytest.home(image));
        test.client("start with the seven stone colors in distinct patches", mc -> {
            require(preview.settings().mix().equals(stone) && preview.blocks().size() == CELLS
                    && new HashSet<>(preview.blocks().values()).size() > 1, "Expected several distinct stone patches");
            return true;
        });
        test.pattern("random");
        revision("switch from Patches to Random without recoloring", next -> {
            require(next.settings().pattern().equals("random") && next.settings().mix().equals(stone)
                    && !next.blocks().equals(patches.blocks()), "Expected a different stone layout");
            verifyTerrain(next);
        });
        test.undoPattern("undo the Patches pattern change");
        revision("restore the Patches layout, settings and all preview cells", next -> samePreview(patches, next));
        unpainted("Changing patterns and Previous");
        pattern("vertical");
        test.editPalette();
        var gradients = new ArrayDeque<BrushPreview>();
        for (boolean thumbnail : List.of(false, true)) {
            if (thumbnail) {
                test.editPalette();
                unchangedPreview();
                test.frame("palette-base-shortcut", PalettePlaytest::editPage);
            }
            chooseDifferentBase();
            revision("change the Gradient base without moving its slots", next -> {
                gradients.push(preview);
                require(next.settings().mix().getLast().equals(stone.getLast()), "Lost pinned Gradient endpoint");
                verifySlots(preview, next);
            });
            test.frame(thumbnail ? "palette-thumbnail-edit" : "palette-base-edit", PalettePlaytest::editPage);
            test.back("return home to inspect the new base");
            test.frame(thumbnail ? "palette-thumbnail-home" : "palette-base-home", BrushPlaytest::home);
            unchangedPreview();
        }
        for (int i = 0; i < 2; i++) {
            test.previous("undo a base change");
            revision("restore the exact Gradient before the base change", next -> samePreview(gradients.pop(), next));
        }
        test.undoPattern("return to Patches after the base changes");
        revision("restore the previous Patches and pins", next -> samePreview(patches, next));
        test.server("changing the base left the brush and world unchanged", p -> checkMemory(p, patches));
    }

    // The same logical 16x16 sprites appear on Home, Edit and All saved.
    private boolean stoneStrip(NativeImage image, int centerY) {
        double scale = 2 * BrushLayout.scale(image.getWidth() / 2, image.getHeight() / 2);
        for (int slot = 0; slot < stoneFaces.length; slot++) {
            int left = 6 + 18 * slot;
            for (int i = 0; i < 256; i++) {
                // The pin badges can cover the upper-right corner of either endpoint.
                if ((slot == 0 || slot == 6) && i % 16 >= 9 && i / 16 < 7) continue;
                int x = (int) ((left + i % 16 + .5) * scale);
                int y = (int) ((centerY - 8 + i / 16 + .5) * scale);
                if ((PlaytestFrame.pixel(image, x, y) & 0xffffff) != (stoneFaces[slot][i] & 0xffffff)) return false;
            }
        }
        return true;
    }

    private void captureSidebar() {
        test.client("read the fixed endpoint textures for Home, Edit and Saved", mc -> {
            require(preview.settings().paletteStrip().equals(stone), "Expected the seven stone swatches");
            ReachPlaytest.readFace(mc, "calcite", stoneFaces[0]);
            ReachPlaytest.readFace(mc, "tuff", stoneFaces[stoneFaces.length - 1]);
            return true;
        });
        test.waitForActionBar();
        test.frame("palette-home", image -> BrushPlaytest.home(image)
                && BrushPlaytest.gray(image, 88, 6, 0x20)
                && blankSizeControls(image) && undoButton(image, true) && transparentToggle(image, false)
                && BrushPlaytest.idleApply(image) && painted(image, true) && readHomeStoneStrip(image));
        test.client("scrolling over the home palette leaves all seven colors intact", mc -> {
            var editor = (BrushScreen) screen(mc);
            editor.mouseScrolled(50 * editor.scale(), BrushPlaytest.WORKING_Y * editor.scale(), 0, -1);
            return true;
        });
        hoverShuffle();
        test.swatch("inspect the stone strip in Edit block", 3);
        test.frame("palette-edit-stone", image -> BrushPlaytest.subpage(image) && BrushPlaytest.mint(image, 59, 56)
                && stoneStrip(image, 56) && painted(image, true));
        test.back("return home from the inline color editor");
        test.client("the last Gradient swatch is still pinned", mc -> {
            var editor = (BrushScreen) screen(mc);
            require(editor.pinned(0) && editor.pinned(6), "The Gradient lost an endpoint pin");
            return true;
        });
        unchangedPreview();
        test.frame("palette-resize-restored", image -> BrushPlaytest.home(image) && painted(image, true));
        test.swatch("inspect the first pinned swatch", 0);
        test.frame("palette-picker", image -> BrushPlaytest.subpage(image)
                && BrushPlaytest.mint(image, 5, 56) && BrushPlaytest.mint(image, 18, 50) && painted(image, true));
        test.back("return without replacing the swatch");
    }

    private boolean readHomeStoneStrip(NativeImage image) {
        if (image.getWidth() != 1280 || image.getHeight() != 720) return false;
        // Intermediate materials can expose different textures on the selected face.
        // Read those texels from Home and require the same strip on both other pages.
        for (int slot = 1; slot < stoneFaces.length - 1; slot++) {
            int left = 6 + 18 * slot;
            for (int i = 0; i < stoneFaces[slot].length; i++)
                stoneFaces[slot][i] = PlaytestFrame.pixel(image, 2 * (left + i % 16) + 1, 2 * (111 + i / 16) + 1);
        }
        return stoneStrip(image, 119);
    }

    private static boolean editPage(NativeImage image) {
        return BrushPlaytest.automaticEditor(image);
    }

    private static boolean undoButton(NativeImage image, boolean enabled) {
        if (!BrushPlaytest.buttonFace(image, 155, 77))
            return false;
        int ink = enabled ? 0xf5 : 0x88;
        // Left-pointing head, curved return and open center distinguish Undo from a plain Back arrow.
        return BrushPlaytest.gray(image, 159, 75, ink) && BrushPlaytest.gray(image, 161, 73, ink)
                && BrushPlaytest.gray(image, 166, 78, ink) && BrushPlaytest.gray(image, 162, 80, ink)
                && !BrushPlaytest.gray(image, 163, 77, ink);
    }

    private void hoverShuffle() {
        int y = SHUFFLE_Y;
        test.client("hover Shuffle palette", mc -> {
            var editor = (BrushScreen) screen(mc);
            PlaytestInput.move(mc, SHUFFLE_X * editor.scale(), y * editor.scale());
            return true;
        });
        test.frame("palette-shuffle-working", image -> BrushPlaytest.home(image) && tooltip(image, y));
        test.client("hovering Shuffle palette preserves the draft", mc -> {
            PlaytestInput.move(mc, 300, 150);
            require(((BrushScreen) screen(mc)).preview().equals(preview), "Hover changed the preview");
            return true;
        });
    }

    // At GUI scale two the hint starts six units beyond the sidebar, beside the hovered icon.
    // Require its dark inset and bright text to avoid capturing the previous frame.
    private static boolean tooltip(NativeImage image, int y) {
        int left = BrushLayout.WIDTH + 6;
        if (brightness(PlaytestFrame.pixel(image, 2 * (left + 1), 2 * (y + 3))) > 120) return false;
        int text = 0;
        for (int x = left + 4; x < left + 60; x++)
            for (int row = y; row < y + 8; row++)
                if (brightness(PlaytestFrame.pixel(image, 2 * x, 2 * row)) > 660) text++;
        return text > 20;
    }

    private static void samePreview(BrushPreview expected, BrushPreview actual) {
        require(actual.settings().equals(expected.settings()) && actual.blocks().equals(expected.blocks()),
                "Wrong restored preview: " + actual.settings());
        verifyTerrain(actual);
    }

    private void checkHistory() {
        test.client("remember Gradient with the original stone strip", mc -> {
            stoneGradient = preview;
            return true;
        });
        openPalettes();
        test.frame("palette-duplicate-strip", image -> BrushPlaytest.subpage(image) && stoneStrip(image, allSavedRowY(0))
                && !BrushPlaytest.mint(image, 5, allSavedRowY(0)));
        clickAllSaved("restore Patches with the same seven colors", 0);
        revision("identical colors still restore the saved Patches layout", next -> samePreview(patches, next));
        test.undoPattern("undo the same-strip Patches load");
        revision("restore the exact Gradient and its anchors", next -> samePreview(stoneGradient, next));
        shuffleGradient(1);
        test.previous("Previous after shuffling");
        revision("restore the Gradient layout and original colors", next -> samePreview(stoneGradient, next));
        unpainted("Previous");
        shuffleGradient(1);
        savedPalettes();
        openPalettes();
        clickAllSaved("restore the remaining Patches snapshot", 0);
        revision("restore the saved pattern, seed and colors", next -> samePreview(patches, next));
        pattern("vertical");
        test.client("restore the original stone Gradient for Apply", mc -> {
            samePreview(stoneGradient, preview);
            return true;
        });
        test.server("the shelf is unchanged after the palette edit", p -> checkMemory(p, patches));
    }

    private void openPalettes() {
        test.client("open All saved from the sidebar", mc -> {
            var editor = (BrushScreen) screen(mc);
            int y = allSavedY(editor.savedCount());
            return PlaytestInput.click(editor, 45 * editor.scale(), y * editor.scale());
        });
        test.client("show the All saved page", mc ->
                screen(mc) instanceof BrushScreen editor && editor.showingAllSaved());
    }

    private static int allSavedY(int count) { return savedRowY(Math.min(count, 4)); }

    private static int allSavedRowY(int row) {
        return BrushLayout.ALL_SAVED_TOP + row * BrushLayout.TILE + BrushLayout.TILE / 2;
    }

    private void clickAllSaved(String name, int row) {
        test.click(name, 15, allSavedRowY(row));
        test.client("loading the saved row returns directly to the working palette", mc ->
                screen(mc) instanceof BrushScreen editor && !editor.showingAllSaved());
    }

    private void loadFirstPalette(String action, Supplier<BrushSettings> settings) {
        openPalettes();
        clickAllSaved(action, 0);
        test.client("receive the explicitly loaded treatment", mc -> {
            var next = ((BrushScreen) screen(mc)).preview();
            if (!next.settings().equals(settings.get())) return false;
            preview = next;
            return true;
        });
    }

    private static boolean savedOutline(NativeImage image, int top, int right) {
        for (int x = 5; x <= right; x++) {
            if (!BrushPlaytest.mint(image, x, top) || !BrushPlaytest.mint(image, x, top + 17)) return false;
        }
        for (int y = top + 1; y < top + 17; y++) {
            if (!BrushPlaytest.mint(image, 5, y) || !BrushPlaytest.mint(image, right, y)) return false;
        }
        return !BrushPlaytest.mint(image, right + 1, top);
    }

    private static boolean fullSavedOutline(NativeImage image, int row, int swatches) {
        int right = 4 + 18 * Math.min(9, swatches + 1);
        return BrushPlaytest.subpage(image) && BrushPlaytest.paintbrushHeader(image)
                && savedOutline(image, allSavedRowY(row) - 9, right);
    }

    private static boolean rightSavedPattern(NativeImage image, int row, String pattern) {
        int left = 6 + 18 * BrushPlaytest.PATTERNS.indexOf(pattern);
        int top = savedRowTop(row);
        for (int y = 0; y < 16; y++) for (int x = 0; x < 16; x++) {
            if (sidebarPixel(image, 155 + x, top + 1 + y) != sidebarPixel(image, left + x, 43 + y))
                return false;
        }
        return !BrushPlaytest.gray(image, 155, top + 1, 0x20);
    }

    private void unchangedPreview() {
        test.client("browsing leaves the preview untouched", mc -> {
            var editor = (BrushScreen) screen(mc);
            require(editor.preview().equals(preview), "Browsing changed the preview");
            verifyTerrain(preview);
            return true;
        });
    }

    private void savedPalettes() {
        test.click("star the chosen Gradient palette", BrushPlaytest.SAVE_X, BrushPlaytest.SAVED_Y);
        revision("save the current palette without leaving the editor", next -> {
            saved = preview;
            samePreview(saved, next);
            require(!saved.settings().mix().equals(patches.settings().mix()), "Use distinct saved strips");
        });
        test.server("both Texture palettes are saved newest first", p -> checkMemory(p, saved, patches));
        test.waitForActionBar();
        openPalettes();
        test.frame("palette-saved-palettes", image -> fullSavedOutline(image, 0, 7) && stoneStrip(image, allSavedRowY(1)));
        unchangedPreview();
        test.back("return home from Saved palettes");

        shuffleGradient(2);
        test.client("keep a distinct strip before Reset", mc -> {
            kept = preview;
            require(!kept.settings().mix().equals(saved.settings().mix()), "Expected distinct saved and current colors");
            return true;
        });
        test.click("reset from the left of Apply", 38, -13);
        revision("Reset paintbrush restores Blend with the original five swatches and settings", next -> {
            samePreview(opening, next);
        });
        test.server("Reset preserved the brush and canvas", p -> checkMemory(p, saved, patches));
        test.previous("undo only the palette reset");
        revision("recover the chosen gradient colors while keeping the reset pattern and noise", next -> {
            require(next.settings().equals(opening.settings().withColors(kept.settings().paletteStrip())),
                    "Palette Undo changed the reset pattern or noise");
            verifyTerrain(next);
        });
        test.undoPattern("undo the pattern and noise reset");
        revision("restore the chosen gradient", next -> samePreview(kept, next));
        test.previous("return to the first palette choice");
        revision("restore the saved colors through Previous", next -> samePreview(saved, next));
        test.server("Previous did not replace saved colors", p -> checkMemory(p, saved, patches));
        // No new endpoint picks here. Replaying the same choice needs the restored generator state.
        shuffleGradient(2);
        test.client("replay the same palette shuffle exactly", mc -> {
            samePreview(kept, preview);
            return true;
        });
        crossModeLoad();
        openPalettes();
        test.frame("palette-load-reopened", image -> fullSavedOutline(image, 0, 7));
        test.click("delete the newest Gradient palette in place", 159, allSavedRowY(0));
        revision("delete the saved Gradient while preserving its live preview", next -> samePreview(saved, next));
        test.client("deleting Gradient leaves All saved open", mc ->
                screen(mc) instanceof BrushScreen editor && editor.showingAllSaved());
        unchangedPreview();
        test.server("Delete removed only the Gradient", p -> checkMemory(p, patches));
        test.back("return from Saved palettes after Delete");
    }

    private void crossModeLoad() {
        pattern("flat");
        openPalettes();
        test.frame("palette-before-browse", image -> BrushPlaytest.subpage(image) && stoneStrip(image, allSavedRowY(1)));
        unchangedPreview();
        test.server("browsing preserved saved palettes", p -> checkMemory(p, saved, patches));
        var solid = new BrushPreview[1];
        clickAllSaved("load the Patches snapshot from Solid", 1);
        revision("restore Patches across modes", next -> {
            solid[0] = preview;
            samePreview(patches, next);
        });
        test.server("loading Patches in Solid left both saved strips intact", p -> checkMemory(p, saved, patches));
        test.previous("undo only the loaded palette");
        revision("restore the Solid colors without leaving the loaded pattern and noise", next -> {
            require(next.settings().equals(patches.settings().withColors(solid[0].settings().paletteStrip())),
                    "Palette Undo changed the loaded pattern or noise");
            verifyTerrain(next);
        });
        test.undoPattern("undo the loaded pattern and noise");
        revision("restore the exact Solid before Load", next -> samePreview(solid[0], next));
        test.undoPattern("undo Solid");
        revision("restore the pre-Solid Gradient", next -> samePreview(kept, next));
        test.server("Previous preserved saved palettes", p -> checkMemory(p, saved, patches));
        openPalettes();
        test.frame("palette-load-colors", BrushPlaytest::subpage);
        unchangedPreview();
        clickAllSaved("load the newest colors onto the matching Gradient", 0);
        revision("the restored Gradient uses its saved strip", next -> {
            samePreview(saved, next);
        });
        test.server("Load did not change the shelf", p -> checkMemory(p, saved, patches));
    }

    private static boolean checkMemory(ServerPlayer player, BrushPreview... mixes) {
        DimensionProbe.brushMemory(player.getMainHandItem(), Arrays.stream(mixes).map(BrushPreview::settings).toList());
        require(matches(player.level(), null), "Editing a saved palette modified the world");
        return true;
    }

    private void shuffleGradient(int index) {
        test.frame("palette-gradient-before-shuffle-" + index, BrushPlaytest::home);
        test.click("shuffle the Gradient colors " + index, SHUFFLE_X, SHUFFLE_Y);
        revision("shuffle preserves the layout settings and both anchors", next -> {
            var mix = next.settings().mix();
            require(!mix.equals(preview.settings().mix()) && !mix.equals(stone) && mix.size() == 7
                    && mix.getFirst().equals(stone.getFirst()) && mix.getLast().equals(stone.getLast())
                    && !next.blocks().equals(preview.blocks()), "Gradient shuffle failed: " + next.settings());
            verifySlots(stoneGradient, next);
        });
    }

    private static void verifySlots(BrushPreview stone, BrushPreview next) {
        var original = stone.settings().mix();
        var mix = next.settings().mix();
        require(original.size() == 7 && stone.blocks().size() == CELLS
                && next.settings().equals(stone.settings().withMix(mix)) && next.blocks().size() == CELLS,
                "Recoloring changed the placement settings or coverage: " + next.settings());
        require(mix.size() == original.size(), "Expected seven gradient stops: " + mix);
        var beforeStates = choiceStates(stone, original);
        var afterStates = choiceStates(next, mix);
        stone.blocks().forEach((pos, before) -> {
            int slot = beforeStates.indexOf(WorkshopStates.decode(before));
            String after = next.blocks().get(pos);
            require(slot >= 0 && after != null && afterStates.get(slot) == WorkshopStates.decode(after),
                    "Recoloring moved slot " + slot + " at " + pos + " from " + before + " to " + after);
        });
        verifyTerrain(next);
    }

    private void worldHistory() {
        // Do not call canvas() here. Its fixture reset would erase the last committed wall.
        test.select(0);
        test.client("keep the committed teal wall for Undo", mc -> {
            committed = preview;
            PlaytestFrame.hideGui(mc, false);
            return matches(mc.level, committed);
        });
        test.openEditor();
        test.client("inspect a new stroke over the committed paint", mc -> {
            preview = ((BrushScreen) screen(mc)).preview();
            return true;
        });
        pattern("random");
        test.pattern("patches");
        revision("change a second stroke to Patches without applying it", next -> {
            original = preview;
            require(!original.blocks().isEmpty() && !next.blocks().equals(original.blocks()), "Expected a new layout");
        });
        test.undoPattern("undo the pattern over committed paint");
        revision("restore the second stroke preview", next -> samePreview(original, next));
        test.server("Previous left all committed teal blocks in place", p -> {
            require(matches(p.level(), committed), "Previous changed the committed world");
            return true;
        });
        test.cancelPreview("cancel the second stroke");
        test.client("release the second preview", mc -> screen(mc) == null
                && BrushClient.selection() == null && BrushTerrain.current() == null);
        test.server("Escape left committed paint intact", p -> {
            require(matches(p.level(), committed), "Escape changed the committed world");
            return true;
        });
        test.client("undo the last real paint once", mc -> {
            mc.getConnection().sendCommand("mallet undo");
            return true;
        });
        test.feedback("undo · OK");
        test.server("one world Undo restored the entire blank canvas", p -> {
            require(matches(p.level(), null), "Preview history displaced the last world edit");
            return true;
        });
        test.client("receive all restored magenta blocks", mc -> matches(mc.level, null));
    }

    private void missingPalettes() {
        var colors = List.of("minecraft:gold_block", "minecraft:blue_wool");
        var available = BrushSettings.defaults("paint", colors, 73);
        var missing = BrushSettings.defaults("paint", List.of("othermod:marble"), 74);
        test.server("add saved materials from an absent mod to this brush", p -> {
            require(!WorkshopStates.validSwatch("othermod:marble"), "Expected an unavailable swatch");
            DimensionProbe.savePalettes(p, available, missing);
            return true;
        });
        test.client("receive the unavailable and valid palettes and the original Patches", mc ->
                BrushMemory.mixes(mc.player.getMainHandItem()).equals(List.of(missing, available, patches.settings())));
        test.openEditor();
        test.client("remember the live draft before browsing unavailable materials", mc -> {
            preview = ((BrushScreen) screen(mc)).preview();
            require(!preview.settings().paletteStrip().equals(colors) && !preview.blocks().isEmpty(),
                    "Expected a different live palette");
            verifyTerrain(preview);
            return true;
        });
        openPalettes();
        test.frame("palette-missing-swatch", image -> BrushPlaytest.subpage(image)
                && missingSavedGlyph(image) && stoneStrip(image, allSavedRowY(2)));
        test.client("try to load the unavailable saved palette", mc -> {
            var editor = (BrushScreen) screen(mc);
            PlaytestInput.click(editor, 15 * editor.scale(), allSavedRowY(0) * editor.scale());
            require(editor.showingAllSaved() && editor.preview().equals(preview), "An unavailable entry loaded or closed All saved");
            return true;
        });
        test.click("delete the unusable palette in place", 159, allSavedRowY(0));
        revision("browsing and deleting unavailable colors preserved the draft", next -> samePreview(preview, next));
        test.frame("palette-after-deletion", image -> BrushPlaytest.subpage(image) && stoneStrip(image, allSavedRowY(1)));
        clickAllSaved("use the available colors after deleting the unavailable palette", 0);
        revision("restore the available Paint preset", next -> {
            require(next.settings().equals(available) && !next.blocks().equals(preview.blocks()),
                    "Failed to use the newly selected colors");
            verifyTerrain(next);
        });
        test.server("only the missing swatch was deleted and the blank wall is intact", p -> {
            require(BrushMemory.mixes(p.getMainHandItem()).equals(List.of(available, patches.settings())),
                    "Deletion damaged the other palettes");
            require(matches(p.level(), null), "Recovering colors changed the world");
            return true;
        });
        test.cancelPreview("discard the recovered preview");
    }

    private static BrushSettings ramp(String start, String end, int seed) {
        var colors = PaletteBuilder.generate("minecraft:" + start, "minecraft:" + end, 7,
                0, Map.of(), Set.of(), true);
        return BrushSettings.defaults("gradient", colors, seed).withColors(colors);
    }

    private static boolean missingSavedGlyph(NativeImage image) {
        int center = allSavedRowY(0);
        int red = 0;
        for (int y = center - 7; y <= center + 7; y++) {
            for (int x = 6; x < 22; x++) {
                if (sidebarPixel(image, x, y) == 0xff9898) red++;
            }
        }
        return red >= 5;
    }

    private static boolean savedRowInk(NativeImage image, int row, int left, int right) {
        int center = allSavedRowY(row);
        for (int y = center - 7; y <= center + 7; y++) {
            for (int x = left; x < right; x++) {
                if (!BrushPlaytest.gray(image, x, y, 0x20)) return true;
            }
        }
        return false;
    }

    private void compactPalettes() {
        var rows = List.of(ramp("calcite", "deepslate", 81), ramp("birch_planks", "dark_oak_wood", 82),
                ramp("red_wool", "nether_bricks", 83), ramp("lime_wool", "green_concrete", 84),
                ramp("light_blue_concrete", "dark_prismarine", 85), ramp("light_blue_wool", "blue_concrete", 86),
                ramp("pink_wool", "purple_concrete", 87), ramp("yellow_wool", "orange_terracotta", 88),
                ramp("white_wool", "gray_wool", 89), ramp("lime_concrete", "green_wool", 90));
        var expected = new ArrayList<BrushSettings>();
        test.server("fill the compact All saved page with twelve entries", p -> {
            require(rows.stream().map(BrushSettings::paletteStrip).distinct().count() == rows.size()
                    && rows.stream().allMatch(s -> s.mix().size() == 7 && WorkshopStates.unavailable(s) == null),
                    "Expected complete and distinct color strips");
            expected.addAll(rows);
            expected.addAll(BrushMemory.mixes(p.getMainHandItem()));
            require(expected.size() == 12, "Expected twelve entries including the two earlier presets");
            DimensionProbe.savePalettes(p, rows.reversed().toArray(BrushSettings[]::new));
            DimensionProbe.brushMemory(p.getMainHandItem(), expected);
            return true;
        });
        test.client("receive all twelve rows in their saved order", mc ->
                BrushMemory.mixes(mc.player.getMainHandItem()).equals(expected));
        test.openEditor();
        test.client("frame the restored canvas for palette browsing", mc -> {
            preview = ((BrushScreen) screen(mc)).preview();
            PlaytestInput.move(mc, 300, 150);
            return true;
        });
        openPalettes();
        test.frame("palette-list-twelve", image -> {
            if (!BrushPlaytest.subpage(image)) return false;
            for (int row = 0; row < 12; row++) if (!savedRowInk(image, row, 6, 22)) return false;
            return true;
        });
        unchangedPreview();
        clickAllSaved("load the twelfth entry directly from All saved", 11);
        revision("the twelfth row loads its exact saved settings", next -> {
            require(next.settings().equals(expected.getLast())
                    && !next.blocks().equals(preview.blocks()), "Loaded the wrong row");
            verifyTerrain(next);
        });
        test.server("loading colors preserved the shelf and the blank canvas", p -> {
            DimensionProbe.brushMemory(p.getMainHandItem(), expected);
            return matches(p.level(), null);
        });
        test.cancelPreview("close the compact palette preview");
    }

    private void legacyCoverage() {
        var legacy = new BrushSettings("paint", "patches", List.of("minecraft:blue_wool"), false,
                35, 6, 4, 9081);
        test.server("equip a separate brush with a historical 35% Paint palette", p -> {
            require(matches(p.level(), null) && p.getOffhandItem().isEmpty(), "Unexpected legacy case setup");
            DimensionProbe.legacyPaint(p, legacy);
            return true;
        });
        test.client("receive the unmodified legacy settings before opening J", mc ->
                BrushMemory.mixes(mc.player.getMainHandItem()).equals(List.of(legacy)));
        test.openEditor();
        loadFirstPalette("load the historical Paint preset explicitly", () -> legacy);
        test.client("the historical setting cannot thin Solid paint", mc -> {
            preview = ((BrushScreen) screen(mc)).preview();
            require(preview.settings().intensity() == 35, "Did not open the legacy treatment");
            fullSolid(legacy, preview);
            return true;
        });
        pattern("random");
        test.undoPattern("restore the original Solid pattern");
        revision("Previous keeps every eligible block painted", next -> fullSolid(legacy, next));
        test.server("editing the old brush preserved its saved data and the wall", p -> {
            require(BrushMemory.mixes(p.getMainHandItem()).equals(List.of(legacy)) && matches(p.level(), null),
                    "Edited the stored legacy palette or world");
            return true;
        });
        test.cancelPreview("leave the historical preview without applying");
    }

    private static final String PIN = "minecraft:black_concrete";

    private void saveCurrent(List<BrushPreview> entries) {
        test.click("star the current working preview", BrushPlaytest.SAVE_X, BrushPlaytest.SAVED_Y);
        revision("saving leaves the exact current treatment in place", next -> {
            samePreview(preview, next);
            entries.addFirst(next);
        });
        test.server("save the complete treatment newest-first on the brush", p -> {
            require(BrushMemory.mixes(p.getMainHandItem()).equals(entries.stream().map(BrushPreview::settings).toList()),
                    "Unexpected server saved-list order");
            return true;
        });
        test.client("receive the saved entry without entering comparison", mc -> {
            var editor = (BrushScreen) screen(mc);
            if (editor.savedCount() != entries.size()) return false;
            require(editor.selectedSaved() == -1 && editor.preview().equals(preview), "Saving changed the active draft");
            checkSavedRows(editor, entries);
            verifyTerrain(preview);
            return true;
        });
    }

    private static void checkSavedRows(BrushScreen editor, List<BrushPreview> entries) {
        require(editor.savedCount() == entries.size(), "Expected " + entries.size() + " saved palettes, got " + editor.savedCount());
        for (int i = 0; i < entries.size(); i++)
            require(editor.savedColors(i).equals(entries.get(i).settings().paletteStrip()), "Lost or reordered saved palette " + i);
    }

    private void compare(List<BrushPreview> locks, int index) {
        test.click("compare saved preview " + index, 45, savedRowY(index));
        revision("recall the exact settings and rendered blocks of saved row " + index, next -> samePreview(locks.get(index), next));
        test.client("comparison includes the stored interior pin", mc -> {
            var editor = (BrushScreen) screen(mc);
            require(editor.selectedSaved() == index && editor.pinned(1) && PIN.equals(preview.settings().mix().get(1)),
                    "Lost the selected comparison or its pin");
            checkSavedRows(editor, locks);
            PlaytestInput.move(mc, 300, 150);
            return true;
        });
    }

    private void reopenComparison(List<BrushPreview> locks, int index) {
        var before = new BrushScreen[1];
        test.client("record the sidebar before Escape", mc -> {
            before[0] = (BrushScreen) screen(mc);
            return true;
        });
        test.minimize();
        test.openEditor();
        test.client("a fresh sidebar restores the same comparison and pin without input", mc -> {
            var editor = (BrushScreen) screen(mc);
            require(editor != before[0] && editor.selectedSaved() == index && editor.pinned(1),
                    "Wrong comparison or missing pin on reopen");
            checkSavedRows(editor, locks);
            samePreview(preview, editor.preview());
            preview = editor.preview();
            return true;
        });
    }

    private void shufflePalette() {
        var pins = new HashMap<Integer, String>();
        test.client("record the explicit pins before shuffling automatic swatches", mc -> {
            var editor = (BrushScreen) screen(mc);
            for (int i = 0; i < editor.workingColors().size(); i++)
                if (editor.pinned(i)) pins.put(i, editor.workingColors().get(i));
            require(PIN.equals(pins.get(1)), "Missing the interior pin before shuffling");
            return true;
        });
        test.click("shuffle only the working palette", SHUFFLE_X, SHUFFLE_Y);
        revision("shuffling changes automatic swatches while preserving the treatment and placement seed", next -> {
            var colors = next.settings().paletteStrip();
            var before = preview.settings().paletteStrip();
            require(colors.size() == before.size() && next.settings().equals(preview.settings().withColors(colors))
                    && !colors.equals(before) && !next.blocks().equals(preview.blocks()), "Wrong palette shuffle: " + next.settings());
            pins.forEach((slot, id) -> require(id.equals(colors.get(slot)), "Palette shuffle moved pin " + slot + " " + id));
            verifyTerrain(next);
        });
        test.client("shuffling keeps exactly the previous pin positions", mc -> {
            var editor = (BrushScreen) screen(mc);
            for (int i = 0; i < editor.workingColors().size(); i++)
                require(editor.pinned(i) == pins.containsKey(i), "Wrong pin status after shuffle at slot " + i);
            return true;
        });
    }

    private void editSavedPalette(List<BrushPreview> locks, int index) {
        test.client("begin outside comparison with a different draft", mc -> {
            var editor = (BrushScreen) screen(mc);
            require(editor.selectedSaved() == -1 && !editor.workingColors().equals(editor.savedColors(index)),
                    "The draft already matches the pencil target");
            return true;
        });
        hoverSavedRow("reveal the saved palette's pencil", index, 141);
        test.click("open the saved palette directly with its pencil", 141, savedRowY(index));
        revision("the pencil restores the exact settings including noise", next -> samePreview(locks.get(index), next));
        test.client("the editor shows a copy with the requested saved pins", mc -> {
            var editor = (BrushScreen) screen(mc);
            require(!editor.editingAutomatic() && editor.editingSwatch() == 0
                    && editor.workingColors().equals(editor.savedColors(index)) && editor.pinned(1),
                    "The pencil opened a different strip or lost the pin");
            checkSavedRows(editor, locks);
            PlaytestInput.move(mc, 300, 150);
            return true;
        });
        test.frame("palette-saved-pencil-editor", PalettePlaytest::editPage);
        leaveColor("return home with the editable copy");
        var copy = new BrushPreview[1];
        test.swatch("open the third slot on the restored comparison", 2);
        test.frame("palette-saved-pencil-swatch", image -> BrushPlaytest.subpage(image)
                && BrushPlaytest.mint(image, 36, 50) && BrushPlaytest.mint(image, 41, 56));
        replaceFromMap(2, false);
        test.back("return home after editing the locked palette");
        test.client("the locked pencil edited a copy and kept the original locks", mc -> {
            var editor = (BrushScreen) screen(mc);
            require(editor.selectedSaved() == -1 && editor.workingColors().equals(preview.settings().paletteStrip())
                    && editor.pinned(1) && editor.pinned(2), "The pencil did not leave an editable copy");
            copy[0] = preview;
            checkSavedRows(editor, locks);
            return true;
        });
        compare(locks, index);
        test.returnToDraft("return to the edited copy after verifying the original lock");
        revision("restore the edited two-pin copy", next -> samePreview(copy[0], next));
    }

    private void hoverSavedRow(String action, int row, int x) {
        test.client(action, mc -> {
            var editor = (BrushScreen) screen(mc);
            PlaytestInput.move(mc, x * editor.scale(), savedRowY(row) * editor.scale());
            return true;
        });
    }

    private static int savedRowY(int row) {
        return savedRowTop(row) + BrushLayout.TILE / 2;
    }

    private static int savedRowTop(int row) {
        return BrushLayout.SAVED_TOP + BrushLayout.TILE * row;
    }

    private static boolean automaticRow(NativeImage image, int pins) {
        if (!BrushPlaytest.home(image)) return false;
        for (int slot = 0; slot < 9; slot++) {
            int left = 6 + 18 * slot;
            boolean pinned = (pins & 1 << slot) != 0;
            int ink = 0;
            for (int y = 0; y < 16; y++) for (int x = 0; x < 16; x++) {
                int pixel = sidebarPixel(image, left + x, 93 + y);
                if (pixel == 0xb8b8b8) ink++;
            }
            if (pinned) {
                if (!stopMatchesWorking(image, slot)) return false;
                continue;
            }
            if (slot < 5) {
                if (ink < 5 || !BrushPlaytest.gray(image, left, 93, 0x39)) return false;
            } else if (ink != 0 || !BrushPlaytest.gray(image, left + 8, 101, 0x39)) return false;
        }
        return true;
    }

    private static boolean stopMatchesWorking(NativeImage image, int slot) {
        int left = 6 + 18 * slot;
        for (int y = 0; y < 16; y++) for (int x = 0; x < 16; x++)
            if (sidebarPixel(image, left + x, 93 + y) != sidebarPixel(image, left + x, 111 + y)) return false;
        return true;
    }

    private void chooseAutomaticAnchor(int slot, String id, String query) {
        chooseAutomaticAnchor(slot, id, query, 5);
    }

    private void chooseAutomaticAnchor(int slot, String id, String query, int expectedSize) {
        test.automaticSwatch("open automatic swatch " + (slot + 1), slot);
        test.client("target the automatic slot without changing the working palette", mc -> {
            var editor = (BrushScreen) screen(mc);
            require(editor.editingAutomatic() && editor.editingSwatch() == slot && editor.preview().equals(preview),
                    "Automatic swatch opened the wrong picker or changed the preview");
            return true;
        });
        test.click("focus search for " + query, 40, 78);
        test.client("search for the exact anchor " + id, mc -> {
            var editor = (BrushScreen) screen(mc);
            typeSearch(editor, query);
            require(editor.searchText().equals(query), "Incomplete automatic picker query");
            return true;
        });
        test.client("choose the exact automatic anchor " + id, mc -> {
            var editor = (BrushScreen) screen(mc);
            for (int i = 0; i < searchSlots(editor); i++) {
                if (id.equals(editor.searchResult(i))) return clickColor(editor, i);
            }
            return false;
        });
        revision("confirm the automatic anchor and preserve the pattern and placement", next -> {
            var colors = next.settings().paletteStrip();
            require(colors.size() == expectedSize && id.equals(colors.get(slot))
                    && next.settings().equals(preview.settings().withColors(colors)),
                    "Automatic anchor changed palette size or placement controls: " + next.settings());
            verifyTerrain(next);
        });
        test.client("the picker retains the selected anchor and its automatic target", mc -> {
            var editor = (BrushScreen) screen(mc);
            require(editor.editingAutomatic() && editor.editingSwatch() == slot && editor.pinned(slot)
                    && id.equals(BrushPlaytest.selectedColor(editor)), "Automatic anchor lost its target or pin");
            PlaytestInput.move(mc, 300, 150);
            return true;
        });
        test.back("return home after selecting " + id);
    }

    private static void checkAutomaticPins(BrushScreen editor, int mask) {
        checkAutomaticPins(editor, 5, mask);
    }

    private static void checkAutomaticPins(BrushScreen editor, int size, int mask) {
        require(editor.workingColors().size() == size, "Wrong number of working swatches: " + editor.workingColors());
        for (int i = 0; i < size; i++)
            require(editor.pinned(i) == ((mask & 1 << i) != 0), "Wrong automatic pin at slot " + i);
    }

    private void automaticAnchors() {
        String calcite = "minecraft:calcite", tuff = "minecraft:tuff", red = "minecraft:red_wool";
        var states = new BrushPreview[2];
        var sampled = new BrushPreview[1];
        var sampledSidebar = new BrushScreen[1];
        var held = new ItemStack[1];
        test.server("equip a fresh brush for automatic anchors", p -> {
            DimensionProbe.freshBlendBrush(p);
            return checkMemory(p);
        });
        test.client("receive the fresh brush for automatic anchors", mc -> BrushMemory.entries(mc.player.getMainHandItem()).isEmpty());
        test.openEditor();
        test.client("record the fresh five-swatch Blend and its sampled first pin", mc -> {
            var editor = sampledSidebar[0] = (BrushScreen) screen(mc);
            sampled[0] = preview = editor.preview();
            held[0] = mc.player.getMainHandItem();
            require(preview.settings().pattern().equals("blend") && preview.settings().mode().equals("texture"),
                    "Automatic row case must start on Blend");
            require(editor.workingColors().getFirst().equals("minecraft:magenta_concrete"), "Wrong sampled first color");
            checkAutomaticPins(editor, 1);
            PlaytestInput.move(mc, 300, 150);
            return true;
        });
        test.frame("palette-automatic-row-default", image -> automaticRow(image, 1));
        clearAutomaticPin(0);
        revision("clearing the sampled pin keeps its working colors and preview", next -> samePreview(sampled[0], next));
        test.minimize();
        test.client("retain the same selection and held brush before reopening J", mc ->
                mc.player.getMainHandItem() == held[0] && BrushClient.selection() != null
                        && BrushClient.selection().id() == preview.id() && WorkshopTarget.selectedCount() == CELLS);
        test.openEditor();
        test.client("reopen the same stroke with the sampled slot still automatic", mc -> {
            var editor = (BrushScreen) screen(mc);
            require(editor != sampledSidebar[0] && mc.player.getMainHandItem() == held[0], "Reopening changed the brush or reused its sidebar");
            checkAutomaticPins(editor, 0);
            samePreview(sampled[0], editor.preview());
            states[0] = preview = editor.preview();
            PlaytestInput.move(mc, 300, 150);
            return true;
        });
        test.frame("palette-automatic-row-sample-cleared", image -> automaticRow(image, 0));
        chooseAutomaticAnchor(0, calcite, "calcite");
        test.client("a single pin regenerates the unpinned swatches", mc -> {
            var editor = (BrushScreen) screen(mc);
            checkAutomaticPins(editor, 1);
            states[1] = preview;
            require(!preview.settings().paletteStrip().subList(1, 5).equals(states[0].settings().paletteStrip().subList(1, 5)),
                    "The first automatic pin left every other swatch unchanged");
            return true;
        });
        chooseAutomaticAnchor(4, tuff, "tuff");
        test.client("the two pins create an ordered ramp in the existing Blend", mc -> {
            var editor = (BrushScreen) screen(mc);
            checkAutomaticPins(editor, 1 | 1 << 4);
            var strip = editor.workingColors();
            require(strip.getFirst().equals(calcite) && strip.getLast().equals(tuff)
                    && !strip.subList(1, 4).equals(states[1].settings().paletteStrip().subList(1, 4)),
                    "The second pin did not replace the old interior: " + strip);
            var faces = gradientFaces(preview);
            var from = faces.tone(calcite);
            var to = faces.tone(tuff);
            double previous = Double.NEGATIVE_INFINITY;
            for (String id : strip) {
                var tone = faces.tone(id);
                double along = (tone.l() - from.l()) * (to.l() - from.l()) + (tone.a() - from.a()) * (to.a() - from.a())
                        + (tone.b() - from.b()) * (to.b() - from.b());
                require(along >= previous, "Ramp reversed direction at " + id + ": " + strip);
                previous = along;
            }
            return true;
        });
        test.frame("palette-automatic-row-anchors", image -> automaticRow(image, 1 | 1 << 4));
        test.previous("undo the fifth automatic anchor");
        revision("restore the first-pin preview exactly", next -> samePreview(states[1], next));
        test.frame("palette-automatic-row-undo", image -> automaticRow(image, 1));
        test.previous("undo the first automatic anchor");
        revision("restore the original five swatches and preview cells", next -> samePreview(states[0], next));
        test.client("undo restores all five automatic slots", mc -> {
            checkAutomaticPins((BrushScreen) screen(mc), 0);
            return true;
        });
        chooseAutomaticAnchor(2, red, "red wool");
        test.client("the middle anchor regenerates on both sides before reopening", mc -> {
            var strip = preview.settings().paletteStrip();
            var original = states[0].settings().paletteStrip();
            require(!strip.subList(0, 2).equals(original.subList(0, 2)) && !strip.subList(3, 5).equals(original.subList(3, 5)),
                    "A middle automatic anchor failed to regenerate one side: " + strip);
            return true;
        });
        var sidebar = new BrushScreen[1];
        test.client("remember the sidebar before reopening the same selection", mc -> {
            sidebar[0] = (BrushScreen) screen(mc);
            return true;
        });
        test.minimize();
        test.openEditor();
        test.client("the newly opened sidebar keeps the exact middle pin and regenerated draft", mc -> {
            var editor = (BrushScreen) screen(mc);
            require(editor != sidebar[0] && red.equals(editor.workingColors().get(2)), "Reopening lost the middle anchor");
            checkAutomaticPins(editor, 1 << 2);
            samePreview(preview, editor.preview());
            preview = editor.preview();
            PlaytestInput.move(mc, 300, 150);
            return true;
        });
        test.frame("palette-automatic-row-middle-reopened", image -> automaticRow(image, 1 << 2));
        clearAutomaticPin(2);
        revision("clearing the only stop keeps the displayed treatment", next -> samePreview(preview, next));
        test.client("clearing the middle pin restores its A status", mc -> {
            checkAutomaticPins((BrushScreen) screen(mc), 0);
            return true;
        });
        test.frame("palette-automatic-row-cleared", image -> automaticRow(image, 0));
        verifyUnpinnedLoad();
        chooseAutomaticAnchor(0, tuff, "tuff");
        chooseAutomaticAnchor(4, calcite, "calcite");
        comparePatternShuffles(tuff, calcite);
        patchNoiseToggle();
        editAutomaticSlots();
        test.cancelPreview("leave the automatic anchor scenario without painting");
    }

    private void clearAutomaticPin(int slot) {
        rightClickAutomatic("clear the pin at automatic slot " + (slot + 1), slot);
    }

    private void rightClickAutomatic(String action, int slot) {
        test.client(action, mc -> {
            var editor = (BrushScreen) screen(mc);
            return PlaytestInput.click(editor, BrushPlaytest.cellCenter(slot) * editor.scale(),
                    BrushPlaytest.AUTOMATIC_Y * editor.scale(), InputConstants.MOUSE_BUTTON_RIGHT);
        });
    }

    private void editAutomaticSlots() {
        var baseline = new BrushPreview[1];
        var expanded = new BrushPreview[1];
        test.client("remember five swatches with two pinned automatic stops", mc -> {
            checkAutomaticPins((BrushScreen) screen(mc), 1 | 1 << 4);
            baseline[0] = preview;
            return true;
        });
        rightClickAutomatic("right-click an empty top square to add one automatic swatch", 5);
        revision("append one swatch without changing the placement treatment", next -> {
            var colors = next.settings().paletteStrip();
            require(colors.size() == 6 && next.settings().equals(baseline[0].settings().withColors(colors)),
                    "Adding an automatic swatch changed the layout settings");
            expanded[0] = next;
        });
        test.client("the sixth swatch is automatic and existing pins stay fixed", mc -> {
            var editor = (BrushScreen) screen(mc);
            checkAutomaticPins(editor, 6, 1 | 1 << 4);
            require(editor.workingColors().getFirst().equals(baseline[0].settings().paletteStrip().getFirst())
                    && editor.workingColors().get(4).equals(baseline[0].settings().paletteStrip().get(4)), "Append moved an existing pin");
            return true;
        });
        rightClickAutomatic("right-click an unpinned A to remove it from the middle", 2);
        revision("remove only the clicked swatch and shift later swatches left", next -> {
            var colors = new ArrayList<>(expanded[0].settings().paletteStrip());
            colors.remove(2);
            require(next.settings().equals(expanded[0].settings().withColors(colors)), "Right-click removed the wrong automatic swatch");
        });
        test.client("the former fifth pin now occupies the fourth slot", mc -> {
            checkAutomaticPins((BrushScreen) screen(mc), 1 | 1 << 3);
            return true;
        });
        test.previous("undo the automatic swatch removal");
        revision("restore all six pre-removal swatches", next -> samePreview(expanded[0], next));
        test.client("undo restored the fifth pin at its original index", mc -> {
            checkAutomaticPins((BrushScreen) screen(mc), 6, 1 | 1 << 4);
            return true;
        });
        test.previous("undo the automatic append");
        revision("restore the original two-pin, five-swatch treatment", next -> samePreview(baseline[0], next));
        chooseAutomaticAnchor(5, "minecraft:red_wool", "red wool", 6);
        test.client("choosing from an empty top square adds an explicit sixth pin", mc -> {
            checkAutomaticPins((BrushScreen) screen(mc), 6, 1 | 1 << 4 | 1 << 5);
            return true;
        });
        test.previous("undo the new explicit pin and its appended slot");
        revision("return to the exact original five swatches", next -> samePreview(baseline[0], next));
        test.client("the original two pins survive both append and removal gestures", mc -> {
            checkAutomaticPins((BrushScreen) screen(mc), 1 | 1 << 4);
            return true;
        });
    }

    private void verifyUnpinnedLoad() {
        var shelf = new ArrayList<BrushPreview>();
        saveSnapshot(shelf, "automatic-unpinned");
        test.server("the saved treatment contains an explicit empty pin mask", p -> {
            var entries = BrushMemory.entries(p.getMainHandItem());
            require(entries.size() == 1 && entries.getFirst().controls() != null
                    && entries.getFirst().controls().pins() == 0, "Saved automatic rows lost their empty pin mask");
            return true;
        });
        chooseAutomaticAnchor(0, "minecraft:calcite", "calcite");
        openPalettes();
        clickAllSaved("load the explicitly unpinned treatment", 0);
        revision("Load restores the saved unpinned colors", next -> samePreview(shelf.getFirst(), next));
        test.client("loading the zero pin mask leaves the first swatch automatic", mc -> {
            checkAutomaticPins((BrushScreen) screen(mc), 0);
            return true;
        });
    }

    private void comparePatternShuffles(String first, String last) {
        var baseline = new BrushPreview[1];
        var shuffled = new ArrayList<String>();
        test.client("record the Blend with the lighter stop last", mc -> {
            var editor = (BrushScreen) screen(mc);
            checkAutomaticPins(editor, 1 | 1 << 4);
            baseline[0] = preview;
            return true;
        });
        for (String pattern : List.of("blend", "ground", "runoff", "flat")) {
            if (!pattern.equals("blend")) pattern(pattern);
            var before = new BrushPreview[1];
            test.client("switch to " + pattern + " without changing the lighter final stop", mc -> {
                var editor = (BrushScreen) screen(mc);
                before[0] = preview;
                require(preview.settings().paletteStrip().equals(baseline[0].settings().paletteStrip())
                        && preview.settings().seed() == baseline[0].settings().seed(), "Pattern changed the palette or placement seed");
                checkAutomaticPins(editor, 1 | 1 << 4);
                return true;
            });
            test.click("shuffle the same pins in " + pattern, SHUFFLE_X, SHUFFLE_Y);
            revision("the same generator state produces the same swatches in " + pattern, next -> {
                var colors = next.settings().paletteStrip();
                require(colors.size() == 5 && colors.getFirst().equals(first) && colors.getLast().equals(last)
                        && !colors.equals(before[0].settings().paletteStrip())
                        && next.settings().equals(before[0].settings().withColors(colors)), "Pattern changed the shuffled treatment");
                if (shuffled.isEmpty()) shuffled.addAll(colors);
                else require(shuffled.equals(colors), "Shuffling in " + pattern + " produced a different palette: " + colors);
                if (pattern.equals("flat")) {
                    var material = choiceStates(next, colors).getFirst();
                    for (var pos : wall()) require(proposed(next, pos) == material, "Solid did not use the first swatch at " + pos);
                }
                verifyTerrain(next);
            });
            if (pattern.equals("ground")) {
                test.click("change only the noise after the Ground shuffle", SHUFFLE_X, PATTERN_Y);
                revision("Ground noise changes the placement seed without changing its palette", next -> {
                    require(next.settings().seed() != preview.settings().seed()
                            && next.settings().paletteStrip().equals(shuffled) && next.settings().pattern().equals("ground"),
                            "The Ground noise control changed its palette or pattern");
                });
                test.previous("undo only the Ground palette shuffle while its newer noise remains");
                revision("restore the grounded palette with the newer placement seed intact", next -> {
                    require(next.settings().equals(preview.settings().withColors(before[0].settings().paletteStrip())),
                            "Palette Undo changed the interleaved pattern or noise");
                    verifyTerrain(next);
                });
                test.undoPattern("undo only the Ground noise change");
                revision("restore the Ground preview before Shuffle and Noise", next -> samePreview(before[0], next));
            } else {
                test.previous("undo only the " + pattern + " shuffle");
                revision("restore the identical generator input", next -> samePreview(before[0], next));
            }
            if (!pattern.equals("blend")) {
                test.undoPattern("return to the anchored Blend");
                revision("restore the same Blend baseline", next -> samePreview(baseline[0], next));
            }
        }
    }

    private void mixedWallSampling() {
        var colors = List.of("minecraft:magenta_concrete", "minecraft:blue_concrete", "minecraft:lime_concrete");
        test.server("build a wall with unequal material counts and aim at the second color", p -> {
            for (var pos : wall()) p.level().setBlock(pos, mixedWallBlock(colors, pos), Block.UPDATE_CLIENTS);
            DimensionProbe.freshBlendBrush(p);
            return BrushMemory.entries(p.getMainHandItem()).isEmpty();
        });
        test.client("sample the actual mixed wall while aiming at the minority color", mc -> {
            for (var pos : wall()) if (mc.level.getBlockState(pos) != mixedWallBlock(colors, pos)) return false;
            var hit = ToolTarget.pick(mc.player);
            if (hit == null || !hit.getBlockPos().equals(CENTER)) return false;
            KeyMapping.click(mc.options.keyAttack.getDefaultKey());
            return true;
        });
        test.client("receive the mixed sample", mc -> BrushClient.ready() && BrushClient.selection() != null);
        test.openEditor();
        test.client("pin only the most common material and retain the measured count order", mc -> {
            var editor = (BrushScreen) screen(mc);
            preview = editor.preview();
            require(preview.source().equals(colors.get(1)) && editor.workingColors().equals(colors)
                    && editor.pinned(0) && !editor.pinned(1) && !editor.pinned(2)
                    && WorkshopTarget.selectedCount() == CELLS, "Mixed sample changed frequency order or pin mask: " + preview);
            return true;
        });
        for (String pattern : List.of("vertical", "flat")) {
            pattern(pattern);
            test.client("keep the mixed sample's ordered strip and sampled first pin in " + pattern, mc -> {
                var editor = (BrushScreen) screen(mc);
                require(editor.workingColors().equals(colors) && editor.pinned(0) && !editor.pinned(1) && !editor.pinned(2),
                        "Pattern reordered the sampled materials: " + editor.workingColors());
                return true;
            });
        }
        test.cancelPreview("leave the mixed sample without painting");
        test.server("verify the sampled wall and restore the independent next fixture", p -> {
            for (var pos : wall()) require(p.level().getBlockState(pos) == mixedWallBlock(colors, pos), "Sampling edited " + pos);
            for (var pos : wall()) p.level().setBlock(pos, BLANK, Block.UPDATE_CLIENTS);
            return true;
        });
    }

    private void patchNoiseToggle() {
        pattern("patches");
        var noisy = new BrushPreview[1];
        var smooth = new BrushPreview[1];
        test.client("start Patches with Noise on and the existing two pins", mc -> {
            var editor = (BrushScreen) screen(mc);
            checkAutomaticPins(editor, 1 | 1 << 4);
            noisy[0] = preview;
            require(!preview.settings().tuning().smooth(), "Expected Patches to start with Noise on");
            PlaytestInput.move(mc, 300, 150);
            return true;
        });
        test.frame("palette-patches-noise-on", image -> patchesNoiseFrame(image, true));
        test.click("turn Noise off in Patches", NOISE_TOGGLE_X, PATTERN_Y);
        revision("Noise off changes the patch layout without changing palette or seed", next -> {
            var before = noisy[0].settings();
            var tuning = before.tuning();
            var expected = new BrushSettings(before.mode(), before.pattern(), before.mix(), before.darker(), before.intensity(),
                    before.size(), before.reach(), before.seed(), new BrushSettings.Tuning(tuning.weight(), tuning.range(),
                    tuning.variation(), tuning.reversed(), tuning.ordered(), true));
            require(next.settings().equals(expected) && !next.blocks().equals(noisy[0].blocks()), "Wrong Noise-off treatment");
            smooth[0] = next;
            verifyTerrain(next);
        });
        test.frame("palette-patches-noise-off", image -> patchesNoiseFrame(image, false));
        test.click("shuffle the patch layout with Noise off", SHUFFLE_X, PATTERN_Y);
        revision("shuffle moves the patches while Noise remains off", next -> {
            var before = smooth[0].settings();
            var expected = new BrushSettings(before.mode(), before.pattern(), before.mix(), before.darker(), before.intensity(),
                    before.size(), before.reach(), next.settings().seed(), before.tuning());
            require(next.settings().equals(expected) && next.settings().seed() != before.seed()
                    && !patchAccentCells(next).isEmpty() && !patchAccentCells(next).equals(patchAccentCells(smooth[0])),
                    "Shuffle failed to move the Noise-off accent patches");
            verifyTerrain(next);
        });
        test.client("changing Noise and shuffling leave the exact two pins", mc -> {
            checkAutomaticPins((BrushScreen) screen(mc), 1 | 1 << 4);
            return true;
        });
        test.frame("palette-patches-noise-off-shuffled", image -> patchesNoiseFrame(image, false));
        test.undoPattern("undo the Noise-off patch shuffle");
        revision("restore the exact Noise-off preview", next -> samePreview(smooth[0], next));
        test.undoPattern("undo the Noise toggle");
        revision("restore the exact Noise-on preview", next -> samePreview(noisy[0], next));
        test.frame("palette-patches-noise-off-undo", image -> patchesNoiseFrame(image, true));
    }

    private static Set<Point> patchAccentCells(BrushPreview patch) {
        var accents = new HashSet<Point>();
        var base = Pigments.swatch(patch.settings().paletteStrip().getFirst());
        patch.blocks().forEach((point, id) -> {
            if (!Pigments.swatch(id).equals(base)) accents.add(point);
        });
        return accents;
    }

    private static boolean patchesNoiseFrame(NativeImage image, boolean enabled) {
        if (!BrushPlaytest.home(image) || !BrushPlaytest.mint(image, 23, 51) || !sameShuffleIcons(image)) return false;
        int ink = 0;
        for (int y = PATTERN_Y - 4; y < PATTERN_Y + 4; y++) {
            for (int x = NOISE_TOGGLE_X - 4; x < NOISE_TOGGLE_X + 4; x++) {
                if (enabled ? BrushPlaytest.mint(image, x, y) : BrushPlaytest.gray(image, x, y, 0xf5)) ink++;
            }
        }
        return ink > 2;
    }

    private static BlockState mixedWallBlock(List<String> colors, BlockPos pos) {
        int x = pos.getX() - CENTER.getX();
        return WorkshopStates.decode(colors.get(x < -2 || x > 6 ? 0 : x < 4 ? 1 : 2));
    }

    private void freshSelectionSampling() {
        var wallA = new BlockPos(32, 156, 14);
        var wallB = wallA.east(10);
        var wallC = wallB.east(10);
        String calcite = "minecraft:calcite", cyan = "minecraft:cyan_concrete";
        var sampled = List.of("minecraft:magenta_concrete", "minecraft:blue_concrete", "minecraft:lime_concrete");
        var brush = new ItemStack[1];
        var original = new BrushPreview[1];
        var outlined = new BrushPreview[1];
        var sidebar = new BrushScreen[1];
        test.server("build three separate surfaces and equip one brush for the entire sampling sequence", p -> {
            DimensionProbe.freshBlendBrush(p);
            brush[0] = p.getMainHandItem();
            for (var pos : sampleWall(wallA)) p.level().setBlock(pos, Blocks.STONE.defaultBlockState(), Block.UPDATE_CLIENTS);
            for (var pos : sampleWall(wallB)) {
                int x = pos.getX() - wallB.getX();
                int index = x < 0 || x > 2 ? 0 : x < 2 ? 1 : 2;
                p.level().setBlock(pos, WorkshopStates.decode(sampled.get(index)), Block.UPDATE_CLIENTS);
            }
            for (var pos : sampleWall(wallC)) p.level().setBlock(pos, WorkshopStates.decode("minecraft:yellow_concrete"), Block.UPDATE_CLIENTS);
            for (BlockPos center : List.of(wallA, wallB, wallC))
                p.level().setBlock(new BlockPos(center.getX(), 154, 8), BACKDROP, Block.UPDATE_CLIENTS);
            return aimAtSampleWall(p, wallA);
        });
        test.client("aim at the untouched stone surface", mc -> aimedAtSampleWall(mc, wallA));
        test.openEditor();
        test.client("read the live stone preview before choosing a different color", mc -> {
            var editor = (BrushScreen) screen(mc);
            preview = editor.preview();
            require(preview.source().equals("minecraft:stone") && preview.settings().pattern().equals("blend")
                    && editor.workingColors().size() == 5 && WorkshopTarget.selectedCount() == 35,
                    "Expected a fresh five-swatch Blend on the 35-cell stone wall: " + preview);
            return true;
        });
        // A small selection can miss any one stop in a noisy Blend. Make Calcite its sole choice.
        for (int slot = 4; slot > 0; slot--) {
            int removed = slot;
            test.removeSwatch("remove Wall A's swatch at slot " + removed, removed);
            revision("shorten the Wall A strip without changing its pattern or noise", next -> {
                var remaining = preview.settings().paletteStrip().subList(0, removed);
                require(next.settings().equals(preview.settings().withColors(remaining)),
                        "Removing Wall A's final swatch changed another color or placement setting");
            });
        }
        pinMaterial(0, calcite);
        test.client("record the explicitly edited Blend on wall A", mc -> {
            var editor = (BrushScreen) screen(mc);
            require(preview.settings().pattern().equals("blend") && editor.workingColors().equals(List.of(calcite))
                    && WorkshopTarget.selectedCount() == 35 && preview.blocks().size() == 35,
                    "Expected the single chosen Calcite swatch to cover Wall A with Blend");
            checkAutomaticPins(editor, 1, 1);
            for (var pos : sampleWall(wallA))
                require(calcite.equals(preview.blocks().get(point(pos))), "Wall A preview did not use Calcite at " + pos);
            return true;
        });
        test.apply("apply the explicitly edited Blend to the first wall");
        test.server("verify the first wall was painted and move the same brush to the mixed surface", p -> {
            require(p.getMainHandItem() == brush[0], "Wall A Apply switched brushes");
            for (var pos : sampleWall(wallA))
                require(p.level().getBlockState(pos) == Blocks.CALCITE.defaultBlockState(), "Apply did not paint Calcite at " + pos);
            return aimAtSampleWall(p, wallB);
        });
        test.client("verify Apply cleared the selection and aim at the mixed wall's minority color", mc ->
                BrushClient.selection() == null && BrushTerrain.current() == null && aimedAtSampleWall(mc, wallB)
                        && mc.level.getBlockState(wallB) == WorkshopStates.decode(sampled.get(1)));
        test.openEditor();
        test.client("J samples the second wall in frequency order and pins only its first swatch", mc -> {
            var editor = (BrushScreen) screen(mc);
            preview = editor.preview();
            require(preview.source().equals(sampled.get(1)) && editor.workingColors().equals(sampled)
                    && editor.pinned(0) && !editor.pinned(1) && !editor.pinned(2)
                    && WorkshopTarget.selectedCount() == 35, "J did not sample the independently aimed mixed wall: " + preview);
            logCompanionPools(preview);
            return true;
        });
        clearAutomaticPin(0);
        revision("clearing the sampled first pin keeps the displayed treatment", next -> samePreview(preview, next));
        pinMaterial(1, cyan);
        pattern("random");
        test.client("record the nondefault interior pin and stable Random layout before adding a wall", mc -> {
            var editor = (BrushScreen) screen(mc);
            require(!editor.pinned(0) && editor.pinned(1) && !editor.pinned(2) && editor.workingColors().get(1).equals(cyan),
                    "The extension control needs a non-default pin mask");
            original[0] = preview;
            return true;
        });
        test.minimize();
        test.server("move to the isolated yellow wall without replacing the held brush", p -> {
            require(p.getMainHandItem() == brush[0], "Extending the selection switched brushes");
            return aimAtSampleWall(p, wallC);
        });
        test.client("add the yellow wall using Attack with the mixed-wall selection active", mc -> {
            if (!aimedAtSampleWall(mc, wallC) || !BrushClient.ready()) return false;
            require(BrushClient.selection().settings().equals(original[0].settings()) && WorkshopTarget.selectedCount() == 35,
                    "The original selection was replaced before adding the wall");
            KeyMapping.click(mc.options.keyAttack.getDefaultKey());
            return true;
        });
        test.client("confirm expansion and the exact established treatment before opening J", mc -> {
            var expanded = BrushClient.selection();
            if (expanded == null || expanded.id() == original[0].id() || !BrushClient.ready()) return false;
            assertExpandedPalette(original[0], expanded, wallB, wallC);
            outlined[0] = expanded;
            return true;
        });
        test.openEditor();
        test.client("opening the expanded selection still retains the interior pin", mc -> {
            var editor = sidebar[0] = (BrushScreen) screen(mc);
            assertExpandedPalette(original[0], editor.preview(), wallB, wallC);
            require(!editor.pinned(0) && editor.pinned(1) && !editor.pinned(2), "Selection expansion lost the non-default pin mask");
            return true;
        });
        test.minimize();
        test.openEditor();
        test.client("reopening J preserves the expanded preview and the exact pin mask", mc -> {
            var editor = (BrushScreen) screen(mc);
            require(editor != sidebar[0] && !editor.pinned(0) && editor.pinned(1) && !editor.pinned(2),
                    "Reopened selection lost its non-default pin mask");
            samePreview(outlined[0], editor.preview());
            assertExpandedPalette(original[0], editor.preview(), wallB, wallC);
            return true;
        });
        test.cancelPreview("leave the expanded sampling case without painting either added wall");
        test.server("remove the three disposable sampling surfaces", p -> {
            for (BlockPos center : List.of(wallA, wallB, wallC)) {
                for (var pos : sampleWall(center)) p.level().setBlock(pos, Blocks.AIR.defaultBlockState(), Block.UPDATE_CLIENTS);
                p.level().setBlock(new BlockPos(center.getX(), 154, 8), Blocks.AIR.defaultBlockState(), Block.UPDATE_CLIENTS);
            }
            return PlaytestWorld.teleport(p, p.level(), 7.5, 155, -4.5, 0);
        });
    }

    private static Iterable<BlockPos> sampleWall(BlockPos center) {
        return BlockPos.betweenClosed(center.offset(-3, -2, 0), center.offset(3, 2, 0));
    }

    private static boolean aimAtSampleWall(ServerPlayer player, BlockPos center) {
        return PlaytestWorld.teleport(player, player.level(), center.getX() + .5, 155, 8.5, 0);
    }

    private static boolean aimedAtSampleWall(Minecraft mc, BlockPos center) {
        var hit = ToolTarget.pick(mc.player);
        return hit != null && hit.getBlockPos().equals(center) && hit.getDirection() == Direction.NORTH;
    }

    private static void assertExpandedPalette(BrushPreview before, BrushPreview expanded, BlockPos oldWall, BlockPos newWall) {
        require(WorkshopTarget.selectedCount() == 70 && expanded.source().equals(before.source())
                && expanded.settings().equals(before.settings()), "Expansion changed the treatment or did not add the disjoint wall");
        for (var pos : sampleWall(newWall))
            require(expanded.blocks().containsKey(point(pos)), "The added wall is missing from the preview at " + pos);
        for (var pos : sampleWall(oldWall)) {
            var cell = point(pos);
            require(java.util.Objects.equals(before.blocks().get(cell), expanded.blocks().get(cell)),
                    "Adding the new wall changed the old Random placement at " + pos);
        }
    }

    private static void logCompanionPools(BrushPreview preview) {
        var source = new SwatchFace(preview, false);
        for (String name : List.of("stone", "calcite", "oak_planks", "pink_wool", "red_wool", "blue_wool")) {
            String anchor = "minecraft:" + name;
            var faces = BrushColor.MAIN.forPalette(source, anchor);
            var pool = PaletteBuilder.blend(anchor, Map.of(), Set.of(), true, faces).pool();
            var colors = pool.stream().flatMap(List::stream).distinct().sorted()
                    .map(id -> id + "=" + (faces.tone(id).rgb() & 0xffffff)).toList();
            LogUtils.getLogger().info("Companion pool NORTH Creative opaque {} {} {}: {}", anchor, faces.tone(anchor).rgb() & 0xffffff,
                    pool.size(), String.join(",", colors));
        }
    }


    private static int sidebarPixel(NativeImage image, int x, int y) {
        double scale = 2 * BrushLayout.scale(image.getWidth() / 2, image.getHeight() / 2);
        return PlaytestFrame.pixel(image, (int) (x * scale), (int) (y * scale)) & 0xffffff;
    }

    private static boolean savedRowsFrame(NativeImage image, int selected, int hovered) {
        if (!BrushPlaytest.home(image)) return false;
        for (int row = 0; row < 4; row++) {
            int top = savedRowTop(row);
            boolean over = row == hovered;
            if (row == selected) {
                if (!savedOutline(image, top, over ? 135 : 171)) return false;
            } else if (BrushPlaytest.mint(image, 5, top + 9)) return false;
            if (BrushPlaytest.gray(image, 6, top + 9, 0x20)
                    || !BrushPlaytest.gray(image, 96, top + 9, 0x20)) return false;
            if (!over) {
                if (!rightSavedPattern(image, row, "blend") || !BrushPlaytest.gray(image, 136, top + 9, 0x20))
                    return false;
                continue;
            }
            for (int left : List.of(136, 154)) {
                int buttonFace = 0x393939;
                if (sidebarPixel(image, left, top) != buttonFace
                        || sidebarPixel(image, left + 17, top + 17) != buttonFace) return false;
                boolean ink = false;
                for (int y = top + 1; y < top + 17; y++)
                    for (int x = left; x < left + 18; x++) ink |= sidebarPixel(image, x, y) != buttonFace;
                if (!ink) return false;
            }
        }
        int text = 0;
        for (int y = allSavedY(5) - 5; y <= allSavedY(5) + 5; y++)
            for (int x = 6; x < 75; x++) if (BrushPlaytest.gray(image, x, y, 0xf5)) text++;
        return text > 5;
    }

    private void deleteSavedRow(List<BrushPreview> entries, int index) {
        hoverSavedRow("reveal the saved row's delete shortcut", index, 159);
        test.click("delete the exact recent palette", 159, savedRowY(index));
        revision("deleting a saved palette does not edit the working preview or open a new page", next -> {
            samePreview(preview, next);
            entries.remove(index);
        });
        test.server("only the selected saved entry is deleted", p -> {
            require(BrushMemory.mixes(p.getMainHandItem()).equals(entries.stream().map(BrushPreview::settings).toList()),
                    "Delete removed the wrong saved palette or reordered the list");
            return true;
        });
        test.client("receive the updated Saved list on Home", mc -> {
            var editor = (BrushScreen) screen(mc);
            if (editor.savedCount() != entries.size()) return false;
            require(!editor.showingAllSaved() && editor.selectedSaved() == -1, "Delete entered comparison or All saved");
            checkSavedRows(editor, entries);
            return true;
        });
    }

    private void savedRows() {
        test.server("equip a blank brush before the lock lifecycle", p -> {
            require(matches(p.level(), null), "Expected the original magenta wall");
            DimensionProbe.freshBlendBrush(p);
            return true;
        });
        test.client("receive the fresh brush", mc -> BrushMemory.mixes(mc.player.getMainHandItem()).isEmpty());
        test.openEditor();
        var locks = new ArrayList<BrushPreview>();
        test.client("start with a clean five-swatch working palette", mc -> {
            var editor = (BrushScreen) screen(mc);
            preview = editor.preview();
            checkSavedRows(editor, locks);
            require(editor.selectedSaved() == -1 && editor.paletteSize() == 5 && editor.workingColors().size() == 5
                    && !editor.workingColors().contains(PIN), "Unexpected initial draft");
            return true;
        });
        test.frame("palette-unlocked", BrushPlaytest::home);
        test.swatch("open the second swatch of the working palette", 1);
        test.frame("palette-working-picker", BrushPlaytest::subpage);
        test.chooseSwatch(PIN);
        revision("the second swatch alone becomes black concrete", next -> {
            var colors = new ArrayList<>(preview.settings().mix());
            colors.set(1, PIN);
            require(next.settings().equals(preview.settings().withMix(colors)), "Wrong manual replacement");
            verifyTerrain(next);
        });
        test.swatch("inspect the black concrete pin", 1);
        for (boolean pinned : List.of(false, true)) {
            test.click(pinned ? "pin the interior swatch" : "unpin the interior swatch", BrushPlaytest.cellCenter(1), 56);
            test.client("pin controls change only the regeneration rule", mc -> {
                var editor = (BrushScreen) screen(mc);
                require(editor.pinned(1) == pinned && editor.preview().equals(preview)
                        && editor.editingSwatch() == 1 && PIN.equals(BrushPlaytest.selectedColor(editor)), "Pin action changed the draft or target");
                return true;
            });
        }
        test.back("return home with the interior swatch pinned");
        test.frame("palette-working-pinned", image -> BrushPlaytest.home(image) && stopMatchesWorking(image, 1));
        var firstControls = new BrushPreset.Controls[1];
        test.client("record the sampled first stop and the explicit interior pin", mc -> {
            var editor = (BrushScreen) screen(mc);
            require(editor.paletteSize() == 5 && editor.pinned(0) && editor.pinned(1)
                    && !editor.pinned(2) && !editor.pinned(3) && !editor.pinned(4), "Unexpected first lock controls");
            firstControls[0] = new BrushPreset.Controls(editor.colorBase(), BrushColor.Pick.AUTO,
                    5, 0, PaletteBuilder.Scheme.BLEND, 1 | 1 << 1);
            return true;
        });
        saveCurrent(locks);
        test.server("the first starred preset records its exact sampled and manual pins", p -> {
            var first = new BrushPreset(locks.getFirst().settings(), firstControls[0]);
            require(BrushMemory.entries(p.getMainHandItem()).equals(List.of(first)), "Star saved the wrong controls");
            return true;
        });
        test.client("the checked star rejects a duplicate save", mc -> {
            var editor = (BrushScreen) screen(mc);
            require(!PlaytestInput.click(editor, BrushPlaytest.SAVE_X * editor.scale(), BrushPlaytest.SAVED_Y * editor.scale()),
                    "An already saved treatment accepted another star click");
            return true;
        });
        shuffleSavedNoise();
        saveCurrent(locks);
        shufflePalette();
        saveCurrent(locks);
        shuffleSavedNoise();
        saveCurrent(locks);
        shuffleSavedNoise();
        saveCurrent(locks);
        test.frame("palette-saved-four-and-all", image -> savedRowsFrame(image, 0, -1) && savedStar(image, 0xffd36a));
        openPalettes();
        test.frame("palette-saved-all-five", image -> fullSavedOutline(image, 0, 5) && savedRowInk(image, 4, 6, 22));
        test.back("return from All saved to the four-entry sidebar");
        var draft = new BrushPreview[1];
        test.editPalette();
        chooseDifferentBase();
        revision("make a distinct unsaved draft while keeping the interior pin", next -> {
            require(!next.settings().paletteStrip().getFirst().equals(preview.settings().paletteStrip().getFirst())
                    && PIN.equals(next.settings().paletteStrip().get(1)) && next.settings().seed() == preview.settings().seed(),
                    "Choosing a new draft changed the interior pin or placement seed");
            draft[0] = next;
            verifyTerrain(next);
        });
        test.back("return to the Saved sidebar with a distinct unsaved draft");
        test.client("the two newest saves have identical swatches and different placement noise", mc -> {
            var newest = locks.get(0).settings();
            var next = locks.get(1).settings();
            require(newest.paletteStrip().equals(next.paletteStrip()) && newest.seed() != next.seed(),
                    "The comparison needs two indistinguishable strips with different noise");
            return true;
        });
        compare(locks, 1);
        test.frame("palette-saved-comparison", image -> savedRowsFrame(image, 1, -1));
        hoverSavedRow("reveal pencil and Delete alongside the strip", 0, 123);
        test.frame("palette-saved-actions-hover", image -> savedRowsFrame(image, 1, 0));
        reopenComparison(locks, 1);
        var beforeDelete = new ArrayList<BrushPreset>();
        test.server("record the exact five recent and older presets before deleting the comparison", p -> {
            beforeDelete.addAll(BrushMemory.entries(p.getMainHandItem()));
            require(beforeDelete.size() == 5, "Expected five saved entries");
            return true;
        });
        hoverSavedRow("reveal Delete on the current comparison", 1, 159);
        test.click("delete the saved entry being compared", 159, savedRowY(1));
        revision("deleting the comparison leaves its exact preview active", next -> samePreview(locks.get(1), next));
        test.server("the compared entry alone was removed before returning to the draft", p -> {
            var remaining = new ArrayList<>(beforeDelete);
            remaining.remove(1);
            require(BrushMemory.entries(p.getMainHandItem()).equals(remaining)
                    && matches(p.level(), null), "The comparison survived Delete or the wrong entry was removed");
            return true;
        });
        test.client("the deleted comparison retains its original preview and pins", mc -> {
            var editor = (BrushScreen) screen(mc);
            if (editor.savedCount() != 4) return false;
            samePreview(locks.get(1), editor.preview());
            checkAutomaticPins(editor, 3);
            return true;
        });
        test.returnToDraft("return directly to the independent unsaved draft after deleting the comparison");
        revision("deleting the comparison preserved the exact hidden working draft", next -> samePreview(draft[0], next));
        test.click("restore the deleted comparison without selecting it", 127, BrushPlaytest.SAVED_Y);
        revision("Delete Undo preserves the restored working draft", next -> samePreview(draft[0], next));
        test.server("Delete Undo restores the compared entry at its exact index", p -> {
            require(BrushMemory.entries(p.getMainHandItem()).equals(beforeDelete),
                    "Undo lost or reordered the compared entry");
            return true;
        });
        test.client("the restored draft retains only its two explicit pins", mc -> {
            var editor = (BrushScreen) screen(mc);
            if (editor.savedCount() != locks.size()) return false;
            require(editor.selectedSaved() == -1, "Return left the saved comparison active");
            checkAutomaticPins(editor, 1 | 1 << 1);
            checkSavedRows(editor, locks);
            return true;
        });
        editSavedPalette(locks, 1);
        test.server("editing a saved copy never writes it back to the brush", p -> {
            require(BrushMemory.mixes(p.getMainHandItem()).equals(locks.stream().map(BrushPreview::settings).toList())
                    && matches(p.level(), null), "The pencil changed a saved palette or the wall");
            return true;
        });
        deleteSavedRow(locks, 2);
        test.cancelPreview("cancel the working preview with four saved entries remaining");
        test.openEditor();
        test.client("a new selection samples a fresh palette and keeps every saved entry", mc -> {
            var editor = (BrushScreen) screen(mc);
            require(editor.preview().id() > preview.id() && editor.preview().source().equals(preview.source())
                    && WorkshopTarget.selectedCount() == CELLS && editor.selectedSaved() == -1
                    && editor.pinned(0) && !editor.pinned(1), "New selection reused an old comparison or working pin");
            checkSavedRows(editor, locks);
            return true;
        });
        test.cancelPreview("leave the recreated selection without painting");
    }

    private void shuffleSavedNoise() {
        test.click("shuffle the current layout only", SHUFFLE_X, PATTERN_Y);
        revision("noise changes only the seed and actual placement", next -> {
            var prior = preview.settings();
            var expected = new BrushSettings(prior.mode(), prior.pattern(), prior.mix(), prior.darker(), prior.intensity(),
                    prior.size(), prior.reach(), next.settings().seed(), prior.tuning());
            require(next.settings().equals(expected) && next.settings().seed() != prior.seed()
                    && !next.blocks().equals(preview.blocks()), "Noise did not independently move the pattern");
            verifyTerrain(next);
        });
    }

    private void saveSnapshot(List<BrushPreview> shelf, String name) {
        saveCurrent(shelf);
        test.frame("palette-snapshot-" + name, image -> BrushPlaytest.home(image) && savedStar(image, 0xffd36a)
                && savedOutline(image, savedRowTop(0), 171));
    }

    private void loadSnapshot(List<BrushPreview> shelf, int row, boolean pinned) {
        openPalettes();
        unchangedPreview();
        clickAllSaved("restore snapshot " + row, row);
        revision("restore the exact noise and wall from row " + row, next -> samePreview(shelf.get(row), next));
        test.client("restore the base and slot-specific pins from row " + row, mc -> {
            var editor = (BrushScreen) screen(mc);
            require(editor.savedCount() == shelf.size() && editor.selectedSaved() == -1 && editor.pinned(0)
                    && editor.pinned(1) == pinned && editor.colorBase().equals("minecraft:stone")
                    && editor.workingColors().equals(preview.settings().paletteStrip()),
                    "Lost editor controls for saved row " + row);
            return true;
        });
    }

    private void savedSnapshots() {
        var snapshots = new ArrayList<BrushPreview>();
        var original = new ItemStack[1];
        var rerolled = new BrushPreview[1];
        test.server("equip an empty shelf for same-strip saves", p -> {
            DimensionProbe.freshBlendBrush(p);
            return checkMemory(p);
        });
        test.client("receive the empty shelf", mc -> BrushMemory.mixes(mc.player.getMainHandItem()).isEmpty());
        test.openEditor();
        test.client("begin a new Blend on the blank wall", mc -> {
            preview = ((BrushScreen) screen(mc)).preview();
            require(preview.settings().pattern().equals("blend") && matches(mc.level, null), "Wrong snapshot canvas");
            return true;
        });
        pinMaterial(0, "minecraft:stone");
        pinMaterial(1, PIN);
        shufflePalette();
        shufflePalette();
        saveSnapshot(snapshots, "a");
        shufflePalette();
        test.client("record the next distinct palette roll", mc -> {
            rerolled[0] = preview;
            return true;
        });
        test.previous("undo the reference shuffle");
        revision("recover snapshot A", next -> samePreview(snapshots.getFirst(), next));
        test.click("change only the noise before saving B", SHUFFLE_X, PATTERN_Y);
        revision("B differs in noise but has the same visible strip", next -> {
            require(next.settings().mix().equals(preview.settings().mix())
                    && next.settings().seed() != preview.settings().seed() && !next.blocks().equals(preview.blocks()),
                    "Noise did not distinguish the snapshots");
            verifyTerrain(next);
        });
        saveSnapshot(snapshots, "b");
        test.swatch("target the second pin before saving C", 1);
        test.click("unpin only the second slot", BrushPlaytest.cellCenter(1), 56);
        test.client("C has the same settings as B with one fewer pin", mc -> {
            var editor = (BrushScreen) screen(mc);
            require(editor.pinned(0) && !editor.pinned(1) && editor.preview().equals(preview), "Unpin edited B");
            return true;
        });
        test.back("return to save the unpinned copy");
        saveSnapshot(snapshots, "c");
        test.server("record the complete brush after all three saves", p -> {
            original[0] = p.getMainHandItem().copy();
            var entries = BrushMemory.entries(original[0]);
            var c = entries.get(0).controls();
            var b = entries.get(1).controls();
            var a = entries.get(2).controls();
            require(a != null && a.equals(b) && c != null && a.seed() > 0 && a.steps() == 5
                    && a.scheme() == PaletteBuilder.Scheme.BLEND && a.start().equals("minecraft:stone")
                    && a.pins() == 3 && c.pins() == 1 && c.seed() == a.seed()
                    && c.start().equals(a.start()) && c.pick().equals(a.pick())
                    && c.steps() == a.steps() && c.scheme() == a.scheme(),
                    "Wrong generator or pin controls saved on the brush: " + entries);
            return true;
        });
        savedDeleteHistory(original);
        for (int row : List.of(2, 1)) {
            var before = new BrushPreview[1];
            test.cancelPreview("clear the selection before loading row " + row);
            test.openEditor();
            test.client("the new selection has saved palettes but no active comparison", mc -> {
                var editor = (BrushScreen) screen(mc);
                preview = editor.preview();
                require(editor.savedCount() == snapshots.size() && editor.selectedSaved() == -1, "Saved entries or comparison did not reset correctly");
                return true;
            });
            pattern("patches");
            pinMaterial(0, "minecraft:lime_wool");
            test.client("remember an unrelated draft before Load", mc -> {
                var editor = (BrushScreen) screen(mc);
                require(editor.colorBase().equals("minecraft:lime_wool") && !editor.pinned(1),
                        "The draft could mask a lost base or pin");
                before[0] = preview;
                return true;
            });
            loadSnapshot(snapshots, row, true);
            if (row == 2) {
                shufflePalette();
                test.client("the restored generator reproduces A's next shuffle", mc -> {
                    samePreview(rerolled[0], preview);
                    return true;
                });
                test.previous("undo the replayed shuffle");
            } else {
                loadSnapshot(snapshots, 0, false);
                test.previous("undo the pin-only load from B to C");
            }
            revision("restore the pinned snapshot", next -> samePreview(snapshots.get(row), next));
            test.client("Undo recovers the interior pin", mc -> ((BrushScreen) screen(mc)).pinned(1));
            test.previous("undo the original loaded palette");
            revision("restore the original colors while preserving the loaded pattern and seed", next -> {
                require(next.settings().equals(preview.settings().withColors(before[0].settings().paletteStrip())),
                        "Palette Undo changed the loaded pattern or seed");
                verifyTerrain(next);
            });
            test.undoPattern("undo the original loaded pattern and noise");
            revision("restore the unrelated pre-load draft", next -> samePreview(before[0], next));
            test.client("Undo restores the previous base without the interior pin", mc -> {
                var editor = (BrushScreen) screen(mc);
                return editor.colorBase().equals("minecraft:lime_wool") && !editor.pinned(1);
            });
            test.server("Load and Undo preserve the brush and every wall cell", p -> {
                require(ItemStack.matches(original[0], p.getMainHandItem()), "Load or Undo modified the brush");
                return checkMemory(p, snapshots.toArray(BrushPreview[]::new));
            });
        }
        test.cancelPreview("leave saved snapshot checks without applying");
    }

    private void savedDeleteHistory(ItemStack[] original) {
        var expected = new ArrayList<BrushPreset>();
        test.client("record exact identity for all three snapshots before deleting", mc -> {
            var editor = (BrushScreen) screen(mc);
            expected.addAll(BrushMemory.entries(original[0]));
            require(expected.size() == 3 && expected.get(0).settings().equals(expected.get(1).settings())
                    && !expected.get(0).controls().equals(expected.get(1).controls())
                    && editor.pinned(0) && !editor.pinned(1), "Need two settings-identical entries and the active unpinned variant");
            return true;
        });
        hoverSavedRow("reveal the Delete action on the settings-identical recent row", 1, 159);
        test.click("delete the settings-identical row with the other pin mask from Home", 159, savedRowY(1));
        revision("deleting the other mask leaves the active draft alone", next -> {
            samePreview(preview, next);
            expected.remove(1);
        });
        verifySavedEntries(expected, false, "deleting the other pin mask");
        openPalettes();
        test.click("delete a second snapshot in All saved", 159, allSavedRowY(1));
        revision("the second delete also preserves the working snapshot", next -> {
            samePreview(preview, next);
            expected.remove(1);
        });
        verifySavedEntries(expected, true, "the second delete");
        test.click("undo the second deletion in All saved", 163, 33);
        revision("restore the second deleted snapshot first", next -> {
            samePreview(preview, next);
            expected.add(1, BrushMemory.entries(original[0]).get(2));
        });
        verifySavedEntries(expected, true, "the first Undo");
        test.back("return to Home with the earlier deletion still available to Undo");
        test.click("undo the earlier deletion from Home", 127, BrushPlaytest.SAVED_Y);
        revision("restore the mask-specific snapshot at its original index", next -> {
            samePreview(preview, next);
            expected.add(1, BrushMemory.entries(original[0]).get(1));
        });
        verifySavedEntries(expected, false, "the second Undo");
        test.client("a third Delete Undo is unavailable", mc -> {
            var editor = (BrushScreen) screen(mc);
            require(!editor.preview().canUndoDelete(), "The exhausted Delete history still reported an available Undo");
            return true;
        });
        openPalettes();
        test.frame("palette-saved-pin-identity", image -> fullSavedOutline(image, 0, 5)
                && !BrushPlaytest.mint(image, 5, allSavedRowY(1)));
        clickAllSaved("load the restored snapshot with the interior pin", 1);
        revision("the restored row matches the live treatment but changes its pin controls", next -> samePreview(preview, next));
        test.client("the loaded row has the exact alternate pin mask", mc -> {
            checkAutomaticPins((BrushScreen) screen(mc), 3);
            PlaytestInput.move(mc, 300, 150);
            return true;
        });
        test.frame("palette-saved-pin-identity-loaded", image -> BrushPlaytest.home(image)
                && savedOutline(image, savedRowTop(1), 171)
                && !BrushPlaytest.mint(image, 5, savedRowY(0)));
    }

    private void verifySavedEntries(List<BrushPreset> entries, boolean allSaved, String action) {
        test.server("verify saved order and exact presets after " + action, p -> {
            require(BrushMemory.entries(p.getMainHandItem()).equals(entries) && matches(p.level(), null),
                    "Saved history changed the wrong entry, controls, order, or canvas after " + action);
            return true;
        });
        test.client("receive unchanged draft and the saved entries after " + action, mc -> {
            if (!BrushMemory.entries(mc.player.getMainHandItem()).equals(entries)) return false;
            var editor = (BrushScreen) screen(mc);
            require(editor.showingAllSaved() == allSaved && editor.selectedSaved() == -1 && editor.savedCount() == entries.size(),
                    "Saved history changed the page or entered comparison after " + action);
            require(editor.preview().equals(preview), "Saved history changed the live preview after " + action);
            checkAutomaticPins(editor, 1);
            return true;
        });
    }

    private void fiveColorGradient() {
        test.openEditor();
        test.client("start a fresh five-color Blend on the unpainted magenta wall", mc -> {
            opening = preview = ((BrushScreen) screen(mc)).preview();
            require(preview.creative() && preview.settings().pattern().equals("blend")
                    && preview.settings().mix().size() == 5 && matches(mc.level, null), "Unexpected opening Blend");
            return true;
        });
        pattern("vertical");
    }

    private void inspectLongSavedRow(List<BrushPreview> entries) {
        var six = new BrushPreview[1];
        test.client("record the current six-swatch draft", mc -> {
            six[0] = preview;
            return true;
        });
        appendMaterial(6, "minecraft:red_wool");
        appendMaterial(7, "minecraft:yellow_wool");
        appendMaterial(8, "minecraft:blue_wool");
        saveCurrent(entries);
        test.client("move the pointer off the full saved palette", mc -> {
            PlaytestInput.move(mc, 300, 150);
            return true;
        });
        test.frame("palette-long-saved-idle", image -> BrushPlaytest.home(image)
                && savedOutline(image, savedRowTop(0), 171) && rightSavedPattern(image, 0, "vertical")
                && packedSavedSwatches(image, 9) && BrushPlaytest.gray(image, 150, savedRowY(0), 0x20));
        hoverSavedRow("show actions over the last saved swatch and right-aligned pattern", 0, 123);
        test.frame("palette-long-saved-hover", image -> {
            int y = savedRowTop(0) + 1;
            return BrushPlaytest.home(image) && savedOutline(image, savedRowTop(0), 135)
                    && packedSavedSwatches(image, 8) && BrushPlaytest.gray(image, 137, y, 0x39)
                    && BrushPlaytest.gray(image, 155, y, 0x39);
        });
        deleteSavedRow(entries, 0);
        for (int slot = 8; slot >= 6; slot--) {
            int removed = slot;
            test.removeSwatch("remove the added swatch at slot " + removed, removed);
            revision("remove the last appended swatch from the working copy", next -> {
                var remaining = preview.settings().paletteStrip().subList(0, removed);
                require(next.settings().equals(preview.settings().withColors(remaining)), "Removing an appended swatch changed other colors");
                if (removed == 6) samePreview(six[0], next);
            });
        }
    }

    private static boolean packedSavedSwatches(NativeImage image, int visible) {
        for (int slot = 0; slot < visible; slot++) {
            for (int y = 0; y < 16; y++) for (int x = 0; x < 16; x++) {
                if (sidebarPixel(image, 6 + 16 * slot + x, savedRowTop(0) + 1 + y)
                        != sidebarPixel(image, 6 + 18 * slot + x, 111 + y)) return false;
            }
        }
        return true;
    }

    private void shorterSavedRow() {
        test.server("equip a fresh brush before the shorter locked-row case", p -> {
            DimensionProbe.freshBlendBrush(p);
            return checkMemory(p);
        });
        test.client("receive the brush with no saved palettes", mc -> BrushMemory.entries(mc.player.getMainHandItem()).isEmpty());
        fiveColorGradient();
        var sidebar = new BrushScreen[1];
        var five = new ArrayList<String>();
        String pin = "minecraft:black_concrete", replacement = "minecraft:lime_wool";
        var entries = new ArrayList<BrushPreview>();
        saveCurrent(entries);
        test.client("snapshot the locked first strip", mc -> {
            var editor = sidebar[0] = (BrushScreen) screen(mc);
            five.addAll(editor.savedColors(0));
            require(editor.savedCount() == 1 && five.size() == 5 && five.equals(preview.settings().paletteStrip())
                    && !five.contains(replacement) && !five.contains(pin), "Wrong locked strip " + five);
            return true;
        });
        test.swatch("open Edit on an existing swatch before adding a sixth", 0);
        test.click("click the sixth empty swatch in Edit", BrushPlaytest.cellCenter(5), 56);
        test.client("target an append in Edit and keep all five colors untouched", mc -> {
            var editor = (BrushScreen) screen(mc);
            return editor.editingSwatch() == 5 && editor.workingColors().equals(five) && editor.preview().equals(preview);
        });
        confirmAppend(5, pin);
        // A new editor or history restore here would discard the stale sixth pin.
        test.frame("palette-sixth-pinned", image -> BrushPlaytest.home(image) && BrushPlaytest.gray(image, 5, savedRowY(0), 0x20)
                && stopMatchesWorking(image, 5));
        test.client("the same editor still has six swatches and a pinned sixth", mc -> {
            var editor = (BrushScreen) screen(mc);
            require(editor == sidebar[0] && editor.preview().equals(preview) && editor.selectedSaved() == -1 && editor.pinned(5)
                    && editor.workingColors().equals(preview.settings().mix()) && pin.equals(preview.settings().mix().get(5))
                    && editor.savedCount() == 1 && editor.savedColors(0).equals(five), "Lost the six-color draft or lock");
            return true;
        });
        inspectLongSavedRow(entries);
        test.swatch("open Edit with the third of six swatches targeted", 2);
        test.client("right-click the third swatch in Edit", mc -> {
            var editor = (BrushScreen) screen(mc);
            return PlaytestInput.click(editor, BrushPlaytest.cellCenter(2) * editor.scale(), 56 * editor.scale(),
                    InputConstants.MOUSE_BUTTON_RIGHT);
        });
        revision("slide every later swatch left in its original order", next -> {
            var colors = new ArrayList<>(preview.settings().paletteStrip());
            colors.remove(2);
            require(next.settings().equals(preview.settings().withColors(colors)), "Middle removal moved another color");
            verifyTerrain(next);
        });
        test.client("the sixth pin moves to fifth without changing the lock", mc -> {
            var editor = (BrushScreen) screen(mc);
            require(editor.pinned(4) && !editor.pinned(5) && editor.workingColors().get(4).equals(pin)
                    && editor.savedCount() == 1 && editor.savedColors(0).equals(five), "Middle removal detached the pin or changed the lock");
            return true;
        });
        test.back("return home before recalling the five-swatch lock");
        test.click("return to the locked five-swatch row", 45, savedRowY(0));
        revision("the five-color strip is active again", next -> {
            require(next.settings().paletteStrip().equals(five), "Wrong shorter palette");
            verifyTerrain(next);
        });
        test.swatch("edit the first color of the shorter strip", 0);
        var top = CENTER.above(HALF_HEIGHT);
        test.client("targeting the first swatch leaves the shorter comparison intact", mc -> {
            var editor = (BrushScreen) screen(mc);
            require(editor == sidebar[0] && editor.savedCount() == 1 && editor.selectedSaved() == 0
                    && five.equals(editor.savedColors(0)) && preview.equals(editor.preview())
                    && !replacement.equals(preview.blocks().get(point(top))), "Targeting mutated the locked Gradient");
            verifyTerrain(preview);
            return true;
        });
        test.chooseSwatch(replacement);
        revision("replace only slot one on a five-color copy", next -> {
            var expected = new ArrayList<>(five);
            expected.set(0, replacement);
            require(next.settings().equals(preview.settings().withMix(expected))
                    && replacement.equals(next.blocks().get(point(top))), "Wrong replacement " + next.settings());
            verifyTerrain(next);
        });
        test.client("the original five colors are still locked beside the edited copy", mc -> {
            var editor = (BrushScreen) screen(mc);
            require(editor == sidebar[0] && editor.savedCount() == 1 && editor.savedColors(0).equals(five)
                    && editor.selectedSaved() == -1 && editor.pinned(0) && !editor.pinned(5)
                    && editor.workingColors().equals(preview.settings().paletteStrip()), "Editing replaced the lock");
            return true;
        });
        test.cancelPreview("leave the shorter row without applying");
    }

    private static void automaticBlend(BrushPreview shown, String anchor, boolean distinguishCatalog) {
        var faces = new SwatchFace(shown, BrushClient.preferences().transparent());
        var expected = PaletteBuilder.blend(anchor, Map.of(), Set.of(), shown.creative(),
                BrushColor.MAIN.forPalette(faces, anchor)).roll(5, 0);
        if (distinguishCatalog) {
            var catalog = BrushSettings.defaults("texture", List.of(anchor), 0).automaticPalette(true).mix();
            require(!expected.equals(catalog), "The wall no longer distinguishes client colors from " + catalog);
        }
        require(shown.creative() && shown.source().equals(anchor) && shown.settings().pattern().equals("blend")
                && shown.settings().mix().equals(expected) && shown.blocked().isEmpty()
                && shown.message().isBlank() && !shown.blocks().isEmpty(),
                "Wrong first live Blend for " + anchor + ": " + shown.settings() + ", expected " + expected);
        verifyTerrain(shown);
    }

    private void attackPinkWall(String pink) {
        BrushPreview[] first = {null};
        test.client("attack the fresh pink wall before opening any sidebar", mc -> {
            require(screen(mc) == null && BrushClient.selection() == null && BrushTerrain.current() == null
                    && !BrushClient.ready(), "Previous brush preview leaked into the first Attack");
            KeyMapping.click(mc.options.keyAttack.getDefaultKey());
            return true;
        });
        test.client("only the live face Blend reaches terrain and becomes actionable before J", mc -> {
            var shown = BrushClient.selection();
            require(screen(mc) == null, "Attack unexpectedly opened the editor");
            if (shown == null) {
                require(first[0] == null && BrushTerrain.current() == null && !BrushClient.ready(),
                        "Missing or orphaned automatic preview");
                return false;
            }
            if (first[0] == null) {
                automaticBlend(shown, pink, true);
                first[0] = shown;
            }
            require(first[0].equals(shown), "First automatic preview was replaced before becoming actionable");
            verifyTerrain(shown);
            return BrushClient.ready();
        });
        test.openEditor();
        test.client("J preserves the first actionable automatic preview", mc -> {
            samePreview(first[0], ((BrushScreen) screen(mc)).preview());
            return true;
        });
    }

    private void pinkBlend() {
        String pink = "minecraft:pink_wool";
        var wool = WorkshopStates.decode(pink);
        test.server("equip a blank brush facing a real Pink Wool wall", p -> {
            for (var pos : wall()) p.level().setBlock(pos, wool, Block.UPDATE_CLIENTS);
            DimensionProbe.freshBlendBrush(p);
            return true;
        });
        test.client("receive the unsampled brush and all 527 pink cells", mc -> {
            if (!BrushMemory.mixes(mc.player.getMainHandItem()).isEmpty()) return false;
            for (var pos : wall()) if (mc.level.getBlockState(pos) != wool) return false;
            var hit = ToolTarget.pick(mc.player);
            return hit != null && hit.getBlockPos().equals(CENTER) && mc.player.getOffhandItem().isEmpty();
        });
        attackPinkWall(pink);
        int[] ticks = {0};
        test.client("settle the fresh Pink Wool preview", mc -> {
            preview = ((BrushScreen) screen(mc)).preview();
            PlaytestInput.move(mc, 300, 150);
            return ++ticks[0] >= 45;
        });
        clearFeedback();
        test.frame("palette-pink-wool-blend", BrushPlaytest::home);
        test.client("the working Blend stays in the Pink Wool family", mc -> {
            var editor = (BrushScreen) screen(mc);
            var selected = preview.settings().paletteStrip();
            require(preview.settings().pattern().equals("blend")
                    && editor.pinned(0) && pink.equals(editor.colorBase())
                    && pink.equals(preview.source()) && editor.selectedSaved() == -1 && editor.workingColors().equals(selected)
                    && editor.paletteSize() == 5 && selected.size() == 5,
                    "Wrong fresh Pink Wool selection " + selected);
            checkPink(preview);
            var states = choiceStates(preview, selected);
            require(preview.message().isBlank() && preview.blocked().isEmpty() && !preview.blocks().isEmpty()
                    && preview.blocks().values().stream().map(WorkshopStates::decode).allMatch(states::contains),
                    "The supported pink Blend preview included blocked or unrelated materials: " + selected);
            verifyTerrain(preview);
            return true;
        });
        for (String color : List.of("red", "black", "magenta", "brown")) searchExtended(color);
        transparentFilter();
        checkPickerFaces(true);
        resizeBrowser(1280, 720);
        colorPage();
        resizeBrowser(1920, 1080);
        inspectOakLeaves();
        test.cancelPreview("cancel the color exploration without applying it");
        test.server("color navigation left the Pink Wool wall and brush untouched", p -> {
            for (var pos : BlockPos.betweenClosed(CENTER.offset(-HALF_WIDTH, -HALF_HEIGHT - 1, 0),
                    CENTER.offset(HALF_WIDTH, -HALF_HEIGHT - 1, 0)))
                require(p.level().getBlockState(pos) == BACKDROP, "Edited support at " + pos);
            wallSupport(p.level(), Blocks.AIR.defaultBlockState());
            for (var pos : wall()) require(p.level().getBlockState(pos) == wool, "Edited pink wall at " + pos);
            DimensionProbe.brushMemory(p.getMainHandItem(), List.of());
            return true;
        });
    }

    private static void checkPink(BrushPreview next) {
        String pink = "minecraft:pink_wool";
        var faces = new SwatchFace(next);
        var base = faces.tone(pink);
        var row = next.settings().paletteStrip();
        require(row.size() >= 2 && row.getFirst().equals(pink) && new HashSet<>(row).size() == row.size(),
                "Unexpected pink Blend " + row);
        for (String id : row) {
            require(chromaticCompanion(base, candidateTone(faces, id)),
                    "Pink wool drifted to " + id + ": " + row);
        }
    }

    private static boolean chromaticCompanion(Pigments.Tone anchor, Pigments.Tone candidate) {
        double base = Math.hypot(anchor.a(), anchor.b());
        double chroma = Math.hypot(candidate.a(), candidate.b());
        return Math.abs(anchor.l() - candidate.l()) <= .20 && Math.abs(base - chroma) <= .095
                && chroma >= Math.max(.025, .35 * base) && chroma <= 2.5 * base
                && anchor.a() * candidate.a() + anchor.b() * candidate.b()
                >= base * chroma * Math.cos(Math.toRadians(42));
    }

    private void floatingPinkBlend() {
        String pink = "minecraft:pink_wool";
        var wool = WorkshopStates.decode(pink);
        test.server("equip a fresh Texture brush facing unsupported Pink Wool", p -> {
            require(floatingPink(p.level(), wool), "Expected air directly under every Pink Wool column");
            DimensionProbe.freshBlendBrush(p);
            return true;
        });
        test.client("confirm the client sees the unsupported Pink Wool canvas", mc -> {
            var hit = ToolTarget.pick(mc.player);
            return floatingPink(mc.level, wool) && hit != null && hit.getBlockPos().equals(CENTER)
                    && mc.player.getOffhandItem().isEmpty() && BrushMemory.mixes(mc.player.getMainHandItem()).isEmpty();
        });
        test.openEditor();
        test.client("opening Blend over air is actionable without concrete powder", mc -> {
            preview = ((BrushScreen) screen(mc)).preview();
            require(preview.source().equals(pink) && preview.settings().mode().equals("texture")
                    && preview.settings().pattern().equals("blend"), "Expected a fresh Pink Wool Texture preview");
            require(((BrushScreen) screen(mc)).transparentBlocks(), "Transparent blocks did not survive a new selection");
            automaticBlend(preview, pink, false);
            actionableWithoutFalling(preview);
            PlaytestInput.move(mc, 300, 150);
            return true;
        });
        test.frame("palette-pink-wool-floating", image -> pinkApplyEnabled(image));
        checkPickerFaces(false);
        BrushPreview[] automatic = {null};
        test.client("the untouched working palette omits falling blocks over air", mc -> {
            var editor = (BrushScreen) screen(mc);
            require(editor.selectedSaved() == -1 && editor.workingColors().equals(preview.settings().paletteStrip())
                    && editor.workingColors().stream().noneMatch(PalettePlaytest::isFalling), "Wrong floating Blend");
            automatic[0] = preview;
            return true;
        });
        test.click("shuffle Pink Wool without adding support", SHUFFLE_X, SHUFFLE_Y);
        revision("the generated alternative is actionable over the same air", next -> {
            require(!next.settings().mix().equals(preview.settings().mix())
                    && next.settings().equals(preview.settings().withMix(next.settings().mix())), "Shuffle changed the layout");
            checkPink(next);
            actionableWithoutFalling(next);
        });
        test.frame("palette-pink-wool-floating-alternative", image -> pinkApplyEnabled(image));
        test.server("a stale automatic suggestion preserves the explicit same-anchor offer and revision", p -> {
            var old = automatic[0];
            require(old.id() < preview.id() && old.settings().mix().getFirst().equals(pink)
                    && preview.settings().mix().getFirst().equals(pink)
                    && !old.settings().mix().equals(preview.settings().mix()),
                    "Expected distinct automatic and explicit Pink Wool revisions");
            DimensionProbe.staleSuggestion(p, old, preview);
            return true;
        });
        // No edit, selection refresh or retry between the stale request and this Apply.
        test.apply("accept the explicit Pink Wool offer on the first click after a late suggestion");
        test.server("the accepted revision painted precisely its preview", p -> {
            for (var pos : wall()) {
                var id = preview.blocks().get(point(pos));
                if (p.level().getBlockState(pos) != (id == null ? wool : WorkshopStates.decode(id))) return false;
            }
            DimensionProbe.brushCleared(p);
            return true;
        });
        undoStroke();
        test.server("Undo restores every unsupported pink cell", p -> floatingPink(p.level(), wool));
        test.client("receive the restored Pink Wool before reopening", mc -> floatingPink(mc.level, wool));
        test.openEditor();
        test.click("restore the default Transparent blocks preference", BrushPlaytest.TRANSPARENT_X, SHUFFLE_Y);
        test.client("the next selection will start with transparent blocks disabled", mc -> {
            var editor = (BrushScreen) screen(mc);
            if (editor.transparentBlocks() || BrushClient.preferences().transparent()) return false;
            var next = editor.preview();
            if (next.settings().mix().stream().anyMatch(PalettePlaytest::transparent)) return false;
            actionableWithoutFalling(next);
            return true;
        });
        test.cancelPreview("leave the restored floating Pink Wool wall");
        test.server("the Pink Wool wall still has no support or edits", p -> {
            require(floatingPink(p.level(), wool), "The unsupported Pink Wool setup changed");
            DimensionProbe.brushMemory(p.getMainHandItem(), List.of());
            return true;
        });
    }

    private static boolean pinkApplyEnabled(NativeImage image) {
        return BrushPlaytest.home(image) && BrushPlaytest.idleApply(image);
    }

    private static boolean floatingPink(Level level, BlockState wool) {
        for (var pos : wall()) if (level.getBlockState(pos) != wool) return false;
        for (var pos : BlockPos.betweenClosed(CENTER.offset(-HALF_WIDTH, -HALF_HEIGHT - 1, 0),
                CENTER.offset(HALF_WIDTH, -HALF_HEIGHT - 1, 0)))
            if (!level.getBlockState(pos).isAir()) return false;
        return true;
    }

    private static void actionableWithoutFalling(BrushPreview preview) {
        require(preview.message().isBlank() && preview.blocked().isEmpty() && !preview.blocks().isEmpty(),
                "Pink Wool Blend cannot apply over air: " + preview.message() + " " + preview.blocked());
        require(preview.settings().paletteStrip().stream().noneMatch(PalettePlaytest::isFalling)
                && preview.blocks().values().stream().noneMatch(PalettePlaytest::isFalling),
                "The actionable Pink Wool preview still includes a falling block: " + preview.settings().paletteStrip());
        verifyTerrain(preview);
    }

    private static boolean isFalling(String id) {
        return WorkshopStates.decode(Pigments.swatch(id)).getBlock() instanceof FallingBlock;
    }

    private static void checkFaceMeasurements(Minecraft mc, SwatchFace faces) {
        String oak = "minecraft:oak_leaves";
        var sprite = AtlasReload.read(mc, "oak_leaves");
        var state = WorkshopStates.decode(oak);
        //? if >=26.1 {
        int tint = mc.getBlockColors().getTintSource(state, 0).color(state);
        //?} else {
        /*int tint = mc.getBlockColors().getColor(state, null, null, 0);
        *///?}
        // Apply the inventory tint to the actual leaf pixels, independently of the swatch cache.
        var expected = SwatchSample.measure(sprite.image().getWidth(), sprite.image().getHeight(),
                sprite.frameWidth(), sprite.frameHeight(), (x, y) -> {
                    int pixel = PlaytestFrame.pixel(sprite.image(), x, y);
                    int tinted = pixel & 0xff000000;
                    for (int shift = 0; shift <= 16; shift += 8)
                        tinted |= Math.round((pixel >> shift & 255) * (tint >> shift & 255) / 255f) << shift;
                    return tinted;
                });
        require(faces.metadata(oak) == sprite.sample() && !expected.average().equals(sprite.sample().average())
                && expected.equals(faces.measured(oak)), "Oak foliage lost its inventory tint or changed the raw sprite");
        for (String id : List.of(oak, "minecraft:oak_stairs", "minecraft:oak_slab", "minecraft:prismarine_wall")) {
            var sample = faces.measured(id);
            if (!id.equals(oak)) {
                String parent = id.endsWith("_wall") ? "minecraft:prismarine" : "minecraft:oak_planks";
                require(sample == faces.measured(parent), "Shape did not inherit the full parent profile: " + id);
            }
            require(faces.tone(id).equals(sample.average()) && faces.contrast(id) == sample.contrast()
                    && faces.components(id).equals(sample.components()), "Wrong effective matching data for " + id);
        }
    }

    private static void checkModeSuggestions(String anchor, SwatchFace faces) {
        var creativeOnly = Set.of("minecraft:reinforced_deepslate", "minecraft:budding_amethyst", DIRT_PATH,
                "minecraft:infested_stone", "minecraft:infested_cobblestone", "minecraft:infested_stone_bricks",
                "minecraft:infested_cracked_stone_bricks", "minecraft:infested_mossy_stone_bricks",
                "minecraft:infested_chiseled_stone_bricks", "minecraft:infested_deepslate");
        var ordinary = Set.of("minecraft:diamond_ore", "minecraft:deepslate_gold_ore", "minecraft:oak_leaves",
                "minecraft:gravel", "minecraft:amethyst_block", "minecraft:deepslate");
        var stocked = new HashSet<>(ordinary);
        stocked.addAll(creativeOnly);
        for (boolean creative : List.of(true, false)) {
            String slab = "minecraft:stone_slab", oak = "minecraft:oak_slab", petrified = "minecraft:petrified_oak_slab";
            for (var stock : List.of(Set.<String>of(), Set.of(oak, petrified))) {
                var picker = Pigments.suggestions(slab, stock, BrushSettings.Shape.SLAB, creative, faces);
                var neighbors = PaletteBuilder.neighbors(slab, stock, creative, faces);
                for (var list : List.of(picker, neighbors))
                    require(list.contains(oak) && list.stream().map(Pigments::swatch).noneMatch(petrified::equals),
                            "Expected oak slab without petrified oak for creative=" + creative + ", stock=" + stock);
            }
            for (var stock : List.of(Set.<String>of(), Set.copyOf(stocked))) {
                var choices = Pigments.suggestions(anchor, stock, BrushSettings.Shape.FULL, creative, faces);
                var automatic = PaletteBuilder.neighbors(anchor, stock, creative, faces);
                for (var list : List.of(choices, automatic)) {
                    var expected = new HashSet<>(creative ? stocked : ordinary);
                    if (list == automatic) expected.remove(DIRT_PATH);
                    var items = new HashSet<String>();
                    for (var id : list) items.add(Pigments.swatch(id));
                    if (stock.isEmpty()) items.retainAll(stocked);
                    require(items.equals(expected), (list == choices ? "Picker" : "Automatic")
                            + " suggestions for creative=" + creative + ", unrestricted=" + stock.isEmpty()
                            + ": expected " + expected + ", got " + items);
                }
            }
        }
    }

    private void checkPickerFaces(boolean supported) {
        test.swatch("inspect the Pink Wool anchor", 0);
        test.client("compare all full-block faces with automatic choices " + (supported ? "over support" : "over air"), mc -> {
            var editor = (BrushScreen) screen(mc);
            require(preview.creative() && preview.support().supportsFalling() == supported, "Wrong Pink Wool wall support");
            var faces = new SwatchFace(preview);
            if (supported) checkFaceMeasurements(mc, faces);
            String anchor = preview.settings().paletteStrip().getFirst();
            // Enumerate registry faces independently: both picker and generator use Pigments.candidates.
            var picker = new HashSet<String>();
            for (String item : WorkshopStates.materials()) {
                var shape = Pigments.shape(item);
                if (shape == BrushSettings.Shape.FULL || shape == BrushSettings.Shape.LEAVES)
                    picker.addAll(faces.variants(item, anchor));
            }
            var visible = new HashSet<String>();
            for (int i = 0; i < editor.atlasRows() * COLUMNS; i++) visible.addAll(editor.colorMembers(i));
            require(visible.equals(picker), "Inline browser does not match the supported full-block faces");
            require(!preview.support().clearAbove() && !faces.supported(DIRT_PATH)
                    && editor.colorGroup(DIRT_PATH) >= 0 && visible.contains(DIRT_PATH),
                    "Dirt Path must remain a manual choice on a wall without overhead clearance");
            for (String item : List.of("stripped_oak_log", "stripped_oak_wood", "oak_log", "oak_wood", "oak_leaves",
                    "gravel", "pink_concrete_powder", "diamond_ore", "glass", "sea_lantern", "glowstone",
                    "crafting_table", "smithing_table", "white_glazed_terracotta", "barrel", "furnace",
                    "dropper", "dispenser", "tnt", "redstone_block"))
                require(picker.contains("minecraft:" + item), "Missing manual choice " + item);
            for (String item : List.of("command_block", "bedrock", "spawner", "trial_spawner", "vault",
                    "suspicious_gravel", "suspicious_sand")) {
                String id = "minecraft:" + item;
                require(!visible.contains(id) && !picker.contains(id), "Protected cube in picker: " + id);
            }
            if (supported) {
                supportedFaces = picker;
                checkModeSuggestions(anchor, faces);
            } else require(picker.equals(supportedFaces), "Removing support changed the full-block picker");
            var expected = new HashSet<>(picker);
            require(expected.remove(anchor), "Picker omitted the anchor " + anchor);
            require(expected.remove(DIRT_PATH), "Dirt Path missing from manual choices");
            if (!supported) expected.removeIf(PalettePlaytest::isFalling);
            var actual = PaletteBuilder.neighbors(anchor, Set.of(), true, faces);
            String side = "minecraft:quartz_pillar", end = "minecraft:quartz_pillar[axis=z]";
            require(visible.containsAll(List.of(side, end)) && actual.containsAll(List.of(side, end)),
                    "Quartz pillar side and end must both be independent manual and automatic choices");
            var missing = new HashSet<>(expected);
            missing.removeAll(actual);
            var extra = new HashSet<>(actual);
            extra.removeAll(expected);
            require(missing.isEmpty() && extra.isEmpty() && actual.size() == expected.size(),
                    "Automatic choices differ from the picker: missing " + missing + ", extra " + extra
                    + ", expected " + expected.size() + ", got " + actual.size());
            return true;
        });
        test.back("return without replacing Pink Wool");
        unchangedPreview();
    }

    private void inspectOakLeaves() {
        final int side = 16;
        boolean[] leaf = new boolean[side * side];
        test.swatch("target the first swatch for Oak Leaves", 0);
        test.chooseSwatch("minecraft:oak_leaves");
        test.client("read the Oak Leaves sprite for the pinned working strip", mc -> {
            PlaytestInput.move(mc, 300, 150);
            var source = AtlasReload.read(mc, "oak_leaves").image();
            for (int y = 0; y < side; y++) for (int x = 0; x < side; x++)
                leaf[y * side + x] = (PlaytestFrame.pixel(source, (2 * x + 1) * source.getWidth() / (2 * side),
                        (2 * y + 1) * source.getHeight() / (2 * side)) >>> 24) >= 128;
            return true;
        });
        test.frame("palette-oak-leaves-picker", image -> {
            if (!BrushPlaytest.home(image) || !stopMatchesWorking(image, 0)) return false;
            int panel = sidebarPixel(image, 5, 119);
            int opaque = 0, tinted = 0, transparent = 0, holes = 0;
            for (int i = 0; i < leaf.length; i++) {
                int x = i % side, y = i / side;
                int rgb = PlaytestFrame.pixel(image, 2 * (6 + x) + 1, 2 * (111 + y) + 1) & 0xffffff;
                boolean green = (rgb >> 8 & 255) > Math.max(rgb >> 16 & 255, rgb & 255);
                if (leaf[i]) {
                    opaque++;
                    if (green) tinted++;
                } else {
                    transparent++;
                    if (rgb == panel) holes++;
                }
            }
            // An inset isometric item misses the edges and cannot reproduce the flat sprite's gaps.
            return opaque > 0 && transparent > 0 && tinted >= .98 * opaque && holes >= .98 * transparent;
        });
    }

    private static final int COLUMNS = 7, ATLAS_ROWS = 5;
    private static final List<String> SHARED_OAK = List.of("minecraft:oak_planks", "minecraft:oak_log",
            "minecraft:oak_wood", "minecraft:stripped_oak_log", "minecraft:stripped_oak_wood");

    private static Set<String> hueFaces(BrushScreen editor, int column, Set<String> candidates) {
        var visible = new HashSet<String>();
        for (String id : candidates) {
            if (editor.colorGroup(id) % COLUMNS == column || editor.secondaryColorColumn(id) == column)
                visible.add(id);
        }
        return visible;
    }

    private static boolean transparent(String id) {
        String item = Pigments.swatch(id);
        return item.endsWith("_leaves") || item.equals("minecraft:glass") || item.endsWith("_glass");
    }

    private static boolean transparentToggle(NativeImage image, boolean enabled) {
        if (BrushPlaytest.mint(image, 136, 77)) return false;
        for (int y = 0; y < 8; y++) for (int x = 0; x < 8; x++) {
            boolean ink = enabled ? BrushPlaytest.mint(image, 141 + x, 73 + y)
                    : BrushPlaytest.gray(image, 141 + x, 73 + y, 0xf5);
            if (ink != ((x / 2 + y / 2) % 2 == 0)) return false;
        }
        return true;
    }

    private void openColor(String action) {
        test.editPalette();
        test.client(action, mc -> {
            var editor = (BrushScreen) screen(mc);
            require(editor.editingAutomatic() && editor.editingSwatch() == 0
                    && editor.workingColors().getFirst().equals(BrushPlaytest.selectedColor(editor)),
                    "Palette Edit did not open on the first automatic swatch");
            return true;
        });
    }

    private void leaveColor(String action) {
        test.back(action);
        unchangedPreview();
    }

    private void transparentFilter() {
        checkTransparentRows(false);
        test.frame("palette-transparent-default", image -> BrushPlaytest.home(image)
                && transparentToggle(image, false));
        toggleTransparent(true);
        test.frame("palette-transparent-enabled", image -> BrushPlaytest.home(image)
                && transparentToggle(image, true));
        toggleTransparent(false);
        test.frame("palette-transparent-disabled", image -> BrushPlaytest.home(image)
                && transparentToggle(image, false));
        openColor("inspect the filtered Color atlas");
        unchangedPreview();
        test.client("every group excludes leaves and glass while retaining solid stone and wool", mc -> {
            var editor = (BrushScreen) screen(mc);
            var visible = new HashSet<String>();
            for (int i = 0; i < editor.atlasRows() * COLUMNS; i++) {
                var tile = editor.atlasBlock(i);
                if (tile != null) visible.add(tile);
                visible.addAll(editor.colorMembers(i));
            }
            require(!editor.transparentBlocks() && visible.containsAll(List.of("minecraft:stone", "minecraft:pink_wool",
                    "minecraft:white_wool")) && visible.stream().noneMatch(PalettePlaytest::transparent),
                    "Unexpected filtered atlas: " + visible.stream().filter(PalettePlaytest::transparent).toList());
            return true;
        });
        leaveColor("return to the filtered Pink Wool rows");
        unchangedPreview();
        toggleTransparent(true);
    }

    private void toggleTransparent(boolean enabled) {
        test.click("set Transparent blocks to " + enabled, BrushPlaytest.TRANSPARENT_X, SHUFFLE_Y);
        revision("regenerate the unlocked Pink Wool preview with transparency " + enabled, next -> {
            var mix = next.settings().mix();
            require(!mix.equals(preview.settings().mix()) && next.settings().equals(preview.settings().withMix(mix))
                    && mix.getFirst().equals("minecraft:pink_wool") && next.message().isBlank() && next.blocked().isEmpty()
                    && !next.blocks().isEmpty() && !next.blocks().equals(preview.blocks())
                    && mix.stream().anyMatch(PalettePlaytest::transparent) == enabled,
                    "Failed to refresh the active Pink Wool strip: " + mix);
            verifyTerrain(next);
        });
        checkTransparentRows(enabled);
    }

    private void checkTransparentRows(boolean enabled) {
        test.client("check the Pink Wool working strip with Transparent blocks " + enabled, mc -> {
            var editor = (BrushScreen) screen(mc);
            require(editor.transparentBlocks() == enabled && BrushClient.preferences().transparent() == enabled
                    && editor.selectedSaved() == -1 && editor.savedCount() == 0
                    && editor.workingColors().equals(preview.settings().paletteStrip()), "Wrong active strip after filtering");
            var faces = new SwatchFace(preview, true);
            checkPink(preview);
            require(enabled || editor.workingColors().stream().noneMatch(id -> transparent(id) || faces.measured(id).transparent()),
                    "Transparent match in working palette " + editor.workingColors());
            PlaytestInput.move(mc, 300, 150);
            return true;
        });
    }

    private void colorPage() {
        openColor("open Color with the base block");
        unchangedPreview();
        var map = new ColorMap();
        test.client("enumerate all eligible faces and all absolute hue bands", mc -> {
            map.read((BrushScreen) screen(mc));
            return true;
        });
        map.capture("page");
        test.client("empty atlas spaces ignore clicks", mc -> {
            var editor = (BrushScreen) screen(mc);
            int gap = -1;
            for (int i = 0; i < Math.min(map.atlas.length, COLUMNS * ATLAS_ROWS); i++)
                if (i >= COLUMNS && map.atlas[i] == null && map.atlas[i - COLUMNS] != null) gap = i;
            require(gap >= 0, "Expected a short hue column");
            require(!PlaytestInput.click(editor, BrushPlaytest.atlasCenter(editor, gap) * editor.scale(),
                    map.tileY(gap / COLUMNS) * editor.scale()), "Empty atlas cell accepted a click");
            return true;
        });
        unchangedPreview();
        checkSelectedColor("clicking empty tiles");
        map.checkYellowGroup();
        map.chooseRedOre();
        map.reopenRed();
        for (String name : List.of("green", "brown", "black", "white")) map.chooseAtlas(name);
        map.scrollNeutrals();
        map.chooseSharedOak();
        map.chooseCombined("teal-blue", "cyan_wool", "light_blue_wool", "blue_wool", "ice");
        map.chooseCombined("pink-purple", "pink_wool", "purple_wool", "magenta_wool", "amethyst_block");
        map.chooseCombined("dark-gray", "blackstone", "black_wool");
        map.chooseCombined("neutral", "diorite", "stone");
        map.chooseGrid();
        test.client("remember the selected member before changing hue", mc -> {
            require(map.layouts.size() == COLUMNS, "Missing hue grids: " + map.layouts.keySet());
            require(map.capturedEven, "None of the captured color groups exercised an even-width row");
            map.memberPreview = preview;
            return true;
        });
        map.chooseAtlas("green-again");
        leaveColor("keep the new hue group choice and return home");
        test.frame("palette-color-back", image -> BrushPlaytest.home(image));
        unchangedPreview();
        test.client("the working Blend retained the new hue group choice", mc -> {
            var editor = (BrushScreen) screen(mc);
            require(map.chosen.equals(editor.colorBase()) && editor.workingColors().equals(preview.settings().mix()),
                    "Back lost the selected color");
            return true;
        });
        test.previous("undo the new hue group change");
        revision("Previous restores the exact selected member", next -> samePreview(map.memberPreview, next));
        test.previous("undo only the member choice");
        revision("Previous restores the exact neutral preview", next -> samePreview(map.neutral, next));
    }

    private static final class GridClick {
        final GridProof grid = new GridProof();
        int group, slot, scroll;
        List<String> before;

        boolean choose(BrushScreen editor, int i) {
            grid.read(editor, false);
            return chooseRevealed(editor, i);
        }

        boolean chooseRevealed(BrushScreen editor, int i) {
            before = gridLayout(editor);
            group = editor.activeColorGroup();
            scroll = editor.clusterScroll();
            slot = i;
            require(editor.atlasBlock(group).equals(BrushPlaytest.selectedColor(editor))
                    && slot != editor.selectedColorSlot(), "Expected a click away from the group tile");
            return clickColor(editor, slot);
        }

        void verify(BrushScreen editor) {
            require(editor.activeColorGroup() == group, "Choosing slot " + slot + " left group " + group);
            verifyLayout(editor);
        }

        void verifyLayout(BrushScreen editor) {
            require(before.equals(gridLayout(editor)), "Choosing slot " + slot + " rearranged group " + group);
            require(editor.selectedColorSlot() == slot, "Selection did not follow the click at " + slot);
            require(editor.clusterScroll() == scroll, "Selecting a group member shifted the grid");
            grid.read(editor, false);
        }
    }

    private static List<String> gridLayout(BrushScreen editor) {
        int group = editor.activeColorGroup();
        var layout = java.util.stream.IntStream.range(0, editor.colorSlots()).mapToObj(editor::colorBlock).toList();
        require(group >= 0 && layout.contains(editor.atlasBlock(group)), "Missing representative of group " + group);
        return layout;
    }

    private static int searchSlots(BrushScreen editor) {
        return Math.ceilDiv(editor.panelHeight() - 27 - BrushPlaytest.gridTop(editor), 18) * 9;
    }

    private static boolean fullyVisible(BrushScreen editor, int slot) {
        return editor.colorY(slot) >= BrushPlaytest.gridTop(editor) && editor.colorY(slot) + 18 <= editor.panelHeight() - 27;
    }

    private static final class GridProof {
        int[] left;
        int selected, marginX, marginY, top, origin, bottom;
        boolean even;

        void read(BrushScreen editor, boolean search) {
            left = new int[search ? searchSlots(editor) : editor.colorSlots()];
            require(left.length > 0 && left.length % 9 == 0, "Incomplete grid rows");
            Arrays.fill(left, -1);
            selected = search ? -1 : editor.selectedColorSlot();
            even = false;
            marginX = -1;
            bottom = editor.panelHeight() - 27;
            int height = left.length / 9 * 18;
            top = BrushPlaytest.gridTop(editor);
            int viewport = bottom - top;
            origin = top - (search ? 0 : editor.clusterScroll());
            if (!search) require(editor.clusterMaxScroll() == Math.max(0, height - viewport), "Wrong hue scroll range");
            require(editor.colorSize() == 18, "Expected full-size tiles");
            int widest = 0, previous = 9;
            for (int start = 0; start < left.length; start += 9) {
                int first = -1, last = -1;
                for (int i = start; i < start + 9; i++) {
                    if ((search ? editor.searchResult(i) : editor.colorBlock(i)) == null) continue;
                    if (first < 0) first = i;
                    last = i;
                }
                if (search && first < 0) continue;
                require(first >= 0, "Empty hue row at " + start);
                int y = origin + start / 9 * 18;
                int span = last - first + 1;
                if (!search) {
                    widest = Math.max(widest, span);
                    require(span <= previous && widest - span <= 1,
                            "Unbalanced hue row at " + start + ": width " + span + ", previous " + previous + ", widest " + widest);
                    previous = span;
                    if (span < 9 && y >= top && y + 18 <= bottom) {
                        marginX = (89 - 9 * span) / 2;
                        marginY = y + 9;
                    }
                }
                even |= span % 2 == 0;
                for (int i = first; i <= last; i++) {
                    int x = search ? 5 + 18 * (i - start) : 89 - 9 * span + 18 * (i - first);
                    if ((search ? editor.searchResult(i) : editor.colorBlock(i)) == null) {
                        require(search, "Gap between hue tiles at " + i);
                        continue;
                    }
                    require(editor.colorX(i) == x && editor.colorY(i) == y,
                            "Misplaced " + (search ? "search result" : "color") + " at " + i
                            + ": expected x" + x + ", got " + editor.colorX(i));
                    left[i] = x;
                }
            }
            if (!search) require(selected >= 0 && left[selected] >= 0 && fullyVisible(editor, selected),
                    "Selected tile missing or clipped at " + selected);
        }

        boolean firstRowVisible(NativeImage image) {
            if (origin != top || image.getWidth() != 1920 || image.getHeight() != 1080) return false;
            int occupied = 0;
            for (int i = 0; i < 9; i++) {
                if (left[i] < 0) continue;
                int x = left[i] + 9;
                if (!BrushPlaytest.gray(image, x, top - 1, 0x20)) return false;
                if (i == selected ? !BrushPlaytest.mint(image, x, top) : !BrushPlaytest.gray(image, x, top, 0x39))
                    return false;
                occupied++;
            }
            return occupied > 0;
        }

        boolean highlight(NativeImage image) {
            for (int i = 0; i < left.length; i++) {
                int y = origin + 9 + 18 * (i / 9);
                if (left[i] >= 0 && y >= top && y < bottom && BrushPlaytest.mint(image, left[i], y) != (i == selected))
                    return false;
            }
            return true;
        }
    }

    private static boolean clickColor(BrushScreen editor, int i) {
        int half = editor.colorSize() / 2;
        return PlaytestInput.click(editor, (editor.colorX(i) + half) * editor.scale(),
                (editor.colorY(i) + half) * editor.scale());
    }

    // Explicit gradient endpoints and automatic candidates use the main color, unlike atlas tiles.
    private static Pigments.Faces gradientFaces(BrushPreview preview) {
        var source = new SwatchFace(preview, BrushClient.preferences().transparent());
        return new Pigments.Faces() {
            @Override public Pigments.Tone tone(String id) { return candidateTone(source, id); }
            @Override public double contrast(String id) { return source.contrast(id); }
            @Override public boolean included(String id) { return source.included(id); }
            @Override public boolean supported(String id) { return source.supported(id); }
            @Override public List<String> materials(boolean creative, BrushSettings.Shape shape) {
                return source.materials(creative, shape);
            }
            @Override public List<String> variants(String item, String sample) { return source.variants(item, sample); }
        };
    }

    private static Pigments.Tone candidateTone(SwatchFace faces, String id) {
        var parts = faces.components(id);
        return parts.isEmpty() ? faces.tone(id) : parts.getFirst();
    }

    private final class ColorMap {
        static final String ORE = "minecraft:nether_gold_ore";
        Pigments.Tone oreTarget;
        final Map<Integer, Set<String>> members = new HashMap<>();
        String[] atlas;
        int[] pixels;
        int target, active;
        final GridProof grid = new GridProof();
        final int[] atlasLeft = new int[COLUMNS], atlasWidth = new int[COLUMNS];
        boolean capturedEven;
        final Map<Integer, List<String>> layouts = new HashMap<>();
        String chosen;
        BrushPreview neutral, memberPreview;
        SwatchFace faces;

        void read(BrushScreen editor) {
            faces = new SwatchFace(preview);
            atlas = new String[COLUMNS * editor.atlasRows()];
            pixels = new int[atlas.length];
            for (int i = 0; i < atlas.length; i++) atlas[i] = editor.atlasBlock(i);
            verifyAtlas(atlas, pixels, editor);
            int edge = 6, minWidth = 166, maxWidth = 0;
            for (int col = 0; col < COLUMNS; col++) {
                atlasLeft[col] = editor.atlasX(col);
                int width = atlasWidth[col] = editor.atlasWidth(col);
                if (atlas[col] == null) {
                    require(width == 0, "Empty hue column has width at " + col);
                    continue;
                }
                require(width > 0 && atlasLeft[col] == edge, "Gap or overlap before hue column " + col);
                minWidth = Math.min(minWidth, width);
                maxWidth = Math.max(maxWidth, width);
                edge += width;
            }
            require(edge == 172 && maxWidth - minWidth <= 1, "Hue columns did not evenly span x6 through x171");
            var otherFaces = new SwatchFace(preview);
            var primary = new HashMap<Integer, Set<String>>();
            boolean colorVaries = false, lightnessVaries = false, rawEdgesVary = false, effectiveEdgesVary = false;
            String base = editor.colorBase();
            for (String id : Pigments.suggestions(base, Set.of(), Pigments.shape(base), true, faces)) {
                int group = editor.colorGroup(id);
                require(group >= 0 && group < atlas.length && atlas[group] != null, "No group for " + id);
                int secondary = editor.secondaryColorColumn(id);
                int difference = Math.abs(group % COLUMNS - secondary);
                require(secondary == -1 || (secondary > 0 && secondary < COLUMNS && atlas[secondary] != null
                        && group % COLUMNS != 0 && (difference == 1 || difference == COLUMNS - 2)),
                        "Invalid secondary hue " + secondary + " for " + id + " in group " + group);
                primary.computeIfAbsent(group, k -> new HashSet<>()).add(id);
                var sample = faces.metadata(id);
                double color = sample.colorVariance(), lightness = sample.lightnessVariance();
                double rawEdge = sample.edgeContrast(), effectiveEdge = faces.measured(id).edgeContrast();
                require(sample == faces.metadata(id), "Sprite metadata was not cached for " + id);
                require(sample == otherFaces.metadata(id), "Sprite metadata was not shared across swatches for " + id);
                require(sample.pixelCount() > 0 && Double.isFinite(color) && color >= 0
                        && Double.isFinite(lightness) && lightness >= 0
                        && validEdgeContrast(rawEdge) && validEdgeContrast(effectiveEdge),
                        "Invalid sprite measurements for " + id + ": " + sample);
                colorVaries |= color > 0;
                lightnessVaries |= lightness > 0;
                rawEdgesVary |= rawEdge > 0;
                effectiveEdgesVary |= effectiveEdge > 0;
                LogUtils.getLogger().info("Color face {} rgb {} pixelCount {} colorVariance {} lightnessVariance {} contrast {} "
                                + "edgeContrast {} rawEdgeContrast {}", id, faces.tone(id).rgb() & 0xffffff,
                        sample.pixelCount(), color, lightness, faces.contrast(id), effectiveEdge, rawEdge);
            }
            require(colorVaries && lightnessVaries, "Expected both color and lightness variation across the atlas");
            require(rawEdgesVary && effectiveEdgesVary, "Expected nonzero raw and effective edge contrast across the atlas");
            require(primary.values().stream().flatMap(Set::stream).collect(java.util.stream.Collectors.toSet())
                    .equals(supportedFaces), "Primary atlas faces and full-block picker differ");
            var white = primary.getOrDefault(editor.colorGroup("minecraft:white_wool"), Set.of());
            LogUtils.getLogger().info("White group primary faces {}", String.join(",", white.stream().sorted().toList()));
            require(white.containsAll(List.of("minecraft:white_wool", "minecraft:sea_lantern", "minecraft:verdant_froglight",
                    "minecraft:verdant_froglight[axis=z]")) && !white.contains("minecraft:polished_diorite"),
                    "White group lost a light or included polished diorite: " + white);
            var appearances = new HashMap<String, Integer>();
            for (int i = 0; i < atlas.length; i++) {
                var visible = editor.colorMembers(i);
                if (atlas[i] == null) {
                    require(visible.isEmpty(), "Empty tile has members at " + i);
                    continue;
                }
                var ids = primary.getOrDefault(i, Set.of());
                require(ids.contains(atlas[i]), "Missing primary representative at " + i + ": " + ids);
                var unique = Set.copyOf(visible);
                require(unique.size() == visible.size() && unique.containsAll(ids)
                        && supportedFaces.containsAll(unique), "Duplicate, missing or invalid faces at " + i + ": " + visible);
                members.put(i, unique);
                for (String id : visible)
                    require(appearances.merge(id, 1, Integer::sum) <= 3, "More than three groups for " + id);
            }
            int red = roleGroup(editor, ORE, BrushColor.MAIN);
            int gold = roleGroup(editor, ORE, BrushColor.ACCENT);
            require(editor.colorGroup(ORE) == red && red % COLUMNS == 1 && gold % COLUMNS == 3 && redTile(editor.atlasTone(red))
                    && editor.atlasTone(gold).l() > editor.atlasTone(red).l() && appearances.get(ORE) == 2,
                    "Nether Gold Ore should occur only in its red and gold groups");
            String glazed = "minecraft:black_glazed_terracotta";
            var glazedGroups = members.keySet().stream().filter(g -> members.get(g).contains(glazed)).toList();
            require(glazedGroups.stream().anyMatch(g -> g % COLUMNS == 1)
                    && glazedGroups.stream().anyMatch(g -> g % COLUMNS == 0 && editor.atlasTone(g).l() < .5),
                    "Expected red and dark neutral glazed terracotta matches: " + glazedGroups);
            String redstone = "minecraft:redstone_ore";
            int gray = roleGroup(editor, redstone, BrushColor.MAIN);
            int oreRed = roleGroup(editor, redstone, BrushColor.ACCENT);
            require(gray % COLUMNS == 0 && redTile(editor.atlasTone(oreRed)) && appearances.get(redstone) == 2,
                    "Redstone Ore must stay in gray and red, without a pink blend");
            var dyes = List.of(List.of("white", "light_gray", "gray", "black"), List.of("red"),
                    List.of("brown", "orange"), List.of("yellow"), List.of("lime", "green"),
                    List.of("cyan", "light_blue", "blue"), List.of("magenta", "purple"));
            for (int column = 0; column < dyes.size(); column++) for (String dye : dyes.get(column))
                for (String material : List.of("wool", "concrete", "concrete_powder")) {
                    String id = "minecraft:" + dye + "_" + material;
                    require(editor.colorGroup(id) % COLUMNS == column, id + " missing from hue " + column);
                }
            int lime = editor.colorGroup("minecraft:lime_wool"), bamboo = editor.colorGroup("minecraft:bamboo_planks");
            require(lime % COLUMNS == 4 && bamboo % COLUMNS == 3, "Lime Wool or Bamboo in the wrong hue");
            require(editor.colorGroup("minecraft:ice") % COLUMNS == 5
                    && editor.colorGroup("minecraft:ice") < editor.colorGroup("minecraft:blue_wool"), "Wrong blue shades");
            require(editor.colorGroup("minecraft:pink_wool") % COLUMNS == 6
                    && editor.colorGroup("minecraft:amethyst_block") % COLUMNS == 6, "Wrong pink or amethyst hue");
            require(editor.colorGroup("minecraft:polished_diorite") == COLUMNS
                    && editor.colorGroup("minecraft:white_wool") == 0, "Expected Polished Diorite one shade below White Wool");
            require(editor.colorGroup("minecraft:red_glazed_terracotta") % COLUMNS == 1
                    && editor.colorGroup("minecraft:magenta_glazed_terracotta") % COLUMNS == 6,
                    "Wrong glazed terracotta hues");
            var sizes = members.values().stream().mapToInt(Set::size).summaryStatistics();
            long items = members.values().stream().flatMap(Set::stream).map(Pigments::swatch).distinct().count();
            LogUtils.getLogger().info("Color atlas: {} eligible full-block faces, {} distinct items, {} groups, "
                    + "max height {}, largest group {}", appearances.size(), items, sizes.getCount(),
                    editor.atlasRows(), sizes.getMax());
            for (int i = 0; i < atlas.length; i++) if (atlas[i] != null) {
                LogUtils.getLogger().info("Color group {} tile {} rgb {} faces {}", i, atlas[i], pixels[i] & 0xffffff,
                        String.join(",", members.get(i).stream().sorted().toList()));
                LogUtils.getLogger().info("Color primary {} faces {}", i,
                        String.join(",", primary.get(i).stream().sorted().toList()));
                LogUtils.getLogger().info("Color visible {} faces {}", i, String.join(",", visibleFaces(editor, i)));
            }
        }

        Set<String> visibleFaces(BrushScreen editor, int group) {
            var ids = new java.util.TreeSet<>(members.get(group));
            ids.removeIf(id -> editor.colorGroup(id) != group);
            return ids;
        }

        int roleGroup(BrushScreen editor, String id, BrushColor role) {
            int index = editor.colorGroup(id, role);
            require(members.containsKey(index) && members.get(index).contains(id), "Missing " + role + " for " + id);
            return index;
        }

        Pigments.Tone primaryTone(String id) {
            return (faces.dominant(id) || !faces.visibleAverage(id) ? BrushColor.MAIN : BrushColor.AVERAGE).tone(faces, id);
        }

        boolean redTile(Pigments.Tone tone) {
            int rgb = tone.rgb();
            return tone.l() < .7 && (rgb >> 16 & 255) > Math.max(rgb >> 8 & 255, rgb & 255) + 20;
        }

        int tileY(int row) {
            int height = Math.min(12, 48 / (atlas.length / COLUMNS));
            return 90 + height / 2 + row * height;
        }

        void capture(String name) {
            checkSelectedColor(name);
            test.client("verify the lightness and chroma of the hue grid on " + name, mc -> {
                var editor = (BrushScreen) screen(mc);
                sameAtlas(editor, atlas);
                for (int i = 0; i < atlas.length; i++)
                    require(editor.atlasWidth(i) == atlasWidth[i % COLUMNS] && editor.atlasX(i) == atlasLeft[i % COLUMNS],
                            "Hue positions changed at " + i);
                int group = editor.activeColorGroup();
                active = group;
                int column = group % COLUMNS;
                require(members.containsKey(group) && (members.get(group).contains(editor.colorBase())
                        || editor.secondaryColorColumn(editor.colorBase()) == column),
                        "Active tile does not contain " + editor.colorBase());
                require(group / COLUMNS < ATLAS_ROWS, "Selection outside the five shades");
                var visible = new HashSet<String>();
                var expected = hueFaces(editor, column, supportedFaces);
                var layout = gridLayout(editor);
                require(layouts.computeIfAbsent(column, k -> layout).equals(layout), "Grid moved in column " + column);
                int width = Math.min(9, (int) Math.ceil(Math.sqrt(expected.size())));
                require(layout.size() == 9 * Math.ceilDiv(expected.size(), width), "Wrong height for hue " + column);
                grid.read(editor, false);
                capturedEven |= grid.even;
                int selected = grid.selected;
                if (ORE.equals(editor.colorBase()))
                    require(oreTarget.equals(editor.colorTone(selected)), "Wrong ore component at " + selected);
                double limit = Double.POSITIVE_INFINITY;
                double firstRowLightness = 0, lastRowLightness = 0;
                double chromaChange = 0;
                int chromaPairs = 0;
                for (int row = 0; row < layout.size() / 9; row++) {
                    double darkest = limit;
                    double lightness = 0;
                    var rowTones = new ArrayList<Pigments.Tone>();
                    for (int col = 0; col < 9; col++) {
                        int i = row * 9 + col;
                        String id = layout.get(i);
                        if (id == null) continue;
                        require(expected.contains(id) && visible.add(id),
                                "Wrong or repeated member " + id + " at " + i);
                        var tone = editor.colorTone(i);
                        int primary = editor.colorGroup(id);
                        require(primaryTone(id).equals(tone),
                                "Wrong hue or hidden component at " + i + " for " + id);
                        if (id.equals(atlas[primary]))
                            require(editor.atlasTone(primary).equals(tone), "Representative changed tone in " + primary);
                        // Nearby tones can trade rows. Both faces can move by up to .035 OKLab lightness.
                        require(tone.l() <= limit + .07 + 1e-9, "Lighter tile " + id + " in row " + row + " of " + name
                                + ": " + tone.l() + " exceeds earlier row minimum " + limit + " by more than .07");
                        darkest = Math.min(darkest, tone.l());
                        lightness += tone.l();
                        rowTones.add(tone);
                    }
                    limit = darkest;
                    require(!rowTones.isEmpty(), "Empty row " + row + " in hue " + name);
                    lastRowLightness = lightness / rowTones.size();
                    if (row == 0) firstRowLightness = lastRowLightness;
                    // Compare the halves at equal distances from the center, ignoring the optional center tile.
                    for (int i = 0; i < rowTones.size() / 2; i++) {
                        var left = rowTones.get(i);
                        var right = rowTones.get(rowTones.size() - 1 - i);
                        chromaChange += Math.hypot(right.a(), right.b()) - Math.hypot(left.a(), left.b());
                        chromaPairs++;
                    }
                }
                require(visible.equals(expected), "Incomplete group " + group + ": " + visible + ", expected " + expected);
                if (column == 2 || column == 3) {
                    require(visible.containsAll(SHARED_OAK), "Missing shared oak faces in hue " + column + ": " + visible);
                    for (String id : SHARED_OAK) {
                        int primary = editor.colorGroup(id) % COLUMNS;
                        int secondary = editor.secondaryColorColumn(id);
                        require((primary == 2 && secondary == 3) || (primary == 3 && secondary == 2),
                                "Oak should span brown and yellow: " + id + " has " + primary + " and " + secondary);
                    }
                }
                if (name.equals("brown")) {
                    require(firstRowLightness > lastRowLightness,
                            "Brown/orange must get darker down the grid: top " + firstRowLightness
                            + ", bottom " + lastRowLightness);
                    require(chromaPairs > 0, "No left and right brown/orange swatches to compare");
                    double meanChromaChange = chromaChange / chromaPairs;
                    require(meanChromaChange > .015,
                            "Brown/orange must get more vivid to the right: mean chroma change " + meanChromaChange);
                }
                LogUtils.getLogger().info("Color {} base {} group {} column {} visible {} scroll {}/{} evenRow {}",
                        name, editor.colorBase(), group, column, visible.size(), editor.clusterScroll(), editor.clusterMaxScroll(), grid.even);
                PlaytestInput.move(mc, 300, 150);
                return true;
            });
            test.frame("palette-color-" + name, image -> {
                if (!BrushPlaytest.subpage(image) || !grid.highlight(image)) return false;
                for (int i = 0; i < atlas.length; i++) {
                    int absolute = i;
                    int x = atlasLeft[i % COLUMNS], width = atlasWidth[i % COLUMNS], y = tileY(i / COLUMNS);
                    for (int dx = 0; dx < width; dx++) {
                        int inset = Math.min(dx, width - 1 - dx);
                        if (absolute == active && inset == 0) {
                            if (!BrushPlaytest.mint(image, x + dx, y)) return false;
                        } else {
                            int expected = absolute == active && inset == 1 ? 0x202020 : pixels[absolute];
                            if ((PlaytestFrame.pixel(image, 2 * (x + dx), 2 * y) & 0xffffff) != expected) return false;
                        }
                    }
                }
                return true;
            });
            test.client("blank grid margins ignore clicks on " + name, mc -> {
                var editor = (BrushScreen) screen(mc);
                if (grid.marginX >= 0) require(!PlaytestInput.click(editor, grid.marginX * editor.scale(), grid.marginY * editor.scale()),
                        "A blank grid margin accepted a click");
                require(editor.preview().equals(preview), "A blank grid click changed the palette");
                return true;
            });
        }

        private record Cell(int group, int slot, String id, int x, int top) {}

        private final class NeutralStack {
            final List<Cell> cells = new ArrayList<>();
            BrushPreview white;
            int start, scroll, max, middle, selected, group, bottom;
            Cell picked;

            void read(BrushScreen editor) {
                start = editor.activeColorGroup();
                white = preview;
                require(start == 0 && editor.clusterScroll() == 0, "White did not open at the top of the neutral column");
                var layout = gridLayout(editor);
                var ids = new HashSet<String>();
                for (int row = 0; row < layout.size(); row += 9) {
                    int first = row, last = row + 8;
                    while (first <= last && layout.get(first) == null) first++;
                    require(first <= last, "Empty row in continuous neutral grid at " + row);
                    while (layout.get(last) == null) last--;
                    for (int i = first; i <= last; i++) {
                        String id = layout.get(i);
                        if (id == null) continue;
                        int g = editor.colorGroup(id);
                        require(g % COLUMNS == 0 && ids.add(id), "Wrong or repeated neutral face " + id);
                        int x = 89 - 9 * (last - first + 1) + (i - first) * 18;
                        cells.add(new Cell(g, i, id, x, 142 + row / 9 * 18));
                    }
                }
                bottom = editor.panelHeight() - 27;
                max = layout.size() / 9 * 18 - (bottom - 142);
                middle = max / 36 * 18;
                require(middle > 0 && middle < max, "Need an overflowing neutral grid");
                verify(editor);
            }

            void verify(BrushScreen editor) {
                require(editor.clusterMaxScroll() == max && editor.clusterScroll() == scroll,
                        "Unexpected cluster offset " + editor.clusterScroll() + "/" + editor.clusterMaxScroll()
                        + " expected " + scroll + "/" + max);
                group = editor.activeColorGroup();
                selected = editor.selectedColorSlot();
                for (var cell : cells) {
                    require(cell.id.equals(editor.colorBlock(cell.slot))
                            && editor.colorX(cell.slot) == cell.x
                            && editor.colorY(cell.slot) == cell.top - scroll,
                            "Cluster layout moved independently of scroll at " + cell + ", scroll " + scroll);
                }
            }

            boolean wheel(BrushScreen editor, int stop) {
                require(editor.preview().equals(white) && editor.activeColorGroup() == start
                        && editor.colorBase().equals(atlas[start]) && editor.selectedColorSlot() == selected,
                        "Browsing the neutral stack changed the active choice");
                verify(editor);
                if (scroll == stop) {
                    verifyTerrain(white);
                    return true;
                }
                int rows = Integer.compare(stop, scroll);
                require(editor.mouseScrolled(89 * editor.scale(), (bottom - 8) * editor.scale(), 0, -rows),
                        "The neutral stack ignored the wheel");
                scroll = Math.clamp(scroll + 18 * rows, 0, max);
                return false;
            }

            boolean frame(NativeImage image) {
                if (!BrushPlaytest.subpage(image) || !BrushPlaytest.mint(image, atlasLeft[0], tileY(group / COLUMNS))) return false;
                var shown = new HashSet<Integer>();
                for (var cell : cells) {
                    int y = cell.top - scroll;
                    if (y + 18 <= 142 || y >= bottom) continue;
                    shown.add(cell.group);
                    int probe = (Math.max(y, 142) + Math.min(y + 18, bottom)) / 2;
                    boolean active = cell.group == group && cell.slot == selected;
                    if (active ? !BrushPlaytest.mint(image, cell.x, probe) : !BrushPlaytest.gray(image, cell.x, probe, 0x39))
                        return false;
                }
                return shown.size() >= 2;
            }

            boolean choose(BrushScreen editor, boolean clipped) {
                for (var cell : cells) {
                    int y = cell.top - scroll;
                    if (clipped ? y < 304 || y >= bottom || y + 18 <= bottom : y < 142 || y + 18 > bottom) continue;
                    if (cell.group == start || isFalling(cell.id)) continue;
                    int jump = Math.clamp(cell.top - 142 + 9 - (bottom - 142) / 2, 0, max);
                    if (jump == scroll || Math.abs(jump - scroll) == 1) continue;
                    picked = cell;
                    int clickY = (y + Math.min(y + 18, bottom)) / 2;
                    return PlaytestInput.click(editor, (cell.x + 9) * editor.scale(), clickY * editor.scale());
                }
                throw new AssertionError("Missing distinct selectable neutral block at offset " + scroll);
            }
        }

        void scrollNeutrals() {
            var stack = new NeutralStack();
            test.client("measure the continuous light-to-dark neutral grid", mc -> {
                stack.read((BrushScreen) screen(mc));
                return true;
            });
            test.frame("palette-stack-top", stack::frame);
            test.client("wheel to the middle of the neutral column", mc ->
                    stack.wheel((BrushScreen) screen(mc), stack.middle));
            test.frame("palette-stack-middle", stack::frame);
            test.client("wheel to the last neutral row without editing", mc ->
                    stack.wheel((BrushScreen) screen(mc), stack.max));
            test.frame("palette-stack-bottom", stack::frame);
            test.client("wheel up one row so revealing another group would shift the viewport", mc ->
                    stack.wheel((BrushScreen) screen(mc), stack.max - 18));
            test.frame("palette-stack-before-selection", stack::frame);
            chooseScrolled(stack, false);
            test.client("return to the middle of the neutral stack", mc -> {
                stack.scroll = 0;
                stack.verify((BrushScreen) screen(mc));
                return true;
            });
            test.client("wheel in the extended area to a newly exposed row", mc ->
                    stack.wheel((BrushScreen) screen(mc), stack.middle));
            chooseScrolled(stack, true);
        }

        void chooseScrolled(NeutralStack stack, boolean extended) {
            test.client(extended ? "click the exposed portion of the clipped last row" : "click a visible block in another neutral group",
                    mc -> stack.choose((BrushScreen) screen(mc), extended));
            revision("the scrolled block regenerates the live Blend", next -> {
                colorRevision(next);
                require(stack.picked.id.equals(next.settings().mix().getFirst()), "Wrong base after scrolling");
            });
            test.client("move the group and block highlights without moving the grid", mc -> {
                var editor = (BrushScreen) screen(mc);
                stack.verify(editor);
                require(stack.group == stack.picked.group && stack.selected == stack.picked.slot
                        && stack.picked.id.equals(BrushPlaytest.selectedColor(editor))
                        && stack.picked.id.equals(editor.colorBase()), "Wrong highlight after scrolling");
                PlaytestInput.move(mc, 300, 150);
                return true;
            });
            test.frame(extended ? "palette-stack-extended" : "palette-stack-selected", stack::frame);
            leaveColor("keep the scrolled choice and return home");
            test.previous("undo the scrolled base choice");
            revision("restore the white preview exactly", next -> {
                samePreview(stack.white, next);
                stack.white = next;
            });
            openColor("reopen the white group after Undo");
            checkSelectedColor("restoring white");
        }

        void chooseAtlas(String name) {
            test.client("find the " + name + " group using visible block faces", mc -> {
                var editor = (BrushScreen) screen(mc);
                target = -1;
                double best = Double.POSITIVE_INFINITY;
                for (int i = 0; i < atlas.length; i++) {
                    if (atlas[i] == null) continue;
                    var tone = editor.atlasTone(i);
                    int rgb = tone.rgb();
                    int contrast = (rgb >> 8 & 255) - Math.max(rgb >> 16 & 255, rgb & 255);
                    int col = i % COLUMNS;
                    double light = tone.l();
                    double score = switch (name) {
                        case "green", "green-again" -> col == 4 && contrast >= 20 && Math.hypot(tone.a(), tone.b()) >= .06
                                ? Math.abs(light - .6) - contrast / 255.0 : Double.POSITIVE_INFINITY;
                        case "brown" -> col == 2 && light >= .35 && light <= .7
                                ? Math.abs(light - .5) - members.get(i).size() : Double.POSITIVE_INFINITY;
                        case "black" -> col == 0 ? light : Double.POSITIVE_INFINITY;
                        case "white" -> i == editor.colorGroup("minecraft:white_wool") ? 0 : Double.POSITIVE_INFINITY;
                        default -> throw new AssertionError("Unknown color " + name);
                    };
                    if (score < best) {
                        best = score;
                        target = i;
                    }
                }
                require(target >= 0, "Missing " + name + " atlas tile");
                chosen = atlas[target];
                return true;
            });
            clickRepresentative(name);
        }

        void chooseCombined(String name, String... examples) {
            test.client("find the " + name + " primary blocks in one hue column", mc -> {
                var editor = (BrushScreen) screen(mc);
                target = editor.colorGroup("minecraft:" + examples[0]);
                require(target >= 0, "Missing primary group for " + examples[0]);
                for (String block : examples) {
                    int other = editor.colorGroup("minecraft:" + block);
                    require(other >= 0 && target % COLUMNS == other % COLUMNS,
                            block + " group " + other + " differs from " + examples[0] + " group " + target);
                }
                chosen = atlas[target];
                return true;
            });
            clickRepresentative(name);
            test.client("all example blocks are visible in " + name, mc -> {
                var layout = gridLayout((BrushScreen) screen(mc));
                for (String block : examples)
                    require(layout.contains("minecraft:" + block), "Missing " + block + " from the " + name + " grid");
                return true;
            });
        }

        void chooseSharedOak() {
            String oak = "minecraft:oak_planks";
            var click = new GridClick();
            test.client("find the secondary hue for Oak Planks", mc -> {
                var editor = (BrushScreen) screen(mc);
                target = editor.secondaryColorColumn(oak);
                require((target == 2 || target == 3) && editor.colorGroup(oak) % COLUMNS != target,
                        "Missing secondary hue for Oak Planks");
                chosen = atlas[target];
                return true;
            });
            clickRepresentative("oak-secondary-hue");
            test.client("click the Oak Planks swatch in its secondary hue", mc -> {
                var editor = (BrushScreen) screen(mc);
                int slot = gridLayout(editor).indexOf(oak);
                require(slot >= 0, "Oak Planks are missing from their secondary hue");
                return BrushPlaytest.revealSlot(editor, slot) && click.chooseRevealed(editor, slot);
            });
            revision("apply Oak Planks to the live Blend", next -> {
                colorRevision(next);
                require(next.settings().mix().getFirst().equals(oak), "Shared swatch applied the wrong face");
            });
            test.client("Oak Planks stay selected at the same slot and scroll in the secondary hue", mc -> {
                var editor = (BrushScreen) screen(mc);
                int activeGroup = editor.activeColorGroup();
                require(activeGroup % COLUMNS == target && oak.equals(editor.colorBase()),
                        "Selecting shared Oak Planks switched away from hue " + target);
                click.verifyLayout(editor);
                return true;
            });
            capture("oak-shared-selected");
        }

        void checkYellowGroup() {
            test.client("find the stored yellow component of Nether Gold Ore", mc -> {
                var editor = (BrushScreen) screen(mc);
                target = roleGroup(editor, ORE, BrushColor.ACCENT);
                chosen = atlas[target];
                var parts = faces.components(ORE);
                require(parts.size() == 2 && parts.getLast().rgb() == 0xfbdb66 && editor.colorGroup(ORE) != target
                        && editor.colorGroup(ORE, BrushColor.MAIN) != target, "Lost the secondary gold component");
                return true;
            });
            clickRepresentative("ore-yellow-group");
            test.client("the gold association survives without offering ore in the yellow grid", mc -> {
                var editor = (BrushScreen) screen(mc);
                require(editor.activeColorGroup() == target && editor.colorMembers(target).contains(ORE),
                        "Missing underlying gold association");
                for (int i = 0; i < editor.colorSlots(); i++)
                    require(!ORE.equals(editor.colorBlock(i)), "Secondary ore visible at slot " + i);
                return true;
            });
        }

        void chooseRedOre() {
            test.client("find the dominant red group for Nether Gold Ore", mc -> {
                target = roleGroup((BrushScreen) screen(mc), ORE, BrushColor.MAIN);
                chosen = atlas[target];
                oreTarget = faces.components(ORE).getFirst();
                require(oreTarget.rgb() == 0x6d2d29, "Unexpected red ore tone " + oreTarget);
                return true;
            });
            clickRepresentative("ore-red-group");
            test.client("click Nether Gold Ore within the red group", mc -> {
                var editor = (BrushScreen) screen(mc);
                for (int i = 0; i < editor.colorSlots(); i++) {
                    if (!ORE.equals(editor.colorBlock(i))) continue;
                    require(oreTarget.equals(editor.colorTone(i)), "Wrong component in red ore slot");
                    if (i == editor.selectedColorSlot()) {
                        require(ORE.equals(atlas[target]), "Unexpected ore selected before choosing it");
                        return true; // The representative click already selected the requested ore component.
                    }
                    chosen = ORE;
                    return BrushPlaytest.revealSlot(editor, i) && clickColor(editor, i);
                }
                throw new AssertionError("Missing Nether Gold Ore in the red grid");
            });
            verifyChoice("red-nether-gold-ore", true);
            test.client("verify the red ore Blend and its rendered matches", mc -> {
                var mix = preview.settings().mix();
                LogUtils.getLogger().info("Nether Gold Ore red target #{} Blend {}", Integer.toHexString(oreTarget.rgb()), mix);
                var matches = new HashSet<>(mix);
                matches.remove(ORE);
                require(preview.settings().pattern().equals("blend") && mix.getFirst().equals(ORE)
                        && !matches.isEmpty(), "Missing non-ore matches from red: " + mix);
                var states = choiceStates(preview, List.copyOf(matches));
                require(preview.blocks().values().stream().map(WorkshopStates::decode).anyMatch(states::contains),
                        "No non-ore match rendered for red");
                checkOreMatches("red", matches);
                return true;
            });
        }

        void checkOreMatches(String color, Set<String> matches) {
            for (String id : matches) {
                var tone = candidateTone(faces, id);
                require(chromaticCompanion(oreTarget, tone), "Wrong " + color + " ore match " + id + ": " + tone);
            }
        }

        void shuffleRed() {
            test.click("shuffle the red ore working palette", SHUFFLE_X, SHUFFLE_Y);
            revision("the new palette follows the ore dominant color with the same noise", next -> {
                var mix = next.settings().mix();
                var matches = new HashSet<>(mix);
                matches.remove(ORE);
                require(!mix.equals(preview.settings().mix()) && !matches.isEmpty() && mix.getFirst().equals(ORE)
                        && next.settings().equals(preview.settings().withMix(mix)), "Wrong shuffled ore " + mix);
                checkOreMatches("reopened red", matches);
                verifyTerrain(next);
            });
        }

        void reopenRed() {
            var first = new BrushScreen[1];
            leaveColor("leave the red ore group without locking its palette");
            test.frame("palette-red-ore-home", BrushPlaytest::home);
            test.client("the red ore strip has no matching lock", mc -> {
                var editor = first[0] = (BrushScreen) screen(mc);
                require(editor.savedCount() == 0, "Unexpected lock");
                samePreview(preview, editor.preview());
                return true;
            });
            test.minimize();
            test.openEditor();
            test.frame("palette-red-ore-reopened", BrushPlaytest::home);
            test.client("J restores the same unlocked red ore preview", mc -> {
                var editor = (BrushScreen) screen(mc);
                require(editor != first[0] && editor.selectedSaved() == -1, "Expected a new sidebar");
                samePreview(preview, editor.preview());
                preview = editor.preview();
                return true;
            });
            var locks = new ArrayList<BrushPreview>();
            saveCurrent(locks);
            shuffleRed();
            test.editPalette();
            chooseDifferentBase();
            revision("use a different face so the working color cannot mask a lost lock role", next -> {
                require(!ORE.equals(next.settings().mix().getFirst()), "Base change left the ore selected");
                verifyTerrain(next);
            });
            test.back("return to the lock list from the new base");
            test.click("recall the locked red component before browsing", 45, savedRowY(0));
            revision("recall the original red matches", next -> samePreview(locks.getFirst(), next));
            openColor("read the stored dominant color without choosing a tile");
            test.client("the lock restored the red group as well as its blocks", mc -> {
                var editor = (BrushScreen) screen(mc);
                require(editor.selectedSaved() == 0 && editor.activeColorGroup() == target
                        && ORE.equals(BrushPlaytest.selectedColor(editor)) && oreTarget.equals(editor.colorTone(editor.selectedColorSlot())), "Lost the locked ore dominant color");
                return true;
            });
            leaveColor("leave the recalled dominant color untouched");
            shuffleRed();
            test.client("shuffling the recalled dominant color preserved the lock", mc -> {
                var editor = (BrushScreen) screen(mc);
                checkSavedRows(editor, locks);
                require(editor.selectedSaved() == -1, "Shuffling overwrote the locked ore");
                return true;
            });
            openColor("return to Color without selecting a new tile");
            unchangedPreview();
            test.client("the red ore group is still active after reopening", mc ->
                    ((BrushScreen) screen(mc)).activeColorGroup() == target);
            capture("red-ore-reopened");
            leaveColor("close the red ore picker before deleting the temporary saved treatment");
            deleteSavedRow(locks, 0);
            openColor("resume color browsing after deleting the temporary saved treatment");
        }

        void clickRepresentative(String name) {
            test.client("click the " + name + " representative", mc -> {
                var editor = (BrushScreen) screen(mc);
                int row = target / COLUMNS;
                return PlaytestInput.click(editor, BrushPlaytest.atlasCenter(editor, target) * editor.scale(), tileY(row) * editor.scale());
            });
            verifyChoice(name);
        }

        void chooseGrid() {
            var click = new GridClick();
            test.client("choose a primary member of the dense gray group", mc -> {
                var editor = (BrushScreen) screen(mc);
                target = editor.activeColorGroup();
                neutral = preview;
                for (int i = 0; i < editor.colorSlots(); i++) {
                    String id = editor.colorBlock(i);
                    if (i == editor.selectedColorSlot() || id == null || editor.colorGroup(id) != target
                            || !fullyVisible(editor, i)) continue;
                    chosen = id;
                    return click.choose(editor, i);
                }
                throw new AssertionError("No selectable primary member");
            });
            verifyChoice("member");
            test.client("changing the base kept every slot in the hue column fixed", mc -> {
                click.verify((BrushScreen) screen(mc));
                return true;
            });
        }

        void verifyChoice(String name) {
            verifyChoice(name, false);
        }

        void verifyChoice(String name, boolean oreGrid) {
            test.client("select the " + name + " tile and verify the live Blend", mc -> {
                var next = ((BrushScreen) screen(mc)).preview();
                if (oreGrid && ORE.equals(atlas[target])) {
                    require(next.equals(preview), "Selected representative changed unexpectedly");
                    return true;
                }
                if (next.id() == preview.id()) return false;
                colorRevision(next);
                preview = next;
                return true;
            });
            test.client("activate the exact clicked block and group", mc -> {
                var editor = (BrushScreen) screen(mc);
                require(editor.editingAutomatic() && editor.pinned(0) && chosen.equals(editor.workingColors().getFirst())
                        && target == editor.activeColorGroup(),
                        "Expected pinned " + chosen + " in group " + target + ", got " + editor.workingColors().getFirst());
                return true;
            });
            capture(name);
        }
    }

    private static void verifyAtlas(String[] atlas, int[] pixels, BrushScreen editor) {
        var heights = new HashSet<Integer>();
        var unique = new HashSet<Integer>();
        for (int col = 0; col < COLUMNS; col++) {
            int height = 0;
            double previous = Double.POSITIVE_INFINITY;
            for (int row = 0; row < atlas.length / COLUMNS; row++) {
                int i = row * COLUMNS + col;
                if (atlas[i] == null) {
                    pixels[i] = 0x202020;
                    continue;
                }
                require(row == height, "Gap inside hue column " + col);
                height++;
                var tone = editor.atlasTone(i);
                pixels[i] = tone.rgb();
                require(unique.add(tone.rgb()), "Repeated color on the atlas at " + i);
                require(tone.l() <= previous, "Lightness increased down column " + col);
                previous = tone.l();
                int band = hueBand(tone);
                require(band == col, "Wrong hue band for " + atlas[i] + ": expected " + band + ", got " + col);
            }
            if (col == 0) require(height > 1, "Expected a separate column of neutral shades");
            if (height > 0) heights.add(height);
        }
        require(heights.size() > 1 && editor.atlasRows() <= 5, "Wrong compact shade heights " + heights);
    }

    private static int hueBand(Pigments.Tone tone) {
        if (Math.hypot(tone.a(), tone.b()) < Math.max(.027, .02 + .02 * tone.l())) return 0;
        double hue = Math.toDegrees(Math.atan2(tone.b(), tone.a()));
        if (hue < -12) hue += 360;
        if (hue >= 295 || (hue < 12 && tone.l() >= .65)) return 6;
        if (hue < 33) return 1;
        if (hue < 78) return 2;
        if (hue < 123) return 3;
        if (hue < 168) return 4;
        return 5;
    }

    private static void sameAtlas(BrushScreen editor, String[] atlas) {
        require(editor.atlasRows() * COLUMNS == atlas.length, "Atlas height changed");
        for (int i = 0; i < atlas.length; i++)
            require(java.util.Objects.equals(atlas[i], editor.atlasBlock(i)), "Color map changed at tile " + i);
    }

    private void colorRevision(BrushPreview next) {
        var mix = next.settings().mix();
        require(next.message().isBlank() && next.blocked().isEmpty(),
                "Cannot apply " + mix + ": " + next.message());
        require(mix.getFirst().equals(DIRT_PATH) || !mix.contains(DIRT_PATH),
                "Automatic Blend inserted Dirt Path without overhead clearance: " + mix);
        require(!mix.getFirst().equals(preview.settings().mix().getFirst())
                && next.settings().equals(preview.settings().withMix(mix))
                && !next.blocks().equals(preview.blocks()) && !next.blocks().isEmpty(),
                "Color left a stale preview or changed the pattern: " + next.settings());
        verifyTerrain(next);
    }

    private void checkSelectedColor(String action) {
        test.client("Color highlights the active material after " + action, mc -> {
            var editor = (BrushScreen) screen(mc);
            var current = preview.settings().mix().getFirst();
            require(current.equals(editor.colorBase()) && current.equals(BrushPlaytest.selectedColor(editor)),
                    "Wrong selection after " + action + ": " + BrushPlaytest.selectedColor(editor));
            return true;
        });
    }

    // Four 4x4 bays on the same north-facing wall. A solid sill supports every scaffold.
    private static final List<Integer> BAYS = List.of(-10, -4, 2, 8);
    private static final List<BlockState> WINDOWS = List.of(
            Blocks.AIR.defaultBlockState(), Blocks.GLASS.defaultBlockState(),
            Blocks.GLASS_PANE.defaultBlockState().setValue(BlockStateProperties.WEST, true)
                    .setValue(BlockStateProperties.EAST, true).setValue(BlockStateProperties.SOUTH, true),
            Blocks.SCAFFOLDING.defaultBlockState().setValue(ScaffoldingBlock.DISTANCE, 0));
    private static final List<String> DRIPS = List.of("minecraft:gray_concrete", "minecraft:deepslate_tiles",
            "minecraft:blackstone", "minecraft:light_gray_concrete");

    private static BlockState windowState(BlockPos pos) {
        int x = pos.getX() - CENTER.getX(), y = pos.getY() - CENTER.getY();
        if (y >= 2 && y <= 5) for (int i = 0; i < BAYS.size(); i++)
            if (x >= BAYS.get(i) && x < BAYS.get(i) + 4) return WINDOWS.get(i);
        return Blocks.QUARTZ_BLOCK.defaultBlockState();
    }

    private static boolean windowMatches(Level level, BrushPreview applied) {
        for (var pos : wall()) {
            String id = applied == null ? null : applied.blocks().get(point(pos));
            if (level.getBlockState(pos) != (id == null ? windowState(pos) : WorkshopStates.decode(id))
                    || level.getBlockState(pos.south()) != BACKDROP) return false;
        }
        return true;
    }

    private void windowRunoff() {
        var preset = BrushSettings.defaults("texture", DRIPS, 9107).withColors(DRIPS);
        test.server("frame air, glass, glass panes and scaffolding in quartz", p -> {
            for (var pos : wall()) p.level().setBlock(pos, windowState(pos), Block.UPDATE_CLIENTS);
            DimensionProbe.freshPresetBrush(p, preset);
            return true;
        });
        test.client("aim at the north face between the four windows", mc -> {
            if (!windowMatches(mc.level, null) || !BrushMemory.mixes(mc.player.getMainHandItem()).equals(List.of(preset))) return false;
            var hit = ToolTarget.pick(mc.player);
            require(hit != null && hit.getBlockPos().equals(CENTER) && hit.getDirection() == Direction.NORTH,
                    "Expected the middle quartz pier");
            mc.options.fov().set(60);
            return true;
        });
        test.openEditor();
        loadFirstPalette("load the saved window treatment explicitly", () -> preset);
        test.client("start on saved Blend with a contrasting palette", mc -> {
            preview = ((BrushScreen) screen(mc)).preview();
            require(preview.settings().equals(preset), "Wrong window setup " + preview.settings());
            PlaytestInput.move(mc, 300, 150);
            return true;
        });
        test.pattern("runoff");
        revision("Runoff starts only beneath the sixteen window columns", next -> {
            original = next;
            streaks(next);
            verifyTerrain(next);
        });
        test.pattern("blend");
        revision("Blend replaces the Runoff streaks with a full wall", next -> {
            require(next.settings().pattern().equals("blend") && next.settings().mix().equals(DRIPS)
                    && next.blocks().size() > original.blocks().size(), "Expected different Blend coverage");
            verifyTerrain(next);
        });
        test.undoPattern("return to the Runoff pattern");
        revision("Previous restores the same deterministic streaks", next -> samePreview(original, next));
        test.server("all four windows and their framing survived preview", p -> {
            require(windowMatches(p.level(), null), "Runoff changed the wall before Apply");
            return true;
        });
        clearFeedback();
        test.frame("palette-runoff-windows-preview", image -> BrushPlaytest.home(image) && renderedStreaks(image, preview));
        test.apply("apply Runoff to the framed wall");
        test.server("the wall exactly matches Runoff and all four openings are intact", p -> windowMatches(p.level(), preview));
        test.client("receive the painted wall without a preview", mc -> screen(mc) == null
                && BrushClient.selection() == null && BrushTerrain.current() == null && windowMatches(mc.level, preview));
        test.select(1);
        test.client("hide the HUD and outlines for the Runoff wall", mc -> {
            PlaytestFrame.hideGui(mc, true);
            return true;
        });
        test.frame("palette-runoff-windows-applied", image -> renderedStreaks(image, preview));
    }

    private static int baseY(int x) {
        return CENTER.getY() - 7 + Math.abs(x - CENTER.getX()) / 3;
    }

    private static BlockState steppedWall(BlockPos pos) {
        return (pos.getY() < baseY(pos.getX()) ? Blocks.AIR : Blocks.QUARTZ_BLOCK).defaultBlockState();
    }

    private static boolean groundMatches(Level level, BrushPreview applied) {
        for (var pos : wall()) {
            String id = applied == null ? null : applied.blocks().get(point(pos));
            if (level.getBlockState(pos) != (id == null ? steppedWall(pos) : WorkshopStates.decode(id))
                    || level.getBlockState(pos.south()) != BACKDROP) return false;
        }
        return true;
    }

    private void floatingGround() {
        test.select(0);
        var strip = List.of("minecraft:gray_concrete", "minecraft:deepslate_tiles", "minecraft:light_gray_concrete");
        var preset = BrushSettings.defaults("texture", strip, 9203).withColors(strip);
        test.server("build a floating quartz wall with six different bottom heights", p -> {
            for (var pos : wall()) p.level().setBlock(pos, steppedWall(pos), Block.UPDATE_CLIENTS);
            DimensionProbe.freshPresetBrush(p, preset);
            return true;
        });
        test.client("show the HUD and aim at the stepped wall", mc -> {
            if (!groundMatches(mc.level, null) || !BrushMemory.mixes(mc.player.getMainHandItem()).equals(List.of(preset)))
                return false;
            PlaytestFrame.hideGui(mc, false);
            var hit = ToolTarget.pick(mc.player);
            return hit != null && hit.getBlockPos().equals(CENTER) && hit.getDirection() == Direction.NORTH;
        });
        test.openEditor();
        loadFirstPalette("load the saved stepped-wall treatment explicitly", () -> preset);
        test.client("start Ground from a contrasting Blend", mc -> {
            preview = ((BrushScreen) screen(mc)).preview();
            require(preview.settings().equals(preset), "Wrong stepped wall setup " + preview.settings());
            PlaytestInput.move(mc, 300, 150);
            return true;
        });
        test.pattern("ground");
        revision("Ground paints each floating bottom within its own four-block band", next -> {
            require(next.settings().pattern().equals("ground") && next.settings().reach() == 4
                    && next.settings().mix().equals(strip) && next.face() == Direction.NORTH
                    && next.message().isBlank() && next.blocked().isEmpty(), "Wrong Ground preview " + next.settings());
            for (int x = CENTER.getX() - HALF_WIDTH; x <= CENTER.getX() + HALF_WIDTH; x++) {
                var bottom = new Point(x, baseY(x), CENTER.getZ());
                require(next.blocks().containsKey(bottom), "Unpainted bottom at " + bottom);
            }
            next.blocks().forEach((pos, id) -> require(pos.z() == CENTER.getZ()
                    && Math.abs(pos.x() - CENTER.getX()) <= HALF_WIDTH && pos.y() >= baseY(pos.x())
                    && pos.y() < baseY(pos.x()) + 4 && strip.contains(id), "Unexpected Ground change at " + pos));
            require(next.blocks().containsValue(strip.getLast()), "Ground omitted the lighter final stop");
            verifyTerrain(next);
        });
        test.server("Ground left the real wall unchanged before Apply", p -> {
            require(groundMatches(p.level(), null), "Ground edited the wall before Apply");
            return true;
        });
        clearFeedback();
        test.frame("palette-ground-stepped-preview", image -> BrushPlaytest.home(image) && groundRendered(image));
        test.apply("apply Ground to the floating wall");
        test.server("every Ground block matches the preview and all air gaps remain", p -> groundMatches(p.level(), preview));
        test.client("receive the applied stepped wall and remove ghost blocks", mc -> screen(mc) == null
                && BrushClient.selection() == null && BrushTerrain.current() == null && groundMatches(mc.level, preview));
        test.select(1);
        test.client("hide the HUD and brush for the Ground wall", mc -> {
            PlaytestFrame.hideGui(mc, true);
            return true;
        });
        test.frame("palette-ground-stepped-applied", PalettePlaytest::groundRendered);
    }

    private static boolean groundRendered(NativeImage image) {
        if (image.getWidth() != 1920 || image.getHeight() != 1080) return false;
        double scale = 540 / (18.5 * Math.tan(Math.toRadians(30)));
        // Stay clear of the sidebar at left. Compare the bottom and the first row beyond Reach.
        for (int x = -12; x <= 10; x++) {
            int y = baseY(CENTER.getX() + x) - CENTER.getY();
            int px = (int) Math.round(960 - x * scale);
            int bottom = (int) Math.round(540 - (y - .12) * scale);
            int above = (int) Math.round(540 - (y + 4 - .12) * scale);
            if (brightness(PlaytestFrame.pixel(image, px, bottom)) + 48 >= brightness(PlaytestFrame.pixel(image, px, above)))
                return false;
        }
        return true;
    }

    private void undoStroke() {
        test.client("Undo the accepted stroke after its preview closes", mc -> {
            if (screen(mc) != null || BrushClient.selection() != null || BrushTerrain.current() != null) return false;
            mc.getConnection().sendCommand("mallet undo");
            return true;
        });
    }

    private void floorClearance() {
        var center = new BlockPos(7, 154, -1);
        var footing = new BlockPos(7, 154, -5);
        var corner = center.south().east().above();
        var floor = new HashSet<BlockPos>();
        for (var pos : BlockPos.betweenClosed(center.offset(-1, 0, -1), center.offset(1, 0, 1)))
            floor.add(pos.immutable());
        test.server("prepare an isolated supported three-by-three floor", p -> {
            require(p.level().getBlockState(footing).is(Blocks.STONE), "Missing studio footing");
            for (var pos : floor) {
                require(p.level().getBlockState(pos.above()).isAir() && p.level().getBlockState(pos).isAir()
                        && p.level().getBlockState(pos.below()).isAir(), "Unexpected obstruction at " + pos);
                p.level().setBlock(pos.below(), Blocks.STONE.defaultBlockState(), Block.UPDATE_CLIENTS);
                p.level().setBlock(pos, Blocks.STONE.defaultBlockState(), Block.UPDATE_CLIENTS);
            }
            DimensionProbe.freshBlendBrush(p);
            // Yaw zero and a standing eye 1.62 above the top face put the ray four blocks south.
            return PlaytestWorld.teleport(p, PlaytestWorld.level(p), 7.5, 155, -4.5, 22);
        });
        test.client("aim at the exposed top of the middle stone", mc -> {
            PlaytestFrame.hideGui(mc, false);
            var hit = ToolTarget.pick(mc.player);
            return mc.player.blockPosition().below().equals(footing) && mc.level.getBlockState(footing).is(Blocks.STONE)
                    && hit != null && hit.getBlockPos().equals(center) && hit.getDirection() == Direction.UP;
        });
        test.openEditor();
        test.client("read the first floor preview", mc -> {
            preview = ((BrushScreen) screen(mc)).preview();
            require(preview.creative() && preview.source().equals("minecraft:stone")
                    && selected(preview.settings(), "blend") && preview.settings().mix().getFirst().equals("minecraft:stone"),
                    "Expected a fresh stone Blend, got " + preview.settings());
            return true;
        });
        for (int step = 0; step < 3; step++) {
            boolean clear = step != 1;
            if (step > 0) {
                test.server(clear ? "clear only the corner" : "cover only the far corner after selecting", p ->
                        p.level().setBlock(corner, (clear ? Blocks.AIR : Blocks.STONE).defaultBlockState(), Block.UPDATE_CLIENTS));
                pattern(clear ? "blend" : "patches");
            }
            test.server("keep the same nine floor cells while checking overhead clearance", p -> {
                DimensionProbe.checkSelection(p, floor);
                return true;
            });
            test.swatch("inspect manual floor choices", 0);
            test.client("Dirt Path remains manual and automatic eligibility follows clearance " + clear, mc -> {
                var editor = (BrushScreen) screen(mc);
                var faces = new SwatchFace(preview, editor.transparentBlocks());
                var choices = PaletteBuilder.neighbors("minecraft:stone", Set.of(), true, faces);
                require(preview.face() == Direction.UP && preview.support().supportsFalling()
                        && preview.support().clearAbove() == clear && faces.supported(DIRT_PATH) == clear
                        && choices.contains(DIRT_PATH) == clear && choices.contains("minecraft:gravel")
                        && editor.colorGroup(DIRT_PATH) >= 0, "Wrong floor eligibility " + preview.support());
                return true;
            });
            test.back("leave manual choices untouched");
        }
        pattern("flat");
        test.swatch("paint the cleared floor with Dirt Path", 0);
        test.chooseSwatch(DIRT_PATH);
        revision("all nine cells preview Dirt Path", next -> {
            require(next.blocks().size() == floor.size() && next.message().isBlank() && next.blocked().isEmpty()
                    && floor.stream().allMatch(pos -> DIRT_PATH.equals(next.blocks().get(point(pos)))),
                    "Unexpected floor plan " + next);
            verifyTerrain(next);
        });
        test.apply("apply the clear floor");
        test.server("every floor cell became Dirt Path", p ->
                floor.stream().allMatch(pos -> p.level().getBlockState(pos).is(Blocks.DIRT_PATH)));
        undoStroke();
        test.server("Undo restores stone and leaves all backing intact", p ->
                floor.stream().allMatch(pos -> p.level().getBlockState(pos).is(Blocks.STONE)
                        && p.level().getBlockState(pos.below()).is(Blocks.STONE) && p.level().getBlockState(pos.above()).isAir()));
        test.server("remove the temporary floor and backing before the barrel checks", p -> {
            for (var pos : floor) {
                p.level().setBlock(pos, Blocks.AIR.defaultBlockState(), Block.UPDATE_CLIENTS);
                p.level().setBlock(pos.below(), Blocks.AIR.defaultBlockState(), Block.UPDATE_CLIENTS);
            }
            return true;
        });
    }

    private void stockedPalette() {
        var center = CENTER.north(8);
        var bottomLeft = center.offset(-3, -3, 0);
        var topRight = center.offset(3, 3, 0);
        String start = "minecraft:calcite", end = "minecraft:black_concrete";
        var stock = List.of(start, "minecraft:gravel", "minecraft:sand", "minecraft:gray_concrete_powder",
                "minecraft:brown_concrete_powder", "minecraft:stripped_oak_wood", end);
        var startingColors = List.of(start, "minecraft:quartz_block", "minecraft:smooth_stone",
                "minecraft:gray_concrete", "minecraft:stone", "minecraft:tuff", end);
        var preset = BrushSettings.defaults("gradient", startingColors, 9421).withColors(startingColors);
        test.select(0);
        test.server("stock a Survival brush with five new interior materials", p -> {
            var level = PlaytestWorld.level(p);
            p.setGameMode(GameType.SURVIVAL);
            for (var pos : BlockPos.betweenClosed(bottomLeft, topRight))
                level.setBlock(pos, BLANK, Block.UPDATE_CLIENTS);
            for (var pos : BlockPos.betweenClosed(bottomLeft.below().north(), bottomLeft.below().east(6)))
                level.setBlock(pos, BACKDROP, Block.UPDATE_CLIENTS);
            var brush = p.getMainHandItem();
            p.getInventory().clearContent();
            p.setItemInHand(InteractionHand.MAIN_HAND, brush);
            for (int i = 0; i < stock.size(); i++) {
                var item = WorkshopStates.decode(stock.get(i)).getBlock().asItem();
                p.getInventory().setItem(i + 9, new ItemStack(item, 64));
            }
            DimensionProbe.freshPresetBrush(p, preset);
            return PlaytestWorld.teleport(p, level, 7.5, 155, -4.5, 0);
        });
        test.client("aim the Survival brush at the supported wall", mc -> {
            var hit = ToolTarget.pick(mc.player);
            if (mc.gameMode.getPlayerMode() != GameType.SURVIVAL
                    || !BrushMemory.mixes(mc.player.getMainHandItem()).equals(List.of(preset))
                    || hit == null || !hit.getBlockPos().equals(center)) return false;
            PlaytestFrame.hideGui(mc, false);
            return true;
        });
        test.openEditor();
        loadFirstPalette("load the saved stock-limited Gradient explicitly", () -> preset);
        test.client("read the seven inventory-limited materials from the live preview", mc -> {
            var editor = (BrushScreen) screen(mc);
            preview = editor.preview();
            require(preview.settings().paletteStrip().equals(startingColors) && !preview.creative()
                    && preview.stock().keySet().equals(Set.copyOf(stock)),
                    "Wrong starting palette or live stock: " + preview.settings() + " " + preview.stock());
            return true;
        });
        pinMaterial(0, start);
        pinMaterial(6, "minecraft:sand");
        pinMaterial(6, end);
        test.click("shuffle the supported Survival Gradient from inventory", SHUFFLE_X, SHUFFLE_Y);
        revision("the inventory-limited ramp uses gravel, sand, both powders and stripped wood", next ->
                stockedRamp(next, stock, preset));
        openColor("inspect the stocked inline browser");
        test.client("every Survival tile and group member has stock", mc -> {
            var editor = (BrushScreen) screen(mc);
            var offered = new HashSet<String>();
            for (int i = 0; i < editor.atlasRows() * COLUMNS; i++)
                for (var id : editor.colorMembers(i)) offered.add(Pigments.swatch(id));
            require(offered.equals(Set.copyOf(stock)), "Wrong inventory-limited groups: " + offered);
            return true;
        });
        test.frame("palette-stocked-editor", PalettePlaytest::editPage);
        leaveColor("close the stocked palette editor");
        test.cancelPreview("leave the Survival palette preview without painting");
        test.server("palette edits left the real wall, stored palette and stock intact", p -> {
            DimensionProbe.brushMemory(p.getMainHandItem(), List.of(preset));
            for (var pos : BlockPos.betweenClosed(bottomLeft, topRight))
                require(p.level().getBlockState(pos) == BLANK, "Palette preview changed the wall at " + pos);
            for (String id : stock)
                require(p.getInventory().countItem(WorkshopStates.decode(id).getBlock().asItem()) == 64,
                        "Palette preview changed inventory for " + id);
            return true;
        });
    }

    private static void stockedRamp(BrushPreview next, List<String> stock, BrushSettings preset) {
        var strip = next.settings().paletteStrip();
        var materials = strip.stream().map(Pigments::swatch).toList();
        require(strip.size() == stock.size() && strip.getFirst().equals(stock.getFirst())
                && strip.getLast().equals(stock.getLast()) && Set.copyOf(materials).equals(Set.copyOf(stock)),
                "Expected the stocked endpoints and all five distinct interior materials, got " + strip);
        require(next.settings().equals(preset.withColors(strip)), "The palette controls changed the stroke settings");
        verifyTerrain(next);
    }

    private static List<Integer> streaks(BrushPreview stroke) {
        var settings = stroke.settings();
        require(stroke.creative() && stroke.message().isBlank() && stroke.blocked().isEmpty()
                && stroke.face() == Direction.NORTH && settings.pattern().equals("runoff") && settings.reach() == 4
                && settings.mix().equals(DRIPS), "Invalid Runoff preview " + settings + " " + stroke.message());
        var lengths = new ArrayList<Integer>();
        int total = 0;
        for (int bay : BAYS) for (int x = bay; x < bay + 4; x++) {
            int length = 0;
            while (length < 4) {
                String id = stroke.blocks().get(point(CENTER.offset(x, 1 - length, 0)));
                if (id == null) break;
                require(DRIPS.contains(id), "Unexpected Runoff material " + id);
                length++;
            }
            require(length > 0, "Missing Runoff below window column " + x);
            lengths.add(length);
            total += length;
        }
        // Count only contiguous streaks. Any gaps, painted openings, top-edge drips or
        // extra cells beside or below those streaks make the actual count larger.
        require(stroke.blocks().size() == total && new HashSet<>(lengths).size() > 1 && stroke.blocks().containsValue(DRIPS.getLast()),
                "Unexpected Runoff footprint " + stroke.blocks().size() + " for lengths " + lengths);
        return lengths;
    }

    private static boolean renderedStreaks(NativeImage image, BrushPreview stroke) {
        if (image.getWidth() != 1920 || image.getHeight() != 1080) return false;
        // Eye at (7.5,156.62,-4.5), looking south with a 60 degree vertical field of view.
        double scale = 540 / (18.5 * Math.tan(Math.toRadians(30)));
        for (int bay : BAYS) for (int x = bay - 1; x < bay + 4; x++) for (int y = 1; y >= -3; y--) {
            int px = (int) Math.round(960 - x * scale), py = (int) Math.round(540 - (y - .12) * scale);
            boolean painted = stroke.blocks().containsKey(point(CENTER.offset(x, y, 0)));
            int sum = 0;
            for (int dx = -8; dx <= 8; dx += 4) for (int dy = -8; dy <= 8; dy += 4)
                sum += brightness(PlaytestFrame.pixel(image, px + dx, py + dy));
            int reference = 0;
            int quartzX = (int) Math.round(960 - (bay - 1) * scale);
            for (int dx = -8; dx <= 8; dx += 4) for (int dy = -8; dy <= 8; dy += 4)
                reference += brightness(PlaytestFrame.pixel(image, quartzX + dx, py + dy));
            if ((sum + 25 * 48 < reference) != painted) return false;
        }
        return true;
    }

    private static void fullSolid(BrushSettings legacy, BrushPreview actual) {
        var settings = actual.settings();
        require(settings.mode().equals("paint") && settings.mix().equals(legacy.mix())
                && settings.seed() == legacy.seed() && settings.size() == legacy.size()
                && actual.blocks().size() == CELLS, "Wrong restored Solid coverage: " + settings);
        for (var pos : wall())
            require(legacy.mix().getFirst().equals(actual.blocks().get(point(pos))), "Missing Solid paint at " + pos);
        verifyTerrain(actual);
    }

    private void patternWall(String name, String pattern) {
        canvas(name);
        loadFirstPalette("load the saved stone treatment for the " + pattern + " comparison", () -> patches.settings());
        pattern(pattern);
        if (pattern.equals("random")) {
            test.minimize();
            test.noAdjustments("Random", CELLS);
            test.openEditor();
            test.client("reopen the complete Random preview after scrolling", mc -> {
                var next = ((BrushScreen) screen(mc)).preview();
                samePreview(preview, next);
                preview = next;
                return true;
            });
        }
        apply(name, stone, false);
    }

    private static void verifyTerrain(BrushPreview next) {
        var terrain = BrushTerrain.current();
        if (next.blocks().isEmpty() && terrain == null) return;
        require(terrain != null && terrain.size() == next.blocks().size(), "Missing preview cells");
        next.blocks().forEach((point, id) -> require(
                terrain.get(BlockPos.asLong(point.x(), point.y(), point.z())) == WorkshopStates.decode(id),
                "Wrong rendered block at " + point));
    }

    private void unpainted(String action) {
        test.server(action + " left the canvas untouched", p -> {
            require(matches(p.level(), null), "Palette preview changed the server world before Apply");
            return true;
        });
    }

    private void apply(String name, List<String> expected, boolean gradient) {
        test.client("check every proposed block for " + name, mc -> {
            var settings = preview.settings();
            require(preview.creative() && preview.message().isBlank() && preview.blocked().isEmpty(),
                    "Invalid Creative preview: " + preview.message());
            require(settings.mix().equals(expected), "Changed swatches for " + name + ": " + settings.mix());
            require(preview.blocks().size() == CELLS, "Expected a full preview of " + CELLS + " blocks");
            verifyTerrain(preview);
            if (name.equals("stone")) stoneSeed = settings.seed();
            if (expected == stone) require(settings.seed() == stoneSeed && layouts.add(preview.blocks()),
                    "The comparison changed the seed or repeated a layout for " + name);
            var used = new HashSet<String>();
            var centerRow = new HashSet<String>();
            var states = choiceStates(preview, expected);
            for (var pos : wall()) {
                var id = preview.blocks().get(point(pos));
                int slot = id == null ? -1 : states.indexOf(WorkshopStates.decode(id));
                require(slot >= 0, "Unexpected block at " + pos + ": " + id);
                used.add(id);
                if (!gradient) continue;
                int row = CENTER.getY() + HALF_HEIGHT - pos.getY();
                double index = row * 6.0 / (2 * HALF_HEIGHT);
                double tolerance = row == 0 || row == 2 * HALF_HEIGHT ? 0 : 1.5;
                require(Math.abs(slot - index) <= tolerance, "Wrong gradient stop at " + pos + ": " + id);
                if (row == HALF_HEIGHT) centerRow.add(id);
            }
            require(used.size() >= (gradient || settings.pattern().equals("random") ? 7 : 2), "Missing colors: " + used);
            if (name.equals("stone"))
                require(centerRow.size() > 1, "Unmixed center stripe: " + centerRow + " at seed " + settings.seed());
            LogUtils.getLogger().info("Palette Builder {} stops {} stroke seed {}", name, settings.mix(), settings.seed());
            return true;
        });
        unpainted(name);
        test.apply("apply the " + name + " palette");
        test.server("verify every applied " + name + " block against the preview", p -> matches(p.level(), preview));
        test.client("receive the applied " + name + " wall with no preview", mc -> screen(mc) == null
                && BrushClient.selection() == null && BrushTerrain.current() == null && matches(mc.level, preview));
        test.select(1);
        test.client("hide HUD and brush outlines for " + name, mc -> {
            PlaytestFrame.hideGui(mc, true);
            if (name.equals("stone")) PlaytestFrame.resize(mc, 1920, 1080);
            return true;
        });
        test.frame("palette-" + name + "-applied", image -> image.getWidth() == 1920 && image.getHeight() == 1080
                && (gradient ? painted(image, false) : stoneRendered(image)));
    }

    private static List<BlockState> choiceStates(BrushPreview preview, List<String> colors) {
        return colors.stream().map(id -> WorkshopStates.swatchState(preview.source(), id, preview.face())).toList();
    }

    private void pinMaterial(int slot, String id) {
        test.swatch("pick " + id + " for slot " + slot, slot);
        test.chooseSwatch(id);
        revision("replace the exact requested slot with " + id, next -> {
            var expected = new ArrayList<>(preview.settings().paletteStrip());
            expected.set(slot, id);
            require(next.settings().equals(preview.settings().withColors(expected)), "Unexpected replacement " + next.settings());
            verifyTerrain(next);
        });
        test.client("the replacement pinned slot " + slot, mc -> ((BrushScreen) screen(mc)).pinned(slot));
    }

    private void appendMaterial(int slot, String id) {
        test.emptySwatch("open the empty swatch for " + id, slot);
        confirmAppend(slot, id);
    }

    private void confirmAppend(int slot, String id) {
        test.chooseSwatch(id);
        revision("append and pin " + id + " without changing earlier swatches", next -> {
            var colors = new ArrayList<>(preview.settings().paletteStrip());
            require(colors.size() == slot, "Unexpected append position " + slot);
            colors.add(id);
            require(next.settings().equals(preview.settings().withColors(colors)), "Unexpected appended swatch " + next.settings());
            verifyTerrain(next);
        });
        test.client("the new swatch at " + slot + " is pinned", mc -> ((BrushScreen) screen(mc)).pinned(slot));
    }

    private static Point point(BlockPos pos) {
        return new Point(pos.getX(), pos.getY(), pos.getZ());
    }

    private static BlockState proposed(BrushPreview next, BlockPos pos) {
        var id = next.blocks().get(point(pos));
        require(id != null, "Preview omitted " + pos);
        return WorkshopStates.decode(id);
    }

    private static boolean matches(Level level, BrushPreview expected) {
        for (var pos : wall())
            if (level.getBlockState(pos) != (expected == null ? BLANK : proposed(expected, pos))) return false;
        return true;
    }

    // Wait for the render workers to replace the blank mesh across the full width.
    private static boolean painted(NativeImage image, boolean sidebar) {
        int w = image.getWidth(), h = image.getHeight();
        for (int column = sidebar ? 35 : 10; column <= 90; column += 5) {
            int top = 0, bottom = 0;
            for (int i = -10; i <= 10; i++) {
                int x = w * column / 100 + i;
                top += brightness(PlaytestFrame.pixel(image, x, h * 8 / 100));
                bottom += brightness(PlaytestFrame.pixel(image, x, h * 93 / 100));
            }
            if (top - bottom < 21 * 40) return false;
        }
        return true;
    }

    // Non-gradient stone walls have no preferred brightness direction. Reject the magenta blank
    // canvas even if just one render section is still waiting on a mesh.
    private static boolean stoneRendered(NativeImage image) {
        for (int x = 8; x <= 92; x += 3) for (int y = 8; y <= 92; y += 3) {
            int rgb = PlaytestFrame.pixel(image, image.getWidth() * x / 100, image.getHeight() * y / 100);
            int r = rgb >> 16 & 255, g = rgb >> 8 & 255, b = rgb & 255;
            if (r > 2 * g && b > 2 * g || brightness(rgb) < 40) return false;
        }
        return true;
    }

    private static int brightness(int rgb) {
        return (rgb >> 16 & 255) + (rgb >> 8 & 255) + (rgb & 255);
    }
}
