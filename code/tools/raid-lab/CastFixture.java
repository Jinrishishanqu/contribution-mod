package cn.contribution.raid;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

/** Allow round-specific deterministic fixtures for the headless test lab, never gameplay. */
public final class CastFixture {
    private CastFixture() {}

    public static Object selected(Object drawn) {
        var row = (RaidCast) drawn;
        try {
            int index = Integer.parseInt(Files.readString(Path.of("lab-draw.txt")).trim());
            var list = RaidCast.roster(row.boss().theme);
            var fixed =
                    index < 0
                            ? row
                            : new RaidCast(
                                    list.get(index % 3),
                                    list.get(3 + index * 2 % 8),
                                    list.get(3 + (1 + index * 2) % 8));
            System.out.println(
                    "LAB_DRAW "
                            + fixed.boss().theme
                            + " "
                            + fixed.boss()
                            + " "
                            + fixed.west()
                            + " "
                            + fixed.east());
            return fixed;
        } catch (IOException ex) {
            throw new IllegalStateException(ex);
        }
    }
}
