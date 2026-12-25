package cn.contribution.client;

import net.minecraft.client.gui.components.Button;
import net.minecraft.network.chat.Component;

import java.util.function.Consumer;
import java.util.function.IntConsumer;

/** Screen-relative stock controls. A page index is zero-based, even for server-side charts. */
final class StockNavigation {
    static final int LEFT = 12,
            WIDTH = UiKit.NAV_WIDTH,
            GAP = UiKit.NAV_GAP,
            HEIGHT = UiKit.NAV_HEIGHT;

    private StockNavigation() {}

    static int bottom(int height) {
        return height - HEIGHT - UiKit.NAV_BOTTOM;
    }

    static int previousX(int width) {
        return width - LEFT - 2 * WIDTH - GAP;
    }

    static Button control(int x, int height, String label, Runnable click) {
        return UiKit.button(Component.literal(label), b -> click.run())
                .bounds(x, bottom(height), WIDTH, HEIGHT)
                .build();
    }

    static Button refresh(int height, Runnable click) {
        return control(LEFT, height, "刷新", click);
    }

    record Pages(int page, int count) {
        Pages {
            count = Math.max(1, count);
            page = Math.clamp(page, 0, count - 1);
        }

        static Pages forRow(int first, int rows, int capacity) {
            return new Pages(first / capacity, Math.ceilDiv(rows, capacity));
        }

        String label() {
            return (page + 1) + " / " + count;
        }

        boolean previous() {
            return page > 0;
        }

        boolean next() {
            return page + 1 < count;
        }

        Controls buttons(
                Consumer<Button> add, int width, int height, boolean dates, IntConsumer turn) {
            int x = previousX(width);
            var previous = control(x, height, dates ? "较新" : "上一页", () -> turn.accept(-1));
            var next = control(x + WIDTH + GAP, height, dates ? "较早" : "下一页", () -> turn.accept(1));
            var controls = new Controls(previous, next);
            controls.update(this);
            add.accept(previous);
            add.accept(next);
            return controls;
        }
    }

    /** Text-only pages can change position without rewrapping every line or losing focus. */
    record Controls(Button previous, Button next) {
        void update(Pages pages) {
            previous.active = pages.previous();
            next.active = pages.next();
        }
    }
}
