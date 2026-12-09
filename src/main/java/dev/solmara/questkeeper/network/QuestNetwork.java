package dev.solmara.questkeeper.network;

import dev.solmara.questkeeper.server.QuestServer;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;

import java.util.function.Consumer;

public final class QuestNetwork {
    // Installed by the client-only event subscriber before the player can join a world.
    private static volatile Consumer<CustomPacketPayload> clientReceiver = payload -> {};

    private QuestNetwork() {}

    public static void register(RegisterPayloadHandlersEvent event) {
        var registrar = event.registrar("3"); // Required on both sides for this protocol.
        registrar.playToServer(QuestPayloads.Request.TYPE, QuestPayloads.Request.CODEC, (payload, context) -> {
            if (context.player() instanceof ServerPlayer player) {
                QuestServer.request(player, payload);
            }
        });
        registrar.playToClient(QuestPayloads.Snapshot.TYPE, QuestPayloads.Snapshot.CODEC,
                (payload, context) -> clientReceiver.accept(payload));
        registrar.playToClient(QuestPayloads.Change.TYPE, QuestPayloads.Change.CODEC,
                (payload, context) -> clientReceiver.accept(payload));
        registrar.playToClient(QuestPayloads.Reordered.TYPE, QuestPayloads.Reordered.CODEC,
                (payload, context) -> clientReceiver.accept(payload));
        registrar.playToClient(QuestPayloads.Reply.TYPE, QuestPayloads.Reply.CODEC,
                (payload, context) -> clientReceiver.accept(payload));
        registrar.playToServer(AdminPayloads.Request.TYPE, AdminPayloads.Request.CODEC, (payload, context) -> {
            if (context.player() instanceof ServerPlayer player) {
                QuestServer.requestAdmin(player, payload);
            }
        });
        registrar.playToClient(AdminPayloads.Response.TYPE, AdminPayloads.Response.CODEC,
                (payload, context) -> clientReceiver.accept(payload));
    }

    public static void setClientReceiver(Consumer<CustomPacketPayload> receiver) {
        clientReceiver = receiver;
    }
}
