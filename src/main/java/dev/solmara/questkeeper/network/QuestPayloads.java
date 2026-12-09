package dev.solmara.questkeeper.network;

import dev.solmara.questkeeper.model.QuestKind;
import dev.solmara.questkeeper.model.QuestMove;
import dev.solmara.questkeeper.model.QuestText;
import dev.solmara.questkeeper.model.QuestView;
import io.netty.handler.codec.DecoderException;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

public final class QuestPayloads {
    public static final int SNAPSHOT_BATCH = 20;
    private static final int ERROR_LIMIT = 256;

    private QuestPayloads() {}

    static <T extends CustomPacketPayload> CustomPacketPayload.Type<T> type(String path) {
        return new CustomPacketPayload.Type<>(ResourceLocation.fromNamespaceAndPath("questkeeper", path));
    }

    public enum Action {
        SYNC, CREATE, EDIT, DELETE, COMPLETE, REORDER
    }

    public record Request(Action action, UUID id, String title, String description, boolean completed, QuestMove move)
            implements CustomPacketPayload {
        public static final Type<Request> TYPE = QuestPayloads.type("request");
        public static final StreamCodec<RegistryFriendlyByteBuf, Request> CODEC =
                StreamCodec.of((buffer, packet) -> packet.write(buffer), Request::read);

        public Request(Action action, UUID id, String title, String description, boolean completed) {
            this(action, id, title, description, completed, null);
        }

        public static Request sync() {
            return new Request(Action.SYNC, null, "", "", false);
        }

        public static Request create(QuestText text) {
            return new Request(Action.CREATE, null, text.title(), text.description(), false);
        }

        public static Request edit(UUID id, QuestText text) {
            return new Request(Action.EDIT, id, text.title(), text.description(), false);
        }

        public static Request delete(UUID id) {
            return new Request(Action.DELETE, id, "", "", false);
        }

        public static Request complete(UUID id, boolean completed) {
            return new Request(Action.COMPLETE, id, "", "", completed);
        }

        public static Request reorder(QuestMove move) {
            return new Request(Action.REORDER, null, "", "", false, move);
        }

        private static Request read(RegistryFriendlyByteBuf buffer) {
            return switch (buffer.readEnum(Action.class)) {
                case SYNC -> sync();
                case CREATE -> readText(buffer, Action.CREATE, null);
                case EDIT -> readText(buffer, Action.EDIT, buffer.readUUID());
                case DELETE -> delete(buffer.readUUID());
                case COMPLETE -> complete(buffer.readUUID(), buffer.readBoolean());
                case REORDER -> reorder(readMove(buffer));
            };
        }

        private static Request readText(RegistryFriendlyByteBuf buffer, Action action, UUID id) {
            return new Request(action, id, buffer.readUtf(QuestText.TITLE_LIMIT),
                    buffer.readUtf(QuestText.DESCRIPTION_LIMIT), false);
        }

        private void write(RegistryFriendlyByteBuf buffer) {
            buffer.writeEnum(action);
            switch (action) {
                case SYNC -> {}
                case CREATE -> writeText(buffer);
                case EDIT -> {
                    buffer.writeUUID(id);
                    writeText(buffer);
                }
                case DELETE -> buffer.writeUUID(id);
                case COMPLETE -> {
                    buffer.writeUUID(id);
                    buffer.writeBoolean(completed);
                }
                case REORDER -> writeMove(buffer, move);
            }
        }

        private void writeText(RegistryFriendlyByteBuf buffer) {
            buffer.writeUtf(title, QuestText.TITLE_LIMIT);
            buffer.writeUtf(description, QuestText.DESCRIPTION_LIMIT);
        }

        @Override public Type<Request> type() { return TYPE; }
    }

    public record Reordered(QuestMove move) implements CustomPacketPayload {
        public static final Type<Reordered> TYPE = QuestPayloads.type("reordered");
        public static final StreamCodec<RegistryFriendlyByteBuf, Reordered> CODEC =
                StreamCodec.of((buffer, packet) -> writeMove(buffer, packet.move),
                        buffer -> new Reordered(readMove(buffer)));

        @Override public Type<Reordered> type() { return TYPE; }
    }

