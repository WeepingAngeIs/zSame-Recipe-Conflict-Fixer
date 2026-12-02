"""Allowlist evidence; preserve previous green captures without rerunning them."""
import hashlib
import json
import os
from pathlib import Path
import shutil

root = Path(__file__).resolve().parents[1]
out = root / "evidence"
out.mkdir(exist_ok=True)
probe = root / "packaged-verification"
pins = json.loads((probe / "dependencies.json").read_text())


def copy(src, dst):
    dst.parent.mkdir(parents=True, exist_ok=True)
    shutil.copyfile(src, dst)


for side in ("client", "server"):
    source = probe / "run" / side
    for name in ("client-results.json", "server-results.json", "logs/latest.log", "probe.log"):
        if (source / name).is_file(): copy(source / name, out / "current" / side / name)
    if side == "client":
        for p in sorted((source / "screenshots").glob("*.png")):
            copy(p, out / "current" / "screenshots" / p.name)
copy(probe / "dependencies.json", out / "current" / "dependencies.json")
copy(probe / "emi-layout.css", out / "current" / "emi-layout.css")
if (probe / "inputs/prepared.json").is_file(): copy(probe / "inputs/prepared.json", out / "current/prepared.json")

previous = root / "incoming-evidence"
for p in previous.rglob("*"):
    if p.is_file():
        # Previous artifact contains only its already audited logs/results/reports/screenshots.
        rel = p.relative_to(previous)
        assert not any(part.lower() in ("playerdata", "advancements", "stats", "mods", "assets", "resourcepacks") for part in rel.parts)
        assert p.suffix.lower() not in (".jar", ".mca", ".dat", ".ogg", ".mp3", ".zip")
        copy(p, out / "previous-green" / rel)
previous_pngs = list((out / "previous-green").rglob("*.png"))
assert len(previous_pngs) == 12, "The exact twelve previous captures must be reused"

for attempt in (root / "incoming-attempts").glob("*"):
    if not attempt.is_dir(): continue
    for p in (attempt / "current").rglob("*"):
        if p.is_file() and p.suffix.lower() in (".json", ".log", ".png", ".css"):
            copy(p, out / "earlier-attempts" / attempt.name / "current" / p.relative_to(attempt / "current"))
    for name in ("EVIDENCE-INDEX.json", "EVIDENCE-INDEX.md"):
        if (attempt / name).is_file(): copy(attempt / name, out / "earlier-attempts" / attempt.name / name)

run_url = f"https://github.com/{os.environ['GITHUB_REPOSITORY']}/actions/runs/{os.environ['GITHUB_RUN_ID']}"
files = [{"path": str(p.relative_to(out)), "bytes": p.stat().st_size,
          "sha256": hashlib.sha256(p.read_bytes()).hexdigest()} for p in sorted(out.rglob("*")) if p.is_file()]
