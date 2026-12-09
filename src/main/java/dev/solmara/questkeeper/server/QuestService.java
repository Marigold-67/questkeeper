package dev.solmara.questkeeper.server;

import dev.solmara.questkeeper.model.QuestKind;
import dev.solmara.questkeeper.model.QuestMove;
import dev.solmara.questkeeper.model.QuestText;
import dev.solmara.questkeeper.model.QuestView;

import java.io.IOException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;

/** Server-thread quest operations. The player argument comes from the authenticated connection. */
final class QuestService {
    private static final int QUEST_LIMIT = QuestKind.MAX_PER_LIST;
    private final QuestStore store;

    QuestService(QuestStore store) {
        this.store = store;
    }

    QuestDefinition createPersonal(UUID player, QuestText text) throws IOException {
        return create(QuestKind.PERSONAL, player.toString(), player, text, false);
    }

    QuestDefinition createManaged(QuestKind kind, String creator, UUID recipient, QuestText text) throws IOException {
        return createManaged(kind, creator, recipient, text, false);
    }

    QuestDefinition createManaged(QuestKind kind, String creator, UUID recipient, QuestText text, boolean milestone)
            throws IOException {
        if (kind == QuestKind.PERSONAL) {
            throw new IllegalArgumentException("Only a player can create a personal quest.");
        }
        return create(kind, creator, recipient, text, milestone);
    }

    private QuestDefinition create(QuestKind kind, String creator, UUID recipient, QuestText text, boolean milestone)
            throws IOException {
        var current = store.data();
        long count = current.quests().values().stream()
                .filter(quest -> quest.kind() == kind && Objects.equals(quest.recipient(), recipient)).count();
        if (count >= QUEST_LIMIT) {
            throw new IllegalArgumentException(kind.label() + " quests are limited to " + QUEST_LIMIT
                    + (kind == QuestKind.GLOBAL ? " across the server." : " per player."));
        }
        UUID id;
        do {
            id = UUID.randomUUID();
        } while (current.quests().containsKey(id));
        long now = System.currentTimeMillis();
        QuestDefinition quest = new QuestDefinition(id, kind, text, creator, recipient, now, now, milestone, 0);
        saveDefinition(quest);
        return quest;
    }

    List<QuestView> journal(UUID player) {
        List<QuestView> result = new ArrayList<>();
        for (QuestDefinition quest : store.data().quests().values()) {
            if (quest.visibleTo(player)) {
                result.add(view(quest, player));
            }
        }
        return result;
    }

    QuestView view(QuestDefinition quest, UUID player) {
        return quest.view(player != null && store.data().progressFor(quest.id()).containsKey(player));
    }

    QuestDefinition editPersonal(UUID player, UUID id, QuestText text) throws IOException {
        return edit(requirePersonal(player, id), text);
    }

    QuestDefinition removePersonal(UUID player, UUID id) throws IOException {
        return remove(requirePersonal(player, id));
    }

    QuestDefinition reorderPlayer(UUID player, QuestMove move) throws IOException {
        QuestDefinition source = requireMove(move);
        if (!source.visibleTo(player)) {
            throw new IllegalArgumentException("That quest is unavailable.");
        }
        if (source.kind() == QuestKind.GLOBAL) {
            throw new IllegalArgumentException("Only your personal and assigned quests can be reordered here.");
        }
        return reorder(source, move);
    }

    QuestDefinition reorderAdmin(UUID player, QuestKind category, QuestMove move) throws IOException {
        QuestDefinition source = requireMove(move);
        if (source.kind() != category || !Objects.equals(source.recipient(), player)) {
            throw new IllegalArgumentException("Choose a quest in the current list.");
        }
        return reorder(source, move);
    }

    private QuestDefinition requireMove(QuestMove move) {
        var source = move == null ? null : store.data().quests().get(move.source());
        if (source == null) {
            throw new IllegalArgumentException("That quest is unavailable.");
        }
        return source;
    }

    private QuestDefinition reorder(QuestDefinition source, QuestMove move) throws IOException {
        var current = store.data();
        QuestDefinition anchor = current.quests().get(move.anchor());
        if (anchor == null || !sameList(source, anchor)) {
            throw new IllegalArgumentException("Choose a drop position in the same list.");
        }
        var reordered = move.apply(current.quests(), quest -> sameList(source, quest));
        if (reordered != current.quests()) {
            store.commit(new QuestStore.Data(reordered, current.progress()));
        }
        return source;
    }

    private static boolean sameList(QuestDefinition first, QuestDefinition second) {
        return first.kind() == second.kind() && Objects.equals(first.recipient(), second.recipient());
    }

