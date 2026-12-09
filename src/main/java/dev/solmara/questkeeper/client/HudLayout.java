package dev.solmara.questkeeper.client;

import dev.solmara.questkeeper.client.HudSettings.Position;

final class HudLayout {
    static final int MARGIN = 6;

    record Bounds(int x, int y, int width, int height) {
        boolean contains(double mouseX, double mouseY) {
            return mouseX >= x && mouseX < x + width && mouseY >= y && mouseY < y + height;
        }
    }

    record Area(int width, int bottom) {
        double fitScale(double preferred, int panelWidth, int totalHeight, int gap) {
            // Two independently rounded panel heights can consume one extra pixel.
            int roundingAllowance = gap == 0 ? 0 : 1;
            double limit = Math.min(Math.max(1, width - MARGIN * 2) / (double) panelWidth,
                    Math.max(1, bottom - MARGIN - gap - roundingAllowance) / (double) totalHeight);
            return Math.min(preferred, Math.nextDown(limit));
        }

        int travelX(int panelWidth) {
            return Math.max(0, width - MARGIN * 2 - panelWidth);
        }

        int travelY(int panelHeight) {
            return Math.max(0, bottom - MARGIN - panelHeight);
        }

        Bounds place(Position position, int panelWidth, int panelHeight, int defaultY) {
            int freeX = travelX(panelWidth);
            int freeY = travelY(panelHeight);
            int x = position == null ? freeX : (int) Math.round(position.x() * freeX);
            int y = position == null ? Math.clamp(defaultY - MARGIN, 0, freeY)
                    : (int) Math.round(position.y() * freeY);
            return new Bounds(MARGIN + x, MARGIN + y, panelWidth, panelHeight);
        }

        Position normalize(double x, double y, Bounds panel, Position previous) {
            int horizontal = travelX(panel.width);
            int vertical = travelY(panel.height);
            double px = horizontal > 0 ? (x - MARGIN) / horizontal : previous == null ? 1.0 : previous.x();
            double py = vertical > 0 ? (y - MARGIN) / vertical : previous == null ? 0.0 : previous.y();
            return new Position(px, py);
        }
    }

    private HudLayout() {}
}
