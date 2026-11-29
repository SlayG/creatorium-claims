package dev.curatorium.claims.text;

import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Properties;
import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.network.chat.Style;
import net.minecraft.network.chat.TextColor;

/**
 * Every piece of text Creatorium Claims shows, by key. Defaults ship in the jar
 * ({@code creatorium_claims/messages.properties}); the server layers
 * {@code config/creatorium_claims/messages.properties} on top ({@link MessagesFile}) and sends the
 * result to players, so menus use the server's wording too.
 *
 * <p>Placeholders are named: {@code {owner}}, {@code {attacker}}, {@code {member}}... Pass them as
 * name/value pairs: {@code Msg.get("claim.protected", "owner", name)}. Chat text may use &-codes
 * for colour and style; menu text has them stripped (menus pick their own colours).
 */
public final class Msg {
    private static final String RESOURCE = "/creatorium_claims/messages.properties";
    private static final Map<String, String> DEFAULTS = loadDefaults();
    private static volatile Map<String, String> table = DEFAULTS;

    private static Map<String, String> loadDefaults() {
        Properties p = new Properties();
        try (InputStream in = Msg.class.getResourceAsStream(RESOURCE)) {
            if (in != null) p.load(new InputStreamReader(in, StandardCharsets.UTF_8));
        } catch (IOException ignored) {
            // Keys then show as themselves, which at least says what's missing.
        }
        Map<String, String> m = new LinkedHashMap<>();
        p.forEach((k, v) -> m.put((String) k, (String) v));
        return Map.copyOf(m);
    }

    public static Map<String, String> defaults() {
        return DEFAULTS;
    }

    /** The current table (defaults with the server's changes on top). */
    public static Map<String, String> table() {
        return table;
    }

    /** Uses these texts on top of the defaults (from the config file, or as received from the server). */
    public static void use(Map<String, String> texts) {
        Map<String, String> m = new HashMap<>(DEFAULTS);
        m.putAll(texts);
        table = Map.copyOf(m);
    }

    /** Back to the built-in texts (e.g. after leaving a server). */
    public static void reset() {
        table = DEFAULTS;
    }

    /** The text with placeholders filled in, &-codes kept. */
    public static String raw(String key, Object... placeholders) {
        String s = table.get(key);
        if (s == null) return key;
        for (int i = 0; i + 1 < placeholders.length; i += 2) {
            s = s.replace("{" + placeholders[i] + "}", String.valueOf(placeholders[i + 1]));
        }
        return s;
    }

    /** Plain text for menus: placeholders filled, &-codes removed. */
    public static String get(String key, Object... placeholders) {
        return strip(raw(key, placeholders));
    }

    /** Formatted text for chat and the action bar. */
    public static MutableComponent chat(String key, Object... placeholders) {
        return format(raw(key, placeholders));
    }

    public static MutableComponent component(String key, Object... placeholders) {
        return Component.literal(get(key, placeholders));
    }

    /** Removes &-codes ({@code &a}, {@code &l}, {@code &#RRGGBB}...). */
    public static String strip(String s) {
        if (s.indexOf('&') < 0) return s;
        StringBuilder out = new StringBuilder(s.length());
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (c == '&' && i + 1 < s.length()) {
                char n = s.charAt(i + 1);
                if (n == '#' && i + 7 < s.length() && isHex(s, i + 2, 6)) { i += 7; continue; }
                if (ChatFormatting.getByCode(Character.toLowerCase(n)) != null) { i++; continue; }
            }
            out.append(c);
        }
        return out.toString();
    }

    /** &-codes to styles: &0-&f colours, &l &o &n &m &k styles, &r reset, &#RRGGBB any colour. */
    public static MutableComponent format(String s) {
        MutableComponent out = Component.empty();
        Style style = Style.EMPTY;
        StringBuilder run = new StringBuilder();
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (c == '&' && i + 1 < s.length()) {
                char n = s.charAt(i + 1);
                Style next = null;
                int skip = 0;
                if (n == '#' && i + 7 < s.length() && isHex(s, i + 2, 6)) {
                    next = Style.EMPTY.withColor(TextColor.fromRgb(Integer.parseInt(s.substring(i + 2, i + 8), 16)));
                    skip = 7;
                } else {
                    ChatFormatting f = ChatFormatting.getByCode(Character.toLowerCase(n));
                    if (f != null) {
                        next = f == ChatFormatting.RESET ? Style.EMPTY : f.isColor() ? Style.EMPTY.withColor(f) : style.applyFormat(f);
                        skip = 1;
                    }
                }
                if (next != null) {
                    if (!run.isEmpty()) out.append(Component.literal(run.toString()).withStyle(style));
                    run.setLength(0);
                    style = next;
                    i += skip;
                    continue;
                }
            }
            run.append(c);
        }
        if (!run.isEmpty()) out.append(Component.literal(run.toString()).withStyle(style));
        return out;
    }

    private static boolean isHex(String s, int from, int n) {
        for (int i = from; i < from + n; i++) if (Character.digit(s.charAt(i), 16) < 0) return false;
        return true;
    }

    private Msg() {}
}
