package net.j40climb.mallet.client;

import static net.j40climb.mallet.client.MalletWheelInput.screen;
import static net.j40climb.mallet.client.BrushPlaytest.AIM;
import static net.j40climb.mallet.client.BrushPlaytest.require;

import com.mojang.blaze3d.platform.InputConstants;
import com.mojang.blaze3d.platform.NativeImage;
import com.mojang.logging.LogUtils;
import java.io.IOException;
import java.util.concurrent.TimeUnit;
import java.util.function.BiPredicate;
import java.util.function.IntPredicate;
import net.j40climb.mallet.DimensionProbe;
import net.j40climb.mallet.MalletPreview;
import net.j40climb.mallet.edit.Plan.Point;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.MouseHandler;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.Identifier;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;

/** Exercise Minecraft's Use, Pick and adjustment controls from both sides of the reach limit. */
final class ReachPlaytest {
    private final BrushPlaytest test;

    ReachPlaytest(BrushPlaytest test) {
        this.test = test;
    }

    void materialPreviewOnly(boolean shaders, int scale) {
        test.server("prepare the Creative Mallet comparison", p -> {
            p.setGameMode(GameType.CREATIVE);
            PlaytestWorld.freezeTimeAndWeather(p);
            p.level().setBlockAndUpdate(new BlockPos(7, 100, -7), Blocks.OAK_PLANKS.defaultBlockState());
            var mallet = BuiltInRegistries.ITEM.getOptional(Identifier.parse("block_and_brush:mallet")).orElseThrow();
            p.getInventory().setItem(1, new ItemStack(mallet));
            p.inventoryMenu.broadcastChanges();
            return true;
        });
        test.client("set the capture size and field of view", mc -> {
            PlaytestFrame.resize(mc, 1280 * scale, 720 * scale);
            mc.options.fov().set(70);
            return true;
        });
        test.select(2);
        aim(10.5);
        MaterialSample[] samples = new MaterialSample[2];
        materialFrame("material-01-empty-hand", scale, samples, 0);
        prepareHistoricalWall();
        test.client("resolve the full 5 by 4 Mallet preview", mc -> {
            var ghost = WorkshopTarget.preview();
            var faces = WorkshopTarget.faces();
            if (!mc.player.getOffhandItem().is(PlaytestWorld.RED_WOOL.asItem())
                    || ghost == null || !ghost.mode().equals("wall") || !ghost.message().isEmpty()
                    || ghost.footprint().size() != 20 || faces.isEmpty()) return false;
            require(faces.stream().allMatch(face -> (face.color() >>> 24) == Math.round(255 * .80f)),
                    "Mallet material faces did not use 80% opacity");
            requireHalfOpacityWall();
            for (var pos : BrushPlaytest.positions())
                require(ghost.footprint().contains(pos.north().above()), "Unexpected preview at " + pos);
            return true;
        });
        materialFrame("material-02-mallet", scale, samples, 1);
        test.client("Mallet material preview complete", mc -> {
            if (shaders) verifyShaders();
            double[] empty = samples[0].reds(), preview = samples[1].reds();
            double total = 0, squares = 0;
            for (int i = 0; i < preview.length; i++) {
                double change = preview[i] - empty[i];
                total += change;
                squares += change * change;
            }
            double mean = total / preview.length;
            double variation = Math.sqrt(squares / preview.length - mean * mean);
            LogUtils.getLogger().info("Mallet material preview: red chroma change={}, variation={}", mean, variation);
            require(mean >= 10, "No visible red wool inside the outline. Red chroma change " + mean);
            require(variation >= 1.25, "No visible texture variation in the red preview. Variation " + variation);
            if (scale == 3) {
                int width = strokeWidth(samples[0].edge(), samples[1].edge());
                LogUtils.getLogger().info("Mallet 4K stroke width: {} pixels", width);
                require(width >= 4 && width <= 6, "Expected a 5-pixel Mallet stroke at 4K, got " + width);
            }
            return true;
        });
    }

    private record MaterialSample(double[] reds, double[] edge) {}

    private void materialFrame(String name, int scale, MaterialSample[] samples, int index) {
        int[] ticks = {0};
        test.client("settle camera and lighting for " + name, mc -> {
            if (screen(mc) != null || PlaytestWorld.loading(mc) || !aimed(mc.player, AIM, 10.5)) return false;
            if (index == 0 && (!mc.player.getMainHandItem().isEmpty() || !WorkshopTarget.lines().isEmpty())) return false;
            if (index == 1 && WorkshopTarget.preview() == null) return false;
            return ++ticks[0] >= 30;
        });
        test.frame(name, image -> {
            if (image.getWidth() != 1280 * scale || image.getHeight() != 720 * scale) return false;
            // Sample the interior of a red wool face in front of the white wool wall.
            // The paired empty-hand samples remove the backdrop's color variation.
            double[] reds = new double[27 * 39];
            int sample = 0;
            for (int y = 295; y < 334; y++) for (int x = 573; x < 600; x++) {
                int pixel = PlaytestFrame.pixel(image, x * scale, y * scale);
                reds[sample++] = (pixel >> 16 & 255) - ((pixel >> 8 & 255) + (pixel & 255)) / 2.0;
            }
            // Average 21 scanlines across the front left edge near (1513, 1037) at 4K.
            double[] edge = new double[scale == 3 ? 21 : 0];
            for (int i = 0; i < edge.length; i++) for (int y = 1027; y <= 1047; y++)
                edge[i] += minimumChannel(PlaytestFrame.pixel(image, 1503 + i, y)) / 21.0;
            samples[index] = new MaterialSample(reds, edge);
            return true;
        });
    }

    private static int strokeWidth(double[] empty, double[] preview) {
        // Subtract the same sky pixels and the adjacent fill to isolate the outline.
        int inside = preview.length - 1;
        double fill = Math.max(0, preview[inside] - empty[inside]);
        int run = 0, widest = 0;
        for (int i = 0; i < preview.length; i++) {
            run = preview[i] - empty[i] > fill + 10 ? run + 1 : 0;
            widest = Math.max(widest, run);
        }
        return widest;
    }

    private static int minimumChannel(int pixel) {
        return Math.min(pixel >> 16 & 255, Math.min(pixel >> 8 & 255, pixel & 255));
    }

    private static void verifyShaders() {
        String iris = PlaytestLoader.version("iris"), sodium = PlaytestLoader.version("sodium");
        LogUtils.getLogger().info("Mallet material preview loaded Iris {} and Sodium {}", iris, sodium);
        //? if =26.1.2 {
        require(iris.startsWith("1.11.4") && sodium.startsWith("0.9.2"), "Unexpected shader mod versions");
        //?}
        try {
            var api = Class.forName("net.irisshaders.iris.api.v0.IrisApi");
            var irisApi = api.getMethod("getInstance").invoke(null);
            require(Boolean.TRUE.equals(api.getMethod("isShaderPackInUse").invoke(irisApi)), "Iris shaders inactive");
        } catch (ReflectiveOperationException e) {
            throw new AssertionError("Cannot verify Iris shader state", e);
        }
    }

