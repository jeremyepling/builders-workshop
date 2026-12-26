package net.j40climb.mallet;

import io.netty.buffer.Unpooled;
import java.util.*;
import net.j40climb.mallet.BrushPackets.Result;
import net.j40climb.mallet.brush.BrushPreview;
import net.j40climb.mallet.brush.BrushSettings;
import net.j40climb.mallet.edit.ChiselSettings;
import net.j40climb.mallet.edit.Plan.Point;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.RegistryAccess;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.resources.Identifier;
import org.junit.jupiter.api.Test;
import static net.j40climb.mallet.edit.Plan.MAX_CELLS;
import static org.junit.jupiter.api.Assertions.*;

class BrushPacketsTest {
    @Test void idleModeCornerTicketAndBoxAdjustmentRoundTrip() {
        var dimension = Identifier.fromNamespaceAndPath("minecraft","overworld");
        var buffer = new RegistryFriendlyByteBuf(Unpooled.buffer(),RegistryAccess.EMPTY);
        try {
            for (var result : List.of(new Result(null,BrushPackets.TOOL_MODE,List.of(),"extrude",0),
                    new Result(null,BrushPackets.BOX_START,List.of(BlockPos.ZERO),"",78))) {
                var packet = new BrushPackets.Scoped<>(Result.TYPE,dimension,result);
                Result.CODEC.encode(buffer,packet);
                assertEquals(packet,Result.CODEC.decode(buffer));
            }
            for (boolean box : List.of(false,true)) {
                var packet = new BrushPackets.Scoped<>(BrushPackets.Adjust.TYPE,dimension,
                        new BrushPackets.Adjust(9,BlockPos.ZERO,Direction.WEST,List.of(),4,box));
                BrushPackets.Adjust.CODEC.encode(buffer,packet);
                assertEquals(packet,BrushPackets.Adjust.CODEC.decode(buffer));
            }
            assertFalse(buffer.isReadable());
        } finally {
            buffer.release();
        }
    }

    @Test void brushCanRejectTheFirstRequestBeforeAnyServerRevisionExists() {
        var dimension = Identifier.fromNamespaceAndPath("minecraft","overworld");
        var buffer = new RegistryFriendlyByteBuf(Unpooled.buffer(),RegistryAccess.EMPTY);
        try {
            var open = new BrushPackets.Scoped<>(BrushPackets.Request.TYPE,dimension,
                    new BrushPackets.Request("open",0,null,BlockPos.ZERO,Direction.NORTH,101));
            BrushPackets.Request.CODEC.encode(buffer,open);
            var received = BrushPackets.Request.CODEC.decode(buffer).body();
            assertEquals(101,received.ticket());
            assertEquals(0,received.id());
            var rejected = new BrushPackets.Scoped<>(Result.TYPE,dimension,
                    new Result(null,0,List.of(),"",received.ticket()));
            Result.CODEC.encode(buffer,rejected);
            assertEquals(rejected,Result.CODEC.decode(buffer));
            assertFalse(buffer.isReadable());
        } finally {
            buffer.release();
        }
    }

    @Test void extrudeStopAndStripRoundTripIndependentlyOfSignedDistance() {
        var dimension = Identifier.fromNamespaceAndPath("minecraft","overworld");
        var buffer = new RegistryFriendlyByteBuf(Unpooled.buffer(),RegistryAccess.EMPTY);
        try {
            for (var stop : ExtrudeStop.values()) {
                var view = new MalletPreview("extrude","extrude",Direction.EAST,1,-4,2,5,0,0,0,
                        List.of(),List.of(),List.of(),Map.of(),Map.of(),Map.of(),true,"",List.of(),
                        List.of(),false,List.of(BlockPos.ZERO),List.of(BlockPos.ZERO.above()),
                        Map.of(BlockPos.ZERO,Direction.UP),null,null,stop);
                var packet = new BrushPackets.Scoped<>(BrushPackets.Ghost.TYPE,dimension,new BrushPackets.Ghost(7,view));
                BrushPackets.Ghost.CODEC.encode(buffer,packet);
                assertEquals(packet,BrushPackets.Ghost.CODEC.decode(buffer));
                assertFalse(buffer.isReadable());
                var pinned = view.withoutCandidate();
                assertEquals(stop,pinned.stop());
                assertEquals(2,pinned.fillRows());
                assertEquals(5,pinned.fillMaxRows());
                assertEquals(Direction.Axis.X,pinned.fillStripAxis());
            }
        } finally {
            buffer.release();
        }
    }

