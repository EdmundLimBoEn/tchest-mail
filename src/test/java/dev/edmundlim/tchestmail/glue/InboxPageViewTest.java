package dev.edmundlim.tchestmail.glue;

import static org.junit.jupiter.api.Assertions.*;

import dev.edmundlim.tchestmail.model.Inbox;
import dev.edmundlim.tchestmail.model.MailState;
import java.util.List;
import java.util.UUID;
import java.util.stream.IntStream;
import dev.edmundlim.tchestmail.TestBootstrap;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

class InboxPageViewTest {
	@BeforeAll
	static void bootstrap() {
		TestBootstrap.registries();
	}

	@Test
	void takingOneSlotDoesNotSilentlyReplaceItWithTheNextItem() {
		Inbox<ItemStack> inbox = new Inbox<>(List.of(new ItemStack(Items.DIAMOND, 10),
				new ItemStack(Items.IRON_INGOT, 12)), List.of());
		InboxMenu.PageView page = new InboxMenu.PageView(inbox);

		page.take(0, null);
		assertNull(page.entry(0));
		assertEquals(Items.IRON_INGOT, page.entry(1).getItem());
		assertEquals(1, inbox.size());

		page.take(1, new ItemStack(Items.IRON_INGOT, 5));
		assertEquals(5, inbox.entry(0).getCount());
		assertEquals(5, page.entry(1).getCount());

		page.show(0);
		assertEquals(5, page.entry(0).getCount());
		assertNull(page.entry(1));
	}

	@Test
	void arrivalBeforeReturnsRejectsStaleClaimAndPreservesTheDisplayedReturn() {
		MailState<ItemStack> state = new MailState<>();
		UUID owner = UUID.randomUUID();
		UUID sender = UUID.randomUUID();
		state.returnItems(owner, List.of(new ItemStack(Items.DIAMOND, 11)));
		Inbox<ItemStack> inbox = state.inbox(owner);
		InboxMenu.PageView page = new InboxMenu.PageView(inbox);

		assertTrue(state.deliver(sender, owner, List.of(new ItemStack(Items.COBBLESTONE, 23))));
		assertThrows(IllegalStateException.class, () -> page.take(0, null));
		assertEquals(2, inbox.size());

		assertTrue(page.refreshIfStale());
		assertEquals(Items.DIAMOND, page.entry(0).getItem());
		page.take(0, null);
		assertEquals(1, inbox.size());
		assertEquals(Items.COBBLESTONE, inbox.entry(0).getItem());
		assertEquals(23, inbox.entry(0).getCount());
	}

	@Test
	void removingLastEntryOnFinalPageLeavesARefreshableValidPage() {
		List<ItemStack> stacks = IntStream.range(0, 46).mapToObj(i -> new ItemStack(Items.STONE, i + 1)).toList();
		Inbox<ItemStack> inbox = new Inbox<>(stacks, List.of());
		InboxMenu.PageView page = new InboxMenu.PageView(inbox);
		page.show(1);
		assertEquals(46, page.entry(0).getCount());

		page.take(0, null);
		assertEquals(1, inbox.pages());
		assertEquals(0, page.number());
		assertNull(page.entry(0));
		page.show(page.number());
		assertEquals(1, page.entry(0).getCount());
		assertEquals(45, page.entry(44).getCount());
	}
}
