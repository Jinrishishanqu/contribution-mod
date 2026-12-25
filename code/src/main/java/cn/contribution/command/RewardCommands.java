package cn.contribution.command;

import cn.contribution.reward.DeliveryService;
import cn.contribution.reward.EventCheckinService.Event;
import cn.contribution.reward.EventRewardRegistry;
import cn.contribution.runtime.ContributionRuntime;

import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.builder.ArgumentBuilder;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import com.mojang.brigadier.context.CommandContext;
import com.mojang.brigadier.suggestion.SuggestionProvider;

import net.minecraft.ChatFormatting;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.commands.SharedSuggestionProvider;
import net.minecraft.commands.arguments.IdentifierArgument;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.ClickEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.world.item.Items;

import java.sql.SQLException;
import java.time.LocalDate;
import java.time.format.DateTimeParseException;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.TreeSet;
import java.util.regex.Pattern;

public final class RewardCommands {
    private static final Pattern ID = Pattern.compile("[a-z0-9_-]{1,64}");
    private static final String ID_HELP = "活动 ID 应为 1 至 64 个小写字母、数字、下划线或短横线";
    private static final String EVENTS = "/contribution checkin events";
    private static final String RETRY = "操作过快，请稍后重试";
    private static final String OFFLINE = "签到服务尚未启动，请稍后重试";
    private static final List<String> ITEM_EXAMPLES =
            List.of(
                    "minecraft:diamond",
                    "minecraft:golden_apple",
                    "minecraft:firework_rocket",
                    "minecraft:emerald");

    // One cache per command tree. Only the server thread updates it, after a successful
    // list/create.
    private final LinkedHashMap<String, Window> windows = new LinkedHashMap<>();

    private record Window(LocalDate start, LocalDate end) {
        boolean open(LocalDate day) {
            return !day.isBefore(start) && !day.isAfter(end);
        }
    }

    private enum Reward {
        CONTRIBUTION,
        ITEM,
        EXTENSION
    }

    RewardCommands() {}

    public static LiteralArgumentBuilder<CommandSourceStack> checkinCommand() {
        return new RewardCommands().build();
    }

    LiteralArgumentBuilder<CommandSourceStack> build() {
        var amount =
                Commands.argument("contribution", IntegerArgumentType.integer(0))
                        .suggests(CommandHints.choices("0", "10", "25", "100"))
                        .executes(context -> create(context, Reward.CONTRIBUTION))
                        .then(
                                Commands.argument("item", IdentifierArgument.id())
                                        .suggests(items())
                                        .then(
                                                Commands.argument(
                                                                "count",
                                                                IntegerArgumentType.integer(
                                                                        1, 2304))
                                                        .suggests(
                                                                CommandHints.choices(
                                                                        "1", "16", "64"))
                                                        .executes(
                                                                context ->
                                                                        create(
                                                                                context,
                                                                                Reward.ITEM))));
        var extension =
                Commands.argument("provider", IdentifierArgument.id())
                        .then(
                                Commands.argument("data", StringArgumentType.string())
                                        .executes(context -> create(context, Reward.EXTENSION)));
        return Commands.literal("checkin")
                .executes(RewardCommands::status)
                .then(Commands.literal("events").executes(this::events))
                .then(
                        Commands.literal("claim")
                                .then(
                                        Commands.argument("eventId", StringArgumentType.word())
                                                .suggests(
                                                        (context, builder) -> {
                                                            LocalDate now = today();
                                                            return SharedSuggestionProvider.suggest(
                                                                    windows.entrySet().stream()
                                                                            .filter(
                                                                                    entry ->
                                                                                            entry.getValue()
                                                                                                    .open(
                                                                                                            now))
                                                                            .map(
                                                                                    entry ->
                                                                                            entry
                                                                                                    .getKey()),
                                                                    builder);
                                                        })
                                                .executes(RewardCommands::claimEvent)))
                .then(
                        Commands.literal("event")
                                .requires(Commands.hasPermission(Commands.LEVEL_ADMINS))
                                .then(definition("create", amount))
                                .then(definition("create-extension", extension)));
    }

