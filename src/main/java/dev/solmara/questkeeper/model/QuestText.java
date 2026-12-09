package dev.solmara.questkeeper.model;

import java.util.Objects;

public record QuestText(String title, String description) {
    public static final int TITLE_LIMIT = 100;
    public static final int DESCRIPTION_LIMIT = 1_000;

    public QuestText {
        title = Objects.requireNonNull(title).strip();
        description = Objects.requireNonNull(description).replace("\r\n", "\n").replace('\r', '\n');
        if (title.isBlank()) {
            throw new IllegalArgumentException("Enter a quest title.");
        }
        check(title, TITLE_LIMIT, false, "Title");
        check(description, DESCRIPTION_LIMIT, true, "Description");
    }

    private static void check(String value, int limit, boolean multiline, String field) {
        if (value.length() > limit) {
            throw new IllegalArgumentException(field + " can contain up to " + limit + " characters.");
        }
        if (value.codePoints().anyMatch(c -> c == 0xA7 || c >= 0xD800 && c <= 0xDFFF
                || Character.isISOControl(c) && !(multiline && c == '\n'))) {
            throw new IllegalArgumentException(field + " contains unsupported characters.");
        }
    }
}
