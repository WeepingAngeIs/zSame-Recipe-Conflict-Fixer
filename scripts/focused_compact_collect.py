"""Allowlist current compact evidence and preserve all nineteen original captures byte-for-byte."""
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
fixture = json.loads((probe / 'compact-overflow-fixture.json').read_text())
run_url = f"https://github.com/{os.environ['GITHUB_REPOSITORY']}/actions/runs/{os.environ['GITHUB_RUN_ID']}"


def copy(src, dest):
    dest.parent.mkdir(parents=True, exist_ok=True)
    shutil.copyfile(src, dest)


for side in ('client', 'server'):
    source = probe / 'run' / side
    for name in ('probe.log', 'logs/latest.log', f'{side}-results.json', 'compact-orchestration.json'):
        if (source / name).is_file():
            copy(source / name, out / 'current' / side / name)
for name in ('dependencies.json', 'compact-overflow-fixture.json', 'emi-layout.css'):
    copy(probe / name, out / 'current' / name)
if (probe / 'inputs/prepared.json').is_file():
    copy(probe / 'inputs/prepared.json', out / 'current/prepared.json')

scenarios = {
    '08-packaged-compact-overflow-selected.png': '640x480 GUI 2 normal CraftingScreen; native paging through eighteen approved ordinary recipes and acknowledged eighteenth choice',
    '09-packaged-compact-overflow-crafted.png': 'Same compact normal crafting screen after native result click; one selected crystal on cursor and consumed input, checked by server',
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
assert prior_index['auditCommit'] == 'ee66cafd52ae2d7e89e1b2db462e5788b217e8b2'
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
assert len(list((out / 'reused-evidence').rglob('*.png'))) == 19
for entry in prior_index['screenshots']:
    captures.append({**entry, 'file': 'reused-evidence/' + entry['file'], 'reused': True})

results = {}
for side in ('client', 'server'):
    path = out / 'current' / side / f'{side}-results.json'
    results[side] = json.loads(path.read_text()).get('passed') if path.is_file() else None
path = out / 'current/server/compact-orchestration.json'
results['orchestration'] = json.loads(path.read_text()).get('passed') if path.is_file() else None
files = [{'path': str(p.relative_to(out)), 'bytes': p.stat().st_size,
          'sha256': hashlib.sha256(p.read_bytes()).hexdigest()} for p in sorted(out.rglob('*')) if p.is_file()]
report = {'passed': all(value is True for value in results.values()), 'results': results,
          'candidate': pins['candidate'], 'probeCommit': os.environ['GITHUB_SHA'], 'run': run_url,
          'case': 'Exact packaged beta.1 compact ordinary overflow only', 'scope': fixture['scope'],
          'screenshots': captures, 'newScreenshotCount': sum(not c['reused'] for c in captures),
          'reusedOriginalScreenshotCount': 19, 'oldScenariosRerun': False,
          'reusedArtifact': {'run': 46935013439, 'artifact': 15634907945,
                             'name': 'samerecipe-focused-evidence-ee66cafd52ae2d7e89e1b2db462e5788b217e8b2'},
          'headlessChecksHaveScreenshots': False, 'playerDataExported': False, 'files': files}
(out / 'EVIDENCE-INDEX.json').write_text(json.dumps(report, indent=2) + '\n')
(out / 'EVIDENCE-INDEX.md').write_text(f'''# Packaged compact overflow evidence

Candidate: {pins['candidate']['name']} ({pins['candidate']['bytes']} bytes).
Production commit: {pins['candidate']['commit']}.
SHA-256: {pins['candidate']['sha256']}.
Actual new gameplay run: {run_url}
Probe commit: {os.environ['GITHUB_SHA']}.

## Single focused case

The original packaged candidate is loaded from mods/ and independently hashed by client and dedicated server.
Only the disposable orchestration probe is compiled. The real placed workbench opens the ordinary CraftingMenu
and CraftingScreen at 640x480, GUI scale 2. Native XTest mouse clicks pick up and deposit one shell, page through
the compact overflow row, choose the eighteenth output, take the normal result, and deposit the crafted output.
The server checks eighteen valid recipes, acknowledged selection, exact one-input consumption and one-output delivery.
The two new original framebuffer captures, only if reached, are under current/screenshots/. JSON reports and
compact-orchestration.json determine pass/fail. These are the actual case captures, not a separate visual demo.

The eighteen ordinary vanilla-item recipes are copied unchanged from the already approved fixture at commit
{fixture['sourceCommit']}. Each original JSON hash is pinned in current/compact-overflow-fixture.json.
They are synthetic disposable recipes, not claims about live Unyielding recipes. Approved dependency JAR hashes
and versions are unchanged in current/dependencies.json. No production mod classes, vanilla UI, or safeguards changed.

## Evidence reuse

reused-evidence/ preserves all nineteen original screenshots and associated reports from artifact 15634907945.
Each screenshot keeps its actual source run/commit and scope in EVIDENCE-INDEX.json. The prior twelve development-client
captures retain that scope. Run 46935013439 was a successful headless audit of prior restart evidence and produced
no screenshot; the original gameplay run and its final log-assertion failure remain correctly identified in its index.
No prior full matrix, restart, reconnect, or normal-size case is rerun here.

No world/player saves, private SNBT, credentials, mod binaries, extracted third-party assets, or audio are exported.
This case does not certify Jail/Storage admission, custom workstations, live recipe rules, or Polymorph removal.
''')
print('COMPACT_EVIDENCE_COLLECTED', json.dumps({'results': results, 'newCaptures': report['newScreenshotCount'], 'reusedCaptures': 19}))
