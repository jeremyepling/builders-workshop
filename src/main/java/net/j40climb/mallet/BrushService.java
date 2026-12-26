package net.j40climb.mallet;

import java.util.*;
import net.j40climb.mallet.BrushPackets.Request;
import net.j40climb.mallet.brush.*;
import net.j40climb.mallet.brush.StrokePalettes.Draft;
import net.j40climb.mallet.edit.*;
import net.j40climb.mallet.storage.Materials;
import net.j40climb.mallet.storage.PlayerMaterials;
import net.minecraft.core.*;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.server.level.*;
import net.minecraft.world.item.*;
import net.minecraft.world.level.block.FallingBlock;
import static net.j40climb.mallet.BuildService.World.positions;
import static net.j40climb.mallet.edit.Plan.*;

/** All entry points run on the logical server. Sessions never own blocks or inventory. */
final class BrushService {
    private static final Map<ServerPlayer,Session> SESSIONS = new WeakHashMap<>();
    private static final Map<ServerPlayer,Integer> LAST_AIM = new WeakHashMap<>();
    private static long sequence;
    private static final Map<ServerPlayer,SurfaceFinder> HOVERS = new WeakHashMap<>();
    // Unsaved tweaks live only with this physical stack. Save Mix also persists across reloads.
    private static final Map<ItemStack,Map<String,BrushSettings>> MIXES = new WeakHashMap<>();

    private static final class Session {
        final String dimension;
        final ItemStack brush;
        final long start = ++sequence;
        long revision;
        Point anchor;
        BrushSelection.Corner corner;
        boolean boxes;
        BrushSelection selection;
        BrushSettings settings;
        final StrokePalettes palettes = new StrokePalettes();
        boolean automaticMix;
        boolean requestPalette;
        BrushPreview latest;
        final PreviewOffer<Plan> offers = new PreviewOffer<>();
        PreviewBinding<ItemStack> binding;

        Session(ServerLevel level, ItemStack brush) {
            this.dimension = level.dimension().identifier().toString();
            this.brush = brush;
        }
    }

    static void tick(ServerPlayer player) {
        var session = SESSIONS.get(player);
        if (session != null && session.binding != null && !session.binding.stillHeld(player))
            leaveLevel(player);
    }

    static boolean leaveLevel(ServerPlayer player) {
        LAST_AIM.remove(player);
        HOVERS.remove(player);
        return SESSIONS.remove(player) != null;
    }

    static void clear(ServerPlayer player) {
        if (leaveLevel(player)) BrushNetwork.preview(player,null);
    }

    static void switchMode(ServerPlayer player, String mode) {
        Session s = SESSIONS.get(player);
        if (s == null) { BrushNetwork.preview(player,null); return; }
        if (s.brush != player.getMainHandItem() || !s.dimension.equals(player.level().dimension().identifier().toString())
                || s.selection == null) {
            clear(player);
            return;
        }
        ServerLevel level = player.level();
        var service = new BrushService(player,level,ToolItem.held(player),s);
        s.corner = null;
        service.resolveMode(mode,true);
        BrushNetwork.preview(player,service.preview(false));
    }

    private void remember() {
        var settings = session.settings;
        MIXES.computeIfAbsent(session.brush,key -> new HashMap<>()).put(settings.wheelMode(),settings);
        ToolItem.rememberMode(player,settings.wheelMode());
    }

    private void setDraft(Draft draft) {
        session.settings = draft.settings();
        session.automaticMix = draft.automatic();
        session.requestPalette = draft.automatic();
        session.palettes.put(session.settings,session.automaticMix);
    }

    private void resolveMode(String mode, boolean sampleSurface) {
        var cells = session.selection.cells();
        Point anchor = cells.containsKey(session.anchor) ? session.anchor : cells.keySet().iterator().next();
        session.anchor = anchor;
        var source = cells.get(anchor);
        var fallback = forMode(mode,source,sampleSurface);
        initializeSample = !session.palettes.hasDraft(mode) && (sampleSurface || initializeSample);
        setDraft(session.palettes.resolve(fallback,sampleSurface ? source.block() : null,
                cells.values(),player.isCreative()));
    }

