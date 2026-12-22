package cn.contribution.command;

import cn.contribution.runtime.ContributionRuntime;
import cn.contribution.shop.ShopCatalog;
import cn.contribution.shop.ShopUiNetwork;
import cn.contribution.shop.Wardrobe;
import cn.contribution.ui.ShopDialogs;

import com.mojang.brigadier.StringReader;
import com.mojang.brigadier.arguments.BoolArgumentType;
import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.brigadier.arguments.LongArgumentType;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import com.mojang.brigadier.builder.RequiredArgumentBuilder;
import com.mojang.brigadier.context.CommandContext;
import com.mojang.brigadier.exceptions.CommandSyntaxException;

import net.minecraft.commands.CommandBuildContext;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.commands.arguments.EntityArgument;
import net.minecraft.commands.arguments.item.ItemArgument;
import net.minecraft.commands.arguments.item.ItemInput;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.ItemStack;

import java.util.UUID;
import java.util.concurrent.CompletableFuture;

/** Command grammar and authorization; catalog policy lives in ShopCatalog/ShopService. */
public final class ShopCommands {
    private ShopCommands() {}

    public static LiteralArgumentBuilder<CommandSourceStack> root(CommandBuildContext registry) {
        var putPrice =
                Commands.argument("price", IntegerArgumentType.integer(1))
                        .executes(context -> put(context, false))
                        .then(
                                Commands.argument("description", StringArgumentType.greedyString())
                                        .executes(context -> put(context, true)));
        var modifyName =
                Commands.argument("name", StringArgumentType.string())
                        .executes(context -> modify(context, 1))
                        .then(
                                Commands.argument("count", StringArgumentType.word())
                                        .executes(context -> modify(context, 2))
                                        .then(
                                                Commands.argument(
                                                                "price", StringArgumentType.word())
                                                        .executes(context -> modify(context, 3))
                                                        .then(
                                                                Commands.argument(
                                                                                "description",
                                                                                StringArgumentType
                                                                                        .greedyString())
                                                                        .executes(
                                                                                context ->
                                                                                        modify(
                                                                                                context,
                                                                                                4)))));
        var admin =
                Commands.literal("admin")
                        .requires(ShopUiNetwork::admin)
                        .executes(
                                context ->
                                        ui(
                                                context,
                                                () ->
                                                        ShopUiNetwork.management(
                                                                context.getSource())))
                        .then(
                                Commands.literal("create")
                                        .executes(
                                                context ->
                                                        ui(
                                                                context,
                                                                () ->
                                                                        ShopUiNetwork.create(
                                                                                context
                                                                                        .getSource()))))
                        .then(
                                Commands.literal("edit")
                                        .then(
                                                Commands.argument("id", LongArgumentType.longArg(1))
                                                        .executes(
                                                                context ->
                                                                        ui(
                                                                                context,
                                                                                () ->
                                                                                        ShopUiNetwork
                                                                                                .edit(
                                                                                                        context
                                                                                                                .getSource(),
                                                                                                        id(
                                                                                                                context),
                                                                                                        "")))))
                        .then(
                                Commands.literal("page")
                                        .then(
                                                Commands.argument(
                                                                "page",
                                                                IntegerArgumentType.integer(0))
                                                        .executes(
                                                                context ->
                                                                        ui(
                                                                                context,
                                                                                () ->
                                                                                        ShopDialogs
                                                                                                .management(
                                                                                                        context
                                                                                                                .getSource(),
                                                                                                        IntegerArgumentType
                                                                                                                .getInteger(
                                                                                                                        context,
                                                                                                                        "page"),
                                                                                                        "")))))
                        .then(Commands.literal("publish").then(editorArguments(registry, false)))
                        .then(
                                Commands.literal("save")
                                        .then(
                                                Commands.argument("id", LongArgumentType.longArg(1))
                                                        .then(
                                                                Commands.argument(
                                                                                "revision",
                                                                                LongArgumentType
                                                                                        .longArg(0))
                                                                        .then(
                                                                                editorArguments(
                                                                                        registry,
                                                                                        true)))));
        return Commands.literal("shop")
                .then(
                        Commands.literal("preview")
                                .then(
                                        Commands.argument("id", LongArgumentType.longArg(1))
                                                .executes(
                                                        context ->
                                                                ui(
                                                                        context,
                                                                        () ->
                                                                                ShopDialogs.preview(
                                                                                        context
                                                                                                .getSource(),
                                                                                        id(
                                                                                                context))))))
                .then(
                        Commands.literal("equip")
                                .then(
                                        Commands.argument("id", LongArgumentType.longArg(1))
                                                .executes(context -> equip(context, true))))
                .then(
                        Commands.literal("hide")
                                .then(
                                        Commands.argument("id", LongArgumentType.longArg(1))
                                                .executes(context -> equip(context, false))))
                .then(Commands.literal("restore").executes(ShopCommands::restore))
                .then(
                        Commands.literal("showcase")
                                .executes(
                                        context ->
                                                showcase(
                                                        context,
                                                        context.getSource().getPlayerOrException()))
                                .then(
                                        Commands.argument("player", EntityArgument.player())
                                                .executes(
                                                        context ->
                                                                showcase(
                                                                        context,
                                                                        EntityArgument.getPlayer(
                                                                                context,
                                                                                "player")))))
                .executes(
                        context ->
                                ui(context, () -> ShopUiNetwork.openDefault(context.getSource())))
                .then(
                        Commands.literal("ui_vanilla")
                                .executes(
                                        context ->
                                                ui(
                                                        context,
                                                        () ->
                                                                ShopUiNetwork.openVanilla(
                                                                        context.getSource()))))
                .then(
                        Commands.literal("refresh")
                                .executes(
                                        context ->
                                                ui(
                                                        context,
                                                        () ->
                                                                ShopUiNetwork.refresh(
                                                                        context.getSource()))))
                .then(
                        Commands.literal("back")
                                .executes(
                                        context ->
                                                ui(
                                                        context,
                                                        () ->
                                                                ShopUiNetwork.back(
                                                                        context.getSource()))))
                .then(
                        Commands.literal("buy")
                                .then(
                                        Commands.argument("offer", StringArgumentType.word())
                                                .then(
                                                        Commands.argument(
                                                                        "quantity",
                                                                        IntegerArgumentType.integer(
                                                                                1, 64))
                                                                .executes(
                                                                        context ->
                                                                                buy(
                                                                                        context,
                                                                                        false,
                                                                                        false))
                                                                .then(
                                                                        Commands.argument(
                                                                                        "revision",
                                                                                        LongArgumentType
                                                                                                .longArg(
                                                                                                        0))
                                                                                .executes(
                                                                                        context ->
                                                                                                buy(
                                                                                                        context,
                                                                                                        false,
                                                                                                        true))))))
                .then(
                        Commands.literal("retry")
                                .then(
                                        Commands.argument("orderId", StringArgumentType.word())
                                                .then(
                                                        Commands.argument(
                                                                        "offer",
                                                                        StringArgumentType.word())
                                                                .then(
                                                                        Commands.argument(
                                                                                        "quantity",
                                                                                        IntegerArgumentType
                                                                                                .integer(
                                                                                                        1,
                                                                                                        64))
                                                                                .executes(
                                                                                        context ->
                                                                                                buy(
                                                                                                        context,
                                                                                                        true,
                                                                                                        false))))))
                .then(
                        Commands.literal("page")
                                .then(
                                        Commands.argument("page", IntegerArgumentType.integer(0))
                                                .executes(
                                                        context ->
                                                                ui(
                                                                        context,
                                                                        () ->
                                                                                ShopDialogs.page(
                                                                                        context
                                                                                                .getSource(),
                                                                                        IntegerArgumentType
                                                                                                .getInteger(
                                                                                                        context,
                                                                                                        "page"))))))
                .then(
                        Commands.literal("claim")
                                .executes(
                                        context -> {
                                            var player = context.getSource().getPlayerOrException();
                                            if (!allow(context)) return 0;
                                            ContributionRuntime.deliveries().claim(player);
                                            context.getSource()
                                                    .sendSuccess(
                                                            () -> Component.literal("正在领取待发物品"),
                                                            false);
                                            return 1;
                                        }))
                .then(admin)
                .then(
                        Commands.literal("put_on")
                                .requires(ShopUiNetwork::admin)
                                .then(Commands.literal("hand_item").then(putDetails(putPrice)))
                                .then(
                                        Commands.literal("item")
                                                .then(
                                                        itemArgument(registry)
                                                                .then(putDetails(putPrice))))
                                .then(
                                        Commands.argument(
                                                        "legacy_item", ItemArgument.item(registry))
                                                .then(
                                                        Commands.argument(
                                                                        "name",
                                                                        StringArgumentType.string())
                                                                .then(
                                                                        Commands.argument(
                                                                                        "count",
                                                                                        IntegerArgumentType
                                                                                                .integer(
                                                                                                        1,
                                                                                                        64))
                                                                                .then(putPrice)))))
                .then(
                        Commands.literal("take_off")
                                .requires(ShopUiNetwork::admin)
                                .then(
                                        Commands.argument("id", LongArgumentType.longArg(1))
                                                .executes(
                                                        context -> {
                                                            if (!allow(context)) return 0;
                                                            result(
                                                                    context.getSource(),
                                                                    ContributionRuntime.shop()
                                                                            .modify(
                                                                                    id(context),
                                                                                    new ShopCatalog
                                                                                            .Change(
                                                                                            null,
                                                                                            null,
                                                                                            null,
                                                                                            null,
                                                                                            null,
                                                                                            false,
                                                                                            null),
                                                                                    null),
                                                                    false);
                                                            return 1;
                                                        })))
                .then(
                        Commands.literal("modify")
                                .requires(ShopUiNetwork::admin)
                                .then(
                                        Commands.argument("id", LongArgumentType.longArg(1))
                                                .executes(
                                                        context ->
                                                                ui(
                                                                        context,
                                                                        () ->
                                                                                ShopUiNetwork.edit(
                                                                                        context
                                                                                                .getSource(),
                                                                                        id(context),
                                                                                        "")))
                                                .then(modifyName)));
    }

