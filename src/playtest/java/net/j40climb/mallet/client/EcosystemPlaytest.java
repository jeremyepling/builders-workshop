package net.j40climb.mallet.client;

import static net.j40climb.mallet.client.MalletWheelInput.screen;
import static net.j40climb.mallet.client.BrushPlaytest.AIM;
import static net.j40climb.mallet.client.BrushPlaytest.require;

import com.mojang.blaze3d.platform.InputConstants;
import com.mojang.logging.LogUtils;
import com.mojang.serialization.JsonOps;
import java.util.List;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.gui.components.Button;
import net.minecraft.core.component.DataComponentType;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.world.item.ItemStack;

/** Drive the same key mappings for every item without linking Block & Brush against a companion. */
final class EcosystemPlaytest {
    private static final String HAMMER = "hammer:tempest_hammer";
    private static final String MALLET = "block_and_brush:mallet";
    private static final InputConstants.Key C = PlaytestInput.binding(InputConstants.KEY_C);
    private static final InputConstants.Key J = PlaytestInput.binding(InputConstants.KEY_J);
    private final BrushPlaytest test;

    private final boolean wands;
    private final List<String> hotbar;

    EcosystemPlaytest(BrushPlaytest test, boolean wands) {
        this.test = test;
        this.wands = wands;
        hotbar = wands
                ? List.of("block_and_brush:paintbrush", "wands:palette", "wands:diamond_wand", HAMMER, MALLET)
                : List.of("block_and_brush:paintbrush", HAMMER, MALLET);
    }

    void steps() {
        test.server("verify loaded mods and stock the Survival hotbar", player -> {
            for (String id : List.of("block_and_brush", "hammer", "frenchies", "florafauna")) {
                LogUtils.getLogger().info("Ecosystem loaded {} {}", id, PlaytestLoader.version(id));
            }
            if (wands) LogUtils.getLogger().info("Ecosystem loaded wands {}", PlaytestLoader.version("wands"));
            require(PlaytestInput.slot(player) == 0, "Expected a fresh hotbar");
            for (int i = 1; i < hotbar.size(); i++) {
                var item = BuiltInRegistries.ITEM.getOptional(Identifier.parse(hotbar.get(i))).orElseThrow();
                player.getInventory().setItem(i, new ItemStack(item));
            }
            player.inventoryMenu.broadcastChanges();
            return true;
        });
        test.chooseSolidPaint();
        test.openFreshRedPaintPreview();
        test.minimize();
        pressJ("Paintbrush");
        test.client("J reopened Block & Brush's locked preview", BrushPlaytest::preview);
        rejectStaleEdit();

        test.openFreshRedPaintPreview();
        test.minimize();
        if (wands) wandsControls();
        select(hotbar.indexOf(HAMMER));
        quiet("clear the previous tool without opening a wheel");
        pressJ("Hammer");
        quiet("no editor on the Hammer");
        wheel("hammer", "gui.hammer.hammer_menu.shape.walkable_tunnel", null);
        select(hotbar.indexOf(MALLET));
        pressJ("Mallet");
        quiet("no editor on the Mallet");
        ReachPlaytest.toggleAnchor(test, true);
        ReachPlaytest.toggleAnchor(test, false);
        wheel("mallet", "wheel.block_and_brush.roof", "mallet · roof");
        select(0);
        test.client("tap X with the Paintbrush", mc -> {
            KeyMapping.click(PlaytestInput.binding(InputConstants.KEY_X));
            return true;
        });
        test.client("X leaves the Paintbrush out of adjustment mode", mc -> {
            require(screen(mc) == null && !WorkshopTarget.adjusting(), "X activated another tool on the Paintbrush");
            return true;
        });
        wheel("paintbrush", "wheel.block_and_brush.paint", "paintbrush · paint");
        test.openFreshRedPaintPreview();
        test.applyAndUndo();
        test.server("ecosystem complete", player -> {
            require(walkable(player.getInventory().getItem(hotbar.indexOf(HAMMER))), "Block & Brush inputs changed Hammer's mining shape");
            return true;
        });
    }

    private void wandsControls() {
        select(1);
        quiet("clear the Block & Brush preview without opening Wands");
        pressJ("Palette");
        test.client("J opened only the Wands Palette", mc -> {
            if (screen(mc) == null) return false;
            require(screen(mc).getClass().getName().equals("net.nicguzzo.wands.client.screens.PaletteScreen")
                    && BrushTerrain.current() == null, "Unexpected editor " + screen(mc));
            return true;
        });
        test.frame("ecosystem-palette", image -> image.getWidth() == 1280);
        test.client("close the Palette", mc -> {
            screen(mc).onClose();
            return true;
        });
        test.server("return to the player inventory", p -> p.containerMenu == p.inventoryMenu);
        select(2);
        holdC("Diamond Wand");
        quiet("no Hammer or Block & Brush wheel on the wand");
        test.client("release C with the wand", mc -> {
            KeyMapping.set(C, false);
            return true;
        });
    }

