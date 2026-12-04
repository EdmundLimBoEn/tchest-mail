package dev.edmundlim.tchestmail.glue;

import static org.junit.jupiter.api.Assertions.*;
import java.util.Optional;
import java.util.UUID;
import net.minecraft.server.players.NameAndId;
import org.junit.jupiter.api.Test;

class PlayerLookupTest {
	@Test
	void offlineLookupRejectsSynthesizedUuidForNeverJoinedPlayer() {
		assertNull(PlayerLookup.resolve("NeverJoined", null, null, true,
			name -> Optional.of(NameAndId.createOffline(name)), candidate -> false));
	}

	@Test
	void preInstallationOfflinePlayerCanBeFoundAfterCacheExpiry() {
		NameAndId savedPlayer = NameAndId.createOffline("OfflinePlayer");
		assertEquals(savedPlayer.id(), PlayerLookup.resolve("OfflinePlayer", null, null, true,
			name -> Optional.of(NameAndId.createOffline(name.toLowerCase(java.util.Locale.ROOT))),
			candidate -> savedPlayer.id().equals(candidate.id())));
	}

	@Test
	void resolverCandidateWithPriorPlayerDataCanReceiveMail() {
		NameAndId savedPlayer = new NameAndId(UUID.randomUUID(), "OfflinePlayer");
		assertEquals(savedPlayer.id(), PlayerLookup.resolve("OfflinePlayer", null, null, false,
			name -> Optional.of(savedPlayer), candidate -> savedPlayer.id().equals(candidate.id())));
	}

	@Test
	void currentOnlineIdentityTakesPrecedenceOverStaleJoinedName() {
		UUID current = UUID.randomUUID();
		UUID stale = UUID.randomUUID();
		assertEquals(current, PlayerLookup.resolve("RenamedPlayer", current, stale, false,
			name -> fail("Online resolution must not look up profiles"), candidate -> fail("Online resolution must not read player data")));
		assertEquals(stale, PlayerLookup.resolve("RenamedPlayer", null, stale, false,
			name -> fail("Joined resolution must not look up profiles"), candidate -> fail("Joined resolution must not read player data")));
	}
}
