package net.j40climb.mallet;

import java.util.*;
import net.j40climb.mallet.brush.*;
import net.j40climb.mallet.edit.ChiselSettings;
import net.j40climb.mallet.edit.Plan.Point;
import net.j40climb.mallet.edit.Roof;
import static net.j40climb.mallet.edit.Plan.MAX_CELLS;
import net.minecraft.core.*;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.Identifier;
import net.minecraft.world.level.Level;

/** Only settings and one aim point ever travel upstream. The server owns the block list. */
public final class BrushPackets {
    private BrushPackets() {}

    // The sending level is captured on the game thread, before encoding or delivery can be delayed.
    record Scoped<T>(Type<Scoped<T>> type, Identifier dimension, T body) implements CustomPacketPayload {
        boolean matches(Level level) {
            return level != null && dimension.equals(level.dimension().identifier());
        }
    }

    static <T> Scoped<T> in(Level level, CustomPacketPayload.Type<Scoped<T>> type, T body) {
        return new Scoped<>(type, level.dimension().identifier(), body);
    }

    private static <T> StreamCodec<RegistryFriendlyByteBuf,Scoped<T>> scoped(
            CustomPacketPayload.Type<Scoped<T>> type, StreamCodec<RegistryFriendlyByteBuf,T> codec) {
        return StreamCodec.of((b,packet) -> {
            Identifier.STREAM_CODEC.encode(b,packet.dimension());
            codec.encode(b,packet.body());
        }, b -> new Scoped<>(type,Identifier.STREAM_CODEC.decode(b),codec.decode(b)));
    }

    /** id identifies the server revision (or hover). ticket correlates even a rejected first edit. */
    public record Request(String action, long id, BrushSettings settings, BlockPos target, Direction face,
                          long ticket, BrushPreset.Controls controls) {
        public Request(String action, long id, BrushSettings settings, BlockPos target, Direction face, long ticket) {
            this(action,id,settings,target,face,ticket,null);
        }

        public Request(String action, long id, BrushSettings settings, BlockPos target, Direction face) {
            this(action,id,settings,target,face,0);
        }

        static final CustomPacketPayload.Type<Scoped<Request>> TYPE = new CustomPacketPayload.Type<>(
                Identifier.fromNamespaceAndPath(ToolItem.MOD_ID,"brush_v15"));
        static final StreamCodec<RegistryFriendlyByteBuf,Scoped<Request>> CODEC = scoped(TYPE,StreamCodec.of(
                (b,r) -> {
                    b.writeUtf(r.action,16);
                    b.writeLong(r.id);
                    b.writeVarLong(r.ticket);
                    b.writeBoolean(r.settings != null);
                    if (r.settings != null) {
                        put(b,r.settings);
                        putControls(b,r.controls);
                    }
                    b.writeBoolean(r.target != null);
                    if (r.target != null) {
                        b.writeBlockPos(r.target);
                        b.writeEnum(r.face);
                    }
                }, b -> {
                    String action = b.readUtf(16);
                    long id = b.readLong();
                    long ticket = b.readVarLong();
                    BrushSettings settings = b.readBoolean() ? get(b) : null;
                    var controls = settings == null ? null : getControls(b);
                    boolean hit = b.readBoolean();
                    return new Request(action,id,settings,hit ? b.readBlockPos() : null,
                            hit ? b.readEnum(Direction.class) : null,ticket,controls);
                }));
    }

    private static void putControls(RegistryFriendlyByteBuf b, BrushPreset.Controls controls) {
        b.writeBoolean(controls != null);
        if (controls == null) return;
        b.writeUtf(controls.start(),256);
        b.writeUtf(controls.pick().face(),256);
        b.writeEnum(controls.pick().role());
        b.writeVarInt(controls.steps());
        b.writeInt(controls.seed());
        b.writeEnum(controls.scheme());
        b.writeVarInt(controls.pins());
    }

