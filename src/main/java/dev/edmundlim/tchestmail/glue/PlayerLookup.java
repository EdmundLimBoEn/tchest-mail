package dev.edmundlim.tchestmail.glue;

import dev.edmundlim.tchestmail.model.MailState;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Function;
import java.util.function.Predicate;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.players.NameAndId;

public final class PlayerLookup {
	private PlayerLookup() {}

	public static UUID resolve(MinecraftServer server, MailState<?> state, String name) {
		ServerPlayer live = server.getPlayerList().getPlayerByName(name);
		UUID onlineId = live == null ? null : live.getUUID();
		return resolve(name, onlineId, state.knownPlayer(name), !server.usesAuthentication(),
			server.services().nameToIdCache()::get,
			candidate -> server.getPlayerList().loadPlayerData(candidate).isPresent());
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