    private static RequiredArgumentBuilder<CommandSourceStack, ItemInput> itemArgument(
            CommandBuildContext registry) {
        return Commands.argument("item", ItemArgument.item(registry));
    }

    private static RequiredArgumentBuilder<CommandSourceStack, String> putDetails(
            RequiredArgumentBuilder<CommandSourceStack, Integer> price) {
        return Commands.argument("name", StringArgumentType.string())
                .then(Commands.argument("count", IntegerArgumentType.integer(1, 64)).then(price));
    }

    private static boolean handItem(CommandContext<CommandSourceStack> context) {
        return context.getNodes().stream()
                .anyMatch(node -> node.getNode().getName().equals("hand_item"));
    }

    private static RequiredArgumentBuilder<CommandSourceStack, ItemInput> editorArguments(
            CommandBuildContext registry, boolean update) {
        return itemArgument(registry)
                .then(
                        Commands.argument("name", StringArgumentType.string())
                                .then(
                                        Commands.argument(
                                                        "count", IntegerArgumentType.integer(1, 64))
                                                .then(
                                                        Commands.argument(
                                                                        "price",
                                                                        IntegerArgumentType.integer(
                                                                                1))
                                                                .then(
                                                                        Commands.argument(
                                                                                        "order",
                                                                                        IntegerArgumentType
                                                                                                .integer())
                                                                                .then(
                                                                                        Commands
                                                                                                .argument(
                                                                                                        "listed",
                                                                                                        BoolArgumentType
                                                                                                                .bool())
                                                                                                .then(
                                                                                                        Commands
                                                                                                                .argument(
                                                                                                                        "description",
                                                                                                                        StringArgumentType
                                                                                                                                .string())
                                                                                                                .executes(
                                                                                                                        context ->
                                                                                                                                save(
                                                                                                                                        context,
                                                                                                                                        update))))))));
    }

