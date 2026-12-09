package dev.solmara.questkeeper.client;

import dev.solmara.questkeeper.model.QuestText;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.MultilineTextField;
import net.minecraft.client.gui.components.Whence;
import net.minecraft.client.gui.narration.NarratedElementType;
import net.minecraft.client.gui.narration.NarrationElementOutput;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.minecraft.util.StringUtil;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;
import java.util.regex.Pattern;

/** Uses the vanilla text field for selection, clipboard shortcuts, wrapping and cursor movement. */
public final class DescriptionEditor extends QuestScrollText {
    private static final Pattern LIST_PREFIX = Pattern.compile("^ *(?:- |[0-9]+\\. )");
    private final Font font;
    private final TextField field;
    private boolean selecting;

    DescriptionEditor(Font font, int x, int y, int width, int height) {
        super(x, y, width, height, Component.literal("Description"));
        this.font = font;
        field = new TextField(font, Math.max(1, width - totalInnerPadding() - 1));
        field.setCharacterLimit(QuestText.DESCRIPTION_LIMIT);
        field.setCursorListener(this::scrollToCursor);
    }

    public String getValue() { return field.value(); }
    public void setValue(String value) { field.setValue(value); }
    void setValueListener(Consumer<String> listener) { field.setValueListener(listener); }

    boolean wrap(String first, String last) {
        var selection = field.selection();
        int start = selection.beginIndex();
        int end = selection.endIndex();
        String text = field.getSelectedText();
        String replacement = text.isEmpty() ? first + "text" + last
                : String.join("\n", text.lines().map(line -> wrapLine(line, first, last)).toList())
                        + (text.endsWith("\n") ? "\n" : "");
        if (!replace(start, end, replacement)) return false;
        if (text.isEmpty()) select(start + first.length(), start + first.length() + 4);
        else select(start, start + replacement.length());
        return true;
    }

    private static String wrapLine(String line, String first, String last) {
        if (line.isEmpty()) return line;
        var bullet = LIST_PREFIX.matcher(line);
        String prefix = bullet.find() ? bullet.group() : "";
        line = line.substring(prefix.length());
        if (line.isEmpty()) return prefix;
        if (first.equals(last) && line.length() > first.length() + last.length()) {
            int leading = 0;
            int trailing = 0;
            while (leading < line.length() && line.charAt(leading) == '*') leading++;
            while (trailing < line.length() && line.charAt(line.length() - 1 - trailing) == '*') trailing++;
            if (leading == trailing && (leading == first.length() || leading == 3)) {
                return prefix + line.substring(first.length(), line.length() - last.length());
            }
        }
        if (first.startsWith("[") && line.startsWith("[")) {
            line = QuestFormatting.stripOuterColor(line);
        }
        return prefix + first + line + last;
    }

    boolean list(boolean numbered) {
        String text = field.value();
        var selection = field.selection();
        int start = text.lastIndexOf('\n', selection.beginIndex() - 1) + 1;
        int end = text.indexOf('\n', Math.max(start, selection.endIndex() - 1));
        if (end < 0) end = text.length();
        String[] lines = text.substring(start, end).split("\n", -1);
        List<String> formatted = new ArrayList<>(lines.length);
        for (int i = 0; i < lines.length; i++) {
            String line = lines[i].replaceFirst("^(- |[0-9]+\\. )", "");
            formatted.add((numbered ? (i + 1) + ". " : "- ") + line);
        }
        String replacement = String.join("\n", formatted);
        if (!replace(start, end, replacement)) return false;
        if (selection.beginIndex() != selection.endIndex()) select(start, start + replacement.length());
        return true;
    }

    private boolean replace(int start, int end, String replacement) {
        if (field.value().length() - (end - start) + replacement.length() > field.characterLimit()) return false;
        select(start, end);
        field.insertText(replacement);
        return true;
    }

    private void select(int start, int end) {
        field.setSelecting(false);
        field.seekCursor(Whence.ABSOLUTE, start);
        field.setSelecting(true);
        field.seekCursor(Whence.ABSOLUTE, end);
        field.setSelecting(false);
    }

