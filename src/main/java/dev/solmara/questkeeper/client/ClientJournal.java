package dev.solmara.questkeeper.client;

import dev.solmara.questkeeper.model.QuestView;
import dev.solmara.questkeeper.network.QuestPayloads.Action;
import dev.solmara.questkeeper.network.QuestPayloads.Change;
import dev.solmara.questkeeper.network.QuestPayloads.Reordered;
import dev.solmara.questkeeper.network.QuestPayloads.Snapshot;

import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;

final class ClientJournal {
    private LinkedHashMap<UUID, QuestView> entries = new LinkedHashMap<>();
    private Map<UUID, QuestView> incoming;
    private boolean ready;
    private String syncError = "";
    private String mutationError = "";
    private Action pending;

    Collection<QuestView> entries() {
        return entries.values();
    }

    QuestView get(UUID id) {
        return entries.get(id);
    }

    boolean ready() {
        return ready;
    }

    String syncError() {
        return syncError;
    }

    String mutationError() {
        return mutationError;
    }

    boolean busy() {
        return pending != null;
    }

    void begin(Action action) {
        pending = action;
        mutationError = "";
    }

    void finish(Action action, String error) {
        if (pending == action) {
            pending = null;
            mutationError = error;
        }
    }

    void startSync() {
        syncError = "";
    }

    boolean accept(Snapshot packet) {
        if (packet.first()) {
            incoming = new LinkedHashMap<>();
        }
        if (incoming == null) {
            return false;
        }
        for (QuestView quest : packet.quests()) {
            incoming.put(quest.id(), quest);
        }
        if (!packet.last()) {
            return false;
        }
        entries.clear();
        entries.putAll(incoming);
        incoming = null;
        ready = true;
        syncError = "";
        return true;
    }

    void accept(Change packet) {
        if (packet.view() == null) {
            entries.remove(packet.id());
        } else {
            entries.put(packet.id(), packet.view());
        }
    }

    void accept(Reordered packet) {
        QuestView source = entries.get(packet.move().source());
        if (source != null) {
            entries = packet.move().apply(entries, quest -> quest.kind() == source.kind());
        }
    }

    void syncFailed(String error) {
        incoming = null;
        ready = false;
        syncError = error;
    }

    void clear() {
        entries.clear();
        incoming = null;
        ready = false;
        syncError = "";
        mutationError = "";
        pending = null;
    }
}
