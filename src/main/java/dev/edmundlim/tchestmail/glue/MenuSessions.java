package dev.edmundlim.tchestmail.glue;

import dev.edmundlim.tchestmail.model.Draft;
import dev.edmundlim.tchestmail.model.Group;
import dev.edmundlim.tchestmail.model.MailState;
import dev.edmundlim.tchestmail.persistence.MailSavedData;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Predicate;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.SimpleMenuProvider;
import net.minecraft.world.item.ItemStack;

public final class MenuSessions {
	private record Session(ServerPlayer player, ManagedChestMenu menu, UUID group, Draft<ItemStack> draft) {}

	private final MinecraftServer server;
	private final MailSavedData data;
	private final Map<UUID, GroupContainer> groups = new HashMap<>();
	private final Map<UUID, Session> sessions = new HashMap<>();
	private boolean saveRequested;
	private boolean stopping;

	public MenuSessions(MinecraftServer server, MailSavedData data) {
		this.server = server;
		this.data = data;
	}

	public MailState<ItemStack> state() {
		return data.state();
	}

	boolean isStopping() {
		return stopping;
	}

	void dirty() {
		data.setDirty();
	}

	public void changed() {
		dirty();
		saveRequested = true;
	}

	public boolean openGroup(ServerPlayer player, Group<ItemStack> group, boolean admin) {
		Predicate<ServerPlayer> access = viewer -> state().group(group.id()) == group
				&& (group.members().contains(viewer.getUUID())
				|| admin && Permissions.admin(viewer.createCommandSourceStack()));
		if (!canOpen(player) || !access.test(player)) return false;
		GroupContainer container = groups.computeIfAbsent(group.id(),
				ignored -> new GroupContainer(group.slots(), data::setDirty));
		return player.openMenu(new SimpleMenuProvider((id, inventory, viewer) -> {
			ManagedChestMenu menu = new ManagedChestMenu(id, inventory, container, this, player, access);
			track(new Session(player, menu, group.id(), null));
			return menu;
		}, Messages.groupTitle(group.name()))).isPresent();
	}

	public boolean openInbox(ServerPlayer player, UUID owner, boolean readOnly) {
		Predicate<ServerPlayer> access = viewer -> readOnly
				? Permissions.admin(viewer.createCommandSourceStack())
				: owner.equals(viewer.getUUID()) && Permissions.mail(viewer.createCommandSourceStack());
		if (!canOpen(player) || !access.test(player)) return false;
		return player.openMenu(new SimpleMenuProvider((id, inventory, viewer) -> {
			InboxMenu menu = new InboxMenu(id, inventory, this, player, state().inbox(owner), readOnly, access);
			track(new Session(player, menu, null, null));
			return menu;
		}, readOnly ? Messages.ADMIN_INBOX_TITLE : Messages.INBOX_TITLE)).isPresent();
	}

	public boolean openDraft(ServerPlayer player, UUID recipient) {
		Predicate<ServerPlayer> access = viewer -> Permissions.mail(viewer.createCommandSourceStack());
		if (!canOpen(player) || !access.test(player) || player.getUUID().equals(recipient)) return false;
		return player.openMenu(new SimpleMenuProvider((id, inventory, viewer) -> {
			Draft<ItemStack> draft = state().beginDraft(player.getUUID(), recipient);
			GroupContainer container = new GroupContainer(draft.slots(), data::setDirty);
			ManagedChestMenu menu = new ManagedChestMenu(id, inventory, container, this, player, access);
			track(new Session(player, menu, null, draft));
			data.setDirty();
			return menu;
		}, Messages.DRAFT_TITLE)).isPresent();
	}

	private boolean canOpen(ServerPlayer player) {
		if (stopping || player.hasDisconnected() || !player.isAlive() || player.isSpectator()
				|| !AuthGate.allowed(player)) return false;
		Session prior = sessions.get(player.getUUID());
		if (prior != null && prior.player() != player) close(prior, true, false);
		return true;
	}

	private void track(Session session) {
		sessions.put(session.player().getUUID(), session);
	}

	boolean isTracked(ServerPlayer player, ManagedChestMenu menu) {
		Session session = sessions.get(player.getUUID());
		return session != null && session.player() == player && session.menu() == menu;
	}

	void returnCursor(ServerPlayer player, ItemStack cursor, boolean disconnecting) {
		state().returnItems(player.getUUID(), List.of(cursor));
		changed();
		if (!stopping && !disconnecting) player.sendSystemMessage(Messages.CURSOR_RETURNED);
	}

	void finished(ServerPlayer player, ManagedChestMenu menu) {
		if (!isTracked(player, menu)) return;
		Session session = sessions.remove(player.getUUID());
		Draft<ItemStack> draft = session.draft();
		if (draft != null) {
			menu.getContainer().setChanged();
			int stackCount = (int) draft.slots().stream().filter(stack -> stack != null && !stack.isEmpty()).count();
			boolean delivered = state().settleDraft(draft.id());
			if (stackCount > 0 && !stopping) {
				if (delivered) {
					notifyPlayer(draft.recipient(), Messages.mailReceived(stackCount));
					if (!menu.isDisconnecting()) notifyPlayer(draft.sender(), Messages.mailSent(stackCount));
				} else if (!menu.isDisconnecting()) {
					notifyPlayer(draft.sender(), Messages.mailReturned(stackCount));
				}
			}
		}
		changed();
	}

	public void closeGroup(UUID group, UUID viewer) {
		if (viewer == null) {
			closeGroupAll(group);
			return;
		}
		Session session = sessions.get(viewer);
		if (session != null && group.equals(session.group())) close(session, false, true);
	}

	public void closeGroupAll(UUID group) {
		for (Session session : List.copyOf(sessions.values())) {
			if (group.equals(session.group())) close(session, false, true);
		}
		groups.remove(group);
	}

	private void close(Session session, boolean disconnecting, boolean sendPacket) {
		if (!isTracked(session.player(), session.menu())) return;
		ServerPlayer player = session.player();
		if (disconnecting) session.menu().markDisconnecting();
		if (player.containerMenu != session.menu()) {
			// Never close an unrelated vanilla screen if another mod switched menus.
			session.menu().removed(player);
		} else if (sendPacket && !session.menu().isDisconnecting()) {
			player.closeContainer();
		} else {
			player.doCloseContainer();
		}
	}

	public void join(ServerPlayer player) {
		state().recordPlayer(player.getUUID(), player.getGameProfile().name());
		changed();
		int count = state().inbox(player.getUUID()).size();
		if (count > 0) player.sendSystemMessage(Messages.mailPending(count));
	}

	void notifyPlayer(UUID uuid, Component message) {
		ServerPlayer player = server.getPlayerList().getPlayer(uuid);
		if (player != null && !player.hasDisconnected()) player.sendSystemMessage(message);
	}

	public void leave(ServerPlayer player) {
		Session session = sessions.get(player.getUUID());
		if (session != null && session.player() == player) close(session, true, false);
	}

	public void disconnect(ServerPlayer player) {
		if (server.isSameThread()) leave(player);
		else server.execute(() -> {
			if (server.isSameThread() && !stopping) leave(player);
		});
	}

	public void tick() {
		if (!stopping && saveRequested) {
			saveRequested = false;
			server.overworld().getDataStorage().scheduleSave();
		}
	}

	public void stop() {
		stopping = true;
		for (Session session : List.copyOf(sessions.values())) close(session, false, false);
		// A dirty snapshot chains behind earlier queued writes even if the last close already cleared the flag.
		data.setDirty();
		server.overworld().getDataStorage().saveAndJoin();
	}
}
