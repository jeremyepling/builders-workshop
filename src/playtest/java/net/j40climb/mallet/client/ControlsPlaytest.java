package net.j40climb.mallet.client;

import static net.j40climb.mallet.client.MalletWheelInput.screen;
import static net.j40climb.mallet.client.BrushPlaytest.AIM;
import static net.j40climb.mallet.client.BrushPlaytest.require;

import com.mojang.blaze3d.platform.InputConstants;
import com.mojang.blaze3d.platform.NativeImage;
import java.util.List;
import java.util.Map;
import java.util.Set;
import net.j40climb.mallet.brush.BrushColor;
import net.j40climb.mallet.brush.BrushPreview;
import net.j40climb.mallet.brush.PaletteBuilder;
import net.j40climb.mallet.edit.Plan.Point;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.components.Button;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;

/** In-game events on the original Survival wall, before any selection or history exists. */
final class ControlsPlaytest {
    // Four disconnected front faces let the automatic selector produce four independent undo entries.
    private static final List<BlockPos> STROKES = List.of(AIM.north().west(), AIM.north().east(),
            AIM.north().west().above(2), AIM.north().east().above(2));
    private final BrushPlaytest test;
    private long shortRevision;
    private BrushPreview beforePatchWheel;

    ControlsPlaytest(BrushPlaytest test) {
        this.test = test;
    }

    void steps() {
        test.client("find the whole unselected wall within vanilla reach", mc ->
                aimed(mc, AIM) && wholeWall());
        test.frame("controls-brush-near", ControlsPlaytest::nearOutline);
        // Never poll for the outline to come back after a move. Check the very next tick.
        for (int dx : new int[]{1, 0, -1, 0}) {
            aim(AIM.east(dx));
            test.client("keep the surface while crossing column " + dx, mc -> {
                require(aimed(mc, AIM.east(dx)) && wholeWall(), "Brush outline blinked or shrank on the same face");
                return true;
            });
            if (dx == 1) test.frame("controls-brush-neighbor", ControlsPlaytest::nearOutline);
        }

        //? if fabric && <26.1 {
        /*test.client("rebinding the wheel leaves C to Save Toolbar", mc -> {
            var wheel = net.j40climb.mallet.client.camera.ArchitectsCamera.wheel();
            wheel.setKey(PlaytestInput.binding(InputConstants.KEY_G));
            KeyMapping.resetMapping();
            key(mc, InputConstants.KEY_C, 0, InputConstants.PRESS);
            require(mc.options.keySaveHotbarActivator.isDown() && !wheel.isDown(), "Wheel ignored remap");
            key(mc, InputConstants.KEY_C, 0, InputConstants.RELEASE);
            wheel.setKey(wheel.getDefaultKey());
            KeyMapping.resetMapping();
            return true;
        });
        *///?}
        hover("paint");
        checkWedges("Paintbrush", List.of("paint", "texture", "sample"));
        checkHistoryButtons("Paintbrush");
        test.frame("controls-brush-wheel", image -> image.getWidth() == 1280);
        release("choose Paint without clicking");
        test.feedback("paintbrush · paint");
        selectBox();
        selectSurfaces();
        confirmPair();
        for (int i = 0; i < STROKES.size(); i++) paint(i);

        hover("sample");
        test.client("return to the center before release", mc -> {
            move(mc, screen(mc).width / 2, screen(mc).height / 2);
            return true;
        });
        release("cancel in the center");
        unchanged("center release kept four edits", 4);

        hover("sample");
        test.client("replace the brush and release before a tick can dismiss the wheel", mc -> {
            // A client-side replacement with identical components isolates stack identity.
            var original = mc.player.getMainHandItem();
            mc.player.setItemInHand(InteractionHand.MAIN_HAND, original.copy());
            require(mc.player.getMainHandItem() != original && PlaytestInput.slot(mc.player) == 0
                    && button(mc, "sample").isHovered(), "Lost the pending Sample before the swap");
            return releaseC(mc);
        });
        unchanged("stale release kept all painted cells and their costs", 4);
        test.client("neither cancelled release sampled a block", mc -> {
            require(screen(mc) == null && BrushClient.selection() == null, "Cancelled wheel sampled a block");
            return true;
        });
        shortcut("Ctrl-Z with brush", InputConstants.KEY_Z, InputConstants.MOD_CONTROL, 3);
        shortcut("U with brush", InputConstants.KEY_U, 0, 2);

        test.select(8);
        //? if fabric && <26.1 {
        /*test.client("empty-handed C still reaches Save Toolbar", mc -> {
            key(mc, InputConstants.KEY_C, 0, InputConstants.PRESS);
            require(mc.options.keySaveHotbarActivator.isDown(), "Block & Brush stole Save Toolbar without a tool");
            key(mc, InputConstants.KEY_C, 0, InputConstants.RELEASE);
            return true;
        });
        *///?}
        test.client("press both shortcuts empty-handed", mc -> {
            require(mc.player.getMainHandItem().isEmpty(), "Expected an empty hand");
            for (int key : new int[]{InputConstants.KEY_U, InputConstants.KEY_Z}) {
                int mods = key == InputConstants.KEY_Z ? InputConstants.MOD_CONTROL : 0;
                key(mc, key, mods, InputConstants.PRESS);
                key(mc, key, mods, InputConstants.RELEASE);
            }
            return true;
        });
        unchanged("empty hand cannot undo", 2);
        equip("mallet");
        shortcut("Ctrl-Z with Mallet", InputConstants.KEY_Z, InputConstants.MOD_CONTROL, 1);

        hover("undo");
        checkWedges("Mallet", List.of("line", "circle", "extrude", "roof", "break", "move"));
        checkHistoryButtons("Mallet");
        test.client("verify the Mallet wheel shows Outline", mc -> {
            require(button(mc, "line").getMessage().getString().equals("Outline"), "Missing Outline label");
            return true;
        });
        test.frame("controls-mallet-wheel", image -> image.getWidth() == 1280);
        test.client("click Undo then hover Redo before releasing C", mc -> {
            require(PlaytestInput.clickHovered(mc), "Ignored explicit Undo click");
            pointAt(mc, "redo");
            return true;
        });
        test.server("click acted before release", p -> ledger(p, 0));
        test.feedback("undo · OK");
        test.client("render hovered Redo before releasing C", mc -> button(mc, "redo").isHovered());
        release("consume release after an explicit click");
        unchanged("release after click did not redo", 0);

        flingHistory("redo", 50, 1);
        flingHistory("undo", -50, 0);
        test.client("request Undo with empty history", mc -> {
            MalletWheelInput.send(mc, "mallet undo");
            return true;
        });
        test.feedback("undo · Nothing to undo");

        equip("sculptors_chisel");
        holdWheel("Sculptor's Chisel");
        checkWedges("Sculptor's Chisel", List.of("branch", "form", "foliage", "trail"));
        checkHistoryButtons("Sculptor's Chisel");
        test.client("center the pointer on the Chisel wheel", mc -> {
            move(mc, screen(mc).width / 2, screen(mc).height / 2);
            return true;
        });
        release("close the Chisel wheel without changing history");
        unchanged("Chisel center release kept the four refunds", 0);

        test.select(0);
        test.server("return the temporary tool and restore the original hotbar", p -> {
            require(ledger(p, 0), "Undo did not restore the four wool samples");
            for (var pos : STROKES) p.level().removeBlock(pos, false);
            p.getInventory().setItem(8, ItemStack.EMPTY);
            p.inventoryMenu.broadcastChanges();
            return true;
        });
        aim(AIM);
        hover("paint");
        release("return to Paint");
        test.feedback("paintbrush · paint");
        test.client("face the restored wall before opening J", mc -> aimed(mc, AIM) && wholeWall());
        new SidebarMovement().steps();
        test.client("Block & Brush controls complete", mc -> aimed(mc, AIM) && wholeWall());
    }

