package dev.edmundlim.tchestmail.glue;

import static org.junit.jupiter.api.Assertions.*;

import dev.edmundlim.tchestmail.model.Group;
import java.util.Collections;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicBoolean;
import dev.edmundlim.tchestmail.TestBootstrap;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

class GroupContainerTest {
	@BeforeAll
	static void bootstrap() {
		TestBootstrap.registries();
	}

	@Test
	void twoViewersSeeOneBackingSlotAndCannotBothWithdrawTheSameItems() {
		UUID owner = UUID.randomUUID();
		Group<ItemStack> group = new Group<>(UUID.randomUUID(), "team", owner, List.of(owner), Collections.nCopies(27, null));
		AtomicBoolean dirty = new AtomicBoolean();
		GroupContainer container = new GroupContainer(group.slots(), () -> dirty.set(true));
		Slot first = new Slot(container, 4, 0, 0);
		Slot second = new Slot(container, 4, 0, 0);

		first.set(new ItemStack(Items.DIAMOND, 40));
		assertEquals(40, second.getItem().getCount());

		ItemStack a = first.remove(32);
		ItemStack b = second.remove(32);
		assertEquals(40, a.getCount() + b.getCount());
		assertTrue(first.getItem().isEmpty());
		assertTrue(second.getItem().isEmpty());
		assertNull(group.slots().get(4));
		assertTrue(dirty.get());
	}

	@Test
	void countChangesAreSavedAndAnExhaustedStackBecomesAnEmptyModelSlot() {
		UUID owner = UUID.randomUUID();
		Group<ItemStack> group = new Group<>(UUID.randomUUID(), "team", owner, List.of(owner), Collections.nCopies(54, null));
		AtomicBoolean dirty = new AtomicBoolean();
		GroupContainer container = new GroupContainer(group.slots(), () -> dirty.set(true));
		Slot slot = new Slot(container, 53, 0, 0);
		slot.set(new ItemStack(Items.IRON_INGOT, 10));
		dirty.set(false);

		slot.getItem().shrink(3);
		slot.setChanged();
		assertTrue(dirty.get());
		assertEquals(7, group.slots().get(53).getCount());

		dirty.set(false);
		slot.getItem().shrink(7);
		slot.setChanged();
		assertTrue(dirty.get());
		assertNull(group.slots().get(53));
	}
}
