package cn.contribution.client;

import cn.contribution.title.TitleLabelPayload;

import net.minecraft.network.chat.Component;

import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/** Client-thread state for the current connection. No title lookups in the renderer. */
public final class ClientTitleLabels {
    private static final Map<UUID, Component> PREFIXES = new ConcurrentHashMap<>();

    private ClientTitleLabels() {}

    static void receive(TitleLabelPayload value) {
        if (value.equals(TitleLabelPayload.RESET)) clear();
        else if (value.label().isEmpty()) PREFIXES.remove(value.player());
        else PREFIXES.put(value.player(), value.prefix());
    }

    static void clear() {
        PREFIXES.clear();
    }

    public static boolean has(UUID id) {
        return PREFIXES.containsKey(id);
    }

    public static Component decorate(UUID id, Component original) {
        if (original == null) return null;
        var prefix = PREFIXES.get(id);
        // Attach siblings to a neutral root so the name retains its own style and team formatting.
        return prefix == null ? original : Component.empty().append(prefix).append(original);
    }
}