    private static LiteralArgumentBuilder<CommandSourceStack> definition(
            String name, ArgumentBuilder<CommandSourceStack, ?> reward) {
        var end =
                Commands.argument("end", StringArgumentType.word())
                        .suggests(dates(true))
                        .then(reward);
        var start =
                Commands.argument("start", StringArgumentType.word())
                        .suggests(dates(false))
                        .then(end);
        var title = Commands.argument("title", StringArgumentType.string()).then(start);
        return Commands.literal(name)
                .then(Commands.argument("id", StringArgumentType.word()).then(title));
    }

    private static LocalDate today() {
        return LocalDate.now(ContributionRuntime.displayZone());
    }

    // Snapshot the static item registry once. Limit replies even for broad prefixes.
    private static SuggestionProvider<CommandSourceStack> items() {
        var ids = new TreeSet<String>();
        for (Identifier key : BuiltInRegistries.ITEM.keySet()) {
            String id = key.toString();
            if (id.length() <= 128 && !id.equals("minecraft:air")) ids.add(id);
        }
        return (context, builder) -> {
            String prefix = builder.getRemainingLowerCase();
            if (prefix.isEmpty()) return SharedSuggestionProvider.suggest(ITEM_EXAMPLES, builder);
            int count = 0;
            for (String search : List.of(prefix, "minecraft:" + prefix)) {
                for (String id : ids.tailSet(search)) {
                    if (!id.startsWith(search)) break;
                    builder.suggest(id);
                    if (++count == 32) return builder.buildFuture();
                }
            }
            return builder.buildFuture();
        };
    }

    private static SuggestionProvider<CommandSourceStack> dates(boolean end) {
        return (context, builder) -> {
            LocalDate first = end ? date(StringArgumentType.getString(context, "start")) : today();
            if (first == null) return builder.buildFuture();
            for (int offset : new int[] {0, 1, 6}) {
                LocalDate option = first.plusDays(offset);
                if (option.getYear() <= 9999
                        && option.toString().startsWith(builder.getRemaining()))
                    builder.suggest(option.toString());
            }
            return builder.buildFuture();
        };
    }

    static LocalDate date(String value) {
        if (value.length() != 10) return null;
        try {
            LocalDate parsed = LocalDate.parse(value);
            return parsed.getYear() >= 1000 ? parsed : null;
        } catch (DateTimeParseException invalid) {
            return null;
        }
    }

    public static LiteralArgumentBuilder<CommandSourceStack> shopCommand(
            net.minecraft.commands.CommandBuildContext registry) {
        return ShopCommands.root(registry);
    }

    private static int status(CommandContext<CommandSourceStack> context) {
        var source = context.getSource();
        var player = source.getPlayer();
        if (player == null) return fail(source, "仅玩家可查看每日签到进度。查看活动请用 " + EVENTS);
        if (!RequestLimiter.allow(source)) return fail(source, RETRY);
        var service = ContributionRuntime.checkins();
        if (service == null) return fail(source, OFFLINE);
        service.status(player.getUUID())
                .whenComplete(
                        (text, error) ->
                                source.getServer()
                                        .execute(
                                                () -> {
                                                    if (error != null) {
                                                        fail(source, "签到进度暂时不可用，请稍后重试");
                                                        return;
                                                    }
                                                    source.sendSuccess(
                                                            () ->
                                                                    Component.literal(text)
                                                                            .append(
                                                                                    action(
                                                                                            "查看活动",
                                                                                            EVENTS)),
                                                            false);
                                                }));
        return 1;
    }

    void remember(Event event) {
        if (!ID.matcher(event.id()).matches()) return;
        windows.put(event.id(), new Window(event.start(), event.end()));
        if (windows.size() > 50) windows.pollFirstEntry();
    }

