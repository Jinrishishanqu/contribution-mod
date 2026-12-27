package cn.contribution.raid;

import com.mojang.brigadier.CommandDispatcher;

import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.server.level.ServerPlayer;

public final class RaidCommands {
    private RaidCommands() {}

    public static void register(CommandDispatcher<CommandSourceStack> dispatcher) {
        dispatcher.register(
                Commands.literal("raid")
                        .requires(
                                s ->
                                        RaidEngine.current() != null
                                                && s.getEntity() instanceof ServerPlayer)
                        .executes(
                                ctx -> {
                                    RaidEngine.current()
                                            .show(ctx.getSource().getPlayerOrException(), false);
                                    return 1;
                                })
                        .then(
                                Commands.literal("vanilla")
                                        .executes(
                                                ctx -> {
                                                    RaidEngine.current()
                                                            .show(
                                                                    ctx.getSource()
                                                                            .getPlayerOrException(),
                                                                    true);
                                                    return 1;
                                                })));
    }
}
