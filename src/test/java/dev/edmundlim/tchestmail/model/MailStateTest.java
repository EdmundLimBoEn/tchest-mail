package dev.edmundlim.tchestmail.model;

import org.junit.jupiter.api.Test;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;
import static dev.edmundlim.tchestmail.model.MailState.Result.*;

class MailStateTest {
	private final UUID owner = UUID.randomUUID();
	private final UUID member = UUID.randomUUID();
	private final UUID outsider = UUID.randomUUID();
	private final MailState<Integer> state = new MailState<>();

	private Group<Integer> group(String name, int size) {
		assertEquals(OK, state.create(owner, name, size));
		return state.group(name);
	}

	@Test
	void creationUsesUniqueCaseFoldedNamesAndFixedSizes() {
		assertEquals(INVALID_SIZE, state.create(owner, "bad", 28));
		assertEquals(INVALID_NAME, state.create(owner, " ", 27));
		Group<Integer> first = group("First", 27);
		Group<Integer> second = group("Second", 54);
		assertEquals(DUPLICATE_NAME, state.create(member, "FIRST", 54));
		assertSame(first, state.group("first"));
		assertEquals(27, first.slots().size());
		assertEquals(54, second.slots().size());
		assertThrows(UnsupportedOperationException.class, () -> first.slots().add(3));
		assertEquals(Set.of(first, second), Set.copyOf(state.groupsFor(owner)));
		assertTrue(state.groupsFor(member).isEmpty());
	}

	@Test
	void membershipRequiresLiveInvitationAndOwnerAuthority() {
		Group<Integer> group = group("Team", 27);
		UUID id = group.id();
		assertEquals(NO_INVITE, state.accept(member, id, 0));
		assertEquals(NOT_OWNER, state.invite(outsider, member, id, 0));
		assertEquals(OK, state.invite(owner, member, id, 0));
		Group<Integer> other = group("Other", 27);
		assertEquals(NO_INVITE, state.accept(outsider, id, 1));
		assertEquals(NO_INVITE, state.accept(member, other.id(), 1));
		assertEquals(OK, state.accept(member, id, 1));
		assertTrue(state.invitesFor(member, 1).isEmpty());
		assertEquals(ALREADY_MEMBER, state.invite(owner, member, id, 0));
		assertEquals(OWNER_CANNOT_LEAVE, state.leave(owner, id));
		assertEquals(OWNER_CANNOT_KICK, state.kick(outsider, owner, id, true));
		assertEquals(NOT_MEMBER, state.kick(owner, outsider, id, false));
		assertEquals(NOT_OWNER, state.kick(outsider, member, id, false));
		assertEquals(NOT_OWNER, state.disband(member, id, false));
		assertEquals(OK, state.kick(owner, member, id, false));
		assertFalse(group.members().contains(member));
		assertEquals(NO_INVITE, state.accept(member, id, 0));
		assertEquals(OK, state.invite(owner, member, id, 0));
		assertEquals(OK, state.accept(member, id, 1));
		assertEquals(OK, state.leave(member, id));
		assertEquals(NOT_MEMBER, state.leave(member, id));
		assertEquals(Set.of(owner), group.members());
	}

	@Test
	void nonOwnerAdminCanKickMember() {
		Group<Integer> team = group("Team", 27);
		assertEquals(OK, state.invite(owner, member, team.id(), 0));
		assertEquals(OK, state.accept(member, team.id(), 1));
		assertEquals(OK, state.kick(outsider, member, team.id(), true));
		assertEquals(Set.of(owner), team.members());
		assertTrue(state.groupsFor(member).isEmpty());
	}

	@Test
	void expiredInviteIsHiddenAndCanBeRenewed() {
		Group<Integer> team = group("Team", 27);
		Group<Integer> other = group("Other", 27);
		long deadline = 24 * 60 * 60 * 1000L;
		assertEquals(OK, state.invite(owner, member, team.id(), 0));
		assertEquals(OK, state.invite(owner, member, other.id(), 1));
		assertEquals(Set.of(team.id(), other.id()), Set.copyOf(state.invitesFor(member, deadline - 1).stream().map(Invite::group).toList()));
		assertEquals(List.of(other.id()), state.invitesFor(member, deadline).stream().map(Invite::group).toList());
		assertEquals(OK, state.invite(owner, member, team.id(), deadline));
		assertEquals(Set.of(team.id(), other.id()), Set.copyOf(state.invitesFor(member, deadline).stream().map(Invite::group).toList()));
		assertEquals(OK, state.accept(member, team.id(), deadline + 1));
		assertTrue(team.members().contains(member));
	}

	@Test
	void inviteExpiresAtOriginalTwentyFourHourDeadline() {
		long issued = 123_456L;
		long deadline = issued + 24 * 60 * 60 * 1000L;
		for (long acceptedAt : List.of(deadline - 1, deadline)) {
			MailState<Integer> fixture = new MailState<>();
			assertEquals(OK, fixture.create(owner, "Team", 27));
			UUID id = fixture.group("Team").id();
			assertEquals(OK, fixture.invite(owner, member, id, issued));
			assertEquals(ALREADY_INVITED, fixture.invite(owner, member, id, issued + 60_000));
			assertEquals(acceptedAt < deadline ? OK : EXPIRED_INVITE, fixture.accept(member, id, acceptedAt));
			assertEquals(acceptedAt < deadline, fixture.group(id).members().contains(member));
		}
	}

