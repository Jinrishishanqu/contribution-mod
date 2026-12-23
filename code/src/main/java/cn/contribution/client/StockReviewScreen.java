package cn.contribution.client;

import cn.contribution.client.StockReview.Layout;
import cn.contribution.stock.StockOrder;
import cn.contribution.stock.StockView;
import cn.contribution.ui.StockBriefing;

import com.mojang.blaze3d.platform.InputConstants;

import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.util.FormattedCharSequence;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/** Confirm one quote snapshot. The parent keeps its search, selection and quantity fields. */
final class StockReviewScreen extends Screen {
    private record Text(FormattedCharSequence line, int color) {}

    private record Card(int y, int height, boolean blocked, List<Text> lines) {}

    private final Screen parent;
    private final StockReview review;
    private final String count;
    private final String notice;
    private final String settlement;
    private final String fee;
    private final String balance;
    private final String projected;
    private final List<Card> cards = new ArrayList<>();
    private Runnable submit;
    private Layout layout;
    private int scroll;

    StockReviewScreen(
            Screen parent,
            List<StockView.Listing> rows,
            Map<Long, StockOrder> orders,
            int amount,
            boolean buy,
            Runnable submit) {
        super(Component.literal(buy ? "核对买入" : "核对卖出"));
        this.parent = parent;
        this.submit = submit;
        review = StockReview.calculate(rows, orders, amount, buy);
        count = rows.size() + " 笔  ·  每只 " + amount + " 股";
        notice =
                !review.problem().isEmpty()
                        ? review.problem()
                        : rows.size() > 1
                                ? "逐笔结算，可能仅部分成交。请以服务器回执为准"
                                : !buy && review.settlement() == 0
                                        ? "手续费等于卖出金额，本次净得为 0"
                                        : "报价变动时需重新核对。请以服务器回执为准";
        settlement = Long.toString(review.settlement());
        fee = Long.toString(review.fee());
        balance = review.balance() == null ? "—" : review.balance().toString();
        projected = review.balance() == null ? "—" : review.projectedBalance().toString();
    }

    Screen parent() {
        return parent;
    }

    @Override
    public void onClose() {
        minecraft.gui.setScreen(parent);
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }

    @Override
    protected void init() {
        cards.clear();
        int content = 0;
        int index = 0;
        for (var entry : review.lines()) {
            var stock = entry.stock();
            var lines = new ArrayList<Text>();
            wrap(
                    lines,
                    ++index + "  " + stock.name() + "  ·  " + stock.industry() + "  #" + stock.id(),
                    UiKit.TEXT);
            wrap(
                    lines,
                    StockBriefing.orderAmount(stock, review.amount(), entry.gross())
                            + "  ·  手续费 "
                            + entry.fee()
                            + (review.buy() ? "  ·  付款 " : "  ·  净得 ")
                            + entry.settlement(),
                    UiKit.JADE);
            boolean blocked = !entry.problem().isEmpty();
            int next = stock.owned() + (review.buy() ? review.amount() : -review.amount());
            wrap(
                    lines,
                    blocked ? entry.problem() : "持仓 " + stock.owned() + " → " + next + " 股",
                    blocked ? UiKit.RED : UiKit.MUTED);
            if (!blocked && stock.report() != null)
                wrap(
                        lines,
                        StockBriefing.hour(stock.report().hour())
                                + " · "
                                + (review.buy() ? "下一小时可卖" : "卖出不返还额度"),
                        UiKit.MUTED);
            if (StockBriefing.project(stock)) {
                wrap(lines, StockBriefing.benefits(stock), UiKit.GOLD);
                wrap(
                        lines,
                        StockBriefing.deadline(stock),
                        StockBriefing.closing(stock) ? UiKit.RED : UiKit.GOLD);
                wrap(lines, StockBriefing.CLEARING, UiKit.MUTED);
            }
            if (index > 1) content += 3;
            int h = 9 + lines.size() * lineHeight();
            cards.add(new Card(content, h, blocked, lines));
            content += h;
        }
        layout = new Layout(width, height, content);
        scroll = Math.min(scroll, layout.maxScroll());
        addRenderableWidget(
                UiKit.button(Component.literal(submit == null ? "返回" : "返回修改"), b -> onClose())
                        .bounds(
                                layout.left(),
                                layout.buttonY(),
                                layout.buttonWidth(),
                                Layout.BUTTON_H)
                        .build());
        Button confirm =
                addRenderableWidget(
                        UiKit.primary(
                                        Component.literal(
                                                submit == null
                                                        ? "已提交"
                                                        : review.buy() ? "确认买入" : "确认卖出"),
                                        this::confirm)
                                .bounds(
                                        layout.right() - layout.buttonWidth(),
                                        layout.buttonY(),
                                        layout.buttonWidth(),
                                        Layout.BUTTON_H)
                                .build());
        confirm.active = submit != null && review.problem().isEmpty();
    }