    /** Drive KeyboardHandler with the editor open. The world-only key helper rejects screens. */
    private final class SidebarMovement {
        private BrushScreen sidebar;
        private BrushPreview draft;
        private double startX, startY, startZ;

        void steps() {
            test.openFreshRedPaintPreview();
            test.client("rebind strafe right to G and walk toward the preview with W", mc -> {
                // The outline pass only acknowledges world clicks after the editor closes.
                if (!mc.player.onGround()) return false;
                sidebar = (BrushScreen) screen(mc);
                draft = sidebar.preview();
                intact(mc, true);
                startX = mc.player.getX();
                startY = mc.player.getY();
                startZ = mc.player.getZ();
                require(mc.options.keyRight.isDefault(), "Expected default controls in Brush Studio");
                mc.options.keyRight.setKey(PlaytestInput.binding(InputConstants.KEY_G));
                KeyMapping.resetMapping();
                PlaytestInput.key(mc, InputConstants.KEY_W, 0, InputConstants.PRESS);
                return true;
            });
            test.client("walk while J retains every preview cell, then release W", mc -> {
                intact(mc, true);
                if (mc.player.getZ() < startZ + .35) return false;
                PlaytestInput.key(mc, InputConstants.KEY_W, 0, InputConstants.RELEASE);
                return true;
            });
            stopped(true);
            test.server("the server saw the player approach the unpainted wall", p -> {
                require(BrushPlaytest.state(p, false), "Walking spent materials or painted the wall");
                return p.getZ() > startZ + .25;
            });
            test.client("jump with Space in the same sidebar", mc -> {
                intact(mc, true);
                PlaytestInput.key(mc, InputConstants.KEY_SPACE, 0, InputConstants.PRESS);
                return true;
            });
            test.client("leave the floor without comparing or applying", mc -> {
                intact(mc, true);
                if (mc.player.getY() < startY + .3) return false;
                PlaytestInput.key(mc, InputConstants.KEY_SPACE, 0, InputConstants.RELEASE);
                return true;
            });
            test.client("land and sneak with Shift in J", mc -> {
                intact(mc, true);
                if (!mc.player.onGround()) return false;
                require(!mc.options.keyJump.isDown(), "Space still held after release");
                PlaytestInput.key(mc, InputConstants.KEY_LSHIFT, 0, InputConstants.PRESS);
                return true;
            });
            test.client("release Shift once the player crouches", mc -> {
                intact(mc, true);
                if (!mc.player.isCrouching()) return false;
                PlaytestInput.key(mc, InputConstants.KEY_LSHIFT, 0, InputConstants.RELEASE);
                return true;
            });
            test.client("stand up and strafe with the rebound G key", mc -> {
                intact(mc, true);
                if (mc.player.isCrouching()) return false;
                require(!mc.options.keyShift.isDown(), "Shift still held after release");
                require(Math.abs(mc.player.getX() - startX) < .01, "Player already moved sideways before G");
                PlaytestInput.key(mc, InputConstants.KEY_G, 0, InputConstants.PRESS);
                return true;
            });
            test.client("close J while still moving right", mc -> {
                intact(mc, true);
                // Facing south, right is negative X. Do not release G or rebind until motion stops.
                if (mc.player.getX() > startX - .35) return false;
                require(PlaytestInput.press(sidebar, InputConstants.KEY_ESCAPE), "Escape ignored during movement");
                intact(mc, false);
                require(!mc.options.keyRight.isDown(), "Closing J left strafe held before key release");
                return true;
            });
            stopped(false);
            test.client("release G in the world and restore the original binding", mc -> {
                key(mc, InputConstants.KEY_G, 0, InputConstants.RELEASE);
                mc.options.keyRight.setKey(mc.options.keyRight.getDefaultKey());
                KeyMapping.resetMapping();
                return true;
            });
            test.cancelSelection("cancel the unchanged moving preview");
            test.server("verify the strafe and supplies before restoring the studio viewpoint", p -> {
                require(p.getX() < startX - .25 && BrushPlaytest.state(p, false),
                        "Server missed the strafe or the preview changed the wall or inventory");
                return PlaytestWorld.teleport(p, PlaytestWorld.level(p), startX, startY, startZ, 0);
            });
            test.client("restore the original position before continuing", mc ->
                    mc.player.distanceToSqr(startX, startY, startZ) < .0001);
        }