    private int events(CommandContext<CommandSourceStack> context) {
        var source = context.getSource();
        if (!RequestLimiter.allow(source)) return fail(source, RETRY);
        var service = ContributionRuntime.eventCheckins();
        if (service == null) return fail(source, OFFLINE);
        service.listFor(source.isPlayer() ? source.getPlayer().getUUID() : null)
                .whenComplete(
                        (events, error) ->
                                source.getServer()
                                        .execute(
                                                () -> {
                                                    if (error != null) {
                                                        fail(source, "活动数据暂时不可用，请稍后重试");
                                                        return;
                                                    }
                                                    windows.clear();
                                                    if (events.isEmpty()) {
                                                        source.sendSuccess(
                                                                () ->
                                                                        Component.literal(
                                                                                "当前没有开放或即将开始的活动"),
                                                                false);
                                                        return;
                                                    }
                                                    LocalDate now = today();
                                                    source.sendSuccess(
                                                            () ->
                                                                    Component.literal(
                                                                            "活动签到 · "
                                                                                    + now
                                                                                    + "（"
                                                                                    + ContributionRuntime
                                                                                            .displayZone()
                                                                                    + "）· 每项仅限一次"),
                                                            false);
                                                    for (var entry : events) {
                                                        var event = entry.event();
                                                        remember(event);
                                                        source.sendSuccess(
                                                                () ->
                                                                        entry.claimed()
                                                                                ? Component.empty()
                                                                                        .append(
                                                                                                describe(
                                                                                                        event,
                                                                                                        now,
                                                                                                        false))
                                                                                        .append(
                                                                                                " · 已领取")
                                                                                : describe(
                                                                                        event,
                                                                                        now,
                                                                                        source
                                                                                                .isPlayer()),
                                                                false);
                                                    }
                                                }));
        return 1;
    }

    static Component describe(Event event, LocalDate now, boolean player) {
        var line =
                Component.literal(
                        event.title()
                                + " ("
                                + event.id()
                                + ") · "
                                + event.start()
                                + " 至 "
                                + event.end());
        if (event.contribution() > 0) line.append(" · 贡献值 +" + event.contribution());
        if (event.itemCount() > 0) line.append(" · " + event.itemId() + " ×" + event.itemCount());
        if (event.rewardKey() != null) line.append(" · 扩展奖励 " + event.rewardKey());
        if (now.isBefore(event.start())) return line.append(" · 未开始");
        if (now.isAfter(event.end())) return line.append(" · 已结束");
        if (player && ID.matcher(event.id()).matches())
            line.append(action("签到", "/contribution checkin claim " + event.id()));
        return line;
    }

    private static Component action(String text, String command) {
        return Component.literal(" [" + text + "]")
                .withStyle(
                        style ->
                                style.withColor(ChatFormatting.AQUA)
                                        .withClickEvent(new ClickEvent.RunCommand(command)));
    }

    private static int claimEvent(CommandContext<CommandSourceStack> context) {
        var source = context.getSource();
        var player = source.getPlayer();
        if (player == null) return fail(source, "仅玩家可领取活动奖励。查看活动请用 " + EVENTS);
        if (!RequestLimiter.allow(source)) return fail(source, RETRY);
        String id = StringArgumentType.getString(context, "eventId");
        if (!ID.matcher(id).matches()) return fail(source, ID_HELP + "。查看活动请用 " + EVENTS);
        var service = ContributionRuntime.eventCheckins();
        if (service == null) return fail(source, OFFLINE);
        service.claim(player.getUUID(), id)
                .whenComplete(
                        (text, error) ->
                                source.getServer()
                                        .execute(
                                                () -> {
                                                    if (error != null) {
                                                        fail(source, "活动签到暂时不可用，请稍后重试");
                                                        return;
                                                    }
                                                    if (!text.startsWith("活动签到成功")) {
                                                        var reason = Component.literal(text);
                                                        if (text.equals("活动不存在")
                                                                || text.equals("不在活动签到期限内"))
                                                            reason.append(action("查看活动", EVENTS));
                                                        source.sendFailure(reason);
                                                        return;
                                                    }
                                                    source.sendSuccess(
                                                            () -> Component.literal(text), false);
                                                    var deliveries =
                                                            ContributionRuntime.deliveries();
                                                    if (deliveries != null
                                                            && !player.hasDisconnected())
                                                        deliveries.claim(player);
                                                }));
        return 1;
    }

