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
cover shared storage visibility and consecutive withdrawals against the
same slot, kick closing the kicked member's menu and preserving the
cursor stack, rejection of stale clicks after kick, and a fresh
SavedDataStorage read after closing the chest and saving. Mail tests
send a draft through the staging menu and withdraw it from the recipient's
inbox. The existing tests cover partial/full-inventory withdrawals,
orphan draft recovery exactly once, and waiting for queued shutdown saves.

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
  named paper and seven gold ingots via the mail staging menu. Assert
  exact group membership, slots, components, inbox entries and empty
  player inventories before emitting `TCHESTMAIL_SMOKE_SEED_OK`.
- `verify`: reopen the same group and recipient inbox by their fixed
  UUIDs in the restarted world, assert exact counts, components and no
  extra stacks, take the mail and check the recipient's inventory and empty
  inbox before emitting `TCHESTMAIL_SMOKE_VERIFY_OK`.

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

## Local verification

On 2026-12-04 with JDK 25, the following cache-backed commands were
used on the CPU-contended development host. The worker and JVM CPU
limits and longer smoke timeout are local resource adjustments; CI uses
the normal JVM and the default timeout.

```bash
export JAVA_HOME="$HOME/.jdks/jdk-25.0.5.1+2"
export PATH="$JAVA_HOME/bin:$PATH"
export JAVA_TOOL_OPTIONS='-XX:ActiveProcessorCount=2'
./gradlew --offline --max-workers=2 smokeFixtureJar build test runGameTest
export JAVA_TOOL_OPTIONS='-XX:ActiveProcessorCount=2 -XX:TieredStopAtLevel=1'
SMOKE_TIMEOUT_SECONDS=900 SMOKE_FIXTURE_JAR=build/libs/tchest-mail-0.1.0-fixture.jar scripts/server-smoke.sh
```

Gradle finished successfully; all 25 JUnit tests and all six required
GameTests passed. The installable jar is `tchest-mail-0.1.0.jar`, with no
fixture or GameTest classes (verified using `jar tf`).

```text
[11:08:36] [Server thread/INFO] (Minecraft) All 6 required tests passed :)
BUILD SUCCESSFUL in 10m 28s
```

Dedicated server excerpt from `build/smoke/excerpt.txt`:

```text
[seed launch] timeout --kill-after=10s 900 /home/edmundlim/.jdks/jdk-25.0.5.1+2/bin/java -Xms512M -Xmx2G -Dtchestmail.smoke.phase=seed -jar server.jar nogui
[11:15:42] [Server thread/INFO]: Done (11.667s)! For help, type "help"
PASS [seed]: dedicated server ready
	- tchestmail 0.1.0
PASS [seed]: release mod loaded
[seed stdin] help tchest
[11:15:45] [Server thread/INFO]: System chat: /tchest list
PASS [seed]: tchest root registered
[seed stdin] help mail
[11:15:56] [Server thread/INFO]: System chat: /mail [inbox]
PASS [seed]: mail root registered
[11:15:56] [Server thread/INFO]: TCHESTMAIL_SMOKE_SEED_OK
PASS [seed]: fixture seeded state
[seed stdin] save-all flush
[11:16:14] [Server thread/INFO]: System chat: Saved the game
PASS [seed]: world save completed
[seed stdin] stop
PASS [seed]: clean shutdown
[verify launch] timeout --kill-after=10s 900 /home/edmundlim/.jdks/jdk-25.0.5.1+2/bin/java -Xms512M -Xmx2G -Dtchestmail.smoke.phase=verify -jar server.jar nogui
[11:20:25] [Server thread/INFO]: Done (4.786s)! For help, type "help"
PASS [verify]: dedicated server ready
	- tchestmail 0.1.0
PASS [verify]: release mod loaded
[verify stdin] help tchest
[11:20:28] [Server thread/INFO]: System chat: /tchest list
PASS [verify]: tchest root registered
[verify stdin] help mail
[11:20:39] [Server thread/INFO]: System chat: /mail [inbox]
PASS [verify]: mail root registered
[11:20:39] [Server thread/INFO]: TCHESTMAIL_SMOKE_VERIFY_OK
PASS [verify]: fixture verified persisted state
[verify stdin] stop
PASS [verify]: clean shutdown
PASS: two-boot dedicated smoke
```