        private void intact(Minecraft mc, boolean open) {
            require(screen(mc) == (open ? sidebar : null) && draft.equals(BrushClient.selection())
                    && (!open || draft.equals(sidebar.preview())), "Movement closed or revised the Paintbrush preview");
            var terrain = BrushTerrain.current();
            require(terrain != null && terrain.size() == 20, "Movement hid the wall preview");
            for (var pos : BrushPlaytest.positions())
                require(PlaytestWorld.RED_WOOL.defaultBlockState() == terrain.get(pos.asLong()),
                        "Movement displaced the preview at " + pos);
        }

        private void stopped(boolean open) {
            int[] ticks = {0};
            test.client(open ? "stop walking after releasing W inside J" : "stay stopped before releasing G outside J", mc -> {
                intact(mc, open);
                require(!mc.options.keyUp.isDown() && !mc.options.keyRight.isDown(), "Movement binding stayed down");
                // Let vanilla ground friction dissipate the previous movement, then check several ticks.
                if (++ticks[0] < 10) return false;
                require(mc.player.getZ() < startZ + 2 && mc.player.getX() > startX - 2
                        && mc.player.getDeltaMovement().horizontalDistanceSqr() < .0001,
                        "Player kept moving or reached the edge of the test area");
                return ticks[0] >= 14;
            });
        }
    }

    private void selectBox() {
        test.client("switch from Surface to Box with Pick Block", mc -> {
            if (!aimed(mc, AIM) || !WorkshopTarget.canSwitchSelection()) return false;
            require(!WorkshopTarget.boxSelection(), "Expected Surface before Pick Block");
            KeyMapping.click(mc.options.keyPickItem.getDefaultKey());
            return true;
        });
        test.client("receive Box on the same brush", mc -> WorkshopTarget.boxSelection() && PlaytestInput.slot(mc.player) == 0);
        attack(AIM);
        test.client("press Pick Block again after the first Box corner", mc -> {
            if (!AIM.equals(BrushClient.boxStart())) return false;
            KeyMapping.click(mc.options.keyPickItem.getDefaultKey());
            return true;
        });
        test.client("keep the first corner and brush through Pick Block", mc -> {
            require(WorkshopTarget.boxSelection() && AIM.equals(BrushClient.boxStart())
                    && BrushClient.selection() == null && PlaytestInput.slot(mc.player) == 0,
                    "Pick Block interrupted the first corner");
            return true;
        });
        aim(AIM.east());
        attack(AIM.east());
        test.client("select just two adjacent wool blocks", mc -> {
            var preview = BrushClient.selection();
            if (preview == null) return false;
            require(BrushClient.boxStart() == null && WorkshopTarget.selectedCount() == 2
                    && preview.label().equals("Box · 2 blocks"), "Wrong Box selection " + preview);
            return key(mc, InputConstants.KEY_ESCAPE, 0, InputConstants.PRESS);
        });
        test.client("release Escape after cancelling Box", mc -> key(mc, InputConstants.KEY_ESCAPE, 0, InputConstants.RELEASE));
        test.client("switch the idle brush back to Surface with Backtick", mc -> {
            if (!WorkshopTarget.canSwitchSelection()) return false;
            require(WorkshopTarget.boxSelection(), "Escape changed the selection mode");
            KeyMapping.click(PlaytestInput.binding(InputConstants.KEY_GRAVE));
            return true;
        });
        aim(AIM);
        test.client("restore the unselected Surface outline", mc -> aimed(mc, AIM) && !WorkshopTarget.boxSelection()
                && BrushClient.selection() == null && WorkshopTarget.selectedCount() == 0 && wholeWall());
        test.server("Box left the wall and stock intact", p -> BrushPlaytest.state(p, false));
    }