	@Test
	void ownerCanDisbandAndRecoverChestContents() {
		Group<Integer> group = group("Owned", 27);
		group.slots().set(4, 17);
		assertEquals(OK, state.invite(owner, member, group.id(), 0));
		assertEquals(OK, state.accept(member, group.id(), 1));
		assertEquals(OK, state.disband(owner, group.id(), false));
		assertTrue(state.groupsFor(member).isEmpty());
		assertNull(state.group(group.id()));
		assertEquals(List.of(17), state.inbox(owner).entries());
	}

	@Test
	void oneFreeSlotDoesNotAdmitTwoStacks() {
		List<Integer> original = Collections.nCopies(65_535, 1);
		assertTrue(state.deliver(outsider, member, original));
		assertFalse(state.deliver(owner, member, List.of(5, 11)));
		assertEquals(original, state.inbox(member).entries());
		assertEquals(List.of(5, 11), state.inbox(owner).returns());
	}

	@Test
	void returnedStacksCanBeWithdrawnAcrossPageBoundary() {
		assertTrue(state.deliver(outsider, owner, Collections.nCopies(44, 1)));
		assertTrue(state.deliver(outsider, member, Collections.nCopies(65_536, 1)));
		assertFalse(state.deliver(owner, member, List.of(5, 11)));
		Inbox<Integer> inbox = state.inbox(owner);
		assertEquals(5, inbox.page(0).getLast());
		assertEquals(List.of(11), inbox.page(1));
		int taken = inbox.page(0).getLast() - 2;
		inbox.take(44, 2);
		assertEquals(2, inbox.page(0).getLast());
		taken += inbox.page(1).getFirst();
		inbox.take(45, null);
		assertEquals(1, inbox.pages());
		assertEquals(2, inbox.page(0).getLast());
		assertEquals(44 + 5 + 11, taken + inbox.entries().stream().mapToInt(Integer::intValue).sum());
	}

	@Test
	void disbandReturnsEveryOccupiedSlotToOwnerNotAdmin() {
		Group<Integer> group = group("Team", 54);
		group.slots().set(0, 8);
		group.slots().set(53, 12);
		assertEquals(OK, state.invite(owner, member, group.id(), 0));
		assertEquals(OK, state.disband(outsider, group.id(), true));
		assertNull(state.group(group.id()));
		assertTrue(state.invites().isEmpty());
		assertEquals(List.of(8, 12), state.inbox(owner).entries());
		assertTrue(state.inbox(outsider).entries().isEmpty());
		assertTrue(group.slots().stream().allMatch(Objects::isNull));
	}

	@Test
	void pagesAndPartialTakesPreserveCountsAcrossBoundaries() {
		List<Integer> batch = Collections.nCopies(91, 10);
		assertTrue(state.deliver(owner, member, batch));
		Inbox<Integer> inbox = state.inbox(member);
		assertEquals(3, inbox.pages());
		assertEquals(45, inbox.page(0).size());
		assertEquals(45, inbox.page(1).size());
		assertEquals(1, inbox.page(2).size());
		long revision = inbox.revision();
		inbox.take(44, 3);
		inbox.take(45, null);
		assertTrue(inbox.revision() > revision);
		assertEquals(2, inbox.pages());
		assertEquals(893, inbox.entries().stream().mapToInt(Integer::intValue).sum());
		assertEquals(3, inbox.page(0).getLast());
	}

	@Test
	void overflowReturnsWholeBatchEvenWhenSenderAndOfflineOwnerAreFull() {
		List<Integer> full = Collections.nCopies(Inbox.CAPACITY, 1);
		assertTrue(state.deliver(outsider, member, full));
		assertTrue(state.deliver(outsider, owner, full));
		assertFalse(state.deliver(owner, member, List.of(5, 11)));
		Group<Integer> group = group("Team", 27);
		group.slots().set(12, 13);
		assertEquals(OK, state.disband(outsider, group.id(), true));
		assertEquals(full, state.inbox(member).mail());
		assertEquals(full, state.inbox(owner).mail());
		assertEquals(List.of(5, 11, 13), state.inbox(owner).returns());
		assertEquals(Inbox.CAPACITY + 3, state.inbox(owner).size());
	}

	@Test
	void draftSettlementIsExactlyOnceAndNamesTrackRenameAndReassignment() {
		Draft<Integer> draft = state.beginDraft(owner, member);
		draft.slots().set(5, 16);
		state.settleOrphanDrafts();
		state.settleOrphanDrafts();
		assertFalse(state.settleDraft(draft.id()));
		assertEquals(List.of(16), state.inbox(member).entries());
		assertTrue(state.drafts().isEmpty());
		state.recordPlayer(owner, "Old");
		state.recordPlayer(owner, "New");
		assertNull(state.knownPlayer("old"));
		assertEquals(owner, state.knownPlayer("NEW"));
		state.recordPlayer(member, "new");
		assertEquals(member, state.knownPlayer("New"));
	}
}
