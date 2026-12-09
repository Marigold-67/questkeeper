package dev.solmara.questkeeper.model;

public enum QuestKind {
    PERSONAL("Personal"),
    ASSIGNED("Assigned"),
    GLOBAL("Global");

    public static final int MAX_PER_LIST = 100;

    private final String label;

    QuestKind(String label) {
        this.label = label;
    }

    public String label() {
        return label;
    }
}
