#!/usr/bin/env bash
set -euo pipefail
[[ "${GITHUB_ACTIONS:-}" == true && "${RUNNER_ENVIRONMENT:-}" == github-hosted ]]
server_dir='packaged-verification/run/server'
client_dir='packaged-verification/run/client'
server_pid=''
trap 'if [[ -n "$server_pid" ]]; then kill -- -"$server_pid" 2>/dev/null || true; fi' EXIT
setsid ./gradlew --no-daemon -p packaged-verification -PprobeCase=input-replacement runProbeServer >"$server_dir/probe.log" 2>&1 &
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
xvfb-run -a -s '-screen 0 1280x720x24' ./gradlew --no-daemon -p packaged-verification -PprobeCase=input-replacement -PprobeWidth=640 -PprobeHeight=480 runProbeClient >"$client_dir/probe.log" 2>&1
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
    assert report['passed'] is True and report['probeCase']=='input-replacement'
    assert report['candidateJarSha256']==pins['candidate']['sha256']
    assert report['candidateFile']==pins['candidate']['name'] and report['candidateCommit']==pins['candidate']['commit']
    assert report['java'].startswith('21.')
    assert report['mods']['minecraft']=='1.21.1' and report['mods']['neoforge']=='21.1.249'
    mod_ids={'another-furniture':'another_furniture','lets-do-furniture':'furniture'}
    for pin in pins['dependencies']:
        assert report['mods'][mod_ids.get(pin['name'],pin['name'])]==pin['version']
assert c['realDedicatedConnection'] and not c['reconnectOnly'] and len(c['screenshots'])==3
required_clicks={'native pickup of echo shard','native echo shard deposit into crafting grid','native choose nondefault echo output',
    'native remove the last echo shard from grid','observe cleared result then native return echo shard',
    'native pickup of different conflicting ingredient','native lapis deposit into same crafting cell',
    'native choose approved replacement output','native craft from replacement ingredient','native deposit replacement craft into inventory'}
assert required_clicks.issubset({event['step'] for event in c['nativeClicks']})
for capture in c['screenshots']:
    assert capture['framebufferWidth']==640 and capture['framebufferHeight']==480 and capture['guiScale']==2
    assert capture['screen']=='net.minecraft.client.gui.screens.inventory.CraftingScreen'
    data=(cdir/'screenshots'/capture['file']).read_bytes()
    assert data[:8]==b'\x89PNG\r\n\x1a\n' and struct.unpack('>II',data[16:24])==(640,480)
assert s['menuClass']=='net.minecraft.world.inventory.CraftingMenu'
o=s['observations']
assert o['firstAlternate']!=o['initialDefault']
assert o['initialRevision']<o['selectedRevision']<o['emptyRevision']<o['replacementRevision']
assert o['emptyGridClearedResultAndChoices'] and o['sameMenuSession']
assert o['ingredientsAfterRemoval']=={'echoShard':1,'lapis':1}
assert o['replacementSelectedRecipe']=='samerecipe_test:tag_b'
assert o['replacementSelectedOutput']=={'item':'minecraft:blue_concrete','count':2}
assert o['finalInventory']=={'echoShard':1,'lapis':0,'blueConcrete':2,'diamond':0,'emerald':0}
assert 'SAMERECIPE_INPUT_REPLACEMENT_GRACEFUL_STOP' in (sdir/'probe.log').read_text()
assert 'All dimensions are saved' in (sdir/'logs/latest.log').read_text()
report={'passed':True,'case':'packaged native last-input removal and different conflicting input in same menu',
    'candidateJarSha256':pins['candidate']['sha256'],'clientProcesses':1,'serverProcesses':1,
    'framebuffer':[640,480],'guiScale':2,'nativeMouseClicks':len(c['nativeClicks']),
    'newScreenshotCount':3,'oldScenariosRerun':False,'playerDataExported':False,'observations':o}
(sdir/'input-replacement-orchestration.json').write_text(json.dumps(report,indent=2)+'\n')
print('FOCUSED_PACKAGED_INPUT_REPLACEMENT_PASS')
print(json.dumps(report,indent=2))
PY