    void steps() {
        test.client("restore the wide view and reselect the brush", mc -> {
            PlaytestFrame.resize(mc, 1280, 720);
            PlaytestInput.select(mc.player, 0);
            return true;
        });
        test.server("prepare a distant platform and equip the second slot", p -> {
            if (PlaytestInput.slot(p) != 0) return false;
            for (var pos : BlockPos.betweenClosed(6, 100, -27, 8, 100, -25))
                p.level().setBlockAndUpdate(pos, Blocks.OAK_PLANKS.defaultBlockState());
            p.level().setBlockAndUpdate(new BlockPos(7, 100, -7), Blocks.OAK_PLANKS.defaultBlockState());
            // Undo can return the wool to any open slot. Re-equip that stack before filling slot 1.
            if (p.getOffhandItem().isEmpty()) {
                for (int slot = 1; slot < 36; slot++) {
                    if (!p.getInventory().getItem(slot).is(PlaytestWorld.RED_WOOL.asItem())) continue;
                    p.setItemInHand(InteractionHand.OFF_HAND, p.getInventory().removeItem(slot, 20));
                    break;
                }
            }
            require(p.getOffhandItem().is(PlaytestWorld.RED_WOOL.asItem()) && p.getOffhandItem().getCount() == 20
                    && p.getInventory().getItem(1).isEmpty(), "Could not re-equip the refunded wool");
            var mallet = BuiltInRegistries.ITEM.getOptional(Identifier.parse("block_and_brush:mallet")).orElseThrow();
            p.getInventory().setItem(1, new ItemStack(mallet));
            p.inventoryMenu.broadcastChanges();
            return true;
        });
        aim(30);
        outline("13-survival-brush-30", ReachPlaytest::purple);
        test.chooseSolidPaint();
        click("right-click the distant wall in Survival", InputConstants.MOUSE_BUTTON_RIGHT);
        var controls = new ControlsPlaytest(test);
        controls.paintSampleRed(20);
        test.client("render a distant red stroke with the editor closed", mc ->
                screen(mc) == null && BrushClient.ready() && BrushTerrain.current() != null
                        && BrushTerrain.current().size() == 20);
        test.openEditor();
        test.client("preview all 20 distant blocks and their Survival costs", BrushPlaytest::preview);
        test.cancelPreview("cancel the distant preview");
        test.client("wait for the server to release the preview", mc -> screen(mc) == null && BrushTerrain.current() == null);

        test.server("enter Creative with all 20 red wool still available", p -> {
            require(p.getOffhandItem().is(PlaytestWorld.RED_WOOL.asItem()) && p.getOffhandItem().getCount() == 20,
                    "Preview spent red wool");
            p.setGameMode(GameType.CREATIVE);
            return true;
        });
        prepareHistoricalWall();
        aim(30.5);
        test.client("hide the target beyond 30 blocks", mc -> WorkshopTarget.lines().isEmpty());
        click("try the Mallet beyond 30 blocks", InputConstants.MOUSE_BUTTON_RIGHT);
        // The server receives this slot change after the Use packet on the same connection.
        test.select(0);
        test.server("reject the distant placement", p -> {
            require(p.level().isEmptyBlock(AIM.north()), "Mallet placed a wall beyond 30 blocks");
            return true;
        });
        aim(10.5);
        test.frame("13a-creative-brush-10", image -> centeredWall(image, 75, true, ReachPlaytest::purple));
        test.select(1);
        wallPreview();
        aim(29.5);
        outline("14-creative-mallet-29", ReachPlaytest::white);
        confirmMallet("build a wall 29.5 blocks away with the Mallet", (mc, ghost) -> {
            if (WorkshopTarget.adjusting() || !aimed(mc.player, AIM, 29.5) || !ghost.creative()
                    || !ghost.mode().equals("wall") || ghost.width() != 5 || ghost.height() != 4
                    || !ghost.blocked().isEmpty() || ghost.placements().size() != 20) return false;
            for (var pos : BrushPlaytest.positions()) {
                var cell = pos.north().above();
                var point = new Point(cell.getX(), cell.getY(), cell.getZ());
                if (!"minecraft:red_wool".equals(ghost.placements().get(point))) return false;
            }
            return true;
        });
        test.server("place the 5 by 4 red wall without spending Creative stock", p -> {
            if (!p.level().getBlockState(AIM.north()).is(PlaytestWorld.RED_WOOL)) return false;
            for (var pos : BrushPlaytest.positions()) {
                require(p.level().getBlockState(pos).is(PlaytestWorld.WHITE_WOOL)
                        && p.level().getBlockState(pos.north().above()).is(PlaytestWorld.RED_WOOL),
                        "Wrong wall at " + pos);
            }
            require(p.isCreative() && p.getOffhandItem().is(PlaytestWorld.RED_WOOL.asItem())
                    && p.getOffhandItem().getCount() == 20, "Creative build consumed wool");
            p.setItemInHand(InteractionHand.OFF_HAND, new ItemStack(PlaytestWorld.WHITE_WOOL));
            p.inventoryMenu.broadcastChanges();
            return true;
        });
        test.select(0);
        test.client("face the new red wall with white wool in the offhand", mc ->
                mc.player.getOffhandItem().is(PlaytestWorld.WHITE_WOOL.asItem()) && aimed(mc.player, AIM.north(), 28.5));
        outline("15-creative-brush-28", ReachPlaytest::purple);
        controls.sample("minecraft:red_wool");
        test.openEditor();
        test.client("sample five shades from the target instead of the offhand", mc -> {
            if (!(screen(mc) instanceof BrushScreen screen)) return false;
            var preview = screen.preview();
            var settings = preview.settings();
            require(preview.creative() && preview.label().endsWith("20 blocks") && settings.mode().equals("texture")
                    && screen.paletteSize() == 5 && settings.mix().size() == 5 && settings.mix().stream().distinct().count() == 5
                    && settings.mix().getFirst().equals("minecraft:red_wool"),
                    "Unexpected Creative sample: " + preview);
            return true;
        });
        test.swatch("open the color map on the sampled red wool", 0);
        int[] wool = new int[256], concrete = new int[256];
        test.client("read the sampled and replacement textures", mc -> {
            readFace(mc, "red_wool", wool);
            readFace(mc, "red_concrete", concrete);
            require(((BrushScreen) screen(mc)).pinned(0), "Opening the sampled swatch lost its pin");
            PlaytestInput.move(mc, 300, 150);
            return true;
        });
        test.frame("16-creative-red-wool", image -> matchesEditedFace(image, wool, true));
        test.chooseSwatch("minecraft:red_concrete");
        test.swatch("reopen the replaced Creative swatch", 0);
        test.client("keep the pin after returning home", mc -> {
            require(((BrushScreen) screen(mc)).pinned(0), "Lost the red concrete pin");
            return true;
        });
        test.click("click the targeted swatch again to unpin it", BrushPlaytest.cellCenter(0), 56);
        test.client("unpin without changing the target or color", mc -> {
            var editor = (BrushScreen) screen(mc);
            require(!editor.pinned(0) && editor.editingSwatch() == 0
                    && "minecraft:red_concrete".equals(BrushPlaytest.selectedColor(editor)),
                    "Unpin changed the selected material or left it pinned");
            PlaytestInput.move(mc, 300, 150);
            return true;
        });
        test.frame("16-creative-red-concrete", image -> matchesEditedFace(image, concrete, false));
        test.back("return from the color map");
        test.cancelPreview("cancel the Creative sample");
        test.client("release the Creative sample", mc -> screen(mc) == null && BrushTerrain.current() == null);
        editWall();
        distantRoof();
        new ToolComparisonPlaytest(test).steps();
    }

