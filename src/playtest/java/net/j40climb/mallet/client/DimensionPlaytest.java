package net.j40climb.mallet.client;

import static net.j40climb.mallet.client.MalletWheelInput.screen;
import static net.j40climb.mallet.client.BrushPlaytest.require;

import com.mojang.blaze3d.platform.InputConstants;
import java.util.List;
import net.j40climb.mallet.brush.BrushPreview;
import net.minecraft.client.gui.screens.TitleScreen;
import net.minecraft.network.chat.Component;
import java.util.Set;
import net.j40climb.mallet.DimensionProbe;
import net.j40climb.mallet.ToolItem;
import net.j40climb.mallet.ToolTarget;
import net.minecraft.client.KeyMapping;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;

/** Same player, pose, stack and target in two dimensions of the disposable world. */
final class DimensionPlaytest {
    private static final BlockPos TARGET = new BlockPos(7, 180, 7);
    private static final BlockPos WALL = TARGET.north();
    private final BrushPlaytest test;
    private long revision;
    private BrushPreview old;
    private static final long PRESET = 47923;
    private static final InputConstants.Key C = PlaytestInput.binding(InputConstants.KEY_C);

    DimensionPlaytest(BrushPlaytest test) {
        this.test = test;
    }

    void steps() {
        test.client("restore the HUD after the dropped-tool comparison", mc -> {
            PlaytestFrame.hideGui(mc, false);
            mc.options.fov().set(70);
            return true;
        });
        test.select(0);
        test.server("prepare identical Survival targets above the Nether roof and in the Overworld", p -> {
            for (var key : Set.of(Level.OVERWORLD, Level.NETHER)) {
                var level = level(p, key);
                level.getChunkAt(TARGET);
                level.setBlockAndUpdate(TARGET, PlaytestWorld.WHITE_WOOL.defaultBlockState());
                level.setBlockAndUpdate(TARGET.offset(0, -2, -6), Blocks.STONE.defaultBlockState());
            }
            teleport(p, Level.OVERWORLD);
            p.setGameMode(GameType.SURVIVAL);
            p.getInventory().clearContent();
            p.setItemInHand(InteractionHand.MAIN_HAND, tool("paintbrush"));
            p.setItemInHand(InteractionHand.OFF_HAND, new ItemStack(PlaytestWorld.RED_WOOL, 64));
            p.inventoryMenu.broadcastChanges();
            return true;
        });
        arrive(Level.OVERWORLD, "paintbrush", TARGET);
        // Only set the mode before the first lock. Repeating it after travel would clear a leaked selection.
        test.chooseSolidPaint();
        // Do not send an Apply, cancel or selection request in the Nether. Creating a session
        // there could hide a stale Overworld selection that reappears only on the return trip.
        openBrush();
        test.minimize();
        test.server("take the locked selection to the Nether without using the brush there", p -> {
            DimensionProbe.brushLocked(p, TARGET);
            teleport(p, Level.NETHER);
            DimensionProbe.brushCleared(p);
            return true;
        });
        arrive(Level.NETHER, "paintbrush", TARGET);
        test.server("return with the same brush to the same unpainted target", p -> {
            teleport(p, Level.OVERWORLD);
            DimensionProbe.brushCleared(p);
            return true;
        });
        arrive(Level.OVERWORLD, "paintbrush", TARGET);
        for (var destination : List.of(Level.NETHER, Level.OVERWORLD)) {
            openBrush();
            test.minimize();
            test.server("cross with a locked brush and reject its old Apply in " + destination, p -> {
                DimensionProbe.brushLocked(p, TARGET);
                long stale = destination == Level.NETHER ? revision : DimensionProbe.pendingBrush(p, revision);
                teleport(p, destination);
                DimensionProbe.refuseOldApply(p, stale);
                require(walls(p, 0, 0), "Travel changed the brush target or player stock");
                return true;
            });
            arrive(destination, "paintbrush", TARGET);
        }
        interruptedSelections();
        openBrush(true);
        test.client("refuse a delayed earlier revision without closing the new editor", mc -> {
            var fresh = ((BrushScreen) screen(mc)).preview();
            require(fresh.settings().mode().equals("paint") && fresh.settings().seed() == PRESET,
                    "Saved solid Paint preset lost on reconnect: " + fresh.settings());
            DimensionProbe.latePreview(mc.level, old, TARGET);
            require(((BrushScreen) screen(mc)).preview().equals(fresh), "Old reply displaced a newer preview");
            return true;
        });
        test.server("a stale cancel cannot release the newer selection", p -> {
            DimensionProbe.brushLocked(p, TARGET);
            DimensionProbe.delayedCancel(p, old.id());
            DimensionProbe.brushLocked(p, TARGET);
            return true;
        });
        test.client("the current revision remains visible after stale cancel", mc ->
                screen(mc) instanceof BrushScreen screen && screen.preview().id() == revision && BrushTerrain.current() != null);
        test.cancelPreview("cancel the fresh Overworld selection");
        test.client("release the brush selection", mc -> screen(mc) == null && BrushTerrain.current() == null);
        replaceWhileHoldingWheel();
        test.server("hold the same Mallet through the remaining crossings", p -> {
            p.setItemInHand(InteractionHand.MAIN_HAND, tool("mallet"));
            p.inventoryMenu.broadcastChanges();
            return true;
        });
        arrive(Level.OVERWORLD, "mallet", TARGET);
        test.server("prepare historical wall geometry", DimensionProbe::prepareHistoricalWallMode);
        crossWithDraft(Level.NETHER, 3);
        crossWithDraft(Level.OVERWORLD, 4);

        // The two real walls share a center and color. Each level must remember its own width and undo stack.
        use("build five columns in the Overworld");
        waitForWalls(5, 0);
        cross(Level.NETHER, TARGET);
        resize(3);
        use("build three columns at the same coordinates in the Nether");
        waitForWalls(5, 3);
        cross(Level.OVERWORLD, WALL);
        test.server("inspect the saved historical walls", DimensionProbe::prepareHistoricalWallEditMode);
        remembered(5);
        test.server("ignore a delayed Nether undo after returning to the Overworld", p -> {
            require(p.level().dimension() == Level.OVERWORLD && walls(p, 5, 3), "Missing walls before delayed undo");
            DimensionProbe.delayedNetherUndo(p);
            require(walls(p, 5, 3), "Wrong-dimension undo changed a wall or refunded wool");
            return true;
        });
        undoBoth();
        command("redo");
        waitForWalls(0, 3);
        cross(Level.OVERWORLD, TARGET);
        command("redo");
        waitForWalls(5, 3);
        undoBoth();
        cross(Level.OVERWORLD, TARGET);
        test.server("dimension travel complete with both histories undone and all 64 wool restored",
                p -> walls(p, 0, 0));
    }

