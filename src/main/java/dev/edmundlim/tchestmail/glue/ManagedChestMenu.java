package dev.edmundlim.tchestmail.glue;

import java.util.function.Predicate;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.Container;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.ChestMenu;
import net.minecraft.world.inventory.ContainerInput;
import net.minecraft.world.inventory.MenuType;
import net.minecraft.world.item.ItemStack;

class ManagedChestMenu extends ChestMenu {
	private final MenuSessions sessions;
	private final ServerPlayer viewer;
	private final Predicate<ServerPlayer> authorized;
	private boolean closed;
	private boolean disconnecting;

	ManagedChestMenu(int id, Inventory inventory, Container container, MenuSessions sessions,
			ServerPlayer viewer, Predicate<ServerPlayer> authorized) {
		super(container.getContainerSize() == 27 ? MenuType.GENERIC_9x3 : MenuType.GENERIC_9x6,
				id, inventory, container, container.getContainerSize() / 9);
		this.sessions = sessions;
		this.viewer = viewer;
		this.authorized = authorized;
	}

	@Override
	public boolean stillValid(Player player) {
		return authorized(player, false);
	}

	protected boolean authorized(Player player, boolean refresh) {
		return !closed && player == viewer && sessions.isTracked(viewer, this) && !viewer.hasDisconnected() && !viewer.isSpectator()
				&& viewer.isAlive() && AuthGate.allowed(viewer, refresh) && authorized.test(viewer);
	}

	@Override
	public void clicked(int slot, int button, ContainerInput input, Player player) {
		if (authorized(player, true)) super.clicked(slot, button, input, player);
		else sendAllDataToRemote();
	}

	@Override
	public ItemStack quickMoveStack(Player player, int slot) {
		if (!authorized(player, true) || slot < 0 || slot >= slots.size()) return ItemStack.EMPTY;
		return super.quickMoveStack(player, slot);
	}

	void markDisconnecting() {
		disconnecting = true;
	}

	boolean isDisconnecting() {
		return disconnecting || viewer.hasDisconnected();
	}

	// Inventory.add consumes an uninsertable stack for creative players.
	protected void placeInInventory(ItemStack stack) {
		int start = getContainer().getContainerSize();
		while (!stack.isEmpty()) {
			if (!moveItemStackTo(stack, start, slots.size(), true)) return;
		}
	}

	@Override
	public void removed(Player player) {
		if (closed || player != viewer) return;
		closed = true;
		ItemStack cursor = getCarried();
		setCarried(ItemStack.EMPTY);
		if (!cursor.isEmpty()) {
			if (!isDisconnecting() && viewer.isAlive() && !viewer.isRemoved()) placeInInventory(cursor);
			if (!cursor.isEmpty()) sessions.returnCursor(viewer, cursor, isDisconnecting());
		}
		sessions.finished(viewer, this);
		super.removed(player);
	}
}
