package net.j40climb.mallet.client;

import static net.j40climb.mallet.client.MalletWheelInput.screen;
import com.mojang.blaze3d.platform.InputConstants;
import com.mojang.blaze3d.platform.NativeImage;
import com.mojang.logging.LogUtils;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayDeque;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.function.Function;
import java.util.function.Predicate;
import net.j40climb.mallet.ToolItem;
import net.j40climb.mallet.ToolTarget;
import net.j40climb.mallet.WorkshopStates;
import net.j40climb.mallet.brush.BrushPreview;
import net.j40climb.mallet.brush.Pigments;
import net.j40climb.mallet.edit.Plan.Point;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
//? if >=26.3 {
/*import net.minecraft.client.gui.Hud;
*///?} else {
import net.minecraft.client.gui.Gui;
//?}
import net.minecraft.client.gui.components.ChatComponent;
import net.minecraft.client.gui.screens.TitleScreen;
//? if >=26.1 {
import net.minecraft.client.multiplayer.chat.GuiMessage;
//?} else {
/*import net.minecraft.client.GuiMessage;
*///?}
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.BlockHitResult;
import org.slf4j.Logger;

/** Runs in a fresh game directory, never included in the mod jar. */
public final class BrushPlaytest {
    private static final Logger LOG = LogUtils.getLogger();
    private static final Identifier BRUSH = Identifier.fromNamespaceAndPath(ToolItem.MOD_ID, "paintbrush");
    private static final String RED = "minecraft:red_wool", WHITE = "minecraft:white_wool", BLUE = "minecraft:blue_wool";
    static final BlockPos AIM = new BlockPos(7, 102, 4);
    static final int SHUFFLE_X = 127, NOISE_TOGGLE_X = 145, SAVE_X = 163;
    static final int SHUFFLE_Y = 77, PATTERN_Y = 32, SAVED_Y = 150;
    static final int WORKING_Y = BrushLayout.WORKING_TOP + BrushLayout.TILE / 2;
    static final int AUTOMATIC_Y = 101, TRANSPARENT_X = 145;
    private static BrushPlaytest active;

    private record Step(String name, Function<Minecraft, CompletableFuture<Boolean>> action) {}
    private final ArrayDeque<Step> steps = new ArrayDeque<>();
    private final Path game;
    private CompletableFuture<Boolean> pending;
    private long deadline = System.nanoTime() + Duration.ofSeconds(90).toNanos();
    private boolean finished;
    private BrushPreview sampled, lockedPaint, initialPatches;
    private Component lastFeedback;
    private ItemStack firstBrush;

