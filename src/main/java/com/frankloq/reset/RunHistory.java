package com.frankloq.reset;

import com.frankloq.HardcoreWorldReset;
import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.storage.LevelResource;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.OptionalLong;
import java.util.UUID;

/** Finished runs, player death counts and the chosen next seed. Stored in the world folder and kept across resets. */
public final class RunHistory {
    private RunHistory() {}

    public static final class Run {
        public int number;
        public long ticks;
        /** Death message of the player who ended the run, or null if the timer ended it. */
        public String cause;
        public List<String> alsoDied = new ArrayList<>();
    }

    public static final class PlayerDeaths {
        public String name;
        public int count;
    }

    private static final class Data {
        long runStartedAt;
        Long nextSeed;
        List<Run> runs = new ArrayList<>();
        Map<String, PlayerDeaths> deaths = new LinkedHashMap<>();
    }

    private static final String FILE_NAME = "hardcore_history.json";
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();
    private static Data data;

    // Deaths in the current countdown. They only count once the world is actually erased.
    private static final Map<UUID, String> pendingDeaths = new LinkedHashMap<>();
    private static String pendingCause;
    private static long pendingEnd;

    private static Data data(MinecraftServer server) {
        if (data == null) data = load(server);
        return data;
    }

    private static Data load(MinecraftServer server) {
        Path file = file(server);
        if (Files.exists(file)) {
            try {
                Data loaded = GSON.fromJson(Files.readString(file), Data.class);
                if (loaded == null || loaded.runs == null || loaded.deaths == null) throw new IOException("Incomplete history file");
                return loaded;
            } catch (IOException | RuntimeException e) {
                HardcoreWorldReset.LOGGER.error("Unable to read {}; starting a new history", file, e);
                try {
                    Files.move(file, file.resolveSibling(FILE_NAME + ".corrupt"), StandardCopyOption.REPLACE_EXISTING);
                } catch (IOException moveError) {
                    HardcoreWorldReset.LOGGER.error("Unable to keep a copy of the unreadable history", moveError);
                }
            }
        }
        Data fresh = new Data();
        // The start of a run already under way on a later try is unknown, so time it from now.
        fresh.runStartedAt = WorldResetManager.getCurrentTry(server) == 1 ? 0 : gameTime(server);
        save(server, fresh);
        return fresh;
    }

    private static Path file(MinecraftServer server) {
        return server.getWorldPath(LevelResource.ROOT).resolve(FILE_NAME);
    }

    // History must never interrupt a reset, so failures are only logged.
    private static boolean save(MinecraftServer server, Data value) {
        Path file = file(server);
        Path temporary = file.resolveSibling(FILE_NAME + ".tmp");
        try {
            Files.writeString(temporary, GSON.toJson(value));
            Files.move(temporary, file, StandardCopyOption.REPLACE_EXISTING);
            return true;
        } catch (IOException e) {
            HardcoreWorldReset.LOGGER.error("Unable to save run history", e);
            return false;
        }
    }

    // Total time the world has been played. Unlike the daytime clock, it is not changed by resets.
    private static long gameTime(MinecraftServer server) {
        return server.overworld().getLevelData().getGameTime();
    }

    public static void start(MinecraftServer server) { data(server); }

    static void resetSession() {
        data = null;
        discardPendingDeaths();
    }

    public static void recordDeath(ServerPlayer player, String deathMessage) {
        if (WorldResetManager.isResetting()) return;
        if (pendingDeaths.isEmpty()) {
            pendingCause = deathMessage;
            pendingEnd = gameTime(player.level().getServer());
        }
        pendingDeaths.putIfAbsent(player.getUUID(), player.getName().getString());
    }

    public static void discardPendingDeaths() {
        pendingDeaths.clear();
        pendingCause = null;
    }

    /** Stores the run that has just been erased and starts timing the next one. */
    static void finishRun(MinecraftServer server, int number) {
        Data current = data(server);
        long now = gameTime(server);
        Run run = new Run();
        run.number = number;
        run.ticks = Math.max(0, (pendingDeaths.isEmpty() ? now : pendingEnd) - current.runStartedAt);
        run.cause = pendingCause;
        pendingDeaths.values().stream().skip(1).forEach(run.alsoDied::add);
        pendingDeaths.forEach((id, name) -> {
            PlayerDeaths entry = current.deaths.computeIfAbsent(id.toString(), key -> new PlayerDeaths());
            entry.name = name;
            entry.count++;
        });
        current.runs.add(run);
        current.runStartedAt = now;
        discardPendingDeaths();
        save(server, current);
    }

    /** Finished runs, oldest first. */
    public static List<Run> runs(MinecraftServer server) { return List.copyOf(data(server).runs); }

    public static Optional<Run> bestRun(MinecraftServer server) {
        return data(server).runs.stream().max(Comparator.comparingLong(run -> run.ticks));
    }

    public static long currentRunTicks(MinecraftServer server) {
        return Math.max(0, gameTime(server) - data(server).runStartedAt);
    }

    /** Players with the most deaths first. */
    public static List<PlayerDeaths> leaderboard(MinecraftServer server) {
        return data(server).deaths.values().stream()
                .sorted(Comparator.comparingInt((PlayerDeaths entry) -> entry.count).reversed()
                        .thenComparing(entry -> entry.name, String.CASE_INSENSITIVE_ORDER))
                .toList();
    }

    public static OptionalLong nextSeed(MinecraftServer server) {
        Long seed = data(server).nextSeed;
        return seed == null ? OptionalLong.empty() : OptionalLong.of(seed);
    }

    /** Returns false if the choice could not be saved and would be lost on restart. */
    public static boolean setNextSeed(MinecraftServer server, OptionalLong seed) {
        Data current = data(server);
        current.nextSeed = seed.isPresent() ? seed.getAsLong() : null;
        return save(server, current);
    }

    /** Returns the chosen seed and forgets it, so it applies to one world. finishRun saves the change. */
    static OptionalLong takeNextSeed(MinecraftServer server) {
        OptionalLong seed = nextSeed(server);
        data(server).nextSeed = null;
        return seed;
    }
}
