package cn.contribution.command;

import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.suggestion.SuggestionsBuilder;

import net.minecraft.SharedConstants;
import net.minecraft.commands.CommandBuildContext;
import net.minecraft.commands.CommandSource;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.data.registries.VanillaRegistries;
import net.minecraft.network.chat.ClickEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.server.Bootstrap;
import net.minecraft.server.permissions.LevelBasedPermissionSet;
import net.minecraft.server.permissions.PermissionSet;
import net.minecraft.world.flag.FeatureFlags;
import net.minecraft.world.phys.Vec2;
import net.minecraft.world.phys.Vec3;

import java.time.LocalDate;
import java.util.List;
import java.util.Set;
import java.util.UUID;

/**
 * Check the actual integrated server tree, including aliases and components delivered to vanilla
 * chat.
 */
public final class CommandChecks {
    private final CommandDispatcher<CommandSourceStack> dispatcher = new CommandDispatcher<>();
    private final CommandSourceStack user = source(PermissionSet.NO_PERMISSIONS);
    private final CommandSourceStack operator = source(LevelBasedPermissionSet.GAMEMASTER);
    private final CommandSourceStack admin = source(LevelBasedPermissionSet.ADMIN);

    public static void main(String[] args) throws Exception {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
        var lookup =
                VanillaRegistries.createReloadableLookup(VanillaRegistries.createWorldLookup());
        var checks = new CommandChecks();
        ContributionCommands.register(
                checks.dispatcher, CommandBuildContext.simple(lookup, FeatureFlags.DEFAULT_FLAGS));
        checks.prefixes(CommandBuildContext.simple(lookup, FeatureFlags.DEFAULT_FLAGS));
        checks.permissions();
        checks.guides();
        checks.hints();
        checks.chat();
        StockCommandChecks.run();
        ShopCommandChecks.run();
        RewardCommandChecks.run();
        System.out.println(
                "COMMANDS_PASS: permissions, legacy routes, confirmation, chat actions, completion,"
                        + " stock, shop, rewards");
    }

    private static CommandSourceStack source(PermissionSet permission) {
        return new CommandSourceStack(
                CommandSource.NULL,
                Vec3.ZERO,
                Vec2.ZERO,
                null,
                permission,
                Component.literal("test"),
                null);
    }

    private boolean parses(String text, CommandSourceStack source) {
        var result = dispatcher.parse(text, source);
        return !result.getReader().canRead() && result.getContext().getCommand() != null;
    }

    private void prefixes(CommandBuildContext registry) throws Exception {
        var root = dispatcher.getRoot();
        var main = root.getChild("contribution");
        var shortForm = root.getChild("ct");
        check(
                shortForm.getRedirect() == main && shortForm.getCommand() == main.getCommand(),
                "short entry opens the same home page");
        for (var module : root.getChildren()) {
            if (module == main || module == shortForm) continue;
            var alias = main.getChild(module.getName());
            check(
                    alias != null
                            && alias.getRedirect() == module
                            && alias.getCommand() == module.getCommand()
                            && alias.getRequirement() == module.getRequirement(),
                    "module entry " + module.getName());
        }
        for (String path :
                List.of(
                        "stock",
                        "stock portfolio",
                        "shop auction",
                        "facility view 1",
                        "task list",
                        "mail",
                        "shop admin pending 2",
                        "honor list 2")) {
            var direct = dispatcher.parse(path, admin).getContext().getCommand();
            check(direct != null, "existing route " + path);
            for (String prefix : List.of("ct ", "contribution ")) {
                var result = dispatcher.parse(prefix + path, admin);
                check(
                        !result.getReader().canRead()
                                && result.getContext().getLastChild().getCommand() == direct,
                        "redirect lost action " + prefix + path);
            }
        }
        for (String path :
                List.of(
                        "ct admin account list",
                        "ct shop admin pending",
                        "contribution shop admin pending",
                        "ct raid",
                        "contribution raid")) {
            var denied = dispatcher.parse(path, user);
            check(
                    denied.getReader().canRead()
                            || denied.getContext().getLastChild().getCommand() == null,
                    "bypassed access via " + path);
        }
        var suggestions =
                dispatcher.getCompletionSuggestions(dispatcher.parse("ct facility vi", user)).get();
        check(
                suggestions.getList().stream().anyMatch(s -> "view".equals(s.getText())),
                "module Tab completion");
        var other = new CommandDispatcher<CommandSourceStack>();
        var taken = other.register(net.minecraft.commands.Commands.literal("ct").executes(c -> 77));
        other.register(
                net.minecraft.commands.Commands.literal("shop")
                        .then(
                                net.minecraft.commands.Commands.literal("external")
                                        .executes(c -> 33)));
        ContributionCommands.register(other, registry);
        check(
                other.execute("ct", user) == 77
                        && taken.getRedirect() == null
                        && other.execute("shop external", user) == 33
                        && other.parse("contribution shop external", user).getReader().canRead(),
                "foreign roots must not enter the namespace");
    }

