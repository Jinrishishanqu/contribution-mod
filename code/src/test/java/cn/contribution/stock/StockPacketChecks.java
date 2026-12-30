package cn.contribution.stock;

import com.google.gson.Gson;

import java.util.List;

public final class StockPacketChecks {
    public static void run() {
        if (!new StockSnapshotPayload("界".repeat(65535)).fits()
                || new StockSnapshotPayload("x".repeat(65536)).fits()
                || new StockAnalysisPayload("界".repeat(65536)).fits())
            throw new AssertionError("Stock codec limits");
        var raw =
                StockUiNetwork.clockPayload(
                        15, 177, List.of(new StockView.News("x".repeat(65535), 123, true)), 71);
        var decoded = new Gson().fromJson(raw.json(), StockUiNetwork.Snapshot.class);
        if (!raw.fits()
                || decoded.day() != 15
                || decoded.time() != 177
                || decoded.clockRevision() != 71
                || !decoded.news().isEmpty())
            throw new AssertionError("Oversized news must preserve clock revision");
    }
}
