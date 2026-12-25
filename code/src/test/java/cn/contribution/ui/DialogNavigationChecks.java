package cn.contribution.ui;

import net.minecraft.server.dialog.*;

import java.util.*;
import java.util.concurrent.TimeUnit;

final class DialogNavigationChecks {
    private static void check(boolean passed, String name) {
        if (!passed) throw new AssertionError(name);
    }

    private static MultiActionDialog sample(String key, String origin, String target) {
        return DialogLinks.origin(
                origin,
                DialogStyle.page(
                        key,
                        "测试",
                        List.of(DialogStyle.line("标题", DialogStyle.GOLD), DialogStyle.body("说明")),
                        List.of(),
                        List.of(
                                CommunityDialogs.link("打开", target),
                                CommunityDialogs.link("返回", "contribution ui home")),
                        CommunityDialogs.link("首页", "contribution ui home"),
                        2));
    }

    private static String token(ActionButton button) {
        String command = DialogStyle.command(button);
        check(
                command.matches("contribution ui visit [a-f0-9-]{36}"),
                "wire carries only a generated visit ticket");
        return command.substring("contribution ui visit ".length());
    }

    static void run() {
        for (boolean admin : new boolean[] {false, true}) {
            var home = ContributionDialogs.homeActions(admin);
            check(home.size() == (admin ? 12 : 11), "home size");
            Set<String> unique = new HashSet<>();
            for (var action : home) {
                check(DialogStyle.iconKey(action.label()) != null, "home icon " + action.label());
                check(unique.add(action.command()), "duplicate home entry");
            }
            check(
                    unique.containsAll(
                            List.of(
                                    "contribution ui shop",
                                    "contribution ui stock",
                                    "contribution ui community")),
                    "system links");
            check(unique.contains("contribution ui admin") == admin, "admin visibility");
        }
        var directory = CommunityDialogs.directory();
        var nativePage = (MultiActionDialog) DialogStyle.nativeView(directory);
        check(
                !cn.contribution.client.ServerPageScreen.supports(nativePage)
                        && nativePage
                                .common()
                                .title()
                                .getString()
                                .equals(directory.common().title().getString())
                        && nativePage.actions().equals(directory.actions())
                        && nativePage.exitAction().equals(directory.exitAction()),
                "explicit vanilla route preserves title and commands");
        check(
                directory.actions().size() == 10
                        && directory.actions().stream()
                                .allMatch(b -> b.button().tooltip().isPresent()),
                "community hints");
        check(
                DialogStyle.command(directory.exitAction().orElseThrow())
                        .equals("contribution ui home"),
                "community parent");
        check(
                DialogStyle.tone("确认删除") == DialogStyle.RED
                        && DialogStyle.tone("确认购买") == DialogStyle.GOLD
                        && DialogStyle.tone("免费试穿") == DialogStyle.JADE,
                "action roles");
        check(
                DialogStyle.cut("试😀服", 2).equals("试…")
                        && DialogStyle.cut("试😀服", 3).equals("试😀服"),
                "safe ellipsis");
        check(
                DialogStyle.page("mail", "无记录", List.of(), List.of(), List.of(), null, 1)
                                .actions()
                                .size()
                        == 1,
                "empty dialog controls");

        for (String s :
                List.of(
                        "op Steve",
                        "event admin new",
                        "stock buy 1 20",
                        "mail prepare 1 hi",
                        "mail confirm hi",
                        "mail view 1\n",
                        "task claim 3",
                        "weekly view 1 extra",
                        "facility ticket -1",
                        "contribution ui visit 1",
                        "profile album Steve *"))
            check(!DialogLinks.readable(s), "unsafe page " + s);
        for (String s :
                List.of(
                        "event view 1",
                        "facility ticket 4",
                        "stock album Player 2",
                        "weekly highlights 0",
                        "profile album Steve medals 2",
                        "mail view 8 notices 2",
                        "chronicle tickets Steve"))
            check(DialogLinks.readable(s), "missing destination " + s);
        UUID id = UUID.randomUUID(), other = UUID.randomUUID();
        long now = System.nanoTime();
        var source = sample("mail", "mail view 8 notices 2", "event view 1");
        check(
                source.actions().size() == 1 && source.common().body().size() == 1,
                "duplicate exit and body compaction");
        var sent = (MultiActionDialog) DialogLinks.prepare(id, source, now);
        String first = token(sent.actions().getFirst());
        check(
                DialogLinks.select(other, first, now) == null
                        && DialogLinks.select(id, "fake", now) == null,
                "foreign and forged link");
        check(
                "event view 1".equals(DialogLinks.select(id, first, now))
                        && DialogLinks.select(id, first, now) == null,
                "one-time link");
        var event = sample("event", "event view 1", "facility view 4");
        var next = (MultiActionDialog) DialogLinks.prepare(id, event, now);
        check(
                "mail view 8 notices 2"
                        .equals(DialogStyle.command(next.exitAction().orElseThrow())),
                "exact mailbox folder and page");
        check(
                "facility view 4"
                        .equals(DialogLinks.select(id, token(next.actions().getFirst()), now)),
                "forward to facility");
        var facility =
                (MultiActionDialog)
                        DialogLinks.prepare(
                                id, sample("facility", "facility view 4", "facility view 4"), now);
        check(
                "event view 1"
                        .equals(
                                DialogLinks.select(
                                        id, token(facility.exitAction().orElseThrow()), now)),
                "return to event");
        var back = (MultiActionDialog) DialogLinks.prepare(id, event, now);
        check(
                DialogStyle.command(back.exitAction().orElseThrow())
                        .equals("mail view 8 notices 2"),
                "preserved nested return");
        String stale = token(back.actions().getFirst());
        check(
                DialogLinks.select(id, stale, now + TimeUnit.MINUTES.toNanos(10)) == null,
                "expired route");
        var fresh = (MultiActionDialog) DialogLinks.prepare(id, source, now);
        DialogLinks.forget(id);
        check(
                DialogLinks.select(id, token(fresh.actions().getFirst()), now) == null,
                "offline invalidation");
        var lot =
                (MultiActionDialog)
                        DialogLinks.prepare(
                                id, sample("auction", "shop auction", "shop preview 12"), now);
        check(
                "shop preview 12"
                        .equals(DialogLinks.select(id, token(lot.actions().getFirst()), now)),
                "auction preview");
        var preview =
                (MultiActionDialog)
                        DialogLinks.prepare(
                                id, sample("skin", "shop preview 12", "shop buy 12 1"), now);
        check(
                DialogStyle.command(preview.exitAction().orElseThrow()).equals("shop auction")
                        && DialogStyle.command(preview.actions().getFirst())
                                .equals("shop buy 12 1"),
                "fresh auction page, purchase is never a return target");
        System.out.println(
                "NAVIGATION_PASS: icons, homes, compact paragraphs, exact and nested return, player"
                        + " binding, expiry");
    }
}
