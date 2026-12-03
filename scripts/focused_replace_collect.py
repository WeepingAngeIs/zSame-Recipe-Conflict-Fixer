"""Preserve original native input-replacement evidence and reuse all twenty-one prior captures."""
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
fixture = json.loads((probe / 'input-replacement-fixture.json').read_text())
run_url = f"https://github.com/{os.environ['GITHUB_REPOSITORY']}/actions/runs/{os.environ['GITHUB_RUN_ID']}"


def copy(src, dest):
    dest.parent.mkdir(parents=True, exist_ok=True)
    shutil.copyfile(src, dest)


for side in ('client', 'server'):
    source = probe / 'run' / side
    for name in ('probe.log', 'logs/latest.log', f'{side}-results.json', 'input-replacement-orchestration.json'):
        if (source / name).is_file():
            copy(source / name, out / 'current' / side / name)
for name in ('dependencies.json', 'input-replacement-fixture.json', 'emi-layout.css'):
    copy(probe / name, out / 'current' / name)
if (probe / 'inputs/prepared.json').is_file():
    copy(probe / 'inputs/prepared.json', out / 'current/prepared.json')

scenarios = {
    '10-packaged-input-replacement-first-choice.png': 'Ordinary workbench: native alternate echo-shard choice acknowledged before ingredient removal',
    '11-packaged-input-replacement-empty-grid.png': 'Same menu after native last-input removal and return: empty normal result and hidden chooser, both ingredients preserved',
    '12-packaged-input-replacement-new-conflict.png': 'Same menu after native lapis insertion: fresh conflict and acknowledged blue-concrete result, removed echo shard retained',
}
captures = []
for p in sorted((probe / 'run/client/screenshots').glob('*.png')):
    assert p.name in scenarios, 'Unexpected capture outside this single case'
    target = out / 'current/screenshots' / p.name
    copy(p, target)
    captures.append({'file': str(target.relative_to(out)), 'scenario': scenarios[p.name], 'run': run_url,
                     'probeCommit': os.environ['GITHUB_SHA'], 'candidate': pins['candidate'],
                     'scope': fixture['scope'], 'packagedCandidate': True, 'reused': False})

previous = root / 'incoming-previous'
prior_index = json.loads((previous / 'EVIDENCE-INDEX.json').read_text())
assert prior_index['candidate'] == pins['candidate'] and prior_index['passed'] is True
assert prior_index['probeCommit'] == 'bb5e3c38bcb0cc36ddf4417461c8e2a5ea75f20e'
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
assert len(list((out / 'reused-evidence').rglob('*.png'))) == 21
for entry in prior_index['screenshots']:
    captures.append({**entry, 'file': 'reused-evidence/' + entry['file'], 'reused': True})

results = {}
for side in ('client', 'server'):
    path = out / 'current' / side / f'{side}-results.json'
    results[side] = json.loads(path.read_text()).get('passed') if path.is_file() else None
path = out / 'current/server/input-replacement-orchestration.json'
results['orchestration'] = json.loads(path.read_text()).get('passed') if path.is_file() else None
files = [{'path': str(p.relative_to(out)), 'bytes': p.stat().st_size,
          'sha256': hashlib.sha256(p.read_bytes()).hexdigest()} for p in sorted(out.rglob('*')) if p.is_file()]
report = {'passed': all(value is True for value in results.values()), 'results': results,
          'candidate': pins['candidate'], 'probeCommit': os.environ['GITHUB_SHA'], 'run': run_url,
          'case': 'Exact packaged beta.1 native last-input removal and different conflict in the same menu', 'scope': fixture['scope'],
          'screenshots': captures, 'newScreenshotCount': sum(not c['reused'] for c in captures),
          'reusedOriginalScreenshotCount': 21, 'oldScenariosRerun': False,
          'reusedArtifact': {'run': 46940651454, 'artifact': 15639947836,
                             'name': 'samerecipe-focused-evidence-bb5e3c38bcb0cc36ddf4417461c8e2a5ea75f20e'},
          'headlessChecksHaveScreenshots': False, 'playerDataExported': False, 'files': files}
(out / 'EVIDENCE-INDEX.json').write_text(json.dumps(report, indent=2) + '\n')
(out / 'EVIDENCE-INDEX.md').write_text(f'''# Packaged native input-replacement evidence

Candidate: {pins['candidate']['name']} ({pins['candidate']['bytes']} bytes).
Production commit: {pins['candidate']['commit']}.
SHA-256: {pins['candidate']['sha256']}.
Actual new gameplay run: {run_url}
Probe commit: {os.environ['GITHUB_SHA']}.

## One continuous ordinary crafting session

The original candidate JAR is loaded from mods/ and hashed independently by the real client and dedicated server.
Only the disposable orchestration probe is compiled. Native XTest input in the normal 640x480 GUI-2 crafting screen
inserts one echo shard, chooses its nondefault output, removes and returns the last shard, then inserts one lapis.
Server observations require the same menu/session, advancing revisions, an empty result/chooser after removal,
and a fresh valid candidate set and manager default for lapis. A fresh native choice, result click and deposit
must preserve the echo shard and deliver exactly two blue concrete from the one lapis, with no first-stage output.
No probe code mutates the crafting grid or inventory after initial fixture setup.

Three original framebuffer captures, only if reached, are under current/screenshots/:
- 10: first acknowledged alternate choice.
- 11: empty result/chooser after native removal, with both ingredients returned/intact.
- 12: replacement conflict and selected new result in the same menu.

JSON results and input-replacement-orchestration.json establish pass/fail. These captures belong to that actual
rendered run, not a separate demo. The original approved recipe/tag bytes are pinned in input-replacement-fixture.json.
They are synthetic ordinary-item fixtures; no live recipe-rule or full-pack compatibility claim is added.

## Original evidence retained without reruns

reused-evidence/ preserves all bytes from artifact 15639947836, including twenty-one original captures.
Their actual run, commit and scope remain in EVIDENCE-INDEX.json. Prior development-client visuals retain that
scope. Headless results have logs and no screenshot. Prior source run failure/audit distinctions remain intact.
The compact overflow, old full matrix, reconnect and restart cases were not run again.

Only standard free GitHub-hosted Actions and the approved disposable fixture are used. No production classes,
dependency pins, vanilla screens, Jail/Storage code or safeguards are changed. No player/world saves, private
SNBT, credentials, mod JARs, extracted third-party assets, or audio are exported.
''')
print('INPUT_REPLACEMENT_EVIDENCE_COLLECTED', json.dumps({'results': results, 'newCaptures': report['newScreenshotCount'], 'reusedCaptures': 21}))
