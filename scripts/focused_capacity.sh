#!/usr/bin/env bash
set -euo pipefail
[[ "${GITHUB_ACTIONS:-}" == true && "${RUNNER_ENVIRONMENT:-}" == github-hosted ]]
server_dir='packaged-verification/run/server'
client_dir='packaged-verification/run/client'
server_pid=''
trap 'if [[ -n "$server_pid" ]]; then kill -- -"$server_pid" 2>/dev/null || true; fi' EXIT
setsid ./gradlew --no-daemon -p packaged-verification -PprobeCase=shift-capacity runProbeServer >"$server_dir/probe.log" 2>&1 &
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
        raise SystemExit('Disposable server failed; inspect allowlisted probe.log')
    time.sleep(1)
else: raise SystemExit('Disposable server startup timeout')
PY
xvfb-run -a -s '-screen 0 1280x720x24' ./gradlew --no-daemon -p packaged-verification -PprobeCase=shift-capacity -PprobeWidth=640 -PprobeHeight=480 runProbeClient >"$client_dir/probe.log" 2>&1
timeout 90 tail --pid="$server_pid" -f /dev/null
wait "$server_pid"
server_pid=''
python3 - "$client_dir" "$server_dir" <<'PY'
import json,struct,sys
from pathlib import Path
cdir,sdir=map(Path,sys.argv[1:]); root=Path.cwd()
pins=json.loads((root/'packaged-verification/dependencies.json').read_text())
c=json.loads((cdir/'client-results.json').read_text()); s=json.loads((sdir/'server-results.json').read_text())
for report in (c,s):
    assert report['passed'] is True and report['probeCase']=='shift-capacity'
    assert report['candidateJarSha256']==pins['candidate']['sha256']
    assert report['candidateFile']==pins['candidate']['name'] and report['candidateCommit']==pins['candidate']['commit']
    assert report['java'].startswith('21.')
    assert report['mods']['minecraft']=='1.21.1' and report['mods']['neoforge']=='21.1.249'
    mod_ids={'another-furniture':'another_furniture','lets-do-furniture':'furniture'}
    for pin in pins['dependencies']:
        assert report['mods'][mod_ids.get(pin['name'],pin['name'])]==pin['version']
assert c['realDedicatedConnection'] and not c['reconnectOnly'] and len(c['screenshots'])==2
required_clicks={'native right-click splits sixteen echo shards','native deposit of eight split shards into grid',
    'native choose nondefault output at capacity boundary','native Shift-click once with one output batch of room'}
assert required_clicks.issubset({event['step'] for event in c['nativeClicks']})
assert sum(event['step']=='native Shift-click once with one output batch of room' for event in c['nativeClicks'])==1
assert any(event.get('button')=='right' for event in c['nativeClicks'])
assert any('native Shift key held' in check for check in c['checks'])
for capture in c['screenshots']:
    assert capture['framebufferWidth']==640 and capture['framebufferHeight']==480 and capture['guiScale']==2
    assert capture['screen']=='net.minecraft.client.gui.screens.inventory.CraftingScreen'
    data=(cdir/'screenshots'/capture['file']).read_bytes()
    assert data[:8]==b'\x89PNG\r\n\x1a\n' and struct.unpack('>II',data[16:24])==(640,480)
assert s['menuClass']=='net.minecraft.world.inventory.CraftingMenu'
o=s['observations']
assert o['chosenRecipe']!=o['initialDefault'] and o['nondefaultSelectionAcknowledged']
assert o['initialRevision']<o['selectedRevision'] and o['sameMenuSession']
assert o['outputPerCraft'] in (2,3) and o['outputRoomBefore']==o['outputPerCraft']
assert o['actualOutputGain']==o['outputPerCraft'] and o['otherOutputGain']==0 and o['outputRoomAfter']==0
assert o['gridInputsBefore']==8 and o['gridInputsAfter']==7
assert o['reserveInputsBefore']==o['reserveInputsAfter']==8 and o['totalInputsAfter']==15
assert o['otherStacksUnchanged'] and o['droppedItems']==0 and o['cursorEmpty']
assert o['beforeInventory']=={'echoShard':8,'emerald':61,'diamond':62,'cobblestone':2112}
expected=dict(o['beforeInventory'])
expected['diamond' if o['outputItem']=='minecraft:diamond' else 'emerald']=64
assert o['afterInventory']==expected
assert 'SAMERECIPE_SHIFT_CAPACITY_GRACEFUL_STOP' in (sdir/'probe.log').read_text()
assert 'All dimensions are saved' in (sdir/'logs/latest.log').read_text()
report={'passed':True,'case':'native Shift-click with exactly one output batch of room on packaged beta.1',
    'candidateJarSha256':pins['candidate']['sha256'],'clientProcesses':1,'serverProcesses':1,
    'framebuffer':[640,480],'guiScale':2,'nativeMouseClicks':len(c['nativeClicks']),
    'newScreenshotCount':2,'oldScenariosRerun':False,'playerDataExported':False,'observations':o}
(sdir/'capacity-orchestration.json').write_text(json.dumps(report,indent=2)+'\n')
print('FOCUSED_PACKAGED_SHIFT_CAPACITY_PASS')
print(json.dumps(report,indent=2))
PY
