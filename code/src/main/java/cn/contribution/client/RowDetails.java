package cn.contribution.client;

import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.MultiLineTextWidget;
import net.minecraft.client.gui.components.ScrollableLayout;
import net.minecraft.client.gui.layouts.LinearLayout;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;

import java.util.List;

/** Local, scrollable expansion of an already visible row. Never repeats a server action. */
final class RowDetails extends Screen {
    private final ContributionScreen previous;
    private final List<String> labels, values;
    private int left, right;

    RowDetails(ContributionScreen previous, List<String> labels, List<String> values) {
        super(Component.literal("完整记录"));
        this.previous = previous;
        this.labels = labels;
        this.values = values;
    }

    @Override
    protected void init() {
        left = Math.max(12, (width - 440) / 2);
        right = width - left;
        int w = right - left - 32;
        var column = LinearLayout.vertical().spacing(4);
        for (int i = 0; i < values.size(); i++) {
            if (i < labels.size())
                column.addChild(
                        new MultiLineTextWidget(
                                        Component.literal(labels.get(i)).withColor(UiKit.JADE),
                                        font)
                                .setMaxWidth(w));
            column.addChild(
                    new MultiLineTextWidget(Component.literal(values.get(i)), font).setMaxWidth(w));
        }
        var area =
                new ScrollableLayout(
                        minecraft, column, height - 58, ScrollableLayout.ReserveStrategy.RIGHT);
        area.setMinWidth(w);
        area.arrangeElements();
        area.setPosition(left + 10, 38);
        area.visitWidgets(this::addRenderableWidget);
        addRenderableWidget(
                UiKit.button(Component.literal("返回"), b -> onClose())
                        .bounds(width - 118, 4, 34, 18)
                        .build());
        addRenderableWidget(UiKit.homeButton(width - 8));
        addRenderableWidget(UiKit.closeButton(width - 8, previous::closeAll));
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }

    @Override
    public void onClose() {
        minecraft.gui.setScreen(previous);
    }

    @Override
    public void extractRenderState(GuiGraphicsExtractor g, int mx, int my, float dt) {
        UiKit.background(g, width, height);
        UiKit.header(
                g,
                font,
                0,
                0,
                width,
                "history",
                getTitle().getString(),
                width - 125,
                "",
                UiKit.MUTED);
        UiKit.panel(g, left, 29, right - left, height - 39, UiKit.PANEL, UiKit.EDGE);
        super.extractRenderState(g, mx, my, dt);
    }
}
