package cn.contribution.command;

import cn.contribution.reward.EventCheckinService.Event;
import cn.contribution.runtime.ContributionRuntime;

import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.suggestion.Suggestion;

import net.minecraft.SharedConstants;
import net.minecraft.commands.CommandSource;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.network.chat.ClickEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.server.Bootstrap;
import net.minecraft.server.permissions.PermissionSet;
import net.minecraft.world.phys.Vec2;
import net.minecraft.world.phys.Vec3;

import java.sql.SQLException;
import java.time.LocalDate;
import java.util.List;
import java.util.concurrent.CompletionException;

/** Run against the real Brigadier nodes without a server, world, or database. */
public final class RewardCommandChecks {
    private RewardCommandChecks() {}

    public static void run() throws Exception {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
        var user = source(PermissionSet.NO_PERMISSIONS);
        var admin = source(PermissionSet.ALL_PERMISSIONS);
        var commands = new RewardCommands();
        var dispatcher = new CommandDispatcher<CommandSourceStack>();
        var checkin = commands.build().build();
        dispatcher.register(Commands.literal("contribution").then(checkin));
        String base = "contribution checkin ";
        String create = base + "event create tea \"端午 礼包\" ";
        String dates = "2028-02-29 2028-03-06 ";
        String item = create + dates + "0 minecraft:diamond ";
        String extension =
                base + "event create-extension tea \"端午\" " + dates + "example:gift/tea \"{}\"";
        for (String command : List.of("contribution checkin", base + "events", base + "claim tea"))
            check(accepted(dispatcher, user, command), "Player command rejected: " + command);
        for (String command :
                List.of(
                        create + dates + "10",
                        item + "1",
                        item + "2304",
                        create + dates + "1 diamond 2",
                        extension)) {
            check(accepted(dispatcher, admin, command), "Admin command rejected: " + command);
            check(!accepted(dispatcher, user, command), "Creation permission bypass: " + command);
        }
        for (String command :
                List.of(
                        item + "0",
                        item + "2305",
                        create + dates + "-1",
                        create + dates + "0 minecraft:diamond[foo] 1"))
            check(!accepted(dispatcher, admin, command), "Invalid command accepted: " + command);
        check(
                dispatcher.execute("contribution checkin", admin) == 0,
                "Console read a player status");
        check(dispatcher.execute(base + "claim tea", admin) == 0, "Console claimed a reward");

        check(
                suggestions(dispatcher, admin, create + "2028-02-29 ")
                        .containsAll(List.of("2028-02-29", "2028-03-06")),
                "End hints must use the start date");
        check(
                suggestions(dispatcher, admin, create + "9999-12-31 ")
                        .equals(List.of("9999-12-31")),
                "End hints outside SQL DATE");
        check(
                suggestions(dispatcher, admin, create + dates + "0 dia")
                        .contains("minecraft:diamond"),
                "Missing namespaced item hint");
        check(suggestions(dispatcher, admin, item).contains("64"), "Missing quantity hint");
        check(
                suggestions(dispatcher, admin, create + dates).contains("0"),
                "Missing item-only amount hint");
        String claim = base + "claim ";
        check(
                suggestions(dispatcher, user, claim).isEmpty(),
                "New command tree inherited event IDs");
        LocalDate today = LocalDate.now(ContributionRuntime.displayZone());
        commands.remember(reward("soon", today.plusDays(1), today.plusDays(2), 1, null));
        commands.remember(reward("past", today.minusDays(1), today.minusDays(1), 1, null));
        commands.remember(reward("bad id", today, today, 1, null));
        commands.remember(reward("tea", today, today, 1, null));
        check(
                suggestions(dispatcher, user, claim).equals(List.of("tea")),
                "Invalid or inactive ID hinted");
        for (int i = 0; i < 55; i++) commands.remember(reward("tea_" + i, today, today, 1, null));
        check(suggestions(dispatcher, user, claim).size() == 50, "Unbounded event hints");
        check(suggestions(dispatcher, user, claim + "tea_54").isEmpty(), "Exact hint was repeated");
        check(
                suggestions(dispatcher, user, claim + "tea_5").contains("tea_54"),
                "Latest ID not hinted");
        validation(today);
        messages(today);
    }

