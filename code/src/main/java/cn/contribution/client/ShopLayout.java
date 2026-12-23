package cn.contribution.client;

/** Shared catalog and editor coordinates in logical pixels. No client classes needed by checks. */
public record ShopLayout(
        int left,
        int right,
        int detailLeft,
        int bottom,
        int columns,
        int rows,
        int cardWidth,
        int cardHeight) {
    public static final int TOP = 58;
    public static final int GAP = 4;

    public static ShopLayout of(int width, int height) {
        int panel = Math.min(width - 16, 884);
        int left = (width - panel) / 2;
        int detail = Math.clamp(panel * 37 / 100, 124, 258);
        int grid = panel - detail - 10;
        int columns = Math.clamp((grid + GAP) / 85, 1, 7);
        int bottom = height - 34;
        int available = bottom - TOP - 16;
        int rows = Math.clamp((available + GAP) / 65, 1, 8);
        return new ShopLayout(
                left,
                left + panel,
                left + panel - detail,
                bottom,
                columns,
                rows,
                (grid + GAP) / columns - GAP,
                Math.min(110, (available + GAP) / rows - GAP));
    }

    public int columnX(int slot) {
        return left + slot % columns * (cardWidth + GAP);
    }

    public int rowY(int slot) {
        return TOP + slot / columns * (cardHeight + GAP);
    }

    public int capacity() {
        return rows * columns;
    }

    public int maxScroll(int itemCount) {
        return Math.max(0, (itemCount + columns - 1) / columns - rows);
    }

    public int gridRight() {
        return left + columns * (cardWidth + GAP) - GAP;
    }

    public int gridBottom() {
        return TOP + rows * (cardHeight + GAP) - GAP;
    }

    public int detailWidth() {
        return right - detailLeft;
    }

    public int actionY() {
        return bottom - 25;
    }

    public int previewHeight() {
        return Math.min(detailWidth() - 14, Math.clamp((bottom - TOP - 80) * 2 / 3, 30, 164));
    }

    public int titleY() {
        return TOP + previewHeight() + 10;
    }

    public int descriptionY() {
        return titleY() + 38;
    }

    public int descriptionRows() {
        return Math.max(0, (actionY() - descriptionY() - 2) / 11);
    }

    /** Four rows above the status line and the three footer actions. */
    public record Editor(int left, int right, int top, int stride, int footer) {
        public int row(int n) {
            return top + n * stride;
        }

        public int preview() {
            return stride + 30;
        }

        public int third() {
            return (right - left - 12) / 3;
        }

        public int column(int n) {
            return left + n * (third() + 6);
        }

        public int wideX() {
            return left + preview() + 10;
        }

        public int wideWidth() {
            return right - wideX();
        }
    }

    public static Editor editor(int width, int height) {
        int panel = Math.min(width - 36, 516);
        int left = (width - panel) / 2;
        int stride = Math.min(51, (height - 87) / 4);
        int top = (height - 4 * stride - 11) / 2;
        return new Editor(left, left + panel, top, stride, top + 4 * stride + 18);
    }
}
