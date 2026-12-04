package dev.edmundlim.tchestmail.glue;

import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import com.mojang.brigadier.builder.RequiredArgumentBuilder;
import com.mojang.brigadier.context.CommandContext;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import dev.edmundlim.tchestmail.model.Group;
import dev.edmundlim.tchestmail.model.Invite;
import dev.edmundlim.tchestmail.model.MailState;
import java.util.Collection;
import java.util.List;
import java.util.UUID;
import java.util.function.Function;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;

public final class TeamCommands {
	private enum Action { OPEN, INVITE, ACCEPT, LEAVE, KICK, DISBAND }

	private final Function<MinecraftServer, MenuSessions> sessions;

	private TeamCommands(Function<MinecraftServer, MenuSessions> sessions) {
		this.sessions = sessions;
	}

	public static void register(CommandDispatcher<CommandSourceStack> dispatcher, Function<MinecraftServer, MenuSessions> sessions) {
		TeamCommands commands = new TeamCommands(sessions);
		dispatcher.register(Commands.literal("tchest")
			.then(Commands.literal("create").then(Commands.argument("name", StringArgumentType.string())
				.executes(context -> commands.create(context, 27))
				.then(Commands.argument("size", IntegerArgumentType.integer())
					.executes(context -> commands.create(context, IntegerArgumentType.getInteger(context, "size"))))))
			.then(commands.groupCommand("open", Action.OPEN))
			.then(commands.targetCommand("invite", Action.INVITE))
			.then(commands.groupCommand("accept", Action.ACCEPT))
			.then(commands.groupCommand("leave", Action.LEAVE))
			.then(commands.targetCommand("kick", Action.KICK))
			.then(commands.groupCommand("disband", Action.DISBAND))
			.then(Commands.literal("list").executes(commands::list)));
	}

	private LiteralArgumentBuilder<CommandSourceStack> groupCommand(String name, Action action) {
		return Commands.literal(name)
			.executes(context -> execute(context, action, null, null))
			.then(groupArgument().executes(context -> execute(context, action, null, StringArgumentType.getString(context, "group"))));
	}

	private LiteralArgumentBuilder<CommandSourceStack> targetCommand(String name, Action action) {
		return Commands.literal(name)
			.then(Commands.argument("player", StringArgumentType.word())
				.executes(context -> execute(context, action, StringArgumentType.getString(context, "player"), null))
				.then(groupArgument().executes(context -> execute(context, action,
					StringArgumentType.getString(context, "player"), StringArgumentType.getString(context, "group")))));
	}

	private static RequiredArgumentBuilder<CommandSourceStack, String> groupArgument() {
		return Commands.argument("group", StringArgumentType.string());
	}

	private int create(CommandContext<CommandSourceStack> context, int size) throws CommandSyntaxException {
		CommandSourceStack source = context.getSource();
		ServerPlayer player = source.getPlayerOrException();
		MenuSessions session = ready(source, player);
		if (session == null) return 0;
		if (!Permissions.create(source)) return fail(source, Messages.PERMISSION_DENIED);

		String name = StringArgumentType.getString(context, "name");
		MailState.Result result = session.state().create(player.getUUID(), name, size);
		return finish(source, session, result, Messages.GROUP_CREATED);
	}

	private int list(CommandContext<CommandSourceStack> context) throws CommandSyntaxException {
		CommandSourceStack source = context.getSource();
		ServerPlayer player = source.getPlayerOrException();
		MenuSessions session = ready(source, player);
		if (session == null) return 0;
		Collection<Group<ItemStack>> groups = Permissions.admin(source)
			? session.state().groups() : session.state().groupsFor(player.getUUID());
		return succeed(source, Messages.groupList(groups.stream().map(Group::name).toList()));
	}

