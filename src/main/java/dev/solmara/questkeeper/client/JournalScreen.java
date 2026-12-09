package dev.solmara.questkeeper.client;

import dev.solmara.questkeeper.model.QuestKind;
import dev.solmara.questkeeper.model.QuestMove;
import dev.solmara.questkeeper.model.QuestView;
import dev.solmara.questkeeper.network.QuestPayloads;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.Checkbox;
import net.minecraft.client.gui.components.ObjectSelectionList;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.gui.screens.ConfirmScreen;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;

import java.io.IOException;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

final class JournalScreen extends Screen {
    private final ClientJournal journal = QuestClient.JOURNAL;
    private final Map<QuestKind, Button> tabs = new EnumMap<>(QuestKind.class);
    private QuestKind category = QuestKind.PERSONAL;
    private UUID selected;
    private QuestList list;
    private Checkbox completed;
    private QuestDescription description;
    private Button add;
    private Button edit;
    private Button delete;
    private Button retry;
    private Button hudVisibility;
    private int detailX;
    private int detailWidth;
    private int contentTop;
    private int contentBottom;
    private int checkboxY;
    private String notice = "";

    JournalScreen() {
        super(Component.literal("Questkeeper"));
    }

    @Override
    protected void init() {
        completed = null;
        boolean compact = height < 185;
        contentTop = compact ? 43 : 49;
        contentBottom = height - (compact ? 44 : 49);
        checkboxY = contentTop + (compact ? 15 : 20);
        int contentWidth = Math.min(544, width - 18);
        int left = (width - contentWidth) / 2;
        int listWidth = (contentWidth - 8) * 47 / 100;
        detailX = left + listWidth + 8;
        detailWidth = contentWidth - listWidth - 8;
        int tabWidth = (contentWidth - 8) / 3;
        for (QuestKind kind : QuestKind.values()) {
            tabs.put(kind, addRenderableWidget(Button.builder(Component.literal(kind.label()),
                    button -> switchTab(kind)).bounds(left + kind.ordinal() * (tabWidth + 4),
                    compact ? 19 : 25, tabWidth, 20).build()));
        }
        list = addRenderableWidget(new QuestList(left, listWidth, Math.max(20, contentBottom - contentTop)));
        int descriptionY = checkboxY + (compact ? 18 : 24);
        description = addRenderableWidget(new QuestDescription(font, detailX, descriptionY,
                detailWidth - DragScrollBar.WIDTH,
                Math.max(0, contentBottom - descriptionY)));
        int visibilityWidth = Math.min(87, detailWidth / 2);
        hudVisibility = addRenderableWidget(Button.builder(Component.literal("Hide HUD"), button -> toggleHud())
                .bounds(detailX + detailWidth - visibilityWidth - 2, checkboxY - 2, visibilityWidth, 16)
                .tooltip(Tooltip.create(Component.literal("Show or hide only this quest in your HUD."))).build());
        if (QuestClient.mayOpenAdmin()) {
            addRenderableWidget(Button.builder(Component.literal("Admin"), button -> minecraft.setScreen(new AdminScreen(this)))
                    .bounds(left + contentWidth - 57, compact ? 1 : 4, 57, 16).build());
        }

        int buttonWidth = (contentWidth - 16) / 5;
        int x = left;
        add = button("Add Quest", x, buttonWidth, () -> minecraft.setScreen(new QuestForm(this, null)));
        x += buttonWidth + 4;
        edit = button("Edit Quest", x, buttonWidth, () -> {
            QuestView quest = journal.get(selected);
            if (quest != null) {
                minecraft.setScreen(new QuestForm(this, quest));
            }
        });
        x += buttonWidth + 4;
        delete = button("Delete", x, buttonWidth, this::confirmDelete);
        x += buttonWidth + 4;
        button("Edit HUD", x, buttonWidth, () -> minecraft.setScreen(new HudEditor(this)));
        button("Close", x + buttonWidth + 4, buttonWidth, this::onClose);
        retry = button("Retry", left, buttonWidth, QuestClient::requestSync);
        refresh();
    }

    private void toggleHud() {
        QuestView quest = journal.get(selected);
        if (quest == null) return;
        try {
            QuestClient.settings().toggleHidden(quest.id());
            QuestClient.hud().dataChanged();
            notice = "";
            updateHudVisibility(quest);
        } catch (IOException failure) {
            notice("Could not save your HUD preferences.");
        }
    }

