package com.frankloq.reset;

import com.frankloq.mixin.MinecraftServerAccessor;
import com.frankloq.mixin.ServerLevelAccessor;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.biome.BiomeManager;
import net.minecraft.world.level.dimension.LevelStem;
import net.minecraft.world.level.storage.ServerLevelData;

/** Creates replacement levels on Minecraft 26.3. Each supported version has its own copy of this class. */
final class LevelFactory {
    private LevelFactory() {}

    /** The server's world generation settings must already hold the new seed. */
    static ServerLevel create(MinecraftServer server, ResourceKey<Level> key, LevelStem stem, ServerLevel old) {
        MinecraftServerAccessor access = (MinecraftServerAccessor) server;
        return new ServerLevel(server, access.hwr$executor(), access.hwr$storage(),
                (ServerLevelData) old.getLevelData(), key, stem, server.getWorldData().isDebugWorld(),
                BiomeManager.obfuscateSeed(server.getWorldGenSettings().options().seed()),
                ((ServerLevelAccessor) old).hwr$customSpawners(), key.equals(Level.OVERWORLD));
    }
}
