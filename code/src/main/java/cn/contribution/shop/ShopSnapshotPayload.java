package cn.contribution.shop;

import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.Identifier;

public record ShopSnapshotPayload(String json) implements CustomPacketPayload {
    // Leave room for the custom payload identifier and the UTF-8 length prefix.
    static final int MAX_JSON_BYTES = (1 << 20) - 64;

    public static boolean fits(String json) {
        return json.length() <= MAX_JSON_BYTES / 3
                || (json.length() <= MAX_JSON_BYTES
                        && io.netty.buffer.ByteBufUtil.utf8Bytes(json) <= MAX_JSON_BYTES);
    }

    public static final Type<ShopSnapshotPayload> TYPE =
            new Type<>(Identifier.fromNamespaceAndPath("contribution", "shop_snapshot"));
    public static final StreamCodec<RegistryFriendlyByteBuf, ShopSnapshotPayload> CODEC =
            StreamCodec.of(
                    (buffer, payload) -> buffer.writeUtf(payload.json, 1048576),
                    buffer -> new ShopSnapshotPayload(buffer.readUtf(1048576)));

    @Override
    public Type<ShopSnapshotPayload> type() {
        return TYPE;
    }
}
