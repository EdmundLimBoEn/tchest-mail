package dev.edmundlim.tchestmail.model;

import java.util.UUID;
import java.util.Objects;

public record Invite(UUID group, UUID player, long expiresAt) {
	public Invite {
		Objects.requireNonNull(group);
		Objects.requireNonNull(player);
	}

	public boolean liveAt(long now) { return now < expiresAt; }
}
