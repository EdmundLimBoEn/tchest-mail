# tchest-mail: spec

Server-side Fabric mod for Edmund's Minecraft server (launch 7 Dec; this need not make launch).

## Targets (verified 2026-12-04 against meta.fabricmc.net / maven.fabricmc.net)
- Minecraft 26.3 (stable). Fabric Loader 0.20.1 (0.19.5 also known to run fine). Fabric API 0.168.0+26.3. Java 25.
- Loom `net.fabricmc.fabric-loom` 1.19.7 (the 26.3 example mod uses 1.19-SNAPSHOT). Gradle 9.8.2 wrapper.
- Minecraft 26.x is unobfuscated. There are no Yarn mappings after 1.21.11; the game's own (Mojang) names are used.
- The scaffold on `main` already builds (`./gradlew build`) with these versions.

## Hard constraints
- **Server-only.** A vanilla client with no mods must join and use everything. No custom blocks/items/entities/packets/registry entries, no client entrypoint. Use vanilla screen handlers (generic 9x3 and 9x6 chest menus). fabric.mod.json environment stays `server`.
- **Never touch vanilla ender chests.** No mixin or patch to them. Personal ender chests stay as they are.
- **Minimal or no mixins.** Prefer Fabric API events/callbacks. No mixins into auth or command-dispatch internals.
- **Mods on the target server** (avoid conflicts): EasyAuth/AuthCore, CommandsSpy, Ledger, squaremap, SkinsRestorer, and a custom RconDM mixin mod. Use unique command roots `/tchest` and `/mail` only.
- Unauthenticated (EasyAuth) players must not be able to use the commands, if that is easy to detect without depending on EasyAuth's internals (e.g. a soft check when EasyAuth is loaded, via its public API if it has one). If not easy, document it as a known gap.
- No user-facing copy beyond short functional command feedback. Put ALL user-visible strings in one place (`Messages` class or lang-style constants) so Edmund can rewrite them; list them in `docs/STRINGS.md`.

## Feature 1: team ender chests
- Commands: `/tchest create <name> [27|54]`, `invite <player>`, `accept [group]`, `leave`, `kick <player>`, `disband`, `open [name]`, plus `info`/`list` if cheap. Players or admins can create a group. Each group has a shared inventory of 27 or 54 slots.
- Group owner can invite/kick/disband. Members can open and leave. A player in more than one group picks by name; `open` without a name works when they are in exactly one.
- Optional vanilla block binding: an admin/owner can bind a *vanilla* block position (e.g. a named barrel or chest the player is looking at) to a group; right-clicking it opens the group chest instead of the block's own inventory. Implement with a Fabric API `UseBlockCallback`, no mixin, no new registry block. Keep this separable so it can be dropped if it risks conflicts.
- **Dupe-proofing**: use ONE shared in-memory inventory instance per group with server-side sync to all viewers (vanilla menus on a shared `Container` do this), or an exclusive lock, whichever is demonstrably dupe-proof. Handle: member kicked / disbanded / player disconnect while the chest is open (close their menu, do not lose items), concurrent viewers, shift-click, hopper-free (no block entity involved). On disband, items must not be deleted: return them to the owner's inbox (or the owner's mail path with overflow handling).
- Ops (permission level 2+/vanilla gamemaster): open, kick, disband any group, list all.

## Feature 2: item mail
- `/mail send <player>` opens a 27-slot staging chest GUI. On close, all items go into the recipient's inbox. Resolve names with the server's user cache (works for offline players who have joined before). Unknown player: clear error, nothing lost.
- `/mail` (or `/mail inbox`) opens your inbox. Items you take out are removed from the inbox. Pending mail persists per UUID, including for offline players.
- **Overflow policy: never delete items.** The inbox is paged/unbounded (e.g. a list of stacks shown a page at a time through a vanilla 54-slot menu, with navigation done via renamed vanilla items in the last row that are non-takeable), or it spills. Pick one, document it, test it. Include a cap-less or very large safety bound that fails safe (returns items to the sender) rather than deleting.
- Sending to yourself is allowed or rejected consistently; document. If the staging GUI closes because the player disconnects or the server stops, items must still be delivered or returned (never lost).
- Notify the recipient (a short chat/action-bar line) when they are online or on join.
- Ops can view any player's inbox (`/mail admin view <player>`), read-only or with take-out, documented.

## Feature 3: persistence
- Saved data in the world (PersistentState / SavedData per 26.x API: look at what 26.3 actually calls it, with a `Codec`). Save on menu close and on the autosave. Serialization uses Codecs, with stack serialization through the game's own `ItemStack` codec (so components survive). Back-compat: include a data `version` field.
- Permissions: vanilla levels (admin override = level 2). If `me.lucko:fabric-permissions-api` is on the classpath at runtime, honour nodes (`tchestmail.admin`, `tchestmail.create`, `tchestmail.mail`) as an OPTIONAL soft dependency (reflection or compileOnly, never a hard `depends`).

## Architecture hint (non-binding)
Keep the model (groups, memberships, invites, inbox, paging, overflow, serialization) in plain Java types with no Minecraft class dependency where practical (item stacks may be abstracted behind a small interface or generic), so it is unit-testable without booting the game. Keep Minecraft glue thin.

## Verification (required before handing back)
1. Unit tests (JUnit 5, `./gradlew test`) for: group membership state machine (create/invite/accept/leave/kick/disband, owner rules, invite expiry/duplicates), inbox storage + paging + overflow-never-deletes, serialization round-trips (encode then decode equals original, including unknown/old version handling). Tests must be behavioural: a test that only asserts a mock was called or restates the implementation is rejected. Include negative/failure cases (kick non-member, accept without invite, disband returns items, overflow keeps every item).
2. Fabric GameTest if feasible (Fabric API `fabric-gametest-api`, 26.3 way of running it, `./gradlew runGametest` or the server run with the gametest flag) exercising: open chest, insert from one viewer, second viewer sees it, close, saved; the dupe/lock case; mail send then inbox take-out; kick closes the menu.
3. A **real dedicated server boot**, headless, with Fabric API + the mod: confirm it reaches `Done`, `/tchest` and `/mail` are registered (e.g. via RCON or stdin commands), create a group + put an item + send mail, `/save-all`, stop, start again, confirm data survived. Script it (`scripts/server-smoke.sh`) and run it in CI as a separate job. Keep the exact commands and log excerpts.
4. CI: GitHub Actions on Java 25 builds the jar, runs tests, uploads the jar artifact on every PR/push. A workflow that attaches the jar to a DRAFT pre-release (workflow_dispatch or on tag) is welcome if simple.