    private void undoBoth() {
        command("undo");
        waitForWalls(0, 3);
        cross(Level.NETHER, WALL);
        remembered(3);
        command("undo");
        waitForWalls(0, 0);
    }

    private void interruptedSelections() {
        pendingStroke();
        test.server("leave a locked surface in the Overworld", p -> {
            teleport(p, Level.NETHER);
            return true;
        });
        arrive(Level.NETHER, "paintbrush", TARGET);
        test.server("return without using the brush", p -> {
            teleport(p, Level.OVERWORLD);
            return true;
        });
        arrive(Level.OVERWORLD, "paintbrush", TARGET);
        pendingStroke();
        test.server("replace the brush with another of the same tier in slot zero", p -> {
            var next = tool("paintbrush");
            DimensionProbe.preset(next, PRESET);
            p.setItemInHand(InteractionHand.MAIN_HAND, next);
            p.inventoryMenu.broadcastChanges();
            return true;
        });
        test.client("receive the replacement stack with a distinctive saved seed", mc ->
                DimensionProbe.saved(mc.player.getMainHandItem(), PRESET));
        pendingStroke();
        test.client("save and quit with a pending surface", mc -> {
            //? if >=26.1 {
            mc.disconnectFromWorld(Component.literal("Block & Brush reconnect"));
            //?} else {
            /*mc.level.disconnect();
            mc.disconnect();
            mc.setScreen(new TitleScreen());
            *///?}
            return true;
        });
        test.client("reopen the same disposable save", mc -> {
            if (!(screen(mc) instanceof TitleScreen) || PlaytestWorld.loading(mc) || mc.getSingleplayerServer() != null)
                return false;
            mc.createWorldOpenFlows().openWorld("studio", () -> {
                throw new AssertionError("Failed to reopen studio");
            });
            return true;
        });
        arrive(Level.OVERWORLD, "paintbrush", TARGET);
        test.server("reconnect preserved only the preset, original supports and all wool", p -> {
            require(DimensionProbe.saved(p.getMainHandItem(), PRESET) && walls(p, 0, 0),
                    "Reconnecting lost the preset or mutated the scene");
            return true;
        });
    }

