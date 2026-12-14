package dev.solmara.questkeeper.client;

import dev.solmara.questkeeper.model.QuestKind;
import dev.solmara.questkeeper.model.QuestMove;
import dev.solmara.questkeeper.model.QuestText;
import dev.solmara.questkeeper.model.QuestView;
import dev.solmara.questkeeper.network.AdminPayloads;
import dev.solmara.questkeeper.network.AdminPayloads.Action;
import dev.solmara.questkeeper.network.AdminPayloads.PlayerRow;
import dev.solmara.questkeeper.network.AdminPayloads.PlayerOptions;
import dev.solmara.questkeeper.network.AdminPayloads.PlayerSort;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.components.ObjectSelectionList;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.gui.screens.ConfirmScreen;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import org.lwjgl.glfw.GLFW;

import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

final class AdminScreen extends Screen {
    private static final DateTimeFormatter LAST_SEEN_FORMAT =
            DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm").withZone(ZoneId.systemDefault());
    private final JournalScreen parent;
    private PlayerRow profile;
    private boolean directory = true;
    private QuestKind category = QuestKind.GLOBAL;
    private String query = "";
    private String error = "";
    private boolean requested;
    private boolean loading;
    private PlayerSort playerSort = PlayerSort.NAME;
    private boolean recentOnly;
    private int page = 1;
    private int pages = 1;
    private List<PlayerRow> players = List.of();
    private List<QuestView> quests = List.of();
    private EntryList list;
    private QuestDescription description;
    private EditBox search;
    private Button previous, next, edit, remove, complete, copy, openProfile;
    private Button sortButton, filterButton;
    private UUID selected;
    private int detailX, detailWidth;

    AdminScreen(JournalScreen parent) {
        super(Component.literal("Questkeeper Admin"));
        this.parent = parent;
    }

    @Override
    protected void init() {
        build();
        if (!requested) {
            requested = true;
            load(1);
        }
    }

