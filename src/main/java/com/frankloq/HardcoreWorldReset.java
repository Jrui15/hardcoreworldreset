package com.frankloq;

import com.frankloq.reset.PlayerRespawner;
import com.frankloq.reset.RunHistory;
import com.frankloq.reset.WorldResetManager;
import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.command.v2.CommandRegistrationCallback;
import net.fabricmc.fabric.api.networking.v1.ServerPlayConnectionEvents;
import static net.minecraft.commands.Commands.literal;

import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.game.ClientboundSetHealthPacket;
import net.minecraft.network.protocol.game.ServerboundClientCommandPacket;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.Level;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import static com.mojang.brigadier.arguments.IntegerArgumentType.integer;
import static com.mojang.brigadier.arguments.IntegerArgumentType.getInteger;
import static net.minecraft.commands.Commands.argument;
import static com.mojang.brigadier.arguments.BoolArgumentType.bool;
import static com.mojang.brigadier.arguments.BoolArgumentType.getBool;

public class HardcoreWorldReset implements ModInitializer {

	public static final String MOD_ID = "hardcoreworldreset";
	public static final Logger LOGGER = LoggerFactory.getLogger(MOD_ID);

	private static boolean resetInProgress = false;
	private static int limboCountdownTicks = -1;
	private static boolean modEnabled = true;
	public static boolean reuseSeed = false; // Reuse the same seed for each reset.
	private static boolean scheduledResetActive = false; // Flag to indicate if a reset is currently scheduled
	private static long scheduledResetTicks = -1; // scheduled reset
	private static int initialScheduledMinutes = -1;// Store the initial minutes for accurate time remaining display
	private static boolean alwaysShowActionBar = false;
	private static int actionBarDisplayTicks = 0; // Tracks the 5-second popup
	private static final java.util.Map<net.minecraft.server.level.ServerPlayer, Integer> rescueQueue = new java.util.HashMap<>();

	private static final java.util.Map<java.util.UUID, GameType> previousModes = new java.util.HashMap<>();

	public static boolean isModEnabled() { return modEnabled; }

	public static boolean cancelCountdown(MinecraftServer server) {
		boolean stopped = false;

		// Stop death countdown
		if (resetInProgress && !WorldResetManager.isResetting()) {
			resetInProgress = false;
			limboCountdownTicks = -1;
			WorldResetManager.unlockCountdown();
			RunHistory.discardPendingDeaths();
            for (ServerPlayer player : server.getPlayerList().getPlayers()) {
                GameType mode = previousModes.remove(player.getUUID());
                if (mode != null) player.setGameMode(mode);
            }
            stopped = true;
		}

		// Stop scheduled countdown
		if (scheduledResetActive || initialScheduledMinutes > 0) {
			scheduledResetActive = false;
			scheduledResetTicks = -1;
			initialScheduledMinutes = -1;
			stopped = true;
		}

		return stopped;
	}

	// Once players are in limbo the reset cannot be cancelled, only a repeating timer can.
	static Component tooLateMessage(boolean timerStopped) {
		return Component.literal("§c[Reset] §7Too late to stop: the world is already being erased."
				+ (timerStopped ? " The repeating timer has been cancelled." : ""));
	}

