package cn.contribution.stock;

import com.google.gson.Gson;

import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.Identifier;

/** Independent capability; older stock snapshot receivers continue to use readable dialogs. */
public record StockAnalysisPayload(String json) implements CustomPacketPayload {
    static final int MAX_CHARS = 65535;

    boolean fits() {
        return json.length() <= MAX_CHARS;
    }

    public static final Type<StockAnalysisPayload> TYPE =
            new Type<>(Identifier.fromNamespaceAndPath("contribution", "stock_analysis_v1"));
    public static final StreamCodec<RegistryFriendlyByteBuf, StockAnalysisPayload> CODEC =
            StreamCodec.of(
                    (buffer, payload) -> buffer.writeUtf(payload.json, MAX_CHARS),
                    buffer -> new StockAnalysisPayload(buffer.readUtf(MAX_CHARS)));
    private static final Gson GSON = new Gson();

    public record View(StockAnalysis.Chart chart, StockAnalysis.Comparison comparison) {
        public StockAnalysisPayload packet() {
            var packet = new StockAnalysisPayload(GSON.toJson(this));
            if (!packet.fits()) throw new IllegalArgumentException("Stock analysis view too long");
            return packet;
        }
    }

    public View decode() {
        return GSON.fromJson(json, View.class);
    }

    @Override
    public Type<StockAnalysisPayload> type() {
        return TYPE;
    }
}
