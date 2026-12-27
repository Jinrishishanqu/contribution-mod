package cn.contribution.command;

import cn.contribution.shop.ItemStackSpec;
import cn.contribution.shop.ShopCatalog;

import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.context.CommandContext;
import com.mojang.brigadier.suggestion.Suggestion;

import net.minecraft.SharedConstants;
import net.minecraft.commands.CommandBuildContext;
import net.minecraft.commands.CommandSource;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.data.registries.VanillaRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.server.Bootstrap;
import net.minecraft.server.permissions.PermissionSet;
import net.minecraft.world.flag.FeatureFlags;
import net.minecraft.world.phys.Vec2;
import net.minecraft.world.phys.Vec3;

import java.util.List;
import java.util.UUID;

/**
 * Exercise actual parsed arguments without starting a world, opening a shop or querying a database.
 */
public final class ShopCommandChecks {
    private final CommandDispatcher<CommandSourceStack> dispatcher = new CommandDispatcher<>();
    private final CommandSourceStack source =
            new CommandSourceStack(
                    CommandSource.NULL,
                    Vec3.ZERO,
                    Vec2.ZERO,
                    null,
                    PermissionSet.ALL_PERMISSIONS,
                    Component.literal("test"),
                    null);

    private ShopCommandChecks(CommandBuildContext registry) {
        ContributionCommands.register(dispatcher, registry);
        check(dispatcher.getRoot().getChild("weapon_skin") == null, "removed weapon selector");
    }

    public static void run() throws Exception {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
        var lookup =
                VanillaRegistries.createReloadableLookup(VanillaRegistries.createWorldLookup());
        net.minecraft.core.registries.BuiltInRegistries.DATA_COMPONENT_INITIALIZERS
                .build(lookup)
                .forEach(
                        net.minecraft.core.component.DataComponentInitializers.PendingComponents
                                ::apply);
        var checks =
                new ShopCommandChecks(
                        CommandBuildContext.simple(lookup, FeatureFlags.DEFAULT_FLAGS));
        checks.paths();
        String components = "[item_name='星光之剑',item_model='contribution:weapon_skin/sword']";
        for (String prefix : List.of("shop admin put item ", "shop put_on item ", "shop put_on ")) {
            for (String item : List.of("wooden_sword", "minecraft:wooden_sword")) {
                var context =
                        checks.parse(prefix + item + components + " \"展览用 木剑\" 1 90 \"展示 样品\"");
                var change =
                        ShopCommands.listing(context, ShopCommands.description(context), true, 0);
                check("minecraft:wooden_sword".equals(change.itemId()), "Unqualified item ID");
                check(
                        ("minecraft:wooden_sword" + components).equals(change.itemSpec()),
                        "Item literal shadowed argument");
                check("展示 样品".equals(change.description()), "Quoted description");
                check(
                        !ItemStackSpec.parse(lookup, change.itemSpec()).isEmpty(),
                        "Stored components cannot be read back");
            }
        }
        for (String prefix : List.of("shop admin put hand_item ", "shop put_on hand_item ")) {
            var hand = checks.parse(prefix + "\"测试\" 1 10");
            invalid(() -> ShopCommands.listing(hand, "", true, 0), "主手");
        }
        checks.patches();
        checks.retries();
        checks.completion();
    }

    private void paths() {
        for (String command :
                List.of(
                        "shop",
                        "shop restore",
                        "shop restore head",
                        "shop restore wings",
                        "shop restore worn",
                        "shop admin",
                        "shop admin create",
                        "shop admin edit 7",
                        "shop preview 7",
                        "shop equip 7",
                        "shop hide 7",
                        "shop claim",
                        "shop showcase",
                        "shop admin unlist 7",
                        "shop take_off 7",
                        "shop modify 7",
                        "shop admin modify 7",
                        "shop ui_vanilla",
                        "shop refresh",
                        "shop back",
                        "shop page 0",
                        "shop review 7 1",
                        "shop review 7 64 0",
                        "shop confirm 00000000-0000-0000-0000-000000000001",
                        "shop order 00000000-0000-0000-0000-000000000001",
                        "shop admin resolve 00000000-0000-0000-0000-000000000001 0",
                        "shop buy 7 1 0",
                        "shop buy bread 3",
                        "shop admin publish apple \"上架测试\" 2 10 -1 true \"\"",
                        "shop admin save 7 0 apple \"保存测试\" 2 10 -1 false \"含 空格\"")) {
            parse(command);
        }
        for (String command :
                List.of(
                        "shop buy 7 0",
                        "shop buy 7 65",
                        "shop buy 7 1 -1",
                        "shop admin unlist 0",
                        "shop page -1",
                        "shop admin page -1",
                        "shop admin page 1",
                        "shop review 7 0",
                        "shop review 7 65",
                        "shop confirm 00000000-0000-0000-0000-000000000001 2 3",
                        "shop admin resolve 00000000-0000-0000-0000-000000000001 2305",
                        "shop put_on item apple \"测试\" 1 0",
                        "shop admin put item apple \"测试\" 65 1")) {
            var result = dispatcher.parse(command, source);
            check(
                    result.getReader().canRead() || result.getContext().getCommand() == null,
                    command);
        }
        var update = parse("shop admin save 7 0 apple \"保存测试\" 2 10 -1 false \"含 空格\"");
        var saved = ShopCommands.listing(update, "含 空格", false, -1);
        check(saved.itemSpec().equals("minecraft:apple"), "Editor did not normalize item ID");
        invalid(() -> ShopCommands.listing(update, "x".repeat(513), false, -1), "描述");
    }