    private void confirm(Button button) {
        if (submit == null || !review.problem().isEmpty()) return;
        Runnable action = submit;
        submit = null;
        button.active = false;
        button.setMessage(Component.literal("已提交"));
        action.run();
    }

    private int lineHeight() {
        return font.lineHeight + 4;
    }

    private void wrap(List<Text> lines, String text, int color) {
        for (var line : font.split(Component.literal(text), Layout.panelWidth(width) - 18)) {
            lines.add(new Text(line, color));
        }
    }

    @Override
    public boolean mouseScrolled(double x, double y, double horizontal, double vertical) {
        if (vertical == 0 || layout.maxScroll() == 0)
            return super.mouseScrolled(x, y, horizontal, vertical);
        scroll =
                Math.clamp(
                        scroll - (int) Math.signum(vertical) * 2 * lineHeight(),
                        0,
                        layout.maxScroll());
        return true;
    }

    @Override
    public boolean keyPressed(KeyEvent key) {
        int page = Math.max(1, layout.viewport() - lineHeight());
        int target =
                switch (key.key()) {
                    case InputConstants.KEY_PAGEUP -> scroll - page;
                    case InputConstants.KEY_PAGEDOWN -> scroll + page;
                    case InputConstants.KEY_HOME -> 0;
                    case InputConstants.KEY_END -> layout.maxScroll();
                    default -> Integer.MIN_VALUE;
                };
        if (target == Integer.MIN_VALUE) return super.keyPressed(key);
        scroll = Math.clamp(target, 0, layout.maxScroll());
        return true;
    }

    @Override
    public void extractRenderState(GuiGraphicsExtractor g, int mouseX, int mouseY, float delta) {
        UiKit.background(g, width, height);
        int left = layout.left(), right = layout.right();
        int y = layout.top() - 20;
        UiKit.icon(g, "stock", left, y - 4);
        g.text(font, title, left + 21, y, UiKit.GOLD, false);
        g.text(font, count, right - font.width(count), y, UiKit.MUTED, false);
        drawCards(g);
        y = layout.summaryY();
        UiKit.panel(g, left, y, right - left, Layout.SUMMARY_H, UiKit.RAISED, UiKit.EDGE);
        int mid = (left + right) / 2;
        metric(g, left + 8, mid - 9, y + 7, "手续费", fee, UiKit.TEXT);
        metric(
                g,
                mid + 9,
                right - 8,
                y + 7,
                review.buy() ? "合计付款" : "合计净得",
                settlement,
                UiKit.GOLD);
        metric(g, left + 8, mid - 9, y + 24, "可用余额", balance, UiKit.TEXT);
        g.text(font, "→", mid - font.width("→") / 2, y + 24, UiKit.MUTED, false);
        boolean blocked = !review.problem().isEmpty();
        metric(g, mid + 9, right - 8, y + 24, "预计余额", projected, blocked ? UiKit.RED : UiKit.JADE);
        UiKit.label(
                g,
                font,
                submit == null ? "已提交，等待服务器回执。可返回查看行情" : notice,
                left,
                layout.messageY(),
                right - left,
                blocked ? UiKit.RED : UiKit.GOLD);
        super.extractRenderState(g, mouseX, mouseY, delta);
    }

    private void drawCards(GuiGraphicsExtractor g) {
        int left = layout.left(), right = layout.right();
        g.enableScissor(left, layout.top(), right, layout.bottom());
        for (var card : cards) {
            int y = layout.top() + card.y() - scroll;
            if (y >= layout.bottom()) break;
            if (y + card.height() <= layout.top()) continue;
            UiKit.panel(
                    g,
                    left,
                    y,
                    right - left,
                    card.height(),
                    UiKit.PANEL,
                    card.blocked() ? UiKit.RED : UiKit.EDGE);
            y += 6;
            for (var text : card.lines()) {
                g.text(font, text.line(), left + 9, y, text.color(), false);
                y += lineHeight();
            }
        }
        g.disableScissor();
        if (layout.maxScroll() == 0) return;
        var bar =
                new StockScrollbar(
                        layout.top(),
                        layout.bottom(),
                        scroll,
                        layout.maxScroll(),
                        layout.viewport());
        g.fill(right + 4, bar.top(), right + 7, bar.bottom(), UiKit.EDGE);
        g.fill(
                right + 3,
                bar.thumbTop(),
                right + 7,
                bar.thumbTop() + bar.thumbHeight(),
                UiKit.JADE);
    }

    private void metric(
            GuiGraphicsExtractor g,
            int left,
            int right,
            int y,
            String label,
            String value,
            int color) {
        int x = right - font.width(value);
        UiKit.label(g, font, label, left, y, x - 3 - left, UiKit.MUTED);
        g.text(font, value, x, y, color, false);
    }
}