    private void selectSurfaces() {
        var blue = AIM.offset(-3, 0, -2);
        test.server("add a separate blue wool column within mining reach", p -> {
            for (var pos : List.of(blue, blue.above())) {
                require(p.level().isEmptyBlock(pos), "Expected empty space at " + pos);
                p.level().setBlockAndUpdate(pos, PlaytestWorld.BLUE_WOOL.defaultBlockState());
            }
            return true;
        });
        test.client("hold Attack on the white wall", mc -> {
            if (!aimed(mc, AIM) || !mc.level.getBlockState(blue).is(PlaytestWorld.BLUE_WOOL)) return false;
            mc.options.keyAttack.setDown(true);
            KeyMapping.click(mc.options.keyAttack.getDefaultKey());
            return true;
        });
        test.client("sample the white wall even with red in the offhand", mc -> {
            var preview = BrushClient.selection();
            if (preview == null) return false;
            require(screen(mc) == null && preview.label().endsWith("20 blocks")
                    && preview.settings().mode().equals("paint")
                    && preview.settings().mix().equals(List.of("minecraft:white_wool"))
                    && preview.blocks().isEmpty() && !BrushClient.ready(), "Wrong first sample " + preview);
            return true;
        });
        int[] held = {0};
        test.client("one held click cannot mine wool or toggle the wall repeatedly", mc -> {
            require(aimed(mc, AIM) && !mc.gameMode.isDestroying() && BrushClient.selection() != null,
                    "Attack leaked into mining or deselected the wall");
            if (++held[0] < 25) return false;
            mc.options.keyAttack.setDown(false);
            return true;
        });
        test.openEditor();
        chooseStockedRed();
        test.client("receive the payable red wall", mc ->
                BrushClient.selection().settings().mix().equals(List.of("minecraft:red_wool"))
                        && BrushPlaytest.preview(mc));
        test.minimize();
        test.client("turn toward the blue column with a finished red preview", mc -> {
            if (!BrushClient.ready()) return false;
            mc.player.setYRot((float) Math.toDegrees(Math.atan2(3, 2)));
            return true;
        });
        test.client("add blue and press Use before the server can reply", mc -> {
            if (!aimed(mc, blue)) return false;
            require(BrushClient.ready(), "The original wall was never ready to confirm");
            // Exercise both injected Minecraft handlers before the next network tick.
            try {
                var attack = Minecraft.class.getDeclaredMethod("startAttack");
                attack.setAccessible(true);
                attack.invoke(mc);
                require(!BrushClient.ready(), "Adding blue left the previous stroke armed");
                startUse(mc);
            } catch (ReflectiveOperationException e) {
                throw new AssertionError("Cannot drive Minecraft attack", e);
            }
            return true;
        });
        selected(22);
        test.client("inspect both surfaces and the shortage in-world", mc -> {
            var preview = BrushClient.selection();
            require(!BrushClient.ready() && !preview.message().isBlank()
                    && preview.costs().equals(Map.of("minecraft:red_wool", 22, "minecraft:white_wool", -20,
                            "minecraft:blue_wool", -2)), "Wrong merged preview " + preview);
            shortRevision = preview.id();
            KeyMapping.click(mc.options.keyUse.getDefaultKey());
            return true;
        });
        int[] waiting = {0};
        test.server("neither early Use nor an unpaid preview applied the earlier stroke", p -> {
            require(BrushPlaytest.state(p, false), "Unexpected paint or stock change");
            return ++waiting[0] >= 4;
        });
        test.client("an unpaid Use retained the exact draft", mc -> {
            require(screen(mc) == null && BrushClient.selection() != null && BrushClient.selection().id() == shortRevision
                    && !BrushClient.ready(), "Use replaced or discarded the unpaid draft");
            return true;
        });
        toggle(blue, 20);
        test.client("recover the payable wall while aiming at the deselected blue column", mc ->
                aimed(mc, blue) && BrushClient.ready());
        sample("minecraft:blue_wool");
        test.openEditor();
        test.client("fill the five-color target with distinct available Blue Wool matches", mc -> {
            var editor = (BrushScreen) screen(mc);
            var shown = editor.preview();
            var mix = shown.settings().mix();
            String anchor = "minecraft:blue_wool";
            var faces = new SwatchFace(shown, BrushClient.preferences().transparent());
            var expected = PaletteBuilder.blend(anchor, Map.of(), Set.of(), false,
                    BrushColor.MAIN.forPalette(faces, anchor)).roll(5, 0);
            require(!shown.creative() && editor.paletteSize() == 5 && mix.equals(expected)
                    && mix.stream().distinct().count() == mix.size() && mix.getFirst().equals(anchor) && editor.pinned(0)
                    && mix.contains("minecraft:blue_concrete") && mix.contains("minecraft:lapis_block"),
                    "Unexpected Blue Wool palette " + mix + ", expected " + expected);
            for (int i = 1; i < mix.size(); i++) require(!editor.pinned(i), "Sample unexpectedly pinned slot " + i);
            return true;
        });
        test.pattern("patches");
        test.client("receive Patches on the twenty selected cells", mc ->
                BrushClient.selection().settings().pattern().equals("patches")
                        && BrushClient.selection().label().endsWith("20 blocks"));
        test.minimize();
        test.client("middle-click on the selected Patches wall", mc -> {
            if (BrushClient.busySelecting()) return false;
            beforePatchWheel = BrushClient.selection();
            KeyMapping.click(mc.options.keyPickItem.getDefaultKey());
            return true;
        });
        test.client("scroll with Patches selected", mc -> ReachPlaytest.scroll(mc, 1, 0));
        int[] wheelTicks = {0};
        test.client("middle-click and scroll leave the sampled Patches preview intact", mc -> {
            require(screen(mc) == null && beforePatchWheel.equals(BrushClient.selection())
                    && PlaytestInput.slot(mc.player) == 0, "In-world wheel changed Patches");
            return ++wheelTicks[0] >= 4;
        });
        test.client("double-tap C to return to Paint", mc -> {
            var c = PlaytestInput.binding(InputConstants.KEY_C);
            KeyMapping.click(c);
            KeyMapping.click(c);
            return true;
        });
        test.feedback("paintbrush · paint");
        selected(20);
        hover("texture");
        release("restore Texture settings on the same wall");
        test.feedback("paintbrush · texture");
        test.client("Texture retained the same sampled blue Patches draft after switching modes", mc -> {
            var settings = BrushClient.selection().settings();
            require(settings.mode().equals("texture") && settings.pattern().equals("patches")
                    && settings.equals(beforePatchWheel.settings())
                    && settings.mix().getFirst().equals("minecraft:blue_wool"), "Lost the Texture mix " + settings);
            return true;
        });
        hover("paint");
        release("restore solid red Paint");
        test.feedback("paintbrush · paint");
        selected(20);
        test.noAdjustments("Solid", 20);
        test.openPreview();
        test.minimize();
        test.client("Escape in the world drops the selection", mc -> key(mc, InputConstants.KEY_ESCAPE, 0, InputConstants.PRESS));
        test.client("release Escape", mc -> key(mc, InputConstants.KEY_ESCAPE, 0, InputConstants.RELEASE));
        selected(0);
        aim(AIM);
        test.client("return to the unselected wall", mc -> aimed(mc, AIM) && BrushClient.selection() == null);
        test.client("Use with no selection starts a preview", mc -> {
            KeyMapping.click(mc.options.keyUse.getDefaultKey());
            return true;
        });
        paintSampleRed(20);
        selected(20);
        restartAfterEscape();
        toggle(AIM, 0);
        test.server("selection and sampling left both surfaces and stock intact", p -> {
            require(BrushPlaytest.state(p, false), "Changed the wall or its cost before confirmation");
            for (var pos : List.of(blue, blue.above())) {
                require(p.level().getBlockState(pos).is(PlaytestWorld.BLUE_WOOL), "Changed the sample at " + pos);
                p.level().removeBlock(pos, false);
            }
            return true;
        });
    }

