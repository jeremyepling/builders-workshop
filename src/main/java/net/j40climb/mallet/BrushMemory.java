package net.j40climb.mallet;

import com.google.gson.Gson;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.List;
import net.j40climb.mallet.brush.BrushSettings;
import net.j40climb.mallet.brush.BrushPreset;
import net.minecraft.core.component.DataComponents;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.CustomData;

/** Only saved treatments travel with the brush. Delete history belongs to the selection. */
public final class BrushMemory {
    public static final int MAX_MIXES = 12;
    private static final Gson JSON = new Gson();
    private static final String KEY = "block_and_brush:brush";

    private static final String MIX = KEY + "_mix_";
    private static final String COLORS = KEY + "_colors";
    private static final List<String> LEGACY_MODES = List.of("paint","texture","depth");
    private static final String LEGACY_LOCK = KEY + "_lock_";

    // Older items carried a single ordered strip without any painting settings.
    private static List<String> legacyColors(CompoundTag data) {
        String encoded = string(data,COLORS);
        if (encoded.isEmpty() || encoded.length() > 2048) return List.of();
        try {
            return BrushSettings.checkedMix(List.of(JSON.fromJson(encoded,String[].class)));
        } catch (RuntimeException invalidPalette) {
            return List.of();
        }
    }

    static boolean save(ItemStack brush, BrushSettings settings) {
        return save(brush,new BrushPreset(settings));
    }

    static boolean save(ItemStack brush, BrushPreset settings) {
        var data = data(brush);
        if (!save(data,settings)) return false;
        write(brush,data);
        return true;
    }

    /** One selection's deletion history. Capture only palette keys, including hidden legacy
     * entries. A successful save or a changed library invalidates the previous snapshots. */
    static final class Deletions {
        private static final List<String> KEYS = paletteKeys();
        private final ArrayDeque<CompoundTag> history = new ArrayDeque<>();
        private CompoundTag expected;

        private static List<String> paletteKeys() {
            var keys = new ArrayList<>(List.of(KEY, COLORS));
            for (String mode : LEGACY_MODES) {
                keys.add(KEY + "_" + mode);
                keys.add(LEGACY_LOCK + mode);
            }
            for (int i = 0; i < MAX_MIXES; i++) keys.add(MIX + i);
            return List.copyOf(keys);
        }

        private static CompoundTag snapshot(CompoundTag data) {
            var result = new CompoundTag();
            for (var key : KEYS) {
                var value = data.get(key);
                if (value != null) result.put(key, value.copy());
            }
            return result;
        }

        void clear() {
            history.clear();
            expected = null;
        }

        boolean available() { return !history.isEmpty(); }

        boolean delete(CompoundTag data, BrushPreset entry) {
            var before = snapshot(data);
            if (!before.equals(expected)) clear();
            if (!deleteMix(data, entry)) return false;
            history.push(before);
            expected = snapshot(data);
            return true;
        }

        boolean undo(CompoundTag data) {
            if (!available()) return false;
            if (!expected.equals(snapshot(data))) {
                clear();
                return false;
            }
            var before = history.pop();
            for (var key : KEYS) {
                var value = before.get(key);
                if (value == null) data.remove(key);
                else data.put(key, value.copy());
            }
            expected = available() ? before : null;
            return true;
        }

        boolean delete(ItemStack brush, BrushPreset entry) {
            var data = data(brush);
            if (!delete(data, entry)) return false;
            write(brush, data);
            return true;
        }

        boolean undo(ItemStack brush) {
            var data = data(brush);
            if (!undo(data)) return false;
            write(brush, data);
            return true;
        }
    }

    // A former per-mode lock is a loadable treatment only. It never selects a mode or
    // supplies automatic colors. Keep it separate so even a full library loses nothing.
    private static BrushSettings legacyLock(CompoundTag data, String mode) {
        var saved = decode(string(data,LEGACY_LOCK + mode));
        return saved != null && saved.wheelMode().equals(BrushSettings.wheelMode(mode)) ? saved : null;
    }

    static void copyPresets(ItemStack source, ItemStack result) {
        var from = data(source);
        var to = data(result);
        for (String mode : LEGACY_MODES) {
            if (legacyLock(from,mode) != null)
                to.putString(LEGACY_LOCK + mode,string(from,LEGACY_LOCK + mode));
        }
        store(to,presets(from));
        write(result,to);
    }

    private static CompoundTag data(ItemStack brush) {
        return brush.getOrDefault(DataComponents.CUSTOM_DATA,CustomData.EMPTY).copyTag();
    }

    private static void write(ItemStack brush, CompoundTag data) {
        if (data.isEmpty()) brush.remove(DataComponents.CUSTOM_DATA);
        else brush.set(DataComponents.CUSTOM_DATA,CustomData.of(data));
    }

    static BrushSettings read(ItemStack brush) {
        return read(data(brush),null);
    }