	@Override
	public void onInitialize() {
		LOGGER.info("HardcoreWorldReset initialized.");
		loadConfig();
        ServerLifecycleEvents.SERVER_STARTING.register(server -> {
            if (java.nio.file.Files.exists(server.getWorldPath(net.minecraft.world.level.storage.LevelResource.ROOT)
                    .resolve("hardcore_reset_in_progress"))) {
                throw new IllegalStateException("An interrupted world reset requires recovery; see docs/26.3-port.md");
            }
        });
		ServerLifecycleEvents.SERVER_STARTED.register(RunHistory::start);
		ServerTickEvents.END_SERVER_TICK.register(this::onServerTick);

		ServerLifecycleEvents.SERVER_STOPPING.register(HardcoreWorldReset::cancelCountdown);

		ServerLifecycleEvents.SERVER_STOPPED.register(server -> {
			WorldResetManager.resetSession();
			resetInProgress = false;
			limboCountdownTicks = -1;
			scheduledResetActive = false;
			scheduledResetTicks = -1;
			initialScheduledMinutes = -1;
			rescueQueue.clear();
            previousModes.clear();
            modEnabled = true;
            actionBarDisplayTicks = 0;
		});

		CommandRegistrationCallback.EVENT.register((dispatcher, registryAccess, environment) -> {
			dispatcher.register(literal("hwr")

					// stopCountdown (Aborts any active reset without turning off the mod)
					.then(literal("stopCountdown")
							.requires(source -> source.permissions().hasPermission(net.minecraft.server.permissions.Permissions.COMMANDS_GAMEMASTER)) // Makes command require op status
							.executes(context -> {
								MinecraftServer server = context.getSource().getServer();
								boolean erasing = WorldResetManager.isResetting();
								boolean stopped = cancelCountdown(server);
								if (erasing) {
									context.getSource().sendFailure(tooLateMessage(stopped));
								} else if (stopped) {
									server.getPlayerList().broadcastSystemMessage(
											Component.literal("§a[Reset] §7Countdown aborted! The world is safe."), false
									);
								} else {
									context.getSource().sendFailure(Component.literal("§c[Reset] §7There is no active countdown to stop!"));
								}
								return 1;
							}))

					// 2. off (Disables the mod and aborts any active reset)
					.then(literal("off")
							.requires(source -> source.permissions().hasPermission(net.minecraft.server.permissions.Permissions.COMMANDS_GAMEMASTER))
							.executes(context -> {
								modEnabled = false;
								MinecraftServer server = context.getSource().getServer();
								boolean erasing = WorldResetManager.isResetting();
								boolean stopped = cancelCountdown(server);

								server.getPlayerList().broadcastSystemMessage(Component.literal(stopped && !erasing
										? "§c[Reset] §7Mod disabled and active reset aborted."
										: "§c[Reset] §7Mod disabled. Deaths will no longer reset the world."), false);
								if (erasing) context.getSource().sendFailure(tooLateMessage(stopped));
								return 1;
							}))

					// 3. on (Enables the mod)
					.then(literal("on")
							.requires(source -> source.permissions().hasPermission(net.minecraft.server.permissions.Permissions.COMMANDS_GAMEMASTER))
							.executes(context -> {
								modEnabled = true;
								context.getSource().getServer().getPlayerList().broadcastSystemMessage(
										Component.literal("§a[Reset] §7Mod enabled. Hardcore resets are active!"), false
								);
								return 1;
							}))
					// 4. startTimer (Sets a timer in minutes)
					.then(literal("startTimer")
							.requires(source -> source.permissions().hasPermission(net.minecraft.server.permissions.Permissions.COMMANDS_GAMEMASTER))
							.then(argument("minutes", integer(1))
									.executes(context -> {
										int mins = getInteger(context, "minutes");

										// Save the initial time into memory
										initialScheduledMinutes = mins;

										// 20 ticks = 1 second. 60 seconds = 1 minute.
										scheduledResetTicks = mins * 60L * 20;
										scheduledResetActive = true;
										actionBarDisplayTicks = 100;

										context.getSource().getServer().getPlayerList().broadcastSystemMessage(
												Component.literal("§e[Reset] §7World reset scheduled for§c " + mins + " §7minutes."), false
										);
										return 1;
									})))
					// 5. Show time remaining on scheduled reset
					.then(literal("timeRemaining")
							.executes(context -> {
								if (scheduledResetActive) {
									long secondsLeft = scheduledResetTicks / 20;
									long mins = secondsLeft / 60;
									secondsLeft = secondsLeft % 60;
									context.getSource().getServer().getPlayerList().broadcastSystemMessage(
											Component.literal("§7Time until scheduled reset: §c" + mins + " §7minute(s) and §c" + secondsLeft + " §7second(s)."), false
									);
								} else {
									context.getSource().getServer().getPlayerList().broadcastSystemMessage(
											Component.literal("§cThere isn't any currently active timer."), false
									);
								}
								return 1;
							}))

					// 6. reuseSameSeed (Toggles on/off the seed reuse feature in-game)
					.then(literal("reuseSameSeed")
							.requires(source -> source.permissions().hasPermission(net.minecraft.server.permissions.Permissions.COMMANDS_GAMEMASTER))
							.then(argument("value", bool())
									.executes(context -> {
										boolean value = getBool(context, "value");

										// 1. Update the live RAM
										reuseSeed = value;

										// 2. Save it permanently to the physical file
										saveConfig();

										context.getSource().getServer().getPlayerList().broadcastSystemMessage(
												Component.literal("§a[Reset] §7reuse-same-seed set to: §e" + value), false
										);
										return 1;
									})))

					// 7. alwaysShowActionBar (Toggles the permanent action bar)
					.then(literal("alwaysShowActionBar")
							.requires(source -> source.permissions().hasPermission(net.minecraft.server.permissions.Permissions.COMMANDS_GAMEMASTER))
							.then(argument("value", bool())
									.executes(context -> {
										boolean value = getBool(context, "value");

										alwaysShowActionBar = value;
										saveConfig();

										context.getSource().getServer().getPlayerList().broadcastSystemMessage(
												Component.literal("§a[Reset] §7always-show-action-bar has been set to: §e" + value), false
										);
										return 1;
									})))

					// 8. Run history, death leaderboard and the seed for the next world
					.then(HistoryCommands.history())
					.then(HistoryCommands.deaths())
					.then(HistoryCommands.nextSeed())
			);
		});

		// Fix for player getting stuck in the Limbo if they leave after the DELETING phase
		ServerPlayConnectionEvents.JOIN.register((handler, sender, server) -> {
			net.minecraft.server.level.ServerPlayer player = handler.player;

			GameType cancelledMode = previousModes.get(player.getUUID());
            if (cancelledMode != null && !resetInProgress && !WorldResetManager.isResetting()) {
                player.setGameMode(cancelledMode);
                previousModes.remove(player.getUUID());
            }
            // Check if the player logging in is trapped in Limbo
			if (player.level().dimension().equals(com.frankloq.LimboDimension.LIMBO_KEY)) {
				// Give blindness so they don't see the void
				player.addEffect(new net.minecraft.world.effect.MobEffectInstance(
						net.minecraft.world.effect.MobEffects.BLINDNESS, 40, 1, false, false, false
				));

				// Add them to the rescue queue with a 20 tick delay
				rescueQueue.put(player, 20);
				HardcoreWorldReset.LOGGER.info("Player " + player.getName().getString() + " detected in Limbo. Rescue arriving in 1 second...");
			}
		});
	}

