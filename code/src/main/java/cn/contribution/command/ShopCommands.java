package cn.contribution.command;

import cn.contribution.runtime.ContributionRuntime;
import cn.contribution.shop.Cosmetic;
import cn.contribution.shop.ShopCatalog;
import cn.contribution.shop.ShopUiNetwork;
import cn.contribution.shop.Wardrobe;
import cn.contribution.shop.WingSkins;
import cn.contribution.shop.WornArmor;
import cn.contribution.ui.ShopDialogs;
import cn.contribution.ui.ShopSection;

import com.mojang.brigadier.StringReader;
import com.mojang.brigadier.arguments.BoolArgumentType;
import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.brigadier.arguments.LongArgumentType;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import com.mojang.brigadier.builder.RequiredArgumentBuilder;
import com.mojang.brigadier.context.CommandContext;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import com.mojang.brigadier.tree.ArgumentCommandNode;

import net.minecraft.commands.CommandBuildContext;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.commands.arguments.EntityArgument;
import net.minecraft.commands.arguments.item.ItemArgument;
import net.minecraft.commands.arguments.item.ItemInput;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.ClickEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.item.ItemStack;

import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.regex.Pattern;

/** Command grammar and authorization; catalog policy lives in ShopCatalog/ShopService. */
public final class ShopCommands {
    // ConfigLoader allows these legacy aliases. Positive numbers are resolved first in ShopCatalog.
    private static final Pattern LEGACY_OFFER = Pattern.compile("[a-z0-9_-]{1,64}");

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
                        .suggests(CommandHints.choices("-"))
                        .executes(context -> modify(context, 1))
                        .then(
                                Commands.argument("count", StringArgumentType.word())
                                        .suggests(
                                                CommandHints.choices(
                                                        "-", "1", "8", "16", "32", "64"))
                                        .executes(context -> modify(context, 2))
                                        .then(
                                                Commands.argument(
                                                                "price", StringArgumentType.word())
                                                        .suggests(CommandHints.choices("-"))
                                                        .executes(context -> modify(context, 3))
                                                        .then(
                                                                Commands.argument(
                                                                                "description",
                                                                                StringArgumentType
                                                                                        .greedyString())
                                                                        .suggests(
                                                                                CommandHints
                                                                                        .choices(
                                                                                                "-",
                                                                                                "\"\""))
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
                                Commands.literal("pending")
                                        .executes(x -> pending(x, 1, null))
                                        .then(
                                                Commands.argument(
                                                                "page",
                                                                IntegerArgumentType.integer(
                                                                        1, 1000000))
                                                        .executes(
                                                                x ->
                                                                        pending(
                                                                                x,
                                                                                IntegerArgumentType
                                                                                        .getInteger(
                                                                                                x,
                                                                                                "page"),
                                                                                null))))
                        .then(
                                Commands.literal("receipt")
                                        .then(
                                                Commands.argument(
                                                                "handoff",
                                                                StringArgumentType.word())
                                                        .executes(
                                                                x ->
                                                                        pending(
                                                                                x,
                                                                                1,
                                                                                string(
                                                                                        x,
                                                                                        "handoff")))))
                        .then(
                                Commands.literal("resolve")
                                        .then(
                                                Commands.argument(
                                                                "handoff",
                                                                StringArgumentType.word())
                                                        .then(
                                                                Commands.argument(
                                                                                "inserted",
                                                                                IntegerArgumentType
                                                                                        .integer(
                                                                                                0,
                                                                                                2304))
                                                                        .executes(
                                                                                ShopCommands
                                                                                        ::resolve))))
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
                .then(cn.contribution.ui.MarketDialogs.auctionCommand())
                .then(cn.contribution.ui.MarketDialogs.lotteryCommand())
                .then(
                        Commands.literal("try")
                                .then(
                                        Commands.literal("stop")
                                                .executes(
                                                        ctx -> {
                                                            cn.contribution.shop.SkinPreview.stop(
                                                                    ctx.getSource());
                                                            return 1;
                                                        }))
                                .then(
                                        Commands.argument("id", LongArgumentType.longArg(1))
                                                .executes(
                                                        ctx ->
                                                                ui(
                                                                        ctx,
                                                                        () ->
                                                                                cn.contribution.shop
                                                                                        .SkinPreview
                                                                                        .request(
                                                                                                ctx
                                                                                                        .getSource(),
                                                                                                id(
                                                                                                        ctx))))))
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
                .then(
                        Commands.literal("restore")
                                .executes(ShopCommands::restore)
                                .then(
                                        Commands.literal("wings")
                                                .executes(ShopCommands::restoreWings))
                                .then(Commands.literal("worn").executes(c -> restoreWorn(c, false)))
                                .then(Commands.literal("head").executes(c -> restoreWorn(c, true))))
                .then(
                        Commands.literal("showcase")
                                .executes(
                                        context ->
                                                showcase(
                                                        context,
                                                        context.getSource().getPlayerOrException()))
                                .then(
                                        Commands.argument("player", EntityArgument.player())
                                                .suggests(CommandHints.players())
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
                        Commands.literal("review")
                                .then(
                                        Commands.argument("id", LongArgumentType.longArg(1))
                                                .then(
                                                        Commands.argument(
                                                                        "quantity",
                                                                        IntegerArgumentType.integer(
                                                                                1, 64))
                                                                .suggests(CommandHints.choices("1"))
                                                                .executes(ctx -> review(ctx, false))
                                                                .then(
                                                                        Commands.argument(
                                                                                        "revision",
                                                                                        LongArgumentType
                                                                                                .longArg(
                                                                                                        0))
                                                                                .executes(
                                                                                        ctx ->
                                                                                                review(
                                                                                                        ctx,
                                                                                                        true))))))
                .then(
                        Commands.literal("confirm")
                                .then(
                                        Commands.argument("orderId", StringArgumentType.word())
                                                .executes(ctx -> order(ctx, true))))
                .then(
                        Commands.literal("order")
                                .then(
                                        Commands.argument("orderId", StringArgumentType.word())
                                                .executes(ctx -> order(ctx, false))))
                .then(
                        Commands.literal("buy")
                                .then(
                                        Commands.argument("offer", StringArgumentType.word())
                                                .then(
                                                        Commands.argument(
                                                                        "quantity",
                                                                        IntegerArgumentType.integer(
                                                                                1, 64))
                                                                .suggests(CommandHints.choices("1"))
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
                                                .suggests(CommandHints.choices("0"))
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
                                            var deliveries = ContributionRuntime.deliveries();
                                            var source = context.getSource();
                                            deliveries
                                                    .pending(player.getUUID())
                                                    .whenComplete(
                                                            (message, error) ->
                                                                    source.getServer()
                                                                            .execute(
                                                                                    () -> {
                                                                                        if (player
                                                                                                .hasDisconnected())
                                                                                            return;
                                                                                        if (error
                                                                                                != null) {
                                                                                            fail(
                                                                                                    source,
                                                                                                    "待发队列暂时不可用，请稍后再试");
                                                                                            return;
                                                                                        }
                                                                                        source
                                                                                                .sendSuccess(
                                                                                                        () ->
                                                                                                                Component
                                                                                                                        .literal(
                                                                                                                                message),
                                                                                                        false);
                                                                                        ShopUiNetwork
                                                                                                .feedback(
                                                                                                        source,
                                                                                                        message);
                                                                                        deliveries
                                                                                                .claim(
                                                                                                        player);
                                                                                    }));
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
                                                .then(putDetails(putPrice))))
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
                .then(countArgument().then(price));
    }

    private static RequiredArgumentBuilder<CommandSourceStack, Integer> countArgument() {
        return Commands.argument("count", IntegerArgumentType.integer(1, 64))
                .suggests(CommandHints.choices("1", "8", "16", "32", "64"));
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
                                        countArgument()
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
                                                                                .suggests(
                                                                                        CommandHints
                                                                                                .choices(
                                                                                                        "0"))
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
                                                                                                                .suggests(
                                                                                                                        CommandHints
                                                                                                                                .choices(
                                                                                                                                        "\"\""))
                                                                                                                .executes(
                                                                                                                        context ->
                                                                                                                                save(
                                                                                                                                        context,
                                                                                                                                        update))))))));
    }

    private static int put(CommandContext<CommandSourceStack> context, boolean description) {
        if (!allow(context)) return 0;
        try {
            var change = listing(context, description ? description(context) : "", true, 0);
            result(context.getSource(), ContributionRuntime.shop().create(change), false);
            return 1;
        } catch (IllegalArgumentException invalid) {
            return fail(context.getSource(), invalid.getMessage());
        }
    }

    private static int modify(CommandContext<CommandSourceStack> context, int supplied) {
        if (!allow(context)) return 0;
        try {
            var change = patch(context, supplied);
            result(
                    context.getSource(),
                    ContributionRuntime.shop().modify(id(context), change, null),
                    false);
            return 1;
        } catch (IllegalArgumentException invalid) {
            return fail(context.getSource(), invalid.getMessage());
        }
    }

    static ShopCatalog.Change patch(CommandContext<CommandSourceStack> context, int supplied) {
        String name = string(context, "name");
        if (name.equals("-")) name = null;
        Integer count = supplied >= 2 ? optionalInteger(string(context, "count"), true) : null;
        Integer price = supplied >= 3 ? optionalInteger(string(context, "price"), false) : null;
        String description = supplied >= 4 ? description(context) : null;
        if ("-".equals(description)) description = null;
        if (name == null && count == null && price == null && description == null)
            throw new IllegalArgumentException(
                    "没有填写要修改的字段。只改售价可用 /shop admin modify " + id(context) + " - - <售价>");
        checkText(name, description);
        return new ShopCatalog.Change(name, null, count, price, description, null, null);
    }

    static ShopCatalog.Change listing(
            CommandContext<CommandSourceStack> context,
            String description,
            boolean listed,
            int order) {
        String name = string(context, "name");
        checkText(name, description);
        String itemId = item(context);
        return new ShopCatalog.Change(
                name,
                itemId,
                IntegerArgumentType.getInteger(context, "count"),
                IntegerArgumentType.getInteger(context, "price"),
                description,
                listed,
                order,
                itemSpec(context, itemId));
    }

    private static void checkText(String name, String description) {
        if (name != null && (name.isBlank() || name.codePointCount(0, name.length()) > 64))
            throw new IllegalArgumentException("商品名称需要 1 至 64 个字符，中文或带空格的名称请用双引号包住");
        if (description != null && description.codePointCount(0, description.length()) > 512)
            throw new IllegalArgumentException("商品描述最多 512 个字符");
    }

    private static int save(CommandContext<CommandSourceStack> context, boolean update) {
        if (!allow(context)) return 0;
        try {
            var change =
                    listing(
                            context,
                            string(context, "description"),
                            BoolArgumentType.getBool(context, "listed"),
                            IntegerArgumentType.getInteger(context, "order"));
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
                                                fail(
                                                        source,
                                                        "暂时无法确认修改结果，请先用 /shop admin 核对商品，避免重复上架");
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
        var worn = new WornArmor(player::getItemBySlot);
        ContributionRuntime.shop()
                .equip(player.getUUID(), id(context), show)
                .whenCompleteAsync(
                        (item, error) -> {
                            if (player.hasDisconnected()
                                    || source.getServer()
                                                    .getPlayerList()
                                                    .getPlayer(player.getUUID())
                                            != player) return;
                            if (error != null) {
                                fail(source, "外观数据暂时不可用");
                                return;
                            }
                            if (item == null) {
                                fail(
                                        source,
                                        show
                                                ? "请先在 /shop 确认已解锁该款外观"
                                                : "只能隐藏已解锁的展示小物。请在商店选择「还原外观」卸下皮肤");
                                return;
                            }
                            if (item.category().equals("称号"))
                                ContributionRuntime.refreshTitle(player);
                            if (item.skin() && !player.isAlive()) return;
                            String message;
                            if (item.wearable()) {
                                var result =
                                        worn.equip(
                                                item, player::getItemBySlot, player::setItemSlot);
                                if (result.stale()) {
                                    fail(source, "穿戴的装备已变更，请重新换装");
                                    return;
                                }
                                if (result.matched() == 0) {
                                    fail(
                                            source,
                                            item.wings()
                                                    ? ShopSection.WING_GUIDE
                                                    : item.hat()
                                                            ? ShopSection.HAT_GUIDE
                                                            : ShopSection.ARMOR_GUIDE);
                                    return;
                                }
                                player.containerMenu.broadcastChanges();
                                message =
                                        "已为 "
                                                + result.matched()
                                                + " 件穿戴装备换上「"
                                                + item.name()
                                                + "」"
                                                + (result.skipped() == 0
                                                        ? ""
                                                        : "，跳过 " + result.skipped() + " 件不兼容装备");
                            } else {
                                if (item.skin() && !equipHand(source, player, expected, item))
                                    return;
                                message = (show ? "已装备" : "已隐藏") + "「" + item.name() + "」";
                            }
                            source.sendSuccess(() -> Component.literal(message), false);
                            ShopUiNetwork.refresh(source);
                        },
                        source.getServer());
        return 1;
    }

    private static boolean equipHand(
            CommandSourceStack source,
            net.minecraft.server.level.ServerPlayer player,
            ItemStack expected,
            Cosmetic item) {
        ItemStack actual = player.getMainHandItem();
        if (!ItemStack.matches(expected, actual)) {
            fail(source, "主手物品已变更，请重新装备");
            return false;
        }
        if (player.isUsingItem() && player.getUsedItemHand() == InteractionHand.MAIN_HAND) {
            fail(source, "请先停止使用主手物品，再装备外观");
            return false;
        }
        ItemStack updated = Wardrobe.apply(actual, item);
        if (updated.isEmpty()) {
            fail(source, "请在主手持有一件可用的" + item.category());
            return false;
        }
        player.setItemInHand(InteractionHand.MAIN_HAND, updated);
        player.containerMenu.broadcastChanges();
        return true;
    }

    private static int restoreWings(CommandContext<CommandSourceStack> context)
            throws CommandSyntaxException {
        var source = context.getSource();
        var player = source.getPlayerOrException();
        if (!allow(context)) return 0;
        var restored = WingSkins.restore(player.getItemBySlot(EquipmentSlot.CHEST));
        if (restored.isEmpty()) return fail(source, "穿戴的装备没有可还原的鞘翅皮肤");
        player.setItemSlot(EquipmentSlot.CHEST, restored);
        player.containerMenu.broadcastChanges();
        source.sendSuccess(() -> Component.literal("已还原鞘翅外观，保留胸甲皮肤"), false);
        ShopUiNetwork.feedback(source, "已还原鞘翅外观，保留胸甲皮肤");
        return 1;
    }

    private static int restoreWorn(CommandContext<CommandSourceStack> context, boolean headOnly)
            throws CommandSyntaxException {
        var source = context.getSource();
        var player = source.getPlayerOrException();
        if (!allow(context)) return 0;
        var result = WornArmor.restore(headOnly, player::getItemBySlot, player::setItemSlot);
        if (result.matched() == 0) return fail(source, (headOnly ? "头部" : "穿戴栏") + "没有可还原的商店皮肤");
        player.containerMenu.broadcastChanges();
        String message = headOnly ? "已还原头部外观" : "已还原 " + result.matched() + " 件穿戴装备的外观";
        source.sendSuccess(() -> Component.literal(message), false);
        ShopUiNetwork.feedback(source, message);
        return 1;
    }

    private static int restore(CommandContext<CommandSourceStack> context)
            throws CommandSyntaxException {
        var source = context.getSource();
        var player = source.getPlayerOrException();
        if (!allow(context)) return 0;
        if (player.isUsingItem() && player.getUsedItemHand() == InteractionHand.MAIN_HAND)
            return fail(source, "请先停止使用主手物品，再还原外观");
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
                                                        if (!source.getPlayer().hasDisconnected()) {
                                                            source.getPlayer()
                                                                    .openDialog(
                                                                            net.minecraft.core
                                                                                    .Holder.direct(
                                                                                    ShopDialogs
                                                                                            .showcaseDialog(
                                                                                                    name,
                                                                                                    items)));
                                                            cn.contribution.ui.UiPage.SHOWCASE.sent(
                                                                    source.getPlayer().getUUID(),
                                                                    false);
                                                        }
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

    private static int review(CommandContext<CommandSourceStack> context, boolean versioned) {
        return ui(
                context,
                () ->
                        ShopUiNetwork.review(
                                context.getSource(),
                                id(context),
                                IntegerArgumentType.getInteger(context, "quantity"),
                                versioned ? LongArgumentType.getLong(context, "revision") : null));
    }

    private static int pending(
            CommandContext<CommandSourceStack> context, int page, String lookup) {
        var source = context.getSource();
        if (!ShopUiNetwork.admin(source) || !allow(context)) return 0;
        UUID token;
        try {
            token = lookup == null ? null : parseOrder(lookup);
        } catch (IllegalArgumentException bad) {
            return fail(source, "交接号应为完整 UUID");
        }
        ContributionRuntime.deliveries()
                .review(page, token)
                .whenComplete(
                        (message, error) ->
                                source.getServer()
                                        .execute(
                                                () -> {
                                                    if (!ShopUiNetwork.admin(source)) return;
                                                    if (error != null) fail(source, "查询失败，请稍后重试");
                                                    else
                                                        source.sendSuccess(
                                                                () -> Component.literal(message),
                                                                false);
                                                }));
        return 1;
    }

    private static int resolve(CommandContext<CommandSourceStack> context) {
        var source = context.getSource();
        if (!ShopUiNetwork.admin(source) || !allow(context)) return 0;
        UUID token;
        try {
            token = parseOrder(string(context, "handoff"));
        } catch (IllegalArgumentException invalid) {
            return fail(source, "交接号应为完整 UUID");
        }
        int inserted = IntegerArgumentType.getInteger(context, "inserted");
        ContributionRuntime.deliveries()
                .resolve(
                        token,
                        inserted,
                        source.getEntity() instanceof net.minecraft.server.level.ServerPlayer actor
                                ? actor.getUUID().toString()
                                : "console")
                .whenComplete(
                        (message, error) ->
                                source.getServer()
                                        .execute(
                                                () -> {
                                                    if (error != null) {
                                                        fail(source, "核对结果待确认，请先查交付记录");
                                                        return;
                                                    }
                                                    source.sendSuccess(
                                                            () ->
                                                                    Component.literal(
                                                                            "交接号 " + token + "  "
                                                                                    + message),
                                                            true);
                                                }));
        return 1;
    }

    private static int order(CommandContext<CommandSourceStack> context, boolean confirm)
            throws CommandSyntaxException {
        var source = context.getSource();
        var player = source.getPlayerOrException();
        if (!allow(context)) return 0;
        UUID order;
        try {
            order = parseOrder(string(context, "orderId"));
        } catch (IllegalArgumentException invalid) {
            return fail(source, invalid.getMessage());
        }
        if (confirm) return submit(source, player, order, null, 0, true, null);
        ContributionRuntime.shop()
                .orderStatus(player.getUUID(), order)
                .whenComplete(
                        (message, error) ->
                                source.getServer()
                                        .execute(
                                                () -> {
                                                    if (player.hasDisconnected()) return;
                                                    if (error != null) {
                                                        fail(source, "订单查询暂不可用，勿重新下单");
                                                        return;
                                                    }
                                                    source.sendSuccess(
                                                            () ->
                                                                    Component.literal(
                                                                            order + "  " + message),
                                                            false);
                                                    ShopUiNetwork.feedback(source, message);
                                                }));
        return 1;
    }

    private static int buy(
            CommandContext<CommandSourceStack> context, boolean retry, boolean revision)
            throws CommandSyntaxException {
        var player = context.getSource().getPlayerOrException();
        if (!allow(context)) return 0;
        var source = context.getSource();
        final UUID order;
        final String offer;
        int quantity = IntegerArgumentType.getInteger(context, "quantity");
        try {
            order = retry ? parseOrder(string(context, "orderId")) : UUID.randomUUID();
            offer = offerKey(string(context, "offer"));
        } catch (IllegalArgumentException invalid) {
            return fail(source, invalid.getMessage());
        }
        return submit(
                source,
                player,
                order,
                offer,
                quantity,
                retry,
                revision ? LongArgumentType.getLong(context, "revision") : null);
    }

    private static int submit(
            CommandSourceStack source,
            net.minecraft.server.level.ServerPlayer player,
            UUID order,
            String offer,
            int quantity,
            boolean retry,
            Long revision) {
        String retryCommand =
                offer == null ? "/shop confirm " + order : retryCommand(order, offer, quantity);
        source.sendSuccess(
                () ->
                        Component.literal("订单 " + order + "  ")
                                .append(
                                        Component.literal("[查订单]")
                                                .withStyle(
                                                        s ->
                                                                s.withClickEvent(
                                                                        new ClickEvent.RunCommand(
                                                                                "/shop order "
                                                                                        + order))))
                                .append(
                                        Component.literal("  [填入原单重试]")
                                                .withStyle(
                                                        s ->
                                                                s.withClickEvent(
                                                                        new ClickEvent
                                                                                .SuggestCommand(
                                                                                retryCommand)))),
                false);
        var shop = ContributionRuntime.shop();
        var response =
                retry
                        ? shop.retry(player.getUUID(), order, offer, quantity)
                        : shop.purchase(player.getUUID(), offer, quantity, order, revision);
        response.whenComplete(
                (receipt, error) ->
                        source.getServer()
                                .execute(
                                        () -> {
                                            if (error != null) {
                                                fail(
                                                        source,
                                                        "订单结果待确认，请先查 /shop order "
                                                                + order
                                                                + "，勿重复下单");
                                                return;
                                            }
                                            if (!receipt.success()) {
                                                String message = purchaseFailure(receipt.message());
                                                source.sendFailure(Component.literal(message));
                                                ShopUiNetwork.rejected(source, order, message);
                                                return;
                                            }
                                            source.sendSuccess(
                                                    () -> Component.literal(receipt.message()),
                                                    false);
                                            if (!player.hasDisconnected()) {
                                                if (receipt.physical())
                                                    ContributionRuntime.deliveries().claim(player);
                                                ShopUiNetwork.refresh(source);
                                            }
                                        }));
        return 1;
    }

    private static String purchaseFailure(String message) {
        return switch (message) {
            case "商品不存在或已经下架" -> message + "。请在 /shop 查看在售商品编号";
            case "订单 ID 已用于其他请求" -> message + "。请用原玩家、原商品和原份数重试";
            case "购买数量超过上限" -> message + "。请减少份数，实物单笔最多 2304 个，总价最多 2147483647 点";
            case "已拥有该外观，无需重复购买" -> message + "。请在 /shop 选择已拥有的款式";
            default -> message;
        };
    }

    static String retryCommand(UUID order, String offer, int quantity) {
        return "/shop retry " + order + " " + offer + " " + quantity;
    }

    static UUID parseOrder(String value) {
        try {
            UUID order = UUID.fromString(value);
            if (order.toString().equalsIgnoreCase(value)) return order;
        } catch (IllegalArgumentException invalid) {
            // UUID.fromString also accepts shortened groups. Require the exact form displayed.
        }
        throw new IllegalArgumentException("订单号应为完整的 36 位 UUID，请从原订单提示填入重试命令");
    }

    static String offerKey(String value) {
        if (LEGACY_OFFER.matcher(value).matches()) return value;
        // Brigadier permits an explicit plus sign on older positive numeric IDs.
        if (value.startsWith("+") && value.length() <= 64) {
            try {
                if (Long.parseLong(value) > 0) return value;
            } catch (NumberFormatException invalid) {
                // Not a valid numeric ID or legacy alias.
            }
        }
        throw new IllegalArgumentException("请用 /shop 查看商品编号，旧商品可用原有的小写字母、数字、下划线或短横线别名");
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

    private static String itemSpec(CommandContext<CommandSourceStack> context, String itemId) {
        if (handItem(context)) {
            var player = context.getSource().getPlayer();
            if (player == null || player.getMainHandItem().isEmpty())
                throw new IllegalArgumentException("请在主手持有要上架的物品");
            return cn.contribution.shop.ItemStackSpec.serialize(
                    context.getSource().getServer().registryAccess(), player.getMainHandItem());
        }
        // In "put_on item <item>", the literal and the argument are both named "item".
        // Match only the typed node and keep its component suffix byte-for-byte.
        String argument = itemArgumentName(context);
        String raw =
                context.getNodes().stream()
                        .filter(
                                node ->
                                        node.getNode() instanceof ArgumentCommandNode<?, ?>
                                                && node.getNode().getName().equals(argument))
                        .findFirst()
                        .orElseThrow()
                        .getRange()
                        .get(context.getInput());
        int suffix = raw.indexOf('[');
        String spec = suffix < 0 ? itemId : itemId + raw.substring(suffix);
        if (spec.length() > 2048) throw new IllegalArgumentException("物品组件定义最多 2048 个字符");
        try {
            ItemArgument.getItem(context, argument).createItemStack(1);
        } catch (CommandSyntaxException invalid) {
            throw new IllegalArgumentException(invalid.getMessage());
        }
        return spec;
    }

    private static Integer optionalInteger(String value, boolean count) {
        if (value.equals("-")) return null;
        try {
            int parsed = Integer.parseInt(value);
            if (parsed >= 1 && (!count || parsed <= 64)) return parsed;
        } catch (NumberFormatException invalid) {
            // Includes overflow and malformed placeholders.
        }
        throw new IllegalArgumentException(
                (count ? "每份数量应为 1 至 64" : "售价应为 1 至 2147483647") + " 的整数，用 - 保持原值");
    }

    static String description(CommandContext<CommandSourceStack> context) {
        String raw = string(context, "description");
        if (!raw.startsWith("\"")) return raw;
        try {
            StringReader reader = new StringReader(raw);
            String result = reader.readString();
            reader.skipWhitespace();
            if (reader.canRead()) throw new IllegalArgumentException("描述结束引号后不能再填写内容");
            return result;
        } catch (CommandSyntaxException invalid) {
            throw new IllegalArgumentException("描述引号未配对或转义有误，也可直接填写不带引号的多词描述");
        }
    }
}
