package net.j40climb.mallet.brush;

import java.util.*;
import net.j40climb.mallet.edit.Plan.Point;
import net.minecraft.core.Direction;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.FallingBlock;

public record BrushPreview(long id, String label, BrushSettings settings, Map<Point,String> blocks,
                           Map<String,Integer> costs, Map<String,Integer> stock,
                           boolean creative, String message, boolean open, Set<Point> blocked,
                           Direction face, String source, Support support, boolean requestPalette,
                           BrushPreset loaded, boolean canUndoDelete) {
    /** An automatic swatch can land in any selected cell. Explicit choices use the final plan. */
    public record Support(boolean supportsFalling, boolean clearAbove) {
        public boolean allows(Block block) {
            return (supportsFalling || !(block instanceof FallingBlock))
                    && (clearAbove || block != Blocks.DIRT_PATH);
        }
    }

    public BrushPreview(long id, String label, BrushSettings settings, Map<Point,String> blocks,
                        Map<String,Integer> costs, Map<String,Integer> stock,
                        boolean creative, String message, boolean open, Set<Point> blocked,
                        Direction face, String source, Support support, boolean requestPalette) {
        this(id,label,settings,blocks,costs,stock,creative,message,open,blocked,face,source,
                support,requestPalette,null,false);
    }

    public BrushPreview(long id, String label, BrushSettings settings, Map<Point,String> blocks,
                        Map<String,Integer> costs, Map<String,Integer> stock,
                        boolean creative, String message, boolean open, Set<Point> blocked) {
        this(id,label,settings,blocks,costs,stock,creative,message,open,blocked,
                Direction.NORTH, "minecraft:air", new Support(true, true), false);
    }

    public BrushPreview(long id, String label, BrushSettings settings, Map<Point,String> blocks,
                        Map<String,Integer> costs, Map<String,Integer> stock,
                        boolean creative, String message, boolean open) {
        this(id,label,settings,blocks,costs,stock,creative,message,open,Set.of());
    }

    public BrushPreview {
        blocks = Collections.unmodifiableMap(new LinkedHashMap<>(blocks));
        blocked = Collections.unmodifiableSet(new HashSet<>(blocked));
        costs = Map.copyOf(costs);
        stock = Map.copyOf(stock);
    }
}
