package dev.edmundlim.tchestmail.persistence;

import com.mojang.serialization.Codec;
import com.mojang.serialization.DataResult;
import dev.edmundlim.tchestmail.TChestMail;
import dev.edmundlim.tchestmail.model.MailState;
import net.minecraft.resources.Identifier;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.dimension.DimensionType;
import net.minecraft.world.level.saveddata.SavedData;
import net.minecraft.world.level.saveddata.SavedDataType;
import net.minecraft.world.level.storage.LevelResource;
import net.minecraft.world.level.storage.SavedDataStorage;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Optional;
import java.util.function.Supplier;

public final class MailSavedData extends SavedData {
	public static final Codec<MailSavedData> CODEC = StateCodecs.state(
			ItemStack.CODEC.validate(stack -> stack.isEmpty() ? DataResult.error(() -> "Empty inbox entry") : DataResult.success(stack)),
			ItemStack.OPTIONAL_CODEC.xmap(stack -> stack.isEmpty() ? Optional.empty() : Optional.of(stack),
					slot -> slot.orElse(ItemStack.EMPTY))
	).xmap(decoded -> {
		MailSavedData saved = new MailSavedData(decoded.state());
		if (decoded.migrated()) saved.setDirty();
		return saved;
	}, saved -> new StateCodecs.Decoded<>(saved.state(), false));

	public static final SavedDataType<MailSavedData> TYPE = new SavedDataType<>(
			Identifier.fromNamespaceAndPath("tchestmail", "state"), MailSavedData::new, CODEC, null);
	private final MailState<ItemStack> state;

	public MailSavedData() { this(new MailState<>()); }
	public MailSavedData(MailState<ItemStack> state) { this.state = state; }
	public MailState<ItemStack> state() { return state; }

	public static MailSavedData load(MinecraftServer server) {
		SavedDataStorage storage = server.overworld().getDataStorage();
		Path dataDir = DimensionType.getStorageFolder(Level.OVERWORLD, server.getWorldPath(LevelResource.ROOT)).resolve("data");
		return load(storage, dataDir);
	}

	static MailSavedData load(SavedDataStorage storage, Path dataDir) {
		Path file = TYPE.id().withSuffix(".dat").resolveAgainst(dataDir);
		MailSavedData saved = loadGuarded(file, () -> storage.get(TYPE), () -> storage.computeIfAbsent(TYPE));
		if (saved == null) {
			TChestMail.LOGGER.error("TChest Mail data unavailable; preserving {}", file);
			return null;
		}
		if (!saved.state.drafts().isEmpty()) {
			saved.state.settleOrphanDrafts();
			saved.setDirty();
		}
		return saved;
	}

	static <T> T loadGuarded(Path file, Supplier<T> read, Supplier<T> create) {
		T existing = read.get();
		if (existing != null) return existing;
		return Files.notExists(file, java.nio.file.LinkOption.NOFOLLOW_LINKS) ? create.get() : null;
	}
}
