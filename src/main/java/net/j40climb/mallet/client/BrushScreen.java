package net.j40climb.mallet.client;

import com.mojang.blaze3d.platform.InputConstants;
import java.util.*;
import net.j40climb.mallet.client.BrushLayout.Square;
import static net.j40climb.mallet.client.BrushLayout.TILE;
import static net.j40climb.mallet.client.BrushLayout.SPRITE;
import static net.j40climb.mallet.client.BrushLayout.cell;
import java.util.function.Predicate;
import net.j40climb.mallet.BrushNetwork;
import net.j40climb.mallet.BrushMemory;
import net.minecraft.core.component.DataComponents;
import net.minecraft.world.item.component.CustomData;
import net.j40climb.mallet.brush.BrushColor;
import net.j40climb.mallet.brush.BrushPreset;
import net.j40climb.mallet.brush.BrushSettings;
import net.j40climb.mallet.WorkshopStates;
import net.j40climb.mallet.brush.BrushPreview;
import net.j40climb.mallet.client.BrushHistory.Section;
import static net.j40climb.mallet.client.BrushLayout.command;
import net.j40climb.mallet.brush.Pigments;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.components.EditBox;
//? if >=26.1 {
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.input.MouseButtonEvent;
//?}
import net.minecraft.network.chat.Component;

/** A non-pausing sidebar. Closing it leaves the selection locked. */
final class BrushScreen extends Screen {
    private static final int EDGE = BrushLayout.EDGE, WIDTH = BrushLayout.WIDTH - EDGE * 2, RIGHT = EDGE + WIDTH;
    private static final int PANEL = 0xff202020, LINE = 0xff474747, FACE = 0xff393939, HOVER = 0xff525252;
    private static final int ACCENT = 0xff8de3cc;
    private static final int TEXT = 0xfff5f5f5, QUIET = 0xffbcbcbc, RED = 0xffff9898;

    private record Hit(int x, int y, int width, int height, Runnable click, Runnable rightClick) {
        Hit(int x, int y, int width, int height, Runnable click) {
            this(x, y, width, height, click, null);
        }

        boolean over(double mx, double my) {
            return mx >= x && mx < x + width && my >= y && my < y + height;
        }
    }

    private SwatchFace swatches;
    private BrushColors browser;
    private EditBox search;
    private final Square clearQuery = new Square(RIGHT - TILE, BrushLayout.SEARCH_TOP - 1);
    private BrushSearch matches;
    private int lockOffset;
    private boolean stockOnly;
    private final Set<KeyMapping> heldMovement = new HashSet<>();
    private boolean windowActive;
    //? if neoforge {
    private final BrushMovementContext movementContext = new BrushMovementContext(
            () -> MalletWheelInput.screen(minecraft) == this && !search.isFocused());
    //?}
    private final List<Hit> hits = new ArrayList<>();
    private BrushPreview preview;
    private BrushDraft draft;
    private BrushPalette palette;
    private int targetSlot = -1;
    private boolean editingStops;
    private final BrushHistory history = new BrushHistory();
    private String tab, tip;
    private int mouseX, mouseY, page;
    private boolean dragging, materialsOpen;
    private boolean loadingPreset;
    private CustomData mixData;
    private final BrushPaletteList savedList = new BrushPaletteList();
    private int dragOffset = -1;
    private int awaiting;
    private List<String> costs = List.of();

    private final BrushRows rows;

    BrushScreen(BrushPreview preview, BrushRows rows) {
        super(Component.translatable("brush.block_and_brush.title"));
        this.rows = rows;
        refresh(preview);
        tab = "home";
    }

    void refresh(BrushPreview next) {
        boolean newSession = preview == null || next.open() && awaiting == 0;
        if (palette != null && (!preview.stock().equals(next.stock()) || preview.creative() != next.creative()
                || !swatches.matches(next))) {
            // Preserve the selected color group when only material counts change.
            if (preview.creative() != next.creative()
                    || stockOnly && !inStock(preview).equals(inStock(next))) browser = null;
        }
        preview = next;
        if (swatches == null || !swatches.matches(next)) {
            swatches = new SwatchFace(next, transparentBlocks());
            browser = null;
        }
        if (next.creative() && materialsOpen) back();
        costs = HudSupplies.orderedItems(next.creative(), next.costs(), next.stock()).toList();
        hits.clear();
        // Updates and replies are ordered. A -> B -> A must wait for the last A.
        if (awaiting > 0 && --awaiting > 0 && !next.open()) return;
        awaiting = 0;
        // Only the server can confirm a load. Identical treatments may have different pins.
        var beforeLoad = next.loaded() != null && !newSession ? new BrushHistory.Snapshot(draft, palette) : null;
        draft = new BrushDraft(next.settings());
        if (next.loaded() != null) {
            palette = rows.load(next.loaded(), !next.creative());
            if (newSession) history.begin(draft, palette);
            else history.rememberChanges(new BrushDraft(beforeLoad.settings()), beforeLoad.palette(),
                    new BrushHistory.Snapshot(draft, palette));
            open("home");
        } else if (newSession) {
            String source = Pigments.sampleItem(preview.source(), preview.creative());
            String start = WorkshopStates.materials().contains(source) ? source : draft.mix.getFirst();
            palette = rows.reopen(draft, start, !preview.creative());
            history.begin(draft, palette);
            if (rows.comparing()) lockOffset = rows.selected();
        } else {
            palette.sync(draft);
            if (targetSlot >= palette.colors.size()) targetSlot = palette.colors.size() - 1;
        }
        loadingPreset = false;
    }

    private void restore(BrushHistory.Snapshot snapshot) {
        rows.remember(new BrushDraft(snapshot.settings()), snapshot.palette());
        showSnapshot(snapshot);
    }

    private void showSnapshot(BrushHistory.Snapshot snapshot) {
        draft = new BrushDraft(snapshot.settings());
        palette = snapshot.palette();
        open("home");
        update("restore_preview");
    }

    private void change(Runnable edit) {
        change(Section.PALETTE, edit);
    }

    private void change(Section section, Runnable edit) {
        history.remember(section, draft, palette);
        edit.run();
        update();
    }

    private void update() {
        update("sidebar");
    }

    private void update(String action) {
        awaiting++;
        var settings = draft.settings();
        palette.sync(draft);
        if (!rows.comparing() || !action.equals("restore_preview")) rows.remember(draft, palette);
        BrushNetwork.send(action, preview.id(), settings, BrushClient.editorRequest(minecraft));
    }

    private void preset(String action, BrushPreset entry) {
        loadingPreset = action.equals("load");
        savedList.confirming = false;
        if (action.equals("keep")) savedList.open();
        awaiting++;
        BrushNetwork.preset(action, preview.id(), entry, BrushClient.editorRequest(minecraft));
    }

