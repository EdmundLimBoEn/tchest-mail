package dev.edmundlim.tchestmail.gametest;

import dev.edmundlim.tchestmail.TChestMail;
import dev.edmundlim.tchestmail.persistence.MailSavedData;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.protocol.game.ClientboundContainerSetSlotPacket;
import net.minecraft.server.permissions.LevelBasedPermissionSet;
import net.minecraft.server.players.NameAndId;
import net.minecraft.world.inventory.ContainerInput;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.dimension.DimensionType;
import net.minecraft.world.level.storage.LevelResource;
import net.minecraft.world.level.storage.SavedDataStorage;

import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;

import static dev.edmundlim.tchestmail.fixture.FixturePlayers.*;

public class SharedChestTest {
	@GameTest
	public void sharedChestRaceAndKick(GameTestHelper helper) throws Exception {
		var level = helper.getLevel();
		var server = level.getServer();
		var first = connect(level, UUID.randomUUID(), "ChestFirst");
		var secondConnection = connectWithChannel(level, UUID.randomUUID(), "ChestSecond");
		var second = secondConnection.player();
		try {
			var state = TChestMail.sessions(server).state();
			String group = "racechest-" + first.getUUID();
			command(first, "tchest create " + group + " 27");
			command(first, "tchest invite ChestSecond " + group);
			command(second, "tchest accept " + group);
			var firstMenu = commandMenu(first, "tchest open " + group);
			var secondMenu = commandMenu(second, "tchest open " + group);
			var diamonds = new ItemStack(Items.DIAMOND, 7);
			secondConnection.channel().flushOutbound();
			secondConnection.channel().outboundMessages().clear();
			deposit(first, 0, diamonds);
			checkSlot(secondMenu, 0, diamonds);
			secondMenu.broadcastChanges();
			second.connection.resumeFlushing();
			check(secondConnection.channel().outboundMessages().stream().anyMatch(packet ->
					packet instanceof ClientboundContainerSetSlotPacket slot
							&& slot.getContainerId() == secondMenu.containerId && slot.getSlot() == 0
							&& ItemStack.matches(diamonds, slot.getItem())),
					"Second viewer received no slot update for seven diamonds");

			// Both server-side actions target the same slot before another tick can intervene.
			secondMenu.clicked(0, 0, ContainerInput.PICKUP, second);
			firstMenu.clicked(0, 0, ContainerInput.PICKUP, first);
			checkSlot(firstMenu, 0, ItemStack.EMPTY);
			check(ItemStack.matches(diamonds, secondMenu.getCarried()) && firstMenu.getCarried().isEmpty(),
					"Consecutive withdrawals duplicated or lost diamonds");
			command(first, "tchest kick ChestSecond " + group);
			check(second.containerMenu == second.inventoryMenu && secondMenu.getCarried().isEmpty(),
					"Kicked viewer's menu or cursor remained open");
			checkInventory(second, diamonds);
			checkInventory(first);
			check(!state.group(group).members().contains(second.getUUID()), "Kick did not remove membership");
			checkSlot(firstMenu, 0, ItemStack.EMPTY);
			// Drain the save requested by earlier commands and the kick before the final edit.
			var sessions = TChestMail.sessions(server);
			var dataStorage = server.overworld().getDataStorage();
			sessions.tick();
			awaitQueuedWrites(dataStorage);
			check(!dataStorage.get(MailSavedData.TYPE).isDirty(), "Earlier mutations were not drained");

			// A stale click cannot touch the chest after kick.
			deposit(first, 1, new ItemStack(Items.DIRT, 32));
			secondMenu.clicked(1, 0, ContainerInput.PICKUP, second);
			checkSlot(firstMenu, 1, new ItemStack(Items.DIRT, 32));
			checkInventory(second, diamonds);
			first.closeContainer();

			// Drive the production end-of-tick save path without scheduling a write from the test.
			sessions.tick();
			check(!dataStorage.get(MailSavedData.TYPE).isDirty(), "Close did not schedule the final edit");
			awaitQueuedWrites(dataStorage);
			var path = DimensionType.getStorageFolder(Level.OVERWORLD, server.getWorldPath(LevelResource.ROOT)).resolve("data");
			try (var storage = new SavedDataStorage(path, null, server.registryAccess())) {
				var saved = storage.get(MailSavedData.TYPE);
				check(saved != null, "Saved state missing");
				var slots = saved.state().group(group).slots();
				check(slots.get(0) == null && ItemStack.matches(new ItemStack(Items.DIRT, 32), slots.get(1))
						&& slots.subList(2, slots.size()).stream().allMatch(s -> s == null || s.isEmpty()),
						"Saved chest counts differ from final shared state");
			}
			helper.succeed();
		} finally {
			server.getPlayerList().remove(first);
			server.getPlayerList().remove(second);
		}
	}

