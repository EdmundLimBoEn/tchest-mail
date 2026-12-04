package dev.edmundlim.tchestmail.glue;

import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import dev.edmundlim.tchestmail.TChestMail;
import dev.edmundlim.tchestmail.model.Group;
import dev.edmundlim.tchestmail.model.MailState;
import dev.edmundlim.tchestmail.persistence.BindingSavedData;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import java.util.function.Supplier;
import net.fabricmc.fabric.api.command.v2.CommandRegistrationCallback;
import net.fabricmc.fabric.api.event.Event;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerBlockEntityEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerChunkEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLevelEvents;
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
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;

public final class BoundBlocks {
	private static final Identifier BEFORE_UNLOAD = Identifier.fromNamespaceAndPath(TChestMail.MOD_ID, "before_unload");
	private static final Identifier AFTER_UNLOAD = Identifier.fromNamespaceAndPath(TChestMail.MOD_ID, "after_unload");
	private record ChunkLocation(ServerLevel level, ChunkPos pos) {}
	private final Map<MinecraftServer, BindingSavedData> stores = new HashMap<>();
	private final Set<ChunkLocation> unloadingChunks = new HashSet<>();
	private final Set<ServerLevel> unloadingLevels = new HashSet<>();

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
		// Fabric forwards chunk/level unloads to BLOCK_ENTITY_UNLOAD in their default event phases.
		// Bracket that dispatch so only an actual removal/replacement invalidates the binding.
		ServerChunkEvents.CHUNK_UNLOAD.addPhaseOrdering(BEFORE_UNLOAD, Event.DEFAULT_PHASE);
		ServerChunkEvents.CHUNK_UNLOAD.addPhaseOrdering(Event.DEFAULT_PHASE, AFTER_UNLOAD);
		ServerChunkEvents.CHUNK_UNLOAD.register(BEFORE_UNLOAD, (level, chunk) ->
			blocks.unloadingChunks.add(new ChunkLocation(level, chunk.getPos())));
		ServerChunkEvents.CHUNK_UNLOAD.register(AFTER_UNLOAD, (level, chunk) ->
			blocks.unloadingChunks.remove(new ChunkLocation(level, chunk.getPos())));
		ServerLevelEvents.UNLOAD.addPhaseOrdering(BEFORE_UNLOAD, Event.DEFAULT_PHASE);
		ServerLevelEvents.UNLOAD.addPhaseOrdering(Event.DEFAULT_PHASE, AFTER_UNLOAD);
		ServerLevelEvents.UNLOAD.register(BEFORE_UNLOAD, (server, level) -> blocks.unloadingLevels.add(level));
		ServerLevelEvents.UNLOAD.register(AFTER_UNLOAD, (server, level) -> blocks.unloadingLevels.remove(level));
		ServerBlockEntityEvents.BLOCK_ENTITY_UNLOAD.register((entity, level) -> {
			BindingSavedData data = blocks.stores.get(level.getServer());
			if (data != null && !blocks.unloadingLevels.contains(level)
				&& !blocks.unloadingChunks.contains(new ChunkLocation(level, ChunkPos.containing(entity.getBlockPos()))))
				blockEntityRemoved(data, level.dimension(), entity);
		});
		UseBlockCallback.EVENT.register((player, level, hand, hit) ->
			player instanceof ServerPlayer serverPlayer && level instanceof ServerLevel world
				? blocks.use(serverPlayer, world, hand, hit) : InteractionResult.PASS);
	}

	static void blockEntityRemoved(BindingSavedData data, ResourceKey<Level> dimension, BlockEntity entity) {
		data.unbind(GlobalPos.of(dimension, entity.getBlockPos()));
	}

	private void tick(MinecraftServer server) {
		BindingSavedData data = stores.get(server);
		MenuSessions sessions = TChestMail.sessions(server);
		if (data == null || sessions == null) return;
		data.prune(id -> sessions.state().group(id) != null, location -> {
			ServerLevel level = server.getLevel(location.dimension());
			return level == null ? null : loadedBlockId(level, location.pos());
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
		Identifier block = loadedBlockId(level, location.pos());
		if (block == null) return fail(source, Messages.BIND_TARGET_INVALID);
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
		Identifier block = loadedBlockId(level, location.pos());
		if (block == null) return InteractionResult.PASS;
		var binding = data.resolve(location, block, id -> sessions == null || sessions.state().group(id) != null);
		if (binding == null) return InteractionResult.PASS;
		Group<ItemStack> group = sessions == null ? null : sessions.state().group(binding.group());
		boolean admin = Permissions.admin(player.createCommandSourceStack());
		return interact(block, binding, hand, player.isSpectator(), player.isSecondaryUseActive(),
			player.getMainHandItem(), player.getOffhandItem(),
			() -> {
				if (!AuthGate.allowed(player)) return Messages.AUTH_REQUIRED;
				if (sessions == null) return Messages.STATE_UNAVAILABLE;
				if (!admin && !group.members().contains(player.getUUID()))
					return Messages.result(MailState.Result.NOT_MEMBER);
				return null;
			},
			() -> sessions.openGroup(player, group, admin), player::sendSystemMessage);
	}

	static InteractionResult interact(Identifier block, BindingSavedData.Binding binding, InteractionHand hand,
		boolean spectator, boolean secondaryUseActive, ItemStack mainHand, ItemStack offHand,
		Supplier<Component> deniedAccess, BooleanSupplier open, Consumer<Component> feedback) {
		if (binding == null || !BindingSavedData.bindable(block)) return InteractionResult.PASS;
		if (spectator) return denied(feedback, Messages.PERMISSION_DENIED);
		Component denial = deniedAccess.get();
		if (denial != null) return denied(feedback, denial);
		// Match both vanilla game modes' suppressUsingBlock predicate, before the hand guard.
		if (secondaryUseActive && (!mainHand.isEmpty() || !offHand.isEmpty())) return InteractionResult.PASS;
		if (hand != InteractionHand.MAIN_HAND) return InteractionResult.FAIL;
		return open.getAsBoolean() ? InteractionResult.SUCCESS_SERVER : denied(feedback, Messages.MENU_OPEN_FAILED);
	}

	private static GlobalPos location(Level level, BlockPos pos) {
		return GlobalPos.of(level.dimension(), pos.immutable());
	}

	private static Identifier loadedBlockId(ServerLevel level, BlockPos pos) {
		if (!level.isInValidBounds(pos)) return null;
		// Level.getBlockState can renew a loading ticket even when the chunk is already loaded.
		ChunkPos chunkPos = ChunkPos.containing(pos);
		var chunk = level.getChunkSource().getChunkNow(chunkPos.x(), chunkPos.z());
		return chunk == null ? null : BuiltInRegistries.BLOCK.getKey(chunk.getBlockState(pos).getBlock());
	}

	private static InteractionResult denied(Consumer<Component> feedback, Component message) {
		feedback.accept(message);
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