    private static int put(CommandContext<CommandSourceStack> context, boolean description) {
        if (!allow(context)) return 0;
        try {
            result(
                    context.getSource(),
                    ContributionRuntime.shop()
                            .create(
                                    new ShopCatalog.Change(
                                            string(context, "name"),
                                            item(context),
                                            IntegerArgumentType.getInteger(context, "count"),
                                            IntegerArgumentType.getInteger(context, "price"),
                                            description ? description(context) : "",
                                            true,
                                            0,
                                            itemSpec(context))),
                    false);
        } catch (IllegalArgumentException invalid) {
            return fail(context.getSource(), invalid.getMessage());
        }
        return 1;
    }

    private static int modify(CommandContext<CommandSourceStack> context, int supplied) {
        if (!allow(context)) return 0;
        try {
            String name = string(context, "name");
            String description = supplied == 4 ? description(context) : null;
            result(
                    context.getSource(),
                    ContributionRuntime.shop()
                            .modify(
                                    id(context),
                                    new ShopCatalog.Change(
                                            name.equals("-") ? null : name,
                                            null,
                                            supplied >= 2
                                                    ? optionalInteger(string(context, "count"))
                                                    : null,
                                            supplied >= 3
                                                    ? optionalInteger(string(context, "price"))
                                                    : null,
                                            "-".equals(description) ? null : description,
                                            null,
                                            null),
                                    null),
                    false);
            return 1;
        } catch (IllegalArgumentException invalid) {
            return fail(context.getSource(), "数量或售价应为整数；用 - 保持该字段不变");
        }
    }