    private static BrushPreset.Controls getControls(RegistryFriendlyByteBuf b) {
        if (!b.readBoolean()) return null;
        var start = b.readUtf(256);
        var pick = new BrushColor.Pick(b.readUtf(256),b.readEnum(BrushColor.class));
        return new BrushPreset.Controls(start,pick,b.readVarInt(),b.readInt(),
                b.readEnum(PaletteBuilder.Scheme.class),b.readVarInt());
    }

    /** Library packets carry only names and a summary. The actual blocks never come from a client. */
    public record BookRequest(String action, String name) {
        static final CustomPacketPayload.Type<Scoped<BookRequest>> TYPE = new CustomPacketPayload.Type<>(
                Identifier.fromNamespaceAndPath(ToolItem.MOD_ID,"sketchbook_v1"));
        static final StreamCodec<RegistryFriendlyByteBuf,Scoped<BookRequest>> CODEC = scoped(TYPE,StreamCodec.of(
                (b,r) -> { b.writeUtf(r.action,8); b.writeUtf(r.name,24); },
                b -> new BookRequest(b.readUtf(8),b.readUtf(24))));
    }

    public record BookList(List<String> names, String message, int blocks, boolean close) {
        static final CustomPacketPayload.Type<Scoped<BookList>> TYPE = new CustomPacketPayload.Type<>(
                Identifier.fromNamespaceAndPath(ToolItem.MOD_ID,"blueprints_v1"));
        static final StreamCodec<RegistryFriendlyByteBuf,Scoped<BookList>> CODEC = scoped(TYPE,StreamCodec.of(
                (b,r) -> {
                    b.writeVarInt(r.names.size());
                    for (String name : r.names) b.writeUtf(name,24);
                    b.writeUtf(r.message,512);
                    b.writeVarInt(r.blocks);
                    b.writeBoolean(r.close);
                }, b -> {
                    var names = new ArrayList<String>();
                    for (int i=count(b,48); i>0; i--) names.add(b.readUtf(24));
                    return new BookList(List.copyOf(names),b.readUtf(512),b.readVarInt(),b.readBoolean());
                }));
    }

    public static final long BOX_START = -2;
    static final long TOOL_MODE = -3;

    /** Positive aim IDs are transient hover replies. A zero ID updates the edit session.
     * Outline membership includes unchanged cells in sparse patterns. */
    public record Result(BrushPreview preview, long aim, List<BlockPos> outline, String hoverMode, long ticket) {
        public Result(BrushPreview preview, long aim, List<BlockPos> outline, String hoverMode) {
            this(preview,aim,outline,hoverMode,0);
        }

        public Result(BrushPreview preview, long aim, List<BlockPos> outline) {
            this(preview,aim,outline,"");
        }

