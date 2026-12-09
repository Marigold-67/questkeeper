package dev.solmara.questkeeper.client;

import com.mojang.logging.LogUtils;
import org.slf4j.Logger;

import java.io.IOException;
import java.io.Reader;
import java.io.Writer;
import java.nio.file.Files;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.Properties;
import java.util.Set;
import java.util.HashSet;
import java.util.UUID;
import java.util.stream.Collectors;

final class HudSettings {
    private static final Logger LOGGER = LogUtils.getLogger();
    static final int MIN_SCALE = 60;
    static final int MAX_SCALE = 140;
    static final int MIN_WIDTH = 75;
    static final int MAX_WIDTH = 250;
    static final int MAX_ROWS = 10;

    enum Section {
        MINE("My Quests", "my"),
        GLOBAL("Global Quests", "global");

        final String label;
        final String key;

        Section(String label, String key) {
            this.label = label;
            this.key = key;
        }
    }

    record Position(double x, double y) {
        Position {
            x = clamp(x);
            y = clamp(y);
        }

        private static double clamp(double value) {
            return Double.isFinite(value) ? Math.clamp(value, 0.0, 1.0) : 0.0;
        }
    }

    private final Path file;
    boolean enabled = true;
    boolean mine = true;
    boolean global = true;
    boolean completed = false;
    HudTheme theme = HudTheme.CLASSIC;
    int scale = 100;
    int width = 100;
    int rows = 5;
    int opacity = 100;
    private final Set<UUID> hidden = new HashSet<>();
    private final Position[] positions = new Position[Section.values().length];

    private HudSettings(Path file) {
        this.file = file;
    }

    static HudSettings load(Path gameDirectory) {
        var settings = new HudSettings(gameDirectory.resolve("config/questkeeper-hud.properties"));
        var properties = new Properties();
        try (Reader reader = Files.newBufferedReader(settings.file)) {
            properties.load(reader);
            settings.enabled = bool(properties, "enabled", true);
            settings.mine = bool(properties, "my.enabled", true);
            settings.global = bool(properties, "global.enabled", true);
            settings.completed = bool(properties, "showCompleted", false);
            settings.theme = HudTheme.fromKey(properties.getProperty("style"));
            settings.scale = integer(properties, "scale", 100, MIN_SCALE, MAX_SCALE);
            settings.width = integer(properties, "width", 100, MIN_WIDTH, MAX_WIDTH);
            settings.rows = integer(properties, "maxRows", 5, 1, MAX_ROWS);
            settings.opacity = integer(properties, "opacity", 100, 0, 100);
            for (String id : properties.getProperty("hidden", "").split(",")) {
                if (id.length() == 36) {
                    try {
                        settings.hidden.add(UUID.fromString(id));
                    } catch (IllegalArgumentException ignored) {
                        // Keep other valid quest IDs if one entry was corrupted.
                    }
                }
            }
            for (Section section : Section.values()) {
                settings.position(section, readPosition(properties, section.key));
            }
        } catch (NoSuchFileException ignored) {
            // Defaults are used on a new client.
        } catch (IOException | IllegalArgumentException failure) {
            LOGGER.warn("Could not read Questkeeper HUD preferences from {}", settings.file, failure);
        }
        return settings;
    }

    boolean visible(Section section) {
        return enabled && (section == Section.MINE ? mine : global);
    }

    boolean hidden(UUID id) {
        return hidden.contains(id);
    }

    void toggleHidden(UUID id) throws IOException {
        boolean wasHidden = hidden.remove(id);
        if (!wasHidden) hidden.add(id);
        try {
            save();
        } catch (IOException failure) {
            if (wasHidden) hidden.add(id);
            else hidden.remove(id);
            throw failure;
        }
    }

    int withOpacity(int argb) {
        return (argb & 0x00ffffff) | (((argb >>> 24) * opacity + 50) / 100 << 24);
    }

    Position position(Section section) {
        return positions[section.ordinal()];
    }

    void position(Section section, Position position) {
        positions[section.ordinal()] = position;
    }

    void resetPositions() {
        for (Section section : Section.values()) {
            position(section, null);
        }
    }

    void save() throws IOException {
        var properties = new Properties();
        properties.setProperty("enabled", Boolean.toString(enabled));
        properties.setProperty("my.enabled", Boolean.toString(mine));
        properties.setProperty("global.enabled", Boolean.toString(global));
        properties.setProperty("showCompleted", Boolean.toString(completed));
        properties.setProperty("style", theme.key());
        properties.setProperty("scale", Integer.toString(scale));
        properties.setProperty("width", Integer.toString(width));
        properties.setProperty("maxRows", Integer.toString(rows));
        properties.setProperty("opacity", Integer.toString(opacity));
        properties.setProperty("hidden", hidden.stream().map(UUID::toString).sorted().collect(Collectors.joining(",")));
        for (Section section : Section.values()) {
            Position pos = position(section);
            if (pos != null) {
                properties.setProperty(section.key + ".x", Double.toString(pos.x()));
                properties.setProperty(section.key + ".y", Double.toString(pos.y()));
            }
        }
        Files.createDirectories(file.getParent());
        Path temporary = Files.createTempFile(file.getParent(), "questkeeper-hud-", ".tmp");
        try {
            try (Writer writer = Files.newBufferedWriter(temporary)) {
                properties.store(writer, "Questkeeper client HUD");
            }
            Files.move(temporary, file, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
        } finally {
            Files.deleteIfExists(temporary);
        }
    }

    private static boolean bool(Properties properties, String key, boolean fallback) {
        return switch (properties.getProperty(key, "")) {
            case "true" -> true;
            case "false" -> false;
            default -> fallback;
        };
    }

    private static int integer(Properties properties, String key, int fallback, int min, int max) {
        try {
            return Math.clamp(Integer.parseInt(properties.getProperty(key, "")), min, max);
        } catch (NumberFormatException ignored) {
            return fallback;
        }
    }

    private static Position readPosition(Properties properties, String key) {
        try {
            double x = Double.parseDouble(properties.getProperty(key + ".x", "NaN"));
            double y = Double.parseDouble(properties.getProperty(key + ".y", "NaN"));
            return Double.isFinite(x) && Double.isFinite(y) ? new Position(x, y) : null;
        } catch (NumberFormatException ignored) {
            return null;
        }
    }
}