    private void updateHudVisibility(QuestView quest) {
        hudVisibility.visible = quest != null;
        if (quest != null) {
            boolean hidden = QuestClient.settings().hidden(quest.id());
            hudVisibility.setMessage(Component.literal(hidden ? "Show HUD" : "Hide HUD"));
        }
    }

    private Button button(String text, int x, int w, Runnable click) {
        return addRenderableWidget(Button.builder(Component.literal(text), button -> click.run())
                .bounds(x, height - 26, w, 20).build());
    }

    private void switchTab(QuestKind kind) {
        list.cancelOrderDrag();
        selected = null;
        category = kind;
        notice = "";
        list.setScrollAmount(0);
        refresh();
    }

    private void confirmDelete() {
        QuestView quest = journal.get(selected);
        if (quest != null) {
            minecraft.setScreen(new ConfirmScreen(confirmed -> {
                if (confirmed && !QuestClient.submit(QuestPayloads.Request.delete(quest.id()))) {
                    notice("Questkeeper is busy or unavailable.");
                }
                minecraft.setScreen(this);
            }, Component.literal("Delete quest?"), Component.literal(quest.title())));
        }
    }

    void refresh() {
        List<QuestEntry> rows = new ArrayList<>();
        QuestEntry selectedRow = null;
        for (QuestView quest : journal.entries()) {
            if (quest.kind() == category) {
                QuestEntry row = new QuestEntry(quest);
                rows.add(row);
                if (quest.id().equals(selected)) {
                    selectedRow = row;
                }
            }
        }
        list.setRows(rows, selectedRow);
        for (var entry : tabs.entrySet()) {
            entry.getValue().active = entry.getKey() != category;
        }
        detail(selectedRow == null ? null : selectedRow.quest);
    }

    private void detail(QuestView quest) {
        UUID id = quest == null ? null : quest.id();
        boolean selectionChanged = !java.util.Objects.equals(selected, id);
        selected = id;
        description.update(quest, selectionChanged);
        updateHudVisibility(quest);
        boolean available = journal.ready() && !journal.busy();
        boolean personal = category == QuestKind.PERSONAL;
        boolean retryFocused = getFocused() == retry;
        retry.visible = !journal.ready() && !journal.syncError().isEmpty();
        add.visible = personal && !retry.visible;
        edit.visible = delete.visible = personal;
        add.active = personal && available;
        edit.active = delete.active = add.active && quest != null;
        if (retryFocused && !retry.visible) {
            setFocused(add.active ? add : null);
        }
        boolean restoreCompletionFocus = completed != null && getFocused() == completed && !selectionChanged;
        if (completed != null) {
            removeWidget(completed);
            if (getFocused() == completed) {
                clearFocus();
            }
            completed = null;
        }
        if (quest != null && (quest.kind() != QuestKind.GLOBAL || quest.milestone())) {
            completed = addRenderableWidget(Checkbox.builder(Component.literal(quest.milestone() ? "My progress" : "Completed"), font)
                    .pos(detailX + 2, checkboxY).selected(quest.completed()).maxWidth(
                            Math.max(24, hudVisibility.getX() - detailX - 5))
                    .onValueChange((widget, value) -> {
                        notice = "";
                        if (QuestClient.submit(QuestPayloads.Request.complete(quest.id(), value))) {
                            widget.active = false;
                            add.active = edit.active = delete.active = false;
                        } else {
                            notice("Questkeeper is busy or unavailable.");
                            detail(journal.get(selected));
                        }
                    }).build());
            completed.active = available;
            if (quest.milestone()) {
                completed.setTooltip(Tooltip.create(Component.literal(quest.sharedCompleted()
                        ? "The admins closed this milestone for everyone. This checkbox is your own progress."
                        : "Check off your own progress on this milestone.")));
            }
            if (restoreCompletionFocus) {
                setFocused(completed);
            }
        }
    }

    void notice(String message) {
        notice = message;
    }