    private void apply() {
        BrushNetwork.send("apply", preview.id(), null, BrushClient.editorRequest(minecraft));
        onClose();
    }

    // Coordinates stay panel-relative across resizes. Preserve focus, caret and the full query.
    @Override protected void repositionElements() {
        hits.clear();
    }

    @Override protected void init() {
        var hint = Component.translatable("brush.block_and_brush.search");
        search = new EditBox(font, EDGE, BrushLayout.SEARCH_TOP, WIDTH, BrushLayout.SEARCH_HEIGHT, hint);
        search.setHint(hint);
        search.setMaxLength(96);
        search.setResponder(value -> {
            // Reserve the clear button immediately, even if typing and clicking share a frame.
            search.setWidth(WIDTH - (value.isEmpty() ? 0 : TILE));
            hits.clear();
            if (matches != null) matches.filter(value);
        });
    }

    private void open(String name) {
        clearSearch();
        targetSlot = -1;
        editingStops = false;
        materialsOpen = false;
        if (name.equals("mixes")) savedList.open();
        savedList.confirming = false;
        dragOffset = -1;
        tab = name;
        page = 0;
    }

    private void back() {
        if (savedList.confirming) {
            savedList.confirming = false;
        } else if (materialsOpen) {
            materialsOpen = false;
        } else if (!tab.equals("home")) open("home");
        else minimize();
    }

    private static String label(String key, Object... args) {
        return Component.translatable("brush.block_and_brush." + key, args).getString();
    }

    private String name(String id) {
        return swatches.item(id).getHoverName().getString();
    }

    private String fit(String value, int available) {
        return font.width(value) <= available ? value : font.plainSubstrByWidth(value, available - 7) + "…";
    }

    private void text(GuiGraphicsExtractor g, String value, int x, int y, int color) {
        //? if >=26.1 {
        g.text(font, value, x, y, color, false);
        //?} else {
        /*g.drawString(font, value, x, y, color, false);
        *///?}
    }

    private void center(GuiGraphicsExtractor g, String value, int x, int y, int color) {
        text(g, value, x - font.width(value) / 2, y, color);
    }

    private boolean region(int x, int y, int w, int h, Runnable action) {
        return region(x, y, w, h, action, null);
    }

    private boolean region(int x, int y, int w, int h, Runnable action, Runnable rightClick) {
        var hit = new Hit(x, y, w, h, action, rightClick);
        if (action != null || rightClick != null) hits.add(hit);
        return hit.over(mouseX, mouseY);
    }

    private boolean button(GuiGraphicsExtractor g, int x, int y, int w, int h, String text,
                           boolean active, Runnable action) {
        boolean hover = region(x, y, w, h, action);
        if (hover && action != null) g.fill(x, y, x + w, y + h, HOVER);
        if (active) g.fill(x, y, x + 1, y + h, ACCENT);
        if (!text.isEmpty()) {
            center(g, fit(text, w - 4), x + w / 2, y + (h - 8) / 2, action == null ? 0xff999999 : active ? ACCENT : TEXT);
            if (hover && font.width(text) > w - 4) tip = text;
        }
        return hover;
    }

    private boolean action(GuiGraphicsExtractor g, int x, int y, int w, String title, Runnable click) {
        return button(g, x, y, w, 17, title, false, click);
    }

    private boolean square(Square tile, Runnable click, Runnable remove) {
        return region(tile.x(), tile.y(), TILE, TILE, click, remove);
    }

    private void fillSquare(GuiGraphicsExtractor g, Square tile, int color) {
        g.fill(tile.x(), tile.y(), tile.x() + TILE, tile.y() + TILE, color);
    }

    private boolean icon(GuiGraphicsExtractor g, Square tile, BrushIcon glyph, Runnable click) {
        return icon(g, tile, glyph, click, 0);
    }

    private boolean icon(GuiGraphicsExtractor g, Square tile, BrushIcon glyph, Runnable click, int statusColor) {
        boolean hover = square(tile, click, null);
        if (hover && click != null) fillSquare(g, tile, HOVER);
        int ink = click == null ? 0xff888888 : hover ? ACCENT : TEXT;
        glyph.draw(g, tile.centerX(), tile.centerY(), statusColor == 0 ? ink : statusColor);
        return hover;
    }

    private void patternStrip(GuiGraphicsExtractor g, BrushPattern current) {
        int top = BrushLayout.PATTERN_HEADER;
        text(g, label("pattern"), EDGE, top + 5, TEXT);
        boolean toggle = current != BrushPattern.RANDOM && current != BrushPattern.SOLID;
        if (toggle && icon(g, command(top, 2), draft.smooth ? BrushIcon.SMOOTH : BrushIcon.GRAIN,
                awaiting == 0 ? () -> change(Section.PATTERN, () -> draft.smooth = !draft.smooth) : null,
                draft.smooth ? 0 : ACCENT))
            tip = label(draft.smooth ? "noise_off" : "noise_on");
        boolean shuffle = current == BrushPattern.RANDOM || current == BrushPattern.BLEND
                || current == BrushPattern.PATCHES || toggle && !draft.smooth;
        if (shuffle && icon(g, command(top, 1), BrushIcon.SHUFFLE,
                awaiting == 0 ? () -> change(Section.PATTERN, () -> draft.seed++) : null))
            tip = label(draft.smooth && toggle ? "shuffle_layout" : "shuffle_noise");
        undo(g, top, Section.PATTERN);
        for (BrushPattern goal : BrushPattern.STRIP) {
            var tile = cell(goal.ordinal(), BrushLayout.PATTERN_TOP);
            boolean active = current == goal;
            boolean hover = square(tile, active || awaiting > 0 ? null :
                    () -> change(Section.PATTERN, () -> draft.pattern(goal)), null);
            if (active || hover) fillSquare(g, tile, active ? ACCENT : TEXT);
            goal.draw(g, tile.iconX(), tile.iconY());
            if (hover) tip = label(goal.labelKey());
        }
    }

    private void undo(GuiGraphicsExtractor g, int top, Section section) {
        boolean ready = awaiting == 0 && !rows.comparing() && history.hasPrevious(section);
        if (icon(g, command(top, 0), BrushIcon.UNDO,
                ready ? () -> restore(history.previous(section, draft, palette)) : null))
            tip = label(section == Section.PATTERN ? "undo_pattern" : "undo_palette");
    }