    QuestDefinition setCompleted(UUID player, UUID id, boolean completed) throws IOException {
        QuestDefinition quest = requireVisible(player, id);
        if (quest.kind() == QuestKind.GLOBAL && !quest.milestone()) {
            throw new IllegalArgumentException("Only a quest administrator can complete or reopen a global quest.");
        }
        var current = store.data();
        Map<UUID, Long> existing = current.progressFor(id);
        if (existing.containsKey(player) == completed) {
            return quest;
        }
        Map<UUID, Long> players = new LinkedHashMap<>(existing);
        if (completed) {
            players.put(player, System.currentTimeMillis());
        } else {
            players.remove(player);
        }
        Map<UUID, Map<UUID, Long>> progress = new LinkedHashMap<>(current.progress());
        if (players.isEmpty()) {
            progress.remove(id);
        } else {
            progress.put(id, players);
        }
        store.commit(new QuestStore.Data(current.quests(), progress));
        return quest;
    }

    List<QuestDefinition> managed() {
        return store.data().quests().values().stream().filter(quest -> quest.kind() != QuestKind.PERSONAL).toList();
    }

    List<QuestDefinition> profile(UUID player) {
        return store.data().quests().values().stream().filter(quest -> quest.visibleTo(player)).toList();
    }

    List<UUID> profileOwners() {
        var current = store.data();
        return java.util.stream.Stream.concat(
                current.quests().values().stream().map(QuestDefinition::recipient).filter(Objects::nonNull),
                current.progress().values().stream().flatMap(progress -> progress.keySet().stream()))
                .distinct().toList();
    }

    QuestDefinition editFromProfile(UUID player, UUID id, QuestText text) throws IOException {
        return edit(requireProfileQuest(player, id), text);
    }

    QuestDefinition removeFromProfile(UUID player, UUID id) throws IOException {
        return remove(requireProfileQuest(player, id));
    }

    private QuestDefinition requireProfileQuest(UUID player, UUID id) {
        QuestDefinition quest = requireVisible(player, id);
        if (quest.kind() == QuestKind.GLOBAL) {
            throw new IllegalArgumentException("Manage global quests from the Global page.");
        }
        return quest;
    }

    QuestDefinition completeGlobal(UUID id, boolean complete) throws IOException {
        QuestDefinition quest = requireManaged(id);
        if (quest.kind() != QuestKind.GLOBAL) {
            throw new IllegalArgumentException("Only global quests have shared completion.");
        }
        if ((quest.sharedCompletedAt() != 0) == complete) {
            return quest;
        }
        QuestDefinition changed = quest.withSharedCompletion(complete);
        saveDefinition(changed);
        return changed;
    }

    QuestDefinition requireManaged(UUID id) {
        QuestDefinition quest = store.data().quests().get(id);
        if (quest == null || quest.kind() == QuestKind.PERSONAL) {
            throw new IllegalArgumentException("No assigned or global quest has that ID.");
        }
        return quest;
    }

    Map<UUID, Long> progress(QuestDefinition quest) {
        return store.data().progressFor(quest.id());
    }

    QuestDefinition editManaged(UUID id, String title, String description) throws IOException {
        QuestDefinition quest = requireManaged(id);
        return edit(quest, new QuestText(title, description == null ? quest.text().description() : description));
    }

    QuestDefinition removeManaged(UUID id) throws IOException {
        return remove(requireManaged(id));
    }

    private QuestDefinition requireVisible(UUID player, UUID id) {
        QuestDefinition quest = store.data().quests().get(id);
        if (quest == null || !quest.visibleTo(player)) {
            throw new IllegalArgumentException("That quest is unavailable.");
        }
        return quest;
    }

    private QuestDefinition requirePersonal(UUID player, UUID id) {
        QuestDefinition quest = requireVisible(player, id);
        if (quest.kind() != QuestKind.PERSONAL) {
            throw new IllegalArgumentException("Only your personal quests can be edited or deleted here.");
        }
        return quest;
    }

    private QuestDefinition edit(QuestDefinition quest, QuestText text) throws IOException {
        if (quest.text().equals(text)) {
            return quest;
        }
        QuestDefinition replacement = quest.edit(text);
        saveDefinition(replacement);
        return replacement;
    }

    private void saveDefinition(QuestDefinition quest) throws IOException {
        var current = store.data();
        var quests = new LinkedHashMap<>(current.quests());
        quests.put(quest.id(), quest);
        store.commit(new QuestStore.Data(quests, current.progress()));
    }

    private QuestDefinition remove(QuestDefinition quest) throws IOException {
        var current = store.data();
        var quests = new LinkedHashMap<>(current.quests());
        var progress = new LinkedHashMap<>(current.progress());
        quests.remove(quest.id());
        progress.remove(quest.id());
        store.commit(new QuestStore.Data(quests, progress));
        return quest;
    }
}
