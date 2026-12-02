"""Allowlisted restart evidence; reuse all original captures unchanged."""
import hashlib
import json
import os
from pathlib import Path
import shutil

root = Path(__file__).resolve().parents[1]
out = root / 'evidence'
out.mkdir(exist_ok=True)
probe = root / 'packaged-verification'
pins = json.loads((probe / 'dependencies.json').read_text())
run_url = f"https://github.com/{os.environ['GITHUB_REPOSITORY']}/actions/runs/{os.environ['GITHUB_RUN_ID']}"
prior_run = 'https://github.com/WeepingAngeIs/zSame-Recipe-Conflict-Fixer/actions/runs/46835542847'


def copy(src, dst):
    dst.parent.mkdir(parents=True, exist_ok=True)
    shutil.copyfile(src, dst)


for side in ('client', 'server'):
    source = probe / 'run' / side
    # Never copy worlds, player data, private SNBT comparisons, options or configs.
    names = ['restart-orchestration.json', 'logs/latest.log']
    for phase in ('before', 'after'):
        names += [f'{side}-results-{phase}.json', f'logs/latest-{phase}.log', f'probe-{phase}.log']
    for name in names:
        if (source / name).is_file():
            copy(source / name, out / 'current' / side / name)
    if side == 'client':
        for p in sorted((source / 'screenshots').glob('*.png')):
            copy(p, out / 'current/screenshots' / p.name)
for name in ('dependencies.json', 'emi-layout.css'):
    copy(probe / name, out / 'current' / name)
if (probe / 'inputs/prepared.json').is_file():
    copy(probe / 'inputs/prepared.json', out / 'current/prepared.json')

previous = root / 'incoming-previous'
prior_index = json.loads((previous / 'EVIDENCE-INDEX.json').read_text())
for entry in prior_index['files']:
    p = previous / entry['path']
    assert p.is_relative_to(previous) and '..' not in p.relative_to(previous).parts
    assert p.stat().st_size == entry['bytes']
    assert hashlib.sha256(p.read_bytes()).hexdigest() == entry['sha256']
for p in previous.rglob('*'):
    if not p.is_file():
        continue
    rel = p.relative_to(previous)
    assert not any(part.lower() in ('playerdata', 'advancements', 'stats', 'mods', 'assets', 'resourcepacks', 'world') for part in rel.parts)
    assert p.suffix.lower() not in ('.jar', '.class', '.mca', '.dat', '.snbt', '.ogg', '.mp3', '.zip')
    copy(p, out / 'reused-evidence' / rel)
old_pngs = list((out / 'reused-evidence').rglob('*.png'))
assert len(old_pngs) == 16, 'Reuse all sixteen original captures; do not rerun them'

scenarios = {
    '05-server-restart-selected-before.png': 'Acknowledged nondefault conflict before native close and graceful server restart',
    '06-server-restart-fresh-default.png': 'Existing workbench after saved-world restart; native EMI refill follows fresh manager default',
    '07-server-restart-crafted-output.png': 'Fresh post-restart native craft: exact selected output on cursor; consumption checked by server',
}
captures = []
for p in sorted(out.rglob('*.png')):
    rel = str(p.relative_to(out))
    if rel.startswith('current/'):
        captures.append({'file': rel, 'scenario': scenarios[p.name], 'run': run_url,
                         'probeCommit': os.environ['GITHUB_SHA'], 'candidate': pins['candidate'], 'reused': False})
    else:
        if '/previous-green/' in rel:
            source_run, source_commit = 46515033047, pins['candidate']['commit']
            scope = 'Original development-client visual scenario; synthetic recipes; original scope retained'
        elif '/46834589675/' in rel:
            source_run, source_commit = 46834589675, '84fc59fc2f1241a223954ffa1907ed8dad11eb13'
            scope = 'Completed real recipe interaction; source run later failed a different reconnect assertion'
        else:
            assert '/current/screenshots/04-dedicated-reconnect-real-choice.png' in rel
            source_run, source_commit = 46835542847, 'dae4dcb858b7c4dbf3422d01cc9cf8c93a88d00e'
            scope = 'Passing dedicated-client reconnect with exact packaged candidate'
        captures.append({'file': rel, 'scenario': p.name, 'scope': scope,
                         'run': f'https://github.com/WeepingAngeIs/zSame-Recipe-Conflict-Fixer/actions/runs/{source_run}',
                         'probeCommit': source_commit, 'candidate': pins['candidate'], 'reused': True})