    private Draft forMode(String mode, Cell source, boolean sampleSurface) {
        var recent = usable(MIXES.getOrDefault(session.brush,Map.of()).get(mode));
        if (recent != null) return new Draft(recent,false);
        var saved = usable(BrushMemory.read(session.brush,mode));
        if (saved != null) return new Draft(saved,false);
        if (sampleSurface)
            return new Draft(BrushSettings.defaults(mode,List.of(Pigments.swatch(source.block())),level.getGameTime()),false);
        var remembered = recall(source);
        if (remembered != null && remembered.wheelMode().equals(mode) && player.getOffhandItem().isEmpty())
            return new Draft(remembered,false);
        return defaults(source,mode,false);
    }

    static void click(ServerPlayer player, BlockPos hit, Direction face) {
        handle(player,new Request("click",0,null,hit,face));
    }

    static List<BlockPos> outline(ServerPlayer player) {
        Session s = SESSIONS.get(player);
        if (s == null || s.selection == null) return List.of();
        return positions(s.selection.cells().keySet());
    }

    /** A hover never creates a selection or acknowledges an edit. */
    private static void hover(ServerPlayer player, Request request) {
        if (request.id() <= 0 || request.target() == null || player.isSpectator() || !player.isAlive()
                || !(player.getMainHandItem().getItem() instanceof ToolItem item) || item.tool != Tool.BRUSH) return;
        int now = player.tickCount;
        Integer last = LAST_AIM.get(player);
        if (last != null && now - last < 3 && now >= last) return;
        LAST_AIM.put(player,now);
        var hit = ToolTarget.pick(player);
        if (hit == null || !hit.getBlockPos().equals(request.target()) || hit.getDirection() != request.face()) return;
        ServerLevel level = player.level();
        Session current = SESSIONS.get(player);
        if (current != null && (current.brush != player.getMainHandItem()
                || !current.dimension.equals(level.dimension().identifier().toString()))) current = null;

        List<BlockPos> cells;
        String mode = "";
        try {
            var brush = new BrushService(player,level,item,current);
            var p = new Point(request.target().getX(),request.target().getY(),request.target().getZ());
            Direction face = request.face();
            mode = current != null && current.settings != null ? current.settings.wheelMode() : item.mode(player,brush.preset());
            if (request.action().equals("box_hover")) {
                var corner = current == null ? null : current.corner;
                cells = corner == null ? List.of(request.target())
                        : positions(SelectionBox.between(corner.point(),p).frame());
            } else {
                if (current != null && current.selection != null && current.selection.cells().containsKey(p)) return;
                var normal = new Point(face.getStepX(),face.getStepY(),face.getStepZ());
                // Defer stroke groups and normals to the click. Hover needs only the outline.
                var finder = HOVERS.computeIfAbsent(player,key -> new SurfaceFinder());
                finder.hover(brush.world,p,normal,now);
                cells = finder.positions();
            }
        } catch (JournalAccess.Unavailable error) {
            if (error.firstAttempt) ToolItem.feedback(player,error.getMessage());
            cells = List.of();
        } catch (IllegalArgumentException | IllegalStateException invalid) {
            // Unsupported or oversized surfaces have no selectable outline.
            cells = List.of();
        }
        BrushNetwork.reply(player,new BrushPackets.Result(null,request.id(),cells,mode));
    }

    // A rejected click must retire the pending input while retaining any earlier selection.
    private static void restore(ServerPlayer player, long ticket) {
        tick(player);
        var s = SESSIONS.get(player);
        if (s == null || s.selection == null || s.brush != player.getMainHandItem()
                || !s.dimension.equals(player.level().dimension().identifier().toString())) {
            BrushNetwork.preview(player,null,ticket);
            return;
        }
        ServerLevel level = player.level();
        var service = new BrushService(player,level,ToolItem.held(player),s);
        BrushNetwork.preview(player,service.preview(false),ticket);
    }