    private BrushPlaytest(Path game) {
        this.game = game;
        client("create a disposable Survival world", mc -> {
            if (!(screen(mc) instanceof TitleScreen title) || PlaytestWorld.loading(mc)) return false;
            require(game.equals(mc.gameDirectory.toPath().toAbsolutePath().normalize()), "Unexpected game directory");
            PlaytestWorld.create(mc, title);
            return true;
        });
        server("build a five by four white wool test wall", BrushPlaytest::prepare);
        if (Files.exists(game.resolve("palette-only"))) {
            new PalettePlaytest(this).steps();
            return;
        }
        if (Files.exists(game.resolve("camera-only"))) {
            new CameraPlaytest(this).steps();
            return;
        }
        if (Files.exists(game.resolve("box-only"))) {
            new BoxPlaytest(this).steps();
            return;
        }
        if (Files.exists(game.resolve("sketchbook-only"))) {
            new SketchbookPlaytest(this).steps();
            return;
        }
        if (Files.exists(game.resolve("material-preview-only"))) {
            new ReachPlaytest(this).materialPreviewOnly(Files.exists(game.resolve("config/iris.properties")),
                    Files.exists(game.resolve("material-preview-4k")) ? 3 : 1);
            return;
        }
        if (Boolean.getBoolean("block_and_brush.travelOnly")) {
            new DimensionPlaytest(this).steps();
            return;
        }
        server("resolve every Creative shade against Minecraft's block registry", p -> {
            for (String id : Pigments.catalog(true)) {
                var block = WorkshopStates.decode(id).getBlock();
                require(BuiltInRegistries.BLOCK.getKey(block).toString().equals(id), "Wrong block for " + id);
            }
            return true;
        });
        if (Boolean.getBoolean("block_and_brush.ecosystem")) {
            new EcosystemPlaytest(this, Files.exists(game.resolve("ecosystem-wands"))).steps();
            return;
        }
        client("face the original wall before the first J press", mc -> mc.hitResult instanceof BlockHitResult hit
                && hit.getBlockPos().equals(AIM) && wall(mc.level, PlaytestWorld.WHITE_WOOL));
        retryFirstEdit();
        client("a fresh J samples the white wall despite the red offhand", mc -> {
            if (!(screen(mc) instanceof BrushScreen screen)) return false;
            var settings = screen.preview().settings();
            require(settings.mode().equals("texture") && settings.pattern().equals("blend")
                    && settings.intensity() == 100 && settings.tuning().weight() == 70
                    && screen.paletteSize() == 5 && settings.mix().size() == 5 && settings.mix().stream().distinct().count() == 5
                    && settings.mix().getFirst().equals(WHITE) && screen.pinned(0), "Wrong initial brush settings: " + settings);
            return true;
        });
        pattern("patches");
        client("scroll at the former Patches size and weight rows", mc -> {
            var editor = editor(mc);
            if (!editor.preview().settings().pattern().equals("patches")) return false;
            initialPatches = editor.preview();
            editor.mouseScrolled(163 * editor.scale(), 207 * editor.scale(), 0, 1);
            editor.mouseScrolled(14 * editor.scale(), 227 * editor.scale(), 0, 1);
            return true;
        });
        int[] ticks = {0};
        client("home scrolling leaves the Patches draft and revision intact", mc -> {
            require(editor(mc).preview().equals(initialPatches), "Scrolling changed Patches from the home page");
            return ++ticks[0] >= 4;
        });
        cancelPreview("cancel the initial Patches preview");
        client("release the initial selection", mc -> screen(mc) == null && BrushClient.selection() == null
                && BrushTerrain.current() == null);
        var controls = new ControlsPlaytest(this);
        controls.steps();
        if (Files.exists(game.resolve("controls-only"))) return;
        server("stock a second payable wool color for the editor", p -> {
            require(p.getInventory().getItem(9).isEmpty(), "Expected a free slot for blue wool");
            p.getInventory().setItem(9, new ItemStack(PlaytestWorld.BLUE_WOOL, 20));
            p.inventoryMenu.broadcastChanges();
            return true;
        });
        client("left-click the whole wall in Paint mode", mc -> {
            if (screen(mc) != null || !(mc.hitResult instanceof BlockHitResult hit) || !hit.getBlockPos().equals(AIM))
                return false;
            KeyMapping.click(mc.options.keyAttack.getDefaultKey());
            return true;
        });
        controls.paintSampleRed(20);
        client("render all 20 red blocks before reopening the sidebar", mc -> screen(mc) == null
                && BrushClient.selection() != null && BrushClient.selection().label().endsWith("20 blocks")
                && terrain(PlaytestWorld.RED_WOOL) && BrushClient.ready());
        openPreview();
        frame("01-preview", image -> image.getWidth() == 1280 && image.getHeight() == 720
                && home(image) && wallRendered(image, true, 40, 60));
        client("scroll over Solid without thinning the full preview", mc -> {
            var screen = editor(mc);
            lockedPaint = screen.preview();
            screen.mouseScrolled(50 * screen.scale(), 207 * screen.scale(), 0, -1);
            return true;
        });
        client("Solid retained its full draft after scrolling", mc -> {
            require(editor(mc).preview().equals(lockedPaint) && preview(mc), "Scroll changed Solid");
            return true;
        });
        client("Space leaves the sidebar preview visible", mc -> {
            PlaytestInput.press(editor(mc), InputConstants.KEY_SPACE);
            require(preview(mc), "Space hid the sidebar preview");
            PlaytestInput.release(editor(mc), InputConstants.KEY_SPACE);
            return true;
        });
        client("the retired compare key is absent and V passes through the sidebar", mc -> {
            for (var binding : mc.options.keyMappings)
                require(!binding.getName().equals("key.block_and_brush.compare"), "Compare is still registered");
            require(!PlaytestInput.press(editor(mc), InputConstants.KEY_V) && terrain(PlaytestWorld.RED_WOOL),
                    "The sidebar captured V or hid the preview");
            return true;
        });
        frame("02-v-sidebar", image -> home(image) && wallRendered(image, true, 40, 60));
        client("release V without changing the red draft", mc -> {
            PlaytestInput.release(editor(mc), InputConstants.KEY_V);
            require(lockedPaint.equals(editor(mc).preview()) && preview(mc), "V changed the sidebar draft");
            return true;
        });
        minimize();
        client("Space reaches vanilla Jump during a locked preview", mc -> {
            ControlsPlaytest.key(mc, InputConstants.KEY_SPACE, 0, InputConstants.PRESS);
            require(mc.options.keyJump.isDown() && terrain(PlaytestWorld.RED_WOOL), "Space did not remain a jump input");
            ControlsPlaytest.key(mc, InputConstants.KEY_SPACE, 0, InputConstants.RELEASE);
            return true;
        });
        client("press V in the world", mc -> ControlsPlaytest.key(mc, InputConstants.KEY_V, 0, InputConstants.PRESS));
        int[] held = {0};
        client("V leaves the same red preview visible in the world", mc -> {
            require(screen(mc) == null && lockedPaint.equals(BrushClient.selection()) && terrain(PlaytestWorld.RED_WOOL),
                    "V hid or replaced the in-world preview");
            return ++held[0] >= 3;
        });
        client("release V in the world", mc -> ControlsPlaytest.key(mc, InputConstants.KEY_V, 0, InputConstants.RELEASE));
        client("press the default J binding", mc -> {
            KeyMapping.click(PlaytestInput.binding(InputConstants.KEY_J));
            return true;
        });
        client("reopen the locked surface without applying it", BrushPlaytest::preview);
        click("inspect the material list", 35, -39);
        frame("03-materials", image -> materials(image) && wallRendered(image, true, 40, 60));
        server("preview left the world and inventory untouched", p -> {
            require(state(p, false), "World changed or materials spent before Apply");
            return true;
        });
        back("return from Materials to the palette and pattern");
        editWool();
        applyAndUndo();
        server("editing spent no blue wool and Undo returned all the red wool", p -> {
            var stock = p.getInventory();
            require(state(p, false) && stock.countItem(PlaytestWorld.BLUE_WOOL.asItem()) == 20
                    && stock.getItem(9).is(PlaytestWorld.BLUE_WOOL.asItem()) && stock.getItem(9).getCount() == 20,
                    "Editing or Apply changed the temporary stock");
            stock.setItem(9, ItemStack.EMPTY);
            p.inventoryMenu.broadcastChanges();
            return true;
        });
        mixedPreview();
        new ReachPlaytest(this).steps();
        new DimensionPlaytest(this).steps();
        new BoxPlaytest(this).steps();
        new CameraPlaytest(this).steps();
    }

    void chooseSolidPaint() {
        client("choose solid Paint", mc -> {
            if (!BRUSH.equals(BuiltInRegistries.ITEM.getKey(mc.player.getMainHandItem().getItem()))) return false;
            mc.getConnection().sendCommand("mallet mode paint");
            return true;
        });
        feedback("paintbrush · paint");
    }

    void openPreview() {
        openEditor();
        client("receive all 20 preview blocks and the Survival cost", BrushPlaytest::preview);
    }

