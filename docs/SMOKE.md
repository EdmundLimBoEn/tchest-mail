# Runtime smoke harness

Use JDK 25 (not the system Java 17 on edserve). From the repository root:

```bash
export JAVA_HOME="$HOME/.jdks/jdk-25.0.5.1+2"
export PATH="$JAVA_HOME/bin:$PATH"
java -version
./gradlew --max-workers=2 smokeFixtureJar build test runGameTest
SMOKE_FIXTURE_JAR=build/libs/tchest-mail-0.1.0-fixture.jar scripts/server-smoke.sh
jar tf build/libs/tchest-mail-0.1.0.jar
```

Loom's `build` invokes `runGameTest` through `check`. Combining these
tasks avoids booting the GameTest server twice. The CI GameTest job also
runs it independently.

## GameTests

The test mod in `src/gametest` drives the real registered commands and
menus using named survival players with embedded connections. The tests
cover shared storage visibility, a client-facing slot update to the second
viewer's embedded connection, consecutive withdrawals against the same slot,
kick closing the kicked member's menu and preserving the cursor stack, and
rejection of stale clicks after kick. The close-save check drains earlier
requests, makes a final edit and closes the chest. It runs the production
tick handler and waits for its queued write without scheduling a save from
the test before reading the disk state through a fresh SavedDataStorage.

Mail tests cover staging delivery, withdrawal followed by reopening an empty
inbox with exactly one payout in inventory, disconnect during staging with
repeated cleanup, cursor returns when inventory is full, and a read-only
admin's attempted withdrawal. Other tests cover partial/full-inventory
withdrawals, orphan draft recovery exactly once, waiting for queued shutdown
saves, and synchronous joined-name lookup. Bound-block lifecycle coverage checks
that a binding survives real chunk eviction but is removed on same-tick
block replacement.

The concurrency test deliberately runs both actions in the same server
tick: Minecraft applies menu clicks serially on its server thread. It
does not simulate authenticated network clients or packet ordering.

## Dedicated smoke

The script downloads Minecraft 26.3's Fabric server launcher
(Loader 0.20.1, Installer 1.1.2) and Fabric API 0.168.0+26.3 to
`${XDG_CACHE_HOME:-$HOME/.cache}/tchest-mail/smoke`, verifies their pinned
SHA-256 digests, then starts the release jar plus the required fixture
jar in an isolated temporary world. The temporary server accepts the
EULA and disables online authentication for this test only. It listens
on loopback with an ephemeral port.

The fixture runs on the server thread after production state loading.
It uses the genuine registered Brigadier dispatcher and menu slot clicks.
It supplies test items in the named players' inventories rather than
writing the model directly.

- `seed`: create and open a 27-slot group, deposit a named diamond sword
  and 32 dirt, close, invite a second player and accept, then send five
  named paper and seven gold ingots via the mail staging menu. Target a
  vanilla barrel with the owner, bind it through the registered command,
  and open it using the member and the actual Fabric block-use callback. Assert
  exact group membership, slots, components, inbox entries and empty
  player inventories before emitting `TCHESTMAIL_SMOKE_SEED_OK`.
- `verify`: reopen the same group and recipient inbox by their fixed
  UUIDs in the restarted world using the persisted barrel binding for the
  group chest, assert exact counts, components and no
  extra stacks, take the mail, close and reopen the inbox, and verify
  it is empty and the recipient still has exactly one payout before emitting `TCHESTMAIL_SMOKE_VERIFY_OK`.

Both phases issue stdin `help tchest` and `help mail`; the first also
issues `save-all flush`. Each phase finishes with `stop`. The script
fails if any required marker or command output is missing, the log
reports an exception/error or fixture failure, or the server times out
(default 300 seconds per boot, override with `SMOKE_TIMEOUT_SECONDS`).
The temporary server is deleted at exit; `build/smoke/seed.log`,
`verify.log` and `excerpt.txt` remain available, including on CI failure.

The separate `smokeFixtureJar` task packages only fixture classes and
metadata. Fixture helpers are also compiled into the GameTest source set.
Neither the fixture nor GameTest classes are in the installable jar, and
release uploads exclude fixture/test/sources jars.

Residual risk: embedded connections exercise the actual server-side
command and menu logic but not a vanilla client's prediction, packet
delivery, third-party auth or permission plugins, nor crash/power-loss
durability. The restart tests clean persistence, not a hard kill.

## Local verification (combined branch)

On 2026-12-04 with Temurin JDK 25.0.5.1+2, the following commands ran on
the CPU-contended development host. Worker and JVM CPU limits, offline
Gradle resolution and longer smoke timeouts are local resource
adjustments; CI uses normal dependency resolution and default smoke timeout.

```bash
export JAVA_HOME="$HOME/.jdks/jdk-25.0.5.1+2"
export PATH="$JAVA_HOME/bin:$PATH"
export JAVA_TOOL_OPTIONS='-XX:ActiveProcessorCount=2 -XX:TieredStopAtLevel=1'
java -version
./gradlew --offline --max-workers=2 smokeFixtureJar build test runGameTest
unzip -l build/libs/tchest-mail-0.1.0.jar
unzip -p build/libs/tchest-mail-0.1.0.jar fabric.mod.json
SMOKE_TIMEOUT_SECONDS=900 SMOKE_FIXTURE_JAR=build/libs/tchest-mail-0.1.0-fixture.jar scripts/server-smoke.sh
```