    private void paletteHeader(GuiGraphicsExtractor g) {
        int top = BrushLayout.PALETTE_HEADER;
        text(g, label("palette"), EDGE, top + 5, TEXT);
        boolean canRoll = !emptyInventory() && BrushLayout.canShuffleColors(palette);
        if (icon(g, command(top, 2), BrushIcon.SHUFFLE, awaiting == 0 && canRoll ? this::shuffleColors : null))
            tip = label(canRoll ? "shuffle_palette" : emptyInventory() ? "palette_empty" : "no_free_shades");
        undo(g, top, Section.PALETTE);
        var filter = command(top, 1);
        boolean enabled = transparentBlocks();
        if (icon(g, filter, BrushIcon.TRANSPARENT, awaiting == 0 ? this::toggleTransparent : null,
                enabled ? ACCENT : 0))
            tip = label(enabled ? "transparent_on" : "transparent_off") + "\n" + label("transparent_hint");
    }

    private void slotBackground(GuiGraphicsExtractor g, Square tile, boolean hover) {
        g.fill(tile.iconX(), tile.iconY(), tile.iconX() + SPRITE, tile.iconY() + SPRITE, hover ? HOVER : FACE);
    }

    private void stopRow(GuiGraphicsExtractor g, int top, boolean editor) {
        for (int i = 0; i < BrushSettings.MAX_MIX; i++) {
            var tile = cell(i, top);
            if (i >= palette.colors.size()) {
                slotBackground(g, tile, false);
                continue;
            }
            int slot = i;
            String pin = palette.locked.get(i);
            boolean hover = square(tile, awaiting > 0 ? null : () -> {
                if (editor) target(slot);
                else openEditor(slot, true);
            }, pin == null || awaiting > 0 ? null : () -> clearStop(slot));
            if (pin == null) {
                slotBackground(g, tile, hover);
                center(g, "A", tile.centerX(), tile.centerY() - 4, hover ? TEXT : 0xffb8b8b8);
            } else swatches.draw(g, pin, tile.iconX(), tile.iconY(), SPRITE);
            boolean selected = editor && targetSlot == i;
            if (selected || hover) outline(g, tile.x(), tile.y(), TILE, TILE, selected ? ACCENT : TEXT);
            if (hover) tip = pin == null ? label("automatic_slot") + "\n" + label("choose_stop")
                    : name(pin) + "\n" + label("edit_stop") + "\n" + label("clear_stop");
        }
    }

    private void clearStop(int slot) {
        change(() -> palette.clearStop(draft, slot, available(), preview.creative(), swatches));
        if (editingStops) target(targetSlot);
    }

    private void workingRow(GuiGraphicsExtractor g) {
        stopRow(g, BrushLayout.STOPS_TOP, false);
        paletteStrip(g, palette.colors, BrushLayout.WORKING_TOP + TILE / 2, Strip.ACTIVE, null);
    }

    private void shuffleColors() {
        var next = palette.copy();
        var treatment = new BrushDraft(draft.settings());
        var stock = available();
        if (!next.prepareMatches(stock, preview.creative(), swatches)) return;
        if (!next.shuffle(treatment, stock, preview.creative(), swatches)) return;
        history.remember(Section.PALETTE, draft, palette);
        palette = next;
        draft = treatment;
        update();
    }

    private int lockCapacity() {
        return Math.max(1, (panelHeight() - BrushLayout.FOOTER - BrushLayout.LOCKS_TOP) / BrushLayout.ROW_STEP);
    }

    private int lockedRows(GuiGraphicsExtractor g) {
        int top = BrushLayout.LOCKS_TOP - 24;
        int capacity = lockCapacity();
        lockOffset = Math.clamp(lockOffset, 0, Math.max(0, rows.size() - capacity));
        g.fill(EDGE, top, RIGHT, top + 1, LINE);
        int header = BrushLayout.LOCKS_HEADER;
        text(g, label("locked_looks", rows.size()), EDGE, header + 5, TEXT);
        boolean locked = rows.contains(draft.settings(), palette);
        if (icon(g, command(header, 0), locked ? BrushIcon.LOCKED : BrushIcon.UNLOCKED,
                locked || awaiting > 0 ? null : () -> {
                    rows.lock(draft, palette);
                    lockOffset = Math.max(0, rows.size() - lockCapacity());
                })) tip = label(locked ? "already_locked" : "lock_hint");
        if (rows.comparing() && icon(g, command(header, 1), BrushIcon.BACK,
                awaiting == 0 ? () -> showSnapshot(rows.compare(rows.selected())) : null)) tip = label("return_draft");
        if (rows.size() > capacity) {
            icon(g, command(header, 3), BrushIcon.LEFT, lockOffset == 0 ? null : () -> lockOffset--);
            icon(g, command(header, 2), BrushIcon.RIGHT, lockOffset + capacity >= rows.size() ? null : () -> lockOffset++);
        }
        int visible = Math.min(capacity, rows.size() - lockOffset);
        for (int i = 0; i < visible; i++) lockedRow(g, lockOffset + i, BrushLayout.LOCKS_TOP + i * BrushLayout.ROW_STEP);
        return BrushLayout.LOCKS_TOP + visible * BrushLayout.ROW_STEP;
    }

    private void lockedRow(GuiGraphicsExtractor g, int index, int top) {
        var saved = rows.get(index);
        var pattern = BrushPattern.of(saved.settings().mode(), saved.settings().pattern());
        var colors = saved.palette().colors;
        boolean selected = index == rows.selected();
        int left = BrushLayout.LOCK_LEFT, right = BrushLayout.LOCK_RIGHT;
        boolean over = region(left, top, right - left, BrushLayout.ROW_HEIGHT, null);
        boolean ready = awaiting == 0;
        var star = cell(BrushLayout.firstAction(colors.size()), top + 1);
        if (region(left, top, star.x() - left, BrushLayout.ROW_HEIGHT,
                ready ? () -> showSnapshot(rows.compare(index)) : null))
            tip = label(pattern.labelKey()) + " · " + label(selected ? "return_draft" : "try_palette");
        if (selected) outline(g, left, top, right - left, BrushLayout.ROW_HEIGHT, ACCENT);

        // Clip the displayed strip before drawing actions so even translucent pixels
        // or item models cannot bleed into them. The underlying palette stays intact.
        int shown = over ? Math.min(colors.size(), BrushLayout.firstAction(colors.size())) : colors.size();
        swatches.drawStrip(g, colors.subList(0, shown), top + BrushLayout.ROW_HEIGHT / 2, null);
        if (!over || colors.size() < BrushLayout.firstAction(colors.size()))
            rowPattern(g, pattern, colors.size(), top + 1);
        if (!over) return;

        syncSavedPalettes();
        var entry = new BrushPreset(saved.settings(), saved.palette().controls());
        var save = saveAction("keep_locked", entry);
        g.fill(star.x(), star.y(), star.x() + 3 * TILE, star.y() + TILE, FACE);
        if (icon(g, star, BrushIcon.STAR, save.click(), save.saved() ? 0xffffd36a : 0))
            tip = label(save.hint());
        var edit = star.next();
        if (icon(g, edit, BrushIcon.PENCIL, !ready ? null : () -> {
            if (!selected) showSnapshot(rows.compare(index));
            openEditor(0);
        })) tip = label("edit_palette");
        if (icon(g, edit.next(), BrushIcon.CLOSE, ready ? () -> rows.remove(index) : null))
            tip = label("remove_lock");
    }

