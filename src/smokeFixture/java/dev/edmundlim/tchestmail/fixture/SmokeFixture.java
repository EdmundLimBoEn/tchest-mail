package dev.edmundlim.tchestmail.fixture;

import dev.edmundlim.tchestmail.TChestMail;
import dev.edmundlim.tchestmail.model.Group;
import dev.edmundlim.tchestmail.model.MailState;
import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.fabricmc.fabric.api.event.player.UseBlockCallback;
import net.minecraft.commands.arguments.EntityAnchorArgument;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.component.DataComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.inventory.ChestMenu;
import net.minecraft.world.inventory.ContainerInput;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.Set;
import java.util.UUID;

import static dev.edmundlim.tchestmail.fixture.FixturePlayers.*;

public final class SmokeFixture implements ModInitializer {
	private static final Logger LOGGER = LoggerFactory.getLogger("tchestmail_smoke_fixture");
	private static final UUID OWNER = UUID.fromString("442cd1f0-7afa-49d8-9f9a-1ff000000001");
	private static final UUID MEMBER = UUID.fromString("442cd1f0-7afa-49d8-9f9a-1ff000000002");
	private static final String GROUP = "smoketeam";
	private boolean ran;

	@Override
	public void onInitialize() {
		// First tick runs after every SERVER_STARTED listener, including production data loading.
		ServerTickEvents.END_SERVER_TICK.register(server -> {
			if (ran) return;
			ran = true;
			String phase = System.getProperty("tchestmail.smoke.phase", "");
			try {
				run(server, phase);
				LOGGER.info("TCHESTMAIL_SMOKE_{}_OK", phase.toUpperCase(java.util.Locale.ROOT));
			} catch (Exception | AssertionError failure) {
				LOGGER.error("TCHESTMAIL_SMOKE_FAIL {}", failure.getMessage(), failure);
			}
		});
	}

	private static void run(MinecraftServer server, String phase) throws Exception {
		check(phase.equals("seed") || phase.equals("verify"), "Unknown fixture phase: " + phase);
		var sessions = TChestMail.sessions(server);
		check(sessions != null, "Production sessions unavailable");
		var owner = connect(server.overworld(), OWNER, "SmokeOwner");
		try {
			var member = connect(server.overworld(), MEMBER, "SmokeMember");
			try {
				if (phase.equals("seed")) seed(sessions.state(), owner, member);
				else verify(sessions.state(), owner, member);
			} finally {
				server.getPlayerList().remove(member);
			}
		} finally {
			server.getPlayerList().remove(owner);
		}
	}

	private static ItemStack sword() {
		var stack = new ItemStack(Items.DIAMOND_SWORD);
		stack.set(DataComponents.CUSTOM_NAME, Component.literal("Smoke sword"));
		return stack;
	}

	private static ItemStack mail() {
		var stack = new ItemStack(Items.PAPER, 5);
		stack.set(DataComponents.CUSTOM_NAME, Component.literal("Smoke letter"));
		return stack;
	}

	private static BlockPos barrelPosition(ServerPlayer player) {
		return player.level().getRespawnData().pos().above(3);
	}

	private static void faceBarrel(ServerPlayer player, BlockPos pos) {
		player.setPos(pos.getX() - 2.0, pos.getY() - 1.0, pos.getZ() + 0.5);
		player.lookAt(EntityAnchorArgument.Anchor.EYES, Vec3.atCenterOf(pos));
	}

	private static ChestMenu openBarrel(ServerPlayer player) {
		BlockPos pos = barrelPosition(player);
		check(player.level().getBlockState(pos).is(Blocks.BARREL), "Bound barrel missing");
		faceBarrel(player, pos);
		var hit = new BlockHitResult(Vec3.atCenterOf(pos), Direction.WEST, pos, false);
		var result = UseBlockCallback.EVENT.invoker().interact(player, player.level(), InteractionHand.MAIN_HAND, hit);
		check(result == InteractionResult.SUCCESS_SERVER && player.containerMenu instanceof ChestMenu,
				"Bound barrel did not open the group chest");
		return (ChestMenu) player.containerMenu;
	}

