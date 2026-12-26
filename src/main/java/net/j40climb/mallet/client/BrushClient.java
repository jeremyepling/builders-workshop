package net.j40climb.mallet.client;

import com.mojang.blaze3d.platform.InputConstants;
import net.j40climb.mallet.BrushNetwork;
import net.j40climb.mallet.BrushPackets;
import net.j40climb.mallet.Tool;
import net.j40climb.mallet.WorkshopStates;
import java.util.Set;
import net.j40climb.mallet.brush.BrushColor;
import net.j40climb.mallet.brush.BrushPreview;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.core.BlockPos;
import java.util.List;
import net.minecraft.network.protocol.game.ServerboundMovePlayerPacket;
import net.j40climb.mallet.ToolTarget;

/** The level and equipped slot own the local view of a selection. Only a server reply supplies blocks. */
public final class BrushClient {
    static final String EDIT = "key.block_and_brush.edit";
    static final int DEFAULT_EDIT = InputConstants.KEY_J;

    private static BrushPreferences preferences;

    static BrushPreferences preferences() {
        if (preferences == null) preferences = new BrushPreferences(Minecraft.getInstance().gameDirectory.toPath());
        return preferences;
    }

    private static ClientLevel level;
    private static MalletWheelInput.Context owner;
    private static BrushPreview locked;
    private static BrushRows paletteRows = new BrushRows();
    private static long boxTicket;
    private static BlockPos boxStart;
    private static final RenderedRevision revision = new RenderedRevision();
    private static final BrushRequests<MalletWheelInput.Context> requests = new BrushRequests<>();
    private static KeyMapping editKey;
    private static net.minecraft.world.item.ItemStack boundStack;

    private static boolean waiting() { return requests.pending(); }
    static boolean busySelecting() { return waiting() || boxTicket != 0; }
    static BlockPos boxStart() { return boxStart; }

    private static void cancelCorner(Minecraft client) {
        if (boxTicket == 0) return;
        if (client.getConnection() != null && client.level == level)
            BrushNetwork.send("box_cancel",boxTicket,null);
        boxStart = null;
        boxTicket = 0;
        if (locked != null) revision.offer(locked.id());
        else {
            owner = null;
            boundStack = null;
            level = null;
        }
        WorkshopTarget.refreshBox();
    }

    /** Until a server reply, no older render may arm Apply for a new gesture. */
    private static long beginRequest(Minecraft mc) {
        revision.clear();
        return requests.begin(MalletWheelInput.Context.capture(mc.player),mc.player.getMainHandItem());
    }

    static long editorRequest(Minecraft mc) {
        revision.clear();
        return requests.editor(MalletWheelInput.Context.capture(mc.player),mc.player.getMainHandItem());
    }

    static boolean changeMode(Minecraft mc) {
        if (!brush(MalletWheelInput.Context.capture(mc.player))) return true;
        if (waiting() || requests.cancelled()) return false;
        cancelCorner(mc);
        // Mode changes use the command channel and return an unsolicited snapshot.
        revision.clear();
        requests.bind(MalletWheelInput.Context.capture(mc.player),mc.player.getMainHandItem());
        return true;
    }

    private BrushClient() {}

    /** A late reply must neither replace the current editor nor cancel its newer session. */
    private static boolean superseded(BrushPreview preview) {
        return preview != null && locked != null && level == Minecraft.getInstance().level
                && preview.id() < locked.id();
    }