    private void rowPattern(GuiGraphicsExtractor g, BrushPattern pattern, int count, int top) {
        // A full nine-swatch row still names the pattern in its tooltip.
        if (count == BrushSettings.MAX_MIX) return;
        var tile = cell(count, top);
        pattern.draw(g, tile.iconX(), tile.iconY());
    }

    private enum Strip { ACTIVE, EDIT, SAVED }

    private void paletteStrip(GuiGraphicsExtractor g, List<String> colors, int centerY, Strip use,
                              BrushPreset.Controls saved) {
        boolean editable = use != Strip.SAVED;
        swatches.drawStrip(g, colors, centerY, (i, id, tile, available) -> {
            if (!available) {
                if (button(g, tile.x(), tile.y(), TILE, TILE, "?", false, null)) tip = label("missing_mix", id);
                return;
            }
            int x = tile.iconX(), y = tile.iconY(), size = SPRITE;
            boolean pinned = use == Strip.SAVED ? saved != null && saved.pinned(i) : palette.locked.containsKey(i);
            if (pinned && use != Strip.ACTIVE) {
                g.fill(x + size - 7, y, x + size, y + 7, PANEL);
                g.fill(x + size - 6, y + 1, x + size - 1, y + 4, ACCENT);
                g.fill(x + size - 4, y + 4, x + size - 3, y + 6, ACCENT);
            }
            boolean editor = use == Strip.EDIT;
            Runnable click = switch (use) {
                case ACTIVE -> awaiting == 0 ? () -> openEditor(i) : null;
                case EDIT -> i == targetSlot ? this::togglePin : () -> target(i);
                case SAVED -> null;
            };
            boolean removable = editable && colors.size() > 1;
            boolean over = square(tile, click, removable && awaiting == 0 ? () -> removeSwatch(i) : null);
            if (editor && i == targetSlot || use == Strip.ACTIVE && over)
                outline(g, tile.x(), tile.y(), TILE, TILE, editor ? ACCENT : TEXT);
            if (over) {
                tip = name(id);
                if (!preview.creative()) tip += " · " + label("stock", preview.stock().getOrDefault(Pigments.swatch(id), 0));
                if (editor && i == targetSlot) tip += "\n" + label(pinned ? "palette_unpin" : "palette_pin");
                else if (use == Strip.ACTIVE || editor) tip += "\n" + label("target_swatch");
                if (removable) tip += "\n" + label("remove_swatch");
                if (pinned) tip += "\n" + label("pinned");
            }
        });
        if (!editable) return;
        int end = colors.size();
        for (int i = end; i < BrushSettings.MAX_MIX; i++) {
            var tile = cell(i, centerY - TILE / 2);
            boolean hover = square(tile, awaiting == 0 ? () -> {
                if (use == Strip.ACTIVE) openEditor(end);
                else target(end);
            } : null, null);
            slotBackground(g, tile, hover);
            if (use == Strip.EDIT && i == end && targetSlot == end)
                outline(g, tile.x(), tile.y(), TILE, TILE, ACCENT);
            if (hover) tip = label("add_swatch");
        }
    }

    private static void outline(GuiGraphicsExtractor g, int x, int y, int width, int height, int tint) {
        int right = x + width, bottom = y + height;
        g.fill(x, y, right, y + 1, tint);
        g.fill(x, bottom - 1, right, bottom, tint);
        g.fill(x, y + 1, x + 1, bottom - 1, tint);
        g.fill(right - 1, y + 1, right, bottom - 1, tint);
    }

    private void removeSwatch(int index) {
        change(() -> palette.removeSlot(draft, index));
        if (targetSlot < 0) return;
        clearSearch();
        if (targetSlot > index) targetSlot--;
        else if (targetSlot == index) targetSlot = Math.min(index, palette.colors.size() - 1);
        target(targetSlot);
    }

    private boolean emptyInventory() {
        return palette.inventory && preview.stock().isEmpty();
    }

    List<String> workingColors() { return palette.colors; }
    int lockedCount() { return rows.size(); }
    List<String> lockedColors(int index) { return rows.get(index).palette().colors; }
    int selectedLock() { return rows.selected(); }
    boolean pinned(int index) { return palette.locked.containsKey(index); }
    int paletteSize() { return palette.steps; }

    private void home(GuiGraphicsExtractor g) {
        BrushPattern current = BrushPattern.of(draft);
        patternStrip(g, current);
        paletteHeader(g);
        workingRow(g);
        costs(g, lockedRows(g));
    }

    boolean transparentBlocks() { return BrushClient.preferences().transparent(); }

    private void toggleTransparent() {
        BrushClient.preferences().toggleTransparent();
        swatches = new SwatchFace(preview, transparentBlocks());
        browser = null;
        if (rows.comparing() || rows.contains(draft.settings(), palette) || emptyInventory()) return;
        var next = palette.copy();
        if (!next.prepareMatches(available(), preview.creative(), swatches)) return;
        history.remember(Section.PALETTE, draft, palette);
        palette = next;
        palette.generate(draft, available(), preview.creative(), swatches);
        update();
    }

    String colorBase() { return palette.anchor(true); }
    int editingSwatch() { return targetSlot; }
    boolean editingAutomatic() { return editingStops; }

    private void target(int index) {
        targetSlot = index;
        if (!emptyInventory() && !colors().empty()) revealGroup();
    }

    private String colorTarget() {
        return targetSlot < 0 || targetSlot == palette.colors.size() ? colorBase() : palette.colors.get(targetSlot);
    }

    int selectedColorSlot() { return colors().selectedSlot(); }
    String colorBlock(int index) { return colors().block(index); }

    private BrushColors colors() {
        String base = colorTarget();
        if (browser == null || stockOnly != palette.inventory || !browser.canSelect(base)) {
            stockOnly = palette.inventory;
            browser = new BrushColors(base, available(), preview.creative(), swatches);
            matches = null;
        }
        browser.select(base);
        return browser;
    }

    private void startWith(String id, boolean jump) {
        clearSearch();
        var color = colors().primary(id);
        if (!jump) browser.selectVisible(id);
        if (editingStops) {
            if (!id.equals(palette.locked.get(targetSlot)) || palette.pick().forFace(id) != color)
                change(() -> palette.setStop(draft, targetSlot, id, color, available(), preview.creative(), swatches));
        } else if (palette.changesSlot(targetSlot, id, color)) {
            change(() -> palette.paintSlot(draft, targetSlot, id, color));
        }
        if (jump) revealGroup();
    }