    private static void startUse(Minecraft mc) {
        try {
            var use = Minecraft.class.getDeclaredMethod("startUseItem");
            use.setAccessible(true);
            use.invoke(mc);
        } catch (ReflectiveOperationException e) {
            throw new AssertionError("Cannot drive Minecraft Use", e);
        }
    }

    private void restartAfterEscape() {
        long[] cancelled = {0};
        test.client("press Escape and Use the same brush before the cancel reply", mc -> {
            var held = mc.player.getMainHandItem();
            require(aimed(mc, AIM) && PlaytestInput.slot(mc.player) == 0 && BrushClient.ready()
                    && BrushClient.selection().settings().mix().equals(List.of("minecraft:red_wool")), "Expected the payable red wall before Escape");
            cancelled[0] = BrushClient.selection().id();
            key(mc, InputConstants.KEY_ESCAPE, 0, InputConstants.PRESS);
            key(mc, InputConstants.KEY_ESCAPE, 0, InputConstants.RELEASE);
            require(aimed(mc, AIM) && mc.player.getMainHandItem() == held && PlaytestInput.slot(mc.player) == 0
                    && BrushClient.selection() == null && BrushTerrain.current() == null && !BrushClient.ready(),
                    "Escape left the original preview armed or changed the setup");
            // A queued key could be handled after the cancel reply, hiding the lost first press.
            startUse(mc);
            return true;
        });
        test.client("one immediate Use requests a newer preview of the same wall", mc -> {
            var preview = BrushClient.selection();
            require(aimed(mc, AIM) && (preview != null || BrushClient.busySelecting()),
                    "The cancel reply swallowed the first Use after Escape");
            if (preview == null) return false;
            require(preview.id() > cancelled[0] && preview.settings().mix().equals(List.of("minecraft:white_wool"))
                    && preview.blocks().isEmpty(), "Restored the cancelled stroke " + preview);
            return true;
        });
        whiteSample(20);
        test.server("Escape and immediate Use only previewed the wall", p -> {
            require(BrushPlaytest.state(p, false), "The restarted preview changed wool or stock");
            return true;
        });
    }

    void sample(String color) {
        hover("sample");
        release("sample the aimed " + color);
        test.client("sample " + color + " without opening an editor", mc -> {
            require(screen(mc) == null, "Sample opened the editor");
            var preview = BrushClient.selection();
            return preview != null && !preview.open() && preview.settings().mode().equals("texture")
                    && preview.settings().mix().getFirst().equals(color);
        });
    }

    private void attack(BlockPos pos) {
        test.client("left-click " + pos, mc -> {
            if (!aimed(mc, pos)) return false;
            KeyMapping.click(mc.options.keyAttack.getDefaultKey());
            return true;
        });
    }

    private void toggle(BlockPos pos, int expected) {
        attack(pos);
        selected(expected);
    }

    private void selected(int count) {
        test.client("preview " + count + " blocks without opening the sidebar", mc -> {
            require(screen(mc) == null, "Unexpected editor");
            var selection = BrushClient.selection();
            if (count == 0) return selection == null && BrushTerrain.current() == null;
            if (selection == null || !selection.label().endsWith(count + " blocks")
                    || !selection.settings().mode().equals("paint")) return false;
            var terrain = BrushTerrain.current();
            require(terrain != null && terrain.size() == count && terrain.values().stream().allMatch(s -> s.is(PlaytestWorld.RED_WOOL))
                    && !WorkshopTarget.lines().isEmpty(), "Expected a red preview and outline for " + count);
            return count > 20 || BrushClient.ready();
        });
    }

