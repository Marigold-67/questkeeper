package dev.solmara.questkeeper.server;

import com.google.gson.Gson;
import com.google.gson.stream.JsonReader;
import com.google.gson.stream.JsonToken;
import com.google.gson.stream.JsonWriter;
import dev.solmara.questkeeper.model.QuestKind;

import java.io.BufferedWriter;
import java.io.IOException;
import java.io.Reader;
import java.io.Writer;
import java.nio.channels.Channels;
import java.nio.channels.FileChannel;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.StandardOpenOption;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/** World-local storage. Changes become visible only after a successful atomic replacement. */
final class QuestStore {
    private static final Gson JSON = new Gson();
    private static final int FORMAT = 3;

    record Progress(UUID quest, UUID player, long completedAt) {}
    private record Save(Integer format, List<QuestDefinition> quests, List<Progress> progress) {}

    record Data(LinkedHashMap<UUID, QuestDefinition> quests, Map<UUID, Map<UUID, Long>> progress) {
        Data() {
            this(new LinkedHashMap<>(), new LinkedHashMap<>());
        }

        Map<UUID, Long> progressFor(UUID quest) {
            return progress.getOrDefault(quest, Map.of());
        }
    }

    private final Path file;
    private Data data;

    QuestStore(Path file) throws IOException {
        this.file = file;
        this.data = read();
    }

    Data data() {
        return data;
    }

    private Data read() throws IOException {
        try (JsonReader reader = new UniqueNamesReader(Files.newBufferedReader(file, StandardCharsets.UTF_8))) {
            Save save = JSON.getAdapter(Save.class).read(reader);
            if (reader.peek() != JsonToken.END_DOCUMENT || save == null || save.format == null
                    || save.format < 1 || save.format > FORMAT || save.quests == null || save.progress == null) {
                throw new IOException("Missing or unsupported Questkeeper save format.");
            }
            Data loaded = new Data();
            for (QuestDefinition quest : save.quests) {
                if (quest == null || save.format == 1 && quest.milestone()
                        || save.format < FORMAT && !quest.milestone() && quest.sharedCompletedAt() != 0
                        || loaded.quests.putIfAbsent(quest.id(), quest) != null) {
                    throw new IOException("Invalid or duplicate quest ID in the save.");
                }
            }
            for (Progress progress : save.progress) {
                if (progress == null || progress.player == null || progress.completedAt <= 0) {
                    throw new IOException("Invalid completion record in the save.");
                }
                QuestDefinition quest = loaded.quests.get(progress.quest);
                if (quest == null || !quest.visibleTo(progress.player)) {
                    throw new IOException("Completion record refers to an unavailable quest.");
                }
                if (quest.kind() == QuestKind.GLOBAL && quest.milestone() != (save.format == FORMAT)) {
                    throw new IOException("This quest type cannot have player checkmarks in save format " + save.format);
                }
                Map<UUID, Long> players = loaded.progress.computeIfAbsent(quest.id(), id -> new LinkedHashMap<>());
                if (players.putIfAbsent(progress.player, progress.completedAt) != null) {
                    throw new IOException("Duplicate completion record in the save.");
                }
            }
            if (save.format < FORMAT) {
                // Discard the old checkmarks on normal globals. Older milestones stored only shared status.
                loaded.progress.keySet().removeIf(id -> loaded.quests.get(id).kind() == QuestKind.GLOBAL);
            }
            return loaded;
        } catch (NoSuchFileException missing) {
            if (Files.notExists(file)) {
                return new Data();
            }
            throw missing;
        } catch (RuntimeException malformed) {
            throw new IOException("Invalid Questkeeper save file.", malformed);
        }
    }

    void commit(Data next) throws IOException {
        List<Progress> progress = new ArrayList<>();
        next.progress.forEach((quest, players) -> players.forEach(
                (player, completedAt) -> progress.add(new Progress(quest, player, completedAt))));
        Save save = new Save(FORMAT, List.copyOf(next.quests.values()), progress);
        Files.createDirectories(file.getParent());
        Path temporary = Files.createTempFile(file.getParent(), "questkeeper-", ".tmp");
        try {
            try (FileChannel channel = FileChannel.open(temporary, StandardOpenOption.WRITE);
                 Writer writer = new BufferedWriter(Channels.newWriter(channel, StandardCharsets.UTF_8))) {
                JsonWriter json = new JsonWriter(writer);
                json.setIndent("  ");
                JSON.getAdapter(Save.class).write(json, save);
                json.flush();
                channel.force(true);
            }
            Files.move(temporary, file, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
        } catch (IOException | RuntimeException failure) {
            try {
                Files.deleteIfExists(temporary);
            } catch (IOException cleanup) {
                failure.addSuppressed(cleanup);
            }
            throw failure;
        }
        data = next;
    }

    /** A repeated property is ambiguous in a world save. Gson normally accepts the last value. */
    private static final class UniqueNamesReader extends JsonReader {
        private final Deque<Set<String>> names = new ArrayDeque<>();

        UniqueNamesReader(Reader reader) {
            super(reader);
        }

        @Override public void beginObject() throws IOException {
            super.beginObject();
            names.push(new HashSet<>());
        }

        @Override public String nextName() throws IOException {
            String name = super.nextName();
            if (!names.peek().add(name)) {
                throw new IOException("Duplicate Questkeeper property at " + getPath());
            }
            return name;
        }

        @Override public void endObject() throws IOException {
            super.endObject();
            names.pop();
        }
    }
}
