package net.j40climb.mallet.client;

import java.util.IdentityHashMap;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import net.j40climb.mallet.brush.Pigments;
import net.j40climb.mallet.brush.BrushSettings;
import net.j40climb.mallet.WorkshopStates;
import net.j40climb.mallet.brush.BrushPreview;
import net.j40climb.mallet.client.mixin.WeightedVariantsAccessor;
import net.minecraft.client.Minecraft;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.Identifier;
import net.minecraft.world.item.ItemStack;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.renderer.texture.TextureAtlasSprite;
import net.minecraft.core.Direction;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.block.state.BlockState;
//? if >=26.1 {
import java.util.ArrayList;
import net.minecraft.client.renderer.block.dispatch.BlockStateModel;
import net.minecraft.client.renderer.block.dispatch.BlockStateModelPart;
//? if <26.4 {
import net.minecraft.client.renderer.RenderPipelines;
//?} else {
/*import net.minecraft.client.gui.GuiPipeline;
*///?}
//?} else {
/*import net.minecraft.client.resources.model.BakedModel;
*///?}

/** One editor's swatches. A resource reload supplies new model identities and fresh sprites. */
final class SwatchFace implements Pigments.Faces {
    private record Face(TextureAtlasSprite sprite, int tintIndex) {}
    private final Direction target;
    private final BrushPreview.Support support;
    private final boolean transparentBlocks;
    //? if >=26.1 {
    private final Object models = Minecraft.getInstance().getModelManager().getBlockStateModelSet();
    private final Map<BlockStateModel, Map<Face, Double>> sprites = new IdentityHashMap<>();
    //?} else {
    /*private final BakedModel reloadMarker = stoneModel();
    private final Map<BlockState, Map<Face, Double>> sprites = new IdentityHashMap<>();

    private static BakedModel stoneModel() {
        return Minecraft.getInstance().getBlockRenderer().getBlockModel(
                net.minecraft.world.level.block.Blocks.STONE.defaultBlockState());
    }
    *///?}

    private final String source;
    private final Map<String, BlockState> states = new HashMap<>();
    private final Map<String, SwatchSample> colors = new HashMap<>();

    boolean current() {
        //? if >=26.1 {
        return models == Minecraft.getInstance().getModelManager().getBlockStateModelSet();
        //?} else {
        /*return reloadMarker == stoneModel();
        *///?}
    }

    SwatchFace(BrushPreview preview) {
        this(preview, true);
    }

    SwatchFace(BrushPreview preview, boolean transparentBlocks) {
        this.transparentBlocks = transparentBlocks;
        target = preview.face();
        support = preview.support();
        source = preview.source();
    }

    boolean matches(BrushPreview preview) {
        return current() && support.equals(preview.support()) && target == preview.face() && source.equals(preview.source());
    }

    private BlockState state(String id) {
        return states.computeIfAbsent(id, key -> WorkshopStates.swatchState(source, key, target));
    }

    private TextureAtlasSprite texture(String id) {
        return face(id).sprite();
    }

    private Face face(String id) {
        return variants(id).entrySet().stream().max(Map.Entry.comparingByValue()).orElseThrow().getKey();
    }

    private Map<Face, Double> variants(String id) {
        BlockState state = state(id);
        Direction side = Pigments.shape(id) == BrushSettings.Shape.LEAVES && target.getAxis().isVertical()
                ? Direction.NORTH : target;
        var minecraft = Minecraft.getInstance();
        //? if >=26.1 {
        var model = minecraft.getModelManager().getBlockStateModelSet().get(state);
        return sprites.computeIfAbsent(model, key -> {
            var result = new LinkedHashMap<Face, Double>();
            collect(key, side, 1, result);
            return result;
        });
        //?} else {
        /*return sprites.computeIfAbsent(state, key -> {
            var result = new LinkedHashMap<Face, Double>();
            collect(minecraft.getBlockRenderer().getBlockModel(key), key, side, 1, result);
            return result;
        });
        *///?}
    }

    @Override public List<String> materials(boolean creative, BrushSettings.Shape filter) {
        return WorkshopStates.materials().stream().filter(id -> Pigments.matches(id,filter)).toList();
    }

    @Override public boolean included(String id) {
        return transparentBlocks || !measured(id).transparent();
    }

