package dev.edmundlim.tchestmail.persistence;

import com.mojang.datafixers.util.Pair;
import com.mojang.serialization.*;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import dev.edmundlim.tchestmail.model.*;

import java.math.BigDecimal;
import java.util.*;

public final class StateCodecs {
	public static final int VERSION = 1;
	private static final Codec<UUID> UUID_CODEC = Codec.STRING.comapFlatMap(value -> {
		try {
			UUID uuid = UUID.fromString(value);
			if (!uuid.toString().equals(value)) throw new IllegalArgumentException("Noncanonical UUID");
			return DataResult.success(uuid);
		} catch (IllegalArgumentException e) {
			return DataResult.error(() -> "Invalid UUID: " + value);
		}
	}, UUID::toString);
	private static final Codec<Invite> INVITE = RecordCodecBuilder.create(i -> i.group(
			UUID_CODEC.fieldOf("group").forGetter(Invite::group),
			UUID_CODEC.fieldOf("player").forGetter(Invite::player),
			Codec.LONG.fieldOf("expires_at").forGetter(Invite::expiresAt)
	).apply(i, Invite::new));

	private StateCodecs() {}

	public record Decoded<S>(MailState<S> state, boolean migrated) {}

	private record GroupRecord<S>(UUID id, String name, UUID owner, List<UUID> members, List<Optional<S>> slots) {
		Group<S> toModel() { return new Group<>(id, name, owner, members, slots.stream().map(s -> s.orElse(null)).toList()); }
		static <S> GroupRecord<S> fromModel(Group<S> group) {
			return new GroupRecord<>(group.id(), group.name(), group.owner(), List.copyOf(group.members()), optionalSlots(group.slots()));
		}
	}

	private record DraftRecord<S>(UUID id, UUID sender, UUID recipient, List<Optional<S>> slots) {
		Draft<S> toModel() { return new Draft<>(id, sender, recipient, slots.stream().map(s -> s.orElse(null)).toList()); }
		static <S> DraftRecord<S> fromModel(Draft<S> draft) {
			return new DraftRecord<>(draft.id(), draft.sender(), draft.recipient(), optionalSlots(draft.slots()));
		}
	}

	private static <S> List<Optional<S>> optionalSlots(List<S> slots) {
		return slots.stream().map(Optional::ofNullable).toList();
	}

	private record Payload<S>(int version, List<GroupRecord<S>> groups, Map<UUID, List<S>> inboxes,
			Optional<List<Invite>> invites, Optional<List<DraftRecord<S>>> drafts,
			Optional<Map<UUID, List<S>>> returns, Optional<Map<String, UUID>> names) {

		DataResult<Decoded<S>> decode() {
			if (version != 0 && version != VERSION) return DataResult.error(() -> "Unsupported payload version: " + version);
			boolean legacy = version == 0;
			if (legacy != invites.isEmpty() || legacy != drafts.isEmpty() || legacy != returns.isEmpty() || legacy != names.isEmpty())
				return DataResult.error(() -> "Fields do not match payload version: " + version);
			try {
				Map<UUID, Inbox<S>> mail = new LinkedHashMap<>();
				Map<UUID, List<S>> returned = returns.orElse(Map.of());
				for (var entry : inboxes.entrySet())
					mail.put(entry.getKey(), new Inbox<>(entry.getValue(), returned.getOrDefault(entry.getKey(), List.of())));
				for (var entry : returned.entrySet())
					mail.computeIfAbsent(entry.getKey(), ignored -> new Inbox<>(List.of(), entry.getValue()));
				MailState<S> state = new MailState<>(groups.stream().map(GroupRecord::toModel).toList(), mail,
						invites.orElse(List.of()), drafts.orElse(List.of()).stream().map(DraftRecord::toModel).toList(), names.orElse(Map.of()));
				return DataResult.success(new Decoded<>(state, legacy));
			} catch (IllegalArgumentException | NullPointerException e) {
				return DataResult.error(() -> "Invalid saved data: " + e.getMessage());
			}
		}

		static <S> Payload<S> encode(Decoded<S> decoded) {
			MailState<S> state = decoded.state();
			Map<UUID, List<S>> inboxes = new LinkedHashMap<>();
			Map<UUID, List<S>> returns = new LinkedHashMap<>();
			for (var entry : state.inboxes().entrySet()) {
				inboxes.put(entry.getKey(), entry.getValue().mail());
				returns.put(entry.getKey(), entry.getValue().returns());
			}
			return new Payload<>(VERSION, state.groups().stream().map(GroupRecord::fromModel).toList(), inboxes,
					Optional.of(state.invites()), Optional.of(state.drafts().stream().map(DraftRecord::fromModel).toList()),
					Optional.of(returns), Optional.of(state.knownNames()));
		}
	}

