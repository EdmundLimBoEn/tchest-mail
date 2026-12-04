package dev.edmundlim.tchestmail.model;

import java.util.*;

public final class Group<S> {
	private final UUID id;
	private final String name;
	private final UUID owner;
	private final Set<UUID> members;
	private final List<S> slots;

	public Group(UUID id, String name, UUID owner, Collection<UUID> members, List<S> slots) {
		this.id = Objects.requireNonNull(id);
		this.name = Objects.requireNonNull(name);
		this.owner = Objects.requireNonNull(owner);
		this.members = new LinkedHashSet<>(members);
		if (name.isBlank() || !this.members.contains(owner) || this.members.contains(null)
				|| this.members.size() != members.size() || (slots.size() != 27 && slots.size() != 54)) {
			throw new IllegalArgumentException("Invalid group");
		}
		List<S> backing = new ArrayList<>(slots);
		this.slots = new AbstractList<>() {
			@Override public S get(int index) { return backing.get(index); }
			@Override public int size() { return backing.size(); }
			@Override public S set(int index, S value) { return backing.set(index, value); }
		};
	}

	public UUID id() { return id; }
	public String name() { return name; }
	public UUID owner() { return owner; }
	public Set<UUID> members() { return Collections.unmodifiableSet(members); }
	public List<S> slots() { return slots; }

	void addMember(UUID player) { members.add(player); }
	void removeMember(UUID player) { members.remove(player); }
}
