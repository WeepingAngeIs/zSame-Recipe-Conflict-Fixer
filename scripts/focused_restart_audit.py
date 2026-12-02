"""Finish the failed evidence assertion using completed gameplay, never rerunning it."""
import hashlib
import json
import os
from pathlib import Path
import shutil

assert os.environ.get('GITHUB_ACTIONS') == 'true' and os.environ.get('RUNNER_ENVIRONMENT') == 'github-hosted'
root = Path(__file__).resolve().parents[1]
source = root / 'completed-restart'
out = root / 'evidence'
out.mkdir(exist_ok=True)
index = json.loads((source / 'EVIDENCE-INDEX.json').read_text())
pins = json.loads((root / 'packaged-verification/dependencies.json').read_text())
source_commit = '132cb5e2cacc7bb47caa41bec071517b58251816'
source_run = 'https://github.com/WeepingAngeIs/zSame-Recipe-Conflict-Fixer/actions/runs/46934649748'
assert index['candidate'] == pins['candidate']
assert index['focusedProbeCommit'] == source_commit and index['focusedRun'] == source_run
for entry in index['files']:
    p = source / entry['path']
    assert p.is_relative_to(source) and '..' not in p.relative_to(source).parts
    assert p.stat().st_size == entry['bytes']
    assert hashlib.sha256(p.read_bytes()).hexdigest() == entry['sha256']
for p in source.rglob('*'):
    if not p.is_file():
        continue
    rel = p.relative_to(source)
    assert not any(part.lower() in ('playerdata', 'advancements', 'stats', 'mods', 'assets', 'resourcepacks', 'world') for part in rel.parts)
    assert p.suffix.lower() not in ('.jar', '.class', '.mca', '.dat', '.snbt', '.ogg', '.mp3', '.zip')
    dest = out / 'source-run' / rel
    dest.parent.mkdir(parents=True, exist_ok=True)
    shutil.copyfile(p, dest)
assert len(list(source.rglob('*.png'))) == 19
assert len(list((source / 'current/screenshots').glob('*.png'))) == 3

reports = {}
for side in ('client', 'server'):
    for phase in ('before', 'after'):
        report = json.loads((source / 'current' / side / f'{side}-results-{phase}.json').read_text())
        assert report['passed'] is True and report['phase'] == phase
        assert report['candidateCommit'] == pins['candidate']['commit']
        assert report['candidateJarSha256'] == pins['candidate']['sha256']
        assert report['candidateFile'] == pins['candidate']['name']
        assert report['java'].startswith('21.')
        assert report['mods']['minecraft'] == '1.21.1' and report['mods']['neoforge'] == '21.1.249'
        mod_ids = {'another-furniture': 'another_furniture', 'lets-do-furniture': 'furniture'}
        for pin in pins['dependencies']:
            assert report['mods'][mod_ids.get(pin['name'], pin['name'])] == pin['version']
        log = (source / 'current' / side / f'probe-{phase}.log').read_text()
        assert 'BUILD SUCCESSFUL' in log
        if side == 'client':
            assert report['probeCase'] == 'restart' and report['realDedicatedConnection'] and not report['reconnectOnly']
            assert len(report['screenshots']) == (1 if phase == 'before' else 2)
            assert 'SAMERECIPE_FOCUSED_PASS' in log and 'SAMERECIPE_FOCUSED_FAIL' not in log
        else:
            # The failed final check used latest-*.log for this stdout marker.
            assert f'SAMERECIPE_RESTART_GRACEFUL_STOP {phase}' in log
            normal_log = (source / 'current' / side / f'logs/latest-{phase}.log').read_text()
            for marker in ('Stopping server', 'Saving players', 'Saving worlds', 'All dimensions are saved'):
                assert marker in normal_log
            assert report['playerDataExported'] is False
        reports[f'{side}-{phase}'] = report

before, after = reports['server-before'], reports['server-after']
assert before['serverBoot'] != after['serverBoot']
assert after['observations']['previousServerBoot'] == before['serverBoot']
b, a = before['observations'], after['observations']
assert a['savedInventoryExactMatch'] is True
assert b['initialManagerDefault'] == a['afterRestartDefault'] == 'another_furniture:white_curtain'
assert b['selectedBeforeRestart'] == a['freshCraftRecipe'] == 'furniture:curtain_white'
restored = {'inventorySticks': 8, 'inventoryWool': 16, 'gridSticks': 0, 'gridWool': 0, 'groundSticks': 0, 'groundWool': 0}
assert b['afterNativeClose'] == a['restoredBeforeAnyMutation'] == restored
assert a['freshCraftCursorCount'] == a['craftedOutputInInventory'] == 4
assert a['afterCursorReturn'] == {**restored, 'inventorySticks': 6, 'inventoryWool': 12}
assert 'Fresh server process loaded exactly the saved inventory; attachments and persistent data match before restart' in after['checks']
assert 'Native close returns the crafted cursor stack exactly once; no chooser attachment or persistent key' in after['checks']