    void openFreshRedPaintPreview() {
        openEditor();
        client("J samples the white surface before selecting payable red wool", mc -> {
            var screen = editor(mc);
            var sampled = screen.preview();
            require(sampled.settings().mode().equals("paint") && sampled.settings().paletteStrip().equals(List.of(WHITE))
                    && sampled.blocks().isEmpty() && sampled.costs().isEmpty() && screen.pinned(0),
                    "Expected fresh white Paint before choosing red: " + sampled);
            return true;
        });
        swatch("open the freshly sampled white Paint swatch", 0);
        chooseSwatch(RED);
        client("receive the explicit red preview and the Survival cost", BrushPlaytest::preview);
    }

    private void retryFirstEdit() {
        server("deny building before the first brush request", p -> {
            p.setGameMode(GameType.ADVENTURE);
            require(!p.getAbilities().mayBuild && state(p, false), "Expected Adventure and an intact wall");
            return true;
        });
        client("press J in Adventure with the fresh brush", mc -> {
            if (mc.gameMode.getPlayerMode() != GameType.ADVENTURE || screen(mc) != null
                    || !BRUSH.equals(BuiltInRegistries.ITEM.getKey(mc.player.getMainHandItem().getItem()))) return false;
            firstBrush = mc.player.getMainHandItem();
            KeyMapping.click(PlaytestInput.binding(InputConstants.KEY_J));
            return true;
        });
        feedback("Building unavailable");
        client("refused J leaves no editor or selection", mc -> {
            require(screen(mc) == null && BrushClient.selection() == null && BrushTerrain.current() == null,
                    "The refused request opened a brush draft");
            return true;
        });
        server("restore permission without replacing the brush", p -> {
            require(state(p, false), "The refused request changed the wall or stock");
            p.setGameMode(GameType.SURVIVAL);
            return true;
        });
        client("retry J with the same stack and aim", mc -> {
            if (mc.gameMode.getPlayerMode() != GameType.SURVIVAL) return false;
            var hit = ToolTarget.pick(mc.player);
            require(mc.player.getMainHandItem() == firstBrush && hit != null && hit.getBlockPos().equals(AIM),
                    "Changing stack or aim could mask a stuck first request");
            KeyMapping.click(PlaytestInput.binding(InputConstants.KEY_J));
            return true;
        });
        client("receive the original wall editor after retry", mc -> screen(mc) instanceof BrushScreen);
    }

    void openEditor() {
        client("press J to edit the selection or aimed surface", mc -> {
            if (screen(mc) != null || !BRUSH.equals(BuiltInRegistries.ITEM.getKey(mc.player.getMainHandItem().getItem()))
                    || BrushClient.selection() == null && ToolTarget.pick(mc.player) == null) return false;
            KeyMapping.click(PlaytestInput.binding(InputConstants.KEY_J));
            return true;
        });
        client("receive the brush editor", mc -> screen(mc) instanceof BrushScreen);
    }

    void minimize() {
        client("close the sidebar without dropping the selection", mc -> {
            var sidebar = editor(mc);
            var selection = BrushClient.selection();
            int count = WorkshopTarget.selectedCount();
            if (selection == null || count == 0 || !selection.equals(sidebar.preview())) return false;
            require(PlaytestInput.press(sidebar, InputConstants.KEY_ESCAPE), "Ignored Escape");
            require(screen(mc) == null && BrushClient.selection() == selection && WorkshopTarget.selectedCount() == count,
                    "Escape lost or changed selection " + selection.id());
            var terrain = BrushTerrain.current();
            int visible = 0;
            for (var entry : selection.blocks().entrySet()) {
                var point = entry.getKey();
                if (selection.blocked().contains(point)) continue;
                require(terrain != null && terrain.get(BlockPos.asLong(point.x(), point.y(), point.z()))
                        == WorkshopStates.decode(entry.getValue()), "Escape changed the rendered preview at " + point);
                visible++;
            }
            require((terrain == null ? 0 : terrain.size()) == visible, "Escape left unexpected rendered preview cells");
            return true;
        });
    }

    void applyAndUndo() {
        apply("apply the preview");
        server("spend 20 red and return 20 white", p -> state(p, true));
        client("see the wall with no preview", mc -> screen(mc) == null && BrushTerrain.current() == null
                && wall(mc.level, PlaytestWorld.RED_WOOL));
        frame("04-applied", true);
        client("send /mallet undo", mc -> {
            mc.getConnection().sendCommand("mallet undo");
            return true;
        });
        feedback("undo · OK");
        server("restore all blocks and materials", p -> state(p, false));
        client("receive the restored white wall", mc -> wall(mc.level, PlaytestWorld.WHITE_WOOL));
        frame("05-undo", false);
    }

    private void editWool() {
        client("confirm blue stock before editing the red draft", mc -> {
            lockedPaint = editor(mc).preview();
            require(lockedPaint.stock().getOrDefault(BLUE, 0) == 20 && terrain(PlaytestWorld.RED_WOOL),
                    "Missing blue stock or red preview");
            return true;
        });
        client("a right click cannot remove the only swatch", mc -> {
            var screen = editor(mc);
            require(screen.workingColors().equals(List.of(RED)) && !PlaytestInput.click(screen,
                    cellCenter(0) * screen.scale(), WORKING_Y * screen.scale(), InputConstants.MOUSE_BUTTON_RIGHT),
                    "The only swatch could be removed");
            require(screen.preview().equals(lockedPaint), "Removing the only swatch edited the draft");
            return true;
        });
        swatch("target the red wool swatch", 0);
        chooseSwatch(BLUE);
        client("blue wool changes the draft and cost without applying", mc -> {
            var chosen = editor(mc).preview();
            require(chosen.id() != lockedPaint.id() && chosen.settings().mix().equals(List.of(BLUE))
                    && chosen.costs().equals(Map.of(BLUE, 20, WHITE, -20)) && terrain(PlaytestWorld.BLUE_WOOL),
                    "Wrong confirmed blue draft " + chosen);
            return true;
        });
        frame("03-blue", image -> home(image) && wallRendered(image, PlaytestWorld.BLUE_WOOL, 40, 60));
        swatch("target the blue wool swatch", 0);
        chooseSwatch(RED);
        client("confirm the restored red draft", mc -> preview(mc) && terrain(PlaytestWorld.RED_WOOL));
        frame("03-red", image -> home(image) && wallRendered(image, PlaytestWorld.RED_WOOL, 40, 60));
        server("editing left the wall and both payable colors intact", p -> {
            require(state(p, false) && p.getInventory().countItem(PlaytestWorld.BLUE_WOOL.asItem()) == 20,
                    "Editing changed the world or spent stock");
            return true;
        });
    }

