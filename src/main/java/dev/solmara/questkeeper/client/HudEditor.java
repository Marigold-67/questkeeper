package dev.solmara.questkeeper.client;

import com.mojang.logging.LogUtils;
import dev.solmara.questkeeper.client.HudSettings.Section;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.AbstractSliderButton;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;

import java.io.IOException;
import java.util.function.BooleanSupplier;
import java.util.function.IntConsumer;

final class HudEditor extends Screen {
    private static final int TOOLBAR = QuestHud.GAMEPLAY_BOTTOM;
    private final JournalScreen journal;
    private final HudSettings settings = QuestClient.settings();
    private final QuestHud hud = QuestClient.hud();
    private Section dragging;
    private double gripX;
    private double gripY;

    HudEditor(JournalScreen journal) {
        super(Component.literal("Edit HUD"));
        this.journal = journal;
    }

    @Override
    protected void init() {
        int column = Math.min(115, (width - 20) / 3);
        int left = (width - (column * 3 + 8)) / 2;
        int row = height - TOOLBAR + 4;
        toggle("Quest HUD", left, row, column, () -> settings.enabled, () -> settings.enabled = !settings.enabled);
        toggle("My Quests", left + column + 4, row, column, () -> settings.mine, () -> settings.mine = !settings.mine);
        toggle("Global Quests", left + 2 * (column + 4), row, column, () -> settings.global,
                () -> settings.global = !settings.global);
        row += 22;
        int completedWidth = Math.min(column, font.width("Completed: Off") + 10);
        int sliderWidth = (column * 3 - completedWidth - 4) / 3;
        int slidersX = left + completedWidth + 4;
        toggle("Completed", left, row, completedWidth, () -> settings.completed, () -> {
            settings.completed = !settings.completed;
            hud.dataChanged();
        }).setTooltip(Tooltip.create(Component.literal("Include completed quests in the HUD")));
        addRenderableWidget(new NumberSlider("Scale", "%", slidersX, row, sliderWidth,
                HudSettings.MIN_SCALE, HudSettings.MAX_SCALE, settings.scale, value -> settings.scale = value));
        var widthSlider = new NumberSlider("Width", "%", slidersX + sliderWidth + 4, row, sliderWidth,
                HudSettings.MIN_WIDTH, HudSettings.MAX_WIDTH, settings.width, value -> settings.width = value);
        widthSlider.setTooltip(Tooltip.create(Component.literal("Widen both panels to show more of each quest title.")));
        addRenderableWidget(widthSlider);
        addRenderableWidget(new NumberSlider("Max rows", "", slidersX + 2 * (sliderWidth + 4), row, sliderWidth,
                1, HudSettings.MAX_ROWS, settings.rows, value -> {
                    settings.rows = value;
                    hud.dataChanged();
                }));
        row += 22;
        int total = column * 3 + 8;
        int fourth = (total - 12) / 4;
        addRenderableWidget(Button.builder(Component.literal("Reset Positions"), button -> {
            dragging = null;
            settings.resetPositions();
        }).bounds(left, row, fourth, 19).build());
        var style = Button.builder(styleMessage(), button -> minecraft.setScreen(new HudThemeScreen(this)))
                .bounds(left + fourth + 4, row, fourth, 19)
                .tooltip(Tooltip.create(Component.literal("Choose how the quest HUD looks. Drag a panel to move it.")))
                .build();
        addRenderableWidget(style);
        var opacity = new NumberSlider("Opacity", "%", left + 2 * (fourth + 4), row, fourth,
                0, 100, settings.opacity, value -> settings.opacity = value);
        opacity.setTooltip(Tooltip.create(Component.literal("Change background and border opacity. Titles stay visible.")));
        addRenderableWidget(opacity);
        addRenderableWidget(Button.builder(Component.literal("Done"), button -> onClose())
                .bounds(left + 3 * (fourth + 4), row, fourth, 19).build());
    }

    private Component styleMessage() {
        return Component.literal("Style: " + settings.theme.label);
    }

    private Button toggle(String name, int x, int y, int width, BooleanSupplier current, Runnable toggle) {
        return addRenderableWidget(Button.builder(toggleLabel(name, current.getAsBoolean()), button -> {
            toggle.run();
            button.setMessage(toggleLabel(name, current.getAsBoolean()));
        }).bounds(x, y, width, 19).build());
    }

    private static Component toggleLabel(String name, boolean on) {
        return Component.literal(name + (on ? ": On" : ": Off"));
    }

    private HudLayout.Area area() {
        return new HudLayout.Area(width, Math.max(height - TOOLBAR, 18));
    }

    @Override
    public void renderBackground(GuiGraphics graphics, int mouseX, int mouseY, float delta) {
        renderTransparentBackground(graphics);
        graphics.fill(0, height - TOOLBAR, width, height, 0xdf161616);
        var panels = hud.panels(area(), true);
        for (var panel : panels) {
            if (panel.section() != dragging) {
                hud.draw(graphics, panel, true, false);
            }
        }
        for (var panel : panels) {
            if (panel.section() == dragging) {
                hud.draw(graphics, panel, true, true);
            }
        }
    }

    @Override
    public boolean mouseClicked(double mouseX, double mouseY, int button) {
        if (super.mouseClicked(mouseX, mouseY, button)) {
            return true;
        }
        if (button == 0) {
            for (var panel : hud.panels(area(), true).reversed()) {
                if (panel.bounds().contains(mouseX, mouseY)) {
                    dragging = panel.section();
                    gripX = mouseX - panel.bounds().x();
                    gripY = mouseY - panel.bounds().y();
                    return true;
                }
            }
        }
        return false;
    }

    @Override
    public boolean mouseDragged(double mouseX, double mouseY, int button, double dx, double dy) {
        if (button == 0 && dragging != null) {
            var area = area();
            for (var panel : hud.panels(area, true)) {
                if (panel.section() == dragging) {
                    settings.position(dragging, area.normalize(mouseX - gripX, mouseY - gripY, panel.bounds(),
                            settings.position(dragging)));
                    return true;
                }
            }
        }
        return super.mouseDragged(mouseX, mouseY, button, dx, dy);
    }

    @Override
    public boolean mouseReleased(double mouseX, double mouseY, int button) {
        if (button == 0 && dragging != null) {
            dragging = null;
            return true;
        }
        return super.mouseReleased(mouseX, mouseY, button);
    }

    @Override
    public void removed() {
        try {
            settings.save();
        } catch (IOException failure) {
            LogUtils.getLogger().warn("Could not save Questkeeper HUD preferences", failure);
            journal.notice("HUD preferences could not be saved.");
        }
    }

    @Override public boolean isPauseScreen() { return false; }
    @Override public void onClose() { minecraft.setScreen(journal); }

    private static final class NumberSlider extends AbstractSliderButton {
        private final String label;
        private final String suffix;
        private final int min;
        private final int max;
        private final IntConsumer onChange;

        NumberSlider(String label, String suffix, int x, int y, int width, int min, int max,
                     int initial, IntConsumer onChange) {
            super(x, y, width, 19, Component.empty(), (initial - min) / (double) (max - min));
            this.label = label;
            this.suffix = suffix;
            this.min = min;
            this.max = max;
            this.onChange = onChange;
            updateMessage();
        }

        private int current() {
            return min + (int) Math.round(value * (max - min));
        }

        @Override protected void updateMessage() { setMessage(Component.literal(label + ": " + current() + suffix)); }
        @Override protected void applyValue() { onChange.accept(current()); }
    }
}
