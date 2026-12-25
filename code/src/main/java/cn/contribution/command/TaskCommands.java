package cn.contribution.command;

import cn.contribution.task.TaskGoal;
import cn.contribution.ui.TaskDialogs;

import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.brigadier.arguments.LongArgumentType;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import com.mojang.brigadier.context.CommandContext;

import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.network.chat.Component;

import java.util.Arrays;
import java.util.UUID;

/** The same explicit task commands drive chat and vanilla dialogs on both clients. */
public final class TaskCommands {
    private TaskCommands() {}

    public static void register(CommandDispatcher<CommandSourceStack> dispatcher) {
        dispatcher.register(command());
    }

    public static LiteralArgumentBuilder<CommandSourceStack> command() {
        var goals = Arrays.stream(TaskGoal.values()).map(TaskGoal::key).toArray(String[]::new);
        return Commands.literal("task")
                .executes(ctx -> TaskDialogs.open(ctx.getSource()))
                .then(Commands.literal("help").executes(ctx -> help(ctx.getSource())))
                .then(
                        Commands.literal("challenge")
                                .executes(ctx -> TaskDialogs.challenge(ctx.getSource())))
                .then(pages("list", TaskDialogs.Page.LIST))
                .then(pages("mine", TaskDialogs.Page.MINE))
                .then(pages("templates", TaskDialogs.Page.TEMPLATES))
                .then(
                        Commands.literal("detail")
                                .then(
                                        Commands.argument("id", LongArgumentType.longArg())
                                                .executes(
                                                        ctx ->
                                                                TaskDialogs.detail(
                                                                        ctx.getSource(),
                                                                        LongArgumentType.getLong(
                                                                                ctx, "id")))))
                .then(
                        Commands.literal("publish")
                                .then(
                                        Commands.argument("goal", StringArgumentType.word())
                                                .suggests(CommandHints.choices(goals))
                                                .executes(ctx -> publish(ctx, false))
                                                .then(
                                                        Commands.argument(
                                                                        "target",
                                                                        IntegerArgumentType.integer(
                                                                                1, 10000))
                                                                .then(
                                                                        Commands.argument(
                                                                                        "reward",
                                                                                        IntegerArgumentType
                                                                                                .integer(
                                                                                                        5,
                                                                                                        200))
                                                                                .suggests(
                                                                                        CommandHints
                                                                                                .choices(
                                                                                                        "5",
                                                                                                        "10",
                                                                                                        "20",
                                                                                                        "50",
                                                                                                        "100",
                                                                                                        "200"))
                                                                                .executes(
                                                                                        ctx ->
                                                                                                publish(
                                                                                                        ctx,
                                                                                                        true))))))
                .then(
                        Commands.literal("confirm")
                                .then(
                                        Commands.argument("token", StringArgumentType.word())
                                                .executes(TaskCommands::confirm)))
                .then(action("accept", TaskDialogs.Action.ACCEPT))
                .then(action("abandon", TaskDialogs.Action.ABANDON))
                .then(action("cancel", TaskDialogs.Action.CANCEL))
                .then(
                        Commands.literal("collect")
                                .executes(
                                        ctx ->
                                                TaskDialogs.act(
                                                        ctx.getSource(),
                                                        TaskDialogs.Action.COLLECT,
                                                        0)));
    }

    private static LiteralArgumentBuilder<CommandSourceStack> pages(
            String name, TaskDialogs.Page page) {
        return Commands.literal(name)
                .executes(ctx -> TaskDialogs.page(ctx.getSource(), page, 1))
                .then(
                        Commands.argument("page", IntegerArgumentType.integer(1))
                                .executes(
                                        ctx ->
                                                TaskDialogs.page(
                                                        ctx.getSource(),
                                                        page,
                                                        IntegerArgumentType.getInteger(
                                                                ctx, "page"))));
    }

    private static LiteralArgumentBuilder<CommandSourceStack> action(
            String name, TaskDialogs.Action action) {
        return Commands.literal(name)
                .then(
                        Commands.argument("id", LongArgumentType.longArg())
                                .executes(
                                        ctx ->
                                                TaskDialogs.act(
                                                        ctx.getSource(),
                                                        action,
                                                        LongArgumentType.getLong(ctx, "id"))));
    }

    private static int publish(CommandContext<CommandSourceStack> ctx, boolean review) {
        var goal = TaskGoal.find(StringArgumentType.getString(ctx, "goal"));
        if (goal == null) {
            ctx.getSource().sendFailure(Component.literal("没有这个任务模板，请用 /task templates 选择"));
            return 0;
        }
        return review
                ? TaskDialogs.preview(
                        ctx.getSource(),
                        goal,
                        IntegerArgumentType.getInteger(ctx, "target"),
                        IntegerArgumentType.getInteger(ctx, "reward"))
                : TaskDialogs.form(ctx.getSource(), goal);
    }

    private static int confirm(CommandContext<CommandSourceStack> ctx) {
        String value = StringArgumentType.getString(ctx, "token");
        UUID token;
        try {
            token = UUID.fromString(value);
            if (!token.toString().equalsIgnoreCase(value)) throw new IllegalArgumentException();
        } catch (IllegalArgumentException invalid) {
            ctx.getSource().sendFailure(Component.literal("确认码格式有误，请在发布核对页点击确认"));
            return 0;
        }
        return TaskDialogs.confirm(ctx.getSource(), token);
    }

    private static int help(CommandSourceStack source) {
        if (!RequestLimiter.allow(source)) {
            source.sendFailure(Component.literal("操作过快，请稍后再试"));
            return 0;
        }
        boolean console = source.getPlayer() == null;
        var text = Component.literal("▍任务 · 命令帮助").withColor(0x88D9FF);
        if (!console) text.append(Component.literal("   青色查看 · 金色填入").withColor(0xBBBBBB));
        var entries =
                new CommandGuide.Entry[] {
                    new CommandGuide.Entry("任务大厅", "/task", "", false),
                    new CommandGuide.Entry("全服挑战", "/task challenge", "", false),
                    new CommandGuide.Entry("可接任务", "/task list", "[页码]", false),
                    new CommandGuide.Entry("我的任务", "/task mine", "[页码]", false),
                    new CommandGuide.Entry("发布模板", "/task templates", "[页码]", false),
                    new CommandGuide.Entry("查看详情", "/task detail ", "<编号>", true),
                    new CommandGuide.Entry("接取", "/task accept ", "<编号>", true),
                    new CommandGuide.Entry("放弃", "/task abandon ", "<编号>", true),
                    new CommandGuide.Entry("撤回委托", "/task cancel ", "<编号>", true),
                    new CommandGuide.Entry("核对发布", "/task publish ", "<模板> [数量 奖励]", true),
                    new CommandGuide.Entry("领取待收款", "/task collect", "", true)
                };
        for (int i = 0; i < entries.length; i++)
            text.append(console || i % 2 == 0 ? "\n" : "  ·  ").append(entries[i].render(console));
        text.append(
                Component.literal("\n发布须在 5 分钟内点击确认。接取、放弃、撤单与收款命令发送后直接执行。").withColor(0xBBBBBB));
        source.sendSuccess(() -> text, false);
        return 1;
    }
}