    private static boolean terrain(Block material) {
        var shown = BrushTerrain.current();
        if (shown == null || shown.size() != 20) return false;
        for (var pos : positions()) {
            var block = shown.get(pos.asLong());
            if (block == null || !block.is(material)) return false;
        }
        return true;
    }

    private void mixedPreview() {
        server("make white wool available to the Survival color map", p -> {
            require(state(p, false) && p.getInventory().getItem(9).isEmpty(), "Unexpected wool stock");
            p.getInventory().setItem(9, new ItemStack(PlaytestWorld.WHITE_WOOL, 1));
            p.inventoryMenu.broadcastChanges();
            return true;
        });
        new ControlsPlaytest(this).sample("minecraft:white_wool");
        openEditor();
        client("sample white wool and four related shades", mc -> {
            if (!(screen(mc) instanceof BrushScreen screen)) return false;
            sampled = screen.preview();
            var settings = sampled.settings();
            require(settings.mode().equals("texture") && settings.pattern().equals("blend")
                    && settings.intensity() == 100 && settings.tuning().weight() == 70
                    && screen.paletteSize() == 5 && settings.mix().size() == 5 && settings.mix().stream().distinct().count() == 5
                    && settings.mix().getFirst().equals(WHITE) && screen.pinned(0), "Wrong sample: " + settings);
            for (int i = 1; i < settings.mix().size(); i++) require(!screen.pinned(i), "Sample unexpectedly pinned slot " + i);
            return true;
        });
        swatch("target the second shade of the sample", 1);
        chooseSwatch(WHITE);
        client("reusing white in slot two preserves slot one and the tail", mc -> {
            var expected = new java.util.ArrayList<>(sampled.settings().paletteStrip());
            expected.set(1, WHITE);
            require(editor(mc).preview().settings().paletteStrip().equals(expected), "Reusing white moved another swatch");
            return true;
        });
        swatch("target the first shade", 0);
        chooseSwatch(RED);
        client("the first two pinned slots are ready for resizing", mc -> {
            lockedPaint = editor(mc).preview();
            require(lockedPaint.settings().paletteStrip().subList(0, 2).equals(List.of(RED, WHITE)),
                    "Editing the first swatch changed the second");
            return true;
        });
        for (int size : List.of(4, 3, 2)) {
            removeSwatch("remove the last unpinned color", size);
            client("retain the red and white pins at size " + size, mc -> {
                var screen = editor(mc);
                if (screen.preview().id() == lockedPaint.id()) return false;
                lockedPaint = screen.preview();
                require(screen.paletteSize() == size && lockedPaint.settings().paletteStrip().equals(screen.workingColors())
                        && screen.pinned(0) && screen.pinned(1)
                        && screen.workingColors().size() == size
                        && screen.workingColors().subList(0, 2).equals(List.of(RED, WHITE)), "Sparse Blend lost the pinned endpoints");
                return true;
            });
        }
        client("keep just red and white", mc -> editor(mc).preview().settings().mix().equals(List.of(RED, WHITE)));
        frame("05-patterns", BrushPlaytest::home);
        pattern("vertical");
        client("receive vertical gradient", mc -> editor(mc).preview().settings().pattern().equals("vertical"));
        client("the gradient keeps the seed and paints the top red", mc -> {
            var result = editor(mc).preview();
            var settings = result.settings();
            require(settings.seed() == sampled.settings().seed(), "Gradient changed the stroke seed");
            require(settings.mode().equals("gradient") && settings.pattern().equals("vertical")
                    && settings.intensity() == 100 && settings.mix().equals(List.of(RED, WHITE)), "Unexpected gradient settings");
            for (int x = 5; x <= 9; x++) {
                require(RED.equals(result.blocks().get(new Point(x, 104, 4))), "Missing red top");
                require(!result.blocks().containsKey(new Point(x, 101, 4)), "White base should not be replaced");
            }
            return true;
        });
        frame("06-gradient", image -> wallRendered(image, true, 8, 16) && wallRendered(image, false, 68, 75));
        groundPreview();
        narrowSidebar();
        cancelPreview("cancel the gradient without spending");
        client("close the sidebar and remove the preview", mc -> screen(mc) == null && BrushTerrain.current() == null);
        server("cancelling preserved all materials", p -> {
            var stock = p.getInventory();
            require(stock.countItem(PlaytestWorld.WHITE_WOOL.asItem()) == 1
                    && stock.getItem(9).is(PlaytestWorld.WHITE_WOOL.asItem()), "Escape changed the temporary white stock");
            stock.setItem(9, ItemStack.EMPTY);
            p.inventoryMenu.broadcastChanges();
            require(state(p, false), "Escape spent materials or changed blocks");
            return true;
        });
        client("ignore a delayed sample after switching away from the brush", mc -> {
            PlaytestInput.select(mc.player, 8);
            require(!BrushClient.receive(sampled), "Accepted a late sample with no brush");
            require(screen(mc) == null && BrushTerrain.current() == null, "Late sample resurrected the selection");
            return true;
        });
    }

    private void groundPreview() {
        client("remember the Gradient before checking Ground", mc -> {
            lockedPaint = editor(mc).preview();
            return true;
        });
        pattern("ground");
        client("receive Ground with the same colors", mc -> {
            var ground = editor(mc).preview();
            if (!ground.settings().pattern().equals("ground")) return false;
            require(ground.settings().mix().equals(lockedPaint.settings().mix()), "Ground changed the gradient colors");
            return true;
        });
        undoPattern("undo the Ground pattern");
        client("restore every Gradient cell after Ground", mc -> {
            var current = editor(mc).preview();
            if (!current.settings().equals(lockedPaint.settings())) return false;
            require(current.blocks().equals(lockedPaint.blocks()), "Previous changed the gradient layout");
            return true;
        });
    }

