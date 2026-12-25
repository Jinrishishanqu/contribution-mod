package cn.contribution.ui;

/** Size in scaled GUI pixels, shared by the summary and the interactive home tiles. */
public record HomeLayout(
        int x, int y, int width, int hero, int gap, int columns, int tileHeight, int count) {
    public static HomeLayout fit(int width, int height, int count) {
        int w = Math.min(536, width - 24);
        int columns = w >= 430 ? 3 : 2;
        int rows = (count + columns - 1) / columns;
        int gap = rows >= 5 && height < 300 ? 3 : height < 280 ? 5 : 8;
        int hero = height < 280 ? 44 : 60;
        int tile = Math.min(72, (height - 24 - hero - gap * (rows + 1) - 21) / rows);
        int used = hero + rows * (gap + tile) + gap + 21;
        return new HomeLayout(
                (width - w) / 2, (height - used) / 2, w, hero, gap, columns, tile, count);
    }

    public int footer() {
        return y + hero + ((count + columns - 1) / columns) * (tileHeight + gap) + gap;
    }

    public ContributionActionLayout.Bounds tile(int index) {
        int c = index % columns;
        int w = (width - gap * (columns - 1)) / columns;
        int left = x + c * (w + gap);
        return new ContributionActionLayout.Bounds(
                left,
                y + hero + gap + index / columns * (tileHeight + gap),
                index == count - 1 || c == columns - 1 ? x + width - left : w,
                tileHeight);
    }
}