	private void onServerTick(MinecraftServer server) {
		// Scheduled reset logic
		if (scheduledResetActive && scheduledResetTicks > 0) {
			scheduledResetTicks--;

			// Handle action bar tick countdown (runs every tick)
			if (!alwaysShowActionBar && actionBarDisplayTicks > 0) {
				actionBarDisplayTicks--;
			}

			// Only run checks once per second (every 20 ticks) to save performance
			if ((scheduledResetTicks + 1) % 20 == 0) {
				long secondsLeft = scheduledResetTicks / 20;

				// Warnings
				if (secondsLeft == 600) {
					server.getPlayerList().broadcastSystemMessage(Component.literal("§7The world will be erased in exactly §c10 §7minutes!"), false);
					actionBarDisplayTicks = 120;
				} else if (secondsLeft == 300) {
					server.getPlayerList().broadcastSystemMessage(Component.literal("§7The world will be erased in exactly §c5 §7minutes!"), false);
					actionBarDisplayTicks = 120;
				} else if (secondsLeft == 60) {
					server.getPlayerList().broadcastSystemMessage(Component.literal("§7The world will be erased in exactly §c1 §7minute!"), false);
					actionBarDisplayTicks = 120;
				} else if (secondsLeft <= 5 && secondsLeft > 0) {
					server.getPlayerList().broadcastSystemMessage(Component.literal("§7Erasing in §c" + secondsLeft + "§7..."), false);
				}

				// Action bar timer logic
				if (secondsLeft > 5) {
					if (alwaysShowActionBar || actionBarDisplayTicks > 0) {
						// Calculate minutes and remaining seconds for a clean 00:00 format
						long displayMins = secondsLeft / 60;
						long displaySecs = secondsLeft % 60;
						String timerText = String.format("§eReset in: %02d:%02d", displayMins, displaySecs);

						// Send to every player's Action Bar (the 'true' makes it go above the hotbar)
						for (ServerPlayer p : server.getPlayerList().getPlayers()) {
							p.sendSystemMessage(Component.literal(timerText), true);
						}
					}
				}
			}

			// Trigger Reset
			if (scheduledResetTicks == 0) {
				scheduledResetActive = false;

				// Try to lock the reset (prevents double-resets if someone dies at the exact same millisecond)
				if (WorldResetManager.tryLockCountdown()) {
					executeLimboTeleport(server);
				}
			}
		}

		// Process rescue queue
		if (!rescueQueue.isEmpty() && !WorldResetManager.isResetting()) {
			java.util.Iterator<java.util.Map.Entry<net.minecraft.server.level.ServerPlayer, Integer>> iterator = rescueQueue.entrySet().iterator();

			while (iterator.hasNext()) {
				java.util.Map.Entry<net.minecraft.server.level.ServerPlayer, Integer> entry = iterator.next();
				net.minecraft.server.level.ServerPlayer p = entry.getKey();

				// Decrease timer
				entry.setValue(entry.getValue() - 1);

				if (entry.getValue() <= 0) {
					iterator.remove(); // Remove them from the queue

					if (!p.hasDisconnected()) {
						ServerLevel overworld = server.getLevel(Level.OVERWORLD);
						if (overworld != null) {

                            PlayerRespawner.respawnPlayer(server, p);

							HardcoreWorldReset.LOGGER.info("Successfully rescued & wiped offline player: " + p.getName().getString());
						}
					}
				}
			}
		}

		// Advance the world reset pipeline if it is running
		WorldResetManager.tick(server);

		if (!resetInProgress) {
			return;
		}

		if (limboCountdownTicks > 0) {
			limboCountdownTicks--;

			if (limboCountdownTicks % 20 == 0) {
				int secondsLeft = limboCountdownTicks / 20;
				if (secondsLeft > 0) {
					server.getPlayerList().broadcastSystemMessage(
							Component.literal("§7Erasing the world in §c"
									+ secondsLeft
									+ "§7 second"
									+ (secondsLeft == 1 ? "" : "s")
									+ "..."),
							false
					);
				}
			}

			if (limboCountdownTicks == 0) {
				executeLimboTeleport(server);
			}
		}
	}

