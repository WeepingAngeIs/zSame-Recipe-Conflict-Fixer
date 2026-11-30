#!/usr/bin/env bash
set -euo pipefail

# Only called by the authorized free hosted workflow, against a fresh disposable world.
fixture_suffix=''
fixture_arguments=()
if [[ "${1:-}" == 'pack' ]]; then
  fixture_suffix='-pack'
  fixture_arguments=(-PpackIntegrations=true)
fi
server_dir="run/clienttest-server${fixture_suffix}"
client_dir="run/clienttest${fixture_suffix}"
mkdir -p "$server_dir" "$client_dir"
cat > "$server_dir/eula.txt" <<'EOF'
eula=true
EOF
cat > "$server_dir/server.properties" <<'EOF'
online-mode=false
server-ip=127.0.0.1
server-port=25565
enforce-secure-profile=false
spawn-protection=0
view-distance=2
simulation-distance=2
level-type=minecraft:flat
generate-structures=false
max-players=2
sync-chunk-writes=false
motd=Disposable recipe chooser verification
EOF
cat > "$client_dir/options.txt" <<'EOF'
guiScale:2
renderDistance:2
simulationDistance:2
enableVsync:false
maxFps:30
soundCategory_master:0.0
onboardAccessibility:false
skipMultiplayerWarning:true
EOF

setsid ./gradlew --no-daemon "${fixture_arguments[@]}" runClientTestServer >"$server_dir/gradle.log" 2>&1 &
server_pid=$!
trap 'kill -- -"$server_pid" 2>/dev/null || true' EXIT
python3 - "$server_dir" <<'PY'
import pathlib,time,sys
p=pathlib.Path(sys.argv[1])/'logs/latest.log'
gradle_log=pathlib.Path(sys.argv[1])/'gradle.log'
until=time.monotonic()+240
while time.monotonic()<until:
    if p.exists() and 'Done (' in p.read_text(errors='replace'):
        break
    if gradle_log.exists():
        tail=gradle_log.read_text(errors='replace')[-20000:]
        if 'BUILD FAILED' in tail:
            raise SystemExit('Disposable server exited before startup:\n'+tail)
    time.sleep(1)
else:
    raise SystemExit('Disposable server did not finish starting')
PY
xvfb-run -a -s '-screen 0 1280x720x24' ./gradlew --no-daemon "${fixture_arguments[@]}" runClientTest
python3 - "$client_dir" "$server_dir" <<'PY'
import json,pathlib,sys
client=json.loads((pathlib.Path(sys.argv[1])/'samerecipe-clienttest.json').read_text())
server=json.loads((pathlib.Path(sys.argv[2])/'samerecipe-serverchecks.json').read_text())
assert client['passed'] and server['passed'], (client,server)
assert client['realDedicatedConnection'] is True
assert client['checks'] and server['checks']
print('Real client/server interaction evidence:', client, server)
PY
