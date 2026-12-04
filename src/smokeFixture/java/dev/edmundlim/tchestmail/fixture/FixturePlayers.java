package dev.edmundlim.tchestmail.fixture;

import com.mojang.authlib.GameProfile;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import io.netty.channel.embedded.EmbeddedChannel;
import net.minecraft.network.Connection;
import net.minecraft.network.protocol.PacketFlow;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.CommonListenerCookie;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.ChestMenu;
import net.minecraft.world.inventory.ContainerInput;
import net.minecraft.world.item.ItemStack;

import java.util.UUID;

public final class FixturePlayers {
	private FixturePlayers() {}

	public record ConnectedPlayer(ServerPlayer player, EmbeddedChannel channel) {}

	public static ServerPlayer connect(ServerLevel level, UUID id, String name) {
		return connectWithChannel(level, id, name).player();
	}

	public static ConnectedPlayer connectWithChannel(ServerLevel level, UUID id, String name) {
		var server = level.getServer();
		var cookie = CommonListenerCookie.createInitial(new GameProfile(id, name), false);
		var player = new ServerPlayer(server, level, cookie.gameProfile(), cookie.clientInformation());
		var connection = new Connection(PacketFlow.SERVERBOUND);
		var channel = new EmbeddedChannel(connection);
		server.getPlayerList().placeNewPlayer(connection, player, cookie);
		return new ConnectedPlayer(player, channel);
	}

	public static void command(ServerPlayer player, String command) throws CommandSyntaxException {
		int result = player.level().getServer().getCommands().getDispatcher()
				.execute(command, player.createCommandSourceStack());
		check(result == 1, "/" + command + " returned " + result);
	}

	public static AbstractContainerMenu commandMenu(ServerPlayer player, String command) throws CommandSyntaxException {
		command(player, command);
		check(player.containerMenu instanceof ChestMenu, "/" + command + " did not open a chest menu");
		return player.containerMenu;
	}

	public static void deposit(ServerPlayer player, int slot, ItemStack stack) {
		var menu = player.containerMenu;
		check(menu.getCarried().isEmpty(), "Cursor already occupied");
		// Supply fixture items through the player's inventory, not the backing container.
		player.getInventory().setItem(0, stack.copy());
		int inventorySlot = ((ChestMenu) menu).getContainer().getContainerSize() + 27;
		menu.clicked(inventorySlot, 0, ContainerInput.PICKUP, player);
		menu.clicked(slot, 0, ContainerInput.PICKUP, player);
		check(menu.getCarried().isEmpty() && player.getInventory().getItem(0).isEmpty(),
				"Deposit left items outside the chest");
		check(ItemStack.matches(stack, menu.getSlot(slot).getItem()), "Deposit did not reach slot " + slot);
	}

	public static void check(boolean condition, String reason) {
		if (!condition) throw new AssertionError(reason);
	}

	public static void checkSlot(AbstractContainerMenu menu, int slot, ItemStack expected) {
		check(ItemStack.matches(expected, menu.getSlot(slot).getItem()), "Unexpected stack in menu slot " + slot);
	}

	public static void checkEmptyInbox(AbstractContainerMenu menu) {
		for (int i = 0; i < 45; i++) checkSlot(menu, i, ItemStack.EMPTY);
	}

	public static void checkInventory(ServerPlayer player, ItemStack... expected) {
		var actual = new java.util.ArrayList<ItemStack>();
		for (int i = 0; i < player.getInventory().getContainerSize(); i++) {
			var stack = player.getInventory().getItem(i);
			if (!stack.isEmpty()) actual.add(stack);
		}
		check(actual.size() == expected.length, "Unexpected inventory size for " + player.getPlainTextName());
		for (var stack : expected) {
			check(actual.removeIf(item -> ItemStack.matches(stack, item)), "Missing inventory stack " + stack);
		}
		check(actual.isEmpty(), "Unexpected inventory items");
	}
}
