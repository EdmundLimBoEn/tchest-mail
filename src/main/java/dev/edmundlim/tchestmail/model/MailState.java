package dev.edmundlim.tchestmail.model;

import java.util.*;

public final class MailState<S> {
	public static final long INVITE_TTL = 24 * 60 * 60 * 1000L;
	public enum Result {
		OK, INVALID_NAME, INVALID_SIZE, DUPLICATE_NAME, NO_GROUP, NOT_OWNER, NOT_MEMBER,
		OWNER_CANNOT_LEAVE, OWNER_CANNOT_KICK, ALREADY_MEMBER, ALREADY_INVITED, NO_INVITE, EXPIRED_INVITE
	}

	private final Map<UUID, Group<S>> groups = new LinkedHashMap<>();
	private final Map<UUID, Inbox<S>> inboxes = new LinkedHashMap<>();
	private final Map<UUID, Draft<S>> drafts = new LinkedHashMap<>();
	private final List<Invite> invites = new ArrayList<>();
	private final Map<String, UUID> knownNames = new LinkedHashMap<>();

	public MailState() {}

	public MailState(Collection<Group<S>> groups, Map<UUID, Inbox<S>> inboxes, Collection<Invite> invites,
			Collection<Draft<S>> drafts, Map<String, UUID> knownNames) {
		Set<String> names = new HashSet<>();
		for (Group<S> group : groups) {
			if (this.groups.putIfAbsent(group.id(), group) != null || !names.add(fold(group.name())))
				throw new IllegalArgumentException("Duplicate group");
		}
		this.inboxes.putAll(inboxes);
		Set<List<UUID>> pairs = new HashSet<>();
		for (Invite invite : invites) {
			Group<S> group = group(invite.group());
			if (group == null || group.members().contains(invite.player())
					|| !pairs.add(List.of(invite.group(), invite.player())))
				throw new IllegalArgumentException("Invalid invite");
			this.invites.add(invite);
		}
		for (Draft<S> draft : drafts) {
			if (this.drafts.putIfAbsent(draft.id(), draft) != null) throw new IllegalArgumentException("Duplicate draft");
		}
		Set<UUID> players = new HashSet<>();
		for (var entry : knownNames.entrySet()) {
			if (entry.getKey().isBlank() || !entry.getKey().equals(fold(entry.getKey()))
					|| !players.add(entry.getValue())) throw new IllegalArgumentException("Invalid player name");
			this.knownNames.put(entry.getKey(), Objects.requireNonNull(entry.getValue()));
		}
	}

	private static String fold(String name) { return name.toLowerCase(Locale.ROOT); }
	public Collection<Group<S>> groups() { return Collections.unmodifiableCollection(groups.values()); }
	public Group<S> group(UUID id) { return groups.get(id); }
	public Group<S> group(String name) {
		return groups.values().stream().filter(group -> fold(group.name()).equals(fold(name))).findFirst().orElse(null);
	}
	public List<Group<S>> groupsFor(UUID player) {
		return groups.values().stream().filter(group -> group.members().contains(player)).toList();
	}
	public List<Invite> invites() { return Collections.unmodifiableList(invites); }
	public List<Invite> invitesFor(UUID player, long now) {
		return invites.stream().filter(invite -> invite.player().equals(player) && invite.liveAt(now)).toList();
	}
	public Map<UUID, Inbox<S>> inboxes() { return Collections.unmodifiableMap(inboxes); }
	public Inbox<S> inbox(UUID player) { return inboxes.computeIfAbsent(player, ignored -> new Inbox<>()); }
	public Collection<Draft<S>> drafts() { return Collections.unmodifiableCollection(drafts.values()); }
	public Map<String, UUID> knownNames() { return Collections.unmodifiableMap(knownNames); }
	public UUID knownPlayer(String name) { return knownNames.get(fold(name)); }
	public void recordPlayer(UUID player, String name) {
		knownNames.values().removeIf(player::equals);
		knownNames.put(fold(name), player);
	}