    static void packet(ServerPlayer player, Request request) {
        if (request.action().equals("box_cancel")) {
            var current = SESSIONS.get(player);
            if (current != null && current.corner != null && current.corner.ticket() == request.id()) {
                current.corner = null;
                if (current.selection == null) SESSIONS.remove(player);
            }
            return;
        }
        if (request.action().equals("click")
                || request.target() == null && Set.of("toggle","box_start","box_finish").contains(request.action())) {
            restore(player,request.ticket());
            return;
        }
        Session active = SESSIONS.get(player);
        if ((request.action().equals("confirm") || request.action().equals("apply"))
                && (active == null || request.id() != active.revision || request.target() != null)) {
            restore(player,request.ticket());
            return;
        }
        // An existing selection owns the editor even if the crosshair has moved to another face or air.
        if (request.action().equals("open") && active != null && active.selection != null
                && active.brush == player.getMainHandItem()) {
            handle(player,new Request("edit",request.id(),null,null,null,request.ticket()));
            return;
        }
        if (request.action().equals("open") && request.target() == null) {
            restore(player,request.ticket());
            return;
        }
        if (request.action().equals("cancel")) {
            Session current = SESSIONS.get(player);
            if (current == null || request.id() < current.start || request.id() > current.revision) {
                if (current == null || request.ticket() != 0) restore(player,request.ticket());
                return;
            }
        }
        if (request.action().equals("hover") || request.action().equals("box_hover")) {
            hover(player,request);
            return;
        }
        if (request.target() != null) {
            var block = ToolTarget.pick(player);
            if (block == null || !block.getBlockPos().equals(request.target()) || block.getDirection() != request.face()) {
                if (request.action().equals("box_finish") && active != null && active.corner != null
                        && active.corner.ticket() == request.id()) active.corner = null;
                restore(player,request.ticket());
                ToolItem.feedback(player, "Aim directly at the surface");
                return;
            }
        }
        handle(player,request);
    }

    private static void handle(ServerPlayer player, Request request) {
        try {
            if (request.action().equals("seen")) {
                Session s = SESSIONS.get(player);
                if (s != null && request.id() == s.revision) s.offers.display(request.id());
                return;
            }
            var preview = respond(player,request);
            if (request.action().equals("box_start")) {
                var corner = SESSIONS.get(player).corner;
                if (corner != null) {
                    BrushNetwork.reply(player,new BrushPackets.Result(null,BrushPackets.BOX_START,
                            List.of(pos(corner.point())),"",request.ticket()));
                    return;
                }
            }
            BrushNetwork.preview(player,preview,request.ticket());
        } catch (IllegalStateException | IllegalArgumentException error) {
            // A failed pick (for example an unsupported sample) must not discard the selected surfaces.
            if (Set.of("sample","toggle","box_start","box_finish").contains(request.action())) restore(player,request.ticket());
            else {
                leaveLevel(player);
                BrushNetwork.preview(player,null,request.ticket());
            }
            ToolItem.feedback(player, Objects.toString(error.getMessage(),"Invalid brush request"));
        }
    }

    /** Stock or refund space can change after preview. Reopen the same draft with current balances. */
    static BrushPreview respond(ServerPlayer player, Request request) {
        try {
            return dispatch(player,request);
        } catch (Materials.Shortage shortage) {
            return dispatch(player,new Request("edit",request.id(),null,null,null,request.ticket()));
        }
    }

    private final ServerPlayer player;
    private final ServerLevel level;
    private final BuildService.World world;
    private final Engine engine;
    private final ToolItem tool;
    private final Session session;
    // This response can initialize editor controls once. Merely reopening J must never re-pin a slot.
    private boolean initializeSample;

    private BrushService(ServerPlayer player, ServerLevel level, ToolItem tool, Session session) {
        this.player = player;
        this.level = level;
        this.tool = tool;
        this.session = session;
        world = new BuildService.World(level,player);
        engine = BuildService.engine(level);
    }