    private void pendingStroke() {
        openBrush();
        test.client("remember the earlier server preview", mc -> {
            old = ((BrushScreen) screen(mc)).preview();
            return true;
        });
        test.minimize();
        test.client("render the locked surface before interruption", mc -> BrushClient.ready()
                && BrushClient.selection().id() == old.id() && BrushTerrain.current() != null);
        test.server("the pending stroke owns the target without spending wool", p -> {
            DimensionProbe.brushLocked(p, TARGET);
            return walls(p, 0, 0);
        });
    }

    private void replaceWhileHoldingWheel() {
        holdWheel();
        test.server("replace the held Paintbrush while C is down", p -> {
            p.setItemInHand(InteractionHand.MAIN_HAND, tool("paintbrush"));
            p.inventoryMenu.broadcastChanges();
            return true;
        });
        test.client("replacement dismisses the old wheel before releasing C", mc -> {
            if (screen(mc) != null || !ItemStack.matches(mc.player.getMainHandItem(),tool("paintbrush"))) return false;
            require(PlaytestInput.slot(mc.player) == 0 && mc.player.getXRot() == 0 && mc.player.getYRot() == 0,
                    "Replacement changed the hotbar or camera");
            KeyMapping.set(C, false);
            return true;
        });
        test.server("replacement did not act on either wall or spend stock", p -> walls(p, 0, 0));
        holdWheel();
        test.client("fresh hold and release operates the replacement brush", mc -> {
            KeyMapping.set(C, false);
            return PlaytestInput.release(screen(mc), InputConstants.KEY_C) && screen(mc) == null;
        });
    }

    private void holdWheel() {
        test.client("hold the wheel key on the brush", mc -> {
            require(screen(mc) == null, "Leaked old wheel");
            KeyMapping.set(C, true);
            KeyMapping.click(C);
            return true;
        });
        test.client("wait for the Block & Brush wheel", mc -> screen(mc) instanceof MalletWheelScreen);
    }

    private void openBrush() {
        openBrush(false);
    }

    private void openBrush(boolean loadSaved) {
        test.client("travel left no previous selection to edit or confirm", mc -> {
            require(BrushClient.selection() == null && !BrushClient.ready(), "Old stroke survived travel");
            return true;
        });
        test.openEditor();
        test.client("J samples fresh white Paint even with red stock and earlier previews", mc -> {
            var editor = (BrushScreen) screen(mc);
            var sampled = editor.preview();
            require(sampled.id() > revision && sampled.settings().mode().equals("paint")
                    && sampled.settings().paletteStrip().equals(List.of("minecraft:white_wool")) && editor.pinned(0)
                    && sampled.blocks().isEmpty(), "Fresh selection reused an earlier treatment: " + sampled);
            return true;
        });
        if (loadSaved) {
            test.click("open All saved with the single reconnected preset", 45, 193);
            test.click("explicitly load the saved red Paint treatment", 45, 233);
        } else {
            test.swatch("open the white Paint swatch after travel", 0);
            test.chooseSwatch("minecraft:red_wool");
        }
        test.client("receive a new one-block stroke with no carried revision", mc -> {
            if (!(screen(mc) instanceof BrushScreen editor)) return false;
            var preview = editor.preview();
            if (!preview.settings().paletteStrip().equals(List.of("minecraft:red_wool"))) return false;
            require(preview.id() > revision && preview.label().startsWith("Surface") && preview.blocks().size() == 1 && preview.message().isEmpty()
                            && BrushTerrain.current() != null && BrushTerrain.current().containsKey(TARGET.asLong()),
                    "Wrong brush selection after travel: " + preview);
            revision = preview.id();
            return true;
        });
    }

    private void crossWithDraft(ResourceKey<Level> destination, int width) {
        resize(width);
        test.server("travel to " + destination + " with a rendered wall and an unacknowledged refresh", p -> {
            DimensionProbe.pendingRefresh(p, TARGET, width);
            teleport(p, destination);
            DimensionProbe.malletCleared(p, TARGET);
            require(walls(p, 0, 0), "Travel placed a wall or spent wool");
            return true;
        });
        arrive(destination, "mallet", TARGET);
        wallPreview(5);
    }