phase_results = {}
for side in ('client', 'server'):
    for phase in ('before', 'after'):
        p = out / 'current' / side / f'{side}-results-{phase}.json'
        phase_results[f'{side}-{phase}'] = json.loads(p.read_text()).get('passed') if p.is_file() else None
files = [{'path': str(p.relative_to(out)), 'bytes': p.stat().st_size,
          'sha256': hashlib.sha256(p.read_bytes()).hexdigest()} for p in sorted(out.rglob('*')) if p.is_file()]
report = {
    'candidate': pins['candidate'], 'focusedProbeCommit': os.environ['GITHUB_SHA'], 'focusedRun': run_url,
    'scope': pins['scope'], 'case': 'ordinary conflict selection across graceful dedicated server restart',
    'phaseResults': phase_results,
    'reusedEvidence': {'run': prior_run, 'commit': 'dae4dcb858b7c4dbf3422d01cc9cf8c93a88d00e',
                       'artifact': 15581998782, 'originalPngCount': 16, 'rerun': False},
    'screenshots': captures, 'headlessChecksHaveScreenshots': False,
    'playerDataExported': False, 'files': files,
}
(out / 'EVIDENCE-INDEX.json').write_text(json.dumps(report, indent=2) + '\n')
(out / 'EVIDENCE-INDEX.md').write_text(f'''# Same Recipe crafting persistence evidence

Candidate: {pins['candidate']['name']} from {pins['candidate']['commit']}.
SHA-256: {pins['candidate']['sha256']}. Every client/server process hashes its actual loaded production JAR.

New probe commit: {os.environ['GITHUB_SHA']}. Run: {run_url}

## New ordinary-crafting persistence case

Two fresh client/server process pairs use the same disposable saved world and exact approved dependency pins.
The first client selects the nondefault original furniture recipe and closes the table with native Escape input.
The server checks ingredient conservation, attachments and persistent data, then stops gracefully after client exit.
The second server loads the unchanged saved world. Before fixture mutation, its probe compares exact inventory
item/count/component data and saved attachment/persistent data against a private baseline kept only on the runner.
No fixture inventory, location or world reset occurs after restart. The existing table is reopened and EMI's actual
plus button refills it. The chooser must follow the current manager default, not the previous nondefault selection.
A fresh native selection/craft and close with the output on the cursor must conserve inputs and return output once.

Original new framebuffer captures, only if reached, are in current/screenshots/:

- 05-server-restart-selected-before.png: acknowledged nondefault choice before restart.
- 06-server-restart-fresh-default.png: restored workbench, fresh manager-default choice after restart.
- 07-server-restart-crafted-output.png: actual crafted output on the cursor after restart.

These are Minecraft screenshots under Xvfb, not a separate visual demo. Native input is xdotool/XTest to GLFW.
JSON reports and restart-orchestration.json establish actual pass/fail; procedure text does not.
No screenshots exist for headless checks. Raw player/world saves and private comparison SNBT are excluded.

## Reused original evidence

reused-evidence/ preserves all bytes of artifact 15581998782 from {prior_run}.
Its sixteen screenshots and associated logs/results were not rerun. Original indexes are retained, and the top-level
JSON maps each PNG to its actual run, commit and scope. Twelve original development-client scenarios retain their
synthetic-fixture scope. Three real-recipe captures came from run 46834589675, which later failed a separate reconnect
assertion; the fourth real-recipe capture and passing reconnect evidence came from run 46835542847.

## Compatibility boundary

{pins['scope']}. Minecraft 1.21.1, NeoForge 21.1.249, Java 21; exact pins in current/dependencies.json.
This is an ordinary crafting persistence check, not Jail/Storage admission certification or Polymorph removal clearance.
No exact newly approved Jail/Storage runtime was available. No custody/admission safeguard, production class, dependency
version, TEST/live system, or default branch is changed. No private pack material or third-party binaries are included.
Credits: Another Furniture (crispytwig/Starfish Studios), Let's Do Furniture (satisfy, berksire, cph101), EMI (Emi),
JEI (mezz), Architectury (shedaniel), FastBench/Placebo (Shadows_of_Fire).
''')
print('Consolidated evidence', len(files), 'files; reused', len(old_pngs), 'original screenshots; phase results', phase_results)