    static BrushPreview dispatch(ServerPlayer player, Request request) {
        if (request.action().equals("cancel")) {
            SESSIONS.remove(player);
            return null;
        }
        var tool = ToolItem.held(player);
        if (!BuildService.canBuild(player)) throw new IllegalStateException("Building unavailable");
        if (tool.tool != Tool.BRUSH)
            throw new IllegalStateException("Hold a Paintbrush to paint");
        // A slot or game-mode change can precede the next player tick.
        boolean suggestion = request.action().equals("suggest") || request.action().equals("suggest_open");
        if (suggestion || request.action().equals("box_start") || request.action().equals("box_finish")) tick(player);
        ServerLevel level = player.level();
        Session s = SESSIONS.get(player);
        if (suggestion) {
            // Never rebuild an offer in response to a stale ticket. Its reply can be ignored
            // by a client which has already acknowledged the current revision.
            if (s == null || s.selection == null || s.brush != player.getMainHandItem()
                    || !s.dimension.equals(level.dimension().identifier().toString())) return null;
            if (s.corner != null || s.latest == null || !s.latest.requestPalette() || request.target() != null
                    || !new Draft(s.settings, s.automaticMix).accepts(s.revision, request.id(), request.settings()))
                return s.latest;
        }
        if (s == null || !s.dimension.equals(level.dimension().identifier().toString())
                || s.brush != player.getMainHandItem()) {
            s = new Session(level,player.getMainHandItem());
            SESSIONS.put(player,s);
        }
        if (request.action().equals("box_start")) {
            if (request.ticket() <= 0 || request.id() != (s.selection == null ? 0 : s.revision))
                throw new IllegalStateException("Select the box again");
        } else if (request.action().equals("box_finish")) {
            if (s.corner == null || request.id() != s.corner.ticket())
                throw new IllegalStateException("Select the first corner again");
        } else if (request.id() != 0 && (request.id() < s.start || request.id() > s.revision))
            throw new IllegalStateException("Select the surface again");
        return new BrushService(player,level,tool,s).run(request);
    }

    private BrushPreview run(Request request) {
        String action = request.action();
        var corner = session.corner;
        session.corner = null;
        if (request.target() != null) {
            if (!Set.of("sample","click","toggle","open","box_start","box_finish").contains(action))
                throw new IllegalStateException("Invalid aim");
            if ((action.equals("click") || action.equals("open")) && session.selection != null)
                return preview(true);
            return select(request,action.equals("box_finish") ? corner : null);
        }
        if (session.selection == null) throw new IllegalStateException("Select a surface first");
        if (corner != null && (action.equals("apply") || action.equals("confirm"))) return preview(false);
        switch (action) {
            case "apply", "confirm" -> {
                // The sidebar Apply button identifies the inspected offer directly.
                // World confirmation requires the renderer's earlier acknowledgement.
                if (action.equals("apply")) session.offers.display(request.id());
                return apply(request.id());
            }
            case "edit" -> { return preview(true); }
            case "suggest", "suggest_open" -> {
                validate(request.settings());
                initializeSample = session.latest.loaded() != null;
                setDraft(new Draft(request.settings(), true));
                session.requestPalette = false;
                return preview(action.equals("suggest_open"));
            }
            case "load", "delete_mix", "keep_locked" -> {
                // An index can point to a different mix after another save. Match the exact entry.
                var selected = request.settings();
                if (request.id() != session.revision || selected == null) return preview(false);
                var entry = new BrushPreset(selected,request.controls());
                if (action.equals("keep_locked")) {
                    // The lock can differ from the active preview. Persist it without changing
                    // the draft, wheel mode or recent treatment for this selection.
                    if (entry.controls() != null && WorkshopStates.unavailable(entry) == null) savePreset(entry);
                    return preview(false);
                }
                if (action.equals("delete_mix")) {
                    if (BrushMemory.deleteMix(session.brush,entry)) {
                        var recent = MIXES.get(session.brush);
                        if (recent != null) recent.remove(selected.wheelMode(),selected);
                        player.inventoryMenu.broadcastChanges();
                    }
                    return preview(false);
                }
                if (!BrushMemory.entries(session.brush).contains(entry)
                        || WorkshopStates.unavailable(entry) != null) return preview(false);
                replaceSidebarDraft(selected);
                return preview(false,entry);
            }
            case "sidebar", "restore_preview" -> {
                // The editor sends an explicit snapshot. Only the wheel resolves a different mode's draft.
                if (request.settings() == null) throw new IllegalArgumentException("Missing paint settings");
                if (action.equals("restore_preview") && request.id() != session.revision) return preview(false);
                replaceSidebarDraft(request.settings());
            }
            case "update", "keep", "remix" -> {
                if (action.equals("keep") && request.id() != session.revision) return preview(false);
                if (request.controls() != null) {
                    // Editor data describes only the already accepted treatment on this revision.
                    if (!action.equals("keep") || !session.settings.equals(request.settings())) return preview(false);
                    var entry = new BrushPreset(session.settings,request.controls());
                    if (WorkshopStates.unavailable(entry) != null) return preview(false);
                } else if (request.settings() != null) {
                    var requested = request.settings();
                    var before = session.settings;
                    String mode = requested.wheelMode();
                    boolean switching = !mode.equals(before.wheelMode());
                    if (switching && !requested.tuning().ordered()
                            && requested.samePalette(before)) {
                        // The style picker sends the old mode's swatches. Resolve the destination first.
                        resolveMode(mode,true);
                        setDraft(editDraft(session.settings.withStyle(requested),false));
                    } else {
                        setDraft(editDraft(requested,action.equals("remix")));
                    }
                    ToolItem.rememberMode(player,mode);
                }
                if (action.equals("keep")) {
                    setDraft(new Draft(session.settings,false));
                    if (savePreset(new BrushPreset(session.settings,request.controls()))) remember();
                }
            }
            default -> throw new IllegalStateException("Unknown Paintbrush action");
        }
        return preview(false);
    }