        static final CustomPacketPayload.Type<Scoped<Result>> TYPE = new CustomPacketPayload.Type<>(
                Identifier.fromNamespaceAndPath(ToolItem.MOD_ID,"brush_preview_v26"));
        static final StreamCodec<RegistryFriendlyByteBuf,Scoped<Result>> CODEC = scoped(TYPE,StreamCodec.of(
                (b,r) -> {
                    b.writeVarLong(r.aim);
                    b.writeVarLong(r.ticket);
                    // Blocked bits index this order, including unchanged cells in sparse strokes.
                    positions(b,r.outline);
                    if (r.aim > 0 || r.aim == TOOL_MODE) {
                        b.writeUtf(r.hoverMode,16);
                        return;
                    }
                    var v = r.preview;
                    b.writeBoolean(v != null);
                    if (v == null) return;
                    b.writeLong(v.id());
                    b.writeUtf(v.label(),128);
                    put(b,v.settings());
                    blocks(b,v.blocks());
                    counts(b,v.costs());
                    counts(b,v.stock());
                    b.writeBoolean(v.creative());
                    b.writeUtf(v.message(),1024);
                    b.writeBoolean(v.open());
                    b.writeEnum(v.face());
                    b.writeUtf(v.source(),256);
                    b.writeBoolean(v.support().supportsFalling());
                    b.writeBoolean(v.support().clearAbove());
                    b.writeBoolean(v.requestPalette());
                    b.writeBoolean(v.canUndoDelete());
                    b.writeBoolean(v.loaded() != null);
                    if (v.loaded() != null) putControls(b,v.loaded().controls());
                    // Index the existing outline. A full blocked selection costs at most 4 KiB.
                    var bits = new BitSet();
                    if (!v.blocked().isEmpty()) for (int i=0; i<r.outline.size(); i++) {
                        var p = r.outline.get(i);
                        if (v.blocked().contains(new Point(p.getX(),p.getY(),p.getZ()))) bits.set(i);
                    }
                    b.writeByteArray(bits.toByteArray());
                }, b -> {
                    long aim = b.readVarLong();
                    long ticket = b.readVarLong();
                    List<BlockPos> outline = positions(b);
                    if (aim > 0 || aim == TOOL_MODE) return new Result(null,aim,outline,b.readUtf(16),ticket);
                    if (!b.readBoolean()) return new Result(null,aim,outline,"",ticket);
                    long id = b.readLong();
                    String label = b.readUtf(128);
                    var settings = get(b);
                    var blocks = blocks(b);
                    var costs = counts(b);
                    var stock = counts(b);
                    boolean creative = b.readBoolean();
                    String message = b.readUtf(1024);
                    boolean open = b.readBoolean();
                    Direction face = b.readEnum(Direction.class);
                    String source = b.readUtf(256);
                    var support = new BrushPreview.Support(b.readBoolean(),b.readBoolean());
                    boolean requestPalette = b.readBoolean();
                    boolean canUndoDelete = b.readBoolean();
                    var loaded = b.readBoolean() ? new BrushPreset(settings,getControls(b)) : null;
                    var bits = BitSet.valueOf(b.readByteArray((outline.size()+7)/8));
                    if (bits.length() > outline.size()) throw new IllegalArgumentException("Invalid blocked selection");
                    var blocked = new HashSet<Point>();
                    for (int i=bits.nextSetBit(0); i>=0; i=bits.nextSetBit(i+1)) {
                        var p = outline.get(i);
                        blocked.add(new Point(p.getX(),p.getY(),p.getZ()));
                    }
                    return new Result(new BrushPreview(id,label,settings,blocks,costs,stock,
                            creative,message,open,blocked,face,source,support,requestPalette,loaded,canUndoDelete),aim,outline,"",ticket);
                }));
    }

    /** Keep the order of direction changes, modifiers and presets, including at size limits. */
    public record Step(String axis, int steps) {
        public static final int MAX = 128;
        public Step {
            if (steps == 0 || steps < -MAX || steps > MAX) throw new IllegalArgumentException("Invalid scroll");
        }
    }