    static QuestMove readMove(RegistryFriendlyByteBuf buffer) {
        return new QuestMove(buffer.readUUID(), buffer.readUUID(), buffer.readBoolean());
    }

    static void writeMove(RegistryFriendlyByteBuf buffer, QuestMove move) {
        buffer.writeUUID(move.source());
        buffer.writeUUID(move.anchor());
        buffer.writeBoolean(move.after());
    }

    public record Snapshot(boolean first, boolean last, boolean openJournal, List<QuestView> quests)
            implements CustomPacketPayload {
        public static final Type<Snapshot> TYPE = QuestPayloads.type("snapshot");
        public static final StreamCodec<RegistryFriendlyByteBuf, Snapshot> CODEC =
                StreamCodec.of((buffer, packet) -> packet.write(buffer), Snapshot::read);

        private static Snapshot read(RegistryFriendlyByteBuf buffer) {
            boolean first = buffer.readBoolean();
            boolean last = buffer.readBoolean();
            boolean open = buffer.readBoolean();
            int count = buffer.readVarInt();
            if (count < 0 || count > SNAPSHOT_BATCH) {
                throw new DecoderException("Invalid Questkeeper snapshot size.");
            }
            List<QuestView> quests = new ArrayList<>(count);
            for (int i = 0; i < count; i++) {
                quests.add(readView(buffer, buffer.readUUID()));
            }
            return new Snapshot(first, last, open, List.copyOf(quests));
        }

        private void write(RegistryFriendlyByteBuf buffer) {
            buffer.writeBoolean(first);
            buffer.writeBoolean(last);
            buffer.writeBoolean(openJournal);
            buffer.writeVarInt(quests.size());
            for (QuestView quest : quests) {
                buffer.writeUUID(quest.id());
                writeView(buffer, quest);
            }
        }

        @Override public Type<Snapshot> type() { return TYPE; }
    }

    /** A null view removes the named entry. */
    public record Change(UUID id, QuestView view) implements CustomPacketPayload {
        public static final Type<Change> TYPE = QuestPayloads.type("change");
        public static final StreamCodec<RegistryFriendlyByteBuf, Change> CODEC =
                StreamCodec.of((buffer, packet) -> packet.write(buffer), Change::read);

        private static Change read(RegistryFriendlyByteBuf buffer) {
            UUID id = buffer.readUUID();
            return new Change(id, buffer.readBoolean() ? readView(buffer, id) : null);
        }

        private void write(RegistryFriendlyByteBuf buffer) {
            buffer.writeUUID(id);
            buffer.writeBoolean(view != null);
            if (view != null) {
                writeView(buffer, view);
            }
        }

        @Override public Type<Change> type() { return TYPE; }
    }

    /** An empty error acknowledges a successful mutation. */
    public record Reply(Action action, String error) implements CustomPacketPayload {
        public static final Type<Reply> TYPE = QuestPayloads.type("reply");
        public static final StreamCodec<RegistryFriendlyByteBuf, Reply> CODEC = StreamCodec.of(
                (buffer, packet) -> {
                    buffer.writeEnum(packet.action);
                    buffer.writeUtf(packet.error, ERROR_LIMIT);
                },
                buffer -> new Reply(buffer.readEnum(Action.class), buffer.readUtf(ERROR_LIMIT)));

        @Override public Type<Reply> type() { return TYPE; }
    }

    static QuestView readView(RegistryFriendlyByteBuf buffer, UUID id) {
        return new QuestView(id, buffer.readEnum(QuestKind.class), buffer.readUtf(QuestText.TITLE_LIMIT),
                buffer.readUtf(QuestText.DESCRIPTION_LIMIT), buffer.readBoolean(), buffer.readBoolean(),
                buffer.readBoolean());
    }

    static void writeView(RegistryFriendlyByteBuf buffer, QuestView quest) {
        buffer.writeEnum(quest.kind());
        buffer.writeUtf(quest.title(), QuestText.TITLE_LIMIT);
        buffer.writeUtf(quest.description(), QuestText.DESCRIPTION_LIMIT);
        buffer.writeBoolean(quest.completed());
        buffer.writeBoolean(quest.milestone());
        buffer.writeBoolean(quest.sharedCompleted());
    }
}