	public static void handlePlayerDeath(
			ServerPlayer player,
			DamageSource damageSource) {

		LOGGER.info("Intercepting death for player: {}",
				player.getName().getString());

		// This happens for everyone who dies
		// Restore health server-side
		player.setHealth(player.getMaxHealth());
		player.getFoodData().setFoodLevel(20);
		player.getFoodData().setSaturation(5.0f);

		// Sync health to client
		player.connection.send(
				new ClientboundSetHealthPacket(
						player.getHealth(),
						player.getFoodData().getFoodLevel(),
						player.getFoodData().getSaturationLevel()
				)
		);

		previousModes.putIfAbsent(player.getUUID(), player.gameMode());

		// Switch to spectator
		player.setGameMode(GameType.SPECTATOR);

		MinecraftServer server = player.level().getServer();
		if (server == null) return;

		Component deathMessage = damageSource.getLocalizedDeathMessage(player);
		RunHistory.recordDeath(player, deathMessage.getString());

		if (WorldResetManager.tryLockCountdown()) {

			// Broadcast vanilla death message only for the first player
			server.getPlayerList().broadcastSystemMessage(deathMessage, false);

			resetInProgress = true;
			limboCountdownTicks = 5 * 20;

			server.getPlayerList().broadcastSystemMessage(
					Component.literal("§7Erasing the world in §c5 §7seconds..."),
					false
			);

			LOGGER.info("World reset sequence started. Countdown: 5 seconds.");

		} else {
			// This runs for anyone else who dies while the countdown is already happening
			player.sendSystemMessage(Component.literal("§eA world reset is already in progress. Joining The Limbo..."), false);
		}
	}

	// Outside hardcore, a scheduled reset can catch players on the vanilla death screen.
	// Dead players cannot be teleported, so respawn them as if they had clicked the button.
	static void respawnDeadPlayers(MinecraftServer server) {
		for (ServerPlayer player : java.util.List.copyOf(server.getPlayerList().getPlayers())) {
			if (player.isDeadOrDying()) {
				player.connection.handleClientCommand(new ServerboundClientCommandPacket(
						ServerboundClientCommandPacket.Action.PERFORM_RESPAWN));
			}
		}
	}

	private static void executeLimboTeleport(MinecraftServer server) {
		LOGGER.info("Teleporting all players to Limbo...");

		if (server.getLevel(LimboDimension.LIMBO_KEY) == null) {
            LOGGER.error("Cannot reset: limbo dimension is unavailable");
            cancelCountdown(server);
            WorldResetManager.unlockCountdown();
            return;
        }
        respawnDeadPlayers(server);
        java.util.Map<ServerPlayer, GameType> teleportModes = new java.util.HashMap<>();
        int successCount = 0;
		int failCount = 0;

		for (ServerPlayer player : server.getPlayerList().getPlayers()) {
            teleportModes.put(player, player.gameMode());
            player.closeContainer();
			player.setGameMode(GameType.SPECTATOR);
			boolean success = LimboDimension.teleportToLimbo(player);

			if (success) {
				player.sendSystemMessage(
						Component.literal("§7You have entered The Limbo. Please wait..."),
						false
				);
				successCount++;
			} else {
				failCount++;
			}
		}

		LOGGER.info("Limbo teleport complete. Success: {}, Failed: {}",
				successCount, failCount);

		if (failCount > 0) {
            // Return everyone to a safe overworld spawn; no world has been erased.
            for (ServerPlayer player : teleportModes.keySet()) {
                var world = server.overworld();
                var pos = world.getRespawnData().pos();
                player.teleportTo(world, pos.getX() + 0.5, pos.getY() + 0.1, pos.getZ() + 0.5,
                        java.util.Set.of(), 0, 0, true);
                player.setGameMode(previousModes.getOrDefault(player.getUUID(), teleportModes.get(player)));
            }
            previousModes.clear();
			WorldResetManager.unlockCountdown();
			RunHistory.discardPendingDeaths();
			server.getPlayerList().broadcastSystemMessage(
					Component.literal("§cFailed to teleport all players to Limbo. Check logs."),
					false
			);
			resetInProgress = false;
			limboCountdownTicks = -1;
			return;
		}

		// All players are in Limbo, now begin the actual world reset
		limboCountdownTicks = -1;

		WorldResetManager.beginReset(server);
	}