    private boolean savePreset(BrushPreset entry) {
        if (!BrushMemory.save(session.brush,entry)) return false;
        player.inventoryMenu.broadcastChanges();
        ToolItem.feedback(player, "Saved to this Paintbrush");
        return true;
    }

    private void replaceSidebarDraft(BrushSettings next) {
        validate(next);
        setDraft(new Draft(next,false));
        ToolItem.rememberMode(player,next.wheelMode());
    }

    private void validate(BrushSettings settings) {
        String missing = WorkshopStates.unavailable(settings);
        if (missing != null) throw new IllegalStateException("Unavailable material " + missing);
    }

    // A preset may reference a material from an unavailable mod. Leave it
    // stored, but never open an uneditable preview with unavailable materials.
    private BrushSettings usable(BrushSettings stored) {
        if (stored == null) return null;
        return WorkshopStates.unavailable(stored) == null ? stored : null;
    }

    private BrushSettings recall(Cell c) {
        return c.piece() == null || c.piece().role() != Role.ROOF ? null : usable(engine.treatment(c.piece().id()));
    }

    private BrushSettings preset() {
        return usable(BrushMemory.read(player.getMainHandItem()));
    }

    private Draft defaults(Cell c, String mode, boolean sample) {
        initializeSample = true;
        String base = Pigments.sampleItem(c.block(), player.isCreative());
        var offhand = player.getOffhandItem().getItem();
        if (!sample && offhand instanceof BlockItem block) {
            String id = BuiltInRegistries.BLOCK.getKey(block.getBlock()).toString();
            if (WorkshopStates.validSwatch(id)) base = id;
        }
        var settings = BrushSettings.defaults(mode,List.of(base),level.getGameTime());
        return settings.wheelMode().equals("texture")
                ? new Draft(settings.automaticPalette(player.isCreative()),true)
                : new Draft(settings,false);
    }