	@GameTest
	public void sendAndTakeMail(GameTestHelper helper) throws Exception {
		var level = helper.getLevel();
		var server = level.getServer();
		var sender = connect(level, UUID.randomUUID(), "MailSender");
		var recipient = connect(level, UUID.randomUUID(), "MailRecipient");
		try {
			var stack = new ItemStack(Items.EMERALD, 12);
			commandMenu(sender, "mail send MailRecipient");
			deposit(sender, 0, stack);
			sender.closeContainer();
			var state = TChestMail.sessions(server).state();
			var inbox = state.inbox(recipient.getUUID());
			check(inbox.size() == 1 && ItemStack.matches(stack, inbox.entry(0)), "Closing draft did not deliver exactly once");
			var menu = commandMenu(recipient, "mail inbox");
			checkSlot(menu, 0, stack);
			menu.clicked(0, 0, ContainerInput.QUICK_MOVE, recipient);
			menu.clicked(0, 0, ContainerInput.QUICK_MOVE, recipient);
			check(inbox.size() == 0 && menu.getCarried().isEmpty(), "Inbox not empty after withdrawal");
			recipient.closeContainer();
			checkInventory(sender);
			checkEmptyInbox(commandMenu(recipient, "mail inbox"));
			check(inbox.size() == 0, "Closing inbox credited mail back");
			recipient.closeContainer();
			checkInventory(recipient, stack);
			helper.succeed();
		} finally {
			server.getPlayerList().remove(sender);
			server.getPlayerList().remove(recipient);
		}
	}

	private static void awaitQueuedWrites(SavedDataStorage storage) throws Exception {
		// saveAndJoin() would schedule dirty state itself and mask a missing close request.
		var pending = SavedDataStorage.class.getDeclaredField("pendingWriteFuture");
		pending.setAccessible(true);
		((CompletableFuture<?>) pending.get(storage)).join();
	}

	@GameTest
	public void disconnectDuringStaging(GameTestHelper helper) throws Exception {
		var level = helper.getLevel();
		var server = level.getServer();
		var sender = connect(level, UUID.randomUUID(), "DraftSender");
		var recipient = connect(level, UUID.randomUUID(), "DraftRecipient");
		try {
			var sessions = TChestMail.sessions(server);
			var state = sessions.state();
			var stack = new ItemStack(Items.EMERALD, 9);
			var cursor = new ItemStack(Items.GOLD_INGOT, 4);
			var menu = commandMenu(sender, "mail send DraftRecipient");
			deposit(sender, 0, stack);
			deposit(sender, 1, cursor);
			menu.clicked(1, 0, ContainerInput.PICKUP, sender);
			check(ItemStack.matches(cursor, menu.getCarried()), "Expected a carried stack before disconnect");
			server.getPlayerList().remove(sender);
			check(sender.containerMenu == sender.inventoryMenu && menu.getCarried().isEmpty(),
					"Initial disconnect did not finalize the draft");
			check(state.drafts().stream().noneMatch(draft -> draft.sender().equals(sender.getUUID())),
					"Initial disconnect did not settle the draft");
			// Both lifecycle callbacks and a stale menu removal may run after the first cleanup.
			sessions.disconnect(sender);
			sessions.leave(sender);
			menu.removed(sender);
			check(sender.containerMenu == sender.inventoryMenu && menu.getCarried().isEmpty(),
					"Disconnect left a managed menu or cursor");
			check(state.drafts().stream().noneMatch(draft -> draft.sender().equals(sender.getUUID())),
					"Disconnected sender still owns a draft");
			var sent = state.inbox(recipient.getUUID());
			var returned = state.inbox(sender.getUUID());
			check(sent.size() == 1 && ItemStack.matches(stack, sent.entry(0)), "Draft not delivered exactly once");
			check(returned.mail().isEmpty() && returned.returns().size() == 1
					&& ItemStack.matches(cursor, returned.entry(0)), "Disconnected cursor not returned exactly once");
			checkInventory(sender);
			checkInventory(recipient);
			helper.succeed();
		} finally {
			if (server.getPlayerList().getPlayer(sender.getUUID()) == sender) server.getPlayerList().remove(sender);
			server.getPlayerList().remove(recipient);
		}
	}

