package com.frankloq;

import com.frankloq.reset.RunHistory;
import com.frankloq.reset.WorldResetManager;
import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;

/** Opt-in destructive integration suite. Only runs in the dedicated disposable test run. */
public class ResetIntegration implements ModInitializer {
    private ServerPlayer first, second, rescued;
    private long originalSeed;
    private java.util.UUID offlineId;
    private static final int FINISHED = -1;
    private int stage, ticks;
    private net.minecraft.world.entity.item.ItemEntity dropped;
    private boolean checkedLimbo;

    @Override public void onInitialize() {
        if (!Boolean.getBoolean("hwr.integration")) return;
        ServerLifecycleEvents.SERVER_STARTED.register(server -> {
            check(server.isHardcore(), "Integration world is hardcore");
            originalSeed = server.getWorldGenSettings().options().seed();
            first = ResetAccessorsTest.createPlayer(server.overworld(), java.util.UUID.randomUUID());
            second = ResetAccessorsTest.createPlayer(server.overworld(), java.util.UUID.randomUUID());
            offlineId = java.util.UUID.randomUUID();
            var offline = ResetAccessorsTest.createPlayer(server.overworld(), offlineId);
            offline.getInventory().add(new ItemStack(Items.DIAMOND, 32));
            offline.awardStat(net.minecraft.stats.Stats.JUMP, 9);
            server.getPlayerList().remove(offline);
            first.getInventory().add(new ItemStack(Items.DIAMOND, 32));
            second.getInventory().add(new ItemStack(Items.DIAMOND, 32));
            dropped = new net.minecraft.world.entity.item.ItemEntity(server.overworld(),
                    first.getX(), first.getY(), first.getZ(), new ItemStack(Items.EMERALD));
            dropped.setNeverPickUp();
            check(server.overworld().addFreshEntity(dropped), "Test item added");
            HardcoreWorldReset.reuseSeed = true;
            first.die(first.damageSources().generic());
            second.die(second.damageSources().generic());
            stage = 1;
        });
        ServerTickEvents.END_SERVER_TICK.register(server -> {
            if (stage == 0 || stage == FINISHED) return;
            try {
                if (++ticks > 1200) throw new AssertionError("Reset timed out");
                if (!checkedLimbo && WorldResetManager.isResetting()) {
                    checkedLimbo = true;
                    check(dropped.getRemovalReason() != net.minecraft.world.entity.Entity.RemovalReason.DISCARDED,
                            "Old world entities are kept until the reset has passed its safety checks");
                    run(server, "hwr startTimer 5");
                    var replies = run(server, "hwr stopCountdown");
                    check(replies.stream().anyMatch(reply -> reply.contains("Too late to stop")
                            && reply.contains("timer has been cancelled")), "Late cancellation is reported honestly: " + replies);
                    check(WorldResetManager.isResetting(), "Late cancellation does not interrupt the reset");
                }
                if (WorldResetManager.isResetting() || WorldResetManager.getCurrentTry(server) != stage + 1) return;
                for (var player : java.util.List.of(first, second)) {
                    check(player.level() == server.overworld(), "Player returned to fresh overworld");
                    check(player.getInventory().isEmpty(), "Player inventory cleared");
                    check(!player.isSpectator(), "Player survival restored");
                }
                long seed = server.getWorldGenSettings().options().seed();
                check(checkedLimbo, "Limbo phase was checked");
                if (stage == 1) {
                    check(seed == originalSeed, "Reused seed preserved");
                    var returning = ResetAccessorsTest.createPlayer(server.overworld(), offlineId);
                    check(returning.getInventory().isEmpty(), "Offline inventory reset");
                    check(returning.getStats().getValue(net.minecraft.stats.Stats.CUSTOM.get(net.minecraft.stats.Stats.JUMP)) == 0,
                            "Offline stats reset");
                    check(LimboDimension.teleportToLimbo(returning), "Limbo teleport succeeded");
                    server.getPlayerList().remove(returning);
                    rescued = ResetAccessorsTest.createPlayer(server.overworld(), offlineId);
                    check(rescued.level().dimension().equals(LimboDimension.LIMBO_KEY), "Saved limbo position loaded on reconnect");
                    HardcoreWorldReset.reuseSeed = false;
                    var runs = RunHistory.runs(server);
                    check(runs.size() == 1 && runs.getFirst().number == 1, "First run recorded");
                    check(runs.getFirst().cause.contains("hwr-test") && runs.getFirst().alsoDied.size() == 1, "Both deaths recorded");
                    check(RunHistory.leaderboard(server).size() == 2, "Both players are on the leaderboard");
                    first.die(first.damageSources().generic());
                    stage = 2;
                } else if (stage == 2) {
                    check(seed != originalSeed, "New seed generated");
                    check(rescued.level() == server.overworld() && !rescued.isSpectator(), "Offline limbo player recovered");
                    var board = RunHistory.leaderboard(server);
                    check(board.get(0).count == 2 && board.get(1).count == 1, "Leaderboard counts and order");
                    // The chosen seed must win over reuseSameSeed, and survive a reload of the history file.
                    HardcoreWorldReset.reuseSeed = true;
                    check(run(server, "hwr nextSeed 12345").toString().contains("12345"), "Chosen seed confirmed");
                    check(historyFile(server).contains("\"nextSeed\": 12345"), "Chosen seed saved");
                    // Forget everything held in memory, as a server restart would.
                    WorldResetManager.resetSession();
                    first.die(first.damageSources().generic());
                    stage = 3;
                } else if (stage == 3) {
                    check(seed == 12345, "Chosen seed used");
                    check(RunHistory.nextSeed(server).isEmpty() && !historyFile(server).contains("nextSeed"), "Chosen seed used only once");
                    HardcoreWorldReset.reuseSeed = false;
                    first.die(first.damageSources().generic());
                    stage = 4;
                } else {
                    check(seed != 12345, "Seed is random again after the chosen one");
                    // The countdown and limbo take about nine seconds, which must not count towards a run.
                    check(RunHistory.runs(server).stream().skip(1).allMatch(run -> run.ticks < 100), "Run time stops at the death");
                    check(RunHistory.currentRunTicks(server) < 100, "The new run is timed from its start");
                    var history = run(server, "hwr history");
                    check(history.stream().anyMatch(line -> line.contains("#4") && line.contains("lasted")), "History command: " + history);
                    check(run(server, "hwr history 1").equals(history), "History page argument");
                    check(run(server, "hwr alwaysShowActionBar false").isEmpty(), "True or false argument");
                    var deaths = run(server, "hwr deaths");
                    check(deaths.stream().anyMatch(line -> line.contains("has died") && line.contains("4")), "Deaths command: " + deaths);
                    HardcoreWorldReset.LOGGER.info("History output: {} {}", history, deaths);
                    HardcoreWorldReset.LOGGER.info("HWR INTEGRATION PASS: multiplayer death, limbo, all seed modes, history, offline progress");
                    java.nio.file.Files.writeString(java.nio.file.Path.of("hwr-integration-passed"), "PASS");
                    stage = FINISHED;
                    server.halt(false);
                }
            } catch (Throwable error) {
                HardcoreWorldReset.LOGGER.error("HWR INTEGRATION FAILED", error);
                stage = FINISHED;
                server.halt(false);
            }
        });
    }
    private static String historyFile(net.minecraft.server.MinecraftServer server) throws java.io.IOException {
        return java.nio.file.Files.readString(server.getWorldPath(net.minecraft.world.level.storage.LevelResource.ROOT)
                .resolve("hardcore_history.json"));
    }
    private static java.util.List<String> run(net.minecraft.server.MinecraftServer server, String command) {
        return run(server.createCommandSourceStack(), command);
    }
    static java.util.List<String> run(net.minecraft.commands.CommandSourceStack sender, String command) {
        var replies = new java.util.ArrayList<String>();
        var source = sender.withSource(new net.minecraft.commands.CommandSource() {
            @Override public void sendSystemMessage(net.minecraft.network.chat.Component message) { replies.add(message.getString()); }
            @Override public boolean acceptsSuccess() { return true; }
            @Override public boolean acceptsFailure() { return true; }
            @Override public boolean shouldInformAdmins() { return false; }
        });
        sender.getServer().getCommands().performPrefixedCommand(source, command);
        return replies;
    }
    private static void check(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
    }
}
