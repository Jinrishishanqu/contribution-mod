package cn.contribution.client;

/** Logical pixels. Keep the widest server editor plus its scrollbar inside even a 320 px screen. */
record PageLayout(
        int left, int width, int main, int rail, int viewport, int columns, int headerRight) {
    static final int GAP = 6, PAD = 8, BAR = 8, TOP = 35;
    static final int PAGE_WIDTH = UiKit.NAV_WIDTH,
            BUTTON_GAP = UiKit.NAV_GAP,
            FOOTER_HEIGHT = UiKit.NAV_HEIGHT,
            INFO_WIDTH = 63;
    private static final int FOOTER_GAP = 7, BOTTOM = FOOTER_GAP + FOOTER_HEIGHT + UiKit.NAV_BOTTOM;

    static PageLayout measure(int width, int height, boolean directory, boolean separateActions) {
        boolean split = separateActions && !directory && width >= 506;
        // A short final page can lose its entire action rail. Keep the outer edges unchanged.
        int canvas = Math.min(width - 12, 558);
        int rail = split ? Math.min(190, canvas - 316) : 0;
        int main = canvas - (split ? rail + GAP : 0);
        return new PageLayout(
                (width - canvas) / 2,
                canvas,
                main,
                rail,
                Math.max(20, height - TOP - BOTTOM - PAD * 2),
                directory && main < 370 ? 1 : 2,
                width - 8);
    }

    static int inner(int w) {
        return w - 2 * PAD - BAR;
    }

    int right() {
        return left + width;
    }

    int railX() {
        return right() - rail;
    }

    int backWidth() {
        return width < 382 ? 62 : 88;
    }

    int backX() {
        return headerRight - 34 - BUTTON_GAP - backWidth();
    }

    int infoX() {
        return backX() - BUTTON_GAP - INFO_WIDTH;
    }

    int footerY() {
        return TOP + viewport + 2 * PAD + FOOTER_GAP;
    }

    int nextX() {
        return right() - PAGE_WIDTH;
    }

    int previousX() {
        return nextX() - BUTTON_GAP - PAGE_WIDTH;
    }

    int submitX() {
        return left + PAGE_WIDTH + GAP;
    }

    int submitWidth() {
        // Never reuse a pager hit target for a submission, even when both page links disappear.
        return Math.min(196, previousX() - submitX() - GAP);
    }
}
