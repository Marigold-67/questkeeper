package dev.solmara.questkeeper.client;

import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.network.chat.Style;

import java.util.Locale;

/** Renders a bounded, text-only subset of Markdown and named color tags. */
final class QuestFormatting {
    enum Color {
        PINK(0xffff9ed7), PURPLE(0xffc7a6ff), BLUE(0xff9bc3ff), CYAN(0xff8fe9f3),
        GREEN(0xffa4e9a1), YELLOW(0xffffe490), ORANGE(0xffffbd85), RED(0xffff9b9b), WHITE(0xffeeeeee);

        final int rgb;

        Color(int rgb) { this.rgb = rgb; }

        String key() { return name().toLowerCase(Locale.ROOT); }

        String label() { return key().substring(0, 1).toUpperCase(Locale.ROOT) + key().substring(1); }
    }

    private QuestFormatting() {}

    static Component render(String text) {
        MutableComponent result = Component.empty();
        String[] lines = text.split("\n", -1);
        for (int i = 0; i < lines.length; i++) {
            if (i > 0) result.append("\n");
            String line = lines[i];
            int indent = 0;
            while (indent < line.length() && line.charAt(indent) == ' ') indent++;
            if (line.startsWith("- ", indent)) {
                result.append(line.substring(0, indent) + "• ");
                line = line.substring(indent + 2);
            }
            inline(result, line, Style.EMPTY, 0);
        }
        return result;
    }

    private static void inline(MutableComponent result, String text, Style style, int depth) {
        if (depth == 6) {
            append(result, text, style);
            return;
        }
        int plain = 0;
        for (int i = 0; i < text.length(); i++) {
            String open;
            String close;
            Style nested;
            if (text.charAt(i) == '*' && (i == 0 || text.charAt(i - 1) != '*')) {
                open = text.startsWith("***", i) ? "***" : text.startsWith("**", i) ? "**" : "*";
                close = open;
                nested = switch (open.length()) {
                    case 1 -> style.withItalic(true);
                    case 2 -> style.withBold(true);
                    default -> style.withBold(true).withItalic(true);
                };
            } else if (text.charAt(i) == '[') {
                Color color = colorAt(text, i);
                if (color == null) continue;
                open = "[" + color.key() + "]";
                close = "[/" + color.key() + "]";
                nested = style.withColor(color.rgb & 0x00ffffff);
            } else {
                continue;
            }
            int start = i + open.length();
            int end = closing(text, close, start);
            if (end <= start) continue;
            append(result, text.substring(plain, i), style);
            inline(result, text.substring(start, end), nested, depth + 1);
            plain = end + close.length();
            i = plain - 1;
        }
        append(result, text.substring(plain), style);
    }

    private static int closing(String text, String marker, int from) {
        int index = text.indexOf(marker, from);
        if (!marker.startsWith("*")) return index;
        while (index >= 0) {
            int end = index + marker.length();
            if (text.charAt(index - 1) != '*' && (end == text.length() || text.charAt(end) != '*')) return index;
            index = text.indexOf(marker, index + 1);
        }
        return -1;
    }

    private static Color colorAt(String line, int index) {
        for (Color color : Color.values()) {
            if (line.startsWith("[" + color.key() + "]", index)) return color;
        }
        return null;
    }

    static String stripOuterColor(String line) {
        Color color = colorAt(line, 0);
        if (color == null) return line;
        String close = "[/" + color.key() + "]";
        int start = color.key().length() + 2;
        int end = line.length() - close.length();
        return end >= start && line.indexOf(close, start) == end ? line.substring(start, end) : line;
    }

    private static void append(MutableComponent target, String text, Style style) {
        if (!text.isEmpty()) target.append(Component.literal(text).withStyle(style));
    }
}
