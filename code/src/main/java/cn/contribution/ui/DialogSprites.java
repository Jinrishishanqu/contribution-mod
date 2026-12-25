package cn.contribution.ui;

import cn.contribution.shop.Cosmetic;
import cn.contribution.shop.ShopOffer;

import com.google.gson.JsonParser;

import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.contents.objects.AtlasSprite;
import net.minecraft.resources.Identifier;

import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.Map;

/** Text-object sprites for vanilla dialogs. No client registries or image loading on the server. */
public final class DialogSprites {
    private static final Map<String, AtlasSprite> SPRITES = load();
    private static final Map<String, Cosmetic> LEGACY = legacySkins();

    private DialogSprites() {}

    private static Map<String, AtlasSprite> load() {
        var sprites = new HashMap<String, AtlasSprite>();
        try (var in =
                DialogSprites.class.getResourceAsStream("/contribution/dialog-sprites.json")) {
            if (in == null) throw new IllegalStateException("Missing dialog sprites");
            JsonParser.parseReader(new InputStreamReader(in, StandardCharsets.UTF_8))
                    .getAsJsonObject()
                    .entrySet()
                    .forEach(
                            entry -> {
                                var texture = Identifier.parse(entry.getValue().getAsString());
                                String atlas =
                                        texture.getPath().startsWith("block/") ? "blocks" : "items";
                                sprites.put(
                                        entry.getKey(),
                                        new AtlasSprite(
                                                Identifier.withDefaultNamespace(atlas), texture));
                            });
        } catch (IOException e) {
            throw new IllegalStateException("Cannot load dialog sprites", e);
        }
        return Map.copyOf(sprites);
    }

    private static Map<String, Cosmetic> legacySkins() {
        var skins = new HashMap<String, Cosmetic>();
        for (var cosmetic : Cosmetic.catalog().values()) {
            if (cosmetic.skin()) skins.put(cosmetic.family() + "/" + cosmetic.name(), cosmetic);
        }
        return Map.copyOf(skins);
    }

    public static Component legacy(String family, String name) {
        return cosmetic(LEGACY.get(family + "/" + name));
    }

    static Component item(String id, String fallback) {
        var sprite = id == null ? null : SPRITES.get(id.contains(":") ? id : "minecraft:" + id);
        return sprite == null
                ? DialogStyle.icon(fallback)
                : Component.object(sprite, Component.empty());
    }

    static Component offer(ShopOffer offer) {
        if (offer.cosmetic() != null) return cosmetic(offer.cosmetic());
        return preview(ShopSection.funModel(offer), item(offer.itemId(), "shop"));
    }

    static Component cosmetic(Cosmetic cosmetic) {
        if (cosmetic == null) return DialogStyle.icon("skin");
        var base = item(cosmetic.icon(), cosmetic.skin() ? "skin" : "shop");
        return cosmetic.skin() ? preview(cosmetic.key(), base) : base;
    }

    private static Component preview(String key, Component base) {
        var sprite = key == null ? null : SPRITES.get(key);
        if (sprite == null) return base;
        // The matching resource pack selects the custom sprite. Unmodified clients render
        // only the second argument, so even a declined pack needs no server-side state.
        return Component.translatableWithFallback(
                "contribution.dialog.preview",
                "%2$s",
                Component.object(sprite, Component.empty()),
                base);
    }
}