    private int create(CommandContext<CommandSourceStack> context, Reward reward) {
        var source = context.getSource();
        if (!ContributionRuntime.isMainServer()) return fail(source, "请在主服务器创建活动");
        var service = ContributionRuntime.eventCheckins();
        if (service == null) return fail(source, OFFLINE);
        var event =
                new Event(
                        StringArgumentType.getString(context, "id"),
                        StringArgumentType.getString(context, "title"),
                        date(StringArgumentType.getString(context, "start")),
                        date(StringArgumentType.getString(context, "end")),
                        reward == Reward.EXTENSION
                                ? 0
                                : IntegerArgumentType.getInteger(context, "contribution"),
                        reward == Reward.ITEM
                                ? IdentifierArgument.getId(context, "item").toString()
                                : null,
                        reward == Reward.ITEM
                                ? IntegerArgumentType.getInteger(context, "count")
                                : 0,
                        reward == Reward.EXTENSION
                                ? IdentifierArgument.getId(context, "provider").toString()
                                : null,
                        reward == Reward.EXTENSION
                                ? StringArgumentType.getString(context, "data")
                                : null);
        String error = validationError(event);
        if (error != null) return fail(source, error);
        service.create(event)
                .whenComplete(
                        (text, failure) ->
                                source.getServer()
                                        .execute(
                                                () -> {
                                                    if (failure != null) {
                                                        fail(
                                                                source,
                                                                duplicate(failure)
                                                                        ? "活动 ID 已存在，请使用新的"
                                                                                + " ID。查看活动请用 "
                                                                                + EVENTS
                                                                        : "创建活动失败，请稍后查询活动列表再重试");
                                                        return;
                                                    }
                                                    if (!text.startsWith("已创建")) {
                                                        fail(source, text);
                                                        return;
                                                    }
                                                    remember(event);
                                                    source.sendSuccess(
                                                            () ->
                                                                    Component.literal(
                                                                            text
                                                                                    + " · "
                                                                                    + event.start()
                                                                                    + " 至 "
                                                                                    + event.end()),
                                                            false);
                                                }));
        return 1;
    }

    static String validationError(Event event) {
        if (!ID.matcher(event.id()).matches()) return ID_HELP;
        if (event.title().isBlank() || event.title().codePointCount(0, event.title().length()) > 64)
            return "活动标题不能为空，最多 64 个字符。中文或带空格的标题请加英文双引号";
        if (event.start() == null) return "开始日期无效，请按 YYYY-MM-DD 输入，例如 2026-10-01";
        if (event.end() == null) return "结束日期无效，请按 YYYY-MM-DD 输入，例如 2026-10-07";
        if (event.end().isBefore(event.start())) return "结束日期不能早于开始日期";
        if (event.rewardKey() != null) {
            if (event.rewardKey().length() > 128) return "扩展奖励 ID 最多 128 个字符";
            if (!EventRewardRegistry.known(event.rewardKey())) return "未注册该扩展奖励，请检查提供者的命名空间和路径";
            if (event.rewardData().length() > 512) return "扩展奖励数据过长，最多 512 个 UTF-16 单元";
        } else if (event.itemId() != null) {
            if (event.itemId().length() > 128) return "物品 ID 最多 128 个字符";
            var item = DeliveryService.findItem(event.itemId());
            if (item == null || item == Items.AIR)
                return "物品不存在或为空气，请填写可发放的物品 ID，例如 minecraft:diamond";
        } else if (event.contribution() == 0) {
            return "贡献值为 0 时还需填写物品 ID 和数量，例如 0 minecraft:diamond 2";
        }
        return null;
    }

    static boolean duplicate(Throwable error) {
        for (Throwable cause = error; cause != null; cause = cause.getCause()) {
            if (cause instanceof SQLException sql
                    && (sql.getErrorCode() == 1062 || "23505".equals(sql.getSQLState())))
                return true;
        }
        return false;
    }

    private static int fail(CommandSourceStack source, String text) {
        source.sendFailure(Component.literal(text));
        return 0;
    }
}