    String atlasBlock(int index) {
        var block = colors().atlas(index);
        return block == null ? null : block.id();
    }

    int atlasX(int slot) { return colors().columns().x(slot); }
    int atlasWidth(int slot) { return colors().columns().width(slot); }
    int atlasRows() { return colors().rows(); }
    int colorSlots() { return colors().column().size(); }
    int colorGroup(String id) { return colors().group(id); }
    int secondaryColorColumn(String id) { return colors().secondaryColumn(id); }
    int activeColorGroup() { return colors().highlighted(); }
    List<String> colorMembers(int index) { return colors().members(index); }
    int colorGroup(String id, BrushColor role) { return colors().group(id, role); }
    Pigments.Tone colorTone(int index) { return colors().tone(index); }
    Pigments.Tone atlasTone(int index) { return colors().atlas(index).tone(); }

    int colorSize() { return BrushLayout.TILE; }
    int colorX(int slot) {
        return searchText().isBlank() ? column().x(slot) : cell(slot % BrushColors.SIDE, 0).x();
    }
    int colorY(int slot) {
        return searchText().isBlank() ? column().y(slot) : matches.y(slot);
    }

    private int gridBottom() { return BrushLayout.divider(panelHeight()); }

    private BrushColumn column() {
        var colors = colors();
        var column = colors.column();
        column.view.resize(panelHeight(), colors.rows());
        return column;
    }

    int clusterScroll() { return column().view.offset(); }
    int clusterMaxScroll() { return column().view.maximum(); }

    private void revealGroup() {
        var colors = colors();
        colors.focusPrimary();
        colors.column().view.resize(panelHeight(), colors.rows());
        colors.reveal();
    }

    private void colorTile(GuiGraphicsExtractor g, BrushLayout.GridScroll view, String id, int x, int y,
                           boolean base, Runnable action) {
        var tile = new Square(x, y);
        int top = Math.max(y, view.top());
        int bottom = Math.min(y + TILE, gridBottom());
        if (bottom <= top) return;
        boolean hover = region(x, top, TILE, bottom - top, action);
        fillSquare(g, tile, base ? ACCENT : hover ? TEXT : FACE);
        swatches.draw(g, id, tile.iconX(), tile.iconY(), SPRITE);
        if (hover) tip = name(id);
    }

    String searchText() { return search == null ? "" : search.getValue(); }
    String searchResult(int slot) { return matches == null ? null : matches.result(slot); }

    private void clearSearch() {
        if (search == null) return;
        if (search.isFocused()) setFocused(null);
        if (!searchText().isEmpty()) search.setValue("");
    }

    private void searchField(GuiGraphicsExtractor g) {
        boolean clear = !searchText().isEmpty();
        //? if >=26.4 {
        /*search.extractRenderState(g);
        *///?} else if >=26.1 {
        search.extractRenderState(g, mouseX, mouseY, 0);
        //?} else {
        /*search.render(g, mouseX, mouseY, 0);
        *///?}
        if (clear && icon(g, clearQuery, BrushIcon.CLOSE, this::clearSearch))
            tip = label("clear_search");
    }

    private void searchResults(GuiGraphicsExtractor g, BrushColors colors) {
        if (matches == null) {
            matches = new BrushSearch(colors.choices(), this::name);
            matches.filter(searchText());
        }
        matches.view.resize(panelHeight(), colors.rows());
        if (matches.rows() == 0) {
            text(g, label("no_results"), EDGE, matches.view.top() + 6, QUIET);
            return;
        }
        String target = colorTarget();
        for (int i = 0; matches.y(i) < gridBottom(); i++) {
            String id = matches.result(i);
            if (id == null) break;
            colorTile(g, matches.view, id, colorX(i), colorY(i), id.equals(target),
                    () -> startWith(id, true));
        }
    }

    private void gridScrollBar(GuiGraphicsExtractor g, BrushLayout.GridScroll view) {
        int scroll = view.offset(), content = view.content(), height = view.height();
        if (content <= height) return;
        int top = view.top() + height * scroll / content;
        int bottom = view.top() + height * (scroll + height) / content;
        g.fill(RIGHT - 1, view.top(), RIGHT + 1, gridBottom(), LINE);
        g.fill(RIGHT - 1, top, RIGHT + 1, bottom, QUIET);
    }

    private void colorPage(GuiGraphicsExtractor g) {
        searchField(g);
        if (emptyInventory() || colors().empty()) {
            text(g, label("no_choices"), EDGE, BrushLayout.ATLAS_TOP, QUIET);
            return;
        }
        var colors = colors();
        var columns = colors.columns();
        int selected = colors.highlighted();
        int height = Math.min(12, 48 / Math.max(1, colors.rows()));
        for (int i = 0; i < colors.rows() * BrushAtlas.COLUMNS; i++) {
            var block = colors.atlas(i);
            if (block == null) continue;
            int x = columns.x(i), width = columns.width(i);
            int y = BrushLayout.ATLAS_TOP + (i / BrushAtlas.COLUMNS) * height;
            boolean over = region(x, y, width, height, () -> startWith(block.id(), true));
            if (over) tip = name(block.id());
            if (over || i == selected) g.fill(x, y, x + width, y + height, over ? TEXT : ACCENT);
            int inset = i == selected ? 2 : over ? 1 : 0;
            if (i == selected) g.fill(x + 1, y + 1, x + width - 1, y + height - 1, PANEL);
            g.fill(x + inset, y + inset, x + width - inset, y + height - inset, 0xff000000 | block.tone().rgb());
        }
        boolean searching = !searchText().isBlank();
        g.enableScissor(EDGE, BrushLayout.gridTop(colors.rows()), RIGHT, gridBottom());
        if (searching) searchResults(g, colors);
        else hueGrid(g, colors);
        g.disableScissor();
        gridScrollBar(g, searching ? matches.view : colors.column().view);
    }

    private void hueGrid(GuiGraphicsExtractor g, BrushColors colors) {
        var column = column();
        int first = column.view.offset() / colorSize() * BrushColors.SIDE;
        for (int slot = first; slot < column.size() && column.y(slot) < gridBottom(); slot++) {
            String id = column.id(slot);
            if (id == null) continue;
            colorTile(g, column.view, id, column.x(slot), column.y(slot), slot == colors.selectedSlot(),
                    () -> startWith(id, false));
        }
    }

    private void openEditor(int slot) {
        openEditor(slot, false);
    }

    private void openEditor(int slot, boolean automatic) {
        open("palette_edit");
        editingStops = automatic;
        target(slot);
    }

    private void paletteEdit(GuiGraphicsExtractor g) {
        heading(g, label("edit_block"));
        if (editingStops) stopRow(g, 47, true);
        else paletteStrip(g, palette.colors, 56, Strip.EDIT, null);
        colorPage(g);
    }

