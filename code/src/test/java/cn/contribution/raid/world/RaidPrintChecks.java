package cn.contribution.raid.world;

/** Compare the empty-section scan mask to every cell; never infer old world state from the plan. */
public final class RaidPrintChecks {
    private static long before, after, occupied;

    public static void verify(RaidLayout map) {
        int radius = map.isHub() ? 1 : FieldPlan.MAX_RADIUS >> 4;
        for (int cz = -radius; cz <= radius; cz++)
            for (int cx = -radius; cx <= radius; cx++) {
                int flags = map.layers(cx, cz);
                boolean outside =
                        cx * 16 - 8 > map.radiusX()
                                || cx * 16 + 7 < -map.radiusX()
                                || cz * 16 - 8 > map.radiusZ()
                                || cz * 16 + 7 < -map.radiusZ();
                for (int y = 0; y < RaidLayout.HEIGHT; y++) {
                    int band = y >> 4, bit = 1 << (y & 15);
                    boolean scan = (FieldPrinter.scanLayers(true, flags, band) & bit) != 0;
                    if ((FieldPrinter.scanLayers(false, flags, band) & bit) == 0)
                        throw new AssertionError("Old terrain or containers skipped");
                    boolean present = false;
                    for (int cell = 0; cell < 256; cell++) {
                        int x = cx * 16 - 8 + (cell & 15), z = cz * 16 - 8 + (cell >> 4);
                        if (Math.abs(x) > map.radiusX() || Math.abs(z) > map.radiusZ()) continue;
                        String id = map.material(x, y, z);
                        if (map.materialName(map.materialCode(x, y, z)) != id)
                            throw new AssertionError("Palette mismatch");
                        if (id != null) {
                            if (!scan)
                                throw new AssertionError(
                                        "Missed layer "
                                                + map.theme()
                                                + " "
                                                + x
                                                + "/"
                                                + y
                                                + "/"
                                                + z);
                            present = true;
                            occupied++;
                        }
                    }
                    if (present && outside) throw new AssertionError("Outside geometry");
                    if (!outside && (band == 0 || flags >>> 16 != 0)) before += 256;
                    if (scan) after += 256;
                }
            }
    }

    public static void report() {
        if (after >= before || after < occupied)
            throw new AssertionError("No validated layer reduction");
        System.out.println(
                "RAID_PRINT_PASS before=" + before + " after=" + after + " occupied=" + occupied);
    }
}
