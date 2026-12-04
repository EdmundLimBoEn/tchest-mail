package dev.edmundlim.tchestmail.persistence;

import dev.edmundlim.tchestmail.model.*;
import dev.edmundlim.tchestmail.TestBootstrap;
import net.minecraft.core.component.DataComponents;
import net.minecraft.nbt.*;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.RegistryOps;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.util.*;
import static org.junit.jupiter.api.Assertions.*;

class StateCodecsTest {
	static RegistryOps<Tag> ops;

	@BeforeAll
	static void bootstrap() {
		ops = TestBootstrap.registries().createSerializationContext(NbtOps.INSTANCE);
	}

	@Test
	void roundTripPreservesSparseSlotsComponentsMembershipMailAndDrafts() {
		UUID owner = UUID.randomUUID(), member = UUID.randomUUID(), invitee = UUID.randomUUID();
		MailSavedData data = new MailSavedData();
		MailState<ItemStack> state = data.state();
		state.create(owner, "Team", 27);
		state.create(owner, "Large", 54);
		var group = state.group("team");
		state.invite(owner, member, group.id(), 1);
		state.accept(member, group.id(), 2);
		state.invite(owner, invitee, group.id(), 3);
		ItemStack named = new ItemStack(Items.DIAMOND, 7);
		named.set(DataComponents.CUSTOM_NAME, Component.literal("Named diamond"));
		group.slots().set(26, named.copy());
		state.group("Large").slots().set(53, new ItemStack(Items.GOLD_INGOT, 12));
		state.deliver(owner, member, Collections.nCopies(46, named.copy()));
		state.returnItems(member, List.of(new ItemStack(Items.APPLE, 3)));
		var draft = state.beginDraft(owner, member);
		draft.slots().set(13, named.copy());
		state.recordPlayer(member, "Member");
		Tag encoded = MailSavedData.CODEC.encodeStart(ops, data).getOrThrow();
		MailSavedData decoded = MailSavedData.CODEC.parse(ops, encoded).getOrThrow();
		var restored = decoded.state();
		assertFalse(decoded.isDirty());
		assertEquals(group.id(), restored.group("TEAM").id());
		assertEquals(Set.of(owner, member), restored.group(group.id()).members());
		assertEquals(owner, restored.group(group.id()).owner());
		assertEquals(state.invites(), restored.invites());
		assertEquals(27, restored.group(group.id()).slots().size());
		assertEquals(54, restored.group("Large").slots().size());
		assertNull(restored.group(group.id()).slots().getFirst());
		assertTrue(ItemStack.matches(named, restored.group(group.id()).slots().get(26)));
		assertEquals(12, restored.group("Large").slots().get(53).getCount());
		assertEquals(2, restored.inbox(member).pages());
		assertTrue(ItemStack.matches(named, restored.inbox(member).mail().get(45)));
		assertEquals(3, restored.inbox(member).returns().getFirst().getCount());
		assertEquals(draft.id(), restored.drafts().iterator().next().id());
		assertTrue(ItemStack.matches(named, restored.drafts().iterator().next().slots().get(13)));
		assertEquals(member, restored.knownPlayer("MEMBER"));
		assertEquals(encoded, MailSavedData.CODEC.encodeStart(ops, decoded).getOrThrow());
	}

	@Test
	void v0MigratesOnlyRecognizedShapeAndReencodesCurrentVersion() {
		UUID owner = UUID.randomUUID();
		MailSavedData source = new MailSavedData();
		source.state().create(owner, "Old", 27);
		source.state().group("Old").slots().set(3, new ItemStack(Items.APPLE, 4));
		source.state().deliver(owner, owner, List.of(new ItemStack(Items.DIAMOND, 2)));
		CompoundTag old = (CompoundTag) MailSavedData.CODEC.encodeStart(ops, source).getOrThrow();
		old.putInt("version", 0);
		for (String key : List.of("invites", "drafts", "returns", "known_names")) old.remove(key);
		var migrated = MailSavedData.CODEC.parse(ops, old).getOrThrow();
		assertTrue(migrated.isDirty());
		assertEquals(4, migrated.state().group("Old").slots().get(3).getCount());
		assertEquals(2, migrated.state().inbox(owner).mail().getFirst().getCount());
		assertTrue(migrated.state().invites().isEmpty());
		assertEquals(MailSavedData.CODEC.encodeStart(ops, source).getOrThrow(), MailSavedData.CODEC.encodeStart(ops, migrated).getOrThrow());
		old.put("invites", new ListTag());
		assertTrue(MailSavedData.CODEC.parse(ops, old).resultOrPartial().isEmpty());
	}

	@Test
	void newerAndMalformedRecordCannotProducePartialData() {
		MailSavedData source = new MailSavedData();
		source.state().create(UUID.randomUUID(), "Team", 27);
		var encoded = (CompoundTag) MailSavedData.CODEC.encodeStart(ops, source).getOrThrow();
		encoded.putInt("version", 99);
		assertTrue(MailSavedData.CODEC.parse(ops, encoded).resultOrPartial().isEmpty());
		encoded.putInt("version", 1);
		CompoundTag group = encoded.getListOrEmpty("groups").getCompoundOrEmpty(0);
		var slots = group.getListOrEmpty("slots");
		CompoundTag invalidStack = new CompoundTag();
		invalidStack.putString("id", "minecraft:no_such_item");
		slots.set(0, invalidStack);
		assertTrue(MailSavedData.CODEC.parse(ops, encoded).resultOrPartial().isEmpty());
		group.put("slots", new ListTag());
		assertTrue(MailSavedData.CODEC.parse(ops, encoded).resultOrPartial().isEmpty());
	}
}