    /** An empty batch requests a hover. The server always owns the plan. */
    public record Adjust(long id, BlockPos target, Direction face, List<Step> steps, long anchor, boolean alternate) {
        public Adjust(long id, BlockPos target, Direction face, List<Step> steps, long anchor) {
            this(id,target,face,steps,anchor,false);
        }
        public static final int LIMIT = 32;
        public Adjust(long id, BlockPos target, Direction face, List<Step> steps) {
            this(id,target,face,steps,0);
        }
        public Adjust {
            steps = List.copyOf(steps);
            if (steps.size() > LIMIT) throw new IllegalArgumentException("Too many adjustments");
        }
        static final CustomPacketPayload.Type<Scoped<Adjust>> TYPE = new CustomPacketPayload.Type<>(
                Identifier.fromNamespaceAndPath(ToolItem.MOD_ID,"mallet_adjust_v7"));
        static final StreamCodec<RegistryFriendlyByteBuf,Scoped<Adjust>> CODEC = scoped(TYPE,StreamCodec.of(
                (b,r) -> {
                    b.writeVarLong(r.id);
                    b.writeVarLong(r.anchor);
                    b.writeBoolean(r.alternate);
                    b.writeBlockPos(r.target);
                    b.writeEnum(r.face);
                    b.writeVarInt(r.steps.size());
                    for (var step : r.steps) {
                        b.writeUtf(step.axis,12);
                        b.writeVarInt(step.steps);
                    }
                }, b -> {
                    long id = b.readVarLong();
                    long anchor = b.readVarLong();
                    boolean alternate = b.readBoolean();
                    BlockPos target = b.readBlockPos();
                    Direction face = b.readEnum(Direction.class);
                    var steps = new ArrayList<Step>();
                    for (int i=count(b,LIMIT); i>0; i--) steps.add(new Step(b.readUtf(12),b.readVarInt()));
                    return new Adjust(id,target,face,steps,anchor,alternate);
                }));
    }

    /** Like a Mallet hover, this carries only the current aim. Locked points stay on the server. */
    public record Sculpt(long id, BlockPos target, Direction face, ChiselSettings settings) {
        static final CustomPacketPayload.Type<Scoped<Sculpt>> TYPE = new CustomPacketPayload.Type<>(
                Identifier.fromNamespaceAndPath(ToolItem.MOD_ID,"chisel_v1"));
        static final StreamCodec<RegistryFriendlyByteBuf,Scoped<Sculpt>> CODEC = scoped(TYPE,StreamCodec.of(
                (b,r) -> {
                    b.writeVarLong(r.id);
                    b.writeBlockPos(r.target);
                    b.writeEnum(r.face);
                    put(b,r.settings);
                }, b -> new Sculpt(b.readVarLong(),b.readBlockPos(),b.readEnum(Direction.class),chisel(b))));
    }

    private static void put(RegistryFriendlyByteBuf b, ChiselSettings settings) {
        // The low byte is the legacy mode. Keeping a fixed field count lets a
        // decoder stop exactly at this packet even when another follows in the buffer.
        int[] values = settings.encode();
        values[0] |= settings.profile().ordinal() << 8;
        for (int i = 0; i < values.length - 1; i++) b.writeVarInt(values[i]);
    }

    private static ChiselSettings chisel(RegistryFriendlyByteBuf b) {
        int[] values = new int[ChiselSettings.ENCODED_SIZE];
        for (int i = 0; i < values.length - 1; i++) values[i] = b.readVarInt();
        values[values.length - 1] = values[0] >>> 8;
        values[0] &= 255;
        return ChiselSettings.decode(values);
    }

    /** Anchor and build refer to displayed revisions. Release and cancel refer to the original anchor. */
    public enum Action { DISPLAY, ANCHOR, RELEASE, CANCEL, BUILD, POINT, DISCARD, SELECT }

    public record Seen(long id, Action action) {
        public Seen(long id) { this(id,Action.DISPLAY); }
        static final CustomPacketPayload.Type<Scoped<Seen>> TYPE = new CustomPacketPayload.Type<>(
                Identifier.fromNamespaceAndPath(ToolItem.MOD_ID,"mallet_seen_v11"));
        static final StreamCodec<RegistryFriendlyByteBuf,Scoped<Seen>> CODEC = scoped(TYPE,StreamCodec.of(
                (b,r) -> {
                    b.writeVarLong(r.id);
                    b.writeEnum(r.action);
                }, b -> new Seen(b.readVarLong(),b.readEnum(Action.class))));
    }