    private void build() {
        clearWidgets();
        search = null;
        edit = remove = complete = copy = openProfile = sortButton = filterButton = null;
        description = null;
        int content = Math.min(570, width - 18);
        int left = (width - content) / 2;
        int half = (content - 4) / 2;
        button("Players", left, 19, half, () -> changePage(true, null, QuestKind.GLOBAL));
        button("Manage Globals", left + half + 4, 19, half, () -> changePage(false, null, QuestKind.GLOBAL));
        if (directory) {
            search = addRenderableWidget(new EditBox(font, left, 42, content - 73, 19, Component.literal("Find player")));
            search.setMaxLength(AdminPayloads.NAME_LIMIT);
            search.setHint(Component.literal("Account name, nickname, or UUID"));
            search.setValue(query);
            search.setResponder(value -> query = value);
            button("Search", left + content - 69, 42, 69, () -> load(1));
            sortButton = button(sortLabel(), left, 64, half, () -> {
                playerSort = playerSort == PlayerSort.NAME ? PlayerSort.LAST_SEEN : PlayerSort.NAME;
                list.setScrollAmount(0);
                load(1);
            });
            filterButton = button(filterLabel(), left + half + 4, 64, half, () -> {
                recentOnly = !recentOnly;
                list.setScrollAmount(0);
                load(1);
            });
            filterButton.setTooltip(Tooltip.create(Component.literal(
                    "Last 30 days includes online players and players with recent known activity.")));
        } else if (profile != null) {
            int tab = (content - 8) / 3;
            for (QuestKind kind : QuestKind.values()) {
                var button = button(kind.label(), left + kind.ordinal() * (tab + 4), 42, tab,
                        () -> changePage(false, profile, kind));
                button.active = kind != category;
            }
        } else {
            button("Add Global", left, 42, half, () -> form("Add Global Quest", Action.PUBLISH, null));
            button("Add Milestone", left + half + 4, 42, half,
                    () -> form("Add Milestone", Action.PUBLISH_MILESTONE, null))
                    .setTooltip(Tooltip.create(Component.literal(
                            "Players can check off their own milestone. Admins can close it for everyone.")));
        }

        int top = directory ? 87 : 65;
        int bottom = height - 71;
        int listWidth = directory ? content : (content - 8) * 47 / 100;
        list = addRenderableWidget(new EntryList(left, listWidth, top, Math.max(19, bottom - top)));
        detailX = left + listWidth + 8;
        detailWidth = content - listWidth - 8;
        if (!directory) {
            description = addRenderableWidget(new QuestDescription(font, detailX, top + 27,
                    detailWidth - DragScrollBar.WIDTH,
                    Math.max(0, bottom - top - 27)));
        }
        previous = button("<", left, height - 45, 28, () -> load(page - 1));
        next = button(">", left + 32, height - 45, 28, () -> load(page + 1));
        button("Refresh", left + content - 59, height - 45, 59, () -> load(page));

        var actions = new ArrayList<Control>();
        if (profile != null && category == QuestKind.ASSIGNED) {
            actions.add(new Control("Assign", () -> form("Assign Quest", Action.ASSIGN, null)));
        }
        if (directory) {
            actions.add(new Control("Open Profile", () -> {
                Entry row = list.getSelected();
                if (row != null) changePage(false, row.player, QuestKind.PERSONAL);
            }));
        }
        if (canEdit()) {
            actions.add(new Control("Edit", () -> {
                QuestView quest = selectedQuest();
                if (quest != null) form("Edit Quest", Action.EDIT, quest);
            }));
            actions.add(new Control("Remove", this::confirmRemoval));
        }
        if (!directory && profile == null) {
            actions.add(new Control("Complete", this::toggleSharedStatus));
        }
        if (!directory) {
            actions.add(new Control("Copy ID", () -> {
                QuestView quest = selectedQuest();
                if (quest != null) minecraft.keyboardHandler.setClipboard(quest.id().toString());
            }));
        }
        actions.add(new Control("Back", this::onClose));
        int size = (content - 4 * (actions.size() - 1)) / actions.size();
        for (int i = 0; i < actions.size(); i++) {
            Control action = actions.get(i);
            Button widget = button(action.label, left + i * (size + 4), height - 22, size, action.click);
            switch (action.label) {
                case "Edit" -> edit = widget;
                case "Remove" -> remove = widget;
                case "Complete" -> complete = widget;
                case "Copy ID" -> copy = widget;
                case "Open Profile" -> openProfile = widget;
            }
        }
        updateRows();
    }

    private record Control(String label, Runnable click) {}

    private String sortLabel() {
        return playerSort == PlayerSort.NAME ? "Sort: Name" : "Sort: Last seen";
    }

    private String filterLabel() {
        return recentOnly ? "Show: Last 30 days" : "Show: Everyone";
    }

    private Button button(String text, int x, int y, int width, Runnable click) {
        return addRenderableWidget(Button.builder(Component.literal(text), button -> click.run())
                .bounds(x, y, width, 19).build());
    }

    private boolean canEdit() {
        return !directory && (profile == null || category != QuestKind.GLOBAL);
    }

    private void changePage(boolean directory, PlayerRow profile, QuestKind category) {
        if (loading) {
            return;
        }
        this.directory = directory;
        this.profile = profile;
        this.category = category;
        page = pages = 1;
        players = List.of();
        quests = List.of();
        selected = null;
        build();
        load(1);
    }

    private void load(int requestedPage) {
        if (loading) {
            return;
        }
        error = "";
        loading = directory ? QuestClient.adminPlayers(requestedPage, query, new PlayerOptions(playerSort, recentOnly), this::loaded)
                : QuestClient.adminRequest(Action.QUESTS, category,
                profile == null ? null : profile.id(), null, requestedPage, query, null, this::loaded);
        if (!loading) {
            error = "Questkeeper is unavailable.";
        }
        updateControls();
    }

    private void loaded(AdminPayloads.Response response) {
        loading = false;
        error = response.error();
        players = response.players();
        quests = response.quests();
        if (page != response.page()) list.setScrollAmount(0);
        page = response.page();
        pages = response.pages();
        updateRows();
    }