    private static int save(CommandContext<CommandSourceStack> context, boolean update) {
        if (!allow(context)) return 0;
        try {
            var change =
                    new ShopCatalog.Change(
                            string(context, "name"),
                            item(context),
                            IntegerArgumentType.getInteger(context, "count"),
                            IntegerArgumentType.getInteger(context, "price"),
                            string(context, "description"),
                            BoolArgumentType.getBool(context, "listed"),
                            IntegerArgumentType.getInteger(context, "order"),
                            itemSpec(context));
            result(
                    context.getSource(),
                    update
                            ? ContributionRuntime.shop()
                                    .modify(
                                            id(context),
                                            change,
                                            LongArgumentType.getLong(context, "revision"))
                            : ContributionRuntime.shop().create(change),
                    true);
            return 1;
        } catch (IllegalArgumentException invalid) {
            return fail(context.getSource(), invalid.getMessage());
        }
    }

    private static void result(
            CommandSourceStack source,
            CompletableFuture<ShopCatalog.Result> future,
            boolean showUi) {
        future.whenComplete(
                (result, error) ->
                        source.getServer()
                                .execute(
                                        () -> {
                                            if (error != null) {
                                                fail(source, "商店数据暂时不可用，请稍后重试");
                                                return;
                                            }
                                            if (result.success()) {
                                                source.sendSuccess(
                                                        () -> Component.literal(result.message()),
                                                        false);
                                                if (showUi
                                                        && source.getPlayer() != null
                                                        && !source.getPlayer().hasDisconnected())
                                                    ShopUiNetwork.management(
                                                            source, result.message());
                                            } else {
                                                fail(source, result.message());
                                                // Keep the editor and typed values intact on
                                                // failure; the player can correct them immediately.
                                            }
                                        }));
    }

