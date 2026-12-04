package dev.edmundlim.tchestmail.glue;

import dev.edmundlim.tchestmail.model.MailState;
import java.util.UUID;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;

public final class PlayerLookup {
	private PlayerLookup() {}

	public static UUID resolve(MinecraftServer server, MailState<?> state, String name) {
		ServerPlayer live = server.getPlayerList().getPlayerByName(name);
		return live != null ? live.getUUID() : state.knownPlayer(name);
	}
}