    @Test void hoverCarriesTheCurrentBrushModeWithoutOpeningAnEdit() {
        var dimension = Identifier.fromNamespaceAndPath("minecraft","overworld");
        var buffer = new RegistryFriendlyByteBuf(Unpooled.buffer(),RegistryAccess.EMPTY);
        try {
            for (String mode : Tool.BRUSH.modes) {
                var packet = new BrushPackets.Scoped<>(Result.TYPE,dimension,
                        new Result(null,7,List.of(BlockPos.ZERO),mode));
                Result.CODEC.encode(buffer,packet);
                assertEquals(packet,Result.CODEC.decode(buffer));
                assertFalse(buffer.isReadable());
            }
        } finally {
            buffer.release();
        }
    }

    @Test void sculptRequestAndDisplayedSettingsRoundTripWithPinnedPoints() {
        var dimension = Identifier.fromNamespaceAndPath("minecraft","the_nether");
        var hit = new BlockPos(-12,48,7);
        var settings = ChiselSettings.defaults(ChiselSettings.Mode.FORM)
                .adjust("form",1).adjust("rotation",-2).adjust("seed",-23).adjust("subtract",1);
        var request = new BrushPackets.Scoped<>(BrushPackets.Sculpt.TYPE,dimension,
                new BrushPackets.Sculpt(4,hit,Direction.EAST,settings));
        var view = new MalletPreview("form","form",Direction.NORTH,4,5,6,0,0,0,0,
                List.of(),List.of(hit),List.of(),Map.of(),Map.of("minecraft:stone",-1),Map.of(),
                false,"",List.of(hit.above()),List.of(),false,List.of(),List.of(hit),Map.of(),null,settings);
        var reply = new BrushPackets.Scoped<>(BrushPackets.Ghost.TYPE,dimension,new BrushPackets.Ghost(4,view));
        var buffer = new RegistryFriendlyByteBuf(Unpooled.buffer(),RegistryAccess.EMPTY);
        try {
            BrushPackets.Sculpt.CODEC.encode(buffer,request);
            BrushPackets.Ghost.CODEC.encode(buffer,reply);
            assertEquals(request,BrushPackets.Sculpt.CODEC.decode(buffer));
            assertEquals(reply,BrushPackets.Ghost.CODEC.decode(buffer));
            assertFalse(buffer.isReadable());
        } finally {
            buffer.release();
        }
    }

    @Test void gradientBrushAndTaperedBranchKeepTheirSettingsOnTheWire() {
        var dimension = Identifier.fromNamespaceAndPath("minecraft","overworld");
        var brush = new BrushSettings("gradient","vertical",List.of("minecraft:spruce_fence"),false,
                100,3,4,9,new BrushSettings.Tuning(55,2,0,true,true,true));
        var request = new BrushPackets.Scoped<>(BrushPackets.Request.TYPE,dimension,
                new BrushPackets.Request("preview",2,brush,BlockPos.ZERO,Direction.WEST,19));
        var sculpt = new BrushPackets.Scoped<>(BrushPackets.Sculpt.TYPE,dimension,
                new BrushPackets.Sculpt(3,BlockPos.ZERO,Direction.UP,ChiselSettings.DEFAULT.adjust("profile",2)));
        var buffer = new RegistryFriendlyByteBuf(Unpooled.buffer(),RegistryAccess.EMPTY);
        try {
            BrushPackets.Request.CODEC.encode(buffer,request);
            BrushPackets.Sculpt.CODEC.encode(buffer,sculpt);
            assertEquals(request,BrushPackets.Request.CODEC.decode(buffer));
            assertEquals(sculpt,BrushPackets.Sculpt.CODEC.decode(buffer));
            assertFalse(buffer.isReadable());
        } finally {
            buffer.release();
        }
    }