    private void prepareHistoricalWall() {
        test.select(1);
        test.server("prepare historical wall geometry for the Mallet comparison", DimensionProbe::prepareHistoricalWallMode);
    }

    private static void requireHalfOpacityWall() {
        require(WorkshopTarget.lines().stream().filter(line -> line.color() == 0x80ffffff).count() == 12,
                "Expected all 12 wall edges to use 50% white");
    }

    private void wallPreview() {
        test.client("preview the entire wall before placing", mc -> {
            var ghost = WorkshopTarget.preview();
            if (ghost == null || !ghost.mode().equals("wall") || ghost.footprint().size() != 20) return false;
            requireHalfOpacityWall();
            for (var pos : BrushPlaytest.positions())
                require(ghost.footprint().contains(pos.north().above()), "Missing ghost at " + pos);
            return ghost.blocked().isEmpty() && ghost.message().isBlank() && !WorkshopTarget.faces().isEmpty();
        });
        test.frame("14a-mallet-wall-ghost", image -> centeredWall(image, 75, true, ReachPlaytest::white));
        hotbarRoundTrip(5);
        test.client("press the former X shortcut", mc -> {
            KeyMapping.click(PlaytestInput.binding(InputConstants.KEY_X));
            return true;
        });
        test.client("X leaves the hotbar active", mc -> {
            require(!WorkshopTarget.adjusting(), "X still anchored the wall");
            return true;
        });
        toggleAnchor(test, true);
        test.client("narrow the anchored wall before cancelling", mc -> scroll(mc, -1, 1));
        test.client("wait for the four-column draft", mc -> WorkshopTarget.previewReady()
                && WorkshopTarget.preview().width() == 4);
        test.client("cancel the anchor with Escape", mc ->
                ControlsPlaytest.key(mc, InputConstants.KEY_ESCAPE, 0, InputConstants.PRESS));
        test.client("release Escape without opening the pause menu", mc ->
                ControlsPlaytest.key(mc, InputConstants.KEY_ESCAPE, 0, InputConstants.RELEASE));
        test.client("restore five columns and clear the anchor", mc -> {
            require(!WorkshopTarget.adjusting() && screen(mc) == null, "Escape left the anchor active");
            return WorkshopTarget.previewReady() && WorkshopTarget.preview().width() == 5;
        });
        test.server("Escape left both planes untouched", p -> checkWall(p, 0, 0));
        toggleAnchor(test, true);
        anchoredWall();
        toggleAnchor(test, true);
        pickAxis(Axis.HEIGHT);
        pickAxis(Axis.MOVE);
        moveWall(false, -1);
        moveWall(false, 0);
        pickAxis(Axis.WIDTH);
        test.client("scroll down to narrow the wall", mc -> scroll(mc, -1, 1));
        test.client("preview four columns without changing hotbar slots", mc -> {
            var ghost = WorkshopTarget.preview();
            return ghost != null && ghost.width() == 4 && ghost.footprint().size() == 16;
        });
        tapAxis(Axis.HEIGHT);
        tapAxis(Axis.MOVE);
        toggleAnchor(test, false);
        hotbarRoundTrip(4);
        toggleAnchor(test, true);
        test.client("scroll up to widen the same wall", mc -> scroll(mc, 1, 1));
        test.client("restore the full wall width", mc -> WorkshopTarget.preview() != null
                && WorkshopTarget.preview().width() == 5);
        tapAxis(Axis.HEIGHT);
        test.select(0);
        test.client("switching to the brush resets the axis", mc -> {
            require(!WorkshopTarget.secondaryAxis() && !WorkshopTarget.moving(), "Tool switch kept the axis");
            return true;
        });
        test.select(1);
        test.client("switching tools exits adjustment mode", mc -> {
            require(!WorkshopTarget.adjusting(), "Reselecting the Mallet restored adjustment mode");
            return WorkshopTarget.preview() != null && WorkshopTarget.preview().width() == 5;
        });
        var obstacle = AIM.north().east(2).above(2);
        test.server("occupy a single cell away from the crosshair", p ->
                p.level().setBlockAndUpdate(obstacle, Blocks.STONE.defaultBlockState()));
        partialWallPreview(obstacle, 0);
        test.frame("14b-mallet-wall-skips-stone", image -> warning(image, false));
        buildAndUndoPartialWall(obstacle, 0);
        rejectedMove();
    }

    private void partialWallPreview(BlockPos obstacle, int offsetZ) {
        test.client("preview nineteen placements and one occupied cell", mc -> {
            var ghost = WorkshopTarget.preview();
            if (!WorkshopTarget.previewReady() || ghost.moveZ() != offsetZ || !ghost.blocked().contains(obstacle)) return false;
            require(ghost.message().isBlank() && ghost.blocked().size() == 1 && ghost.placements().size() == 19,
                    "Expected a usable wall preview with one occupied cell: " + ghost);
            return true;
        });
    }

    private void buildAndUndoPartialWall(BlockPos obstacle, int offsetZ) {
        var center = AIM.north(1 - offsetZ);
        confirmMallet("place the red wool wall around the stone", (mc, ghost) -> ghost.mode().equals("wall")
                && ghost.moveZ() == offsetZ && ghost.placements().size() == 19
                && ghost.blocked().size() == 1 && ghost.blocked().contains(obstacle));
        test.server("place exactly the nineteen previewed blocks", p -> {
            if (!p.level().getBlockState(center).is(PlaytestWorld.RED_WOOL)) return false;
            checkPartialWall(p, obstacle, offsetZ, PlaytestWorld.RED_WOOL);
            return true;
        });
        test.client("undo without touching the stone", mc -> {
            if (!mc.level.getBlockState(center).is(PlaytestWorld.RED_WOOL)) return false;
            require(!WorkshopTarget.adjusting(), "Successful placement kept the anchor");
            mc.getConnection().sendCommand("mallet undo");
            return true;
        });
        test.server("undo clears the new wall and preserves the stone", p -> {
            if (!p.level().isEmptyBlock(center)) return false;
            checkPartialWall(p, obstacle, offsetZ, Blocks.AIR);
            return p.level().removeBlock(obstacle, false);
        });
    }