    private void permissions() {
        String id = "00000000-0000-4000-9000-000000000015";
        String migrate = "migrate " + id + " " + UUID.randomUUID();
        String event = "create tea \"节日 茶会\" 2028-02-29 2028-03-06 0 minecraft:diamond 2";
        String extension =
                "create-extension tea \"节日 茶会\" 2028-02-29 2028-03-06 example:gift/tea \"{}\"";
        String balance = "add Steve 5 \"活动 奖励\" false";
        for (String text :
                List.of(
                        "contribution admin",
                        "contribution admin economy",
                        "contribution admin economy balances 2",
                        "shop admin resolve " + id + " 0",
                        "shop admin pending",
                        "shop admin pending 2",
                        "shop admin receipt " + id,
                        "contribution admin account list",
                        "contribution admin account list " + id,
                        "contribution admin account bots",
                        "contribution admin account bots clean confirm",
                        "contribution bot_check",
                        "contribution accounts",
                        "contribution accounts-next " + id,
                        "contribution account " + migrate + " confirm",
                        "contribution admin account " + migrate + " confirm",
                        "contribution admin account create " + id + " Steve",
                        "contribution admin balance " + balance,
                        "contribution " + balance,
                        "contribution admin balance remove Steve 3 event true",
                        "contribution admin balance retry " + id + " Steve -5 event true",
                        "contribution retry " + id + " Steve -5 event true",
                        "contribution query Steve",
                        "contribution stats Steve",
                        "contribution admin event " + event,
                        "contribution admin event " + extension,
                        "contribution checkin event " + event,
                        "contribution admin server telemetry export",
                        "contribution admin server diagnose",
                        "contribution diagnose",
                        "contribution telemetry",
                        "shop admin unlist 1",
                        "shop admin modify 1 - - 35",
                        "shop admin put item minecraft:apple Test 1 10",
                        "shop take_off 1",
                        "shop put_on hand_item Test 1 10")) {
            check(parses(text, admin), "Missing management command " + text);
            check(!parses(text, user) && !parses(text, operator), "Unprotected command " + text);
        }
        for (String text :
                List.of(
                        "contribution admin account bots clean",
                        "contribution admin account " + migrate,
                        "contribution account " + migrate,
                        "contribution admin balance add Steve 0 event true",
                        "contribution admin balance add Steve 1 event")) {
            check(!parses(text, admin), "Unsafe partial command " + text);
        }
        for (String text :
                List.of(
                        "contribution history type=SHOP_BUY",
                        "contribution history-search self type=SHOP_BUY",
                        "contribution history-next " + id,
                        "contribution history-search-next " + id + " self type=SHOP_BUY",
                        "contribution checkin events",
                        "contribution activity",
                        "contribution ui activity",
                        "contribution ui activity_raw",
                        "contribution ui tasks",
                        "contribution ui honors",
                        "honor list 2",
                        "shop auction mine",
                        "shop auction bid 123 103",
                        "shop auction confirm " + id,
                        "shop lottery preview",
                        "shop lottery confirm " + id,
                        "contribution ui_vanilla",
                        "stock ui_vanilla",
                        "shop ui_vanilla")) {
            check(parses(text, user), text);
        }
        check(ContributionCommands.uuid(id).toString().equals(id), "UUID");
        try {
            ContributionCommands.uuid("0-0-4-8-15");
            throw new AssertionError("abbreviated UUID accepted");
        } catch (IllegalArgumentException expected) {
        }
    }

