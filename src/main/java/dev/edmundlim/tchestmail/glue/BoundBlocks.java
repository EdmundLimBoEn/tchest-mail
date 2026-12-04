package dev.edmundlim.tchestmail.glue;

import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import dev.edmundlim.tchestmail.TChestMail;
import dev.edmundlim.tchestmail.model.Group;
import dev.edmundlim.tchestmail.model.MailState;
import dev.edmundlim.tchestmail.persistence.BindingSavedData;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import net.fabricmc.fabric.api.command.v2.CommandRegistrationCallback;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.fabricmc.fabric.api.event.player.PlayerBlockBreakEvents;
import net.fabricmc.fabric.api.event.player.UseBlockCallback;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.core.BlockPos;
import net.minecraft.core.GlobalPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;

public final class BoundBlocks {
	private final Map<MinecraftServer, BindingSavedData> stores = new HashMap<>();

	private BoundBlocks() {}

	public static void register() {
		BoundBlocks blocks = new BoundBlocks();
		CommandRegistrationCallback.EVENT.register((dispatcher, context, selection) ->
			dispatcher.register(Commands.literal("tchest")
				.then(Commands.literal("bind")
					.executes(ctx -> blocks.edit(ctx.getSource(), true, null))
					.then(Commands.argument("group", StringArgumentType.string())
						.executes(ctx -> blocks.edit(ctx.getSource(), true, StringArgumentType.getString(ctx, "group")))))
				.then(Commands.literal("unbind").executes(ctx -> blocks.edit(ctx.getSource(), false, null)))));
		ServerLifecycleEvents.SERVER_STARTED.register(server -> {
			BindingSavedData data = BindingSavedData.load(server);
			if (data != null) blocks.stores.put(server, data);
		});
		ServerLifecycleEvents.SERVER_STOPPED.register(blocks.stores::remove);
		ServerTickEvents.END_SERVER_TICK.register(blocks::tick);
		PlayerBlockBreakEvents.AFTER.register((level, player, pos, state, entity) -> {
			if (level instanceof ServerLevel world) {
				BindingSavedData data = blocks.stores.get(world.getServer());
				if (data != null) data.unbind(location(world, pos));
			}
		});
		UseBlockCallback.EVENT.register((player, level, hand, hit) ->
			player instanceof ServerPlayer serverPlayer && level instanceof ServerLevel world
				? blocks.use(serverPlayer, world, hand, hit) : InteractionResult.PASS);
	}

	private void tick(MinecraftServer server) {
		BindingSavedData data = stores.get(server);
		MenuSessions sessions = TChestMail.sessions(server);
		if (data == null || sessions == null) return;
		data.prune(id -> sessions.state().group(id) != null, location -> {
			ServerLevel level = server.getLevel(location.dimension());
			return level != null && level.isLoaded(location.pos()) ? blockId(level, location.pos()) : null;
		});
		if (data.isDirty()) server.overworld().getDataStorage().scheduleSave();
	}

	private int edit(CommandSourceStack source, boolean bind, String name) throws CommandSyntaxException {
		ServerPlayer player = source.getPlayerOrException();
		if (!AuthGate.allowed(player)) return fail(source, Messages.AUTH_REQUIRED);
		if (player.isSpectator()) return fail(source, Messages.PERMISSION_DENIED);
		MenuSessions sessions = TChestMail.sessions(source.getServer());
		BindingSavedData data = stores.get(source.getServer());
		if (sessions == null) return fail(source, Messages.STATE_UNAVAILABLE);
		if (data == null) return fail(source, Messages.BINDINGS_UNAVAILABLE);
		if (!(player.pick(player.blockInteractionRange(), 1.0f, false) instanceof BlockHitResult hit)
			|| hit.getType() != HitResult.Type.BLOCK) return fail(source, Messages.BIND_TARGET_REQUIRED);
		ServerLevel level = player.level();
		GlobalPos location = location(level, hit.getBlockPos());
		Identifier block = blockId(level, location.pos());
		MailState<ItemStack> state = sessions.state();
		boolean admin = Permissions.admin(source);
		var existing = data.resolve(location, block, id -> state.group(id) != null);
		if (!bind) {
			if (existing == null) return fail(source, Messages.NOT_BOUND);
			if (!admin && !state.group(existing.group()).owner().equals(player.getUUID()))
				return fail(source, Messages.result(MailState.Result.NOT_OWNER));
			data.unbind(location);
			return succeed(source, Messages.BLOCK_UNBOUND);
		}
		if (!BindingSavedData.bindable(block)) return fail(source, Messages.BIND_TARGET_INVALID);
		Group<ItemStack> group;
		if (name == null) {
			List<Group<ItemStack>> candidates = state.groupsFor(player.getUUID()).stream()
				.filter(candidate -> admin || candidate.owner().equals(player.getUUID())).toList();
			if (candidates.isEmpty()) return fail(source, Messages.result(MailState.Result.NO_GROUP));
			if (candidates.size() > 1) return fail(source, Messages.CHOOSE_GROUP);
			group = candidates.getFirst();
		} else {
			group = state.group(name);
			if (group == null) return fail(source, Messages.result(MailState.Result.NO_GROUP));
		}
		if (!admin && !group.owner().equals(player.getUUID())) return fail(source, Messages.result(MailState.Result.NOT_OWNER));
		if (!data.bind(location, block, group.id())) return fail(source, Messages.ALREADY_BOUND);
		return succeed(source, Messages.BLOCK_BOUND);
	}

	private InteractionResult use(ServerPlayer player, ServerLevel level, InteractionHand hand, BlockHitResult hit) {
		BindingSavedData data = stores.get(level.getServer());
		if (data == null) return InteractionResult.PASS;
		MenuSessions sessions = TChestMail.sessions(level.getServer());
		GlobalPos location = location(level, hit.getBlockPos());
		Identifier block = blockId(level, location.pos());
		var binding = data.resolve(location, block, id -> sessions == null || sessions.state().group(id) != null);
		if (binding == null || !BindingSavedData.bindable(block)) return InteractionResult.PASS;
		if (hand != InteractionHand.MAIN_HAND) return InteractionResult.FAIL;
		if (player.isSpectator()) return denied(player, Messages.PERMISSION_DENIED);
		if (!AuthGate.allowed(player)) return denied(player, Messages.AUTH_REQUIRED);
		if (sessions == null) return denied(player, Messages.STATE_UNAVAILABLE);
		Group<ItemStack> group = sessions.state().group(binding.group());
		boolean admin = Permissions.admin(player.createCommandSourceStack());
		if (!admin && !group.members().contains(player.getUUID()))
			return denied(player, Messages.result(MailState.Result.NOT_MEMBER));
		return sessions.openGroup(player, group, admin)
			? InteractionResult.SUCCESS_SERVER : denied(player, Messages.MENU_OPEN_FAILED);
	}

	private static GlobalPos location(Level level, BlockPos pos) {
		return GlobalPos.of(level.dimension(), pos.immutable());
	}

	private static Identifier blockId(Level level, BlockPos pos) {
		return BuiltInRegistries.BLOCK.getKey(level.getBlockState(pos).getBlock());
	}

	private static InteractionResult denied(ServerPlayer player, Component message) {
		player.sendSystemMessage(message);
		return InteractionResult.FAIL;
	}

	private static int fail(CommandSourceStack source, Component message) {
		source.sendFailure(message);
		return 0;
	}

	private static int succeed(CommandSourceStack source, Component message) {
		source.sendSuccess(() -> message, false);
		return 1;
	}
}