    private static void checkPartialWall(Player player, BlockPos obstacle, int offsetZ, Block other) {
        for (var pos : BrushPlaytest.positions()) {
            var cell = pos.north(1 - offsetZ).above();
            require(player.level().getBlockState(pos).is(PlaytestWorld.WHITE_WOOL)
                    && player.level().getBlockState(cell).is(cell.equals(obstacle) ? Blocks.STONE : other),
                    "Partial wall changed its support or placed the wrong block at " + cell);
        }
        require(player.isCreative() && player.getOffhandItem().is(PlaytestWorld.RED_WOOL.asItem())
                && player.getOffhandItem().getCount() == 20, "Partial wall changed Creative stock");
    }

    private void rejectedMove() {
        test.client("return to the original unobstructed target after Undo", mc -> {
            var ghost = WorkshopTarget.preview();
            return aimed(mc.player, AIM, 10.5) && WorkshopTarget.previewReady()
                    && ghost.moveZ() == 0 && ghost.blocked().isEmpty() && ghost.placements().size() == 20;
        });
        toggleAnchor(test, true);
        pickAxis(Axis.HEIGHT);
        pickAxis(Axis.MOVE);
        moveWall(false, -1);
        var obstacle = AIM.north(2).east(2).above(2);
        test.client("obstruct the moved plane and Use the rendered twenty-cell offer before a refresh", mc -> {
            if (!WorkshopTarget.previewReady()) return false;
            var ghost = WorkshopTarget.preview();
            require(WorkshopTarget.adjusting() && ghost.moveZ() == -1 && ghost.placements().size() == 20
                    && ghost.blocked().isEmpty() && ghost.message().isBlank()
                    && ghost.placements().containsKey(new Point(obstacle.getX(), obstacle.getY(), obstacle.getZ())),
                    "Expected the unobstructed Move offer: " + ghost);
            // Waiting for a client block update can also deliver a newer, valid 19-cell offer.
            // Complete just the server write, then invoke the normal Use hook in this same client tick.
            var server = mc.getSingleplayerServer();
            var id = mc.player.getUUID();
            require(server.submit(() -> {
                var level = server.getPlayerList().getPlayer(id).level();
                return level.isEmptyBlock(obstacle) && level.setBlockAndUpdate(obstacle, Blocks.STONE.defaultBlockState());
            }).orTimeout(5, TimeUnit.SECONDS).join(), "Could not obstruct the displayed Move");
            require(WorkshopTarget.previewReady() && WorkshopTarget.preview() == ghost && WorkshopTarget.adjusting(),
                    "A refreshed preview could mask stale Move refusal");
            require(WorkshopClicks.use(mc), "The anchored Move did not consume Use");
            return true;
        });
        // No slot, mode, aim or world changes before the first ordinary hover. Any could hide a stale offset.
        test.client("rejected anchored build clears Move on the first unanchored hover", mc -> {
            var ghost = WorkshopTarget.preview();
            if (WorkshopTarget.adjusting() || ghost == null) return false;
            require(aimed(mc.player, AIM, 10.5) && ghost.moveZ() == 0 && ghost.footprint().size() == 20
                    && ghost.blocked().isEmpty() && ghost.message().isBlank(), "Rejected Move leaked into hover " + ghost);
            for (var pos : BrushPlaytest.positions())
                require(ghost.footprint().contains(pos.north().above()), "Hover missed original wall at " + pos);
            return true;
        });
        test.feedback("Block or structure changed at " + new Point(obstacle.getX(), obstacle.getY(), obstacle.getZ()));
        test.server("refusal preserved both planes, the support and all Creative wool", p -> {
            for (var pos : BrushPlaytest.positions()) {
                var moved = pos.north(2).above();
                require(p.level().getBlockState(pos).is(PlaytestWorld.WHITE_WOOL) && p.level().isEmptyBlock(pos.north().above())
                        && p.level().getBlockState(moved).is(moved.equals(obstacle) ? Blocks.STONE : Blocks.AIR),
                        "Rejected move changed " + pos);
            }
            require(p.isCreative() && p.getOffhandItem().getCount() == 20 && p.getOffhandItem().is(PlaytestWorld.RED_WOOL.asItem()),
                    "Rejected move spent wool");
            return true;
        });
        toggleAnchor(test, true);
        pickAxis(Axis.HEIGHT);
        pickAxis(Axis.MOVE);
        test.client("move onto the same plane with the stone now known", mc -> scroll(mc, -1, 1));
        partialWallPreview(obstacle, -1);
        buildAndUndoPartialWall(obstacle, -1);
    }

    static void toggleAnchor(BrushPlaytest test, boolean enable) {
        test.client("left-click to " + (enable ? "anchor" : "release") + " the Mallet preview", mc -> {
            require(screen(mc) == null && WorkshopTarget.adjusting() != enable, "Unexpected anchor before Attack");
            if (!WorkshopTarget.previewReady()) return false;
            KeyMapping.click(mc.options.keyAttack.getDefaultKey());
            return true;
        });
        test.client("check the anchor after Attack", mc -> {
            if (WorkshopTarget.adjusting() != enable) return false;
            require(!WorkshopTarget.secondaryAxis() && !WorkshopTarget.moving(), "Attack did not reset to width");
            return WorkshopTarget.previewReady();
        });
    }

    private enum Axis { WIDTH, HEIGHT, MOVE }

    private void tapAxis(Axis next) {
        test.client("tap backtick for " + next, mc -> {
            KeyMapping.click(PlaytestInput.binding(InputConstants.KEY_GRAVE));
            return true;
        });
        expectAxis(next);
    }

    private void pickAxis(Axis next) {
        click("press Pick for " + next, InputConstants.MOUSE_BUTTON_MIDDLE);
        expectAxis(next);
    }

    private void expectAxis(Axis expected) {
        test.client("check " + expected + " without changing tools", mc -> {
            require(PlaytestInput.slot(mc.player) == 1 && WorkshopTarget.adjusting(),
                    "Lost the adjusting Mallet");
            return WorkshopTarget.secondaryAxis() == (expected == Axis.HEIGHT)
                    && WorkshopTarget.moving() == (expected == Axis.MOVE);
        });
    }

