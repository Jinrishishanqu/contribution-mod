package cn.contribution.stock;

import com.google.gson.Gson;

import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.Identifier;

/** Independent capability; older stock snapshot receivers continue to use readable dialogs. */
public record StockAnalysisPayload(String json) implements CustomPacketPayload {
    public static final Type<StockAnalysisPayload> TYPE =
            new Type<>(Identifier.fromNamespaceAndPath("contribution", "stock_analysis_v1"));
    public static final StreamCodec<RegistryFriendlyByteBuf, StockAnalysisPayload> CODEC =
            StreamCodec.of(
                    (buffer, payload) -> buffer.writeUtf(payload.json, 65535),
                    buffer -> new StockAnalysisPayload(buffer.readUtf(65535)));
    private static final Gson GSON = new Gson();

    public record View(StockAnalysis.Chart chart, StockAnalysis.Comparison comparison) {
        public StockAnalysisPayload packet() {
            String json = GSON.toJson(this);
            if (json.length() > 65535)
                throw new IllegalArgumentException("Stock analysis view too long");
            return new StockAnalysisPayload(json);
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