	private static void seed(MailState<ItemStack> state, ServerPlayer owner, ServerPlayer member) throws Exception {
		check(state.group(GROUP) == null, "Seed world is not fresh");
		command(owner, "tchest create " + GROUP + " 27");
		commandMenu(owner, "tchest open " + GROUP);
		deposit(owner, 0, sword());
		deposit(owner, 1, new ItemStack(Items.DIRT, 32));
		owner.closeContainer();
		command(owner, "tchest invite SmokeMember " + GROUP);
		command(member, "tchest accept " + GROUP);
		BlockPos pos = barrelPosition(owner);
		check(owner.level().setBlockAndUpdate(pos, Blocks.BARREL.defaultBlockState()), "Could not place barrel");
		faceBarrel(owner, pos);
		command(owner, "tchest bind " + GROUP);
		checkSlot(openBarrel(member), 0, sword());
		member.closeContainer();
		LOGGER.info("Seeded and opened bound barrel");
		commandMenu(owner, "mail send SmokeMember");
		deposit(owner, 0, mail());
		deposit(owner, 1, new ItemStack(Items.GOLD_INGOT, 7));
		owner.closeContainer();
		assertSaved(state);
		checkInventory(owner);
		checkInventory(member);
		LOGGER.info("Seeded smoketeam: 1 named diamond sword, 32 dirt; mail: 5 named paper, 7 gold ingots");
	}

	private static void assertSaved(MailState<ItemStack> state) {
		Group<ItemStack> group = state.group(GROUP);
		check(group != null && group.owner().equals(OWNER) && group.members().equals(Set.of(OWNER, MEMBER)),
				"Group or membership mismatch");
		check(state.groups().size() == 1 && group.slots().size() == 27, "Unexpected group count/size");
		check(group.slots().get(0) != null && ItemStack.matches(sword(), group.slots().get(0)), "Sword/count/components mismatch");
		check(group.slots().get(1) != null && ItemStack.matches(new ItemStack(Items.DIRT, 32), group.slots().get(1)), "Dirt mismatch");
		check(group.slots().subList(2, 27).stream().allMatch(stack -> stack == null || stack.isEmpty()), "Extra group items");
		var inbox = state.inbox(MEMBER);
		check(inbox.size() == 2 && ItemStack.matches(mail(), inbox.entry(0))
				&& ItemStack.matches(new ItemStack(Items.GOLD_INGOT, 7), inbox.entry(1)), "Mail count/components mismatch");
		check(state.inbox(OWNER).size() == 0 && state.drafts().isEmpty(), "Unexpected draft or sender inbox");
	}

	private static void verify(MailState<ItemStack> state, ServerPlayer owner, ServerPlayer member) throws Exception {
		assertSaved(state);
		var chest = openBarrel(member);
		checkSlot(chest, 0, sword());
		checkSlot(chest, 1, new ItemStack(Items.DIRT, 32));
		for (int i = 2; i < 27; i++) checkSlot(chest, i, ItemStack.EMPTY);
		member.closeContainer();
		LOGGER.info("Verified persisted bound barrel opens group chest");
		var inbox = commandMenu(member, "mail inbox");
		checkSlot(inbox, 0, mail());
		checkSlot(inbox, 1, new ItemStack(Items.GOLD_INGOT, 7));
		inbox.clicked(0, 0, ContainerInput.PICKUP, member);
		inbox.clicked(1, 0, ContainerInput.QUICK_MOVE, member);
		check(state.inbox(MEMBER).size() == 0, "Mail remained after take-out");
		member.closeContainer();
		checkEmptyInbox(commandMenu(member, "mail inbox"));
		check(state.inbox(MEMBER).size() == 0, "Closing inbox credited mail back");
		member.closeContainer();
		checkInventory(member, mail(), new ItemStack(Items.GOLD_INGOT, 7));
		checkInventory(owner);
		LOGGER.info("Verified persisted membership, 2 chest stacks, 2 mail stacks/components; withdrew mail exactly once");
	}
}