    private void narrowSidebar() {
        client("resize the hidden client at GUI scale two", mc -> {
            mc.options.guiScale().set(2);
            PlaytestFrame.resize(mc, 680, 480);
            return true;
        });
        client("lay out the sidebar at 340 by 240", mc -> editor(mc).width == 340 && editor(mc).height == 240);
        frame("07-narrow-paint", image -> image.getWidth() == 680 && image.getHeight() == 480
                && home(image));
        editPalette();
        frame("08-narrow-edit", image -> automaticEditor(image) && idleApply(image));
        click("inspect Materials from Edit at narrow width", 140, 12);
        frame("11-narrow-materials", BrushPlaytest::materials);
        client("press Escape in Materials", mc -> PlaytestInput.press(editor(mc), InputConstants.KEY_ESCAPE));
        frame("12-narrow-edit-restored", image -> automaticEditor(image));
        searchOverMaterials();
        back("return home at narrow width");
    }

    private void searchOverMaterials() {
        // Repeat valid terms so a truncated query would still find White Wool.
        String prefix = "white wool white wool white wool ";
        String query = prefix + "white wool";
        click("focus the Survival block search", 40, 78);
        client("enter more than 32 characters before resizing", mc -> {
            var editor = editor(mc);
            PalettePlaytest.typeSearch(editor, prefix);
            require(editor.searchText().equals(prefix), "Search truncated before resize");
            PlaytestFrame.resize(mc, 800, 520);
            return true;
        });
        client("finish typing after resize without refocusing the search", mc -> {
            var editor = editor(mc);
            if (editor.width != 400 || editor.height != 260) return false;
            PlaytestInput.press(editor, InputConstants.KEY_W);
            require(!mc.options.keyUp.isDown(), "W moved the player after resizing the search");
            PalettePlaytest.typeSearch(editor, "w");
            PlaytestInput.release(editor, InputConstants.KEY_W);
            PalettePlaytest.typeSearch(editor, "hite wool");
            require(query.equals(editor.searchText()), "Resize lost search focus, text or cursor position");
            PlaytestFrame.resize(mc, 680, 480);
            return true;
        });
        client("restore narrow search results before opening Materials", mc -> {
            var editor = editor(mc);
            if (editor.width != 340 || editor.height != 240) return false;
            require(query.equals(editor.searchText()), "Narrow resize changed the query");
            return WHITE.equals(editor.searchResult(0));
        });
        click("open Materials over the White Wool results", 140, 12);
        frame("12a-search-materials", BrushPlaytest::materials);
        client("Escape dismisses Materials before clearing the underlying query", mc -> {
            var editor = editor(mc);
            require(PlaytestInput.press(editor, InputConstants.KEY_ESCAPE), "Ignored Escape in Materials");
            PlaytestInput.release(editor, InputConstants.KEY_ESCAPE);
            require(screen(mc) == editor && query.equals(editor.searchText()), "Escape cleared the hidden search");
            return true;
        });
        frame("12b-search-restored", BrushPlaytest::automaticEditor);
        client("return to the same White Wool result", mc -> {
            var editor = editor(mc);
            require(query.equals(editor.searchText()) && WHITE.equals(editor.searchResult(0)),
                    "Returning from Materials lost the White Wool result");
            return true;
        });
        click("clear the restored search with X", 164, 78);
        client("clear the query without leaving the editor", mc -> editor(mc).searchText().isEmpty()
                && editor(mc).editingSwatch() == 0);
    }

    static Iterable<BlockPos> positions() {
        return BlockPos.betweenClosed(AIM.offset(-2, -1, 0), AIM.offset(2, 2, 0));
    }

