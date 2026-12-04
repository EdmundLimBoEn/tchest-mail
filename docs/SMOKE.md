# Runtime smoke harness

Use JDK 25 (not the system Java 17 on edserve). From the repository root:

```bash
export JAVA_HOME="$HOME/.jdks/jdk-25.0.5.1+2"
export PATH="$JAVA_HOME/bin:$PATH"
java -version
./gradlew build
./gradlew test
./gradlew runGameTest
scripts/server-smoke.sh
jar tf build/libs/tchest-mail-0.1.0.jar
```

Loom's `build` also invokes `runGameTest` through `check`. The dedicated
GameTest job runs it explicitly. The test mod is in `src/gametest`, not in
the installable jar. The shared chest test opens separate menus on two named,
connected mock players over the same vanilla container, inserts seven
diamonds through a menu click, observes them from the other menu and proves
that consecutive withdrawals cannot both claim the stack.

The dedicated smoke downloads Minecraft 26.3's Fabric server launcher
(Loader 0.20.1, Installer 1.1.2) and Fabric API 0.168.0+26.3 to
`${XDG_CACHE_HOME:-$HOME/.cache}/tchest-mail/smoke`, verifies their pinned
SHA-256 digests, then starts the release jar in an isolated temporary world.
The temporary server accepts the EULA and disables online authentication for
this test only. It listens on loopback with an ephemeral port. The initial
boot saves and stops; the second boot uses the same world and stops. Both
boots have a 300-second timeout (override with `SMOKE_TIMEOUT_SECONDS`).
The temporary server is deleted at exit; `build/smoke/seed.log`,
`verify.log` and `excerpt.txt` remain available, including on CI failure.

## Integration with commands and persistence

On the scaffold the smoke asserts only release-mod loading, clean startup,
`save-all flush`, restart and clean shutdown. It does **not** yet validate
command registration or saved mod data.

When the commands branch lands:

- Extend `assert_command_registration` in `scripts/server-smoke.sh` to send
  `console 'help tchest'` and `console 'help mail'`, and use
  `assert_marker` for their real dispatcher help output.
- Build a separate test-only fixture jar and pass its path as
  `SMOKE_FIXTURE_JAR` (including in CI). On the server thread, it reads
  `System.getProperty("tchestmail.smoke.phase")`, drives deterministic
  named players through the real dispatcher and asserts their inventories.
  For `seed`, create the group, deposit a component-bearing item and send
  mail; log `TCHESTMAIL_SMOKE_SEED_OK` only after successful assertions.
  For `verify`, reopen the saved group and inbox by the same player UUIDs,
  assert exact counts/components and no duplicates, take the mail and log
  `TCHESTMAIL_SMOKE_VERIFY_OK`. The script waits for the appropriate marker
  before proceeding; a missing marker fails the run.
- Extend the GameTest source set with actual commands, menu lifecycle and
  mail cases from the design. Keep fixture and test sources out of the
  release jar and the prerelease upload.

## Local verification excerpt

From the successful local run on 2026-12-04 (JDK 25):

```text
[09:58:48] [Server thread/INFO]: Done (2.583s)! For help, type "help"
PASS [seed]: dedicated server ready
	- tchestmail 0.1.0
PASS [seed]: release mod loaded
[seed stdin] save-all flush
[09:58:49] [Server thread/INFO]: System chat: Saved the game
PASS [seed]: world save completed
[seed stdin] stop
PASS [seed]: clean shutdown
[09:59:52] [Server thread/INFO]: Done (1.451s)! For help, type "help"
PASS [verify]: dedicated server ready
	- tchestmail 0.1.0
PASS [verify]: release mod loaded
[verify stdin] stop
PASS [verify]: clean shutdown
PASS: two-boot dedicated smoke
```

The same run completed `./gradlew build`, `./gradlew test` (no unit
test sources on the scaffold), and `./gradlew runGameTest` with
`All 2 required tests passed :)`. The release jar contains only
the production entrypoint and resources; no GameTest classes or metadata.
