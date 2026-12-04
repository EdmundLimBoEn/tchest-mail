package dev.edmundlim.tchestmail.glue;

import net.minecraft.network.chat.Component;

public final class Messages {
	private Messages() {}

	public static final Component AUTH_REQUIRED = Component.literal("Log in first.");
	public static final Component PERMISSION_DENIED = Component.literal("Permission denied.");
	public static final Component STATE_UNAVAILABLE = Component.literal("Mail and team chests are unavailable.");
	public static final Component UNKNOWN_PLAYER = Component.literal("Unknown player.");
	public static final Component SELF_SEND = Component.literal("You cannot send mail to yourself.");
	public static final Component MENU_OPEN_FAILED = Component.literal("Could not open menu.");
	public static final Component CHOOSE_GROUP = Component.literal("Specify a group name.");
	public static final Component GROUP_CREATED = Component.literal("Group created.");
	public static final Component GROUP_LEFT = Component.literal("Left group.");
	public static final Component GROUP_DISBANDED = Component.literal("Group disbanded. Items returned to its owner.");
	public static final Component INVITE_SENT = Component.literal("Invite sent.");
	public static final Component INVITE_ACCEPTED = Component.literal("Invite accepted.");
	public static final Component MEMBER_KICKED = Component.literal("Member removed.");

	public static final Component BINDINGS_UNAVAILABLE = Component.literal("Block bindings are unavailable.");
	public static final Component BIND_TARGET_REQUIRED = Component.literal("Look at a block first.");
	public static final Component BIND_TARGET_INVALID = Component.literal("Only barrels, chests and trapped chests can be bound.");
	public static final Component ALREADY_BOUND = Component.literal("Block already bound. Unbind it first.");
	public static final Component NOT_BOUND = Component.literal("Block is not bound.");
	public static final Component BLOCK_BOUND = Component.literal("Block bound to group.");
	public static final Component BLOCK_UNBOUND = Component.literal("Block unbound.");

	public static Component groupList(java.util.List<String> names) {
		return Component.literal(names.isEmpty() ? "No groups." : "Groups: " + String.join(", ", names));
	}

	public static Component groupDisbandedByAdmin(String group) {
		return Component.literal("An admin disbanded " + group + ". Items returned to your inbox.");
	}

	public static Component invited(String group) {
		return Component.literal("You were invited to " + group + ".");
	}

	public static Component result(dev.edmundlim.tchestmail.model.MailState.Result result) {
		return Component.literal(switch (result) {
			case OK -> "Done.";
			case INVALID_NAME -> "Invalid group name.";
			case INVALID_SIZE -> "Size must be 27 or 54.";
			case DUPLICATE_NAME -> "Group name already exists.";
			case NO_GROUP -> "No matching group.";
			case NOT_OWNER -> "Only the group owner can do that.";
			case NOT_MEMBER -> "Player is not a member.";
			case OWNER_CANNOT_LEAVE -> "The owner must disband instead.";
			case OWNER_CANNOT_KICK -> "The owner cannot be kicked.";
			case ALREADY_MEMBER -> "Player is already a member.";
			case ALREADY_INVITED -> "Player is already invited.";
			case NO_INVITE -> "No matching invite.";
			case EXPIRED_INVITE -> "Invite expired.";
		});
	}

	public static final Component INBOX_TITLE = Component.literal("Mail inbox");
	public static final Component ADMIN_INBOX_TITLE = Component.literal("Mail inbox (read-only)");
	public static final Component DRAFT_TITLE = Component.literal("Send mail");
	public static final Component INBOX_PREVIOUS = Component.literal("Previous page");
	public static final Component INBOX_NEXT = Component.literal("Next page");

	public static Component groupTitle(String name) { return Component.literal("Team chest: " + name); }
	public static Component inboxPage(int current, int total) { return Component.literal("Page " + current + "/" + total + " (click to refresh)"); }
	public static Component mailReceived(int count) { return Component.literal("You received mail (" + count + " stacks)."); }
	public static Component mailSent(int count) { return Component.literal("Mail sent (" + count + " stacks)."); }
	public static Component mailReturned(int count) { return Component.literal("Recipient inbox full; " + count + " stacks returned to your inbox."); }
	public static Component mailPending(int count) { return Component.literal("You have " + count + " mail stacks pending. Use /mail."); }
	public static final Component CURSOR_RETURNED = Component.literal("Cursor item returned to your inbox.");
}