    private static int equip(CommandContext<CommandSourceStack> context, boolean show)
            throws CommandSyntaxException {
        var source = context.getSource();
        var player = source.getPlayerOrException();
        if (!allow(context)) return 0;
        ItemStack expected = player.getMainHandItem().copy();
        ContributionRuntime.shop()
                .equip(player.getUUID(), id(context), show)
                .whenComplete(
                        (item, error) ->
                                source.getServer()
                                        .execute(
                                                () -> {
                                                    if (player.hasDisconnected()) return;
                                                    if (error != null) {
                                                        fail(source, "外观数据暂时不可用");
                                                        return;
                                                    }
                                                    if (item == null) {
                                                        fail(source, "外观未解锁或操作不适用");
                                                        return;
                                                    }
                                                    if (item.skin()) {
                                                        ItemStack actual = player.getMainHandItem();
                                                        if (!ItemStack.matches(expected, actual)) {
                                                            fail(source, "主手物品已变更，请重新装备");
                                                            return;
                                                        }
                                                        ItemStack updated =
                                                                Wardrobe.apply(actual, item);
                                                        if (updated.isEmpty()) {
                                                            fail(
                                                                    source,
                                                                    "请在主手持有一件可用的"
                                                                            + item.category());
                                                            return;
                                                        }
                                                        player.setItemInHand(
                                                                InteractionHand.MAIN_HAND, updated);
                                                        player.containerMenu.broadcastChanges();
                                                    }
                                                    String message =
                                                            (show ? "已装备" : "已隐藏")
                                                                    + "「"
                                                                    + item.name()
                                                                    + "」";
                                                    source.sendSuccess(
                                                            () -> Component.literal(message),
                                                            false);
                                                    ShopUiNetwork.refresh(source);
                                                }));
        return 1;
    }

    private static int restore(CommandContext<CommandSourceStack> context)
            throws CommandSyntaxException {
        var source = context.getSource();
        var player = source.getPlayerOrException();
        if (!allow(context)) return 0;
        var restored = Wardrobe.restore(player.getMainHandItem());
        if (restored.isEmpty()) return fail(source, "主手没有可还原的商店皮肤");
        player.setItemInHand(InteractionHand.MAIN_HAND, restored);
        player.containerMenu.broadcastChanges();
        source.sendSuccess(() -> Component.literal("已还原主手外观"), false);
        ShopUiNetwork.feedback(source, "已还原主手外观");
        return 1;
    }

    private static int showcase(
            CommandContext<CommandSourceStack> context,
            net.minecraft.server.level.ServerPlayer target) {
        if (!allow(context)) return 0;
        var source = context.getSource();
        String name = target.getName().getString();
        ContributionRuntime.shop()
                .showcase(target.getUUID())
                .whenComplete(
                        (items, error) ->
                                source.getServer()
                                        .execute(
                                                () -> {
                                                    if (error != null) {
                                                        fail(source, "展柜暂时不可用");
                                                        return;
                                                    }
                                                    if (source.getPlayer() != null) {
                                                        if (!source.getPlayer().hasDisconnected())
                                                            source.getPlayer()
                                                                    .openDialog(
                                                                            net.minecraft.core
                                                                                    .Holder.direct(
                                                                                    ShopDialogs
                                                                                            .showcaseDialog(
                                                                                                    name,
                                                                                                    items)));
                                                        return;
                                                    }
                                                    String summary =
                                                            items.isEmpty()
                                                                    ? "未展示小物"
                                                                    : items.stream()
                                                                            .map(
                                                                                    item ->
                                                                                            item
                                                                                                            .category()
                                                                                                    + "「"
                                                                                                    + item
                                                                                                            .name()
                                                                                                    + "」")
                                                                            .collect(
                                                                                    java.util.stream
                                                                                            .Collectors
                                                                                            .joining(
                                                                                                    " · "));
                                                    source.sendSuccess(
                                                            () ->
                                                                    Component.literal(
                                                                            name + " 的展柜  "
                                                                                    + summary),
                                                            false);
                                                }));
        return 1;
    }

    private static int buy(
            CommandContext<CommandSourceStack> context, boolean retry, boolean revision)
            throws CommandSyntaxException {
        var player = context.getSource().getPlayerOrException();
        if (!allow(context)) return 0;
        UUID order;
        try {
            order = retry ? UUID.fromString(string(context, "orderId")) : UUID.randomUUID();
        } catch (IllegalArgumentException invalid) {
            return fail(context.getSource(), "订单 ID 无效");
        }
        var source = context.getSource();
        source.sendSuccess(
                () -> Component.literal("订单请求 ID：" + order + "；结果不明时可用 /shop retry 重试"), false);
        ContributionRuntime.shop()
                .purchase(
                        player.getUUID(),
                        string(context, "offer"),
                        IntegerArgumentType.getInteger(context, "quantity"),
                        order,
                        revision ? LongArgumentType.getLong(context, "revision") : null)
                .whenComplete(
                        (receipt, error) ->
                                source.getServer()
                                        .execute(
                                                () -> {
                                                    if (error != null) {
                                                        fail(source, "商店数据暂时不可用，请稍后重试");
                                                        return;
                                                    }
                                                    String message = receipt.message();
                                                    if (receipt.success()) {
                                                        source.sendSuccess(
                                                                () -> Component.literal(message),
                                                                false);
                                                        if (!player.hasDisconnected()) {
                                                            if (receipt.physical())
                                                                ContributionRuntime.deliveries()
                                                                        .claim(player);
                                                            ShopUiNetwork.refresh(source);
                                                        }
                                                    } else fail(source, message);
                                                }));
        return 1;
    }

