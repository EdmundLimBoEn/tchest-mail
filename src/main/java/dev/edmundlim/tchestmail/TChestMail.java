package dev.edmundlim.tchestmail;

import dev.edmundlim.tchestmail.glue.BoundBlocks;
import dev.edmundlim.tchestmail.glue.MailCommands;
import dev.edmundlim.tchestmail.glue.MenuSessions;
import dev.edmundlim.tchestmail.glue.TeamCommands;
import dev.edmundlim.tchestmail.persistence.MailSavedData;
import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.command.v2.CommandRegistrationCallback;
import net.fabricmc.fabric.api.entity.event.v1.ServerPlayerEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.fabricmc.fabric.api.networking.v1.ServerPlayConnectionEvents;
import net.minecraft.server.MinecraftServer;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

public class TChestMail implements ModInitializer {
	public static final String MOD_ID = "tchestmail";
	public static final Logger LOGGER = LoggerFactory.getLogger(MOD_ID);
	private static final Map<MinecraftServer, MenuSessions> SESSIONS = new ConcurrentHashMap<>();

	public static MenuSessions sessions(MinecraftServer server) {
		return SESSIONS.get(server);
	}

	@Override
	public void onInitialize() {
		CommandRegistrationCallback.EVENT.register((dispatcher, context, selection) -> {
			TeamCommands.register(dispatcher, TChestMail::sessions);
			MailCommands.register(dispatcher, TChestMail::sessions);
		});
		ServerLifecycleEvents.SERVER_STARTED.register(server -> {
			MailSavedData data = MailSavedData.load(server);
			if (data != null) SESSIONS.put(server, new MenuSessions(server, data));
		});
		ServerPlayConnectionEvents.JOIN.register((listener, sender, server) -> {
			MenuSessions sessions = sessions(server);
			if (sessions != null) sessions.join(listener.player);
		});
		ServerPlayerEvents.LEAVE.register(player -> {
			MenuSessions sessions = sessions(player.level().getServer());
			if (sessions != null) sessions.leave(player);
		});
		ServerPlayConnectionEvents.DISCONNECT.register((listener, server) -> {
			MenuSessions sessions = sessions(server);
			if (sessions != null) sessions.disconnect(listener.player);
		});
		ServerTickEvents.END_SERVER_TICK.register(server -> {
			MenuSessions sessions = sessions(server);
			if (sessions != null) sessions.tick();
		});
		ServerLifecycleEvents.SERVER_STOPPING.register(server -> {
			MenuSessions sessions = sessions(server);
			if (sessions != null) sessions.stop();
		});
		ServerLifecycleEvents.SERVER_STOPPED.register(SESSIONS::remove);
		BoundBlocks.register();
	}
}
