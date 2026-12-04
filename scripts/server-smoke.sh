#!/usr/bin/env bash
set -euo pipefail

cd "$(dirname "${BASH_SOURCE[0]}")/.."
root="$PWD"
output="$root/build/smoke"
cache="${XDG_CACHE_HOME:-$HOME/.cache}/tchest-mail/smoke"
mkdir -p "$output" "$cache"
excerpt="$output/excerpt.txt"
: > "$excerpt"
: > "$output/seed.log"
: > "$output/verify.log"
java="${JAVA_HOME:+$JAVA_HOME/bin/}java"
server_timeout="${SMOKE_TIMEOUT_SECONDS:-300}"

fail() {
    echo "FAIL: $*" | tee -a "$excerpt" >&2
    exit 1
}

download() {
    local url="$1" file="$2" sha="$3" tmp
    if [[ ! -f "$file" ]] || ! echo "$sha  $file" | sha256sum --check --status; then
        tmp=$(mktemp "$cache/download.XXXXXX")
        if ! curl --fail --location --silent --show-error --retry 3 --max-time 180 "$url" -o "$tmp" ||
            ! echo "$sha  $tmp" | sha256sum --check --status; then
            rm -f "$tmp"
            fail "Download or checksum failed: $url"
        fi
        mv "$tmp" "$file"
    fi
}

# Pin the launcher digest observed from Fabric Meta (no published checksum endpoint),
# and the SHA-256 published by Fabric Maven for the API jar.
launcher="$cache/fabric-server-26.3-0.20.1-1.1.2.jar"
api="$cache/fabric-api-0.168.0+26.3.jar"
download https://meta.fabricmc.net/v2/versions/loader/26.3/0.20.1/1.1.2/server/jar \
    "$launcher" 70446947655b4f8f286aba896aa4c19a255e8ca8a730636ef2a6017ae4415d95
download https://maven.fabricmc.net/net/fabricmc/fabric-api/fabric-api/0.168.0+26.3/fabric-api-0.168.0+26.3.jar \
    "$api" 74a96cedd1bf0a16a7e93912dfba4efda6f53e65954fe77b3d3b922a41b7f94f

shopt -s nullglob
jars=()
for jar in "$root"/build/libs/tchest-mail-*.jar; do
    case "$jar" in *-sources.jar|*-test.jar|*-tests.jar|*-fixture.jar) ;; *) jars+=("$jar");; esac
done
[[ ${#jars[@]} -eq 1 ]] || fail "Expected exactly one release jar in build/libs; run ./gradlew build"

world=$(mktemp -d "$output/server.XXXXXX")
pid=""
cleanup() {
    if [[ -n "$pid" ]]; then
        kill "$pid" 2>/dev/null || true
        wait "$pid" 2>/dev/null || true
    fi
    rm -rf -- "$world"
}
trap cleanup EXIT
trap 'exit 130' INT
trap 'exit 143' TERM

mkdir "$world/mods"
cp "${jars[0]}" "$api" "$world/mods/"
cp "$launcher" "$world/server.jar"
[[ -n "${SMOKE_FIXTURE_JAR:-}" && -f "$SMOKE_FIXTURE_JAR" ]] || fail "Build smokeFixtureJar and set SMOKE_FIXTURE_JAR"
cp "$SMOKE_FIXTURE_JAR" "$world/mods/"
printf 'eula=true\n' > "$world/eula.txt"
cat > "$world/server.properties" <<'PROPERTIES'
online-mode=false
server-ip=127.0.0.1
server-port=0
view-distance=2
simulation-distance=2
level-type=minecraft:flat
generator-settings={"layers":[{"height":1,"block":"minecraft:bedrock"},{"height":2,"block":"minecraft:dirt"},{"height":1,"block":"minecraft:grass_block"}],"biome":"minecraft:plains","structure_overrides":[]}
spawn-protection=0
enable-rcon=false
enable-query=false
PROPERTIES

assert_marker() {
    local pattern="$1" description="$2"
    while ! grep -Eq -- "$pattern" "$log"; do
        assert_clean_log
        kill -0 "$pid" 2>/dev/null || fail "$phase: server exited before $description (see $log)"
        (( SECONDS < deadline )) || fail "$phase: timed out waiting for $description (see $log)"
        sleep 1
    done
    grep -Em1 -- "$pattern" "$log" | tee -a "$excerpt"
    echo "PASS [$phase]: $description" | tee -a "$excerpt"
}

console() {
    echo "[$phase stdin] $*" | tee -a "$excerpt"
    printf '%s\n' "$*" >&3
}

assert_command_registration() {
    assert_marker '[[:space:]]-[[:space:]]tchestmail[[:space:]]' 'release mod loaded'
    console 'help tchest'
    assert_marker 'System chat: /tchest list$' 'tchest root registered'
    console 'help mail'
    assert_marker 'System chat: /mail \[inbox\]$' 'mail root registered'
}

phase_seed() {
    assert_command_registration
    assert_marker 'TCHESTMAIL_SMOKE_SEED_OK$' 'fixture seeded state'
}

phase_verify() {
    assert_command_registration
    assert_marker 'TCHESTMAIL_SMOKE_VERIFY_OK$' 'fixture verified persisted state'
}

assert_clean_log() {
    if grep -En '(TCHESTMAIL_SMOKE_FAIL|^[[:space:]]*(Caused by:|Suppressed:|at [[:alnum:]_.$]+\()|Exception:|\[.*ERROR\]:|Crash report)' "$log"; then
        fail "$phase: unexpected error or exception in $log"
    fi
}

boot() {
    phase="$1"
    log="$output/$phase.log"
    : > "$log"
    local fifo="$world/console-$phase"
    mkfifo "$fifo"
    exec 3<>"$fifo"
    echo "[$phase launch] timeout --kill-after=10s $server_timeout $java -Xms512M -Xmx2G -Dtchestmail.smoke.phase=$phase -jar server.jar nogui" | tee -a "$excerpt"
    deadline=$((SECONDS + server_timeout))
    (
        cd "$world"
        exec timeout --kill-after=10s "$server_timeout" "$java" -Xms512M -Xmx2G \
            "-Dtchestmail.smoke.phase=$phase" -jar server.jar nogui <"$fifo" 3>&-
    ) >"$log" 2>&1 &
    pid=$!
    assert_marker 'Done \([^)]+\)!' 'dedicated server ready'
    "phase_$phase"
    if [[ "$phase" == seed ]]; then
        console 'save-all flush'
        assert_marker 'Saved the game' 'world save completed'
    fi
    console stop
    local status=0
    wait "$pid" || status=$?
    pid=""
    exec 3>&-
    [[ "$status" == 0 ]] || fail "$phase: server exit $status (see $log)"
    assert_clean_log
    echo "PASS [$phase]: clean shutdown" | tee -a "$excerpt"
}

boot seed
boot verify
echo "PASS: two-boot dedicated smoke" | tee -a "$excerpt"
