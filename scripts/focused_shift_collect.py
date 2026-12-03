"""Retain this native alternate Shift-click case and all twenty-four prior captures."""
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
scope = 'Unchanged approved ordinary echo-shard conflict recipes; exact packaged nondefault Shift-click batch; no private pack rules'


def copy(src, dest):
    dest.parent.mkdir(parents=True, exist_ok=True)
    shutil.copyfile(src, dest)


for side in ('client', 'server'):
    source = probe / 'run' / side
    for name in ('probe.log', 'logs/latest.log', f'{side}-results.json', 'alternate-shift-orchestration.json'):
        if (source / name).is_file():
            copy(source / name, out / 'current' / side / name)
for name in ('dependencies.json', 'input-replacement-fixture.json', 'emi-layout.css'):
    copy(probe / name, out / 'current' / name)
if (probe / 'inputs/prepared.json').is_file():
    copy(probe / 'inputs/prepared.json', out / 'current/prepared.json')

scenarios = {
    '13-packaged-alternate-shift-before.png': 'Eight echo shards in the ordinary workbench, opposite initial output selected and acknowledged before Shift-click',
    '14-packaged-alternate-shift-after.png': 'After one native Shift-click: exact chosen bulk output in inventory, no other output, empty grid/result and hidden chooser',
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
assert prior_index['probeCommit'] == 'f2d9239afab89a3ee6f697197dd3fc58e2f29123'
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
assert len(list((out / 'reused-evidence').rglob('*.png'))) == 24
for entry in prior_index['screenshots']:
    captures.append({**entry, 'file': 'reused-evidence/' + entry['file'], 'reused': True})

results = {}
for side in ('client', 'server'):
    path = out / 'current' / side / f'{side}-results.json'
    results[side] = json.loads(path.read_text()).get('passed') if path.is_file() else None
path = out / 'current/server/alternate-shift-orchestration.json'
results['orchestration'] = json.loads(path.read_text()).get('passed') if path.is_file() else None
files = [{'path': str(p.relative_to(out)), 'bytes': p.stat().st_size,
          'sha256': hashlib.sha256(p.read_bytes()).hexdigest()} for p in sorted(out.rglob('*')) if p.is_file()]
report = {'passed': all(value is True for value in results.values()), 'results': results,
          'candidate': pins['candidate'], 'probeCommit': os.environ['GITHUB_SHA'], 'run': run_url,
          'case': 'Exact packaged beta.1 nondefault native eight-input Shift-click', 'scope': scope,
          'screenshots': captures, 'newScreenshotCount': sum(not c['reused'] for c in captures),
          'reusedOriginalScreenshotCount': 24, 'oldScenariosRerun': False,
          'reusedArtifact': {'run': 47031440377, 'artifact': 15683888935,
                             'name': 'samerecipe-focused-evidence-f2d9239afab89a3ee6f697197dd3fc58e2f29123'},
          'headlessChecksHaveScreenshots': False, 'playerDataExported': False, 'files': files}
(out / 'EVIDENCE-INDEX.json').write_text(json.dumps(report, indent=2) + '\n')
(out / 'EVIDENCE-INDEX.md').write_text(f'''# Packaged native alternate Shift-click evidence

Candidate: {pins['candidate']['name']} ({pins['candidate']['bytes']} bytes).
Production commit: {pins['candidate']['commit']}.
SHA-256: {pins['candidate']['sha256']}.
Actual new gameplay run: {run_url}
Probe commit: {os.environ['GITHUB_SHA']}.

## One previously uncovered distinction

Earlier exact packaged run 46834589675 already passed four-batch curtain Shift-click accounting.
Its pre-click record does not establish that this batch's selected recipe differed from the initial result.
That successful accounting case is retained without rerunning it. The older nondefault synthetic shift
checks ran with development classes; they are not represented as packaged evidence.

This case loads and independently hashes the unchanged beta.1 JAR in a real rendered client and a
separate dedicated server. It supplies eight echo shards only during initial fixture setup. Native
XTest input then picks up and deposits the stack in the normal 640x480 GUI-2 crafting screen,
chooses the opposite of the recorded initial recipe, and Shift-clicks the result exactly once.
Minecraft's native Shift state is checked at that click. The server requires a changed selection
revision before crafting, all eight inputs consumed, only the selected output with count eight
times its recipe output, no other output, an empty cursor/result/grid and no dropped items.
No probe code mutates inventory or crafting grid after initial setup.

Two original framebuffer captures, only if reached, are under current/screenshots/:
- 13: eight inputs and the acknowledged nondefault result before Shift-click.
- 14: exact bulk output in inventory and cleared result/chooser after that one Shift-click.

JSON results and alternate-shift-orchestration.json establish pass/fail. These captures belong to
that actual rendered run, not a separate demo. The unchanged recipe bytes are pinned in
input-replacement-fixture.json. These are approved synthetic ordinary-item recipes, not private pack rules.

## Original evidence retained without reruns

reused-evidence/ preserves artifact 15683888935 byte-for-byte, including twenty-four original captures.
Each original run, commit and scope remains in EVIDENCE-INDEX.json. Prior development-client captures
and headless checks retain their scope; headless checks have logs and no screenshot. Earlier partial
failures remain labelled. The full matrix, compact overflow, input replacement, reconnect and restart
cases were not rerun.

Only standard free GitHub-hosted Actions and the approved disposable fixture are used. No production
classes, dependency pins, vanilla screens, Jail/Storage code or safeguards are changed. No player/world
saves, private SNBT, credentials, mod JARs, extracted third-party assets or audio are exported.
''')
print('ALTERNATE_SHIFT_EVIDENCE_COLLECTED', json.dumps({'results': results, 'newCaptures': report['newScreenshotCount'], 'reusedCaptures': 24}))