    private BrushPreview select(Request request, BrushSelection.Corner corner) {
        var hit = request.target();
        if (!level.isInWorldBounds(hit) || !level.hasChunkAt(hit) || !ToolTarget.nearby(player,hit)
                || !level.getWorldBorder().isWithinBounds(hit))
            throw new IllegalStateException("Aim at a nearby loaded block");
        Point p = new Point(hit.getX(),hit.getY(),hit.getZ());
        Direction side = request.face();
        Point face = new Point(side.getStepX(),side.getStepY(),side.getStepZ());
        Cell c = engine.read(world,p);
        if (c.equals(EMPTY)) throw new IllegalStateException("Aim at a building block");
        boolean startBox = request.action().equals("box_start");
        boolean toggle = request.action().equals("toggle") || startBox || corner != null;
        String mode = tool.mode(player,preset());
        boolean sample = request.action().equals("sample");
        boolean extending = session.selection != null && toggle;
        if (corner == null && extending && session.selection.cells().containsKey(p)) {
            session.selection = session.selection.deselect(p).orElse(null);
            if (session.selection == null) {
                // Keep the session range for another click already in transit. Retire the
                // old plan immediately so its revision cannot paint the next selection.
                session.offers.clear();
                session.settings = null;
                session.latest = null;
                session.palettes.clear();
                session.anchor = null;
                session.automaticMix = false;
                session.revision = ++sequence;
                return null;
            }
        } else if (startBox) {
            session.corner = new BrushSelection.Corner(request.ticket(),p,c,face);
            if (!extending) session.binding = PreviewBinding.capture(player,session.start);
            return null;
        } else if (!sample || session.selection == null) {
            var selected = corner == null ? BrushSelection.surface(SurfaceFinder.scan(world,p,face),face)
                    : corner.finish(p,this::boxCell);
            session.selection = extending ? session.selection.plus(selected) : selected;
            if (!extending) session.boxes = corner != null;
        }
        if (sample) {
            // Sampling another face changes the treatment, never the selected wall's anchor.
            if (session.anchor == null) session.anchor = p;
            var remembered = recall(c);
            setDraft(remembered != null ? new Draft(remembered,false) : defaults(c,"texture",true));
            ToolItem.rememberMode(player,session.settings.wheelMode());
        } else if (!extending) {
            session.anchor = corner == null ? p : corner.point();
            session.palettes.clear();
            resolveMode(mode,toggle);
        }
        return preview(request.action().equals("open") || request.action().equals("click"));
    }

    private Cell boxCell(Point p) {
        var at = pos(p);
        if (!loaded(at)) throw new IllegalStateException("Outside loaded world");
        var state = level.getBlockState(at);
        if (state.isAir() || !WorkshopStates.supported(state)) return EMPTY;
        return engine.withMembership(p,world.checkedMaterial(state));
    }

    private Cell read(Point p) { return engine.read(world,p); }
    private static BlockPos pos(Point p) { return new BlockPos(p.x(),p.y(),p.z()); }
    private boolean loaded(BlockPos p) { return level.isInWorldBounds(p) && level.hasChunkAt(p); }
    private boolean solid(Point p) {
        var at = pos(p);
        return loaded(at) && !level.getBlockState(at).getCollisionShape(level,at).isEmpty();
    }
    // Collision alone would close a window made from glass, panes or scaffolding.
    private boolean opaque(Point p) {
        var at = pos(p);
        //? if >=26.1 {
        return loaded(at) && level.getBlockState(at).isSolidRender();
        //?} else {
        /*return loaded(at) && level.getBlockState(at).isSolidRender(level, at);
        *///?}
    }

    private Draft editDraft(BrushSettings next, boolean remix) {
        validate(next);
        if (!session.settings.wheelMode().equals(next.wheelMode())) return new Draft(next,false);
        return new Draft(session.settings,session.automaticMix).edit(next,player.isCreative(),remix);
    }

    private Plan plan(BrushSettings settings) {
        var selection = session.selection;
        validate(settings);
        selection.checkReach(p -> ToolTarget.nearby(player,pos(p)));
        selection.check(this::read);
        if (settings.runoff()) selection = selection.filtered(this::opaque);
        var colors = Patterns.paint(selection.cells(),selection.normals(),settings,this::solid,this::opaque);
        var proposed = new LinkedHashMap<Point,String>();
        for (var entry : colors.entrySet()) {
            var point = entry.getKey();
            String before = selection.cells().get(point).block(), color = entry.getValue();
            if (before.equals(color)) continue;
            var face = direction(selection.normals().get(point));
            String after = WorkshopStates.encode(WorkshopStates.swatchState(before,color,face));
            if (!before.equals(after)) proposed.put(point,after);
        }
        return Planner.paint(settings.mode(),selection.cells(),proposed).map(Plan::roofsOnly).orElse(null);
    }

