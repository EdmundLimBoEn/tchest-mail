package dev.edmundlim.tchestmail.glue;

import dev.edmundlim.tchestmail.TChestMail;
import dev.edmundlim.tchestmail.model.MailState;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.function.Function;
import java.util.function.Predicate;
import java.util.function.ToIntFunction;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.players.NameAndId;
import net.minecraft.util.Util;

public final class PlayerLookup {
	private PlayerLookup() {}

	public static int resolve(MinecraftServer server, MailState<?> state, String name, ToIntFunction<UUID> resolved) {
		UUID fast = fastPath(server, state, name);
		if (fast != null) return resolved.applyAsInt(fast);
		boolean offlineMode = !server.usesAuthentication();
		var resolver = server.services().nameToIdCache();
		var players = server.getPlayerList();
		CompletableFuture.supplyAsync(() -> resolve(name, null, null, offlineMode, resolver::get,
				candidate -> players.loadPlayerData(candidate).isPresent()), Util.nonCriticalIoPool())
				.whenComplete((id, error) -> {
					if (!server.isRunning()) return;
					server.execute(() -> {
						if (error != null) TChestMail.LOGGER.warn("Player lookup failed for {}", name, error);
						UUID current = fastPath(server, state, name);
						resolved.applyAsInt(current != null ? current : id);
					});
				});
		return 1;
	}

	private static UUID fastPath(MinecraftServer server, MailState<?> state, String name) {
		ServerPlayer live = server.getPlayerList().getPlayerByName(name);
		return live != null ? live.getUUID() : state.knownPlayer(name);
	}

	static UUID resolve(String name, UUID onlineId, UUID joinedId, boolean offlineMode,
			Function<String, Optional<NameAndId>> resolver, Predicate<NameAndId> hasJoined) {
		if (onlineId != null) return onlineId;
		if (joinedId != null) return joinedId;

		Optional<NameAndId> candidate = resolver.apply(name).filter(hasJoined);
		if (candidate.isPresent()) return candidate.get().id();

		// The vanilla resolver lowercases unknown names, but offline player UUIDs are case-sensitive.
		if (offlineMode) {
			NameAndId offline = NameAndId.createOffline(name);
			if (hasJoined.test(offline)) return offline.id();
		}
		return null;
	}

	public static void joined(ServerPlayer player, MailState<?> state) {
		state.recordPlayer(player.getUUID(), player.getGameProfile().name());
	}
}