    private void hotbarRoundTrip(int width) {
        test.client("scroll from the aimed " + width + "-column Mallet preview to the brush", mc -> {
            var ghost = WorkshopTarget.preview();
            require(PlaytestInput.slot(mc.player) == 1 && aimed(mc.player, AIM, 10.5)
                    && ghost != null && ghost.width() == width && ghost.footprint().size() == width * 4,
                    "Lost the wall preview before plain scrolling");
            return scroll(mc, 1, 0);
        });
        test.client("keep the brush selected on the next tick", mc -> {
            require(PlaytestInput.slot(mc.player) == 0 && WorkshopTarget.preview() == null,
                    "Plain scroll left the Mallet active");
            return true;
        });
        test.server("confirm the hotbar change without a placement", p -> {
            require(checkWall(p, 0, 0), "Plain scroll placed blocks");
            return PlaytestInput.slot(p) == 0;
        });
        test.client("scroll back to the Mallet", mc -> scroll(mc, -1, 1));
        test.client("the same draft returns without resizing", mc -> {
            var ghost = WorkshopTarget.preview();
            if (ghost == null) return false;
            require(ghost.width() == width && ghost.footprint().size() == width * 4,
                    "Hotbar scrolling changed the draft to " + ghost);
            return true;
        });
    }

    private void anchoredWall() {
        test.client("retarget one column east and scroll four times before the next tick", mc -> {
            var before = WorkshopTarget.faces();
            var hud = WorkshopTarget.visualPreview();
            require(!before.isEmpty(), "Expected a textured wall before scrolling");
            require(WorkshopTarget.adjusting() && aimed(mc.player, AIM, 10.5) && hud != null
                            && hud.width() == 5 && hud.footprint().size() == 20,
                    "Expected the original anchored five-column wall before retargeting: " + hud);
            for (var pos : BrushPlaytest.positions())
                require(hud.footprint().contains(pos.north().above()), "Wrong anchor before burst: " + hud.footprint());
            retarget(mc, AIM.east());
            for (int delta : new int[]{-1, -1, -1, 1}) scroll(mc, delta, 1);
            require(WorkshopTarget.preview() == null && !WorkshopTarget.previewReady(),
                    "Kept permission to build the old wall during adjustment");
            require(hud != null && hud == WorkshopTarget.visualPreview(), "Scrolling cleared the HUD");
            require(WorkshopTarget.faces() == before && !WorkshopTarget.lines().isEmpty(),
                    "The wall disappeared while waiting for the new dimensions");
            mc.options.keyUse.setDown(true);
            KeyMapping.click(InputConstants.Type.MOUSE.getOrCreate(InputConstants.MOUSE_BUTTON_RIGHT));
            return true;
        });
        test.client("show exactly the three requested columns while Use remains held", mc -> {
            var ghost = WorkshopTarget.preview();
            if (ghost == null || ghost.width() != 3) return false;
            require(WorkshopTarget.adjusting() && ghost.footprint().size() == 12 && ghost.message().isBlank(),
                    "Expected an anchored 3x4 preview while holding Use: " + ghost);
            for (var pos : BlockPos.betweenClosed(AIM.north().west(), AIM.north().east().above(3)))
                require(ghost.footprint().contains(pos), "Missing anchored cell " + pos + " after retarget: " + ghost);
            mc.player.setYRot(0);
            return true;
        });
        test.frame("14a-retargeted-wall", ReachPlaytest::retargetedWall);
        test.client("release the rejected Use after the new ghost rendered", mc -> {
            mc.options.keyUse.setDown(false);
            require(PlaytestInput.slot(mc.player) == 1, "Rapid scroll switched slots");
            return true;
        });
        test.server("reject the early click even after the replacement ghost arrives", p -> {
            require(checkWall(p, 0, 0), "An early or held click built a wall");
            return true;
        });
        lookAway();
        confirmMallet("confirm the anchored three-column wall on a miss", (mc, ghost) -> WorkshopTarget.adjusting()
                && ghost.width() == 3 && ghost.placements().size() == 12
                && mc.player.pick(30, 1, false).getType() == HitResult.Type.MISS);
        test.server("only build the twelve anchored blocks", p -> {
            if (p.level().isEmptyBlock(AIM.north())) return false;
            for (int x = -2; x <= 3; x++) for (int y = 0; y < 4; y++) {
                var pos = AIM.offset(x, y, -1);
                require(p.level().getBlockState(pos).is(Math.abs(x) <= 1 ? PlaytestWorld.RED_WOOL : Blocks.AIR),
                        "Use disagreed with the anchor at " + pos);
            }
            return true;
        });
        test.client("undo the narrow wall and face the original target", mc -> {
            if (!mc.level.getBlockState(AIM.north()).is(PlaytestWorld.RED_WOOL)) return false;
            require(!WorkshopTarget.adjusting(), "Commit retained the anchor");
            mc.player.setYRot(0);
            mc.player.setXRot(0);
            mc.getConnection().sendCommand("mallet undo");
            return true;
        });
        test.server("remove the narrow wall without changing the backdrop", p -> checkWall(p, 0, 0));
        test.client("restore a five-column ghost at the original target", mc -> {
            var ghost = WorkshopTarget.preview();
            return aimed(mc.player, AIM, 10.5) && ghost != null && ghost.width() == 5 && ghost.message().isBlank();
        });
    }

    private void lookAway() {
        test.client("look west into empty sky", mc -> {
            mc.player.setYRot(90);
            mc.player.setXRot(-15);
            return true;
        });
        test.server("confirm the server sees a miss facing west", p -> p.getDirection() == net.minecraft.core.Direction.WEST
                && p.pick(30, 1, false).getType() == HitResult.Type.MISS);
        test.client("keep the rendered anchor on a miss", mc -> {
            require(mc.player.pick(30, 1, false).getType() == HitResult.Type.MISS && WorkshopTarget.adjusting(),
                    "Camera turn released the anchor");
            return WorkshopTarget.previewReady();
        });
    }

    private static void retarget(Minecraft mc, BlockPos target) {
        // At 9.5–10.5 blocks this moves the real camera one column east without crossing a facing boundary.
        mc.player.setYRot(-6);
        require(mc.player.pick(30, 1, false) instanceof BlockHitResult hit && hit.getType() == HitResult.Type.BLOCK
                && hit.getBlockPos().equals(target), "Camera failed to retarget " + target);
    }

