package dev.edmundlim.tchestmail.glue;

import dev.edmundlim.tchestmail.TChestMail;
import dev.edmundlim.tchestmail.model.MailState;
import dev.edmundlim.tchestmail.persistence.BindingSavedData;
import java.util.UUID;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.core.BlockPos;
import net.minecraft.core.GlobalPos;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.resources.Identifier;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.TicketStorage;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.BlockEntity;

public class BoundBlockLifecycleTest {
	private static final Identifier BARREL = Identifier.withDefaultNamespace("barrel");

	@GameTest(maxTicks = 600)
	public void bindingSurvivesEvictionButNotSameTickReplacement(GameTestHelper helper) {
		var level = helper.getLevel();
		var server = level.getServer();
		var state = TChestMail.sessions(server).state();
		var owner = UUID.randomUUID();
		String name = "binding lifecycle " + owner;
		helper.assertTrue(state.create(owner, name, 27) == MailState.Result.OK, "Could not create group");
		var group = state.group(name).id();
		var data = BindingSavedData.load(server);

		// Stay outside the chunks kept alive by the GameTest structures and mock players.
		var pos = helper.absolutePos(new BlockPos(512, 2, 0));
		var chunk = ChunkPos.containing(pos);
		var location = GlobalPos.of(level.dimension(), pos);
		var chunkSource = level.getChunkSource();
		var tickets = chunkSource.getDataStorage().computeIfAbsent(TicketStorage.TYPE);
		level.setChunkForced(chunk.x(), chunk.z(), true);
		BlockEntity original;
		try {
			level.setBlockAndUpdate(pos, Blocks.BARREL.defaultBlockState());
			original = level.getBlockEntity(pos);
			helper.assertTrue(original != null, "Missing original barrel entity");
			helper.assertTrue(data.bind(location, BARREL, group), "Could not bind barrel");
		} finally {
			level.setChunkForced(chunk.x(), chunk.z(), false);
		}

		helper.startSequence()
			.thenWaitUntil(() -> {
				// Let vanilla tick the ticket storage exactly once per server tick.
				helper.assertTrue(tickets.getTickets(chunk.pack()).isEmpty() && !level.isLoaded(pos),
					"Waiting for bound chunk tickets to expire");
			})
			.thenExecute(() -> {
				// Flush pending unloads if the fast GameTest loop has no spare tick time.
				// Unlike another chunk tick, saving does not age tickets.
				if (!original.isRemoved()) chunkSource.save(true);
			})
			.thenWaitUntil(() -> {
				helper.assertTrue(original.isRemoved() && !level.isLoaded(pos), "Waiting for real chunk eviction");
			})
			.thenExecute(() -> {
				level.setChunkForced(chunk.x(), chunk.z(), true);
				try {
					helper.assertTrue(level.getBlockState(pos).is(Blocks.BARREL), "Barrel was not restored");
					var restored = level.getBlockEntity(pos);
					helper.assertTrue(restored != null && restored != original, "Expected a freshly loaded barrel entity");
					var binding = data.resolve(location, BARREL, id -> state.group(id) != null);
					helper.assertTrue(binding != null && binding.group().equals(group), "Chunk eviction deleted binding");

					level.setBlockAndUpdate(pos, Blocks.AIR.defaultBlockState());
					level.setBlockAndUpdate(pos, Blocks.BARREL.defaultBlockState());
					helper.assertTrue(level.getBlockEntity(pos) != restored, "Expected a replacement barrel");
					helper.assertTrue(data.resolve(location, BARREL, id -> state.group(id) != null) == null,
						"Same-tick replacement inherited binding");
				} finally {
					data.unbind(location);
					state.disband(owner, group, false);
					level.setChunkForced(chunk.x(), chunk.z(), false);
				}
			})
			.thenSucceed();
	}
}