    /** ID zero invalidates the displayed draft after a mode change, commit or replay. */
    public record Ghost(long id, MalletPreview preview) {
        static final CustomPacketPayload.Type<Scoped<Ghost>> TYPE = new CustomPacketPayload.Type<>(
                Identifier.fromNamespaceAndPath(ToolItem.MOD_ID,"mallet_ghost_v13"));
        static final StreamCodec<RegistryFriendlyByteBuf,Scoped<Ghost>> CODEC = scoped(TYPE,StreamCodec.of(
                (b,r) -> {
                    b.writeVarLong(r.id);
                    // A positive ID with no preview means the batch was not processed. Retry on the same aim.
                    b.writeBoolean(r.preview != null);
                    if (r.preview == null) return;
                    var v = r.preview;
                    b.writeUtf(v.mode(),16);
                    b.writeUtf(v.shape(),16);
                    b.writeEnum(v.facing());
                    b.writeVarInt(v.width());
                    b.writeVarInt(v.height());
                    b.writeVarInt(v.length());
                    b.writeVarInt(v.rise());
                    b.writeVarInt(v.moveX());
                    b.writeVarInt(v.moveY());
                    b.writeVarInt(v.moveZ());
                    positions(b,v.footprint());
                    positions(b,v.removed());
                    positions(b,v.blocked());
                    blocks(b,v.placements());
                    counts(b,v.costs());
                    counts(b,v.stock());
                    b.writeBoolean(v.creative());
                    b.writeUtf(v.message(),1024);
                    positions(b,v.vertices());
                    positions(b,v.extension());
                    b.writeBoolean(v.closing());
                    positions(b,v.selected());
                    positions(b,v.candidate());
                    b.writeBoolean(!v.arrows().isEmpty());
                    if (!v.arrows().isEmpty()) {
                        var axis = v.arrows().entrySet().iterator().next();
                        b.writeBlockPos(axis.getKey());
                        b.writeEnum(axis.getValue());
                    }
                    Roof roof = v.roof();
                    b.writeBoolean(roof != null);
                    if (roof != null) {
                        b.writeEnum(roof.style());
                        b.writeVarInt(roof.rise());
                        b.writeVarInt(roof.overhang());
                        b.writeVarInt(roof.rotation());
                        b.writeVarInt(roof.elevation());
                    }
                    b.writeBoolean(v.chisel() != null);
                    if (v.chisel() != null) put(b,v.chisel());
                    b.writeEnum(v.stop());
                }, b -> {
                    long id = b.readVarLong();
                    return new Ghost(id, !b.readBoolean() ? null : new MalletPreview(
                            b.readUtf(16), b.readUtf(16), b.readEnum(Direction.class),
                            b.readVarInt(), b.readVarInt(), b.readVarInt(), b.readVarInt(),
                            b.readVarInt(), b.readVarInt(), b.readVarInt(),
                            positions(b), positions(b), positions(b), blocks(b), counts(b), counts(b),
                            b.readBoolean(), b.readUtf(1024), positions(b), positions(b), b.readBoolean(),
                            positions(b), positions(b),
                            b.readBoolean() ? Map.of(b.readBlockPos(),b.readEnum(Direction.class)) : Map.of(),
                            b.readBoolean() ? new Roof(b.readEnum(Roof.Style.class),b.readVarInt(),b.readVarInt(),
                                    b.readVarInt(),b.readVarInt()) : null,
                            b.readBoolean() ? chisel(b) : null,b.readEnum(ExtrudeStop.class)));
                }));
    }

    private static void blocks(RegistryFriendlyByteBuf b, Map<Point,String> blocks) {
        // Share state names across the preview.
        Map<String,Integer> states = new LinkedHashMap<>();
        for (String block : blocks.values()) states.computeIfAbsent(block,k -> states.size());
        b.writeVarInt(states.size());
        for (String block : states.keySet()) b.writeUtf(block,256);
        b.writeVarInt(blocks.size());
        blocks.forEach((p,state) -> {
            b.writeBlockPos(new BlockPos(p.x(),p.y(),p.z()));
            b.writeVarInt(states.get(state));
        });
    }