    private void heading(GuiGraphicsExtractor g, String title) {
        if (icon(g, cell(0, 24), BrushIcon.BACK, this::back)) tip = label("back");
        text(g, fit(title, WIDTH - TILE - 4), EDGE + TILE + 4, 29, TEXT);
    }

    private Set<String> available() {
        return palette.inventory ? inStock(preview) : Set.of();
    }

    private static Set<String> inStock(BrushPreview preview) {
        var available = new HashSet<String>();
        preview.stock().forEach((id, count) -> { if (count > 0) available.add(id); });
        return available;
    }

    @Override public void tick() {
        boolean active = minecraft.isWindowActive();
        if (windowActive && !active) releaseMovement();
        windowActive = active;
        if (!swatches.current()) {
            hits.clear();
            swatches = new SwatchFace(preview, transparentBlocks());
            browser = null;
        }
    }

    private void togglePin() {
        history.remember(Section.PALETTE, draft, palette);
        palette.toggle(targetSlot);
        rows.remember(draft, palette);
    }

    private int paginate(GuiGraphicsExtractor g, int count, int capacity) {
        int last = Math.max(0, (count - 1) / capacity);
        page = Math.clamp(page, 0, last);
        if (last == 0) return 0;
        int y = panelHeight() - BrushLayout.PAGER;
        icon(g, cell(0, y), BrushIcon.LEFT, page == 0 ? null : () -> page--);
        icon(g, cell(3, y), BrushIcon.RIGHT, page == last ? null : () -> page++);
        center(g, (page + 1) + " / " + (last + 1), EDGE + 2 * TILE, y + 5, QUIET);
        return page * capacity;
    }

    private void costs(GuiGraphicsExtractor g, int contentEnd) {
        int capacity = BrushLayout.costRows(panelHeight(), contentEnd, materialsOpen);
        if (materialsOpen) heading(g, label("materials"));
        if (capacity == 0 || costs.isEmpty()) return;
        int start = materialsOpen ? paginate(g, costs.size(), capacity) : 0;
        int rows = Math.min(costs.size() - start, capacity);
        int top = materialsOpen ? 68 : panelHeight() - BrushLayout.FOOTER - 14 - rows * 18;
        if (!materialsOpen) g.fill(EDGE, top - 5, RIGHT, top - 4, LINE);
        text(g, label("material"), EDGE, top, QUIET);
        String spend = label("spend");
        text(g, spend, RIGHT - font.width(spend), top, QUIET);
        for (int i = 0; i < rows; i++) {
            String id = costs.get(start + i);
            int y = top + 12 + i * 18;
            int amount = preview.costs().get(id);
            int missing = BrushDraft.missing(preview, id);
            String number = amount < 0 ? label("refund", -amount) : amount + "/" + preview.stock().getOrDefault(id, 0);
            int numberWidth = font.width(number);
            String full = name(id);
            swatches.draw(g, id, EDGE, y, 16);
            text(g, fit(full, WIDTH - 23 - numberWidth), EDGE + 20, y + 4, TEXT);
            text(g, number, RIGHT - numberWidth, y + 4, missing > 0 ? RED : TEXT);
            if (region(EDGE, y, WIDTH, 18, null))
                tip = full + (missing > 0 ? " · " + label("missing", missing) : "");
        }
    }

    private record SaveAction(boolean saved, String hint, Runnable click) {}

    private SaveAction saveAction(String action, BrushPreset entry) {
        if (savedList.contains(entry)) return new SaveAction(true, "saved", null);
        if (savedList.size() >= BrushMemory.MAX_MIXES) return new SaveAction(false, "mixes_full_hint", null);
        return new SaveAction(false, "save_hint", awaiting == 0 ? () -> preset(action, entry) : null);
    }

    private void syncSavedPalettes() {
        // The held stack already syncs on save and delete. Decode only when its data changes.
        var brush = minecraft.player.getMainHandItem();
        var data = brush.get(DataComponents.CUSTOM_DATA);
        if (data != mixData) {
            mixData = data;
            savedList.update(BrushMemory.entries(brush));
        }
    }

    private void savedPalettes(GuiGraphicsExtractor g) {
        heading(g, label("mixes"));
        syncSavedPalettes();
        boolean ready = awaiting == 0;
        var saved = savedList.visibleSelection();
        if (savedList.size() == 0) {
            text(g, label("empty_mix"), EDGE, 127, TEXT);
            text(g, label("save_first"), EDGE, 144, QUIET);
        }
        for (int i = savedList.first(); i < savedList.end(); i++) {
            savedRow(g, i, savedList.get(i) == saved, ready);
        }
        if (savedList.size() > BrushPaletteList.ROWS) {
            int top = savedList.thumbTop(), height = savedList.thumbHeight();
            g.fill(RIGHT - 3, BrushPaletteList.TOP, RIGHT, BrushPaletteList.TOP + BrushPaletteList.HEIGHT, LINE);
            g.fill(RIGHT - 3, top, RIGHT, top + height, QUIET);
            region(RIGHT - 4, BrushPaletteList.TOP, 4, BrushPaletteList.HEIGHT, ready ? () -> {
                dragOffset = mouseY >= top && mouseY < top + height ? mouseY - top : height / 2;
                savedList.drag(mouseY - dragOffset);
            } : null);
        }

        g.fill(EDGE, 218, RIGHT, 219, LINE);
        String missing = saved == null ? null : WorkshopStates.unavailable(saved);
        if (action(g, EDGE, 224, 81, label("load"), ready && saved != null && missing == null
                ? () -> preset("load", saved) : null))
            tip = missing != null ? label("missing_mix", missing) : label("load_hint");
        var save = saveAction("keep", new BrushPreset(preview.settings(), palette.controls()));
        if (action(g, EDGE + 85, 224, 81, label("keep"), save.click())) tip = label(save.hint());
        if (savedList.confirming && saved != null) {
            text(g, label("delete_question"), EDGE, 247, TEXT);
            action(g, EDGE, 259, 81, label("no_delete"), () -> savedList.confirming = false);
            action(g, EDGE + 85, 259, 81, label("delete"), ready ? () -> preset("delete_mix", saved) : null);
        } else if (action(g, EDGE, 259, WIDTH, label("delete_mix"), ready && saved != null
                ? () -> savedList.confirming = true : null)) tip = label("delete_hint");
    }

