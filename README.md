# tchest-mail

Server-side Fabric mod for Minecraft 26.3: **team ender chests** (`/tchest`) and **item mail** (`/mail`).
Vanilla clients join with nothing installed. Personal ender chests are never touched.

## Installation

1. Run a Minecraft 26.3 dedicated server with Java 25 and Fabric Loader 0.20.1 or newer.
2. Drop the release `tchest-mail-0.1.0.jar` and Fabric API 0.168.0+26.3 into the server's `mods/` directory.
3. Restart the server. No client installation is required.

MIT license.

## Team chests

- `/tchest create <name> [27|54]` creates a group with 27 slots by default (player; `tchestmail.create`).
- `/tchest invite <player> [group]` invites a previously joined player (owner only).
- `/tchest accept [group]` accepts an invite within 24 hours (invited player).
- `/tchest open [group]` opens the shared chest (member or admin).
- `/tchest leave [group]` leaves a group (non-owner member). Owners must disband instead.
- `/tchest kick <player> [group]` removes a member (owner or admin).
- `/tchest disband [group]` closes the group's menus and returns all remaining items to the owner's inbox (owner or admin).
- `/tchest list` lists your groups (any player), or all groups for an admin.
- `/tchest bind [group]` binds a targeted vanilla barrel, chest or trapped chest to a group (owner/admin); right-click with the main hand to open the team chest. Sneaking with either hand holding an item preserves vanilla placement/use for authorized players. Ender chests cannot be bound.
- `/tchest unbind` removes the targeted binding (owner/admin).

A binding belongs to a position in a particular dimension and the group's immutable ID. Breaking or replacing the block removes the binding (including a same-tick removal/replacement); disbanding removes all its bindings. The underlying barrel/chest inventory and hopper interactions remain independent of the team inventory. Bindings are saved separately; no block entities are modified. Ordinary chunk unload/reload and server restarts preserve bindings. Offline world edits, operations bypassing the normal block-entity removal callbacks, or another mod replacing a block from within its chunk or level unload callback can preserve a same-type binding.

Omit a group name only when exactly one eligible group or invitation exists. Names are case-insensitive; quote names containing spaces.
Admins can name any group to open, kick or disband. Multiple players can use the same chest at once.

## Item mail

- `/mail send <player>` opens a private staging chest (player; `tchestmail.mail`). Closing it sends its contents; disconnect and graceful server shutdown also settle the draft. Unknown recipients and self-send are rejected.
- `/mail` or `/mail inbox` opens your mailbox (player; `tchestmail.mail`); click or shift-click to transfer as much of a stack as fits in your inventory, or right-click for half. Use the arrows to change pages and the paper to refresh/repack the current page.
- `/mail admin view <player>` views another player's inbox without withdrawal rights (admin only).

Mail may be sent to online players and offline players who have joined since this mod was installed. Players who joined only before installation become mailable after their next join. Name resolution is immediate and does not query Mojang or read player files. The same rule applies to invites, kicks and admin mail views. Each inbox has 45 stacks per page and a normal arrival limit of 65,536 stacks. A batch that cannot fit is returned in full to the sender's durable returns, visible alongside normal mail without an admission cap. The cursor is yours; any remainder that cannot fit in your inventory goes to your returns. You receive a notification of incoming mail while online and pending mail on join.

## Permissions and compatibility

Gamemaster permission (vanilla level 2) is the default admin override. If fabric-permissions-api is installed, the nodes `tchestmail.admin`, `tchestmail.create`, and `tchestmail.mail` use its decisions, including explicit denials. The 0.7.0 `check` method takes a `SharedSuggestionProvider`, not a `CommandSourceStack`; this mod looks that method up by name and assignable types at runtime. If the API is present but cannot be resolved or throws, commands fall back to the vanilla defaults (any player may create or use mail; admin actions need the vanilla gamemaster/op level) and a single warning is logged. Creation and mail are available to players by default.

If AuthCore is installed (Fabric mod id `authcore`), `/tchest` and `/mail` and any team-chest or mail menu action are refused until the player is authenticated. The check uses AuthCore 1.0.2's public API, `in.potenfyr.authcore.api.AuthCoreApi.isEnabled()` and `AuthCoreApi.isAuthenticated(UUID)` (source tag v1.0.2). A missing user, an AuthCore that has not finished starting, or any error reading that API is treated as not logged in (fail closed). Operators are not exempt.

If EasyAuth and LuckPerms are both installed (and AuthCore is not), access requires the live `easyauth:authenticated=true` context. With EasyAuth alone, this mod relies on EasyAuth's own command and interaction restrictions: keep both command roots off its pre-login allowlist. This is a known gap when the live context is unavailable.

World data is stored in the overworld's saved data. Invalid or unrecognized payloads disable these commands rather than overwriting existing data. Graceful shutdown settles open drafts and saves; an abrupt hard crash has the usual limits of independent player/world saves.

See [spec](docs/BRIEF.md), [design](docs/DESIGN.md), and [strings](docs/STRINGS.md).
