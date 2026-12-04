package dev.edmundlim.tchestmail.glue;

import dev.edmundlim.tchestmail.model.Inbox;
import java.util.Arrays;
import java.util.IdentityHashMap;
import java.util.function.Predicate;
import net.minecraft.core.component.DataComponents;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.SimpleContainer;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.ContainerInput;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.network.chat.Component;

final class InboxMenu extends ManagedChestMenu {
	private static final int PREVIOUS = 45;
	private static final int REFRESH = 49;
	private static final int NEXT = 53;

	private final Inbox<ItemStack> inbox;
	private final PageView page;
	private final MenuSessions sessions;
	private final boolean readOnly;

	InboxMenu(int id, Inventory inventory, MenuSessions sessions, ServerPlayer viewer,
			Inbox<ItemStack> inbox, boolean readOnly, Predicate<ServerPlayer> authorized) {
		super(id, inventory, new SimpleContainer(54), sessions, viewer, authorized);
		this.inbox = inbox;
		this.page = new PageView(inbox);
		this.sessions = sessions;
		this.readOnly = readOnly;
		render();
	}

	private void render() {
		for (int i = 0; i < Inbox.PAGE_SIZE; i++) {
			ItemStack stack = page.entry(i);
			getContainer().setItem(i, stack == null ? ItemStack.EMPTY : stack.copy());
		}
		getContainer().setItem(PREVIOUS, page.number() > 0
				? named(new ItemStack(Items.ARROW), Messages.INBOX_PREVIOUS) : ItemStack.EMPTY);
		getContainer().setItem(REFRESH, named(new ItemStack(Items.PAPER),
				Messages.inboxPage(page.number() + 1, inbox.pages())));
		getContainer().setItem(NEXT, page.number() + 1 < inbox.pages()
				? named(new ItemStack(Items.ARROW), Messages.INBOX_NEXT) : ItemStack.EMPTY);
	}

	private static ItemStack named(ItemStack stack, Component name) {
		stack.set(DataComponents.CUSTOM_NAME, name);
		return stack;
	}

	@Override
	public void broadcastChanges() {
		if (readOnly && page.refreshIfStale()) {
			page.show(page.number());
			render();
		}
		super.broadcastChanges();
	}

	@Override
	public void clicked(int slot, int button, ContainerInput input, Player player) {
		if (authorized(player, true) && (button == 0 || button == 1)) {
			if (page.refreshIfStale()) {
				if (input == ContainerInput.PICKUP && slot == REFRESH) page.show(page.number());
				render();
			} else if (input == ContainerInput.PICKUP && slot == REFRESH) {
				page.show(Math.min(page.number(), inbox.pages() - 1));
				render();
			} else if (input == ContainerInput.PICKUP && slot == PREVIOUS && page.number() > 0) {
				page.show(Math.min(page.number() - 1, inbox.pages() - 1));
				render();
			} else if (input == ContainerInput.PICKUP && slot == NEXT && page.number() + 1 < inbox.pages()) {
				page.show(page.number() + 1);
				render();
			} else if (!readOnly && (input == ContainerInput.PICKUP || input == ContainerInput.QUICK_MOVE)
					&& slot >= 0 && slot < Inbox.PAGE_SIZE) {
				withdraw(slot, input == ContainerInput.PICKUP && button == 1);
			}
		}
		// The vanilla client predicts ordinary chest transfers, never our custom navigation/debit.
		sendAllDataToRemote();
	}

	@Override
	public ItemStack quickMoveStack(Player player, int slot) {
		if (!authorized(player, true) || readOnly || slot < 0 || slot >= Inbox.PAGE_SIZE) return ItemStack.EMPTY;
		if (page.refreshIfStale()) {
			render();
			sendAllDataToRemote();
			return ItemStack.EMPTY;
		}
		ItemStack moved = withdraw(slot, false);
		sendAllDataToRemote();
		return moved;
	}

	private ItemStack withdraw(int slot, boolean half) {
		ItemStack original = page.entry(slot);
		if (original == null) return ItemStack.EMPTY;
		ItemStack transfer = original.copyWithCount(half ? (original.getCount() + 1) / 2 : original.getCount());
		int requested = transfer.getCount();
		placeInInventory(transfer);
		int moved = requested - transfer.getCount();
		if (moved == 0) return ItemStack.EMPTY;
		int remaining = original.getCount() - moved;
		page.take(slot, remaining == 0 ? null : original.copyWithCount(remaining));
		sessions.dirty();
		render();
		return original.copyWithCount(moved);
	}

	// Preserve slot identities until navigation/refresh, even when another arrival shifts the returns list.
	static final class PageView {
		private final Inbox<ItemStack> inbox;
		private final ItemStack[] visible = new ItemStack[Inbox.PAGE_SIZE];
		private final int[] indices = new int[Inbox.PAGE_SIZE];
		private int number;
		private long revision;

		PageView(Inbox<ItemStack> inbox) {
			this.inbox = inbox;
			show(0);
		}

		int number() { return number; }
		ItemStack entry(int slot) { return visible[slot]; }

		void show(int index) {
			number = index;
			Arrays.fill(visible, null);
			Arrays.fill(indices, -1);
			for (int i = 0; i < Inbox.PAGE_SIZE && index * Inbox.PAGE_SIZE + i < inbox.size(); i++) {
				int absolute = index * Inbox.PAGE_SIZE + i;
				visible[i] = inbox.entry(absolute);
				indices[i] = absolute;
			}
			revision = inbox.revision();
		}

		boolean refreshIfStale() {
			if (revision == inbox.revision()) return false;
			IdentityHashMap<ItemStack, Integer> positions = new IdentityHashMap<>();
			Arrays.fill(indices, -1);
			for (int i = 0; i < visible.length; i++) {
				if (visible[i] != null) positions.put(visible[i], i);
			}
			for (int i = 0; i < inbox.size() && !positions.isEmpty(); i++) {
				Integer slot = positions.remove(inbox.entry(i));
				if (slot != null) indices[slot] = i;
			}
			for (int i = 0; i < visible.length; i++) {
				if (indices[i] == -1) visible[i] = null;
			}
			number = Math.min(number, inbox.pages() - 1);
			revision = inbox.revision();
			return true;
		}

		void take(int slot, ItemStack remainder) {
			if (revision != inbox.revision() || visible[slot] == null || inbox.entry(indices[slot]) != visible[slot]) {
				throw new IllegalStateException("Stale inbox slot");
			}
			int index = indices[slot];
			inbox.take(index, remainder);
			visible[slot] = remainder;
			if (remainder == null) {
				indices[slot] = -1;
				for (int i = 0; i < indices.length; i++) if (indices[i] > index) indices[i]--;
				number = Math.min(number, inbox.pages() - 1);
			}
			revision = inbox.revision();
		}
	}
}
