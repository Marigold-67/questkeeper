package dev.solmara.questkeeper.client;

import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.AbstractScrollWidget;
import net.minecraft.network.chat.Component;

abstract class QuestScrollText extends AbstractScrollWidget {
    private final DragScrollBar bar = new DragScrollBar();

    QuestScrollText(int x, int y, int width, int height, Component label) {
        super(x, y, width, height, label);
    }

    @Override protected boolean scrollbarVisible() { return false; }

    @Override
    protected void renderDecorations(GuiGraphics graphics) {
        bar.draw(graphics, getX() + getWidth(), getY(), getHeight(), getMaxScrollAmount(), scrollAmount());
    }

    @Override
    public boolean mouseClicked(double x, double y, int button) {
        return visible && active && bar.press(x, y, button, getX() + getWidth(), getY(), getHeight(),
                getMaxScrollAmount(), scrollAmount(), this::setScrollAmount)
                || super.mouseClicked(x, y, button);
    }

    @Override
    public boolean mouseDragged(double x, double y, int button, double dx, double dy) {
        return bar.drag(y, button, getY(), getHeight(), getMaxScrollAmount(), this::setScrollAmount)
                || super.mouseDragged(x, y, button, dx, dy);
    }

    @Override
    public boolean mouseReleased(double x, double y, int button) {
        return bar.release(button) || super.mouseReleased(x, y, button);
    }
}
