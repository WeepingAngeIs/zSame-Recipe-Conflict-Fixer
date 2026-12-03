"""Retain the single-batch capacity case and all twenty-six prior original captures."""
import hashlib
import json
import os
from pathlib import Path
import shutil

assert os.environ.get('GITHUB_ACTIONS') == 'true' and os.environ.get('RUNNER_ENVIRONMENT') == 'github-hosted'
root = Path(__file__).resolve().parents[1]
probe = root / 'packaged-verification'
out = root / 'evidence'
out.mkdir(exist_ok=True)
pins = json.loads((probe / 'dependencies.json').read_text())
run_url = f"https://github.com/{os.environ['GITHUB_REPOSITORY']}/actions/runs/{os.environ['GITHUB_RUN_ID']}"
scope = 'Unchanged approved ordinary echo-shard recipes; native Shift-click with capacity for one batch; no private pack rules'


def copy(src, dest):
    dest.parent.mkdir(parents=True, exist_ok=True)
    shutil.copyfile(src, dest)


for side in ('client', 'server'):
    source = probe / 'run' / side
    for name in ('probe.log', 'logs/latest.log', f'{side}-results.json', 'capacity-orchestration.json'):
        if (source / name).is_file():
            copy(source / name, out / 'current' / side / name)
for name in ('dependencies.json', 'input-replacement-fixture.json', 'emi-layout.css'):
    copy(probe / name, out / 'current' / name)
if (probe / 'inputs/prepared.json').is_file():
    copy(probe / 'inputs/prepared.json', out / 'current/prepared.json')

scenarios = {
    '15-packaged-shift-capacity-before.png': 'Eight crafting inputs, eight reserve inputs and all 36 inventory slots occupied; selected output has room for exactly one batch',
    '16-packaged-shift-capacity-after.png': 'Actual state after one native Shift-click: inspect selected output gain, seven remaining crafting inputs and unchanged other stacks',
}
captures = []
for p in sorted((probe / 'run/client/screenshots').glob('*.png')):
    assert p.name in scenarios, 'Unexpected capture outside this single case'
    target = out / 'current/screenshots' / p.name
    copy(p, target)
    captures.append({'file': str(target.relative_to(out)), 'scenario': scenarios[p.name], 'run': run_url,
                     'probeCommit': os.environ['GITHUB_SHA'], 'candidate': pins['candidate'],
                     'scope': scope, 'packagedCandidate': True, 'reused': False})

previous = root / 'incoming-previous'
prior_index = json.loads((previous / 'EVIDENCE-INDEX.json').read_text())
assert prior_index['candidate'] == pins['candidate'] and prior_index['passed'] is True
assert prior_index['probeCommit'] == 'da0cfc04be2b8de7bf8b1c1640c55f1afa8a4ae3'
for entry in prior_index['files']:
    p = previous / entry['path']
    assert p.is_relative_to(previous) and '..' not in p.relative_to(previous).parts
    assert p.stat().st_size == entry['bytes'] and hashlib.sha256(p.read_bytes()).hexdigest() == entry['sha256']
for p in sorted(previous.rglob('*')):
    if not p.is_file():
        continue
    rel = p.relative_to(previous)
    assert not p.is_symlink() and '..' not in rel.parts
    assert not any(part.lower() in ('playerdata', 'advancements', 'stats', 'mods', 'assets', 'resourcepacks', 'world') for part in rel.parts)
    assert p.suffix.lower() not in ('.jar', '.class', '.mca', '.dat', '.snbt', '.ogg', '.mp3', '.zip')
    copy(p, out / 'reused-evidence' / rel)
assert len(list((out / 'reused-evidence').rglob('*.png'))) == 26
for entry in prior_index['screenshots']:
    captures.append({**entry, 'file': 'reused-evidence/' + entry['file'], 'reused': True})

results = {}
for side in ('client', 'server'):
    path = out / 'current' / side / f'{side}-results.json'
    results[side] = json.loads(path.read_text()).get('passed') if path.is_file() else None