    public static void reply(BrushPackets.Result result) {
        var client = Minecraft.getInstance();
        var context = MalletWheelInput.Context.capture(client.player);
        var preview = result.preview();
        boolean corner = result.aim() == BrushPackets.BOX_START;
        var reply = requests.reply(result.ticket(),preview == null && !corner,context,
                context == null ? null : client.player.getMainHandItem());
        if (reply == BrushRequests.Reply.IGNORE || superseded(preview)) return;
        if (corner) {
            if (result.ticket() != boxTicket || boxTicket == 0) return;
            if (reply == BrushRequests.Reply.CANCEL || !inWorld(client) || !WorkshopTarget.boxSelection()) {
                cancelCorner(client);
                return;
            }
            boxStart = result.outline().getFirst();
            WorkshopTarget.refreshBox();
            return;
        }
        // Hold back the provisional catalog render and its Apply acknowledgement. Only the
        // server's validated result may populate the world preview or open the sidebar.
        if (reply == BrushRequests.Reply.ACCEPT && preview != null && preview.requestPalette()
                && brush(context) && client.level != null && !requests.pending()
                && WorkshopStates.validSwatch(preview.settings().mix().getFirst())) {
            var faces = BrushColor.Pick.AUTO.matching(new SwatchFace(preview, preferences().transparent()));
            var proposal = preview.settings().automaticPalette(preview.creative(), Set.of(), faces);
            if (!proposal.equals(preview.settings())) {
                BrushNetwork.send(preview.open() ? "suggest_open" : "suggest", preview.id(), proposal, beginRequest(client));
                return;
            }
        }
        boolean accepted = receive(reply == BrushRequests.Reply.CANCEL ? null : preview);
        WorkshopTarget.lock(accepted ? result.outline() : List.of());
        if (!accepted && preview != null) {
            if (brush(context)) {
                BrushNetwork.send("cancel",preview.id(),null,beginRequest(client));
            } else BrushNetwork.send("cancel",preview.id(),null);
        }
    }

    static boolean receive(BrushPreview preview) {
        var client = Minecraft.getInstance();
        boxStart = null;
        boxTicket = 0;
        revision.clear();
        var context = MalletWheelInput.Context.capture(client.player);
        if (preview == null) requests.clear();
        var screen = MalletWheelInput.screen(client);
        if (preview == null || client.level == null || !brush(context)
                || preview.open() && screen != null && !(screen instanceof MalletWheelScreen)
                        && !(screen instanceof BrushScreen)) {
            boundStack = null;
            locked = null;
            paletteRows = new BrushRows();
            level = null;
            owner = null;
            BrushTerrain.show(client.level, null);
            if (screen instanceof BrushScreen editor) editor.onClose();
            return false;
        }
        boundStack = client.player.getMainHandItem();
        owner = context;
        level = client.level;
        locked = preview;
        revision.offer(preview.id());
        BrushTerrain.show(level, locked);
        // The sidebar may close between Load and the server acknowledgement.
        if (screen instanceof BrushScreen editor) editor.refresh(preview);
        else if (preview.open() && (screen == null || screen instanceof MalletWheelScreen)) {
            MalletWheelInput.setScreen(client, new BrushScreen(preview, paletteRows));
        } else if (preview.loaded() != null) paletteRows.load(preview.loaded(), !preview.creative());
        return true;
    }

    private static boolean brush(MalletWheelInput.Context context) {
        return context != null && context.item().tool == Tool.BRUSH;
    }

    static void tick(Minecraft client, KeyMapping edit) {
        editKey = edit;
        var context = MalletWheelInput.Context.capture(client.player);
        var held = context == null ? null : client.player.getMainHandItem();
        if (requests.stale(context,held) || (locked != null || boxTicket != 0) && (client.level != level || !owner.equals(context)
                || boundStack != held && !requests.editing())) {
            // A transfer, slot change or interrupted gesture retires every outstanding ticket.
            cancelCorner(client);
            if (locked != null && client.level == level && client.getConnection() != null)
                BrushNetwork.send("cancel", locked.id(), null);
            receive(null);
            WorkshopTarget.lock(List.of());
        } else if (boxTicket != 0 && MalletWheelInput.screen(client) != null) {
            if (waiting()) requests.cancel();
            else cancelCorner(client);
        }
        WorkshopTarget.tick(client);
        if (ready()) revision.acknowledge(BrushClient::seen);
        while (edit.consumeClick()) {
            if (MalletWheelInput.screen(client) == null && brush(context)) {
                if (busySelecting() || locked == null && WorkshopTarget.boxSelection()) continue;
                if (locked == null) target(client, "open");
                else {
                    BrushNetwork.send("edit", locked.id(), null,beginRequest(client));
                }
            }
        }
    }

    static BrushPreview selection() { return locked; }