    @Test void orderedHoverUsesThreeSmallDeltasPerCellAndPreservesDistantJumps() {
        var dimension = Identifier.fromNamespaceAndPath("minecraft","overworld");
        var outline = new ArrayList<BlockPos>();
        // A contiguous wall in alternating directions crosses zero on both axes.
        for (int y = -64; y < 64; y++) for (int x = 0; x < 256; x++)
            outline.add(new BlockPos((y & 1) == 0 ? x - 128 : 127 - x, y, -700));
        var buffer = new RegistryFriendlyByteBuf(Unpooled.buffer(), RegistryAccess.EMPTY);
        try {
            var wall = new BrushPackets.Scoped<>(Result.TYPE,dimension,new Result(null,1,outline,"paint"));
            Result.CODEC.encode(buffer,wall);
            assertEquals(MAX_CELLS,outline.size());
            assertTrue(buffer.readableBytes() <= 3 * MAX_CELLS + 64, "Unexpected full wall payload");
            assertEquals(wall,Result.CODEC.decode(buffer));
            assertFalse(buffer.isReadable());
            var jumps = List.of(new BlockPos(-29_000_000,-64,29_000_000),
                    new BlockPos(29_000_000,319,-29_000_000), BlockPos.ZERO);
            var sparse = new BrushPackets.Scoped<>(Result.TYPE,dimension,new Result(null,2,jumps,"texture"));
            Result.CODEC.encode(buffer,sparse);
            assertEquals(sparse,Result.CODEC.decode(buffer));
            assertFalse(buffer.isReadable());
        } finally {
            buffer.release();
        }
    }

    @Test void fullOutlineFitsWithBothSparseAndDensePreviews() {
        var dimension = Identifier.fromNamespaceAndPath("minecraft","overworld");
        var outline = new ArrayList<BlockPos>();
        var blocks = new HashMap<Point,String>();
        var settings = BrushSettings.defaults("paint",List.of("minecraft:red_wool"),1L);
        // Stress both counts tables and the state palette with long names and multi-byte indices.
        var counts = new HashMap<String,Integer>();
        var palette = new ArrayList<String>();
        for (int i = 0; i < 1024; i++) {
            String id = ("minecraft:" + i + "a".repeat(80)).substring(0,80);
            counts.put(id,Integer.MAX_VALUE);
            palette.add(id + "b".repeat(176));
        }
        for (int i = 0; i < MAX_CELLS; i++) outline.add(new BlockPos(i,64,0));
        for (int stride : List.of(8,1)) {
            for (int i = 0; i < MAX_CELLS; i += stride)
                blocks.put(new Point(i,64,0),palette.get(i % palette.size()));
            var view = new BrushPreview(1,"Surface",settings,blocks,counts,counts,true,"",false,
                    Set.of(new Point(0,64,0),new Point(MAX_CELLS-stride,64,0)),
                    Direction.DOWN, "minecraft:oak_log[axis=z]", new BrushPreview.Support(stride == 1, stride != 1), true, null, stride == 1);
            var packet = new BrushPackets.Scoped<>(Result.TYPE,dimension,new Result(view,0,outline,"",54321));
            var buffer = new RegistryFriendlyByteBuf(Unpooled.buffer(),RegistryAccess.EMPTY);
            try {
                Result.CODEC.encode(buffer,packet);
                assertTrue(buffer.readableBytes() < 1_048_576);
                assertEquals(packet,Result.CODEC.decode(buffer));
                assertFalse(buffer.isReadable());
            } finally {
                buffer.release();
            }
        }
    }
}