    private void chooseStockedRed() {
        test.swatch("edit the Paint swatch even when refunded white is in stock", 0);
        test.chooseSwatch("minecraft:red_wool");
    }

    private void whiteSample(int count) {
        test.client("sample " + count + " fresh white cells with no pending payment", mc -> {
            var preview = BrushClient.selection();
            if (preview == null || BrushClient.busySelecting()) return false;
            require(screen(mc) == null && preview.label().endsWith(count + " blocks")
                    && preview.settings().mode().equals("paint") && preview.settings().mix().equals(List.of("minecraft:white_wool"))
                    && preview.blocks().isEmpty() && !BrushClient.ready(), "Expected a fresh white sample " + preview);
            return true;
        });
    }

    void paintSampleRed(int count) {
        whiteSample(count);
        test.openEditor();
        chooseStockedRed();
        test.client("receive red for the new selection", mc -> BrushClient.selection().blocks().size() == count
                && BrushClient.selection().settings().mix().equals(List.of("minecraft:red_wool")));
        test.minimize();
    }

    private void confirmPair() {
        test.server("prepare four isolated white faces and stock three blue wool", p -> {
            for (var pos : STROKES) {
                require(p.level().isEmptyBlock(pos), "Expected space in front of the wall at " + pos);
                p.level().setBlockAndUpdate(pos, PlaytestWorld.WHITE_WOOL.defaultBlockState());
            }
            require(p.getInventory().getItem(9).isEmpty(), "Expected an empty inventory slot");
            p.getInventory().setItem(9, new ItemStack(PlaytestWorld.BLUE_WOOL, 3));
            p.inventoryMenu.broadcastChanges();
            return true;
        });
        for (int i = 0; i < 2; i++) {
            aim(STROKES.get(i));
            attack(STROKES.get(i));
            if (i == 0) paintSampleRed(1);
            selected(i + 1);
        }
        test.openEditor();
        test.client("start with two red blocks", mc -> screen(mc) instanceof BrushScreen editor
                && editor.preview().blocks().size() == 2
                && editor.preview().blocks().values().stream().allMatch("minecraft:red_wool"::equals));
        test.swatch("open the red swatch", 0);
        test.chooseSwatch("minecraft:blue_wool");
        test.client("receive a payable blue pair", mc -> screen(mc) instanceof BrushScreen editor
                && editor.preview().costs().equals(Map.of("minecraft:blue_wool", 2, "minecraft:white_wool", -2)));
        test.minimize();
        var third = STROKES.get(2);
        aim(third);
        // No reselection, editor refresh or restocking until the post-Undo ledger has passed.
        test.server("turn the server camera to an unselected third block", p ->
                p.pick(4.5, 1, false) instanceof BlockHitResult hit && hit.getBlockPos().equals(third));
        int[] ticks = {0};
        test.server("Escape alone keeps both blue cells pending and the original stock intact", p -> {
            require(pairLedger(p, false), "Escape committed paint or spent stock before Use");
            return ++ticks[0] >= 4;
        });
        test.client("confirm the original pair while aiming at a third block", mc -> {
            var terrain = BrushTerrain.current();
            require(aimed(mc, third) && BrushClient.ready() && terrain != null && terrain.size() == 2
                    && terrain.containsKey(STROKES.get(0).asLong()) && terrain.containsKey(STROKES.get(1).asLong())
                    && terrain.values().stream().allMatch(state -> state.is(PlaytestWorld.BLUE_WOOL)), "Lost the blue pair");
            mc.options.keyUse.setDown(true);
            KeyMapping.click(mc.options.keyUse.getDefaultKey());
            return true;
        });
        test.server("only the original pair turned blue and refunded two white wool", p -> pairLedger(p, true));
        int[] held = {0};
        test.client("holding Use cannot reopen the sidebar or repeat the stroke", mc -> {
            require(screen(mc) == null, "Use reopened the sidebar");
            if (++held[0] < 8 || BrushClient.selection() != null) return false;
            mc.options.keyUse.setDown(false);
            return key(mc, InputConstants.KEY_U, 0, InputConstants.PRESS);
        });
        test.client("release Undo", mc -> key(mc, InputConstants.KEY_U, 0, InputConstants.RELEASE));
        test.feedback("undo · OK");
        test.server("one Undo restores the full wall and both colors", p -> {
            require(pairLedger(p, false), "Undo lost or duplicated the blue pair");
            require(p.getInventory().getItem(9).getCount() == 3 && p.getInventory().getItem(9).is(PlaytestWorld.BLUE_WOOL.asItem()),
                    "Expected blue back in its original stack");
            p.getInventory().setItem(9, ItemStack.EMPTY);
            p.inventoryMenu.broadcastChanges();
            return true;
        });
    }

    private static boolean pairLedger(ServerPlayer player, boolean applied) {
        for (var pos : BrushPlaytest.positions()) if (!player.level().getBlockState(pos).is(PlaytestWorld.WHITE_WOOL)) return false;
        for (var pos : STROKES) {
            boolean blue = applied && STROKES.subList(0, 2).contains(pos);
            if (!player.level().getBlockState(pos).is(blue ? PlaytestWorld.BLUE_WOOL : PlaytestWorld.WHITE_WOOL)) return false;
        }
        var stock = player.getInventory();
        return !player.isCreative() && stock.countItem(PlaytestWorld.RED_WOOL.asItem()) == 20
                && stock.countItem(PlaytestWorld.WHITE_WOOL.asItem()) == (applied ? 2 : 0)
                && stock.countItem(PlaytestWorld.BLUE_WOOL.asItem()) == (applied ? 1 : 3);
    }