    static KeyMapping editKey() { return editKey; }
    static boolean showTargetHint() {
        return !requests.cancelled() && WorkshopTarget.aimingAtBlock();
    }
    static boolean showEditHint() {
        return boxTicket == 0 && editKey != null && !editKey.isUnbound()
                && (locked != null || !WorkshopTarget.boxSelection() && WorkshopTarget.aimingAtBlock());
    }
    static boolean ready() {
        return locked != null && !busySelecting() && revision.ready();
    }

    static void rendered() {
        if (locked != null && !busySelecting()
                && !locked.blocks().isEmpty() && locked.message().isBlank()) revision.rendered(WorkshopClicks::discardEarlyUse);
    }

    private static void seen(long id) {
        BrushNetwork.send("seen",id,null);
    }

    static boolean cancel(Minecraft client) {
        if (!inWorld(client)) return false;
        if (boxTicket != 0) {
            if (waiting()) requests.cancel();
            else cancelCorner(client);
            return true;
        }
        if (locked == null) {
            if (!waiting()) return false;
            requests.cancel();
            return true;
        }
        long id = locked.id();
        receive(null);
        WorkshopTarget.lock(List.of());
        long ticket = requests.close(MalletWheelInput.Context.capture(client.player),client.player.getMainHandItem());
        BrushNetwork.send("cancel",id,null,ticket);
        return true;
    }

    public static boolean scroll(Minecraft client, double delta) {
        if (boxTicket != 0 && inWorld(client)) return true;
        if (locked == null || delta == 0 || !inWorld(client)
                || !owner.equals(MalletWheelInput.Context.capture(client.player))) return false;
        // Consume the wheel while painting to keep the active brush in hand.
        return true;
    }

    private static boolean inWorld(Minecraft client) {
        var context = MalletWheelInput.Context.capture(client.player);
        return MalletWheelInput.screen(client) == null && brush(context);
    }

    public static boolean attack(Minecraft client) {
        if (!inWorld(client)) return false;
        if (!requests.cancelled() && !waiting())
            target(client,boxStart != null ? "box_finish" : WorkshopTarget.boxSelection() ? "box_start" : "toggle");
        return true;
    }

    public static boolean use(Minecraft client) {
        if (!inWorld(client)) return false;
        if (ready() && owner.equals(MalletWheelInput.Context.capture(client.player))
                && boundStack == client.player.getMainHandItem()) {
            long confirmed = revision.consume(BrushClient::seen);
            BrushNetwork.send("confirm",confirmed,null,beginRequest(client));
        } else if (!requests.cancelled() && !busySelecting() && locked == null)
            target(client,WorkshopTarget.boxSelection() ? "box_start" : "toggle");
        return true;
    }

    static boolean pick(Minecraft client) {
        if (!inWorld(client)) return false;
        return true;
    }

    public static void sample(Minecraft client) {
        if (brush(MalletWheelInput.Context.capture(client.player)) && !waiting()
                && (inWorld(client) || MalletWheelInput.screen(client) instanceof MalletWheelScreen)) {
            cancelCorner(client);
            target(client,"sample");
        }
    }

    private static void target(Minecraft client, String action) {
        long id = locked != null && owner.equals(MalletWheelInput.Context.capture(client.player)) ? locked.id() : 0;
        var hit = ToolTarget.pick(client.player);
        if (hit != null) {
            // Attack/Use run before the next movement tick. Publish the camera turn first
            // so the server can validate this click against the same ray.
            var player = client.player;
            //? if >=26.1 {
            player.connection.send(new ServerboundMovePlayerPacket.Rot(player.getYRot(), player.getXRot(),
                    player.onGround(), player.horizontalCollision));
            //?} else {
            /*player.connection.send(new ServerboundMovePlayerPacket.Rot(player.getYRot(), player.getXRot(), player.onGround()));
            *///?}
            long ticket = beginRequest(client);
            if (action.equals("box_start")) {
                boxTicket = ticket;
                boundStack = player.getMainHandItem();
                owner = MalletWheelInput.Context.capture(player);
                level = client.level;
            } else if (action.equals("box_finish")) id = boxTicket;
            BrushNetwork.target(action, id, hit.getBlockPos(), hit.getDirection(),ticket);
        }
    }
}