    @Override public boolean supported(String item) {
        return support.allows(state(item).getBlock());
    }

    @Override public List<String> variants(String item, String sample) {
        var rotations = WorkshopStates.rotations(item);
        if (rotations.isEmpty()) return List.of(item);
        // The same sprite can be visible in several orientations. Prefer the current choice.
        var unique = new LinkedHashMap<TextureAtlasSprite, String>();
        if (rotations.containsKey(sample)) unique.put(texture(sample), sample);
        unique.putIfAbsent(texture(item), item);
        for (String key : rotations.keySet()) unique.putIfAbsent(texture(key), key);
        return List.copyOf(unique.values());
    }

    @Override public Pigments.Tone tone(String id) {
        var tone = measured(id).average();
        // Fully transparent sprites have no color. Keep them usable for explicit selections.
        return tone != null ? tone : Pigments.Tone.of(Pigments.rgb(id));
    }

    @Override public List<Pigments.Tone> components(String id) { return measured(id).components(); }

    @Override public boolean dominant(String id) { return measured(id).dominant(); }

    @Override public boolean visibleAverage(String id) { return measured(id).visibleAverage(); }

    @Override public double contrast(String id) { return measured(id).contrast(); }

    SwatchSample metadata(String id) {
        return ((SwatchSprite) texture(id).contents()).workshop$metadata();
    }

    SwatchSample measured(String id) {
        // Preserve orientation on full blocks. Construction shapes inherit the parent's entire profile.
        var cached = colors.get(id);
        if (cached != null) return cached;
        String key = Pigments.colorSource(id, WorkshopStates::validSwatch);
        var sample = colors.computeIfAbsent(key, this::measure);
        if (!key.equals(id)) colors.put(id, sample);
        return sample;
    }

    private SwatchSample measure(String id) {
        var variants = variants(id);
        if (variants.size() == 1 && tint(id, variants.keySet().iterator().next()) == -1) {
            var sample = metadata(id);
            if (sample != null) return sample;
        }
        var pixels = new SwatchSample.Histogram();
        variants.forEach((face, probability) -> {
            var sprite = face.sprite().contents();
            var data = (SwatchSprite) sprite;
            var image = data.workshop$originalImage();
            pixels.add(image.getWidth(), image.getHeight(), sprite.width(), sprite.height(),
                    data::workshop$pixel, tint(id, face), probability);
        });
        return pixels.finish();
    }

    private final Map<String, ItemStack> items = new HashMap<>();

    ItemStack item(String id) {
        id = Pigments.swatch(id);
        //? if >=26.1 {
        return items.computeIfAbsent(id, key -> new ItemStack(BuiltInRegistries.ITEM.getValue(Identifier.parse(key))));
        //?} else {
        /*return items.computeIfAbsent(id, key -> new ItemStack(BuiltInRegistries.ITEM.get(Identifier.parse(key))));
        *///?}
    }

    @FunctionalInterface
    interface Overlay {
        void draw(int index, String id, BrushLayout.Square cell, boolean available);
    }

    /** All sidebar strips share the same grid, including inactive and saved treatments. */
    void drawStrip(GuiGraphicsExtractor g, List<String> colors, int centerY, Overlay overlay) {
        drawStrip(g, colors, centerY, BrushLayout.TILE, overlay);
    }

    void drawStrip(GuiGraphicsExtractor g, List<String> colors, int centerY, int pitch, Overlay overlay) {
        int top = centerY - BrushLayout.TILE / 2;
        for (int i = 0; i < colors.size(); i++) {
            var cell = new BrushLayout.Square(BrushLayout.GRID_LEFT + i * pitch, top);
            String id = colors.get(i);
            boolean available = WorkshopStates.validSwatch(id);
            if (available) draw(g, id, cell.iconX(), cell.iconY(), BrushLayout.SPRITE);
            if (overlay != null) overlay.draw(i, id, cell, available);
        }
    }

    // The noninteractive HUD has a separate width budget beside its label.
    int drawHudStrip(GuiGraphicsExtractor g, List<String> colors, int left, int centerY) {
        int stride = Math.min(17, 126 / colors.size());
        int size = Math.min(16, stride);
        for (String id : colors) {
            if (WorkshopStates.validSwatch(id)) draw(g, id, left, centerY - size / 2, size);
            left += stride;
        }
        return left;
    }

