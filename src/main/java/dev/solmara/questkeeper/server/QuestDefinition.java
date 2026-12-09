package dev.solmara.questkeeper.server;

import dev.solmara.questkeeper.model.QuestKind;
import dev.solmara.questkeeper.model.QuestText;
import dev.solmara.questkeeper.model.QuestView;

import java.util.Objects;
import java.util.UUID;

record QuestDefinition(UUID id, QuestKind kind, QuestText text, String createdBy, UUID recipient,
                       long createdAt, long updatedAt, boolean milestone, long sharedCompletedAt) {
    QuestDefinition(UUID id, QuestKind kind, QuestText text, String createdBy, UUID recipient,
                    long createdAt, long updatedAt) {
        this(id, kind, text, createdBy, recipient, createdAt, updatedAt, false, 0);
    }

    QuestDefinition {
        Objects.requireNonNull(id);
        Objects.requireNonNull(kind);
        Objects.requireNonNull(text);
        Objects.requireNonNull(createdBy);
        if (createdBy.isBlank() || (kind == QuestKind.GLOBAL) != (recipient == null)
                || kind == QuestKind.PERSONAL && !recipient.toString().equals(createdBy)
                || createdAt <= 0 || updatedAt < createdAt || milestone && kind != QuestKind.GLOBAL
                || sharedCompletedAt != 0 && (kind != QuestKind.GLOBAL
                        || sharedCompletedAt < createdAt || sharedCompletedAt > updatedAt)) {
            throw new IllegalArgumentException("Invalid quest definition " + id);
        }
    }

    boolean visibleTo(UUID player) {
        return kind == QuestKind.GLOBAL || recipient.equals(player);
    }

    QuestDefinition edit(QuestText replacement) {
        return new QuestDefinition(id, kind, replacement, createdBy, recipient, createdAt,
                Math.max(updatedAt, System.currentTimeMillis()), milestone, sharedCompletedAt);
    }

    QuestView view(boolean completed) {
        return new QuestView(id, kind, text.title(), text.description(), completed, milestone,
                sharedCompletedAt != 0);
    }

    QuestDefinition withSharedCompletion(boolean completed) {
        long now = Math.max(updatedAt, System.currentTimeMillis());
        return new QuestDefinition(id, kind, text, createdBy, recipient, createdAt, now, milestone, completed ? now : 0);
    }
}
