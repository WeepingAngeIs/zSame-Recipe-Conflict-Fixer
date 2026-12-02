#!/usr/bin/env bash
set -euo pipefail
[[ "${GITHUB_ACTIONS:-}" == true && "${RUNNER_ENVIRONMENT:-}" == github-hosted ]]
server_dir='packaged-verification/run/server'
client_dir='packaged-verification/run/client'
server_pid=''
trap 'if [[ -n "$server_pid" ]]; then kill -- -"$server_pid" 2>/dev/null || true; fi' EXIT
setsid ./gradlew --no-daemon -p packaged-verification -PprobeCase=compact-overflow runProbeServer >"$server_dir/probe.log" 2>&1 &
server_pid=$!
python3 - "$server_dir" "$server_pid" <<'PY'
from pathlib import Path
import os,sys,time
p=Path(sys.argv[1]); pid=int(sys.argv[2]); end=time.monotonic()+300
while time.monotonic()<end:
    os.kill(pid, 0)
    log=p/'logs/latest.log'; build=p/'probe.log'
    if log.exists() and 'Done (' in log.read_text(errors='replace'): break
    if build.exists() and 'BUILD FAILED' in build.read_text(errors='replace'):
        raise SystemExit('Disposable compact server failed; inspect allowlisted probe.log')
    time.sleep(1)
else: raise SystemExit('Disposable compact server startup timeout')
PY
xvfb-run -a -s '-screen 0 1280x720x24' ./gradlew --no-daemon -p packaged-verification -PprobeCase=compact-overflow -PprobeWidth=640 -PprobeHeight=480 runProbeClient >"$client_dir/probe.log" 2>&1
# The probe stops the server normally after its verified client exits.
timeout 90 tail --pid="$server_pid" -f /dev/null
wait "$server_pid"
server_pid=''
python3 - "$client_dir" "$server_dir" <<'PY'
import json,struct,sys
from pathlib import Path
cdir,sdir=map(Path,sys.argv[1:]); root=Path.cwd()
pins=json.loads((root/'packaged-verification/dependencies.json').read_text())
c=json.loads((cdir/'client-results.json').read_text())
s=json.loads((sdir/'server-results.json').read_text())
for report in (c,s):
    assert report['passed'] is True and report['probeCase']=='compact-overflow'
    assert report['candidateJarSha256']==pins['candidate']['sha256']
    assert report['candidateFile']==pins['candidate']['name'] and report['candidateCommit']==pins['candidate']['commit']
    assert report['java'].startswith('21.')
    assert report['mods']['minecraft']=='1.21.1' and report['mods']['neoforge']=='21.1.249'
    mod_ids={'another-furniture':'another_furniture','lets-do-furniture':'furniture'}
    for pin in pins['dependencies']:
        assert report['mods'][mod_ids.get(pin['name'],pin['name'])]==pin['version']
assert c['realDedicatedConnection'] and not c['reconnectOnly']
assert len(c['screenshots'])==2 and len(c['nativeClicks'])>=21
assert sum(e['step'].startswith('native next page from offset') for e in c['nativeClicks'])==15
for capture in c['screenshots']:
    assert capture['framebufferWidth']==640 and capture['framebufferHeight']==480 and capture['guiScale']==2
    assert capture['screen']=='net.minecraft.client.gui.screens.inventory.CraftingScreen'
    data=(cdir/'screenshots'/capture['file']).read_bytes()
    assert data[:8]==b'\x89PNG\r\n\x1a\n' and struct.unpack('>II',data[16:24])==(640,480)
assert s['menuClass']=='net.minecraft.world.inventory.CraftingMenu'
assert s['observations']['candidateCount']==18 and s['observations']['selectedRecipe']=='samerecipe_test:many_17'
assert s['observations']['consumedNautilusShells']==s['observations']['craftedCursorCount']==s['observations']['finalInventoryOutputCount']==1
assert 'SAMERECIPE_COMPACT_GRACEFUL_STOP' in (sdir/'probe.log').read_text()
assert 'All dimensions are saved' in (sdir/'logs/latest.log').read_text()
report={'passed':True,'case':'packaged compact native overflow only','candidateJarSha256':pins['candidate']['sha256'],
        'clientProcesses':1,'serverProcesses':1,'framebuffer':[640,480],'guiScale':2,'candidateCount':18,
        'nativeNextPageClicks':15,'newScreenshotCount':2,'oldScenariosRerun':False,'playerDataExported':False}
(sdir/'compact-orchestration.json').write_text(json.dumps(report,indent=2)+'\n')
print('FOCUSED_PACKAGED_COMPACT_OVERFLOW_PASS')
print(json.dumps(report,indent=2))
PY