report = {
    "candidate": pins["candidate"],
    "focusedProbeCommit": os.environ["GITHUB_SHA"], "focusedRun": run_url,
    "scope": pins["scope"],
    "previousEvidence": {"run": "https://github.com/WeepingAngeIs/zSame-Recipe-Conflict-Fixer/actions/runs/46515033047",
        "commit": pins["candidate"]["commit"], "artifact": 15425710708,
        "originalPngCount": 12, "rerun": False},
    "newEvidence": {"source": "Actual Minecraft framebuffer on free GitHub-hosted Ubuntu under Xvfb",
        "screenshots": [str(p.relative_to(out)) for p in sorted((out / "current/screenshots").glob("*.png"))],
        "headlessChecksHaveScreenshots": False},
    "initialAttempt": {"run": "https://github.com/WeepingAngeIs/zSame-Recipe-Conflict-Fixer/actions/runs/46834080714",
        "commit": "0426572a59a2b4a9e94fd9e0c059999e5eacc70a",
        "result": "Probe input driver stopped before interaction: Minecraft forced Java AWT headless mode",
        "screenshots": [], "candidateChanged": False},
    "reusedRecipeInteraction": {"run": "https://github.com/WeepingAngeIs/zSame-Recipe-Conflict-Fixer/actions/runs/46834589675",
        "commit": "84fc59fc2f1241a223954ffa1907ed8dad11eb13", "overallRunConclusion": "failure",
        "completedChecks": "Native normal/Shift EMI fill, both chooser outputs, exact normal and shift craft; acknowledged by server before reconnect",
        "stoppedAt": "Inventory-only reconnect assertion; continuation measures inventory plus ground item conservation",
        "originalScreenshots": ["01-emi-original-curtain-recipe.png", "02-real-conflict-four-curtains.png", "03-emi-shift-fill-three-curtain-selection.png"],
        "rerunCompletedRecipeScenarios": False},
    "files": files,
}
(out / "EVIDENCE-INDEX.json").write_text(json.dumps(report, indent=2) + "\n")
(out / "EVIDENCE-INDEX.md").write_text(f"""# Same Recipe focused evidence

Candidate: `{pins['candidate']['name']}` from `{pins['candidate']['commit']}`.
SHA-256: `{pins['candidate']['sha256']}`. Both running processes independently verify their loaded mod JAR.

Focused probe commit: `{os.environ['GITHUB_SHA']}`. Run: {run_url}

## Original visual scenarios and their actual runs

From run 46834589675, probe commit `84fc59fc2f1241a223954ffa1907ed8dad11eb13`, in `earlier-attempts/46834589675/current/screenshots/`:

1. `01-emi-original-curtain-recipe.png`: real Let’s Do Furniture recipe displayed by EMI with JEI loaded.
2. `02-real-conflict-four-curtains.png`: original two-mod conflict, four-curtain selection and tooltip.
3. `03-emi-shift-fill-three-curtain-selection.png`: real EMI Shift+fill, four ingredient batches, three-curtain choice before shift craft.
From the current reconnect-only run and commit identified above, in `current/screenshots/`:

4. `04-dedicated-reconnect-real-choice.png`: same dedicated client after reconnect, viewer fill and acknowledged fresh-session selection.

The current job runs only the unfinished reconnect checks. The first three real-recipe captures/checks and the older twelve visual scenarios are reused without reruns. The source run for the first three images stopped later at an inventory-only reconnect assertion, so those captures are not evidence that its reconnect passed. Its logs/results are preserved. The continuation checks inventory plus dropped ingredients before resetting the disposable fixture for the post-reconnect craft.
See `current/client/client-results.json` and `current/server/server-results.json` for pass/fail and observed checks.
Native input uses xdotool/XTest → Xvfb → GLFW → Minecraft/EMI. EMI's API opens the original recipe page; its actual plus button receives native clicks.

## Reused original evidence

`previous-green/` preserves the prior artifact bytes. The twelve existing visual scenarios were not rerun.
Original run: https://github.com/WeepingAngeIs/zSame-Recipe-Conflict-Fixer/actions/runs/46515033047
Original commit: `{pins['candidate']['commit']}`. Headless unit/GameTests have logs/results and no screenshot.
Those older captures use the original development runtime and synthetic recipe fixtures; they do not prove the new packaged-fixture scenarios.

## Scope and exclusions

{pins['scope']}. Versions and source URLs are in `current/dependencies.json`.
Uses original published furniture recipes, FastBench/Placebo, EMI/JEI, Architectury and functional EMI layout settings derived from that public archive.
This is not the full pack, a live dependency audit, Jail/Storage admission proof, or permission to remove Polymorph.
Visual Workbench, other workstation menus, full live recipe restrictions and other viewer add-ons are outside this runtime.
No saves, player data, third-party JARs, extracted artwork/audio, private pack material or credentials are included.
Credits: Another Furniture (crispytwig/Starfish Studios), Let’s Do Furniture (satisfy, berksire, cph101), EMI (Emi), JEI (mezz), Architectury (shedaniel), FastBench/Placebo (Shadows_of_Fire).
""")
print("Consolidated evidence", len(files), "files; reused", len(previous_pngs), "original screenshots")