    void draw(GuiGraphicsExtractor g, String id, int x, int y, int size) {
        if (Pigments.paletteShape(id) != BrushSettings.Shape.FULL || !WorkshopStates.validSwatch(id)) {
            if (size < 16) {
                // Item models have a fixed 16px footprint. Fit them to narrow palette slots.
                WheelButton.push(g, x, y, size / 16f);
                g.item(item(id), 0, 0);
                WheelButton.pop(g);
            } else {
                g.item(item(id), x + size / 2 - 8, y + size / 2 - 8);
            }
            return;
        }
        Face face = face(id);
        var sprite = face.sprite();
        int color = tint(id, face);
        //? if >=26.4 {
        /*g.blitSprite(GuiPipeline.TEXTURED, sprite, x, y, size, size, color);
        *///?} else if >=26.1 {
        g.blitSprite(RenderPipelines.GUI_TEXTURED, sprite, x, y, size, size, color);
        //?} else {
        /*g.blit(x, y, 0, size, size, sprite, (color >> 16 & 255) / 255f,
                (color >> 8 & 255) / 255f, (color & 255) / 255f, 1f);
        *///?}
    }

    private int tint(String id, Face face) {
        int color = 0xffffffff;
        if (face.tintIndex() >= 0) {
            // Use the model's inventory tint. Precolored faces need no second tint.
            var state = state(id);
            var colors = Minecraft.getInstance().getBlockColors();
            //? if >=26.1 {
            var tint = colors.getTintSource(state, face.tintIndex());
            if (tint != null) color = 0xff000000 | tint.color(state);
            //?} else {
            /*color = 0xff000000 | colors.getColor(state, null, null, face.tintIndex());
            *///?}
        }
        return color;
    }

    //? if >=26.1 {
    private void collect(BlockStateModel model, Direction side, double weight, Map<Face, Double> result) {
        if (model instanceof WeightedVariantsAccessor weighted) {
            var entries = weighted.workshop$variants().unwrap();
            int total = entries.stream().mapToInt(entry -> entry.weight()).sum();
            if (total > 0) {
                for (var entry : entries) if (entry.weight() > 0)
                    collect(entry.value(), side, weight * entry.weight() / total, result);
                return;
            }
        }
        // Rotations sharing a sprite contribute to its probability only once.
        result.merge(sprite(model, side), weight, Double::sum);
    }
    //?} else {
    /*private void collect(BakedModel model, BlockState state, Direction side, double weight, Map<Face, Double> result) {
        if (model instanceof WeightedVariantsAccessor weighted) {
            var entries = weighted.workshop$variants();
            int total = entries.stream().mapToInt(entry -> entry.weight().asInt()).sum();
            if (total > 0) {
                for (var entry : entries) if (entry.weight().asInt() > 0)
                    collect(entry.data(), state, side, weight * entry.weight().asInt() / total, result);
                return;
            }
        }
        result.merge(sprite(model, state, side), weight, Double::sum);
    }
    *///?}

    //? if >=26.1 {
    private Face sprite(BlockStateModel model, Direction face) {
        var parts = new ArrayList<BlockStateModelPart>();
        model.collectParts(RandomSource.create(0L), parts);
        for (var part : parts) {
            var quads = part.getQuads(face);
            if (!quads.isEmpty()) {
                var material = quads.getFirst().materialInfo();
                return new Face(material.sprite(), material.tintIndex());
            }
        }
        // Partial blocks can have exposed faces that aren't culled against a neighbor.
        for (var part : parts) {
            for (var quad : part.getQuads(null))
                if (quad.direction() == face) return new Face(quad.materialInfo().sprite(), quad.materialInfo().tintIndex());
        }
        return new Face(model.particleMaterial().sprite(), -1);
    }
    //?} else {
    /*private Face sprite(BakedModel model, BlockState state, Direction face) {
        var quads = model.getQuads(state, face, RandomSource.create(0L));
        if (!quads.isEmpty()) return new Face(quads.getFirst().getSprite(), quads.getFirst().getTintIndex());
        for (var quad : model.getQuads(state, null, RandomSource.create(0L)))
            if (quad.getDirection() == face) return new Face(quad.getSprite(), quad.getTintIndex());
        return new Face(model.getParticleIcon(), -1);
    }
    *///?}
}