    private void patches() {
        for (String prefix : List.of("shop modify 4 ", "shop admin modify 4 ")) {
            var price = ShopCommands.patch(parse(prefix + "- - 35"), 3);
            check(
                    price.equals(new ShopCatalog.Change(null, null, null, 35, null, null, null)),
                    "Price-only patch");
            var clear = ShopCommands.patch(parse(prefix + "- - - \"\""), 4);
            check("".equals(clear.description()), "Empty description must clear the old text");
            var text = ShopCommands.patch(parse(prefix + "\"新 名称\" 64 2147483647 多词 描述"), 4);
            check(
                    text.itemCount() == 64
                            && text.price() == Integer.MAX_VALUE
                            && "多词 描述".equals(text.description()),
                    "Upper bounds and unquoted description");
            invalid(() -> ShopCommands.patch(parse(prefix + "- - - -"), 4), "没有填写");
            invalid(() -> ShopCommands.patch(parse(prefix + "\"   \""), 1), "名称");
            invalid(() -> ShopCommands.patch(parse(prefix + "- - - \"描述\" trailing"), 4), "描述");
            invalid(() -> ShopCommands.patch(parse(prefix + "- - - \"未结束"), 4), "描述");
            for (String count : List.of("0", "-1", "65", "1.5", "bad", "9999999999999")) {
                invalid(() -> ShopCommands.patch(parse(prefix + "- " + count), 2), "数量");
            }
            for (String priceField : List.of("0", "-1", "2.5", "2147483648")) {
                invalid(() -> ShopCommands.patch(parse(prefix + "- - " + priceField), 3), "售价");
            }
        }
    }

    private void retries() {
        UUID id = UUID.fromString("01234567-89ab-cdef-8123-0123456789ab");
        check(
                ShopCommands.parseOrder(id.toString().toUpperCase(java.util.Locale.ROOT))
                        .equals(id),
                "Upper-case UUID");
        for (String bad : List.of("1-2-3-4-5", "wrong", "01234567-89ab-cdef-8123-0123456789a"))
            invalid(() -> ShopCommands.parseOrder(bad), "订单号");
        for (String key :
                List.of(
                        "1",
                        "0002",
                        "bread",
                        "weapon_skin_sword",
                        "gift-3",
                        "fun_sugar_die",
                        "fun_sun_coin",
                        "fun_star_prism",
                        "fun_wind_chime")) {
            parse("shop buy " + key + " 1");
            var ctx =
                    parse(
                            ShopCommands.retryCommand(id, ShopCommands.offerKey(key), 4)
                                    .substring(1));
            check(
                    StringArgumentType.getString(ctx, "orderId").equals(id.toString())
                            && StringArgumentType.getString(ctx, "offer").equals(key)
                            && IntegerArgumentType.getInteger(ctx, "quantity") == 4,
                    "Preserve request fields");
        }
        for (String bad :
                List.of(
                        "",
                        "foo.bar",
                        "a".repeat(65),
                        "bread 3",
                        "minecraft:bread",
                        "fun:sugar_die")) invalid(() -> ShopCommands.offerKey(bad), "商品编号");
    }

    private void completion() throws Exception {
        hints("shop buy 2 ", "1");
        hints("shop page ", "0");
        hints("shop admin modify 5 - ", "-", "1", "64");
        hints("shop modify 5 - - ", "-");
        hints("shop modify 5 - - - ", "-", "\"\"");
        hints("shop admin put hand_item \"商品\" ", "1", "64");
        hints("shop put_on item apple \"商品\" ", "1", "64");
    }

    private void hints(String input, String... expected) throws Exception {
        var found =
                dispatcher
                        .getCompletionSuggestions(dispatcher.parse(input, source))
                        .get()
                        .getList()
                        .stream()
                        .map(Suggestion::getText)
                        .toList();
        for (String hint : expected)
            check(
                    found.contains(hint),
                    "Missing suggestion " + hint + " in " + input + " " + found);
    }

    private CommandContext<CommandSourceStack> parse(String input) {
        var parsed = dispatcher.parse(input, source);
        check(
                !parsed.getReader().canRead() && parsed.getContext().getCommand() != null,
                "Cannot parse " + input);
        return parsed.getContext().build(input);
    }

    private static void invalid(Runnable operation, String hint) {
        try {
            operation.run();
        } catch (IllegalArgumentException e) {
            check(e.getMessage() != null && e.getMessage().contains(hint), "Missing hint " + hint);
            return;
        }
        throw new AssertionError("Expected rejection: " + hint);
    }

    private static void check(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
    }
}