    private void editWall() {
        test.select(1);
        test.server("approach the red wall to inspect the edit", p -> {
            PlaytestWorld.teleport(p, PlaytestWorld.level(p), 7.5, 101, -6.5, 0);
            return true;
        });
        test.client("face the red wall at edit distance", mc -> aimed(mc.player, AIM.north(), 9.5));
        test.server("prepare the historical wall editor", DimensionProbe::prepareHistoricalWallEditMode);
        test.client("preview the remembered wall in Edit", mc -> {
            var ghost = WorkshopTarget.preview();
            return ghost != null && ghost.mode().equals("edit") && ghost.shape().equals("wall")
                    && ghost.width() == 5 && ghost.height() == 4;
        });
        test.client("start Creative flight at the comparison camera", mc -> {
            mc.player.setOnGround(false);
            mc.player.setDeltaMovement(0, 0, 0);
            mc.player.getAbilities().flying = true;
            mc.player.onUpdateAbilities();
            return true;
        });
        var support = new BlockPos(7, 100, -7);
        test.server("remove the platform so it cannot mask descent", p -> {
            if (!p.getAbilities().flying) return false;
            return p.level().removeBlock(support, false);
        });
        toggleAnchor(test, true);
        test.client("tap backtick and scroll down before the next tick", mc -> {
            if (!mc.level.isEmptyBlock(support)) return false;
            requireFlying(mc.player);
            require(!WorkshopTarget.secondaryAxis() && PlaytestInput.unmodified(mc),
                    "Expected the primary axis with no modifier keys");
            KeyMapping.click(PlaytestInput.binding(InputConstants.KEY_GRAVE));
            return scroll(mc, -1, 1);
        });
        test.client("preview removal of exactly the five top blocks", mc -> {
            var ghost = WorkshopTarget.preview();
            if (ghost == null) return false;
            require(ghost.width() == 5 && ghost.height() == 3 && ghost.removed().size() == 5,
                    "First scroll after backtick should shorten the wall: " + ghost);
            require(WorkshopTarget.secondaryAxis(), "Height did not stay selected after the tap");
            requireFlying(mc.player);
            for (int x = -2; x <= 2; x++)
                require(ghost.removed().contains(AIM.offset(x, 3, -1)), "Wrong top row " + ghost.removed());
            return ghost.message().isBlank();
        });
        test.frame("16b-mallet-edit-top-row", image -> warning(image, true));
        test.server("height adjustment preserved altitude and both walls", p -> {
            requireFlying(p);
            require(checkWall(p, 4, 0), "Height preview changed the wall");
            return p.level().setBlockAndUpdate(support, Blocks.OAK_PLANKS.defaultBlockState());
        });
        confirmMallet("commit the shorter wall with Use", (mc, ghost) -> WorkshopTarget.adjusting()
                && ghost.mode().equals("edit") && ghost.height() == 3 && ghost.removed().size() == 5);
        test.server("remove one row without touching the backdrop", p -> checkWall(p, 3, 0));
        undoWall("height change", AIM.north().above(3));

        test.client("target the restored piece", mc -> {
            var ghost = WorkshopTarget.preview();
            return ghost != null && ghost.mode().equals("edit") && ghost.height() == 4
                    && ghost.footprint().size() == 20 && ghost.removed().isEmpty();
        });
        toggleAnchor(test, true);
        tapAxis(Axis.HEIGHT);
        tapAxis(Axis.MOVE);
        tapAxis(Axis.WIDTH);
        test.client("retarget, tap backtick and press Pick before the next tick", mc -> {
            retarget(mc, AIM.north().east());
            KeyMapping.click(PlaytestInput.binding(InputConstants.KEY_GRAVE));
            KeyMapping.click(InputConstants.Type.MOUSE.getOrCreate(InputConstants.MOUSE_BUTTON_MIDDLE));
            return true;
        });
        test.client("Pick kept the Mallet selected and enabled Move before the next preview", mc -> {
            require(PlaytestInput.slot(mc.player) == 1, "Pick switched tools on retarget");
            if (!WorkshopTarget.moving()) return false;
            require(!WorkshopTarget.secondaryAxis(), "Move kept height active");
            mc.player.setYRot(0); // Keep the comparison frame centered on the original wall.
            return true;
        });
        moveWall(true, -1);
        moveWall(true, 0);
        moveWall(true, -1);
        test.frame("16c-mallet-move-toward-player", image -> centeredWall(image, 60, false, ReachPlaytest::white));
        test.server("move preview left the wall in place", p -> checkWall(p, 4, 0));
        test.client("fly east while keeping the edit anchored", mc -> {
            requireFlying(mc.player);
            mc.player.setDeltaMovement(.4, 0, 0);
            return true;
        });
        test.server("observe the flight before turning away", p -> {
            requireFlying(p);
            return p.getX() > 8;
        });
        lookAway();
        // Turning west must not change the original south-facing scroll direction.
        moveWall(true, 0);
        moveWall(true, -1);
        confirmMallet("commit the move with Use on a miss", (mc, ghost) -> WorkshopTarget.adjusting()
                && ghost.mode().equals("edit") && ghost.moveZ() == -1 && ghost.removed().size() == 20
                && mc.player.pick(30, 1, false).getType() == HitResult.Type.MISS);
        test.server("move the red wall and preserve the white wall", p -> checkWall(p, 4, -1));
        undoWall("move", AIM.north());
    }

    private static void requireFlying(Player player) {
        require(player.isCreative() && player.getAbilities().flying && !player.isShiftKeyDown()
                && Math.abs(player.getY() - 101) < .001, "Expected level Creative flight at Y=101, got " + player.getY());
    }

    // Facing south, one backward step moves the wall north into air. Forward returns it to the anchor.
    private void moveWall(boolean edit, int offsetZ) {
        test.client(offsetZ == 0 ? "scroll forward to the anchor" : "scroll backward toward the player",
                mc -> scroll(mc, offsetZ == 0 ? 1 : -1, 1));
        test.client("preview all twenty cells at Z offset " + offsetZ, mc -> {
            var ghost = WorkshopTarget.preview();
            if (ghost == null) return false;
            boolean removing = edit && offsetZ != 0;
            require(WorkshopTarget.moving() && ghost.mode().equals(edit ? "edit" : "wall")
                    && ghost.moveX() == 0 && ghost.moveY() == 0 && ghost.moveZ() == offsetZ
                    && ghost.footprint().size() == 20 && ghost.removed().size() == (removing ? 20 : 0)
                    && ghost.blocked().isEmpty() && (!edit || ghost.costs().isEmpty())
                    && (edit && offsetZ == 0 || ghost.message().isBlank()), "Wrong Move preview " + ghost);
            for (int x = -2; x <= 2; x++) for (int y = 0; y < 4; y++) {
                var original = AIM.offset(x, y, -1);
                require(ghost.footprint().contains(original.offset(0, 0, offsetZ))
                        && (!removing || ghost.removed().contains(original)), "Wrong move at " + original);
            }
            return true;
        });
    }

