package cn.contribution.command;

import cn.contribution.account.HistoryFilter;

import com.mojang.brigadier.suggestion.SuggestionProvider;
import com.mojang.brigadier.suggestion.SuggestionsBuilder;

import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.SharedSuggestionProvider;

import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/** Server-side Brigadier hints. No account, inventory, world or SQL lookups. */
final class CommandHints {
    private CommandHints() {}

    static SuggestionProvider<CommandSourceStack> choices(String... values) {
        return (context, builder) -> SharedSuggestionProvider.suggest(values, builder);
    }

    static SuggestionProvider<CommandSourceStack> players() {
        return (context, builder) ->
                SharedSuggestionProvider.suggest(
                        context.getSource().getOnlinePlayerNames(), builder);
    }

    static SuggestionProvider<CommandSourceStack> history(boolean legacy) {
        return (context, builder) -> {
            var source = context.getSource();
            boolean admin = ContributionCommands.admin(source);
            String input = builder.getRemaining();
            int next = input.lastIndexOf(' ') + 1;
            var word = builder.createOffset(builder.getStart() + next);
            if (next == 0) {
                if (legacy) suggest(word, "self ");
                if (admin) {
                    suggest(word, "*");
                    for (String name : source.getOnlinePlayerNames()) suggest(word, name);
                }
                if (legacy) return word.buildFuture();
            }
            filters(word, input.substring(0, next), LocalDate.now(ZoneOffset.UTC));
            return word.buildFuture();
        };
    }

    static void filters(SuggestionsBuilder word, String earlier, LocalDate today) {
        Set<String> used = new HashSet<>();
        for (String part : earlier.split("\\s+")) {
            int eq = part.indexOf('=');
            if (eq > 0) used.add(part.substring(0, eq).toLowerCase(Locale.ROOT));
        }
        for (String key : List.of("type", "source", "server", "from", "to")) {
            if (used.contains(key)) continue;
            if (key.equals("type") && word.getRemainingLowerCase().startsWith("type=")) {
                for (String value : HistoryFilter.types()) suggest(word, "type=" + value);
            } else if (key.equals("from") || key.equals("to")) {
                suggest(word, key + "=" + today);
                if (key.equals("from")) suggest(word, "from=" + today.minusDays(6));
            } else suggest(word, key + "=");
        }
    }

    private static void suggest(SuggestionsBuilder builder, String value) {
        if (value.toLowerCase(Locale.ROOT).startsWith(builder.getRemainingLowerCase()))
            builder.suggest(value);
    }
}
