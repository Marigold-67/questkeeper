package dev.solmara.questkeeper.client;

import dev.solmara.questkeeper.model.QuestText;
import dev.solmara.questkeeper.model.QuestView;
import dev.solmara.questkeeper.network.QuestPayloads;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;

import java.util.ArrayList;
import java.util.List;
import java.util.function.BiFunction;
import java.util.function.Consumer;

final class QuestForm extends Screen {
    private final Screen parent;
    private final QuestView original;
    private final BiFunction<QuestText, Consumer<String>, Boolean> adminSubmit;
    private String questTitle;
    private String questDescription;
    private String error = "";
    private boolean waiting;
    private boolean compact;
    private int left;
    private EditBox titleBox;
    private DescriptionEditor descriptionBox;
    private QuestDescription previewBox;
    private Button save;
    private Button cancel;
    private final List<Button> tools = new ArrayList<>();
    private final List<Button> palette = new ArrayList<>();
    private boolean preview;
    private boolean colors;
    private boolean focusDescription;

    QuestForm(JournalScreen journal, QuestView original) {
        this(journal, original == null ? "Add Quest" : "Edit Quest", original, null);
    }

    QuestForm(Screen parent, String label, QuestView original,
              BiFunction<QuestText, Consumer<String>, Boolean> adminSubmit) {
        super(Component.literal(label));
        this.parent = parent;
        this.original = original;
        this.adminSubmit = adminSubmit;
        questTitle = original == null ? "" : original.title();
        questDescription = original == null ? "" : original.description();
    }

    @Override
    protected void init() {
        int formWidth = Math.min(420, width - 28);
        left = (width - formWidth) / 2;
        compact = height < 185;
        int titleY = compact ? 25 : 36;
        int toolsY = titleY + 23;
        int descriptionY = toolsY + 22;
        titleBox = new EditBox(font, left, titleY, formWidth, 20, Component.literal("Title"));
        titleBox.setMaxLength(QuestText.TITLE_LIMIT);
        titleBox.setValue(questTitle);
        titleBox.setResponder(value -> questTitle = value);
        addRenderableWidget(titleBox);
        int descriptionHeight = Math.max(12, height - 45 - descriptionY);
        descriptionBox = new DescriptionEditor(font, left, descriptionY, formWidth - DragScrollBar.WIDTH, descriptionHeight);
        descriptionBox.setValue(questDescription);
        descriptionBox.setValueListener(value -> questDescription = value);
        addRenderableWidget(descriptionBox);
        previewBox = addRenderableWidget(new QuestDescription(font, left, descriptionY,
                formWidth - DragScrollBar.WIDTH, descriptionHeight));
        makeTools(toolsY, formWidth);
        save = addRenderableWidget(Button.builder(Component.literal("Save"), button -> submit())
                .bounds(left, height - 28, 80, 20).build());
        cancel = addRenderableWidget(Button.builder(Component.literal("Cancel"), button -> onClose())
                .bounds(left + 84, height - 28, 80, 20).build());
        lockFields(waiting);
        if (!waiting) {
            setInitialFocus(titleBox);
        }
    }

    private void makeTools(int y, int width) {
        tools.clear();
        palette.clear();
        int w = (width - 15) / 6;
        tools.add(tool("Bold", "Wrap selected text in **bold**.", left, y, w,
                () -> formatted(descriptionBox.wrap("**", "**"))));
        tools.add(tool("Italic", "Wrap selected text in *italics*.", left + w + 3, y, w,
                () -> formatted(descriptionBox.wrap("*", "*"))));
        tools.add(tool("Bullets", "Make selected lines a bulleted list.", left + 2 * (w + 3), y, w,
                () -> formatted(descriptionBox.list(false))));
        tools.add(tool("Numbered", "Make selected lines a numbered list.", left + 3 * (w + 3), y, w,
                () -> formatted(descriptionBox.list(true))));
        tools.add(tool("Color", "Choose a text color.", left + 4 * (w + 3), y, w, () -> {
            colors = true;
            updateTools();
        }));
        tools.add(tool("Preview", "Switch between the draft and the finished description.",
                left + 5 * (w + 3), y, w, () -> {
                    preview = !preview;
                    updateTools();
                }));
        var choices = QuestFormatting.Color.values();
        int swatch = (width - choices.length * 3 - 32) / choices.length;
        for (int i = 0; i < choices.length; i++) {
            var color = choices[i];
            String tag = color.key();
            var button = tool(color.label(), color.label() + " text", left + i * (swatch + 3), y, swatch, () -> {
                colors = false;
                formatted(descriptionBox.wrap("[" + tag + "]", "[/" + tag + "]"));
                updateTools();
            });
            button.setMessage(Component.literal(color.label()).withColor(color.rgb & 0x00ffffff));
            palette.add(button);
        }
        palette.add(tool("Back", "Close the text color palette.", left + choices.length * (swatch + 3), y, 32, () -> {
            colors = false;
            updateTools();
        }));
    }