	private int execute(CommandContext<CommandSourceStack> context, Action action, String targetName, String groupName)
			throws CommandSyntaxException {
		CommandSourceStack source = context.getSource();
		ServerPlayer player = source.getPlayerOrException();
		MenuSessions session = ready(source, player);
		if (session == null) return 0;

		UUID actor = player.getUUID();
		boolean admin = Permissions.admin(source);
		MailState<ItemStack> state = session.state();
		long now = System.currentTimeMillis();

		Group<ItemStack> group;
		if (groupName != null) {
			group = state.group(groupName);
			if (group == null) return fail(source, Messages.result(MailState.Result.NO_GROUP));
		} else {
			List<Group<ItemStack>> candidates = switch (action) {
				case ACCEPT -> state.invitesFor(actor, now).stream().map(Invite::group).map(state::group).toList();
				case INVITE -> state.groupsFor(actor).stream().filter(candidate -> candidate.owner().equals(actor)).toList();
				case KICK, DISBAND -> state.groupsFor(actor).stream().filter(candidate -> admin || candidate.owner().equals(actor)).toList();
				case OPEN -> state.groupsFor(actor);
				case LEAVE -> state.groupsFor(actor).stream().filter(candidate -> !candidate.owner().equals(actor)).toList();
			};
			if (candidates.isEmpty()) {
				return fail(source, Messages.result(action == Action.ACCEPT ? MailState.Result.NO_INVITE : MailState.Result.NO_GROUP));
			}
			if (candidates.size() > 1) return fail(source, Messages.CHOOSE_GROUP);
			group = candidates.getFirst();
		}
		UUID groupId = group.id();

		switch (action) {
			case OPEN -> {
				if (!admin && !group.members().contains(actor)) return fail(source, Messages.result(MailState.Result.NOT_MEMBER));
				if (!session.openGroup(player, group, admin)) return fail(source, Messages.MENU_OPEN_FAILED);
				return 1;
			}
			case ACCEPT -> {
				return finish(source, session, state.accept(actor, groupId, now), Messages.INVITE_ACCEPTED);
			}
			case LEAVE -> {
				MailState.Result result = state.leave(actor, groupId);
				if (result == MailState.Result.OK) session.closeGroup(groupId, actor);
				return finish(source, session, result, Messages.GROUP_LEFT);
			}
			case DISBAND -> {
				boolean nonempty = group.slots().stream().anyMatch(stack -> stack != null && !stack.isEmpty());
				MailState.Result result = state.disband(actor, groupId, admin);
				if (result == MailState.Result.OK) {
					session.closeGroupAll(groupId);
					if (nonempty && !actor.equals(group.owner())) {
						session.notifyPlayer(group.owner(), Messages.groupDisbandedByAdmin(group.name()));
					}
				}
				return finish(source, session, result, Messages.GROUP_DISBANDED);
			}
			case INVITE, KICK -> {
				if (!group.owner().equals(actor) && (action == Action.INVITE || !admin))
					return fail(source, Messages.result(MailState.Result.NOT_OWNER));
				MinecraftServer server = source.getServer();
				return PlayerLookup.resolve(server, state, targetName, target -> {
					if (server.getPlayerList().getPlayer(actor) != player || player.hasDisconnected()) return 0;
					CommandSourceStack current = player.createCommandSourceStack();
					if (ready(current, player) != session) return 0;
					if (target == null) return fail(current, Messages.UNKNOWN_PLAYER);
					if (action == Action.INVITE) {
						MailState.Result result = state.invite(actor, target, groupId, System.currentTimeMillis());
						if (result == MailState.Result.OK) session.notifyPlayer(target, Messages.invited(group.name()));
						return finish(current, session, result, Messages.INVITE_SENT);
					}
					MailState.Result result = state.kick(actor, target, groupId, Permissions.admin(current));
					if (result == MailState.Result.OK) session.closeGroup(groupId, target);
					return finish(current, session, result, Messages.MEMBER_KICKED);
				});
			}
		}
		throw new AssertionError(action);
	}

	private MenuSessions ready(CommandSourceStack source, ServerPlayer player) {
		if (!AuthGate.allowed(player)) {
			fail(source, Messages.AUTH_REQUIRED);
			return null;
		}
		MenuSessions session = sessions.apply(source.getServer());
		if (session == null || session.isStopping()) {
			fail(source, Messages.STATE_UNAVAILABLE);
			return null;
		}
		return session;
	}

	private static int finish(CommandSourceStack source, MenuSessions session, MailState.Result result,
			net.minecraft.network.chat.Component success) {
		if (result != MailState.Result.OK) return fail(source, Messages.result(result));
		session.changed();
		return succeed(source, success);
	}

	private static int fail(CommandSourceStack source, net.minecraft.network.chat.Component message) {
		source.sendFailure(message);
		return 0;
	}

	private static int succeed(CommandSourceStack source, net.minecraft.network.chat.Component message) {
		source.sendSuccess(() -> message, false);
		return 1;
	}
}