path = out / 'current/server/capacity-orchestration.json'
results['orchestration'] = json.loads(path.read_text()).get('passed') if path.is_file() else None
files = [{'path': str(p.relative_to(out)), 'bytes': p.stat().st_size,
          'sha256': hashlib.sha256(p.read_bytes()).hexdigest()} for p in sorted(out.rglob('*')) if p.is_file()]
report = {'passed': all(value is True for value in results.values()), 'results': results,
          'candidate': pins['candidate'], 'probeCommit': os.environ['GITHUB_SHA'], 'run': run_url,
          'case': 'Exact packaged beta.1 native Shift-click with capacity for exactly one output batch', 'scope': scope,
          'screenshots': captures, 'newScreenshotCount': sum(not c['reused'] for c in captures),
          'reusedOriginalScreenshotCount': 26, 'oldScenariosRerun': False,
          'reusedArtifact': {'run': 47045169495, 'artifact': 15690456697,
                             'name': 'samerecipe-focused-evidence-da0cfc04be2b8de7bf8b1c1640c55f1afa8a4ae3'},
          'headlessChecksHaveScreenshots': False, 'playerDataExported': False, 'files': files}
(out / 'EVIDENCE-INDEX.json').write_text(json.dumps(report, indent=2) + '\n')
(out / 'EVIDENCE-INDEX.md').write_text(f'''# Packaged native Shift-click capacity evidence

Candidate: {pins['candidate']['name']} ({pins['candidate']['bytes']} bytes).
Production commit: {pins['candidate']['commit']}.
SHA-256: {pins['candidate']['sha256']}.
Actual new gameplay run: {run_url}
Probe commit: {os.environ['GITHUB_SHA']}.

## Capacity for one output batch

The earlier packaged run 47045169495 passed an eight-input alternate-output Shift-click with ample
inventory space. The old headless full-inventory test used one ingredient and then an empty slot.
Neither establishes this capacity boundary. Their passing evidence is reused without another run.

The unchanged beta.1 JAR is loaded and independently hashed in a real rendered client and dedicated
server. Initial fixture setup occupies all 36 inventory/hotbar slots: sixteen echo shards, 61 emeralds,
62 diamonds and 33 full cobblestone stacks. Native right-click takes eight shards and leaves eight
in that inventory slot; a native left-click puts the eight held shards in the crafting grid. No empty
output slot is created. Both approved conflict outputs have room for only their one recipe batch.

Native input chooses the opposite of the recorded initial result and Shift-clicks the normal result
exactly once. Minecraft's native Shift state is checked at the click. The server requires exactly one
chosen output batch added, zero other output gain, seven shards still in the grid, eight shards in
reserve, unchanged counts/components in every other slot, an empty cursor and no dropped items.
The still-valid chosen result must remain correct for the seven remaining inputs. Only initial setup
mutates the fixture inventory directly; later inventory/grid changes all come from native gameplay.

Two original 640x480 GUI-2 framebuffer captures are under current/screenshots/ if reached:
- 15: acknowledged choice and capacity for one output batch before the Shift-click.
- 16: actual state after that Shift-click, including remaining grid ingredients and inventory stacks.

Client/server JSON and capacity-orchestration.json establish the actual result; screenshot existence
alone is not a pass. Captures are from this exact packaged gameplay run, not a separate demo.
Original recipe bytes are pinned in input-replacement-fixture.json and have not been changed.
These are approved ordinary-item fixture recipes; no private/live recipe compatibility claim is added.

## Evidence reused without reruns

reused-evidence/ preserves artifact 15690456697 byte-for-byte, including twenty-six original captures.
Each original run, commit and scope remains in EVIDENCE-INDEX.json. Earlier development-client visuals,
headless checks (logs with no screenshot), and partial failures retain their labels. The full matrix,
compact overflow, input replacement, ample-space Shift-click, reconnect and restart were not rerun.

Only standard free GitHub-hosted Actions and the approved disposable fixture are used. Production
classes, dependency pins, vanilla screens and Jail/Storage safeguards are untouched. No player/world
saves, private SNBT, credentials, mod JARs, extracted third-party assets or audio are exported.
''')
print('SHIFT_CAPACITY_EVIDENCE_COLLECTED', json.dumps({'results': results, 'newCaptures': report['newScreenshotCount'], 'reusedCaptures': 26}))
