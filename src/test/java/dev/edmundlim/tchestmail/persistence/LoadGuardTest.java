package dev.edmundlim.tchestmail.persistence;

import dev.edmundlim.tchestmail.TestBootstrap;
import net.minecraft.nbt.*;
import net.minecraft.core.component.DataComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.util.datafix.DataFixTypes;
import net.minecraft.world.level.storage.SavedDataStorage;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.*;
import java.util.List;
import java.util.UUID;
import static org.junit.jupiter.api.Assertions.*;

class LoadGuardTest {
	@TempDir Path directory;

	private Path file() {
		return MailSavedData.TYPE.id().withSuffix(".dat").resolveAgainst(directory);
	}

	// The standalone JUnit runner does not apply Fabric's null-DFU pass-through mixin.
	private SavedDataStorage storage() {
		return new SavedDataStorage(directory, null, TestBootstrap.registries()) {
			@Override
			public CompoundTag readTagFromDisk(Path path, DataFixTypes type, int version) throws IOException {
				return NbtIo.readCompressed(path, NbtAccounter.unlimitedHeap());
			}
		};
	}

	private MailSavedData load(SavedDataStorage storage) {
		return MailSavedData.load(storage, directory);
	}

	@Test
	void absentFileCanBeCreatedButUndecodableFilesArePreservedByteForByte() throws Exception {
		try (var storage = storage()) {
			assertNotNull(load(storage));
		}
		assertTrue(Files.exists(file()));

		var root = NbtIo.readCompressed(file(), NbtAccounter.unlimitedHeap());
		root.getCompoundOrEmpty("data").putInt("version", 15);
		NbtIo.writeCompressed(root, file());
		byte[] bytes = Files.readAllBytes(file());
		try (var storage = storage()) {
			assertNull(load(storage));
		}
		assertArrayEquals(bytes, Files.readAllBytes(file()));

		Files.write(file(), new byte[]{1, 2, 3, 4});
		bytes = Files.readAllBytes(file());
		try (var storage = storage()) {
			assertNull(load(storage));
		}
		assertArrayEquals(bytes, Files.readAllBytes(file()));
	}
	@Test
	void malformedVersionsAndLegacyFieldsAndUuidKeysPreserveOriginalFile() throws Exception {
		try (var storage = storage()) {
			assertNotNull(load(storage));
		}
		CompoundTag original = NbtIo.readCompressed(file(), NbtAccounter.unlimitedHeap());
		for (Tag version : List.of(DoubleTag.valueOf(1.5), LongTag.valueOf(4294967297L))) {
			var root = original.copy();
			root.getCompoundOrEmpty("data").put("version", version);
			assertRejectedAndPreserved(root);
		}
		var malformed = original.copy();
		malformed.getCompoundOrEmpty("data").getCompoundOrEmpty("inboxes").put("1-2-3-4-5", new ListTag());
		assertRejectedAndPreserved(malformed);

		var legacy = new CompoundTag();
		legacy.putInt("version", 0);
		legacy.put("groups", new ListTag());
		legacy.put("inboxes", new CompoundTag());
		var root = original.copy();
		root.put("data", legacy);
		legacy.put("unrecognized", new CompoundTag());
		assertRejectedAndPreserved(root);
		legacy.remove("unrecognized");
		NbtIo.writeCompressed(root, file());
		try (var storage = storage()) {
			assertNotNull(load(storage));
		}
		assertEquals(1, NbtIo.readCompressed(file(), NbtAccounter.unlimitedHeap())
				.getCompoundOrEmpty("data").getIntOr("version", -1));
	}

	@Test
	void startupSettlesOrphanDraftOnceAcrossReopen() {
		var sender = UUID.randomUUID();
		var recipient = UUID.randomUUID();
		TestBootstrap.registries();
		var stack = new ItemStack(Items.DIAMOND, 7);
		stack.set(DataComponents.CUSTOM_NAME, Component.literal("Draft"));
		try (var storage = storage()) {
			var saved = load(storage);
			saved.state().beginDraft(sender, recipient).slots().set(12, stack.copy());
			saved.setDirty();
			storage.saveAndJoin();
		}
		for (int i = 0; i < 2; i++) {
			try (var storage = storage()) {
				var saved = i == 0 ? load(storage) : storage.get(MailSavedData.TYPE);
				assertNotNull(saved);
				assertTrue(saved.state().drafts().isEmpty());
				var entries = saved.state().inbox(recipient).entries();
				assertEquals(1, entries.size());
				assertTrue(ItemStack.matches(stack, entries.getFirst()));
				storage.saveAndJoin();
			}
		}
	}

	private void assertRejectedAndPreserved(CompoundTag root) throws Exception {
		NbtIo.writeCompressed(root, file());
		byte[] original = Files.readAllBytes(file());
		try (var storage = storage()) {
			assertNull(load(storage));
		}
		assertArrayEquals(original, Files.readAllBytes(file()));
	}

}
