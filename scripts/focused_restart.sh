#!/usr/bin/env bash
set -euo pipefail
[[ "${GITHUB_ACTIONS:-}" == true && "${RUNNER_ENVIRONMENT:-}" == github-hosted ]]
server_dir='packaged-verification/run/server'
client_dir='packaged-verification/run/client'
server_pid=''
trap 'if [[ -n "$server_pid" ]]; then kill -- -"$server_pid" 2>/dev/null || true; fi' EXIT

for phase in before after; do
    # Only rotate disposable logs. Keep the same saved world/player files untouched.
    rm -f "$server_dir/logs/latest.log" "$client_dir/logs/latest.log"
    setsid ./gradlew --no-daemon -p packaged-verification -PprobePhase="$phase" runProbeServer >"$server_dir/probe-$phase.log" 2>&1 &
    server_pid=$!
    python3 - "$server_dir" "$phase" "$server_pid" <<'PY'
from pathlib import Path
import os,sys,time
p=Path(sys.argv[1]); phase=sys.argv[2]; pid=int(sys.argv[3]); end=time.monotonic()+300
while time.monotonic()<end:
    os.kill(pid, 0)
    log=p/'logs/latest.log'; build=p/f'probe-{phase}.log'
    if log.exists() and 'Done (' in log.read_text(errors='replace'): break
    if build.exists() and 'BUILD FAILED' in build.read_text(errors='replace'):
        raise SystemExit('Disposable server failed; inspect phase log')
    time.sleep(1)
else: raise SystemExit('Disposable server startup timeout')
PY
    xvfb-run -a -s '-screen 0 1280x720x24' ./gradlew --no-daemon -p packaged-verification -PprobePhase="$phase" runProbeClient >"$client_dir/probe-$phase.log" 2>&1
    cp "$client_dir/logs/latest.log" "$client_dir/logs/latest-$phase.log"
    python3 - "$client_dir" "$server_dir" "$phase" <<'PY'
import json,sys
from pathlib import Path
phase=sys.argv[3]
c=json.loads((Path(sys.argv[1])/f'client-results-{phase}.json').read_text())
s=json.loads((Path(sys.argv[2])/f'server-results-{phase}.json').read_text())
assert c['passed'] and s['passed'], (c,s)
assert c['probeCase']=='restart' and c['phase']==s['phase']==phase
assert c['realDedicatedConnection'] and not c['reconnectOnly']
assert c['candidateJarSha256']==s['candidateJarSha256']=='29bcc203730a4a818f56726ff917f1eb137384a7355bbcf5967644749f251246'
assert len(c['screenshots']) == (1 if phase=='before' else 2)
print('RESTART_PHASE_PASSED', phase)
PY
    # The probe requests normal server shutdown only after its successful client exits.
    timeout 90 tail --pid="$server_pid" -f /dev/null
    wait "$server_pid"
    server_pid=''
    cp "$server_dir/logs/latest.log" "$server_dir/logs/latest-$phase.log"
done

python3 - "$client_dir" "$server_dir" <<'PY'
import json
from pathlib import Path
import sys
c=Path(sys.argv[1]); s=Path(sys.argv[2])
before=json.loads((s/'server-results-before.json').read_text())
after=json.loads((s/'server-results-after.json').read_text())
assert before['serverBoot'] != after['serverBoot']
assert after['observations']['previousServerBoot'] == before['serverBoot']
assert after['observations']['savedInventoryExactMatch']
assert (s/'world/level.dat').is_file() and len(list((s/'world/playerdata').glob('*.dat'))) == 1
for phase in ('before','after'):
    assert f'SAMERECIPE_RESTART_GRACEFUL_STOP {phase}' in (s/f'probe-{phase}.log').read_text()
    assert 'All dimensions are saved' in (s/f'logs/latest-{phase}.log').read_text()
report={'passed':True, 'case':'ordinary conflict selection across graceful dedicated server restart',
    'serverProcesses':2, 'clientProcesses':2, 'sameDisposableWorld':True,
    'savedWorldAndSingleFixturePlayerPresent':True, 'candidateJarSha256':before['candidateJarSha256'],
    'newScreenshotCount':3, 'oldScenariosRerun':False, 'privateComparisonAndPlayerFilesExported':False}
(s/'restart-orchestration.json').write_text(json.dumps(report,indent=2)+'\n')
print('FOCUSED_PACKAGED_RESTART_PASS')
print(json.dumps(report,indent=2))
PY
