package cn.contribution.client;

import cn.contribution.ui.DialogStyle;

import com.mojang.blaze3d.platform.InputConstants;

import net.minecraft.client.input.KeyEvent;
import net.minecraft.network.chat.ClickEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.server.dialog.ActionButton;
import net.minecraft.server.dialog.CommonDialogData;
import net.minecraft.server.dialog.DialogAction;
import net.minecraft.server.dialog.MultiActionDialog;
import net.minecraft.server.dialog.action.StaticAction;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

public final class PageLayoutChecks {
    private PageLayoutChecks() {}

    public static void run() {
        for (int w :
                new int[] {320, 348, 381, 382, 393, 394, 400, 505, 506, 569, 570, 640, 854, 1920}) {
            for (int h : new int[] {240, 247, 338, 480, 1080}) {
                check(w, h, true, false);
                check(w, h, false, false);
                check(w, h, false, true);
            }
        }
        checkPager();
        for (String label : List.of("刷新", "刷新大厅", "刷新报价", "刷新记录", "确认删除", "确认扣 5 点")) {
            var button = new ActionButton(DialogStyle.action(label), Optional.empty());
            if (DialogStyle.role(button)
                    != (label.startsWith("刷新")
                            ? DialogStyle.Role.REFRESH
                            : DialogStyle.Role.PRIMARY))
                throw new AssertionError("Unstable action type " + label);
        }
        var renamed =
                new ActionButton(
                        DialogStyle.role(
                                DialogStyle.action("Older entries"), DialogStyle.Role.PREVIOUS),
                        Optional.empty());
        var record =
                new ActionButton(
                        DialogStyle.role(DialogStyle.action("没有悬浮提示"), DialogStyle.Role.RECORD),
                        Optional.empty());
        var typed =
                DialogStyle.page(
                        "facility", "记录", List.of(), List.of(), List.of(record, renamed), null, 2);
        if (DialogStyle.layout(typed) != DialogStyle.Layout.LIST
                || DialogStyle.role(typed.actions().getLast()) != DialogStyle.Role.PREVIOUS
                || !typed.actions().getLast().button().label().getString().equals("Older entries"))
            throw new AssertionError("semantic layout without translated strings");
        if (!AccountLayout.grouped("2147483647").equals("2,147,483,647"))
            throw new AssertionError("large amount");
        var amounts = List.of(List.of("B", "2"), List.of("C", "100"), List.of("A", "10"));
        if (!AccountLayout.sorted("admin", amounts, 1, true).equals(List.of(1, 2, 0))
                || !AccountLayout.sorted("admin", amounts, 0, false).equals(List.of(2, 0, 1)))
            throw new AssertionError("row commands must follow the sorted original index");
        for (String key : DialogStyle.iconKeys()) {
            var page = DialogStyle.page(key, "测试", List.of(), List.of(), List.of(), null, 1);
            if (!ServerPageScreen.supports(page)) throw new AssertionError(key);
            for (var title :
                    List.of(
                            Component.literal("服务器社区"),
                            Component.translatable("other.community"),
                            DialogStyle.header("unknown", "不支持"))) {
                var data =
                        new CommonDialogData(
                                title,
                                Optional.empty(),
                                true,
                                false,
                                DialogAction.CLOSE,
                                List.of(),
                                List.of());
                if (ServerPageScreen.supports(
                        new MultiActionDialog(data, page.actions(), page.exitAction(), 1)))
                    throw new AssertionError("unrelated dialog intercepted");
            }
        }
    }

    private static ActionButton pageButton(String name, String command) {
        return new ActionButton(
                DialogStyle.action(name),
                Optional.of(new StaticAction(new ClickEvent.RunCommand(command))));
    }