    private void paint(int index) {
        var target = STROKES.get(index);
        aim(target);
        if (index == 0) {
            test.client("aim at the restored first surface", mc -> aimed(mc, target)
                    && mc.level.getBlockState(target).is(PlaytestWorld.WHITE_WOOL));
            test.openEditor();
            test.client("fresh J samples the restored white surface despite the earlier blue treatment and red offhand", mc ->
                    BrushClient.selection().settings().mix().equals(List.of("minecraft:white_wool"))
                            && ((BrushScreen) screen(mc)).pinned(0));
            chooseStockedRed();
            test.client("restore solid red", mc -> BrushClient.selection().settings().mix().equals(List.of("minecraft:red_wool")));
            test.minimize();
        } else {
            test.client("use the brush on " + target, mc -> {
                if (!aimed(mc, target) || !(mc.hitResult instanceof BlockHitResult hit)
                        || !hit.getBlockPos().equals(target)) return false;
                KeyMapping.click(mc.options.keyUse.getDefaultKey());
                return true;
            });
            paintSampleRed(1);
        }
        test.client("only the aimed block is in the preview", mc -> {
            require(screen(mc) == null, "Use opened an editor");
            if (!BrushClient.ready()) return false;
            var blocks = BrushClient.selection().blocks();
            var point = new Point(target.getX(), target.getY(), target.getZ());
            require(blocks.size() == 1 && "minecraft:red_wool".equals(blocks.get(point)), "Wrong stroke " + blocks);
            KeyMapping.click(mc.options.keyUse.getDefaultKey());
            return true;
        });
        test.server("paid for stroke " + index, p -> ledger(p, index + 1));
        test.client("receive stroke " + index, mc -> screen(mc) == null && mc.level.getBlockState(target).is(PlaytestWorld.RED_WOOL));
    }

    private void shortcut(String name, int key, int mods, int remaining) {
        test.client("press " + name, mc -> key(mc, key, mods, InputConstants.PRESS));
        test.server(name + " undid one edit", p -> ledger(p, remaining));
        test.feedback("undo · OK");
        test.client("repeat " + name, mc -> key(mc, key, mods, InputConstants.REPEAT));
        test.client("release " + name, mc -> key(mc, key, mods, InputConstants.RELEASE));
        unchanged(name + " did not repeat", remaining);
    }

    static boolean key(Minecraft mc, int key, int mods, int action) {
        require(screen(mc) == null, "Unexpected screen for shortcut " + screen(mc));
        PlaytestInput.key(mc, key, mods, action);
        return true;
    }

    private void unchanged(String name, int remaining) {
        int[] ticks = {0};
        test.server(name, p -> {
            require(ledger(p, remaining), name + " failed. Expected " + remaining + " painted cells");
            return ++ticks[0] >= 4;
        });
    }

    private static boolean ledger(ServerPlayer p, int count) {
        for (var pos : BrushPlaytest.positions()) if (!p.level().getBlockState(pos).is(PlaytestWorld.WHITE_WOOL)) return false;
        for (var pos : STROKES) {
            boolean red = STROKES.subList(0, count).contains(pos);
            if (!p.level().getBlockState(pos).is(red ? PlaytestWorld.RED_WOOL : PlaytestWorld.WHITE_WOOL)) return false;
        }
        return !p.isCreative() && p.getInventory().countItem(PlaytestWorld.RED_WOOL.asItem()) == 20 - count
                && p.getInventory().countItem(PlaytestWorld.WHITE_WOOL.asItem()) == count;
    }

    private void hover(String action) {
        test.client("hold C for " + action, mc -> key(mc, InputConstants.KEY_C, 0, InputConstants.PRESS));
        test.client("point at " + action, mc -> {
            if (!(screen(mc) instanceof MalletWheelScreen)) return false;
            pointAt(mc, action);
            return true;
        });
        test.client("render hovered " + action, mc -> button(mc, action).isHovered());
    }

