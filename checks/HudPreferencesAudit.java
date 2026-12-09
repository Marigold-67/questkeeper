package dev.solmara.questkeeper.client;

import dev.solmara.questkeeper.client.HudSettings.Position;
import dev.solmara.questkeeper.client.HudSettings.Section;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.UUID;

public final class HudPreferencesAudit {
    public static void main(String[] args) throws Exception {
        Path root = Path.of(args[0]);
        Path file = root.resolve("config/questkeeper-hud.properties");
        var defaults = HudSettings.load(root);
        check(defaults.enabled && defaults.mine && defaults.global && !defaults.completed
                && defaults.theme == HudTheme.CLASSIC && defaults.scale == 100 && defaults.width == 100
                && defaults.rows == 5 && defaults.opacity == 100,
                "Missing preferences use the same Classic defaults as the original release");
        Files.createDirectories(file.getParent());
        Files.writeString(file, "enabled=false\nmy.enabled=false\nglobal.enabled=true\nscale=81\nmaxRows=7\n");
        var older = HudSettings.load(root);
        check(!older.enabled && !older.mine && older.global && older.scale == 81 && older.rows == 7
                        && older.theme == HudTheme.CLASSIC && older.width == 100,
                "Older preferences keep all existing values and use the Classic style");
        Files.writeString(file, "style=bogus\nenabled=incorrect\nscale=500\nwidth=600\nmaxRows=-1\n"
                + "my.x=NaN\nmy.y=0.25\nglobal.x=-2\nglobal.y=8\n");
        var invalid = HudSettings.load(root);
        check(invalid.theme == HudTheme.CLASSIC && invalid.enabled && invalid.scale == 140
                        && invalid.width == 250 && invalid.rows == 1
                        && invalid.position(Section.MINE) == null
                        && invalid.position(Section.GLOBAL).equals(new Position(0, 1)),
                "Unknown style and malformed values fall back or clamp");
        Files.writeString(file, "scale=-12\nwidth=-12\nmaxRows=100\nmy.x=Infinity\nmy.y=0.25\n");
        var clamped = HudSettings.load(root);
        check(clamped.scale == 60 && clamped.width == 75
                        && clamped.rows == 10 && clamped.position(Section.MINE) == null,
                "Opposite bounds and non-finite anchors are handled");
        for (HudTheme theme : HudTheme.values()) {
            for (int mask = 0; mask < 16; mask++) {
                var settings = HudSettings.load(root);
                settings.theme = theme;
                settings.enabled = (mask & 1) != 0;
                settings.mine = (mask & 2) != 0;
                settings.global = (mask & 4) != 0;
                settings.completed = (mask & 8) != 0;
                settings.rows = mask % 10 + 1;
                settings.scale = 60 + mask * 5;
                settings.width = 75 + mask * 11;
                settings.opacity = mask * 6;
                settings.position(Section.MINE, new Position(0.75, 0.125));
                settings.position(Section.GLOBAL, new Position(0.30, 0.625));
                settings.save();
                var check = HudSettings.load(root);
                if (check.theme != theme || check.enabled != settings.enabled || check.mine != settings.mine
                        || check.global != settings.global || check.completed != settings.completed
                        || check.scale != settings.scale || check.width != settings.width || check.rows != settings.rows
                        || check.opacity != settings.opacity
                        || !check.position(Section.MINE).equals(settings.position(Section.MINE))
                        || !check.position(Section.GLOBAL).equals(settings.position(Section.GLOBAL))
                        || check.visible(Section.MINE) != (settings.enabled && settings.mine)
                        || check.visible(Section.GLOBAL) != (settings.enabled && settings.global)) {
                    throw new AssertionError("HUD settings mismatch for " + theme + " mask " + mask);
                }
            }
        }
        check(true, "Every theme, visibility and opacity combination tested survives restart");
        var reset = HudSettings.load(root);
        reset.resetPositions();
        reset.save();
        check(HudSettings.load(root).position(Section.MINE) == null
                        && HudSettings.load(root).position(Section.GLOBAL) == null,
                "Reset removes both saved positions");
        UUID hidden = UUID.randomUUID();
        reset.toggleHidden(hidden);
        var hiddenAfterReload = HudSettings.load(root);
        check(hiddenAfterReload.hidden(hidden) && !hiddenAfterReload.hidden(UUID.randomUUID()),
                "Hide preferences apply only to the selected quest");
        hiddenAfterReload.toggleHidden(hidden);
        check(!HudSettings.load(root).hidden(hidden), "Showing the quest clears persisted visibility override");
        reset.opacity = 0;
        check(reset.withOpacity(0xee123456) == 0x00123456, "Zero opacity clears the surface alpha");
        reset.opacity = 50;
        check(reset.withOpacity(0xee123456) == 0x77123456, "Opacity scales alpha while preserving the theme color");
        Path blocked = root.resolve("blocked");
        Files.createDirectories(blocked);
        Files.writeString(blocked.resolve("config"), "No directory");
        var unsaved = HudSettings.load(blocked);
        unsaved.enabled = false;
        try {
            unsaved.save();
            throw new AssertionError("Expected preference save to fail");
        } catch (IOException expected) {
            check(Files.readString(blocked.resolve("config")).equals("No directory") && !unsaved.enabled,
                    "Unwritable preference directory fails without modifying its existing file");
        }
        System.out.println("QUESTKEEPER_HUD_PREFERENCES_PASSED");
    }

    private static void check(boolean passed, String label) {
        if (!passed) throw new AssertionError(label);
        System.out.println("PASS " + label);
    }
}
