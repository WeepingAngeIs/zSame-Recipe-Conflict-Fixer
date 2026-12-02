#!/usr/bin/env bash
set -euo pipefail
[[ "${GITHUB_ACTIONS:-}" == true && "${RUNNER_ENVIRONMENT:-}" == github-hosted ]]
server_dir='packaged-verification/run/server'
client_dir='packaged-verification/run/client'
setsid ./gradlew --no-daemon -p packaged-verification runProbeServer >"$server_dir/probe.log" 2>&1 &
server_pid=$!
trap 'kill -- -"$server_pid" 2>/dev/null || true' EXIT
python3 - "$server_dir" <<'PY'
from pathlib import Path
import sys,time
p=Path(sys.argv[1]); end=time.monotonic()+300
while time.monotonic()<end:
    log=p/'logs/latest.log'; build=p/'probe.log'
    if log.exists() and 'Done (' in log.read_text(errors='replace'): break
    if build.exists() and 'BUILD FAILED' in build.read_text(errors='replace'):
        raise SystemExit('Disposable server failed; inspect allowlisted probe.log')
    time.sleep(1)
else: raise SystemExit('Disposable server startup timeout')
PY
xvfb-run -a -s '-screen 0 1280x720x24' ./gradlew --no-daemon -p packaged-verification runProbeClient >"$client_dir/probe.log" 2>&1
python3 - "$client_dir" "$server_dir" <<'PY'
import json,sys
from pathlib import Path
client=json.loads((Path(sys.argv[1])/'client-results.json').read_text())
server=json.loads((Path(sys.argv[2])/'server-results.json').read_text())
assert client['passed'] and server['passed'], (client, server)
assert client['candidateJarSha256'] == server['candidateJarSha256'] == '29bcc203730a4a818f56726ff917f1eb137384a7355bbcf5967644749f251246'
assert client['reconnectOnly'] is True and len(client['screenshots']) == 1
assert client['realDedicatedConnection'] is True
print('FOCUSED_PACKAGED_CLIENT_SERVER_PASS')
print(json.dumps({'client':client,'server':server}, indent=2))
PY
