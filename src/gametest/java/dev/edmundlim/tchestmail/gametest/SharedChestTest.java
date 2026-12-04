package dev.edmundlim.tchestmail.gametest;

import com.mojang.authlib.GameProfile;
import io.netty.channel.embedded.EmbeddedChannel;
import java.util.UUID;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.Connection;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.PacketFlow;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.CommonListenerCookie;
import net.minecraft.world.SimpleContainer;
import net.minecraft.world.SimpleMenuProvider;
import net.minecraft.world.inventory.ChestMenu;
import net.minecraft.world.inventory.ContainerInput;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;

public class SharedChestTest {
	@GameTest
	public void sharedVanillaMenu(GameTestHelper helper) {
		var first = connect(helper, "ChestFirst");
		var second = connect(helper, "ChestSecond");
		try {
			var storage = new SimpleContainer(27);
			var provider = new SimpleMenuProvider(
				(id, inventory, player) -> ChestMenu.threeRows(id, inventory, storage),
				Component.literal("Shared test chest"));
			helper.assertTrue(first.openMenu(provider).isPresent(), "First chest did not open");
			helper.assertTrue(second.openMenu(provider).isPresent(), "Second chest did not open");
			var firstMenu = first.containerMenu;
			var secondMenu = second.containerMenu;
			firstMenu.setCarried(new ItemStack(Items.DIAMOND, 7));
			firstMenu.clicked(0, 0, ContainerInput.PICKUP, first);
			helper.assertTrue(firstMenu.getCarried().isEmpty(), "Insertion left a duplicate on the cursor");
			helper.assertTrue(secondMenu.getSlot(0).getItem().is(Items.DIAMOND)
				&& secondMenu.getSlot(0).getItem().getCount() == 7, "Second viewer did not see the insertion");
			secondMenu.clicked(0, 0, ContainerInput.PICKUP, second);
			firstMenu.clicked(0, 0, ContainerInput.PICKUP, first);
			helper.assertTrue(storage.getItem(0).isEmpty(), "Withdrawal left items in the shared slot");
			helper.assertTrue(secondMenu.getCarried().getCount() == 7
				&& firstMenu.getCarried().isEmpty(), "A second withdrawal duplicated or lost items");
			secondMenu.clicked(0, 0, ContainerInput.PICKUP, second);
			first.closeContainer();
			second.closeContainer();
			helper.assertTrue(storage.getItem(0).getCount() == 7, "Closing the menus lost shared items");
			helper.succeed();
		} finally {
			var players = helper.getLevel().getServer().getPlayerList();
			players.remove(first);
			players.remove(second);
		}
	}

	private static ServerPlayer connect(GameTestHelper helper, String name) {
		var cookie = CommonListenerCookie.createInitial(new GameProfile(UUID.randomUUID(), name), false);
		var server = helper.getLevel().getServer();
		var player = new ServerPlayer(server, helper.getLevel(), cookie.gameProfile(), cookie.clientInformation());
		var connection = new Connection(PacketFlow.SERVERBOUND);
		new EmbeddedChannel(connection);
		server.getPlayerList().placeNewPlayer(connection, player, cookie);
		return player;
	}
}