    private void undoWall(String edit, BlockPos removed) {
        test.client("undo the wall " + edit, mc -> {
            if (!mc.level.isEmptyBlock(removed)) return false;
            mc.getConnection().sendCommand("mallet undo");
            return true;
        });
        test.server("undo restores the original wall after " + edit, p -> checkWall(p, 4, 0));
    }

    private static boolean checkWall(Player player, int height, int offsetZ) {
        if (height > 0)
            require(player.isCreative() && player.getOffhandItem().is(PlaytestWorld.WHITE_WOOL.asItem())
                    && player.getOffhandItem().getCount() == 1, "Creative edit changed offhand wool");
        for (var pos : BrushPlaytest.positions())
            require(player.level().getBlockState(pos).is(PlaytestWorld.WHITE_WOOL), "Edit changed backdrop at " + pos);
        for (int x = -3; x <= 2; x++) for (int y = 0; y < 4; y++) {
            for (int z = -1; z <= 0; z++) {
                var block = y < height && Math.abs(x) <= 2 && z == offsetZ ? PlaytestWorld.RED_WOOL : Blocks.AIR;
                if (!player.level().getBlockState(AIM.offset(x, y, z - 1)).is(block)) return false;
            }
        }
        return true;
    }

    // Exercise the injected hotbar interception inside the hidden client without desktop input.
    static boolean scroll(Minecraft mc, double delta, int expectedSlot) {
        try {
            var event = MouseHandler.class.getDeclaredMethod("onScroll", long.class, double.class, double.class);
            event.setAccessible(true);
            event.invoke(mc.mouseHandler, PlaytestInput.handle(mc), 0.0, delta);
            int actual = PlaytestInput.slot(mc.player);
            require(actual == expectedSlot, "Scroll " + delta + " selected slot " + actual + ", expected " + expectedSlot);
            return true;
        } catch (ReflectiveOperationException e) {
            throw new AssertionError("Cannot drive Minecraft scroll", e);
        }
    }

    private void distantRoof() {
        // Hit the north face of a lone support. Expand the overhang past the original reach.
        var support = AIM.east(6);
        var farRidge = support.south(2).above(3);
        test.select(1);
        test.server("set up a clear roof span at maximum reach", p -> {
            var level = PlaytestWorld.level(p);
            level.setBlockAndUpdate(support, Blocks.OAK_PLANKS.defaultBlockState());
            var platform = support.offset(0, -2, -30);
            level.setBlockAndUpdate(platform.north(), Blocks.OAK_PLANKS.defaultBlockState());
            level.setBlockAndUpdate(platform, Blocks.OAK_PLANKS.defaultBlockState());
            PlaytestWorld.teleport(p, level, platform.getX() + .5, platform.getY() + 1, platform.getZ(), 0);
            p.getAbilities().flying = false;
            p.onUpdateAbilities();
            checkRoof(p, support, false);
            return true;
        });
        test.client("choose Roof while aiming at the support 30 blocks away", mc -> {
            if (!aimed(mc.player, support, 30)) return false;
            mc.getConnection().sendCommand("mallet mode roof");
            return true;
        });
        test.server("confirm a reachable support and a far ridge beyond 32 blocks", p ->
                aimed(p, support, 30) && farRidge.distSqr(p.blockPosition()) > 32 * 32);
        test.client("first roof support at reach", mc -> WorkshopTarget.previewReady()
                && WorkshopTarget.preview().mode().equals("roof") && WorkshopTarget.preview().vertices().isEmpty());
        click("set first corner", InputConstants.MOUSE_BUTTON_LEFT);
        test.client("one-block span with default eaves", mc -> WorkshopTarget.previewReady()
                && WorkshopTarget.preview().vertices().equals(java.util.List.of(support))
                && WorkshopTarget.preview().footprint().size() == 9);
        toggleAnchor(test,true);
        click("choose rise", InputConstants.MOUSE_BUTTON_MIDDLE);
        test.client("raise ridge", mc -> scroll(mc,1,1));
        test.client("check rise", mc -> WorkshopTarget.previewReady() && WorkshopTarget.preview().rise() == 2);
        click("choose overhang", InputConstants.MOUSE_BUTTON_MIDDLE);
        test.client("extend eaves", mc -> scroll(mc,1,1));
        test.client("preview all five rows", mc -> WorkshopTarget.previewReady()
                && WorkshopTarget.preview().footprint().size() == 25
                && WorkshopTarget.preview().footprint().contains(farRidge));
        confirmMallet("right-click the support with the Mallet", (mc, ghost) -> WorkshopTarget.adjusting()
                && aimed(mc.player, support, 30) && ghost.mode().equals("roof")
                && ghost.footprint().size() == 25 && ghost.footprint().contains(farRidge));
        test.server("build all five roof rows including the far edge", p -> {
            if (!p.level().getBlockState(farRidge).is(PlaytestWorld.WHITE_WOOL)) return false;
            checkRoof(p, support, true);
            return true;
        });
        test.client("undo the distant roof from the same position", mc -> {
            if (!mc.level.getBlockState(farRidge).is(PlaytestWorld.WHITE_WOOL)) return false;
            mc.getConnection().sendCommand("mallet undo");
            return true;
        });
        test.server("remove all 25 roof blocks and preserve the support", p -> {
            if (!p.level().isEmptyBlock(farRidge)) return false;
            checkRoof(p, support, false);
            return true;
        });
        test.client("Block & Brush reach complete", mc -> mc.level.isEmptyBlock(farRidge) && aimed(mc.player, support, 30));
    }

    private static void checkRoof(Player player, BlockPos support, boolean built) {
        var level = player.level();
        require(level.getBlockState(support).is(Blocks.OAK_PLANKS), "Roof changed its support");
        for (int x = -2; x <= 2; x++) for (int z = -2; z <= 2; z++) {
            var pos = support.offset(x, 3 - Math.abs(x), z);
            require(built ? level.getBlockState(pos).is(PlaytestWorld.WHITE_WOOL) : level.isEmptyBlock(pos),
                    "Unexpected roof block at " + pos);
        }
    }

    private void aim(double distance) {
        test.server("stand " + distance + " blocks from the white wall", p -> {
            PlaytestWorld.teleport(p, PlaytestWorld.level(p), 7.5, 101, AIM.getZ() - distance, 0);
            return true;
        });
        test.client("settle the client camera at " + distance, mc -> screen(mc) == null && aimed(mc.player, AIM, distance));
        test.server("confirm the same server aim at " + distance, p -> aimed(p, AIM, distance));
    }

    private static boolean aimed(Player player, BlockPos target, double distance) {
        // Independently probe the fixture even when the tool should see no target. Never set mc.hitResult.
        return player.pick(31, 1, false) instanceof BlockHitResult hit && hit.getType() == HitResult.Type.BLOCK
                && hit.getBlockPos().equals(target)
                && Math.abs(player.getEyePosition().distanceTo(hit.getLocation()) - distance) < .01;
    }