run_url = f"https://github.com/{os.environ['GITHUB_REPOSITORY']}/actions/runs/{os.environ['GITHUB_RUN_ID']}"
report = {
    'passed': True, 'headlessEvidenceAuditOnly': True, 'gameplayRerun': False,
    'candidate': pins['candidate'], 'auditCommit': os.environ['GITHUB_SHA'], 'auditRun': run_url,
    'sourceGameplayCommit': source_commit, 'sourceGameplayRun': source_run,
    'sourceGameplayRunConclusion': 'failure', 'sourceGameplayPhaseResultsAllPassed': True,
    'sourceArtifact': 15636612002,
    'sourceArtifactZipSha256': '9c419600a0b956b02351a9103bfadc884ff1c59d0745431f7091bce122e17b66',
    'correctedAssertion': 'Shutdown stdout marker belongs to probe-phase.log; native save completion belongs to logs/latest-phase.log',
    'observed': {'savedInventoryExactMatch': True, 'ingredientsAfterRestart': {'sticks': 8, 'whiteWool': 16},
                 'choiceResetToManagerDefault': True, 'freshCraftOutput': 'furniture:curtain_white', 'outputCount': 4,
                 'ingredientsAfterCraft': {'sticks': 6, 'whiteWool': 12}, 'cursorReturnedExactlyOnce': True},
    'originalScreenshotCount': 19, 'newAuditScreenshots': [], 'headlessAuditHasScreenshot': False,
    'playerDataExported': False,
}
(out / 'AUDIT-RESULT.json').write_text(json.dumps(report, indent=2) + '\n')
captures = [{**c, 'file': 'source-run/' + c['file']} for c in index['screenshots']]
files = [{'path': str(p.relative_to(out)), 'bytes': p.stat().st_size, 'sha256': hashlib.sha256(p.read_bytes()).hexdigest()}
         for p in sorted(out.rglob('*')) if p.is_file()]
(out / 'EVIDENCE-INDEX.json').write_text(json.dumps({**report, 'screenshots': captures, 'files': files}, indent=2) + '\n')
(out / 'EVIDENCE-INDEX.md').write_text(f'''# Same Recipe original restart evidence and corrected audit

Candidate: {pins['candidate']['name']}, commit {pins['candidate']['commit']}.
JAR SHA-256: {pins['candidate']['sha256']}.

Actual gameplay run: {source_run}
Actual gameplay probe commit: {source_commit}.
Both client phases and both server phases passed; three original new screenshots were captured there.
Its overall run conclusion remains FAILURE because a final script looked for the shutdown stdout marker
in Minecraft's log file. The original results/logs are preserved unchanged in source-run/.

Evidence-only audit: {run_url}
Audit commit: {os.environ['GITHUB_SHA']}.
This job launched no game, recompiled no mod, and produced no screenshot. It checked the corrected log
sources and independently validated all four phase results, runtime pins, candidate hashes, inventory
conservation, manager-default selection reset, and exact cursor return from the already completed run.
See AUDIT-RESULT.json for its outcome. A successful audit is not a new in-game execution.

## Original new gameplay captures

All three are from run 46934649748 and the exact candidate identified above:

- source-run/current/screenshots/05-server-restart-selected-before.png: selected four-curtain alternative before graceful restart.
- source-run/current/screenshots/06-server-restart-fresh-default.png: restored workbench follows fresh three-curtain manager default.
- source-run/current/screenshots/07-server-restart-crafted-output.png: fresh four-curtain output on cursor after restart.

The other sixteen original captures are retained unchanged under source-run/reused-evidence/ and retain
their own actual run/commit/scope in the JSON index. None of those scenarios was rerun.
There are no screenshots for headless checks, including this audit.

## Observed persistence result and limits

Eight sticks and sixteen wool survived native close and a real graceful server restart. Saved inventory
item/count/component data matched exactly before mutation. Saved attachments and persistent data were unchanged.
The nondefault four-curtain choice did not persist; a fresh menu followed the manager's three-curtain default.
A new native selection/craft yielded four curtains, consuming exactly two sticks and four wool. Native close
returned the crafted cursor stack to inventory exactly once. Both dedicated server processes saved all dimensions.

Target: Minecraft 1.21.1 / NeoForge 21.1.249 / Java 21.0.13.1. Exact approved dependency pins are preserved.
This is the approved public Unyielding-derived subset, not full-pack or Jail/Storage admission certification.
No player/world save, private comparison snapshot, third-party JAR, private asset or credential is included.
No custody/admission safeguard or production class changed. The successful exact JAR remains unchanged.
''')
print('REUSED_RESTART_EVIDENCE_AUDIT_PASS')
print(json.dumps(report, indent=2))
