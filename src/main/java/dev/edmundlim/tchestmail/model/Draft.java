package dev.edmundlim.tchestmail.model;

import java.util.*;

public record Draft<S>(UUID id, UUID sender, UUID recipient, List<S> slots) {
	public Draft {
		Objects.requireNonNull(id);
		Objects.requireNonNull(sender);
		Objects.requireNonNull(recipient);
		if (sender.equals(recipient) || slots.size() != 27) throw new IllegalArgumentException("Invalid draft");
		List<S> backing = new ArrayList<>(slots);
		slots = new AbstractList<>() {
			@Override public S get(int index) { return backing.get(index); }
			@Override public int size() { return backing.size(); }
			@Override public S set(int index, S value) { return backing.set(index, value); }
		};
	}
}
