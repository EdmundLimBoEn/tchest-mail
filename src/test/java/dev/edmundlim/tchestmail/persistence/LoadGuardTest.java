package dev.edmundlim.tchestmail.persistence;

import dev.edmundlim.tchestmail.TestBootstrap;
import net.minecraft.nbt.*;
import net.minecraft.util.datafix.DataFixTypes;
import net.minecraft.world.level.storage.SavedDataStorage;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.*;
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
		return MailSavedData.loadGuarded(file(), () -> storage.get(MailSavedData.TYPE),
				() -> storage.computeIfAbsent(MailSavedData.TYPE));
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
}
