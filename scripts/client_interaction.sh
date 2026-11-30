#!/usr/bin/env bash
set -euo pipefail

# Only called by the authorized free hosted workflow, against a fresh disposable world.
mkdir -p run/clienttest-server run/clienttest
cat > run/clienttest-server/eula.txt <<'EOF'
eula=true
EOF
cat > run/clienttest-server/server.properties <<'EOF'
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
cat > run/clienttest/options.txt <<'EOF'
guiScale:2
renderDistance:2
simulationDistance:2
enableVsync:false
maxFps:30
soundCategory_master:0.0
onboardAccessibility:false
skipMultiplayerWarning:true
EOF

./gradlew --no-daemon runClientTestServer >run/clienttest-server/gradle.log 2>&1 &
server_pid=$!
trap 'kill "$server_pid" 2>/dev/null || true' EXIT
python3 - <<'PY'
import pathlib,time
p=pathlib.Path('run/clienttest-server/logs/latest.log')
until=time.monotonic()+240
while time.monotonic()<until:
    if p.exists() and 'Done (' in p.read_text(errors='replace'):
        break
    time.sleep(1)
else:
    raise SystemExit('Disposable server did not finish starting')
PY
xvfb-run -a -s '-screen 0 1280x720x24' ./gradlew --no-daemon runClientTest
python3 - <<'PY'
import json,pathlib
client=json.loads(pathlib.Path('run/clienttest/samerecipe-clienttest.json').read_text())
server=json.loads(pathlib.Path('run/clienttest-server/samerecipe-serverchecks.json').read_text())
assert client['passed'] and server['passed'], (client,server)
assert client['realDedicatedConnection'] is True
assert client['checks'] and server['checks']
print('Real client/server interaction evidence:', client, server)
PY
