package cn.contribution.text;

import com.google.gson.JsonParser;

import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;

import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * Converts built-in labels at the point of display. Do not use the translated value for item
 * selection, commands, database keys, validation, or player-authored fields. A server never
 * consults the client's language; the fallback is the original wire text.
 */
public final class DisplayText {
    private record Term(String key, String fallback) {
        MutableComponent component() {
            return Component.translatableWithFallback(key, fallback);
        }
    }

    private static final Map<String, Term> EXACT = new HashMap<>();
    private static final Map<Character, List<Term>> STARTS = new HashMap<>();

    static {
        try (var input =
                new InputStreamReader(
                        Objects.requireNonNull(
                                DisplayText.class.getResourceAsStream(
                                        "/contribution/display-text.json")),
                        StandardCharsets.UTF_8)) {
            for (var entry : JsonParser.parseReader(input).getAsJsonObject().entrySet()) {
                String raw = entry.getValue().getAsString();
                var term = new Term(entry.getKey(), raw);
                if (raw.isBlank() || EXACT.put(raw, term) != null)
                    throw new IllegalStateException(
                            "Duplicate or blank display text " + entry.getKey());
                if (raw.length() >= 2 && raw.charAt(0) > 127)
                    STARTS.computeIfAbsent(raw.charAt(0), c -> new ArrayList<>()).add(term);
            }
            STARTS.values()
                    .forEach(
                            list ->
                                    list.sort(
                                            Comparator.comparingInt((Term t) -> t.fallback.length())
                                                    .reversed()));
        } catch (java.io.IOException ex) {
            throw new ExceptionInInitializerError(ex);
        }
    }

    private DisplayText() {}

    public static final String LOOT_TITLE = "contribution.raid.container.title";

    public static MutableComponent lootTitle(String location, int slots) {
        return Component.translatableWithFallback(
                LOOT_TITLE, "搜寻 · %1$s · %2$s 格", of(location), Integer.toString(slots));
    }

    public static MutableComponent label(String value) {
        var term = EXACT.get(value);
        return term == null ? Component.literal(value) : term.component();
    }

    /** Match complete authored fragments in a mixed title, counter, combat cue or guide. */
    public static MutableComponent of(String text) {
        var exact = EXACT.get(text);
        if (exact != null) return exact.component();
        MutableComponent result = null;
        int start = 0;
        for (int i = 0; i < text.length(); ) {
            var options = STARTS.get(text.charAt(i));
            Term match = null;
            if (options != null) {
                for (var candidate : options) {
                    if (text.startsWith(candidate.fallback, i)) {
                        match = candidate;
                        break;
                    }
                }
            }
            if (match == null) {
                i++;
                continue;
            }
            if (result == null) result = Component.empty();
            if (i > start) result.append(text.substring(start, i));
            result.append(match.component());
            i += match.fallback.length();
            start = i;
        }
        if (result == null) return Component.literal(text);
        return start == text.length() ? result : result.append(text.substring(start));
    }

    /** Only use in client presentation code. */
    public static String plain(String text) {
        return of(text).getString();
    }
}