    static BrushSettings read(ItemStack brush, String mode) {
        return read(data(brush),mode);
    }

    private static String string(CompoundTag data, String key) {
        //? if >=26.1 {
        return data.getStringOr(key,"");
        //?} else {
        /*return data.getString(key);
        *///?}
    }

    public static List<BrushSettings> mixes(ItemStack brush) {
        return mixes(data(brush));
    }

    static List<BrushSettings> mixes(CompoundTag data) {
        return entries(data).stream().map(BrushPreset::settings).toList();
    }

    public static List<BrushPreset> entries(ItemStack brush) {
        return entries(data(brush));
    }

    static List<BrushPreset> entries(CompoundTag data) {
        var result = presets(data);
        for (String mode : LEGACY_MODES) {
            if (result.size() == MAX_MIXES) break;
            var saved = legacyLock(data,mode);
            if (saved != null && !result.contains(new BrushPreset(saved))) result.add(new BrushPreset(saved));
        }
        return List.copyOf(result);
    }

    // Read legacy formats without mutating the stack. The next edit or upgrade migrates them.
    private static ArrayList<BrushPreset> presets(CompoundTag data) {
        var result = new ArrayList<BrushPreset>();
        if (data.contains(MIX + 0)) {
            for (int i = 0; i < MAX_MIXES; i++) {
                var saved = preset(string(data,MIX + i));
                if (saved != null && !result.contains(saved)) result.add(saved);
            }
        } else {
            var active = string(data,KEY);
            var single = decode(active);
            if (single != null) result.add(new BrushPreset(single));
            for (String mode : LEGACY_MODES) {
                var saved = decode(string(data,KEY + "_" + mode));
                if (saved == null || !BrushSettings.wheelMode(mode).equals(saved.wheelMode()) || result.contains(new BrushPreset(saved))) continue;
                if (mode.equals(active)) result.addFirst(new BrushPreset(saved));
                else result.add(new BrushPreset(saved));
            }
            var colors = legacyColors(data);
            if (!colors.isEmpty() && result.stream().noneMatch(s -> s.settings().paletteStrip().equals(colors)))
                result.add(new BrushPreset(BrushSettings.defaults("texture",colors,0).withColors(colors)));
        }
        return result;
    }

    private static void store(CompoundTag data, List<BrushPreset> mixes) {
        data.remove(KEY);
        data.remove(COLORS);
        for (String mode : LEGACY_MODES) data.remove(KEY + "_" + mode);
        for (int i = 0; i < MAX_MIXES; i++) {
            if (i < mixes.size()) data.putString(MIX + i,JSON.toJson(mixes.get(i)));
            else data.remove(MIX + i);
        }
    }

    static boolean save(CompoundTag data, BrushSettings settings) {
        return save(data,new BrushPreset(settings));
    }

    static boolean save(CompoundTag data, BrushPreset settings) {
        var entries = entries(data);
        if (entries.contains(settings) || entries.size() >= MAX_MIXES) return false;
        var saved = presets(data);
        saved.addFirst(settings);
        store(data,saved);
        return true;
    }

    static boolean deleteMix(CompoundTag data, BrushSettings selected) {
        return deleteMix(data,new BrushPreset(selected));
    }

    static boolean deleteMix(CompoundTag data, BrushPreset selected) {
        if (!entries(data).contains(selected)) return false;
        var saved = presets(data);
        if (saved.remove(selected)) store(data,saved);
        for (String mode : LEGACY_MODES) {
            if (selected.controls() == null && selected.settings().equals(legacyLock(data,mode))) data.remove(LEGACY_LOCK + mode);
        }
        return true;
    }

    static BrushSettings read(CompoundTag data, String mode) {
        // The wheel only needs the newest entry, including during repeated HUD queries.
        if (mode == null && data.contains(MIX + 0)) return decode(string(data,MIX + 0));
        for (var entry : presets(data)) {
            if (mode == null || entry.settings().wheelMode().equals(BrushSettings.wheelMode(mode))) return entry.settings();
        }
        return null;
    }

    static BrushSettings decode(String value) {
        var entry = preset(value);
        return entry == null ? null : entry.settings();
    }

    private static BrushPreset preset(String value) {
        if (value.isEmpty() || value.length() > 4096 || !value.stripLeading().startsWith("{")) return null;
        try {
            var object = com.google.gson.JsonParser.parseString(value).getAsJsonObject();
            if (object.has("settings")) return JSON.fromJson(object,BrushPreset.class);
            if (value.length() > 2048) return null;
            return new BrushPreset(JSON.fromJson(object,BrushSettings.class));
        } catch (RuntimeException invalidPreset) {
            // Gson also wraps record constructor validation failures in RuntimeException.
            // Invalid custom data must not break crafting or travel to the upgraded brush.
            return null;
        }
    }
}