    private static Direction direction(Point normal) {
        for (Direction d : Direction.values()) {
            if (normal.x() == d.getStepX() && normal.y() == d.getStepY() && normal.z() == d.getStepZ()) return d;
        }
        throw new IllegalStateException("Invalid surface normal");
    }

    private String label() {
        return session.selection.label(session.boxes)+" · "+session.selection.cells().size()+" blocks";
    }

    // Automatic rows may place any color at the bottom of a stroke. Check the whole
    // footprint afresh. Explicit palettes still use the exact post-edit checks.
    private BrushPreview.Support paletteSupport() {
        boolean floor = true, clear = true;
        for (Point cell : session.selection.cells().keySet()) {
            var here = pos(cell);
            if (floor) {
                var below = here.below();
                floor = loaded(below) && !FallingBlock.isFree(level.getBlockState(below));
            }
            if (clear) {
                var above = here.above();
                clear = loaded(above) && level.getBlockState(above).isAir();
            }
            if (!floor && !clear) break;
        }
        return new BrushPreview.Support(floor, clear);
    }

    private BrushPreview preview(boolean open) {
        return preview(open,null);
    }

    private BrushPreview preview(boolean open, BrushPreset loaded) {
        session.offers.clear();
        var support = paletteSupport();
        if (session.automaticMix && session.settings.mix().stream().skip(1)
                .anyMatch(id -> !support.allows(WorkshopStates.block(Pigments.swatch(id))))) {
            var stable = new HashSet<>(Pigments.catalog(player.isCreative(), BrushSettings.Shape.ALL));
            stable.removeIf(id -> !support.allows(WorkshopStates.block(id)));
            setDraft(new Draft(session.settings.automaticPalette(player.isCreative(), stable), true));
        }
        Plan plan = null;
        String message = "";
        try {
            plan = plan(session.settings);
            if (plan == null) message = "No changes";
        } catch (IllegalStateException | IllegalArgumentException invalid) {
            message = PreviewService.reason(invalid);
        }
        var quote = PreviewService.prepare(world,tool,new PreviewService.Proposal(plan,Set.of(),Map.of(),message));
        var blocks = new LinkedHashMap<Point,String>();
        if (quote.plan() != null) for (var c : quote.plan().changes()) blocks.put(c.point(),c.after().block());
        session.revision = ++sequence;
        if (quote.retryable() != null) session.offers.offer(session.revision,quote.retryable());
        session.binding = PreviewBinding.capture(player,session.revision);
        var selection = session.selection;
        var anchor = selection.cells().entrySet().iterator().next();
        if (initializeSample && loaded == null) loaded = BrushPreset.sampled(session.settings);
        session.latest = new BrushPreview(session.revision,label(),session.settings,blocks,quote.costs(),
                BrushStock.visible(quote.stock(),quote.costs(),player.isCreative(),WorkshopStates.materials()),
                player.isCreative(),quote.message(),open,quote.blocked(),
                direction(selection.normals().get(anchor.getKey())), anchor.getValue().block(),support,session.requestPalette,loaded);
        // Even an identical client mix needs only one request per automatic draft.
        session.requestPalette = false;
        return session.latest;
    }

    private BrushPreview apply(long id) {
        Plan confirmed = session.offers.take(id);
        if (confirmed == null || session.revision != id)
            throw new IllegalStateException("Inspect the latest preview before painting");
        if (session.binding == null || !session.binding.valid(player,id))
            throw new IllegalStateException("Tool or game mode changed. Preview again");
        Plan current = plan(session.settings);
        if (current == null || !confirmed.equals(world.resolveConnections(current)))
            throw new IllegalStateException("The surface changed. Select again");
        PreviewService.checkSize(tool.tool,tool.tier,player.isCreative(),confirmed.changes().size());
        Map<UUID,BrushSettings> treatments = new HashMap<>();
        for (var change : confirmed.changes()) {
            var piece = change.after().piece();
            if (piece != null && piece.role() == Role.ROOF && session.selection.cells().containsKey(change.point()))
                treatments.put(piece.id(),session.settings);
        }
        engine.apply(player.getUUID(),player.isCreative(),world,PlayerMaterials.resolve(player),confirmed,treatments);
        remember();
        SESSIONS.remove(player);
        return null;
    }
}
