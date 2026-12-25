package cn.contribution.client;

import com.mojang.blaze3d.platform.InputConstants;

import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.keymapping.v1.KeyMappingHelper;
import net.minecraft.client.KeyMapping;

final class HubKeys {
    private HubKeys() {}

    private record Binding(KeyMapping key, String command) {}

    private static Binding binding(String name, String command) {
        var key =
                new KeyMapping(
                        "key.contribution." + name,
                        InputConstants.UNKNOWN.getValue(),
                        KeyMapping.Category.MISC);
        return new Binding(KeyMappingHelper.registerKeyMapping(key), command);
    }

    static void register() {
        Binding[] keys = {
            binding("home", "contribution"),
            binding("hub", "contribution hub"),
            binding("shop", "shop"),
            binding("market", "stock"),
            binding("mail", "mail")
        };
        ClientTickEvents.END_CLIENT_TICK.register(
                mc -> {
                    var connection = mc.getConnection();
                    boolean ready =
                            connection != null
                                    && mc.player != null
                                    && mc.gui.screen() == null
                                    && mc.isWindowActive()
                                    && connection.getCommands().getRoot().getChild("contribution")
                                            != null;
                    for (var binding : keys) {
                        while (binding.key.consumeClick()) {
                            if (!ready) continue;
                            connection.sendCommand(binding.command);
                            ready = false;
                        }
                    }
                });
    }
}