    private static int ui(CommandContext<CommandSourceStack> context, Runnable action) {
        if (!allow(context)) return 0;
        action.run();
        return 1;
    }

    private static boolean allow(CommandContext<CommandSourceStack> context) {
        if (!RequestLimiter.allow(context.getSource())) {
            fail(context.getSource(), "操作过快，请稍后重试");
            return false;
        }
        if (ContributionRuntime.shop() == null) {
            fail(context.getSource(), "商店尚未启动");
            return false;
        }
        return true;
    }

    private static int fail(CommandSourceStack source, String text) {
        source.sendFailure(Component.literal(text));
        ShopUiNetwork.feedback(source, text);
        return 0;
    }

    private static long id(CommandContext<CommandSourceStack> context) {
        return LongArgumentType.getLong(context, "id");
    }

    private static String string(CommandContext<CommandSourceStack> context, String name) {
        return StringArgumentType.getString(context, name);
    }

    private static String item(CommandContext<CommandSourceStack> context) {
        if (handItem(context)) {
            var player = context.getSource().getPlayer();
            if (player == null || player.getMainHandItem().isEmpty())
                throw new IllegalArgumentException("请在主手持有要上架的物品");
            return BuiltInRegistries.ITEM.getKey(player.getMainHandItem().getItem()).toString();
        }
        return BuiltInRegistries.ITEM
                .getKey(ItemArgument.getItem(context, itemArgumentName(context)).item().value())
                .toString();
    }

    private static String itemArgumentName(CommandContext<CommandSourceStack> context) {
        return context.getNodes().stream()
                        .anyMatch(node -> node.getNode().getName().equals("legacy_item"))
                ? "legacy_item"
                : "item";
    }

    private static String itemSpec(CommandContext<CommandSourceStack> context) {
        if (handItem(context)) {
            var player = context.getSource().getPlayer();
            if (player == null || player.getMainHandItem().isEmpty())
                throw new IllegalArgumentException("请在主手持有要上架的物品");
            return cn.contribution.shop.ItemStackSpec.serialize(
                    context.getSource().getServer().registryAccess(), player.getMainHandItem());
        }
        String spec =
                context.getNodes().stream()
                        .filter(node -> node.getNode().getName().equals(itemArgumentName(context)))
                        .findFirst()
                        .orElseThrow()
                        .getRange()
                        .get(context.getInput());
        if (spec.length() > 2048) throw new IllegalArgumentException("物品组件定义最多 2048 个字符");
        try {
            ItemArgument.getItem(context, itemArgumentName(context)).createItemStack(1);
        } catch (CommandSyntaxException invalid) {
            throw new IllegalArgumentException(invalid.getMessage());
        }
        return spec;
    }

    private static Integer optionalInteger(String value) {
        return value.equals("-") ? null : Integer.valueOf(value);
    }

    private static String description(CommandContext<CommandSourceStack> context) {
        String raw = string(context, "description");
        if (!raw.startsWith("\"")) return raw;
        try {
            StringReader reader = new StringReader(raw);
            String result = reader.readString();
            if (reader.canRead()) throw new IllegalArgumentException("描述引号格式无效");
            return result;
        } catch (CommandSyntaxException invalid) {
            throw new IllegalArgumentException("描述引号格式无效");
        }
    }
}
