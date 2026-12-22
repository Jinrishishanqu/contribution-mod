package cn.contribution.client;

/** Pure responsive geometry; no rendering or per-frame catalog work. */
public record WeaponSkinLayout(
        int left, int top, int columns, int rows, int cardWidth, int cardHeight) {
    public int capacity() {
        return columns * rows;
    }

    public int right() {
        return left + columns * cardWidth - 5;
    }

    public int bottom() {
        return top + rows * cardHeight - 5;
    }

    public static WeaponSkinLayout of(int width, int height) {
        int panel = Math.clamp(width - 18, 32, 960);
        int columns = Math.clamp(panel / 90, 1, 8);
        int available = Math.max(24, height - 64);
        int rows = Math.clamp(available / 79, 1, 6);
        int cellWidth = panel / columns;
        int cellHeight = Math.min(120, available / rows);
        return new WeaponSkinLayout(
                (width - columns * cellWidth + 5) / 2,
                34 + (available - rows * cellHeight) / 2,
                columns,
                rows,
                cellWidth,
                cellHeight);
    }
}