    private void equip(String id) {
        var item = BuiltInRegistries.ITEM.getOptional(Identifier.parse("block_and_brush:" + id)).orElseThrow();
        test.server("equip " + id + " in slot eight", p -> {
            p.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(item));
            p.inventoryMenu.broadcastChanges();
            return true;
        });
        test.client("receive " + id, mc -> mc.player.getMainHandItem().is(item));
    }

    private void holdWheel(String name) {
        test.client("hold C for " + name, mc -> key(mc, InputConstants.KEY_C, 0, InputConstants.PRESS));
        test.client("open wheel for " + name, mc -> screen(mc) instanceof MalletWheelScreen);
    }

    private void checkWedges(String name, List<String> expected) {
        test.client("check the " + name + " wedges in order", mc -> {
            var ids = screen(mc).children().stream().filter(RadialButton.class::isInstance)
                    .map(RadialButton.class::cast).map(button -> button.action().id()).toList();
            require(ids.equals(expected), "Wrong " + name + " wedges " + ids);
            return true;
        });
    }

    private void checkHistoryButtons(String name) {
        test.client("check the separate left-side history buttons on " + name, mc -> {
            var wheel = screen(mc);
            var undo = button(mc, "undo");
            var redo = button(mc, "redo");
            int cx = wheel.width / 2, cy = wheel.height / 2;
            require(!(undo instanceof RadialButton) && !(redo instanceof RadialButton)
                    && undo.getX() + undo.getWidth() < cx && redo.getX() + redo.getWidth() < cx
                    && undo.getY() + undo.getHeight() / 2 < cy && redo.getY() + redo.getHeight() / 2 > cy,
                    "History targets are not split on the left of " + name);

            boolean focusedUndo = false, focusedRedo = false;
            for (int i = 0; i < wheel.children().size(); i++) {
                PlaytestInput.press(wheel, InputConstants.KEY_TAB);
                focusedUndo |= wheel.getFocused() == undo;
                focusedRedo |= wheel.getFocused() == redo;
            }
            require(focusedUndo && focusedRedo, "Tab did not reach both history buttons on " + name);
            return true;
        });
    }

    private void flingHistory(String action, int offsetY, int remaining) {
        holdWheel(action);
        // Opening a screen can consume the first move as the mouse input anchor.
        // Begin the gesture at the neutral center, then cross the button in a separate event.
        test.client("start the " + action + " fling in the wheel center", mc -> {
            move(mc, screen(mc).width / 2, screen(mc).height / 2);
            return true;
        });
        test.client("fling toward " + action + " past the button to the screen edge", mc -> {
            if (button(mc, "undo").isHovered() || button(mc, "redo").isHovered()) return false;
            int x = 2, y = screen(mc).height / 2 + offsetY;
            require(x < button(mc, action).getX(), "Fling must land beyond the visible " + action + " button");
            move(mc, x, y);
            return true;
        });
        test.client("render hovered " + action + " at the screen edge", mc ->
                PlaytestInput.pointerAt(mc, 2, screen(mc).height / 2 + offsetY) && button(mc, action).isHovered());
        test.frame("controls-mallet-" + action + "-fling", image -> image.getWidth() == 1280);
        release("release C to " + action + " from the screen edge");
        test.server("edge release applied " + action + " once", p -> ledger(p, remaining));
        test.feedback(action + " · OK");
        unchanged("edge release did not repeat " + action, remaining);
    }

    private static Button button(Minecraft mc, String action) {
        var label = Component.translatable("wheel.block_and_brush." + action).getString();
        return screen(mc).children().stream().filter(Button.class::isInstance).map(Button.class::cast)
                .filter(b -> b.getMessage().getString().equals(label)).findFirst()
                .orElseThrow(() -> new AssertionError("Wheel is missing " + label));
    }

    private static void pointAt(Minecraft mc, String action) {
        var button = button(mc, action);
        move(mc, button.getX() + button.getWidth() / 2, button.getY() + button.getHeight() / 2);
    }

    static void move(Minecraft mc, double x, double y) {
        PlaytestInput.move(mc, x, y);
    }

    private void release(String name) {
        test.client(name, ControlsPlaytest::releaseC);
    }

    private static boolean releaseC(Minecraft mc) {
        KeyMapping.set(PlaytestInput.binding(InputConstants.KEY_C), false);
        require(screen(mc) instanceof MalletWheelScreen
                && PlaytestInput.release(screen(mc), InputConstants.KEY_C) && screen(mc) == null,
                "Wheel ignored release");
        return true;
    }

    private void aim(BlockPos target) {
        test.client("aim at " + target, mc -> {
            if (STROKES.contains(target)) {
                if (mc.level.isEmptyBlock(target)) return false;
                var eye = mc.player.getEyePosition();
                double x = target.getX() + .5 - eye.x, z = target.getZ() - eye.z;
                mc.player.setYRot((float) -Math.toDegrees(Math.atan2(x, z)));
                mc.player.setXRot((float) Math.toDegrees(Math.atan2(eye.y - target.getY() - .5, Math.hypot(x, z))));
                return true;
            }
            // Aim slightly inside the neighboring column so both edges fit at 70 degrees FOV.
            double dx = target.getX() - AIM.getX();
            mc.player.setXRot(0);
            mc.player.setYRot((float) -Math.toDegrees(Math.atan2(.85 * dx, 3.5)));
            return true;
        });
    }

    private static boolean aimed(Minecraft mc, BlockPos target) {
        return screen(mc) == null && mc.player.pick(4.5, 1, false) instanceof BlockHitResult hit
                && hit.getType() == HitResult.Type.BLOCK && hit.getBlockPos().equals(target);
    }

    private static boolean wholeWall() {
        var lines = WorkshopTarget.lines();
        return BrushTerrain.current() == null && lines.size() == 12
                && lines.stream().filter(l -> Math.abs(l.x1() - 5) < .01 && Math.abs(l.x2() - 10) < .01).count() == 4
                && lines.stream().filter(l -> Math.abs(l.y1() - 101) < .01 && Math.abs(l.y2() - 105) < .01).count() == 4;
    }

    private static boolean nearOutline(NativeImage image) {
        // At 3.5 blocks a one-block cursor stays within 130 pixels of center at either tested yaw.
        if (image.getWidth() != 1280 || image.getHeight() != 720) return false;
        int left = 0, right = 0;
        for (int x = 0; x < image.getWidth(); x++) for (int y = 140; y < 460; y++) {
            if (ReachPlaytest.purple(PlaytestFrame.pixel(image, x, y))) {
                if (x < 510) left++;
                if (x > 770) right++;
            }
        }
        return left > 40 && right > 40;
    }
}