    private static void validation(LocalDate day) {
        check(
                LocalDate.of(2028, 2, 29).equals(RewardCommands.date("2028-02-29")),
                "Valid leap day");
        for (String invalid :
                List.of("2027-02-29", "2026-13-01", "0999-01-01", "2026-4-1", "+10000-01-01"))
            check(RewardCommands.date(invalid) == null, "Accepted invalid date: " + invalid);
        check(
                RewardCommands.validationError(reward("tea-42_a", day, day, 0, "minecraft:diamond"))
                        == null,
                "Valid item-only reward");
        check(
                RewardCommands.validationError(reward("a".repeat(64), day, day, 1, null)) == null,
                "Valid contribution-only reward");
        for (Event event :
                List.of(
                        reward("Bad", day, day, 1, null),
                        reward("a".repeat(65), day, day, 1, null),
                        reward("tea", null, day, 1, null),
                        reward("tea", day, null, 1, null),
                        reward("tea", day, day.minusDays(1), 1, null),
                        reward("tea", day, day, 0, null),
                        reward("tea", day, day, 0, "minecraft:air"),
                        reward("tea", day, day, 1, "minecraft:no_such_item"),
                        new Event("tea", "  ", day, day, 1, null, 0, null, null),
                        new Event("tea", "茶".repeat(65), day, day, 1, null, 0, null, null),
                        new Event("tea", "茶", day, day, 0, null, 0, "example:missing", "{}")))
            check(
                    RewardCommands.validationError(event) != null,
                    "Invalid reward accepted: " + event);
        check(
                RewardCommands.duplicate(
                        new CompletionException(new SQLException("", "23000", 1062))),
                "Wrapped MySQL duplicate");
        check(RewardCommands.duplicate(new SQLException("", "23505")), "H2 duplicate");
        check(
                !RewardCommands.duplicate(new SQLException("", "08001")),
                "Connection failure mislabeled");
    }

    private static void messages(LocalDate today) {
        Event event = reward("tea", today, today, 10, "minecraft:diamond");
        Component line = RewardCommands.describe(event, today, true);
        check(
                line.getString().contains("minecraft:diamond ×2")
                        && line.getString().contains("+10"),
                "Reward details lost");
        check(
                line.getSiblings().getLast().getStyle().getClickEvent()
                                instanceof ClickEvent.RunCommand click
                        && click.command().equals("/contribution checkin claim tea"),
                "Bad claim action");
        for (Component disabled :
                List.of(
                        RewardCommands.describe(event, today.minusDays(1), true),
                        RewardCommands.describe(event, today.plusDays(1), true),
                        RewardCommands.describe(event, today, false),
                        RewardCommands.describe(
                                reward("tea 1", today, today, 1, null), today, true)))
            check(
                    disabled.getSiblings().stream()
                            .noneMatch(c -> c.getStyle().getClickEvent() != null),
                    "Claim action outside its scope");
        String message =
                RewardCommands.describe(
                                new Event(
                                        "tea",
                                        "茶",
                                        today,
                                        today,
                                        0,
                                        null,
                                        0,
                                        "example:tea",
                                        "hidden"),
                                today,
                                true)
                        .getString();
        check(
                message.contains("example:tea")
                        && !message.contains("hidden")
                        && !message.contains("贡献值"),
                "Extension reward leaks data or advertises zero contribution");
    }

    private static Event reward(
            String id, LocalDate start, LocalDate end, int amount, String item) {
        return new Event(id, "茶", start, end, amount, item, item == null ? 0 : 2, null, null);
    }

    private static CommandSourceStack source(PermissionSet permissions) {
        return new CommandSourceStack(
                CommandSource.NULL,
                Vec3.ZERO,
                Vec2.ZERO,
                null,
                permissions,
                Component.literal("test"),
                null);
    }

    private static boolean accepted(
            CommandDispatcher<CommandSourceStack> dispatcher,
            CommandSourceStack source,
            String input) {
        var parsed = dispatcher.parse(input, source);
        return !parsed.getReader().canRead() && parsed.getContext().getCommand() != null;
    }

    private static List<String> suggestions(
            CommandDispatcher<CommandSourceStack> dispatcher,
            CommandSourceStack source,
            String input) {
        return dispatcher
                .getCompletionSuggestions(dispatcher.parse(input, source))
                .join()
                .getList()
                .stream()
                .map(Suggestion::getText)
                .toList();
    }

    private static void check(boolean condition, String label) {
        if (!condition) throw new AssertionError(label);
    }
}