    private void seek(double x, double y, boolean extend) {
        field.setSelecting(extend);
        field.seekCursorToPoint(x - getX() - innerPadding(), y - getY() - innerPadding() + scrollAmount());
        field.setSelecting(false);
    }

    @Override
    public boolean mouseClicked(double x, double y, int button) {
        if (!active || !visible || button != 0) return false;
        if (!isMouseOver(x, y)) return super.mouseClicked(x, y, button);
        selecting = true;
        seek(x, y, Screen.hasShiftDown());
        return true;
    }

    @Override
    public boolean mouseDragged(double x, double y, int button, double dx, double dy) {
        if (selecting && button == 0) {
            seek(x, y, true);
            return true;
        }
        return super.mouseDragged(x, y, button, dx, dy);
    }

    @Override
    public boolean mouseReleased(double x, double y, int button) {
        selecting = false;
        return super.mouseReleased(x, y, button);
    }

    @Override
    public boolean keyPressed(int key, int scan, int modifiers) {
        return active && isFocused() && field.keyPressed(key);
    }

    @Override
    public boolean charTyped(char character, int modifiers) {
        if (!active || !isFocused() || !StringUtil.isAllowedChatCharacter(character)) return false;
        field.insertText(Character.toString(character));
        return true;
    }

    private void scrollToCursor() {
        int top = field.getLineAtCursor() * font.lineHeight;
        int visibleHeight = getHeight() - totalInnerPadding();
        if (top < scrollAmount()) setScrollAmount(top);
        else if (top + font.lineHeight > scrollAmount() + visibleHeight) {
            setScrollAmount(top + font.lineHeight - visibleHeight);
        }
    }

    @Override protected int getInnerHeight() { return field.getLineCount() * font.lineHeight; }
    @Override protected double scrollRate() { return font.lineHeight; }

    @Override
    protected void renderContents(GuiGraphics graphics, int mouseX, int mouseY, float delta) {
        String text = field.value();
        int left = getX() + innerPadding();
        int y = getY() + innerPadding();
        if (text.isEmpty() && !isFocused()) {
            graphics.drawString(font, "Write a description.", left, y, 0xff888888, false);
            return;
        }
        var selection = field.selection();
        int cursorLine = field.getLineAtCursor();
        for (int index = 0; index < field.getLineCount(); index++) {
            Span line = field.line(index);
            int start = line.beginIndex();
            int end = line.endIndex();
            if (withinContentAreaTopBottom(y, y + font.lineHeight)) {
                if (isFocused() && field.hasSelection()) {
                    int from = Math.max(start, selection.beginIndex());
                    int to = Math.min(end, selection.endIndex());
                    if (from < to) {
                        graphics.fill(left + font.width(text.substring(start, from)), y,
                                left + font.width(text.substring(start, to)), y + font.lineHeight, 0xff364b78);
                    }
                }
                graphics.drawString(font, text.substring(start, end), left, y, 0xffeeeeee, false);
                if (isFocused() && index == cursorLine && (System.currentTimeMillis() / 500) % 2 == 0) {
                    int cursor = Math.clamp(field.cursor(), start, end);
                    int x = left + font.width(text.substring(start, cursor));
                    graphics.fill(x, y, x + 1, y + font.lineHeight, 0xffeeeeee);
                }
            }
            y += font.lineHeight;
        }
    }

    @Override
    protected void updateWidgetNarration(NarrationElementOutput narration) {
        narration.add(NarratedElementType.TITLE, Component.literal("Description. " + field.value()));
    }

    private record Span(int beginIndex, int endIndex) {}

    private static final class TextField extends MultilineTextField {
        TextField(Font font, int width) { super(font, width); }

        Span selection() {
            var selection = getSelected();
            return new Span(selection.beginIndex(), selection.endIndex());
        }

        Span line(int index) {
            var line = getLineView(index);
            return new Span(line.beginIndex(), line.endIndex());
        }
    }
}
