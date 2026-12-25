package cn.contribution.ui;

import cn.contribution.industry.ActivityReceipt;
import cn.contribution.industry.activity.ActivityGroup;

import com.google.gson.Gson;
import com.mojang.serialization.JsonOps;

import net.minecraft.server.dialog.Dialog;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;

final class ActivityReceiptViewChecks {
    private ActivityReceiptViewChecks() {}

    static void run() {
        var receipt =
                new ActivityReceipt(
                        500000,
                        80,
                        0,
                        new BigDecimal("0.004"),
                        0,
                        List.of(
                                new ActivityReceipt.Allowance(ActivityGroup.INTERACTION, 0, 60000),
                                new ActivityReceipt.Allowance(ActivityGroup.BULK, 120000, 120000),
                                new ActivityReceipt.Allowance(
                                        ActivityGroup.ENGINEERING, 320000, 320000),
                                new ActivityReceipt.Allowance(ActivityGroup.EXPLORATION, 0, 0)),
                        new ActivityReceipt.Prospect(1, 3, 0),
                        new ActivityReceipt.Prospect(2, 0, 996),
                        Map.of());
        var gson = new Gson();
        for (boolean raw : List.of(false, true)) {
            var page = ActivityReceiptView.page(receipt, raw);
            var vanilla =
                    Dialog.DIRECT_CODEC
                            .encodeStart(JsonOps.INSTANCE, ActivityReceiptView.dialog(page))
                            .getOrThrow();
            Dialog.DIRECT_CODEC.parse(JsonOps.INSTANCE, vanilla).getOrThrow();
            var dedicated = ContributionUiNetwork.withNavigation(page);
            var restored =
                    gson.fromJson(gson.toJson(dedicated), ContributionUiNetwork.Snapshot.class);
            if (!dedicated.equals(restored) || UiPage.contribution(page.view()) != UiPage.ACTIVITY)
                throw new AssertionError("Receipt snapshot protocol");
            for (String term :
                    raw
                            ? List.of("土建园林", "文教民生", "行业原始分")
                            : List.of(
                                    "待配 996 分",
                                    "1992 块",
                                    "距下一点还差 996",
                                    "今日封顶",
                                    "本小时封顶",
                                    "递减至 20%",
                                    "type=DEVELOP")) {
                if (!vanilla.toString().contains(term) || !restored.toString().contains(term))
                    throw new AssertionError("Missing receipt detail: " + term);
            }
        }
        if (!ContributionNavigation.parent("activity_raw").equals("activity")
                || !ContributionNavigation.parent("activity").equals("home"))
            throw new AssertionError("Receipt page hierarchy");
    }
}