	@GameTest
	public void closeWithFullInventory(GameTestHelper helper) throws Exception {
		var level = helper.getLevel();
		var server = level.getServer();
		var player = connect(level, UUID.randomUUID(), "FullViewer");
		try {
			var state = TChestMail.sessions(server).state();
			String group = "fullchest-" + player.getUUID();
			command(player, "tchest create " + group);
			var menu = commandMenu(player, "tchest open " + group);
			var stack = new ItemStack(Items.DIAMOND, 6);
			deposit(player, 0, stack);
			menu.clicked(0, 0, ContainerInput.PICKUP, player);
			check(ItemStack.matches(stack, menu.getCarried()), "Expected a carried stack before close");
			for (int i = 0; i < 36; i++) player.getInventory().setItem(i, new ItemStack(Items.COBBLESTONE, 64));
			player.closeContainer();
			check(player.containerMenu == player.inventoryMenu && menu.getCarried().isEmpty(), "Close retained cursor");
			check(state.group(group).slots().stream().allMatch(item -> item == null || item.isEmpty()),
					"Closed chest retained the withdrawn diamonds");
			var inbox = state.inbox(player.getUUID());
			check(inbox.mail().isEmpty() && inbox.returns().size() == 1 && ItemStack.matches(stack, inbox.entry(0)),
					"Full inventory cursor was lost or credited more than once");
			for (int i = 0; i < 36; i++) {
				check(ItemStack.matches(new ItemStack(Items.COBBLESTONE, 64), player.getInventory().getItem(i)),
						"Closing changed full inventory slot " + i);
			}
			for (int i = 36; i < player.getInventory().getContainerSize(); i++) {
				check(player.getInventory().getItem(i).isEmpty(), "Closing added an unexpected inventory item");
			}
			helper.succeed();
		} finally {
			server.getPlayerList().remove(player);
		}
	}

	@GameTest
	public void adminInboxCannotWithdraw(GameTestHelper helper) throws Exception {
		var level = helper.getLevel();
		var server = level.getServer();
		var admin = connect(level, UUID.randomUUID(), "InboxAdmin");
		var recipient = connect(level, UUID.randomUUID(), "AdminRecipient");
		var op = new NameAndId(admin.getGameProfile());
		try {
			server.getPlayerList().op(op, Optional.of(LevelBasedPermissionSet.GAMEMASTER), Optional.empty());
			var stack = new ItemStack(Items.IRON_INGOT, 8);
			commandMenu(admin, "mail send AdminRecipient");
			deposit(admin, 0, stack);
			admin.closeContainer();
			var view = commandMenu(admin, "mail admin view AdminRecipient");
			checkSlot(view, 0, stack);
			view.clicked(0, 0, ContainerInput.PICKUP, admin);
			view.clicked(0, 0, ContainerInput.QUICK_MOVE, admin);
			check(view.quickMoveStack(admin, 0).isEmpty(), "Read-only quick move returned mail");
			checkSlot(view, 0, stack);
			check(view.getCarried().isEmpty(), "Read-only view provided a cursor stack");
			admin.closeContainer();
			var state = TChestMail.sessions(server).state();
			var inbox = state.inbox(recipient.getUUID());
			check(inbox.size() == 1 && ItemStack.matches(stack, inbox.entry(0)), "Admin view altered recipient mail");
			check(state.inbox(admin.getUUID()).size() == 0, "Admin obtained mail in their own inbox");
			checkInventory(admin);
			checkInventory(recipient);
			var ownerView = commandMenu(recipient, "mail inbox");
			checkSlot(ownerView, 0, stack);
			ownerView.clicked(0, 0, ContainerInput.QUICK_MOVE, recipient);
			recipient.closeContainer();
			check(inbox.size() == 0, "Owner could not debit their mail");
			checkInventory(recipient, stack);
			helper.succeed();
		} finally {
			server.getPlayerList().deop(op);
			server.getPlayerList().remove(admin);
			server.getPlayerList().remove(recipient);
		}
	}
}