    private static boolean prepare(ServerPlayer player) {
        if (!PlaytestWorld.loaded(player)) return false;
        var level = PlaytestWorld.level(player);
        for (var pos : BlockPos.betweenClosed(4, 100, 0, 10, 100, 5))
            level.setBlock(pos, Blocks.OAK_PLANKS.defaultBlockState(), Block.UPDATE_CLIENTS);
        for (var pos : positions()) level.setBlock(pos, PlaytestWorld.WHITE_WOOL.defaultBlockState(), Block.UPDATE_CLIENTS);
        player.getInventory().clearContent();
        player.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(BuiltInRegistries.ITEM.getOptional(BRUSH).orElseThrow()));
        player.setItemInHand(InteractionHand.OFF_HAND, new ItemStack(PlaytestWorld.RED_WOOL, 20));
        PlaytestWorld.teleport(player, level, 7.5, 101, .5, 0);
        player.inventoryMenu.broadcastChanges();
        return true;
    }

    private static boolean wall(Level level, Block block) {
        for (var pos : positions()) if (!level.getBlockState(pos).is(block)) return false;
        return true;
    }

    static boolean state(ServerPlayer player, boolean applied) {
        var inventory = player.getInventory();
        return !player.isCreative() && wall(player.level(), applied ? PlaytestWorld.RED_WOOL : PlaytestWorld.WHITE_WOOL)
                && inventory.countItem(PlaytestWorld.RED_WOOL.asItem()) == (applied ? 0 : 20)
                && inventory.countItem(PlaytestWorld.WHITE_WOOL.asItem()) == (applied ? 20 : 0);
    }

    static boolean preview(Minecraft mc) {
        if (!(screen(mc) instanceof BrushScreen screen) || screen.preview().settings().intensity() != 100) return false;
        var preview = screen.preview();
        require(preview.settings().mode().equals("paint"), "Expected solid Paint: " + preview.settings());
        require(!preview.creative() && preview.message().isBlank(), "Unexpected preview: " + preview);
        require(preview.costs().equals(Map.of(RED, 20, WHITE, -20)) && preview.stock().getOrDefault(RED, 0) == 20,
                "Unexpected cost or stock: " + preview);
        require(preview.blocks().size() == 20 && wall(mc.level, PlaytestWorld.WHITE_WOOL), "Expected an unchanged wall");
        for (var pos : positions()) {
            var point = new Point(pos.getX(), pos.getY(), pos.getZ());
            require(RED.equals(preview.blocks().get(point)), "Wrong preview at " + point);
        }
        return BrushTerrain.current() != null && BrushTerrain.current().size() == 20;
    }

    private static BrushScreen editor(Minecraft mc) {
        require(screen(mc) instanceof BrushScreen, "Expected the sidebar, found " + screen(mc));
        return (BrushScreen) screen(mc);
    }

    void select(int slot) {
        client("select slot " + slot, mc -> {
            PlaytestInput.select(mc.player, slot);
            return true;
        });
        server("confirm slot " + slot, p -> PlaytestInput.slot(p) == slot);
    }

    void swatch(String name, int slot) {
        click(name, cellCenter(slot), WORKING_Y);
        client("target only working swatch " + slot, mc -> {
            var screen = editor(mc);
            require(screen.editingSwatch() == slot && screen.workingColors().get(slot).equals(selectedColor(screen)),
                    "The inline browser did not select slot " + slot);
            return true;
        });
    }

    static int cellCenter(int slot) { return BrushLayout.cell(slot, 0).centerX(); }

    void emptySwatch(String name, int slot) {
        click(name, cellCenter(slot), WORKING_Y);
        client("target the end of the strip without adding a color yet", mc -> {
            var screen = editor(mc);
            return screen.editingSwatch() == screen.workingColors().size();
        });
    }

    void removeSwatch(String name, int slot) {
        client(name, mc -> {
            var screen = editor(mc);
            return PlaytestInput.click(screen, cellCenter(slot) * screen.scale(), WORKING_Y * screen.scale(),
                    InputConstants.MOUSE_BUTTON_RIGHT);
        });
    }

    static int atlasCenter(BrushScreen editor, int slot) {
        int width = editor.atlasWidth(slot);
        require(width > 0, "Attempted to click a hidden hue column at " + slot);
        return editor.atlasX(slot) + width / 2;
    }

    static int gridTop(BrushScreen editor) {
        return 94 + Math.min(4, editor.atlasRows()) * 12;
    }

    static boolean revealSlot(BrushScreen editor, int slot) {
        int y = editor.colorY(slot);
        if (y >= gridTop(editor) && y + editor.colorSize() <= editor.panelHeight() - 27) return true;
        int before = editor.clusterScroll();
        require(editor.mouseScrolled(89 * editor.scale(), 220 * editor.scale(), 0, y < gridTop(editor) ? 1 : -1)
                && editor.clusterScroll() != before, "Cannot scroll to color " + slot);
        return false;
    }

    static String selectedColor(BrushScreen editor) {
        int slot = editor.selectedColorSlot();
        require(slot >= 0 && slot < editor.colorSlots(), "Missing selected tile in group " + editor.activeColorGroup());
        return editor.colorBlock(slot);
    }

    void chooseSwatch(String id) {
        // Each atlas click commits its representative. Wait for that response before selecting a member.
        var representative = new String[1];
        client("navigate to the primary hue group for " + id, mc -> {
            var screen = editor(mc);
            int group = screen.colorGroup(id);
            require(group >= 0, "No hue group for " + id);
            if (group == screen.activeColorGroup()) return true;
            int row = group / BrushAtlas.COLUMNS;
            int height = Math.min(12, 48 / screen.atlasRows());
            representative[0] = screen.atlasBlock(group);
            return PlaytestInput.click(screen, atlasCenter(screen, group) * screen.scale(),
                    (90 + row * height + height / 2) * screen.scale());
        });
        client("choose the exact face " + id, mc -> {
            var screen = editor(mc);
            int slot = screen.editingSwatch();
            if (representative[0] != null) {
                var colors = screen.preview().settings().paletteStrip();
                if (slot >= colors.size() || !representative[0].equals(colors.get(slot))) return false;
                require(screen.activeColorGroup() == screen.colorGroup(id), "Wrong hue group for " + id);
                if (id.equals(representative[0])) return true;
            }
            for (int i = 0; i < screen.colorSlots(); i++) if (id.equals(screen.colorBlock(i))) {
                if (!revealSlot(screen, i)) return false;
                int half = screen.colorSize() / 2;
                return PlaytestInput.click(screen, (screen.colorX(i) + half) * screen.scale(),
                        (screen.colorY(i) + half) * screen.scale());
            }
            throw new AssertionError("No matching tile for " + id);
        });
        client("confirm the pinned face " + id, mc -> {
            var screen = editor(mc);
            int slot = screen.editingSwatch();
            var colors = screen.preview().settings().paletteStrip();
            return slot < colors.size() && screen.pinned(slot) && id.equals(selectedColor(screen)) && id.equals(colors.get(slot));
        });
        back("keep " + id + " and return home");
    }

    static final List<String> PATTERNS = List.of("blend", "patches", "vertical", "shadow", "ground", "runoff", "flat", "random");

    void pattern(String name) {
        int index = PATTERNS.indexOf(name);
        require(index >= 0, "Unknown pattern icon " + name);
        click("choose " + name, cellCenter(index), 51);
    }

    void editPalette() { automaticSwatch("open the first automatic swatch", 0); }

    void automaticSwatch(String name, int slot) { click(name, cellCenter(slot), AUTOMATIC_Y); }

    void back(String name) { click(name, cellCenter(0), 33); }
    void previous(String name) { click(name, 163, SHUFFLE_Y); }

    void undoPattern(String name) { click(name, 163, PATTERN_Y); }

    void returnToDraft(String name) { click(name, 145, SAVED_Y); }
    void apply(String name) { click(name, 123, -13); }

    void noAdjustments(String name, int cells) {
        client("scroll in the world with " + name + " selected", mc -> {
            if (screen(mc) != null || !BrushClient.ready()) return false;
            lockedPaint = BrushClient.selection();
            require(lockedPaint.blocks().size() == cells, "Unexpected preview coverage for " + name);
            return ReachPlaytest.scroll(mc, -1, 0);
        });
        int[] ticks = {0};
        client("keep the full " + name + " selection and held brush after scrolling", mc -> {
            require(BrushClient.ready() && lockedPaint.equals(BrushClient.selection())
                    && PlaytestInput.slot(mc.player) == 0 && BrushTerrain.current() != null
                    && BrushTerrain.current().size() == cells, "Wheel changed " + name);
            return ++ticks[0] >= 4;
        });
    }

    void cancelPreview(String name) {
        minimize();
        cancelSelection(name);
    }

    void cancelSelection(String name) {
        client(name, mc -> ControlsPlaytest.key(mc, InputConstants.KEY_ESCAPE, 0, InputConstants.PRESS));
        client("release Escape in the world", mc -> ControlsPlaytest.key(mc, InputConstants.KEY_ESCAPE, 0, InputConstants.RELEASE));
        client("release the selection and its preview", mc -> screen(mc) == null && !BrushClient.busySelecting()
                && BrushClient.selection() == null && BrushTerrain.current() == null);
    }

    void click(String name, int x, int y) {
        client(name, mc -> {
            var screen = editor(mc);
            // Hit regions are refreshed on the next frame.
            return PlaytestInput.click(screen, x * screen.scale(),
                    (y < 0 ? screen.panelHeight() + y : y) * screen.scale());
        });
    }

    //? if >=26.3 {
    /*private static Hud hud(Minecraft mc) { return mc.gui.hud; }
    *///?} else {
    private static Gui hud(Minecraft mc) { return mc.gui; }
    //?}

    void waitForActionBar() {
        client("let feedback clear before the screenshot", mc -> {
            try {
                var time = hud(mc).getClass().getDeclaredField("overlayMessageTime");
                time.setAccessible(true);
                return time.getInt(hud(mc)) <= 0;
            } catch (ReflectiveOperationException e) {
                throw new AssertionError("Cannot inspect the action bar", e);
            }
        });
    }

    void feedback(String expected) {
        client("show only in the action bar: " + expected, mc -> {
            try {
                var history = ChatComponent.class.getDeclaredField("allMessages");
                history.setAccessible(true);
                @SuppressWarnings("unchecked")
                var lines = (List<GuiMessage>) history.get(hud(mc).getChat());
                require(lines.stream().noneMatch(line -> expected.equals(line.content().getString())),
                        "Block & Brush posted to chat: " + expected);

                var text = hud(mc).getClass().getDeclaredField("overlayMessageString");
                var time = hud(mc).getClass().getDeclaredField("overlayMessageTime");
                text.setAccessible(true);
                time.setAccessible(true);
                var message = (Component) text.get(hud(mc));
                // Consecutive Undo requests must each produce a new, still visible confirmation.
                if (message == null || message == lastFeedback || time.getInt(hud(mc)) <= 0
                        || !expected.equals(message.getString())) return false;
                lastFeedback = message;
                return true;
            } catch (ReflectiveOperationException e) {
                throw new AssertionError("Cannot inspect the action bar and chat", e);
            }
        });
    }

    void client(String name, Predicate<Minecraft> test) {
        steps.add(new Step(name, mc -> CompletableFuture.completedFuture(test.test(mc))));
    }

    static String brushState(Minecraft mc) {
        var selection = BrushClient.selection();
        var terrain = BrushTerrain.current();
        var hit = mc.player == null ? null : ToolTarget.pick(mc.player);
        String overlay;
        try {
            var field = hud(mc).getClass().getDeclaredField("overlayMessageString");
            field.setAccessible(true);
            var message = (Component) field.get(hud(mc));
            overlay = message == null ? "" : message.getString();
        } catch (ReflectiveOperationException e) {
            overlay = "unavailable";
        }
        return "screen=" + screen(mc) + " hit=" + (hit == null ? "none" : hit.getBlockPos() + "/" + hit.getDirection())
                + " overlay=" + overlay + " ready=" + BrushClient.ready()
                + " terrain=" + (terrain == null ? 0 : terrain.size()) + " outline=" + WorkshopTarget.lines().size()
                + " selection=" + (selection == null ? "none" : selection.id() + " " + selection.label()
                + " " + selection.settings().mode() + " " + selection.settings().mix() + " costs=" + selection.costs()
                + " proposed=" + selection.blocks().size() + " blocked=" + selection.blocked().size()
                + " warning=" + selection.message());
    }

    void server(String name, Predicate<ServerPlayer> test) {
        steps.add(new Step(name, mc -> {
            var server = mc.getSingleplayerServer();
            if (server == null || mc.player == null) return CompletableFuture.completedFuture(false);
            var id = mc.player.getUUID();
            return server.submit(() -> {
                var player = server.getPlayerList().getPlayer(id);
                return player != null && test.test(player);
            });
        }));
    }

    private void frame(String name, boolean red) {
        frame(name, image -> wallRendered(image, red, 40, 60));
    }

    void frame(String name, Predicate<NativeImage> rendered) {
        steps.add(new Step("capture " + name, mc -> {
            var ready = new CompletableFuture<Boolean>();
            PlaytestFrame.capture(mc, image -> {
                try (image) {
                    var dir = Files.createDirectories(game.resolve("screenshots"));
                    image.writeToFile(dir.resolve(name + ".png"));
                    ready.complete(rendered.test(image));
                } catch (IOException | RuntimeException e) {
                    ready.completeExceptionally(e);
                }
            });
            return ready;
        }));
    }

    private static boolean panel(NativeImage image) {
        for (int y = 24; y < 230; y += 30)
            if (!gray(image, 3, y, 0x20)) return false;
        return true;
    }

    static boolean home(NativeImage image) {
        // The plain heading and working strip have no backing outside the swatches.
        for (int y = 69; y < 85; y++) for (int x = 80; x < 118; x++)
            if (!gray(image, x, y, 0x20)) return false;
        // At full scale check every edge of the working strip for a selection frame.
        // In the narrow layout fractional scaling can round an edge into the adjacent pixel.
        if (image.getWidth() == 1280 && image.getHeight() == 720) {
            for (int x = 5; x < 172; x++)
                if (!gray(image, x, 89, 0x20) || !gray(image, x, 130, 0x20)) return false;
            for (int y = 90; y < 130; y++)
                if (!gray(image, 4, y, 0x20) || !gray(image, 168, y, 0x20)) return false;
        }
        return panel(image) && paintbrushHeader(image) && gray(image, 4, 119, 0x20) && buttonFace(image, 155, 77);
    }

    static boolean paintbrushHeader(NativeImage image) {
        int ink = 0;
        for (int y = 8; y < 16; y++) {
            for (int x = 6; x < 72; x++) if (gray(image, x, y, 0xf5)) ink++;
            for (int x = 75; x < 111; x++) if (!gray(image, x, y, 0x20)) return false;
        }
        return ink > 20;
    }

    static boolean subpage(NativeImage image) {
        return panel(image) && buttonFace(image, 8, 27);
    }

    static boolean idleApply(NativeImage image) {
        double scale = BrushLayout.scale(image.getWidth() / 2, image.getHeight() / 2);
        int height = Math.max(360, (int) (image.getHeight() / 2 / scale));
        for (int x : List.of(10, 67, 72, 79, 168))
            if (!gray(image, x, height - 18, 0x20)) return false;
        for (int y = height - 16; y < height - 8; y++) for (int x = 88; x < 160; x++)
            if (mint(image, x, y)) return true;
        return false;
    }

    static boolean automaticEditor(NativeImage image) {
        // Sample logical pixel centers so either gutter remains distinguishable at narrow width.
        return subpage(image) && color(image, 4.5, 56.5, 0x20, 0x20, 0x20)
                && color(image, 5.5, 56.5, 0x8d, 0xe3, 0xcc);
    }

    private static boolean materials(NativeImage image) {
        if (!subpage(image)) return false;
        // Check both column labels without depending on one glyph pixel at narrow GUI scales.
        for (int left : List.of(6, 143)) {
            int ink = 0;
            for (int y = 68; y < 76; y++) for (int x = left; x < left + 29; x++)
                if (gray(image, x, y, 0xbc)) ink++;
            if (ink < 12) return false;
        }
        return true;
    }

    static boolean buttonFace(NativeImage image, int x, int y) {
        return gray(image, x, y, 0x20) || gray(image, x, y, 0x52);
    }

    static boolean gray(NativeImage image, int x, int y, int shade) {
        return color(image, x, y, shade, shade, shade);
    }

    static boolean mint(NativeImage image, int x, int y) {
        return color(image, x, y, 0x8d, 0xe3, 0xcc);
    }

    private static boolean color(NativeImage image, double x, double y, int red, int green, int blue) {
        // GUI scale two. The 178-unit panel must stop eight GUI units before the crosshair.
        double scale = 2 * BrushLayout.scale(image.getWidth() / 2, image.getHeight() / 2);
        int pixel = PlaytestFrame.pixel(image, (int) (x * scale), (int) (y * scale));
        return Math.abs((pixel >> 16 & 255) - red) <= 4 && Math.abs((pixel >> 8 & 255) - green) <= 4
                && Math.abs((pixel & 255) - blue) <= 4;
    }

    // Wait for the actual chunk mesh. The server reply and the render worker finish on different frames.
    private static boolean wallRendered(NativeImage image, boolean red, int top, int bottom) {
        return wallRendered(image, red ? PlaytestWorld.RED_WOOL : PlaytestWorld.WHITE_WOOL, top, bottom);
    }

    private static boolean wallRendered(NativeImage image, Block wool, int top, int bottom) {
        int matching = 0, total = 0;
        for (int x = image.getWidth() * 43 / 100; x < image.getWidth() * 57 / 100; x += 3) {
            for (int y = image.getHeight() * top / 100; y < image.getHeight() * bottom / 100; y += 3) {
                int pixel = PlaytestFrame.pixel(image, x, y);
                int r = pixel >> 16 & 255, g = pixel >> 8 & 255, b = pixel & 255;
                if (wool == PlaytestWorld.RED_WOOL ? r > 2 * g && r > 2 * b
                        : wool == PlaytestWorld.BLUE_WOOL ? b > 2 * r && b > 2 * g
                        : r > 80 && Math.abs(r - g) < 25 && Math.abs(r - b) < 35)
                    matching++;
                total++;
            }
        }
        return matching * 5 > total * 4;
    }

    static void require(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
    }

    static void tick(Minecraft mc) {
        String directory = System.getProperty("block_and_brush.playtest");
        if (directory == null) return;
        if (active == null) active = new BrushPlaytest(Path.of(directory).toAbsolutePath().normalize());
        if (!active.finished) active.advance(mc);
    }

    private void advance(Minecraft mc) {
        var step = steps.peek();
        if (step == null) {
            finish(mc, "PASS");
            return;
        }
        try {
            if (System.nanoTime() >= deadline) throw new AssertionError("Timeout " + brushState(mc));
            if (pending == null) pending = step.action.apply(mc);
            if (!pending.isDone()) return;
            if (pending.join()) {
                LOG.info("Brush Studio OK: {}", step.name);
                steps.remove();
                deadline = System.nanoTime() + Duration.ofSeconds(45).toNanos();
            }
            pending = null;
        } catch (AssertionError | RuntimeException e) {
            LOG.error("Brush Studio failed at {}", step.name, e);
            finish(mc, "FAIL " + step.name + ": " + e);
        }
    }

    private void finish(Minecraft mc, String result) {
        finished = true;
        LOG.info("Brush Studio: {}", result);
        try {
            Files.writeString(game.resolve("brush-studio.result"), result);
        } catch (IOException e) {
            LOG.error("Cannot write result", e);
        } finally {
            mc.stop();
        }
    }
}
