package dev.edmundlim.tchestmail.glue;

import java.util.Collections;
import java.util.List;
import net.minecraft.world.Container;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;

final class GroupContainer implements Container {
	private final List<ItemStack> slots;
	private final Runnable dirty;

	GroupContainer(List<ItemStack> slots, Runnable dirty) {
		this.slots = slots;
		this.dirty = dirty;
	}

	@Override
	public int getContainerSize() {
		return slots.size();
	}

	@Override
	public boolean isEmpty() {
		return slots.stream().allMatch(stack -> stack == null || stack.isEmpty());
	}

	@Override
	public ItemStack getItem(int slot) {
		if (slot < 0 || slot >= slots.size()) return ItemStack.EMPTY;
		ItemStack stack = slots.get(slot);
		return stack == null ? ItemStack.EMPTY : stack;
	}

	@Override
	public ItemStack removeItem(int slot, int count) {
		if (count <= 0) return ItemStack.EMPTY;
		ItemStack removed = getItem(slot).split(count);
		if (!removed.isEmpty()) setChanged();
		return removed;
	}

	@Override
	public ItemStack removeItemNoUpdate(int slot) {
		if (slot < 0 || slot >= slots.size()) return ItemStack.EMPTY;
		ItemStack removed = getItem(slot);
		setItem(slot, ItemStack.EMPTY);
		return removed;
	}

	@Override
	public void setItem(int slot, ItemStack stack) {
		slots.set(slot, stack.isEmpty() ? null : stack);
		setChanged();
	}

	@Override
	public void setChanged() {
		// Vanilla can mutate a stack count through a Slot without replacing that stack.
		for (int i = 0; i < slots.size(); i++) {
			ItemStack stack = slots.get(i);
			if (stack != null && stack.isEmpty()) slots.set(i, null);
		}
		dirty.run();
	}

	@Override
	public boolean stillValid(Player player) {
		return true;
	}

	@Override
	public void clearContent() {
		Collections.fill(slots, null);
		setChanged();
	}
}