    private void savedRow(GuiGraphicsExtractor g, int index, boolean selected, boolean ready) {
        int y = BrushPaletteList.TOP + (index - savedList.first()) * BrushPaletteList.STRIDE;
        var entry = savedList.get(index);
        var settings = entry.settings();
        var pattern = BrushPattern.of(settings.mode(), settings.pattern());
        if (button(g, BrushLayout.LOCK_LEFT, y, BrushLayout.GRID_WIDTH + 1, 26, "", selected, ready ? () -> savedList.select(index) : null))
            tip = label(pattern.labelKey()) + "\n" + label("saved_noise", Long.toString(settings.seed()));
        paletteStrip(g, settings.paletteStrip(), y + 13, Strip.SAVED, entry.controls());
        rowPattern(g, pattern, settings.mix().size(), y + 13 - TILE / 2);
    }

    private void headerTitle(GuiGraphicsExtractor g, int titleWidth) {
        String title = preview.label();
        String header = font.width(title) > titleWidth && title.endsWith(" blocks")
                ? title.substring(0, title.length() - " blocks".length()) : title;
        if (font.width(header) > titleWidth && title.contains(" · "))
            header = title.substring(title.lastIndexOf(" · ") + 3);
        text(g, fit(header, titleWidth), EDGE, 8, TEXT);
        if (region(EDGE, 4, titleWidth, 16, null)) tip = title;
    }

    private int materialsButton(GuiGraphicsExtractor g, boolean header) {
        String title = label("materials") + "  >";
        int width = Math.min(WIDTH / 2, font.width(title) + 8);
        int x = header ? RIGHT - 20 - width : EDGE;
        int y = header ? 4 : panelHeight() - BrushLayout.FOOTER;
        if (button(g, x, y, width, header ? 16 : 17, title, false, () -> {
            materialsOpen = true;
            page = 0;
        })) tip = label("materials_hint");
        return width + 4;
    }

    private void footer(GuiGraphicsExtractor g, boolean editing, int titleWidth) {
        int y = panelHeight() - BrushLayout.FOOTER;
        boolean pending = awaiting > 0;
        int missing = BrushDraft.missing(preview);
        boolean ready = !pending && preview.message().isBlank() && missing == 0 && !preview.blocks().isEmpty();
        String message = pending ? label("pending")
                : !preview.message().isBlank() ? preview.message() :
                missing != 0 ? label("missing", missing)
                : tab.equals("home") && emptyInventory() ? label("palette_empty")
                : tab.equals("home") && new HashSet<>(palette.colors).size() < palette.colors.size()
                ? label("palette_limited") : "";
        int space = editing ? titleWidth : WIDTH;
        if (!editing && !preview.creative() && !materialsOpen) space -= materialsButton(g, false);
        if (!message.isEmpty()) {
            String status = fit(message, space);
            text(g, status, editing ? EDGE : RIGHT - space, editing ? 8 : y + 4, pending ? QUIET : RED);
            if (region(editing ? EDGE : RIGHT - space, editing ? 4 : y, space, 16, null)) tip = message;
        } else if (editing) {
            headerTitle(g, titleWidth);
        }
        int divider = BrushLayout.divider(panelHeight());
        g.fill(EDGE, divider, RIGHT, divider + 1, LINE);
        int top = y + 27;
        int resetWidth = 65;
        if (button(g, EDGE, top, resetWidth, 17, label("reset"), false,
                !pending && history.canReset() ? () -> restore(history.reset(draft, palette)) : null))
            tip = label("reset_hint");
        int left = EDGE + resetWidth + 4;
        boolean hover = region(left, top, RIGHT - left, 17, ready ? this::apply : null);
        if (hover && ready) g.fill(left, top, RIGHT, top + 17, ACCENT);
        center(g, fit(label("apply", preview.blocks().size()), RIGHT - left - 4),
                (left + RIGHT) / 2, top + 5, !ready ? QUIET : hover ? PANEL : ACCENT);
        if (hover) tip = !ready && !message.isEmpty() ? message : label("apply_hint");
    }

    BrushPreview preview() { return preview; }

    // Keep the crosshair visible even at the minimum GUI width.
    float scale() {
        return BrushLayout.scale(width, height);
    }

    int panelHeight() {
        return Math.max(BrushLayout.MIN_HEIGHT, (int) (height / scale()));
    }

    @Override
    //? if >=26.4 {
    /*public void extractBackground(GuiGraphicsExtractor g) {}
    @Override public void extractRenderState(GuiGraphicsExtractor g) {
        int x = g.mouseX(), y = g.mouseY();
    *///?} else {
    //? if >=26.1 {
    public void extractBackground(GuiGraphicsExtractor g, int x, int y, float tick) {}
    //?} else {
    /*public void renderBackground(GuiGraphicsExtractor g, int x, int y, float tick) {}
    *///?}
    @Override public void extractRenderState(GuiGraphicsExtractor g, int x, int y, float tick) {
    //?}
        mouseX = (int) (x / scale());
        mouseY = (int) (y / scale());
        tip = null;
        hits.clear();
        //? if >=26.1 {
        g.pose().pushMatrix().scale(scale(), scale());
        //?} else {
        /*g.pose().pushPose();
        g.pose().scale(scale(), scale(), 1);
        *///?}
        g.fill(0, 0, RIGHT + EDGE, panelHeight(), PANEL);
        g.fill(RIGHT + EDGE - 1, 0, RIGHT + EDGE, panelHeight(), LINE);
        boolean main = !materialsOpen && tab.equals("home");
        String palettes = label("mixes");
        int buttonWidth = Math.min(100, font.width(palettes) + 8);
        int titleWidth = WIDTH - 20 - (main ? buttonWidth + 4 : 0);
        if (main && button(g, RIGHT - 20 - buttonWidth, 4, buttonWidth, 16, palettes, false,
                awaiting == 0 ? () -> open("mixes") : null)) tip = label("mixes_hint");
        boolean editing = !materialsOpen && tab.equals("palette_edit");
        if (editing && !preview.creative()) titleWidth -= materialsButton(g, true);
        if (!editing) headerTitle(g, titleWidth);
        if (icon(g, new Square(RIGHT - TILE, 3), BrushIcon.CLOSE, this::minimize)) tip = label("close");
        g.fill(EDGE, 21, RIGHT, 22, LINE);
        if (materialsOpen) costs(g, 0);
        else switch (tab) {
            case "home" -> home(g);
            case "mixes" -> savedPalettes(g);
            case "palette_edit" -> paletteEdit(g);
        }
        footer(g, editing, titleWidth);
        if (tip != null) {
            String[] lines = tip.split("\n");
            int tx = RIGHT + EDGE + 6, ty = Math.clamp(mouseY, 4, panelHeight() - 5 - 11 * lines.length);
            int available = (int)(width / scale()) - tx - 10;
            int longest = 0;
            for (int i = 0; i < lines.length; i++) {
                lines[i] = fit(lines[i], available);
                longest = Math.max(longest, font.width(lines[i]));
            }
            g.fill(tx, ty - 3, tx + longest + 8, ty + 11 * lines.length + 1, PANEL);
            for (int i = 0; i < lines.length; i++) text(g, lines[i], tx + 4, ty + 11 * i, TEXT);
        }
        //? if >=26.1 {
        g.pose().popMatrix();
        //?} else {
        /*g.pose().popPose();
        *///?}
    }

