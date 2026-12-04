package dev.edmundlim.tchestmail.glue;

import dev.edmundlim.tchestmail.persistence.MailSavedData;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.world.inventory.ContainerInput;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;

import java.util.List;
import java.util.UUID;

public class InboxWithdrawalTest {
	@GameTest
	public void partialAndFullInventoryWithdrawals(GameTestHelper helper) {
		var player = helper.makeMockServerPlayerInLevel();
		var server = helper.getLevel().getServer();
		try {
			var state = new MailSavedData();
			var sessions = new MenuSessions(server, state);
			var recipient = player.getUUID();
			state.state().deliver(UUID.randomUUID(), recipient, List.of(new ItemStack(Items.DIAMOND, 10)));
			var inventory = player.getInventory();
			for (int i = 0; i < 36; i++) inventory.setItem(i, new ItemStack(Items.COBBLESTONE, 64));
			inventory.setItem(0, new ItemStack(Items.DIAMOND, 61));
			helper.assertTrue(sessions.openInbox(player, recipient, false), "Inbox did not open");
			var menu = player.containerMenu;
			menu.clicked(0, 0, ContainerInput.QUICK_MOVE, player);
			helper.assertTrue(inventory.getItem(0).getCount() == 64, "Partial click must insert three diamonds");
			var inbox = state.state().inbox(recipient);
			helper.assertTrue(inbox.size() == 1 && inbox.entry(0).getCount() == 7,
					"Partial click must preserve seven diamonds in the inbox");
			menu.clicked(0, 0, ContainerInput.PICKUP, player);
			helper.assertTrue(inventory.getItem(0).getCount() == 64 && inbox.size() == 1
					&& inbox.entry(0).getCount() == 7, "Full inventory click must not debit mail");
			player.closeContainer();
			helper.succeed();
		} finally {
			server.getPlayerList().remove(player);
		}
	}
}
