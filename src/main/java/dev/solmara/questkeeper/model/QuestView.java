package dev.solmara.questkeeper.model;

import java.util.UUID;

/** Everything a recipient needs for one journal entry. */
public record QuestView(UUID id, QuestKind kind, String title, String description, boolean completed,
                        boolean milestone, boolean sharedCompleted) {
    public QuestView(UUID id, QuestKind kind, String title, String description, boolean completed) {
        this(id, kind, title, description, completed, false, false);
    }

    public boolean finished() {
        return completed || sharedCompleted;
    }
}