	public Result create(UUID owner, String name, int size) {
		if (name.isBlank()) return Result.INVALID_NAME;
		if (size != 27 && size != 54) return Result.INVALID_SIZE;
		if (group(name) != null) return Result.DUPLICATE_NAME;
		UUID id = UUID.randomUUID();
		groups.put(id, new Group<>(id, name, owner, List.of(owner), Collections.nCopies(size, null)));
		return Result.OK;
	}

	public Result invite(UUID actor, UUID target, UUID id, long now) {
		Group<S> group = group(id);
		if (group == null) return Result.NO_GROUP;
		if (!group.owner().equals(actor)) return Result.NOT_OWNER;
		if (group.members().contains(target)) return Result.ALREADY_MEMBER;
		Invite prior = findInvite(target, id);
		if (prior != null && prior.liveAt(now)) return Result.ALREADY_INVITED;
		invites.remove(prior);
		invites.add(new Invite(id, target, Math.addExact(now, INVITE_TTL)));
		return Result.OK;
	}

	private Invite findInvite(UUID player, UUID id) {
		return invites.stream().filter(invite -> invite.player().equals(player) && invite.group().equals(id)).findFirst().orElse(null);
	}

	public Result accept(UUID player, UUID id, long now) {
		Group<S> group = group(id);
		if (group == null) return Result.NO_GROUP;
		if (group.members().contains(player)) return Result.ALREADY_MEMBER;
		Invite invite = findInvite(player, id);
		if (invite == null) return Result.NO_INVITE;
		if (!invite.liveAt(now)) return Result.EXPIRED_INVITE;
		invites.remove(invite);
		group.addMember(player);
		return Result.OK;
	}

	public Result leave(UUID player, UUID id) {
		Group<S> group = group(id);
		if (group == null) return Result.NO_GROUP;
		if (group.owner().equals(player)) return Result.OWNER_CANNOT_LEAVE;
		if (!group.members().contains(player)) return Result.NOT_MEMBER;
		group.removeMember(player);
		return Result.OK;
	}

	public Result kick(UUID actor, UUID target, UUID id, boolean admin) {
		Group<S> group = group(id);
		if (group == null) return Result.NO_GROUP;
		if (!admin && !group.owner().equals(actor)) return Result.NOT_OWNER;
		if (group.owner().equals(target)) return Result.OWNER_CANNOT_KICK;
		if (!group.members().contains(target)) return Result.NOT_MEMBER;
		group.removeMember(target);
		return Result.OK;
	}

	public Result disband(UUID actor, UUID id, boolean admin) {
		Group<S> group = group(id);
		if (group == null) return Result.NO_GROUP;
		if (!admin && !group.owner().equals(actor)) return Result.NOT_OWNER;
		deliver(group.owner(), group.owner(), group.slots().stream().filter(Objects::nonNull).toList());
		Collections.fill(group.slots(), null);
		groups.remove(id);
		invites.removeIf(invite -> invite.group().equals(id));
		return Result.OK;
	}

	public boolean deliver(UUID sender, UUID recipient, List<S> batch) {
		if (batch.isEmpty()) return true;
		if (inbox(recipient).deliver(batch)) return true;
		returnItems(sender, batch);
		return false;
	}

	public void returnItems(UUID player, List<S> batch) {
		if (!batch.isEmpty()) inbox(player).returnItems(batch);
	}

	public Draft<S> beginDraft(UUID sender, UUID recipient) {
		Draft<S> draft = new Draft<>(UUID.randomUUID(), sender, recipient, Collections.nCopies(27, null));
		drafts.put(draft.id(), draft);
		return draft;
	}

	public boolean settleDraft(UUID id) {
		Draft<S> draft = drafts.get(id);
		if (draft == null) return false;
		boolean delivered = deliver(draft.sender(), draft.recipient(),
				draft.slots().stream().filter(Objects::nonNull).toList());
		Collections.fill(draft.slots(), null);
		drafts.remove(id);
		return delivered;
	}

	public void settleOrphanDrafts() {
		for (UUID id : List.copyOf(drafts.keySet())) settleDraft(id);
	}
}