    private void resize(int width) {
        wallPreview(5);
        ReachPlaytest.toggleAnchor(test, true);
        test.client("scroll to " + width + " columns", mc -> ReachPlaytest.scroll(mc, width - 5, 0));
        wallPreview(width);
    }

    private void wallPreview(int width) {
        test.client("render and acknowledge a " + width + "-column wall", mc -> {
            var view = WorkshopTarget.preview();
            if (view == null || !view.mode().equals("wall") || view.width() != width) return false;
            require(view.message().isEmpty() && view.footprint().size() == 4 * width && view.footprint().contains(WALL),
                    "Invalid wall draft " + view);
            return WorkshopTarget.previewReady();
        });
    }

    private void remembered(int width) {
        test.client("Edit remembers exactly " + width + " columns in this dimension", mc -> {
            var view = WorkshopTarget.preview();
            if (view == null || !view.mode().equals("edit")) return false;
            require(view.shape().equals("wall") && view.width() == width && view.footprint().size() == 4 * width,
                    "Mixed structure records: " + view);
            return true;
        });
    }

    private void use(String name) {
        test.client(name, mc -> {
            KeyMapping.click(mc.options.keyUse.getDefaultKey());
            return true;
        });
    }

    private void command(String action) {
        test.client("send Mallet wheel action " + action, mc -> {
            MalletWheelInput.send(mc, "mallet " + action);
            return true;
        });
        test.feedback(action + " · OK");
    }

    private void cross(ResourceKey<Level> destination, BlockPos aim) {
        test.server("transfer to " + destination, p -> {
            teleport(p, destination);
            return true;
        });
        arrive(destination, "mallet", aim);
    }

    private void arrive(ResourceKey<Level> destination, String held, BlockPos aim) {
        test.client("settle the same camera and " + held + " in " + destination, mc -> {
            if (mc.level == null || mc.level.dimension() != destination || mc.player == null || screen(mc) != null
                    || !mc.player.getMainHandItem().is(tool(held).getItem())) return false;
            var hit = ToolTarget.pick(mc.player);
            if (hit == null || hit.getDirection() != Direction.NORTH || !hit.getBlockPos().equals(aim)) return false;
            require(BrushTerrain.current() == null && PlaytestInput.slot(mc.player) == 0,
                    "Carried the previous brush terrain or switched slots");
            require(!WorkshopTarget.adjusting(), "Carried a Mallet anchor into " + destination);
            return true;
        });
        test.server("confirm player and chunks loaded in " + destination, p ->
                p.level().dimension() == destination && PlaytestWorld.loaded(p));
    }

    private static void teleport(ServerPlayer p, ResourceKey<Level> destination) {
        var to = level(p, destination);
        to.getChunkAt(TARGET);
        require(PlaytestWorld.teleport(p, to, 7.5, 179, 1.5, 0) && p.level() == to,
                "Failed transfer to " + destination);
    }

    private static ServerLevel level(ServerPlayer p, ResourceKey<Level> dimension) {
        return p.level().getServer().getLevel(dimension);
    }

    private static ItemStack tool(String name) {
        var id = Identifier.fromNamespaceAndPath(ToolItem.MOD_ID, name);
        return new ItemStack(BuiltInRegistries.ITEM.getOptional(id).orElseThrow());
    }

    private void waitForWalls(int overworld, int nether) {
        test.server("check independent wall widths Overworld " + overworld + ", Nether " + nether,
                p -> walls(p, overworld, nether));
    }

    private static boolean walls(ServerPlayer p, int overworld, int nether) {
        for (var key : Set.of(Level.OVERWORLD, Level.NETHER)) {
            var world = level(p, key);
            int width = key == Level.OVERWORLD ? overworld : nether;
            require(world.getBlockState(TARGET).is(PlaytestWorld.WHITE_WOOL), "Travel painted the support in " + key);
            for (int x = -2; x <= 2; x++) for (int y = 0; y < 4; y++) {
                var expected = Math.abs(x) * 2 < width ? PlaytestWorld.RED_WOOL : Blocks.AIR;
                if (!world.getBlockState(WALL.offset(x, y, 0)).is(expected)) return false;
            }
        }
        require(p.getInventory().countItem(PlaytestWorld.RED_WOOL.asItem()) == 64 - 4 * (overworld + nether)
                        && p.getInventory().countItem(PlaytestWorld.WHITE_WOOL.asItem()) == 0,
                "Wrong Survival material balance after travel");
        return true;
    }
}