    private static Map<Point,String> blocks(RegistryFriendlyByteBuf b) {
        List<String> states = new ArrayList<>();
        for (int i=count(b,MAX_CELLS); i>0; i--) states.add(b.readUtf(256));
        Map<Point,String> blocks = new HashMap<>();
        for (int i=count(b,MAX_CELLS); i>0; i--) {
            var p = b.readBlockPos();
            blocks.put(new Point(p.getX(),p.getY(),p.getZ()),states.get(b.readVarInt()));
        }
        return blocks;
    }

    private static void positions(RegistryFriendlyByteBuf b, List<BlockPos> positions) {
        b.writeVarInt(positions.size());
        // Small deltas keep tall previews compact without changing vertex order.
        var previous = BlockPos.ZERO;
        for (var pos : positions) {
            delta(b,pos.getX()-previous.getX());
            delta(b,pos.getY()-previous.getY());
            delta(b,pos.getZ()-previous.getZ());
            previous = pos;
        }
    }

    private static void delta(RegistryFriendlyByteBuf b, int n) {
        b.writeVarInt((n << 1) ^ (n >> 31));
    }

    private static int delta(RegistryFriendlyByteBuf b) {
        int n = b.readVarInt();
        return (n >>> 1) ^ -(n & 1);
    }

    private static List<BlockPos> positions(RegistryFriendlyByteBuf b) {
        List<BlockPos> positions = new ArrayList<>();
        var previous = BlockPos.ZERO;
        for (int i=count(b,MAX_CELLS); i>0; i--) {
            previous = previous.offset(delta(b),delta(b),delta(b));
            positions.add(previous);
        }
        return positions;
    }

    private static int count(RegistryFriendlyByteBuf b, int limit) {
        int n = b.readVarInt();
        if (n < 0 || n > limit) throw new IllegalArgumentException("Brush packet exceeds limit");
        return n;
    }

    private static void counts(RegistryFriendlyByteBuf b, Map<String,Integer> values) {
        b.writeVarInt(values.size());
        values.forEach((id,n) -> { b.writeUtf(id,80); b.writeVarInt(n); });
    }

    private static Map<String,Integer> counts(RegistryFriendlyByteBuf b) {
        Map<String,Integer> values = new TreeMap<>();
        for (int i=count(b,MAX_CELLS); i>0; i--) values.put(b.readUtf(80),b.readVarInt());
        return values;
    }

    private static void put(RegistryFriendlyByteBuf b, BrushSettings s) {
        b.writeUtf(s.mode(),16);
        b.writeUtf(s.pattern(),16);
        b.writeVarInt(s.mix().size());
        for (String id : s.mix()) b.writeUtf(id,256);
        b.writeByte(s.tuning().weight());
        b.writeByte(s.tuning().range());
        b.writeByte(s.tuning().variation());
        b.writeBoolean(s.tuning().reversed());
        b.writeBoolean(s.tuning().ordered());
        b.writeBoolean(s.tuning().smooth());
        b.writeVarInt(s.intensity());
        b.writeVarInt(s.size());
        b.writeVarInt(s.reach());
        b.writeLong(s.seed());
    }

    private static BrushSettings get(RegistryFriendlyByteBuf b) {
        String mode = b.readUtf(16), pattern = b.readUtf(16);
        if (!BrushSettings.MODES.contains(mode)) throw new IllegalArgumentException("Invalid brush mode");
        List<String> mix = new ArrayList<>();
        for (int i=count(b,BrushSettings.MAX_MIX); i>0; i--) mix.add(b.readUtf(256));
        var tuning = new BrushSettings.Tuning(b.readByte(),b.readByte(),b.readByte(),b.readBoolean(),b.readBoolean(),b.readBoolean());
        int intensity = b.readVarInt(), size = b.readVarInt(), reach = b.readVarInt();
        long seed = b.readLong();
        return new BrushSettings(mode,pattern,mix,false,intensity,size,reach,seed,tuning);
    }
}
