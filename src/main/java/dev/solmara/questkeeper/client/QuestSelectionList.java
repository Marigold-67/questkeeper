package dev.solmara.questkeeper.client;

import dev.solmara.questkeeper.model.QuestMove;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.ObjectSelectionList;

import java.util.UUID;

abstract class QuestSelectionList<E extends ObjectSelectionList.Entry<E>> extends ObjectSelectionList<E> {
    private static final int HANDLE_WIDTH = 13;
    private static final int EDGE = 13;
    private final DragScrollBar bar = new DragScrollBar();
    private UUID grabbed;
    private double mouseX;
    private double mouseY;
    private boolean moved;

    QuestSelectionList(Minecraft client, int x, int width, int height, int top) {
        super(client, width, height, top, 19);
        setX(x);
    }

    @Override public int getRowWidth() { return getWidth() - 19; }
    @Override protected int getScrollbarPosition() { return getX() + getWidth() - DragScrollBar.WIDTH - 1; }
    @Override protected boolean scrollbarVisible() { return false; }

    protected abstract UUID orderId(E entry);
    protected abstract void submitOrder(QuestMove move);

    protected int handleWidth(E entry) {
        return children().size() > 1 && orderId(entry) != null ? HANDLE_WIDTH : 0;
    }

    @Override
    public void renderWidget(GuiGraphics graphics, int mouseX, int mouseY, float delta) {
        super.renderWidget(graphics, mouseX, mouseY, delta);
        bar.draw(graphics, getScrollbarPosition(), getY(), getHeight(), getMaxScroll(), getScrollAmount());
        int bottom = getY() + getHeight();
        graphics.enableScissor(getX(), getY(), getX() + getWidth(), bottom);
        for (int i = firstVisibleRow(); i < children().size() && getRowTop(i) < bottom; i++) {
            E row = children().get(i);
            if (handleWidth(row) > 0) {
                int x = getRowRight() - HANDLE_WIDTH + 4;
                int y = getRowTop(i) + 6;
                int color = orderId(row).equals(grabbed) ? 0xfff0d788 : 0xffa3abc0;
                for (int line = 0; line < 3; line++) {
                    graphics.fill(x, y + line * 3, x + 5, y + line * 3 + 1, color);
                }
            }
        }
        Drop drop = drop();
        if (drop != null) {
            int y = Math.clamp(drop.edge(), getY(), bottom - 2);
            graphics.fill(getRowLeft(), y, getRowRight(), y + 2, 0xffecc978);
        }
        graphics.disableScissor();
    }

    @Override
    public boolean mouseClicked(double x, double y, int button) {
        if (bar.press(x, y, button, getScrollbarPosition(), getY(), getHeight(), getMaxScroll(),
                getScrollAmount(), this::setClampedScrollAmount)) {
            return true;
        }
        if (button == 0 && x >= getRowRight() - HANDLE_WIDTH && x <= getRowRight() && isMouseOver(x, y)) {
            E entry = getEntryAtPosition(x, y);
            if (entry != null && handleWidth(entry) > 0) {
                setSelected(entry);
                grabbed = orderId(entry);
                mouseX = x;
                mouseY = y;
                moved = false;
                return true;
            }
        }
        return super.mouseClicked(x, y, button);
    }

    @Override
    public boolean mouseDragged(double x, double y, int button, double dx, double dy) {
        if (button == 0 && grabbed != null) {
            mouseX = x;
            mouseY = y;
            moved = true;
            return true;
        }
        return bar.drag(y, button, getY(), getHeight(), getMaxScroll(), this::setClampedScrollAmount)
                || super.mouseDragged(x, y, button, dx, dy);
    }

    @Override
    public boolean mouseReleased(double x, double y, int button) {
        if (button == 0 && grabbed != null) {
            mouseX = x;
            mouseY = y;
            Drop drop = drop();
            UUID source = grabbed;
            cancelOrderDrag();
            if (drop != null) {
                submitOrder(new QuestMove(source, drop.anchor(), drop.after()));
            }
            return true;
        }
        return bar.release(button) || super.mouseReleased(x, y, button);
    }

    void tickOrderDrag() {
        if (moved && pointerOverList()) {
            int bottom = getY() + getHeight();
            if (mouseY < getY() + EDGE) {
                setClampedScrollAmount(getScrollAmount() - 9);
            } else if (mouseY >= bottom - EDGE) {
                setClampedScrollAmount(getScrollAmount() + 9);
            }
        }
    }

    void cancelOrderDrag() {
        grabbed = null;
        moved = false;
    }

    private boolean pointerOverList() {
        return mouseX >= getX() && mouseX < getX() + getWidth()
                && mouseY >= getY() - EDGE && mouseY < getY() + getHeight() + EDGE;
    }

    private int firstVisibleRow() {
        return Math.max(0, (getY() - getRowTop(0)) / itemHeight);
    }

    private Drop drop() {
        if (grabbed == null || !moved || !pointerOverList() || children().size() < 2) return null;
        double y = Math.clamp(mouseY, getY(), getY() + getHeight() - 1);
        int index = Math.clamp((int) Math.floor((y - getRowTop(0)) / itemHeight), 0, children().size() - 1);
        UUID anchor = orderId(children().get(index));
        if (anchor == null || anchor.equals(grabbed)) return null;
        boolean after = y >= getRowTop(index) + itemHeight / 2.0;
        return new Drop(anchor, after, after ? getRowTop(index + 1) - 1 : getRowTop(index));
    }

    private record Drop(UUID anchor, boolean after, int edge) {}
}
