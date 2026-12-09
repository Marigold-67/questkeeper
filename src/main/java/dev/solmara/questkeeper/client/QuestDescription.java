package dev.solmara.questkeeper.client;

import dev.solmara.questkeeper.model.QuestView;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.narration.NarratedElementType;
import net.minecraft.client.gui.narration.NarrationElementOutput;
import net.minecraft.network.chat.Component;
import net.minecraft.util.FormattedCharSequence;

import java.util.List;

final class QuestDescription extends QuestScrollText {
    private final Font font;
    private List<FormattedCharSequence> lines = List.of();
    private Component content = Component.empty();
    private String text;

    QuestDescription(Font font, int x, int y, int width, int height) {
        super(x, y, width, height, Component.literal("Quest description"));
        this.font = font;
    }

    void update(QuestView quest, boolean resetScroll) {
        update(quest == null ? null : quest.description(), resetScroll);
    }

    void update(String raw, boolean resetScroll) {
        visible = raw != null && getHeight() >= font.lineHeight + totalInnerPadding();
        if (!java.util.Objects.equals(raw, text)) {
            text = raw;
            content = raw == null ? Component.empty()
                    : raw.isBlank() ? Component.literal("No description.") : QuestFormatting.render(raw);
            lines = font.split(content, Math.max(1, getWidth() - totalInnerPadding() - 1));
        }
        setScrollAmount(resetScroll ? 0 : scrollAmount());
    }

    @Override protected int getInnerHeight() { return lines.size() * (font.lineHeight + 2); }
    @Override protected double scrollRate() { return font.lineHeight + 2; }

    @Override
    protected void renderContents(GuiGraphics graphics, int mouseX, int mouseY, float delta) {
        int y = getY() + innerPadding();
        for (var line : lines) {
            graphics.drawString(font, line, getX() + innerPadding(), y, 0xffdedede, false);
            y += font.lineHeight + 2;
        }
    }

    @Override
    protected void updateWidgetNarration(NarrationElementOutput output) {
        output.add(NarratedElementType.TITLE, content);
    }
}