    private void updateRows() {
        List<Entry> rows = new ArrayList<>();
        for (PlayerRow player : players) rows.add(new Entry(player, null));
        for (QuestView quest : quests) rows.add(new Entry(null, quest));
        Entry match = rows.stream().filter(row -> row.id().equals(selected)).findFirst().orElse(null);
        list.setRows(rows, match);
        updateControls();
    }

    private QuestView selectedQuest() {
        Entry row = list.getSelected();
        return row == null ? null : row.quest;
    }

    private void updateControls() {
        if (sortButton != null) {
            sortButton.active = filterButton.active = !loading;
            sortButton.setMessage(Component.literal(sortLabel()));
            filterButton.setMessage(Component.literal(filterLabel()));
        }
        previous.active = !loading && page > 1;
        next.active = !loading && page < pages;
        QuestView quest = selectedQuest();
        if (description != null) description.update(quest, true);
        if (edit != null) edit.active = remove.active = !loading && quest != null;
        if (copy != null) copy.active = !loading && quest != null;
        if (openProfile != null) openProfile.active = !loading && list.getSelected() != null;
        if (complete != null) {
            complete.active = !loading && quest != null;
            complete.setMessage(Component.literal(quest != null && quest.sharedCompleted() ? "Reopen" : "Complete"));
        }
    }

    private void form(String label, Action action, QuestView view) {
        if (loading) return;
        minecraft.setScreen(new QuestForm(this, label, view, (text, callback) -> send(action, view, text, response -> {
            callback.accept(response.error());
            if (response.error().isEmpty()) load(page);
        })));
    }

    private void confirmRemoval() {
        QuestView quest = selectedQuest();
        if (loading || quest == null) return;
        minecraft.setScreen(new ConfirmScreen(confirmed -> {
            minecraft.setScreen(this);
            if (confirmed) mutate(Action.REMOVE, quest);
        }, Component.literal("Remove quest?"), Component.literal(quest.title())));
    }

    private void toggleSharedStatus() {
        QuestView quest = selectedQuest();
        if (loading || quest == null || quest.kind() != QuestKind.GLOBAL) return;
        boolean reopening = quest.sharedCompleted();
        minecraft.setScreen(new ConfirmScreen(confirmed -> {
            minecraft.setScreen(this);
            if (confirmed) mutate(reopening ? Action.REOPEN : Action.COMPLETE, quest);
        }, Component.literal(reopening ? "Reopen for everyone?" : "Complete for everyone?"),
                Component.literal(quest.title())));
    }

    private void mutate(Action action, QuestView quest) {
        mutate(action, quest, null);
    }

    private void mutate(Action action, QuestView quest, QuestMove move) {
        error = "";
        loading = QuestClient.adminRequest(action, category, profile == null ? null : profile.id(),
                quest == null ? null : quest.id(), page, "", null, move, response -> {
            loading = false;
            error = response.error();
            if (error.isEmpty()) load(page);
            else updateControls();
        });
        if (!loading) error = "Questkeeper is unavailable.";
        updateControls();
    }

    private boolean send(Action action, QuestView quest, QuestText text,
                         java.util.function.Consumer<AdminPayloads.Response> callback) {
        return QuestClient.adminRequest(action, category, profile == null ? null : profile.id(),
                quest == null ? null : quest.id(), page, "", text, callback);
    }

    @Override public boolean isPauseScreen() { return false; }
    @Override public void tick() { list.tickOrderDrag(); }

    @Override
    public void onClose() {
        if (loading) return;
        if (profile != null) changePage(true, null, QuestKind.GLOBAL);
        else minecraft.setScreen(parent);
    }

    @Override
    public boolean keyPressed(int keyCode, int scanCode, int modifiers) {
        if (keyCode == GLFW.GLFW_KEY_ENTER && search != null && search.isFocused()) {
            load(1);
            return true;
        }
        return super.keyPressed(keyCode, scanCode, modifiers);
    }

