package net.j40climb.mallet;

import net.j40climb.mallet.BrushPackets.*;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.network.PacketDistributor;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;

final class BrushTransport {
    static void init(IEventBus bus) {
        bus.addListener((RegisterPayloadHandlersEvent event) -> {
            var registrar = event.registrar("27");
            registrar.playToServer(Sculpt.TYPE,Sculpt.CODEC,
                    (packet,ctx) -> BrushNetwork.receive((ServerPlayer) ctx.player(),packet));
            registrar.playToServer(Adjust.TYPE,Adjust.CODEC,
                    (packet,ctx) -> BrushNetwork.receive((ServerPlayer) ctx.player(),packet));
            registrar.playToServer(BookRequest.TYPE,BookRequest.CODEC,
                    (packet,ctx) -> BrushNetwork.receive((ServerPlayer) ctx.player(),packet));
            registrar.playToServer(Seen.TYPE,Seen.CODEC,
                    (packet,ctx) -> BrushNetwork.receive((ServerPlayer) ctx.player(),packet));
            registrar.playToServer(Request.TYPE,Request.CODEC,
                    (packet,ctx) -> BrushNetwork.receive((ServerPlayer) ctx.player(),packet));
            //? if >=26.1 {
            registrar.playToClient(CameraGrant.TYPE,CameraGrant.CODEC);
            registrar.playToClient(Result.TYPE,Result.CODEC);
            registrar.playToClient(Ghost.TYPE,Ghost.CODEC);
            registrar.playToClient(BookList.TYPE,BookList.CODEC);
            //?} else {
            /*registrar.playToClient(CameraGrant.TYPE,CameraGrant.CODEC,(packet,ctx) -> packet.receive());
            registrar.playToClient(Ghost.TYPE,Ghost.CODEC,
                    (packet,ctx) -> BrushNetwork.receive(packet));
            registrar.playToClient(BookList.TYPE,BookList.CODEC,
                    (packet,ctx) -> BrushNetwork.receive(packet));
            registrar.playToClient(Result.TYPE,Result.CODEC,
                    (packet,ctx) -> BrushNetwork.receive(packet));
            *///?}
        });
    }

    static void initClient(IEventBus bus) {
        //? if >=26.1 {
        bus.addListener((net.neoforged.neoforge.client.network.event.RegisterClientPayloadHandlersEvent event) -> {
            event.register(CameraGrant.TYPE,(packet,ctx) -> packet.receive());
            event.register(Result.TYPE,(packet,ctx) -> BrushNetwork.receive(packet));
            event.register(Ghost.TYPE,(packet,ctx) -> BrushNetwork.receive(packet));
            event.register(BookList.TYPE,(packet,ctx) -> BrushNetwork.receive(packet));
        });
        //?}
    }

    static void send(Scoped<?> packet) {
        //? if >=26.1 {
        net.neoforged.neoforge.client.network.ClientPacketDistributor.sendToServer(packet);
        //?} else {
        /*PacketDistributor.sendToServer(packet);
        *///?}
    }
    static void grant(ServerPlayer player, CameraGrant grant) { PacketDistributor.sendToPlayer(player,grant); }
    static void reply(ServerPlayer player, Scoped<?> packet) {
        // Server-driven edits also run for simulated players without a negotiated client channel.
        if (player.connection.hasChannel(packet)) PacketDistributor.sendToPlayer(player,packet);
    }
}
