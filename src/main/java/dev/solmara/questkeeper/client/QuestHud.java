package dev.solmara.questkeeper.client;

import dev.solmara.questkeeper.client.HudLayout.Area;
import dev.solmara.questkeeper.client.HudLayout.Bounds;
import dev.solmara.questkeeper.client.HudSettings.Section;
import dev.solmara.questkeeper.model.QuestKind;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;

import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;

final class QuestHud {
    private static final int PANEL_WIDTH = 162;
    private static final int HEADER = 17;
    private static final int ROW = 11;
    private static final int GAP = 5;
    static final int GAMEPLAY_BOTTOM = 70;

    record Panel(Section section, Bounds bounds, float scale, int logicalWidth, Content content) {}

    private record Row(String label, boolean complete) {}
    record Content(List<Row> rows, int extra) {
        int height() {
            return HEADER + ROW * Math.max(1, rows.size() + (extra > 0 ? 1 : 0)) + 2;
        }

        boolean empty() {
            return rows.isEmpty();
        }
    }

    private final ClientJournal journal;
    private final HudSettings settings;
    private final Font font;
    private final Map<Section, Content> contents = new EnumMap<>(Section.class);
    private final Map<Section, Content> fittedContents = new EnumMap<>(Section.class);
    private boolean dirty = true;
    private int fittedWidth = -1;

    QuestHud(ClientJournal journal, HudSettings settings, Font font) {
        this.journal = journal;
        this.settings = settings;
        this.font = font;
    }

    void dataChanged() {
        dirty = true;
    }

    private void rebuild() {
        List<Row> mine = new ArrayList<>();
        List<Row> global = new ArrayList<>();
        int mineCount = 0;
        int globalCount = 0;
        for (var quest : journal.entries()) {
            if (settings.hidden(quest.id()) || quest.finished() && !settings.completed) {
                continue;
            }
            if (quest.kind() == QuestKind.GLOBAL) {
                globalCount++;
                append(global, quest.title(), quest.finished());
            } else {
                mineCount++;
                append(mine, quest.title(), quest.completed());
            }
        }
        contents.put(Section.MINE, new Content(List.copyOf(mine), mineCount - mine.size()));
        contents.put(Section.GLOBAL, new Content(List.copyOf(global), globalCount - global.size()));
        fittedWidth = -1;
        dirty = false;
    }

    private void append(List<Row> rows, String label, boolean complete) {
        if (rows.size() < settings.rows) {
            rows.add(new Row(label, complete));
        }
    }

    private void fitLabels(int logicalWidth) {
        if (fittedWidth == logicalWidth) {
            return;
        }
        int titleWidth = Math.max(0, logicalWidth - 22);
        contents.forEach((section, content) -> fittedContents.put(section, new Content(content.rows.stream()
                .map(row -> new Row(GuiText.fit(font, row.label, titleWidth), row.complete)).toList(), content.extra)));
        fittedWidth = logicalWidth;
    }

    void renderGameplay(GuiGraphics graphics) {
        if (!settings.enabled || graphics.guiHeight() < GAMEPLAY_BOTTOM + 20) {
            return;
        }
        Area area = new Area(graphics.guiWidth(), graphics.guiHeight() - GAMEPLAY_BOTTOM);
        for (Panel panel : panels(area, false)) {
            draw(graphics, panel, false, false);
        }
    }

    List<Panel> panels(Area area, boolean preview) {
        if (dirty) {
            rebuild();
        }
        Content mine = contents.get(Section.MINE);
        Content global = contents.get(Section.GLOBAL);
        boolean showMine = preview || settings.visible(Section.MINE) && !mine.empty();
        boolean showGlobal = preview || settings.visible(Section.GLOBAL) && !global.empty();
        int combined = (showMine ? mine.height() : 0) + (showGlobal ? global.height() : 0);
        if (combined == 0) {
            return List.of();
        }
        double scale = area.fitScale(settings.scale / 100.0, PANEL_WIDTH, combined, showMine && showGlobal ? GAP : 0);
        // Keep text at the selected scale and cap the extra horizontal space at the viewport edge.
        int availableWidth = Math.max(1, area.width() - 2 * HudLayout.MARGIN);
        int requestedWidth = (int) Math.round(PANEL_WIDTH * settings.width / 100.0);
        int logicalWidth = Math.max(1, Math.min(requestedWidth, (int) Math.floor(availableWidth / scale)));
        int width = Math.min(availableWidth, (int) Math.ceil(logicalWidth * scale));
        fitLabels(logicalWidth);
        int mineHeight = (int) Math.ceil(mine.height() * scale);
        int globalHeight = (int) Math.ceil(global.height() * scale);
        int top = HudLayout.MARGIN;
        List<Panel> panels = new ArrayList<>(2);
        if (showMine) {
            panels.add(new Panel(Section.MINE, area.place(settings.position(Section.MINE), width, mineHeight, top),
                    (float) scale, logicalWidth, fittedContents.get(Section.MINE)));
        }
        if (showGlobal) {
            int defaultY = showMine ? top + mineHeight + GAP : top;
            panels.add(new Panel(Section.GLOBAL,
                    area.place(settings.position(Section.GLOBAL), width, globalHeight, defaultY),
                    (float) scale, logicalWidth, fittedContents.get(Section.GLOBAL)));
        }
        return panels;
    }

    void draw(GuiGraphics graphics, Panel panel, boolean preview, boolean active) {
        Bounds box = panel.bounds;
        Content content = panel.content;
        var pose = graphics.pose();
        pose.pushPose();
        pose.translate(box.x(), box.y(), 0);
        pose.scale(panel.scale, panel.scale, 1);
        HudTheme theme = settings.theme;
        if (settings.opacity > 0) {
            graphics.fill(0, 0, panel.logicalWidth, content.height(), settings.withOpacity(theme.surface));
            if (theme.border != 0) {
                graphics.renderOutline(0, 0, panel.logicalWidth, content.height(), settings.withOpacity(theme.border));
            }
        }
        boolean visible = settings.visible(panel.section);
        graphics.drawString(font, panel.section.label, 6, 5, visible ? theme.heading : theme.muted, false);
        int y = HEADER;
        for (Row row : content.rows) {
            int color = row.complete ? theme.muted : theme.text;
            graphics.renderOutline(6, y, 7, 7, color);
            if (row.complete) {
                graphics.fill(8, y + 2, 11, y + 5, color);
            }
            graphics.drawString(font, row.label, 17, y, color, false);
            y += ROW;
        }
        if (content.extra > 0) {
            graphics.drawString(font, "+" + content.extra + " more in journal", 6, y, theme.muted, false);
        } else if (content.empty()) {
            graphics.drawString(font, "No quests to show", 6, y, theme.muted, false);
        }
        pose.popPose();
        if (preview) {
            graphics.renderOutline(box.x(), box.y(), box.width(), box.height(),
                    active ? 0xffffe080 : visible ? 0xffeeeeee : 0xff909090);
        }
    }
}
