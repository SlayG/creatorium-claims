package dev.curatorium.claims.client;

import java.util.List;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.network.chat.Component;
import net.minecraft.util.FormattedCharSequence;

/**
 * Text that fits its box whatever font or resource pack the player uses: the screens measure
 * text instead of assuming vanilla glyph widths.
 */
final class UiText {
    private static final String ELLIPSIS = "…";

    /** {@code s}, shortened with "…" if it's wider than {@code maxWidth}. */
    static String fit(Font font, String s, int maxWidth) {
        if (maxWidth <= 0) return "";
        if (font.width(s) <= maxWidth) return s;
        int room = maxWidth - font.width(ELLIPSIS);
        return room <= 0 ? "" : font.plainSubstrByWidth(s, room).stripTrailing() + ELLIPSIS;
    }

    /** One line, shortened to fit. */
    static void line(GuiGraphics g, Font font, String s, int x, int y, int maxWidth, int color) {
        g.drawString(font, fit(font, s, maxWidth), x, y, color, false);
    }

    /**
     * Word-wrapped text, at most {@code maxLines} lines (the last shortened with "…" if there's
     * more). Returns the height used.
     */
    static int wrap(GuiGraphics g, Font font, String s, int x, int y, int maxWidth, int color, int maxLines) {
        List<FormattedCharSequence> lines = font.split(Component.literal(s), Math.max(1, maxWidth));
        int n = Math.min(lines.size(), maxLines);
        for (int i = 0; i < n; i++) {
            if (i == n - 1 && lines.size() > n) {
                // Rebuild the last visible line from the remaining text so the "…" lands correctly.
                StringBuilder rest = new StringBuilder();
                for (int j = i; j < lines.size(); j++) {
                    lines.get(j).accept((idx, style, cp) -> { rest.appendCodePoint(cp); return true; });
                    rest.append(' ');
                }
                g.drawString(font, fit(font, rest.toString().trim(), maxWidth), x, y + i * font.lineHeight, color, false);
            } else {
                g.drawString(font, lines.get(i), x, y + i * font.lineHeight, color, false);
            }
        }
        return n * font.lineHeight;
    }

    /** Lines {@code s} wraps to at this width. */
    static int lineCount(Font font, String s, int maxWidth) {
        return font.split(Component.literal(s), Math.max(1, maxWidth)).size();
    }

    /** A button width that fits its label (with padding), never below {@code min}. */
    static int buttonWidth(Font font, String label, int min) {
        return Math.max(min, font.width(label) + 10);
    }

    /** The widest of these labels, as a button width. */
    static int buttonWidth(Font font, int min, String... labels) {
        int w = min;
        for (String l : labels) w = Math.max(w, buttonWidth(font, l, min));
        return w;
    }

    private UiText() {}
}
