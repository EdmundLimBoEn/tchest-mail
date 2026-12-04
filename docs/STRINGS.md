# User-visible strings

All mod-authored feedback and titles live in `glue/Messages.java`. Placeholders below represent runtime arguments; Minecraft's own vanilla command errors are not overridden. This inventory includes the optional bound-block commands and interaction feedback.

| Key | Default |
| --- | --- |
| AUTH_REQUIRED | Log in first. |
| PERMISSION_DENIED | Permission denied. |
| STATE_UNAVAILABLE | Mail and team chests are unavailable. |
| UNKNOWN_PLAYER | Unknown player. |
| SELF_SEND | You cannot send mail to yourself. |
| MENU_OPEN_FAILED | Could not open menu. |
| CHOOSE_GROUP | Specify a group name. |
| GROUP_CREATED | Group created. |
| GROUP_LEFT | Left group. |
| GROUP_DISBANDED | Group disbanded. Items returned to its owner. |
| INVITE_SENT | Invite sent. |
| INVITE_ACCEPTED | Invite accepted. |
| MEMBER_KICKED | Member removed. |
| groupList (empty) | No groups. |
| groupList (nonempty) | Groups: {comma-separated names} |
| groupDisbandedByAdmin | An admin disbanded {group}. Items returned to your inbox. |
| invited | You were invited to {group}. |
| result(OK) | Done. |
| result(INVALID_NAME) | Invalid group name. |
| result(INVALID_SIZE) | Size must be 27 or 54. |
| result(DUPLICATE_NAME) | Group name already exists. |
| result(NO_GROUP) | No matching group. |
| result(NOT_OWNER) | Only the group owner can do that. |
| result(NOT_MEMBER) | Player is not a member. |
| result(OWNER_CANNOT_LEAVE) | The owner must disband instead. |
| result(OWNER_CANNOT_KICK) | The owner cannot be kicked. |
| result(ALREADY_MEMBER) | Player is already a member. |
| result(ALREADY_INVITED) | Player is already invited. |
| result(NO_INVITE) | No matching invite. |
| result(EXPIRED_INVITE) | Invite expired. |
| INBOX_TITLE | Mail inbox |
| ADMIN_INBOX_TITLE | Mail inbox (read-only) |
| DRAFT_TITLE | Send mail |
| INBOX_PREVIOUS | Previous page |
| INBOX_NEXT | Next page |
| groupTitle | Team chest: {name} |
| inboxPage | Page {current}/{total} (click to refresh) |
| mailReceived | You received mail ({count} stacks). |
| mailSent | Mail sent ({count} stacks). |
| mailReturned | Recipient inbox full; {count} stacks returned to your inbox. |
| mailPending | You have {count} mail stacks pending. Use /mail. |
| CURSOR_RETURNED | Cursor item returned to your inbox. |
| BINDINGS_UNAVAILABLE | Block bindings are unavailable. |
| BIND_TARGET_REQUIRED | Look at a block first. |
| BIND_TARGET_INVALID | Only barrels, chests and trapped chests can be bound. |
| ALREADY_BOUND | Block already bound. Unbind it first. |
| NOT_BOUND | Block is not bound. |
| BLOCK_BOUND | Block bound to group. |
| BLOCK_UNBOUND | Block unbound. |
