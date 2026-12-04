package dev.edmundlim.tchestmail.gametest;

import dev.edmundlim.tchestmail.TChestMail;
import dev.edmundlim.tchestmail.persistence.MailSavedData;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.world.inventory.ContainerInput;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.dimension.DimensionType;
import net.minecraft.world.level.storage.LevelResource;
import net.minecraft.world.level.storage.SavedDataStorage;

import java.util.UUID;

import static dev.edmundlim.tchestmail.fixture.FixturePlayers.*;

public class SharedChestTest {
	@GameTest
	public void sharedChestRaceAndKick(GameTestHelper helper) throws Exception {
		var level = helper.getLevel();
		var server = level.getServer();
		var first = connect(level, UUID.randomUUID(), "ChestFirst");
		var second = connect(level, UUID.randomUUID(), "ChestSecond");
		try {
			var state = TChestMail.sessions(server).state();
			String group = "racechest-" + first.getUUID();
			command(first, "tchest create " + group + " 27");
			command(first, "tchest invite ChestSecond " + group);
			command(second, "tchest accept " + group);
			var firstMenu = commandMenu(first, "tchest open " + group);
			var secondMenu = commandMenu(second, "tchest open " + group);
			var diamonds = new ItemStack(Items.DIAMOND, 7);
			deposit(first, 0, diamonds);
			checkSlot(secondMenu, 0, diamonds);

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
			// A stale click cannot touch the chest after kick.
			deposit(first, 1, new ItemStack(Items.DIRT, 32));
			secondMenu.clicked(1, 0, ContainerInput.PICKUP, second);
			checkSlot(firstMenu, 1, new ItemStack(Items.DIRT, 32));
			checkInventory(second, diamonds);
			first.closeContainer();

			// Exercise the production close/save path, then read through a fresh storage cache.
			var dataStorage = server.overworld().getDataStorage();
			check(dataStorage.get(MailSavedData.TYPE).isDirty(), "Closing the chest did not mark state dirty");
			dataStorage.scheduleSave().join();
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
			checkInventory(recipient, stack);
			helper.succeed();
		} finally {
			server.getPlayerList().remove(sender);
			server.getPlayerList().remove(recipient);
		}
	}
}
