package cn.contribution.title;

import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.chat.Component;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.Identifier;

import java.util.UUID;

/** Only the public, active label crosses the wire. An empty label removes it. */
public record TitleLabelPayload(UUID player, String label) implements CustomPacketPayload {
    // A Velocity backend change can preserve the game connection and the client cache.
    public static final TitleLabelPayload RESET = new TitleLabelPayload(new UUID(0, 0), "");
    public static final Type<TitleLabelPayload> TYPE =
            new Type<>(Identifier.fromNamespaceAndPath("contribution", "title_label"));
    public static final StreamCodec<RegistryFriendlyByteBuf, TitleLabelPayload> CODEC =
            StreamCodec.of(
                    (buffer, value) -> {
                        buffer.writeUUID(value.player());
                        buffer.writeUtf(value.label(), 64);
                    },
                    buffer -> new TitleLabelPayload(buffer.readUUID(), buffer.readUtf(64)));

    @Override
    public Type<TitleLabelPayload> type() {
        return TYPE;
    }

    public Component prefix() {
        return Component.literal("「" + label + "」 ").withColor(0xFFDC83);
    }
}
