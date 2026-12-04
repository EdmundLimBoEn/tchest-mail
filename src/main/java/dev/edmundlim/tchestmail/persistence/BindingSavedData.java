package dev.edmundlim.tchestmail.persistence;

import com.mojang.serialization.Codec;
import com.mojang.serialization.DataResult;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import dev.edmundlim.tchestmail.TChestMail;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Function;
import java.util.function.Predicate;
import net.minecraft.core.GlobalPos;
import net.minecraft.core.UUIDUtil;
import net.minecraft.resources.Identifier;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.dimension.DimensionType;
import net.minecraft.world.level.saveddata.SavedData;
import net.minecraft.world.level.saveddata.SavedDataType;
import net.minecraft.world.level.storage.LevelResource;

public final class BindingSavedData extends SavedData {
	private static final int VERSION = 1;
	public record Binding(GlobalPos location, Identifier block, UUID group) {}

	private static final Codec<Binding> BINDING_CODEC = RecordCodecBuilder.create(i -> i.group(
		GlobalPos.CODEC.fieldOf("location").forGetter(Binding::location),
		Identifier.CODEC.fieldOf("block").forGetter(Binding::block),
		UUIDUtil.CODEC.fieldOf("group").forGetter(Binding::group)
	).apply(i, Binding::new));

	private record Payload(int version, List<Binding> bindings) {
		DataResult<BindingSavedData> decode() {
			if (version != VERSION) return DataResult.error(() -> "Unsupported binding version: " + version);
			BindingSavedData data = new BindingSavedData();
			for (Binding binding : bindings) {
				if (!bindable(binding.block()) || data.bindings.putIfAbsent(binding.location(), binding) != null)
					return DataResult.error(() -> "Invalid or duplicate binding: " + binding);
			}
			return DataResult.success(data);
		}
	}

	private static final Codec<Payload> PAYLOAD_CODEC = RecordCodecBuilder.create(i -> i.group(
		Codec.INT.fieldOf("version").forGetter(Payload::version),
		BINDING_CODEC.listOf().fieldOf("bindings").forGetter(Payload::bindings)
	).apply(i, Payload::new));

	public static final Codec<BindingSavedData> CODEC = StateCodecs.strict(PAYLOAD_CODEC).comapFlatMap(
		Payload::decode, data -> new Payload(VERSION, List.copyOf(data.bindings.values())));
	public static final SavedDataType<BindingSavedData> TYPE = new SavedDataType<>(
		Identifier.fromNamespaceAndPath("tchestmail", "bindings"), BindingSavedData::new, CODEC, null);

	private final Map<GlobalPos, Binding> bindings = new LinkedHashMap<>();

	public static boolean bindable(Identifier block) {
		return block != null && Identifier.DEFAULT_NAMESPACE.equals(block.getNamespace())
			&& !switch (block.getPath()) {
				case "ender_chest", "air", "cave_air", "void_air" -> true;
				default -> false;
			};
	}

	public boolean bind(GlobalPos location, Identifier block, UUID group) {
		if (!bindable(block) || bindings.containsKey(location)) return false;
		GlobalPos key = GlobalPos.of(location.dimension(), location.pos().immutable());
		bindings.put(key, new Binding(key, block, group));
		setDirty();
		return true;
	}

	public boolean unbind(GlobalPos location) {
		if (bindings.remove(location) == null) return false;
		setDirty();
		return true;
	}

	public Binding resolve(GlobalPos location, Identifier currentBlock, Predicate<UUID> groupExists) {
		Binding binding = bindings.get(location);
		if (binding != null && (!binding.block().equals(currentBlock) || !groupExists.test(binding.group()))) {
			unbind(location);
			return null;
		}
		return binding;
	}

	// A null block ID means the location is not loaded; never force-load a chunk to validate it.
	public void prune(Predicate<UUID> groupExists, Function<GlobalPos, Identifier> loadedBlock) {
		if (bindings.values().removeIf(binding -> {
			if (!groupExists.test(binding.group())) return true;
			Identifier current = loadedBlock.apply(binding.location());
			return current != null && !binding.block().equals(current);
		})) setDirty();
	}

	public static BindingSavedData load(MinecraftServer server) {
		var storage = server.overworld().getDataStorage();
		Path dataDir = DimensionType.getStorageFolder(Level.OVERWORLD, server.getWorldPath(LevelResource.ROOT)).resolve("data");
		Path file = TYPE.id().withSuffix(".dat").resolveAgainst(dataDir);
		BindingSavedData data = MailSavedData.loadGuarded(file, () -> storage.get(TYPE), () -> storage.computeIfAbsent(TYPE));
		if (data == null) TChestMail.LOGGER.error("Bound block data unavailable; preserving {}", file);
		return data;
	}
}
