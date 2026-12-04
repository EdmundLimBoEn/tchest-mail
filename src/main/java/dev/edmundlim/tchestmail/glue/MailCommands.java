package dev.edmundlim.tchestmail.glue;

import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.context.CommandContext;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import java.util.function.Function;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;

public final class MailCommands {
	private final Function<MinecraftServer, MenuSessions> sessions;

	private MailCommands(Function<MinecraftServer, MenuSessions> sessions) {
		this.sessions = sessions;
	}

	public static void register(CommandDispatcher<CommandSourceStack> dispatcher, Function<MinecraftServer, MenuSessions> sessions) {
		MailCommands commands = new MailCommands(sessions);
		dispatcher.register(Commands.literal("mail")
			.executes(commands::inbox)
			.then(Commands.literal("inbox").executes(commands::inbox))
			.then(Commands.literal("send").then(Commands.argument("player", StringArgumentType.word()).executes(commands::send)))
			.then(Commands.literal("admin").then(Commands.literal("view")
				.then(Commands.argument("player", StringArgumentType.word()).executes(commands::adminView)))));
	}

	private int inbox(CommandContext<CommandSourceStack> context) throws CommandSyntaxException {
		CommandSourceStack source = context.getSource();
		ServerPlayer player = source.getPlayerOrException();
		MenuSessions session = ready(source, player, false);
		if (session == null) return 0;
		return opened(source, session.openInbox(player, player.getUUID(), false));
	}

	private int send(CommandContext<CommandSourceStack> context) throws CommandSyntaxException {
		CommandSourceStack source = context.getSource();
		ServerPlayer player = source.getPlayerOrException();
		MenuSessions session = ready(source, player, false);
		if (session == null) return 0;
		return resolveRecipient(context, player, session, false);
	}

	private int adminView(CommandContext<CommandSourceStack> context) throws CommandSyntaxException {
		CommandSourceStack source = context.getSource();
		ServerPlayer player = source.getPlayerOrException();
		MenuSessions session = ready(source, player, true);
		if (session == null) return 0;
		return resolveRecipient(context, player, session, true);
	}

	private int resolveRecipient(CommandContext<CommandSourceStack> context, ServerPlayer player, MenuSessions session, boolean admin) {
		MinecraftServer server = context.getSource().getServer();
		return PlayerLookup.resolve(server, session.state(), StringArgumentType.getString(context, "player"), recipient -> {
			if (server.getPlayerList().getPlayer(player.getUUID()) != player || player.hasDisconnected()) return 0;
			CommandSourceStack source = player.createCommandSourceStack();
			if (ready(source, player, admin) != session) return 0;
			if (recipient == null) return fail(source, Messages.UNKNOWN_PLAYER);
			if (!admin && recipient.equals(player.getUUID())) return fail(source, Messages.SELF_SEND);
			return opened(source, admin ? session.openInbox(player, recipient, true) : session.openDraft(player, recipient));
		});
	}

	private MenuSessions ready(CommandSourceStack source, ServerPlayer player, boolean admin) {
		if (!AuthGate.allowed(player)) {
			fail(source, Messages.AUTH_REQUIRED);
			return null;
		}
		if (!(admin ? Permissions.admin(source) : Permissions.mail(source))) {
			fail(source, Messages.PERMISSION_DENIED);
			return null;
		}
		MenuSessions session = sessions.apply(source.getServer());
		if (session == null || session.isStopping()) {
			fail(source, Messages.STATE_UNAVAILABLE);
			return null;
		}
		return session;
	}

	private static int opened(CommandSourceStack source, boolean success) {
		return success ? 1 : fail(source, Messages.MENU_OPEN_FAILED);
	}

	private static int fail(CommandSourceStack source, Component message) {
		source.sendFailure(message);
		return 0;
	}
}
