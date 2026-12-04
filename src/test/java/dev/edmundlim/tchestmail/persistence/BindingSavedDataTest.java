package dev.edmundlim.tchestmail.persistence;

import dev.edmundlim.tchestmail.TestBootstrap;
import dev.edmundlim.tchestmail.model.MailState;
import java.util.List;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.core.GlobalPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtOps;
import net.minecraft.resources.Identifier;
import net.minecraft.world.level.Level;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class BindingSavedDataTest {
	private static final BlockPos POS = new BlockPos(5, 64, -7);
	private static GlobalPos overworld;
	private static GlobalPos nether;
	private static final Identifier BARREL = Identifier.withDefaultNamespace("barrel");
	private static final Identifier CHEST = Identifier.withDefaultNamespace("chest");
	private static final Identifier ENDER_CHEST = Identifier.withDefaultNamespace("ender_chest");

	@BeforeAll
	static void bootstrap() {
		TestBootstrap.registries();
		overworld = GlobalPos.of(Level.OVERWORLD, POS);
		nether = GlobalPos.of(Level.NETHER, POS);
	}

	@Test
	void sameCoordinatesInDifferentDimensionsAreIndependentAndUnbindIsPersistent() {
		var data = new BindingSavedData();
		UUID first = UUID.randomUUID(), second = UUID.randomUUID();
		assertTrue(data.bind(overworld, BARREL, first));
		assertTrue(data.bind(nether, CHEST, second));
		assertFalse(data.bind(overworld, CHEST, second));
		assertEquals(first, data.resolve(overworld, BARREL, id -> true).group());
		assertEquals(second, data.resolve(nether, CHEST, id -> true).group());
		data.setDirty(false);
		assertTrue(data.unbind(overworld));
		assertTrue(data.isDirty());
		assertFalse(data.unbind(overworld));
		var restored = roundTrip(data);
		assertNull(restored.resolve(overworld, BARREL, id -> true));
		assertEquals(second, restored.resolve(nether, CHEST, id -> true).group());
	}

	@Test
	void disbandRemovesEveryBindingEvenInUnloadedDimensionsAndNameReuseDoesNotInherit() {
		MailState<String> groups = new MailState<>();
		UUID owner = UUID.randomUUID();
		groups.create(owner, "Team", 27);
		groups.create(owner, "Other", 27);
		UUID old = groups.group("Team").id(), other = groups.group("Other").id();
		var data = new BindingSavedData();
		var elsewhere = GlobalPos.of(Level.OVERWORLD, POS.above());
		data.bind(overworld, BARREL, old);
		data.bind(nether, BARREL, old);
		data.bind(elsewhere, CHEST, other);
		assertEquals(MailState.Result.OK, groups.disband(owner, old, false));
		assertEquals(MailState.Result.OK, groups.create(owner, "Team", 27));
		assertNotEquals(old, groups.group("Team").id());
		data.setDirty(false);
		data.prune(id -> groups.group(id) != null, pos -> null);
		assertTrue(data.isDirty());
		var restored = roundTrip(data);
		assertNull(restored.resolve(overworld, BARREL, id -> true));
		assertNull(restored.resolve(nether, BARREL, id -> true));
		assertEquals(other, restored.resolve(elsewhere, CHEST, id -> true).group());
	}

	@Test
	void staleBindingIsRemovedInsteadOfReappearingWhenOriginalBlockReturns() {
		var data = new BindingSavedData();
		UUID group = UUID.randomUUID();
		data.bind(overworld, BARREL, group);
		data.bind(nether, BARREL, group);
		data.setDirty(false);
		assertNull(data.resolve(overworld, CHEST, id -> true));
		assertTrue(data.isDirty());
		assertNull(data.resolve(overworld, BARREL, id -> true));
		data.prune(id -> true, pos -> null);
		assertEquals(group, data.resolve(nether, BARREL, id -> true).group());
		data.prune(id -> true, pos -> CHEST);
		assertNull(data.resolve(nether, BARREL, id -> true));
	}

	@Test
	void enderChestIsNeverBindableAndReplacingBarrelWithEnderChestClearsBinding() {
		var data = new BindingSavedData();
		UUID group = UUID.randomUUID();
		assertFalse(data.bind(overworld, ENDER_CHEST, group));
		assertNull(data.resolve(overworld, ENDER_CHEST, id -> true));
		assertTrue(data.bind(overworld, BARREL, group));
		assertNull(data.resolve(overworld, ENDER_CHEST, id -> true));
		assertNull(data.resolve(overworld, BARREL, id -> true));
	}

	@Test
	void onlyVanillaContainersWithConsumingClientInteractionAreBindable() {
		for (String path : List.of("barrel", "chest", "trapped_chest"))
			assertTrue(BindingSavedData.bindable(Identifier.withDefaultNamespace(path)));
		for (String path : List.of("stone", "air", "ender_chest", "furnace", "crafting_table"))
			assertFalse(BindingSavedData.bindable(Identifier.withDefaultNamespace(path)));
		assertFalse(BindingSavedData.bindable(Identifier.fromNamespaceAndPath("other", "barrel")));
	}

	@Test
	void unloadedChunkDoesNotInvalidateBindingWhenSameContainerReloads() {
		var data = new BindingSavedData();
		UUID group = UUID.randomUUID();
		assertTrue(data.bind(overworld, BARREL, group));
		data.setDirty(false);
		data.prune(id -> true, pos -> null);
		assertFalse(data.isDirty());
		data.prune(id -> true, pos -> BARREL);
		assertEquals(group, data.resolve(overworld, BARREL, id -> true).group());
		assertFalse(data.isDirty());
	}

	@Test
	void codecRoundTripPreservesBindingIdentityAndRejectsUnknownVersion() {
		var data = new BindingSavedData();
		UUID first = UUID.randomUUID(), second = UUID.randomUUID();
		data.bind(overworld, BARREL, first);
		data.bind(nether, CHEST, second);
		var restored = roundTrip(data);
		assertFalse(restored.isDirty());
		assertEquals(new BindingSavedData.Binding(overworld, BARREL, first), restored.resolve(overworld, BARREL, id -> true));
		assertEquals(new BindingSavedData.Binding(nether, CHEST, second), restored.resolve(nether, CHEST, id -> true));
		CompoundTag encoded = (CompoundTag) BindingSavedData.CODEC.encodeStart(NbtOps.INSTANCE, data).getOrThrow();
		encoded.putInt("version", 2);
		assertTrue(BindingSavedData.CODEC.parse(NbtOps.INSTANCE, encoded).resultOrPartial().isEmpty());
	}

	@Test
	void payloadCannotRestoreAnEnderChestBinding() {
		var data = new BindingSavedData();
		data.bind(overworld, BARREL, UUID.randomUUID());
		CompoundTag encoded = (CompoundTag) BindingSavedData.CODEC.encodeStart(NbtOps.INSTANCE, data).getOrThrow();
		encoded.getListOrEmpty("bindings").getCompoundOrEmpty(0).putString("block", ENDER_CHEST.toString());
		assertTrue(BindingSavedData.CODEC.parse(NbtOps.INSTANCE, encoded).resultOrPartial().isEmpty());
	}

	private static BindingSavedData roundTrip(BindingSavedData data) {
		return BindingSavedData.CODEC.parse(NbtOps.INSTANCE,
			BindingSavedData.CODEC.encodeStart(NbtOps.INSTANCE, data).getOrThrow()).getOrThrow();
	}
}
