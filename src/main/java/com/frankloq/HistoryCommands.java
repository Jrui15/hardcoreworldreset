package com.frankloq;

import com.frankloq.reset.RunHistory;
import com.frankloq.reset.WorldResetManager;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.permissions.PermissionCheck;
import net.minecraft.server.permissions.PermissionProviderCheck;
import net.minecraft.server.permissions.Permissions;
import net.minecraft.world.level.levelgen.WorldOptions;

import java.util.OptionalLong;
import java.util.function.Predicate;

import static com.mojang.brigadier.arguments.IntegerArgumentType.getInteger;
import static com.mojang.brigadier.arguments.StringArgumentType.getString;
import static net.minecraft.commands.Commands.argument;
import static net.minecraft.commands.Commands.literal;

/** /hwr history, /hwr deaths and /hwr nextSeed. */
final class HistoryCommands {
    static final Predicate<CommandSourceStack> OPERATOR =
            new PermissionProviderCheck<>(new PermissionCheck.Require(Permissions.COMMANDS_GAMEMASTER));
    private static final int PAGE_SIZE = 8;

    private HistoryCommands() {}

    static LiteralArgumentBuilder<CommandSourceStack> history() {
        return literal("history")
                .executes(context -> showHistory(context.getSource(), 1))
                .then(argument("page", CommandSupport.positiveInteger())
                        .executes(context -> showHistory(context.getSource(), getInteger(context, "page"))));
    }

    static LiteralArgumentBuilder<CommandSourceStack> deaths() {
        return literal("deaths")
                .executes(context -> showDeaths(context.getSource(), 1))
                .then(argument("page", CommandSupport.positiveInteger())
                        .executes(context -> showDeaths(context.getSource(), getInteger(context, "page"))));
    }

    static LiteralArgumentBuilder<CommandSourceStack> nextSeed() {
        return literal("nextSeed")
                .requires(CommandSupport.rule(HistoryCommands::canChooseSeed))
                .executes(context -> {
                    OptionalLong seed = RunHistory.nextSeed(context.getSource().getServer());
                    reply(context.getSource(), seed.isPresent()
                            ? "§a[Reset] §7The next world will use seed §e" + seed.getAsLong()
                            : "§a[Reset] §7No seed is chosen. The next world will use "
                                    + (HardcoreWorldReset.reuseSeed ? "the current seed again." : "a random seed."));
                    return 1;
                })
                .then(literal("clear").executes(context -> chooseSeed(context.getSource(), OptionalLong.empty())))
                .then(argument("seed", CommandSupport.text())
                        .executes(context -> {
                            // Same rules as the world creation screen: numbers are used as they are, text is hashed.
                            OptionalLong seed = WorldOptions.parseSeed(getString(context, "seed"));
                            if (seed.isEmpty()) {
                                context.getSource().sendFailure(Component.literal("§c[Reset] §7Enter a seed."));
                                return 0;
                            }
                            return chooseSeed(context.getSource(), seed);
                        }));
    }

    // Minecraft always turns commands off in singleplayer hardcore worlds, so their owner is never an operator.
    private static boolean canChooseSeed(CommandSourceStack source) {
        var player = source.getPlayer();
        return OPERATOR.test(source)
                || player != null && source.getServer().isSingleplayerOwner(player.nameAndId());
    }

    private static int chooseSeed(CommandSourceStack source, OptionalLong seed) {
        boolean saved = RunHistory.setNextSeed(source.getServer(), seed);
        // Only the operator sees this, so the seed is not given away to every player.
        reply(source, seed.isPresent()
                ? "§a[Reset] §7The next world will use seed §e" + seed.getAsLong() + "§7. It is used once."
                : "§a[Reset] §7The chosen seed has been cleared.");
        if (!saved) source.sendFailure(Component.literal("§c[Reset] §7This could not be saved and will be lost if the server restarts."));
        return 1;
    }

    private static int showHistory(CommandSourceStack source, int page) {
        MinecraftServer server = source.getServer();
        var runs = RunHistory.runs(server).reversed();
        int pages = Math.max(1, (runs.size() + PAGE_SIZE - 1) / PAGE_SIZE);
        if (page > pages) return noSuchPage(source, pages);
        reply(source, "§6Run history §7(page " + page + " of " + pages + ")");
        reply(source, "§7Try §c#" + WorldResetManager.getCurrentTry(server) + "§7: §e"
                + formatDuration(RunHistory.currentRunTicks(server)) + " §7so far");
        runs.stream().skip((page - 1L) * PAGE_SIZE).limit(PAGE_SIZE).forEach(run -> reply(source, describe(run)));
        RunHistory.bestRun(server).ifPresent(best -> reply(source, "§6Best: §7Try §c#" + best.number
                + "§7, §e" + formatDuration(best.ticks)));
        return 1;
    }

    private static int showDeaths(CommandSourceStack source, int page) {
        var board = RunHistory.leaderboard(source.getServer());
        if (board.isEmpty()) {
            reply(source, "§7Nobody has ended a run yet.");
            return 1;
        }
        int pages = (board.size() + PAGE_SIZE - 1) / PAGE_SIZE;
        if (page > pages) return noSuchPage(source, pages);
        reply(source, "§6Death leaderboard §7(page " + page + " of " + pages + ")");
        int first = (page - 1) * PAGE_SIZE;
        for (int i = first; i < Math.min(board.size(), first + PAGE_SIZE); i++) {
            reply(source, "§7" + (i + 1) + ". " + describe(board.get(i)));
        }
        return 1;
    }

    private static int noSuchPage(CommandSourceStack source, int pages) {
        source.sendFailure(Component.literal("§c[Reset] §7There " + (pages == 1 ? "is only 1 page." : "are only " + pages + " pages.")));
        return 0;
    }

    private static void reply(CommandSourceStack source, String text) {
        source.sendSuccess(() -> Component.literal(text), false);
    }

    static String describe(RunHistory.Run run) {
        return "§7Try §c#" + run.number + "§7 lasted §e" + formatDuration(run.ticks) + "§7. "
                + (run.cause == null ? "Ended by the timer" : run.cause)
                + (run.alsoDied.isEmpty() ? "" : " (also died: " + String.join(", ", run.alsoDied) + ")");
    }

    static String describe(RunHistory.PlayerDeaths entry) {
        return "§f" + entry.name + " §7has died §c" + entry.count + " §7time" + (entry.count == 1 ? "" : "s");
    }

    static String formatDuration(long ticks) {
        long seconds = ticks / 20;
        long hours = seconds / 3600;
        long minutes = seconds / 60 % 60;
        if (hours > 0) return hours + "h " + minutes + "m";
        return minutes > 0 ? minutes + "m " + seconds % 60 + "s" : seconds + "s";
    }
}
