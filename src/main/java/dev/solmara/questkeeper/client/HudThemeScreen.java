package dev.solmara.questkeeper.client;

import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;

final class HudThemeScreen extends Screen {
    private final HudEditor editor;
    private final HudSettings settings = QuestClient.settings();

    HudThemeScreen(HudEditor editor) {
        super(Component.literal("Quest HUD Theme"));
        this.editor = editor;
    }

    @Override
    protected void init() {
        int content = Math.min(380, width - 18);
        int left = (width - content) / 2;
        int columns = height < 166 ? 5 : 3;
        int cell = (content - (columns - 1) * 4) / columns;
        int spacing = height < 130 ? 20 : 23;
        for (HudTheme theme : HudTheme.values()) {
            Component label = Component.literal(theme.label).withColor(theme == HudTheme.PARCHMENT || theme == HudTheme.WHITE
                    ? theme.surface & 0x00ffffff : theme.heading & 0x00ffffff);
            Button button = addRenderableWidget(Button.builder(label, clicked -> {
                settings.theme = theme;
                onClose();
            }).bounds(left + theme.ordinal() % columns * (cell + 4), 22 + theme.ordinal() / columns * spacing,
                    cell, 19).build());
            if (settings.theme == theme) setInitialFocus(button);
        }
        addRenderableWidget(Button.builder(Component.literal("Back"), button -> onClose())
                .bounds(width / 2 - 40, height - 23, 80, 19).build());
    }

    @Override
    public void renderBackground(GuiGraphics graphics, int mouseX, int mouseY, float delta) {
        renderTransparentBackground(graphics);
        graphics.drawCenteredString(font, title, width / 2, 6, 0xffeeeeee);
    }

    @Override public boolean isPauseScreen() { return false; }
    @Override public void onClose() { minecraft.setScreen(editor); }
}