	public static <S> Codec<Decoded<S>> state(Codec<S> stack, Codec<Optional<S>> slot) {
		Codec<GroupRecord<S>> group = RecordCodecBuilder.create(i -> i.group(
				UUID_CODEC.fieldOf("id").forGetter(GroupRecord::id),
				Codec.STRING.fieldOf("name").forGetter(GroupRecord::name),
				UUID_CODEC.fieldOf("owner").forGetter(GroupRecord::owner),
				UUID_CODEC.listOf().fieldOf("members").forGetter(GroupRecord::members),
				slot.listOf().fieldOf("slots").forGetter(GroupRecord::slots)
		).apply(i, GroupRecord::new));
		Codec<DraftRecord<S>> draft = RecordCodecBuilder.create(i -> i.group(
				UUID_CODEC.fieldOf("id").forGetter(DraftRecord::id),
				UUID_CODEC.fieldOf("sender").forGetter(DraftRecord::sender),
				UUID_CODEC.fieldOf("recipient").forGetter(DraftRecord::recipient),
				slot.listOf().fieldOf("slots").forGetter(DraftRecord::slots)
		).apply(i, DraftRecord::new));
		Codec<Map<UUID, List<S>>> mail = Codec.unboundedMap(UUID_CODEC, stack.listOf());
		Codec<Payload<S>> payload = RecordCodecBuilder.create(i -> i.group(
				Codec.INT.fieldOf("version").forGetter(Payload::version),
				group.listOf().fieldOf("groups").forGetter(Payload::groups),
				mail.fieldOf("inboxes").forGetter(Payload::inboxes),
				INVITE.listOf().optionalFieldOf("invites").forGetter(Payload::invites),
				draft.listOf().optionalFieldOf("drafts").forGetter(Payload::drafts),
				mail.optionalFieldOf("returns").forGetter(Payload::returns),
				Codec.unboundedMap(Codec.STRING, UUID_CODEC).optionalFieldOf("known_names").forGetter(Payload::names)
		).apply(i, Payload::new));
		Codec<Decoded<S>> decoded = strict(payload).comapFlatMap(Payload::decode, Payload::encode);
		return Codec.of(decoded, new Decoder<>() {
			@Override
			public <T> DataResult<Pair<Decoded<S>, T>> decode(DynamicOps<T> ops, T input) {
				return ops.getMap(input).flatMap(map -> {
					T raw = map.get("version");
					if (raw == null) return DataResult.error(() -> "Missing version");
					return ops.getNumberValue(raw).flatMap(number -> {
						int version;
						try {
							version = new BigDecimal(number.toString()).intValueExact();
						} catch (ArithmeticException | NumberFormatException e) {
							return DataResult.error(() -> "Invalid payload version: " + number);
						}
						if (version == 0) {
							Set<String> keys = new HashSet<>();
							map.entries().forEach(entry -> ops.getStringValue(entry.getFirst()).result().ifPresent(keys::add));
							if (!keys.equals(Set.of("version", "groups", "inboxes")) || map.entries().count() != 3)
								return DataResult.error(() -> "Unrecognized legacy payload fields");
						}
						return decoded.decode(ops, input);
					});
				});
			}
		});
	}

	// SavedDataStorage accepts partial decode results; reject them before model construction.
	static <A> Codec<A> strict(Codec<A> codec) {
		return Codec.of(codec, new Decoder<>() {
			@Override
			public <T> DataResult<Pair<A, T>> decode(DynamicOps<T> ops, T input) {
				DataResult<Pair<A, T>> result = codec.decode(ops, input);
				if (result.isError()) return DataResult.error(() -> result.error().orElseThrow().message());
				return result;
			}
		});
	}
}
