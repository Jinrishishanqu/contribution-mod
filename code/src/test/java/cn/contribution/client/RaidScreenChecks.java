package cn.contribution.client;

import cn.contribution.raid.RaidFrame;

import java.util.ArrayList;
import java.util.List;

public final class RaidScreenChecks {
    private static RaidFrame.Cell cell(int slot) {
        return new RaidFrame.Cell(
                slot, "iron_sword", "装配", "确认", List.of(), RaidFrame.Tone.NORMAL, true, false);
    }

    public static void main(String[] args) {
        var translated =
                net.minecraft.network.chat.Component.translatableWithFallback(
                        cn.contribution.text.DisplayText.LOOT_TITLE,
                        "%2$s slots - %1$s",
                        "Vault",
                        "14");
        if (RaidLootOverlay.capacity(translated) != 14
                || RaidLootOverlay.capacity(cn.contribution.text.DisplayText.lootTitle("据点", 10))
                        != 10
                || RaidLootOverlay.capacity(
                                net.minecraft.network.chat.Component.literal("搜寻 · 据点 · 10 格"))
                        != 10
                || RaidLootOverlay.capacity(cn.contribution.text.DisplayText.lootTitle("错误", 54))
                        != 0)
            throw new AssertionError("Read capacity independently of translation");
        var details = new ArrayList<RaidFrame.Cell>();
        for (int i : new int[] {10, 12, 14}) {
            details.add(
                    new RaidFrame.Cell(
                            i,
                            "observer",
                            "首领",
                            "核心区",
                            List.of("打法", "蓄力", "回收", "追踪"),
                            RaidFrame.Tone.GOLD,
                            true,
                            false));
        }
        for (var size :
                List.of(
                        new int[] {320, 240},
                        new int[] {426, 240},
                        new int[] {640, 330},
                        new int[] {1280, 720})) {
            var layout = RaidScreenLayout.place(size[0], size[1], details);
            for (var box : layout.boxes().values()) {
                if ((box.h() > 100) != (size[0] >= 416 && size[1] >= 249)
                        || box.y() + box.h() > layout.y() + layout.h() - 38)
                    throw new AssertionError("Enemy comparison card " + box);
            }
        }
        int plans = 0;
        for (int w = 320; w <= 760; w += 7)
            for (int h = 240; h < 460; h += 19)
                for (int n = 1; n <= 12; n++) {
                    var cells = new ArrayList<RaidFrame.Cell>();
                    for (int i = 0; i < 9; i++) cells.add(cell(i));
                    for (int i = 0; i < n; i++) cells.add(cell(10 + i / 4 * 9 + i % 4 * 2));
                    for (int i : new int[] {45, 46, 49, 51, 52}) cells.add(cell(i));
                    var grid = RaidScreenLayout.place(w, h, cells);
                    for (var a : grid.boxes().values()) {
                        if (a.x() < 0
                                || a.y() < 0
                                || a.w() < 20
                                || a.h() < 19
                                || a.x() + a.w() > w
                                || a.y() + a.h() > h) throw new AssertionError("Bounds " + a);
                        for (var b : grid.boxes().values())
                            if (a != b
                                    && a.x() < b.x() + b.w()
                                    && b.x() < a.x() + a.w()
                                    && a.y() < b.y() + b.h()
                                    && b.y() < a.y() + a.h())
                                throw new AssertionError("Overlap " + a + " " + b);
                    }
                    plans++;
                }
        System.out.println("Raid native screen bounds: " + plans + " plans");
    }
}