    // Replacements and mode changes must finish before the next editor command.
    private boolean switchingMode() {
        return loadingPreset || awaiting > 0 && !preview.settings().wheelMode().equals(BrushSettings.wheelMode(draft.mode));
    }

    @Override
    //? if >=26.1 {
    public boolean mouseClicked(MouseButtonEvent event, boolean twice) {
        double x = event.x(), y = event.y();
        int button = event.button();
    //?} else {
    /*public boolean mouseClicked(double x, double y, int button) {
    *///?}
        boolean right = button == InputConstants.MOUSE_BUTTON_RIGHT;
        if (!right && !BrushLayout.acceptsClick(button)) return false;
        if (switchingMode() || !swatches.current()) return true;
        // The pointer may have moved since the last frame, especially on a scrollbar click.
        mouseX = (int) (x / scale());
        mouseY = (int) (y / scale());
        boolean editing = !right && tab.equals("palette_edit") && !materialsOpen;
        // Typing invalidates the previous frame's hits, but the clear button has fixed bounds.
        if (editing && !searchText().isEmpty() && clearQuery.contains(mouseX, mouseY)) {
            clearSearch();
            return true;
        }
        if (editing && search.isMouseOver(mouseX, mouseY)) {
            releaseMovement();
            setFocused(search);
            //? if >=26.1 {
            search.mouseClicked(new MouseButtonEvent(mouseX, mouseY, event.buttonInfo()), twice);
            //?} else {
            /*search.mouseClicked(mouseX, mouseY, button);
            *///?}
            return true;
        }
        if (!right && search.isFocused()) setFocused(null);
        for (Hit hit : hits) {
            Runnable action = right ? hit.rightClick : hit.click;
            if (action != null && hit.over(mouseX, mouseY)) {
                action.run();
                hits.clear();
                return true;
            }
        }
        if (right) return false;
        dragging = mouseX >= RIGHT + EDGE;
        return dragging;
    }

    @Override
    //? if >=26.1 {
    public boolean mouseDragged(MouseButtonEvent event, double dx, double dy) {
        double y = event.y();
    //?} else {
    /*public boolean mouseDragged(double x, double y, int button, double dx, double dy) {
    *///?}
        if (dragOffset >= 0) {
            savedList.drag(y / scale() - dragOffset);
            hits.clear();
            return true;
        }
        if (!dragging || minecraft.player == null) return false;
        minecraft.player.turn(dx * 3, dy * 3);
        return true;
    }

    @Override
    //? if >=26.1 {
    public boolean mouseReleased(MouseButtonEvent event) {
    //?} else {
    /*public boolean mouseReleased(double x, double y, int button) {
    *///?}
        dragOffset = -1;
        dragging = false;
        return true;
    }

    @Override
    public boolean mouseScrolled(double x, double y, double horizontal, double vertical) {
        if (vertical == 0) return false;
        if (switchingMode()) return true;
        if (tab.equals("mixes") && !materialsOpen) {
            if (awaiting == 0 && x / scale() < RIGHT + EDGE) {
                savedList.scroll(vertical);
                hits.clear();
            }
            return true;
        }
        // A click can arrive before the next frame rebuilds the rows after scrolling.
        hits.clear();
        int delta = vertical > 0 ? 1 : -1;
        boolean sidebar = x / scale() < RIGHT + EDGE;
        if (materialsOpen) {
            if (sidebar) page -= delta;
        } else if (tab.equals("palette_edit")) {
            if (!sidebar || emptyInventory()) return true;
            double localY = y / scale();
            if (localY >= BrushLayout.gridTop(atlasRows()) && localY < gridBottom()) {
                if (searchText().isBlank()) column().view.scrollBy(-delta);
                else if (matches != null) matches.view.scrollBy(-delta);
            }
        } else if (sidebar && tab.equals("home") && y / scale() >= BrushLayout.LOCKS_TOP) {
            lockOffset = Math.clamp(lockOffset - delta, 0, Math.max(0, rows.size() - lockCapacity()));
        }
        return true;
    }

    @Override
    //? if >=26.1 {
    public boolean keyPressed(KeyEvent event) {
        int key = event.key();
    //?} else {
    /*public boolean keyPressed(int key, int scan, int modifiers) {
    *///?}
        if (key == InputConstants.KEY_ESCAPE) {
            if (!materialsOpen && tab.equals("palette_edit") && (search.isFocused() || !searchText().isEmpty())) clearSearch();
            else back();
            return true;
        }
        //? if >=26.1 {
        if (search.isFocused()) {
            search.keyPressed(event);
            return true;
        }
        return movement(binding -> binding.matches(event), true) || super.keyPressed(event);
        //?} else {
        /*if (search.isFocused()) {
            search.keyPressed(key, scan, modifiers);
            return true;
        }
        return movement(binding -> binding.matches(key, scan), true) || super.keyPressed(key, scan, modifiers);
        *///?}
    }

    @Override
    //? if >=26.1 {
    public boolean keyReleased(KeyEvent event) {
        return movement(binding -> binding.matches(event), false) || super.keyReleased(event);
    }
    //?} else {
    /*public boolean keyReleased(int key, int scan, int modifiers) {
        return movement(binding -> binding.matches(key, scan), false) || super.keyReleased(key, scan, modifiers);
    }
    *///?}

    // Forward only movement to vanilla. Never dispatch clicks or other bindings sharing a key.
    private boolean movement(Predicate<KeyMapping> matches, boolean down) {
        var keys = minecraft.options;
        boolean handled = false;
        for (var binding : List.of(keys.keyUp, keys.keyDown, keys.keyLeft, keys.keyRight,
                keys.keyJump, keys.keyShift, keys.keySprint)) {
            if (!matches.test(binding)) continue;
            // Repeated key events must not flip toggle sneak or sprint.
            if (down ? heldMovement.add(binding) : heldMovement.remove(binding)) forwardMovement(binding, down);
            handled = true;
        }
        return handled;
    }

    private void minimize() {
        onClose();
    }

    private void forwardMovement(KeyMapping binding, boolean down) {
        if (down) windowActive = minecraft.isWindowActive();
        //? if neoforge {
        movementContext.update(binding, down);
        //?}
        binding.setDown(down);
    }

    private void releaseMovement() {
        for (var binding : heldMovement) forwardMovement(binding, false);
        heldMovement.clear();
    }

    @Override public void removed() {
        releaseMovement();
        super.removed();
    }

    @Override public boolean isPauseScreen() { return false; }
}
