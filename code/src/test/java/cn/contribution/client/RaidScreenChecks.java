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