	// Called by WorldResetManager when all phases are complete
	public static void onResetComplete(MinecraftServer server) {
		LOGGER.info("Reset complete. Respawning all players.");

		// Reset the flag so future deaths trigger a new reset
		resetInProgress = false;

		// Respawn all players into the fresh world
		PlayerRespawner.respawnAllPlayers(server);
        previousModes.clear();

		// Sum up the run that just ended
		server.getPlayerList().broadcastSystemMessage(
				Component.literal(HistoryCommands.describe(RunHistory.runs(server).getLast())), false);

		// Broadcasts the try counter
		server.getPlayerList().broadcastSystemMessage(
				Component.literal("§7Try §c#" + WorldResetManager.getCurrentTry(server)),
				false
		);

		// Restarting the timer
		if (initialScheduledMinutes > 0) {
			// Reset the clock to the maximum time
			scheduledResetTicks = initialScheduledMinutes * 60L * 20;
			scheduledResetActive = true;

			// Show the action bar for 5 seconds when the new loop starts
			actionBarDisplayTicks = 100;

			// Let the players know the clock has started
			server.getPlayerList().broadcastSystemMessage(
					Component.literal("§e[Reset] §7The clock is ticking! Next reset in §c" + initialScheduledMinutes + "§7 minutes."),
					false
			);
		}
	}

	public static void loadConfig() {
		try {
			// This gets the standard .minecraft/config folder
			java.nio.file.Path configDir = net.fabricmc.loader.api.FabricLoader.getInstance().getConfigDir();
			java.nio.file.Files.createDirectories(configDir);
            java.nio.file.Path configFile = configDir.resolve("hardcoreworldreset.properties");
			java.util.Properties props = new java.util.Properties();

			if (java.nio.file.Files.exists(configFile)) {
				// If config exists, read it
				try (java.io.InputStream in = java.nio.file.Files.newInputStream(configFile)) {
					props.load(in);
					String reuse = props.getProperty("reuse-same-seed", "false");
					reuseSeed = Boolean.parseBoolean(reuse);
					String showBar = props.getProperty("always-show-action-bar", "false");
					alwaysShowActionBar = Boolean.parseBoolean(showBar);

					LOGGER.info("Loaded config: reuse-same-seed = " + reuseSeed + ", always-show-action-bar = " + alwaysShowActionBar);
				}
			} else {
				// If it doesn't exist, create it with the default set to false
				props.setProperty("reuse-same-seed", "false");
				try (java.io.OutputStream out = java.nio.file.Files.newOutputStream(configFile)) {
					props.store(out, "Hardcore World Reset Configuration");
					LOGGER.info("Generated default config file.");
				}
			}
		} catch (Exception e) {
			LOGGER.error("Failed to load or generate config file", e);
		}
	}

	public static void saveConfig() {
		try {
			java.nio.file.Path configDir = net.fabricmc.loader.api.FabricLoader.getInstance().getConfigDir();
			java.nio.file.Files.createDirectories(configDir);
            java.nio.file.Path configFile = configDir.resolve("hardcoreworldreset.properties");
			java.util.Properties props = new java.util.Properties();

			props.setProperty("reuse-same-seed", String.valueOf(reuseSeed));
			props.setProperty("always-show-action-bar", String.valueOf(alwaysShowActionBar));

			try (java.io.OutputStream out = java.nio.file.Files.newOutputStream(configFile)) {
				props.store(out, "Hardcore World Reset Configuration");
				LOGGER.info("Saved config: reuse-same-seed = " + reuseSeed);
			}
		} catch (Exception e) {
			LOGGER.error("Failed to save config file!", e);
		}
	}
}
