package dev.solmara.questkeeper.client;

import net.minecraft.client.gui.GuiGraphics;

import java.util.function.DoubleConsumer;

final class DragScrollBar {
    static final int WIDTH = 8;
    private double grip = -1;

    void draw(GuiGraphics graphics, int left, int top, int height, int maximum, double amount) {
        if (maximum <= 0 || height <= 0) return;
        int size = thumb(height, maximum);
        int position = top + position(height, size, maximum, amount);
        graphics.fill(left, top, left + WIDTH, top + height, 0xcb111318);
        graphics.fill(left, position, left + WIDTH, position + size, grip >= 0 ? 0xffcbd9ee : 0xff9aaec8);
        graphics.renderOutline(left, position, WIDTH, size, 0xff35485e);
    }

    boolean press(double x, double y, int button, int left, int top, int height, int maximum, double amount,
                  DoubleConsumer scroll) {
        if (button != 0 || maximum <= 0 || x < left || x >= left + WIDTH || y < top || y >= top + height) {
            return false;
        }
        int size = thumb(height, maximum);
        int offset = position(height, size, maximum, amount);
        double point = y - top - offset;
        grip = point >= 0 && point < size ? point : size / 2.0;
        return drag(y, button, top, height, maximum, scroll);
    }

    boolean drag(double y, int button, int top, int height, int maximum, DoubleConsumer scroll) {
        if (grip < 0 || button != 0) return false;
        int travel = height - thumb(height, maximum);
        scroll.accept(travel > 0 ? Math.clamp((y - top - grip) / travel, 0.0, 1.0) * maximum : 0);
        return true;
    }

    boolean release(int button) {
        if (button != 0 || grip < 0) return false;
        grip = -1;
        return true;
    }

    private static int thumb(int height, int maximum) {
        return Math.min(height - 1, Math.max(Math.min(14, height / 2),
                (int) (height * ((double) height / (height + maximum)))));
    }

    private static int position(int height, int thumb, int maximum, double amount) {
        return (int) Math.round((height - thumb) * Math.clamp(amount / maximum, 0.0, 1.0));
    }
}