All 36 JUnit tests and all 11 required GameTests passed. The installable
jar is `tchest-mail-0.1.0.jar`; inspection confirmed the server-only
environment, only the main entrypoint, and no fixture, test, GameTest
classes or mixin configuration.

```text
[12:25:59] [Server thread/INFO] (Minecraft) All 11 required tests passed :)
BUILD SUCCESSFUL in 10m 2s
```

Dedicated server excerpt from `build/smoke/excerpt.txt`:

```text
[seed launch] timeout --kill-after=10s 900 /home/edmundlim/.jdks/jdk-25.0.5.1+2/bin/java -Xms512M -Xmx2G -Dtchestmail.smoke.phase=seed -jar server.jar nogui
[12:27:27] [Server thread/INFO]: Done (10.093s)! For help, type "help"
PASS [seed]: dedicated server ready
	- tchestmail 0.1.0
PASS [seed]: release mod loaded
[seed stdin] help tchest
[12:27:29] [Server thread/INFO]: System chat: /tchest list
PASS [seed]: tchest root registered
[seed stdin] help mail
[12:27:37] [Server thread/INFO]: System chat: /mail [inbox]
PASS [seed]: mail root registered
[12:27:37] [Server thread/INFO]: TCHESTMAIL_SMOKE_SEED_OK
PASS [seed]: fixture seeded state
[seed stdin] save-all flush
[12:28:05] [Server thread/INFO]: System chat: Saved the game
PASS [seed]: world save completed
[seed stdin] stop
PASS [seed]: clean shutdown
[verify launch] timeout --kill-after=10s 900 /home/edmundlim/.jdks/jdk-25.0.5.1+2/bin/java -Xms512M -Xmx2G -Dtchestmail.smoke.phase=verify -jar server.jar nogui
[12:29:18] [Server thread/INFO]: Done (0.731s)! For help, type "help"
PASS [verify]: dedicated server ready
	- tchestmail 0.1.0
PASS [verify]: release mod loaded
[verify stdin] help tchest
[12:29:22] [Server thread/INFO]: System chat: /tchest list
PASS [verify]: tchest root registered
[verify stdin] help mail
[12:29:23] [Server thread/INFO]: System chat: /mail [inbox]
PASS [verify]: mail root registered
[12:29:22] [Server thread/INFO]: TCHESTMAIL_SMOKE_VERIFY_OK
PASS [verify]: fixture verified persisted state
[verify stdin] stop
PASS [verify]: clean shutdown
PASS: two-boot dedicated smoke
```

The two server logs also contain the full registered command help and
the bound-barrel assertions:

```text
seed:
[12:27:29] [Server thread/INFO]: System chat: /tchest create <name> [<size>]
[12:27:29] [Server thread/INFO]: System chat: /tchest open [<group>]
[12:27:29] [Server thread/INFO]: System chat: /tchest invite <player> [<group>]
[12:27:29] [Server thread/INFO]: System chat: /tchest accept [<group>]
[12:27:29] [Server thread/INFO]: System chat: /tchest leave [<group>]
[12:27:29] [Server thread/INFO]: System chat: /tchest kick <player> [<group>]
[12:27:29] [Server thread/INFO]: System chat: /tchest disband [<group>]
[12:27:29] [Server thread/INFO]: System chat: /tchest list
[12:27:29] [Server thread/INFO]: System chat: /tchest bind [<group>]
[12:27:29] [Server thread/INFO]: System chat: /tchest unbind
[12:27:36] [Server thread/INFO]: Seeded and opened bound barrel
[12:27:37] [Server thread/INFO]: System chat: /mail [inbox]
[12:27:37] [Server thread/INFO]: System chat: /mail [send] <player>
[12:27:37] [Server thread/INFO]: System chat: /mail [admin] view <player>
verify:
[12:29:21] [Server thread/INFO]: Verified persisted bound barrel opens group chest
[12:29:22] [Server thread/INFO]: System chat: /tchest create <name> [<size>]
[12:29:22] [Server thread/INFO]: System chat: /tchest open [<group>]
[12:29:22] [Server thread/INFO]: System chat: /tchest invite <player> [<group>]
[12:29:22] [Server thread/INFO]: System chat: /tchest accept [<group>]
[12:29:22] [Server thread/INFO]: System chat: /tchest leave [<group>]
[12:29:22] [Server thread/INFO]: System chat: /tchest kick <player> [<group>]
[12:29:22] [Server thread/INFO]: System chat: /tchest disband [<group>]
[12:29:22] [Server thread/INFO]: System chat: /tchest list
[12:29:22] [Server thread/INFO]: System chat: /tchest bind [<group>]
[12:29:22] [Server thread/INFO]: System chat: /tchest unbind
[12:29:23] [Server thread/INFO]: System chat: /mail [inbox]
[12:29:23] [Server thread/INFO]: System chat: /mail [send] <player>
[12:29:23] [Server thread/INFO]: System chat: /mail [admin] view <player>
```