    private static void checkPager() {
        var previous = pageButton("上一页", "/mail inbox 1");
        var next = pageButton("下一页", "/mail inbox 3");
        var calls = new ArrayList<ActionButton>();
        var layout = PageLayout.measure(320, 240, false, true);
        var up = new KeyEvent(InputConstants.KEY_PAGEUP, 0, 0);
        var down = new KeyEvent(InputConstants.KEY_PAGEDOWN, 0, 0);
        if (ServerPageScreen.Pager.create(layout, null, null, calls::add) != null)
            throw new AssertionError("pager on a single page");
        for (int edges = 1; edges <= 3; edges++) {
            boolean hasPrevious = (edges & 1) != 0, hasNext = (edges & 2) != 0;
            var pager =
                    ServerPageScreen.Pager.create(
                            layout,
                            hasPrevious ? previous : null,
                            hasNext ? next : null,
                            calls::add);
            if (pager.previous().active != hasPrevious
                    || pager.next().active != hasNext
                    || pager.previous().getX() != layout.previousX()
                    || pager.next().getX() != layout.nextX()
                    || pager.previous().getY() != layout.footerY()
                    || pager.next().getY() != layout.footerY()
                    || pager.previous().getWidth() != 52
                    || pager.next().getWidth() != 52)
                throw new AssertionError("unstable pager at boundary " + edges);
            calls.clear();
            if (!pager.keyPressed(up)
                    || !pager.keyPressed(down)
                    || pager.keyPressed(new KeyEvent(InputConstants.KEY_PAGEDOWN, 0, 1))
                    || pager.keyPressed(new KeyEvent(InputConstants.KEY_RETURN, 0, 0))
                    || !calls.equals(
                            hasPrevious && hasNext
                                    ? List.of(previous, next)
                                    : List.of(hasPrevious ? previous : next)))
                throw new AssertionError("page key triggered the wrong action " + edges);
        }
        var empty = new ActionButton(DialogStyle.action("下一页"), Optional.empty());
        var last = ServerPageScreen.Pager.create(layout, previous, empty, calls::add);
        calls.clear();
        last.next().onPress(down);
        if (last.next().active || !calls.isEmpty())
            throw new AssertionError("empty page link must never close or submit the dialog");
    }

    private static void check(int w, int h, boolean directory, boolean actions) {
        var p = PageLayout.measure(w, h, directory, actions);
        var base = PageLayout.measure(w, h, false, false);
        if (p.left() < 0
                || p.right() > w
                || p.backX() != base.backX()
                || p.infoX() != base.infoX()
                || p.infoX() - p.left() - 32 - PageLayout.GAP < 100
                || p.infoX() + PageLayout.INFO_WIDTH + 4 > p.backX()
                || p.headerRight() != w - 8
                || p.backX() + p.backWidth() + 4 > p.headerRight() - 34
                || p.nextX() != base.nextX()
                || p.previousX() != base.previousX()
                || p.nextX() + PageLayout.PAGE_WIDTH != p.right()
                || p.previousX() + PageLayout.PAGE_WIDTH + 4 != p.nextX()
                || p.submitWidth() < 136
                || p.left() + PageLayout.PAGE_WIDTH + PageLayout.GAP > p.submitX()
                || p.submitX() + p.submitWidth() + PageLayout.GAP > p.previousX()
                || PageLayout.inner(p.main()) < DialogStyle.WIDTH
                || p.footerY() + PageLayout.FOOTER_HEIGHT != h - 9
                || p.footerY() < PageLayout.TOP + p.viewport() + 2 * PageLayout.PAD + PageLayout.GAP
                || p.viewport() < 130
                || (p.rail() > 0) != (w >= 506 && actions)
                || p.rail() > 0
                        && (PageLayout.inner(p.rail()) < DialogStyle.HALF
                                || p.railX() < p.left() + p.main() + PageLayout.GAP)
                || directory
                        && (PageLayout.inner(p.main()) - (p.columns() - 1) * PageLayout.GAP)
                                        / p.columns()
                                < 165) throw new AssertionError(w + " x " + h + " " + p);
    }
}