    private void guides() {
        Set<String> views =
                Set.of(
                        "/contribution",
                        "/contribution query",
                        "/contribution leaderboard",
                        "/contribution activity",
                        "/task",
                        "/contribution stats",
                        "/contribution history",
                        "/contribution checkin",
                        "/contribution checkin events",
                        "/contribution ui_vanilla",
                        "/stock",
                        "/stock portfolio",
                        "/stock sectors",
                        "/stock ui_vanilla",
                        "/shop",
                        "/shop showcase",
                        "/profile",
                        "/mail",
                        "/event",
                        "/weekly",
                        "/monthly",
                        "/chronicle timeline",
                        "/contribution admin economy",
                        "/stock record detail",
                        "/stock compare",
                        "/stock events",
                        "/contribution hub",
                        "/facility",
                        "/landmark",
                        "/chronicle",
                        "/task challenge",
                        "/contribution ui community",
                        "/stock news",
                        "/stock watch",
                        "/stock contest",
                        "/shop auction",
                        "/shop lottery",
                        "/honor",
                        "/shop ui_vanilla",
                        "/shop admin",
                        "/shop admin create",
                        "/shop admin pending",
                        "/contribution history *",
                        "/contribution admin account list",
                        "/contribution admin account bots",
                        "/contribution admin server telemetry");
        for (var page : CommandGuide.Page.values()) {
            for (boolean privileged : List.of(false, true)) {
                var source = privileged ? admin : user;
                var rows = CommandGuide.entries(page, privileged);
                boolean allowed = privileged || !page.restricted();
                check(
                        rows.isEmpty() != allowed
                                && parses(page.path.substring(1), source) == allowed,
                        page.path);
                for (var row : rows)
                    for (var entry : row) {
                        var click = entry.render(false).getStyle().getClickEvent();
                        String path = entry.input();
                        check(
                                entry.render(true).getString().contains(path.stripTrailing()),
                                "console " + path);
                        if (entry.draft()) {
                            check(click instanceof ClickEvent.SuggestCommand, "draft " + path);
                            check(
                                    !dispatcher
                                            .parse(path.stripTrailing().substring(1), source)
                                            .getReader()
                                            .canRead(),
                                    "unknown template " + path);
                        } else {
                            check(
                                    click instanceof ClickEvent.RunCommand
                                            && parses(path.substring(1), source),
                                    "link " + path);
                            check(
                                    views.contains(path)
                                            || java.util.Arrays.stream(CommandGuide.Page.values())
                                                    .anyMatch(p -> p.path.equals(path)),
                                    "unsafe link " + path);
                        }
                    }
            }
        }
    }

    private void chat() {
        UUID id = UUID.randomUUID();
        var account = new cn.contribution.account.AccountRecord(id, "Steve", 10, 20);
        var line = ContributionCommands.accountLine(account, false);
        var event = line.getSiblings().getLast().getStyle().getClickEvent();
        check(
                event instanceof ClickEvent.RunCommand run
                        && run.command().equals("/contribution history " + id),
                "account link must use durable identity");
        var transaction =
                new cn.contribution.account.TransactionRecord(
                        id, "Steve", -5, 10, "ADMIN", "demo", java.time.Instant.EPOCH);
        var row = ContributionCommands.historyLine(transaction, java.time.ZoneOffset.UTC, false);
        check(
                row.getStyle().getClickEvent() instanceof ClickEvent.CopyToClipboard copy
                        && copy.value().equals(id.toString()),
                "copy transaction");
        String console =
                ContributionCommands.historyLine(transaction, java.time.ZoneOffset.UTC, true)
                        .getString();
        check(
                console.contains(id.toString())
                        && console.contains("ADMIN")
                        && console.contains("-5"),
                "console audit");
    }

    private void hints() {
        var today = LocalDate.of(2026, 1, 3);
        var keys = new SuggestionsBuilder("", 0);
        CommandHints.filters(keys, "source=abc type=EXTERNAL ", today);
        var items = keys.build().getList().stream().map(s -> s.getText()).toList();
        check(
                items.containsAll(List.of("from=2025-12-28", "to=2026-01-03", "server="))
                        && !items.contains("source=")
                        && !items.contains("type="),
                "filters " + items);
        var types = new SuggestionsBuilder("type=sho", 0);
        CommandHints.filters(types, "", today);
        check(
                types.build().getList().stream().anyMatch(s -> s.getText().equals("type=SHOP_BUY")),
                "typed filter");
    }

    private static void check(boolean valid, String message) {
        if (!valid) throw new AssertionError(message);
    }
}
