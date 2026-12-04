package dev.edmundlim.tchestmail.model;

import java.util.*;

public final class Inbox<S> {
	public static final int CAPACITY = 65_536;
	public static final int PAGE_SIZE = 45;
	private final List<S> mail;
	private final List<S> returns;
	private long revision;

	public Inbox() { this(List.of(), List.of()); }

	public Inbox(List<S> mail, List<S> returns) {
		if (mail.size() > CAPACITY) throw new IllegalArgumentException("Inbox capacity exceeded");
		this.mail = new ArrayList<>(List.copyOf(mail));
		this.returns = new ArrayList<>(List.copyOf(returns));
	}

	public List<S> mail() { return Collections.unmodifiableList(mail); }
	public List<S> returns() { return Collections.unmodifiableList(returns); }
	public List<S> entries() {
		List<S> all = new ArrayList<>(mail.size() + returns.size());
		all.addAll(mail);
		all.addAll(returns);
		return Collections.unmodifiableList(all);
	}
	public int size() { return mail.size() + returns.size(); }
	public int pages() { return Math.max(1, (size() + PAGE_SIZE - 1) / PAGE_SIZE); }
	public long revision() { return revision; }
	public S entry(int index) { return index < mail.size() ? mail.get(index) : returns.get(index - mail.size()); }
	public List<S> page(int index) {
		if (index < 0 || index >= pages()) throw new IndexOutOfBoundsException(index);
		List<S> page = new ArrayList<>();
		for (int i = index * PAGE_SIZE; i < Math.min(size(), (index + 1) * PAGE_SIZE); i++) page.add(entry(i));
		return List.copyOf(page);
	}

	boolean deliver(List<S> batch) {
		if (batch.size() > CAPACITY - mail.size()) return false;
		if (!batch.isEmpty()) {
			mail.addAll(List.copyOf(batch));
			revision++;
		}
		return true;
	}

	void returnItems(List<S> batch) {
		if (!batch.isEmpty()) {
			returns.addAll(List.copyOf(batch));
			revision++;
		}
	}

	public void take(int index, S remainder) {
		List<S> list = index < mail.size() ? mail : returns;
		int local = index < mail.size() ? index : index - mail.size();
		if (remainder == null) list.remove(local);
		else list.set(local, remainder);
		revision++;
	}
}