    @Override
    public void renderBackground(GuiGraphics graphics, int mouseX, int mouseY, float delta) {
        renderTransparentBackground(graphics);
        String header = profile == null ? title.getString() : profile.label() + " · Player Profile";
        graphics.drawCenteredString(font, GuiText.fit(font, header, width - 20), width / 2, 6, 0xffeeeeee);
        String status = loading ? "Loading…" : !error.isEmpty() ? error : list.children().isEmpty()
                ? (directory ? "No players found." : "No quests in this category.") : "Page " + page + "/" + pages;
        graphics.drawCenteredString(font, GuiText.fit(font, status, width - 160), width / 2,
                height - 40, error.isEmpty() ? 0xffdedede : 0xffffdaa0);
        QuestView quest = selectedQuest();
        if (quest != null) {
            int y = list.getY() + 4;
            graphics.drawString(font, GuiText.fit(font, quest.title(), detailWidth - 8), detailX + 4, y, 0xffeeeeee);
            String progress = quest.milestone() && profile != null
                    ? (quest.completed() ? "Player checked off" : "Player in progress")
                    : quest.kind() == QuestKind.GLOBAL
                    ? (quest.milestone() ? "Milestone · " : "Shared · ") + (quest.sharedCompleted() ? "Complete" : "In progress")
                    : quest.completed() ? "Complete" : "Incomplete";
            graphics.drawString(font, GuiText.fit(font, progress, detailWidth - 8), detailX + 4, y + 12, 0xffb5c8e5);
        }
    }

    private final class EntryList extends QuestSelectionList<Entry> {
        EntryList(int x, int width, int top, int height) {
            super(AdminScreen.this.minecraft, x, width, height, top);
        }

        void setRows(List<AdminScreen.Entry> rows, AdminScreen.Entry selected) {
            double scroll = getScrollAmount();
            super.setFocused(null);
            replaceEntries(rows);
            super.setSelected(selected);
            setClampedScrollAmount(scroll);
        }

        @Override
        public void setSelected(AdminScreen.Entry row) {
            super.setSelected(row);
            selected = row == null ? null : row.id();
            updateControls();
        }

        @Override
        protected UUID orderId(AdminScreen.Entry row) {
            return canEdit() && !loading && row.quest != null ? row.id() : null;
        }

        @Override
        protected void submitOrder(QuestMove move) {
            mutate(Action.REORDER, null, move);
        }
    }

    private final class Entry extends ObjectSelectionList.Entry<Entry> {
        private final PlayerRow player;
        private final QuestView quest;

        Entry(PlayerRow player, QuestView quest) {
            this.player = player;
            this.quest = quest;
        }

        UUID id() { return player != null ? player.id() : quest.id(); }

        private String label() {
            if (player != null) return player.label();
            return (quest.milestone() ? "[M] " : "") + quest.title();
        }

        @Override
        public void render(GuiGraphics graphics, int index, int top, int left, int width, int height,
                           int mouseX, int mouseY, boolean hovered, float delta) {
            int color = quest != null && (quest.milestone() && profile != null ? quest.completed() : quest.finished())
                    ? 0xffb0b0b0 : 0xffeeeeee;
            String activity = player == null ? "" : player.online() ? "Online"
                    : player.lastSeen() <= 0 ? "Last seen unknown"
                    : LAST_SEEN_FORMAT.format(Instant.ofEpochMilli(player.lastSeen()));
            int activityWidth = player == null ? 0 : font.width(activity) + 10;
            graphics.drawString(font, GuiText.fit(font, label(), width - 6 - list.handleWidth(this) - activityWidth),
                    left + 3, top + 5, color);
            if (player != null) {
                graphics.drawString(font, activity, left + width - activityWidth + 5, top + 5,
                        player.online() ? 0xff9ed896 : 0xffb5c8e5);
            }
            if (hovered) setTooltipForNextRenderPass(Component.literal(label()
                    + (activity.isEmpty() ? "" : "\n" + activity) + "\n" + id()));
        }

        @Override public Component getNarration() { return Component.literal(label()); }

        @Override
        public boolean mouseClicked(double mouseX, double mouseY, int button) {
            if (button != 0 || loading) return false;
            list.setSelected(this);
            return true;
        }
    }
}
