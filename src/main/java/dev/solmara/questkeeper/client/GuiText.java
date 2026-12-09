package dev.solmara.questkeeper.client;

import net.minecraft.client.gui.Font;

final class GuiText {
    private GuiText() {}

    static String fit(Font font, String text, int width) {
        if (font.width(text) <= width) {
            return text;
        }
        return font.plainSubstrByWidth(text, Math.max(0, width - font.width("…"))) + "…";
    }
}