    private Button tool(String label, String hint, int x, int y, int width, Runnable click) {
        return addRenderableWidget(Button.builder(Component.literal(label), button -> click.run())
                .bounds(x, y, width, 19).tooltip(Tooltip.create(Component.literal(hint))).build());
    }

    private void formatted(boolean applied) {
        error = applied ? "" : "This formatting would exceed the description limit.";
        focusDescription = true;
    }

    private void updateTools() {
        descriptionBox.visible = !preview;
        previewBox.update(preview ? questDescription : null, true);
        for (Button button : tools) {
            button.visible = !colors;
            button.active = !waiting && !preview;
        }
        Button previewToggle = tools.getLast();
        previewToggle.active = !waiting;
        previewToggle.setMessage(Component.literal(preview ? "Write" : "Preview"));
        for (Button button : palette) {
            button.visible = colors;
            button.active = !waiting;
        }
    }

    private void applyRequestedFocus() {
        if (focusDescription) {
            focusDescription = false;
            setFocused(descriptionBox);
        } else if (colors && getFocused() == tools.get(4)) {
            setFocused(palette.getFirst());
        } else if (!colors && palette.contains(getFocused())) {
            setFocused(tools.get(4));
        }
    }

    private void submit() {
        try {
            QuestText text = new QuestText(questTitle, questDescription);
            if (adminSubmit != null) {
                lockFields(adminSubmit.apply(text, this::finish));
            } else {
                QuestPayloads.Request request = original == null ? QuestPayloads.Request.create(text)
                        : QuestPayloads.Request.edit(original.id(), text);
                lockFields(QuestClient.submit(request));
            }
            error = waiting ? "" : "Questkeeper is busy or unavailable.";
        } catch (IllegalArgumentException invalid) {
            error = invalid.getMessage();
        }
    }

    void reply(QuestPayloads.Reply reply) {
        if (adminSubmit != null || !waiting
                || reply.action() != (original == null ? QuestPayloads.Action.CREATE : QuestPayloads.Action.EDIT)) {
            return;
        }
        finish(reply.error());
    }

    private void finish(String failure) {
        lockFields(false);
        if (failure.isEmpty()) {
            onClose();
        } else {
            error = failure;
            setFocused(titleBox);
        }
    }

    private void lockFields(boolean locked) {
        waiting = locked;
        save.active = cancel.active = descriptionBox.active = !locked;
        titleBox.setEditable(!locked);
        updateTools();
    }

    @Override public boolean keyPressed(int keyCode, int scanCode, int modifiers) {
        boolean handled = waiting || super.keyPressed(keyCode, scanCode, modifiers);
        applyRequestedFocus();
        return handled;
    }

    @Override public boolean mouseClicked(double x, double y, int button) {
        boolean handled = waiting || super.mouseClicked(x, y, button);
        applyRequestedFocus();
        return handled;
    }

    @Override public boolean charTyped(char character, int modifiers) {
        return waiting || super.charTyped(character, modifiers);
    }

    @Override
    public void renderBackground(GuiGraphics graphics, int mouseX, int mouseY, float delta) {
        renderTransparentBackground(graphics);
        graphics.drawCenteredString(font, title, width / 2, compact ? 4 : 10, 0xffeeeeee);
        graphics.drawString(font, "Title", left, titleBox.getY() - 11, 0xffdedede);
        String message = waiting ? "Saving…" : error;
        if (!message.isEmpty()) {
            graphics.drawString(font, GuiText.fit(font, message, width - left * 2), left, height - 41, 0xffffdaa0);
        }
    }

    @Override public boolean isPauseScreen() { return false; }
    @Override public void onClose() { minecraft.setScreen(parent); }
}
