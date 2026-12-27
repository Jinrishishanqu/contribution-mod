package cn.contribution.shop;

import com.google.gson.Gson;

import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.regex.Pattern;

/** Immutable resource metadata. The database owns prices and listings after first import. */
public record Cosmetic(
        String key, String name, String category, int price, String description, String icon) {
    private static final Pattern KEY =
            Pattern.compile(
                    "(skin/(sword|axe|pickaxe|hoe|shovel|spear|bow|crossbow|fishing_rod|mace|armor|hat|elytra)|vanity)/[a-z0-9_]+");
    private static final Map<String, Cosmetic> CATALOG = load();

    public static Map<String, Cosmetic> catalog() {
        return CATALOG;
    }

    public boolean skin() {
        return key.startsWith("skin/");
    }

    public boolean wings() {
        return key.startsWith("skin/elytra/");
    }

    public boolean wearable() {
        return armor() || hat() || wings();
    }

    public boolean armor() {
        return key.startsWith("skin/armor/");
    }

    public boolean hat() {
        return key.startsWith("skin/hat/");
    }

    /** A head-slot item model replaces the equipment layer for these skins only. */
    public boolean modeledHead() {
        return hat() || key.startsWith("skin/armor/crest_");
    }

    public String family() {
        return skin() ? key.substring(5, key.indexOf('/', 5)) : "";
    }

    public String previewSpec() {
        return skin() ? icon + "[item_model='contribution:wardrobe/" + key + "']" : icon;
    }

    private static Map<String, Cosmetic> load() {
        Map<String, Cosmetic> entries = new LinkedHashMap<>();
        try (var stream = Cosmetic.class.getResourceAsStream("/contribution/cosmetics.json")) {
            if (stream == null) throw new IllegalStateException("Missing cosmetic catalog");
            for (Cosmetic item :
                    new Gson()
                            .fromJson(
                                    new InputStreamReader(stream, StandardCharsets.UTF_8),
                                    Cosmetic[].class)) {
                if (item.key().length() > 64
                        || !KEY.matcher(item.key()).matches()
                        || item.name().isBlank()
                        || item.category().isBlank()
                        || item.price() < 1
                        || entries.put(item.key(), item) != null)
                    throw new IllegalStateException("Invalid cosmetic " + item.key());
            }
            return Collections.unmodifiableMap(entries);
        } catch (java.io.IOException error) {
            throw new IllegalStateException("Cannot read cosmetics", error);
        }
    }
}
