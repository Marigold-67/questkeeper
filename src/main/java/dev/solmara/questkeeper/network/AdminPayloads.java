package dev.solmara.questkeeper.network;

import dev.solmara.questkeeper.model.QuestKind;
import dev.solmara.questkeeper.model.QuestMove;
import dev.solmara.questkeeper.model.QuestText;
import dev.solmara.questkeeper.model.QuestView;
import io.netty.handler.codec.DecoderException;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

public final class AdminPayloads {
    public static final int PAGE_SIZE = 12;
    public static final int NAME_LIMIT = 100;
    private static final int ERROR_LIMIT = 256;

    private AdminPayloads() {}

    public enum Action {
        PLAYERS, QUESTS, ASSIGN, PUBLISH, PUBLISH_MILESTONE, EDIT, REMOVE, COMPLETE, REOPEN, REORDER
    }

    public enum PlayerSort { NAME, LAST_SEEN }

    public record PlayerOptions(PlayerSort sort, boolean recentOnly) {
        public static final PlayerOptions DEFAULT = new PlayerOptions(PlayerSort.NAME, false);
    }

    public record Request(int ticket, Action action, QuestKind category, UUID player, UUID quest, int page,
                          String query, String title, String description, QuestMove move,
                          PlayerOptions playerOptions) implements CustomPacketPayload {
        public static final Type<Request> TYPE = QuestPayloads.type("admin_request");
        public static final StreamCodec<RegistryFriendlyByteBuf, Request> CODEC =
                StreamCodec.of((buffer, packet) -> packet.write(buffer), Request::read);

        public Request(int ticket, Action action, QuestKind category, UUID player, UUID quest, int page,
                       String query, String title, String description) {
            this(ticket, action, category, player, quest, page, query, title, description, null);
        }

        public Request(int ticket, Action action, QuestKind category, UUID player, UUID quest, int page,
                       String query, String title, String description, QuestMove move) {
            this(ticket, action, category, player, quest, page, query, title, description, move, PlayerOptions.DEFAULT);
        }

        private static Request read(RegistryFriendlyByteBuf buffer) {
            int ticket = buffer.readVarInt();
            Action action = buffer.readEnum(Action.class);
            QuestKind category = buffer.readEnum(QuestKind.class);
            UUID player = readId(buffer);
            if (action == Action.REORDER) {
                return new Request(ticket, action, category, player, null, 1, "", "", "", QuestPayloads.readMove(buffer));
            }
            UUID quest = readId(buffer);
            int page = buffer.readVarInt();
            String query = buffer.readUtf(NAME_LIMIT);
            String title = buffer.readUtf(QuestText.TITLE_LIMIT);
            String description = buffer.readUtf(QuestText.DESCRIPTION_LIMIT);
            var options = action == Action.PLAYERS ? new PlayerOptions(buffer.readEnum(PlayerSort.class), buffer.readBoolean())
                    : PlayerOptions.DEFAULT;
            return new Request(ticket, action, category, player, quest, page, query, title, description, null, options);
        }

        private void write(RegistryFriendlyByteBuf buffer) {
            buffer.writeVarInt(ticket);
            buffer.writeEnum(action);
            buffer.writeEnum(category);
            writeId(buffer, player);
            if (action == Action.REORDER) {
                QuestPayloads.writeMove(buffer, move);
                return;
            }
            writeId(buffer, quest);
            buffer.writeVarInt(page);
            buffer.writeUtf(query, NAME_LIMIT);
            buffer.writeUtf(title, QuestText.TITLE_LIMIT);
            buffer.writeUtf(description, QuestText.DESCRIPTION_LIMIT);
            if (action == Action.PLAYERS) {
                buffer.writeEnum(playerOptions.sort());
                buffer.writeBoolean(playerOptions.recentOnly());
            }
        }

        @Override public Type<Request> type() { return TYPE; }
    }

    public record PlayerRow(UUID id, String label, long lastSeen, boolean online) {}
    public record Response(int ticket, int page, int pages, String error, List<PlayerRow> players,
                           List<QuestView> quests) implements CustomPacketPayload {
        public static final Type<Response> TYPE = QuestPayloads.type("admin_response");
        public static final StreamCodec<RegistryFriendlyByteBuf, Response> CODEC =
                StreamCodec.of((buffer, packet) -> packet.write(buffer), Response::read);

        public static Response message(int ticket, String text) {
            return new Response(ticket, 1, 1, text, List.of(), List.of());
        }

        private static Response read(RegistryFriendlyByteBuf buffer) {
            int ticket = buffer.readVarInt();
            int page = buffer.readVarInt();
            int pages = buffer.readVarInt();
            String error = buffer.readUtf(ERROR_LIMIT);
            int playerCount = count(buffer, PAGE_SIZE);
            List<PlayerRow> players = new ArrayList<>(playerCount);
            for (int i = 0; i < playerCount; i++) {
                players.add(new PlayerRow(buffer.readUUID(), buffer.readUtf(NAME_LIMIT), buffer.readLong(), buffer.readBoolean()));
            }
            int questCount = count(buffer, QuestKind.MAX_PER_LIST);
            if (playerCount > 0 && questCount > 0) {
                throw new DecoderException("Invalid Questkeeper admin page size.");
            }
            List<QuestView> quests = new ArrayList<>(questCount);
            for (int i = 0; i < questCount; i++) {
                quests.add(QuestPayloads.readView(buffer, buffer.readUUID()));
            }
            return new Response(ticket, page, pages, error, List.copyOf(players), List.copyOf(quests));
        }

        private void write(RegistryFriendlyByteBuf buffer) {
            buffer.writeVarInt(ticket);
            buffer.writeVarInt(page);
            buffer.writeVarInt(pages);
            buffer.writeUtf(error, ERROR_LIMIT);
            buffer.writeVarInt(players.size());
            for (PlayerRow player : players) {
                buffer.writeUUID(player.id);
                buffer.writeUtf(player.label, NAME_LIMIT);
                buffer.writeLong(player.lastSeen);
                buffer.writeBoolean(player.online);
            }
            buffer.writeVarInt(quests.size());
            for (QuestView quest : quests) {
                buffer.writeUUID(quest.id());
                QuestPayloads.writeView(buffer, quest);
            }
        }

        @Override public Type<Response> type() { return TYPE; }
    }

    private static int count(RegistryFriendlyByteBuf buffer, int limit) {
        int count = buffer.readVarInt();
        if (count < 0 || count > limit) {
            throw new DecoderException("Invalid Questkeeper admin page size.");
        }
        return count;
    }

    private static UUID readId(RegistryFriendlyByteBuf buffer) {
        return buffer.readBoolean() ? buffer.readUUID() : null;
    }

    private static void writeId(RegistryFriendlyByteBuf buffer, UUID id) {
        buffer.writeBoolean(id != null);
        if (id != null) {
            buffer.writeUUID(id);
        }
    }
}