    private void rejectStaleEdit() {
        test.server("simulate an external replacement in the locked wall", p ->
                p.level().setBlockAndUpdate(AIM, PlaytestWorld.BLUE_WOOL.defaultBlockState()));
        test.client("receive the external replacement", mc -> mc.level.getBlockState(AIM).is(PlaytestWorld.BLUE_WOOL));
        test.apply("attempt Apply on the old preview");
        test.feedback("Surface changed. Select it again");
        test.client("discard the rejected preview", mc -> screen(mc) == null && BrushTerrain.current() == null);
        test.server("preserve the replacement, 19 white blocks and all 20 red wool", p -> {
            for (var pos : BrushPlaytest.positions()) {
                require(p.level().getBlockState(pos).is(pos.equals(AIM) ? PlaytestWorld.BLUE_WOOL : PlaytestWorld.WHITE_WOOL),
                        "Stale Apply replaced " + pos);
            }
            var inv = p.getInventory();
            require(!p.isCreative() && inv.countItem(PlaytestWorld.RED_WOOL.asItem()) == 20
                    && inv.countItem(PlaytestWorld.WHITE_WOOL.asItem()) == 0 && inv.countItem(PlaytestWorld.BLUE_WOOL.asItem()) == 0,
                    "Stale Apply spent or refunded wool");
            return p.level().setBlockAndUpdate(AIM, PlaytestWorld.WHITE_WOOL.defaultBlockState());
        });
    }

    private void select(int slot) {
        String id = hotbar.get(slot);
        test.client("switch to " + id, mc -> {
            require(screen(mc) == null, "Unexpected screen " + screen(mc));
            PlaytestInput.select(mc.player, slot);
            return true;
        });
        test.server("confirm held " + id, p -> PlaytestInput.slot(p) == slot
                && BuiltInRegistries.ITEM.getKey(p.getMainHandItem().getItem()).toString().equals(id));
    }

    private void quiet(String name) {
        // Cover the hold threshold, a subsequent release and delayed network replies.
        long[] start = {0};
        test.client(name, mc -> {
            require(screen(mc) == null && BrushTerrain.current() == null, "Leaked preview or screen " + screen(mc));
            if (start[0] == 0) start[0] = System.nanoTime();
            return System.nanoTime() - start[0] >= 500_000_000L;
        });
    }

    private void pressJ(String item) {
        test.client("tap J with " + item, mc -> {
            require(screen(mc) == null, "Unexpected screen before J " + screen(mc));
            KeyMapping.click(J);
            return true;
        });
    }

    private void holdC(String item) {
        test.client("hold C with " + item, mc -> {
            require(screen(mc) == null, "Unexpected screen before C " + screen(mc));
            KeyMapping.set(C, true);
            KeyMapping.click(C);
            return true;
        });
    }

    private void wheel(String item, String key, String confirmation) {
        holdC(item);
        test.client("click " + key + " while holding C", mc -> {
            if (screen(mc) == null) return false;
            require(item.equals("hammer") ? screen(mc).getClass().getName().equals(
                    "net.j40climb.hammer.common.item.abilities.menu.HammerMenuScreen")
                    : screen(mc) instanceof MalletWheelScreen, "Wrong wheel " + screen(mc));
            var label = Component.translatable(key).getString();
            var button = screen(mc).children().stream().filter(Button.class::isInstance).map(Button.class::cast)
                    .filter(b -> b.getMessage().getString().equals(label)).findFirst().orElseThrow();
            require(PlaytestInput.click(screen(mc), button.getX() + button.getWidth() / 2.0,
                    button.getY() + button.getHeight() / 2.0), "Ignored " + label);
            return true;
        });
        if (confirmation == null) {
            test.server("Hammer accepted Walkable Tunnel", p -> walkable(p.getMainHandItem()));
        } else {
            test.feedback(confirmation);
        }
        test.frame("ecosystem-" + item, image -> image.getWidth() == 1280);
        test.client("release C on " + item, mc -> {
            KeyMapping.set(C, false);
            require(screen(mc) != null && PlaytestInput.release(screen(mc), InputConstants.KEY_C),
                    "Wheel lost or ignored release");
            return true;
        });
        quiet("no second wheel after releasing C on " + item);
    }

    private static boolean walkable(ItemStack stack) {
        var mode = BuiltInRegistries.DATA_COMPONENT_TYPE.getOptional(Identifier.parse("hammer:multi_block_mining"))
                .orElseThrow();
        return walkable(stack, mode);
    }

    private static <T> boolean walkable(ItemStack stack, DataComponentType<T> mode) {
        return mode.codecOrThrow().encodeStart(JsonOps.INSTANCE, stack.get(mode)).getOrThrow()
                .getAsJsonObject().get("shape").getAsString().equals("walkable_tunnel");
    }
}