    // A captured outline can outlive its offer. Check the rendered revision on the same tick as Use.
    private void confirmMallet(String name, BiPredicate<Minecraft, MalletPreview> expected) {
        test.client(name, mc -> {
            require(screen(mc) == null, "Unexpected screen " + screen(mc));
            if (!WorkshopTarget.previewReady()) return false;
            var ghost = WorkshopTarget.preview();
            if (!ghost.message().isBlank() || !expected.test(mc, ghost)) return false;
            KeyMapping.click(InputConstants.Type.MOUSE.getOrCreate(InputConstants.MOUSE_BUTTON_RIGHT));
            return true;
        });
    }

    private void click(String name, int button) {
        test.client(name, mc -> {
            require(screen(mc) == null, "Unexpected screen " + screen(mc));
            KeyMapping.click(InputConstants.Type.MOUSE.getOrCreate(button));
            return true;
        });
    }

    private void outline(String name, IntPredicate color) {
        test.client("outline the whole wall", mc -> {
            var lines = WorkshopTarget.lines();
            if (lines.isEmpty()) return false;
            double left = lines.stream().mapToDouble(l -> Math.min(l.x1(), l.x2())).min().orElseThrow();
            double right = lines.stream().mapToDouble(l -> Math.max(l.x1(), l.x2())).max().orElseThrow();
            return Math.abs(left - 5) < .1 && Math.abs(right - 10) < .1;
        });
        // Near maximum reach the front and back edges can overlap by several pixels.
        test.frame(name, image -> centeredWall(image, 25, false, color));
    }

    private static boolean retargetedWall(NativeImage image) {
        if (image.getWidth() != 1280 || image.getHeight() != 720) return false;
        // The three-column ghost rises above the original white wall. At crosshair height the
        // half-white strokes blend into wool, so measure both edges against sky above the wall.
        int rows = 0;
        for (int y = 190; y < 230; y++)
            if (skyEdge(image, 558, y, 1) && skyEdge(image, 721, y, -1)) rows++;
        return rows >= 20;
    }

    private static boolean skyEdge(NativeImage image, int center, int y, int inward) {
        int width = 0, skyRed = -1;
        for (int dx = -6; dx <= 6; dx++) {
            int pixel = PlaytestFrame.pixel(image, center + dx * inward, y);
            int red = pixel >> 16 & 255, blue = pixel & 255;
            // Legacy sky can be as bright as the stroke threshold. Measure the half-white
            // blend against the adjacent sky before counting the pink pixels over wool.
            if (width == 0 && blue - red >= 75) {
                skyRed = red;
                continue;
            }
            if (width == 0 && (skyRed < 0 || Math.abs(2 * red - skyRed - 255) > 12)) return false;
            if (red >= 175 && minimumChannel(pixel) >= 135) width++;
            else return width >= 2 && width <= 3 && red - blue >= 40;
        }
        return false;
    }

    private static boolean centeredWall(NativeImage image, int offset, boolean close, IntPredicate color) {
        if (image.getWidth() != 1280 || image.getHeight() != 720) return false;
        // Measure complete outline runs on both sides, away from the crosshair.
        int rows = 0;
        for (int y = 340; y < 380; y++) {
            int run = 0;
            boolean left = false, right = false;
            for (int x = 480; x < 800; x++) {
                if (color.test(PlaytestFrame.pixel(image, x, y))) {
                    run++;
                    continue;
                }
                int width = run;
                run = 0;
                if (width < 2 || width > (close ? 3 : 7)) continue;
                if (x >= 640 - offset && x - width <= 640 + offset) continue;
                // At close range each edge borders bright sky, translucent fill or white wool.
                if (close && (dark(PlaytestFrame.pixel(image, x - width - 1, y)) || dark(PlaytestFrame.pixel(image, x, y)))) return false;
                if (x < 640 - offset) left = true;
                else right = true;
            }
            if (left && right) rows++;
        }
        return rows >= 20;
    }

    private static boolean dark(int pixel) {
        return (pixel >> 16 & 255) < 32 && (pixel >> 8 & 255) < 32 && (pixel & 255) < 32;
    }

    static boolean purple(int pixel) {
        // Allow slight fog tint on Hammer purple (#AC72ED) at the reach limit.
        return Math.abs((pixel >> 16 & 255) - 0xac) <= 10 && Math.abs((pixel >> 8 & 255) - 0x72) <= 10
                && Math.abs((pixel & 255) - 0xed) <= 10;
    }

    private static boolean white(int pixel) {
        // Half-white edges pick up the red wool or sky behind them. Exclude unblended blue sky.
        int red = pixel >> 16 & 255, blue = pixel & 255;
        return minimumChannel(pixel) >= 128 && red >= 165 && blue - red <= 48;
    }

    private static boolean warning(NativeImage image, boolean removal) {
        // At 9.5 blocks, the obstacle sits left of center and the removed row above it.
        // Removal crosses are bright red (#ff3030), distinct from the shaded wool below them.
        int channel = removal ? 0x30 : 0x44;
        int matches = 0;
        for (int x = 480; x < (removal ? 800 : 590); x++)
            for (int y = removal ? 150 : 215; y < (removal ? 255 : 310); y++) {
                int pixel = PlaytestFrame.pixel(image, x, y);
                int r = pixel >> 16 & 255, g = pixel >> 8 & 255, b = pixel & 255;
                if (r >= 240 && Math.abs(g - channel) <= 18 && Math.abs(b - channel) <= 18) matches++;
            }
        return matches >= 10;
    }

    static void readFace(Minecraft mc, String id, int[] face) {
        var texture = Identifier.parse("minecraft:textures/block/" + id + ".png");
        try (var input = mc.getResourceManager().open(texture); var image = NativeImage.read(input)) {
            require(image.getWidth() == 16 && image.getHeight() == 16, "Expected 16×16 block face " + texture);
            for (int i = 0; i < face.length; i++) face[i] = PlaytestFrame.pixel(image, i % 16, i / 16);
        } catch (IOException e) {
            throw new AssertionError("Cannot read " + texture, e);
        }
    }

    private static boolean matchesEditedFace(NativeImage image, int[] face, boolean pinned) {
        if (!BrushPlaytest.subpage(image) || !BrushPlaytest.mint(image, 6, 56)) return false;
        // The first unpinned editor swatch displays all 16×16 texels at GUI scale two.
        for (int i = 0; i < face.length; i++) {
            int x = 2 * (7 + i % 16) + 1, y = 2 * (48 + i / 16) + 1;
            if (pinned && i % 16 >= 9 && i / 16 < 7) continue; // The sampled pin badge covers these texels.
            if ((PlaytestFrame.pixel(image, x, y) & 0xffffff) != (face[i] & 0xffffff)) return false;
        }
        return true;
    }
}