    @Override
    public void renderBackground(GuiGraphics graphics, int mouseX, int mouseY, float delta) {
        renderTransparentBackground(graphics);
        graphics.drawCenteredString(font, title, width / 2, height < 185 ? 5 : 10, 0xffeeeeee);
        var currentTab = tabs.get(category);
        int tabEdge = currentTab.getY() + currentTab.getHeight();
        graphics.fill(currentTab.getX() + 2, tabEdge + 1,
                currentTab.getX() + currentTab.getWidth() - 2, tabEdge + 2, 0xff91add3);
        if (contentBottom > contentTop) {
            graphics.fill(detailX, contentTop, detailX + detailWidth, contentBottom, 0xaa161616);
        }
        QuestView quest = journal.get(selected);
        if (quest == null) {
            String prompt = list.children().isEmpty() ? "No " + category.label().toLowerCase(java.util.Locale.ROOT) + " quests."
                    : "Select a quest.";
            graphics.drawString(font, GuiText.fit(font, prompt, detailWidth - 8), detailX + 4, contentTop + 4, 0xffc8c8c8);
        } else {
            graphics.drawString(font, GuiText.fit(font, quest.title(), detailWidth - 8), detailX + 4, contentTop + 4, 0xffeeeeee);
            if (quest.kind() == QuestKind.GLOBAL && !quest.milestone()) {
                String shared = quest.sharedCompleted() ? "Complete" : "In progress";
                graphics.drawString(font, GuiText.fit(font, shared, hudVisibility.getX() - detailX - 7),
                        detailX + 4, checkboxY + 2, 0xffb5c8e5);
            }
        }
        String message = journal.syncError();
        if (message.isEmpty()) {
            message = !notice.isEmpty() ? notice : journal.mutationError();
        }
        if (message.isEmpty() && !journal.ready()) {
            message = "Waiting for quest data…";
        }
        if (!message.isEmpty()) {
            graphics.drawCenteredString(font, GuiText.fit(font, message, width - 18),
                    width / 2, height - 39, 0xffffdaa0);
        }
    }

    @Override public boolean isPauseScreen() { return false; }
    @Override public void tick() { list.tickOrderDrag(); }

    private final class QuestList extends QuestSelectionList<QuestEntry> {
        private boolean rebuilding;

        QuestList(int x, int width, int height) {
            super(JournalScreen.this.minecraft, x, width, height, contentTop);
        }

        @Override
        protected UUID orderId(QuestEntry row) {
            return category != QuestKind.GLOBAL && journal.ready() && !journal.busy() ? row.quest.id() : null;
        }

        @Override
        protected void submitOrder(QuestMove move) {
            notice = "";
            if (!QuestClient.submit(QuestPayloads.Request.reorder(move))) {
                notice("Questkeeper is busy or unavailable.");
            }
        }

        void setRows(List<QuestEntry> rows, QuestEntry selected) {
            rebuilding = true;
            double scroll = getScrollAmount();
            QuestEntry previousFocus = getFocused();
            replaceEntries(rows);
            if (previousFocus != null) {
                var matchingFocus = rows.stream().filter(row -> row.quest.id().equals(previousFocus.quest.id()))
                        .findFirst().orElse(null);
                super.setFocused(matchingFocus);
            }
            super.setSelected(selected);
            setClampedScrollAmount(scroll);
            rebuilding = false;
        }

        @Override
        public void setSelected(QuestEntry row) {
            super.setSelected(row);
            if (!rebuilding) {
                detail(row == null ? null : row.quest);
            }
        }
    }

    private final class QuestEntry extends ObjectSelectionList.Entry<QuestEntry> {
        private final QuestView quest;

        QuestEntry(QuestView quest) {
            this.quest = quest;
        }

        @Override
        public void render(GuiGraphics graphics, int index, int top, int left, int width, int height,
                           int mouseX, int mouseY, boolean hovered, float delta) {
            int color = quest.finished() ? 0xffb0b0b0 : 0xffeeeeee;
            graphics.renderOutline(left + 2, top + 5, 8, 8, color);
            if (quest.finished()) {
                graphics.fill(left + 4, top + 7, left + 8, top + 11, color);
            }
            String title = GuiText.fit(font, quest.title(), width - 17 - list.handleWidth(this));
            graphics.drawString(font, title, left + 14, top + 5, color);
            if (hovered && !title.equals(quest.title())) {
                setTooltipForNextRenderPass(Component.literal(quest.title()));
            }
        }

        @Override public Component getNarration() {
            return Component.literal(quest.title() + (quest.finished() ? ", complete" : ", incomplete"));
        }

        @Override
        public boolean mouseClicked(double mouseX, double mouseY, int button) {
            if (button != 0) {
                return false;
            }
            list.setSelected(this);
            return true;
        }
    }
}
