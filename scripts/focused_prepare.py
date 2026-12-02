"""Prepare only the authorized disposable GitHub-hosted runtime; never run a local build."""
import hashlib
import json
import os
from pathlib import Path
import shutil
import urllib.request
import zipfile

assert os.environ.get("GITHUB_ACTIONS") == "true" and os.environ.get("RUNNER_ENVIRONMENT") == "github-hosted"
root = Path(__file__).resolve().parents[1]
probe = root / "packaged-verification"
pins = json.loads((probe / "dependencies.json").read_text())
inputs = probe / "inputs"
inputs.mkdir(exist_ok=True)


def validate(data, pin):
    assert len(data) == pin["bytes"], (pin["name"], "size")
    assert hashlib.sha256(data).hexdigest() == pin["sha256"], (pin["name"], "hash")


candidates = list((root / "incoming-candidate").rglob(pins["candidate"]["name"]))
assert len(candidates) == 1, "Exact previous green candidate artifact required"
candidate = candidates[0].read_bytes()
validate(candidate, pins["candidate"])
(inputs / "candidate.jar").write_bytes(candidate)
for side in ("client", "server"):
    (probe / "run" / side / "mods").mkdir(parents=True, exist_ok=True)
    (probe / "run" / side / "mods" / pins["candidate"]["name"]).write_bytes(candidate)

for pin in pins["dependencies"]:
    request = urllib.request.Request(pin["url"], headers={"User-Agent": "SameRecipe-public-hosted-verification/1.0"})
    with urllib.request.urlopen(request, timeout=90) as response:
        data = response.read()
    validate(data, pin)
    target = inputs / (pin["name"] + ".jar")
    target.write_bytes(data)
    for side in pin["sides"]:
        shutil.copyfile(target, probe / "run" / side / "mods" / target.name)
    print("Verified public runtime dependency", pin["name"], pin["version"], pin["sha256"])

for recipe in pins["recipes"]:
    with zipfile.ZipFile(inputs / (recipe["dependency"] + ".jar")) as jar:
        data = jar.read(recipe["path"])
    assert hashlib.sha256(data).hexdigest() == recipe["sha256"]
    assert json.loads(data)["result"] == recipe["result"]
    # Never extract or redistribute third-party recipe files or assets.

server = probe / "run/server"
(server / "eula.txt").write_text("eula=true\n")
(server / "server.properties").write_text("""online-mode=false
server-ip=127.0.0.1
server-port=25565
enforce-secure-profile=false
spawn-protection=0
view-distance=2
simulation-distance=2
level-type=minecraft:flat
generate-structures=false
max-players=2
sync-chunk-writes=false
motd=Disposable focused recipe verification
""")
client = probe / "run/client"
(client / "options.txt").write_text("""guiScale:2
renderDistance:2
simulationDistance:2
enableVsync:false
maxFps:30
soundCategory_master:0.0
onboardAccessibility:false
skipMultiplayerWarning:true
""")
(client / "config").mkdir(exist_ok=True)
shutil.copyfile(probe / "emi-layout.css", client / "config/emi.css")
(inputs / "prepared.json").write_text(json.dumps({"candidate": pins["candidate"], "dependencies": pins["dependencies"],
    "recipesVerifiedFromOriginalJars": pins["recipes"], "scope": pins["scope"]}, indent=2))
print("Prepared disposable fixture; no pack artwork, private configuration, saves, or player data copied")
